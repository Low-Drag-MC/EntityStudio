package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Notices that a sweep was blocked</b>, so something can react to it — Unreal's
 * {@code HandleImpact}, at the one place we own.
 *
 * <h2>⭐ A wrapper around the executor rather than a change to the modes</h2>
 *
 * <p>Every mode already sweeps and already reads the collision flags; six of them would have had to
 * be edited to report one, and the seventh somebody writes would silently not. The solver is handed
 * an executor by its caller, so wrapping <i>that</i> catches every sweep any mode will ever make,
 * including a mode from another mod — and {@code core/movement} does not change at all, which keeps
 * the replayed simulation exactly as pure as it was.
 *
 * <h2>⚠️ The normal is axis aligned, and that is not an approximation here</h2>
 *
 * <p>Vanilla's {@code Entity.move} reports no normal: what comes back is a position. So the normal
 * is derived from <b>which axes lost travel</b> — asked for 0.3 east, got 0.0 ⇒ something pushed
 * back west. In a world of axis-aligned boxes that is the true normal of the face that stopped you,
 * not a rounding of it. A slab corner clipping two axes at once gives the diagonal, which is also
 * right.
 *
 * <h2>⚠️⚠️ Standing on the floor is not an impact</h2>
 *
 * <p>Gravity pulls a standing body into the ground on every single tick, and the ground stops it on
 * every single tick. Reporting that would fire the event twenty times a second for every body in
 * the world that is not falling. So while the body <b>begins the tick grounded</b>, only what was
 * taken horizontally counts; the tick it lands on is not grounded yet, which is why a landing is
 * still reported and is flagged as one.
 */
public final class ImpactRecorder implements MoveExecutor {

    /**
     * Blocks per second below which a stopped sweep is not worth telling anybody about.
     *
     * <p>Not a threshold on "was there a collision" — that is a flag and it is exact — but on
     * <b>how much it cost</b>, which is what separates brushing a corner from running into a wall.
     * Half a block per second is an eighth of a walk: fast enough to be a collision somebody could
     * see, slow enough that nothing real is filtered out.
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
     * @param startedGrounded whether the body was standing on something when the tick began — see
     *                        the class note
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
     * What happened, as something to hand a script. Only meaningful after {@link #hasImpact()}.
     *
     * <p>Allocates, once, on a tick that had an impact — which is the tick something is about to
     * react to. The accumulation above allocates nothing, which is the part that runs every tick.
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
     * <p>Recorded in the body's frame (doc 43): its floor is along its up, so "the vertical loss of a
     * body that was already standing" is the loss along that up. What a script is handed is turned
     * back into the world.
     */
    @Override
    public void sweep(Vector3f delta, org.joml.Vector3fc up, SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.sweep(delta, up, out);
        recordAlong(delta, up, out);
    }

    /** The carry, recorded as any sweep is: a platform carrying the body into a wall stops it as walking into one does. */
    @Override
    public void sweepCarry(
            Vector3f delta,
            org.joml.Vector3fc up,
            @Nullable com.lowdragmc.entitystudio.core.movement.MovementBase base,
            SweepResult out) {
        if (delegate == null) {
            out.reset();
            return;
        }
        delegate.sweepCarry(delta, up, base, out);
        recordAlong(delta, up, out);
    }

    private void recordAlong(Vector3f delta, org.joml.Vector3fc up, SweepResult out) {
        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {
            record(delta, out.moved, out);
            return;
        }
        Vector3f localDelta =
                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(up, new Vector3f(delta));
        Vector3f localMoved =
                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(up, new Vector3f(out.moved));
        if (record(localDelta, localMoved, out)) {
            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, normal);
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
    public boolean isFree(org.joml.Vector3f offset) {
        return delegate != null && delegate.isFree(offset);
    }

    @Override
    public float floorBelow(float maxDistance, org.joml.Vector3fc up) {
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
    public void putDown(float distance, org.joml.Vector3fc up, SweepResult out) {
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
        // ⚠️ The vertical loss of a body that was already standing is gravity meeting the floor,
        // which happens every tick and is not an event. Dropped before the speed is measured, so a
        // standing body pressed against a wall still reports the wall.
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
        // ⚠️ The vertical axis is left out for a grounded body for the same reason its loss was:
        // otherwise every wall a walking body touches would report a normal tilted upwards by the
        // floor it is standing on.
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
