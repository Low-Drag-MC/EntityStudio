package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverWatcher;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.Util;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One entity's trees: the layer between a level and a single prefab tree.
 *
 * <p>An entity may carry several prefabs at once (a boss, a pair of wings, a status effect's aura), and they are not
 * isolated: the wings read the boss's mover to blend at its real speed. This class is that channel, and the only one.
 * Three questions, three calls:
 *
 * <pre>
 * owner().getComponentInChildren(T)   "what is in MY asset"    — one tree, nested prefabs included
 * tree().entity().find(T)             "what is on this ENTITY" — every mount, CONTROL first
 * tree().host()                       the Minecraft entity itself
 * </pre>
 *
 * <p>They used to be one static walk that answered with whichever tree it met first, so "this entity's mover" and
 * "this asset's mover" were the same query with different luck.
 *
 * <p>Driven by the tick, never by the draw. When this was client-only and reached from a renderer, an entity never on
 * screen had no tree at all, and one that walked out of view froze its playheads and state machines until it came back.
 *
 * <p>Kept beside the entity rather than on it: {@code Entity} is not ours, and a field there would exist on every
 * entity to serve the few that carry anything.
 */
public final class ESEntityRuntime {

    /**
     * How many unapplied messages one entity may hold before the oldest is dropped. The queue bridges a message
     * arriving and this side's tree being built, a tick or two; longer means a side that is not ticking (a long frame,
     * a frozen world), and a growing pile of deltas would be a leak: what is dropped is asked for again once it ticks.
     */
    private static final int MAX_INBOX = 8;

    /** Ticks between one entity's requests for its whole state, so a stuck copy is not a flood. */
    private static final int RESYNC_COOLDOWN_TICKS = 20;

    /** A prefab this side does not have is a permanent condition; retrying every tick re-reads the library. */
    private static final int RETRY_TICKS = 60;

    /** How far {@link #owningPlayer} walks before it gives up; see there for why there is a cap. */
    private static final int OWNER_CHAIN_HOPS = 8;

    /**
     * Only running components count as an answer. A filter the search obeys, not one applied to its result, or a
     * switched-off component early in document order would make the whole tree look empty. {@code find} is generic over
     * any type, so anything that is not a component is taken at face value.
     */
    private static final Predicate<Object> RUNNING =
            found -> !(found instanceof ESComponent component) || component.isActive();

    private final Entity entity;
    /** mount id -> its live tree, in mount order. */
    private final Map<String, PrefabInstance> instances = new LinkedHashMap<>();
    /**
     * {@link #instances}' ids and trees in its order, remade when it changes, so the driving lookups (several a tick)
     * walk by index instead of making an iterator.
     */
    private String[] instanceIds = EMPTY_IDS;

    private PrefabInstance[] instanceTrees = NO_TREES;
    /** mount id -> the mount its tree was built for, so a repointed or re-overridden mount is noticed. */
    private final Map<String, ESMount> builtFrom = new LinkedHashMap<>();
    /** Ids whose prefab did not resolve, and how many ticks until the next attempt. */
    private final Map<String, Integer> retries = new LinkedHashMap<>();
    /**
     * Which prefab failed for that id: the wait is for that prefab only. A mount repointed at another is built at once;
     * otherwise a prefab named wrongly and then rightly stayed missing for the rest of the wait, on whichever side had
     * tried first.
     */
    private final Map<String, ResourceLocation> failedFrom = new LinkedHashMap<>();

    ESEntityRuntime(Entity entity) {
        this.entity = entity;
        // here, not at the field: a field initialiser runs before this body and would read entity before it is set
        this.updateRate = new ESUpdateRate(entity.getId());
    }

    public Entity entity() {
        return entity;
    }

    // ---- lookups across every mount ----

    /**
     * A component of {@code type} on any of this entity's trees, driving trees first.
     *
     * <p>Two prefabs on one entity can carry the same kind of component; the one mounted with
     * {@code ESMountFlags.CONTROL} describes the entity rather than itself, and after it the {@link ESMount#BODY} — a
     * skin worn as the body still describes it over what is hung on it ({@link ESMounts#rank}). Within a rank, mount
     * order, so the answer depends on what was attached, not on iteration.
     *
     * <p>The running filter is inside the walk, not after it: filtering afterwards would let one switched-off component
     * early in document order make a whole prefab look as if it carried none, and a caller told "none" hands the body
     * back to vanilla.
     *
     * <p>The walk prunes on {@code hasComponentsInSubtree}, so a rig's bones cost one boolean each rather than a type
     * test per joint.
     */
    @Nullable
    public <T> T find(Class<T> type) {
        return find(type, found -> true);
    }

    /**
     * {@link #findCached}'s answers by type, in the shape they were found in. Replaced whole, never changed: an
     * Animation Blueprint on a worker may ask while the render thread does.
     */
    private record CachedFinds(int shape, @Nullable ESMounts mounts, Map<Class<?>, ESComponent> byType) {}

    private volatile CachedFinds cachedFinds = new CachedFinds(Integer.MIN_VALUE, null, Map.of());

    /**
     * {@link #find}, for a component asked for every tick or frame: the answer is kept while the entity's shape stays
     * and its mounts stay ({@link #shapeEpoch}) and the component runs, as {@code MovementComponent.refreshWarpSources}
     * keeps its own. An absence is not kept, so a component switched on is found the next time it is asked for; nor is
     * one on a mount that gives way while another is switched off, as that one may be switched on again. But while the
     * kept one runs, a higher-ranked one switched on later in the same shape is not looked for.
     */
    @Nullable
    public <T extends ESComponent> T findCached(Class<T> type) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        int shape = shapeEpoch(mounts);
        CachedFinds cached = cachedFinds;
        // the mounts themselves too: how they are worn ranks them, and is in no epoch
        boolean current = cached.shape() == shape && cached.mounts() == mounts;
        Map<Class<?>, ESComponent> byType = current ? cached.byType() : Map.of();
        ESComponent kept = byType.get(type);
        if (kept != null
                && kept.isActive()
                && (instances.size() == 1
                        || !kept.owner().tree().yields()
                        || findAllCached(type).size() == 1)) {
            return type.cast(kept);
        }
        T found = find(type);
        if (found != kept || !current) {
            Map<Class<?>, ESComponent> next = new IdentityHashMap<>(byType);
            if (found != null) {
                next.put(type, found);
            } else {
                next.remove(type);
            }
            cachedFinds = new CachedFinds(shape, mounts, next);
        }
        return found;
    }

    /**
     * The same ranking, over the components {@code wanted} accepts. Here rather than at the call site because the
     * ranking is all {@link #find} adds, and a caller filtering afterwards loses it: a script node picking a component by
     * type id once walked {@link #findAll}, which does not rank.
     */
    @Nullable
    public <T> T find(Class<T> type, Predicate<? super T> wanted) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        T observer = null;
        int observerRank = Integer.MAX_VALUE;
        for (Map.Entry<String, PrefabInstance> entry : instances.entrySet()) {
            T found = entry.getValue()
                    .root()
                    .getComponentInChildren(type, candidate -> RUNNING.test(candidate) && wanted.test(candidate));
            if (found == null) {
                continue;
            }
            if (mounts != null && mounts.drives(mounts.find(entry.getKey()))) {
                return found;
            }
            int rank = observerRank(mounts, entry.getKey());
            if (observer == null || rank < observerRank) {
                observer = found;
                observerRank = rank;
            }
        }
        return observer;
    }

    /**
     * What {@code lookup} finds on its trees, ranked as {@link #find} ranks. For a lookup that walks a tree itself (an
     * object by path) and wants the same answer; asked every frame, so nothing is gathered on the way.
     */
    @Nullable
    public <T> T findIn(Function<PrefabInstance, T> lookup) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        T observer = null;
        int observerRank = Integer.MAX_VALUE;
        for (Map.Entry<String, PrefabInstance> entry : instances.entrySet()) {
            T found = lookup.apply(entry.getValue());
            if (found == null) {
                continue;
            }
            if (mounts != null && mounts.drives(mounts.find(entry.getKey()))) {
                return found;
            }
            int rank = observerRank(mounts, entry.getKey());
            if (observer == null || rank < observerRank) {
                observer = found;
                observerRank = rank;
            }
        }
        return observer;
    }

    /**
     * Whether what {@link #find} answers off {@code tree} is its answer however the components on the other trees are
     * switched: the tree is mounted to drive the entity, or is the body and none is. An answer from further down may be
     * standing in for one switched off, which no epoch tells of.
     */
    public boolean ranksFirst(@Nullable PrefabInstance tree) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        boolean anyDrives = false;
        boolean body = false;
        for (Map.Entry<String, PrefabInstance> entry : instances.entrySet()) {
            ESMount mount = mounts == null ? null : mounts.find(entry.getKey());
            boolean drives = mounts != null && mounts.drives(mount);
            if (entry.getValue() == tree) {
                if (drives) {
                    return true;
                }
                body = ESMount.BODY.equals(entry.getKey()) && (mount == null || !mounts.yields(mount));
            }
            anyDrives |= drives;
        }
        return body && !anyDrives;
    }

    /**
     * Where a tree not mounted to drive the entity comes among the others ({@link ESMounts#rank}). Not the order the
     * trees were built in, which a body mounted again, or one built late on one side, moves behind what is hung on it.
     */
    private static int observerRank(@Nullable ESMounts mounts, String id) {
        int index = mounts == null ? -1 : mounts.indexOf(id);
        if (index < 0) {
            return ESMount.BODY.equals(id) ? -1 : Integer.MAX_VALUE;
        }
        return mounts.rank(index);
    }

    /**
     * Every running component of the type, across every mount, in mount then document order. {@link #find} asks "which
     * one describes this entity" and ranks; this asks "what has this entity got", for components that are additive:
     * three prefabs each contributing an input context all mean it, and picking a winner would drop two. Filtered to
     * running ones here so no caller forgets to.
     */
    public <T> List<T> findAll(Class<T> type, List<T> into) {
        for (PrefabInstance instance : instances.values()) {
            instance.root().getComponentsInChildren(type, into);
        }
        into.removeIf(found -> found instanceof ESComponent component && !component.isActive());
        return into;
    }

    /**
     * Every component of {@code type} on this entity's trees, running or not, in mount then document order, for a caller
     * that asks every frame: the walk is kept while the entity's shape and its mounts stay ({@link #shapeEpoch}) and no
     * tree is rebuilt, and handed out whole — never changed, so a caller may walk it while what it calls changes the
     * tree. Switched-off components are in it (switching one on changes no shape): the caller skips what is not
     * {@link ESComponent#isActive}.
     */
    @SuppressWarnings("unchecked")
    public <T extends ESComponent> List<T> findAllCached(Class<T> type) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        int shape = shapeEpoch(mounts);
        CachedLists cached = cachedLists;
        // the mounts themselves too: two of one shape changing places change no epoch
        boolean current = cached.shape() == shape && cached.trees() == treesRebuilt && cached.mounts() == mounts;
        List<?> kept = current ? cached.byType().get(type) : null;
        if (kept != null) {
            return (List<T>) kept;
        }
        List<T> found = new ArrayList<>(1);
        for (PrefabInstance instance : all()) {
            instance.root().getComponentsInChildren(type, found);
        }
        Map<Class<?>, List<?>> next = current ? new IdentityHashMap<>(cached.byType()) : new IdentityHashMap<>();
        List<T> whole = List.copyOf(found);
        next.put(type, whole);
        cachedLists = new CachedLists(shape, treesRebuilt, mounts, next);
        return whole;
    }

    /** {@link #findAllCached}'s walks by type, in the shape, trees and mounts they were made in. Replaced whole. */
    private record CachedLists(int shape, int trees, @Nullable ESMounts mounts, Map<Class<?>, List<?>> byType) {}

    private CachedLists cachedLists = new CachedLists(Integer.MIN_VALUE, 0, null, Map.of());

    /**
     * Bumped whenever a tree is put in or taken out ({@link #instancesChanged}): a mount repointed at a prefab of the
     * same shape changes no {@link #shapeEpoch}.
     */
    private int treesRebuilt;

    /**
     * The mover describing this entity's movement, or null when nothing attached to it has one. The only route to an
     * entity's mover: no entity class holds one in a field ({@code StudioEntity} once did, which made "which entities can
     * move" a question about our class hierarchy instead of about what was attached).
     */
    @Nullable
    public MovementComponent mover() {
        return find(MovementComponent.class);
    }

    /**
     * The mover in charge of this entity, or null. Unlike {@link #mover}, which falls back to an observing mover (wings
     * on a pig describe the pig well enough), this answers "what may be steered", which nothing observing ever is: a
     * keyboard must not end up driving a wing.
     *
     * <p>Decided from the mount flags, not the mover, so the answer exists before the mover first ticks;
     * {@code MovementComponent.ownsTarget()} says the same only afterwards, and a gate on it would let vanilla move the
     * body for that first tick.
     *
     * <p>A switched-off mover is not in charge, and that is what makes {@code enabled} safe. Everything that suppresses
     * vanilla asks this ({@code travel}, {@code lerpTo}, the body angle, the keyboard), so a stopped mover still named
     * here would leave a body that neither vanilla nor anything else moves, frozen with no error. Null hands it back.
     */
    @Nullable
    public MovementComponent drivingMover() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null) {
            return null;
        }
        String[] ids = instanceIds;
        PrefabInstance[] trees = instanceTrees;
        for (int i = 0; i < ids.length; i++) {
            if (!mounts.drives(mounts.find(ids[i]))) {
                continue;
            }
            for (MovementComponent mover : drivingParts(trees, i).movers) {
                if (mover.isActive()) {
                    return mover;
                }
            }
        }
        return null;
    }

    /**
     * Each tree's movers and controllers in document order — the order a walk finds them in — collected again when the
     * tree's shape changes. Whether one is running is asked each time, as the walk asked it.
     *
     * <p>Not a walk per ask: every collider asks where its host faces, which asks for the driving mover, twice a tick
     * each, and on a level-sized prop with thousands of colliders and no mover that was thousands of walks of
     * thousands of objects — a second a tick.
     */
    private DrivingParts drivingParts(PrefabInstance[] trees, int index) {
        DrivingCache cache = driving;
        if (cache.trees != trees) {
            cache = new DrivingCache(trees, new DrivingParts[trees.length]);
            driving = cache;
        }
        ESObject root = trees[index].root();
        DrivingParts parts = cache.parts[index];
        if (parts == null || parts.root != root || parts.epoch != root.structureEpoch()) {
            parts = new DrivingParts(
                    root,
                    root.structureEpoch(),
                    root.getComponentsInChildren(MovementComponent.class, new ArrayList<>())
                            .toArray(new MovementComponent[0]),
                    root.getComponentsInChildren(ControllerComponent.class, new ArrayList<>())
                            .toArray(new ControllerComponent[0]));
            cache.parts[index] = parts;
        }
        return parts;
    }

    /** The trees it was made for, and what each holds; one object, so a reader on another thread sees both or neither. */
    private record DrivingCache(PrefabInstance[] trees, DrivingParts[] parts) {}

    private record DrivingParts(
            ESObject root, int epoch, MovementComponent[] movers, ControllerComponent[] controllers) {}

    private DrivingCache driving = new DrivingCache(NO_TREES, new DrivingParts[0]);

    /**
     * The controller steering this entity, or null — Unreal's {@code APawn::GetController}, from the mount flags as
     * {@link #drivingMover} is. Not {@code find(ControllerComponent)}: an observing prefab may carry a controller (a
     * vehicle's dashboard binding its own keys while riding on a player), and a camera lock or look taken from it would
     * be a prefab holding a body it was not mounted to drive.
     */
    @Nullable
    public ControllerComponent drivingController() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null) {
            return null;
        }
        String[] ids = instanceIds;
        PrefabInstance[] trees = instanceTrees;
        for (int i = 0; i < ids.length; i++) {
            if (!mounts.drives(mounts.find(ids[i]))) {
                continue;
            }
            for (ControllerComponent controller : drivingParts(trees, i).controllers) {
                if (controller.isActive()) {
                    return controller;
                }
            }
        }
        return null;
    }

    @Nullable
    public PrefabInstance instance(String mountId) {
        return instances.get(mountId);
    }

    public boolean isEmpty() {
        return instances.isEmpty();
    }

    /**
     * Every live tree, in mount order — what a renderer walks, and what a window reaching into everything worn numbers
     * its volumes by. The order the mounts are declared in, not the order the trees were built in: a tree rebuilt as its
     * mount was repointed, or built late on one side, came last on that side alone, and a hit the steering client
     * reported by its volume's number was taken on the server as another volume's.
     */
    public List<PrefabInstance> all() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        List<PrefabInstance> ordered = new ArrayList<>(instances.size());
        if (mounts != null) {
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance tree = instances.get(mount.id());
                if (tree != null && !ordered.contains(tree)) {
                    ordered.add(tree);
                }
            }
        }
        if (ordered.size() < instances.size()) {
            // one whose mount has just gone and whose tree has not yet: after the declared ones
            for (PrefabInstance tree : instances.values()) {
                if (!ordered.contains(tree)) {
                    ordered.add(tree);
                }
            }
        }
        return ordered;
    }

    /**
     * The tree this entity is drawn as — its {@link ESMount#BODY}, else the first mount worn in place of its own model
     * (Replace, Skin: what Play as Player puts on) — or null for an entity drawn as itself. What a sequence's effect
     * bound to the entity plays on: not whatever else it wears, as a mob with a hat on is still the mob.
     */
    @Nullable
    public PrefabInstance bodyTree() {
        PrefabInstance body = instances.get(ESMount.BODY);
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount asBody = mounts == null ? null : mounts.find(ESMount.BODY);
        if (body != null && (asBody == null || !mounts.isReplaced(asBody))) {
            return body;
        }
        if (mounts != null) {
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance tree = mounts.hidesHostRender(mount) ? instances.get(mount.id()) : null;
                if (tree != null) {
                    return tree;
                }
            }
        }
        return null;
    }

    /** {@link #bodyTree()} of {@code entity}, live; null for none. */
    @Nullable
    public static PrefabInstance bodyTree(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.bodyTree();
        return tree == null || tree.isDestroyed() ? null : tree;
    }

    /**
     * Which mounts this entity has, in mount order: the ids {@link #instance(String)} takes, and the way to ask what is
     * on an entity without knowing what to look for (a script holding somebody else's entity).
     */
    public List<String> mountIds() {
        return new ArrayList<>(instances.keySet());
    }

    /** The mount a tree is on, or empty when it is not one of this entity's. */
    public String mountIdOf(PrefabInstance instance) {
        for (Map.Entry<String, PrefabInstance> entry : instances.entrySet()) {
            if (entry.getValue() == instance) {
                return entry.getKey();
            }
        }
        return "";
    }

    // ---- static conveniences: most callers hold an entity, not a runtime ----

    /**
     * The player this entity belongs to — Unreal's {@code AActor::GetNetOwningPlayer}, over the ownership Minecraft
     * already models. Every remote-call gate asks this: a server call may only come from this player, and a client call
     * may only be sent to them.
     *
     * <p>Unreal walks the {@code Owner} chain to something a connection is behind ({@code APawn} answers with its
     * controller's). There is no {@code Owner} here, so the walk is over vanilla's three relationships:
     *
     * <ul>
     *   <li>it is the player;
     *   <li>a player drives it ({@code getControllingPassenger}), Unreal's pawn case: what a player rides, they act
     *       through;
     *   <li>a player owns it: {@code OwnableEntity} (a tamed animal; vanilla resolves that only to players) or
     *       {@code Projectile} (whose owner may itself be owned, so the walk continues).
     * </ul>
     *
     * <p>Hop-capped: Unreal's chain is a tree it maintains, but these are fields any mod may set, and a projectile owned
     * by a mob ridden by that projectile would hang rather than refuse. Eight is past anything meaningful.
     *
     * <p>Both sides must answer the same, or a client refuses to send what the server would accept (or sends what it
     * drops). All three read the same on a client, with one gap: {@code Projectile.getOwner} resolves only on the
     * server, and a client that has not cached it answers null, which fails closed.
     */
    @Nullable
    public static Player owningPlayer(@Nullable Entity entity) {
        Entity walk = entity;
        for (int hops = 0; walk != null && hops < OWNER_CHAIN_HOPS; hops++) {
            if (walk instanceof Player player) {
                return player;
            }
            walk = ownerOf(walk);
        }
        return null;
    }

    /**
     * The player steering this entity: the player it is, or the one driving it — Unreal's
     * {@code FGameplayAbilityActorInfo::InitFromActor} walk, which stops at the first pawn and takes its controller.
     *
     * <p>Narrower than {@link #owningPlayer} on purpose: a tamed wolf is owned by a player (who may make its server
     * calls) but steered by its AI on the server, as Unreal's pawn with an AI controller has no player controller.
     */
    @Nullable
    public static Player controllingPlayer(Entity entity) {
        if (entity instanceof Player player) {
            return player;
        }
        return entity.getControllingPassenger() instanceof Player driver ? driver : null;
    }

    /**
     * Whether this copy of the entity is the one being steered — Unreal's
     * {@code FGameplayAbilityActorInfo::IsLocallyControlled}: a player's body is local where that player is, and a body
     * no player steers is local where its AI runs, the server.
     *
     * <p>A single-player world is a dedicated server with one local connection, not a listen server. Unreal's listen
     * server has one copy of the host's body; Minecraft's integrated server has its own copy and the client another, and
     * the player looks through the client's. Calling the server's copy local too would make both run what only the
     * steering copy may (the aiming ability, the camera, the input), which is why the movement layer already treats the
     * integrated server as remote.
     */
    public static boolean isLocallyControlled(Entity entity) {
        Player controller = controllingPlayer(entity);
        if (controller != null) {
            return controller.isLocalPlayer();
        }
        return !entity.level().isClientSide();
    }

    /** One hop up {@link #owningPlayer}'s chain. */
    @Nullable
    private static Entity ownerOf(Entity entity) {
        Entity driver = entity.getControllingPassenger();
        if (driver != null) {
            return driver;
        }
        if (entity instanceof OwnableEntity ownable) {
            return ownable.getOwner();
        }
        return entity instanceof Projectile projectile ? projectile.getOwner() : null;
    }

    /** This entity's runtime, or null when it carries nothing. */
    @Nullable
    public static ESEntityRuntime of(Entity entity) {
        ESLevelRuntime level = ESLevelRuntime.existing(entity.level());
        return level == null ? null : level.find(entity.getId());
    }

    @Nullable
    public static <T> T find(Entity entity, Class<T> type) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.find(type);
    }

    @Nullable
    public static <T extends ESComponent> T findCached(Entity entity, Class<T> type) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.findCached(type);
    }

    public static <T> List<T> findAll(Entity entity, Class<T> type, List<T> into) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? into : runtime.findAll(type, into);
    }

    @Nullable
    public static MovementComponent mover(Entity entity) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.mover();
    }

    @Nullable
    public static MovementComponent drivingMover(Entity entity) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.drivingMover();
    }

    @Nullable
    public static ControllerComponent drivingController(Entity entity) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.drivingController();
    }

    @Nullable
    public static PrefabInstance instance(Entity entity, String mountId) {
        ESEntityRuntime runtime = of(entity);
        return runtime == null ? null : runtime.instance(mountId);
    }

    // ---- from a script: across from an entity to its trees (doc 47) ----

    /**
     * The prefabs mounted on an entity, as their roots in mount order — the way in from anything the world nodes
     * found: an entity in a radius, under the crosshair, the nearest player. Get Mount Id says which mount a root is.
     *
     * @param entity whose
     * @param mount  a mount's id — {@code body}; empty for every one
     * @return the roots; none for an entity carrying no prefab, which is most entities and not a mistake
     */
    @ScriptCallable(name = "getEntityPrefabs", pure = true, category = "es_script")
    public static List<ESObject> prefabRoots(@ScriptPin(defaultToSelf = true) @Nullable Entity entity, String mount) {
        List<ESObject> roots = new ArrayList<>();
        ESEntityRuntime runtime = entity == null ? null : of(entity);
        if (runtime != null) {
            for (Map.Entry<String, PrefabInstance> entry : runtime.instances.entrySet()) {
                if (mount == null || mount.isEmpty() || mount.equals(entry.getKey())) {
                    roots.add(entry.getValue().root());
                }
            }
        }
        return roots;
    }

    /**
     * A component of a kind anywhere on an entity — every mount of it, a driving one first: the question "which one
     * describes this entity".
     *
     * @param entity whose
     * @param type   the kind, as the Add Component menu lists it; empty for any
     * @return the component, or nothing
     * @implNote Unreal's {@code GetComponentByClass} on the actor.
     */
    @Nullable
    @ScriptCallable(name = "findComponentOnEntity", pure = true, category = "es_script")
    public static ESComponent findComponentOfType(
            @ScriptPin(defaultToSelf = true) @Nullable Entity entity, @ScriptPin(kind = "component_type") String type) {
        ESEntityRuntime runtime = entity == null ? null : of(entity);
        // find, not findAll: the ranking (a driving mount first) lives in find. findAll's first is mount order, so an
        // observing prefab attached before the driving one would answer for the entity
        return runtime == null
                ? null
                : runtime.find(ESComponent.class, candidate -> ESComponents.isOfType(candidate, type));
    }

    /**
     * Every component of a kind on an entity, across its mounts.
     *
     * @param entity whose
     * @param type   the kind, as the Add Component menu lists it; empty for every component
     * @return the components
     * @implNote Unreal's {@code GetComponentsByClass} on the actor.
     */
    @ScriptCallable(name = "findComponentsOnEntity", pure = true, category = "es_script")
    public static List<ESComponent> findComponentsOfType(
            @ScriptPin(defaultToSelf = true) @Nullable Entity entity, @ScriptPin(kind = "component_type") String type) {
        List<ESComponent> found = new ArrayList<>();
        ESEntityRuntime runtime = entity == null ? null : of(entity);
        if (runtime != null) {
            for (ESComponent candidate : runtime.findAll(ESComponent.class, new ArrayList<>())) {
                if (ESComponents.isOfType(candidate, type)) {
                    found.add(candidate);
                }
            }
        }
        return found;
    }

    // ---- keeping the trees in step with what the entity declares ----

    /**
     * Brings the trees in line with what the entity declares, then ticks them.
     *
     * @return how many components were ticked, for {@code StudioProfiler}
     */
    int sync(ESMounts mounts) {
        if (reloads) {
            releaseForReload();
            if (entity.isRemoved()) {
                return 0; // by a listener told of the release
            }
        }
        List<ESMount> built = build(mounts, false);
        if (notInPlay) {
            built = endStandBy(mounts, built);
        }

        // before the pump, so a mount that arrived this tick is running by the end of it
        int shape = shapeEpoch(mounts);
        refreshWaves();
        int tickOrder = shape * 31 + wavesKey;
        if (ticking.isStale(tickOrder)) {
            rebuildTicking(mounts, tickOrder);
        }
        // the slots too: a new tree's Begin Play, below, may make remote calls, and they need slots. The refresh a
        // component's own table makes during the build (ScriptComponent.onEnable) comes before this runtime has
        // registered the tree
        numberSlots(mounts, shape);
        tellBuilt(built);
        // timers before any component: a callback sees the world as the components will. Our own order: Unreal ticks
        // its timer manager after the post-physics tick group, once the actors have ticked (UWorld::Tick)
        for (PrefabInstance tree : instances.values()) {
            tree.timers().tick(ESUpdateList.TICK_SECONDS);
        }
        // after the timers: a wait a new tree's Begin Play starts counts from the next tick, as Unreal's timer manager
        // never counts the frame a timer was set in (FTimerManager::Tick activates pending timers after it fires).
        // Every component's Begin Play before any script's, so a script reads its mover and bodies set up
        // (ESComponent#onBeginPlay)
        if (notInPlay) {
            notInPlay = false;
            beginPlayOfNewTrees(mounts);
        }
        int componentTicks = ticking.runTick();

        // after the pump: a component may add replicating components from its own tick
        numberSlots(mounts, shapeEpoch(mounts));
        if (resyncCooldown > 0) {
            resyncCooldown--;
        }
        noteStood();
        return componentTicks;
    }

    // ---- standing by: built, and not ticked yet ----

    /** Where its volumes were last put, by its tick or {@link #standBy}; null once they have left the level. */
    @Nullable
    private Vec3 stoodAt;

    private float stoodYaw;
    private float stoodPitch;

    private void noteStood() {
        stoodAt = entity.position();
        stoodYaw = entity.getYRot();
        stoodPitch = entity.getXRot();
    }

    /** Its level stopped tracking it, its volumes out of the world: put back once it is tracked again. */
    void leftLevel() {
        stoodAt = null;
    }

    /**
     * Whether its trees or its volumes are not what it declares and where it stands now: its mounts changed, its trees
     * dropped for a reload, or it was moved, since its last tick or {@link #standBy}. A few field reads: asked of every
     * carrying entity every tick.
     */
    boolean isBehind(ESMounts mounts) {
        return mounts != reconciled
                // by identity: a position is replaced, never changed
                || stoodAt != entity.position()
                || stoodYaw != entity.getYRot()
                || stoodPitch != entity.getXRot();
    }

    /** Whether nothing has been built for it since it was made, or dropped for a reload. */
    boolean isUnbuilt() {
        return reconciled == null;
    }

    /**
     * Builds what is not built, to stand by until the body ticks ({@link PrefabInstance#isStandingBy()}), and has every
     * volume and mover where the body stands. Nothing is ticked, begun or told.
     */
    void standBy(ESMounts mounts) {
        // noted first: one that throws is not tried again every tick, only once it is changed or moved
        noteStood();
        build(mounts, true);
        if (entity.isRemoved()) {
            return;
        }
        numberSlots(mounts, shapeEpoch(mounts));
        for (ColliderComponent volume : findAll(ColliderComponent.class, new ArrayList<>())) {
            volume.standInLevel();
        }
        for (MovementComponent mover : findAll(MovementComponent.class, new ArrayList<>())) {
            mover.standInLevel();
        }
        for (AbilitySystemComponent system : findAll(AbilitySystemComponent.class, new ArrayList<>(1))) {
            system.standInLevel();
        }
    }

    /** Builds the trees of a body in no level, to stand by with the state it was saved with ({@code readAside}). */
    void buildAside(ESMounts mounts) {
        build(mounts, true);
        numberSlots(mounts, shapeEpoch(mounts));
        MountStates.applyAside(entity, this);
    }

    /** Whether every mount that builds a tree has one: false while the prefab of one is missing. */
    public boolean isWhole(ESMounts mounts) {
        for (ESMount mount : mounts.mounts()) {
            if (!mounts.isReplaced(mount) && !instances.containsKey(mount.id())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether any of its trees stands by, or is to be built anew by the body's tick: what is addressed to them waits
     * for that tick.
     */
    public boolean isStandingBy() {
        if (reloads) {
            return true;
        }
        for (PrefabInstance tree : instanceTrees) {
            if (tree.isStandingBy()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The trees that stood by are as {@code built} as those just made: from here on told of, begun and saved.
     *
     * @return both, in mount order; null for none
     */
    @Nullable
    private List<ESMount> endStandBy(ESMounts mounts, @Nullable List<ESMount> built) {
        if (!isStandingBy()) {
            return built;
        }
        List<ESMount> all = new ArrayList<>(2);
        for (ESMount declared : mounts.mounts()) {
            PrefabInstance tree = instances.get(declared.id());
            ESMount mount = tree == null ? null : builtFrom.get(declared.id());
            if (mount != null && (tree.isStandingBy() || built != null && built.contains(mount))) {
                tree.endStandBy();
                all.add(mount);
            }
        }
        savesState();
        return all;
    }

    /** From now on the body saves what its trees hold, whatever kind of entity it is. */
    private void savesState() {
        if (!entity.level().isClientSide()) {
            entity.getData(ESAttachments.STATE);
        }
    }

    private void numberSlots(ESMounts mounts, int shape) {
        if (shape != builtShape) {
            builtShape = shape;
            rebuildSlots(mounts);
        }
    }

    /** Whether {@link #build} made a tree that may not have been put into play yet. */
    private boolean notInPlay;

    /**
     * Puts the trees built and not yet in play into play, together (as one actor's parts) and in declared mount order:
     * once their slots are numbered and the entity's listeners told they were built, after the timers and before any
     * component of any of them ticks, as Unreal's actor begins play before its components' tick functions are even
     * registered. So nothing a component raises in the first tick (a mover's landing, an input) reaches a script before
     * its Begin Play.
     */
    private void beginPlayOfNewTrees(ESMounts mounts) {
        List<PrefabInstance> fresh = new ArrayList<>(2);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance tree = instances.get(mount.id());
            if (tree != null && !tree.hasBegunPlay()) {
                fresh.add(tree);
            }
        }
        // one ended by a Begin Play is released as it goes, and what of it had not begun does not
        PrefabInstance.beginPlay(fresh);
    }

    /**
     * Builds the trees and the slots their state and calls are addressed by, now, for a spawn
     * ({@code StudioEntities.spawn}): a Begin Play run straight after (Unreal's runs inside {@code SpawnActor}) can
     * already send. Nothing is ticked.
     */
    void buildForSpawn(ESMounts mounts) {
        List<ESMount> built = endStandBy(mounts, build(mounts, false));
        numberSlots(mounts, shapeEpoch(mounts));
        tellBuilt(built);
    }

    /**
     * Mounts this client's Inspector changed ahead of the server, by id (doc 65 §10.18): trees are built for these
     * instead of the server's until the server says the same back ({@link #effective}).
     */
    private final Map<String, ESMount> ahead = new LinkedHashMap<>();

    /**
     * Builds for {@code mount} from now on, ahead of the server, which the caller tells; the server's echoes of earlier
     * ones ({@link MountOverrides#revision()}, a tick or two behind a drag) are not rebuilt for.
     *
     * @param asBuilt whether the tree already matches it (a value set in the Inspector on the tree first), so it is not
     *                built again
     */
    public void setAhead(ESMount mount, boolean asBuilt) {
        ahead.put(mount.id(), mount);
        if (asBuilt && instances.containsKey(mount.id())) {
            builtFrom.put(mount.id(), mount);
        }
    }

    /** Back to the server's word on that mount: what was set ahead was refused. */
    public void dropAhead(String mountId) {
        ahead.remove(mountId);
    }

    /** {@code declared}, or what this client set ahead of it while the server has said back only older revisions. */
    ESMount effective(ESMount declared) {
        ESMount mine = ahead.isEmpty() ? null : ahead.get(declared.id());
        if (mine == null) {
            return declared;
        }
        if (mine.prefab().equals(declared.prefab())
                && declared.overrides().revision() < mine.overrides().revision()) {
            return mine;
        }
        // said back, or changed since by something else: the server's word again
        ahead.remove(declared.id());
        return declared;
    }

    /** The mount under {@code mountId} as this side has it now — {@link #effective}; null when the body has none. */
    @Nullable
    public ESMount current(String mountId) {
        ESMount declared = IESEntity.of(entity).esMount(mountId);
        return declared == null ? null : effective(declared);
    }

    /** The mount the tree under {@code mountId} was built for, or taken as built for; null while it has none. */
    @Nullable
    public ESMount builtFor(String mountId) {
        return instances.containsKey(mountId) ? builtFrom.get(mountId) : null;
    }

    /**
     * One mount's components that replicate or save state, in slot order — what its part of the entity's save is
     * numbered by ({@link MountStates}); null while it has no tree, or one that only stands by, whose values are its
     * prefab's.
     */
    @Nullable
    public List<ESComponent> slotsOf(String mountId) {
        PrefabInstance tree = instances.get(mountId);
        return tree == null || tree.isStandingBy() ? null : slotsOf(tree);
    }

    /** The same of a tree that only stands by too, for giving it what was saved. */
    @Nullable
    List<ESComponent> slotsStandingBy(String mountId) {
        PrefabInstance tree = instances.get(mountId);
        return tree == null ? null : slotsOf(tree);
    }

    private static List<ESComponent> slotsOf(PrefabInstance tree) {
        List<ESComponent> slots = new ArrayList<>();
        collectSlots(tree.root(), slots);
        return slots;
    }

    /** {@link #waitsToBeBuilt(ESMounts)} of {@code entity} with what it declares, whether it has a runtime yet or not. */
    public static boolean waitsToBeBuilt(Entity entity) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null || mounts.isEmpty()) {
            return false;
        }
        ESEntityRuntime runtime = of(entity);
        return runtime == null || runtime.waitsToBeBuilt(mounts);
    }

    /**
     * Whether {@link #build} would make a tree now: a mount with none from its prefab, and not waiting to retry that
     * prefab. Asked by a frozen world, whose ticks do not run, of a body that arrived or was reloaded in it.
     */
    public boolean waitsToBeBuilt(ESMounts mounts) {
        if (reloads) {
            return true;
        }
        for (ESMount declared : mounts.mounts()) {
            ESMount mount = effective(declared);
            if (mount.buildsLike(builtFrom.get(mount.id()))) {
                continue;
            }
            Integer wait = retries.get(mount.id());
            if (wait == null || wait <= 0 || !mount.prefab().equals(failedFrom.get(mount.id()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a prefab just built here uses only later — the animations its abilities play, the effects their notifies
     * spawn — loaded in the background, once a session (doc 66 §5.3; each side's config can switch it off).
     */
    private void preloadLater(ResourceLocation prefab) {
        boolean client = entity.level().isClientSide();
        // not under the GameTest harness: its fixtures' libraries are written for the server thread alone
        if (!client && entity.getServer() instanceof GameTestServer) {
            return;
        }
        if (client ? ESClientConfig.preloadOnSpawn() : ESServerConfig.preloadOnSpawn()) {
            ESPreload.of(client).spawned(prefab);
        }
    }

    /**
     * The building half of {@link #sync}: trees made, repointed or dropped to match the mounts; nothing ticked.
     *
     * @param standBy whether what is made stands by for the body's tick
     * @return the mounts built, to be told once their slots are made ({@link #tellBuilt}); null for none
     */
    @Nullable
    private List<ESMount> build(ESMounts mounts, boolean standBy) {
        boolean treesChanged = removeMountsThatAreGone(mounts);
        if (entity.isRemoved()) {
            return null; // ended by whoever heard a mount released: every tree went with it, nothing is built for it
        }
        boolean flagsChanged = false;
        List<ESMount> built = null;

        for (ESMount declared : mounts.mounts()) {
            if (mounts.isReplaced(declared)) {
                continue;
            }
            ESMount mount = effective(declared);
            ESMount had = builtFrom.get(mount.id());
            if (mount.buildsLike(had)) {
                // the same tree, worn another way: which mount describes the entity may have moved
                if (mount.flags() != had.flags()) {
                    builtFrom.put(mount.id(), mount);
                    flagsChanged = true;
                }
                continue;
            }
            if (had != null) {
                // repointed at a different prefab, or its values changed
                release(mount.id(), EntityLifecycle.MountReleaseReason.REPLACED, EndPlayReason.DESTROYED);
                if (entity.isRemoved()) {
                    return null;
                }
                retries.remove(mount.id());
                treesChanged = true;
            }
            // both sides build the tree, each from its own library (the server's loads no client-only kind,
            // ESAssets.forServer): replicated state is addressed by slot, so they must agree what is in it
            Integer wait = retries.get(mount.id());
            if (wait != null && wait > 0 && mount.prefab().equals(failedFrom.get(mount.id()))) {
                retries.put(mount.id(), wait - 1);
                continue;
            }
            PrefabInstance tree = PrefabInstance.forEntity(entity, () -> controls(mount.id()))
                    .fittedToHost(() -> fitsHost(mount.id()))
                    .yielding(() -> yields(mount.id()))
                    // a scene's edit level tells the values changed on a tree apart from its prefab's (MountAuthoring)
                    .keepingTemplate(Sandboxes.is(entity.level().dimension(), SandboxPurpose.SCENE_EDIT))
                    .standingBy(standBy)
                    .instantiate(mount.prefab(), mount.overrides());
            if (tree == null) {
                retries.put(mount.id(), RETRY_TICKS);
                failedFrom.put(mount.id(), mount.prefab());
                continue;
            }
            retries.remove(mount.id());
            failedFrom.remove(mount.id());
            builtFrom.put(mount.id(), mount);
            preloadLater(mount.prefab());
            tree.setEntity(this);
            instances.put(mount.id(), tree);
            instancesChanged();
            treesChanged = true;
            notInPlay = true;
            if (!standBy) {
                savesState();
            }
            if (built == null) {
                built = new ArrayList<>(1);
            }
            built.add(mount);
        }

        // said outright, because a shape counter cannot see it: structureEpoch counts mutations of one tree, and two
        // prefabs built the same way reach the same number. A mount repointed at a prefab of the same shape would look
        // unchanged, and the ticking list would keep the destroyed tree's components, each told it is not running:
        // the entity silently stops
        if (treesChanged) {
            ticking.clear();
            builtShape = Integer.MIN_VALUE;
        }
        if (treesChanged || flagsChanged) {
            // a tree is enabled before it joins the entity, and has left it before it is disabled: its movers and the
            // watchers in other mounts never met
            for (MoverWatcher watcher : findAll(MoverWatcher.class, new ArrayList<>(1))) {
                watcher.moversChanged(null);
            }
            for (AnimationBlueprintComponent blueprint :
                    findAll(AnimationBlueprintComponent.class, new ArrayList<>(1))) {
                blueprint.gatherOverlaysAgain();
            }
            if (entity instanceof StudioEntity) {
                // its box is its trees' to decide — a mover came or went (StudioEntity.getDimensions)
                entity.refreshDimensions();
            }
        }
        return built;
    }

    /**
     * Tells the entity's listeners which mounts {@link #build} built: after the whole pass and the slots, so a listener
     * finds the entity's other mounts there too and a remote call into the new tree has its slot; before the new tree's
     * Begin Play, so a listener may set it up first, as a spawn's {@code beforeBeginPlay} does. By identity, as one told
     * before may have taken the next off.
     */
    private void tellBuilt(@Nullable List<ESMount> built) {
        if (built == null) {
            return;
        }
        for (ESMount mount : built) {
            PrefabInstance tree = instances.get(mount.id());
            if (tree != null && builtFrom.get(mount.id()) == mount && !entity.isRemoved()) {
                EntityLifecycle.mountBuilt(entity, mount, tree);
            }
        }
    }

    /**
     * The mount list this runtime last reconciled against, by identity. {@link ESMounts} is replaced wholesale on every
     * change and never mutated, so the same object means exactly the same mounts and the ordinary tick skips the
     * reconcile. That matters because reconciling copies the keys ({@code release} removes from {@code instances}
     * while it is being walked), an allocation per entity per tick for an event as rare as a mount coming off.
     */
    @Nullable
    private ESMounts reconciled;

    /** @return whether any tree was dropped — {@link #build} says why that is reported outright. */
    private boolean removeMountsThatAreGone(ESMounts mounts) {
        if (mounts == reconciled) {
            return false;
        }
        reconciled = mounts;
        boolean dropped = false;
        for (String id : instances.keySet().toArray(EMPTY_IDS)) {
            if (!mounts.builds(id)) {
                release(id, EntityLifecycle.MountReleaseReason.UNMOUNTED, EndPlayReason.DESTROYED);
                dropped = true;
            }
        }
        builtFrom.keySet().removeIf(id -> !mounts.builds(id));
        ahead.keySet().removeIf(id -> !mounts.builds(id));
        retries.keySet().removeIf(id -> !mounts.builds(id));
        failedFrom.keySet().removeIf(id -> !mounts.builds(id));
        return dropped;
    }

    private static final String[] EMPTY_IDS = new String[0];
    private static final PrefabInstance[] NO_TREES = new PrefabInstance[0];

    /**
     * A number that changes whenever any of this entity's trees changes shape, or the set of trees does; both
     * per-entity caches are rebuilt against it.
     *
     * <p>Rolling, not summed: a sum cannot tell "mount A left with an epoch of 5" from "mount B's grew by 5". Over the
     * mounts in declared order rather than the map, because it must mean the same on both sides, and map insertion
     * order does not (the sides build on different ticks and retry missing prefabs a different number of times).
     */
    private int shapeEpoch(@Nullable ESMounts mounts) {
        int rolling = 17;
        if (mounts != null) {
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance instance = instances.get(mount.id());
                // +1 so an unresolved mount (0) is distinguishable from a tree that has never changed
                rolling = rolling * 31 + (instance == null ? 0 : instance.root().structureEpoch() + 1);
            }
        }
        return rolling;
    }

    /**
     * The same number, for code outside this class caching an answer derived from the entity's shape
     * ({@code MovementComponent} memoises the components it samples each tick against it). Computed now rather than
     * taken from the last reconcile, because a component may add objects to its tree during the tick's pump;
     * recomputing is a field read per mount.
     *
     * <p>Two changes are invisible to it, and a consumer must cover them itself:
     *
     * <ul>
     *   <li>a mount repointed at a prefab of the same shape ({@code structureEpoch} counts one tree's mutations; this
     *       class covers its own caches with {@code treesChanged} in {@link #build}, which it can because it does the
     *       repointing);
     *   <li>a component switched off or on ({@code Set Component Enabled}): no structure changes, and {@link #find} only
     *       returns running components.
     * </ul>
     *
     * <p>Both are caught by one cheap check: keep a cached component only while it {@code isActive()}, and never cache an
     * absence. {@code MovementComponent.refreshWarpSources} is the worked example.
     */
    public int shapeEpoch() {
        return shapeEpoch(entity.getExistingDataOrNull(ESAttachments.MOUNTS));
    }

    /**
     * The components that tick, across every mount, sorted by
     * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType#tickOrder()}. One list, not one per tree,
     * because tick order spans mounts: a boss's mover must run before the blueprint on its wings reads it, and per-tree
     * lists would let attach order decide that, silently.
     */
    private final ESUpdateList ticking = new ESUpdateList(ESUpdateList.Phase.TICK);

    /** Declared mount order within a wave ({@link #refreshWaves}), so a tree is collected after what it is attached to. */
    private void rebuildTicking(ESMounts mounts, int shape) {
        ticking.begin(shape);
        for (int wave = 0; wave <= deepestWave; wave++) {
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance instance = instances.get(mount.id());
                if (instance != null && waveOf(instance) == wave) {
                    ticking.add(instance.root());
                }
            }
        }
        ticking.end();
    }

    // ---- trees attached to other trees run after them (doc 76 §10.3) ----

    /**
     * Each tree's wave, by its index in {@link #instanceTrees}: 0 for a tree with nothing attached to another mount,
     * otherwise one more than the deepest tree it is attached to. The frame pass and the tick go wave by wave, mount
     * order within one, so a weapon whose rig hangs from the body's hand evaluates after the body has: what it reads of
     * the body (its own rig root's place, the pose it follows) is this frame's. Unreal adds a tick prerequisite on the
     * attach parent for the same reason ({@code USceneComponent::AttachToComponent}).
     *
     * <p>Two trees each attached to the other (the weapon on the body's hand, the body's other hand target on the
     * weapon's foregrip) cannot both go second: they share a wave in mount order, the first reading the last frame's of
     * the second; a third attached to either (a scope on the weapon) still comes after both.
     */
    private int[] waves = new int[0];

    /** The deepest wave; 0 when no tree is attached to another, as on nearly every entity. */
    private int deepestWave;

    /** What {@link #waves} was worked out against: each tree's root, shape and attachments. */
    private int wavesKey = Integer.MIN_VALUE;

    /**
     * The trees and their waves as the frame pass under way runs them, fixed at its start: a component attaching
     * something mid-pass changes the next frame's order, not this one's, which would run a tree twice or not at all.
     */
    private PrefabInstance[] frameTrees = new PrefabInstance[0];

    private int[] frameWaves = new int[0];
    private int frameDeepest;

    /**
     * Whether some tree of this entity is attached to another, so the frame's worker halves of this entity have to run
     * one after another ({@code ESFrameDriver} keeps them on one thread, in order).
     */
    public boolean evaluatesInWaves() {
        refreshWaves();
        return deepestWave > 0;
    }

    /** Whether the last frame pass ran this entity's trees in waves: what its worker halves are to be kept in order by. */
    public boolean ranInWaves() {
        return frameDeepest > 0;
    }

    /**
     * Whether {@code first}'s frame work is done before {@code then}'s starts in the frame pass under way: both this
     * entity's, {@code then} in a later wave, and the waves run in order on one thread. Otherwise a pose of
     * {@code first}'s may be being written while {@code then} runs, and what reads it takes the last one on the game
     * thread instead.
     */
    public boolean evaluatesBefore(PrefabInstance first, PrefabInstance then) {
        return frameDeepest > 0
                && first.entity() == this
                && then.entity() == this
                && frameWaveOf(first) < frameWaveOf(then);
    }

    private int frameWaveOf(PrefabInstance tree) {
        PrefabInstance[] trees = frameTrees;
        int[] wave = frameWaves;
        for (int i = 0; i < trees.length && i < wave.length; i++) {
            if (trees[i] == tree) {
                return wave[i];
            }
        }
        return 0;
    }

    /** Fixes this frame's order: {@link #frameTrees}. */
    private void beginFrameWaves() {
        refreshWaves();
        frameTrees = instanceTrees;
        frameWaves = waves;
        frameDeepest = deepestWave;
    }

    private int waveOf(PrefabInstance tree) {
        PrefabInstance[] trees = instanceTrees;
        for (int i = 0; i < trees.length; i++) {
            if (trees[i] == tree) {
                return waves[i];
            }
        }
        return 0;
    }

    /** A field read per tree when nothing changed: asked every frame. The walk is only for a change. */
    private void refreshWaves() {
        PrefabInstance[] trees = instanceTrees;
        int key = 17;
        for (PrefabInstance tree : trees) {
            ESObject root = tree.root();
            key = key * 31 + System.identityHashCode(root);
            key = key * 31 + root.structureEpoch();
            key = key * 31 + root.attachEpoch();
        }
        if (key == wavesKey && waves.length == trees.length) {
            return;
        }
        wavesKey = key;
        int count = trees.length;
        boolean[][] attachedTo = new boolean[count][count];
        boolean any = false;
        for (int i = 0; i < count; i++) {
            any |= collectAttachedTo(trees[i].root(), i, attachedTo[i]);
        }
        int[] wave = any ? wavesOf(attachedTo) : new int[count];
        int deepest = 0;
        for (int each : wave) {
            deepest = Math.max(deepest, each);
        }
        waves = wave;
        deepestWave = deepest;
    }

    /**
     * Each tree's wave: one past the deepest of the trees it is attached to. Trees attached to each other both ways, at
     * any distance, share a wave; anything attached to one of them comes after all of them.
     *
     * @param attachedTo {@code [i][j]}: some object of tree i is attached to an object of tree j
     */
    public static int[] wavesOf(boolean[][] attachedTo) {
        int count = attachedTo.length;
        boolean[][] reach = new boolean[count][];
        for (int i = 0; i < count; i++) {
            reach[i] = attachedTo[i].clone();
        }
        for (int k = 0; k < count; k++) {
            for (int i = 0; i < count; i++) {
                if (reach[i][k]) {
                    for (int j = 0; j < count; j++) {
                        reach[i][j] |= reach[k][j];
                    }
                }
            }
        }
        // the groups that reach each other, joined, leave no loop: waves stay under the count, so this settles
        int[] wave = new int[count];
        boolean grew = true;
        while (grew) {
            grew = false;
            for (int i = 0; i < count; i++) {
                for (int j = 0; j < count; j++) {
                    int least = reach[i][j] && reach[j][i] ? wave[j] : attachedTo[i][j] ? wave[j] + 1 : 0;
                    if (wave[i] < least) {
                        wave[i] = least;
                        grew = true;
                    }
                }
            }
        }
        return wave;
    }

    private boolean collectAttachedTo(ESObject object, int self, boolean[] into) {
        boolean any = false;
        String mount = object.attachedMount();
        if (!mount.isEmpty()) {
            String[] ids = instanceIds;
            for (int j = 0; j < ids.length; j++) {
                if (j != self && ids[j].equals(mount)) {
                    into[j] = true;
                    any = true;
                }
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            any |= collectAttachedTo(children.get(i), self, into);
        }
        return any;
    }

    /**
     * Drops one tree, telling it first. Every removal path goes through here. Its entity's listeners hear of it (doc 90)
     * once it is out of the entity and before it is destroyed: still running, and told once — a listener that ends the
     * entity there releases the rest, not this one again.
     *
     * @param treeReason why the tree itself ends, which its own listeners and components hear
     */
    private void release(String mountId, EntityLifecycle.MountReleaseReason reason, EndPlayReason treeReason) {
        PrefabInstance instance = instances.remove(mountId);
        ESMount builtAs = builtFrom.remove(mountId);
        if (instance != null) {
            instancesChanged();
            if (!instance.isStandingBy()) {
                // nobody was told of one that was only standing by
                EntityLifecycle.mountReleased(entity, mountId, builtAs, instance, reason);
            }
            instance.destroy(treeReason);
        }
    }

    private void instancesChanged() {
        instanceIds = instances.keySet().toArray(EMPTY_IDS);
        instanceTrees = instances.values().toArray(NO_TREES);
        wavesKey = Integer.MIN_VALUE;
        treesRebuilt++;
    }

    private boolean releasingAll;

    /**
     * Whether every tree is being dropped at once ({@link #releaseAll}, a reload), in no particular order: a component
     * of one leaving need not undo what it did to another, which goes too.
     */
    public boolean isReleasingAll() {
        return releasingAll;
    }

    /** Everything this entity was carrying, dropped as it left play — despawn, or the level going away — and why. */
    void releaseAll(EndPlayReason entityEnded) {
        holdState();
        releaseTrees(EntityLifecycle.MountReleaseReason.ENTITY_ENDED, entityEnded);
    }

    /** The same, its last mount taken off, which ends the runtime without the entity ending. */
    void releaseUnmounted() {
        holdState();
        releaseTrees(EntityLifecycle.MountReleaseReason.UNMOUNTED, EndPlayReason.DESTROYED);
    }

    private void holdState() {
        if (!entity.level().isClientSide()) {
            // the body may still be saved, or copied onto a respawn, once its trees are gone
            MountStates.holdAsTheyAre(entity, this);
        }
    }

    /**
     * Drops every tree for the next tick to rebuild from the library's prefab: a reload. Unlike {@link #releaseAll}
     * their state is not held: put back on the new trees it would stand over the prefab's values, and a prefab saved
     * while it is simulated would show no change (doc 63 §5.5).
     */
    void releaseForReload() {
        releaseTrees(EntityLifecycle.MountReleaseReason.RELOADED, EndPlayReason.REPLACED);
    }

    /** {@link #reloadAtNextTick} asked, and not done yet. */
    private boolean reloads;

    /**
     * {@link #releaseForReload} at the start of the body's next tick, which builds the new trees too: until then the
     * old ones are drawn, and what is addressed to them waits for the new ones ({@link #isStandingBy()}).
     */
    public void reloadAtNextTick() {
        reloads = true;
    }

    boolean isToReload() {
        return reloads;
    }

    private void releaseTrees(EntityLifecycle.MountReleaseReason reason, EndPlayReason treeReason) {
        reloads = false;
        // a listener may end the entity in the middle of a reload, which comes back in here
        boolean outer = releasingAll;
        releasingAll = true;
        try {
            for (String id : instances.keySet().toArray(EMPTY_IDS)) {
                release(id, reason, treeReason);
            }
        } finally {
            releasingAll = outer;
        }
        retries.clear();
        failedFrom.clear();
        ticking.clear();
        replicating = List.of();
        rpcSlots = List.of();
        rpcKeys = new int[0];
        builtShape = Integer.MIN_VALUE;
        rpcBuiltShape = Integer.MIN_VALUE;
        // or a runtime that is re-used after being emptied would skip the reconcile that rebuilds it
        reconciled = null;
    }

    /**
     * Whether the mount named {@code mountId} lets its tree write to the entity. Read live, every time a component asks
     * (hence the supplier {@link PrefabInstance} takes): flags can change without the prefab changing, and
     * {@link #build} rebuilds a tree only when the prefab does, so a value frozen at build time would go stale. See
     * {@code MovementComponent.refreshOwnership} for what that cost.
     */
    private boolean controls(String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts != null && mounts.drives(mounts.find(mountId));
    }

    /** As above, for {@link ESMountFlags#FIT_HOST} — read live for the same reason. */
    private boolean fitsHost(String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount mount = mounts == null ? null : mounts.find(mountId);
        return mount != null && mount.fitsHost();
    }

    /** As above, for {@link ESMounts#yields}. */
    private boolean yields(String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount mount = mounts == null ? null : mounts.find(mountId);
        return mount != null && mounts.yields(mount);
    }

    // ---- replication slots: entity-wide, because a slot number spans every mount ----

    /**
     * The replicating components of every tree, in slot order, rebuilt only when the shape changes. Trees are dozens of
     * objects of which two replicate anything; deriving this every tick measured 2.26 µs per entity (3.9 ms of server
     * tick at 1,700 entities).
     *
     * <p>Built in mount order, which makes it the slot order: this list is the addressing scheme {@link ESStateWire}
     * writes against. It spans every mount on purpose — a slot addresses a component of the entity, not of one tree.
     */
    private List<ESComponent> replicating = List.of();

    /** The {@link #shapeEpoch} the slot list was built against. */
    private int builtShape = Integer.MIN_VALUE;

    /**
     * A fingerprint of the slot list's component types, in slot order, so two sides that disagree about the tree do not
     * exchange deltas. A slot is a position, and the sides may differ for a tick (a mount arrives on one first, a
     * component adds objects from its own tick), when the server's slot 0 and the client's can be different components.
     * The frame length protects the slots after a bad one, but not a mask read against the wrong schema. A full
     * snapshot carries a per-slot schema digest; a delta carries this, two bytes for the whole entity.
     *
     * <p>Built from {@code type()}, not a counter of local mutations, so it means the same on both sides (the server
     * retries a prefab the client already has, and counters would diverge for ever). Not from
     * {@code ESComponentType.localIndex()} either: faster, but a registration-order slot that agrees only while both
     * ends register the same types in the same order — and the multi-client suite passes against that mutation, so no
     * test would catch it.
     */
    private short shapeHash;

    /**
     * One field mask per slot, server side, sized with the slot list rather than allocated per publish: "which fields
     * changed" is computed for every entity that declared a change, every tick it declares one.
     */
    private long[] masks = new long[0];

    /** The owner-only half of {@link #masks} — see {@code ESStateField.OWNER}. */
    private long[] ownerMasks = new long[0];

    /** Whether any slot declares an owner-only field, so an entity with none never asks who owns it. */
    private boolean hasOwnerFields;

    /**
     * The player whose client last received this entity's owner-only fields — server side. A new
     * owner has been told none of them, so a change of hands resends them whole.
     */
    @Nullable
    private UUID stateOwner;

    public short shapeHash() {
        return shapeHash;
    }

    /**
     * The components that declare remote calls, tree order across every mount. Rebuilt with the state slots, and by
     * {@link #refreshRpcSlots} when a component's table changes without the tree changing.
     */
    private List<ESComponent> rpcSlots = List.of();

    /**
     * What a remote call names each of {@link #rpcSlots} by, parallel to it: its mount and prefab, its type and calls,
     * and which of how many such in its tree it is. Nothing of the entity's other mounts, whose trees the two sides
     * build and drop ticks apart. How many, as "the second" of a tree that gained one on one side may be another.
     */
    private int[] rpcKeys = new int[0];

    public List<ESComponent> rpcSlots() {
        return rpcSlots;
    }

    /** What a remote call names the component in {@code slot} by. */
    public int rpcKey(int slot) {
        return rpcKeys[slot];
    }

    /** The component a remote call names by {@code key}, or null when this side has none. */
    @Nullable
    public ESComponent rpcComponent(int key) {
        for (int i = 0; i < rpcKeys.length; i++) {
            if (rpcKeys[i] == key) {
                return rpcSlots.get(i);
            }
        }
        return null;
    }

    /**
     * Whether its mounts changed since its trees were last matched to them: a tree a remote call names may be built, or
     * replaced, by the body's next tick.
     */
    public boolean isBehindItsMounts() {
        return entity.getExistingDataOrNull(ESAttachments.MOUNTS) != reconciled;
    }

    /** The rpc slot of a component on this entity, or -1 when it has none. */
    public int rpcSlotOf(ESComponent component) {
        for (int i = 0; i < rpcSlots.size(); i++) {
            if (rpcSlots.get(i) == component) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Rebuilds the rpc slots now. A component whose calls come from data — a script whose asset
     * resolved a tick after the tree was built — calls this through
     * {@code ESObject.noteShapeChanged}, which also bumps the structure epoch so the next sync
     * agrees with it.
     */
    public void refreshRpcSlots() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts != null) {
            rebuildRpcSlots(mounts);
        }
    }

    /**
     * {@link #refreshRpcSlots} when the trees changed shape since the slots were last built: for a Begin Play between
     * the tick's rebuilds (a branch moved in mid-tick, a component added before its tree begins), whose remote calls
     * need a slot now. The whole slot tables still follow at the tick's next rebuild.
     */
    public void refreshRpcSlotsIfReshaped() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        int shape = shapeEpoch(mounts);
        if (mounts != null && shape != builtShape && shape != rpcBuiltShape) {
            rebuildRpcSlots(mounts);
            rpcBuiltShape = shape;
        }
    }

    /** The shape {@link #refreshRpcSlotsIfReshaped} last numbered the rpc slots by, between two whole rebuilds. */
    private int rpcBuiltShape = Integer.MIN_VALUE;

    private void rebuildRpcSlots(ESMounts mounts) {
        List<ESComponent> slots = new ArrayList<>(2);
        IntArrayList keys = new IntArrayList(2);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = instances.get(mount.id());
            if (instance != null) {
                int first = slots.size();
                collectRpcSlots(instance.root(), slots);
                addRpcKeys(builtFrom.get(mount.id()), slots.subList(first, slots.size()), keys);
            }
        }
        rpcSlots = slots.isEmpty() ? List.of() : slots;
        rpcKeys = keys.toIntArray();
    }

    /** The {@link #rpcKeys} of one tree's components. Mixed at every step: names one letter apart hash one apart. */
    private static void addRpcKeys(ESMount mount, List<ESComponent> slots, IntArrayList into) {
        int tree = HashCommon.mix(
                HashCommon.mix(mount.id().hashCode()) ^ mount.prefab().hashCode());
        int[] kinds = new int[slots.size()];
        for (int i = 0; i < kinds.length; i++) {
            ESComponent component = slots.get(i);
            kinds[i] = HashCommon.mix(HashCommon.mix(tree ^ component.type().hashCode())
                    ^ component.rpcSchema().digest());
        }
        for (int i = 0; i < kinds.length; i++) {
            int which = 0;
            int howMany = 0;
            for (int j = 0; j < kinds.length; j++) {
                if (kinds[j] == kinds[i]) {
                    howMany++;
                    if (j < i) {
                        which++;
                    }
                }
            }
            into.add(HashCommon.mix(HashCommon.mix(kinds[i] ^ which) ^ howMany));
        }
    }

    private static void collectRpcSlots(ESObject object, List<ESComponent> into) {
        if (!object.hasComponentsInSubtree()) {
            return; // a skeleton's joints, mostly
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i).hasRpcs()) {
                into.add(components.get(i));
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collectRpcSlots(children.get(i), into);
        }
    }

    public List<ESComponent> replicating() {
        return replicating;
    }

    /** Scratch parallel to {@link #replicating()}. The caller fills it and reads it back. */
    public long[] masks() {
        return masks;
    }

    /** The owner-only scratch, parallel to {@link #masks()}. */
    public long[] ownerMasks() {
        return ownerMasks;
    }

    public boolean hasOwnerFields() {
        return hasOwnerFields;
    }

    @Nullable
    public UUID stateOwner() {
        return stateOwner;
    }

    public void stateOwner(@Nullable UUID owner) {
        stateOwner = owner;
    }

    /**
     * Whether any component on any of these trees has declared a change. A plain loop over the slot list, with no mount
     * lookup or allocation: it runs for every carrying entity every server tick, and resolving the mounts instead
     * measured 3 µs per entity, most of what change detection saves.
     */
    public boolean anyStateDirty() {
        for (int i = 0; i < replicating.size(); i++) {
            if (replicating.get(i).isStateDirty()) {
                return true;
            }
        }
        return false;
    }

    /** Re-derives the slot list. Called only when the shape changed. */
    private void rebuildSlots(ESMounts mounts) {
        List<ESComponent> slots = new ArrayList<>(2);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = instances.get(mount.id());
            if (instance != null) {
                collectSlots(instance.root(), slots);
            }
        }
        replicating = slots.isEmpty() ? List.of() : slots;
        if (masks.length != replicating.size()) {
            masks = new long[replicating.size()];
            ownerMasks = new long[replicating.size()];
        }
        boolean owned = false;
        for (int i = 0; i < replicating.size(); i++) {
            owned |= replicating.get(i).stateSchema().ownerMask() != 0L;
        }
        hasOwnerFields = owned;
        // a rebuilt tree is a fresh set of shadows, all of which the owner is told again
        stateOwner = null;
        int rolling = 17;
        for (int i = 0; i < replicating.size(); i++) {
            rolling = rolling * 31 + replicating.get(i).type().hashCode();
        }
        short shape = (short) (rolling ^ (rolling >>> 16));
        resyncAsked &= shape == shapeHash;
        shapeHash = shape;
        rebuildRpcSlots(mounts);
    }

    /**
     * Every component of a whole tree, nested prefabs included, that replicates or saves state, and before each
     * object's components the object's own state when it replicates ({@link ESObject#replicatedState()}). Saving alone
     * counts: a slot is also what the entity's save is keyed by, and a rigid body's place is saved but never sent (doc
     * 56 §21.7). Both sides walk the same tree the same way, so they agree on the slots.
     */
    private static void collectSlots(ESObject object, List<ESComponent> into) {
        ESComponent own = object.replicatedState();
        if (own != null) {
            into.add(own);
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i).replicatesState() || components.get(i).persistsState()) {
                into.add(components.get(i));
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collectSlots(children.get(i), into);
        }
    }

    // ---- incoming state, client side ----

    /**
     * Messages that arrived for this entity and are not applied yet, client side. Held rather than applied on arrival,
     * which is what spares a delta channel a round trip on every join: packets are handled before the entity tick, and
     * the tree a message addresses is built by that tick. Applied straight after {@link #sync} in the same client tick,
     * so no latency; the queue is normally one entry long. Kept in order, because a delta means something only after
     * the ones before it.
     */
    @Nullable
    private ArrayDeque<Held> inbox;

    /** A message waiting, and the server frame it is true at ({@code ProxyTimeline.NONE} when it came with none). */
    public record Held(long frame, byte[] message) {}

    /** Ticks before this copy may ask the server for its whole state again. */
    private int resyncCooldown;

    /**
     * Whether this copy has asked with the trees it has. The same ones would take the reply no better (an entity whose
     * prefab this client lacks would ask once a second for ever); others are worth asking again with.
     */
    private boolean resyncAsked;

    /** Whether something came that its trees could not take, not asked about yet. */
    private boolean stuck;

    /** Whether it has missed state its trees would have taken, which nothing will mention again until it changes. */
    private boolean behind;

    /** Holds a message that came with no frame — a test's. */
    public void receive(byte[] message) {
        receive(ProxyTimeline.NONE, message);
    }

    public void receive(long frame, byte[] message) {
        if (inbox == null) {
            inbox = new ArrayDeque<>(2);
        }
        if (inbox.size() >= MAX_INBOX) {
            // the oldest is as a rule the full state, and the differences after it apply cleanly without it
            inbox.pollFirst();
            behind = true;
        }
        inbox.addLast(new Held(frame, message));
    }

    @Nullable
    public Held pollMessage() {
        return inbox == null ? null : inbox.pollFirst();
    }

    public boolean hasPendingMessages() {
        return inbox != null && !inbox.isEmpty();
    }

    /** Notes that this copy has missed state its trees would have taken. */
    public void missedState() {
        behind = true;
    }

    /** Notes that this copy's trees could not take what it was sent. */
    public void couldNotApply() {
        stuck = true;
    }

    /** Whether it has a use for the whole state; until {@link #requestResync} lets it ask. */
    public boolean wantsResync() {
        return stuck || isBehind();
    }

    private boolean isBehind() {
        return behind && !replicating.isEmpty();
    }

    /**
     * Whether this copy may ask for a full snapshot now, starting the cooldown if it may. One that is behind may ask
     * though its trees are those it last asked with: they are fine, and it has a real use for the reply.
     */
    public boolean requestResync() {
        if (resyncCooldown > 0 || resyncAsked && !isBehind()) {
            return false;
        }
        behind = false;
        stuck = false;
        resyncAsked = true;
        resyncCooldown = RESYNC_COOLDOWN_TICKS;
        return true;
    }

    // ---- drawing ----

    /**
     * When any of these trees was last drawn, on the game's clock ({@code Util.getNanos()}, the frame pass's); 0 if
     * never. The one thing a test
     * can ask that only the renderer answers: position, velocity and pose are all true of an entity nobody is looking
     * at, so a check built on them passes over a screenshot of an empty field.
     */
    private long lastDrawnNanos;

    /**
     * How big this entity was on screen the last time something drew it — see
     * {@link com.lowdragmc.entitystudio.runtime.animation.ESScreenProjection}. Written by the renderer and taken (read
     * and cleared) by the frame driver, so an entity no longer drawn stops reporting its old size and keeping its full
     * update rate.
     *
     * <p>Measured at draw time, not in the driver: the driver runs at {@code RenderFrameEvent.Pre}, before
     * {@code Camera.setup}, so it would read the previous frame's camera. The renderer has a set-up camera, and the
     * signal is then exactly as old as {@link #lastDrawnNanos}.
     */
    private float pendingScreenRadiusSquared;

    /**
     * How often this entity's animation may skip a frame, one per entity, shared by every mount. The id staggers it:
     * without that a crowd would evaluate on the same frame and the saving would arrive as a spike every N frames.
     */
    private final ESUpdateRate updateRate;

    public ESUpdateRate updateRate() {
        return updateRate;
    }

    /** @param screenRadiusSquared how big it was drawn — {@code ESScreenProjection.radiusSquared} */
    public void noteDrawn(float screenRadiusSquared) {
        lastDrawnNanos = Util.getNanos();
        // max: an entity wearing four prefabs is drawn four times, and the biggest is what a player sees detail in
        if (screenRadiusSquared > pendingScreenRadiusSquared) {
            pendingScreenRadiusSquared = screenRadiusSquared;
        }
    }

    /** The largest size reported since the last call, and clears it. */
    public float takeScreenRadiusSquared() {
        float size = pendingScreenRadiusSquared;
        pendingScreenRadiusSquared = 0f;
        return size;
    }

    /**
     * The frame this entity's trees were last advanced on, or -1: what makes "once per frame" structural. The renderer's
     * hook fires more than once a frame (the inventory doll), and before this stamp a player looking at their inventory
     * advanced their playhead twice, unnoticed because each component measured "since I last ran" and got about 0 the
     * second time.
     */
    private int lastFrameAdvanced = -1;

    /**
     * Whether {@link #lastFrameAdvanced} was advanced seen. False means its WHEN_DRAWN components were skipped, which
     * the renderer still owes if it draws the entity in that frame.
     */
    private boolean lastFrameSeen;

    /**
     * Advances every mount by one rendered frame, at most once per frame. Client only.
     *
     * <p>Two callers: {@code ESFrameDriver}, for every tracked entity before the frame is drawn, and the renderer, for
     * the entity it is about to draw. Asked again in a frame already advanced seen, or asked unseen, it does nothing.
     * Asked seen in a frame the driver advanced unseen (the entity is coming into view), it runs only what that pass
     * skipped, inline, so the first frame it is drawn shows its current pose rather than the one it froze at, or the
     * bind pose if nothing had built its animator yet. A frame already finished ({@link #afterFrame}) is not reopened.
     *
     * <p>Per mount, unlike {@link #sync}'s single list spanning mounts (a boss's mover before its wings' blueprint):
     * nothing has needed that of the frame pass, and a merged list would have to be rebuilt against the shape hash for
     * a pass that runs three times as often. {@code ESComponentType.frameOrder()} is honoured within each mount; making
     * it span them is a change to this method alone. The mounts go in {@link #waves}: a tree attached to another after
     * it.
     *
     * @param frameId   monotonic, from {@code ESFrameDriver}
     * @param ownerSeen whether this entity was drawn recently — see {@code ESComponentType.FrameVisibility}
     */
    public int updateFrame(int frameId, float deltaSeconds, boolean ownerSeen) {
        return updateFrame(frameId, deltaSeconds, ownerSeen, null);
    }

    /**
     * @param workers where the worker halves go, or null to run them inline — see
     *                {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponent#evaluateFrame()}. Ignored by the
     *                catch-up, which always runs inline because its caller draws next
     */
    public int updateFrame(int frameId, float deltaSeconds, boolean ownerSeen, @Nullable List<ESComponent> workers) {
        if (frameId == lastFrameAdvanced) {
            return ownerSeen && !lastFrameSeen && frameId != lastFrameFinished
                    ? updateFrameSkippedUnseen(frameId, deltaSeconds)
                    : 0;
        }
        lastFrameAdvanced = frameId;
        lastFrameSeen = ownerSeen;
        // once per entity per frame, before any mount reads it: the rate is the entity's, so two mounts on one boss
        // cannot evaluate on different frames
        updateRate.advance(frameId, deltaSeconds, ownerSeen, takeScreenRadiusSquared());
        beginFrameWaves();
        PrefabInstance[] trees = frameTrees;
        int[] inWave = frameWaves;
        int ran = 0;
        for (int wave = 0; wave <= frameDeepest; wave++) {
            for (int i = 0; i < trees.length; i++) {
                if (inWave[i] == wave) {
                    ran += trees[i].updateFrame(deltaSeconds, ownerSeen, workers);
                }
            }
        }
        return ran;
    }

    /**
     * The renderer's catch-up: the WHEN_DRAWN components the unseen pass skipped, on a rate re-decided as the full frame
     * the unseen-to-seen edge forces. The stamp stays, so {@link #afterFrame} still ends this frame once, for both
     * halves. Callers have joined the frame's workers before drawing, so running inline here races nothing.
     */
    private int updateFrameSkippedUnseen(int frameId, float deltaSeconds) {
        lastFrameSeen = true;
        updateRate.drawnAfterAll(frameId, deltaSeconds);
        beginFrameWaves();
        PrefabInstance[] trees = frameTrees;
        int[] inWave = frameWaves;
        int ran = 0;
        for (int wave = 0; wave <= frameDeepest; wave++) {
            for (int i = 0; i < trees.length; i++) {
                if (inWave[i] == wave) {
                    ran += trees[i].updateFrameSkippedUnseen(deltaSeconds);
                }
            }
        }
        return ran;
    }

    /** The frame {@link #afterFrame} last finished, so the driver's backstop cannot finish one twice. */
    private int lastFrameFinished = -1;

    /**
     * Ends a frame {@link #updateFrame} began: every mount's {@link PrefabInstance#afterFrame}, once, after the driver
     * has joined the workers. Idempotent per frame, and a no-op for a frame this entity was not advanced in: the driver
     * calls it at the end of the frame and again at the top of the next as a backstop, and an entity that appeared
     * between the two must not have its first frame finished before it began.
     */
    public void afterFrame(int frameId, float deltaSeconds) {
        if (frameId != lastFrameAdvanced || frameId == lastFrameFinished) {
            return;
        }
        lastFrameFinished = frameId;
        for (PrefabInstance instance : instances.values()) {
            instance.afterFrame(deltaSeconds);
        }
    }

    public long lastDrawnNanos() {
        return lastDrawnNanos;
    }

    private float drawnReach = Float.POSITIVE_INFINITY;

    /** How far what these trees draw went from the entity when it was last measured, in blocks; infinite before that. */
    public float drawnReach() {
        return drawnReach;
    }

    public void setDrawnReach(float reach) {
        drawnReach = reach;
    }

    /**
     * How recently something must have been drawn to count as on screen. A window, not "drawn last frame", because the
     * answer is written during the previous frame's render and frames vary in length; Unreal's
     * {@code bRecentlyRendered} works the same way.
     */
    public static final long SEEN_WINDOW_NANOS = 200_000_000L;

    /**
     * Whether anything has drawn this entity recently, the question the frame pass is gated on. False for the local
     * player in first person, whom Minecraft never draws: anything that must keep running for the person holding the
     * mouse cannot be built on a frame.
     */
    public boolean drawnRecently() {
        return Util.getNanos() - lastDrawnNanos < SEEN_WINDOW_NANOS;
    }
}
