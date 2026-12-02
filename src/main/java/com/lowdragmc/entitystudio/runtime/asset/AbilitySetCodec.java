package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of an {@link AbilitySetDef} — the {@code data} of an {@code es_ability_set} file.
 *
 * <pre>
 *   abilities: [ {ability: &lt;ability ref&gt;, input: 1, inputTags: [input.attack, …]}, {ability: &lt;ability ref&gt;}, … ]
 *   effects:   [ {effect: &lt;effect ref&gt;, parameters: [{tag, value}, …]}, … ]   — left out when none
 *   attributeSets: [ &lt;attribute set ref&gt;, … ]                                — left out when none
 * </pre>
 *
 * <p>A row with no input id leaves {@code input} out rather than writing {@code -1}, and one with no input tags leaves
 * {@code inputTags} out.
 */
public final class AbilitySetCodec {

    public static final String TYPE = "es_ability_set";

    private AbilitySetCodec() {}

    public static CompoundTag write(AbilitySetDef set) {
        CompoundTag tag = new CompoundTag();
        ListTag abilities = new ListTag();
        for (AbilitySetDef.Entry entry : set.abilities()) {
            abilities.add(writeEntry(entry));
        }
        tag.put("abilities", abilities);
        if (!set.effects().isEmpty()) {
            tag.put("effects", EffectEntryNbt.writeList(set.effects()));
        }
        if (!set.attributeSets().isEmpty()) {
            ListTag attributeSets = new ListTag();
            set.attributeSets().forEach(ref -> attributeSets.add(StringTag.valueOf(ref)));
            tag.put("attributeSets", attributeSets);
        }
        return tag;
    }

    /** @param id the asset's own name, which is not in the payload — the file is the identity */
    public static AbilitySetDef read(String id, CompoundTag tag) {
        ListTag abilities = tag.getList("abilities", Tag.TAG_COMPOUND);
        List<AbilitySetDef.Entry> entries = new ArrayList<>(abilities.size());
        for (int i = 0; i < abilities.size(); i++) {
            entries.add(readEntry(abilities.getCompound(i)));
        }
        ListTag attributeSets = tag.getList("attributeSets", Tag.TAG_STRING);
        List<String> attributeRefs = new ArrayList<>(attributeSets.size());
        for (int i = 0; i < attributeSets.size(); i++) {
            attributeRefs.add(attributeSets.getString(i));
        }
        return new AbilitySetDef(
                id, entries, EffectEntryNbt.readList(tag.getList("effects", Tag.TAG_COMPOUND)), attributeRefs);
    }

    /** One row — also how the Ability System's own list saves its rows ({@code AbilityGrantRow}). */
    public static CompoundTag writeEntry(AbilitySetDef.Entry entry) {
        CompoundTag each = new CompoundTag();
        each.putString("ability", entry.ability());
        if (entry.inputId() != AbilitySpec.NO_INPUT) {
            each.putInt("input", entry.inputId());
        }
        if (!entry.inputTags().isEmpty()) {
            each.put("inputTags", TagNbt.writeTags(entry.inputTags()));
        }
        return each;
    }

    public static AbilitySetDef.Entry readEntry(CompoundTag each) {
        return new AbilitySetDef.Entry(
                each.getString("ability"),
                each.contains("input", Tag.TAG_INT) ? each.getInt("input") : AbilitySpec.NO_INPUT,
                TagNbt.readTags(each, "inputTags"));
    }
}
