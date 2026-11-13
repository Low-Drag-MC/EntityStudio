package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Keeps {@link MoveState}'s location true while the tick is still running. It is read from the world at the start of
 * a tick and would otherwise be out of date for anything inside the tick that reads it — the plane constraint asks
 * how far off its plane the body is after a mode has already swept, on a tick the solver sliced in two.
 *
 * <p>It adds what the sweep achieved, not what was asked for, which is why it is here and not in the solver's
 * arithmetic: a body stopped by a wall, stepped up onto a slab or shoved out of a block it stood inside moved by
 * something other than the delta it was handed, and that answer only exists on the far side of the executor.
 */
final class LocationTracker implements MoveExecutor {

    private MoveExecutor delegate;
    private MoveState state;

    MoveExecutor begin(MoveExecutor delegate, MoveState state) {
        this.delegate = delegate;
        this.state = state;
        return this;
    }

    @Override
    public void sweep(Vector3f delta, SweepResult out) {
        delegate.sweep(delta, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public void sweep(Vector3f delta, Vector3fc up, SweepResult out) {
        delegate.sweep(delta, up, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public void sweepCarry(Vector3f delta, Vector3fc up, @Nullable MovementBase base, SweepResult out) {
        delegate.sweepCarry(delta, up, base, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public float floorBelow(float maxDistance) {
        return delegate.floorBelow(maxDistance);
    }

    @Override
    public float floorBelow(float maxDistance, Vector3fc up) {
        return delegate.floorBelow(maxDistance, up);
    }

    @Override
    public boolean isFree(Vector3f offset) {
        return delegate.isFree(offset);
    }

    @Override
    public void putDown(float distance, SweepResult out) {
        delegate.putDown(distance, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public void putDown(float distance, Vector3fc up, SweepResult out) {
        delegate.putDown(distance, up, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }
}
