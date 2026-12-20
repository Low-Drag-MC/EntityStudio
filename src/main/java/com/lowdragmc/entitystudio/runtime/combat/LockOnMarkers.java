package com.lowdragmc.entitystudio.runtime.combat;

/** Which of a target lock's two markers are drawn, in one perspective ({@link LockOnPerspective}). */
public enum LockOnMarkers {
    /** The marker on the body, and the edge marker while the body is off the screen. */
    BOTH,
    /** The marker only: nothing while the body is off the screen. */
    MARKER,
    /** The edge marker only: nothing while the body is on the screen. */
    EDGE_MARKER,
    NONE;

    public boolean marker() {
        return this == BOTH || this == MARKER;
    }

    public boolean edgeMarker() {
        return this == BOTH || this == EDGE_MARKER;
    }
}
