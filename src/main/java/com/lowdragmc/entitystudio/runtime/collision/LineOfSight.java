package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.minebox3d.mc.LevelThreads;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Whether an eye sees a point: no block's collision shape between them — vanilla's
 * {@code LivingEntity.hasLineOfSight}, {@code ClipContext.Block.COLLIDER} without fluids, so glass and leaves hide and
 * water does not. Blocks not loaded are air ({@link LoadedBlocks}). Nor anything that blocks {@code es:visibility} on
 * its table: a collider (a scene's wall; a body's own capsule ignores it) or a rigid body of the level's physics (a
 * crate, doc 56 §19.4 #4). What looks and what is looked at hide nothing — their own colliders, a crate that is part of
 * them — as Unreal's sight trace leaves out the listener and takes a hit on the target for seeing it
 * ({@code UAISense_Sight}, {@code IsTraceConsideredVisible}).
 *
 * <p>One rule for the attack windows' "the attacker could see what it struck" (doc 32 §7), for perception's sight
 * (doc 50 §6), for vanilla's own ({@code LivingEntityMixin}: a zombie choosing a target, a skeleton aiming) and for a
 * vanilla blast's reach ({@code ExplosionMixin}), so a wall that hides a body from one hides it from the others
 * (doc 83 §10, §14).
 */
public final class LineOfSight {

    /**
     * How far short of the point a wall may be and still not count — a body standing against a wall is seen on its own
     * surface, a hair in front of the block's.
     */
    public static final double SLACK = 0.1;

    private LineOfSight() {}

    /** Whether nothing stands between {@code from} and {@code to}, short of the last {@link #SLACK}. */
    public static boolean clear(Level level, Vec3 from, Vec3 to) {
        return clear(level, from, to, null, null, null);
    }

    /** The same, neither {@code looker}, {@code looked} nor the crate {@code lookedBody} hiding it. */
    public static boolean clear(
            Level level,
            Vec3 from,
            Vec3 to,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody) {
        double length = from.distanceTo(to);
        if (length < 1.0E-6) {
            return true;
        }
        BlockHitResult wall = new LoadedBlocks(level).clip(from, to);
        if (wall.getType() == HitResult.Type.BLOCK && from.distanceTo(wall.getLocation()) < length - SLACK) {
            return false;
        }
        return !hiddenBetween(level, from, to, length, looker, looked, lookedBody, SLACK);
    }

    /** What {@link #clear} asks past the blocks: for vanilla's line of sight, which asked its blocks already. */
    public static boolean nothingBetween(
            Level level, Vec3 from, Vec3 to, @Nullable Entity looker, @Nullable Entity looked) {
        return nothingBetween(level, from, to, looker, looked, SLACK);
    }

    /** The same, anything less than {@code slack} short of {@code to} not counting: a blast's rays, to its middle. */
    public static boolean nothingBetween(
            Level level, Vec3 from, Vec3 to, @Nullable Entity looker, @Nullable Entity looked, double slack) {
        double length = from.distanceTo(to);
        return length < 1.0E-6 || !hiddenBetween(level, from, to, length, looker, looked, null, slack);
    }

    /**
     * Whether anything that hides from sight, other than {@code looker} and {@code looked}, stands in {@code box}: what
     * a caller asking many rays inside one box asks first. In a level with no physics the roofs' chunks answer it
     * ({@link WeatherRoofs#anyIn}: the same colliders); otherwise, or near a roof, one overlap of the box.
     */
    public static boolean mayHide(Level level, AABB box, @Nullable Entity looker, @Nullable Entity looked) {
        boolean crates = cratesHide();
        if (!WeatherRoofs.anyIn(level, box)
                && !(crates && CollisionWorld.backend().hasRigidBodies(level))) {
            return false;
        }
        if (!LevelThreads.isLevelThread(level)) {
            return false;
        }
        CollisionWorld world = CollisionWorld.forQuery(level, crates);
        if (world == null) {
            return false;
        }
        Masks masks = masks();
        Vec3 middle = box.getCenter();
        EsShape shape =
                EsShape.box((float) (box.getXsize() / 2), (float) (box.getYsize() / 2), (float) (box.getZsize() / 2));
        for (Object owner : world.overlap(
                shape,
                middle,
                Collision.NO_TURN,
                masks.visibility,
                crates ? masks.objects : masks.objects & ~masks.crates)) {
            if (hides(owner, crates, looker, looked, null)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hiddenBetween(
            Level level,
            Vec3 from,
            Vec3 to,
            double length,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody,
            double slack) {
        // another mod's worker thread asking vanilla's line of sight: the world would refuse it, and say so in the one
        // line kept for a collider placed from the wrong thread
        if (!LevelThreads.isLevelThread(level)) {
            return false;
        }
        boolean crates = cratesHide();
        CollisionWorld world = CollisionWorld.forQuery(level, crates);
        if (world == null) {
            return false;
        }
        Masks masks = masks();
        double within = length - slack;
        boolean[] hidden = {false};
        world.castAll(
                null,
                from,
                Collision.NO_TURN,
                to,
                masks.visibility,
                crates ? masks.objects : masks.objects & ~masks.crates,
                (owner, point, normal, fraction) -> {
                    if (fraction * length >= within) {
                        return true; // nearest first: the rest are further still
                    }
                    hidden[0] = hides(owner, crates, looker, looked, lookedBody);
                    return hidden[0];
                });
        return hidden[0];
    }

    private static boolean hides(
            Object owner,
            boolean crates,
            @Nullable Entity looker,
            @Nullable Entity looked,
            @Nullable PhysicsBody lookedBody) {
        return owner instanceof ColliderComponent volume
                ? hides(volume, looker, looked)
                : owner instanceof PhysicsBody crate
                        && crates
                        && crate != lookedBody
                        && !partOf(crate, looker)
                        && !partOf(crate, looked);
    }

    private static boolean hides(ColliderComponent volume, @Nullable Entity looker, @Nullable Entity looked) {
        if (volume.responses().get(CollisionChannels.VISIBILITY_ID) != ChannelResponse.BLOCK) {
            return false;
        }
        // one with no entity is a preview, a targeting reticle or a client's own ghost: in nobody's way
        Entity host = volume.host();
        return host != null && host != looker && host != looked && host.isAlive() && Body.enabled(host);
    }

    record Masks(int version, long visibility, long objects, long crates) {}

    private static volatile Masks masks = new Masks(-1, 0L, 0L, 0L);

    /** The channel bits, worked out again only when a channel registered since renumbered them. */
    static Masks masks() {
        Masks known = masks;
        int version = CollisionChannels.version();
        if (known.version != version) {
            known = new Masks(
                    version,
                    CollisionChannels.bit(CollisionChannels.VISIBILITY_ID),
                    CollisionChannels.mask(CollisionChannels.Kind.OBJECT),
                    CollisionChannels.bit(CollisionChannels.PHYSICS_BODY_ID));
            masks = known;
        }
        return known;
    }

    /**
     * The crate's own entity only ({@code LevelBodies.setIgnoredEntity}): one that just lets a body through — a car's
     * body a rider climbed into — still hides it, as Unreal's sight takes a hit for seeing only on an actor the target
     * owns, never on what it may move through (doc 83 §10).
     */
    private static boolean partOf(PhysicsBody crate, @Nullable Entity entity) {
        return entity != null && crate.body().ignoredTag() == EntityShapes.tagOf(entity);
    }

    private static boolean cratesHide() {
        CollisionProfile actor = CollisionProfiles.get(CollisionProfiles.PHYSICS_ACTOR);
        return actor != null
                && actor.enabled().hasQuery()
                && actor.responses().get(CollisionChannels.VISIBILITY_ID) == ChannelResponse.BLOCK;
    }
}
