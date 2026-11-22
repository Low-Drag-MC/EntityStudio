package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.calculation.CalculationResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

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

    /**
     * The calculations registered in Java ({@code Executions}) — the four that ship and any a mod adds — offered beside
     * the authored ones, so the panel shows every formula an effect can name. Each entry is only a marker naming its
     * id: the formula is code and runs as code, and opening one shows what it does, read-only
     * ({@link CalculationResourceProviderContainer}).
     */
    @Override
    public void buildBuiltin(ResourceInstance<CompoundTag> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>("registered", instance, () -> {
            Map<String, CompoundTag> entries = new LinkedHashMap<>();
            for (String id : Executions.all()) {
                entries.put(id, registeredMarker(id));
            }
            return entries;
        }));
    }

    /** The panel's entry for a calculation registered in Java under {@code id}. */
    private static CompoundTag registeredMarker(String id) {
        CompoundTag marker = new CompoundTag();
        marker.putString(REGISTERED, id);
        return marker;
    }

    /** The registered calculation a panel entry stands for, or null for an authored one. */
    @Nullable
    public static String registeredId(@Nullable CompoundTag payload) {
        return payload != null && payload.contains(REGISTERED, Tag.TAG_STRING) ? payload.getString(REGISTERED) : null;
    }

    private static final String REGISTERED = "registered";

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
        return new CalculationResourceProviderContainer(provider);
    }
}
