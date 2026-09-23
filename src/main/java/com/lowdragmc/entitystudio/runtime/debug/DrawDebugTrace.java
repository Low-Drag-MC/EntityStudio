package com.lowdragmc.entitystudio.runtime.debug;

/**
 * <b>How long a query draws itself</b> — Unreal's {@code EDrawDebugTrace::Type}
 * ({@code KismetSystemLibrary.h:29–39}), the dropdown on every Kismet trace node.
 */
public enum DrawDebugTrace {
    /** Nothing is drawn. */
    NONE,
    /** Until the next tick of the side that asked — every tick, for a query asked every tick. */
    FOR_ONE_FRAME,
    /** For the query's draw time, in seconds. */
    FOR_DURATION,
    /** Until {@link DebugDraw#flushPersistent} — Unreal's {@code FlushPersistentDebugLines}. */
    PERSISTENT;

    /** Unreal's reading ({@code KismetTraceUtils.cpp}): only {@link #PERSISTENT} stays for good. */
    public boolean persistent() {
        return this == PERSISTENT;
    }

    /** ...and only {@link #FOR_DURATION} lives for the draw time; the rest ask for one frame. */
    public float lifeTime(float drawTime) {
        return this == FOR_DURATION ? drawTime : 0f;
    }
}
