package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * A Minecraft entity, as something the solver can push.
 *
 * <p><b>For a body standing the world's way up, the sweep is {@code Entity.move(MoverType.SELF, …)}
 * and nothing else</b> (a body turned onto a wall has its own — {@link #sweep(Vector3f,
 * org.joml.Vector3fc, SweepResult)}, doc 43 R9.4 — since vanilla's can only step up +y). That single line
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

    /**
     * {@inheritDoc}
     *
     * <p><b>The world's up is {@code Entity.move}, unchanged</b>; any other up is swept here, with the
     * body's box stood along it ({@code OrientedMover}, doc 43 R9.4), against the same things
     * {@code Entity.move} collides with — the blocks' collision shapes as the body sees them, the
     * entities vanilla lets a body stand on, the world border — and answers in the same shape,
     * about the body's up.
     *
     * <p>And what {@code Entity.move} does besides colliding, against the body's up (doc 43, R9.5):
     * the slowdown a cobweb or a berry bush leaves for the next move, applied per axis of the body's
     * frame; fall distance counted along -up and spent on landing ({@code checkFallDamage} →
     * {@code fallOn}); the block under the feet along -up stepped on; and every block the body is in
     * given its touch ({@code checkInsideBlocks} — honey, bubble columns, pressure plates, portals);
     * and the block it lands on turning its fall round along its up ({@link #landOn}).
     * ⏳ Not yet: footsteps and their vibrations, the fire checks.
     */
    @Override
    public void sweep(Vector3f delta, org.joml.Vector3fc up, SweepResult out) {
        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {
            sweep(delta, out);
            return;
        }
        out.reset();
        double x0 = entity.getX();
        double y0 = entity.getY();
        double z0 = entity.getZ();
        entity.setDeltaMovement(delta.x, delta.y, delta.z);
        if (entity.noPhysics) {
            entity.setPos(x0 + delta.x, y0 + delta.y, z0 + delta.z);
            out.moved.set(delta);
            return;
        }
        var vanilla = (com.lowdragmc.entitystudio.mixin.EntityInvoker) entity;
        Vector3f asked = stuck(vanilla, delta, up);
        var frame = com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToGravity(up,
                new org.joml.Quaternionf());
        var box = new com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox().standing(0, 0, 0, frame,
                entity.getBbWidth() * 0.5, entity.getBbHeight() * 0.5);
        double stepHeight = entity.maxUpStep();
        collectObstacles(box, asked, stepHeight, x0, y0, z0);
        var result = RESULT.get();
        com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover.move(box, OBSTACLES.get(),
                asked.x, asked.y, asked.z, stepHeight, entity.onGround(), result);

        entity.setPos(x0 + result.mx, y0 + result.my, z0 + result.mz);
        entity.horizontalCollision = result.horizontalCollision;
        entity.verticalCollision = result.verticalCollision;
        entity.verticalCollisionBelow = result.onGround;
        entity.minorHorizontalCollision = false;
        entity.setOnGround(result.onGround);
        out.moved.set((float) result.mx, (float) result.my, (float) result.mz);
        out.horizontalCollision = result.horizontalCollision;
        out.verticalCollision = result.verticalCollision;
        out.onGround = result.onGround;

        touchWhatItStandsIn(vanilla, up, result);
    }

    /**
     * What a cobweb, a berry bush or powder snow left for this move: vanilla scales the next move
     * by it per world axis and then forgets it ({@code Entity.move}), and the slow axis is the
     * vertical one — which for a turned body is its up, so it is applied in the body's frame.
     */
    private Vector3f stuck(com.lowdragmc.entitystudio.mixin.EntityInvoker vanilla, Vector3f delta,
                           org.joml.Vector3fc up) {
        net.minecraft.world.phys.Vec3 stuck = vanilla.entitystudio$stuckSpeedMultiplier();
        if (stuck.lengthSqr() <= 1.0E-7) {
            return delta;
        }
        Vector3f local = com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(up,
                new Vector3f(delta));
        local.mul((float) stuck.x, (float) stuck.y, (float) stuck.z);
        vanilla.entitystudio$setStuckSpeedMultiplier(Vec3.ZERO);
        entity.setDeltaMovement(Vec3.ZERO);
        return com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, local);
    }

    /**
     * {@code Entity.move}'s aftermath, against the body's up: the fall counted and spent, the block
     * under the feet stepped on, the blocks the body is in touched.
     */
    private void touchWhatItStandsIn(com.lowdragmc.entitystudio.mixin.EntityInvoker vanilla,
                                     org.joml.Vector3fc up,
                                     com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover.Result result) {
        // the block a fifth of a block under the feet along -up — vanilla's getOnPosLegacy, turned
        net.minecraft.core.BlockPos under = net.minecraft.core.BlockPos.containing(
                entity.getX() - up.x() * 0.2, entity.getY() - up.y() * 0.2, entity.getZ() - up.z() * 0.2);
        net.minecraft.world.level.block.state.BlockState state = entity.level().getBlockState(under);
        double alongUp = result.mx * up.x() + result.my * up.y() + result.mz * up.z();
        vanilla.entitystudio$checkFallDamage(alongUp, result.onGround, state, under);
        if (entity.isRemoved()) {
            return;
        }
        if (result.verticalCollision) {
            landOn(entity, up, () -> state.getBlock().updateEntityAfterFallOn(entity.level(), entity));
        }
        if (result.onGround) {
            state.getBlock().stepOn(entity.level(), under, state, entity);
        }
        vanilla.entitystudio$tryCheckInsideBlocks();
    }

    /**
     * <b>The block a body has just landed on has its say</b> ({@code updateEntityAfterFallOn}): a slime
     * block turns the fall round, a bed turns part of it round, anything else stops it. What it did
     * <i>beyond</i> stopping the fall goes to the mover as a push ({@code absorbBlockPush}) — the
     * solver stops a landing body by itself, and anything more written into {@code deltaMovement}
     * from inside the sweep is otherwise recorded as the mover's own and written over the next tick.
     * Measured before this: a driven pig dropped four blocks onto slime rose 0.0.
     *
     * <p>The block's rule is about the world's y. A turned body hands it its velocity in its own
     * frame, its up as y, and takes the answer back out of it — so a slime wall bounces a body back
     * off the wall, not up the world.
     *
     * @param rule the block's rule, which reads and writes the entity's {@code deltaMovement}
     */
    public static void landOn(Entity entity, org.joml.Vector3fc up, Runnable rule) {
        boolean turned = !com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up);
        Vector3f v = new Vector3f();
        if (turned) {
            Vec3 world = entity.getDeltaMovement();
            com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(up, v.set(world.x, world.y, world.z));
            entity.setDeltaMovement(v.x, v.y, v.z);
        }
        Vec3 before = entity.getDeltaMovement();
        rule.run();
        Vec3 after = entity.getDeltaMovement();
        // an ordinary landing keeps what is across and stops what is along
        Vector3f push = new Vector3f((float) (after.x - before.x), (float) after.y, (float) (after.z - before.z));
        if (turned) {
            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, push);
            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, v.set(after.x, after.y, after.z));
            entity.setDeltaMovement(v.x, v.y, v.z);
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover != null) {
            mover.absorbBlockPush(new Vec3(push.x, push.y, push.z));
        }
    }

    /**
     * <b>Everything a turned body could touch this move</b>, relative to where it stands: the region
     * its box can reach — the box, the move, and a step either way along the move — and in it what
     * {@code Entity.collide} would collide with: {@code getBlockCollisions} (block shapes as this
     * entity sees them: scaffolding, powder snow and the rest decide per entity),
     * {@code getEntityCollisions} (a boat, a shulker) and the world border when it is close.
     */
    private void collectObstacles(com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox box,
                                  Vector3f delta, double stepHeight, double x0, double y0, double z0) {
        var obstacles = OBSTACLES.get();
        obstacles.clear();
        double grow = stepHeight + 1.0E-3;
        double minX = x0 + box.x - box.reach(0) + Math.min(0, delta.x) - grow;
        double minY = y0 + box.y - box.reach(1) + Math.min(0, delta.y) - grow;
        double minZ = z0 + box.z - box.reach(2) + Math.min(0, delta.z) - grow;
        double maxX = x0 + box.x + box.reach(0) + Math.max(0, delta.x) + grow;
        double maxY = y0 + box.y + box.reach(1) + Math.max(0, delta.y) + grow;
        double maxZ = z0 + box.z + box.reach(2) + Math.max(0, delta.z) + grow;
        net.minecraft.world.phys.AABB region = new net.minecraft.world.phys.AABB(minX, minY, minZ, maxX, maxY, maxZ);
        net.minecraft.world.level.Level level = entity.level();
        for (net.minecraft.world.phys.shapes.VoxelShape shape : level.getBlockCollisions(entity, region)) {
            addShape(shape, x0, y0, z0);
        }
        for (net.minecraft.world.phys.shapes.VoxelShape shape : level.getEntityCollisions(entity, region)) {
            addShape(shape, x0, y0, z0);
        }
        var border = level.getWorldBorder();
        if (border.isInsideCloseToBorder(entity, region)) {
            addShape(border.getCollisionShape(), x0, y0, z0);
        }
    }

    private static void addShape(net.minecraft.world.phys.shapes.VoxelShape shape, double x0, double y0, double z0) {
        var obstacles = OBSTACLES.get();
        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                obstacles.add(minX - x0, minY - y0, minZ - z0, maxX - x0, maxY - y0, maxZ - z0));
    }

    /** Per thread: a server and a client in one process move entities on two. */
    private static final ThreadLocal<com.lowdragmc.entitystudio.core.movement.sweep.BoxList> OBSTACLES =
            ThreadLocal.withInitial(com.lowdragmc.entitystudio.core.movement.sweep.BoxList::new);
    private static final ThreadLocal<com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover.Result> RESULT =
            ThreadLocal.withInitial(com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover.Result::new);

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
