package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An entity as the collision layer sees it</b> — its own box, and the volumes it carries
 * (doc 41 §3.4). Every entity has one, vanilla or ours: the box is {@code es:body}, and a query meets
 * it exactly as it meets a volume.
 *
 * <h2>⭐ Precise first</h2>
 *
 * <p>For a channel or profile query, an entity's body takes part only when the entity has <b>no</b>
 * volume in the world that the query would meet — one that answers the channel and whose type the
 * query does not ignore. With one, the query meets the volumes and not the box around them. This is
 * Unreal's "the capsule ignores the weapon channel, the mesh answers it" made dynamic: a server that
 * is not posing a rig has no live hurt boxes, and the rig is then hit on its body instead of not at
 * all.
 *
 * <p>A lightweight view: the state lives in an attachment ({@link BodyState}) that is only made when
 * something is written, so asking about an entity nobody touched costs no allocation beyond this.
 */
public final class Body {

    private final Entity entity;

    private Body(Entity entity) {
        this.entity = entity;
    }

    public static Body of(Entity entity) {
        return new Body(entity);
    }

    public Entity entity() {
        return entity;
    }

    /** The profile this body answers queries as — see {@link #profileOf(Entity)}. */
    public CollisionProfile profile() {
        return profileOf(entity);
    }

    /** Sets this one entity's profile from Java; null goes back to the usual lookup. */
    public void setProfile(@Nullable String profile) {
        entity.getData(ESAttachments.BODY).profileOverride = profile;
    }

    /**
     * The entity's own switch — Unreal's {@code SetActorEnableCollision}: off takes its body and every
     * volume it carries out of every query and every overlap. It does not touch vanilla movement.
     */
    public boolean isCollisionEnabled() {
        return enabled(entity);
    }

    public void setCollisionEnabled(boolean enabled) {
        BodyState state = entity.getData(ESAttachments.BODY);
        if (state.collisionEnabled == enabled) {
            return;
        }
        state.collisionEnabled = enabled;
        state.volumeMaskVersion = -1;
    }

    /** Every volume this entity carries, on every mounted prefab. */
    public List<ColliderComponent> volumes() {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        return runtime == null ? List.of() : runtime.findAll(ColliderComponent.class, new ArrayList<>(4));
    }

    // ---- the hot-path helpers the query layer uses: no view, no allocation ----

    /** Whether this entity takes part in collision at all; a tree riding nothing has no switch to be off. */
    public static boolean enabled(@Nullable Entity entity) {
        BodyState state = entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY) : null;
        return state == null || state.collisionEnabled;
    }

    /**
     * The profile an entity's body answers queries as: a Java override for this entity; else, for an
     * entity of ours, the driving prefab's {@code body_shape}; else the data map
     * {@code entitystudio:body_profile}; else {@code VanillaBody} for something vanilla lets you aim at
     * and {@code NoCollision} for the rest.
     */
    public static CollisionProfile profileOf(Entity entity) {
        String id = null;
        if (entity.hasData(ESAttachments.BODY)) {
            id = entity.getData(ESAttachments.BODY).profileOverride;
        }
        if (id == null) {
            ESEntityRuntime runtime = ESEntityRuntime.of(entity);
            if (runtime != null) {
                MovementComponent mover = runtime.drivingMover();
                BodyShapeComponent shape = mover == null ? null : mover.bodyShape();
                id = shape == null ? CollisionProfiles.BODY : shape.collisionProfile();
            }
        }
        if (id == null) {
            id = entity.getType().builtInRegistryHolder().getData(BodyProfiles.BODY_PROFILE);
        }
        if (id == null) {
            id = entity.isPickable() ? CollisionProfiles.VANILLA_BODY : CollisionProfiles.NO_COLLISION;
        }
        CollisionProfile profile = CollisionProfiles.get(id);
        if (profile == null) {
            profile = CollisionProfiles.get(CollisionProfiles.NO_COLLISION);
        }
        return profile;
    }

    /**
     * The channels this entity's <b>live</b> volumes answer — in the world, switched on — which is
     * what the precise-first rule asks. Recomputed when a volume changes (see
     * {@link #volumesChanged}) or the channel registry renumbers.
     */
    public static long volumeMask(Entity entity) {
        BodyState state = liveVolumes(entity);
        return state == null ? 0L : state.volumeMask;
    }

    /** The object types this entity's live volumes are. */
    public static long volumeTypeMask(Entity entity) {
        BodyState state = liveVolumes(entity);
        return state == null ? 0L : state.volumeTypeMask;
    }

    @Nullable
    private static BodyState liveVolumes(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        BodyState state = entity.getData(ESAttachments.BODY);
        int version = CollisionChannels.version();
        if (state.volumeMaskVersion == version) {
            return state;
        }
        long mask = 0L;
        long types = 0L;
        List<ColliderComponent> live = new ArrayList<>(4);
        if (state.collisionEnabled) {
            for (PrefabInstance tree : runtime.all()) {
                for (ColliderComponent volume : tree.root().getComponentsInChildren(
                        ColliderComponent.class, new ArrayList<>(4))) {
                    if (volume.isActive() && volume.isInWorld()) {
                        live.add(volume);
                        mask |= volume.responses().anyMask();
                        types |= volume.objectTypeBit();
                    }
                }
            }
        }
        long[] typeBits = new long[live.size()];
        long[] answers = new long[live.size()];
        for (int i = 0; i < live.size(); i++) {
            typeBits[i] = live.get(i).objectTypeBit();
            answers[i] = live.get(i).responses().anyMask();
        }
        state.volumeMask = mask;
        state.volumeTypeMask = types;
        state.volumeTypes = typeBits;
        state.volumeAnswers = answers;
        state.volumeMaskVersion = version;
        return state;
    }

    /**
     * Whether a query asking as {@code channel}, that does not ignore the object types in
     * {@code objectTypes}, should meet this entity's volumes rather than its body: whether one of its
     * live volumes both answers the channel and is one of those types — whether the query would
     * actually meet it. Asking only the first half would make an entity whose volumes the query
     * ignores invisible to that query altogether.
     */
    public static boolean answersByVolumes(Entity entity, String channel, long objectTypes) {
        long bit = CollisionChannels.bit(channel);
        BodyState state = bit == 0L ? null : liveVolumes(entity);
        if (state == null || (state.volumeMask & bit) == 0L || (state.volumeTypeMask & objectTypes) == 0L) {
            return false;
        }
        for (int i = 0; i < state.volumeTypes.length; i++) {
            if ((state.volumeAnswers[i] & bit) != 0L && (state.volumeTypes[i] & objectTypes) != 0L) {
                return true;
            }
        }
        return false;
    }

    /** A volume on this entity went into or out of the world, or changed what it answers. */
    public static void volumesChanged(@Nullable Entity entity) {
        if (entity != null && entity.hasData(ESAttachments.BODY)) {
            entity.getData(ESAttachments.BODY).volumeMaskVersion = -1;
        }
    }
}
