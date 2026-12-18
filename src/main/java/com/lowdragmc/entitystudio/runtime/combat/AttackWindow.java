package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.combat.HitLedger;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One open attack window: the volumes it swings, swept from where they were last tick to where they are now, and the
 * hits that came of it — doc 32 §3.1's first layer, and the loop every melee system on Unreal writes by hand in a
 * {@code UAnimNotifyState}'s {@code NotifyTick} ({@code GetSocketTransform} last frame and this,
 * {@code SweepMultiByChannel} between them, a set of actors already hit; doc 32 §1.1).
 *
 * <p>Made of:
 *
 * <ul>
 *   <li>{@link Source}s — where each volume is now, asked every tick. A collider on the prefab or an inline shape on a
 *       bone; the window does not care which.</li>
 *   <li>a {@link Query} — the two questions, a sweep and an overlap, against whatever answers them: the level's
 *       collision world in the game, a script in a unit test.</li>
 *   <li>a {@link HitLedger} — who has been hit and when, so that a body is hit once.</li>
 *   <li>a {@link Sink} — where the {@link Hit}s go.</li>
 * </ul>
 *
 * <p>A source is first primed: sampled, and whatever its volume already overlaps is reported at fraction zero — a
 * target standing inside the blade when the window opens is hit at once, as it would be by an overlap test, rather than
 * only if the blade happens to travel. After that, each tick sweeps the volume from the previous sample to the current
 * one and reports what the sweep met, nearest first; with {@code sweep} off it overlaps where it stands instead.
 *
 * <p>A fast turn is sub-stepped. A shape cast travels but does not rotate — Unreal's {@code SweepMultiByChannel} has
 * the same shape — and a Minecraft tick is fifty milliseconds, in which a sword swing turns sixty degrees or more.
 * Swept at one rotation the blade's tip cuts a chord across the arc and a target on the arc is missed. So a turn of
 * more than {@link #SUBSTEP_DEGREES} between the two samples is cut into as many casts, positions interpolated and
 * rotations slerped; the ledger makes sure a body met by two of them is one hit.
 *
 * <p>And the pieces follow the pose ({@link AttackRules#followPose}, on by default): positions interpolated in a
 * straight line put every piece on the chord, and a blade swung about the shoulder is not on the chord — measured on a
 * war art, in one tick the blade turned 150° and the chord passed a quarter of a block from the body's middle while
 * the blade itself went round a block out, through the man the sweep missed. So a source that is carried by a pose
 * says where it was between its two samples ({@link Source#sampleBetween}, {@link PoseFollow}), and the same pieces
 * are cast between those places instead.
 *
 * <p>The window's own state is reused from tick to tick — the samples, the interpolated rotation and the query's
 * collector. The casts themselves are the query layer's and allocate a little each (the query, its two ends, what it
 * met); a hit is worth an object.
 *
 * <p>Reported hits: for a body a player steers, a window on a montage that player's client predicted also lands what
 * that player sees (doc 32 §10): the client's copy sweeps as above and {@link #forwardTo forwards} what it lands to be
 * sent up; the server's copy {@link #takeReports takes them} and {@link #admit admits} each one it can bear out —
 * Unreal's target data the same way round, the client producing it by default
 * ({@code ShouldProduceTargetDataOnServer} off) and the server waiting for it ({@code UAbilityTask_WaitTargetData}).
 *
 * <p>The server's copy still sweeps, where Unreal's server takes the client's data alone, and a report and its own
 * sweep go through one ledger. The steering client cannot always sweep: in first person nothing draws its body, so
 * nothing poses it, and its blade stays where the last frame left it — a window that only took reports would cut
 * nothing there that the server's own copy cut before.
 */
public final class AttackWindow {

    /** A turn between two samples larger than this is swept in pieces of at most this. */
    public static final float SUBSTEP_DEGREES = 30f;
    /**
     * However fast the turn, no more casts than this per source per tick. Six is a half turn in pieces of thirty
     * degrees, and a half turn is as far apart as two orientations can be: the sweep interpolates the short way round,
     * as the shape's own turn would, so a "359°" swing is a one-degree one. The cap is what keeps a not-a-number out of
     * the loop.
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

        /**
         * Where the volume was {@code alpha} of the way from its last sample but one to its last, following what
         * carries it — a posed joint's chain turning part of the way — rather than the straight line between the two
         * ({@link AttackRules#followPose}). Only the place and the turn are written; the shape is the caller's.
         *
         * @return false when it cannot say — nothing posing it, or the two samples not of one chain — and the sweep
         *         goes straight
         */
        default boolean sampleBetween(float alpha, Sample dest) {
            return false;
        }

        /**
         * Told once by the window it swings for whether that window follows the pose — a source that keeps what
         * {@link #sampleBetween} needs need not keep it for a window that will never ask.
         */
        default void followPose(boolean on) {}

        /**
         * The pose that moves it — a joint's, or the one an inline shape's bone is of — or null for a source no pose
         * moves. While the window holds it, the server poses whatever poses that ({@link #hold()}).
         */
        @Nullable
        default IPoseSource pose() {
            return null;
        }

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

    /**
     * The questions, so the window can be driven against anything that answers them — the level's
     * collision layer in the game ({@link LevelSweepQuery}), a script in a unit test. Both answer in
     * {@link HitResult}s: volumes, bodies and blocks alike (doc 41 §5).
     */
    public interface Query {

        /** Everything a shape travelling from one point to another meets, nearest first, cut at the first blocker. */
        List<HitResult> cast(
                EsShape shape,
                double fromX,
                double fromY,
                double fromZ,
                Quaternionf rotation,
                double toX,
                double toY,
                double toZ);

        /** Everything a shape standing at a point overlaps, at time zero; nothing is cut. */
        List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation);

        /**
         * The source the next casts are for — a volume's {@code ignoreWhenOverlapping} is left out of
         * them, as Unreal leaves a component's ignored actors out of its moves; null for an inline shape.
         */
        default void asking(@Nullable ColliderComponent source) {}

        /** Whether a rigid body that stops the swing stands between two points, short of the second. */
        default boolean rigidBodyBetween(Vec3 from, Vec3 to) {
            return false;
        }
    }

    /** Where the hits go. */
    @FunctionalInterface
    public interface Sink {
        void onHit(Hit hit);
    }

    /**
     * Told every hit this window lands, with which of its sources met it — what the steering client sends up as a
     * {@link Report} (doc 32 §10). After the {@link Sink}.
     */
    @FunctionalInterface
    public interface Forward {
        void hit(Hit hit, int source);
    }

    /**
     * A hit the attacker's own client met and reported (doc 32 §10) — Unreal's
     * {@code FGameplayAbilityTargetData_SingleTargetHit} as a client sends it: what was met, its entity and volume
     * already looked up on this side, plus which of the window's sources met it and how far through that tick's sweep.
     */
    public record Report(int source, HitResult result, float fraction) {}

    /** What {@link #admit} made of a report. */
    public enum Verdict {
        /** It landed: the sink has it. */
        LANDED,
        /** Nothing this side sees bears it out — or the ledger has had its fill of the target; dropped. */
        REFUSED,
        /**
         * Further from the attacker than its volumes have reached on this side yet: the window may still swing
         * that far, so a caller holding the report may ask again after a later tick.
         */
        OUT_OF_REACH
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
    private final AttackInfo info;
    private final boolean sweep;
    private final boolean followPose;
    private final float reHitSeconds;
    private final int maxHits;
    private final boolean lineOfSight;
    /** Where the line of sight is drawn from, when not the attacker's eyes — a sweep's own start. */
    @Nullable
    private Vec3 sightFrom;
    /** Volumes this window made for itself and must take away again — a Shape's. */
    private final List<ColliderComponent> owned = new ArrayList<>(0);

    private final HitLedger ledger = new HitLedger();
    private final Sample current = new Sample();
    private final Quaternionf stepRotation = new Quaternionf();

    /** Told every hit landed here — see {@link #forwardTo}. */
    @Nullable
    private Forward forward;
    /** This side lands what is reported as well as what it sweeps — see {@link #takeReports}. */
    private boolean takesReports;
    /** The furthest any volume has been from the attacker's position so far, its own size included, blocks. */
    private double reach;
    /** The sphere a report is looked for on this side in — see {@link #admit}. */
    private final EsShape around = EsShape.sphere(1f);

    private static final Quaternionf UPRIGHT = new Quaternionf();

    /**
     * @param rules {@link AttackRules#sweep} each source from its last sample to this one, or overlap in
     *              place; {@link AttackRules#reHitSeconds} and {@link AttackRules#maxHits} the ledger's
     *              — see {@link HitLedger#admit}; {@link AttackRules#lineOfSight} the wall check. The
     *              query has already taken what it reads (the object types and who is left out).
     */
    public AttackWindow(List<? extends Source> sources, Query query, Sink sink, AttackInfo info, AttackRules rules) {
        this.sources = new ArrayList<>(sources.size());
        for (Source source : sources) {
            this.sources.add(new Tracked(source));
        }
        this.query = query;
        this.sink = sink;
        this.info = info;
        this.sweep = rules.sweep;
        this.followPose = rules.followPose;
        for (Source source : sources) {
            source.followPose(followPose);
        }
        this.reHitSeconds = Math.max(0f, rules.reHitSeconds);
        this.maxHits = Math.max(0, rules.maxHits);
        this.lineOfSight = rules.lineOfSight;
    }

    /**
     * Hands this window a volume it made for itself — a Shape's (doc 41 §7.2) — to keep placed and
     * reporting every tick it is open, and to take out of the world when it closes.
     */
    public void own(ColliderComponent volume) {
        owned.add(volume);
    }

    /**
     * This side lands the steering client's reports too (doc 32 §10) — the server's half of Unreal's client-produced
     * target data, {@code SetWaitingOnRemotePlayerData}: {@link #admit} lets through what it can bear out, and it
     * measures how far its volumes reach ({@link #reach}) to hold reports against. It goes on sweeping its own copy —
     * see the class note. Before {@link #begin()}.
     */
    public void takeReports() {
        takesReports = true;
    }

    /** Whether this window lands reports as well — {@link #takeReports}. */
    public boolean takesReports() {
        return takesReports;
    }

    /** Tells {@code forward} of every hit this window lands from now on — {@link Forward}; null for no one. */
    public void forwardTo(@Nullable Forward forward) {
        this.forward = forward;
    }

    /** Who is told of every hit landed here — {@link #forwardTo}; null for no one. */
    @Nullable
    public Forward forward() {
        return forward;
    }

    /**
     * The furthest any of the volumes has been from the attacker's position since the window opened, their own size
     * included, blocks — as this side has sampled them. Zero before the first sample, and for a window with no
     * attacker.
     */
    public double reach() {
        return reach;
    }

    /**
     * A hit the steering client reported, checked against this side (doc 32 §10.4). Unreal takes a client's target
     * data as it comes — its {@code ServerSetReplicatedTargetData_Validate} only rejects an empty entry — and a
     * client's word is all a hit then needs. This asks of it, in this order, so a client cannot land a blow its window
     * could not have dealt:
     * <ol>
     *   <li>in reach: the point is no further from the attacker than its volumes have reached here, plus
     *       {@code tolerance}, plus five ticks of the attacker's speed — the ticks the server's copy of a body a client
     *       steers runs behind it (doc 32 §10.1 measured up to four). Not refused for it but
     *       {@link Verdict#OUT_OF_REACH}: the volumes may swing further yet, and the body catch up;</li>
     *   <li>the target is there: this side's own query — the window's object type, who it leaves out, the only types
     *       it may cut — finds the same body within {@code tolerance} of the reported point, plus five ticks of the
     *       target's own speed, since the client draws a body it watches a few frames behind this side
     *       ({@code ProxyTimeline}). The part and whether it blocks are what this side finds: the volume reported if it
     *       is among them, else one that blocks as the report says;</li>
     *   <li>in sight, under {@link AttackRules#lineOfSight}, from where this side has the attacker;</li>
     *   <li>{@link AttackReportEvent}: nobody on the bus refuses it;</li>
     *   <li>the ledger admits it — the one this side's own sweep goes through: once per body, the re-hit interval, the
     *       cap (a window already at its cap refuses before anything else is asked). A body this side's sweep already
     *       struck is not struck again by its report.</li>
     * </ol>
     * The point, the normals and the fraction are the client's — where the blow was seen to land — but only as far as
     * they are numbers that can be: a normal that is not a unit vector is this side's own, the fraction is held to
     * {@code [0, 1]}, and the trace is drawn again here, from the attacker's eyes to the point. Nothing else the client
     * wrote reaches the hit.
     *
     * <p>Not refused for the window being closed: a report about a window this side has already closed is the ordinary
     * case, since this side's copy of the animation runs ahead of the body it is on. Whoever holds the reports decides
     * how late is too late.
     */
    public Verdict admit(Report report, float tolerance) {
        if (!takesReports || capped() || report.source() < 0 || report.source() >= sources.size()) {
            return Verdict.REFUSED;
        }
        HitResult said = report.result();
        Object target = targetOf(said);
        if (target == null || said.isBlock()) {
            return Verdict.REFUSED;
        }
        Tracked tracked = sources.get(report.source());
        Vec3 point = said.impactPoint();
        double slack = Math.max(EsShape.MIN_RADIUS, tolerance);
        // the reach first: it is arithmetic, and a report held for it is asked again every tick
        Entity attacker = info.attacker();
        if (attacker != null) {
            double far = Math.sqrt(
                    sq(point.x - attacker.getX()) + sq(point.y - attacker.getY()) + sq(point.z - attacker.getZ()));
            if (far > reach + slack + travelPerTick(attacker) * BEHIND_TICKS) {
                return Verdict.OUT_OF_REACH;
            }
        }
        // and the target as far again as it went in those ticks: the client drew it as this side had it a few frames
        // ago — every body it only watches is drawn on a timeline that runs behind (ProxyTimeline) — so a body that
        // was moving is that much further on here. A margin rather than a look back at where it was, as decided for
        // doc 32 §10 (Unreal has neither)
        Entity struck = target instanceof Entity entity ? entity : null;
        around.radius = (float) (slack + (struck == null ? 0.0 : MovementComponent.travelOver(struck, BEHIND_TICKS)));
        query.asking(tracked.source.collider());
        HitResult found = sameTarget(query.overlap(around, point.x, point.y, point.z, UPRIGHT), target, said);
        if (found == null) {
            return Verdict.REFUSED;
        }
        // a client wrote every number here: only the point was checked, so the rest is either a number that can be or
        // this side's own — a normal that is not a direction would turn a cue, a trace that is not a line would be a
        // knock back's way
        Vec3 from = attacker != null ? attacker.getEyePosition() : point;
        HitResult result = new HitResult(
                found.entity(),
                found.volume(),
                null,
                null,
                found.objectType(),
                point,
                point,
                direction(said.normal(), found.normal()),
                direction(said.impactNormal(), found.impactNormal()),
                unit(said.time()),
                from.distanceTo(point),
                from,
                point,
                found.blocking(),
                found.startPenetrating(),
                tracked.source.collider());
        if (lineOfSight && !seen(result)) {
            return Verdict.REFUSED;
        }
        // nor a crate between where this side last had the blade and the point: a crate the client does not have —
        // one nobody synced is the server's alone — let its report cut through what this side's own sweep stops at
        if (tracked.primed
                && query.rigidBodyBetween(
                        new Vec3(tracked.previous.x, tracked.previous.y, tracked.previous.z), point)) {
            return Verdict.REFUSED;
        }
        Hit hit = new Hit(
                result,
                info,
                tracked.source.collider(),
                tracked.source.bone(),
                unit(report.fraction()),
                !ledger.hasHit(target),
                true);
        if (attacker != null) {
            // the server's own say, Unreal's OnReplicatedTargetDataReceived — and only in a world: a window with no
            // attacker is a test's, with no bus behind it
            AttackReportEvent event = new AttackReportEvent(this, hit);
            BodyEvents.post(event);
            if (event.isCanceled()) {
                return Verdict.REFUSED;
            }
        }
        if (!ledger.admit(target, reHitSeconds, maxHits)) {
            return Verdict.REFUSED;
        }
        sink.onHit(hit);
        return Verdict.LANDED;
    }

    /**
     * How many ticks of the attacker's speed a reported point may lie beyond the reach, for a body the server runs
     * behind its client — doc 32 §10.1 measured the server's animation up to four ticks ahead of the body its moves
     * carry, and one more is the tick the report spent on the wire.
     */
    static final int BEHIND_TICKS = 5;

    /** {@code said} when it is a direction — finite, of about unit length — else {@code ours}. */
    private static Vector3f direction(Vector3f said, Vector3f ours) {
        float length = said.length();
        return Float.isFinite(length) && Math.abs(length - 1f) < 0.01f ? new Vector3f(said) : new Vector3f(ours);
    }

    /** Held to {@code [0, 1]}; not a number is zero. */
    private static float unit(float value) {
        return Float.isFinite(value) ? Math.max(0f, Math.min(1f, value)) : 0f;
    }

    /**
     * What this side's query met of {@code target}: the volume {@code said} names when it is among them, else one that
     * blocks as {@code said} does, else the first; null when it met none of it.
     */
    @Nullable
    private static HitResult sameTarget(List<HitResult> met, Object target, HitResult said) {
        HitResult first = null;
        HitResult alike = null;
        for (int i = 0; i < met.size(); i++) {
            HitResult each = met.get(i);
            if (each.isBlock() || targetOf(each) != target) {
                continue;
            }
            if (said.volume() != null && each.volume() == said.volume()) {
                return each;
            }
            if (first == null) {
                first = each;
            }
            if (alike == null && each.blocking() == said.blocking()) {
                alike = each;
            }
        }
        return alike != null ? alike : first;
    }

    private static double sq(double value) {
        return value * value;
    }

    /**
     * How far the attacker goes in a tick, blocks: its movement's own velocity when one drives it — what a dash's
     * root motion is carrying it at — else the entity's motion.
     */
    private static double travelPerTick(Entity attacker) {
        MovementComponent mover = ESEntityRuntime.drivingMover(attacker);
        if (mover != null) {
            return mover.velocity(new Vector3f()).length() / 20.0;
        }
        return attacker.getDeltaMovement().length();
    }

    /** Widens {@link #reach} by where a sample has a volume. */
    private void measure(Sample sample) {
        Entity attacker = info.attacker();
        if (attacker == null) {
            return;
        }
        double far = Math.sqrt(sq(sample.x - attacker.getX())
                        + sq(sample.y - attacker.getY())
                        + sq(sample.z - attacker.getZ()))
                + sample.shape.boundingRadius();
        if (far > reach) {
            reach = far;
        }
    }

    /**
     * Unreal's {@code NotifyBegin}: an empty ledger, every volume it swings borrowed on (doc 41 §7.1 — a blade is lit
     * exactly while a window swings it), and every source primed where it stands.
     */
    public void begin() {
        ledger.reset();
        hold();
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            tracked.primed = false;
            prime(tracked);
        }
    }

    /**
     * Borrows the switch of every volume this window swings (doc 41 §4.3) — what {@link #begin()} does first; a caller
     * that sweeps with {@link #sweepBetween} and never begins calls it itself.
     *
     * <p>And holds the server posing whatever moves them ({@link AnimationBlueprintComponent#requestServerPose}): a
     * blade on a hand is somewhere on the server only while the body is posed there, and a body set never to pose would
     * otherwise swing nothing — and every hit its player's client reported would be refused for a blade the server
     * never saw move. Asked here, the first sample already finds this tick's pose.
     */
    public void hold() {
        releaseLeases();
        for (int i = 0; i < sources.size(); i++) {
            AttackWindow.Source source = sources.get(i).source;
            ColliderComponent volume = source.collider();
            if (volume != null) {
                leases.add(volume.lease());
            }
            AnimationBlueprintComponent poser = AnimationBlueprintComponent.serverPoserOf(source.pose());
            if (poser != null && !posers.contains(poser)) {
                posers.add(poser);
                poseHolds.add(poser.requestServerPose());
            }
        }
    }

    /**
     * Unreal's {@code NotifyEnd}: gives back every switch this window borrowed, and takes the volumes it made for
     * itself out of the world. Harmless to call twice, and the owner must call it on every way a window ends — an
     * interrupted montage included.
     */
    public void close() {
        closed = true;
        releaseLeases();
        for (int i = 0; i < owned.size(); i++) {
            owned.get(i).discard();
        }
        owned.clear();
    }

    /**
     * Set by {@link #close()}, and checked wherever a window does something: a listener told of one of its hits — or
     * of its own volume's overlap — can close it from inside its own tick (a recoil that plays another montage, a body
     * that leaves the world), and the rest of that tick must neither report more hits nor bring back a volume it has
     * just discarded.
     */
    private boolean closed;

    /** Whether {@link #close()} was called — a closed window swings nothing. */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Takes the volumes this window made for itself out of the world until its next tick places them again — for an
     * attacker its level stopped tracking without removing it, which does not tick
     * ({@link ColliderComponent#leaveWorld}).
     */
    public void leaveWorld() {
        for (int i = 0; i < owned.size(); i++) {
            owned.get(i).leaveWorld();
        }
    }

    private void releaseLeases() {
        for (int i = 0; i < leases.size(); i++) {
            leases.get(i).close();
        }
        leases.clear();
        for (int i = 0; i < poseHolds.size(); i++) {
            poseHolds.get(i).close();
        }
        poseHolds.clear();
        posers.clear();
    }

    private final List<CollisionLease> leases = new ArrayList<>(1);
    /** The blueprints held posing on the server for this window, one hold each — see {@link #hold()}. */
    private final List<AnimationBlueprintComponent> posers = new ArrayList<>(1);

    private final List<Subscription> poseHolds = new ArrayList<>(1);

    /** Unreal's {@code NotifyTick}: {@code seconds} of window time, and one sweep per source. */
    public void tick(float seconds) {
        if (closed) {
            return;
        }
        // the window's own volumes first: placed where their bone is now, and reporting overlaps like any volume of
        // the prefab — nothing else ticks them
        for (int i = 0; i < owned.size() && !closed; i++) {
            owned.get(i).updateTick(seconds);
        }
        ledger.advance(seconds);
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            if (closed || capped()) {
                return;
            }
            if (!tracked.primed) {
                prime(tracked);
                continue;
            }
            if (!tracked.source.sample(current)) {
                // gone this tick: whatever it does next starts from where it reappears, not from where it was before
                // it vanished — a joint that lost its pose for a tick would otherwise sweep from a stale place
                tracked.primed = false;
                continue;
            }
            if (takesReports) {
                measure(current);
            }
            query.asking(tracked.source.collider());
            if (sweep) {
                sweep(tracked);
            } else {
                report(
                        query.overlap(current.shape, current.x, current.y, current.z, current.rotation),
                        tracked,
                        0f,
                        1f);
            }
            tracked.previous.set(current);
        }
    }

    /**
     * One sweep between two points the caller chose, through this window's own ledger and sink — what a script that
     * drives the pipeline itself uses ({@code Attack Sweep}), where the two ends are pins rather than two consecutive
     * ticks.
     *
     * <p>Each source is still asked where it is, for its shape and its turn; only the two positions come from the
     * caller. Needs no {@link #begin()} — and a caller that wants "what the volume is touching right now" wants exactly
     * {@link #begin()} instead, which is an overlap.
     */
    public void sweepBetween(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        // seen from where the sweep starts rather than from the attacker's eyes: a thrust or a projectile's step is
        // aimed from its own start, which may be nowhere near the attacker's head
        sightFrom = new Vec3(fromX, fromY, fromZ);
        for (int i = 0; i < sources.size(); i++) {
            Tracked tracked = sources.get(i);
            if (closed || capped()) {
                return;
            }
            if (!tracked.source.sample(current)) {
                continue;
            }
            query.asking(tracked.source.collider());
            Sample from = tracked.previous;
            from.set(current); // the shape and the turn, which are the volume's own
            from.x = fromX;
            from.y = fromY;
            from.z = fromZ;
            current.x = toX;
            current.y = toY;
            current.z = toZ;
            tracked.primed = true;
            sweep(tracked);
            from.set(current);
        }
    }

    /** What a drawing is handed for each volume this window is swinging. */
    public interface VolumeView {

        /** The shape at world size, where it was last sampled, turned as it was turned. */
        void volume(EsShape shape, double x, double y, double z, Quaternionf rotation);
    }

    /**
     * Every volume this window is swinging, where it last was — what F3+B and the editor draw.
     *
     * <p>The last sample, deliberately, never a fresh one. This is called from the render thread; sampling a source
     * means asking a collider where it is in the collision world and a bone where the pose put it, and doing that off
     * the game thread is how a debug view comes to tear a body's transform. A frame-old outline is the honest cost.
     *
     * <p>Unprimed sources are skipped: a source never sampled has nowhere to be drawn, the same reason the sweep skips
     * it.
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

    /** How many hits so far. */
    public int hits() {
        return ledger.hits();
    }

    /** Seconds of window time so far, by the steps handed to {@link #tick}. */
    public float elapsed() {
        return ledger.now();
    }

    public AttackInfo info() {
        return info;
    }

    private boolean capped() {
        return maxHits > 0 && ledger.hits() >= maxHits;
    }

    private void prime(Tracked tracked) {
        if (closed || !tracked.source.sample(current)) {
            return;
        }
        query.asking(tracked.source.collider());
        tracked.previous.set(current);
        tracked.primed = true;
        if (takesReports) {
            measure(current);
        }
        report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation), tracked, 0f, 1f);
    }

    private void sweep(Tracked tracked) {
        Sample from = tracked.previous;
        // A volume that has not moved is overlapped where it stands, never swept, for two reasons, the first enough on
        // its own. A cast of zero length has no direction, and the backend divides by it; that happens on every
        // window's first tick — the dispatcher delivers BEGIN and TICK in one call, so the tick sweeps from the sample
        // the begin just took — and on every tick of a blade held still. And it is the right answer: what a standing
        // volume touches is an overlap, which is what a re-hit interval wants to keep finding.
        if (!moved(from, current)) {
            report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation), tracked, 0f, 1f);
            return;
        }
        if (followPose && sweepAlongThePose(tracked)) {
            return;
        }
        int steps = substeps(from.rotation, current.rotation);
        float width = 1f / steps;
        for (int k = 0; k < steps && !capped() && !closed; k++) {
            double t0 = (double) k / steps;
            double t1 = (double) (k + 1) / steps;
            from.rotation.slerp(current.rotation, (float) t0, stepRotation);
            report(
                    query.cast(
                            current.shape,
                            lerp(from.x, current.x, t0),
                            lerp(from.y, current.y, t0),
                            lerp(from.z, current.z, t0),
                            stepRotation,
                            lerp(from.x, current.x, t1),
                            lerp(from.y, current.y, t1),
                            lerp(from.z, current.z, t1)),
                    tracked,
                    k * width,
                    width);
        }
    }

    /**
     * The sweep in pieces that follow the pose ({@link AttackRules#followPose}): the volume asked where it was part of
     * the way between its two samples ({@link Source#sampleBetween}), and each piece cast from one of those places to
     * the next — short chords on the arc the swing drew, where the straight sweep's pieces all lie on the one long
     * chord through the body. Exactly as many pieces as the straight sweep ({@link #substeps}): the casts are the cost,
     * and this spends the same ones — it only puts them where the blade was. A turn that takes one piece is swept
     * straight either way.
     *
     * <p>Checked against both samples it runs between, place and turn: a source whose in-between does not start where
     * the sweep's last sample was and end where this one is — two captures that are not those two, a matrix whose turn
     * cannot be read back off it — is not followed, and the sweep goes straight.
     *
     * <p>Each joint turns the short way round between two ticks, as a slerp does: one that turned more than half a turn
     * in a tick is followed round the wrong side. A swing does not; a spin might.
     *
     * @return false when the source cannot say, and nothing was cast
     */
    private boolean sweepAlongThePose(Tracked tracked) {
        Sample from = tracked.previous;
        int steps = substeps(from.rotation, current.rotation);
        if (steps <= 1) {
            return false;
        }
        Source source = tracked.source;
        if (!source.sampleBetween(1f, pieceEnd)
                || !samePlace(pieceEnd, current)
                || !source.sampleBetween(0f, pieceStart)
                || !samePlace(pieceStart, from)) {
            return false;
        }
        float width = 1f / steps;
        placeOf(from, pieceStart);
        for (int k = 0; k < steps && !capped() && !closed; k++) {
            Sample end = current;
            if (k + 1 < steps) {
                if (!source.sampleBetween((float) (k + 1) / steps, pieceEnd)) {
                    placeOf(current, pieceEnd);
                }
                end = pieceEnd;
            }
            report(
                    query.cast(
                            current.shape,
                            pieceStart.x,
                            pieceStart.y,
                            pieceStart.z,
                            pieceStart.rotation,
                            end.x,
                            end.y,
                            end.z),
                    tracked,
                    k * width,
                    width);
            placeOf(end, pieceStart);
        }
        return true;
    }

    /** Within a centimetre, and turned within about a degree — {@code |dot| > cos(0.5°)}. */
    private static boolean samePlace(Sample a, Sample b) {
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        double dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz < 1.0E-4 && Math.abs(a.rotation.dot(b.rotation)) > 0.99996f;
    }

    private static void placeOf(Sample from, Sample to) {
        to.x = from.x;
        to.y = from.y;
        to.z = from.z;
        to.rotation.set(from.rotation);
    }

    private final Sample pieceStart = new Sample();
    private final Sample pieceEnd = new Sample();

    /**
     * Whether there is a segment to sweep at all: a tenth of a millimetre, far below anything a hit can turn on and far
     * above the wobble of a matrix recomposed every tick.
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
    private void report(List<HitResult> results, Tracked tracked, float fractionOffset, float fractionScale) {
        for (int i = 0; i < results.size() && !closed; i++) {
            HitResult result = results.get(i);
            if (result.isBlock()) {
                continue; // a wall stops the sweep (the query cut the list there) and is nobody to hit
            }
            Object target = targetOf(result);
            if (target == null) {
                continue;
            }
            result = shieldIfAsSoon(results, i, target);
            // before the ledger: a body behind a wall this tick is not hit, and may be hit next tick when the blade
            // comes round the corner
            if (lineOfSight && !seen(result)) {
                continue;
            }
            boolean first = !ledger.hasHit(target);
            if (!ledger.admit(target, reHitSeconds, maxHits)) {
                continue;
            }
            Hit hit = new Hit(
                    result,
                    info,
                    tracked.source.collider(),
                    tracked.source.bone(),
                    fractionOffset + result.time() * fractionScale,
                    first);
            sink.onHit(hit);
            if (forward != null && !closed) {
                forward.hit(hit, sources.indexOf(tracked));
            }
        }
    }

    /**
     * The part of one target this query's hit on it counts as — the first met, unless one of the target's parts that
     * blocks (a shield) was met no later: then the blow landed on the shield.
     *
     * <p>Only the first result per target is admitted to the ledger, and at one instant the query puts an overlap
     * before a block — so without this a blade meeting a guard's chest and shield together, or starting inside both,
     * was "not blocked" or "blocked" by nothing but the order the parts came back in. A shield at the same instant as
     * the chest is in front of it.
     */
    private static HitResult shieldIfAsSoon(List<HitResult> results, int first, Object target) {
        HitResult earliest = results.get(first);
        if (earliest.blocking()) {
            return earliest;
        }
        for (int j = first + 1; j < results.size(); j++) {
            HitResult other = results.get(j);
            if (other.time() > earliest.time() + 1.0E-6f) {
                break;
            }
            if (targetOf(other) == target && other.blocking()) {
                return other;
            }
        }
        return earliest;
    }

    /**
     * Who a result counts against in the ledger: the entity — the one a vanilla part belongs to, so a blade through a
     * dragon's head and neck is one hit on the dragon and not one per part — or, for a volume on a tree riding nothing,
     * the volume itself; a crate, itself.
     */
    @Nullable
    private static Object targetOf(HitResult result) {
        Entity entity = Body.ownerOf(result.entity());
        // a crate is hit as itself: the hit is the script's to act on (doc 56 §19.4 #1)
        return entity != null ? entity : result.volume() != null ? result.volume() : result.physicsBody();
    }

    /**
     * Whether the attacker could see what it struck ({@link AttackRules#lineOfSight}): a block or anything else that
     * hides from sight ({@link LineOfSight}) between the eyes — or a sweep's own start — and the point struck makes it
     * no hit, unless the body struck is in plain view anyway.
     * Minecraft's melee has the same rule, and without it a blade reaching past its centre line cuts through walls.
     *
     * <p>The body's centre as well as the point, because the point is not always somewhere an eye could be: a blade
     * already overlapping a body is reported at its own centre, and a swing into the ground puts that under the floor —
     * the pig standing in front of the attacker is still seen.
     */
    private boolean seen(HitResult result) {
        Entity attacker = info.attacker();
        if (attacker == null) {
            return true;
        }
        Vec3 from = sightFrom != null ? sightFrom : attacker.getEyePosition();
        // what was struck does not hide itself: a blade starting inside a crate reports its middle
        PhysicsBody struck = result.physicsBody();
        Entity body = result.entity();
        if (LineOfSight.clear(attacker.level(), from, result.impactPoint(), attacker, body, struck)) {
            return true;
        }
        Vec3 centre = body != null
                ? body.getBoundingBox().getCenter()
                : result.volume() != null
                        ? result.volume().worldPositionAbsolute()
                        : struck != null ? struck.position() : null;
        return centre != null && LineOfSight.clear(attacker.level(), from, centre, attacker, body, struck);
    }
}
