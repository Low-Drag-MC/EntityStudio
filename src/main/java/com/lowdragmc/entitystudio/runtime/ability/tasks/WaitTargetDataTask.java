package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Waits for the player to pick a target — Unreal's {@code UAbilityTask_WaitTargetData}: a target actor is put up, and
 * what it hands back when it is confirmed — or that it was cancelled — is the task's answer.
 *
 * <p>Three copies, three jobs, Unreal's:
 *
 * <ul>
 *   <li>the player's own copy puts the actor up, lets the player aim and confirm, and — predicting — sends what they
 *       picked to the server under a fresh prediction key;
 *   <li>the server's copy of a player's run puts nothing up: it waits for what the player's copy sends (answering at
 *       once if it came first) and is waiting on the player until it does;
 *   <li>and an actor that does its work on the server ({@code ShouldProduceTargetDataOnServer}, the radius) is put up
 *       on both, the server's answering and the player's only confirming.
 * </ul>
 *
 * <p>How it is confirmed ({@link ConfirmationType}) is Unreal's four: at once, by the player, by the ability, or by the
 * ability again and again.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitTargetDataTask implements AbilityTask {

    /** Unreal's {@code EGameplayTargetingConfirmation}. */
    public enum ConfirmationType implements StringRepresentable {
        /** Confirmed the moment it is put up, with no player involved. */
        INSTANT("instant"),
        /** The player confirms or cancels — {@code Input Confirm} / {@code Input Cancel}. */
        USER_CONFIRMED("user_confirmed"),
        /** Something else confirms it — the ability, or the actor itself; the first data ends the wait. */
        CUSTOM("custom"),
        /** The same, again and again: every confirm hands back data and only a cancel ends the wait. */
        CUSTOM_MULTI("custom_multi");

        private final String name;

        ConfirmationType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * What Valid Data and Cancelled hand over.
     *
     * @param data who and where the player picked; empty for a cancel nobody aimed
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record TargetData(@ScriptProperty TargetDataHandle data) {}

    /** The target was confirmed — under {@code Custom Multi}, each time it is. */
    @ScriptDelegate
    public final MulticastDelegate<TargetData> validData = new MulticastDelegate<>();

    /** The targeting was cancelled — or, under {@code Custom Multi}, a pick was refused, which does not end it. */
    @ScriptDelegate
    public final MulticastDelegate<TargetData> cancelled = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String instanceName;
    private final ConfirmationType confirmationType;
    /** Whether it puts up an actor of a class — {@code Wait Target Data} — rather than one handed to it. */
    private final boolean spawns;
    /** The class {@code Wait Target Data} spawns, and what to set on it; null for none picked. */
    @Nullable
    private final PrefabClass<GameplayAbilityTargetActor> targetClass;

    @Nullable
    private GameplayAbilityTargetActor targetActor;

    private final List<Subscription> unbind = new ArrayList<>(4);
    private boolean waitingOnPlayer;
    private boolean ended;

    private WaitTargetDataTask(
            AbilityActivation run,
            @Nullable String instanceName,
            @Nullable ConfirmationType confirmationType,
            boolean spawns,
            @Nullable PrefabClass<GameplayAbilityTargetActor> targetClass,
            @Nullable GameplayAbilityTargetActor actor) {
        this.run = run;
        this.instanceName = instanceName == null ? "" : instanceName;
        this.confirmationType = confirmationType == null ? ConfirmationType.INSTANT : confirmationType;
        this.spawns = spawns;
        this.targetClass = targetClass;
        this.targetActor = actor;
    }

    /**
     * Puts up a target actor of a class and waits for what it hands back: a prefab with one at its root, its spawn
     * parameters set before it is in play. It is put up on the copy that steers the body, and on the server too when
     * the class has Should Produce Target Data On Server.
     *
     * @param owningAbility    the ability it waits in
     * @param taskInstanceName a name to confirm, end or cancel it by — Confirm Task By Instance Name
     * @param confirmationType who confirms it
     * @param targetClass      the target actor class, and what to set on it
     * @return the task
     */
    @ScriptCallable
    public static WaitTargetDataTask waitTargetData(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            String taskInstanceName,
            ConfirmationType confirmationType,
            @ScriptPin(name = "Class") PrefabClass<GameplayAbilityTargetActor> targetClass) {
        return new WaitTargetDataTask(owningAbility, taskInstanceName, confirmationType, true, targetClass, null);
    }

    /**
     * Waits for what a target actor spawned beforehand hands back. The actor is taken down on a copy that does not
     * steer the body, unless it has Should Produce Target Data On Server.
     *
     * @param owningAbility    the ability it waits in
     * @param taskInstanceName a name to confirm, end or cancel it by — Confirm Task By Instance Name
     * @param confirmationType who confirms it
     * @param targetActor      the actor, or the object it is on
     * @return the task
     */
    @ScriptCallable
    public static WaitTargetDataTask waitTargetDataUsingActor(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            String taskInstanceName,
            ConfirmationType confirmationType,
            @Nullable GameplayAbilityTargetActor targetActor) {
        return new WaitTargetDataTask(owningAbility, taskInstanceName, confirmationType, false, null, targetActor);
    }

    @Override
    public String instanceName() {
        return instanceName;
    }

    @Nullable
    public GameplayAbilityTargetActor targetActor() {
        return targetActor;
    }

    @Override
    public void activate() {
        if (spawns && targetClass == null) {
            // Unreal ends the task quietly; an author who forgot the class hears it here
            WarnOnce.warn(
                    "wait-target-data-no-class", "Wait Target Data has no class picked, so it waits on " + "nothing");
            endTask();
            return;
        }
        if (targetClass != null) {
            // Unreal's BeginSpawningActor → (the pins) → FinishSpawningActor. Whether to spawn, and whether to wait
            // on the player, are the class's to say — Unreal reads its CDO — so they are asked before any is made.
            GameplayAbilityTargetActor classDefaults = classDefaults(targetClass.prefab());
            if (classDefaults == null) {
                WarnOnce.warn(
                        "wait-target-data-class:" + targetClass.prefab(),
                        "Wait Target Data's class '{}' is no target actor class here — no prefab of that id "
                                + "with a target actor at its root — so it waits on nothing",
                        targetClass.prefab());
                endTask();
                return;
            }
            if (shouldSpawnTargetActor(classDefaults)) {
                beginSpawningActor(targetClass);
            }
            registerTargetDataCallbacks(classDefaults);
            GameplayAbilityTargetActor spawned = targetActor;
            if (ended || spawned == null) {
                return;
            }
            finalizeTargetActor(spawned);
            return;
        }
        GameplayAbilityTargetActor given = targetActor;
        if (given == null) {
            WarnOnce.warn(
                    "wait-target-data-no-actor",
                    "Wait Target Data Using Actor was handed no target actor, " + "so it waits on nothing");
            endTask();
            return;
        }
        registerTargetDataCallbacks(given);
        if (ended) {
            return;
        }
        if (shouldSpawnTargetActor(given)) {
            initializeTargetActor(given);
            finalizeTargetActor(given);
        } else {
            // not wanted on this copy, so taken down, as Unreal's is: that is known only after it was spawned
            targetActor = null;
            given.destroy();
        }
    }

    /** The class's own target actor — Unreal's CDO: the prefab's template, never spawned. */
    @Nullable
    private GameplayAbilityTargetActor classDefaults(ResourceLocation prefabClass) {
        Entity avatar = run.system().hostEntity();
        ESObject template = avatar == null
                ? null
                : SpawnParameters.classTemplate(
                        prefabClass, ESAssets.installed(avatar.level().isClientSide()));
        return template == null ? null : template.getComponent(GameplayAbilityTargetActor.class);
    }

    /**
     * Unreal's {@code BeginSpawningActor} and {@code FinishSpawning}: the prefab put up at the ability system's
     * owner, its spawn values set and {@link #initializeTargetActor} done before it is in play.
     */
    private void beginSpawningActor(PrefabClass<GameplayAbilityTargetActor> prefabClass) {
        Entity avatar = run.system().hostEntity();
        if (avatar == null) {
            return;
        }
        Quaternionf facing = Orientation.toRotation(avatar.getYRot(), 0f, 0f, new Quaternionf());
        LocalPrefabs.spawn(avatar.level(), prefabClass.prefab(), avatar.position(), facing, tree -> {
            SpawnParameters.apply(tree, prefabClass.parameters());
            GameplayAbilityTargetActor actor = tree.root().getComponent(GameplayAbilityTargetActor.class);
            if (actor != null) {
                targetActor = actor;
                initializeTargetActor(actor);
            }
        });
    }

    /**
     * Unreal's {@code ShouldSpawnTargetActor}: on the copy the player steers, or wherever the actor does its
     * work on the server. (Unreal's third reason, a replicating actor, has no counterpart: ours do not replicate.)
     */
    private boolean shouldSpawnTargetActor(GameplayAbilityTargetActor actor) {
        return run.hearsPlayerHere() || actor.shouldProduceTargetDataOnServer();
    }

    /** Unreal's {@code InitializeTargetActor}: whose player aims it, and the task hears what it hands back. */
    private void initializeTargetActor(GameplayAbilityTargetActor actor) {
        Entity avatar = run.system().hostEntity();
        actor.setPrimaryPC(avatar == null ? null : ESEntityRuntime.controllingPlayer(avatar));
        unbind.add(actor.onTargetDataReady(this::onTargetDataReadyCallback));
        unbind.add(actor.onCanceled(this::onTargetDataCancelledCallback));
    }

    /**
     * Unreal's {@code FinalizeTargetActor}: listed on the ability system, started, and — where it produces
     * data — confirmed at once ({@code Instant}) or bound to the player's confirm and cancel ({@code UserConfirmed}).
     */
    private void finalizeTargetActor(GameplayAbilityTargetActor actor) {
        AbilitySystemComponent system = run.system();
        system.addSpawnedTargetActor(actor);
        actor.startTargeting(run);
        if (actor.producesTargetData()) {
            if (confirmationType == ConfirmationType.INSTANT) {
                actor.confirmTargeting();
            } else if (confirmationType == ConfirmationType.USER_CONFIRMED) {
                actor.bindToConfirmCancelInputs();
                if (!ended && !run.hearsPlayerHere()) {
                    run.notifyTaskWaitingOnPlayerData();
                }
            }
        }
    }

    /**
     * Unreal's {@code RegisterTargetDataCallbacks}: the server's copy of a player's run waits for the data the
     * player's copy sends — answering at once if it is already here — unless the actor does its work on the server.
     */
    private void registerTargetDataCallbacks(GameplayAbilityTargetActor actor) {
        AbilitySystemComponent system = run.system();
        if (run.hearsPlayerHere() || actor.shouldProduceTargetDataOnServer()) {
            return;
        }
        int handle = run.spec().handle();
        unbind.add(system.addTargetDataSetListener(handle, run.activationKey(), this::onTargetDataReplicatedCallback));
        unbind.add(system.addTargetDataCancelledListener(
                handle, run.activationKey(), this::onTargetDataReplicatedCancelledCallback));
        system.callReplicatedTargetDataDelegatesIfSet(handle, run.activationKey());
        if (!ended) {
            waitingOnPlayer = true;
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    /**
     * The player's aim arrived (the server's copy) — Unreal's {@code OnTargetDataReplicatedCallback}: used
     * up, offered to the actor (which may turn it into a cancel), and handed on.
     */
    private void onTargetDataReplicatedCallback(TargetDataHandle data, GameplayTag applicationTag) {
        if (ended) {
            return;
        }
        run.system().consumeClientReplicatedTargetData(run.spec().handle(), run.activationKey());
        GameplayAbilityTargetActor actor = targetActor;
        boolean last = confirmationType != ConfirmationType.CUSTOM_MULTI;
        // refused under CustomMulti, it is a cancel that does not end the wait — Unreal's; a check that throws refuses
        handOn(actor != null && !actor.acceptsReplicatedTargetData(data, run) ? cancelled : validData, data);
        if (last) {
            endTask();
        }
    }

    /** The player cancelled (the server's copy) — Unreal's {@code OnTargetDataReplicatedCancelledCallback}. */
    private void onTargetDataReplicatedCancelledCallback() {
        if (ended) {
            return;
        }
        handOn(cancelled, TargetDataHandle.EMPTY);
        endTask();
    }

    /**
     * The actor this copy put up handed back its data — Unreal's {@code OnTargetDataReadyCallback}: a
     * predicting client sends it up under a key of its own (or, for an actor that works on the server, only the
     * confirm), then it is handed on here.
     */
    private void onTargetDataReadyCallback(TargetDataHandle data) {
        if (ended) {
            return;
        }
        AbilitySystemComponent system = run.system();
        GameplayAbilityTargetActor actor = targetActor;
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, shouldReplicateDataToServer())) {
            if (run.isPredictingClient() && actor != null) {
                if (!actor.shouldProduceTargetDataOnServer()) {
                    // Unreal sends an empty application tag, and so do we
                    system.sendServerSetReplicatedTargetData(
                            run.spec().handle(),
                            run.activationKey(),
                            data,
                            GameplayTag.NONE,
                            system.scopedPredictionKey());
                } else if (confirmationType == ConfirmationType.USER_CONFIRMED) {
                    system.sendServerSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM,
                            run.spec().handle(),
                            run.activationKey(),
                            system.scopedPredictionKey());
                }
            }
            boolean last = confirmationType != ConfirmationType.CUSTOM_MULTI;
            handOn(validData, data);
            if (last) {
                endTask();
            }
        }
    }

    /** The actor this copy put up was cancelled — Unreal's {@code OnTargetDataCancelledCallback}. */
    private void onTargetDataCancelledCallback(TargetDataHandle data) {
        if (ended) {
            return;
        }
        AbilitySystemComponent system = run.system();
        GameplayAbilityTargetActor actor = targetActor;
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, run.isPredictingClient())) {
            if (run.isPredictingClient() && actor != null) {
                if (!actor.shouldProduceTargetDataOnServer()) {
                    system.sendServerSetReplicatedTargetDataCancelled(
                            run.spec().handle(), run.activationKey(), system.scopedPredictionKey());
                } else {
                    system.sendServerSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CANCEL,
                            run.spec().handle(),
                            run.activationKey(),
                            system.scopedPredictionKey());
                }
            }
            handOn(cancelled, data);
            endTask();
        }
    }

    /**
     * Unreal's {@code ExternalConfirm}: the ability confirms it ({@code Confirm Task By Instance Name}) — the actor
     * makes its data without this asking whether it may. The base actor asks itself; a trace or a radius does not, as
     * Unreal's do not.
     */
    @Override
    public void externalConfirm() {
        GameplayAbilityTargetActor actor = targetActor;
        if (actor != null && actor.producesTargetData()) {
            actor.confirmTargetingAndContinue();
        }
    }

    /** Unreal's {@code ExternalCancel}: cancelled from outside, with nothing handed back. */
    @Override
    public void externalCancel() {
        if (!ended) {
            handOn(cancelled, TargetDataHandle.EMPTY);
        }
    }

    private void handOn(MulticastDelegate<TargetData> pin, TargetDataHandle data) {
        if (run.shouldBroadcastTaskDelegates()) {
            pin.broadcast(new TargetData(data));
        }
    }

    /** Unreal's {@code ShouldReplicateDataToServer}: a client with an actor that does not work on the server. */
    private boolean shouldReplicateDataToServer() {
        GameplayAbilityTargetActor actor = targetActor;
        return actor != null && !run.system().isAuthority() && !actor.shouldProduceTargetDataOnServer();
    }

    /** Unreal's {@code EndTask}: off the ability's list, and its {@code OnDestroy} takes the actor down. */
    private void endTask() {
        run.endTask(this);
    }

    @Override
    public void cancel() {
        if (ended) {
            return;
        }
        ended = true;
        waitingOnPlayer = false;
        unbind.forEach(Subscription::close);
        unbind.clear();
        if (targetActor != null) {
            targetActor.destroy();
        }
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }

    /** One the player confirms waits on them wherever its actor works. */
    @Override
    public boolean isWaitingOnPlayer() {
        return waitingOnPlayer || !ended && confirmationType == ConfirmationType.USER_CONFIRMED;
    }
}
