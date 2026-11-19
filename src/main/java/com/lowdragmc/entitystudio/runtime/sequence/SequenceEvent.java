package com.lowdragmc.entitystudio.runtime.sequence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Something a playback said at a moment of its sequence ({@code EventTrack}).
 *
 * @param binding the slot it was said about; null for an event of the sequence itself
 * @param target  who that slot stands for in this playback; null for none
 * @param payload never null
 */
public record SequenceEvent(
        SequencePlayer player,
        String name,
        @Nullable SequenceBinding binding,
        @Nullable SequenceTarget target,
        CompoundTag payload) {

    @Nullable
    public Entity entity() {
        return target == null ? null : target.entity();
    }
}
