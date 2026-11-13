package com.lowdragmc.entitystudio.core.notify;

/**
 * When a notify placed on a montage is delivered — Unreal's {@code EMontageNotifyTickType}.
 *
 * <p>Meaningless on a plain clip, where every notify is {@link #QUEUED}: a clip player has no
 * sub-stepper to stop and no section to jump. The field lives on every notify anyway, because the
 * same {@link NotifyEvent} type is what a montage's own track carries, and a montage is where the
 * choice starts to matter.
 */
public enum NotifyTickType {
    /**
     * Collected during the update and fired after it, with everything else this frame produced.
     * Faster, and the right answer for anything that only reacts — a sound, a particle, a variable.
     */
    QUEUED,
    /**
     * Fired synchronously, at the exact position, from inside the montage's advance: the
     * sub-stepper stops on it, the handler runs, and whatever the handler did — jumped to a section,
     * changed the next one, stopped the montage — is what the rest of the step sees. Unreal:
     * "Suitable for changing sections or montage position."
     */
    BRANCHING_POINT
}
