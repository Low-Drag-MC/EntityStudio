package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * <b>One side's baked templates</b> — each prefab read once, with every prefab nested in it placed,
 * and kept until any file it was built from changes (doc 42 §4.2).
 *
 * <p>"Any file it was built from" is the point. A template of A holds B's objects, so it is stale the
 * moment B is saved, although A's own file never moved — which is how an edit to a nested prefab
 * reaches every prefab that contains it. Each entry therefore remembers the stamp of every file its
 * bake read, B's included, and B's own dependencies with it.
 *
 * <p><b>A prefab that contains itself</b>, directly or further down, is caught here: a template asked
 * for while it is being built is a cycle, and the answer is null — which the baker turns into a
 * stand-in that keeps the record, and says so once (doc 42 §4.4). The editor refuses to make one;
 * this is for a file made some other way.
 *
 * <p>An instance per side, the arrangement {@code PrefabLoader.Cache} has always had: one shared
 * table would put trees reachable from both sides of a single-player game behind one map, and the
 * rule that keeps a template safe — callers copy it and never change it — is a comment, not a
 * structure.
 */
public final class PrefabTemplates implements PrefabBaker.Templates {

    /** Where saved prefabs come from, and how to tell that one has changed. */
    public interface Source {

        /** The saved file's tag, or null when there is no such prefab. */
        @Nullable
        CompoundTag read(ResourceLocation id);

        /** Anything that changes whenever the file does — a modification time. The same value for "absent" every time. */
        long stamp(ResourceLocation id);
    }

    private record Entry(@Nullable ESObject template, Map<ResourceLocation, Long> stamps) {
    }

    private final Source source;
    private final Map<ResourceLocation, Entry> baked = new HashMap<>();
    /** The templates being built right now, innermost last. Under the lock. */
    private final Deque<ResourceLocation> building = new ArrayDeque<>();
    /** One per template being built: the stamps of every file its bake has read so far. */
    private final Deque<Map<ResourceLocation, Long>> reading = new ArrayDeque<>();
    private final Set<ResourceLocation> saidCycle = new HashSet<>();
    /**
     * Templates whose build ran into a loop. Not kept: where a loop is cut depends on which of its
     * prefabs was asked for first, so a result built inside one is an accident of order, and keeping
     * it would hand that accident to whoever asks next.
     */
    private final Set<ResourceLocation> cutByALoop = new HashSet<>();

    public PrefabTemplates(Source source) {
        this.source = source;
    }

    /**
     * The baked template of {@code id}, or null when there is no such prefab or it contains itself.
     * Callers copy it; they never change it.
     */
    @Nullable
    @Override
    public synchronized ESObject template(ResourceLocation id) {
        if (building.contains(id)) {
            if (saidCycle.add(id)) {
                EntityStudio.LOGGER.error("[es] prefab {} contains itself (through {}); the occurrence "
                        + "that closes the loop is kept as saved and not placed", id, building);
            }
            // the template asking depends on this file too: the day it stops containing itself,
            // what asked has to be built again
            dependOn(Map.of(id, source.stamp(id)));
            cutByALoop.addAll(building);
            return null;
        }
        Entry known = baked.get(id);
        if (known == null || !fresh(known)) {
            known = build(id);
            if (!cutByALoop.remove(id)) {
                baked.put(id, known);
            }
        }
        dependOn(known.stamps());
        return known.template();
    }

    private Entry build(ResourceLocation id) {
        building.addLast(id);
        Map<ResourceLocation, Long> stamps = new HashMap<>();
        reading.addLast(stamps);
        try {
            stamps.put(id, source.stamp(id));
            CompoundTag tag = source.read(id);
            ESObject template = tag == null ? null : PrefabFile.fromTag(tag, this);
            return new Entry(template, Map.copyOf(stamps));
        } finally {
            reading.removeLast();
            building.removeLast();
        }
    }

    /** The template being built right now depends on these files as well. */
    private void dependOn(Map<ResourceLocation, Long> stamps) {
        Map<ResourceLocation, Long> into = reading.peekLast();
        if (into != null) {
            into.putAll(stamps);
        }
    }

    private boolean fresh(Entry entry) {
        for (Map.Entry<ResourceLocation, Long> stamp : entry.stamps().entrySet()) {
            if (source.stamp(stamp.getKey()) != stamp.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Drops everything. For a server shutting down, so one world does not feed the next. */
    public synchronized void clear() {
        baked.clear();
        saidCycle.clear();
    }

    /**
     * Drops {@code id}'s template and every template built from it — what a writer calls right
     * after saving {@code id}, rather than trusting the stamp to have moved.
     *
     * <p>⚠️ It may not have: a modification time is second-granular on some filesystems, so an Apply
     * that writes a prefab and re-places its occurrences at once would otherwise place them from the
     * template it just replaced.
     */
    public synchronized void invalidate(ResourceLocation id) {
        baked.entrySet().removeIf(entry -> entry.getKey().equals(id) || entry.getValue().stamps().containsKey(id));
    }
}
