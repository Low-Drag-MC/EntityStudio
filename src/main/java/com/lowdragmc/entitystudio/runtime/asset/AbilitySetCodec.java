package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of an {@link AbilitySetDef} — the {@code data} of an {@code es_ability_set} file.
 *
 * <pre>
 *   abilities: [ {ability: &lt;ability ref&gt;, input: 1}, {ability: &lt;ability ref&gt;}, … ]
 *   effects:   [ {effect: &lt;effect ref&gt;, parameters: [{tag, value}, …]}, … ]   — left out when none
 * </pre>
 *
 * <p>A row with no input leaves {@code input} out rather than writing {@code -1}.
 */
public final class AbilitySetCodec {

    public static final String TYPE = "es_ability_set";

    private AbilitySetCodec() {}

    public static CompoundTag write(AbilitySetDef set) {
        CompoundTag tag = new CompoundTag();
        ListTag abilities = new ListTag();
        for (AbilitySetDef.Entry entry : set.abilities()) {
            CompoundTag each = new CompoundTag();
            each.putString("ability", entry.ability());
            if (entry.inputId() != AbilitySpec.NO_INPUT) {
                each.putInt("input", entry.inputId());
            }
            abilities.add(each);
        }
        tag.put("abilities", abilities);
        if (!set.effects().isEmpty()) {
            tag.put("effects", EffectEntryNbt.writeList(set.effects()));
        }
        return tag;
    }

    /** @param id the asset's own name, which is not in the payload — the file is the identity */
    public static AbilitySetDef read(String id, CompoundTag tag) {
        ListTag abilities = tag.getList("abilities", Tag.TAG_COMPOUND);
        List<AbilitySetDef.Entry> entries = new ArrayList<>(abilities.size());
        for (int i = 0; i < abilities.size(); i++) {
            CompoundTag each = abilities.getCompound(i);
            entries.add(new AbilitySetDef.Entry(
                    each.getString("ability"),
                    each.contains("input", Tag.TAG_INT) ? each.getInt("input") : AbilitySpec.NO_INPUT));
        }
        return new AbilitySetDef(id, entries, EffectEntryNbt.readList(tag.getList("effects", Tag.TAG_COMPOUND)));
    }
}
