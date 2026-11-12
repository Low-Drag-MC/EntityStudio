package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import net.minecraft.nbt.CompoundTag;

/**
 * NBT form of an {@link AbilityDef} — the {@code data} of an {@code es_ability} asset file.
 *
 * <pre>
 *   graph:    &lt;graph model NBT&gt;                  (omitted when the ability has no body)
 *   settings: { assetTags[], activation{require[],ignore[],query}, ownedTags[],
 *               cancelTags[], blockTags[], cost, cooldown }   (omitted when it has no gates)
 * </pre>
 *
 * <p>The graph is nested under a key so the gates ({@code settings}) can sit beside it — as Unreal
 * keeps them as class defaults next to the Blueprint, enforced before the graph is entered.
 *
 * <p>Both sections are omitted when empty, and so is every setting at its default. The ability's id
 * is its file name and is not in the payload.
 */
public final class AbilityCodec {

    public static final String TYPE = "es_ability";
    /** Where the graph model lives inside the payload — read by the resource and the runtime alike. */
    public static final String GRAPH = "graph";

    public static final String SETTINGS = "settings";

    private AbilityCodec() {}

    public static CompoundTag write(AbilityDef ability) {
        CompoundTag tag = new CompoundTag();
        if (ability.hasGraph()) {
            tag.put(GRAPH, ability.graph());
        }
        if (!ability.settings().isEmpty()) {
            tag.put(SETTINGS, writeSettings(ability.settings()));
        }
        return tag;
    }

    /** @param id the asset's own name — see the class note */
    public static AbilityDef read(String id, CompoundTag tag) {
        return new AbilityDef(id, tag.getCompound(GRAPH), readSettings(tag.getCompound(SETTINGS)));
    }

    public static CompoundTag writeSettings(AbilitySettings settings) {
        CompoundTag tag = new CompoundTag();
        tag.put("assetTags", TagNbt.writeTags(settings.assetTags()));
        tag.put("activation", TagNbt.writeRequirements(settings.activationRequirements()));
        tag.put("ownedTags", TagNbt.writeTags(settings.activationOwnedTags()));
        tag.put("cancelTags", TagNbt.writeTags(settings.cancelAbilitiesWithTag()));
        tag.put("blockTags", TagNbt.writeTags(settings.blockAbilitiesWithTag()));
        if (!settings.sourceRequirements().isEmpty()) {
            tag.put("source", TagNbt.writeRequirements(settings.sourceRequirements()));
        }
        if (!settings.targetRequirements().isEmpty()) {
            tag.put("target", TagNbt.writeRequirements(settings.targetRequirements()));
        }
        if (settings.hasCost()) {
            tag.putString("cost", settings.costEffect());
        }
        if (settings.hasCooldown()) {
            tag.putString("cooldown", settings.cooldownEffect());
        }
        if (!settings.additionalCosts().isEmpty()) {
            net.minecraft.nbt.ListTag extras = new net.minecraft.nbt.ListTag();
            for (String ref : settings.additionalCosts()) {
                extras.add(net.minecraft.nbt.StringTag.valueOf(ref));
            }
            tag.put("additionalCosts", extras);
        }
        if (settings.hasTriggers()) {
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (var trigger : settings.triggers()) {
                CompoundTag row = new CompoundTag();
                row.putString("tag", trigger.tag().name());
                // by name, not ordinal, so reordering the enum cannot change a saved asset's meaning
                row.putString("source", trigger.source().name());
                list.add(row);
            }
            tag.put("triggers", list);
        }
        if (!settings.net().isDefault()) {
            CompoundTag net = new CompoundTag();
            // by name, as the triggers are
            net.putString("execution", settings.net().executionPolicy().name());
            net.putString("security", settings.net().securityPolicy().name());
            net.putBoolean("respectsRemoteCancellation", settings.net().serverRespectsRemoteAbilityCancellation());
            net.putBoolean("retrigger", settings.net().retriggerInstancedAbility());
            net.putBoolean("replicateInputDirectly", settings.net().replicateInputDirectly());
            net.putString("instancing", settings.net().instancingPolicy().name());
            tag.put("net", net);
        }
        if (settings.buffers()) {
            tag.putFloat("bufferSeconds", settings.bufferSeconds());
        }
        if (settings.hasComboGraph()) {
            tag.putString("comboGraph", settings.comboGraph());
        }
        return tag;
    }

    public static AbilitySettings readSettings(CompoundTag tag) {
        return new AbilitySettings(
                TagNbt.readTags(tag, "assetTags"),
                TagNbt.readRequirements(tag.getCompound("activation")),
                TagNbt.readTags(tag, "ownedTags"),
                TagNbt.readTags(tag, "cancelTags"),
                TagNbt.readTags(tag, "blockTags"),
                tag.getString("cost"),
                tag.getString("cooldown"),
                readStrings(tag, "additionalCosts"),
                readTriggers(tag),
                readNet(tag),
                TagNbt.readRequirements(tag.getCompound("source")),
                TagNbt.readRequirements(tag.getCompound("target")),
                tag.getFloat("bufferSeconds"),
                tag.getString("comboGraph"));
    }

    private static com.lowdragmc.entitystudio.core.ability.AbilityNetSettings readNet(CompoundTag tag) {
        if (!tag.contains("net", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return com.lowdragmc.entitystudio.core.ability.AbilityNetSettings.DEFAULT;
        }
        CompoundTag net = tag.getCompound("net");
        return new com.lowdragmc.entitystudio.core.ability.AbilityNetSettings(
                named(
                        com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.values(),
                        net.getString("execution"),
                        com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.LOCAL_PREDICTED),
                named(
                        com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy.values(),
                        net.getString("security"),
                        com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy.CLIENT_OR_SERVER),
                net.getBoolean("respectsRemoteCancellation"),
                net.getBoolean("retrigger"),
                net.getBoolean("replicateInputDirectly"),
                named(
                        com.lowdragmc.entitystudio.core.ability.InstancingPolicy.values(),
                        net.getString("instancing"),
                        com.lowdragmc.entitystudio.core.ability.InstancingPolicy.INSTANCED_PER_EXECUTION));
    }

    private static <E extends Enum<E>> E named(E[] values, String name, E fallback) {
        for (E value : values) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return fallback;
    }

    private static java.util.List<com.lowdragmc.entitystudio.core.ability.AbilityTrigger> readTriggers(
            CompoundTag tag) {
        net.minecraft.nbt.ListTag list = tag.getList("triggers", net.minecraft.nbt.Tag.TAG_COMPOUND);
        java.util.List<com.lowdragmc.entitystudio.core.ability.AbilityTrigger> triggers =
                new java.util.ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag row = list.getCompound(i);
            String name = row.getString("tag");
            if (name.isEmpty()) {
                continue;
            }
            var source = com.lowdragmc.entitystudio.core.ability.AbilityTrigger.Source.GAMEPLAY_EVENT;
            String written = row.getString("source");
            for (var candidate : com.lowdragmc.entitystudio.core.ability.AbilityTrigger.Source.values()) {
                if (candidate.name().equals(written)) {
                    source = candidate;
                    break;
                }
            }
            triggers.add(new com.lowdragmc.entitystudio.core.ability.AbilityTrigger(
                    com.lowdragmc.entitystudio.core.tags.GameplayTag.of(name), source));
        }
        return triggers;
    }

    private static java.util.List<String> readStrings(CompoundTag tag, String key) {
        net.minecraft.nbt.ListTag list = tag.getList(key, net.minecraft.nbt.Tag.TAG_STRING);
        java.util.List<String> values = new java.util.ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String value = list.getString(i);
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values;
    }
}
