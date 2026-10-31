package com.lowdragmc.entitystudio.runtime.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.ArrayList;
import java.util.List;
import java.util.Collection;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;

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

    /**
     * One runtime per level. Identity-keyed: a reloaded level is a different level.
     *
     * <p>⚠️ <b>It holds the {@link Level} strongly</b>, so one missed {@link #unload} retains an
     * entire world — its chunks, its block entities, every entity in it — with nothing in a heap dump
     * naming this mod. {@link #activeLevelCount()} is how that would be noticed.
     *
     * <p>⚠️ <b>A weak key would not help</b>, which is worth writing down because it is the obvious
     * idea. The value reaches the key: {@code ESLevelRuntime → ESEntityRuntime → Entity →
     * Entity.level}. A {@code WeakHashMap} holds its values strongly, so a value that reaches its own
     * key keeps the entry alive for ever and the weak key buys nothing at all. Making it work would
     * mean forbidding anything in the value from reaching a {@code Level}, which is a much larger
     * constraint than getting the lifecycle right.
     */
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

    /**
     * The prefabs standing in this level by themselves, with no entity under them — {@code LocalPrefabs}.
     * Ticked with the level on either side, framed and drawn on a client, taken down with the level.
     */
    private final List<PrefabInstance> placed = new ArrayList<>(0);

    private ESLevelRuntime(Level level) {
        this.level = level;
    }

    // ---- prefabs placed by themselves ----

    public void addPlaced(PrefabInstance instance) {
        placed.add(instance);
    }

    /** Takes a tree off its level's list — a tree {@link #unload} destroys may take another down (a target actor its reticle). */
    public static void removePlaced(Level level, PrefabInstance instance) {
        ESLevelRuntime runtime = existing(level);
        if (runtime != null) {
            runtime.placed.remove(instance);
        }
    }

    /** What stands in {@code level} by itself now — the live list; see {@link #tracked} for why live. */
    public static List<PrefabInstance> placed(Level level) {
        ESLevelRuntime runtime = existing(level);
        return runtime == null ? List.of() : runtime.placed;
    }

    /**
     * Advances every placed tree by one tick. Once per level tick, on either side.
     *
     * <p>⚠️ Over a copy: a tree's script may spawn another placed prefab or take its own down.
     */
    public static void tickPlaced(Level level) {
        ESLevelRuntime runtime = existing(level);
        if (runtime == null || runtime.placed.isEmpty()) {
            return;
        }
        for (PrefabInstance instance : List.copyOf(runtime.placed)) {
            if (!instance.isDestroyed()) {
                instance.updateTick();
            }
        }
    }

    /** The level's runtime, made if it has none — for what puts something in it. To ask about it, {@link #existing}. */
    public static ESLevelRuntime of(Level level) {
        return LEVELS.computeIfAbsent(level, ESLevelRuntime::new);
    }

    /**
     * The level's runtime, or null — never makes one. ⚠️ Every lookup goes through here: {@link #unload} takes the level's
     * out of {@link #LEVELS} before it releases the trees, and a tree being released asks about its body (a state tree
     * stopping finds its nodes' components) — a lookup that made a runtime put one back for the level going away, and kept
     * the whole world alive.
     */
    @Nullable
    public static ESLevelRuntime existing(Level level) {
        return LEVELS.get(level);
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
        if (entity.isRemoved()) {
            // ⚠️ It has already been told, by EntityLeaveLevelEvent, inside setRemoved. Without this
            // a tick that lands after the removal — and one can, because an entity is removed from
            // inside its own tick and the tick list is walked over a snapshot — reads the mounts
            // attachment, which is still on the corpse, and builds the whole tree back for something
            // that no longer exists. It then sits in this table until a sweep notices. Found by
            // putting a log line in that sweep for one afternoon: a KILLED pig, back in the table.
            return null;
        }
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
        // ⚠️ Right after the tree is built, in the same tick — the same place and the same reason
        // the state inbox is drained: a remote call is handled before the entity tick and may name
        // a tree this tick has only just made.
        ESRpc.deliverPending(entity);
        return forEntity;
    }

    /**
     * <b>Builds this entity's trees now</b>, without ticking them — what a spawn calls to reach its tree at once,
     * to set what it was spawned with and put it into play ({@code StudioEntities.spawn}). The tick that follows
     * finds them built and only runs them.
     */
    @Nullable
    public static ESEntityRuntime buildNow(Entity entity) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (entity.isRemoved() || mounts == null || mounts.isEmpty()) {
            return null;
        }
        ESEntityRuntime forEntity = of(entity.level()).entities
                .computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
        forEntity.buildForSpawn(mounts);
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
        ESLevelRuntime runtime = existing(entity.level());
        return runtime != null && runtime.entities.containsKey(entity.getId());
    }

    /**
     * <b>This entity is finished — free its trees now, telling them first.</b>
     *
     * <p>Driven by {@code EntityLeaveLevelEvent}, which Minecraft fires <b>synchronously inside
     * {@code Entity.setRemoved}</b> and on <b>both</b> logical sides ({@code ClientLevel:1131},
     * {@code ServerLevel:1820}, both through {@code LevelCallback.onTrackingEnd}) — so for everything
     * that ends an entity outright, the trees are gone before anything can ask about them again. The
     * client half is the one that had no other honest answer: entities appear and vanish there because
     * the server said so, and nothing in that has a despawn hook of its own.
     *
     * <p>⚠️ It is <b>half</b> of the story. The other order — a chunk unloading, which untracks its
     * entities before it removes them — never reaches here, and {@link #prune} is what ends those.
     * That split is explained once, there.
     */
    public static void forget(Level level, int entityId) {
        ESLevelRuntime runtime = existing(level);
        if (runtime == null) {
            return;   // this level has never carried anything — every entity in the world hits this
        }
        ESEntityRuntime entityRuntime = runtime.entities.remove(entityId);
        if (entityRuntime != null) {
            entityRuntime.releaseAll();
        }
    }

    /** How many levels hold anything at all — see {@link #LEVELS} for why it is worth asking. */
    public static int activeLevelCount() {
        return LEVELS.size();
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

    // ---- the bodies standing on a base ----

    @Nullable
    private com.lowdragmc.entitystudio.runtime.movement.BasedRiders riders;

    /** This level's riders, made on first use — see {@code BasedRiders}. */
    public com.lowdragmc.entitystudio.runtime.movement.BasedRiders riders() {
        if (riders == null) {
            riders = new com.lowdragmc.entitystudio.runtime.movement.BasedRiders();
        }
        return riders;
    }

    @Nullable
    public com.lowdragmc.entitystudio.runtime.movement.BasedRiders ridersOrNull() {
        return riders;
    }

    // ---- the timeline watched bodies are drawn on, client side ----

    @Nullable
    private ProxyTimeline timeline;

    /** This level's interpolation timeline, made on first use — see {@link ProxyTimeline}. Client side. */
    public ProxyTimeline timeline() {
        if (timeline == null) {
            timeline = new ProxyTimeline();
        }
        return timeline;
    }

    /** {@code level}'s timeline, or null when it has never heard anything. Never makes one — see {@link #existing}. */
    @Nullable
    public static ProxyTimeline timelineOf(Level level) {
        ESLevelRuntime runtime = existing(level);
        return runtime == null ? null : runtime.timeline;
    }

    // ---- teardown ----

    /**
     * <b>Frees the trees of anything that has been removed.</b> Once per level tick.
     *
     * <p>⚠️ <b>Not a backstop for {@link #forget}, and finding that out is the whole of this
     * design.</b> Minecraft removes an entity in two different orders, and neither of these two can
     * see both:
     *
     * <ul>
     *   <li><b>Removal drives the untrack</b> — killed, discarded. {@code setRemoved} sets the reason
     *       and <i>then</i> calls the level callback, so {@code EntityLeaveLevelEvent} arrives with
     *       {@code isRemoved()} already true and {@link #forget} takes it on the spot.
     *   <li><b>The untrack drives the removal</b> — a chunk unloading. The section goes inaccessible
     *       first, so the event arrives while the entity is <b>still alive</b>, and only afterwards
     *       is it removed with {@code UNLOADED_TO_CHUNK}. There is no second event. This is what
     *       catches it, a tick later.
     * </ul>
     *
     * <p>The second is not an edge case — it is how every entity in an unloading chunk ends, which is
     * most of them. This was first written as an audit that logged whenever it found anything, on the
     * assumption that {@link #forget} covered everything; it logged three times on the first run of
     * every suite, which is how the second order was found.
     *
     * <p>⚠️ <b>The predicate is {@code isRemoved()}, and changing it to that fixed a real bug.</b> It
     * used to ask whether the <i>level</i> could still find the id — which is also false for an
     * entity that is alive and merely untracked, because it moved into a section whose chunk is not
     * loaded. That entity had its trees destroyed and rebuilt behind its back, losing every playhead
     * and every blueprint variable it held, silently. It asks the entity now, which is the question
     * it always meant.
     */
    public static void prune(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        if (runtime == null) {
            return;
        }
        ObjectIterator<Int2ObjectMap.Entry<ESEntityRuntime>> it =
                runtime.entities.int2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            ESEntityRuntime entityRuntime = it.next().getValue();
            // asked of the entity, not of the level: the level also stops answering for one that is
            // alive and merely untracked, and that one is coming back
            if (entityRuntime.entity().isRemoved()) {
                entityRuntime.releaseAll();
                it.remove();
            }
        }
    }

    /**
     * A level that unloaded takes everything with it — ids mean nothing once it is gone.
     *
     * <p><b>The only thing that removes an entry from {@link #LEVELS}</b>, which makes it the one
     * call standing between us and a retained world. Minecraft fires {@code LevelEvent.Unload} on
     * both sides and on every path that ends a level: {@code Minecraft.setLevel} for the level being
     * replaced when a player changes dimension ({@code Minecraft:2126}), {@code Minecraft.disconnect}
     * ({@code :2173}), and {@code MinecraftServer.stopServer} per level ({@code :630}).
     *
     * <p>⚠️ That last one is worth knowing: on the server the event fires <b>only at shutdown</b>.
     * Vanilla dimensions live as long as the server, so nothing leaks — but a mod that unloads a
     * dimension at runtime would leave an entry here, and {@link #activeLevelCount()} is how that
     * would be noticed.
     */
    public static void unload(Level level) {
        ESLevelRuntime runtime = LEVELS.remove(level);
        if (runtime == null) {
            return;
        }
        // no defensive copy: releaseAll drops that runtime's own mounts and never touches this map
        for (ESEntityRuntime entityRuntime : runtime.entities.values()) {
            entityRuntime.releaseAll();
        }
        runtime.entities.clear();
        for (PrefabInstance instance : List.copyOf(runtime.placed)) {
            instance.destroy();
        }
        runtime.placed.clear();
        runtime.pending = null;
        // and the remote calls still waiting for trees on this side: nothing on a level that is
        // going away will build one
        ESRpc.clearPending(level.isClientSide);
        // whatever made one again while the trees came down (a tree spawning or placing something as it goes)
        LEVELS.remove(level);
    }

    /** Live runtime count for one level — one per entity carrying anything. Used by the tests. */
    public static int activeCount(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        return runtime == null ? 0 : runtime.entities.size();
    }

    /**
     * Every tree-carrying entity in one level, for a pass that visits all of them.
     *
     * <p>The frame pass needs this and the tick pass does not: a tick arrives per entity from
     * {@code EntityTickEvent}, so it is handed its subject. A frame arrives once for the whole game
     * and has to go and find them.
     *
     * <p>⚠️ <b>The live collection, not a copy</b>, and the invariant that makes that safe is worth
     * naming rather than hoping for: <b>only the tick path ever adds to or removes from this map</b>
     * ({@link #tick}, {@link #forget}, {@link #prune}, {@link #unload}), every one of which is a
     * different event, and on the client every one of them is on the same thread as the frame pass —
     * so they cannot interleave with it. A component that reached one of those from inside
     * {@code updateFrame} would be modifying a map that is being iterated, and fastutil does not
     * promise to fail fast about it. A defensive copy of every carrying entity, once per frame, is
     * the kind of allocation this layer has spent two rounds removing.
     */
    public static Collection<ESEntityRuntime> tracked(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        return runtime == null ? List.of() : runtime.entities.values();
    }

    /**
     * <b>Drops every tree in this level, so the next tick builds them again</b> — the authoring
     * loop's reload, see {@link ESReloadPrefabsPayload}.
     *
     * <p>Nothing here rebuilds anything: {@code ESEntityRuntime.sync} runs every tick and rebuilds
     * any mount it has no tree for, so dropping is the whole of it. The mounts themselves are entity
     * data and are untouched, which is why a reload keeps the character on the player's back.
     *
     * <p>⚠️ Iterating the live collection is safe here for the reason {@link #tracked} gives:
     * {@code releaseAll} empties each runtime's own trees and never adds to or removes from this map.
     *
     * @return how many carrying entities were reloaded
     */
    public static int reloadPrefabs(Level level) {
        int reloaded = 0;
        // a copy: releasing ends overlaps, and an End handler that discards an entity takes it out of the
        // live map this would be walking
        for (ESEntityRuntime runtime : List.copyOf(tracked(level))) {
            runtime.releaseAll();
            reloaded++;
        }
        return reloaded;
    }
}
