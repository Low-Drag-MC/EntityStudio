package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Who a binding stands for in one playback, on one side: an entity, or a prefab this client spawned for itself.
 *
 * <p>A client is told of an entity by its network id, possibly before the entity has arrived (a body the server spawned
 * for the playback in the same tick), so it is looked up on every ask until found.
 */
public final class SequenceTarget {

    @Nullable
    private Entity entity;

    private final int networkId;

    @Nullable
    private final Level level;

    @Nullable
    private final PrefabInstance local;

    private SequenceTarget(
            @Nullable Entity entity, int networkId, @Nullable Level level, @Nullable PrefabInstance local) {
        this.entity = entity;
        this.networkId = networkId;
        this.level = level;
        this.local = local;
    }

    public static SequenceTarget of(Entity entity) {
        return new SequenceTarget(entity, entity.getId(), entity.level(), null);
    }

    /** An entity a client was told of, there or still on its way. */
    public static SequenceTarget ofNetworkId(Level level, int networkId) {
        return new SequenceTarget(null, networkId, level, null);
    }

    public static SequenceTarget ofLocal(PrefabInstance local) {
        return new SequenceTarget(null, -1, null, local);
    }

    /** The entity, or null: a local prefab has none, and a client's may not have arrived or may be gone. */
    @Nullable
    public Entity entity() {
        if (local != null) {
            return null;
        }
        Entity known = entity;
        if (known != null && !known.isRemoved()) {
            // only in the level it was bound in: a player gone to another dimension is the same body, but the
            // sequence's marks are not there
            return known.level() == level ? known : null;
        }
        if (level != null && level.isClientSide()) {
            known = ESLevelRuntime.bodyOf(level, networkId);
            entity = known;
            return known;
        }
        return null;
    }

    /** The prefab this client spawned for it, or null for an entity. */
    @Nullable
    public PrefabInstance local() {
        return local;
    }

    /** As a server names it to a client; -1 for what no server knows. */
    public int networkId() {
        return networkId;
    }

    /**
     * Whether tracks write to it on this side: here for a prefab only this client has; on the server for an entity,
     * whose client copies follow as they follow anything else.
     */
    public boolean isAuthority(boolean clientSide) {
        return local != null || !clientSide;
    }

    /**
     * Where something looking at it aims: its object named {@code object} (a name or a path of names), else an
     * entity's eyes or a prefab's own place. Null when it is not on this side.
     */
    @Nullable
    public Vec3 point(String object, float partialTicks) {
        if (local != null) {
            if (local.isDestroyed()) {
                return null;
            }
            ESObject named = object.isEmpty() ? null : local.root().findByPath(object);
            return (named != null ? named : local.root()).levelPosition(partialTicks);
        }
        Entity body = entity();
        if (body == null) {
            return null;
        }
        ESEntityRuntime runtime = object.isEmpty() ? null : ESEntityRuntime.of(body);
        if (runtime != null) {
            for (PrefabInstance instance : runtime.all()) {
                ESObject named = instance.root().findByPath(object);
                if (named != null) {
                    return named.levelPosition(partialTicks);
                }
            }
        }
        return body.getEyePosition(partialTicks);
    }

    /**
     * What something that follows it is measured from: where it is and how it is turned, as a body is turned (its
     * front is +Z). Its object called {@code object}, or with none named — or none found — the body itself: an entity's
     * feet and the way its body faces, a prefab's own place. Null when it is not here.
     */
    @Nullable
    public SequenceOrigin frame(String object, float partialTicks) {
        if (local != null) {
            if (local.isDestroyed()) {
                return null;
            }
            ESObject named = object.isEmpty() ? null : local.root().findByPath(object);
            return named != null
                    ? frameOf(named, partialTicks)
                    : SequenceOrigin.ofTree(local.placedPosition(), local.placedRotation());
        }
        Entity body = entity();
        if (body == null) {
            return null;
        }
        ESEntityRuntime runtime = object.isEmpty() ? null : ESEntityRuntime.of(body);
        if (runtime != null) {
            for (PrefabInstance instance : runtime.all()) {
                ESObject named = instance.root().findByPath(object);
                if (named != null) {
                    return frameOf(named, partialTicks);
                }
            }
        }
        // as its prefab is drawn on it (PrefabInstance.hostToWorld), less the model's half turn
        return new SequenceOrigin(
                body.getPosition(partialTicks), IESEntity.of(body).esOrientation(partialTicks, new Quaternionf()));
    }

    /** An object's front is its −Z (doc 84); a frame's is +Z. */
    private static SequenceOrigin frameOf(ESObject object, float partialTicks) {
        return new SequenceOrigin(
                object.levelPosition(partialTicks),
                object.levelRotation(partialTicks).rotateY((float) Math.PI));
    }

    /** Its first component of a class: across an entity's mounts, the driving one first. */
    @Nullable
    public <T> T find(Class<T> type) {
        if (local != null) {
            return local.isDestroyed() ? null : local.root().getComponentInChildren(type);
        }
        Entity body = entity();
        return body == null ? null : ESEntityRuntime.find(body, type);
    }

    /**
     * Its first component of a class that {@code wanted} accepts, ranked as {@link #find} ranks: across an entity's
     * mounts, the driving one first. Filtered in the search, so that the ranking holds over the ones accepted.
     */
    @Nullable
    public <T> T find(Class<T> type, Predicate<? super T> wanted) {
        if (local != null) {
            return local.isDestroyed() ? null : local.root().getComponentInChildren(type, wanted);
        }
        Entity body = entity();
        ESEntityRuntime runtime = body == null ? null : ESEntityRuntime.of(body);
        return runtime == null ? null : runtime.find(type, wanted);
    }

    /**
     * Each of its components of a class, into {@code into}: across an entity's mounts in mount order, not ranked as
     * {@link #find} ranks them. For what every one of them means; to pick one, {@link #find(Class, Predicate)}.
     */
    public <T> List<T> findAll(Class<T> type, List<T> into) {
        if (local != null) {
            return local.isDestroyed() ? into : local.root().getComponentsInChildren(type, into);
        }
        Entity body = entity();
        return body == null ? into : ESEntityRuntime.findAll(body, type, into);
    }

    /** Its component at {@code path}: across an entity's mounts, the first that has it, the driving ones first. */
    @Nullable
    public ESComponent component(ComponentPath path) {
        if (local != null) {
            return local.isDestroyed() ? null : path.in(local.root());
        }
        Entity body = entity();
        ESEntityRuntime runtime = body == null ? null : ESEntityRuntime.of(body);
        return runtime == null ? null : runtime.findIn(instance -> path.in(instance.root()));
    }
}
