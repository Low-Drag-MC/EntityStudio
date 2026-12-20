package com.lowdragmc.entitystudio.core.collision;

import com.mojang.serialization.Codec;

/**
 * The name of a collision profile, as a field type, so a field holding one is drawn as a choice among the registered
 * profiles (doc 41 §3.3), as {@link ChannelName} is for channels. The editor calls them presets, as Unreal's Details
 * panel does.
 *
 * <p>Persists as the bare string. A name nothing registered is kept and shown rather than rewritten:
 * an asset outliving the mod that defined its profile should go quiet, not be edited by the editor
 * that opened it.
 *
 * @param id a profile id, {@code namespace:path}, or {@link CollisionProfiles#CUSTOM}
 */
public record ProfileName(String id) {

    public static final Codec<ProfileName> CODEC = Codec.STRING.xmap(ProfileName::of, ProfileName::id);

    public ProfileName {
        id = id == null ? "" : id;
    }

    public static ProfileName of(String id) {
        return new ProfileName(id);
    }

    /**
     * What an editor shows for a profile: a shipped one, Custom and none (the empty id) through the lang file
     * ({@code es.collision.preset.<path>}), anyone else's as its id — as a channel is
     * ({@code ColliderComponent.channelLabel}). A project's profile has no lang entry to find, and
     * keying it by its path alone would give every namespace's {@code ward} the one label.
     */
    public static String labelKey(String id) {
        if (id.isEmpty()) {
            return "es.collision.preset.none";
        }
        if (CollisionProfiles.CUSTOM.equals(id)) {
            return "es.collision.preset.custom";
        }
        return id.startsWith("es:") ? "es.collision.preset." + id.substring(3) : id;
    }

    @Override
    public String toString() {
        return id;
    }
}
