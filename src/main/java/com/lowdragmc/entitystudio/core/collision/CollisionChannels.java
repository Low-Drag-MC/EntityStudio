package com.lowdragmc.entitystudio.core.collision;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What a volume is, and what a query is asking</b> — Unreal's collision channels (doc 41 §3.1).
 *
 * <p>Two kinds, as in Unreal: an <b>object</b> channel is what a volume <i>is</i> (a hurt box, an
 * attack volume, a body, a block); a <b>trace</b> channel is only ever what a query <i>asks as</i>
 * (vanilla's aiming, a line of sight). Both appear in every response table; only object channels are
 * offered as a volume's type.
 *
 * <p><b>Registered, not an enum</b>, so a third party adds {@code "mymod:shield"} without an id
 * budget or an edit here. Bits are handed out in <b>id order</b> rather than registration order, so
 * two machines that registered the same set agree whatever order their mods loaded in.
 *
 * <p>⚠️ Reads never lock: the registry is an immutable snapshot swapped on every registration,
 * because {@link #bit} and {@link #defaultResponse} are asked on every query and every mask.
 */
public final class CollisionChannels {

    /** How many channels there is room for — sixty-four, the same as Unreal 5.8 ({@code EngineTypes.h:1098–1168}). */
    public static final int MAX = 64;

    /** What a channel is for — see the class note. */
    public enum Kind {
        /** What a volume is. Offered as a volume's type. */
        OBJECT,
        /** What a query asks as. Never a volume's type. */
        TRACE
    }

    /**
     * One registered channel.
     *
     * @param defaultResponse what a response table that does not mention this channel answers —
     *                        Unreal's per-channel {@code DefaultResponse}
     */
    public record Channel(String id, Kind kind, ChannelResponse defaultResponse, long bit) {
    }

    private record Snapshot(Map<String, Channel> byId, List<String> ids, Map<String, String> redirects,
                            int version) {
    }

    private static volatile Snapshot snapshot = new Snapshot(Map.of(), List.of(), Map.of(), 0);

    private CollisionChannels() {
    }

    /** An object channel whose unmentioned response is {@code OVERLAP}. */
    public static long register(String id) {
        return register(id, Kind.OBJECT, ChannelResponse.OVERLAP);
    }

    /**
     * Claims the bit for {@code id}, or hands back the one it already has.
     *
     * <p>Idempotent, and the first registration decides the kind and the default. Safe to call from
     * a static initialiser — which is where a channel should be claimed, so that it exists before
     * any packet or asset can name it.
     */
    public static synchronized long register(String id, Kind kind, ChannelResponse defaultResponse) {
        Snapshot now = snapshot;
        Channel existing = now.byId.get(id);
        if (existing != null) {
            return existing.bit;
        }
        if (now.byId.size() >= MAX) {
            throw new IllegalStateException("all " + MAX + " collision channels are claimed: " + now.ids);
        }
        List<String> ids = new ArrayList<>(now.ids);
        ids.add(id);
        ids.sort(null);
        Map<String, Channel> byId = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            String each = ids.get(i);
            Channel old = now.byId.get(each);
            byId.put(each, old == null
                    ? new Channel(each, kind, defaultResponse, 1L << i)
                    : new Channel(each, old.kind, old.defaultResponse, 1L << i));
        }
        snapshot = new Snapshot(Map.copyOf(byId), List.copyOf(ids), now.redirects, now.version + 1);
        return byId.get(id).bit;
    }

    /**
     * {@code from} now means {@code to} — Unreal's {@code +CollisionChannelRedirects}, so a renamed
     * channel keeps every asset that still names it by its old id.
     */
    public static synchronized void redirect(String from, String to) {
        Snapshot now = snapshot;
        Map<String, String> redirects = new HashMap<>(now.redirects);
        redirects.put(from, to);
        snapshot = new Snapshot(now.byId, now.ids, Map.copyOf(redirects), now.version + 1);
    }

    /** The id {@code id} stands for after redirects. */
    public static String canonical(String id) {
        Map<String, String> redirects = snapshot.redirects;
        String current = id;
        // bounded, so a redirect cycle an author typed cannot hang a query
        for (int i = 0; i < 8; i++) {
            String next = redirects.get(current);
            if (next == null) {
                return current;
            }
            current = next;
        }
        return current;
    }

    /** The registered channel, after redirects, or null for a name nothing registered. */
    @Nullable
    public static Channel channel(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        return snapshot.byId.get(canonical(id));
    }

    /**
     * The bit a name claimed, or 0 for a name nothing registered.
     *
     * <p>Zero rather than an exception, and zero is inert: a shape whose channel is 0 matches
     * nothing and is matched by nothing, so an asset naming a channel whose mod is not installed
     * goes quiet instead of taking a body's combat with it.
     */
    public static long bit(String id) {
        Channel channel = channel(id);
        return channel == null ? 0L : channel.bit;
    }

    /** What a table that does not mention {@code id} answers; {@code IGNORE} for an unknown name. */
    public static ChannelResponse defaultResponse(String id) {
        Channel channel = channel(id);
        return channel == null ? ChannelResponse.IGNORE : channel.defaultResponse;
    }

    /** The channel's kind; {@link Kind#OBJECT} for an unknown name. */
    public static Kind kind(String id) {
        Channel channel = channel(id);
        return channel == null ? Kind.OBJECT : channel.kind;
    }

    /** Every claimed name, in the order that decides the bits. */
    public static List<String> ids() {
        return snapshot.ids;
    }

    /** Every claimed name of one kind, in bit order. */
    public static List<String> ids(Kind kind) {
        Snapshot now = snapshot;
        List<String> out = new ArrayList<>(now.ids.size());
        for (String id : now.ids) {
            if (now.byId.get(id).kind == kind) {
                out.add(id);
            }
        }
        return List.copyOf(out);
    }

    /** The bits of every channel of one kind. */
    public static long mask(Kind kind) {
        long mask = 0L;
        for (Channel channel : snapshot.byId.values()) {
            if (channel.kind == kind) {
                mask |= channel.bit;
            }
        }
        return mask;
    }

    /**
     * Bumped by every registration and redirect — what a cached mask compares against, because a new
     * channel renumbers the bits of the ones already there.
     */
    public static int version() {
        return snapshot.version;
    }

    // ---- the ones this mod ships ----

    /** <b>Blocks</b> — the terrain. Not a volume: queries ask the level's own block collision. Unreal's {@code WorldStatic}. */
    public static final String WORLD_ID = "es:world";

    /**
     * <b>An entity's own box</b> — every entity has one, vanilla or ours (doc 41 §3.4). Unreal's
     * {@code Pawn}: the capsule, as opposed to the mesh's per-bone bodies.
     */
    public static final String BODY_ID = "es:body";

    /** <b>Can be hit, part by part.</b> A shield is one too, with a different response to attacks. */
    public static final String HURT_ID = "es:hurt";

    /** <b>Does the hitting.</b> A sword's edge, a claw, the volume a montage window sweeps. */
    public static final String ATTACK_ID = "es:attack";

    /** <b>Notices, does nothing.</b> An aura, a trigger region, a detection cone. */
    public static final String TRIGGER_ID = "es:trigger";

    /** <b>Line of sight</b> — what a radial damage asks as to be stopped by a wall. Unreal's {@code Visibility}. */
    public static final String VISIBILITY_ID = "es:visibility";

    /**
     * <b>Minecraft's own aiming</b> — an arrow, a snowball, the crosshair.
     *
     * <p>A trace channel: it is what vanilla's aiming asks as, never what a volume is. A row in the
     * response table decides whether an arrow can find a volume.
     */
    public static final String VANILLA_AIM_ID = "es:vanilla_aim";

    /** The name {@link #VANILLA_AIM_ID} had before it was a trace channel — redirected. */
    public static final String LEGACY_VANILLA_HIT_ID = "es:vanilla_hit";

    /**
     * Registers the shipped channels, on both dists, before anything can name one.
     *
     * <p>⚠️ Bits decided by which ids are present are only portable if both ends registered the same
     * ids. A channel that registered lazily would shift every other channel's bit on the machine that
     * had run it.
     */
    public static synchronized void bootstrap() {
        register(WORLD_ID, Kind.OBJECT, ChannelResponse.IGNORE);
        register(BODY_ID, Kind.OBJECT, ChannelResponse.OVERLAP);
        register(HURT_ID, Kind.OBJECT, ChannelResponse.OVERLAP);
        register(ATTACK_ID, Kind.OBJECT, ChannelResponse.OVERLAP);
        register(TRIGGER_ID, Kind.OBJECT, ChannelResponse.OVERLAP);
        register(VISIBILITY_ID, Kind.TRACE, ChannelResponse.IGNORE);
        register(VANILLA_AIM_ID, Kind.TRACE, ChannelResponse.OVERLAP);
        if (canonical(LEGACY_VANILLA_HIT_ID).equals(LEGACY_VANILLA_HIT_ID)) {
            redirect(LEGACY_VANILLA_HIT_ID, VANILLA_AIM_ID);
        }
    }
}
