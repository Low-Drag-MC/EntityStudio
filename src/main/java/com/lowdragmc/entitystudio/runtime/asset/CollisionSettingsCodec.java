package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of a {@link CollisionSettings} — the {@code data} of an {@code es_collision_settings} asset.
 *
 * <pre>
 *   channels:         [ {id: "mymod:magic", kind: "OBJECT", default: "OVERLAP"}, … ]
 *   profiles:         [ {id: "mymod:ward", enabled: 1b, type: "es:hurt", rules: ["*=IGNORE", "mymod:magic=BLOCK"],
 *                        description: "…"}, … ]
 *   channelRedirects: [ {from, to}, … ]
 *   profileRedirects: [ {from, to}, … ]
 * </pre>
 *
 * <p>Rows are {@link ChannelRule}'s own string form, so a table and a collider store a response the
 * same way. Empty lists and descriptions are omitted, as every codec here does; an unknown kind or
 * response reads as the default rather than failing the table.
 */
public final class CollisionSettingsCodec {

    public static final String TYPE = "es_collision_settings";

    private CollisionSettingsCodec() {}

    public static CompoundTag write(CollisionSettings settings) {
        CompoundTag tag = new CompoundTag();
        if (!settings.channels().isEmpty()) {
            ListTag channels = new ListTag();
            for (CollisionSettings.ChannelDef channel : settings.channels()) {
                CompoundTag each = new CompoundTag();
                each.putString("id", channel.id());
                each.putString("kind", channel.kind().name());
                each.putString("default", channel.defaultResponse().name());
                channels.add(each);
            }
            tag.put("channels", channels);
        }
        if (!settings.profiles().isEmpty()) {
            ListTag profiles = new ListTag();
            for (CollisionSettings.ProfileDef profile : settings.profiles()) {
                CompoundTag each = new CompoundTag();
                each.putString("id", profile.id());
                each.putString("enabled", profile.enabled().name());
                each.putString("type", profile.objectType());
                ListTag rules = new ListTag();
                for (ChannelRule rule : profile.rules()) {
                    rules.add(StringTag.valueOf(ChannelRule.write(rule)));
                }
                each.put("rules", rules);
                if (!profile.description().isEmpty()) {
                    each.putString("description", profile.description());
                }
                profiles.add(each);
            }
            tag.put("profiles", profiles);
        }
        writeRedirects(tag, "channelRedirects", settings.channelRedirects());
        writeRedirects(tag, "profileRedirects", settings.profileRedirects());
        return tag;
    }

    private static void writeRedirects(CompoundTag tag, String key, List<CollisionSettings.Redirect> redirects) {
        if (redirects.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (CollisionSettings.Redirect redirect : redirects) {
            CompoundTag each = new CompoundTag();
            each.putString("from", redirect.from());
            each.putString("to", redirect.to());
            list.add(each);
        }
        tag.put(key, list);
    }

    public static CollisionSettings read(CompoundTag tag) {
        ListTag channelsTag = tag.getList("channels", Tag.TAG_COMPOUND);
        List<CollisionSettings.ChannelDef> channels = new ArrayList<>(channelsTag.size());
        for (int i = 0; i < channelsTag.size(); i++) {
            CompoundTag each = channelsTag.getCompound(i);
            channels.add(new CollisionSettings.ChannelDef(
                    each.getString("id"),
                    enumOf(CollisionChannels.Kind.class, each.getString("kind"), CollisionChannels.Kind.OBJECT),
                    enumOf(ChannelResponse.class, each.getString("default"), ChannelResponse.OVERLAP)));
        }
        ListTag profilesTag = tag.getList("profiles", Tag.TAG_COMPOUND);
        List<CollisionSettings.ProfileDef> profiles = new ArrayList<>(profilesTag.size());
        for (int i = 0; i < profilesTag.size(); i++) {
            CompoundTag each = profilesTag.getCompound(i);
            ListTag rulesTag = each.getList("rules", Tag.TAG_STRING);
            List<ChannelRule> rules = new ArrayList<>(rulesTag.size());
            for (int r = 0; r < rulesTag.size(); r++) {
                rules.add(ChannelRule.parse(rulesTag.getString(r)));
            }
            profiles.add(new CollisionSettings.ProfileDef(
                    each.getString("id"),
                    CollisionEnabled.byName(each.getString("enabled"), CollisionEnabled.QUERY_ONLY),
                    each.getString("type"),
                    rules,
                    each.getString("description")));
        }
        return new CollisionSettings(
                channels, profiles, readRedirects(tag, "channelRedirects"), readRedirects(tag, "profileRedirects"));
    }

    private static List<CollisionSettings.Redirect> readRedirects(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        List<CollisionSettings.Redirect> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            out.add(new CollisionSettings.Redirect(each.getString("from"), each.getString("to")));
        }
        return out;
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
        try {
            return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
