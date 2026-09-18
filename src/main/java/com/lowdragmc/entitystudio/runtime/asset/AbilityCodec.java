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
 * <p>⚠️ <b>The graph is nested under a key rather than being the payload itself</b>, so that the
 * gates can sit beside it — which is exactly what {@code settings} is. Unreal keeps them as class
 * defaults next to the Blueprint for the same reason: they are enforced before the graph is
 * entered, so they are not part of it.
 *
 * <p>Both sections are <b>omitted when empty</b>, so an ability nobody has put gates on has a
 * byte-identical file to the one it had before gates existed.
 *
 * <p>As with an effect, the ability's <b>id is its file name</b> and is not in the payload.
 */
public final class AbilityCodec {

    public static final String TYPE = "es_ability";
    /** Where the graph model lives inside the payload — read by the resource and the runtime alike. */
    public static final String GRAPH = "graph";
    public static final String SETTINGS = "settings";

    private AbilityCodec() {
    }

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
                readStrings(tag, "additionalCosts"));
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
