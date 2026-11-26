package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The object channels as the physics has them (doc 56 §21.7 #4): what a solid shape is, and what it bumps into.
 * Unreal's rule — two bodies touch when each blocks the other's object type; overlap and ignore pass through — is Box3D's
 * filter exactly, each shape's category in the other's mask, so a channel needs a category and a table becomes a mask.
 *
 * <p>Not the categories queries ask ({@link MineBox3DBackend#nativeBits}): a solid shape is no query volume — a
 * collider's queries are its sensor's, and a ragdoll is in no query (doc 56 §20.4, a ruling that holds until hits are
 * discussed).
 *
 * <p>Blocking {@code es:world} meets the blocks too (MineBox3D's terrain), blocking {@code es:body} the entities' boxes
 * (its entity proxies) — and a ragdoll is {@code es:physics_body}, in the physics-asset bodies' category
 * ({@link #PHYSICS_BODY}). A solid of the world or body type is a category of its own, not terrain's or a proxy's:
 * MineBox3D reads those as what they are. The blocks and the proxies take every category, so for them only our side's
 * answer counts — an entity's box is met as its physics collision switch says (body shape), not by its profile.
 *
 * <p>Another mod's MineBox3D body made with a plain filter is in every category, so it meets a solid shape of ours that
 * blocks anything at all.
 */
public final class PhysicsCategories {

    // Not "physics_body": the query channel es:physics_body is a category key of its own (MineBox3DBackend.queryKey),
    // and the two would be one bit. Paths under physics/ are ours; a query channel's key is its id.
    private static final ResourceLocation PHYSICS_BODY_KEY =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "physics/asset_body");

    /**
     * A ragdoll's body, and what blocking {@code es:physics_body} meets — the physics-asset bodies' category. A bit is
     * this side's own: a server and its client may hand them out in another order, and MineBox3D sends a synced body's
     * filter by id.
     */
    public static final long PHYSICS_BODY = register(PHYSICS_BODY_KEY, CollisionChannels.PHYSICS_BODY_ID);

    /** Per object channel: what a shape of it is, and what blocking it meets. */
    private record Channel(long category, long met) {}

    private record Built(int version, Map<String, Channel> byChannel) {}

    private static volatile Built built = new Built(Integer.MIN_VALUE, Map.of());

    private PhysicsCategories() {}

    /** What a solid shape of this object type is; 0 for a channel there is no category for. */
    public static long category(String objectType) {
        Channel found = current().byChannel.get(CollisionChannels.canonical(objectType));
        return found == null ? 0L : found.category;
    }

    /** What a solid shape answering {@code responses} bumps into: everything of every object channel it blocks. */
    public static long mask(ResponseTable responses) {
        long mask = 0L;
        for (Map.Entry<String, Channel> each : current().byChannel.entrySet()) {
            if (responses.get(each.getKey()) == ChannelResponse.BLOCK) {
                mask |= each.getValue().met;
            }
        }
        return mask;
    }

    private static Built current() {
        Built now = built;
        return now.version == CollisionChannels.version() ? now : rebuild();
    }

    private static synchronized Built rebuild() {
        int version = CollisionChannels.version();
        if (built.version == version) {
            return built;
        }
        List<String> ids = CollisionChannels.ids(CollisionChannels.Kind.OBJECT);
        Map<String, Channel> byChannel = new HashMap<>();
        for (String id : ids) {
            long category = id.equals(CollisionChannels.PHYSICS_BODY_ID) ? PHYSICS_BODY : register(physicsKey(id), id);
            if (category == 0L) {
                continue;
            }
            long met = category
                    | switch (id) {
                        case CollisionChannels.WORLD_ID -> CollisionCategories.TERRAIN;
                        case CollisionChannels.BODY_ID -> CollisionCategories.ENTITY;
                        default -> 0L;
                    };
            byChannel.put(id, new Channel(category, met));
        }
        Built made = new Built(version, Map.copyOf(byChannel));
        built = made;
        return made;
    }

    private static ResourceLocation physicsKey(String id) {
        ResourceLocation key = ResourceLocation.tryBuild(EntityStudio.MODID, "physics/" + id.replace(':', '/'));
        return key != null
                ? key
                : ResourceLocation.fromNamespaceAndPath(
                        EntityStudio.MODID, "physics/channel_" + Integer.toHexString(id.hashCode()));
    }

    /** 0 with MineBox3D's bits all taken — and not a throw, which in the class's initialiser lost every body. */
    private static long register(ResourceLocation key, String id) {
        try {
            return CollisionCategories.register(key);
        } catch (IllegalStateException full) {
            WarnOnce.warn(
                    "physics-category-" + id,
                    "[es] MineBox3D has no collision category left for the "
                            + "channel '{}' — no solid shape is one, and none bumps into one",
                    id);
            return 0L;
        }
    }
}
