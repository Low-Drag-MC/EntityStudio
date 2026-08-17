package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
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
    private final Vector3f before = new Vector3f();

    public EntityMovementTarget(Entity entity) {
        this.entity = entity;
    }

    public Entity entity() {
        return entity;
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        out.reset();
        before.set((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());

        // deltaMovement is set as well as passed: vanilla reads it during and after the move (fall
        // distance, block collision side effects, the client's own smoothing), so leaving it stale
        // makes the entity land wrong and sound wrong while moving correctly
        entity.setDeltaMovement(delta.x, delta.y, delta.z);
        entity.move(MoverType.SELF, new Vec3(delta.x, delta.y, delta.z));

        out.moved.set((float) entity.getX() - before.x,
                (float) entity.getY() - before.y,
                (float) entity.getZ() - before.z);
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
    }

    @Override
    public void teleportTo(double x, double y, double z) {
        entity.setPos(x, y, z);
        entity.setDeltaMovement(Vec3.ZERO);
    }
}
