package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>What a named formula declares about itself</b>, for the editor rows that have to obey it.
 *
 * <p>⚠️⚠️ This is the half of {@link CalculationSettings} Unreal marks {@code WITH_EDITORONLY_DATA}:
 * {@code InvalidScopedModifierAttributes} and {@code ValidTransientAggregatorIdentifiers} never
 * reach the runtime at all — they exist so that the <b>effect</b> editor can refuse to offer a
 * scoped modifier the formula will not honour. Without this lookup those two fields would be
 * decoration, which is the failure this whole round is about.
 *
 * <p>⚠️ Read on demand rather than cached: an author can have the formula and the effect open at
 * once, and a cache would make the effect editor obey a version of the formula that no longer
 * exists. The payload is a tag already in memory, so the cost is decoding one small compound.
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
        if (ref == null || ref.isEmpty()) {
            return CalculationSettings.NONE;
        }
        // ⚠️ By serialized path first and display name second, the way every other reference in
        // this editor resolves — a name is ambiguous across providers, a path is not.
        for (var entry : CalculationResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path().getPathWithType().equalsIgnoreCase(ref)
                    || entry.getResourceName().equalsIgnoreCase(ref)) {
                CompoundTag payload =
                        CalculationResource.INSTANCE.getResourceInstance().getResource(entry.path());
                return payload == null
                        ? CalculationSettings.NONE
                        : CalculationCodec.read(ref, payload).settings();
            }
        }
        return CalculationSettings.NONE;
    }

    /**
     * Whether an effect may scope-modify {@code attributeId} on a row naming {@code formulaRef}.
     *
     * <p>⚠️ The check is by attribute id and ignores the side, which is deliberate and is what
     * Unreal's editor does: a formula that refuses to have armour moved refuses it on either side.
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
