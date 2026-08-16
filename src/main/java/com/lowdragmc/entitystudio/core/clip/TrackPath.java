package com.lowdragmc.entitystudio.core.clip;

/** Which local-pose channel a {@link Track} animates. */
public enum TrackPath {
    TRANSLATION(3),
    ROTATION(4),
    SCALE(3);

    private final int components;

    TrackPath(int components) {
        this.components = components;
    }

    public int components() {
        return components;
    }
}
