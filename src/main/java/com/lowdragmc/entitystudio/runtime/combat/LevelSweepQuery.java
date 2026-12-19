package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQuery;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.collision.Narrowphase;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * {@link AttackWindow.Query} against a level — the collision layer ({@link Collision}) asked as the attack's channel
 * (doc 41 §7.3): whoever answers {@code es:attack} is a candidate, a shield that blocks it cuts the sweep, a wall that
 * blocks it cuts the sweep, and an entity with live hurt boxes is met by them rather than by its box.
 */
public final class LevelSweepQuery implements AttackWindow.Query {

    private final Level level;
    private final String channel;
    private final String[] onlyObjectTypes;

    @Nullable
    private final AttackExclusion exclude;

    private final List<HitResult> hits = new ArrayList<>(4);
    private final List<HitResult> walls = new ArrayList<>(1);
    private final List<OverlapResult> overlaps = new ArrayList<>(4);

    @Nullable
    private ColliderComponent source;

    /**
     * @param channel         what the swing asks as — the swung volume's object type, {@code es:attack}
     * @param onlyObjectTypes the object types it may hit; empty for everything that answers the channel
     */
    public LevelSweepQuery(
            Level level, String channel, List<String> onlyObjectTypes, @Nullable AttackExclusion exclude) {
        this.level = level;
        this.channel = channel;
        this.onlyObjectTypes = onlyObjectTypes.toArray(String[]::new);
        this.exclude = exclude;
    }

    @Override
    public List<HitResult> cast(
            EsShape shape,
            double fromX,
            double fromY,
            double fromZ,
            Quaternionf rotation,
            double toX,
            double toY,
            double toZ) {
        Vec3 from = new Vec3(fromX, fromY, fromZ);
        Vec3 to = new Vec3(toX, toY, toZ);
        // a crate the blade's shape meets is struck, and stops nothing: as a wall, it stops only the blade's middle
        List<HitResult> met = filtered(Collision.sweep(level, shape, rotation, from, to))
                .world(false)
                .physicsBodiesBlock(false)
                .multi(hits);
        // The blocks — and crates — along the blade's middle only (doc 41 §16.1 #7, doc 56 §19.8), not against its
        // shape as a sweep meets them: a blade skimming the floor, or a crate at the feet, is not stopped by it, only
        // one whose middle goes into it — what keeps a blade reaching past its middle from cutting through a wall is
        // the sight rule
        for (HitResult wall : filtered(Collision.trace(level, from, to))
                .bodies(false)
                .volumes(false)
                .multi(walls)) {
            int at = 0;
            while (at < met.size() && met.get(at).time() <= wall.time()) {
                at++;
            }
            met.add(at, wall);
        }
        // Cut at the first blocker, one the blade starts inside included. Unreal's multi sweep goes on past what it
        // starts inside (TraceQuery's class note) — and a blade that begins a tick inside a raised shield or a wall is
        // stopped by it: nothing behind either is hit
        for (int i = 0; i < met.size(); i++) {
            HitResult each = met.get(i);
            if (each.startPenetrating()) {
                met.set(i, onSurface(each, from));
            }
            if (each.blocking()) {
                met.subList(i + 1, met.size()).clear();
                break;
            }
        }
        return met;
    }

    @Override
    public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
        hits.clear();
        Vec3 at = new Vec3(x, y, z);
        for (OverlapResult found : filtered(Collision.overlap(level, shape, rotation, at))
                .world(false)
                .multi(overlaps)) {
            Entity entity = found.entity();
            Vec3 point = found.volume() != null
                    ? found.volume().worldPositionAbsolute()
                    : entity != null
                            ? centreOf(entity.getBoundingBox())
                            : found.physicsBody() != null ? found.physicsBody().position() : at;
            // back at the blade, as a sweep's normal faces: from it, a push along the reversed normal pulled a crate in
            Vector3f normal = new Vector3f((float) (x - point.x), (float) (y - point.y), (float) (z - point.z));
            if (normal.lengthSquared() > 1.0E-12f) {
                normal.normalize();
            } else {
                normal.set(0f, 1f, 0f);
            }
            if (found.physicsBody() == null && (found.volume() != null || entity != null)) {
                Vector3d surface = new Vector3d();
                if (surfaceOf(found.volume(), entity, at, surface, normal)) {
                    point = new Vec3(surface.x, surface.y, surface.z);
                }
            }
            hits.add(new HitResult(
                    entity,
                    found.volume(),
                    found.blockPos(),
                    null,
                    found.objectType(),
                    at,
                    point,
                    normal,
                    new Vector3f(normal),
                    0f,
                    0.0,
                    at,
                    at,
                    found.blocking(),
                    true,
                    null,
                    found.physicsBody()));
        }
        return hits;
    }

    @Override
    public void asking(@Nullable ColliderComponent source) {
        this.source = source;
    }

    @Override
    public boolean rigidBodyBetween(Vec3 from, Vec3 to) {
        double length = from.distanceTo(to);
        if (length < 1.0E-6) {
            return false;
        }
        for (HitResult met : filtered(Collision.trace(level, from, to))
                .world(false)
                .bodies(false)
                .volumes(false)
                .multi(walls)) {
            if (met.isPhysicsBody() && met.blocking() && met.distance() < length - LineOfSight.SLACK) {
                return true;
            }
        }
        return false;
    }

    private <Q extends CollisionQuery<Q>> Q filtered(Q query) {
        // the attacker is not simply ignored: whether it is hit is the exclusion's to say (Hit Self)
        query.byChannel(channel.isEmpty() ? CollisionChannels.ATTACK_ID : channel);
        if (exclude != null) {
            query.filter(entity -> !exclude.excludes(entity));
        }
        if (onlyObjectTypes.length > 0) {
            query.onlyObjectTypes(onlyObjectTypes);
        }
        return source == null ? query : source.ignoringWhatItIgnores(query);
    }

    private static Vec3 centreOf(AABB box) {
        return box.getCenter();
    }

    /**
     * Where a target the blade starts inside is met: on its surface, at the point of it nearest the blade's middle,
     * facing out there — so a spark set to play at the hit plays on the target's skin on the blade's side, not at its
     * middle (what the collision layer has for a volume or an entity's box it overlaps, Box3D's overlap reporting no
     * contact) nor out in the air at the blade's middle (what it has for a sweep starting inside a box). A rigid body
     * keeps what it was met at.
     *
     * @implNote Unreal's initial overlap has no contact either, and reports the sweep's start as its ImpactPoint.
     */
    private static HitResult onSurface(HitResult met, Vec3 blade) {
        if (met.physicsBody() != null || (met.volume() == null && met.entity() == null)) {
            return met;
        }
        Vector3d surface = new Vector3d();
        Vector3f normal = new Vector3f();
        if (!surfaceOf(met.volume(), met.entity(), blade, surface, normal)) {
            return met;
        }
        return new HitResult(
                met.entity(),
                met.volume(),
                met.blockPos(),
                met.face(),
                met.objectType(),
                met.location(),
                new Vec3(surface.x, surface.y, surface.z),
                normal,
                new Vector3f(normal),
                met.time(),
                met.distance(),
                met.traceStart(),
                met.traceEnd(),
                met.blocking(),
                met.startPenetrating(),
                met.myVolume(),
                null);
    }

    /** The volume's surface nearest {@code blade}, or the entity's box's: into {@code surface} and {@code normal}. */
    private static boolean surfaceOf(
            @Nullable ColliderComponent volume,
            @Nullable Entity entity,
            Vec3 blade,
            Vector3d surface,
            Vector3f normal) {
        if (volume != null) {
            Vec3 centre = volume.worldPositionAbsolute();
            return Narrowphase.nearestSurface(
                    volume.worldShape(new EsShape()),
                    volume.worldRotation(),
                    centre.x,
                    centre.y,
                    centre.z,
                    blade.x,
                    blade.y,
                    blade.z,
                    surface,
                    normal);
        }
        if (entity == null) {
            return false;
        }
        Narrowphase.nearestSurface(entity.getBoundingBox(), blade.x, blade.y, blade.z, surface, normal);
        return true;
    }
}
