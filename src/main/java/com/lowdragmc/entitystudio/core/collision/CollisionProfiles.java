package com.lowdragmc.entitystudio.core.collision;

import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.BLOCK;
import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.IGNORE;
import static com.lowdragmc.entitystudio.core.collision.ChannelResponse.OVERLAP;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.ATTACK_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.BODY_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.HURT_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.PHYSICS_BODY_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.TRIGGER_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.VANILLA_AIM_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.VISIBILITY_ID;
import static com.lowdragmc.entitystudio.core.collision.CollisionChannels.WORLD_ID;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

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
    /**
     * A rigid body of the level's physics, a crate: what MineBox3D's bodies answer with, and a solid volume's. Unreal's
     * {@code PhysicsActor}, which blocks everything — save Minecraft's own aim: an arrow meets a crate as MineBox3D
     * has it, not through us (doc 56 §19.4 #3).
     */
    public static final String PHYSICS_ACTOR = "es:physics_actor";
    /**
     * A ragdoll — a pose source's default, Unreal's {@code Ragdoll}: a Physics Actor bodies walk through. ⚠️ A pose
     * source takes only its physics: a ragdoll is in no query until hits are talked over (doc 56 §20.4).
     */
    public static final String RAGDOLL = "es:ragdoll";

    private record Entry(CollisionProfile profile, String source) {}

    /**
     * Per id, every source's registration, the latest last; per redirected name, every source's
     * redirect, the same way; and the redirects in effect, derived, because {@link #canonical} is asked
     * on every lookup.
     */
    private record Snapshot(
            Map<String, List<Entry>> byId,
            Map<String, List<Redirection>> redirectsByName,
            Map<String, String> redirects) {}

    private record Redirection(String to, String source) {}

    private static volatile Snapshot snapshot = new Snapshot(Map.of(), Map.of(), Map.of());

    private CollisionProfiles() {}

    /** Registers a profile defined in Java. */
    public static void register(CollisionProfile profile) {
        register(profile, JAVA);
    }

    /** Registers a profile from {@code source}; the latest registration of an id is the one in effect. */
    public static synchronized void register(CollisionProfile profile, String source) {
        if (profile.id().isEmpty() || CUSTOM.equals(profile.id())) {
            throw new IllegalArgumentException(
                    "a collision profile needs an id, and '" + CUSTOM + "' is reserved: " + profile);
        }
        Snapshot now = snapshot;
        Map<String, List<Entry>> byId = new LinkedHashMap<>(now.byId);
        List<Entry> entries = new ArrayList<>(byId.getOrDefault(profile.id(), List.of()));
        entries.removeIf(entry -> entry.source.equals(source));
        entries.add(new Entry(profile, source));
        byId.put(profile.id(), List.copyOf(entries));
        snapshot = new Snapshot(copy(byId), now.redirectsByName, now.redirects);
    }

    /**
     * Takes back everything {@code source} registered — profiles and redirects both — so whatever it
     * had overridden is in effect again. A table that is gone.
     */
    public static void removeSource(String source) {
        retainSource(source, Set.of(), Set.of());
    }

    /**
     * Takes back what {@code source} registered <b>except</b> the profiles in {@code ids} and the
     * redirects of the names in {@code redirected}, in one step — a table read again after an edit,
     * whose surviving rows were registered afresh just before this, so a reader on another thread
     * never finds one of them missing in between.
     */
    public static synchronized void retainSource(String source, Set<String> ids, Set<String> redirected) {
        Snapshot now = snapshot;
        Map<String, List<Entry>> byId = new LinkedHashMap<>();
        now.byId.forEach((id, entries) -> {
            List<Entry> kept = new ArrayList<>(entries);
            if (!ids.contains(id)) {
                kept.removeIf(entry -> entry.source.equals(source));
            }
            if (!kept.isEmpty()) {
                byId.put(id, List.copyOf(kept));
            }
        });
        Map<String, List<Redirection>> redirectsByName = new LinkedHashMap<>();
        now.redirectsByName.forEach((from, redirections) -> {
            List<Redirection> kept = new ArrayList<>(redirections);
            if (!redirected.contains(from)) {
                kept.removeIf(redirection -> redirection.source.equals(source));
            }
            if (!kept.isEmpty()) {
                redirectsByName.put(from, List.copyOf(kept));
            }
        });
        snapshot = new Snapshot(copy(byId), Map.copyOf(redirectsByName), effective(redirectsByName));
    }

    /** {@code from} now means {@code to}, said by Java — Unreal's {@code +ProfileRedirects}. */
    public static void redirect(String from, String to) {
        redirect(from, to, JAVA);
    }

    /** {@code from} now means {@code to}, said by {@code source}; the latest word on a name is the one in effect. */
    public static synchronized void redirect(String from, String to, String source) {
        Snapshot now = snapshot;
        Map<String, List<Redirection>> redirectsByName = new LinkedHashMap<>(now.redirectsByName);
        List<Redirection> redirections = new ArrayList<>(redirectsByName.getOrDefault(from, List.of()));
        redirections.removeIf(redirection -> redirection.source.equals(source));
        redirections.add(new Redirection(to, source));
        redirectsByName.put(from, List.copyOf(redirections));
        snapshot = new Snapshot(now.byId, Map.copyOf(redirectsByName), effective(redirectsByName));
    }

    private static Map<String, String> effective(Map<String, List<Redirection>> redirectsByName) {
        Map<String, String> redirects = new HashMap<>();
        redirectsByName.forEach((from, redirections) -> redirects.put(from, redirections.getLast().to));
        return Map.copyOf(redirects);
    }

    /** Every profile redirect in effect, {@code from → to}. */
    public static Map<String, String> redirects() {
        return snapshot.redirects;
    }

    /** The redirects Java said, whatever a table has said over them since — the library's built-in table. */
    public static Map<String, String> javaRedirects() {
        Map<String, String> out = new HashMap<>();
        snapshot.redirectsByName.forEach((from, redirections) -> {
            for (Redirection redirection : redirections) {
                if (JAVA.equals(redirection.source)) {
                    out.put(from, redirection.to);
                }
            }
        });
        return out;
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

    /**
     * What Java registered, in registration order — <b>including</b> a profile a table has since
     * registered the same id over (the table's is the one in effect; this is what Java said). The
     * library's built-in table.
     */
    public static List<CollisionProfile> javaDefined() {
        List<CollisionProfile> out = new ArrayList<>();
        for (List<Entry> entries : snapshot.byId.values()) {
            for (Entry entry : entries) {
                if (JAVA.equals(entry.source)) {
                    out.add(entry.profile);
                }
            }
        }
        return out;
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
    private static ResponseTable rows(
            ChannelResponse world,
            ChannelResponse body,
            ChannelResponse hurt,
            ChannelResponse attack,
            ChannelResponse trigger,
            ChannelResponse physicsBody,
            ChannelResponse visibility,
            ChannelResponse vanillaAim) {
        Map<String, ChannelResponse> rows = new LinkedHashMap<>();
        rows.put(WORLD_ID, world);
        rows.put(BODY_ID, body);
        rows.put(HURT_ID, hurt);
        rows.put(ATTACK_ID, attack);
        rows.put(TRIGGER_ID, trigger);
        rows.put(PHYSICS_BODY_ID, physicsBody);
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
        register(new CollisionProfile(
                NO_COLLISION,
                CollisionEnabled.NO_COLLISION,
                WORLD_ID,
                ResponseTable.all(IGNORE),
                "es.collision.preset.no_collision.tips"));
        register(new CollisionProfile(
                OVERLAP_ALL,
                CollisionEnabled.QUERY_ONLY,
                TRIGGER_ID,
                ResponseTable.all(OVERLAP),
                "es.collision.preset.overlap_all.tips"));
        register(new CollisionProfile(
                BLOCK_ALL,
                CollisionEnabled.QUERY_AND_PHYSICS,
                WORLD_ID,
                ResponseTable.all(BLOCK),
                "es.collision.preset.block_all.tips"));
        register(new CollisionProfile(
                BODY,
                CollisionEnabled.QUERY_ONLY,
                BODY_ID,
                rows(BLOCK, BLOCK, IGNORE, OVERLAP, OVERLAP, BLOCK, IGNORE, BLOCK),
                "es.collision.preset.body.tips"));
        register(new CollisionProfile(
                VANILLA_BODY,
                CollisionEnabled.QUERY_ONLY,
                BODY_ID,
                rows(BLOCK, BLOCK, IGNORE, OVERLAP, OVERLAP, BLOCK, IGNORE, BLOCK),
                "es.collision.preset.vanilla_body.tips"));
        register(new CollisionProfile(
                HURT_BOX,
                CollisionEnabled.QUERY_ONLY,
                HURT_ID,
                rows(IGNORE, IGNORE, IGNORE, OVERLAP, IGNORE, IGNORE, IGNORE, BLOCK),
                "es.collision.preset.hurt_box.tips"));
        register(new CollisionProfile(
                SHIELD,
                CollisionEnabled.QUERY_ONLY,
                HURT_ID,
                rows(IGNORE, IGNORE, IGNORE, BLOCK, IGNORE, IGNORE, IGNORE, BLOCK),
                "es.collision.preset.shield.tips"));
        // a crate stops a blade swung as itself, as one met by the attack channel does (doc 56 §19.4 #2)
        register(new CollisionProfile(
                ATTACK_VOLUME,
                CollisionEnabled.NO_COLLISION,
                ATTACK_ID,
                rows(IGNORE, OVERLAP, OVERLAP, IGNORE, OVERLAP, BLOCK, IGNORE, IGNORE),
                "es.collision.preset.attack_volume.tips"));
        register(new CollisionProfile(
                TRIGGER,
                CollisionEnabled.QUERY_ONLY,
                TRIGGER_ID,
                rows(IGNORE, OVERLAP, IGNORE, OVERLAP, IGNORE, OVERLAP, IGNORE, IGNORE),
                "es.collision.preset.trigger.tips"));
        register(new CollisionProfile(
                WORLD,
                CollisionEnabled.QUERY_ONLY,
                WORLD_ID,
                rows(BLOCK, BLOCK, IGNORE, BLOCK, IGNORE, BLOCK, BLOCK, BLOCK),
                "es.collision.preset.world.tips"));
        register(new CollisionProfile(
                PHYSICS_ACTOR,
                CollisionEnabled.QUERY_AND_PHYSICS,
                PHYSICS_BODY_ID,
                rows(BLOCK, BLOCK, BLOCK, BLOCK, BLOCK, BLOCK, BLOCK, IGNORE),
                "es.collision.preset.physics_actor.tips"));
        // Unreal's Ragdoll: a Physics Actor that the bodies of pawns walk through and sight passes
        register(new CollisionProfile(
                RAGDOLL,
                CollisionEnabled.QUERY_AND_PHYSICS,
                PHYSICS_BODY_ID,
                rows(BLOCK, IGNORE, BLOCK, BLOCK, BLOCK, BLOCK, IGNORE, IGNORE),
                "es.collision.preset.ragdoll.tips"));
    }
}
