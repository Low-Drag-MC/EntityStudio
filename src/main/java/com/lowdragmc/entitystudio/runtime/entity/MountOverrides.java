package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.Modification;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What one mount changes of its prefab, value by value: a prefab put in a scene and given settings of its own (doc 65
 * §10.18). In the form a nested prefab's changes take ({@link Modification}, doc 42), addressed by the prefab's own
 * ids — a mount's tree keeps them — and its tree is placed from them the way a nested prefab is.
 */
public final class MountOverrides {

    public static final MountOverrides NONE = new MountOverrides(List.of(), 0);

    /** What a mount's tree is placed under: nothing, so its objects keep the prefab's ids. */
    private static final UUID SAME_IDS = new UUID(0L, 0L);

    private static final String REVISION_KEY = "revision";

    public static final Codec<MountOverrides> CODEC =
            CompoundTag.CODEC.xmap(MountOverrides::read, MountOverrides::write);

    /** With the {@link #revision()}, which a save has no use for and the wire has. */
    public static final StreamCodec<ByteBuf, MountOverrides> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(MountOverrides::read, overrides -> {
                CompoundTag tag = overrides.write();
                if (overrides.revision != 0) {
                    tag.putInt(REVISION_KEY, overrides.revision);
                }
                return tag;
            });

    private final List<Modification> modified;

    /** See {@link #revision()}. */
    private final int revision;

    private MountOverrides(List<Modification> modified, int revision) {
        this.modified = List.copyOf(modified);
        this.revision = revision;
    }

    public static MountOverrides read(CompoundTag tag) {
        List<Modification> modified = PrefabInstanceRecord.readModified(tag);
        int revision = tag.getInt(REVISION_KEY);
        return modified.isEmpty() && revision == 0 ? NONE : new MountOverrides(modified, revision);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        PrefabInstanceRecord.writeModified(modified, tag);
        return tag;
    }

    /**
     * How many times this mount's changes were set from an Inspector since it was loaded — not what they are (not
     * saved, not compared). A client's tree takes a change the moment its Inspector makes it, then the server says each
     * one back, a tick or two behind a drag: one older than the tree's is not a change to build it again for.
     */
    public int revision() {
        return revision;
    }

    /** The same changes, as the one set after {@code previous}. */
    public MountOverrides after(MountOverrides previous) {
        return new MountOverrides(modified, previous.revision + 1);
    }

    public boolean isEmpty() {
        return modified.isEmpty();
    }

    public List<Modification> modified() {
        return modified;
    }

    /** The record {@code prefab} placed with these is read from, as a nested occurrence is. */
    public PrefabInstanceRecord record(ResourceLocation prefab) {
        return new PrefabInstanceRecord(prefab, SAME_IDS, modified, List.of(), List.of(), List.of(), List.of());
    }

    /**
     * With what {@code touched} covers of a target — that component's data, the object's own properties when
     * {@code component} is null — as {@code live} has it, told apart from {@code source}, its prefab's. What it changed
     * anywhere else is kept as it was, though {@code live} may differ there since: a running tree's own doing, or a
     * change that found nothing to change in this version of the prefab — neither is this mount's to say.
     */
    public MountOverrides taking(
            UUID target, @Nullable UUID component, CompoundTag source, CompoundTag live, List<List<String>> touched) {
        // a list's size is the list's, as changesUnder takes it
        List<List<String>> under = new ArrayList<>(touched.size());
        for (List<String> path : touched) {
            under.add(
                    NbtPatch.isListSize(source, path) || NbtPatch.isListSize(live, path)
                            ? path.subList(0, path.size() - 1)
                            : path);
        }
        List<NbtPatch.Change> taken = PrefabUtility.changesUnder(source, live, under);
        List<Modification> next = new ArrayList<>(modified.size() + taken.size());
        for (Modification modification : modified) {
            if (!isOf(modification, target, component)
                    || !isUnderAny(modification.change().path(), under)) {
                next.add(modification);
            }
        }
        for (NbtPatch.Change change : taken) {
            next.add(new Modification(target, component, change));
        }
        return of(next);
    }

    /** Without what changes {@code path} of that target — at, under or above it, what {@link #isOverridden} finds. */
    public MountOverrides without(UUID target, @Nullable UUID component, List<String> path) {
        List<Modification> next = new ArrayList<>(modified.size());
        for (Modification modification : modified) {
            if (!isOf(modification, target, component)
                    || !meets(modification.change().path(), path)) {
                next.add(modification);
            }
        }
        return next.size() == modified.size() ? this : of(next);
    }

    /** Whether anything at, under or above {@code path} of that target is changed; an empty path matches any. */
    public boolean isOverridden(UUID target, @Nullable UUID component, List<String> path) {
        for (Modification modification : modified) {
            if (isOf(modification, target, component)
                    && meets(modification.change().path(), path)) {
                return true;
            }
        }
        return false;
    }

    private MountOverrides of(List<Modification> next) {
        return next.isEmpty() && revision == 0 ? NONE : new MountOverrides(next, revision);
    }

    private static boolean isOf(Modification modification, UUID target, @Nullable UUID component) {
        return modification.target().equals(target) && Objects.equals(modification.component(), component);
    }

    /** One path at, under or above the other. */
    private static boolean meets(List<String> at, List<String> path) {
        return at.size() >= path.size()
                ? at.subList(0, path.size()).equals(path)
                : path.subList(0, at.size()).equals(at);
    }

    private static boolean isUnderAny(List<String> path, List<List<String>> prefixes) {
        for (List<String> prefix : prefixes) {
            if (path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MountOverrides overrides && modified.equals(overrides.modified);
    }

    @Override
    public int hashCode() {
        return modified.hashCode();
    }

    @Override
    public String toString() {
        return modified.size() + " override(s)";
    }
}
