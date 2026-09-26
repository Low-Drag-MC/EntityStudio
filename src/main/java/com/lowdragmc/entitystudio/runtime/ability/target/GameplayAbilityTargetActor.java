package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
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
 * ({@code GameplayAbilityTargetActor.cpp}): started by {@code Wait Target Data}, it follows the player's aim
 * (or does its work on the server), and when it is confirmed it hands back target data; cancelled, it hands
 * back nothing.
 *
 * <p>⚠️ <b>A Java object, not an entity</b> (doc 41 §10.5, §17.10.2). Unreal spawns an actor for it because
 * an actor is what Unreal has; ours has no body, no id and nothing to replicate, and its reticle is a prefab
 * on the aiming player's client ({@link WorldReticle}). Subclass it the way a project subclasses Unreal's.
 *
 * <p>The settings a task hands over before it starts ({@code ExposeOnSpawn}) are the setters: where the aim
 * starts ({@link #setStartLocation} — ⚠️ the world's origin until something says otherwise, as Unreal's), which
 * reticle to show and how large, which bodies count, whether to draw its workings.
 */
public abstract class GameplayAbilityTargetActor {

    /** Unreal's {@code ShouldProduceTargetDataOnServer}: the server does the targeting, the client only confirms. */
    protected boolean shouldProduceTargetDataOnServer;
    protected TargetingLocation startLocation = TargetingLocation.literal(Vec3.ZERO);
    @Nullable
    protected ResourceLocation reticleClass;
    /** Unreal's {@code FWorldReticleParameters::AOEScale}. */
    protected final Vector3f reticleAoeScale = new Vector3f();
    /** Unreal's {@code Filter}; null keeps every body, as Unreal's empty handle does. */
    @Nullable
    protected TargetDataFilter filter;
    protected boolean debug;
    protected boolean destroyOnConfirmation = true;

    @Nullable
    protected AbilityActivation owningAbility;
    @Nullable
    protected Entity sourceActor;
    /** Unreal's {@code PrimaryPC}: the player steering the ability's body, or null for a body nobody steers. */
    @Nullable
    protected Player primaryPC;
    @Nullable
    protected Level level;
    /** Where it stands — Unreal's actor location, which a trace moves to where it aims. */
    protected Vec3 position = Vec3.ZERO;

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

    // ---- what a task hands over before it starts (Unreal's ExposeOnSpawn) ----

    public void setStartLocation(TargetingLocation location) {
        this.startLocation = location == null ? TargetingLocation.literal(Vec3.ZERO) : location;
    }

    public TargetingLocation startLocation() {
        return startLocation;
    }

    /** The prefab to show where it aims, and its area scale — Unreal's {@code ReticleClass} / {@code ReticleParams}. */
    public void setReticle(@Nullable ResourceLocation prefab, Vector3f aoeScale) {
        this.reticleClass = prefab;
        this.reticleAoeScale.set(aoeScale == null ? new Vector3f() : aoeScale);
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

    public Vec3 position() {
        return position;
    }

    @Nullable
    public Level level() {
        return level;
    }

    /** Where it is put before it starts — Unreal's {@code FinishSpawning} at the ability system's owner. */
    public void place(Level level, Vec3 at) {
        this.level = level;
        this.position = at;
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

    /** Per frame on the aiming client, per tick on the server — Unreal's actor {@code Tick}. */
    public void tick(float deltaSeconds) {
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

    /**
     * <b>Goes away</b> — Unreal's {@code Destroy} and {@code EndPlay}: the player's buttons and the server's
     * waits are let go (while bound they would take a confirm meant for anything else), it leaves the ability
     * system's list of spawned actors, and whatever it showed is taken down. Safe to call twice.
     */
    public void destroy() {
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
        TargetActors.remove(this);
        onDestroyed();
    }

    /** What a subclass takes down with it — a reticle. */
    protected void onDestroyed() {
    }

    public boolean isDestroyed() {
        return destroyed;
    }
}
