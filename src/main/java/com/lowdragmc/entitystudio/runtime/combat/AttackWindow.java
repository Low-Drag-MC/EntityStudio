package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.combat.HitLedger;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries.Contact;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One open attack window</b>: the volumes it swings, swept from where they were last tick to
 * where they are now, and the hits that came of it — design doc 32 §3.1's first layer, and the
 * loop every melee system on Unreal writes by hand in a {@code UAnimNotifyState}'s
 * {@code NotifyTick} ({@code GetSocketTransform} last frame and this, {@code SweepMultiByChannel}
 * between them, a set of actors already hit; doc 32 §1.1).
 *
 * <h2>What it is made of</h2>
 *
 * <ul>
 *   <li>{@link Source}s — where each volume is <i>now</i>, asked every tick. A collider on the
 *       prefab or an inline shape on a bone; the window does not care which.</li>
 *   <li>a {@link Query} — the two questions, a sweep and an overlap, against whatever answers
 *       them: the level's collision world in the game, a script in a unit test.</li>
 *   <li>a {@link HitLedger} — who has been hit and when, so that a body is hit once.</li>
 *   <li>a {@link Sink} — where the {@link Hit}s go.</li>
 * </ul>
 *
 * <h2>The tick</h2>
 *
 * <p>A source is first <b>primed</b>: sampled, and whatever its volume already overlaps is
 * reported at fraction zero — a target standing inside the blade when the window opens is hit at
 * once, as it would be by an overlap test, rather than only if the blade happens to travel. After
 * that, each tick sweeps the volume from the previous sample to the current one and reports what
 * the sweep met, nearest first; with {@code sweep} off it overlaps where it stands instead.
 *
 * <p>⚠️ <b>A fast turn is sub-stepped.</b> A shape cast travels but does not rotate — Unreal's
 * {@code SweepMultiByChannel} has the same shape — and a Minecraft tick is fifty milliseconds, in
 * which a sword swing turns sixty degrees or more. Swept at one rotation the blade's tip cuts a
 * chord across the arc and a target on the arc is missed. So a turn of more than
 * {@link #SUBSTEP_DEGREES} between the two samples is cut into as many casts, positions
 * interpolated and rotations slerped; the ledger makes sure a body met by two of them is one hit.
 *
 * <p>⚠️ Steady state — a tick in which nothing is met — allocates nothing: the samples, the
 * interpolated rotation and the query's own collector are all reused. Hits are rare, and a hit is
 * worth an object.
 */
public final class AttackWindow {

    /** A turn between two samples larger than this is swept in pieces of at most this. */
    public static final float SUBSTEP_DEGREES = 30f;
    /**
     * However fast the turn, no more casts than this per source per tick. Six is a half turn in
     * pieces of thirty degrees, and a half turn is as far apart as two orientations can be: the
     * sweep interpolates the short way round, as the shape's own turn would, so a "359°" swing is
     * a one-degree one. The cap is what keeps a not-a-number out of the loop.
     */
    public static final int MAX_SUBSTEPS = 6;

    /** One volume the window swings: asked every tick where it is. */
    public interface Source {

        /**
         * Where the volume is right now.
         *
         * @return false when it has nowhere honest to be this tick — a bone with no pose, a
         *         collider out of the world; the source is then skipped and primed again when it
         *         comes back
         */
        boolean sample(Sample dest);

        /** The collider this source is, or null for an inline shape. */
        @Nullable
        ColliderComponent collider();

        /** The bone an inline shape hangs on; empty for a collider or a shape on the body. */
        String bone();
    }

    /** One sample of a source: a level position in doubles, a turn, and the shape at world size. */
    public static final class Sample {
        public double x;
        public double y;
        public double z;
        public final Quaternionf rotation = new Quaternionf();
        public final EsShape shape = new EsShape();

        void set(Sample other) {
            x = other.x;
            y = other.y;
            z = other.z;
            rotation.set(other.rotation);
            other.shape.scaled(1f, shape);
        }
    }

    /** The questions, so the window can be driven against anything that answers them. */
    public interface Query {

        /** Everything a shape travelling from one point to another meets, nearest first, cut at the first blocker. */
        List<Contact> cast(EsShape shape, double fromX, double fromY, double fromZ, Quaternionf rotation,
                           double toX, double toY, double toZ);

        /** Everything a shape standing at a point overlaps, as contacts at fraction zero. */
        List<Contact> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation);

        /**
         * The <b>plain</b> bodies the same travel meets — entities with no volume of ours, hit as
         * the box Minecraft gives them ({@link PlainBodies}). Empty when the window was told not to
         * hit them, and empty for an implementation that has no level to ask.
         *
         * <p>Asked with the same two points as {@link #cast}, and with {@code from == to} for a
         * window that does not sweep, so one method covers both.
         */
        default List<PlainBodies.PlainHit> plain(EsShape shape, double fromX, double fromY, double fromZ,
                                                double toX, double toY, double toZ) {
            return List.of();
        }
    }

    /** Where the hits go. */
    @FunctionalInterface
    public interface Sink {
        void onHit(Hit hit);
    }

    /**
     * What every hit of this window says about the attack — fixed when the window opens.
     *
     * @param attacker          whose swing; null for a tree riding nothing
     * @param attackerTree      its tree
     * @param payload           what the author wrote on the window
     * @param name              the window's name
     * @param windowId          the notify's instance id — one per activation
     * @param montageInstanceId which montage play, or 0
     * @param authority         whether this side may act on what it finds
     */
    public record Context(@Nullable Entity attacker, @Nullable PrefabInstance attackerTree,
                          HitPayload payload, String name, int windowId, int montageInstanceId,
                          boolean authority) {
    }

    /** One source and where it was last sampled. */
    private static final class Tracked {
        final Source source;
        final Sample previous = new Sample();
        boolean primed;

        Tracked(Source source) {
            this.source = source;
        }
    }

    private final List<Tracked> sources;
    private final Query query;
    private final Sink sink;
    private final Context context;
    private final boolean sweep;
    private final float reHitSeconds;
    private final int maxHits;

    private final HitLedger ledger = new HitLedger();
    private final Sample current = new Sample();
    private final Quaternionf stepRotation = new Quaternionf();

    /**
     * @param sweep        sweep each source from its last sample to this one; off overlaps in place
     * @param reHitSeconds {@code 0} hits each target once per window; above that, again after this
     *                     much window time — see {@link HitLedger#admit}
     * @param maxHits      {@code 0} for no cap
     */
    public AttackWindow(List<? extends Source> sources, Query query, Sink sink, Context context,
                        boolean sweep, float reHitSeconds, int maxHits) {
        this.sources = new ArrayList<>(sources.size());
        for (Source source : sources) {
            this.sources.add(new Tracked(source));
        }
        this.query = query;
        this.sink = sink;
        this.context = context;
        this.sweep = sweep;
        this.reHitSeconds = Math.max(0f, reHitSeconds);
        this.maxHits = Math.max(0, maxHits);
    }

    /** Unreal's {@code NotifyBegin}: an empty ledger, and every source primed where it stands. */
    public void begin() {
        ledger.reset();
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            tracked.primed = false;
            prime(tracked);
        }
    }

    /** Unreal's {@code NotifyTick}: {@code seconds} of window time, and one sweep per source. */
    public void tick(float seconds) {
        ledger.advance(seconds);
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            if (capped()) {
                return;
            }
            if (!tracked.primed) {
                prime(tracked);
                continue;
            }
            if (!tracked.source.sample(current)) {
                // gone this tick: whatever it does next starts from where it reappears, not from
                // where it was before it vanished — a joint that lost its pose for a tick would
                // otherwise sweep from a stale place
                tracked.primed = false;
                continue;
            }
            if (sweep) {
                sweep(tracked);
                reportPlain(query.plain(current.shape, tracked.previous.x, tracked.previous.y,
                        tracked.previous.z, current.x, current.y, current.z), tracked);
            } else {
                report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation),
                        tracked, 0f, 1f);
                reportPlain(query.plain(current.shape, current.x, current.y, current.z,
                        current.x, current.y, current.z), tracked);
            }
            tracked.previous.set(current);
        }
    }

    /**
     * <b>One sweep between two points the caller chose</b>, through this window's own ledger and
     * sink — what a script that drives the pipeline itself uses ({@code Attack Sweep}), where the
     * two ends are pins rather than two consecutive ticks.
     *
     * <p>Each source is still asked where it is, for its <b>shape and its turn</b>; only the two
     * positions come from the caller. Needs no {@link #begin()} — and a caller that wants "what the
     * volume is touching right now" wants exactly {@link #begin()} instead, which is an overlap.
     */
    public void sweepBetween(double fromX, double fromY, double fromZ,
                             double toX, double toY, double toZ) {
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            if (capped()) {
                return;
            }
            if (!tracked.source.sample(current)) {
                continue;
            }
            Sample from = tracked.previous;
            from.set(current);   // the shape and the turn, which are the volume's own
            from.x = fromX;
            from.y = fromY;
            from.z = fromZ;
            current.x = toX;
            current.y = toY;
            current.z = toZ;
            tracked.primed = true;
            sweep(tracked);
            reportPlain(query.plain(current.shape, fromX, fromY, fromZ, toX, toY, toZ), tracked);
            from.set(current);
        }
    }

    /** How many hits so far. */
    /** What a drawing is handed for each volume this window is swinging. */
    public interface VolumeView {

        /** The shape at world size, where it was last sampled, turned as it was turned. */
        void volume(EsShape shape, double x, double y, double z, Quaternionf rotation);
    }

    /**
     * <b>Every volume this window is swinging, where it last was</b> — what F3+B and the editor draw.
     *
     * <p>⚠️ <b>The last sample, deliberately, and never a fresh one.</b> This is called from the render
     * thread; sampling a source means asking a collider where it is in the collision world and a bone
     * where the pose put it, and doing that off the game thread is how a debug view comes to be the
     * reason a body's transform is torn. A frame-old outline is the honest cost.
     *
     * <p>Unprimed sources are skipped: a source that has never been sampled has nowhere to be drawn,
     * which is the same reason the sweep skips it.
     */
    public void eachVolume(VolumeView out) {
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            if (tracked.primed) {
                Sample at = tracked.previous;
                out.volume(at.shape, at.x, at.y, at.z, at.rotation);
            }
        }
    }

    public int hits() {
        return ledger.hits();
    }

    /** Seconds of window time so far, by the steps handed to {@link #tick}. */
    public float elapsed() {
        return ledger.now();
    }

    public Context context() {
        return context;
    }

    private boolean capped() {
        return maxHits > 0 && ledger.hits() >= maxHits;
    }

    private void prime(Tracked tracked) {
        if (!tracked.source.sample(current)) {
            return;
        }
        tracked.previous.set(current);
        tracked.primed = true;
        report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation),
                tracked, 0f, 1f);
        reportPlain(query.plain(current.shape, current.x, current.y, current.z,
                current.x, current.y, current.z), tracked);
    }

    private void sweep(Tracked tracked) {
        Sample from = tracked.previous;
        // ⚠️ A volume that has not moved is overlapped where it stands, never swept. Two reasons,
        // and the first one alone would be enough: a cast of zero length has no direction, and the
        // backend divides by it. It happens on every window's first tick — the dispatcher delivers
        // BEGIN and TICK in one call, so the tick sweeps from the sample the begin just took — and
        // on every tick of a blade held still. The second is that it is also the right answer: what
        // a standing volume touches is an overlap, which is what a re-hit interval wants to keep
        // finding.
        if (!moved(from, current)) {
            report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation),
                    tracked, 0f, 1f);
            return;
        }
        int steps = substeps(from.rotation, current.rotation);
        float width = 1f / steps;
        for (int k = 0; k < steps && !capped(); k++) {
            double t0 = (double) k / steps;
            double t1 = (double) (k + 1) / steps;
            from.rotation.slerp(current.rotation, (float) t0, stepRotation);
            report(query.cast(current.shape,
                            lerp(from.x, current.x, t0), lerp(from.y, current.y, t0), lerp(from.z, current.z, t0),
                            stepRotation,
                            lerp(from.x, current.x, t1), lerp(from.y, current.y, t1), lerp(from.z, current.z, t1)),
                    tracked, k * width, width);
        }
    }

    /**
     * Whether there is a segment to sweep at all: a tenth of a millimetre, which is far below
     * anything a hit can turn on and far above the wobble of a matrix recomposed every tick.
     */
    private static boolean moved(Sample from, Sample to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        return dx * dx + dy * dy + dz * dz > 1.0E-8;
    }

    /** How many casts a turn from {@code a} to {@code b} takes — see the class note. */
    static int substeps(Quaternionf a, Quaternionf b) {
        float dot = Math.min(1f, Math.abs(a.dot(b)));
        double degrees = Math.toDegrees(2.0 * Math.acos(dot));
        int steps = (int) Math.ceil(degrees / SUBSTEP_DEGREES - 1.0E-4);
        return Math.max(1, Math.min(MAX_SUBSTEPS, steps));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /**
     * Turns what a query met into hits, through the ledger.
     *
     * @param fractionOffset where along the tick's whole sweep this query started
     * @param fractionScale  how much of it this query covered
     */
    private void report(List<Contact> contacts, Tracked tracked, float fractionOffset, float fractionScale) {
        for (int i = 0; i < contacts.size(); i++) {
            Contact contact = contacts.get(i);
            // the target is the body; a volume on a tree riding nothing is its own target
            Object target = contact.entity() != null ? contact.entity() : contact.collider();
            boolean first = !ledger.hasHit(target);
            if (!ledger.admit(target, reHitSeconds, maxHits)) {
                continue;
            }
            sink.onHit(new Hit(context.attacker(), context.attackerTree(),
                    tracked.source.collider(), tracked.source.bone(),
                    contact.entity(), contact.collider(),
                    contact.point(), contact.normal(),
                    fractionOffset + contact.fraction() * fractionScale, contact.blocking(),
                    context.payload(), context.name(), context.windowId(), context.montageInstanceId(),
                    first, context.authority()));
        }
    }

    /**
     * The same for the plain bodies of a tick — a cow, a zombie — which have no part and cannot
     * block.
     *
     * <p>⚠️ <b>After the volumes, not before.</b> The ledger hits a body once, so whichever pass
     * reaches it first is the one that decides what the hit says; the precise answer is worth more
     * than the approximate one. In practice they never compete — a body that declares volumes is
     * left out of the plain pass entirely ({@link PlainBodies}) — and the order is what makes that
     * true rather than something to rely on.
     */
    private void reportPlain(List<PlainBodies.PlainHit> hits, Tracked tracked) {
        for (int i = 0; i < hits.size(); i++) {
            PlainBodies.PlainHit hit = hits.get(i);
            boolean first = !ledger.hasHit(hit.entity());
            if (!ledger.admit(hit.entity(), reHitSeconds, maxHits)) {
                continue;
            }
            sink.onHit(new Hit(context.attacker(), context.attackerTree(),
                    tracked.source.collider(), tracked.source.bone(),
                    hit.entity(), null, hit.point(), hit.normal(), hit.fraction(), false,
                    context.payload(), context.name(), context.windowId(), context.montageInstanceId(),
                    first, context.authority()));
        }
    }
}
