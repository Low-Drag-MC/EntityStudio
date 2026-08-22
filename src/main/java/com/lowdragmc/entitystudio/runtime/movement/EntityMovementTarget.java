package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * A Minecraft entity, as something the solver can push.
 *
 * <p><b>The sweep is {@code Entity.move(MoverType.SELF, …)} and nothing else.</b> That single line
 * is the reason this project rewrites the velocity integrator and not the collider: everything
 * vanilla does inside {@code move} — swept collision, step-up, slipperiness, cobwebs, honey,
 * {@code checkInsideBlocks}, pressure plates, footstep sounds, {@code GameEvent}s, fall damage,
 * portals, the world border — keeps working, unmodified, and none of it has to be reproduced or
 * maintained here. Unreal has to own its sweep because it owns its physics; we would only be
 * re-implementing something that already works and then owning its bugs.
 *
 * <p>What comes back is read from the entity afterwards rather than predicted, because the whole
 * point is that vanilla may have done something we did not ask for — stepped up a slab, been shoved
 * out of a wall, been stopped by a boat.
 */
public final class EntityMovementTarget implements IMovementTarget {

    private final Entity entity;

    /**
     * Where the entity was before the sweep — <b>doubles, and subtracted as doubles</b>.
     *
     * <p>Minecraft world coordinates run to 30,000,000, and a float has 24 bits of mantissa: at
     * x = 500,000 one float step is 0.031 blocks while a tick of walking is 0.216. Rounding the two
     * positions to float and subtracting them therefore quantises the answer to a seventh of what it
     * is measuring. It did not matter while nothing read {@code moved}; it matters now that the
     * horizontal velocity after a collision is derived from it, because the loss is one-sided —
     * {@link com.lowdragmc.entitystudio.core.movement.MovementUtils#adoptSweptVelocity} keeps the
     * achieved value only when it reads low. Subtract first, narrow the (small) difference after.
     */
    private double beforeX;
    private double beforeY;
    private double beforeZ;

    public EntityMovementTarget(Entity entity) {
        this.entity = entity;
    }

    public Entity entity() {
        return entity;
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        out.reset();
        beforeX = entity.getX();
        beforeY = entity.getY();
        beforeZ = entity.getZ();

        // deltaMovement is set as well as passed: vanilla reads it during and after the move (fall
        // distance, block collision side effects, the client's own smoothing), so leaving it stale
        // makes the entity land wrong and sound wrong while moving correctly
        entity.setDeltaMovement(delta.x, delta.y, delta.z);
        entity.move(MoverType.SELF, new Vec3(delta.x, delta.y, delta.z));

        out.moved.set((float) (entity.getX() - beforeX),
                (float) (entity.getY() - beforeY),
                (float) (entity.getZ() - beforeZ));
        out.horizontalCollision = entity.horizontalCollision;
        out.verticalCollision = entity.verticalCollision;
        out.onGround = entity.onGround();
    }

    @Override
    public double x() {
        return entity.getX();
    }

    @Override
    public double y() {
        return entity.getY();
    }

    @Override
    public double z() {
        return entity.getZ();
    }

    @Override
    public float yaw() {
        return entity.getYRot();
    }

    @Override
    public float pitch() {
        return entity.getXRot();
    }

    @Override
    public void setRotation(float yaw, float pitch) {
        entity.setYRot(yaw);
        entity.setXRot(pitch);
        if (entity instanceof LivingEntity living) {
            // the head follows the look, which is what yRot means on a living entity. Without this
            // the head stays wherever the last packet or the last AI decision left it, and a player
            // whose camera we drive would have a head pointing somewhere the camera is not.
            living.setYHeadRot(yaw);
        }
    }

    /**
     * Turns the body without turning the head.
     *
     * <p>Vanilla's own pair, used the way vanilla uses it — {@code yBodyRotO} is written alongside so
     * the renderer interpolates from where the body was rather than sweeping through the whole turn
     * on the frame after a correction. {@code LivingEntity.tickHeadTurn} would otherwise drag the
     * body toward the head at its own rate, which is a second thing deciding the same angle.
     */
    @Override
    public void setBodyRotation(float yaw) {
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = yaw;
        } else {
            entity.setYRot(yaw);
        }
    }

    @Override
    public void teleportTo(double x, double y, double z) {
        entity.setPos(x, y, z);
        entity.setDeltaMovement(Vec3.ZERO);
    }
}
