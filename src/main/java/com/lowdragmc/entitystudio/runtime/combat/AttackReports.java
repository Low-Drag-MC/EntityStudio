package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where the hits of a reported attack window go up, and where they come in</b> (doc 32 §10) — one per montage
 * player, offered to the notifies it delivers ({@code AnimationBlueprintComponent.putNotifyService}).
 *
 * <ul>
 *   <li>On the <b>steering client</b>, {@link #outbox}: a window on a play this client predicted hands every hit it
 *       lands to one, and its tick sends them up.</li>
 *   <li>On the <b>server</b>, {@link #opened} / {@link #closed}: the windows that take reports, by the play and the
 *       notify — and {@link #receive}, which hands each report to its window's {@link AttackWindow#admit}.</li>
 * </ul>
 *
 * <p><b>Which play</b> is the montage and the key both copies play it under: the prediction key its steering client
 * made the play under, which the server plays it under too (doc 24 §4.5), or — for a server-initiated run the
 * client mirrors — the server's key, negated on both ({@code AbilityActivation.montagePredictionKey}). A play only the
 * server runs has no key and is not reported. Unreal's server cache is keyed the same way — the ability and the
 * activation's prediction key ({@code GameplayAbilityTypes.h:462-468}): a ServerInitiated activation gets a server
 * key ({@code AbilitySystemComponent_Abilities.cpp:1874-1881}) which the owner is sent ({@code :1895-1904}) and adopts
 * ({@code :2443-2447}), and runs predicting ({@code GameplayAbility.cpp:1951-1955}) — so its client's target data
 * matches; a ServerOnly one has no client run to send any.
 * <b>Which notify</b> is its source and its event id, as the dispatcher tells one window from another.
 *
 * <p>⚠️ <b>Neither side waits for the other in order.</b> The server's copy of the animation runs ahead of the body
 * it is on (doc 32 §9.3), so a report usually arrives after its window has closed here — a closed window takes
 * reports for {@link #GRACE_TICKS}; and a report can beat its window open by a tick — it is held as long, as
 * Unreal holds target data that comes before the task waiting for it
 * ({@code CallReplicatedTargetDataDelegatesIfSet}, {@code AbilitySystemComponent_Abilities.cpp:4090-4112}). Past
 * that both go: Unreal keeps late data for ever ({@code :4007-4031} recreates the entry, and only an ability's end
 * removes one), which a window, having no end to wait for, cannot.
 *
 * <p>A report further out than the window's volumes have reached here is held too ({@link AttackWindow.Verdict#OUT_OF_REACH})
 * and asked again every tick of the grace: the server's copy of the body is still catching up to where the client
 * swung from, and its volumes may still swing further.
 */
public final class AttackReports {

    /** How long a closed window takes reports, and how long a report waits for its window, in ticks. */
    public static final int GRACE_TICKS = 20;
    /** The most reports one message carries — a window's tick lands a few at most. */
    public static final int MAX_PER_MESSAGE = 16;
    /** The most windows and early reports held at once; the oldest go first. */
    static final int MAX_HELD = 32;

    /** A play both sides can name: the montage, and the key its steering client predicted it under. */
    public record Play(String montage, int key) {}

    /** How the steering client sends a window's reports up — the montage player's server call. */
    @FunctionalInterface
    public interface Uplink {
        void send(Play play, String source, int notify, CompoundTag reports);
    }

    /** The play a montage instance of this player is, or null when it is not one a client predicted. */
    @FunctionalInterface
    public interface Plays {
        @Nullable
        Play of(int montageInstanceId);
    }

    private final Plays plays;
    private final LongSupplier clock;

    @Nullable
    private final Uplink uplink;

    private final BooleanSupplier posed;

    /** The server's windows that take reports, oldest first. */
    private final List<Waiting> windows = new ArrayList<>(2);
    /** Reports that came before their window, oldest first. */
    private final List<Early> early = new ArrayList<>(0);

    /**
     * @param plays  names a montage instance as a {@link Play}
     * @param clock  the level's game time — what the grace is counted in
     * @param uplink how a client sends up; null on the server
     * @param posed  whether the body's pose is being evaluated as its montages play — see {@link Outbox#hit}
     */
    public AttackReports(Plays plays, LongSupplier clock, @Nullable Uplink uplink, BooleanSupplier posed) {
        this.plays = plays;
        this.clock = clock;
        this.uplink = uplink;
        this.posed = posed;
    }

    /** The play a montage instance of this player is — null when it is not one a client predicted. */
    @Nullable
    public Play playOf(int montageInstanceId) {
        return plays.of(montageInstanceId);
    }

    // ---- the steering client ----

    /**
     * <b>Where a window's hits go up</b>, for a window on {@code montageInstanceId} — or null when that play is not
     * one this client predicted, or there is no way up. Handed to the window ({@link AttackWindow#forwardTo}); its
     * tick then {@link Outbox#flush}es it.
     */
    @Nullable
    public Outbox outbox(int montageInstanceId, String source, int notify) {
        Play play = plays.of(montageInstanceId);
        return play == null || uplink == null ? null : new Outbox(play, source, notify);
    }

    /** One window's hits on their way up. */
    public final class Outbox implements AttackWindow.Forward {

        private final Play play;
        private final String source;
        private final int notify;
        private ListTag pending = new ListTag();

        private Outbox(Play play, String source, int notify) {
            this.play = play;
            this.source = source;
            this.notify = notify;
        }

        /**
         * ⚠️⚠️ <b>Only while the body is posed.</b> Nothing draws the steering player's own body in first person, so
         * nothing evaluates its pose: its montages go on by the tick, the windows still open and sweep, and the blade
         * is wherever the last drawn frame left it, carried along by the body — sweeping things no swing went near.
         * Those hits stay the client's own (a spark, a sound); the server's own sweep decides that window, as it
         * decided every window before reports (doc 32 §10.5). Asked per hit, not when the window opens: a window
         * outlives a press of F5.
         */
        @Override
        public void hit(Hit hit, int sourceIndex) {
            // a crate is not reported: the server finds it in its own sweep, where it is simulated
            if (!posed.getAsBoolean() || hit.result().physicsBody() != null) {
                return;
            }
            pending.add(encode(sourceIndex, hit.result(), hit.fraction()));
            if (pending.size() >= MAX_PER_MESSAGE) {
                flush();
            }
        }

        /** Sends what has landed since the last flush, if anything. */
        public void flush() {
            if (pending.isEmpty() || uplink == null) {
                return;
            }
            CompoundTag message = new CompoundTag();
            message.put(REPORTS, pending);
            pending = new ListTag();
            uplink.send(play, source, notify, message);
        }
    }

    // ---- the server ----

    /**
     * A window on {@code montageInstanceId} has opened and takes reports — and those that came before it are handed
     * to it now. A window on a play no client predicted is not one (false), and must not take reports.
     */
    public boolean opened(int montageInstanceId, String source, int notify, AttackWindow window, float tolerance) {
        Play play = plays.of(montageInstanceId);
        if (play == null) {
            return false;
        }
        long now = clock.getAsLong();
        expire(now);
        Waiting waiting = new Waiting(play, source, notify, window, tolerance);
        windows.add(waiting);
        if (windows.size() > MAX_HELD) {
            windows.removeFirst();
        }
        for (int i = 0; i < early.size(); ) {
            Early came = early.get(i);
            if (waiting.names(came.play, came.source, came.event)) {
                early.remove(i);
                for (AttackWindow.Report report : came.reports) {
                    waiting.offer(report);
                }
            } else {
                i++;
            }
        }
        return true;
    }

    /** A window that took reports has closed: it takes them for {@link #GRACE_TICKS} more. */
    public void closed(AttackWindow window) {
        long now = clock.getAsLong();
        for (Waiting waiting : windows) {
            if (waiting.window == window && waiting.closedAt < 0) {
                waiting.closedAt = now;
            }
        }
    }

    /**
     * <b>Reports from the steering client</b>, as its call carried them: each to the newest window on that play and
     * notify still taking them — or held, if that window has not opened here yet.
     */
    public void receive(Play play, String source, int notify, CompoundTag message, Level level) {
        receive(play, source, notify, decode(message, level));
    }

    /** The same, the reports already read — what Java that carries reports its own way hands in. */
    public void receive(Play play, String source, int notify, List<AttackWindow.Report> reports) {
        if (reports.isEmpty()) {
            return;
        }
        long now = clock.getAsLong();
        expire(now);
        Waiting waiting = newest(play, source, notify);
        if (waiting == null) {
            early.add(new Early(play, source, notify, reports, now));
            if (early.size() > MAX_HELD) {
                early.removeFirst();
            }
            return;
        }
        for (AttackWindow.Report report : reports) {
            waiting.offer(report);
        }
    }

    /**
     * Once a tick, after the montages have advanced: the reports held for being out of reach asked again, and what
     * is past its grace let go.
     */
    public void tick() {
        long now = clock.getAsLong();
        expire(now);
        for (int i = 0; i < windows.size(); i++) {
            windows.get(i).retry();
        }
    }

    @Nullable
    private Waiting newest(Play play, String source, int notify) {
        for (int i = windows.size() - 1; i >= 0; i--) {
            Waiting each = windows.get(i);
            if (each.names(play, source, notify)) {
                return each;
            }
        }
        return null;
    }

    private void expire(long now) {
        windows.removeIf(each -> each.closedAt >= 0 && now - each.closedAt > GRACE_TICKS);
        early.removeIf(each -> {
            boolean stale = now - each.arrivedAt > GRACE_TICKS;
            if (stale) {
                EntityStudio.LOGGER.debug(
                        "[es] {} hit report(s) for {} {}#{} found no window in time; dropped",
                        each.reports.size(),
                        each.play,
                        each.source,
                        each.event);
            }
            return stale;
        });
    }

    /** A window on the server that takes reports, and what it held back for being out of reach. */
    private static final class Waiting {
        final Play play;
        final String source;
        final int notify;
        final AttackWindow window;
        final float tolerance;
        long closedAt = -1;
        final List<AttackWindow.Report> outOfReach = new ArrayList<>(0);

        Waiting(Play play, String source, int notify, AttackWindow window, float tolerance) {
            this.play = play;
            this.source = source;
            this.notify = notify;
            this.window = window;
            this.tolerance = tolerance;
        }

        boolean names(Play play, String source, int notify) {
            return this.notify == notify && this.play.equals(play) && this.source.equals(source);
        }

        void offer(AttackWindow.Report report) {
            // bounded as a message is: a client cannot make the server hold more than a message's worth per window
            if (window.admit(report, tolerance) == AttackWindow.Verdict.OUT_OF_REACH
                    && outOfReach.size() < MAX_PER_MESSAGE) {
                outOfReach.add(report);
            }
        }

        void retry() {
            for (int i = 0; i < outOfReach.size(); ) {
                if (window.admit(outOfReach.get(i), tolerance) == AttackWindow.Verdict.OUT_OF_REACH) {
                    i++;
                } else {
                    outOfReach.remove(i);
                }
            }
        }
    }

    private record Early(Play play, String source, int event, List<AttackWindow.Report> reports, long arrivedAt) {}

    // ---- the wire ----

    private static final String REPORTS = "r";

    /** One report as it travels: which source, how far through the tick, and the hit as target data sends one. */
    static CompoundTag encode(int source, HitResult result, float fraction) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("s", source);
        tag.putFloat("f", fraction);
        CompoundTag hit = new CompoundTag();
        TargetDataTypes.writeHit(result, hit);
        tag.put("h", hit);
        return tag;
    }

    /**
     * The reports a message carries, their bodies looked up on this side — at most {@link #MAX_PER_MESSAGE}; one
     * whose body this side cannot find is left out, as target data leaves it out.
     */
    static List<AttackWindow.Report> decode(CompoundTag message, Level level) {
        ListTag list = message.getList(REPORTS, Tag.TAG_COMPOUND);
        int count = Math.min(list.size(), MAX_PER_MESSAGE);
        List<AttackWindow.Report> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            CompoundTag tag = list.getCompound(i);
            HitResult result = TargetDataTypes.readHit(tag.getCompound("h"), level);
            // ⚠️ a client wrote it: a point that is not a number would be asked of the collision world as one
            if (result.entity() == null || !finite(result.impactPoint())) {
                continue;
            }
            float fraction = tag.getFloat("f");
            out.add(new AttackWindow.Report(
                    tag.getInt("s"), result, Float.isFinite(fraction) ? Math.max(0f, Math.min(1f, fraction)) : 0f));
        }
        return out;
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
