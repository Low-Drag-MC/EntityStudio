package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.Thrown;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ExposeOnSpawn;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What an ability aims with — Unreal's {@code AGameplayAbilityTargetActor}: put up by {@code Wait Target Data}, it
 * follows the player's aim (or does its work on the server), and confirmed hands back target data; cancelled, it hands
 * back nothing.
 *
 * <p>A component on a prefab standing in the world by itself ({@link LocalPrefabs}), as Unreal's is an actor: the
 * prefab is the class. The built-in ones ({@link TargetActorClasses}) are Unreal's native classes; a prefab of your
 * own with one at its root is a Blueprint subclass. What {@code Wait Target Data} may set when it spawns one is
 * marked {@link ExposeOnSpawn}, Unreal's pins.
 *
 * <p>Nothing on another machine sees it: Unreal's replicates only when the class says so, which none of the shipped
 * ones does, and ours never does.
 */
public abstract class GameplayAbilityTargetActor extends ESComponent {

    /**
     * The server does the targeting, the aiming player only confirms — Unreal's
     * {@code ShouldProduceTargetDataOnServer}: a class default, read off the class before one is spawned.
     */
    @Configurable(
            name = "es.target_actor.should_produce_target_data_on_server",
            tips = "es.target_actor.should_produce_target_data_on_server.tips")
    protected boolean shouldProduceTargetDataOnServer;

    /** Where the aim starts — Unreal's {@code StartLocation}. The world's origin until it is given one, as Unreal's. */
    @ExposeOnSpawn(name = "es.target_actor.start_location", tips = "es.target_actor.start_location.tips")
    protected TargetingLocation startLocation = TargetingLocation.literal(Vec3.ZERO);

    /** What to put up where the aim lands — Unreal's {@code ReticleClass}: a prefab with a World Reticle at its root. */
    @Configurable(name = "es.target_actor.reticle_class", tips = "es.target_actor.reticle_class.tips")
    @ESAssetRef(ESAssetKinds.PREFAB_ID)
    @ExposeOnSpawn
    protected AssetRef reticleClass = AssetRef.EMPTY;

    /** How large the area the reticle marks is — Unreal's {@code ReticleParams.AOEScale}. */
    @ExposeOnSpawn(name = "es.target_actor.reticle_aoe_scale", tips = "es.target_actor.reticle_aoe_scale.tips")
    protected final Vector3f reticleAoeScale = new Vector3f();

    /** Which bodies count — Unreal's {@code Filter}; none keeps every one, as Unreal's empty handle does. */
    @ExposeOnSpawn(name = "es.target_actor.filter", tips = "es.target_actor.filter.tips")
    @Nullable
    protected TargetDataFilter filter;

    /** Draws its workings — Unreal's {@code bDebug}. */
    @Configurable(name = "es.target_actor.debug", tips = "es.target_actor.debug.tips")
    @ExposeOnSpawn
    protected boolean debug;

    /** Unreal's {@code bDestroyOnConfirmation}: set by code, not by a class. */
    protected boolean destroyOnConfirmation = true;

    @Nullable
    protected AbilityActivation owningAbility;

    @Nullable
    protected Entity sourceActor;
    /** Unreal's {@code PrimaryPC}: the player steering the ability's body, or null for a body nobody steers. */
    @Nullable
    protected Player primaryPC;

    private final List<Consumer<TargetDataHandle>> targetDataReady = new ArrayList<>(1);
    private final List<Consumer<TargetDataHandle>> canceled = new ArrayList<>(1);
    private final List<Subscription> localBindings = new ArrayList<>(2);

    @Nullable
    private Subscription replicatedConfirmBinding;

    @Nullable
    private Subscription replicatedCancelBinding;

    private boolean boundLocally;
    private boolean boundRemotely;
    private boolean destroyed;

    // ---- what a spawner may set (ExposeOnSpawn), from Java ----

    public void setStartLocation(TargetingLocation location) {
        this.startLocation = location == null ? TargetingLocation.literal(Vec3.ZERO) : location;
    }

    /** Read through this, never the field: a spawn pin wired to an unset value writes null past the setter. */
    public TargetingLocation startLocation() {
        return startLocation == null ? TargetingLocation.literal(Vec3.ZERO) : startLocation;
    }

    /** The prefab to show where it aims, and its area scale — Unreal's {@code ReticleClass} / {@code ReticleParams}. */
    public void setReticle(@Nullable ResourceLocation prefab, Vector3f aoeScale) {
        this.reticleClass = prefab == null ? AssetRef.EMPTY : AssetRef.of(prefab.toString());
        this.reticleAoeScale.set(aoeScale == null ? new Vector3f() : aoeScale);
    }

    @Nullable
    public ResourceLocation reticleClass() {
        return reticleClass.ref().isEmpty() ? null : ResourceLocation.tryParse(reticleClass.ref());
    }

    public void setFilter(@Nullable TargetDataFilter filter) {
        this.filter = filter;
    }

    public void setDebug(boolean debug) {
        this.debug = debug;
    }

    public void setDestroyOnConfirmation(boolean destroyOnConfirmation) {
        this.destroyOnConfirmation = destroyOnConfirmation;
    }

    public void setShouldProduceTargetDataOnServer(boolean onServer) {
        this.shouldProduceTargetDataOnServer = onServer;
    }

    public final boolean shouldProduceTargetDataOnServer() {
        return shouldProduceTargetDataOnServer;
    }

    public final boolean destroyOnConfirmation() {
        return destroyOnConfirmation;
    }

    // ---- where it is and whose ----

    @Nullable
    public Entity sourceActor() {
        return sourceActor;
    }

    @Nullable
    public AbilityActivation owningAbility() {
        return owningAbility;
    }

    @Nullable
    public Player primaryPC() {
        return primaryPC;
    }

    /** Where it stands — its prefab's place, which a trace moves to where it aims. */
    public Vec3 position() {
        PrefabInstance tree = tree();
        return tree == null ? Vec3.ZERO : tree.placedPosition();
    }

    protected void setPosition(Vec3 at) {
        PrefabInstance tree = tree();
        if (tree != null) {
            tree.place(at, tree.placedRotation());
        }
    }

    /** Unreal's {@code InitializeTargetActor}: whose player aims it. */
    public void setPrimaryPC(@Nullable Player player) {
        this.primaryPC = player;
    }

    /** Whether a body passes this actor's filter — Unreal's {@code Filter.FilterPassesForActor}. */
    protected boolean passesFilter(@Nullable Entity body) {
        return body != null && (filter == null || filter.passes(body));
    }

    // ---- the lifecycle Unreal's task drives ----

    /** Unreal's {@code StartTargeting}: the ability it aims for. */
    public void startTargeting(AbilityActivation ability) {
        this.owningAbility = ability;
    }

    /** Unreal's {@code IsConfirmTargetingAllowed}: whether a confirm now goes through. */
    public boolean isConfirmTargetingAllowed() {
        return true;
    }

    /**
     * Unreal's {@code ConfirmTargetingAndContinue}: the data is produced and handed on, without ending — the base
     * produces nothing, and only when a confirm is allowed ({@link #mayConfirm}), as Unreal's asks again.
     */
    public void confirmTargetingAndContinue() {
        if (mayConfirm()) {
            broadcastTargetDataReady(TargetDataHandle.EMPTY);
        }
    }

    /**
     * Confirmed — Unreal's {@code ConfirmTargeting}: if a confirm is allowed now, the data is produced and the actor
     * goes away.
     *
     * <p>If it is not, it binds itself again and keeps listening — a deviation from Unreal (doc 41 §17.10.4 #3):
     * Unreal's player confirm is a one-shot list emptied before anybody is told, so a refused confirm (a ground trace
     * on no ground) would be the last it ever heard. A check that throws is a refusal too ({@link #mayConfirm}).
     */
    public void confirmTargeting() {
        if (replicatedConfirmBinding != null) {
            replicatedConfirmBinding.close();
            replicatedConfirmBinding = null;
        }
        if (mayConfirm()) {
            Throwable thrown = null;
            try {
                confirmTargetingAndContinue();
            } catch (Throwable e) {
                thrown = e; // whatever it is, handed on once the actor has gone
            }
            // gone whatever making the data threw: the confirm list it was bound on is already emptied, so nothing but
            // a cancel or its ability's end would take it down. What its going throws is kept under the trace's throw,
            // as a try-with-resources keeps what closing threw
            if (destroyOnConfirmation) {
                try {
                    destroy();
                } catch (Throwable e) {
                    thrown = Thrown.first(thrown, e);
                }
            }
            Thrown.handOn(thrown);
            return;
        }
        AbilityActivation ability = owningAbility;
        if (ability == null || destroyed) {
            return;
        }
        // the same way it was bound: the player's next click, or the next confirm their copy sends
        AbilitySystemComponent system = ability.system();
        if (boundLocally) {
            localBindings.add(system.addGenericLocalConfirmCallback(this::confirmTargeting));
        } else if (boundRemotely) {
            replicatedConfirmBinding = system.addReplicatedEventListener(
                    GenericReplicatedEvent.GENERIC_CONFIRM,
                    ability.spec().handle(),
                    ability.activationKey(),
                    this::confirmTargeting);
        }
    }

    /**
     * {@link #onReplicatedTargetDataReceived}, as the server's wait of {@code run} asks it: a throw is a no, said once
     * by {@code run}'s ability (the aim may come before the actor starts targeting for it), so the aim turns into a
     * cancel. Final: a subclass says by {@link #onReplicatedTargetDataReceived}.
     */
    public final boolean acceptsReplicatedTargetData(TargetDataHandle data, AbilityActivation run) {
        try {
            return onReplicatedTargetDataReceived(data);
        } catch (Exception | LinkageError e) {
            said("check of a player's aim", e, run);
            return false;
        }
    }

    /**
     * Whether a confirm goes through now — {@link #isConfirmTargetingAllowed}, as everything here asks it (the
     * player's confirm, {@link #confirmTargetingAndContinue}, Target Confirm): a check that throws is a no, said once.
     * Final: a subclass says whether by {@link #isConfirmTargetingAllowed}.
     */
    public final boolean mayConfirm() {
        try {
            return isConfirmTargetingAllowed();
        } catch (Exception | LinkageError e) {
            said("confirm check", e, owningAbility);
            return false;
        }
    }

    /** What this actor's own code threw where it was caught, said once for this side, the ability and the place. */
    private void said(String what, Throwable e, @Nullable AbilityActivation ability) {
        StackTraceElement[] at = e.getStackTrace();
        Level level = level();
        boolean server = ability != null ? ability.system().isAuthority() : level == null || !level.isClientSide();
        String named = ability == null ? "?" : ability.spec().def().id();
        WarnOnce.warn(
                "target-actor-threw-" + (server ? "server" : "client") + "-" + named + "-" + what + "#"
                        + e.getClass().getName() + "@" + (at.length == 0 ? "?" : at[0].toString()),
                e,
                "the {} of a target actor of '{}' threw; it goes on all the same",
                what,
                named);
    }

    /**
     * Unreal's {@code CancelTargeting}: it hands back nothing and goes away — whatever its cancel listeners throw,
     * since the player's cancel it was bound on is used up. What its going throws is kept under the listener's throw.
     */
    public void cancelTargeting() {
        if (replicatedCancelBinding != null) {
            replicatedCancelBinding.close();
            replicatedCancelBinding = null;
        }
        Throwable thrown = null;
        try {
            tellEach("cancel", canceled, TargetDataHandle.EMPTY);
        } catch (Throwable e) {
            thrown = e;
        }
        try {
            destroy();
        } catch (Throwable e) {
            thrown = Thrown.first(thrown, e);
        }
        Thrown.handOn(thrown);
    }

    /**
     * Unreal's {@code ShouldProduceTargetData}: the aiming player's own copy, or anywhere when the server
     * does the targeting.
     */
    public boolean shouldProduceTargetData() {
        return (primaryPC != null && primaryPC.isLocalPlayer()) || shouldProduceTargetDataOnServer;
    }

    /**
     * Whether this copy makes the data — {@link #shouldProduceTargetData}, as the wait asks it: a check that throws is
     * a no, said once, and the wait treats this as a copy that does not make the data. Final: a subclass says by
     * {@link #shouldProduceTargetData}.
     */
    public final boolean producesTargetData() {
        try {
            return shouldProduceTargetData();
        } catch (Exception | LinkageError e) {
            said("check of whether it makes the data", e, owningAbility);
            return false;
        }
    }

    /**
     * Listens for the confirm and cancel — Unreal's {@code BindToConfirmCancelInputs}: the player's own buttons on the
     * copy they steer, the confirm and cancel that copy sends on the server's — a signal that already came answered at
     * once.
     */
    public void bindToConfirmCancelInputs() {
        AbilityActivation ability = owningAbility;
        if (ability == null) {
            return;
        }
        AbilitySystemComponent system = ability.system();
        if (system.isLocallyControlled()) {
            boundLocally = true;
            localBindings.add(system.addGenericLocalConfirmCallback(this::confirmTargeting));
            localBindings.add(system.addGenericLocalCancelCallback(this::cancelTargeting));
            return;
        }
        boundRemotely = true;
        int handle = ability.spec().handle();
        replicatedConfirmBinding = system.addReplicatedEventListener(
                GenericReplicatedEvent.GENERIC_CONFIRM, handle, ability.activationKey(), this::confirmTargeting);
        replicatedCancelBinding = system.addReplicatedEventListener(
                GenericReplicatedEvent.GENERIC_CANCEL, handle, ability.activationKey(), this::cancelTargeting);
        if (system.callReplicatedEventDelegateIfSet(
                GenericReplicatedEvent.GENERIC_CONFIRM, handle, ability.activationKey())) {
            return;
        }
        system.callReplicatedEventDelegateIfSet(GenericReplicatedEvent.GENERIC_CANCEL, handle, ability.activationKey());
    }

    /**
     * Unreal's {@code OnReplicatedTargetDataReceived}: the server's say over what a client aimed at. True keeps it;
     * false turns it into a cancel. Nobody tells the client its aim was refused — Unreal's, copied (doc 41 §17.10.4
     * #9).
     */
    public boolean onReplicatedTargetDataReceived(TargetDataHandle data) {
        return true;
    }

    /**
     * Unreal's actor {@code Tick}: every frame on a client, where the aim is followed (a tick is a twentieth of
     * a second too slow for a reticle), every tick on the server.
     */
    public void tick(float deltaSeconds) {}

    /** Final, as {@link #updateFrame} is: a subclass ticks in {@link #tick}, which this asks as the level runs it. */
    @Override
    public final void updateTick(float deltaSeconds) {
        Level level = level();
        if (level != null && !level.isClientSide() && !destroyed) {
            ticked(deltaSeconds);
        }
    }

    @Override
    public final void updateFrame(float deltaSeconds) {
        if (!destroyed) {
            ticked(deltaSeconds);
        }
    }

    /**
     * {@link #tick}, as the level runs it: what it throws is said once and it is ticked again next time, as a
     * Blueprint's broken Tick is — nothing further out on the level's tick catches it.
     */
    private void ticked(float deltaSeconds) {
        try {
            tick(deltaSeconds);
        } catch (Exception | LinkageError e) {
            said("tick", e, owningAbility);
        }
    }

    /** Hears the data this actor produces — Unreal's {@code TargetDataReadyDelegate}. */
    public Subscription onTargetDataReady(Consumer<TargetDataHandle> listener) {
        targetDataReady.add(listener);
        return Subscription.once(() -> targetDataReady.remove(listener));
    }

    /** Hears it cancelled — Unreal's {@code CanceledDelegate}. */
    public Subscription onCanceled(Consumer<TargetDataHandle> listener) {
        canceled.add(listener);
        return Subscription.once(() -> canceled.remove(listener));
    }

    protected void broadcastTargetDataReady(TargetDataHandle data) {
        tellEach("data", targetDataReady, data);
    }

    /**
     * Tells each of {@code listeners} there as the telling began and not taken out meanwhile, as Unreal's broadcast
     * skips what was unbound while it ran. A listener's throw (an exception, or a class it reaches that is not there)
     * is said once and the rest are still told, as a Blueprint's broken handler costs Unreal's broadcast nothing.
     * (First to last, where Unreal's native broadcast goes the last added first — with the other orders, waiting on
     * the user's word.)
     */
    private void tellEach(String what, List<Consumer<TargetDataHandle>> listeners, TargetDataHandle data) {
        for (Consumer<TargetDataHandle> listener : List.copyOf(listeners)) {
            if (!holds(listeners, listener)) {
                continue;
            }
            try {
                listener.accept(data);
            } catch (Exception | LinkageError e) {
                StackTraceElement[] at = e.getStackTrace();
                AbilityActivation ability = owningAbility;
                Level level = level();
                boolean server =
                        ability != null ? ability.system().isAuthority() : level == null || !level.isClientSide();
                String named = ability == null ? "?" : ability.spec().def().id();
                WarnOnce.warn(
                        "target-actor-listener-threw-" + (server ? "server" : "client")
                                + "-" + named + "-" + what + "#" + e.getClass().getName() + "@"
                                + (at.length == 0 ? "?" : at[0].toString()),
                        e,
                        "something listening for the {} of a target actor of '{}' threw; the others are told all the same",
                        what,
                        named);
            }
        }
    }

    /** Whether {@code listener} itself is still in {@code listeners} — by identity, as one was added. */
    private static boolean holds(List<?> listeners, Object listener) {
        for (Object held : listeners) {
            if (held == listener) {
                return true;
            }
        }
        return false;
    }

    /**
     * Goes away — Unreal's {@code Destroy}: its prefab is taken out of the world. Safe to call twice.
     *
     * <p>Its own end of play runs whatever the tree's going throws: a component of its prefab that throws as it is
     * switched off stops the tree's walk before it reaches this one, and the tree, marked gone, is never walked again.
     * What the tree threw still goes on to the caller. Final, as {@link #onDestroy} is: a subclass takes down what it
     * showed in {@link #onEndPlay}.
     */
    public final void destroy() {
        PrefabInstance tree = tree();
        try {
            if (tree != null && tree.isPlaced()) {
                LocalPrefabs.destroy(tree);
            }
        } finally {
            endPlay(); // once: a no-op when the tree's going already reached it
        }
    }

    /** Unreal's {@code EndPlay}, whichever way the prefab went — destroyed, or taken down with its level. */
    @Override
    public final void onDestroy() {
        endPlay();
    }

    /**
     * The player's buttons and the server's waits are let go (while bound they would take a confirm meant for
     * anything else), it leaves the ability system's list of spawned actors, and whatever it showed is taken down —
     * a throw from {@link #onEndPlay} is said once: its going is a teardown, and Unreal's {@code EndPlay} has no
     * exception to hand anybody.
     */
    private void endPlay() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        localBindings.forEach(Subscription::close);
        localBindings.clear();
        if (replicatedConfirmBinding != null) {
            replicatedConfirmBinding.close();
            replicatedConfirmBinding = null;
        }
        if (replicatedCancelBinding != null) {
            replicatedCancelBinding.close();
            replicatedCancelBinding = null;
        }
        if (owningAbility != null) {
            owningAbility.system().forgetSpawnedTargetActor(this);
        }
        try {
            onEndPlay();
        } catch (Exception | LinkageError e) {
            said("end of play", e, owningAbility);
        }
    }

    /** What a subclass takes down with it — a reticle. */
    protected void onEndPlay() {}

    public final boolean isDestroyed() {
        return destroyed;
    }
}
