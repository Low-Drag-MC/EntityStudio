package com.lowdragmc.entitystudio.core.animgraph;

import net.minecraft.nbt.CompoundTag;

/**
 * One event emitted during {@link AnimGraphInstance#update}: a clip event that fired, or a
 * state-machine state change. Buffered on the instance and drained by the host (editor
 * component today, EventGraph later); the buffer is cleared at the start of each update.
 */
public record GraphEvent(Kind kind, String name, CompoundTag args) {

    /** A state change, which carries no arguments. */
    public GraphEvent(Kind kind, String name) {
        this(kind, name, new CompoundTag());
    }

    public enum Kind {
        /** {@code name} = clip event id, {@code args} = the notify's argument compound. */
        CLIP_EVENT,
        /** {@code name} = state name; fired when the state becomes the transition target (blend-in starts). */
        STATE_ENTER,
        /** {@code name} = state name; fired when the state has fully faded out (transition completed). */
        STATE_EXIT
    }
}
