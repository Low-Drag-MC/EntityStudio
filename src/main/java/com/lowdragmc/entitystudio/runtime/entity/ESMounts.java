package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The set of prefabs one entity carries, the value stored in its data attachment. Immutable and replaced wholesale on
 * every change: a handful of entries re-sent whole is cheaper than making a delta protocol correct, and it converges —
 * a client that missed an intermediate state still ends up with the right set.
 */
public record ESMounts(List<ESMount> mounts) {

    public static final ESMounts EMPTY = new ESMounts(List.of());

    public static final Codec<ESMounts> CODEC = ESMount.CODEC.listOf().xmap(ESMounts::new, ESMounts::mounts);

    public static final StreamCodec<ByteBuf, ESMounts> STREAM_CODEC =
            ESMount.STREAM_CODEC.apply(ByteBufCodecs.list()).map(ESMounts::new, ESMounts::mounts);

    /**
     * Deduplicated by id on the way in, last entry winning, as {@link #with} does. The write path cannot produce a
     * duplicate, but a decoded value can (hand-edited NBT, a third party writing the attachment), and two entries with
     * one id would make the tree sync alternate between them, rebuilding both every tick.
     */
    public ESMounts {
        mounts = mounts == null ? List.of() : dedupe(mounts);
    }

    private static List<ESMount> dedupe(List<ESMount> mounts) {
        Map<String, ESMount> byId = new LinkedHashMap<>(mounts.size());
        for (ESMount mount : mounts) {
            if (mount != null) {
                byId.put(mount.id(), mount);
            }
        }
        return List.copyOf(byId.values());
    }

    public boolean isEmpty() {
        return mounts.isEmpty();
    }

    /** What {@code entity} wears, without putting the attachment on one that has none. */
    public static ESMounts of(Entity entity) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts == null ? EMPTY : mounts;
    }

    /** Whether any mount in this set asks for the host mob's vanilla AI to be suppressed. */
    public boolean suppressesHostAi() {
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            if (mount.suppressesHostAi() && !isReplaced(mount)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code mount}, one of these or null, may write to the entity, and does. */
    public boolean drives(@Nullable ESMount mount) {
        return mount != null && mount.controls() && !isReplaced(mount);
    }

    /** Whether the tree of {@code mount}, one of these, is drawn. */
    public boolean draws(ESMount mount) {
        return !mount.hidesSelfRender() && !isReplaced(mount);
    }

    /** Whether {@code mount}, one of these, takes the place of the entity's own model. */
    public boolean hidesHostRender(ESMount mount) {
        return mount.hidesHostRender() && !isReplaced(mount);
    }

    /** Whether the mount under {@code id} is to have a tree: it is one of these, and not {@link #isReplaced}. */
    public boolean builds(String id) {
        ESMount mount = find(id);
        return mount != null && !isReplaced(mount);
    }

    /**
     * Whether {@code mount}, one of these, stands for the entity in vain: it gives way ({@link ESMountFlags#FALLBACK}),
     * and one that does not stands for it too. Its tree, if it had one, goes with the entity's next tick.
     */
    public boolean isReplaced(ESMount mount) {
        if (!mount.givesWay() || !mount.standsForHost()) {
            return false;
        }
        for (int i = 0; i < mounts.size(); i++) {
            ESMount other = mounts.get(i);
            if (other.standsForHost() && !other.givesWay()) {
                return true;
            }
        }
        return false;
    }

    /** Whether of a component {@code mount}, one of these, and another both have, the other's is the entity's. */
    public boolean yields(ESMount mount) {
        return mount.givesWay() && (!mount.standsForHost() || isReplaced(mount));
    }

    /**
     * Where the mount at {@code index} comes when a component of the entity is looked for ({@code ESEntityRuntime.find}),
     * lowest first: what drives the entity, the {@link ESMount#BODY}, what is drawn in place of its own model, what is
     * hung on it, each in mount order; after all of them those that yield.
     */
    public int rank(int index) {
        ESMount mount = mounts.get(index);
        int count = mounts.size();
        if (yields(mount)) {
            return index + count;
        }
        if (drives(mount)) {
            return index - 2 * count - 1;
        }
        if (ESMount.BODY.equals(mount.id())) {
            return -count - 1;
        }
        return hidesHostRender(mount) ? index - count : index;
    }

    /** By index, so no iterator: asked several times a tick for every body (who drives it). */
    @Nullable
    public ESMount find(String id) {
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            if (mount.id().equals(id)) {
                return mount;
            }
        }
        return null;
    }

    /** Where the entry with that id is in mount order, or -1. */
    public int indexOf(String id) {
        for (int i = 0; i < mounts.size(); i++) {
            if (mounts.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** Adds, or replaces the entry with the same id — re-adding is an update, never a duplicate. */
    public ESMounts with(ESMount mount) {
        List<ESMount> next = new ArrayList<>(mounts.size() + 1);
        for (ESMount existing : mounts) {
            if (!existing.id().equals(mount.id())) {
                next.add(existing);
            }
        }
        next.add(mount);
        return new ESMounts(next);
    }

    /**
     * The entry with {@code mount}'s id replaced in place, or {@code mount} added last. In place because the mounts'
     * trees are numbered for their state in this order.
     */
    public ESMounts updated(ESMount mount) {
        List<ESMount> next = new ArrayList<>(mounts.size() + 1);
        boolean replaced = false;
        for (ESMount existing : mounts) {
            if (existing.id().equals(mount.id())) {
                next.add(mount);
                replaced = true;
            } else {
                next.add(existing);
            }
        }
        if (!replaced) {
            next.add(mount);
        }
        return new ESMounts(next);
    }

    /** Returns {@code this} unchanged when nothing had that id, so callers can skip a pointless sync. */
    public ESMounts without(String id) {
        if (find(id) == null) {
            return this;
        }
        List<ESMount> next = new ArrayList<>(mounts.size());
        for (ESMount existing : mounts) {
            if (!existing.id().equals(id)) {
                next.add(existing);
            }
        }
        return next.isEmpty() ? EMPTY : new ESMounts(next);
    }

    public List<ESMount> view() {
        return Collections.unmodifiableList(mounts);
    }
}
