package com.lowdragmc.entitystudio.core.clip;

import net.minecraft.nbt.CompoundTag;

/**
 * A time marker on a clip. Clips only emit semantic ids — what an event means
 * (sound, particle, attack window) is decided by whoever subscribes.
 *
 * <p>⚠️ {@code args} is a {@link CompoundTag}, not a string. A footstep wants a surface and a
 * volume, a hit window wants a bone and a radius, and packing those into one free-form string means
 * every consumer parses it again and disagrees about how. NBT is what both ends already speak: the
 * Inspector edits one with LDLib2's {@code TagConfigurator}, and the Event Graph reads one with
 * KilaGraph's {@code mc/nbt} family ({@code NbtGetNode}, {@code NbtPathGetNode}, {@code NbtHasNode}),
 * so a structured argument costs the author nothing to author and nothing to read.
 *
 * <p>Copied on the way in and on the way out — a {@code CompoundTag} is mutable and a record
 * component that hands out its own is not the value type it claims to be.
 *
 * @param time seconds from clip start, in {@code [0, duration]}
 * @param id   semantic identifier, e.g. {@code "footstep"}
 */
public record ClipEvent(float time, String id, CompoundTag args) {

    public ClipEvent(float time, String id, CompoundTag args) {
        this.time = time;
        this.id = id;
        this.args = args == null ? new CompoundTag() : args.copy();
    }

    /** A marker with no arguments. */
    public ClipEvent(float time, String id) {
        this(time, id, new CompoundTag());
    }

    @Override
    public CompoundTag args() {
        return args.copy();
    }

    /** The arguments without copying — for a reader that only looks. */
    public CompoundTag argsView() {
        return args;
    }
}
