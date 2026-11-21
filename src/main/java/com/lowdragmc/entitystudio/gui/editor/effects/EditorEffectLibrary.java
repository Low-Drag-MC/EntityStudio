package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.runtime.ability.EffectParameters;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.Locale;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The library being edited, as {@link EffectParameters} asks it: effects and calculations looked up as the game looks
 * them up — the registries first, then the library ({@code GameplayAssets}, {@code Executions.run}) — so what the
 * editor lists is what runs.
 */
public final class EditorEffectLibrary implements EffectParameters.Library {

    public static final EditorEffectLibrary INSTANCE = new EditorEffectLibrary();

    private EditorEffectLibrary() {}

    /** What {@code ref} reads, looked up here. */
    public static EffectParameters.Reads readsOf(@Nullable String ref) {
        return EffectParameters.of(ref, INSTANCE);
    }

    @Nullable
    @Override
    public EffectDef effect(String ref) {
        EffectDef registered = GameplayAssets.REGISTRIES.find(ESAssetKinds.EFFECT, ref);
        if (registered != null) {
            return registered;
        }
        EffectDocument document = AssetLookup.findByRef(EffectResource.INSTANCE, ref);
        return document == null ? null : document.toDef(EffectDef.idOf(ref));
    }

    @Nullable
    @Override
    public CompoundTag calculation(String ref) {
        return AssetLookup.findByRef(CalculationResource.INSTANCE, ref);
    }

    @Override
    public String nameOf(String ref) {
        String id = GameplayAssets.registryId(ref);
        if (Executions.has(id)) {
            String key = calculationNameKey(id);
            return I18n.exists(key) ? I18n.get(key) : id;
        }
        return id.equals(ref) ? AssetLookup.displayName(ref) : id;
    }

    /** A Java calculation's name in the language — {@code es:damage_execution} under {@code es.calculation.es.damage_execution}. */
    public static String calculationNameKey(String id) {
        return "es.calculation." + id.toLowerCase(Locale.ROOT).replace(':', '.');
    }
}
