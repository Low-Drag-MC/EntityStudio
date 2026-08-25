package com.lowdragmc.entitystudio.runtime.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;

/**
 * <b>Everything EntityStudio is running in one level.</b> Unreal's {@code UWorldSubsystem} slot,
 * Unity's {@code Scene} + {@code SceneManager}.
 *
 * <pre>
 * ESLevelRuntime    per level      — this class
 * ESEntityRuntime   per entity     — the N trees mounted on it, and the channel between them
 * PrefabInstance    per mount      — one tree plus its environment
 * ESObject          per node
 * ESComponent       per behaviour
 * </pre>
 *
 * <p>It exists because there were <b>two</b> parallel per-level static tables — the entity runtimes
 * and the outbound state queue — that had to be created, swept and forgotten in lockstep by
 * agreement rather than by structure. Two tables keyed the same way, with two {@code forget} methods
 * called from one event handler, is a thing that stays correct exactly as long as everybody
 * remembers both.
 *
 * <p>It is also where <b>teardown</b> finally has an owner. Freeing an entity's trees used to be
 * {@code table.remove(id)} and nothing else, so a component was never told its tree had gone: no
 * {@code onDetach}, no chance to release anything it had bound. A map entry disappearing is not a
 * lifecycle.
 *
 * <p><b>Keyed per level, not per side.</b> Entity ids are only unique within a level, and
 * {@code LevelTickEvent.Post} fires once per {@code ServerLevel} per tick — so a table shared by
 * every dimension gets swept by whichever one ticked last, and every runtime belonging to the others
 * is destroyed and rebuilt on the next tick, round the loop, forever.
 *
 * <p>Each level's entity map is touched only by the thread that owns that level, so it needs no
 * synchronisation; the outer one is concurrent because the client thread and the integrated server
 * thread both reach it.
 */
public final class ESLevelRuntime {

    /** One runtime per level. Identity-keyed: a reloaded level is a different level. */
    private static final Map<Level, ESLevelRuntime> LEVELS = new ConcurrentHashMap<>();

    private final Level level;
    /**
     * entity id -> its trees.
     *
     * <p><b>Keyed by {@code int}, not by {@code Integer}</b>, and that is not a micro-preference.
     * {@link #isTracked} is consulted for <b>every entity in the world, every tick</b> — it is the
     * guard that exists to make an entity carrying nothing cost nothing — and a {@code Map<Integer,…>}
     * boxes the id on every one of those calls, for every id above 127. Five thousand entities at
     * twenty ticks a second is a hundred thousand short-lived {@code Integer}s a second to answer
     * "no".
     *
     * <p>Unordered where this used to be a {@code LinkedHashMap}: nothing iterates it in an order
     * that means anything (a sweep, an unload, a count), unlike the per-entity mount maps where the
     * order <i>is</i> the slot order.
     */
    private final Int2ObjectMap<ESEntityRuntime> entities = new Int2ObjectOpenHashMap<>();

    /**
     * This tick's outbound state for this level.
     *
     * <p>{@code ESStateSync} owns what it <i>means</i>; the storage is the level's, for the same
     * reason {@code ESEntityRuntime} holds the inbox rather than a second table keyed by entity: a
     * per-level record belongs to the per-level object, and a second table keyed the same way is a
     * second thing to create, sweep and forget.
     */
    @Nullable
    private ESStateSync.Pending pending;

    private ESLevelRuntime(Level level) {
        this.level = level;
    }

    public static ESLevelRuntime of(Level level) {
        return LEVELS.computeIfAbsent(level, ESLevelRuntime::new);
    }

    public Level level() {
        return level;
    }

    // ---- entities ----

    /** This entity's runtime, or null when it carries nothing. */
    @Nullable
    ESEntityRuntime find(int entityId) {
        return entities.get(entityId);
    }

    /**
     * Advances one entity's trees. Called from the entity tick, on whichever side is running it.
     *
     * <p>Entities that carry nothing cost one map lookup on the attachment and return — which is
     * every entity in the world, so it has to stay that cheap.
     */
    @Nullable
    public static ESEntityRuntime tick(Entity entity) {
        ESLevelRuntime runtime = of(entity.level());
        // getExistingDataOrNull, not getData: the latter writes and syncs on a miss (see IESEntity)
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null || mounts.isEmpty()) {
            ESEntityRuntime existing = runtime.entities.get(entity.getId());
            if (existing == null) {
                return null;
            }
            if (existing.hasPendingMessages()) {
                // state arrived before the mount list did. Dropping the runtime here would throw the
                // message away silently and leave this copy stale about everything in it
                return existing;
            }
            // it used to carry something and no longer does — and it is told so
            existing.releaseAll();
            runtime.entities.remove(entity.getId());
            return null;
        }
        ESEntityRuntime forEntity = runtime.entities
                .computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
        boolean clientSide = entity.level().isClientSide;
        StudioProfiler.beginEntityTick(clientSide);
        int componentTicks = forEntity.sync(mounts);
        StudioProfiler.endEntityTick(clientSide, componentTicks);
        return forEntity;
    }

    /**
     * The runtime, made if there is not one — for state that arrived before the tick that would have
     * created it. Nothing else should use this: a runtime exists because an entity carries a mount.
     */
    public static ESEntityRuntime forIncomingState(Entity entity) {
        // ⚠️ int overload. Java picks it because an int argument needs no boxing, so this resolves to
        // Int2ObjectMap.computeIfAbsent(int, IntFunction) rather than Map's — declaring the lambda
        // parameter as Integer, or the map as Map<Integer,…>, would silently put the box back
        return of(entity.level()).entities
                .computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
    }

    /**
     * Whether this entity has trees that still need tearing down.
     *
     * <p>The tick guard needs this as well as "does it declare anything": removing the last mount
     * leaves an entity with no content and a live tree, and only a tick can free it.
     */
    public static boolean isTracked(Entity entity) {
        ESLevelRuntime runtime = LEVELS.get(entity.level());
        return runtime != null && runtime.entities.containsKey(entity.getId());
    }

    // ---- outbound state, server side ----

    ESStateSync.Pending pending() {
        if (pending == null) {
            pending = new ESStateSync.Pending();
        }
        return pending;
    }

    @Nullable
    ESStateSync.Pending pendingOrNull() {
        return pending;
    }

    // ---- teardown ----

    /**
     * Frees the trees of entities that are no longer in the level, <b>telling them first</b>.
     *
     * <p>Nothing else frees these when an entity despawns, so a level tick sweeps them. The release
     * is the point: this used to be a bare {@code remove}, and a component whose entity despawned
     * was simply never spoken to again.
     */
    public static void prune(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        if (runtime == null) {
            return;
        }
        ObjectIterator<Int2ObjectMap.Entry<ESEntityRuntime>> it =
                runtime.entities.int2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            Int2ObjectMap.Entry<ESEntityRuntime> entry = it.next();
            if (level.getEntity(entry.getIntKey()) == null) {
                entry.getValue().releaseAll();
                it.remove();
            }
        }
    }

    /** A level that unloaded takes everything with it — ids mean nothing once it is gone. */
    public static void unload(Level level) {
        ESLevelRuntime runtime = LEVELS.remove(level);
        if (runtime == null) {
            return;
        }
        for (ESEntityRuntime entityRuntime : new ArrayList<>(runtime.entities.values())) {
            entityRuntime.releaseAll();
        }
        runtime.entities.clear();
        runtime.pending = null;
    }

    /** Live runtime count for one level — one per entity carrying anything. Used by the tests. */
    public static int activeCount(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        return runtime == null ? 0 : runtime.entities.size();
    }

    public static void clear() {
        for (ESLevelRuntime runtime : new ArrayList<>(LEVELS.values())) {
            for (ESEntityRuntime entityRuntime : new ArrayList<>(runtime.entities.values())) {
                entityRuntime.releaseAll();
            }
        }
        LEVELS.clear();
    }
}
