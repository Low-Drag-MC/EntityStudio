package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;

/**
 * Everything a rollback has to put back, which is more than {@link MoveState}. The position is in the state
 * (base-relative), so it comes back with it; what is left here is what is not simulation state at all.
 *
 * <p>{@code Entity.move} accumulates {@code walkDist}, {@code moveDist}, {@code flyDist} and {@code fallDistance} as a
 * side effect, and a replay walks the same ground again. Restoring them un-counts the original run so the replay lands
 * on the same total, not double; otherwise a predicted character's step sounds and view bob drift further out with
 * every correction.
 *
 * <p>A snapshot cannot undo what {@code move} did to the world: block-entry effects ({@code Block.entityInside} —
 * cobwebs, cactus, portals, pressure plates) fire again on every replayed tick, and suppressing them would take owning
 * the collider or a mixin on {@code Entity.checkInsideBlocks}. Replaying through a cactus hurts twice.
 */
public final class MoveSnapshot {

    private final MoveState state = new MoveState();
    private float walkDist;
    private float moveDist;
    private float flyDist;
    private float fallDistance;
    private boolean taken;

    public MoveState state() {
        return state;
    }

    /**
     * Where the mover was, world space. Doubles, and they must stay doubles: at x = 3,000,000 one float step is a
     * quarter of a block, so anything comparing these subtracts first and narrows the difference after.
     *
     * <p>Read out of the captured state, not held beside it: on a moving platform the snapshot names a place on the
     * platform, and asking three ticks later gives where that spot has travelled to since.
     */
    public double x() {
        return state.locationX();
    }

    public double y() {
        return state.locationY();
    }

    public double z() {
        return state.locationZ();
    }

    /** Records the mover and the entity as they are right now. Allocation-free after the first call. */
    public void capture(MovementComponent mover, Entity entity) {
        state.copyFrom(mover.state());
        // the entity's position, written into the copy rather than trusted to be in it: they agree in an ordinary
        // tick, but a caller composing a correction by hand puts the body somewhere and then takes the picture.
        // Base-relative storage survives it, because the captured base transform came with the copy.
        state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        walkDist = entity.walkDist;
        moveDist = entity.moveDist;
        flyDist = entity.flyDist;
        fallDistance = entity.fallDistance;
        taken = true;
    }

    /**
     * Records the state a correction's bytes carry, decoded against {@code mover}'s shape, with the entity's distances
     * as they are now. Where the body is comes from the decoded state; what the bytes do not carry is the mover's own.
     *
     * <p>Neither the mover nor the entity is touched: the rollback compares its restore against them (which modifiers a
     * correction brought or took away is a difference between two states), and decoding straight into the mover left
     * nothing to compare.
     *
     * @return false when the bytes describe a shape this side does not share; nothing was taken
     */
    boolean captureEncoded(byte[] encoded, MovementComponent mover, Entity entity) {
        taken = false;
        state.copyFrom(mover.state());
        if (!MoveStateCodec.read(encoded, mover, state)) {
            return false;
        }
        walkDist = entity.walkDist;
        moveDist = entity.moveDist;
        flyDist = entity.flyDist;
        fallDistance = entity.fallDistance;
        taken = true;
        return true;
    }

    /** Puts both back. Does nothing if nothing was ever captured. */
    public void restore(MovementComponent mover, Entity entity) {
        if (!taken) {
            return;
        }
        mover.state().copyFrom(state);
        // out of the restored state, after restoring it: on a moving platform this is where the body stood at the
        // restored moment (the state carries where the platform was), and the next live tick sweeps it to where that
        // place has travelled since
        entity.setPos(state.locationX(), state.locationY(), state.locationZ());
        // the orientation only into the state: MovementComponent.applyOrientation is the one writer of body angles,
        // once per tick after the backend ran, and a rollback is inside that tick. So this need not know whether the
        // host has a body angle, whether this mover owns it, or whether the look is a camera a correction must not
        // yank. Nothing reads the entity's angles in between: the solver faces by the state, and Entity.move does not
        // care which way a body points.
        entity.walkDist = walkDist;
        entity.moveDist = moveDist;
        entity.flyDist = flyDist;
        entity.fallDistance = fallDistance;
    }
}
