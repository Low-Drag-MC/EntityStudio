package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Keeps {@link MoveState}'s location true while the tick is still running.</b>
 *
 * <p>The state's location is established from the world at the start of a tick and would otherwise
 * be a tick out of date by the time anything inside the tick read it — which matters because
 * something does: the plane constraint asks "how far off your plane are you" <i>after</i> a mode has
 * already swept, on a tick the solver sliced in two.
 *
 * <p>⚠️ It adds what the sweep <b>achieved</b>, not what was asked for, and the difference is the
 * whole value of doing it here rather than in the solver's arithmetic: a body stopped by a wall, a
 * body stepped up onto a slab and a body shoved out of a block it was standing inside all moved by
 * something other than the delta they were handed. That answer only exists on the far side of the
 * executor.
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
    public void sweep(Vector3f delta, org.joml.Vector3fc up, SweepResult out) {
        delegate.sweep(delta, up, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public void sweepCarry(Vector3f delta, org.joml.Vector3fc up, @Nullable MovementBase base, SweepResult out) {
        delegate.sweepCarry(delta, up, base, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }

    @Override
    public float floorBelow(float maxDistance) {
        return delegate.floorBelow(maxDistance);
    }

    @Override
    public float floorBelow(float maxDistance, org.joml.Vector3fc up) {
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
    public void putDown(float distance, org.joml.Vector3fc up, SweepResult out) {
        delegate.putDown(distance, up, out);
        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);
    }
}
