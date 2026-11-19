package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Who a binding stands for in one playback, on one side: an entity, or a prefab this client spawned for itself.
 *
 * <p>A client is told of an entity by its network id, and may be told before the entity itself has arrived (a body
 * the server spawned for the playback in the same tick), so the entity is looked up each time it is asked for until
 * it is there.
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
            // in the level it was bound in: a player gone to another dimension is the same body in another level, and
            // the sequence's marks are nowhere there
            return known.level() == level ? known : null;
        }
        if (level != null && level.isClientSide()) {
            known = level.getEntity(networkId);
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
     * Whether what a track writes to it is written on this side: a prefab only this client has, here; an entity, on
     * the server, whose copies hear of it as they hear of anything else that happens to it.
     */
    public boolean isAuthority(boolean clientSide) {
        return local != null || !clientSide;
    }

    /**
     * Where it is in the level, for something that looks at it: the object of its called {@code object} (a name, or a
     * path of names), or with none named — or none found — an entity's eyes, a prefab's own place. Null when it is not
     * here.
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

    /** Its first component of a class: across an entity's mounts, the driving one first. */
    @Nullable
    public <T> T find(Class<T> type) {
        if (local != null) {
            return local.isDestroyed() ? null : local.root().getComponentInChildren(type);
        }
        Entity body = entity();
        return body == null ? null : ESEntityRuntime.find(body, type);
    }

    /** Its first component of a kind, as the Add Component menu lists kinds. */
    @Nullable
    public ESComponent findOfType(String type) {
        if (local != null) {
            return local.isDestroyed()
                    ? null
                    : local.root().getComponentInChildren(ESComponent.class, each -> ESComponents.isOfType(each, type));
        }
        Entity body = entity();
        return body == null ? null : ESEntityRuntime.findComponentOfType(body, type);
    }
}
