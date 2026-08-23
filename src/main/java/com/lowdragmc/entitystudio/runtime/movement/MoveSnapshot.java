package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;

/**
 * Everything a rollback has to put back — <b>which is more than {@link MoveState}.</b>
 *
 * <p>{@code MoveState} deliberately does not hold a position: the world owns that, and a second copy
 * could disagree with the first. Correct, and it means restoring a state is not restoring a mover.
 * A replay that resumed the right velocity from the wrong place would diverge from its first tick,
 * and every assertion about "the same inputs give the same answer" would be measuring nothing.
 *
 * <p>So position lives here, in the <b>backend's</b> record rather than in the simulation's state —
 * the same division Mover draws, where its network-prediction backend owns the buffers and the
 * component owns only what one tick reads.
 *
 * <p><b>The distance counters are here for a subtler reason.</b> {@code Entity.move} accumulates
 * {@code walkDist}, {@code moveDist}, {@code flyDist} and {@code fallDistance} as a side effect, and
 * a replay walks the same ground a second time. Capturing them means the restore un-counts the
 * original run, so the replay's own accumulation lands on the same total instead of double. Without
 * it a predicted character's step sounds and view bob drift further out of step the more corrections
 * it receives — nothing throws, it just gets progressively wrong.
 *
 * <p><b>What a snapshot cannot undo:</b> anything {@code move} did to the <i>world</i>. Block-entry
 * effects ({@code Block.entityInside} — cobwebs, cactus, portals, pressure plates) fire again on
 * every replayed tick and there is no per-call way to suppress them without either owning the
 * collider or a mixin on {@code Entity.checkInsideBlocks}. Recorded here rather than glossed:
 * replaying through a cactus hurts twice.
 */
public final class MoveSnapshot {

    private final MoveState state = new MoveState();
    private double x;
    private double y;
    private double z;
    private float walkDist;
    private float moveDist;
    private float flyDist;
    private float fallDistance;
    private boolean taken;

    public MoveState state() {
        return state;
    }

    /**
     * Where the mover was. <b>Doubles, and they must stay doubles.</b>
     *
     * <p>Minecraft world coordinates run to 30,000,000 and a float has 24 bits of mantissa: at
     * x = 3,000,000 one float step is a quarter of a block. Anything comparing these has to subtract
     * first and narrow the difference after — the same trap {@code EntityMovementTarget} documents,
     * and one that made the first version of this class's own tests compare positions to a tolerance
     * six thousand times smaller than the representation could hold.
     */
    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    /** Records the mover and the entity as they are right now. Allocation-free after the first call. */
    public void capture(MovementComponent mover, Entity entity) {
        state.copyFrom(mover.state());
        x = entity.getX();
        y = entity.getY();
        z = entity.getZ();
        walkDist = entity.walkDist;
        moveDist = entity.moveDist;
        flyDist = entity.flyDist;
        fallDistance = entity.fallDistance;
        taken = true;
    }

    /** Puts both back. Does nothing if nothing was ever captured. */
    public void restore(MovementComponent mover, Entity entity) {
        if (!taken) {
            return;
        }
        mover.state().copyFrom(state);
        entity.setPos(x, y, z);
        // and the orientation with it — but only into the state, which is where it lives.
        //
        // This used to write it onto the entity as well, on the argument that the world draws the
        // entity's copy. It does not any more: there is exactly one writer of a body angle now
        // ({@code MovementComponent.applyOrientation}, once per tick, after the backend has run),
        // and a rollback is inside that tick. So the copy on the entity is re-established by the
        // same line that establishes it every other tick, and nothing here has to know whether the
        // host has a body angle to write, whether this mover owns it, or whether the look direction
        // belongs to a camera that must not be yanked sideways by a correction.
        //
        // Nothing reads the entity's angles between here and there: the solver takes its facing from
        // the state, and {@code Entity.move} does not care which way a body points.
        entity.walkDist = walkDist;
        entity.moveDist = moveDist;
        entity.flyDist = flyDist;
        entity.fallDistance = fallDistance;
    }

}
