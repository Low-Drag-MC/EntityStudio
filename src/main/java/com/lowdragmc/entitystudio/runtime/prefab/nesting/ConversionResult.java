package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Result of a convert or replace.
 *
 * @param root      the new top in the tree's place (detached for a tree's root); null when refused
 * @param repointed components outside the tree whose references were re-pointed, for undo
 */
public record ConversionResult(@Nullable ESObject root, @Nullable String refused, @Nullable ConversionReport report,
                               List<Repointed> repointed) {

    /** Identified by owner and id rather than held: an undo in between may have replaced the component. */
    public record Repointed(ESObject owner, UUID component, CompoundTag before, CompoundTag after) {
    }

    public boolean converted() {
        return refused == null;
    }

    static ConversionResult refusal(String why) {
        return new ConversionResult(null, why, null, List.of());
    }
}
