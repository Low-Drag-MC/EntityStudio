package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * <b>A ray or a travelling shape</b> — Unreal's {@code LineTrace} and {@code Sweep} families
 * (doc 41 §5.1, §5.3). Made by {@link Collision#trace} and {@link Collision#sweep}.
 *
 * <p>Three questions, as in Unreal:
 * <ul>
 *   <li>{@link #test()} — does anything block it;</li>
 *   <li>{@link #single()} — the first thing that blocks it; overlaps are not answers;</li>
 *   <li>{@link #multi()} — everything it met in order, <b>up to and including the first thing that
 *       blocks it</b>; at the same time, an overlap comes before a block.</li>
 * </ul>
 * An object-type query is Unreal's: every hit counts as blocking, and multi returns them all.
 */
public final class TraceQuery extends CollisionQuery<TraceQuery> {

    /** What a ray asks the volumes it starts inside with. */
    private static final EsShape POINT = EsShape.sphere(1.0E-4f);

    @Nullable
    private final EsShape shape;
    private final Quaternionf rotation;
    private final Vec3 from;
    private final Vec3 to;
    @Nullable
    private final ColliderComponent myVolume;

    TraceQuery(Level level, @Nullable EsShape shape, Quaternionf rotation, Vec3 from, Vec3 to,
               @Nullable ColliderComponent myVolume) {
        super(level);
        this.shape = shape;
        this.rotation = new Quaternionf(rotation);
        this.from = from;
        this.to = to;
        this.myVolume = myVolume;
    }

    /** Whether anything blocks the way. Drawn, when asked to, as {@link #single()} is. */
    public boolean test() {
        return single() != null;
    }

    /** The first thing that blocks the way, or null. */
    @Nullable
    public HitResult single() {
        HitResult blocking = HitResult.firstBlocking(collect(new ArrayList<>(4)));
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
        if (mode != Mode.OBJECT_TYPES) {
            for (int i = 0; i < out.size(); i++) {
                if (out.get(i).blocking()) {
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

    private void draw(List<HitResult> hits, boolean multi) {
        if (debugType != DrawDebugTrace.NONE) {
            CollisionDebug.drawTrace(level, shape, rotation, from, to, hits, multi, debugType, drawTime, traceColor,
                    traceHitColor);
        }
        if (CollisionDebug.drawsTag(traceTag)) {
            CollisionDebug.drawTaggedTrace(level, shape, rotation, from, to, hits);
        }
    }

    /** Everything along the way, sorted, not yet cut. */
    private List<HitResult> collect(List<HitResult> out) {
        if (level == null) {
            return out;   // a volume on a tree riding nothing — an editor preview has no world to ask
        }
        if (volumes) {
            collectVolumes(out);
        }
        if (bodies) {
            collectBodies(out);
        }
        collectBlocks(out);
        out.sort(ORDER);
        return out;
    }

    private static final Comparator<HitResult> ORDER = (a, b) -> {
        int byTime = Float.compare(a.time(), b.time());
        if (byTime != 0) {
            return byTime;
        }
        return Boolean.compare(a.blocking(), b.blocking());   // an overlap before a block at the same time
    };

    private void collectVolumes(List<HitResult> out) {
        CollisionWorld collisionWorld = CollisionWorld.existing(level);
        if (collisionWorld == null) {
            return;
        }
        long category = backendCategory();
        long mask = backendMask();
        // What the query starts inside is Unreal's initial overlap: at time zero, starting penetrating —
        // for a ray always, since only a sweep's filter discards one (CollisionQueryFilterCallback.cpp:
        // 211–219), and for a sweep unless told not to find them, when it is left out altogether.
        boolean reportInitial = shape == null || findInitialOverlaps;
        List<ColliderComponent> initial = new ArrayList<>(0);
        for (Object owner : collisionWorld.overlap(shape == null ? POINT : shape, from.x, from.y, from.z, rotation,
                category, mask)) {
            if (!(owner instanceof ColliderComponent volume) || volume == myVolume || !volumeTakesPart(volume)) {
                continue;
            }
            ChannelResponse response = agree(volume.objectType(), volume.responses());
            if (response == ChannelResponse.IGNORE) {
                continue;
            }
            initial.add(volume);
            if (reportInitial) {
                out.add(initialOverlap(volume, response == ChannelResponse.BLOCK));
            }
        }
        double length = from.distanceTo(to);
        if (length < 1.0E-7) {
            return;
        }
        collisionWorld.castAll(shape, from.x, from.y, from.z, rotation, to.x, to.y, to.z, category, mask,
                (owner, point, normal, fraction) -> {
                    if (!(owner instanceof ColliderComponent volume) || volume == myVolume
                            || initial.contains(volume) || !volumeTakesPart(volume)) {
                        return false;
                    }
                    ChannelResponse response = agree(volume.objectType(), volume.responses());
                    if (response != ChannelResponse.IGNORE) {
                        Vec3 location = lerp(fraction);
                        Vec3 impact = collisionWorld.absolute(point);
                        Vector3f surface = surfaceOf(volume, normal);
                        out.add(new HitResult(volume.host(), volume, null, null, volume.objectType(),
                                location, impact, towards(impact, location, surface), surface,
                                fraction, fraction * length, from, to, response == ChannelResponse.BLOCK, false,
                                myVolume));
                    }
                    return false;   // never stop the traversal: the tree's order is not the ray's
                });
    }

    /**
     * One volume the query starts inside. A ray's is Unreal's: met where it starts, facing back along it
     * ({@code CollisionConversions.cpp:378–421}); a sweep's is met at the volume's middle, facing out of it
     * — where Unreal would use the penetration's own direction, which Box3D's overlap does not report.
     */
    private HitResult initialOverlap(ColliderComponent volume, boolean blocking) {
        Vec3 impact = shape == null ? from : volume.worldPositionAbsolute();
        Vector3f normal = shape == null ? backwards() : away(from, impact);
        return new HitResult(volume.host(), volume, null, null, volume.objectType(), from, impact, normal,
                new Vector3f(normal), 0f, 0.0, from, to, blocking, true, myVolume);
    }

    private void collectBodies(List<HitResult> out) {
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
            float time = (float) (double) when.get();
            if (time == 0f && shape != null && !findInitialOverlaps) {
                continue;
            }
            Vec3 location = lerp(time);
            Vec3 impact = time == 0f ? location : clamp(location, box);
            Vector3f surface = time == 0f ? shape == null ? backwards() : away(location, box.getCenter())
                    : boxFace(box, impact, location);
            out.add(new HitResult(entity, null, null, null, profile.objectType(), location, impact,
                    towards(impact, location, surface), surface, time, from.distanceTo(location), from, to,
                    response == ChannelResponse.BLOCK, time == 0f, myVolume));
        }
    }

    /** Blocks, along the centre line — exact for a ray, the centre's path for a sweep (doc 41 §16.1 #7). */
    private void collectBlocks(List<HitResult> out) {
        ChannelResponse response = worldResponse();
        if (response == ChannelResponse.IGNORE || from.distanceToSqr(to) < 1.0E-14) {
            return;
        }
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK
                || hit.isInside() && shape != null && !findInitialOverlaps) {
            return;
        }
        Vec3 at = hit.getLocation();
        double length = from.distanceTo(to);
        float time = (float) Math.min(1.0, from.distanceTo(at) / length);
        Vector3f normal = new Vector3f(hit.getDirection().step());
        out.add(new HitResult(null, null, hit.getBlockPos(), hit.getDirection(), CollisionChannels.WORLD_ID,
                at, at, normal, time, from.distanceTo(at), from, to, response == ChannelResponse.BLOCK,
                hit.isInside(), myVolume));
    }

    private Vec3 lerp(double t) {
        return new Vec3(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t, from.z + (to.z - from.z) * t);
    }

    private static Vec3 clamp(Vec3 p, AABB box) {
        return new Vec3(Math.max(box.minX, Math.min(box.maxX, p.x)), Math.max(box.minY, Math.min(box.maxY, p.y)),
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
        Vector3f way = back.transform(new Vector3f((float) (to.x - from.x), (float) (to.y - from.y),
                (float) (to.z - from.z)));
        return turn.transform(Narrowphase.opposingFace(back.transform(new Vector3f(contact)), way.x, way.y, way.z));
    }

    /**
     * Unreal's {@code ImpactNormal} on a body's box: the face the query ran into, of those the contact leans
     * out of — from the surface to the shape's middle for a sweep, the faces the point is on for a ray.
     */
    private Vector3f boxFace(AABB box, Vec3 impact, Vec3 location) {
        Vector3f contact = new Vector3f((float) (location.x - impact.x), (float) (location.y - impact.y),
                (float) (location.z - impact.z));
        if (contact.lengthSquared() < 1.0E-12f) {
            contact = Narrowphase.facesAt(box, impact.x, impact.y, impact.z);
        }
        Vector3f face = Narrowphase.opposingFace(contact, to.x - from.x, to.y - from.y, to.z - from.z);
        return face.lengthSquared() > 1.0E-12f ? face.normalize() : away(location, box.getCenter());
    }

    /**
     * Unreal's {@code Normal} for a sweep: from the contact towards the travelling shape's middle. A ray
     * has no middle apart from its contact, and gets {@code surface}, as Unreal gives it the impact normal.
     */
    private static Vector3f towards(Vec3 impact, Vec3 location, Vector3f surface) {
        Vector3f toward = new Vector3f((float) (location.x - impact.x), (float) (location.y - impact.y),
                (float) (location.z - impact.z));
        return toward.lengthSquared() > 1.0E-12f ? toward.normalize() : toward.set(surface);
    }

    /** Back along the query, Unreal's normal for a ray that starts inside; straight up for one of no length. */
    private Vector3f backwards() {
        Vector3f back = new Vector3f((float) (from.x - to.x), (float) (from.y - to.y), (float) (from.z - to.z));
        return back.lengthSquared() > 1.0E-12f ? back.normalize() : back.set(0f, 1f, 0f);
    }

    /** From {@code there} back towards {@code here}; straight up when they coincide. */
    private static Vector3f away(Vec3 here, Vec3 there) {
        Vector3f normal = new Vector3f((float) (here.x - there.x), (float) (here.y - there.y),
                (float) (here.z - there.z));
        return normal.lengthSquared() > 1.0E-12f ? normal.normalize() : normal.set(0f, 1f, 0f);
    }
}
