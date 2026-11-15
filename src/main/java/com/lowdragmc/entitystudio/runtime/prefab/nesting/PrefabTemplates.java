package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One side's baked templates (doc 42 §4.2). Each entry records the stamp of every file its bake read,
 * nested prefabs included, so saving B invalidates every template holding B.
 *
 * <p>A template requested while it is being built is a cycle: the answer is null and the baker keeps a
 * stand-in (doc 42 §4.4). One instance per side; templates are shared and must never be mutated.
 *
 * <p>Baked holding no lock, so a bake ahead of time on a preload thread holds up no spawn; two threads baking one
 * template at once are both handed the one kept first.
 */
public final class PrefabTemplates implements PrefabBaker.Templates {

    public interface Source {

        /** The saved file's tag, or null when there is no such prefab. */
        @Nullable
        CompoundTag read(ResourceLocation id);

        /** Changes whenever the file does (e.g. modification time); constant while absent. */
        long stamp(ResourceLocation id);
    }

    /** {@code template} held, or {@code released} for it once {@link #release} let go of it. */
    private record Entry(
            @Nullable ESObject template,
            @Nullable WeakReference<ESObject> released,
            Map<ResourceLocation, Long> stamps) {

        Entry(@Nullable ESObject template, Map<ResourceLocation, Long> stamps) {
            this(template, null, stamps);
        }

        @Nullable
        ESObject held() {
            return released == null ? template : released.get();
        }
    }

    /** One thread's bake under way. */
    private static final class Bake {
        /** Templates being built, innermost last. */
        private final Deque<ResourceLocation> building = new ArrayDeque<>();
        /** Per template being built, the stamps its bake has read so far. */
        private final Deque<Map<ResourceLocation, Long>> reading = new ArrayDeque<>();
        /** Builds that hit a cycle; not cached, since where the loop is cut depends on request order. */
        private final Set<ResourceLocation> cutByALoop = new HashSet<>();
    }

    private final Source source;
    /** Guarded by itself. */
    private final Map<ResourceLocation, Entry> baked = new HashMap<>();
    /**
     * Bumped by every {@link #clear} and {@link #invalidate}, under {@link #baked}'s lock: a bake begun before one may
     * have read the file as it was, and is not kept.
     */
    private long drops;

    private final ThreadLocal<Bake> bakes = new ThreadLocal<>();
    private final Set<ResourceLocation> saidCycle = ConcurrentHashMap.newKeySet();

    public PrefabTemplates(Source source) {
        this.source = source;
    }

    /** The baked template, or null when missing or self-containing. Never mutate the result. */
    @Nullable
    @Override
    public ESObject template(ResourceLocation id) {
        Bake bake = bakes.get();
        if (bake != null) {
            return template(id, bake);
        }
        bake = new Bake();
        bakes.set(bake);
        try {
            return template(id, bake);
        } finally {
            bakes.remove();
        }
    }

    @Nullable
    private ESObject template(ResourceLocation id, Bake bake) {
        if (bake.building.contains(id)) {
            if (saidCycle.add(id)) {
                EntityStudio.LOGGER.error(
                        "[es] prefab {} contains itself (through {}); the occurrence "
                                + "that closes the loop is kept as saved and not placed",
                        id,
                        bake.building);
            }
            // the asker depends on this file too, so it rebuilds once the cycle is fixed
            dependOn(bake, Map.of(id, source.stamp(id)));
            // only the loop's members depend on where it was entered; what holds the loop is cached
            boolean inLoop = false;
            for (ResourceLocation member : bake.building) {
                inLoop |= member.equals(id);
                if (inLoop) {
                    bake.cutByALoop.add(member);
                }
            }
            return null;
        }
        Entry known;
        long dropsBefore;
        synchronized (baked) {
            known = baked.get(id);
            dropsBefore = drops;
        }
        ESObject template = known == null ? null : known.held();
        if (known == null || (known.released() != null && template == null) || !fresh(known)) {
            Entry built = build(id, bake);
            boolean cut = bake.cutByALoop.remove(id);
            synchronized (baked) {
                Entry now = baked.get(id);
                ESObject theirs = now == null ? null : now.held();
                if (now != null && now != known && (theirs != null || now.released() == null)) {
                    known = now;
                    template = theirs;
                } else {
                    known = built;
                    template = built.template();
                    if (!cut && drops == dropsBefore) {
                        baked.put(id, built);
                    }
                }
            }
        }
        dependOn(bake, known.stamps());
        return template;
    }

    /**
     * Stops holding {@code id}'s template: still handed out while anything else holds it, baked again once nothing
     * does. A spawn copies its template and keeps none of it, so what nothing is spawning goes.
     */
    public void release(ResourceLocation id) {
        synchronized (baked) {
            Entry entry = baked.get(id);
            if (entry == null || entry.released() != null) {
                return;
            }
            if (entry.template() == null) {
                baked.remove(id);
            } else {
                baked.put(id, new Entry(null, new WeakReference<>(entry.template()), entry.stamps()));
            }
        }
    }

    /** Holds what {@link #release} let go of again, if it is still around. */
    public void keep(ResourceLocation id) {
        synchronized (baked) {
            Entry entry = baked.get(id);
            if (entry == null || entry.released() == null) {
                return;
            }
            ESObject held = entry.released().get();
            if (held == null) {
                baked.remove(id);
            } else {
                baked.put(id, new Entry(held, entry.stamps()));
            }
        }
    }

    private Entry build(ResourceLocation id, Bake bake) {
        bake.building.addLast(id);
        Map<ResourceLocation, Long> stamps = new HashMap<>();
        bake.reading.addLast(stamps);
        try {
            stamps.put(id, source.stamp(id));
            CompoundTag tag = source.read(id);
            ESObject template = tag == null ? null : PrefabFile.fromTag(tag, this);
            return new Entry(template, Map.copyOf(stamps));
        } finally {
            bake.reading.removeLast();
            bake.building.removeLast();
        }
    }

    private static void dependOn(Bake bake, Map<ResourceLocation, Long> stamps) {
        Map<ResourceLocation, Long> into = bake.reading.peekLast();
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

    public void clear() {
        synchronized (baked) {
            drops++;
            baked.clear();
        }
        saidCycle.clear();
    }

    /**
     * Drops {@code id}'s template and every template built from it. Writers call this after saving:
     * modification times can be second-granular, so the stamp may not have moved yet.
     */
    public void invalidate(ResourceLocation id) {
        synchronized (baked) {
            drops++;
            baked.entrySet()
                    .removeIf(entry -> entry.getKey().equals(id)
                            || entry.getValue().stamps().containsKey(id));
        }
    }
}
