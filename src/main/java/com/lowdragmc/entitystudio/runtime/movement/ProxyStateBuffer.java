package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import org.jetbrains.annotations.Nullable;

/**
 * What the server said about one body, frame by frame — the per-body frame buffer of Unreal's interpolation service
 * ({@code TFixedInterpolateService}), for a client's copy of a body somebody else moves.
 *
 * <p>Absence is the message, as on the wire ({@code ESStateWire}): a frame the server said nothing about this body in
 * is a frame it did not change in, so the state at a frame is the newest heard at or before it, and nothing in between
 * is made up. The server sends every player a frame every tick, so this is exact.
 *
 * <p>Thirty-two frames, a second and a half: the timeline never runs more than {@code ProxyTimeline.MAX_FRAMES} behind
 * the newest, and a body silent for longer keeps its newest state, which is what it still is.
 */
final class ProxyStateBuffer {

    private static final int CAPACITY = 32;

    private final long[] frames = new long[CAPACITY];
    private final MoveState[] states = new MoveState[CAPACITY];
    /** Where the newest is; -1 when empty. */
    private int newest = -1;

    private int size;

    /**
     * Files {@code state} under {@code frame}, over the newest when it is the same frame (a snapshot and a difference
     * the same tick) or, never in practice, an earlier one.
     */
    void put(long frame, MoveState state) {
        if (size > 0 && frames[newest] >= frame) {
            states[newest].copyFrom(state);
            return;
        }
        newest = (newest + 1) % CAPACITY;
        if (states[newest] == null) {
            states[newest] = new MoveState();
        }
        states[newest].copyFrom(state);
        frames[newest] = frame;
        size = Math.min(size + 1, CAPACITY);
    }

    /**
     * The state at {@code frame}: the newest heard at or before it, or for an earlier frame the oldest held. Null when
     * nothing has been heard.
     */
    @Nullable
    MoveState at(long frame) {
        if (size == 0) {
            return null;
        }
        int index = newest;
        for (int n = 0; n < size; n++) {
            if (frames[index] <= frame) {
                return states[index];
            }
            if (n < size - 1) {
                index = (index - 1 + CAPACITY) % CAPACITY;
            }
        }
        return states[index];
    }

    /** The frame of the newest state held, or {@code Long.MIN_VALUE}. */
    long newestFrame() {
        return size == 0 ? Long.MIN_VALUE : frames[newest];
    }

    void clear() {
        newest = -1;
        size = 0;
    }
}
