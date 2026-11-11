package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>One entity's trees.</b> The layer between a level and a single prefab tree.
 *
 * <p>An entity may carry several prefabs at once — a boss, and a pair of wings, and a status
 * effect's aura — and <b>they are not isolated from one another</b>. The wings have to read the
 * boss's mover to blend at its real speed. This class is that channel, and it is the only one:
 *
 * <pre>
 * owner().getComponentInChildren(T)   "what is in MY asset"    — one tree, nested prefabs included
 * tree().entity().find(T)             "what is on this ENTITY" — every mount, CONTROL first
 * tree().host()                       the Minecraft entity itself
 * </pre>
 *
 * <p>Those are three different questions and they now have three different calls. They used to have
 * one — a static that walked every object of every tree and answered whichever it met first, so
 * "the mover of this entity" and "the mover of this asset" were the same query with different luck.
 *
 * <p><b>Driven by the tick, never by the draw.</b> An earlier version of this was client-only and
 * reached only from a renderer, which meant an entity that had never been on screen had no tree, no
 * components and no animation state at all — and one that walked out of view stopped advancing, so
 * its playheads and state machines silently froze until it came back.
 *
 * <p>Off to the side rather than on the entity, because {@code Entity} is a class we do not own and
 * a field on it would exist for every entity in the world to serve the few that carry anything.
 */
public final class ESEntityRuntime {

    /**
     * How many unapplied messages one entity may hold before the oldest is dropped.
     *
     * <p>The queue exists to bridge the gap between a message arriving and this side's tree being
     * built, which is a tick or two. Anything longer is a tree that is not coming — an asset this
     * side does not have — and holding a growing pile of deltas for it would be a leak that looks
     * like a memory bug rather than the missing prefab it is.
     */
    private static final int MAX_INBOX = 8;

    /** Ticks between one entity's requests for its whole state, so a stuck copy is not a flood. */
    private static final int RESYNC_COOLDOWN_TICKS = 20;

    /** A prefab this side does not have is a permanent condition; retrying every tick re-reads the library. */
    private static final int RETRY_TICKS = 60;

    /** How far {@link #owningPlayer} walks before it gives up; see there for why there is a cap. */
    private static final int OWNER_CHAIN_HOPS = 8;

    /**
     * Only components that are actually running count as an answer.
     *
     * <p>Not a filter applied to the result — a filter the search itself obeys, or a switched-off
     * component early in document order would make the whole tree look empty. {@code find} is
     * generic over any type, including interfaces nothing implements as a component, so anything
     * that is not one is simply taken at face value.
     */
    private static final java.util.function.Predicate<Object> RUNNING =
            found -> !(found instanceof ESComponent component) || component.isActive();

    private final Entity entity;
    /** mount id -> its live tree, in mount order. */
    private final Map<String, PrefabInstance> instances = new LinkedHashMap<>();
    /**
     * {@link #instances}' ids and trees in its order, made again as it changes: for who drives the body, asked several
     * times a tick, to walk by index — a walk of the map makes an iterator every time.
     */
    private String[] instanceIds = EMPTY_IDS;
    private PrefabInstance[] instanceTrees = NO_TREES;
    /** mount id -> the prefab reference its tree was built from, so a repointed mount is noticed. */
    private final Map<String, ResourceLocation> builtFrom = new LinkedHashMap<>();
    /** Ids whose prefab did not resolve, and how many ticks until the next attempt. */
    private final Map<String, Integer> retries = new LinkedHashMap<>();
    /**
     * And which prefab it was that did not: the wait is for that one. A mount repointed at another is built at once
     * — or a prefab named wrongly and then rightly stayed missing for the rest of the wait, on whichever side had
     * tried first (2026-10-03: {@code es_spider} mounted a prefab called {@code clear}, and the next scenario's mount
     * reached the server and not its client).
     */
    private final Map<String, ResourceLocation> failedFrom = new LinkedHashMap<>();

    ESEntityRuntime(Entity entity) {
        this.entity = entity;
        // here rather than at the field, because a field initialiser runs before the constructor
        // body and would read the entity this line is still assigning
        this.updateRate = new com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate(entity.getId());
    }

    public Entity entity() {
        return entity;
    }

    // ---- lookups across every mount ----

    /**
     * A component of {@code type} on any of this entity's trees, <b>driving trees first</b>.
     *
     * <p>Two prefabs on one entity can both carry the same kind of component, and the one attached
     * with {@code ESMountFlags.CONTROL} is the one describing the entity rather than describing
     * itself. Within a rank it is mount order, so the answer is a property of what was attached
     * rather than of iteration.
     *
     * <p>⚠️ <b>The filter is inside the walk, not after it.</b> This returns the first component of
     * the type that is actually running; asking afterwards would let one switched-off component
     * sitting early in document order make a whole prefab look as if it carried none — and what a
     * caller does with "none" is hand the body back to vanilla.
     *
     * <p>Each tree is walked, but only over the objects that carry components: the search prunes on
     * {@code hasComponentsInSubtree}, so a rig's bones cost one boolean rather than a type test per
     * joint. Not O(mounts) — the trees are still walked — just not O(every object in them).
     */
    @Nullable
    public <T> T find(Class<T> type) {
        return find(type, found -> true);
    }

    /**
     * The same ranking, over the components {@code wanted} accepts.
     *
     * <p>⚠️ Here rather than at the call site, because the ranking is the whole content of
     * {@link #find} and a caller that filters afterwards silently loses it. A script node picking a
     * component by its <b>type id</b> is not asking a different question — it is asking this one
     * with a different test — and the first version of that node did the walk itself with
     * {@link #findAll}, whose contract is explicitly "no ranking".
     */
    @Nullable
    public <T> T find(Class<T> type, java.util.function.Predicate<? super T> wanted) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        T observer = null;
        for (Map.Entry<String, PrefabInstance> entry : instances.entrySet()) {
            T found = entry.getValue().root().getComponentInChildren(type,
                    candidate -> RUNNING.test(candidate) && wanted.test(candidate));
            if (found == null) {
                continue;
            }
            ESMount mount = mounts == null ? null : mounts.find(entry.getKey());
            if (mount != null && mount.controls()) {
                return found;
            }
            if (observer == null) {
                observer = found;
            }
        }
        return observer;
    }

    /**
     * <b>Every</b> component of the type, across every mount, in mount then document order.
     *
     * <p>The plural of {@link #find}, and the two answer different questions on purpose. {@code find}
     * asks "which one describes this entity", so it ranks a driving mount above an observing one and
     * stops. This asks "what has this entity got", which is the right question when the components
     * are <i>additive</i> — three prefabs each contributing an input context all mean it, and
     * picking a winner would silently drop two of them.
     *
     * <p>Only running components, for the reason {@code find} gives: a switched-off component is not
     * contributing anything, and a caller that had to filter afterwards would be the place the
     * filter got forgotten.
     */
    public <T> List<T> findAll(Class<T> type, List<T> into) {
        for (PrefabInstance instance : instances.values()) {
            instance.root().getComponentsInChildren(type, into);
        }
        into.removeIf(found -> found instanceof ESComponent component && !component.isActive());
        return into;
    }

    /**
     * The mover describing this entity's movement, or null when nothing attached to it has one.
     *
     * <p><b>The only route to an entity's mover.</b> A movement component lives on a prefab, like
     * every other component; an entity has one because something attached a prefab that carries one.
     * There is no field on any entity class holding a mover — there was, on {@code StudioEntity},
     * and it made "which entity types can move" a question about our class hierarchy instead of a
     * question about what somebody attached.
     */
    @Nullable
    public MovementComponent mover() {
        return find(MovementComponent.class);
    }

    /**
     * The mover that is <b>in charge of</b> this entity, or null when nothing is.
     *
     * <p>Different question from {@link #mover}, and the difference is the point. That one answers
     * "what is this entity's movement like" and falls back to an observing mover when there is no
     * driving one, because a pair of wings on a pig can describe the pig perfectly well. This one
     * answers "what may be steered", which nothing observing ever is — a keyboard must not end up
     * driving a wing.
     *
     * <p>Decided from the <b>mount flags</b> rather than from the mover, so the answer is available
     * before the mover has ever ticked. {@code MovementComponent.ownsTarget()} says the same thing
     * afterwards, and a gate that used it would let vanilla move the body for the one tick before
     * the first simulation.
     *
     * <p>⚠️ <b>A switched-off mover is not in charge</b>, and saying so here is the whole of what
     * makes {@code enabled} safe. Everything that suppresses vanilla asks this one question —
     * {@code travel}, {@code lerpTo}, the body angle, the keyboard — so a mover that has stopped
     * running while still being named here would leave a body that vanilla will not move and nothing
     * else is moving: frozen, in the middle of the world, with no error anywhere. Answering null
     * hands it straight back. See {@code entitystudio-suppression-cost}: this is the same shape as
     * the four times a broad suppression took a small invisible thing with it.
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
            ESMount mount = mounts.find(ids[i]);
            if (mount == null || !mount.controls()) {
                continue;
            }
            MovementComponent found = trees[i].root()
                    .getComponentInChildren(MovementComponent.class, ESComponent::isActive);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * The controller <b>steering</b> this entity, or null when nothing is — Unreal's
     * {@code APawn::GetController}, answered from the mount flags the way {@link #drivingMover} is.
     *
     * <p>Same question as that one and the same reason it is not {@code find(ControllerComponent)}:
     * an <i>observing</i> prefab may perfectly well carry a controller — a vehicle's dashboard
     * binding its own keys while riding on a player — and a camera lock, or a look, taken from one
     * of those would be a prefab holding a body it was explicitly not attached to drive.
     */
    @Nullable
    public com.lowdragmc.entitystudio.runtime.control.ControllerComponent drivingController() {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null) {
            return null;
        }
        String[] ids = instanceIds;
        PrefabInstance[] trees = instanceTrees;
        for (int i = 0; i < ids.length; i++) {
            ESMount mount = mounts.find(ids[i]);
            if (mount == null || !mount.controls()) {
                continue;
            }
            var found = trees[i].root().getComponentInChildren(
                    com.lowdragmc.entitystudio.runtime.control.ControllerComponent.class,
                    ESComponent::isActive);
            if (found != null) {
                return found;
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

    /** Every live tree, in mount order — what a renderer walks. */
    public List<PrefabInstance> all() {
        return new ArrayList<>(instances.values());
    }

    /**
     * Which mounts this entity has, in mount order. The ids {@link #instance(String)} takes — and
     * the only way to ask "what is on this entity" without already knowing what to look for, which
     * is what a script holding somebody else's entity is doing.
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
     * <b>The player this entity belongs to</b> — Unreal's {@code AActor::GetNetOwningPlayer}, over
     * the ownership Minecraft already models.
     *
     * <p>This is the question a remote call asks at every one of its gates: a server call may only
     * come <i>from</i> this player, and a client call may only be sent <i>to</i> them. Unreal walks
     * the {@code Owner} chain until it reaches something a connection is behind
     * ({@code AActor::GetNetOwningPlayer} recurses into {@code Owner}; {@code APawn} answers with
     * its controller's). There is no {@code Owner} field here, so the walk is over the three
     * relationships vanilla has:
     *
     * <ul>
     *   <li>it <b>is</b> the player;</li>
     *   <li>a player is <b>driving</b> it — {@code getControllingPassenger}, which is Unreal's Pawn
     *       case exactly: what a player rides, they act through;</li>
     *   <li>a player <b>owns</b> it — {@code OwnableEntity} (a tamed animal, and vanilla resolves
     *       that only to players) or {@code Projectile} (whose owner may itself be owned, so the
     *       walk continues).</li>
     * </ul>
     *
     * <p>⚠️ <b>Hop-capped.</b> Unreal's chain is a tree it maintains; these are three fields any mod
     * may set, and a projectile owned by a mob ridden by that projectile is a hang rather than a
     * refusal. Eight is past anything meaningful and short enough to cost nothing.
     *
     * <p>⚠️⚠️ Both sides must answer the same, or a client refuses to send what the server would
     * have accepted (or worse, sends what it drops). All three relationships read the same on a
     * client, with one honest gap: {@code Projectile.getOwner} resolves only on the server, and a
     * client that has not cached it answers null — which fails <i>closed</i>, the safe direction.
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
     * <b>The player steering this entity</b>: the player it is, or the one driving it — Unreal's
     * {@code FGameplayAbilityActorInfo::InitFromActor} walk, which stops at the first pawn and takes
     * its controller ({@code GameplayAbilityTypes.cpp:23–55}).
     *
     * <p>⚠️ Narrower than {@link #owningPlayer} on purpose. A tamed wolf is <i>owned</i> by a player
     * (so the player may make its server calls), but it is steered by its AI, which is on the server
     * — Unreal's pawn with an AI controller, which has no player controller at all.
     */
    @Nullable
    public static Player controllingPlayer(Entity entity) {
        if (entity instanceof Player player) {
            return player;
        }
        return entity.getControllingPassenger() instanceof Player driver ? driver : null;
    }

    /**
     * <b>Whether this copy of the entity is the one being steered</b> — Unreal's
     * {@code FGameplayAbilityActorInfo::IsLocallyControlled} ({@code GameplayAbilityTypes.cpp:107–127}):
     * a player's body is local where that player is, and a body no player steers is local where its
     * AI runs, which is the server.
     *
     * <p>⚠️⚠️ <b>A single-player world is a dedicated server with one local connection.</b> Unreal's
     * listen server has one copy of the host's body and it is local there; Minecraft's integrated
     * server has its own copy <i>and</i> the client has another, and the one the player is looking
     * through is the client's. Calling the server's copy local as well would make both of them run
     * what only the steering copy may — the ability that aims, the camera, the input — which is why
     * the movement layer already treats the integrated server as remote.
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
    public static com.lowdragmc.entitystudio.runtime.control.ControllerComponent drivingController(
            Entity entity) {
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
     * describes this entity", Unreal's {@code GetComponentByClass} on the actor.
     *
     * @param entity whose
     * @param type   the kind, as the Add Component menu lists it; empty for any
     * @return the component, or nothing
     */
    @Nullable
    @ScriptCallable(name = "findComponentOnEntity", pure = true, category = "es_script")
    public static ESComponent findComponentOfType(@ScriptPin(defaultToSelf = true) @Nullable Entity entity,
                                                  @ScriptPin(kind = "component_type") String type) {
        ESEntityRuntime runtime = entity == null ? null : of(entity);
        // ⚠️ find, not findAll: the ranking — a driving mount first — lives in find, and taking findAll's first took
        // mount order instead, so an observing prefab attached before the driving one answered for the entity
        return runtime == null ? null
                : runtime.find(ESComponent.class, candidate -> ESComponents.isOfType(candidate, type));
    }

    /**
     * Every component of a kind on an entity, across its mounts — Unreal's {@code GetComponentsByClass} on the actor.
     *
     * @param entity whose
     * @param type   the kind, as the Add Component menu lists it; empty for every component
     * @return the components
     */
    @ScriptCallable(name = "findComponentsOnEntity", pure = true, category = "es_script")
    public static List<ESComponent> findComponentsOfType(@ScriptPin(defaultToSelf = true) @Nullable Entity entity,
                                                         @ScriptPin(kind = "component_type") String type) {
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
     * Brings the trees in line with what the entity currently declares, then ticks them.
     *
     * <p>Both halves are here because they have to happen in this order and on the same schedule: a
     * mount that arrived this tick should be running by the end of it.
     *
     * @return how many components were ticked, for {@code StudioProfiler}
     */
    int sync(ESMounts mounts) {
        build(mounts);

        // BEFORE the pump, so a mount that arrived this tick is running by the end of it
        int shape = shapeEpoch(mounts);
        if (ticking.isStale(shape)) {
            rebuildTicking(mounts, shape);
        }
        // and the slots too: a tree's Begin Play runs in its first tick, and a remote call made there
        // has to find the slot it is addressed by — a component's own table resolving while the tree
        // is still being built (ScriptComponent.onEnable) refreshes against a runtime that has not
        // registered the tree yet
        if (shape != builtShape) {
            builtShape = shape;
            rebuildSlots(mounts);
        }
        // each tree's timers before any component, as Unreal advances its timer manager at the
        // top of the world tick — a timer's callback then sees the world as the components will
        for (PrefabInstance tree : instances.values()) {
            tree.timers().tick(ESUpdateList.TICK_SECONDS);
        }
        int componentTicks = ticking.runTick();

        // after the pump: a component may add replicating components from its own tick
        int after = shapeEpoch(mounts);
        if (after != builtShape) {
            builtShape = after;
            rebuildSlots(mounts);
        }
        if (resyncCooldown > 0) {
            resyncCooldown--;
        }
        return componentTicks;
    }

    /**
     * <b>Built now, for a spawn</b> ({@code StudioEntities.spawn}): the trees, and the slots their state and calls
     * are addressed by — so a {@code Begin Play} run straight after, as Unreal's runs inside {@code SpawnActor},
     * can already send. Nothing is ticked; the first tick finds it all built.
     */
    void buildForSpawn(ESMounts mounts) {
        build(mounts);
        builtShape = shapeEpoch(mounts);
        rebuildSlots(mounts);
    }

    /**
     * Whether {@link #build} would make a tree now: a mount with none from its prefab, and not waiting to try that
     * prefab again. What a frozen world, whose ticks do not run, asks of a body that arrived or was reloaded in it.
     */
    public boolean waitsToBeBuilt(ESMounts mounts) {
        for (ESMount mount : mounts.mounts()) {
            if (mount.prefab().equals(builtFrom.get(mount.id()))) {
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
     * <b>The building half of {@link #sync}, on its own</b>: the trees made, repointed or dropped to match the
     * mounts, and nothing ticked.
     */
    void build(ESMounts mounts) {
        boolean treesChanged = removeMountsThatAreGone(mounts);

        for (ESMount mount : mounts.mounts()) {
            ResourceLocation had = builtFrom.get(mount.id());
            if (had != null && had.equals(mount.prefab())) {
                continue;   // already built from exactly this reference
            }
            if (had != null) {
                release(mount.id());   // repointed at a different prefab
                retries.remove(mount.id());
                treesChanged = true;
            }
            // Both sides build the tree (doc 17 §3'): it is entity data, and a component's
            // replicated state cannot be addressed if the two sides disagree about what is in it.
            // What differs is the library behind PrefabInstance.forEntity — the server's loads no
            // client-only kind (ESAssets.forServer) — and what each side then does with a
            // component, which is declared where that side lives.
            Integer wait = retries.get(mount.id());
            if (wait != null && wait > 0 && mount.prefab().equals(failedFrom.get(mount.id()))) {
                retries.put(mount.id(), wait - 1);
                continue;
            }
            PrefabInstance built = PrefabInstance
                    .forEntity(entity, () -> controls(mount.id()))
                    .fittedToHost(() -> fitsHost(mount.id()))
                    .instantiate(mount.prefab());
            if (built == null) {
                retries.put(mount.id(), RETRY_TICKS);
                failedFrom.put(mount.id(), mount.prefab());
                continue;
            }
            retries.remove(mount.id());
            failedFrom.remove(mount.id());
            builtFrom.put(mount.id(), mount.prefab());
            built.setEntity(this);
            instances.put(mount.id(), built);
            instancesChanged();
            treesChanged = true;
        }

        // ⚠️ Said outright, because a shape counter cannot work it out. structureEpoch counts
        // mutations of ONE tree, so it is only comparable while the tree is the same object — and
        // two prefabs built the same way arrive at the same number. Repointing a mount at a prefab of
        // the same shape therefore looks like no change at all: the ticking list would go on holding
        // the components of a tree that has been destroyed, every one of which has been told it is
        // not running, so the entity would simply stop. The multi-client suite caught exactly that on
        // 2026-08-26 — es_mp_orientation repoints one mount between two prefabs that differ in a
        // single float, and the server reported the driver at 0.0 b/s with nothing logged anywhere.
        if (treesChanged) {
            ticking.clear();
            builtShape = Integer.MIN_VALUE;
            if (entity instanceof StudioEntity) {
                // its box is its trees' to decide — a mover came or went (StudioEntity.getDimensions)
                entity.refreshDimensions();
            }
        }
    }

    /**
     * The mount list this runtime last reconciled against, <b>by identity</b>.
     *
     * <p>{@link ESMounts} is a record that is replaced wholesale on every change and never mutated —
     * it says so itself, and its canonical constructor copies the list. So the same object means the
     * same set of mounts, exactly, and nothing can have been taken off it.
     *
     * <p>Which is what makes the ordinary tick free. Reconciling has to iterate the ids and cannot
     * remove while iterating {@code instances} — {@code release} removes from it — so it copies the
     * keys, and doing that on every tick of every entity to serve an event that happens when somebody
     * takes a mount off is the shape of allocation this layer keeps having to hunt down.
     */
    @Nullable
    private ESMounts reconciled;

    /** @return whether any tree was dropped — see the note in {@link #sync} about why that is said. */
    private boolean removeMountsThatAreGone(ESMounts mounts) {
        if (mounts == reconciled) {
            return false;
        }
        reconciled = mounts;
        boolean dropped = false;
        for (String id : instances.keySet().toArray(EMPTY_IDS)) {
            if (mounts.find(id) == null) {
                release(id);
                dropped = true;
            }
        }
        builtFrom.keySet().removeIf(id -> mounts.find(id) == null);
        retries.keySet().removeIf(id -> mounts.find(id) == null);
        failedFrom.keySet().removeIf(id -> mounts.find(id) == null);
        return dropped;
    }

    private static final String[] EMPTY_IDS = new String[0];
    private static final PrefabInstance[] NO_TREES = new PrefabInstance[0];

    /**
     * A number that changes whenever any of this entity's trees changes shape, or the set of trees
     * does. What both of the per-entity caches are rebuilt against.
     *
     * <p><b>Rolling rather than summed</b>, and over the mounts in declared order rather than over the
     * map: a sum cannot tell "mount A left with an epoch of 5" from "mount B's epoch grew by 5", which
     * are small numbers that really do collide. It also has to mean the same thing on both sides, and
     * mount order does where insertion order into a map does not — the two sides build trees on
     * different ticks and retry missing prefabs a different number of times.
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
     * The same number, for anything outside this class caching an answer it derived from the
     * entity's shape — {@code MovementComponent} memoises the components it samples every tick
     * against it, as {@code MovementComponent.bodyShape()} memoises against one tree's
     * {@code structureEpoch}.
     *
     * <p><b>Computed now rather than handed back from the last reconcile.</b> A component may add
     * objects to its tree <i>during</i> the tick's pump, which is exactly when components move
     * around and exactly when the recorded value is still the previous tick's. Recomputing is a
     * field read per mount, which is what it is replacing a tree walk with.
     *
     * <p>⚠️ <b>Two changes are invisible to it, and a consumer has to cover them itself.</b>
     * <ul>
     *   <li>A mount <b>repointed at a prefab of the same shape</b>: {@code structureEpoch} counts
     *       mutations of one tree, and two trees built the same way arrive at the same number. This
     *       class compensates for its own caches by saying so outright ({@code treesChanged} in
     *       {@link #sync}), which it can only do because it is the code doing the repointing.</li>
     *   <li>A component <b>switched off or on</b> ({@code Set Component Enabled} is a script node):
     *       that changes no structure, and {@link #find} only ever returns running components.</li>
     * </ul>
     * Both leave a remembered answer that is no longer the answer, and both are caught by the same
     * cheap check: a cached component is only worth keeping while {@code isActive()}, and a cached
     * <i>absence</i> is not worth keeping at all. {@code MovementComponent.refreshWarpSources} is
     * the worked example.
     */
    public int shapeEpoch() {
        return shapeEpoch(entity.getExistingDataOrNull(ESAttachments.MOUNTS));
    }

    /**
     * The components that tick, across <b>every mount</b>, sorted by
     * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType#tickOrder()}.
     *
     * <p>One list rather than one per tree, because tick order spans mounts: a boss's mover has to run
     * before the blueprint on its wings reads it, and the wings are a different prefab. Per-tree lists
     * would make "which prefab was attached first" decide that, which is not something an author
     * thinks about and not something that would report itself when it went the wrong way.
     */
    private final ESUpdateList ticking = new ESUpdateList(ESUpdateList.Phase.TICK);

    private void rebuildTicking(ESMounts mounts, int shape) {
        ticking.begin(shape);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = instances.get(mount.id());
            if (instance != null) {
                ticking.add(instance.root());
            }
        }
        ticking.end();
    }

    /** Drops one tree, telling it first. Every removal path goes through here. */
    private void release(String mountId) {
        PrefabInstance instance = instances.remove(mountId);
        builtFrom.remove(mountId);
        if (instance != null) {
            instancesChanged();
            instance.destroy();
        }
    }

    private void instancesChanged() {
        instanceIds = instances.keySet().toArray(EMPTY_IDS);
        instanceTrees = instances.values().toArray(NO_TREES);
    }

    /** Everything this entity was carrying, dropped — despawn, or the level going away. */
    void releaseAll() {
        for (String id : instances.keySet().toArray(EMPTY_IDS)) {
            release(id);
        }
        retries.clear();
        failedFrom.clear();
        ticking.clear();
        replicating = List.of();
        builtShape = Integer.MIN_VALUE;
        // or a runtime that is re-used after being emptied would skip the reconcile that rebuilds it
        reconciled = null;
    }

    /**
     * Whether the mount named {@code id} currently lets its tree write to the entity.
     *
     * <p>Read live, every time a component asks — which is why {@link PrefabInstance} takes a
     * supplier. Flags can change on a mount without its prefab changing, and {@link #sync} rebuilds
     * a tree only when the <b>prefab</b> changes, so anything that froze this at build time would go
     * on answering with the flags the mount had when it was first seen. See
     * {@code MovementComponent.refreshOwnership} for what that cost.
     */
    private boolean controls(String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount mount = mounts == null ? null : mounts.find(mountId);
        return mount != null && mount.controls();
    }

    /** As above, for {@link ESMountFlags#FIT_HOST} — read live for the same reason. */
    private boolean fitsHost(String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount mount = mounts == null ? null : mounts.find(mountId);
        return mount != null && mount.fitsHost();
    }

    // ---- replication slots: entity-wide, because a slot number spans every mount ----

    /**
     * The replicating components of every tree, in slot order — rebuilt only when a tree is.
     *
     * <p>The trees are dozens of objects and two of them replicate anything, so deriving this every
     * tick was <b>2.26 µs per entity</b> — 3.9 ms of server tick at seventeen hundred entities,
     * spent walking bones to discover the same two components. The set only changes when a mount is
     * added, removed or repointed, which is exactly when {@link #sync} rebuilds a tree.
     *
     * <p>Built in mount order, which is what makes it the slot order too: this list <i>is</i> the
     * addressing scheme {@code ESStateBlob} writes against. It spans every mount on purpose — a slot
     * number addresses a component of the <b>entity</b>, not of one of its trees.
     */
    private List<ESComponent> replicating = List.of();

    /** The {@link #shapeEpoch} the slot list was built against. */
    private int builtShape = Integer.MIN_VALUE;

    /**
     * A fingerprint of the slot list's component types, in slot order.
     *
     * <p><b>Two sides that disagree about the tree must not exchange deltas.</b> A slot is a
     * position, and the two sides are allowed to differ for a tick — a mount arrives on one before
     * the other, a component adds objects from its own tick — during which the server's slot 0 and the client's slot 0 can be different
     * components. The frame length stops that from corrupting the slots <i>after</i> it; nothing
     * stopped the mask being interpreted against the wrong schema and one component's bytes being
     * decoded into another's. A full snapshot carries a per-slot schema digest and is safe; a delta
     * carries this instead, which is two bytes for the whole entity.
     *
     * <p>Built from {@code type()} rather than from a counter, because it has to mean the same thing
     * on both sides: a counter of local mutations does not (the server retries a prefab the client
     * already has, and the two diverge for ever).
     *
     * <p>⚠️ <b>Nor from {@code ESComponentType.localIndex()}</b>, which is faster and looks
     * equivalent. It is a registration-order slot in a local table; it agrees across a connection
     * only for as long as both ends register the same types in the same order. Measured on
     * 2026-08-25: the multi-client suite <b>passes</b> against that mutation, so nothing here would
     * catch it.
     */
    private short shapeHash;

    /**
     * One field mask per slot, reused every tick — server side.
     *
     * <p>Sized with the slot list rather than allocated per publish, because "which fields changed"
     * is computed for every entity that declared a change, every tick it declares one.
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
    private java.util.UUID stateOwner;

    public short shapeHash() {
        return shapeHash;
    }

    /**
     * The components that declare remote calls, tree order across every mount — what an rpc
     * message's slot indexes ({@code ESRpc}). Rebuilt with the state slots, and by
     * {@link #refreshRpcSlots} when a component's table changes without the tree changing.
     */
    private List<ESComponent> rpcSlots = List.of();
    private short rpcShapeHash;

    public List<ESComponent> rpcSlots() {
        return rpcSlots;
    }

    /** Folds every rpc slot's type and schema digest: the number both ends must agree on. */
    public short rpcShapeHash() {
        return rpcShapeHash;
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

    private void rebuildRpcSlots(ESMounts mounts) {
        List<ESComponent> slots = new ArrayList<>(2);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = instances.get(mount.id());
            if (instance != null) {
                collectRpcSlots(instance.root(), slots);
            }
        }
        rpcSlots = slots.isEmpty() ? List.of() : slots;
        int rolling = 17;
        for (int i = 0; i < rpcSlots.size(); i++) {
            rolling = rolling * 31 + rpcSlots.get(i).type().hashCode();
            rolling = rolling * 31 + rpcSlots.get(i).rpcSchema().digest();
        }
        rpcShapeHash = (short) (rolling ^ (rolling >>> 16));
    }

    private static void collectRpcSlots(ESObject object, List<ESComponent> into) {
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
    public java.util.UUID stateOwner() {
        return stateOwner;
    }

    public void stateOwner(@Nullable java.util.UUID owner) {
        stateOwner = owner;
    }

    /**
     * Whether any component on any of these trees has declared a change.
     *
     * <p>Walked straight over the slot list with a plain loop: no mount lookup, no attachment read,
     * no visitor, no allocation. This runs for every entity carrying anything every server tick, and
     * resolving the mount list and looking each instance up by id instead measured at <b>3 µs per
     * entity</b>, which is most of what the change detection was supposed to save.
     */
    public boolean anyStateDirty() {
        for (int i = 0; i < replicating.size(); i++) {
            if (replicating.get(i).isStateDirty()) {
                return true;
            }
        }
        return false;
    }

    /** Re-derives the slot list. Called only when the set of trees changed. */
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
        shapeHash = (short) (rolling ^ (rolling >>> 16));
        rebuildRpcSlots(mounts);
    }

    /**
     * Every component of a whole tree, nested prefabs included, that replicates state or saves it — ⚠️ saving alone too: a
     * slot is also what the entity's save is keyed by, and a rigid body's place is saved and never sent (doc 56 §21.7).
     * Both sides walk the same tree the same way, so they agree on the slots; a slot that sends nothing sends nothing.
     */
    private static void collectSlots(ESObject object, List<ESComponent> into) {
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
     * Messages that arrived for this entity and have not been applied yet — client side.
     *
     * <p><b>Held rather than applied on arrival, and that is what stops a delta channel needing a
     * round trip on every join.</b> Packets are handled before the entity tick, and the tree a
     * message addresses is built <i>by</i> the entity tick, so applying on arrival would find no
     * slots for anything that was told about in the same tick it appeared. Applied straight after
     * {@link #sync} instead, which is the same client tick — no latency, and the queue is normally
     * one entry long.
     *
     * <p>In order, because a delta is only meaningful after the ones before it. TCP guarantees they
     * arrive that way; this is only about not reordering them ourselves.
     */
    @Nullable
    private ArrayDeque<Held> inbox;

    /** A message waiting, and the server frame it is true at ({@code ProxyTimeline.NONE} when it came with none). */
    public record Held(long frame, byte[] message) {
    }

    /** Ticks before this copy may ask the server for its whole state again. */
    private int resyncCooldown;

    /**
     * The slot count this copy last asked about.
     *
     * <p>Asking again with the same tree would get the same answer and fail the same way — an entity
     * whose prefab this client does not have would otherwise ask for ever, three times a minute, and
     * never be able to use the reply. A tree that has since grown is a different question and worth
     * asking again.
     */
    private int resyncedShape = -1;

    /** Holds a message that came with no frame — a test's. */
    public void receive(byte[] message) {
        receive(ProxyTimeline.NONE, message);
    }

    public void receive(long frame, byte[] message) {
        if (inbox == null) {
            inbox = new ArrayDeque<>(2);
        }
        if (inbox.size() >= MAX_INBOX) {
            // further behind than any transient tree mismatch explains. Dropping the oldest keeps
            // the newest, and the slot that could not be applied will ask for a resync
            inbox.pollFirst();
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

    /**
     * Lets the next request through even though the tree has not changed.
     *
     * <p>The once-per-shape rule exists to stop an entity whose prefab this side does not have from
     * asking for ever. A component that has just stopped refusing broadcasts is the other case: the
     * tree is fine and the reply is genuinely useful.
     */
    public void forgetResyncedShape() {
        resyncedShape = -1;
    }

    /** Whether this copy may ask for a full snapshot now, starting the cooldown if it may. */
    public boolean requestResync() {
        if (resyncCooldown > 0 || resyncedShape == replicating.size()) {
            return false;
        }
        resyncedShape = replicating.size();
        resyncCooldown = RESYNC_COOLDOWN_TICKS;
        return true;
    }

    // ---- drawing ----

    /**
     * When any of these trees was last <b>drawn</b>, on {@code System.nanoTime()}'s clock; 0 if
     * never.
     *
     * <p>The one thing a test can ask that only the renderer can answer. Everything else — the
     * position, the velocity, the pose the graph computed — is true of an entity nobody is looking
     * at, so a check built on any of it passes over a screenshot of an empty field.
     */
    private long lastDrawnNanos;

    /**
     * How big this entity was on screen the last time something drew it — see
     * {@link com.lowdragmc.entitystudio.runtime.animation.ESScreenProjection}.
     *
     * <p>Written by the renderer and read (and cleared) by the frame driver, which is why it is
     * taken rather than got: an entity that stopped being drawn must not keep reporting the size it
     * had when it was, or it would keep its full update rate for as long as it existed.
     *
     * <p>Measured at draw time rather than computed in the driver on purpose. The driver runs at
     * {@code RenderFrameEvent.Pre}, before {@code Camera.setup} — so it would be reading the previous
     * frame's camera, and a future reader would have to rediscover why. The renderer already has the
     * entity and a set-up camera in hand, and it is the same one-frame-old signal as
     * {@link #lastDrawnNanos}, which keeps the two consistent instead of subtly different.
     */
    private float pendingScreenRadiusSquared;

    /**
     * How often this entity's animation may skip a frame — one per entity, shared by every mount.
     *
     * <p>The id is the stagger key: without one, every entity in a crowd would evaluate on the same
     * frame and the saving would arrive as a spike every N frames rather than as a lower flat cost.
     */
    private final com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate updateRate;

    public com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate updateRate() {
        return updateRate;
    }

    /** @param screenRadiusSquared how big it was drawn — {@code ESScreenProjection.radiusSquared} */
    public void noteDrawn(float screenRadiusSquared) {
        lastDrawnNanos = System.nanoTime();
        // max, because an entity wearing four prefabs is drawn four times and the biggest of them is
        // what a player can see detail in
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
     * The frame this entity's trees were last advanced on, or -1. See {@link #updateFrame}.
     *
     * <p>⚠️ <b>This is what makes "once per frame" structural.</b> It used to be hoped for: per-frame
     * work was called from inside the renderer, whose hook fires more than once in a frame (the
     * inventory doll), so a player looking at their own inventory advanced their playhead twice — and
     * it went unnoticed because each component measured "since I last ran" and quietly got ~0 the
     * second time. With a stamp, a second ask in the same frame is a no-op that says so.
     */
    private int lastFrameAdvanced = -1;

    /**
     * Advances every mount by one rendered frame, <b>at most once per frame</b>. Client only.
     *
     * <p>Two callers, and the second is the point. {@code ESFrameDriver} calls it for every tracked
     * entity, before the frame is drawn; the renderer calls it again for the entity it is about to
     * draw. Normally the second call does nothing — the stamp already matches — but it is what covers
     * <b>the frame something comes into view</b>: the driver skipped it (nothing had drawn it, so
     * {@code seen} was false), and without a catch-up it would be drawn once with the pose it froze
     * at, or with the bind pose if it had never been drawn at all. One frame of T-pose as a mob walks
     * into view is exactly the kind of thing that gets reported as "the model glitches".
     *
     * @param frameId      monotonic, from {@code ESFrameDriver}
     *
     * <p>Per mount rather than from one list spanning them, which is where this differs from
     * {@link #tick}: the tick's order has to span mounts (a boss's mover before its wings' blueprint),
     * and no per-tree list can express that. Nothing has yet needed the same of the frame pass, and a
     * merged list would have to be rebuilt against the same rolling shape hash for a pass that runs
     * three times as often. {@code ESComponentType.frameOrder()} is declared and honoured within each
     * mount; making it span them is a change to this method and nothing else.
     *
     * @param ownerSeen whether this entity was drawn recently — see
     *                  {@code ESComponentType.FrameVisibility}
     */
    public int updateFrame(int frameId, float deltaSeconds, boolean ownerSeen) {
        return updateFrame(frameId, deltaSeconds, ownerSeen, null);
    }

    /**
     * @param workers where the worker halves go, or null to run them inline — see
     *                {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponent#evaluateFrame()}
     */
    public int updateFrame(int frameId, float deltaSeconds, boolean ownerSeen,
                           @Nullable java.util.List<com.lowdragmc.entitystudio.runtime.prefab.ESComponent> workers) {
        if (frameId == lastFrameAdvanced) {
            return 0;
        }
        lastFrameAdvanced = frameId;
        // once per entity per frame, before any mount reads it — the rate is a property of the
        // entity, so two mounts on one boss cannot end up evaluating on different frames
        updateRate.advance(frameId, deltaSeconds, ownerSeen, takeScreenRadiusSquared());
        int ran = 0;
        for (PrefabInstance instance : instances.values()) {
            ran += instance.updateFrame(deltaSeconds, ownerSeen, workers);
        }
        return ran;
    }

    /** The frame {@link #afterFrame} last finished, so the driver's backstop cannot finish one twice. */
    private int lastFrameFinished = -1;

    /**
     * The end of a frame {@link #updateFrame} began — every mount's {@link PrefabInstance#afterFrame},
     * once, after the driver has joined the workers.
     *
     * <p>Idempotent per frame, and a no-op for a frame this entity was not advanced in: the driver
     * calls it at the end of the frame and again at the top of the next as a backstop, and an
     * entity that came into being between the two must not have its first frame finished before
     * it began.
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

    /**
     * How recently something must have been drawn to count as on screen.
     *
     * <p>A window rather than "was it drawn last frame", because the answer is written during the
     * <i>previous</i> frame's render and a frame is not a fixed length. Unreal's
     * {@code bRecentlyRendered} works the same way and for the same reason.
     */
    public static final long SEEN_WINDOW_NANOS = 200_000_000L;

    /**
     * Whether anything has drawn this entity recently — the one question only the renderer can
     * answer, and the one the frame pass is gated on.
     *
     * <p>⚠️ <b>False for the local player in first person</b>, whom Minecraft never draws. Anything
     * that must keep running for the person holding the mouse cannot be built on a frame.
     */
    public boolean drawnRecently() {
        return System.nanoTime() - lastDrawnNanos < SEEN_WINDOW_NANOS;
    }
}
