package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>The client half</b>: the newest reading of each watched body, and who wants them.
 *
 * <p>Every debug surface — the {@code F3 + E} overlay, a debugger window, a second debugger window —
 * asks here rather than reaching for a component, so they all show the same numbers from the same
 * instant and only one subscription goes to the server however many are open.
 *
 * <p>⚠️ <b>Not client-side state that gameplay may read.</b> This is a picture of the server taken
 * a moment ago; anything that acted on it would be acting on the past. It is for drawing.
 */
public final class AbilityDebugReceiver {

    /** entity id → the newest reading of it. */
    private static final Map<Integer, AbilityDebugSnapshot> LATEST = new LinkedHashMap<>();
    /** What the open surfaces want, together. */
    private static final Set<Integer> WANTED = new LinkedHashSet<>();
    /** What the server was last told, so an unchanged set is not re-sent every frame. */
    private static List<Integer> sent = List.of();
    /** How many ticks running nothing has asked for a reading — see {@link #drainWanted}. */
    private static int idleTicks;
    /** Half a second of nobody looking before the subscription is given up. */
    private static final int IDLE_TICKS_BEFORE_DROP = 10;

    private AbilityDebugReceiver() {
    }

    static void receive(AbilityDebugPayloads.Reading payload, IPayloadContext context) {
        context.enqueueWork(() -> accept(payload.snapshot()));
    }

    /**
     * Keeps a reading — <b>only of a body still asked about</b>. One the server sent before it heard
     * the subscription dropped arrives after {@link #drainWanted} has cleared these, and kept, it
     * would stay for good: nothing clears an empty subscription a second time.
     */
    static void accept(AbilityDebugSnapshot snapshot) {
        if (sent.contains(snapshot.entityId())) {
            LATEST.put(snapshot.entityId(), snapshot);
        }
    }

    /** The newest reading of one body, or null when none has arrived yet. */
    @Nullable
    public static AbilityDebugSnapshot latest(int entityId) {
        return LATEST.get(entityId);
    }

    /**
     * Says a surface wants readings of {@code entityId} this frame.
     *
     * <p>⚠️ <b>Per frame, and re-declared every frame.</b> A surface that stopped drawing would
     * otherwise keep a subscription alive for ever; making the want expire means closing a window is
     * the same event as looking away, and neither needs its own bookkeeping.
     */
    public static void want(int entityId) {
        if (entityId != 0) {
            WANTED.add(entityId);
        }
    }

    /**
     * What the server should be told, or {@code null} when it already knows.
     *
     * <p>⚠️ <b>This returns rather than sends</b>, and the inversion is not taste: {@code runtime}
     * may not reference {@code net.minecraft.client} — {@code ArchitectureGuardTest} enforces it,
     * and it caught the first version of this class doing exactly that. Sending needs
     * {@code Minecraft}; deciding what to send does not. So the decision lives here, on the side
     * that owns the state, and {@code client.debug.AbilityDebugClient} does the sending.
     *
     * <p>⚠️ Only when it changed. The set is stable while somebody looks at one body, and a message
     * a tick saying the same thing would be the most talkative thing this mod does.
     */
    @Nullable
    public static List<Integer> drainWanted() {
        if (WANTED.isEmpty()) {
            if (sent.isEmpty()) {
                return null;
            }
            // ⚠️⚠️ <b>Not on the first quiet tick.</b> A surface declares what it wants while it
            // draws, and there are ordinary reasons for a tick to pass with no draw — the window
            // lost focus, a screen opened over it, the GUI was hidden for a frame. Tearing the
            // subscription down on the first one and rebuilding it on the next made the panel
            // flicker empty and the channel chatter; the uitest caught it as "the subscription was
            // taken and then was not".
            if (++idleTicks < IDLE_TICKS_BEFORE_DROP) {
                return null;
            }
            sent = List.of();
            LATEST.clear();
            return sent;
        }
        idleTicks = 0;
        List<Integer> wanted = new ArrayList<>(WANTED);
        WANTED.clear();
        if (wanted.size() > AbilityDebugPayloads.MAX_WATCHED) {
            wanted = new ArrayList<>(wanted.subList(0, AbilityDebugPayloads.MAX_WATCHED));
        }
        if (wanted.equals(sent)) {
            return null;
        }
        sent = wanted;
        // readings of bodies nobody is watching any more are stale the moment they stop arriving
        LATEST.keySet().retainAll(sent);
        return sent;
    }

    /** ⚠️ Leaving a world must not leave a subscription or a reading behind. */
    public static void reset() {
        LATEST.clear();
        WANTED.clear();
        sent = List.of();
        idleTicks = 0;
    }
}
