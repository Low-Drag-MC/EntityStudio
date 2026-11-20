package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * Which of an element's four transforms: the initial one (the rig as authored, what a reset goes back to) or the
 * current one (this frame's), each in its parent's frame (local) or in the rig's own (global).
 *
 * <p>Of each local and global pair the hierarchy keeps one and derives the other on demand, so a write of either is
 * cheap and a read costs only what changed above it.
 *
 * @implNote Unreal's {@code ERigTransformType}, in the same order.
 */
public enum RigTransformType {
    INITIAL_LOCAL,
    CURRENT_LOCAL,
    INITIAL_GLOBAL,
    CURRENT_GLOBAL;

    static final int COUNT = 4;

    public boolean isLocal() {
        return this == INITIAL_LOCAL || this == CURRENT_LOCAL;
    }

    public boolean isGlobal() {
        return !isLocal();
    }

    public boolean isInitial() {
        return this == INITIAL_LOCAL || this == INITIAL_GLOBAL;
    }

    public boolean isCurrent() {
        return !isInitial();
    }

    /** The same pose in the other frame. */
    public RigTransformType swapLocalAndGlobal() {
        return switch (this) {
            case INITIAL_LOCAL -> INITIAL_GLOBAL;
            case CURRENT_LOCAL -> CURRENT_GLOBAL;
            case INITIAL_GLOBAL -> INITIAL_LOCAL;
            case CURRENT_GLOBAL -> CURRENT_LOCAL;
        };
    }

    public RigTransformType makeLocal() {
        return isInitial() ? INITIAL_LOCAL : CURRENT_LOCAL;
    }

    public RigTransformType makeGlobal() {
        return isInitial() ? INITIAL_GLOBAL : CURRENT_GLOBAL;
    }

    public RigTransformType makeInitial() {
        return isLocal() ? INITIAL_LOCAL : INITIAL_GLOBAL;
    }

    public RigTransformType makeCurrent() {
        return isLocal() ? CURRENT_LOCAL : CURRENT_GLOBAL;
    }

    public static RigTransformType local(boolean initial) {
        return initial ? INITIAL_LOCAL : CURRENT_LOCAL;
    }

    public static RigTransformType global(boolean initial) {
        return initial ? INITIAL_GLOBAL : CURRENT_GLOBAL;
    }
}
