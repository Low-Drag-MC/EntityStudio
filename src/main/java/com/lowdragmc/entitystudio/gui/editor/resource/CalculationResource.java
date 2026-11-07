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
 * <b>A damage formula</b> — Unreal's {@code UGameplayEffectExecutionCalculation} Blueprint, as an
 * asset an author writes instead of a Java class (doc 33 §4.3, §24).
 *
 * <p><b>Deliberately a plain {@link Resource} over {@code CompoundTag}, NOT a {@code GraphResource}</b>
 * — the same choice {@code AbilityResource} makes, and now for the same reason.
 *
 * <p>⚠️⚠️⚠️ It <i>was</i> a {@code GraphResource}, with the class notes claiming a calculation was
 * "one graph and nothing else — no second pane, so the stock path is not merely adequate but
 * correct". That was wrong, and wrong in exactly the way M4's first ability was, in the same
 * milestone. Unreal's calculation classes carry {@code EditDefaultsOnly} properties —
 * {@code RelevantAttributesToCapture}, {@code bRequiresPassedInTags},
 * {@code InvalidScopedModifierAttributes}, {@code ValidTransientAggregatorIdentifiers} — shown in a
 * Details panel beside the Blueprint. A graph-only editor has nowhere to put them, so the answer was
 * not "we chose not to have them" but "nobody noticed they were missing".
 *
 * <p>Keeping the stored value a raw tag also keeps the library lazy, and {@code CalculationCodec}
 * reads a file written in the old bare-graph shape unchanged.
 */
public class CalculationResource extends Resource<CompoundTag> {

    public static final CalculationResource INSTANCE = new CalculationResource();

    protected CalculationResource() {
    }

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

    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag : new CompoundTag();
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return new CalculationResourceProviderContainer(provider);
    }
}
