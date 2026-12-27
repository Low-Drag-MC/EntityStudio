package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.mixin.ServerLevelPartsAccessor;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.EntityRiding;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * An entity as the collision layer sees it: its own box, and the volumes it carries (doc 41 §3.4). Every entity has
 * one, vanilla or ours: the box is {@code es:body}, and a query meets it exactly as it meets a volume.
 *
 * <p>Precise first. For a channel or profile query, an entity's body takes part only when the entity has no volume in
 * the world that the query would meet — one that answers the channel and whose type the query does not ignore. With
 * one, the query meets the volumes and not the box around them. This is Unreal's "the capsule ignores the weapon
 * channel, the mesh answers it" made dynamic: a server that is not posing a rig has no live hurt boxes, and the rig is
 * then hit on its body instead of not at all.
 *
 * <p>A lightweight view: the state lives in an attachment ({@link BodyState}) made only when something is written, so
 * asking about an entity nobody touched costs no allocation beyond this.
 *
 * <p>From a script its members are aimed at an entity, as Unreal's actor-level collision functions are
 * aimed at the actor; unwired, the body the script runs on ({@code BuiltInMemberTargets}).
 */
@ScriptClass(category = "es_collision")
public final class Body {

    private final Entity entity;

    private Body(Entity entity) {
        this.entity = entity;
    }

    public static Body of(Entity entity) {
        return new Body(entity);
    }

    public Entity entity() {
        return entity;
    }

    /** The profile this body answers queries as — see {@link #profileOf(Entity)}. */
    public CollisionProfile profile() {
        return profileOf(entity);
    }

    /** Sets this one entity's profile from Java; null goes back to the usual lookup. */
    public void setProfile(@Nullable String profile) {
        entity.getData(ESAttachments.BODY).profileOverride = profile;
    }

    /**
     * Whether the entity takes part in collision. Its own switch, which Set Actor Enable Collision writes; always
     * false for a spectator, whatever the switch says.
     *
     * @implNote Unreal's {@code GetActorEnableCollision}.
     */
    @ScriptCallable(name = "getActorEnableCollision", pure = true)
    public boolean isCollisionEnabled() {
        return enabled(entity);
    }

    /**
     * Takes the body out of collision, or puts it back. Off, its body and every volume it carries leave every query
     * and every overlap, which end on the spot. Vanilla movement is not touched.
     *
     * @param enabled on or off
     * @implNote Unreal's {@code SetActorEnableCollision}.
     */
    @ScriptCallable(name = "setActorEnableCollision")
    public void setCollisionEnabled(boolean enabled) {
        BodyState state = entity.getData(ESAttachments.BODY);
        if (state.collisionEnabled == enabled) {
            return;
        }
        state.collisionEnabled = enabled;
        state.volumeMaskVersion = -1;
        if (!enabled) {
            // on the spot, as Unreal's SetActorEnableCollision ends its components' overlaps — not at
            // the next update, by which time whatever the end was meant to undo has run a tick longer
            OverlapLedger.endEverythingWith(entity);
        }
    }

    /**
     * Lets this entity's own moves through another entity's physics bodies, or stops: the bodies that are part of it —
     * a car's — no longer stop this entity walking, are not pushed by it, and do not push it. Each side keeps its own;
     * an ability run on both sides calls it on both. Not saved: who to pass through is a decision of the running game.
     * Its volumes keep their own lists. Its Rigid Body nodes pass through too.
     *
     * <p>Should Ignore starts ticked.
     *
     * @param actor        the entity to pass through, or meet again
     * @param shouldIgnore false takes it back
     * @implNote Unreal's {@code IgnoreActorWhenMoving} on a Pawn's capsule ({@code APawn::MoveIgnoreActorAdd} calls it
     * on the root component), which leaves the actor out of the capsule's moves. Ours reaches the physics bodies the
     * actor owns, its blocking volumes' included. Differences: ours goes both ways — the actor's bodies are not pushed
     * by this entity and do not push it — where Unreal's leaves the other actor's components to be told themselves;
     * Unreal's capsule also leaves the actor out of its own overlaps, where this body's overlaps are not changed (both on
     * purpose, doc 80 §11.20); and the actor's own vanilla hard box (a boat's, a shulker's) still stops this entity.
     */
    @ScriptCallable(name = "ignoreActorWhenMoving")
    public void ignoreWhenMoving(Entity actor, @ScriptPin(defaultValue = "true") boolean shouldIgnore) {
        if (actor != null) {
            MoveIgnores.ignore(entity, actor, shouldIgnore);
        }
    }

    /**
     * The entities Ignore Actor When Moving lets this entity's moves through.
     *
     * @implNote Unreal's {@code GetMoveIgnoreActors} on a Pawn's capsule.
     */
    @ScriptCallable(name = "getMoveIgnoreActors", pure = true)
    public List<Entity> ignoredWhenMoving() {
        return MoveIgnores.of(entity);
    }

    /**
     * Meets every entity's physics bodies again.
     *
     * @implNote Unreal's {@code ClearMoveIgnoreActors} on a Pawn's capsule.
     */
    @ScriptCallable(name = "clearMoveIgnoreActors")
    public void clearIgnoredWhenMoving() {
        MoveIgnores.clear(entity);
    }

    /**
     * Whether the body takes part in overlap events — on by default, so a trigger sees whoever walks in. Off, no
     * volume notices it any more, and the pairs it is in end on the spot, as a volume's own switch ends its pairs. Its
     * own volumes keep their own switches.
     *
     * @implNote Unreal's {@code bGenerateOverlapEvents} on a Pawn's capsule. Unreal ends the pairs at each side's next
     * overlap update instead
     * ({@code UPrimitiveComponent::SetGenerateOverlapEvents} only clears the skip flag, in
     * {@code OnGenerateOverlapEventsChanged}); ours end at once, as Set Actor Enable Collision's do, so whatever an
     * end overlap is meant to undo does not run a tick longer.
     */
    @ScriptCallable(name = "getBodyGenerateOverlapEvents", pure = true)
    public boolean isGeneratingOverlapEvents() {
        return generatesOverlapEvents(entity);
    }

    /**
     * Whether triggers notice this body. Off, no volume sees it and the pairs it is in end at once. Its own volumes
     * keep their own switches.
     *
     * @param generate on or off
     * @implNote Unreal's {@code SetGenerateOverlapEvents} on a Pawn's capsule.
     */
    @ScriptCallable(name = "setBodyGenerateOverlapEvents")
    public void setGenerateOverlapEvents(boolean generate) {
        if (generate == isGeneratingOverlapEvents()) {
            return;
        }
        entity.getData(ESAttachments.BODY).generateOverlapEvents = generate;
        if (!generate) {
            OverlapLedger.endBodyPairsWith(entity);
        }
    }

    /** Every volume this entity carries, on every mounted prefab. */
    public List<ColliderComponent> volumes() {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        return runtime == null ? List.of() : runtime.findAll(ColliderComponent.class, new ArrayList<>(4));
    }

    // ---- the entity's events (doc 41 §6.1): Unreal's actor-level delegates ----

    /**
     * This entity started overlapping another — Unreal's {@code OnActorBeginOverlap}: the first pair between the two
     * began, a volume of one against a volume or the body of the other. Both entities hear it, each with itself as
     * {@link Overlap#self()}. Never between an entity and itself.
     */
    public Subscription onBeginOverlap(Consumer<Overlap> listener) {
        return events().beginOverlap.add(listener);
    }

    /** The last pair between this entity and another ended — Unreal's {@code OnActorEndOverlap}. */
    public Subscription onEndOverlap(Consumer<Overlap> listener) {
        return events().endOverlap.add(listener);
    }

    /**
     * The entities this one overlaps, as its begin-overlap events told. Never itself.
     *
     * @implNote Unreal's {@code AActor::GetOverlappingActors}.
     */
    @ScriptCallable(name = "getOverlappingActors", pure = true)
    public List<Entity> overlappingEntities() {
        OverlapLedger ledger = OverlapLedger.of(entity.level());
        return ledger == null ? List.of() : ledger.overlapping(entity);
    }

    /**
     * Whether this entity overlaps another.
     *
     * @param other who to ask about
     * @implNote Unreal's {@code AActor::IsOverlappingActor}.
     */
    @ScriptCallable(name = "isOverlappingActor", pure = true)
    public boolean isOverlapping(Entity other) {
        OverlapLedger ledger = OverlapLedger.of(entity.level());
        return ledger != null && other != null && ledger.overlapping(entity, other);
    }

    /**
     * One of this entity's volumes started overlapping something — every volume it carries, on every mount, including
     * ones added later: the volume-level event without having to find the volume first. Includes a pair between two of
     * its own volumes, as Unreal's component events do.
     */
    public Subscription onComponentBeginOverlap(Consumer<Overlap> listener) {
        return events().componentBeginOverlap.add(listener);
    }

    public Subscription onComponentEndOverlap(Consumer<Overlap> listener) {
        return events().componentEndOverlap.add(listener);
    }

    /** This entity's attack found something — the attacker's side of a hit. */
    public Subscription onHit(Consumer<Hit> listener) {
        return events().hit.add(listener);
    }

    /**
     * Somebody's attack found this entity — the defender's side, told before the attacking window's own actions run,
     * so it can still change what they will do. {@link Hit#blocked()} says whether one of its volumes stopped it.
     */
    public Subscription onTakeHit(Consumer<Hit> listener) {
        return events().takeHit.add(listener);
    }

    /** Damage about to arrive, which the listener may refuse or change — server only. */
    public Subscription onDamageIncoming(Consumer<DamageEvents.Incoming> listener) {
        return events().damageIncoming.add(listener);
    }

    /**
     * Damage that arrived and landed somewhere — Unreal's {@code OnTakePointDamage}: our aimed damage, a
     * vanilla arrow, a vanilla player's swing. Told before {@link #onAnyDamage}; server only.
     */
    public Subscription onPointDamage(Consumer<DamageEvents.Info> listener) {
        return events().pointDamage.add(listener);
    }

    /** A blast's damage — Unreal's {@code OnTakeRadialDamage}; told before {@link #onAnyDamage}; server only. */
    public Subscription onRadialDamage(Consumer<DamageEvents.Info> listener) {
        return events().radialDamage.add(listener);
    }

    /** Damage that arrived — Unreal's {@code OnTakeAnyDamage}; server only. */
    public Subscription onAnyDamage(Consumer<DamageEvents.Info> listener) {
        return events().anyDamage.add(listener);
    }

    /** Damage this entity dealt — Unreal's {@code OnInstigatedAnyDamage}; server only. */
    public Subscription onInstigatedAnyDamage(Consumer<DamageEvents.Info> listener) {
        return events().instigatedAnyDamage.add(listener);
    }

    // ---- its life (doc 90) ----

    /**
     * This entity left play, and why — Unreal's {@code OnEndPlay}. Told before its trees are released, on every
     * machine it ends on; once.
     */
    public Subscription onEndPlay(Consumer<EntityLifecycle.EndPlay> listener) {
        EntityLifecycle.watch(entity);
        return events().endPlay.add(listener);
    }

    /**
     * This entity was destroyed — killed or thrown away, not unloaded — Unreal's {@code OnDestroyed}. Told right after
     * {@link #onEndPlay}, before its trees are released; on a client, also when the server took it out of sight.
     */
    public Subscription onDestroyed(Consumer<EntityLifecycle.Destroyed> listener) {
        EntityLifecycle.watch(entity);
        return events().destroyed.add(listener);
    }

    /** One of this entity's mounts has its tree built on this machine. */
    public Subscription onMountBuilt(Consumer<EntityLifecycle.MountBuilt> listener) {
        return events().mountBuilt.add(listener);
    }

    /** One of this entity's mounts is about to have its tree released on this machine. */
    public Subscription onMountReleased(Consumer<EntityLifecycle.MountReleased> listener) {
        return events().mountReleased.add(listener);
    }

    /**
     * One of this entity's mounts was put on, changed or taken off, on this machine — told before its tree is built or
     * released. Changes from what it carries now.
     */
    public Subscription onMountChanged(Consumer<EntityLifecycle.MountChanged> listener) {
        // watched first: a change not yet told goes to those already listening, not to this one
        EntityLifecycle.watchMounts(entity);
        return events().mountChanged.add(listener);
    }

    /** Something got on this entity ({@link EntityRiding#ON_PASSENGER_ADDED}). */
    public Subscription onPassengerAdded(Consumer<EntityRiding.Passenger> listener) {
        EntityRiding.watch(entity);
        return events().passengerAdded.add(listener);
    }

    /** Something got off this entity ({@link EntityRiding#ON_PASSENGER_REMOVED}). */
    public Subscription onPassengerRemoved(Consumer<EntityRiding.Passenger> listener) {
        EntityRiding.watch(entity);
        return events().passengerRemoved.add(listener);
    }

    /** This entity got on something ({@link EntityRiding#ON_STARTED_RIDING}). */
    public Subscription onStartedRiding(Consumer<EntityRiding.Riding> listener) {
        EntityRiding.watch(entity);
        return events().startedRiding.add(listener);
    }

    /** This entity got off what it rode ({@link EntityRiding#ON_STOPPED_RIDING}). */
    public Subscription onStoppedRiding(Consumer<EntityRiding.Riding> listener) {
        EntityRiding.watch(entity);
        return events().stoppedRiding.add(listener);
    }

    /** The entity driving this one changed ({@link EntityRiding#ON_DRIVER_CHANGED}). */
    public Subscription onDriverChanged(Consumer<EntityRiding.DriverChanged> listener) {
        EntityRiding.watch(entity);
        return events().driverChanged.add(listener);
    }

    private BodyEvents events() {
        BodyState state = entity.getData(ESAttachments.BODY);
        if (state.events == null) {
            state.events = new BodyEvents();
        }
        return state.events;
    }

    /**
     * The entity's delegates to send on, or null when nobody ever subscribed — so sending to an entity nobody listens
     * to makes no attachment and allocates nothing.
     */
    @Nullable
    public static BodyEvents events(@Nullable Entity entity) {
        return entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY).events : null;
    }

    // ---- the hot-path helpers the query layer uses: no view, no allocation ----

    /**
     * The entity {@code entity} is a part of — the dragon for its head ({@link PartEntity}) — or {@code entity} itself.
     * A query meets the parts (the dragon itself is not pickable); who was hit is their owner: its ability system, its
     * effects, its events, the one hit it counts as. Only the blow goes in by the part ({@code EsDamage.deal}), as
     * vanilla's melee hurts the part and gives the after-hit effects to the owner ({@code Player.attack}).
     */
    @Nullable
    public static Entity ownerOf(@Nullable Entity entity) {
        return entity instanceof PartEntity<?> part ? part.getParent() : entity;
    }

    /**
     * The entity with this network id, a vanilla part included — a level's own {@code getEntity(int)} skips parts. On a
     * client also what stands for one it sees from afar ({@link ESLevelRuntime#bodyOf}).
     */
    @Nullable
    public static Entity byId(Level level, int id) {
        Entity found = ESLevelRuntime.bodyOf(level, id);
        if (found != null) {
            return found;
        }
        if (level instanceof ServerLevel server) {
            return ((ServerLevelPartsAccessor) server).entitystudio$parts().get(id);
        }
        for (PartEntity<?> part : level.getPartEntities()) {
            if (part.getId() == id) {
                return part;
            }
        }
        return null;
    }

    /**
     * Whether this entity takes part in collision at all; a tree riding nothing has no switch to be off.
     *
     * <p>A spectator never does, neither its body nor the volumes it carries: vanilla leaves it out of every pick and
     * every projectile ({@code EntitySelector.NO_SPECTATORS}, {@code Player.canBeHitByProjectile}), and one flying
     * through a trigger used to open pairs, take attack hits and turn up in Overlap Actors. A vanilla part goes by its
     * owner's switch.
     */
    public static boolean enabled(@Nullable Entity entity) {
        entity = ownerOf(entity);
        if (entity != null && entity.isSpectator()) {
            return false;
        }
        BodyState state =
                entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY) : null;
        return state == null || state.collisionEnabled;
    }

    /** See {@link #isGeneratingOverlapEvents()}. */
    public static boolean generatesOverlapEvents(@Nullable Entity entity) {
        BodyState state =
                entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY) : null;
        return state == null || state.generateOverlapEvents;
    }

    /**
     * The profile an entity's body answers queries as: a Java override for this entity; else, for an
     * entity of ours, its driving mover's {@code body_shape} ({@code Body} without one); else the data map
     * {@code es:body_profile}; else {@code VanillaBody} for something vanilla lets you aim at
     * and {@code NoCollision} for the rest. A volume's stand-in part is always {@code NoCollision}.
     */
    public static CollisionProfile profileOf(Entity entity) {
        if (entity instanceof ColliderPartEntity) {
            // a volume's stand-in in the entity scan, carrying its host's type: a data map naming that type
            // met it as a second body the host's ignore did not leave out
            return noCollision();
        }
        String id = null;
        if (entity.hasData(ESAttachments.BODY)) {
            id = entity.getData(ESAttachments.BODY).profileOverride;
        }
        if (id == null) {
            ESEntityRuntime runtime = ESEntityRuntime.of(entity);
            if (runtime != null) {
                MovementComponent mover = runtime.drivingMover();
                BodyShapeComponent shape = mover == null ? null : mover.bodyShape();
                id = shape == null ? CollisionProfiles.BODY : shape.collisionProfile();
            }
        }
        if (id == null) {
            id = entity.getType().builtInRegistryHolder().getData(BodyProfiles.BODY_PROFILE);
        }
        if (id == null) {
            id = entity.isPickable() ? CollisionProfiles.VANILLA_BODY : CollisionProfiles.NO_COLLISION;
        }
        CollisionProfile profile = CollisionProfiles.get(id);
        if (profile == null) {
            WarnOnce.warn(
                    "body-profile-" + id,
                    "{} is on collision profile '{}', which is not registered "
                            + "— its body answers nothing. Registered: {}",
                    entity.getType().getDescriptionId(),
                    id,
                    CollisionProfiles.ids());
            profile = noCollision();
        }
        return profile;
    }

    private static CollisionProfile noCollision() {
        return CollisionProfiles.get(CollisionProfiles.NO_COLLISION);
    }

    /**
     * The channels this entity's live volumes answer — in the world, switched on — which is what the precise-first
     * rule asks. Recomputed when a volume changes (see {@link #volumesChanged}) or the channel registry renumbers.
     */
    public static long volumeMask(Entity entity) {
        BodyState state = liveState(entity);
        return state == null ? 0L : state.volumeMask;
    }

    /** The object types this entity's live volumes are. */
    public static long volumeTypeMask(Entity entity) {
        BodyState state = liveState(entity);
        return state == null ? 0L : state.volumeTypeMask;
    }

    /** This entity's live volumes — in the world, switched on. Cached with the masks; not to be changed. */
    public static List<ColliderComponent> liveVolumes(Entity entity) {
        BodyState state = liveState(entity);
        return state == null ? List.of() : state.volumes;
    }

    @Nullable
    private static BodyState liveState(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        BodyState state = entity.getData(ESAttachments.BODY);
        int version = CollisionChannels.version();
        if (state.volumeMaskVersion == version) {
            return state;
        }
        long mask = 0L;
        long types = 0L;
        List<ColliderComponent> live = new ArrayList<>(4);
        if (state.collisionEnabled) {
            for (PrefabInstance tree : runtime.all()) {
                for (ColliderComponent volume :
                        tree.root().getComponentsInChildren(ColliderComponent.class, new ArrayList<>(4))) {
                    if (volume.isActive() && volume.isInWorld()) {
                        live.add(volume);
                        mask |= volume.responses().anyMask();
                        types |= volume.objectTypeBit();
                    }
                }
            }
        }
        long[] typeBits = new long[live.size()];
        long[] answers = new long[live.size()];
        for (int i = 0; i < live.size(); i++) {
            typeBits[i] = live.get(i).objectTypeBit();
            answers[i] = live.get(i).responses().anyMask();
        }
        state.volumeMask = mask;
        state.volumeTypeMask = types;
        state.volumeTypes = typeBits;
        state.volumeAnswers = answers;
        state.volumes = live.isEmpty() ? List.of() : List.copyOf(live);
        state.volumeMaskVersion = version;
        return state;
    }

    /**
     * Whether a query asking as {@code channel}, that does not ignore the object types in
     * {@code objectTypes}, should meet this entity's volumes rather than its body: whether one of its
     * live volumes both answers the channel and is one of those types — whether the query would
     * actually meet it. Asking only the first half would make an entity whose volumes the query
     * ignores invisible to that query altogether.
     */
    public static boolean answersByVolumes(Entity entity, String channel, long objectTypes) {
        long bit = CollisionChannels.bit(channel);
        BodyState state = bit == 0L ? null : liveState(entity);
        if (state == null || (state.volumeMask & bit) == 0L || (state.volumeTypeMask & objectTypes) == 0L) {
            return false;
        }
        for (int i = 0; i < state.volumeTypes.length; i++) {
            if ((state.volumeAnswers[i] & bit) != 0L && (state.volumeTypes[i] & objectTypes) != 0L) {
                return true;
            }
        }
        return false;
    }

    /** A volume on this entity went into or out of the world, or changed what it answers. */
    public static void volumesChanged(@Nullable Entity entity) {
        if (entity != null && entity.hasData(ESAttachments.BODY)) {
            entity.getData(ESAttachments.BODY).volumeMaskVersion = -1;
        }
    }

    // ---- the entity's events as a script hears them — Unreal's actor events (ESEvent) ----
    // Each is heard on the entity the script's tree rides, whichever of its mounts raised it.

    /**
     * This entity's attack found something — the attacker's side of a hit. Both sides; the server's is the one that
     * may deal damage ({@code authority}).
     */
    public static final ESEvent<Entity, Hit> ON_HIT = hitEvent(
            "es:body/hit",
            "es.event.body.hit",
            "kg.node.es_on_hit",
            (entity, listener) -> Body.of(entity).onHit(listener::accept),
            true);

    /**
     * Somebody's attack found this entity — told before the attacking window's own actions run, so a guard raised here
     * is already up when they check. Both sides.
     */
    public static final ESEvent<Entity, Hit> ON_TAKE_HIT = hitEvent(
            "es:body/take_hit",
            "es.event.body.take_hit",
            "kg.node.es_on_take_hit",
            (entity, listener) -> Body.of(entity).onTakeHit(listener::accept),
            false);

    private static ESEvent<Entity, Hit> hitEvent(
            String id,
            String label,
            String docs,
            BiFunction<Entity, Consumer<? super Hit>, Subscription> subscribe,
            boolean withTarget) {
        var builder = ESEvent.builder(id, label, Entity.class, Hit.class)
                .docs(docs)
                .category("es.event.category.combat")
                .providedBy("es.event.provider.entity")
                .subscriber(subscribe::apply)
                .locator(ESEventLocators.hostEntity())
                .filter(
                        "window",
                        "es.event.filter.window",
                        TypeHandles.STRING,
                        (window, hit) -> window.equals(hit.window()));
        if (withTarget) {
            builder.param("target", Entity.class, "es.event.param.target", Hit::target);
            // a crate has no entity to be the target: it is this pin, and pushing it is the graph's to do (doc 56 §19)
            builder.param("physicsBody", PhysicsBody.class, "es.event.param.physics_body", Hit::physicsBody);
        }
        return builder.param("attacker", Entity.class, "es.event.param.attacker", Hit::attacker)
                .param("part", String.class, "es.event.param.part", Hit::targetPartName)
                .param("point", Vector3d.class, "es.event.param.point", hit -> position(hit.point()))
                .param("normal", Vector3f.class, "es.event.param.normal", hit -> new Vector3f(hit.normal()))
                .param("blocked", Boolean.class, "es.event.param.blocked", Hit::blocked)
                .param("first", Boolean.class, "es.event.param.first", Hit::firstHitOnTarget)
                .param("authority", Boolean.class, "es.event.param.authority", Hit::authority)
                .param("name", String.class, "es.event.param.window_name", Hit::window)
                .param("causer", Entity.class, "es.event.param.causer", Hit::causer)
                .param("vanilla", Boolean.class, "es.event.param.vanilla", Hit::vanilla)
                .build();
    }

    /**
     * This entity started overlapping another — Unreal's {@code OnActorBeginOverlap}. A script that starts already
     * overlapping something is told so once it has begun, as Unreal's {@code UpdateInitialOverlaps} tells a freshly
     * spawned actor.
     */
    public static final ESEvent<Entity, Overlap> ON_ACTOR_BEGIN_OVERLAP = ESEvent.builder(
                    "es:body/actor_begin_overlap", "es.event.body.actor_begin_overlap", Entity.class, Overlap.class)
            .docs("kg.node.es_on_actor_begin_overlap")
            .category("es.event.category.collision")
            .providedBy("es.event.provider.entity")
            .subscriber((entity, listener) -> Body.of(entity).onBeginOverlap(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("other", Entity.class, "es.event.param.other", Overlap::other)
            .replay(
                    entity -> {
                        List<Overlap> open = new ArrayList<>(0);
                        for (Entity other : Body.of(entity).overlappingEntities()) {
                            open.add(new Overlap(null, entity, other, null));
                        }
                        return open;
                    },
                    (entity, overlap) -> Body.of(entity).isOverlapping(overlap.other()))
            .build();

    /** The last pair between this entity and another ended — Unreal's {@code OnActorEndOverlap}. */
    public static final ESEvent<Entity, Overlap> ON_ACTOR_END_OVERLAP = ESEvent.builder(
                    "es:body/actor_end_overlap", "es.event.body.actor_end_overlap", Entity.class, Overlap.class)
            .docs("kg.node.es_on_actor_end_overlap")
            .category("es.event.category.collision")
            .providedBy("es.event.provider.entity")
            .subscriber((entity, listener) -> Body.of(entity).onEndOverlap(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("other", Entity.class, "es.event.param.other", Overlap::other)
            .closes(ON_ACTOR_BEGIN_OVERLAP)
            .build();

    /**
     * This entity is about to be damaged, and the graph may refuse it ({@code Cancel Damage}) or change it
     * ({@code Set Damage}) — in Unreal an override of {@code TakeDamage}. Server only.
     */
    public static final ESEvent<Entity, DamageEvents.Incoming> ON_DAMAGE_INCOMING = damageParams(
                    ESEvent.builder(
                                    "es:body/damage_incoming",
                                    "es.event.body.damage_incoming",
                                    Entity.class,
                                    DamageEvents.Incoming.class)
                            .docs("kg.node.es_on_damage_incoming")
                            .category("es.event.category.damage")
                            .providedBy("es.event.provider.entity")
                            .side(ESEvent.Side.SERVER)
                            .subscriber((entity, listener) -> Body.of(entity).onDamageIncoming(listener::accept))
                            .locator(ESEventLocators.hostEntity())
                            // what arrives now, with every Set Damage so far
                            .param("amount", Float.class, "es.event.param.amount", DamageEvents.Incoming::amount),
                    DamageEvents.Incoming::info,
                    true)
            .build();

    /**
     * This entity was damaged — Unreal's {@code OnTakeAnyDamage}, the world's damage too: a fall, a creeper, another
     * mod's spell, told apart by {@code origin}. Server only.
     */
    public static final ESEvent<Entity, DamageEvents.Info> ON_ANY_DAMAGE = damageEvent(
                    "es:body/any_damage",
                    "es.event.body.any_damage",
                    "kg.node.es_on_damaged",
                    (body, l) -> body.onAnyDamage(l))
            .build();

    /** Damage that landed somewhere — Unreal's {@code OnTakePointDamage}; told before any damage. Server only. */
    public static final ESEvent<Entity, DamageEvents.Info> ON_POINT_DAMAGE = damageEvent(
                    "es:body/point_damage",
                    "es.event.body.point_damage",
                    "kg.node.es_on_point_damage",
                    (body, l) -> body.onPointDamage(l))
            .param(
                    "hitLocation",
                    Vector3d.class,
                    "es.event.param.hit_location",
                    info -> info.hit() == null
                            ? new Vector3d()
                            : position(info.hit().impactPoint()))
            .param(
                    "hitNormal",
                    Vector3f.class,
                    "es.event.param.hit_normal",
                    info -> info.hit() == null
                            ? new Vector3f(0f, 1f, 0f)
                            : new Vector3f(info.hit().normal()))
            .param(
                    "shotFromDirection",
                    Vector3f.class,
                    "es.event.param.shot_from_direction",
                    info -> toVector(info.direction()))
            .param("hitInfo", HitResult.class, "es.event.param.hit_info", DamageEvents.Info::hit)
            .build();

    /** A blast's damage — Unreal's {@code OnTakeRadialDamage}; told before any damage. Server only. */
    public static final ESEvent<Entity, DamageEvents.Info> ON_RADIAL_DAMAGE = damageEvent(
                    "es:body/radial_damage",
                    "es.event.body.radial_damage",
                    "kg.node.es_on_radial_damage",
                    (body, l) -> body.onRadialDamage(l))
            .param(
                    "epicenter",
                    Vector3d.class,
                    "es.event.param.epicenter",
                    info -> info.radial() == null
                            ? new Vector3d()
                            : position(info.radial().origin()))
            .param("hitInfo", HitResult.class, "es.event.param.hit_info", DamageEvents.Info::hit)
            .build();

    /**
     * Damage this entity dealt — Unreal's {@code OnInstigatedAnyDamage}, sent here to the body that caused it, since a
     * Minecraft mob has no controller to send it to. Server only.
     */
    public static final ESEvent<Entity, DamageEvents.Info> ON_INSTIGATED_ANY_DAMAGE = damageParams(
                    ESEvent.builder(
                                    "es:body/instigated_any_damage",
                                    "es.event.body.instigated_any_damage",
                                    Entity.class,
                                    DamageEvents.Info.class)
                            .docs("kg.node.es_on_instigated_any_damage")
                            .category("es.event.category.damage")
                            .providedBy("es.event.provider.entity")
                            .side(ESEvent.Side.SERVER)
                            .subscriber((entity, listener) -> Body.of(entity).onInstigatedAnyDamage(listener::accept))
                            .locator(ESEventLocators.hostEntity())
                            .param("amount", Float.class, "es.event.param.amount", DamageEvents.Info::amount)
                            .param("victim", Entity.class, "es.event.param.victim", DamageEvents.Info::victim),
                    info -> info,
                    false)
            .build();

    private static ESEvent.Builder<Entity, DamageEvents.Info> damageEvent(
            String id,
            String label,
            String docs,
            BiFunction<Body, Consumer<DamageEvents.Info>, Subscription> subscribe) {
        return damageParams(
                ESEvent.builder(id, label, Entity.class, DamageEvents.Info.class)
                        .docs(docs)
                        .category("es.event.category.damage")
                        .providedBy("es.event.provider.entity")
                        .side(ESEvent.Side.SERVER)
                        .subscriber((entity, listener) -> subscribe.apply(Body.of(entity), listener::accept))
                        .locator(ESEventLocators.hostEntity())
                        .param("amount", Float.class, "es.event.param.amount", DamageEvents.Info::amount),
                info -> info,
                true);
    }

    /** What every damage event hands over, read off its {@link DamageEvents.Info}. */
    private static <P> ESEvent.Builder<Entity, P> damageParams(
            ESEvent.Builder<Entity, P> builder, Function<P, DamageEvents.Info> info, boolean withAttacker) {
        builder.param("damageType", String.class, "es.event.param.damage_type", p -> info.apply(p)
                .damageType());
        if (withAttacker) {
            builder.param("attacker", Entity.class, "es.event.param.attacker", p -> info.apply(p)
                    .attacker());
        }
        return builder.param("causer", Entity.class, "es.event.param.causer", p -> info.apply(p)
                        .causer())
                .param("origin", String.class, "es.event.param.origin", p -> info.apply(p)
                        .origin()
                        .name())
                .param("part", String.class, "es.event.param.part", p -> info.apply(p)
                        .partName())
                .param("window", String.class, "es.event.param.window", p -> info.apply(p)
                        .window())
                .param("source", DamageSource.class, "es.event.param.damage_source", p -> info.apply(p)
                        .source());
    }

    /** A point in the level, whole: a float would step by blocks far from the origin (doc 91). */
    private static Vector3d position(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    private static Vector3f toVector(Vec3 v) {
        return new Vector3f((float) v.x, (float) v.y, (float) v.z);
    }
}
