package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;

/**
 * Everything a rollback has to put back — <b>which is more than {@link MoveState}.</b>
 *
 * <p>Not the position, though. That used to be the whole reason this class existed: the state
 * deliberately held no location, so restoring a state was not restoring a mover, and a replay that
 * resumed the right velocity from the wrong place would diverge from its first tick. The state
 * holds one now, base-relative and all, so the position comes back with it and there is exactly one
 * copy of it instead of three ({@code MoveState}, here, and {@link MoveCorrection}).
 *
 * <p><b>What is left is the part of a rollback that is not simulation state at all.</b>
 * {@code Entity.move} accumulates {@code Entity.move} accumulates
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
    private float walkDist;
    private float moveDist;
    private float flyDist;
    private float fallDistance;
    private boolean taken;

    public MoveState state() {
        return state;
    }

    /**
     * Where the mover was, world space. <b>Doubles, and they must stay doubles.</b>
     *
     * <p>Minecraft world coordinates run to 30,000,000 and a float has 24 bits of mantissa: at
     * x = 3,000,000 one float step is a quarter of a block. Anything comparing these has to subtract
     * first and narrow the difference after — the same trap {@code EntityMovementTarget} documents,
     * and one that made the first version of this class's own tests compare positions to a tolerance
     * six thousand times smaller than the representation could hold.
     *
     * <p>Read out of the captured state, not held beside it: a snapshot of a mover standing on a
     * moving platform names a place on the <i>platform</i>, and asking three ticks later gives the
     * place that spot has travelled to since.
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
        // ⚠️ The ENTITY's position, written into the copied state rather than trusted to already be
        // in it. The two agree during an ordinary tick — the state is synced from the entity at the
        // top of one — and they are exactly what a caller composing a correction by hand disagrees
        // about: "put the body here and take the picture" has to mean something, and it means this.
        // Base-relative storage survives it, because the captured base transform came with the copy.
        state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        walkDist = entity.walkDist;
        moveDist = entity.moveDist;
        flyDist = entity.flyDist;
        fallDistance = entity.fallDistance;
        taken = true;
    }

    /**
     * Records the state {@code encoded} carries — a correction's — decoded against {@code mover}'s
     * shape, with the entity's distances as they are now. Where the body is, is the decoded state's
     * to say; what the bytes do not carry is the mover's own.
     *
     * <p>⚠️ Neither the mover nor the entity is touched. This decoded straight into the mover once,
     * and the rollback that followed had nothing left to compare its restore against: which
     * modifiers a correction brought in or took away is a difference between two states, and one
     * written over the other is no difference at all.
     *
     * @return false when the bytes describe a shape this side does not share — nothing was taken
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
        // ⚠️ Out of the restored state, and after restoring it. On a moving platform the two are not
        // the same answer: the state names a place on the platform together with where the platform
        // was, so this is where the body stood at the moment being restored — and the next live tick
        // catches it up to where that place has travelled to since, through a sweep, because the
        // captured transform came back with the state too.
        entity.setPos(state.locationX(), state.locationY(), state.locationZ());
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
