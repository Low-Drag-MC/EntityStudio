package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A ray or a travelling shape — Unreal's {@code LineTrace} and {@code Sweep} families (doc 41 §5.1, §5.3). Made by
 * {@link Collision#trace} and {@link Collision#sweep}.
 *
 * <p>Three questions, as in Unreal:
 * <ul>
 *   <li>{@link #test()}: does anything block it;</li>
 *   <li>{@link #single()}: the first thing that blocks it; overlaps are not answers;</li>
 *   <li>{@link #multi()}: everything it met in order, up to and including the first thing that blocks it; at the same
 *       time, an overlap comes before a block.</li>
 * </ul>
 * An object-type query is Unreal's: every hit counts as blocking, and multi returns them all.
 *
 * <p>What the query starts inside is Unreal's initial overlaps, at time zero and starting penetrating, and the three
 * questions treat them as Unreal's do, because there a ray is asked with its pre-filter only and a sweep's multi and
 * test with its post-filter too ({@code TSQTraits::GetQueryFlags},
 * {@code FCollisionQueryFilterCallback::PostFilterImp}):
 * <ul>
 *   <li>a ray meets them like anything else: one that blocks is the answer, and ends a multi;</li>
 *   <li>a sweep's single meets them too, and {@link #findInitialOverlaps} does not change that;</li>
 *   <li>a sweep's multi reports them (blocking ones as blocking) and goes on past them to the first block it runs
 *       into; {@link #findInitialOverlaps findInitialOverlaps(false)} leaves them out;</li>
 *   <li>a sweep's test does not count them: only what it runs into blocks it.</li>
 * </ul>
 * A ray of no length meets nothing, as Unreal traces none ({@code TSceneCastCommonImpWithRetryRequest}); a sweep of no
 * length is an overlap.
 */
public final class TraceQuery extends CollisionQuery<TraceQuery> {

    /** What a ray asks the volumes it starts inside with. */
    private static final EsShape POINT = EsShape.sphere(1.0E-4f);
    /** Shorter than this, in blocks, a trace has no length. */
    private static final double NO_LENGTH = 1.0E-7;

    @Nullable
    private final EsShape shape;

    private final Quaternionf rotation;
    private final Vec3 from;
    private final Vec3 to;

    @Nullable
    private final ColliderComponent myVolume;

    TraceQuery(
            Level level,
            @Nullable EsShape shape,
            Quaternionf rotation,
            Vec3 from,
            Vec3 to,
            @Nullable ColliderComponent myVolume) {
        super(level);
        // a copy only when a number is not a size — a pin handed a negative half extent in
        this.shape = shape == null || shape.isSized() ? shape : shape.scaled(1f, new EsShape());
        this.rotation = new Quaternionf(rotation);
        this.from = from;
        this.to = to;
        this.myVolume = myVolume;
    }

    @Override
    @Nullable
    protected ColliderComponent asker() {
        return myVolume;
    }

    private boolean startsOutside;

    /**
     * Leaves out everything the trace starts inside — volumes, bodies and blocks, a ray's as well as a sweep's. Ours:
     * Unreal has only {@link #findInitialOverlaps}, which a ray ignores. It is what vanilla's thrown things do, whose
     * test only ever clips ({@code VanillaHits.nearest}).
     */
    public TraceQuery ignoreWhatItStartsIn() {
        this.startsOutside = true;
        return this;
    }

    /** Whether anything blocks the way — for a sweep, not what it starts inside (see the class note). */
    public boolean test() {
        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), shape != null);
        if (drawsDebug()) {
            draw(blocking == null ? List.of() : List.of(blocking), false);
        }
        return blocking != null;
    }

    /** The first thing that blocks the way, or null — what the query starts inside included. */
    @Nullable
    public HitResult single() {
        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), false);
        if (drawsDebug()) {
            draw(blocking == null ? List.of() : List.of(blocking), false);
        }
        return blocking;
    }

    /** Everything met, nearest first, up to and including the first blocker. */
    public List<HitResult> multi() {
        return multi(new ArrayList<>(4));
    }

    /** {@link #multi()} into the caller's list, which is cleared first. */
    public List<HitResult> multi(List<HitResult> out) {
        out.clear();
        collect(out);
        boolean sweep = shape != null;
        if (sweep && !findInitialOverlaps) {
            out.removeIf(HitResult::startPenetrating);
        }
        if (mode != Mode.OBJECT_TYPES) {
            for (int i = 0; i < out.size(); i++) {
                HitResult hit = out.get(i);
                if (hit.blocking() && !(sweep && hit.startPenetrating())) {
                    out.subList(i + 1, out.size()).clear();
                    break;
                }
            }
        }
        if (drawsDebug()) {
            draw(out, true);
        }
        return out;
    }

    /** The first blocking hit — leaving out what the query starts inside when {@code notInitial}. */
    @Nullable
    private static HitResult firstBlocking(List<HitResult> hits, boolean notInitial) {
        for (HitResult each : hits) {
            if (each.blocking() && !(notInitial && each.startPenetrating())) {
                return each;
            }
        }
        return null;
    }

    private void draw(List<HitResult> hits, boolean multi) {
        if (debugType != DrawDebugTrace.NONE) {
            CollisionDebug.drawTrace(
                    level, shape, rotation, from, to, hits, multi, debugType, drawTime, traceColor, traceHitColor);
        }
        if (CollisionDebug.drawsTag(traceTag)) {
            CollisionDebug.drawTaggedTrace(level, shape, rotation, from, to, hits);
        }
    }

    /** Everything along the way, what it starts inside included, sorted, not yet cut. */
    private List<HitResult> collect(List<HitResult> out) {
        if (level == null || findsNothing() || !finite(from) || !finite(to)) {
            return out; // an editor preview has no world to ask; nowhere and a name nothing registered meet nothing
        }
        double length = from.distanceTo(to);
        if (shape == null && length < NO_LENGTH) {
            return out;
        }
        if (volumes || physicsBodies) {
            collectVolumes(out, length);
        }
        if (bodies) {
            collectBodies(out, length);
        }
        collectBlocks(out, length);
        if (startsOutside) {
            out.removeIf(HitResult::startPenetrating);
        }
        out.sort(ORDER);
        return out;
    }

    private static final Comparator<HitResult> ORDER = (a, b) -> {
        int byTime = Float.compare(a.time(), b.time());
        if (byTime != 0) {
            return byTime;
        }
        return Boolean.compare(a.blocking(), b.blocking()); // an overlap before a block at the same time
    };

    /** One volume or rigid body the cast met, as the backend reported it — judged only once the cast has returned. */
    private record Met(Object owner, Vec3 point, Vector3f normal, float fraction) {}

    private void collectVolumes(List<HitResult> out, double length) {
        ChannelResponse bodies = physicsBodyResponse();
        long category = backendCategory();
        long mask = backendMaskAsked(bodies);
        CollisionWorld collisionWorld =
                mask == 0L ? null : CollisionWorld.forQuery(level, bodies != ChannelResponse.IGNORE);
        if (collisionWorld == null) {
            return;
        }
        List<Object> initial = new ArrayList<>(0);
        for (Object owner : collisionWorld.overlap(
                shape == null ? POINT : shape, from.x, from.y, from.z, rotation, category, mask)) {
            if (owner instanceof PhysicsBody body) {
                initial.add(body);
                out.add(initialOverlap(body, bodies == ChannelResponse.BLOCK));
                continue;
            }
            if (!(owner instanceof ColliderComponent volume) || volume == myVolume || !volumeTakesPart(volume)) {
                continue;
            }
            ChannelResponse response = agree(volume.objectType(), volume.responses());
            if (response == ChannelResponse.IGNORE) {
                continue;
            }
            initial.add(volume);
            out.add(initialOverlap(volume, response == ChannelResponse.BLOCK));
        }
        if (length < NO_LENGTH) {
            return;
        }
        // Gathered raw and judged after the cast has returned. Judging runs the filter, which is anybody's code: a line
        // of sight asked from inside it re-aimed the backend's one cast callback, and every volume after the first went
        // missing from this cast
        List<Met> met = new ArrayList<>(2);
        collisionWorld.castAll(
                shape,
                from.x,
                from.y,
                from.z,
                rotation,
                to.x,
                to.y,
                to.z,
                category,
                mask,
                (owner, point, normal, fraction) -> {
                    // a rigid body of several shapes is met once, where the cast first meets it
                    if (owner instanceof ColliderComponent volume && volume != myVolume
                            || owner instanceof PhysicsBody body && met.stream().noneMatch(m -> m.owner() == body)) {
                        met.add(new Met(owner, new Vec3(point.x, point.y, point.z), new Vector3f(normal), fraction));
                    }
                    return false; // every volume is judged once the cast is done
                });
        for (Met each : met) {
            if (initial.contains(each.owner())) {
                continue;
            }
            ColliderComponent volume = each.owner() instanceof ColliderComponent part ? part : null;
            ChannelResponse response = volume == null
                    ? bodies
                    : volumeTakesPart(volume) ? agree(volume.objectType(), volume.responses()) : ChannelResponse.IGNORE;
            if (response == ChannelResponse.IGNORE) {
                continue;
            }
            Vec3 location = lerp(each.fraction());
            Vec3 impact;
            Vector3f normal;
            Vector3f impactNormal;
            if (shape == null) {
                // Unreal's line trace: Location is the ImpactPoint and Normal the ImpactNormal (FHitResult's own
                // docs); the location from the fraction, so that the two are the same point
                impact = location;
                impactNormal = each.normal();
                normal = new Vector3f(impactNormal);
            } else if (volume != null) {
                // a sweep's Normal is the contact's, into the swept shape; its ImpactNormal the face it ran into,
                // worked out for a sphere or a capsule only, as Unreal's FindGeomOpposingNormal does
                impact = each.point();
                normal = each.normal();
                impactNormal = shape.kind == EsShape.Kind.BOX ? new Vector3f(normal) : surfaceOf(volume, normal);
            } else {
                // a rigid body's shape is MineBox3D's, so its face is the one the cast reports
                impact = each.point();
                normal = each.normal();
                impactNormal = new Vector3f(normal);
            }
            boolean blocking = response == ChannelResponse.BLOCK;
            out.add(
                    volume != null
                            ? new HitResult(
                                    volume.host(),
                                    volume,
                                    null,
                                    null,
                                    volume.objectType(),
                                    location,
                                    impact,
                                    normal,
                                    impactNormal,
                                    each.fraction(),
                                    each.fraction() * length,
                                    from,
                                    to,
                                    blocking,
                                    false,
                                    myVolume)
                            : new HitResult(
                                    null,
                                    null,
                                    null,
                                    null,
                                    CollisionChannels.PHYSICS_BODY_ID,
                                    location,
                                    impact,
                                    normal,
                                    impactNormal,
                                    each.fraction(),
                                    each.fraction() * length,
                                    from,
                                    to,
                                    blocking,
                                    false,
                                    myVolume,
                                    (PhysicsBody) each.owner()));
        }
    }

    /** A rigid body the query starts inside: met where it starts — a ray's facing back along it, a sweep's facing out of it. */
    private HitResult initialOverlap(PhysicsBody body, boolean blocking) {
        Vec3 impact = shape == null ? from : body.position();
        Vector3f normal = shape == null ? backwards() : away(from, impact);
        return new HitResult(
                null,
                null,
                null,
                null,
                CollisionChannels.PHYSICS_BODY_ID,
                from,
                impact,
                normal,
                new Vector3f(normal),
                0f,
                0.0,
                from,
                to,
                blocking,
                true,
                myVolume,
                body);
    }

    /**
     * One volume the query starts inside. A ray's is Unreal's ({@code ConvertQueryImpactHit}): met where it starts,
     * facing back along it. A sweep's is met at the volume's middle, facing out of it, where Unreal would use the
     * penetration's own direction, which Box3D's overlap does not report.
     */
    private HitResult initialOverlap(ColliderComponent volume, boolean blocking) {
        Vec3 impact = shape == null ? from : volume.worldPositionAbsolute();
        Vector3f normal = shape == null ? backwards() : away(from, impact);
        return new HitResult(
                volume.host(),
                volume,
                null,
                null,
                volume.objectType(),
                from,
                impact,
                normal,
                new Vector3f(normal),
                0f,
                0.0,
                from,
                to,
                blocking,
                true,
                myVolume);
    }

    private void collectBodies(List<HitResult> out, double length) {
        float grow = shape == null ? 0f : shape.boundingRadius();
        AABB swept = new AABB(from, to).inflate(grow);
        countBodyScan();
        for (Entity entity : level.getEntities((Entity) null, swept, Entity::isAlive)) {
            CollisionProfile profile = bodyProfile(entity);
            if (profile == null) {
                continue;
            }
            ChannelResponse response = agree(profile.objectType(), profile.responses());
            if (response == ChannelResponse.IGNORE) {
                continue;
            }
            AABB box = entity.getBoundingBox();
            Optional<Double> when = Narrowphase.sweep(shape, rotation, from, to, box);
            if (when.isEmpty()) {
                continue;
            }
            double exact = when.get();
            boolean initial = exact == 0.0;
            // the location from the time in doubles: narrowed first, a long ray's hit was a block out
            Vec3 location = lerp(exact);
            Vec3 impact = initial ? location : clamp(location, box);
            Vector3f normal;
            Vector3f impactNormal;
            if (initial) {
                normal = shape == null ? backwards() : away(location, box.getCenter());
                impactNormal = new Vector3f(normal);
            } else {
                impactNormal = boxFace(box, impact, location);
                // Unreal's rule as for a volume: a ray's two normals are one, and so are a box's; a sphere's
                // or a capsule's Normal points from the contact into it
                normal = shape == null || shape.kind == EsShape.Kind.BOX
                        ? new Vector3f(impactNormal)
                        : towards(impact, location, impactNormal);
            }
            out.add(new HitResult(
                    entity,
                    null,
                    null,
                    null,
                    profile.objectType(),
                    location,
                    impact,
                    normal,
                    impactNormal,
                    (float) exact,
                    exact * length,
                    from,
                    to,
                    response == ChannelResponse.BLOCK,
                    initial,
                    myVolume));
        }
    }

    /**
     * Blocks — a ray along its line, a sweep with its shape ({@link #sweepBlocks}) — through {@link LoadedBlocks},
     * so a query never loads a chunk and never looks further than {@link LoadedBlocks#MAX_REACH}. The world's own, and
     * each ship's as another body of them: a hit on one names the block where it stands, among the ship's.
     */
    private void collectBlocks(List<HitResult> out, double length) {
        ChannelResponse response = worldResponse();
        if (response == ChannelResponse.IGNORE) {
            return;
        }
        boolean blocking = response == ChannelResponse.BLOCK;
        collectBlocks(out, length, blocking);
        for (ShipLine line : ShipLine.through(level, from, to, shape == null ? 0.0 : shape.boundingRadius())) {
            collectAboard(line, out, length, blocking);
        }
    }

    /** What the query meets of a ship: the same query among the ship's blocks, each answer put back in the world. */
    private void collectAboard(ShipLine line, List<HitResult> out, double length, boolean blocking) {
        Quaternionf turn = new Quaternionf(line.pose().rotation(new Quaterniond()));
        TraceQuery aboard = new TraceQuery(
                level, shape, new Quaternionf(turn).conjugate().mul(rotation), line.from(), line.to(), null);
        List<HitResult> met = new ArrayList<>(1);
        aboard.collectBlocks(met, line.from().distanceTo(line.to()), blocking);
        for (HitResult each : met) {
            double distance = line.before() + each.distance();
            out.add(new HitResult(
                    null,
                    null,
                    each.blockPos(),
                    each.face(),
                    CollisionChannels.WORLD_ID,
                    Ships.toWorld(line.pose(), each.location()),
                    Ships.toWorld(line.pose(), each.impactPoint()),
                    turn.transform(new Vector3f(each.normal())),
                    turn.transform(new Vector3f(each.impactNormal())),
                    length < NO_LENGTH ? 0f : (float) Math.min(1.0, distance / length),
                    distance,
                    from,
                    to,
                    blocking,
                    each.startPenetrating(),
                    myVolume));
        }
    }

    private void collectBlocks(List<HitResult> out, double length, boolean blocking) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        if (shape != null) {
            sweepBlocks(out, length, blocks, blocking);
            return;
        }
        BlockHitResult hit = blocks.clip(from, to);
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return;
        }
        if (hit.isInside()) {
            // started inside it: Unreal's initial overlap — where the trace starts, facing back along it
            out.add(blockInsideAt(hit.getBlockPos(), blocking));
            return;
        }
        Vec3 at = hit.getLocation();
        float time = (float) Math.min(1.0, from.distanceTo(at) / length);
        Vector3f normal = new Vector3f(hit.getDirection().step());
        out.add(new HitResult(
                null,
                null,
                hit.getBlockPos(),
                hit.getDirection(),
                CollisionChannels.WORLD_ID,
                at,
                at,
                normal,
                time,
                from.distanceTo(at),
                from,
                to,
                blocking,
                false,
                myVolume));
    }

    /**
     * Blocks against the travelling shape — Unreal's sweep against static geometry: what the shape starts inside, then
     * the first block its path runs into, by {@link Narrowphase} against each block's collision boxes, as a sweep
     * against a body is. It used to be the centre's path alone (doc 41 §16.1 #7): a sphere dropped onto the floor
     * stopped half under the ground, and one setting off beside a wall never met it.
     *
     * <p>Walked cell by cell along the centre line, testing the blocks within the shape's reach of each (and a cell
     * more, for a fence or a wall standing half a block into the cell above it), and stopped once the centre has
     * left the cell where the first contact was found: nothing met later can have been met sooner.
     */
    private void sweepBlocks(List<HitResult> out, double length, LoadedBlocks blocks, boolean blocking) {
        // what it starts inside, exactly, as an overlap asks it
        AABB startBounds = Narrowphase.bounds(shape, from.x, from.y, from.z);
        for (BlockPos pos : BlockPos.betweenClosed(
                LoadedBlocks.column(startBounds.minX),
                Mth.floor(startBounds.minY),
                LoadedBlocks.column(startBounds.minZ),
                LoadedBlocks.column(startBounds.maxX),
                Mth.floor(startBounds.maxY),
                LoadedBlocks.column(startBounds.maxZ))) {
            for (AABB part : blocks.boxes(pos)) {
                if (Narrowphase.overlaps(shape, rotation, from.x, from.y, from.z, part)) {
                    // and that is all it meets of the blocks. They are one body to a sweep, as Unreal's level geometry
                    // is one mesh: a blade skimming the floor from the start would otherwise run into each block of
                    // the floor in turn, the first cutting the sweep short of everything past it
                    out.add(blockInsideAt(pos.immutable(), blocking));
                    return;
                }
            }
        }
        if (length < NO_LENGTH) {
            return; // a sweep of no length is an overlap
        }
        Vec3 end = length > LoadedBlocks.MAX_REACH
                ? from.add(to.subtract(from).scale(LoadedBlocks.MAX_REACH / length))
                : to;
        double reachable = from.distanceTo(end);
        int reach = Mth.ceil(shape.boundingRadius());
        // Walked only where blocks can be. Above and below the world there are none, and a ground trace's drop of a
        // thousand blocks, tried once per step back towards its caster, walked every one of those cells: aimed at the
        // horizon it held the thread for minutes
        double low = level.getMinBuildHeight() - reach - 1.0;
        double high = level.getMaxBuildHeight() + reach + 1.0;
        double t0 = 0.0;
        double t1 = 1.0;
        if (Math.abs(end.y - from.y) < 1.0E-12) {
            if (from.y < low || from.y > high) {
                return;
            }
        } else {
            double a = (low - from.y) / (end.y - from.y);
            double b = (high - from.y) / (end.y - from.y);
            t0 = Math.max(0.0, Math.min(a, b));
            t1 = Math.min(1.0, Math.max(a, b));
            if (t0 > t1) {
                return;
            }
        }
        Vec3 walkFrom = from.add(end.subtract(from).scale(t0));
        Vec3 walkTo = from.add(end.subtract(from).scale(t1));
        double[] best = {Double.MAX_VALUE};
        BlockPos[] bestPos = {null};
        AABB[] bestBox = {null};
        int[][] last = {null};
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockGetter.traverseBlocks(
                walkFrom,
                walkTo,
                this,
                (query, centre) -> {
                    // the blocks within the shape's reach of this cell, and one more below for a fence or a wall
                    // standing half a block into the cell above it, less those the previous cell already asked about
                    int[] before = last[0];
                    for (int dx = -reach; dx <= reach; dx++) {
                        for (int dy = -reach - 1; dy <= reach; dy++) {
                            for (int dz = -reach; dz <= reach; dz++) {
                                int x = centre.getX() + dx;
                                int y = centre.getY() + dy;
                                int z = centre.getZ() + dz;
                                if (before != null
                                        && Math.abs(x - before[0]) <= reach
                                        && y - before[1] >= -reach - 1
                                        && y - before[1] <= reach
                                        && Math.abs(z - before[2]) <= reach) {
                                    continue;
                                }
                                cursor.set(x, y, z);
                                for (AABB part : blocks.boxes(cursor)) {
                                    Optional<Double> when = Narrowphase.sweep(shape, rotation, from, end, part);
                                    if (when.isPresent() && when.get() > 0.0 && when.get() < best[0]) {
                                        best[0] = when.get();
                                        bestPos[0] = cursor.immutable();
                                        bestBox[0] = part;
                                    }
                                }
                            }
                        }
                    }
                    last[0] = new int[] {centre.getX(), centre.getY(), centre.getZ()};
                    if (bestPos[0] == null) {
                        return null;
                    }
                    // the centre has left this cell after the first contact: nothing met later can have been met sooner
                    double leaves = new AABB(centre)
                            .clip(end, from)
                            .map(point -> 1.0 - end.distanceTo(point) / reachable)
                            .orElse(1.0);
                    return leaves >= best[0] ? Boolean.TRUE : null;
                },
                query -> null);
        if (bestPos[0] == null) {
            return;
        }
        double t = best[0] * reachable / length;
        Vec3 location = lerp(t);
        Vec3 impact = clamp(location, bestBox[0]);
        Vector3f impactNormal = boxFace(bestBox[0], impact, location);
        Vector3f normal =
                shape.kind == EsShape.Kind.BOX ? new Vector3f(impactNormal) : towards(impact, location, impactNormal);
        out.add(new HitResult(
                null,
                null,
                bestPos[0],
                Direction.getNearest(impactNormal.x, impactNormal.y, impactNormal.z),
                CollisionChannels.WORLD_ID,
                location,
                impact,
                normal,
                impactNormal,
                (float) t,
                t * length,
                from,
                to,
                blocking,
                false,
                myVolume));
    }

    private HitResult blockInsideAt(BlockPos pos, boolean blocking) {
        Vector3f normal = backwards();
        return new HitResult(
                null,
                null,
                pos,
                Direction.getNearest(normal.x, normal.y, normal.z),
                CollisionChannels.WORLD_ID,
                from,
                from,
                normal,
                0f,
                0.0,
                from,
                to,
                blocking,
                true,
                myVolume);
    }

    private Vec3 lerp(double t) {
        return new Vec3(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t, from.z + (to.z - from.z) * t);
    }

    private static Vec3 clamp(Vec3 p, AABB box) {
        return new Vec3(
                Math.max(box.minX, Math.min(box.maxX, p.x)),
                Math.max(box.minY, Math.min(box.maxY, p.y)),
                Math.max(box.minZ, Math.min(box.maxZ, p.z)));
    }

    /**
     * Unreal's {@code ImpactNormal} on a volume: for a box, the face the query ran into
     * ({@link Narrowphase#opposingFace}, in the box's own frame); for a sphere or a capsule the contact's own
     * normal, which is the surface's there.
     */
    private Vector3f surfaceOf(ColliderComponent volume, Vector3f contact) {
        if (volume.shape().kind != EsShape.Kind.BOX) {
            return new Vector3f(contact);
        }
        Quaternionf turn = volume.worldRotation();
        Quaternionf back = new Quaternionf(turn).conjugate();
        Vector3f way =
                back.transform(new Vector3f((float) (to.x - from.x), (float) (to.y - from.y), (float) (to.z - from.z)));
        return turn.transform(Narrowphase.opposingFace(back.transform(new Vector3f(contact)), way.x, way.y, way.z));
    }

    /**
     * Unreal's {@code ImpactNormal} on a body's box: the face the query ran into, of those the contact leans
     * out of — from the surface to the shape's middle for a sweep, the faces the point is on for a ray.
     */
    private Vector3f boxFace(AABB box, Vec3 impact, Vec3 location) {
        Vector3f contact = new Vector3f(
                (float) (location.x - impact.x), (float) (location.y - impact.y), (float) (location.z - impact.z));
        if (contact.lengthSquared() < 1.0E-12f) {
            contact = Narrowphase.facesAt(box, impact.x, impact.y, impact.z);
        }
        Vector3f face = Narrowphase.opposingFace(contact, to.x - from.x, to.y - from.y, to.z - from.z);
        return face.lengthSquared() > 1.0E-12f ? face.normalize() : away(location, box.getCenter());
    }

    /** From the contact towards the travelling shape's middle — {@code surface} when the two coincide. */
    private static Vector3f towards(Vec3 impact, Vec3 location, Vector3f surface) {
        Vector3f toward = new Vector3f(
                (float) (location.x - impact.x), (float) (location.y - impact.y), (float) (location.z - impact.z));
        return toward.lengthSquared() > 1.0E-12f ? toward.normalize() : toward.set(surface);
    }

    /** Back along the query, Unreal's normal for a trace that starts inside; straight up for one of no length. */
    private Vector3f backwards() {
        Vector3f back = new Vector3f((float) (from.x - to.x), (float) (from.y - to.y), (float) (from.z - to.z));
        return back.lengthSquared() > 1.0E-12f ? back.normalize() : back.set(0f, 1f, 0f);
    }

    /** From {@code there} back towards {@code here}; straight up when they coincide. */
    private static Vector3f away(Vec3 here, Vec3 there) {
        Vector3f normal =
                new Vector3f((float) (here.x - there.x), (float) (here.y - there.y), (float) (here.z - there.z));
        return normal.lengthSquared() > 1.0E-12f ? normal.normalize() : normal.set(0f, 1f, 0f);
    }
}
