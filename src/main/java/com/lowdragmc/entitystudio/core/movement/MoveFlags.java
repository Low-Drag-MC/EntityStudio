package com.lowdragmc.entitystudio.core.movement;

/**
 * The discrete half of a movement intent — "jump is held", "sprint is wanted".
 *
 * <p>A bit field rather than booleans on {@link MoveInput} because the whole input has to be
 * comparable, copyable and eventually sendable in one piece, and because a third party adding a
 * mode needs somewhere to put its own bit without editing this file. Unreal's equivalent is
 * {@code FSavedMove_Character::GetCompressedFlags}, which famously has <b>four</b> spare bits and is
 * one of the most-complained-about limits in the engine; there are 16 here and the field is an
 * {@code int}, not a byte, so running out is not a design people have to plan around.
 */
public final class MoveFlags {

    public static final int NONE = 0;

    /** Held, not pressed: the solver decides when a held jump becomes a jump. */
    public static final int JUMP = 1;
    public static final int SNEAK = 1 << 1;
    public static final int SPRINT = 1 << 2;
    /** Swim/fly downward — the vertical counterpart of {@link #JUMP}. */
    public static final int DESCEND = 1 << 3;

    /**
     * "The orientation yaw beside this is meant" — see {@code MoveInput.orientationYaw}.
     *
     * <p>A bit rather than a sentinel angle, because every angle is a legal one: Unreal expresses the
     * same thing as a zero-length {@code OrientationIntent} vector, which it can do because a
     * direction has a zero and a yaw does not.
     */
    public static final int ORIENT = 1 << 4;

    /** First bit a third-party movement mode may claim. Everything below is reserved. */
    public static final int CUSTOM_0 = 1 << 16;

    private MoveFlags() {
    }

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    public static int with(int flags, int flag, boolean on) {
        return on ? flags | flag : flags & ~flag;
    }
}
