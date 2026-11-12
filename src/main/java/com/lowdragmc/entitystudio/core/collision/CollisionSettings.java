package com.lowdragmc.entitystudio.core.collision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>A project's own collision settings</b> — the asset an author or a data-carrying mod ships to add
 * channels and profiles (doc 41 §3.6). Unreal's Project Settings ▸ Collision
 * ({@code DefaultEngine.ini}'s {@code [/Script/Engine.CollisionProfile]}): channels with their default
 * response, profiles, and the redirects that keep renamed ones working.
 *
 * <p>The second way in. Java ({@link CollisionChannels#register}, {@link CollisionProfiles#register})
 * is the first, and what Java defined is shown in the library as a built-in table of this same shape
 * ({@link #javaDefined()}). As many tables as you like, each read at startup on every side that has
 * the library.
 *
 * <p>A profile's table is held as the rows it was written with, not as a {@link ResponseTable}: a table
 * resolves channel names as it is built, and the channels and redirects it may name are declared by
 * this same asset — so it is built only in {@link #applyTo}, after they are.
 *
 * <p>Immutable value; the editor's document holds a mutable copy and builds one of these to save.
 */
public final class CollisionSettings {

    /** One channel: what it is for, and what a table that does not mention it answers. */
    public record ChannelDef(String id, CollisionChannels.Kind kind, ChannelResponse defaultResponse) {
        public ChannelDef {
            id = id == null ? "" : id.trim();
            kind = kind == null ? CollisionChannels.Kind.OBJECT : kind;
            defaultResponse = defaultResponse == null ? ChannelResponse.OVERLAP : defaultResponse;
        }
    }

    /** One profile, its table as rows. */
    public record ProfileDef(
            String id, CollisionEnabled enabled, String objectType, List<ChannelRule> rules, String description) {
        public ProfileDef {
            id = id == null ? "" : id.trim();
            enabled = enabled == null ? CollisionEnabled.QUERY_ONLY : enabled;
            objectType = objectType == null ? "" : objectType.trim();
            rules = rules == null ? List.of() : List.copyOf(rules);
            description = description == null ? "" : description;
        }

        /** As a profile, resolving its rows against the channels registered now. */
        public CollisionProfile toProfile() {
            return new CollisionProfile(id, enabled, objectType, ResponseTable.fromRules(rules), description);
        }

        public static ProfileDef of(CollisionProfile profile) {
            return new ProfileDef(
                    profile.id(),
                    profile.enabled(),
                    profile.objectType(),
                    profile.responses().rules(),
                    profile.description());
        }
    }

    /** {@code from} now means {@code to}. */
    public record Redirect(String from, String to) {
        public Redirect {
            from = from == null ? "" : from.trim();
            to = to == null ? "" : to.trim();
        }
    }

    public static final CollisionSettings EMPTY = new CollisionSettings(List.of(), List.of(), List.of(), List.of());

    private final List<ChannelDef> channels;
    private final List<ProfileDef> profiles;
    private final List<Redirect> channelRedirects;
    private final List<Redirect> profileRedirects;

    /** Rows with no id, and redirects to themselves or to nothing, are left out. */
    public CollisionSettings(
            List<ChannelDef> channels,
            List<ProfileDef> profiles,
            List<Redirect> channelRedirects,
            List<Redirect> profileRedirects) {
        List<ChannelDef> keptChannels = new ArrayList<>(channels.size());
        for (ChannelDef channel : channels) {
            if (!channel.id().isEmpty()) {
                keptChannels.add(channel);
            }
        }
        List<ProfileDef> keptProfiles = new ArrayList<>(profiles.size());
        for (ProfileDef profile : profiles) {
            if (!profile.id().isEmpty() && !CollisionProfiles.CUSTOM.equals(profile.id())) {
                keptProfiles.add(profile);
            }
        }
        this.channels = Collections.unmodifiableList(keptChannels);
        this.profiles = Collections.unmodifiableList(keptProfiles);
        this.channelRedirects = Collections.unmodifiableList(real(channelRedirects));
        this.profileRedirects = Collections.unmodifiableList(real(profileRedirects));
    }

    private static List<Redirect> real(List<Redirect> redirects) {
        List<Redirect> kept = new ArrayList<>(redirects.size());
        for (Redirect redirect : redirects) {
            if (!redirect.from().isEmpty()
                    && !redirect.to().isEmpty()
                    && !redirect.from().equals(redirect.to())) {
                kept.add(redirect);
            }
        }
        return kept;
    }

    public List<ChannelDef> channels() {
        return channels;
    }

    public List<ProfileDef> profiles() {
        return profiles;
    }

    public List<Redirect> channelRedirects() {
        return channelRedirects;
    }

    public List<Redirect> profileRedirects() {
        return profileRedirects;
    }

    public boolean isEmpty() {
        return channels.isEmpty() && profiles.isEmpty() && channelRedirects.isEmpty() && profileRedirects.isEmpty();
    }

    /**
     * Declares everything, in the order the rows need: channels, then channel redirects, then profiles
     * — whose tables resolve channel names as they are built — then profile redirects; and takes back
     * what {@code source} declared before and no longer does, so a table read again after an edit does
     * not keep a profile or a redirect it has dropped.
     *
     * <p>The rows are declared <b>before</b> the stale ones are taken back, not after: a profile that
     * survives the edit is replaced in place and is never missing to a reader on another thread.
     *
     * <p>⚠️ A channel cannot be taken back once claimed: bits are handed out by the set of ids, and a
     * volume already in the world was filtered with the bits of the set it saw. A channel removed from
     * a table is gone at the next start, as a channel removed from Unreal's ini is.
     *
     * @param source what the registries record as the declarer — the table's reference
     */
    public void applyTo(String source) {
        declare(source, true);
    }

    /**
     * As {@link #applyTo}, without taking back what {@code source} registered before — for a caller
     * that cannot tell one table from another and so shares one source between several: a row dropped
     * from a table then stays until the library is read again, rather than another table's rows going
     * with it.
     */
    public void addTo(String source) {
        declare(source, false);
    }

    private void declare(String source, boolean replacing) {
        for (ChannelDef channel : channels) {
            CollisionChannels.register(channel.id(), channel.kind(), channel.defaultResponse(), source);
        }
        Set<String> channelNames = new HashSet<>();
        for (Redirect redirect : channelRedirects) {
            CollisionChannels.redirect(redirect.from(), redirect.to(), source);
            channelNames.add(redirect.from());
        }
        if (replacing) {
            CollisionChannels.retainRedirects(source, channelNames);
        }
        Set<String> ids = new HashSet<>();
        for (ProfileDef profile : profiles) {
            CollisionProfiles.register(profile.toProfile(), source);
            ids.add(profile.id());
        }
        Set<String> profileNames = new HashSet<>();
        for (Redirect redirect : profileRedirects) {
            CollisionProfiles.redirect(redirect.from(), redirect.to(), source);
            profileNames.add(redirect.from());
        }
        if (replacing) {
            CollisionProfiles.retainSource(source, ids, profileNames);
        }
    }

    /**
     * <b>What Java defined</b>, as a table of this shape — every channel, profile and redirect Java
     * registered — so the library can show it beside the tables authors wrote. A profile a table has
     * since registered over is listed as Java wrote it: this is Unreal's
     * {@code BaseEngine.ini}, which a project's own settings override without changing. Built from
     * the registries each time, since a mod may register at any point.
     */
    public static CollisionSettings javaDefined() {
        List<ChannelDef> channels = new ArrayList<>();
        for (String id : CollisionChannels.ids()) {
            CollisionChannels.Channel channel = CollisionChannels.channel(id);
            if (channel != null && CollisionChannels.JAVA.equals(channel.source())) {
                channels.add(new ChannelDef(id, channel.kind(), channel.defaultResponse()));
            }
        }
        List<ProfileDef> profiles = new ArrayList<>();
        for (CollisionProfile profile : CollisionProfiles.javaDefined()) {
            profiles.add(ProfileDef.of(profile));
        }
        return new CollisionSettings(
                channels,
                profiles,
                redirects(CollisionChannels.javaRedirects()),
                redirects(CollisionProfiles.javaRedirects()));
    }

    private static List<Redirect> redirects(Map<String, String> map) {
        List<Redirect> out = new ArrayList<>(map.size());
        map.forEach((from, to) -> out.add(new Redirect(from, to)));
        out.sort(java.util.Comparator.comparing(Redirect::from));
        return out;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof CollisionSettings other
                && other.channels.equals(channels)
                && other.profiles.equals(profiles)
                && other.channelRedirects.equals(channelRedirects)
                && other.profileRedirects.equals(profileRedirects);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(channels, profiles, channelRedirects, profileRedirects);
    }

    @Override
    public String toString() {
        return channels.size() + " channels, " + profiles.size() + " profiles, "
                + (channelRedirects.size() + profileRedirects.size()) + " redirects";
    }
}
