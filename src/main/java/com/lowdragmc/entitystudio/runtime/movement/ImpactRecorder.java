package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Notices that a sweep was blocked, so something can react — Unreal's {@code HandleImpact}, at the one place we own.
 *
 * <p>A wrapper around the executor rather than a change to the modes: editing every mode to report would miss the
 * next one somebody writes. The solver is handed an executor by its caller, so wrapping it catches every sweep of
 * every mode, another mod's included, and {@code core/movement} stays untouched and the replayed simulation pure.
 *
 * <p>The normal is axis aligned, and that is exact here: vanilla's {@code Entity.move} returns a position, not a
 * normal, so it is derived from which axes lost travel (asked 0.3 east, got 0 ⇒ pushed back west). Among axis-aligned
 * boxes that is the true face normal; a corner clipping two axes gives the diagonal, also right.
 *
 * <p>Standing on the floor is not an impact: gravity presses every standing body into the ground every tick. So while
 * the body begins the tick grounded, only horizontal loss counts. The tick it lands on is not grounded yet, so a
 * landing is still reported, and flagged as one.
 */
public final class ImpactRecorder implements MoveExecutor {

    /**
     * Blocks per second of lost speed below which a stopped sweep is not reported. A threshold on how much the
     * collision cost (the collision itself is an exact flag): it separates brushing a corner from running into a wall.
     * Half a block per second is an eighth of a walk.
     */
    public static final float MIN_LOST_SPEED = 0.5f;

    @Nullable
    private MoveExecutor delegate;

    @Nullable
    private MoveState state;

    private float dt = 1f / 20f;
    private boolean startedGrounded;

    // the worst impact of this tick, accumulated
    private boolean hit;
    private boolean landing;
    private float lostSpeed;
    private String modeId = "";
    private final Vector3f normal = new Vector3f();
    private final Vector3f attempted = new Vector3f();
    private final Vector3f achieved = new Vector3f();

    private final Vector3f lost = new Vector3f();

    /**
     * Arms the recorder for one tick.
     *
     * @param startedGrounded whether the body was standing on something when the tick began (see the class comment)
     */
    public MoveExecutor begin(MoveExecutor delegate, MoveState state, float dt, boolean startedGrounded) {
        this.delegate = delegate;
        this.state = state;
        this.dt = dt > 1e-6f ? dt : 1f / 20f;
        this.startedGrounded = startedGrounded;
        hit = false;
        landing = false;
        lostSpeed = 0f;
        modeId = "";
        return this;
    }

    /** Whether this tick was stopped by anything worth reporting. */
    public boolean hasImpact() {
        return hit;
    }

    /**
     * What happened, as something to hand a script. Only meaningful after {@link #hasImpact()}. Allocates, only on a
     * tick with an impact; the per-sweep accumulation allocates nothing.
     */
    public MovementImpact impact() {
        return new MovementImpact(
                null,
                modeId,
                new Vector3f(normal),
                new Vector3f(attempted),
                new Vector3f(achieved),
                lostSpeed,
                landing);
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.sweep(delta, out);
        record(delta, out.moved, out);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Recorded in the body's frame (doc 43): its floor is along its up, so a standing body's dropped loss is the
     * loss along that up. What a script is handed is turned back into the world.
     */
    @Override
    public void sweep(Vector3f delta, Vector3fc up, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.sweep(delta, up, out);
        recordAlong(delta, up, out);
    }

    /** The carry, recorded as any sweep is: a platform carrying the body into a wall stops it as walking into one does. */
    @Override
    public void sweepCarry(Vector3f delta, Vector3fc up, @Nullable MovementBase base, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.sweepCarry(delta, up, base, out);
        recordAlong(delta, up, out);
    }

    private void recordAlong(Vector3f delta, Vector3fc up, SweepResult out) {
        if (MovementUtils.isWorldUp(up)) {
            record(delta, out.moved, out);
            return;
        }
        Vector3f localDelta = MovementUtils.worldToLocal(up, new Vector3f(delta));
        Vector3f localMoved = MovementUtils.worldToLocal(up, new Vector3f(out.moved));
        if (record(localDelta, localMoved, out)) {
            MovementUtils.localToWorld(up, normal);
            attempted.set(delta);
            achieved.set(out.moved);
        }
    }

    /** A question, not a move: nothing to record. */
    @Override
    public float floorBelow(float maxDistance) {
        return delegate == null ? Float.POSITIVE_INFINITY : delegate.floorBelow(maxDistance);
    }

    @Override
    public boolean isFree(Vector3f offset) {
        return delegate != null && delegate.isFree(offset);
    }

    @Override
    public float floorBelow(float maxDistance, Vector3fc up) {
        return delegate == null ? Float.POSITIVE_INFINITY : delegate.floorBelow(maxDistance, up);
    }

    /** Onto a floor it was already over: not an impact. */
    @Override
    public void putDown(float distance, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.putDown(distance, out);
    }

    @Override
    public void putDown(float distance, Vector3fc up, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.putDown(distance, up, out);
    }

    /** @return whether this sweep is the tick's worst impact so far, and was kept */
    private boolean record(Vector3f delta, Vector3f moved, SweepResult out) {
        if (!out.horizontalCollision && !out.verticalCollision) {
            return false;
        }
        lost.set(delta).sub(moved);
        // a standing body's vertical loss is gravity meeting the floor; dropped before the speed is measured, so
        // one pressed against a wall still reports the wall
        boolean grounded = startedGrounded;
        if (grounded) {
            lost.y = 0f;
        }
        float speed = lost.length() / dt;
        if (speed < MIN_LOST_SPEED || speed <= lostSpeed) {
            return false; // nothing worth saying, or a lesser bump than one already recorded this tick
        }
        hit = true;
        lostSpeed = speed;
        landing = !grounded && out.verticalCollision && delta.y < 0f;
        modeId = state == null ? "" : state.modeId;
        attempted.set(delta);
        achieved.set(moved);
        // no vertical axis for a grounded body either, or every wall it touches reports a normal tilted up by the floor
        normal.set(pushBack(delta.x, moved.x), grounded ? 0f : pushBack(delta.y, moved.y), pushBack(delta.z, moved.z));
        if (normal.lengthSquared() > 1e-8f) {
            normal.normalize();
        } else {
            normal.set(0f, 1f, 0f); // flagged but axis-less: the least wrong answer is "upward"
        }
        return true;
    }

    /** −1, +1 or 0: which way the face that stopped {@code asked} is pointing. */
    private static float pushBack(float asked, float got) {
        if (Math.abs(asked - got) <= 1e-4f) {
            return 0f;
        }
        return asked > 0f ? -1f : asked < 0f ? 1f : 0f;
    }
}
