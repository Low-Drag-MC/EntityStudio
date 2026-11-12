package com.lowdragmc.entitystudio.runtime.debug;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The client half</b>: the newest server reading of each watched component, and who wants them.
 *
 * <p>Every debug surface — {@code F3 + E}, a debugger window, a second debugger window — asks here
 * rather than reaching for a component, so they all show the same numbers from the same instant and
 * only one subscription goes to the server however many are open.
 *
 * <p>⚠️ <b>Not client-side state that gameplay may read.</b> This is a picture of the server taken a
 * moment ago; anything that acted on it would be acting on the past. It is for drawing.
 */
public final class DebugReceiver {

    /** component → the newest reading of it. */
    private static final Map<ComponentAddress, ComponentReport> LATEST = new LinkedHashMap<>();
    /**
     * component → the readings that arrived lately, numbered — for a surface that keeps a history of them ({@link #since}).
     * ⚠️ A client that stopped drawing for a moment (a screenshot taken, a world loaded) takes several in one frame, and the
     * newest alone leaves the ones before it unseen.
     */
    private static final Map<ComponentAddress, ArrayDeque<NumberedReport>> RECENT = new HashMap<>();
    /** Six seconds of readings a component — a client stopped for longer than that misses some, and says so. */
    static final int RECENT_KEPT = 32;

    private static long numbered;
    /** What the open surfaces want, together. */
    private static final Set<ComponentAddress> WANTED = new LinkedHashSet<>();
    /** What the server was last told, so an unchanged set is not re-sent every tick. */
    private static List<ComponentAddress> sent = List.of();
    /** {@link #sent}, for the membership test every arriving reading makes. */
    private static Set<ComponentAddress> sentSet = Set.of();
    /** How many ticks running nothing has asked for a reading — see {@link #drainWanted}. */
    private static int idleTicks;
    /** Half a second of nobody looking before the subscription is given up. */
    static final int IDLE_TICKS_BEFORE_DROP = 10;

    private DebugReceiver() {}

    /** A reading and its place among all that arrived. */
    public record NumberedReport(long number, ComponentReport report) {}

    /** Whether the server declined the last subscription — every surface says so rather than waiting. */
    private static boolean refused;
    /** Ticks of being refused while still wanting — see {@link #drainWanted}. */
    private static int refusedTicks;
    /** Two seconds: how often a refused subscription is asked again, as an operator may have been made since. */
    static final int REFUSED_RETRY_TICKS = 40;

    static void receive(DebugPayloads.Readings payload, IPayloadContext context) {
        context.enqueueWork(() -> take(payload));
    }

    /**
     * One answer from the server. ⚠️ A refusal clears what was kept: refused mid-session (deopped), the last
     * readings would otherwise go on being drawn as if they were live.
     */
    static void take(DebugPayloads.Readings payload) {
        refused = payload.refused();
        if (refused) {
            LATEST.clear();
            RECENT.clear();
            refusedTicks = 0;
        }
        payload.readings().forEach(DebugReceiver::accept);
    }

    /** Whether the server declined this client's subscription — it may not debug here. */
    public static boolean refused() {
        return refused;
    }

    /**
     * Keeps a reading — <b>only of a component still asked about</b>. One the server sent before it
     * heard the subscription change arrives after {@link #drainWanted} has let go of it, and kept, it
     * would stay for good: nothing clears an empty subscription a second time.
     */
    static void accept(ComponentReport reading) {
        if (sentSet.contains(reading.address())) {
            LATEST.put(reading.address(), reading);
            ArrayDeque<NumberedReport> recent =
                    RECENT.computeIfAbsent(reading.address(), address -> new ArrayDeque<>());
            recent.addLast(new NumberedReport(++numbered, reading));
            if (recent.size() > RECENT_KEPT) {
                recent.removeFirst();
            }
        }
    }

    /** The newest reading of one component, or null when none has arrived yet. */
    @Nullable
    public static ComponentReport latest(ComponentAddress address) {
        return LATEST.get(address);
    }

    /**
     * The readings of one component numbered after {@code after}, oldest first — at most the last {@value #RECENT_KEPT}. A
     * surface keeping a history keeps the number of the last it took; 0 takes all there are.
     */
    public static List<NumberedReport> since(ComponentAddress address, long after) {
        ArrayDeque<NumberedReport> recent = RECENT.get(address);
        if (recent == null) {
            return List.of();
        }
        List<NumberedReport> found = new ArrayList<>();
        for (NumberedReport report : recent) {
            if (report.number() > after) {
                found.add(report);
            }
        }
        return found;
    }

    /**
     * The newest of {@code reading} for every component somebody is looking at — for what draws them in the world
     * rather than in a panel (an AI perception's cone, doc 50 §6).
     */
    public static <R> List<R> latestOf(ComponentReading<?, R> reading) {
        List<R> found = new ArrayList<>();
        for (ComponentReport report : LATEST.values()) {
            R one = report.get(reading);
            if (one != null) {
                found.add(one);
            }
        }
        return found;
    }

    /**
     * Says a surface wants readings of {@code address} this frame.
     *
     * <p>⚠️ <b>Per frame, and re-declared every frame.</b> A surface that stopped drawing would
     * otherwise keep a subscription alive for ever; making the want expire means closing a window is
     * the same event as looking away, and neither needs its own bookkeeping.
     */
    public static void want(ComponentAddress address) {
        WANTED.add(address);
    }

    /**
     * What the server should be told, or {@code null} when it already knows.
     *
     * <p>⚠️ <b>This returns rather than sends</b>: {@code runtime} may not reference
     * {@code net.minecraft.client} ({@code ArchitectureGuardTest}). Deciding what to send needs no
     * {@code Minecraft}; sending does — {@code client.debug.DebugClient} does that.
     *
     * <p>⚠️ Only when it changed. The set is stable while somebody looks at one body, and a message a
     * tick saying the same thing would be the most talkative thing this mod does.
     */
    @Nullable
    public static List<ComponentAddress> drainWanted() {
        if (WANTED.isEmpty()) {
            if (sent.isEmpty()) {
                return null;
            }
            // ⚠️⚠️ <b>Not on the first quiet tick.</b> A surface declares what it wants while it
            // draws, and there are ordinary reasons for a tick to pass with no draw — the window lost
            // focus, a screen opened over it, the GUI was hidden for a frame. Tearing the subscription
            // down on the first one and rebuilding it on the next made the panel flicker empty and the
            // channel chatter.
            if (++idleTicks < IDLE_TICKS_BEFORE_DROP) {
                return null;
            }
            setSent(List.of());
            LATEST.clear();
            RECENT.clear();
            return sent;
        }
        idleTicks = 0;
        List<ComponentAddress> wanted = new ArrayList<>(WANTED);
        WANTED.clear();
        if (wanted.size() > DebugPayloads.MAX_WATCHED) {
            wanted = new ArrayList<>(wanted.subList(0, DebugPayloads.MAX_WATCHED));
        }
        if (wanted.equals(sent)) {
            // ⚠️ Unchanged, but refused: asked again now and then. The server says no to a set and keeps
            // nothing, so without this a player made an operator after being refused would stay refused
            // until they happened to look at something else.
            if (refused && ++refusedTicks >= REFUSED_RETRY_TICKS) {
                refusedTicks = 0;
                return sent;
            }
            return null;
        }
        setSent(wanted);
        // readings of components nobody is watching any more are stale the moment they stop arriving
        LATEST.keySet().retainAll(sentSet);
        RECENT.keySet().retainAll(sentSet);
        return sent;
    }

    private static void setSent(List<ComponentAddress> now) {
        sent = List.copyOf(now);
        sentSet = new HashSet<>(sent);
    }

    /** ⚠️ Leaving a world must not leave a subscription or a reading behind. */
    public static void reset() {
        LATEST.clear();
        RECENT.clear();
        WANTED.clear();
        setSent(List.of());
        idleTicks = 0;
        refused = false;
        refusedTicks = 0;
    }
}
