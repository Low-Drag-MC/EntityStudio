package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * <b>An entity as the collision layer sees it</b> — its own box, and the volumes it carries
 * (doc 41 §3.4). Every entity has one, vanilla or ours: the box is {@code es:body}, and a query meets
 * it exactly as it meets a volume.
 *
 * <h2>⭐ Precise first</h2>
 *
 * <p>For a channel or profile query, an entity's body takes part only when the entity has <b>no</b>
 * volume in the world that the query would meet — one that answers the channel and whose type the
 * query does not ignore. With one, the query meets the volumes and not the box around them. This is
 * Unreal's "the capsule ignores the weapon channel, the mesh answers it" made dynamic: a server that
 * is not posing a rig has no live hurt boxes, and the rig is then hit on its body instead of not at
 * all.
 *
 * <p>A lightweight view: the state lives in an attachment ({@link BodyState}) that is only made when
 * something is written, so asking about an entity nobody touched costs no allocation beyond this.
 */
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
     * The entity's own switch — Unreal's {@code SetActorEnableCollision}: off takes its body and every
     * volume it carries out of every query and every overlap. It does not touch vanilla movement.
     */
    public boolean isCollisionEnabled() {
        return enabled(entity);
    }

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
     * Whether the body takes part in overlap events — Unreal's {@code bGenerateOverlapEvents} on a Pawn's
     * capsule, on by default so a trigger sees whoever walks in. Off, no volume notices it any more, and
     * the pairs it is in end on the spot, as a volume's own switch ends its pairs. Its own volumes keep
     * their own switches.
     *
     * <p>⚠️ Unreal ends them at each side's next overlap update instead ({@code PrimitiveComponent.cpp:
     * 4667–4680}); ours are ended at once for the same reason {@link #setCollisionEnabled} ends them.
     */
    public boolean isGeneratingOverlapEvents() {
        return generatesOverlapEvents(entity);
    }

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
     * <b>This entity started overlapping another</b> — Unreal's {@code OnActorBeginOverlap}: the first
     * pair between the two began, a volume of one against a volume or the body of the other. Both
     * entities hear it, each with itself as {@link Overlap#self()}. Never between an entity and itself.
     */
    public Subscription onBeginOverlap(Consumer<Overlap> listener) {
        return events().beginOverlap.add(listener);
    }

    /** The last pair between this entity and another ended — Unreal's {@code OnActorEndOverlap}. */
    public Subscription onEndOverlap(Consumer<Overlap> listener) {
        return events().endOverlap.add(listener);
    }

    /**
     * The entities this one overlaps, as its {@link #onBeginOverlap} listeners were told — Unreal's
     * {@code AActor::GetOverlappingActors}. Never itself.
     */
    public List<Entity> overlappingEntities() {
        OverlapLedger ledger = OverlapLedger.of(entity.level());
        return ledger == null ? List.of() : ledger.overlapping(entity);
    }

    /** Whether this entity overlaps {@code other} — Unreal's {@code AActor::IsOverlappingActor}. */
    public boolean isOverlapping(Entity other) {
        OverlapLedger ledger = OverlapLedger.of(entity.level());
        return ledger != null && other != null && ledger.overlapping(entity, other);
    }

    /**
     * <b>One of this entity's volumes started overlapping something</b> — every volume it carries,
     * on every mount, including ones added later: the volume-level event without having to find the
     * volume first. Includes a pair between two of its own volumes, as Unreal's component events do.
     */
    public Subscription onComponentBeginOverlap(Consumer<Overlap> listener) {
        return events().componentBeginOverlap.add(listener);
    }

    public Subscription onComponentEndOverlap(Consumer<Overlap> listener) {
        return events().componentEndOverlap.add(listener);
    }

    /** <b>This entity's attack found something</b> — the attacker's side of a hit. */
    public Subscription onHit(Consumer<Hit> listener) {
        return events().hit.add(listener);
    }

    /**
     * <b>Somebody's attack found this entity</b> — the defender's side, told before the attacking
     * window's own actions run, so it can still change what they will do. {@link Hit#blocked()} says
     * whether one of its volumes stopped it.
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

    private BodyEvents events() {
        BodyState state = entity.getData(ESAttachments.BODY);
        if (state.events == null) {
            state.events = new BodyEvents();
        }
        return state.events;
    }

    /**
     * The entity's delegates to <b>send</b> on, or null when nobody ever subscribed — so sending to an
     * entity nobody listens to makes no attachment and allocates nothing.
     */
    @Nullable
    public static BodyEvents events(@Nullable Entity entity) {
        return entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY).events : null;
    }

    // ---- the hot-path helpers the query layer uses: no view, no allocation ----

    /**
     * Whether this entity takes part in collision at all; a tree riding nothing has no switch to be off.
     *
     * <p>⚠️ A spectator never does — its body nor the volumes it carries: vanilla leaves it out of every pick
     * and every projectile ({@code EntitySelector.NO_SPECTATORS}, {@code Player.canBeHitByProjectile}), and one
     * flying through a trigger opened pairs, took attack hits and turned up in Overlap Actors.
     */
    public static boolean enabled(@Nullable Entity entity) {
        if (entity != null && entity.isSpectator()) {
            return false;
        }
        BodyState state = entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY) : null;
        return state == null || state.collisionEnabled;
    }

    /** See {@link #isGeneratingOverlapEvents()}. */
    public static boolean generatesOverlapEvents(@Nullable Entity entity) {
        BodyState state = entity != null && entity.hasData(ESAttachments.BODY) ? entity.getData(ESAttachments.BODY) : null;
        return state == null || state.generateOverlapEvents;
    }

    /**
     * The profile an entity's body answers queries as: a Java override for this entity; else, for an
     * entity of ours, the driving prefab's {@code body_shape}; else the data map
     * {@code entitystudio:body_profile}; else {@code VanillaBody} for something vanilla lets you aim at
     * and {@code NoCollision} for the rest.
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
            WarnOnce.warn("body-profile-" + id, "[es] {} is on collision profile '{}', which is not registered "
                    + "— its body answers nothing. Registered: {}", entity.getType().getDescriptionId(), id,
                    CollisionProfiles.ids());
            profile = noCollision();
        }
        return profile;
    }

    private static CollisionProfile noCollision() {
        return CollisionProfiles.get(CollisionProfiles.NO_COLLISION);
    }

    /**
     * The channels this entity's <b>live</b> volumes answer — in the world, switched on — which is
     * what the precise-first rule asks. Recomputed when a volume changes (see
     * {@link #volumesChanged}) or the channel registry renumbers.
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
                for (ColliderComponent volume : tree.root().getComponentsInChildren(
                        ColliderComponent.class, new ArrayList<>(4))) {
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
}
