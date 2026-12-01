package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;

/**
 * What a named formula declares about itself, for the editor rows that have to obey it.
 *
 * <p>The half of {@link CalculationSettings} Unreal marks {@code WITH_EDITORONLY_DATA}:
 * {@code InvalidScopedModifierAttributes} and {@code ValidTransientAggregatorIdentifiers} never reach the runtime; they
 * exist so the effect editor can refuse to offer a scoped modifier the formula will not honour. Without this lookup
 * they would be decoration.
 *
 * <p>Read on demand rather than cached: the formula and the effect can be open at once, and a cache would make the
 * effect editor obey a version of the formula that no longer exists. The payload is a tag already in memory, so the
 * cost is decoding one small compound.
 */
public final class CalculationLookup {

    private CalculationLookup() {}

    /**
     * The settings of the formula named by {@code ref}, or {@link CalculationSettings#NONE}.
     *
     * <p>{@code NONE} for a formula registered from Java, which has no Details pane to fill in, and
     * for a reference that names nothing yet — an effect may be written before its formula is.
     */
    public static CalculationSettings settingsOf(String ref) {
        // resolved as the runtime resolves it (Executions.run, then the library through AssetLookup.findByRef), or
        // the rows would obey a different formula from the one that runs
        if (ref == null || ref.isEmpty() || Executions.has(ref)) {
            return CalculationSettings.NONE;
        }
        CompoundTag payload = AssetLookup.findByRef(CalculationResource.INSTANCE, ref);
        return payload == null
                ? CalculationSettings.NONE
                : CalculationCodec.read(ref, payload).settings();
    }

    /**
     * The temporary names the formula reads: a Java one's as it declares them ({@code Execution.transientNames}),
     * a drawn one's from its Details pane.
     */
    public static List<String> transientNamesOf(String ref) {
        if (ref != null && Executions.has(ref)) {
            return Executions.transientNamesOf(ref);
        }
        List<String> names = new ArrayList<>();
        for (GameplayTag declared : settingsOf(ref).transientNames().explicit()) {
            names.add(declared.toString());
        }
        return names;
    }

    /**
     * Whether an effect may scope-modify {@code attributeId} on a row naming {@code formulaRef}.
     *
     * <p>By attribute id, ignoring the side, deliberately and as Unreal's editor does: a formula that refuses to have
     * armour moved refuses it on either side.
     */
    public static boolean allowsScopedModifier(String formulaRef, String attributeId) {
        if (attributeId == null || attributeId.isEmpty()) {
            return true;
        }
        for (var invalid : settingsOf(formulaRef).invalidScopedModifiers()) {
            if (invalid.attribute().id().equalsIgnoreCase(attributeId)) {
                return false;
            }
        }
        return true;
    }
}
