package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** {@link EffectEntry} in a file: {@code {effect, parameters: [{tag, value}]}}, the parameters left out when none. */
public final class EffectEntryNbt {

    private static final String EFFECT = "effect";
    private static final String PARAMETERS = "parameters";

    private EffectEntryNbt() {}

    public static CompoundTag write(EffectEntry entry) {
        CompoundTag tag = new CompoundTag();
        tag.putString(EFFECT, entry.effect());
        if (!entry.parameters().isEmpty()) {
            tag.put(PARAMETERS, writeParameters(entry.parameters()));
        }
        return tag;
    }

    public static EffectEntry read(CompoundTag tag) {
        return new EffectEntry(tag.getString(EFFECT), readParameters(tag.getList(PARAMETERS, Tag.TAG_COMPOUND)));
    }

    /**
     * Every row, an empty one too: a copy is a write and a read ({@code AttackActions.copy}), and a row just added and
     * not yet picked would vanish from under the author. An empty one puts nothing on.
     */
    public static ListTag writeList(List<EffectEntry> entries) {
        ListTag list = new ListTag();
        for (EffectEntry entry : entries) {
            list.add(write(entry));
        }
        return list;
    }

    public static List<EffectEntry> readList(ListTag list) {
        List<EffectEntry> entries = new ArrayList<>(list.size());
        for (Tag row : list) {
            if (row instanceof CompoundTag entry) {
                entries.add(read(entry));
            }
        }
        return entries;
    }

    public static ListTag writeParameters(List<EffectEntry.Parameter> parameters) {
        ListTag list = new ListTag();
        for (EffectEntry.Parameter parameter : parameters) {
            CompoundTag row = new CompoundTag();
            row.putString("tag", parameter.tag().name());
            row.putFloat("value", parameter.value());
            list.add(row);
        }
        return list;
    }

    public static List<EffectEntry.Parameter> readParameters(ListTag list) {
        List<EffectEntry.Parameter> parameters = new ArrayList<>(list.size());
        for (Tag row : list) {
            if (row instanceof CompoundTag entry) {
                parameters.add(
                        new EffectEntry.Parameter(GameplayTag.tryOf(entry.getString("tag")), entry.getFloat("value")));
            }
        }
        return parameters;
    }
}
