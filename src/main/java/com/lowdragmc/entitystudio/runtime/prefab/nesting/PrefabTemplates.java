package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One side's baked templates (doc 42 §4.2). Each entry records the stamp of every file its bake read,
 * nested prefabs included, so saving B invalidates every template holding B.
 *
 * <p>A template requested while it is being built is a cycle: the answer is null and the baker keeps a
 * stand-in (doc 42 §4.4). One instance per side; templates are shared and must never be mutated.
 */
public final class PrefabTemplates implements PrefabBaker.Templates {

    public interface Source {

        /** The saved file's tag, or null when there is no such prefab. */
        @Nullable
        CompoundTag read(ResourceLocation id);

        /** Changes whenever the file does (e.g. modification time); constant while absent. */
        long stamp(ResourceLocation id);
    }

    private record Entry(@Nullable ESObject template, Map<ResourceLocation, Long> stamps) {}

    private final Source source;
    private final Map<ResourceLocation, Entry> baked = new HashMap<>();
    /** Templates being built, innermost last. */
    private final Deque<ResourceLocation> building = new ArrayDeque<>();
    /** Per template being built, the stamps its bake has read so far. */
    private final Deque<Map<ResourceLocation, Long>> reading = new ArrayDeque<>();

    private final Set<ResourceLocation> saidCycle = new HashSet<>();
    /** Builds that hit a cycle; not cached, since where the loop is cut depends on request order. */
    private final Set<ResourceLocation> cutByALoop = new HashSet<>();

    public PrefabTemplates(Source source) {
        this.source = source;
    }

    /** The baked template, or null when missing or self-containing. Never mutate the result. */
    @Nullable
    @Override
    public synchronized ESObject template(ResourceLocation id) {
        if (building.contains(id)) {
            if (saidCycle.add(id)) {
                EntityStudio.LOGGER.error(
                        "[es] prefab {} contains itself (through {}); the occurrence "
                                + "that closes the loop is kept as saved and not placed",
                        id,
                        building);
            }
            // the asker depends on this file too, so it rebuilds once the cycle is fixed
            dependOn(Map.of(id, source.stamp(id)));
            // only the loop's members depend on where it was entered; what holds the loop is cached
            boolean inLoop = false;
            for (ResourceLocation member : building) {
                inLoop |= member.equals(id);
                if (inLoop) {
                    cutByALoop.add(member);
                }
            }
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

    public synchronized void clear() {
        baked.clear();
        saidCycle.clear();
        cutByALoop.clear();
    }

    /**
     * Drops {@code id}'s template and every template built from it. Writers call this after saving:
     * modification times can be second-granular, so the stamp may not have moved yet.
     */
    public synchronized void invalidate(ResourceLocation id) {
        baked.entrySet()
                .removeIf(entry ->
                        entry.getKey().equals(id) || entry.getValue().stamps().containsKey(id));
    }
}
