package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The set of prefabs one entity carries — the value stored in its data attachment.
 *
 * <p>Immutable, and replaced wholesale on every change. That is the same reasoning
 * {@code PrefabAttachment} records for its own set: a handful of entries re-sent whole is cheaper
 * than making a general delta protocol correct, and it converges — a client that missed an
 * intermediate state still ends up with the right set.
 */
public record ESMounts(List<ESMount> mounts) {

    public static final ESMounts EMPTY = new ESMounts(List.of());

    public static final Codec<ESMounts> CODEC =
            ESMount.CODEC.listOf().xmap(ESMounts::new, ESMounts::mounts);

    public static final StreamCodec<ByteBuf, ESMounts> STREAM_CODEC =
            ESMount.STREAM_CODEC.apply(ByteBufCodecs.list()).map(ESMounts::new, ESMounts::mounts);

    public ESMounts {
        mounts = mounts == null ? List.of() : List.copyOf(mounts);
    }

    public boolean isEmpty() {
        return mounts.isEmpty();
    }

    @Nullable
    public ESMount find(String id) {
        for (ESMount mount : mounts) {
            if (mount.id().equals(id)) {
                return mount;
            }
        }
        return null;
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
