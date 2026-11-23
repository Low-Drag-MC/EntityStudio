package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.calculation.CalculationResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A damage formula: Unreal's {@code UGameplayEffectExecutionCalculation} Blueprint, as an asset an author writes
 * instead of a Java class (doc 33 §4.3, §24).
 *
 * <p>Deliberately a plain {@link Resource} over {@code CompoundTag}, not a {@code GraphResource}, for
 * {@code AbilityResource}'s reason. It was a {@code GraphResource} once, on the belief that a calculation is one graph
 * and nothing else; but Unreal's calculation classes carry {@code EditDefaultsOnly} properties
 * ({@code RelevantAttributesToCapture}, {@code bRequiresPassedInTags}, {@code InvalidScopedModifierAttributes},
 * {@code ValidTransientAggregatorIdentifiers}) shown in a Details panel beside the Blueprint, and a graph-only editor
 * has nowhere to put them.
 *
 * <p>Keeping the stored value a raw tag also keeps the library lazy.
 */
public class CalculationResource extends Resource<CompoundTag> {

    public static final CalculationResource INSTANCE = new CalculationResource();

    protected CalculationResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CALCULATION;
    }

    @Override
    public String getName() {
        return CalculationCodec.TYPE;
    }

    @Override
    public Tag serializeResource(CompoundTag value, HolderLookup.Provider provider) {
        return value;
    }

    /** Copies, so a duplicate is not the original's instance; see {@code AnimationBlueprintResource}'s. */
    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return RegisteredFolders.decorate(new CalculationResourceProviderContainer(provider));
    }
}
