package com.lowdragmc.entitystudio.core.collision;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.BLOCK;
import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.IGNORE;
import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.OVERLAP;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.ATTACK_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.BODY_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.HURT_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.TRIGGER_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.VANILLA_AIM_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.VISIBILITY_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.WORLD_ID;

/**
 * <b>Every collision profile there is</b> — Unreal's {@code UCollisionProfile} (doc 41 §3.3, §3.6).
 * The editor calls them presets, as Unreal's Details panel does.
 *
 * <p>Two ways in, one registry: Java ({@link #register(CollisionProfile)}, the first channel — those
 * appear in the asset library as built-in rows) and collision settings tables an author or a data pack
 * ships ({@link #register(CollisionProfile, String)} with the table as the source). A later
 * registration of the same id wins, as a game's ini overrides an engine profile in Unreal
 * ({@code CollisionProfile.cpp:609–630}); removing a source brings back whatever it had overridden.
 *
 * <p>Reads never lock — see {@link CollisionChannels} for why.
 */
public final class CollisionProfiles {

    /** Not a profile: what an edited volume is on. Unreal's reserved name {@code Custom}. */
    public static final String CUSTOM = "custom";

    /** The source of a profile defined in Java. */
    public static final String JAVA = "java";

    public static final String NO_COLLISION = "es:no_collision";
    public static final String OVERLAP_ALL = "es:overlap_all";
    public static final String BLOCK_ALL = "es:block_all";
    /** An entity of ours, as its own box — the default of {@code body_shape}. Unreal's {@code Pawn}. */
    public static final String BODY = "es:body";
    /** A vanilla entity, as its own box. */
    public static final String VANILLA_BODY = "es:vanilla_body";
    /** A part that can be hit. Unreal's {@code CharacterMesh}: found by traces, pairs with no trigger. */
    public static final String HURT_BOX = "es:hurt_box";
    /** A part that stops blades and arrows. */
    public static final String SHIELD = "es:shield";
    /** A blade, a claw. Off until an attack window borrows it. */
    public static final String ATTACK_VOLUME = "es:attack_volume";
    /** A region that notices bodies and lit blades. Unreal's {@code Trigger}. */
    public static final String TRIGGER = "es:trigger";
    /** The blocks. Not offered to volumes: it is what the level's own block collision answers with. */
    public static final String WORLD = "es:world";

    private record Entry(CollisionProfile profile, String source) {
    }

    private record Snapshot(Map<String, List<Entry>> byId, Map<String, String> redirects) {
    }

    private static volatile Snapshot snapshot = new Snapshot(Map.of(), Map.of());

    private CollisionProfiles() {
    }

    /** Registers a profile defined in Java. */
    public static void register(CollisionProfile profile) {
        register(profile, JAVA);
    }

    /** Registers a profile from {@code source}; the latest registration of an id is the one in effect. */
    public static synchronized void register(CollisionProfile profile, String source) {
        if (profile.id().isEmpty() || CUSTOM.equals(profile.id())) {
            throw new IllegalArgumentException("a collision profile needs an id, and '" + CUSTOM
                    + "' is reserved: " + profile);
        }
        Snapshot now = snapshot;
        Map<String, List<Entry>> byId = new LinkedHashMap<>(now.byId);
        List<Entry> entries = new ArrayList<>(byId.getOrDefault(profile.id(), List.of()));
        entries.removeIf(entry -> entry.source.equals(source));
        entries.add(new Entry(profile, source));
        byId.put(profile.id(), List.copyOf(entries));
        snapshot = new Snapshot(copy(byId), now.redirects);
    }

    /** Takes back everything {@code source} registered — a settings table being read again. */
    public static synchronized void removeSource(String source) {
        Snapshot now = snapshot;
        Map<String, List<Entry>> byId = new LinkedHashMap<>();
        now.byId.forEach((id, entries) -> {
            List<Entry> kept = new ArrayList<>(entries);
            kept.removeIf(entry -> entry.source.equals(source));
            if (!kept.isEmpty()) {
                byId.put(id, List.copyOf(kept));
            }
        });
        snapshot = new Snapshot(copy(byId), now.redirects);
    }

    /** {@code from} now means {@code to} — Unreal's {@code +ProfileRedirects}. */
    public static synchronized void redirect(String from, String to) {
        Snapshot now = snapshot;
        Map<String, String> redirects = new HashMap<>(now.redirects);
        redirects.put(from, to);
        snapshot = new Snapshot(now.byId, Map.copyOf(redirects));
    }

    /** The id {@code id} stands for after redirects. */
    public static String canonical(String id) {
        Map<String, String> redirects = snapshot.redirects;
        String current = id;
        for (int i = 0; i < 8; i++) {
            String next = redirects.get(current);
            if (next == null) {
                return current;
            }
            current = next;
        }
        return current;
    }

    /** The profile in effect for {@code id}, after redirects, or null. */
    @Nullable
    public static CollisionProfile get(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        List<Entry> entries = snapshot.byId.get(canonical(id));
        return entries == null || entries.isEmpty() ? null : entries.get(entries.size() - 1).profile;
    }

    /** Whether the profile in effect for {@code id} came from Java — a built-in row in the library. */
    public static boolean isJavaDefined(String id) {
        List<Entry> entries = snapshot.byId.get(canonical(id));
        return entries != null && !entries.isEmpty() && JAVA.equals(entries.get(entries.size() - 1).source);
    }

    /** Every profile in effect, in registration order. */
    public static List<CollisionProfile> all() {
        List<CollisionProfile> out = new ArrayList<>();
        snapshot.byId.values().forEach(entries -> out.add(entries.get(entries.size() - 1).profile));
        return out;
    }

    /** Every profile id, in registration order. */
    public static List<String> ids() {
        return List.copyOf(snapshot.byId.keySet());
    }

    private static Map<String, List<Entry>> copy(Map<String, List<Entry>> byId) {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(byId));
    }

    // ---- the shipped profiles (doc 41 §3.3) ----

    /** One row per shipped channel, so a shipped profile never leans on a channel's default. */
    private static ResponseTable rows(ChannelResponse world, ChannelResponse body, ChannelResponse hurt,
                                      ChannelResponse attack, ChannelResponse trigger,
                                      ChannelResponse visibility, ChannelResponse vanillaAim) {
        Map<String, ChannelResponse> rows = new LinkedHashMap<>();
        rows.put(WORLD_ID, world);
        rows.put(BODY_ID, body);
        rows.put(HURT_ID, hurt);
        rows.put(ATTACK_ID, attack);
        rows.put(TRIGGER_ID, trigger);
        rows.put(VISIBILITY_ID, visibility);
        rows.put(VANILLA_AIM_ID, vanillaAim);
        return ResponseTable.of(rows);
    }

    /**
     * Registers the shipped profiles. Needs {@link CollisionChannels#bootstrap()} first, because a
     * table canonicalises its channel names as it is built.
     */
    public static synchronized void bootstrap() {
        CollisionChannels.bootstrap();
        register(new CollisionProfile(NO_COLLISION, CollisionEnabled.NO_COLLISION, WORLD_ID,
                ResponseTable.all(IGNORE), "es.collision.preset.no_collision.tips"));
        register(new CollisionProfile(OVERLAP_ALL, CollisionEnabled.QUERY_ONLY, TRIGGER_ID,
                ResponseTable.all(OVERLAP), "es.collision.preset.overlap_all.tips"));
        register(new CollisionProfile(BLOCK_ALL, CollisionEnabled.QUERY_ONLY, WORLD_ID,
                ResponseTable.all(BLOCK), "es.collision.preset.block_all.tips"));
        register(new CollisionProfile(BODY, CollisionEnabled.QUERY_ONLY, BODY_ID,
                rows(BLOCK, BLOCK, IGNORE, OVERLAP, OVERLAP, IGNORE, BLOCK), "es.collision.preset.body.tips"));
        register(new CollisionProfile(VANILLA_BODY, CollisionEnabled.QUERY_ONLY, BODY_ID,
                rows(BLOCK, BLOCK, IGNORE, OVERLAP, OVERLAP, IGNORE, BLOCK),
                "es.collision.preset.vanilla_body.tips"));
        register(new CollisionProfile(HURT_BOX, CollisionEnabled.QUERY_ONLY, HURT_ID,
                rows(IGNORE, IGNORE, IGNORE, OVERLAP, IGNORE, IGNORE, BLOCK), "es.collision.preset.hurt_box.tips"));
        register(new CollisionProfile(SHIELD, CollisionEnabled.QUERY_ONLY, HURT_ID,
                rows(IGNORE, IGNORE, IGNORE, BLOCK, IGNORE, IGNORE, BLOCK), "es.collision.preset.shield.tips"));
        register(new CollisionProfile(ATTACK_VOLUME, CollisionEnabled.NO_COLLISION, ATTACK_ID,
                rows(IGNORE, OVERLAP, OVERLAP, IGNORE, OVERLAP, IGNORE, IGNORE),
                "es.collision.preset.attack_volume.tips"));
        register(new CollisionProfile(TRIGGER, CollisionEnabled.QUERY_ONLY, TRIGGER_ID,
                rows(IGNORE, OVERLAP, IGNORE, OVERLAP, IGNORE, IGNORE, IGNORE), "es.collision.preset.trigger.tips"));
        register(new CollisionProfile(WORLD, CollisionEnabled.QUERY_ONLY, WORLD_ID,
                rows(BLOCK, BLOCK, IGNORE, BLOCK, IGNORE, BLOCK, BLOCK), "es.collision.preset.world.tips"));
    }
}
