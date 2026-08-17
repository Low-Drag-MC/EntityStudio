package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>The way into EntityStudio for any Minecraft entity.</b>
 *
 * <p>An entity that implements this can carry EntityStudio prefabs — one, several, or none — and
 * the components on those prefabs drive its animation, its presentation, and (once movement lands)
 * its behaviour and its data. Every {@code Entity} implements it, via mixin, so the answer to "can
 * this thing wear our content" is always yes: a pig, a boat, an armour stand, the player.
 *
 * <p><b>This is an enhancement framework, not a replacement one.</b> A mount can be purely additive
 * (a pair of wings on an otherwise untouched pig), it can modify what the host does, or it can
 * replace the host's own rendering — and which of those is a per-mount decision, not a property of
 * this interface (see {@link ESMountPolicy}). Nothing here obliges an entity to give anything up.
 *
 * <p>The declaration side (which prefabs) lives in a replicated data attachment and exists on both
 * sides. The instantiated side ({@link #esInstance}) is the live object tree, and today only the
 * client builds one — the server has no assets to build it from (design doc 16 §4.1). A
 * server-side tree arrives with the movement component, which needs one.
 */
public interface IESEntity {

    /** The entity this is. Implementations are entities; the cast is the whole implementation. */
    default Entity esSelf() {
        return (Entity) this;
    }

    /** What this entity is carrying. Empty for the overwhelming majority of entities. */
    default List<ESMount> esMounts() {
        return esSelf().getData(ESAttachments.MOUNTS).view();
    }

    @Nullable
    default ESMount esMount(String id) {
        return esSelf().getData(ESAttachments.MOUNTS).find(id);
    }

    /**
     * Adds a mount, or replaces the one with the same id.
     *
     * <p>Server-side: writing the attachment is what replicates it. Calling this on the client
     * changes only that client, and the next update from the server overwrites it.
     */
    default void addESMount(ESMount mount) {
        Entity self = esSelf();
        self.setData(ESAttachments.MOUNTS, self.getData(ESAttachments.MOUNTS).with(mount));
    }

    /** @return false when nothing had that id, in which case no sync was provoked either */
    default boolean removeESMount(String id) {
        Entity self = esSelf();
        ESMounts current = self.getData(ESAttachments.MOUNTS);
        ESMounts next = current.without(id);
        if (next == current) {
            return false;
        }
        self.setData(ESAttachments.MOUNTS, next);
        return true;
    }

    /**
     * The live object tree for one mount, or null while it has not been built.
     *
     * <p>Null is ordinary, not an error: the tree is built from assets, and a client that does not
     * have the prefab installed simply never gets one. It is also null for a moment after the mount
     * arrives, and always null on a dedicated server.
     */
    @Nullable
    default PrefabInstance esInstance(String id) {
        return ESEntityInstances.instance(esSelf(), id);
    }

    /** True when this entity carries anything at all — the cheap check before doing any work. */
    default boolean hasESContent() {
        return !esSelf().getData(ESAttachments.MOUNTS).isEmpty();
    }

    /** Convenience for the common "is this entity one of ours" test at a call site with an Entity. */
    static IESEntity of(Entity entity) {
        return (IESEntity) entity;
    }
}
