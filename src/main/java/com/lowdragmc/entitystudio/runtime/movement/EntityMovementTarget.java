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
    public float bodyYaw() {
        return entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot();
    }

    @Override
    public void setLookRotation(float yaw, float pitch) {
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
     * <p><b>Pitch and roll are dropped here, and that is the honest thing to do.</b> A
     * {@code LivingEntity} has exactly one field for a body angle — {@code yBodyRot} — and a plain
     * {@code Entity} has none at all. The full orientation stays on the mover, where it is
     * replicated and where our own renderers read it; what lands here is the part vanilla can
     * express. Writing pitch into {@code xRot} instead would look like a generalisation and would
     * be a corruption: {@code xRot} is where the entity is <i>looking</i>, which is what a ray cast
     * and the camera use.
     *
     * <p>{@code yBodyRotO} is deliberately <b>not</b> written alongside. It is captured at the top
     * of {@code LivingEntity.tick} and its whole job is to be last tick's value for the renderer to
     * interpolate from; overwriting it here would mean the body snapped to every new angle instead
     * of sweeping to it.
     *
     * <p>On a plain {@code Entity} this does nothing. Its one pair of angles means "where it is
     * looking", and while nothing is steering, the mover writes the same value there through
     * {@link #setLookRotation} anyway — so an unsteered {@code studio_entity} points where it walks,
     * exactly as before, and a steered one keeps a look direction that means what vanilla thinks it
     * means.
     */
    @Override
    public void setBodyOrientation(float yaw, float pitch, float roll) {
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = yaw;
        }
    }

    @Override
    public void teleportTo(double x, double y, double z) {
        entity.setPos(x, y, z);
        entity.setDeltaMovement(Vec3.ZERO);
    }

    /**
     * <b>Puts the body down somewhere it fits</b>, lifting it clear of geometry if the exact spot
     * is solid — Unreal's {@code AActor::TeleportTo}, which does its own encroachment resolve and
     * can refuse.
     *
     * <h2>⚠️⚠️ Why a plain {@code setPos} is not good enough</h2>
     *
     * <p>A body placed inside a block is not simply "in the wrong place": it suffocates, and
     * vanilla's own push-out then moves it somewhere <b>the mover did not decide and cannot
     * predict</b>. So a teleport either lands the body somewhere it fits or does not happen — the
     * same two outcomes Unreal has, and the reason its teleport returns a bool at all.
     *
     * <p>⚠️ This is not a sweep. It does not trace the path and stop at the first obstruction —
     * that is a very fast move, which is {@code LinearVelocityMove}. It resolves the destination
     * and only the destination.
     *
     * @return whether a spot was found, and the body moved
     */
    @Override
    public boolean teleportResolved(double x, double y, double z) {
        net.minecraft.world.phys.AABB box = entity.getBoundingBox();
        double height = box.getYsize();
        double halfWidth = box.getXsize() * 0.5;
        for (int step = 0; step <= RESOLVE_STEPS; step++) {
            double candidateY = y + step * RESOLVE_STEP_HEIGHT;
            net.minecraft.world.phys.AABB at = new net.minecraft.world.phys.AABB(
                    x - halfWidth, candidateY, z - halfWidth,
                    x + halfWidth, candidateY + height, z + halfWidth);
            if (entity.level().noCollision(entity, at)) {
                teleportTo(x, candidateY, z);
                return true;
            }
        }
        return false;
    }

    /**
     * How far up a blocked destination may be lifted, and in what increments.
     *
     * <p>Upwards only, and not far. Searching outwards in every direction finds a spot for almost
     * any destination, which sounds better and is worse: a teleport that lands four blocks from
     * where it was aimed is a teleport the author cannot reason about. Failing is the honest
     * answer, and the caller is told.
     */
    private static final int RESOLVE_STEPS = 4;
    private static final double RESOLVE_STEP_HEIGHT = 0.5;
}
