package com.lowdragmc.entitystudio.core.controlrig;

/**
 * How a control came to be set from outside the rig, for whoever is listening: chiefly whether the change should
 * become a keyframe.
 *
 * @param setKey    whether to key it
 * @param localTime the time to key at, in the sequence's own time; {@code NaN} for now
 * @implNote Unreal's {@code FRigControlModifiedContext}. Its key mask and constraint flag come with the sequence
 *     editor's side of this (design doc 70 §6.16).
 */
public record RigControlModifiedContext(SetKey setKey, float localTime) {

    /** Whether a change of a control's value becomes a keyframe. */
    public enum SetKey {
        /** Up to the listener: an editor keys if auto-key is on. */
        DO_NOT_CARE,
        ALWAYS,
        NEVER
    }

    public static final RigControlModifiedContext DEFAULT =
            new RigControlModifiedContext(SetKey.DO_NOT_CARE, Float.NaN);
    public static final RigControlModifiedContext NEVER_KEY = new RigControlModifiedContext(SetKey.NEVER, Float.NaN);
}
