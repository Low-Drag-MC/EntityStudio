package com.lowdragmc.entitystudio.runtime.targeting;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A targeting preset on disk</b> — {@code <name>.es_targeting_preset.nbt}: its tasks in order, each as its
 * kind's id and its own fields. A task of a kind this build has not got is kept as it was saved
 * ({@link TargetingTaskTypes}), so opening and saving a preset never loses one.
 */
public final class TargetingPresetCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_targeting_preset";

    private TargetingPresetCodec() {
    }

    public static CompoundTag write(TargetingPreset preset) {
        return preset == null ? new CompoundTag() : preset.save();
    }

    public static TargetingPreset read(@Nullable CompoundTag tag) {
        TargetingPreset preset = new TargetingPreset();
        preset.load(tag);
        return preset;
    }
}
