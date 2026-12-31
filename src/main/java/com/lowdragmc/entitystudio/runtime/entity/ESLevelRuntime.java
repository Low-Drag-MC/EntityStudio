package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.collision.MoveIgnores;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import com.lowdragmc.entitystudio.runtime.movement.BasedRiders;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Everything EntityStudio is running in one level — Unreal's {@code UWorldSubsystem} slot, Unity's {@code Scene} +
 * {@code SceneManager}.
 *
 * <pre>
 * ESLevelRuntime    per level      — this class
 * ESEntityRuntime   per entity     — the N trees mounted on it, and the channel between them
 * PrefabInstance    per mount      — one tree plus its environment
 * ESObject          per node
 * ESComponent       per behaviour
 * </pre>
 *
 * <p>One object, so the per-level records (entity runtimes, outbound state, placed prefabs) are created, swept and
 * forgotten together by structure rather than by agreement between parallel tables. It also owns teardown: trees are
 * released, so components are told, rather than dropped from a map.
 *
 * <p>Keyed per level, not per side: entity ids are unique only within a level, and {@code LevelTickEvent.Post} fires
 * per {@code ServerLevel}, so a table shared by every dimension would be swept by whichever ticked last and rebuild the
 * others' runtimes every tick.
 *
 * <p>Each level's entity map is touched only by the thread that owns the level, so needs no synchronisation; the
 * outer map is concurrent because the client thread and the integrated server thread both reach it.
 */
public final class ESLevelRuntime {

    /**
     * One runtime per level. Identity-keyed: a reloaded level is a different level.
     *
     * <p>Holds the {@link Level} strongly, so one missed {@link #unload} retains a whole world with nothing in a heap
     * dump naming this mod; {@link #activeLevelCount()} is how that would be noticed.
     *
     * <p>A weak key would not help: the value reaches the key ({@code ESLevelRuntime → ESEntityRuntime → Entity →
     * Entity.level}), and a {@code WeakHashMap} holds values strongly, so the entry lives for ever. Forbidding the value
     * from reaching a {@code Level} is a far larger constraint than getting the lifecycle right.
     */
    private static final Map<Level, ESLevelRuntime> LEVELS = new ConcurrentHashMap<>();

    private final Level level;
    /**
     * entity id -> its trees. Keyed by {@code int}, not {@code Integer}: {@link #isTracked} is asked for every entity
     * in the world every tick, and a {@code Map<Integer,…>} would box every id above 127 on each call, a hundred
     * thousand {@code Integer}s a second at five thousand entities, to answer "no". Unordered: nothing iterates it in an
     * order that means anything, unlike the per-entity mount maps whose order is the slot order.
     */
    private final Int2ObjectMap<ESEntityRuntime> entities = new Int2ObjectOpenHashMap<>();

    /**
     * This tick's outbound state for this level. {@code ESStateSync} owns what it means; the storage is the level's, as
     * a per-level record belongs to the per-level object rather than to a second table.
     */
    @Nullable
    private ESStateSync.Pending pending;

    /**
     * The prefabs standing in this level by themselves, with no entity under them — {@code LocalPrefabs}.
     * Ticked with the level on either side, framed and drawn on a client, taken down with the level.
     */
    private final List<PrefabInstance> placed = new ArrayList<>(0);

    @Nullable
    private WindSources winds;

    @Nullable
    private MoveIgnores moveIgnores;

    /**
     * Entities somebody listens to for their end ({@link EntityLifecycle#watch}), whether or not they carry a tree:
     * looked at in {@link #prune}, which is the only place a chunk's unloading shows. Made on the first.
     */
    @Nullable
    private ReferenceOpenHashSet<Entity> watched;

    /**
     * Entities somebody listens to for their mounts changing ({@link EntityLifecycle#ON_MOUNT_CHANGED}), each with the
     * mounts its listeners were last told of. Null until the first: every entity's tick asks, so nobody listening has
     * to cost one field read.
     */
    @Nullable
    private Reference2ObjectOpenHashMap<Entity, ESMounts> mountsTold;

    /** Entities somebody listens to for their riding ({@link EntityRiding}). Null until the first. */
    @Nullable
    EntityRiding.Watch riding;

    /**
     * Server side: the bodies that came into the level carrying mounts, or were first given one there, since
     * {@link #standBy} last looked. Weakly held: one whose coming in was cancelled is never heard of again.
     */
    private final List<WeakReference<Entity>> arrived = new ArrayList<>(0);

    private ESLevelRuntime(Level level) {
        this.level = level;
    }

    /**
     * {@link EntityLifecycle#watch}. Made here if need be: one told of an end as its level unloads may start listening
     * to another's, which {@link #unload} tells too.
     */
    static void watch(Entity entity) {
        ESLevelRuntime runtime = of(entity.level());
        if (runtime.watched == null) {
            runtime.watched = new ReferenceOpenHashSet<>();
        }
        runtime.watched.add(entity);
    }

    /**
     * {@link EntityLifecycle#watchMounts}: from what it carries now. One watched already with a change its tick has
     * yet to tell has it told now, to those listening already, so a listener about to join takes what it carries as
     * it joins for where it starts from, as the first did.
     */
    static void watchMounts(Entity entity) {
        ESLevelRuntime runtime = of(entity.level());
        if (runtime.mountsTold == null) {
            runtime.mountsTold = new Reference2ObjectOpenHashMap<>();
        } else {
            runtime.tellMountChanges(entity, ESMounts.of(entity));
        }
        runtime.mountsTold.computeIfAbsent(entity, (Entity watched) -> ESMounts.of(watched));
    }

    /**
     * Tells {@code entity}'s listeners how its mounts changed since they were last told, if it is watched and they
     * did. Forgets it once nobody listens.
     *
     * @return whether anything was told — a listener may have changed the mounts again, or ended the entity
     */
    private boolean tellMountChanges(Entity entity, ESMounts now) {
        Reference2ObjectOpenHashMap<Entity, ESMounts> told = mountsTold;
        ESMounts was = told.get(entity);
        if (was == null) {
            return false;
        }
        if (now == was || now.equals(was)) {
            return false;
        }
        told.put(entity, now);
        BodyEvents events = Body.events(entity);
        if (events == null || events.mountChanged.isEmpty()) {
            told.remove(entity);
            return false;
        }
        EntityLifecycle.mountsChanged(entity, was, now);
        return true;
    }

    // ---- whose bodies an entity's moves pass through ----

    /** The level's move ignores, made if there are none yet: for an entity starting to ignore one. */
    public MoveIgnores moveIgnores() {
        MoveIgnores made = moveIgnores;
        if (made == null) {
            moveIgnores = made = new MoveIgnores(level);
        }
        return made;
    }

    /** The level's move ignores, or null before the first: for asking. */
    @Nullable
    public MoveIgnores existingMoveIgnores() {
        return moveIgnores;
    }

    // ---- the wind ----

    /** The level's wind sources, made if there are none yet: for a source switching on. */
    public WindSources winds() {
        WindSources made = winds;
        if (made == null) {
            winds = made = new WindSources(level);
        }
        return made;
    }

    /** The level's wind sources, or null before the first: for asking. */
    @Nullable
    public WindSources existingWinds() {
        return winds;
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
     * Advances every placed tree by one tick. Once per level tick, on either side. Over a copy: a tree's script may
     * place another prefab or take its own down.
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
     * The level's runtime, or null — never makes one. Every lookup must come here, not to {@link #of}: {@link #unload}
     * takes the level out of {@link #LEVELS} before releasing the trees, and a tree being released asks about its body
     * (a state tree stopping finds its nodes' components). A lookup that made a runtime put one back for the level going
     * away and kept the whole world alive.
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
     * Advances one entity's trees. Called from the entity tick, on whichever side is running it. An entity carrying
     * nothing costs one attachment lookup, and that is most entities, so it has to stay that cheap.
     */
    @Nullable
    public static ESEntityRuntime tick(Entity entity) {
        if (entity.isRemoved()) {
            // already released by EntityLeaveLevelEvent inside setRemoved. A tick can still land after the removal
            // (an entity is removed inside its own tick, and the tick list is walked over a snapshot), and would read
            // the mounts still on the corpse and build the whole tree back until a sweep noticed
            return null;
        }
        ESLevelRuntime runtime = of(entity.level());
        ESMounts mounts = runtime.declared(entity);
        if (mounts == null) {
            return null;
        }
        if (mounts.isEmpty()) {
            return runtime.releaseUnmounted(entity);
        }
        ESEntityRuntime forEntity =
                runtime.entities.computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
        boolean clientSide = entity.level().isClientSide;
        StudioProfiler.beginEntityTick(clientSide);
        int componentTicks = forEntity.sync(mounts);
        StudioProfiler.endEntityTick(clientSide, componentTicks);
        // right after the build, as the state inbox is drained: a remote call is handled before the entity tick and may
        // name a tree this tick has only just made
        ESRpc.deliverPending(entity);
        return forEntity;
    }

    /**
     * The mounts {@code entity} carries, its listeners told of a change first: before anything is built or released for
     * it (doc 90 §7). A listener changing them again has that told too, up to a few rounds of listeners answering each
     * other.
     *
     * @return null when a listener ended it or sent it away; it was released as it went
     */
    @Nullable
    private ESMounts declared(Entity entity) {
        ESMounts mounts = ESMounts.of(entity);
        for (int round = 0; mountsTold != null && round < 4 && tellMountChanges(entity, mounts); round++) {
            if (entity.isRemoved() || entity.level() != level) {
                return null;
            }
            mounts = ESMounts.of(entity);
        }
        return mounts;
    }

    /** @return its runtime when it has to stay all the same, else null */
    @Nullable
    private ESEntityRuntime releaseUnmounted(Entity entity) {
        ESEntityRuntime existing = entities.get(entity.getId());
        if (existing == null) {
            return null;
        }
        if (existing.hasPendingMessages()) {
            // state arrived before the mount list did; dropping the runtime would silently lose it
            return existing;
        }
        // it used to carry something and no longer does, and its trees are told: taken off, not ended
        existing.releaseUnmounted();
        entities.remove(entity.getId());
        return null;
    }

    /**
     * Builds this entity's trees now without ticking them, so a spawn can reach its tree at once to set what it was
     * spawned with and put it into play ({@code StudioEntities.spawn}). The next tick finds them built and runs them.
     */
    @Nullable
    public static ESEntityRuntime buildNow(Entity entity) {
        if (entity.isRemoved() || ESMounts.of(entity).isEmpty()) {
            return null;
        }
        ESLevelRuntime runtime = of(entity.level());
        ESMounts mounts = runtime.declared(entity);
        if (mounts == null || mounts.isEmpty()) {
            return null;
        }
        ESEntityRuntime forEntity =
                runtime.entities.computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
        forEntity.buildForSpawn(mounts);
        return forEntity;
    }

    // ---- in the level before the first tick (doc 97) ----

    /**
     * {@code entity} came into its level, or was first given a mount in it: built by the next {@link #standBy}. Server
     * side; does nothing for one carrying nothing, or already carrying.
     */
    public static void arrived(Entity entity) {
        if (!(entity.level() instanceof ServerLevel server)
                || entity.isRemoved()
                || ESMounts.of(entity).isEmpty()
                || !standsBy(server, entity)) {
            return;
        }
        ESLevelRuntime runtime = of(server);
        if (!runtime.entities.containsKey(entity.getId())) {
            runtime.arrived.add(new WeakReference<>(entity));
        }
    }

    /**
     * Puts in the level what is there and has not ticked: once per level tick, before any entity's, in a frozen level
     * too. A body's trees were built by its own first tick alone, and until then its model was drawn with nothing to
     * stand on or hit. But an entity is loaded a tick before it ticks, one further off than the simulation distance is
     * loaded and never ticks, and nothing ticks in a frozen level: what came first fell through the floor it stood on.
     *
     * <p>So every body that arrived, or whose trees a reload dropped, is built here, to stand by
     * ({@link PrefabInstance#isStandingBy()}), and one that does not tick is kept up with: mounted otherwise or moved,
     * its trees and volumes follow. One that ticks does that itself.
     *
     * @implNote Unreal registers a level's components, their collision with them, as the level streams in, whether or
     *     not its actors tick.
     */
    static void standBy(Level level) {
        ESLevelRuntime runtime = existing(level);
        if (runtime != null && level instanceof ServerLevel server) {
            runtime.standBy(server);
        }
    }

    private void standBy(ServerLevel server) {
        List<Entity> due = null;
        for (int i = 0; i < arrived.size(); i++) {
            Entity entity = arrived.get(i).get();
            if (entity != null && !entity.isRemoved() && entity.level() == server) {
                if (server.getEntity(entity.getId()) != entity) {
                    continue; // in a chunk not up yet: looked at again
                }
                due = due == null ? new ArrayList<>() : due;
                due.add(entity);
            }
            arrived.remove(i--);
        }
        for (ESEntityRuntime carrying : entities.values()) {
            Entity entity = carrying.entity();
            if (carrying.isBehind(ESMounts.of(entity))
                    && !entity.isRemoved()
                    && server.getEntity(entity.getId()) == entity
                    && (carrying.isUnbuilt() || !ticks(server, entity))) {
                due = due == null ? new ArrayList<>() : due;
                due.add(entity);
            }
        }
        if (due == null) {
            return;
        }
        for (Entity entity : due) {
            // built before, by its own tick or by one before it in the list
            if (entity.isRemoved() || entity.level() != server || !standsBy(server, entity)) {
                continue;
            }
            try {
                standBy(entity);
            } catch (RuntimeException e) {
                // not tried again until it is changed or moved. Its own tick, should it get one, meets the same
                WarnOnce.warn(
                        "stand-by-threw-" + entity.getType() + e.getClass().getName(),
                        e,
                        "{} could not be put in the level before its first tick",
                        entity.getType());
            }
        }
    }

    private void standBy(Entity entity) {
        ESMounts mounts = declared(entity);
        if (mounts == null) {
            return;
        }
        if (mounts.isEmpty()) {
            releaseUnmounted(entity);
            return;
        }
        ESEntityRuntime carrying = entities.computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
        if (carrying.isBehind(mounts)) {
            carrying.standBy(mounts);
        }
    }

    /**
     * Builds {@code entity}'s trees now if they are not, for something about to play on it that may not wait for its
     * first tick: a sequence. Server side.
     */
    public static void standByNow(Entity entity) {
        if (entity.isRemoved() || !(entity.level() instanceof ServerLevel server)) {
            return;
        }
        ESMounts mounts = ESMounts.of(entity);
        ESEntityRuntime carrying = mounts.isEmpty() ? null : of(server).entities.get(entity.getId());
        if (!mounts.isEmpty() && (carrying == null || carrying.waitsToBeBuilt(mounts))) {
            of(server).standBy(entity);
        }
    }

    /** Everything in {@code level} that carries mounts is built ahead from now on: an edit level begins to run. */
    public static void allArrived(ServerLevel level) {
        for (Entity entity : level.getAllEntities()) {
            arrived(entity);
        }
    }

    /**
     * Takes {@code entity}'s trees off it, nothing of them kept: its data is about to be put back as it was before they
     * were built. Its next tick, if it gets one, builds them again.
     */
    public static void dropTrees(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        ESEntityRuntime carrying = runtime == null ? null : runtime.entities.remove(entity.getId());
        if (carrying != null) {
            carrying.releaseForReload();
        }
    }

    /** {@link #dropTrees(Entity)} for all but the players in {@code level}: an edit level stands again. */
    public static void dropTrees(ServerLevel level) {
        for (ESEntityRuntime carrying : List.copyOf(tracked(level))) {
            if (!(carrying.entity() instanceof Player)) {
                dropTrees(carrying.entity());
            }
        }
    }

    /** Its level stopped tracking {@code entity}, which lives on: {@link ESEntityRuntime#leftLevel}. */
    static void leftLevel(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        ESEntityRuntime carrying = runtime == null ? null : runtime.entities.get(entity.getId());
        if (carrying != null) {
            carrying.leftLevel();
        }
    }

    /** Whether {@code entity} is ticked by {@code level}, as {@code ServerLevel.tick} decides it. */
    private static boolean ticks(ServerLevel level, Entity entity) {
        return !level.tickRateManager().isEntityFrozen(entity) && level.isPositionEntityTicking(entity.blockPosition());
    }

    /**
     * Whether {@code entity} is built ahead in {@code level}. Not in a scene's edit level, whose bodies are only the
     * author's data; but for a sequence previewed there, which plays among them: then what is not alive, as an ability
     * system writes its body's health and ceiling as it is built.
     */
    private static boolean standsBy(ServerLevel level, Entity entity) {
        return !(level instanceof SandboxLevel sandbox)
                || sandbox.purpose() != SandboxPurpose.SCENE_EDIT
                || sandbox.runsForPreview() && !(entity instanceof LivingEntity);
    }

    /**
     * The runtime, made if there is not one — for state that arrived before the tick that would have
     * created it. Nothing else should use this: a runtime exists because an entity carries a mount.
     */
    public static ESEntityRuntime forIncomingState(Entity entity) {
        // the int overload, Int2ObjectMap.computeIfAbsent(int, IntFunction): declaring the lambda parameter as
        // Integer, or the map as Map<Integer,…>, would silently put the boxing back
        return of(entity.level()).entities.computeIfAbsent(entity.getId(), (int id) -> new ESEntityRuntime(entity));
    }

    /**
     * Whether this entity has trees that still need tearing down. The tick guard needs this as well as "does it carry
     * anything": removing the last mount leaves no content and a live tree, and only a tick can free it.
     */
    public static boolean isTracked(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        return runtime != null && runtime.entities.containsKey(entity.getId());
    }

    /**
     * This entity is finished: free its trees now, telling them first. Driven by {@code EntityLeaveLevelEvent}, which
     * Minecraft fires synchronously inside {@code Entity.setRemoved} on both sides (through
     * {@code LevelCallback.onTrackingEnd}), so for whatever ends an entity outright the trees are gone before anything
     * can ask about them again. On the client it is the only despawn hook there is.
     *
     * <p>Half of the story: a chunk unloading untracks its entities before removing them and never reaches here;
     * {@link #prune} ends those, and explains the split.
     */
    public static void forget(Level level, int entityId, EndPlayReason reason) {
        ESLevelRuntime runtime = existing(level);
        if (runtime == null) {
            return; // a level that never carried anything; every entity in the world hits this
        }
        ESEntityRuntime entityRuntime = runtime.entities.remove(entityId);
        if (entityRuntime != null) {
            entityRuntime.releaseAll(reason);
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
    private BasedRiders riders;

    /** This level's riders, made on first use — see {@code BasedRiders}. */
    public BasedRiders riders() {
        if (riders == null) {
            riders = new BasedRiders();
        }
        return riders;
    }

    @Nullable
    public BasedRiders ridersOrNull() {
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

    // ---- bodies seen from afar (doc 99 §2.3) ----

    /** Client side: what stands for each body the server tells of and does not send, and that body's id there. */
    private final Reference2IntMap<Entity> standIns = new Reference2IntOpenHashMap<>(0);

    /** The same by that id, of those that have one. */
    private final Int2ObjectMap<Entity> standInsById = new Int2ObjectOpenHashMap<>(0);

    /**
     * {@code entity}, in no level, stands for a body of the server's from now on and takes what is said of that.
     * Client side.
     *
     * @param serverId the body's id there; negative while it is not loaded
     */
    public static void standIn(Entity entity, int serverId) {
        ESLevelRuntime runtime = of(entity.level());
        runtime.forgetStandIn(entity);
        runtime.standIns.put(entity, serverId);
        if (serverId >= 0) {
            runtime.standInsById.put(serverId, entity);
        }
    }

    public static void standInGone(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        if (runtime != null) {
            runtime.forgetStandIn(entity);
        }
    }

    private void forgetStandIn(Entity entity) {
        if (standIns.containsKey(entity)) {
            standInsById.remove(standIns.removeInt(entity), entity);
        }
    }

    /** Whether {@code entity} only stands for a body this client is not sent: nothing meets it, and it meets nothing. */
    public static boolean isStandIn(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        return runtime != null && runtime.standIns.containsKey(entity);
    }

    /** The body the other side means by {@code id}: the level's own, else what stands for one not sent to this client. */
    @Nullable
    public static Entity bodyOf(Level level, int id) {
        Entity entity = level.getEntity(id);
        if (entity != null) {
            return entity;
        }
        ESLevelRuntime runtime = existing(level);
        return runtime == null ? null : runtime.standInsById.get(id);
    }

    /** The server's id for {@code entity}, a client's: its own but for a stand-in. */
    public static int serverIdOf(Entity entity) {
        ESLevelRuntime runtime = existing(entity.level());
        int there = runtime == null ? -1 : runtime.standIns.getOrDefault(entity, -1);
        return there >= 0 ? there : entity.getId();
    }

    /**
     * Reads something off the trees of {@code entity}, which is in no level, with the state it was saved with: built
     * for this, never ticked, and gone again after. Server side.
     */
    public static void readAside(Entity entity, Consumer<ESEntityRuntime> read) {
        ESEntityRuntime trees = new ESEntityRuntime(entity);
        of(entity.level()).entities.put(entity.getId(), trees);
        try {
            trees.buildAside(ESMounts.of(entity));
            read.accept(trees);
        } finally {
            dropTrees(entity);
        }
    }

    // ---- teardown ----

    /**
     * Frees the trees of anything that has been removed. Once per level tick.
     *
     * <p>Not a backstop for {@link #forget}: Minecraft removes an entity in two orders, and each method sees one.
     *
     * <ul>
     *   <li>Removal drives the untrack (killed, discarded): {@code setRemoved} sets the reason and then calls the level
     *       callback, so {@code EntityLeaveLevelEvent} arrives with {@code isRemoved()} true and {@link #forget} takes
     *       it.
     *   <li>The untrack drives the removal (a chunk unloading): the section goes inaccessible first, so the event
     *       arrives while the entity is still alive, and it is removed afterwards ({@code UNLOADED_TO_CHUNK}) with no
     *       second event. This catches it a tick later. It is how most entities end, not an edge case.
     * </ul>
     *
     * <p>The predicate is the entity's {@code isRemoved()}, not whether the level can still find the id: that is also
     * false for an entity alive but untracked (moved into a section whose chunk is not loaded), whose trees were then
     * rebuilt behind its back, silently losing every playhead and blueprint variable.
     */
    public static void prune(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        if (runtime == null) {
            return;
        }
        List<ESEntityRuntime> ended = null;
        for (ESEntityRuntime entityRuntime : runtime.entities.values()) {
            if (entityRuntime.entity().isRemoved()) {
                if (ended == null) {
                    ended = new ArrayList<>(1);
                }
                ended.add(entityRuntime);
            }
        }
        // out of the walk: what a listener does as it is told (a script spawning, mounting) may change the map. Told
        // while it is still in the map, as one removed on its own is: what a listener reaches through the entity (its
        // other mounts) is there however it ended
        if (ended != null) {
            for (ESEntityRuntime entityRuntime : ended) {
                Entity entity = entityRuntime.entity();
                EndPlayReason reason = EntityLifecycle.reasonFor(entity);
                EntityLifecycle.ended(entity, reason);
                runtime.entities.remove(entity.getId(), entityRuntime);
                entityRuntime.releaseAll(reason);
            }
        }
        runtime.pruneWatched();
        if (runtime.mountsTold != null) {
            // gone, or moved on to another level and watched there
            runtime.mountsTold.keySet().removeIf(entity -> entity.isRemoved() || entity.level() != level);
            if (runtime.mountsTold.isEmpty()) {
                runtime.mountsTold = null;
            }
        }
    }

    /**
     * Tells the watched entities that have gone since — the ones no event said so of — and forgets them. And forgets
     * a player that moved to another level, told as it left and watched there now.
     */
    private void pruneWatched() {
        if (watched == null || watched.isEmpty()) {
            return;
        }
        List<Entity> gone = null;
        for (Entity entity : watched) {
            if (entity.isRemoved() || entity.level() != level) {
                if (gone == null) {
                    gone = new ArrayList<>(1);
                }
                gone.add(entity);
            }
        }
        if (gone != null) {
            for (Entity entity : gone) {
                watched.remove(entity);
                if (entity.isRemoved()) {
                    EntityLifecycle.ended(entity, EntityLifecycle.reasonFor(entity));
                }
            }
        }
    }

    /**
     * A level that unloaded takes everything with it; ids mean nothing once it is gone.
     *
     * <p>The only thing that removes an entry from {@link #LEVELS}, so the one call between us and a retained world.
     * Minecraft fires {@code LevelEvent.Unload} on both sides on every path that ends a level: a dimension change
     * ({@code Minecraft.setLevel}), {@code Minecraft.disconnect}, and {@code MinecraftServer.stopServer} per level.
     *
     * <p>On the server it also fires mid-game for a simulation's sandbox ({@code Sandboxes}, doc 63), so what is let go
     * here must be that level's alone. A mod that unloads a dimension without the event would leave an entry here, which
     * {@link #activeLevelCount()} would show.
     */
    public static void unload(Level level) {
        // a tree coming down may place another, or a listener told of an end spawn or watch something: each makes the
        // level a runtime again, let go the same way
        for (int round = 0; round < UNLOAD_ROUNDS; round++) {
            ESLevelRuntime runtime = LEVELS.get(level);
            if (runtime == null) {
                return;
            }
            runtime.release();
        }
        if (LEVELS.remove(level) != null) {
            // only something that answers every end with something new gets here: whatever cap, the last is dropped
            EntityStudio.LOGGER.warn(
                    "{} kept making prefabs or bodies as it unloaded; the last are dropped without ending",
                    level.dimension().location());
        }
    }

    private static final int UNLOAD_ROUNDS = 8;

    private void release() {
        // every entity left still in it ends with the level: why is the level's (the game ending, a simulation, a
        // dimension change), and nothing is destroyed. Told while the level still answers, as an entity removed on its
        // own is, so a listener finds what it reaches through the entity; over copies, and again for what a listener
        // told builds or watches meanwhile
        EndPlayReason reason = EntityLifecycle.reasonForLevel(level);
        Set<Entity> told = new ReferenceOpenHashSet<>();
        for (int round = 0; round < UNLOAD_ROUNDS; round++) {
            boolean more = false;
            for (ESEntityRuntime entityRuntime : List.copyOf(entities.values())) {
                if (told.add(entityRuntime.entity())) {
                    EntityLifecycle.ended(entityRuntime.entity(), reason);
                    more = true;
                }
            }
            if (watched != null) {
                for (Entity entity : List.copyOf(watched)) {
                    // not a player that has moved on to another level and is only waiting to be dropped from this one
                    if (entity.level() == level && told.add(entity)) {
                        EntityLifecycle.ended(entity, reason);
                        more = true;
                    }
                }
            }
            if (!more) {
                break;
            }
        }
        watched = null;
        mountsTold = null;
        riding = null;
        LEVELS.remove(level);
        // no defensive copy: releaseAll drops that runtime's own mounts and never touches this map
        for (ESEntityRuntime entityRuntime : entities.values()) {
            entityRuntime.releaseAll(reason);
        }
        entities.clear();
        arrived.clear();
        for (PrefabInstance instance : List.copyOf(placed)) {
            instance.destroy(reason);
        }
        placed.clear();
        // its sources took themselves off as their trees came down; whatever was left is the level's alone
        if (winds != null) {
            winds.clear();
        }
        pending = null;
        // remote calls waiting for trees on it: nothing on a level going away will build one
        ESRpc.clearPending(level);
    }

    /** Live runtime count for one level — one per entity carrying anything. Used by the tests. */
    public static int activeCount(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        return runtime == null ? 0 : runtime.entities.size();
    }

    /**
     * Every tree-carrying entity in one level, for the frame pass (a tick is handed its entity by
     * {@code EntityTickEvent}; a frame has to go and find them).
     *
     * <p>The live collection, not a copy, to avoid an allocation per frame. Safe because nothing adds to or removes from
     * this map during the frame pass: the methods that do run from ticks, packets, spawns and level events, on the
     * client on the frame pass's own thread. A component that reached one of them from inside {@code updateFrame} would
     * modify the map mid-iteration, and fastutil does not promise to fail fast.
     */
    public static Collection<ESEntityRuntime> tracked(Level level) {
        ESLevelRuntime runtime = LEVELS.get(level);
        return runtime == null ? List.of() : runtime.entities.values();
    }

    /**
     * Drops every tree in this level so the next tick builds them again — the authoring loop's reload, see
     * {@link ESReloadPrefabsPayload}. Dropping is all of it: {@code ESEntityRuntime.sync} rebuilds every tick any mount
     * it has no tree for. The mounts are entity data and stay, so a reload keeps the character on the player's back.
     * What the trees held goes: the new ones start from their prefabs ({@code ESEntityRuntime.releaseForReload}).
     *
     * @return how many carrying entities were reloaded
     */
    public static int reloadPrefabs(Level level) {
        int reloaded = 0;
        // over a copy, unlike the frame pass: releasing ends overlaps, and an End handler that discards an entity
        // takes it out of the live map
        for (ESEntityRuntime runtime : List.copyOf(tracked(level))) {
            runtime.releaseForReload();
            reloaded++;
        }
        FarBodies.reloaded(level);
        return reloaded;
    }

    /**
     * {@link #reloadPrefabs} for a client, which draws between its ticks: each body keeps its trees until the tick that
     * builds them anew, or the pictures up to then would be without them.
     */
    static void reloadPrefabsAtNextTick(Level level) {
        tracked(level).forEach(ESEntityRuntime::reloadAtNextTick);
    }
}
