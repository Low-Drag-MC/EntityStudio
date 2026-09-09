package com.lowdragmc.entitystudio.core.collision;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What a volume is</b>, as a registered name that owns one bit — Unreal's collision channel.
 *
 * <p>A collider states one channel ("I am a hurt volume") and a response to every other channel
 * ("attack volumes should overlap me, camera traces should ignore me"). That is two questions with
 * two owners, which is why this is not Unity's single layer matrix: a matrix answers "do these two
 * interact" for a pair, and cannot say that one of them blocks while the other only wants telling.
 *
 * <p><b>Registered, not an enum</b>, for the reason {@code MoveFlags} and {@code MoveStateBlocks}
 * are: a third party adds {@code "mymod:shield"} without an id budget or an edit here. Bits are
 * handed out in <b>id order</b> rather than registration order, so two machines that registered the
 * same set agree whatever order their mods loaded in — the same fix the other two registries carry,
 * made after it had already gone wrong once.
 */
public final class CollisionChannels {

    /** How many channels there is room for. A long's worth, which is thirty more than UE ships. */
    public static final int MAX = 64;

    private static final Map<String, Long> BITS = new LinkedHashMap<>();
    private static List<String> sortedIds = List.of();

    private CollisionChannels() {
    }

    /**
     * Claims the bit for {@code id}, or hands back the one it already has.
     *
     * <p>Idempotent, and safe to call from a static initialiser — which is where a channel should
     * be claimed, so that it exists before any packet or asset can name it.
     */
    public static synchronized long register(String id) {
        Long existing = BITS.get(id);
        if (existing != null) {
            return existing;
        }
        if (BITS.size() >= MAX) {
            throw new IllegalStateException("all " + MAX + " collision channels are claimed: "
                    + BITS.keySet());
        }
        BITS.put(id, 0L);
        List<String> ids = new ArrayList<>(BITS.keySet());
        ids.sort(null);
        sortedIds = List.copyOf(ids);
        for (int i = 0; i < ids.size(); i++) {
            BITS.put(ids.get(i), 1L << i);
        }
        return BITS.get(id);
    }

    /**
     * The bit a name claimed, or 0 for a name nothing registered.
     *
     * <p>Zero rather than an exception, and zero is inert: a shape whose channel is 0 matches
     * nothing and is matched by nothing, so an asset naming a channel whose mod is not installed
     * goes quiet instead of taking a body's combat with it.
     */
    public static synchronized long bit(String id) {
        return BITS.getOrDefault(id, 0L);
    }

    /** Every claimed name, in the order that decides the bits. */
    public static synchronized List<String> ids() {
        return sortedIds;
    }

    // ---- the ones this mod ships ----

    /**
     * <b>Can be hit.</b> The volumes an attack — ours or vanilla's — is looking for.
     *
     * <p>Shipped rather than left to authors because it is the one channel the framework itself has
     * to name: it is what {@code body_shape}'s own box implicitly belongs to, and what the vanilla
     * hit path is refined against (doc 28 §5).
     */
    public static final String HURT_ID = "es:hurt";

    /** <b>Does the hitting.</b> A sword's edge, a claw, the volume a montage window sweeps. */
    public static final String ATTACK_ID = "es:attack";

    /** <b>Notices, does nothing.</b> An aura, a trigger region, a detection cone. */
    public static final String TRIGGER_ID = "es:trigger";

    /**
     * <b>What Minecraft's own aiming is</b> — an arrow, a snowball, a crosshair.
     *
     * <p>Shipped because it is the channel that replaces a boolean. "Is this volume exposed to
     * vanilla" used to be a field on the collider; it is a row in the response table instead, which
     * costs no new concept and says more: a volume can be found by our own scripts and invisible to
     * an arrow, or the other way round, without a second flag for every combination.
     *
     * <p>⚠️ It is what the query <i>is</i>, never what it looks for. Vanilla's aiming looks for
     * {@link #HURT_ID}, so a trigger region is not shootable by default and a hurt box is.
     */
    public static final String VANILLA_HIT_ID = "es:vanilla_hit";

    /**
     * Registers the shipped channels, on both dists, before anything can name one.
     *
     * <p>⚠️ The third registry in this project with this note and the same reason: bits decided by
     * which ids are present are only portable if both ends registered the same ids. A channel that
     * registered lazily would shift every other channel's bit on the machine that had run it.
     */
    public static synchronized void bootstrap() {
        register(ATTACK_ID);
        register(HURT_ID);
        register(TRIGGER_ID);
        register(VANILLA_HIT_ID);
    }
}
