package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import net.minecraft.nbt.CompoundTag;

/**
 * NBT form of an {@link AbilityDef} — the {@code data} of an {@code es_ability} asset file.
 *
 * <pre>
 *   event: "Swing"        (omitted when empty)
 * </pre>
 *
 * <p>As with an effect, the ability's <b>id is its file name</b> and is not in the payload.
 */
public final class AbilityCodec {

    public static final String TYPE = "es_ability";

    private AbilityCodec() {
    }

    public static CompoundTag write(AbilityDef ability) {
        CompoundTag tag = new CompoundTag();
        if (!ability.event().isEmpty()) {
            tag.putString("event", ability.event());
        }
        return tag;
    }

    /** @param id the asset's own name — see the class note */
    public static AbilityDef read(String id, CompoundTag tag) {
        return new AbilityDef(id, tag.getString("event"));
    }
}
