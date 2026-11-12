package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Whether an eye sees a point</b>: no block's collision shape between them — vanilla's
 * {@code LivingEntity.hasLineOfSight}, {@code ClipContext.Block.COLLIDER} without fluids, so glass and leaves hide and
 * water does not. Blocks not loaded are air ({@link LoadedBlocks}). Nor a rigid body of the level's physics that blocks
 * {@code es:visibility} on its table — a crate hides what is behind it, as Unreal's sight trace stops at a physics actor
 * (doc 56 §19.4 #4).
 *
 * <p>One rule for the attack windows' "the attacker could see what it struck" (doc 32 §7) and for perception's sight
 * (doc 50 §6), so a wall that hides a body from one hides it from the other.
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
        return clear(level, from, to, null);
    }

    /** The same, {@code looking} not counting: the crate looked at does not hide itself. */
    public static boolean clear(Level level, Vec3 from, Vec3 to, @Nullable PhysicsBody looking) {
        double length = from.distanceTo(to);
        if (length < 1.0E-6) {
            return true;
        }
        BlockHitResult wall = new LoadedBlocks(level).clip(from, to);
        if (wall.getType() == HitResult.Type.BLOCK && from.distanceTo(wall.getLocation()) < length - SLACK) {
            return false;
        }
        return !rigidBodyBetween(level, from, to, length - SLACK, looking);
    }

    private static boolean rigidBodyBetween(
            Level level, Vec3 from, Vec3 to, double within, @Nullable PhysicsBody looking) {
        CollisionProfile actor = CollisionProfiles.get(CollisionProfiles.PHYSICS_ACTOR);
        if (actor == null
                || !actor.enabled().hasQuery()
                || actor.responses().get(CollisionChannels.VISIBILITY_ID) != ChannelResponse.BLOCK) {
            return false;
        }
        CollisionWorld world = CollisionWorld.forQuery(level, true);
        if (world == null) {
            return false;
        }
        double length = from.distanceTo(to);
        boolean[] blocked = {false};
        world.castAll(
                null,
                from,
                Collision.NO_TURN,
                to,
                CollisionChannels.bit(CollisionChannels.VISIBILITY_ID),
                CollisionChannels.bit(CollisionChannels.PHYSICS_BODY_ID),
                (owner, point, normal, fraction) -> {
                    blocked[0] = owner instanceof PhysicsBody && owner != looking && fraction * length < within;
                    return blocked[0];
                });
        return blocked[0];
    }
}
