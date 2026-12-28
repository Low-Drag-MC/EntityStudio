package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.sweep.BoxList;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover;
import com.lowdragmc.entitystudio.core.movement.sweep.SweepHit;
import com.lowdragmc.entitystudio.mixin.EntityInvoker;
import com.lowdragmc.entitystudio.mixin.PlayerInvoker;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DObstacles;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DPushes;
import com.lowdragmc.entitystudio.runtime.movement.base.ShipObstacles;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A Minecraft entity, as something the solver can push.
 *
 * <p>For a body standing the world's way up, the sweep is {@code Entity.move(MoverType.SELF, …)} and nothing else; a
 * body turned onto a wall, or beside a ship, has its own ({@link #sweep(Vector3f, Vector3fc, SweepResult)}, doc 43 R9.4),
 * since vanilla's can only step up +y and meets only boxes along the world's axes. That is why this project rewrites the
 * velocity integrator and not the collider: everything vanilla does inside {@code move} (swept collision, step-up,
 * slipperiness, cobwebs, honey, {@code checkInsideBlocks}, pressure plates, footstep sounds, {@code GameEvent}s, fall
 * damage, portals, the world border) keeps working unmodified, with nothing to reproduce or maintain here. Unreal owns its
 * sweep because it owns its physics; we would only be re-implementing something that works and then owning its bugs. Fall
 * damage has one exception: a server player's {@code checkFallDamage} is empty, and its fall is counted by
 * {@code ServerPlayerBookkeeping} instead.
 *
 * <p>What comes back is read from the entity afterwards, not predicted, because vanilla may have done something we did
 * not ask for: stepped up a slab, been shoved out of a wall, been stopped by a boat.
 */
public final class EntityMovementTarget implements IMovementTarget {

    private final Entity entity;

    /**
     * Where the entity was before the sweep: doubles, and subtracted as doubles.
     *
     * <p>World coordinates run to 30,000,000 and a float has 24 bits of mantissa: at x = 500,000 one float step is
     * 0.031 blocks, against 0.216 for a tick of walking. Rounding both positions to float before subtracting quantises
     * {@code moved} to a seventh of what it measures, and the horizontal velocity after a collision is derived from
     * it with a one-sided loss: {@link MovementUtils#adoptSweptVelocity} keeps the achieved value only when it reads
     * low. Subtract first, narrow the small difference after.
     */
    private double beforeX;

    private double beforeY;
    private double beforeZ;

    /** Whether the last move was swept by {@code OrientedMover}: {@code Entity.move} knows nothing of where it ended. */
    private boolean sweptHere;

    public EntityMovementTarget(Entity entity) {
        this.entity = entity;
    }

    boolean sweptHere() {
        return sweptHere;
    }

    public Entity entity() {
        return entity;
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        if (besideAShip(delta)) {
            sweepHere(delta, MovementUtils.WORLD_UP, out);
            return;
        }
        sweptHere = false;
        out.reset();
        beforeX = entity.getX();
        beforeY = entity.getY();
        beforeZ = entity.getZ();

        // deltaMovement is set as well as passed: vanilla reads it during and after the move (fall distance, block
        // collision side effects, the client's own smoothing), so a stale one lands and sounds wrong while moving right
        entity.setDeltaMovement(delta.x, delta.y, delta.z);
        Entity outer = SWEEPING.get();
        SWEEPING.set(entity);
        try {
            entity.move(MoverType.SELF, new Vec3(delta.x, delta.y, delta.z));
        } finally {
            SWEEPING.set(outer);
        }

        out.moved.set((float) (entity.getX() - beforeX), (float) (entity.getY() - beforeY), (float)
                (entity.getZ() - beforeZ));
        out.horizontalCollision = entity.horizontalCollision;
        out.verticalCollision = entity.verticalCollision;
        out.onGround = entity.onGround();
    }

    /**
     * {@inheritDoc}
     *
     * <p>The world's up is {@code Entity.move}, unchanged, but beside a ship ({@link ShipObstacles}). Any other up is
     * swept here with the body's box stood along it ({@code OrientedMover}, doc 43 R9.4), against what
     * {@code Entity.move} collides with (the blocks' collision shapes as the body sees them, the entities vanilla lets a
     * body stand on, the world border), and answers in the same shape, about the body's up.
     *
     * <p>Also what {@code Entity.move} does besides colliding, against the body's up (doc 43 R9.5): the slowdown a
     * cobweb or a berry bush leaves for the next move, per axis of the body's frame; fall distance counted along -up
     * and spent on landing ({@code checkFallDamage} → {@code fallOn}); every block the body is in given its touch
     * ({@code checkInsideBlocks}: honey, bubble columns, pressure plates,
     * portals); the block it lands on turning its fall round along its up ({@link #landOn}); footsteps and their
     * vibrations, measured across its up ({@link #stepSounds}); a long move through water or a web forgiving the fall so
     * far; the push it gives a rigid body, for a mover set to push them ({@link MineBox3DPushes}); and the fire checks
     * that close a move. The block under the feet is stepped on once a frame, not here ({@link #stepOnTheFloor}).
     */
    @Override
    public void sweep(Vector3f delta, Vector3fc up, SweepResult out) {
        if (MovementUtils.isWorldUp(up)) {
            sweep(delta, out);
        } else {
            sweepHere(delta, up, out);
        }
    }

    /** Whether a ship's blocks are where a body standing the world's way up could touch them in this move. */
    private boolean besideAShip(Vector3f delta) {
        return Ships.any()
                && !entity.noPhysics
                && ShipObstacles.any(
                        entity,
                        entity.getBoundingBox()
                                .expandTowards(delta.x, delta.y, delta.z)
                                .inflate(entity.maxUpStep() + 1.0E-3));
    }

    /** The move swept by {@code OrientedMover}, whichever way up the body stands. */
    private void sweepHere(Vector3f delta, Vector3fc up, SweepResult out) {
        sweptHere = true;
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
        entity.wasOnFire = entity.isOnFire();
        var vanilla = (EntityInvoker) entity;
        Vector3f asked = stuck(vanilla, delta, up);
        var frame = MovementUtils.worldToGravity(up, new Quaternionf());
        var box = new OrientedBox().standing(0, 0, 0, frame, entity.getBbWidth() * 0.5, entity.getBbHeight() * 0.5);
        double stepHeight = entity.maxUpStep();
        var result = RESULT.get();
        try {
            collectObstacles(box, asked, stepHeight, x0, y0, z0);
            asked = backOffFromEdge(asked, up, frame);
            OrientedMover.move(box, OBSTACLES.get(), asked.x, asked.y, asked.z, stepHeight, entity.onGround(), result);
            if (result.horizontalCollision || result.verticalCollision) {
                MineBox3DPushes.push(entity, x0, y0, z0, box, up, asked, OBSTACLES.get(), result);
            }
        } finally {
            releaseObstacles();
        }

        forgiveTheFallThroughWhatStopsIt(x0, y0, z0, result);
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

        touchWhatItStandsIn(vanilla, up, result, asked, false);
    }

    /**
     * The block under the feet has its say once a frame, as the frame ends: {@code Block.stepOn}, which
     * {@code Entity.move} runs after every move that ends on the ground, here with the body's velocity in
     * {@code deltaMovement}, per tick as vanilla's is. The frame's sweeps step on nothing ({@code EntityMixin}): in each
     * of them {@code deltaMovement} is that sweep's displacement (a floor probe straight down, a sub-step's share), so a
     * slime block damped nothing and a magma block hurt once per sweep.
     *
     * <p>What the block changed reaches the mover as a push ({@link #standOn}), and {@code deltaMovement} is put back:
     * the push is the mover's to apply.
     *
     * @param velocity the body's velocity as the frame ended, blocks per second, world space
     * @param up the body's up
     */
    void stepOnTheFloor(Vector3fc velocity, Vector3fc up) {
        if (entity.noPhysics || entity.isRemoved() || !entity.onGround()) {
            return;
        }
        // getOnPosLegacy follows a turned body's down (EntityMixin)
        BlockPos under = entity.getOnPosLegacy();
        BlockState state = entity.level().getBlockState(under);
        Vec3 left = entity.getDeltaMovement();
        entity.setDeltaMovement(velocity.x() * TICK_SECONDS, velocity.y() * TICK_SECONDS, velocity.z() * TICK_SECONDS);
        standOn(entity, up, () -> state.getBlock().stepOn(entity.level(), under, state, entity));
        entity.setDeltaMovement(left);
    }

    /** Whether {@code entity}'s move under way on this thread is one of its mover's sweeps. */
    public static boolean isSweeping(Entity entity) {
        return SWEEPING.get() == entity;
    }

    /**
     * A sneaking player does not walk off an edge: {@code Player.maybeBackOffFromEdge}, in the body's frame. While
     * there is no ground within a step down its down under where the move would put its feet, the move across is
     * shortened a twentieth of a block at a time, along each of the body's two across axes and then both. The obstacles
     * it asks are the ones already gathered for the move, which reach a step down on every side.
     */
    private Vector3f backOffFromEdge(Vector3f asked, Vector3fc up, Quaternionfc frame) {
        if (!(entity instanceof Player player) || player.getAbilities().flying) {
            return asked;
        }
        Vector3f local = MovementUtils.worldToLocal(up, new Vector3f(asked));
        float step = player.maxUpStep();
        if (local.y > 0f
                || !((PlayerInvoker) player).entitystudio$isStayingOnGroundSurface()
                || !(player.onGround()
                        || player.fallDistance < step
                                && !canFallAtLeast(0.0, 0.0, step - player.fallDistance, up, frame))) {
            return asked;
        }
        double x = local.x;
        double z = local.z;
        double stepX = Math.signum(x) * 0.05;
        double stepZ = Math.signum(z) * 0.05;
        for (; x != 0.0 && canFallAtLeast(x, 0.0, step, up, frame); x -= stepX) {
            if (Math.abs(x) <= 0.05) {
                x = 0.0;
                break;
            }
        }
        while (z != 0.0 && canFallAtLeast(0.0, z, step, up, frame)) {
            if (Math.abs(z) <= 0.05) {
                z = 0.0;
                break;
            }
            z -= stepZ;
        }
        while (x != 0.0 && z != 0.0 && canFallAtLeast(x, z, step, up, frame)) {
            x = Math.abs(x) <= 0.05 ? 0.0 : x - stepX;
            z = Math.abs(z) <= 0.05 ? 0.0 : z - stepZ;
        }
        local.x = (float) x;
        local.z = (float) z;
        return MovementUtils.localToWorld(up, local);
    }

    @Override
    public float floorBelow(float maxDistance) {
        return floorBelow(maxDistance, MovementUtils.WORLD_UP);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The body's box swept down its up against what {@link #sweep} collides with, and not moved: the same obstacles
     * and the same mover, asked for the answer only.
     */
    @Override
    public float floorBelow(float maxDistance, Vector3fc up) {
        if (entity.noPhysics || maxDistance <= 0f) {
            return Float.POSITIVE_INFINITY;
        }
        var frame = MovementUtils.worldToGravity(up, FLOOR_FRAME.get());
        var box = FLOOR_BOX.get().standing(0, 0, 0, frame, entity.getBbWidth() * 0.5, entity.getBbHeight() * 0.5);
        Vector3f down = FLOOR_DOWN.get().set(up).mul(-maxDistance);
        var result = RESULT.get();
        try {
            collectObstacles(box, down, 0.0, entity.getX(), entity.getY(), entity.getZ());
            OrientedMover.move(box, OBSTACLES.get(), down.x, down.y, down.z, 0.0, false, result);
        } finally {
            releaseObstacles();
        }
        if (!result.onGround) {
            return Float.POSITIVE_INFINITY;
        }
        return (float) -(result.mx * up.x() + result.my * up.y() + result.mz * up.z());
    }

    /** {@inheritDoc} Vanilla's own question, about the box the entity wears. */
    @Override
    public boolean isFree(Vector3f offset) {
        return !entity.noPhysics
                && entity.isFree(offset.x, offset.y, offset.z)
                && !ShipObstacles.blocked(entity, entity.getBoundingBox().move(offset.x, offset.y, offset.z));
    }

    @Override
    public void putDown(float distance, SweepResult out) {
        putDown(distance, MovementUtils.WORLD_UP, out);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The body's motion is put back afterwards, less what the floor stopped along its up. A sweep writes
     * {@code deltaMovement}, and this one would otherwise leave the tick's motion as the few hundredths straight down it
     * took to reach the floor, which the landing then zeroes: every tick of a montage played on the ground would end
     * with the body standing still to anything reading its motion (a watcher's copy, the view's bob).
     */
    @Override
    public void putDown(float distance, Vector3fc up, SweepResult out) {
        Vec3 motion = entity.getDeltaMovement();
        sweep(FLOOR_DOWN.get().set(up).mul(-distance), up, out);
        Vec3 landed = entity.getDeltaMovement();
        double along = motion.x * up.x() + motion.y * up.y() + motion.z * up.z();
        double now = landed.x * up.x() + landed.y * up.y() + landed.z * up.z();
        entity.setDeltaMovement(
                motion.x + (now - along) * up.x(),
                motion.y + (now - along) * up.y(),
                motion.z + (now - along) * up.z());
    }

    /**
     * Whether nothing is under the feet, moved {@code (x, z)} across, for {@code distance} down the body's down:
     * {@code Player.canFallAtLeast}, with the body's footprint and its down.
     */
    private boolean canFallAtLeast(double x, double z, float distance, Vector3fc up, Quaternionfc frame) {
        double depth = distance + 1.0E-5;
        Vector3f at = MovementUtils.localToWorld(up, new Vector3f((float) x, (float) -depth, (float) z));
        var slab = SLAB.get().standing(at.x, at.y, at.z, frame, entity.getBbWidth() * 0.5, depth * 0.5);
        return !OBSTACLES.get().sweep(slab, 0.0, 0.0, 0.0, PROBE.get());
    }

    /**
     * A move of a block or more that passes through water, a web or anything else that breaks a fall forgives the fall
     * so far: {@code Entity.move}'s one clip, which knows nothing of up.
     */
    private void forgiveTheFallThroughWhatStopsIt(double x0, double y0, double z0, OrientedMover.Result result) {
        double lengthSq = result.mx * result.mx + result.my * result.my + result.mz * result.mz;
        if (entity.fallDistance == 0.0F || lengthSq < 1.0) {
            return;
        }
        Vec3 from = new Vec3(x0, y0, z0);
        var hit = entity.level()
                .clip(new ClipContext(
                        from,
                        from.add(result.mx, result.my, result.mz),
                        ClipContext.Block.FALLDAMAGE_RESETTING,
                        ClipContext.Fluid.WATER,
                        entity));
        if (hit.getType() != HitResult.Type.MISS) {
            entity.resetFallDistance();
        }
    }

    /**
     * What a cobweb, a berry bush or powder snow left for this move: vanilla scales the next move by it per world axis
     * and then forgets it ({@code Entity.move}). The slow axis is the vertical one, which for a turned body is its up,
     * so it is applied in the body's frame.
     */
    private Vector3f stuck(EntityInvoker vanilla, Vector3f delta, Vector3fc up) {
        Vec3 stuck = vanilla.entitystudio$stuckSpeedMultiplier();
        if (stuck.lengthSqr() <= 1.0E-7) {
            return delta;
        }
        Vector3f local = MovementUtils.worldToLocal(up, new Vector3f(delta));
        local.mul((float) stuck.x, (float) stuck.y, (float) stuck.z);
        vanilla.entitystudio$setStuckSpeedMultiplier(Vec3.ZERO);
        entity.setDeltaMovement(Vec3.ZERO);
        return MovementUtils.localToWorld(up, local);
    }

    // ---- a move the physics makes (doc 61 §3.12): Entity.move's own steps, as a turned body's ----

    /**
     * What a cobweb, a berry bush or powder snow left for the move the physics makes now, into {@code slowdown} per world
     * axis (1 where none), and forgotten as {@code Entity.move} forgets it: the physics' move is the velocity the body is
     * given, which is slowed by it.
     */
    void takeWhatSlowsTheMove(Vector3f slowdown) {
        var vanilla = (EntityInvoker) entity;
        Vec3 stuck = vanilla.entitystudio$stuckSpeedMultiplier();
        if (entity.noPhysics || stuck.lengthSqr() <= 1.0E-7) {
            slowdown.set(1f);
            return;
        }
        slowdown.set((float) stuck.x, (float) stuck.y, (float) stuck.z);
        vanilla.entitystudio$setStuckSpeedMultiplier(Vec3.ZERO);
        entity.setDeltaMovement(Vec3.ZERO);
    }

    /** A move the physics makes, cut back from an edge as vanilla cuts a sneaking player's ({@code maybeBackOffFromEdge}). */
    Vec3 backedOffFromAnEdge(Vec3 move) {
        return entity.noPhysics
                ? move
                : ((EntityInvoker) entity).entitystudio$maybeBackOffFromEdge(move, MoverType.SELF);
    }

    /**
     * {@code Entity.move}'s aftermath for a move the physics made: the body went from {@code (x0, y0, z0)} to where the
     * entity now is, meeting the blocks in the physics, so what is left is everything vanilla does besides colliding, as
     * for a turned body's move ({@link #touchWhatItStandsIn}).
     *
     * @param landed whether it came down onto the floor it stands on: every tick it stands, as vanilla's walk presses
     *     into the floor every tick
     */
    void afterAMoveTheyMade(double x0, double y0, double z0, boolean onGround, boolean landed) {
        if (entity.noPhysics) {
            return;
        }
        entity.wasOnFire = entity.isOnFire();
        var result = new OrientedMover.Result();
        result.mx = entity.getX() - x0;
        result.my = entity.getY() - y0;
        result.mz = entity.getZ() - z0;
        result.verticalCollision = landed;
        result.onGround = onGround;
        entity.verticalCollision = landed;
        entity.verticalCollisionBelow = landed;
        forgiveTheFallThroughWhatStopsIt(x0, y0, z0, result);
        touchWhatItStandsIn(
                (EntityInvoker) entity,
                MovementUtils.WORLD_UP,
                result,
                new Vector3f((float) result.mx, (float) result.my, (float) result.mz),
                true);
    }

    /**
     * {@code Entity.move}'s aftermath, against the body's up and in its order: the fall counted and spent, the block
     * landed on and the block stood on, the footsteps, the blocks the body is in, the fire checks.
     *
     * @param asked what the move asked for, once a web had its say: vanilla's {@code pos}
     * @param stepOn whether to step on the block stood on: the physics' move, one a frame with the body's velocity in
     *     {@code deltaMovement}; not a sweep of the mover's, whose frame steps on it once at its end
     *     ({@link #stepOnTheFloor})
     */
    private void touchWhatItStandsIn(
            EntityInvoker vanilla, Vector3fc up, OrientedMover.Result result, Vector3f asked, boolean stepOn) {
        // the block a fifth of a block under the feet along -up: vanilla's getOnPosLegacy, turned
        BlockPos under = Ships.blockAt(
                entity.level(),
                entity.getX() - up.x() * 0.2,
                entity.getY() - up.y() * 0.2,
                entity.getZ() - up.z() * 0.2);
        BlockState state = entity.level().getBlockState(under);
        double alongUp = result.mx * up.x() + result.my * up.y() + result.mz * up.z();
        vanilla.entitystudio$checkFallDamage(alongUp, result.onGround, state, under);
        if (entity.isRemoved()) {
            return;
        }
        if (result.verticalCollision) {
            landOn(entity, up, () -> state.getBlock().updateEntityAfterFallOn(entity.level(), entity));
        }
        if (stepOn && result.onGround) {
            standOn(entity, up, () -> state.getBlock().stepOn(entity.level(), under, state, entity));
        }
        stepSounds(vanilla, up, result, under, state, asked);
        vanilla.entitystudio$tryCheckInsideBlocks();
        fireChecks(vanilla);
    }

    /**
     * Footsteps, and the vibrations a sculk sensor hears: {@code Entity.move}'s emission, with its distances measured in
     * the body's frame. What vanilla calls horizontal is across the body's up, and the climb it counts on a ladder is
     * along it. The block stood on is the one under the feet along -up ({@code getOnPos}, turned), and the steps
     * themselves are vanilla's own ({@code vibrationAndSoundEffectsFromBlock}: the step sound, the amethyst chime,
     * {@code STEP}).
     *
     * @param under the block a fifth of a block under the feet: {@code getOnPosLegacy}, turned
     */
    private void stepSounds(
            EntityInvoker vanilla,
            Vector3fc up,
            OrientedMover.Result result,
            BlockPos under,
            BlockState state,
            Vector3f asked) {
        Entity.MovementEmission emission = vanilla.entitystudio$getMovementEmission();
        if (!emission.emitsAnything() || entity.isPassenger()) {
            return;
        }
        Vector3f moved =
                MovementUtils.worldToLocal(up, new Vector3f((float) result.mx, (float) result.my, (float) result.mz));
        entity.flyDist +=
                (float) (Math.sqrt(result.mx * result.mx + result.my * result.my + result.mz * result.mz) * 0.6);
        // getOnPos, turned: the block the feet are on
        BlockPos on = Ships.blockAt(
                entity.level(),
                entity.getX() - up.x() * 1.0E-5,
                entity.getY() - up.y() * 1.0E-5,
                entity.getZ() - up.z() * 1.0E-5);
        BlockState onState = entity.level().getBlockState(on);
        double climbed = vanilla.entitystudio$isStateClimbable(onState) ? moved.y : 0.0;
        entity.walkDist += (float) Math.sqrt(moved.x * moved.x + moved.z * moved.z) * 0.6F;
        entity.moveDist += (float) Math.sqrt(moved.x * moved.x + climbed * climbed + moved.z * moved.z) * 0.6F;
        if (entity.moveDist > vanilla.entitystudio$nextStepAt() && !onState.isAir()) {
            // what was asked, in the body's frame: vanilla's "crouching and asked for no fall" is its y
            Vector3f local = MovementUtils.worldToLocal(up, new Vector3f(asked));
            Vec3 askedLocal = new Vec3(local.x, local.y, local.z);
            boolean same = on.equals(under);
            boolean stepped = vanilla.entitystudio$vibrationAndSoundEffectsFromBlock(
                    under, state, emission.emitsSounds(), same, askedLocal);
            if (!same) {
                stepped |= vanilla.entitystudio$vibrationAndSoundEffectsFromBlock(
                        on, onState, false, emission.emitsEvents(), askedLocal);
            }
            if (stepped) {
                vanilla.entitystudio$setNextStepAt(vanilla.entitystudio$nextStep());
            } else if (entity.isInWater()) {
                vanilla.entitystudio$setNextStepAt(vanilla.entitystudio$nextStep());
                if (emission.emitsSounds()) {
                    vanilla.entitystudio$waterSwimSound();
                }
                if (emission.emitsEvents()) {
                    entity.gameEvent(GameEvent.SWIM);
                }
            }
        } else if (onState.isAir()) {
            vanilla.entitystudio$processFlappingMovement();
        }
    }

    /**
     * The fire checks that close {@code Entity.move}: out of fire and lava, the time before the body catches again
     * starts over, and rain, water or powder snow puts it out.
     */
    private void fireChecks(EntityInvoker vanilla) {
        boolean extinguishing = entity.isInPowderSnow
                || entity.isInWaterRainOrBubble()
                || entity.isInFluidType((type, height) -> entity.canFluidExtinguish(type));
        if (entity.level()
                .getBlockStatesIfLoaded(entity.getBoundingBox().deflate(1.0E-6))
                .noneMatch(s -> s.is(BlockTags.FIRE) || s.is(Blocks.LAVA))) {
            if (entity.getRemainingFireTicks() <= 0) {
                entity.setRemainingFireTicks(-vanilla.entitystudio$getFireImmuneTicks());
            }
            if (entity.wasOnFire && extinguishing) {
                vanilla.entitystudio$playEntityOnFireExtinguishedSound();
            }
        }
        if (entity.isOnFire() && extinguishing) {
            entity.setRemainingFireTicks(-vanilla.entitystudio$getFireImmuneTicks());
        }
    }

    /**
     * The block a body has just landed on has its say ({@code updateEntityAfterFallOn}): a slime block turns the fall
     * round, a bed part of it, anything else stops it. What it did beyond stopping the fall goes to the mover as a push
     * ({@code absorbWorldPush}): the solver stops a landing body by itself, and anything more written into
     * {@code deltaMovement} inside the sweep would be taken as the mover's own and written over the next tick (a driven
     * pig dropped onto slime did not bounce at all).
     *
     * <p>The block's rule is about the world's y. A turned body hands it its velocity in its own frame, its up as y, and
     * takes the answer back out of it, so a slime wall bounces a body back off the wall, not up the world.
     *
     * @param rule the block's rule, which reads and writes the entity's {@code deltaMovement}
     */
    public static void landOn(Entity entity, Vector3fc up, Runnable rule) {
        handTheBlocksRuleToTheMover(entity, up, rule, true);
    }

    /**
     * The block a body stands on has its say ({@code Block.stepOn}): a slime block damps the walk, a mod's block may
     * push. The same channel as {@link #landOn}, but nothing is stopped here, so all the block changed is the push.
     *
     * <p>Vanilla's damping is a factor on each tick's velocity. As a push it comes off the next frame's velocity, which
     * the walk then accelerates back from, so how much slower a driven body ends up depends on its acceleration: not
     * vanilla's number, taken as good enough.
     *
     * @param rule the block's rule, which reads and writes the entity's {@code deltaMovement}
     */
    static void standOn(Entity entity, Vector3fc up, Runnable rule) {
        handTheBlocksRuleToTheMover(entity, up, rule, false);
    }

    private static void handTheBlocksRuleToTheMover(Entity entity, Vector3fc up, Runnable rule, boolean landing) {
        boolean turned = !MovementUtils.isWorldUp(up);
        Vector3f v = new Vector3f();
        if (turned) {
            Vec3 world = entity.getDeltaMovement();
            MovementUtils.worldToLocal(up, v.set(world.x, world.y, world.z));
            entity.setDeltaMovement(v.x, v.y, v.z);
        }
        Vec3 before = entity.getDeltaMovement();
        rule.run();
        Vec3 after = entity.getDeltaMovement();
        // an ordinary landing keeps what is across and stops what is along; standing stops nothing
        double along = landing ? after.y : after.y - before.y;
        Vector3f push = new Vector3f((float) (after.x - before.x), (float) along, (float) (after.z - before.z));
        if (turned) {
            MovementUtils.localToWorld(up, push);
            MovementUtils.localToWorld(up, v.set(after.x, after.y, after.z));
            entity.setDeltaMovement(v.x, v.y, v.z);
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover != null) {
            if (landing) {
                mover.noteLanding((float) after.y);
            }
            mover.absorbWorldPush(new Vec3(push.x, push.y, push.z));
        }
    }

    /**
     * Everything a turned body could touch this move, relative to where it stands. The region its box can reach (the
     * box, the move, and a step's margin on every side), and in it what {@code Entity.collide} would collide with:
     * {@code getBlockCollisions} (block shapes as this entity sees them; scaffolding, powder snow and the rest decide per
     * entity), {@code getEntityCollisions} (a boat, a shulker) and the world border when it is close; and the blocks of
     * the ships there.
     */
    private void collectObstacles(OrientedBox box, Vector3f delta, double stepHeight, double x0, double y0, double z0) {
        var obstacles = OBSTACLES.get();
        obstacles.clear();
        double grow = stepHeight + 1.0E-3;
        double minX = x0 + box.x - box.reach(0) + Math.min(0, delta.x) - grow;
        double minY = y0 + box.y - box.reach(1) + Math.min(0, delta.y) - grow;
        double minZ = z0 + box.z - box.reach(2) + Math.min(0, delta.z) - grow;
        double maxX = x0 + box.x + box.reach(0) + Math.max(0, delta.x) + grow;
        double maxY = y0 + box.y + box.reach(1) + Math.max(0, delta.y) + grow;
        double maxZ = z0 + box.z + box.reach(2) + Math.max(0, delta.z) + grow;
        AABB region = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        Level level = entity.level();
        for (VoxelShape shape : level.getBlockCollisions(entity, region)) {
            addShape(shape, x0, y0, z0);
        }
        for (VoxelShape shape : level.getEntityCollisions(entity, region)) {
            addShape(shape, x0, y0, z0);
        }
        var border = level.getWorldBorder();
        if (border.isInsideCloseToBorder(entity, region)) {
            addShape(border.getCollisionShape(), x0, y0, z0);
        }
        ShipObstacles.collect(entity, region, x0, y0, z0, carriedWith, obstacles);
        // and the rigid bodies, swept as exactly (doc 58 §16)
        obstacles.setExtra(MineBox3DObstacles.at(level, x0, y0, z0, carriedWith, entity));
    }

    /**
     * The base the body is being carried with while its carry is swept ({@link #sweepCarry}), passed through; null
     * otherwise.
     */
    @Nullable
    private MovementBase carriedWith;

    /**
     * {@inheritDoc}
     *
     * <p>The world's up is {@code Entity.move}, which passes through a base it is carried with already (a block base moved
     * first is not in the way of a body that was on it; MineBox3D lets its carrying body be). A turned body's is swept here
     * through the base and touches nothing: the entity's motion and contact flags are its mode's, not the carry's. So is
     * the world's up beside a ship.
     *
     * <p>The world's up keeps the mode's contact flags too. {@code Entity.move} sets {@code onGround} from the move's own
     * fall, and a carry across a deck has none: the carry after the level's tick, the last move of the tick, left a body
     * walking on a sailing boat with vanilla's {@code onGround} false, which everything outside the mover reads (the
     * player model's jump pose, the elytra's start, the server's command checks). And the distances it counts walked,
     * moved and flown, as vanilla counts none for a passenger: the deck's travel bobbed the view and paced the steps.
     */
    @Override
    public void sweepCarry(Vector3f delta, Vector3fc up, @Nullable MovementBase base, SweepResult out) {
        if (MovementUtils.isWorldUp(up) && !besideAShip(delta)) {
            boolean onGround = entity.onGround();
            boolean horizontal = entity.horizontalCollision;
            boolean minor = entity.minorHorizontalCollision;
            boolean vertical = entity.verticalCollision;
            boolean below = entity.verticalCollisionBelow;
            float walked = entity.walkDist;
            float moved = entity.moveDist;
            float flown = entity.flyDist;
            sweep(delta, out);
            entity.setOnGround(onGround);
            entity.horizontalCollision = horizontal;
            entity.minorHorizontalCollision = minor;
            entity.verticalCollision = vertical;
            entity.verticalCollisionBelow = below;
            entity.walkDist = walked;
            entity.moveDist = moved;
            entity.flyDist = flown;
            return;
        }
        sweptHere = true;
        out.reset();
        double x0 = entity.getX();
        double y0 = entity.getY();
        double z0 = entity.getZ();
        if (entity.noPhysics) {
            entity.setPos(x0 + delta.x, y0 + delta.y, z0 + delta.z);
            out.moved.set(delta);
            return;
        }
        var frame = MovementUtils.worldToGravity(up, FLOOR_FRAME.get());
        var box = FLOOR_BOX.get().standing(0, 0, 0, frame, entity.getBbWidth() * 0.5, entity.getBbHeight() * 0.5);
        var result = RESULT.get();
        carriedWith = base;
        try {
            collectObstacles(box, delta, 0.0, x0, y0, z0);
            OrientedMover.move(box, OBSTACLES.get(), delta.x, delta.y, delta.z, 0.0, false, result);
        } finally {
            carriedWith = null;
            releaseObstacles();
        }
        entity.setPos(x0 + result.mx, y0 + result.my, z0 + result.mz);
        out.moved.set((float) result.mx, (float) result.my, (float) result.mz);
        out.horizontalCollision = result.horizontalCollision;
        out.verticalCollision = result.verticalCollision;
        out.onGround = result.onGround;
    }

    /** The obstacles are this move's only: dropped after it, with the level their rigid bodies were asked in. */
    private static void releaseObstacles() {
        OBSTACLES.get().clear();
        MineBox3DObstacles.release();
    }

    private static void addShape(VoxelShape shape, double x0, double y0, double z0) {
        var obstacles = OBSTACLES.get();
        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                obstacles.add(minX - x0, minY - y0, minZ - z0, maxX - x0, maxY - y0, maxZ - z0));
    }

    /** The entity whose sweep's {@code Entity.move} is under way on this thread ({@link #isSweeping}). */
    private static final ThreadLocal<Entity> SWEEPING = new ThreadLocal<>();

    private static final float TICK_SECONDS = 1 / 20f;

    /** Per thread: a server and a client in one process move entities on two. */
    private static final ThreadLocal<BoxList> OBSTACLES = ThreadLocal.withInitial(BoxList::new);

    private static final ThreadLocal<OrientedMover.Result> RESULT = ThreadLocal.withInitial(OrientedMover.Result::new);
    /** The ground a sneaking player looks for under its feet — see {@link #canFallAtLeast}. */
    private static final ThreadLocal<OrientedBox> SLAB = ThreadLocal.withInitial(OrientedBox::new);

    private static final ThreadLocal<SweepHit> PROBE = ThreadLocal.withInitial(SweepHit::new);
    /** The floor check's box, frame and direction — see {@link #floorBelow}: asked every tick of a montage on the ground. */
    private static final ThreadLocal<OrientedBox> FLOOR_BOX = ThreadLocal.withInitial(OrientedBox::new);

    private static final ThreadLocal<Quaternionf> FLOOR_FRAME = ThreadLocal.withInitial(Quaternionf::new);
    private static final ThreadLocal<Vector3f> FLOOR_DOWN = ThreadLocal.withInitial(Vector3f::new);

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

    // read and written in one convention, a body's: a minecart's and a projectile's own are converted both ways
    // (IESEntity.hostLookYaw / hostYRot). Read converted but written raw, a mover lent to a cart turned it a quarter
    // turn on its first tick, and flipped an arrow

    @Override
    public float yaw() {
        return IESEntity.hostLookYaw(entity);
    }

    @Override
    public float pitch() {
        return IESEntity.hostLookPitch(entity);
    }

    @Override
    public float bodyYaw() {
        // a projectile's and a minecart's own conventions read back, as a body's: a mover lent to an arrow flying east
        // started out facing west
        return IESEntity.hostBodyYaw(entity);
    }

    @Override
    public void setLookRotation(float yaw, float pitch) {
        entity.setYRot(IESEntity.hostYRot(entity, yaw));
        entity.setXRot(IESEntity.hostXRot(entity, pitch));
        if (entity instanceof LivingEntity living) {
            // the head follows the look, which is what yRot means on a living entity; otherwise it stays where the
            // last packet or AI decision left it, and a player whose camera we drive looks somewhere the camera is not
            living.setYHeadRot(yaw);
        }
    }

    /**
     * Turns the body without turning the head.
     *
     * <p>Pitch and roll are dropped: a {@code LivingEntity} has one field for a body angle ({@code yBodyRot}) and a
     * plain {@code Entity} has none. The full orientation stays on the mover, where it is replicated and where our own
     * renderers read it. Writing pitch into {@code xRot} would corrupt it: {@code xRot} is where the entity is looking,
     * which ray casts and the camera use.
     *
     * <p>{@code yBodyRotO} is deliberately not written: it is last tick's value, captured at the top of
     * {@code LivingEntity.tick} for the renderer to interpolate from, and overwriting it would snap the body to every
     * new angle instead of sweeping to it.
     *
     * <p>On a plain {@code Entity} this does nothing. Its one pair of angles means where it is looking, and while
     * nothing is steering the mover writes the same value there through {@link #setLookRotation} anyway, so an
     * unsteered {@code studio_entity} points where it walks and a steered one keeps a look direction that means what
     * vanilla thinks it means.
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
     * Puts the body down somewhere it fits, lifting it clear of geometry if the exact spot is solid: Unreal's
     * {@code AActor::TeleportTo}, which does its own encroachment resolve and can refuse.
     *
     * <p>Not a plain {@code setPos}: a body placed inside a block suffocates, and vanilla's push-out then moves it
     * somewhere the mover did not decide and cannot predict. So a teleport either lands the body somewhere it fits or
     * does not happen, the same two outcomes Unreal has.
     *
     * <p>Not a sweep: it does not trace the path and stop at the first obstruction (that is a very fast move,
     * {@code LinearVelocityMove}). It resolves the destination only.
     *
     * @return whether a spot was found, and the body moved
     */
    @Override
    public boolean teleportResolved(double x, double y, double z) {
        AABB box = entity.getBoundingBox();
        double height = box.getYsize();
        double halfWidth = box.getXsize() * 0.5;
        for (int step = 0; step <= RESOLVE_STEPS; step++) {
            double candidateY = y + step * RESOLVE_STEP_HEIGHT;
            AABB at = new AABB(
                    x - halfWidth, candidateY, z - halfWidth, x + halfWidth, candidateY + height, z + halfWidth);
            if (ShipObstacles.noCollision(entity, at)) {
                teleportTo(x, candidateY, z);
                return true;
            }
        }
        return false;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The same resolve for a turned body (doc 43 R9.5): lifted along its own up, and tried with its box stood along
     * that, against what its sweep collides with, so a body teleported into the wall it walks on comes out of the wall's
     * face, not up the wall.
     */
    @Override
    public boolean teleportResolved(double x, double y, double z, Vector3fc up) {
        if (MovementUtils.isWorldUp(up)) {
            return teleportResolved(x, y, z);
        }
        var frame = MovementUtils.worldToGravity(up, new Quaternionf());
        var box = new OrientedBox().standing(0, 0, 0, frame, entity.getBbWidth() * 0.5, entity.getBbHeight() * 0.5);
        Vector3f still = new Vector3f();
        for (int step = 0; step <= RESOLVE_STEPS; step++) {
            double lift = step * RESOLVE_STEP_HEIGHT;
            double atX = x + up.x() * lift;
            double atY = y + up.y() * lift;
            double atZ = z + up.z() * lift;
            boolean blocked;
            try {
                collectObstacles(box, still, 0.0, atX, atY, atZ);
                blocked = OBSTACLES.get().sweep(box, 0.0, 0.0, 0.0, PROBE.get());
            } finally {
                releaseObstacles();
            }
            if (!blocked) {
                teleportTo(atX, atY, atZ);
                return true;
            }
        }
        return false;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Vanilla's {@code findFreePosition}, which its pose change uses: the nearest centre at which the box, as it now
     * stands, touches no block, between its centre on the same feet and its centre as it stood along {@code was}. On a
     * wall given its gravity back that is upright against the wall's face; on a ceiling, hanging where it hung.
     *
     * <p>That search knows blocks alone. Where its answer is inside something else the sweeps stop at (a prefab's solid,
     * a rigid body, a boat), the box turns about its middle, which was clear, and is swept from there to its place on the
     * same feet as far as it goes.
     */
    @Override
    public boolean fitAfterTurn(Vector3fc was, Vector3fc up) {
        if (entity.noPhysics) {
            return false;
        }
        double halfWidth = entity.getBbWidth() * 0.5;
        double halfHeight = entity.getBbHeight() * 0.5;
        double x0 = entity.getX();
        double y0 = entity.getY();
        double z0 = entity.getZ();
        OrientedBox before = new OrientedBox()
                .standing(0, 0, 0, MovementUtils.worldToGravity(was, new Quaternionf()), halfWidth, halfHeight);
        OrientedBox after = new OrientedBox()
                .standing(0, 0, 0, MovementUtils.worldToGravity(up, new Quaternionf()), halfWidth, halfHeight);
        double standingX = after.x;
        double standingY = after.y;
        double standingZ = after.z;
        Vec3 standing = new Vec3(x0 + standingX, y0 + standingY, z0 + standingZ);
        // a hair thick, as vanilla's: a box flat along an axis is no shape at all
        AABB between = new AABB(standing, new Vec3(x0 + before.x, y0 + before.y, z0 + before.z)).inflate(1.0E-6);
        Vec3 free = entity.level()
                .findFreePosition(
                        entity,
                        Shapes.create(between),
                        standing,
                        after.reach(0) * 2,
                        after.reach(1) * 2,
                        after.reach(2) * 2)
                .orElse(null);
        if (free != null) {
            after.offset(free.x - standing.x, free.y - standing.y, free.z - standing.z);
        }
        Vector3f back = new Vector3f(
                (float) (standingX - before.x), (float) (standingY - before.y), (float) (standingZ - before.z));
        OrientedBox middle = new OrientedBox().set(after);
        middle.x = before.x;
        middle.y = before.y;
        middle.z = before.z;
        try {
            collectObstacles(middle, back, 0.0, x0, y0, z0);
            SweepHit inside = PROBE.get();
            if (OBSTACLES.get().sweep(after, 0.0, 0.0, 0.0, inside) && inside.startPenetrating) {
                OrientedMover.move(
                        middle, OBSTACLES.get(), back.x, back.y, back.z, 0.0, false, new OrientedMover.Result());
                after.set(middle);
            }
        } finally {
            releaseObstacles();
        }
        double movedX = after.x - standingX;
        double movedY = after.y - standingY;
        double movedZ = after.z - standingZ;
        if (movedX * movedX + movedY * movedY + movedZ * movedZ < 1.0E-12) {
            return false;
        }
        entity.setPos(x0 + movedX, y0 + movedY, z0 + movedZ);
        return true;
    }

    /**
     * How far up a blocked destination may be lifted, and in what increments. Upwards only, and not far: searching
     * outwards in every direction finds a spot for almost any destination, and a teleport that lands four blocks from
     * where it was aimed is one the author cannot reason about. Failing is the honest answer, and the caller is told.
     */
    private static final int RESOLVE_STEPS = 4;

    private static final double RESOLVE_STEP_HEIGHT = 0.5;
}
