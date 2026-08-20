package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The live object trees, one per {@link ESMount}, kept alongside the entities that declare them.
 *
 * <p><b>Driven by the tick, never by the draw.</b> The previous version of this
 * ({@code StudioPrefabInstances}) was reached only from {@code StudioEntityRenderer.render}, which
 * meant an entity that had never been on screen had no tree, no components and no animation state
 * at all — and one that walked out of view stopped advancing, so its playheads and state machines
 * silently froze until it came back. That is survivable for a decoration and fatal for anything
 * whose components carry state the world depends on, which is every direction this is going.
 *
 * <p>Off to the side rather than on the entity, because {@code Entity} is a class we do not own and
 * a field on it would exist for every entity in the world to serve the few that carry anything.
 *
 * <p><b>Keyed per level, not per side.</b> Entity ids are only unique within a level, and
 * {@code LevelTickEvent.Post} fires once per {@code ServerLevel} per tick — so a table shared by
 * every dimension gets swept by whichever one ticked last, and every handle belonging to the others
 * is destroyed and rebuilt on the next tick, round the loop, forever.
 *
 * <p>Each inner map is touched only by the thread that owns its level, so the maps themselves need
 * no synchronisation; the outer one is concurrent because the client thread and the integrated
 * server thread both reach it.
 */
public final class ESEntityInstances {

    /** One entity's trees, plus what they were built from, so a changed mount set is noticed. */
    public static final class Handle {
        private final Map<String, PrefabInstance> instances = new LinkedHashMap<>();
        /** mount id -> the prefab reference its tree was built from. */
        private final Map<String, String> builtFrom = new LinkedHashMap<>();
        /** Ids whose prefab did not resolve, and how many ticks until the next attempt. */
        private final Map<String, Integer> retries = new LinkedHashMap<>();
        /**
         * One animation host per tree, kept across frames.
         *
         * <p>It carries the observed-velocity window, which only means anything if it accumulates —
         * a host rebuilt every frame would report zero for ever.
         */
        private final Map<String, com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost> hosts =
                new LinkedHashMap<>();

        private Handle() {
        }

        @Nullable
        public PrefabInstance instance(String mountId) {
            return instances.get(mountId);
        }

        public boolean isEmpty() {
            return instances.isEmpty();
        }

        /** Every live tree, in mount order — what a renderer walks. */
        public List<PrefabInstance> all() {
            return new ArrayList<>(instances.values());
        }

        /**
         * Brings the trees in line with what the entity currently declares, then ticks them.
         *
         * <p>Both halves are here because they have to happen in this order and on the same
         * schedule: a mount that arrived this tick should be running by the end of it.
         */
        void sync(Entity entity, ESMounts mounts) {
            // gone: drop the tree and stop retrying
            instances.keySet().removeIf(id -> mounts.find(id) == null);
            hosts.keySet().removeIf(id -> mounts.find(id) == null);
            builtFrom.keySet().removeIf(id -> mounts.find(id) == null);
            retries.keySet().removeIf(id -> mounts.find(id) == null);

            for (ESMount mount : mounts.mounts()) {
                String had = builtFrom.get(mount.id());
                if (had != null && had.equals(mount.prefab())) {
                    continue;   // already built from exactly this reference
                }
                if (had != null) {
                    instances.remove(mount.id());   // repointed at a different prefab
                    retries.remove(mount.id());
                }
                if (mount.prefab().isEmpty()) {
                    builtFrom.put(mount.id(), mount.prefab());
                    continue;
                }
                // Both sides build the tree (doc 17 §3'): it is entity data, and a component's
                // replicated state cannot be addressed if the two sides disagree about what is in
                // it. What differs is the library behind PrefabContext.forEntity — the server's
                // answers structure and refuses geometry (ServerPrefabAssets) — and what each side
                // then does with a component, which is declared where that side lives.
                //
                // a prefab this side does not have is a permanent condition, not a transient
                // one — retry, but on a cooldown, or every miss re-reads the library every tick
                Integer wait = retries.get(mount.id());
                if (wait != null && wait > 0) {
                    retries.put(mount.id(), wait - 1);
                    continue;
                }
                // its own context, carrying the entity: a movement component has to know what it moves
                PrefabInstance built = PrefabInstance.create(mount.prefab(),
                        PrefabContext.forEntity(entity));
                if (built == null) {
                    retries.put(mount.id(), RETRY_TICKS);
                    continue;
                }
                retries.remove(mount.id());
                builtFrom.put(mount.id(), mount.prefab());
                instances.put(mount.id(), built);
            }

            for (PrefabInstance instance : instances.values()) {
                instance.updateTick();
            }
        }
    }

    private static final int RETRY_TICKS = 60;

    /** One table per level. Identity-keyed: a reloaded level is a different level. */
    private static final Map<net.minecraft.world.level.Level, Map<Integer, Handle>> HANDLES =
            new java.util.concurrent.ConcurrentHashMap<>();

    private ESEntityInstances() {
    }

    private static Map<Integer, Handle> table(Entity entity) {
        return HANDLES.computeIfAbsent(entity.level(), level -> new LinkedHashMap<>());
    }

    /**
     * Advances one entity's trees. Called from the entity tick, on whichever side is running it.
     *
     * <p>Entities that carry nothing cost one map lookup on the attachment and return — which is
     * every entity in the world, so it has to stay that cheap.
     */
    public static void tick(Entity entity) {
        // getExistingDataOrNull, not getData: the latter writes and syncs on a miss (see IESEntity)
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        Map<Integer, Handle> table = table(entity);
        if (mounts == null || mounts.isEmpty()) {
            table.remove(entity.getId());   // it used to carry something and no longer does
            return;
        }
        Handle handle = table.computeIfAbsent(entity.getId(), id -> new Handle());
        handle.sync(entity, mounts);
        if (entity.level().isClientSide) {
            // the velocity estimate samples position, and position changes on the tick. A mounted
            // vanilla mob is moved by its own AI and has no mover to ask, so this path is the only
            // answer it has — see EntityAnimHost
            for (var host : handle.hosts.values()) {
                host.updateOnTick();
            }
        }
    }

    @Nullable
    public static Handle handle(Entity entity) {
        return table(entity).get(entity.getId());
    }

    /**
     * Whether this entity has trees that still need tearing down.
     *
     * <p>The tick guard needs this as well as "does it declare anything": removing the last mount
     * leaves an entity with no content and a live tree, and only a tick can free it.
     */
    public static boolean isTracked(Entity entity) {
        Map<Integer, Handle> table = HANDLES.get(entity.level());
        return table != null && table.containsKey(entity.getId());
    }

    /**
     * The animation host for one of an entity's trees, created on first use.
     *
     * <p>Lives on the handle rather than being made by the renderer, so its velocity window
     * survives between frames — which is the only thing that makes the window a window.
     */
    public static com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost animHost(
            Entity entity, PrefabInstance instance) {
        Handle handle = handle(entity);
        if (handle == null) {
            return new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity);
        }
        for (var entry : handle.instances.entrySet()) {
            if (entry.getValue() == instance) {
                return handle.hosts.computeIfAbsent(entry.getKey(),
                        id -> new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity));
            }
        }
        return new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity);
    }

    @Nullable
    public static PrefabInstance instance(Entity entity, String mountId) {
        Handle handle = handle(entity);
        return handle == null ? null : handle.instance(mountId);
    }

    /** Nothing else frees these when an entity despawns, so a level tick sweeps them. */
    public static void prune(net.minecraft.world.level.Level level) {
        Map<Integer, Handle> table = HANDLES.get(level);
        if (table == null) {
            return;
        }
        Iterator<Map.Entry<Integer, Handle>> it = table.entrySet().iterator();
        while (it.hasNext()) {
            if (level.getEntity(it.next().getKey()) == null) {
                it.remove();
            }
        }
    }

    /** Everything a level held, dropped when it unloads. */
    public static void forget(net.minecraft.world.level.Level level) {
        HANDLES.remove(level);
    }

    /** Live handle count for one level — one per entity carrying anything. Used by the tests. */
    public static int activeCount(net.minecraft.world.level.Level level) {
        Map<Integer, Handle> table = HANDLES.get(level);
        return table == null ? 0 : table.size();
    }

    public static void clear() {
        HANDLES.clear();
    }
}
