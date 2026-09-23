package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * What {@link PrefabUtility#convertToPrefabInstance} or {@link PrefabUtility#replacePrefabAssetOfPrefabInstance}
 * did — or why it did nothing.
 *
 * @param root      the new occurrence's top, where the tree was — or, for a tree's root, out of any tree,
 *                  for the caller to put where the root was; null when refused
 * @param report    what was found and what became of it; null when refused
 * @param repointed components around the tree whose references into it now name its pairs, with what
 *                  each said before — so an undo can put them back
 */
public record ConversionResult(@Nullable ESObject root, @Nullable String refused, @Nullable ConversionReport report,
                               Map<ESComponent, CompoundTag> repointed) {

    public boolean converted() {
        return refused == null;
    }

    static ConversionResult refusal(String why) {
        return new ConversionResult(null, why, null, Map.of());
    }
}
