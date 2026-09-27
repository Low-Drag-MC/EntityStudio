package com.lowdragmc.entitystudio.runtime.ability.target;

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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * <b>What an ability aims with</b> — Unreal's {@code AGameplayAbilityTargetActor}
 * ({@code GameplayAbilityTargetActor.cpp}): put up by {@code Wait Target Data}, it follows the player's aim (or
 * does its work on the server), and when it is confirmed it hands back target data; cancelled, it hands back
 * nothing.
 *
 * <p><b>A component on a prefab standing in the world by itself</b> ({@link LocalPrefabs}), as Unreal's is an
 * actor spawned into it: the prefab is the class. The built-in ones ({@link TargetActorClasses}) are Unreal's
 * native classes; a prefab of your own with one of these at its root is a Blueprint subclass — its defaults in
 * the Details panel, its look beside it, a script on it for {@code Begin Play} and {@code Tick}. What
 * {@code Wait Target Data} may set when it spawns one is marked {@link ExposeOnSpawn}, Unreal's pins.
 *
 * <p>⚠️ Nothing on another machine sees it: Unreal's replicates only when the class says so, which none of the
 * shipped ones does, and ours never does.
 */
public abstract class GameplayAbilityTargetActor extends ESComponent {

    /**
     * The server does the targeting, the aiming player only confirms — Unreal's
     * {@code ShouldProduceTargetDataOnServer}: a class default, read off the class before one is spawned.
     */
    @Configurable(name = "es.target_actor.should_produce_target_data_on_server",
            tips = "es.target_actor.should_produce_target_data_on_server.tips")
    protected boolean shouldProduceTargetDataOnServer;

    /** Where the aim starts — Unreal's {@code StartLocation}. ⚠️ The world's origin until it is given one, as Unreal's. */
    @ExposeOnSpawn(name = "es.target_actor.start_location")
    protected TargetingLocation startLocation = TargetingLocation.literal(Vec3.ZERO);

    /** What to put up where the aim lands — Unreal's {@code ReticleClass}: a prefab with a World Reticle at its root. */
    @Configurable(name = "es.target_actor.reticle_class", tips = "es.target_actor.reticle_class.tips")
    @ESAssetRef(ESAssetKinds.PREFAB_ID)
    @ExposeOnSpawn
    protected AssetRef reticleClass = AssetRef.EMPTY;

    /** How large the area the reticle marks is — Unreal's {@code ReticleParams.AOEScale}. */
    @ExposeOnSpawn(name = "es.target_actor.reticle_aoe_scale")
    protected final Vector3f reticleAoeScale = new Vector3f();

    /** Which bodies count — Unreal's {@code Filter}; none keeps every one, as Unreal's empty handle does. */
    @ExposeOnSpawn(name = "es.target_actor.filter")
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
    private final List<Runnable> localBindings = new ArrayList<>(2);
    @Nullable
    private Runnable replicatedConfirmBinding;
    @Nullable
    private Runnable replicatedCancelBinding;
    private boolean boundLocally;
    private boolean boundRemotely;
    private boolean destroyed;

    // ---- what a spawner may set (ExposeOnSpawn), from Java ----

    public void setStartLocation(TargetingLocation location) {
        this.startLocation = location == null ? TargetingLocation.literal(Vec3.ZERO) : location;
    }

    /** ⚠️ Read through this, never the field: a spawn pin wired to an unset value writes null past the setter. */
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

    public boolean shouldProduceTargetDataOnServer() {
        return shouldProduceTargetDataOnServer;
    }

    public boolean destroyOnConfirmation() {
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

    @Nullable
    public Level level() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.level();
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
     * Unreal's {@code ConfirmTargetingAndContinue}: the data is produced and handed on, without asking
     * whether a confirm is allowed and without ending — the base produces nothing.
     */
    public void confirmTargetingAndContinue() {
        if (isConfirmTargetingAllowed()) {
            broadcastTargetDataReady(TargetDataHandle.EMPTY);
        }
    }

    /**
     * <b>Confirmed</b> — Unreal's {@code ConfirmTargeting} ({@code GameplayAbilityTargetActor.cpp:74–95}):
     * if a confirm is allowed now, the data is produced and the actor goes away.
     *
     * <p>⚠️⚠️ And if it is not, <b>it keeps listening</b> — ours (§17.10.4 #3). Unreal's player confirm is a
     * one-shot list the ability system empties before it tells anybody, so a confirm the actor refused (a
     * ground trace on no ground) used to be the last one it ever heard: the circle stayed up, red, and no
     * click did anything. The actor binds itself again when it refuses.
     */
    public void confirmTargeting() {
        if (replicatedConfirmBinding != null) {
            replicatedConfirmBinding.run();
            replicatedConfirmBinding = null;
        }
        if (isConfirmTargetingAllowed()) {
            confirmTargetingAndContinue();
            if (destroyOnConfirmation) {
                destroy();
            }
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
            replicatedConfirmBinding = system.addReplicatedEventListener(GenericReplicatedEvent.GENERIC_CONFIRM,
                    ability.spec().handle(), ability.activationKey(), this::confirmTargeting);
        }
    }

    /** Unreal's {@code CancelTargeting}: it hands back nothing, and goes away. */
    public void cancelTargeting() {
        if (replicatedCancelBinding != null) {
            replicatedCancelBinding.run();
            replicatedCancelBinding = null;
        }
        for (Consumer<TargetDataHandle> listener : List.copyOf(canceled)) {
            listener.accept(TargetDataHandle.EMPTY);
        }
        destroy();
    }

    /**
     * Unreal's {@code ShouldProduceTargetData}: the aiming player's own copy, or anywhere when the server
     * does the targeting.
     */
    public boolean shouldProduceTargetData() {
        return (primaryPC != null && primaryPC.isLocalPlayer()) || shouldProduceTargetDataOnServer;
    }

    /**
     * <b>Listens for the confirm and cancel</b> — Unreal's {@code BindToConfirmCancelInputs}
     * ({@code GameplayAbilityTargetActor.cpp:141–173}): the player's own buttons on the copy they steer,
     * the confirm and cancel that copy sends on the server's — a signal that already came answered at once.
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
        replicatedConfirmBinding = system.addReplicatedEventListener(GenericReplicatedEvent.GENERIC_CONFIRM, handle,
                ability.activationKey(), this::confirmTargeting);
        replicatedCancelBinding = system.addReplicatedEventListener(GenericReplicatedEvent.GENERIC_CANCEL, handle,
                ability.activationKey(), this::cancelTargeting);
        if (system.callReplicatedEventDelegateIfSet(GenericReplicatedEvent.GENERIC_CONFIRM, handle, ability.activationKey())) {
            return;
        }
        system.callReplicatedEventDelegateIfSet(GenericReplicatedEvent.GENERIC_CANCEL, handle, ability.activationKey());
    }

    /**
     * Unreal's {@code OnReplicatedTargetDataReceived}: the server's say over what a client aimed at. True
     * keeps it; false turns it into a cancel. ⚠️ Nobody tells the client its aim was refused — Unreal's,
     * copied (§17.10.4 #9).
     */
    public boolean onReplicatedTargetDataReceived(TargetDataHandle data) {
        return true;
    }

    /**
     * Unreal's actor {@code Tick}: every frame on a client, where the aim is followed (a tick is a twentieth of
     * a second too slow for a reticle), every tick on the server.
     */
    public void tick(float deltaSeconds) {
    }

    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level != null && !level.isClientSide() && !destroyed) {
            tick(deltaSeconds);
        }
    }

    @Override
    public void updateFrame(float deltaSeconds) {
        if (!destroyed) {
            tick(deltaSeconds);
        }
    }

    /** Hears the data this actor produces — Unreal's {@code TargetDataReadyDelegate}. */
    public Runnable onTargetDataReady(Consumer<TargetDataHandle> listener) {
        targetDataReady.add(listener);
        return () -> targetDataReady.remove(listener);
    }

    /** Hears it cancelled — Unreal's {@code CanceledDelegate}. */
    public Runnable onCanceled(Consumer<TargetDataHandle> listener) {
        canceled.add(listener);
        return () -> canceled.remove(listener);
    }

    protected void broadcastTargetDataReady(TargetDataHandle data) {
        for (Consumer<TargetDataHandle> listener : List.copyOf(targetDataReady)) {
            listener.accept(data);
        }
    }

    /** <b>Goes away</b> — Unreal's {@code Destroy}: its prefab is taken out of the world. Safe to call twice. */
    public void destroy() {
        PrefabInstance tree = tree();
        if (tree != null && tree.isPlaced()) {
            LocalPrefabs.destroy(tree);
        } else {
            endPlay();
        }
    }

    /** Unreal's {@code EndPlay}, whichever way the prefab went — destroyed, or taken down with its level. */
    @Override
    public void onDestroy() {
        endPlay();
    }

    /**
     * The player's buttons and the server's waits are let go (while bound they would take a confirm meant for
     * anything else), it leaves the ability system's list of spawned actors, and whatever it showed is taken
     * down.
     */
    private void endPlay() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        localBindings.forEach(Runnable::run);
        localBindings.clear();
        if (replicatedConfirmBinding != null) {
            replicatedConfirmBinding.run();
            replicatedConfirmBinding = null;
        }
        if (replicatedCancelBinding != null) {
            replicatedCancelBinding.run();
            replicatedCancelBinding = null;
        }
        if (owningAbility != null) {
            owningAbility.system().forgetSpawnedTargetActor(this);
        }
        onEndPlay();
    }

    /** What a subclass takes down with it — a reticle. */
    protected void onEndPlay() {
    }

    public boolean isDestroyed() {
        return destroyed;
    }
}
