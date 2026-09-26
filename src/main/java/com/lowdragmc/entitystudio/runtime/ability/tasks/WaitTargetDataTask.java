package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActors;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Waits for the player to pick a target</b> — Unreal's {@code UAbilityTask_WaitTargetData}
 * ({@code AbilityTask_WaitTargetData.cpp}): a target actor is put up, and what it hands back when it is
 * confirmed — or that it was cancelled — is the task's answer.
 *
 * <p><b>Three copies, three jobs</b>, Unreal's:
 * <ul>
 *   <li>the <b>player's own</b> copy puts the actor up, lets the player aim and confirm, and — predicting —
 *       sends what they picked to the server under a fresh prediction key;</li>
 *   <li>the <b>server's</b> copy of a player's run puts nothing up: it waits for what the player's copy
 *       sends (answering at once if it came first) and is waiting on the player until it does;</li>
 *   <li>and an actor that does its work <b>on the server</b> ({@code ShouldProduceTargetDataOnServer}, the
 *       radius) is put up on both, the server's answering and the player's only confirming.</li>
 * </ul>
 *
 * <p>How it is confirmed ({@link ConfirmationType}) is Unreal's four: at once, by the player, by the
 * ability, or by the ability again and again.
 */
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

    private final AbilityActivation run;
    private final ConfirmationType confirmationType;
    /** How to make the actor for {@code Wait Target Data}; null for {@code Wait Target Data Using Actor}. */
    @Nullable
    private final Supplier<? extends GameplayAbilityTargetActor> targetClass;
    @Nullable
    private GameplayAbilityTargetActor targetActor;
    private final Consumer<TargetDataHandle> validData;
    private final Consumer<TargetDataHandle> cancelled;
    private final List<Runnable> unbind = new ArrayList<>(4);
    private boolean waitingOnPlayer;
    private boolean lastAnswer;
    private boolean ended;

    private WaitTargetDataTask(AbilityActivation run, ConfirmationType confirmationType,
                               @Nullable Supplier<? extends GameplayAbilityTargetActor> targetClass,
                               @Nullable GameplayAbilityTargetActor actor,
                               Consumer<TargetDataHandle> validData, Consumer<TargetDataHandle> cancelled) {
        this.run = run;
        this.confirmationType = confirmationType == null ? ConfirmationType.INSTANT : confirmationType;
        this.targetClass = targetClass;
        this.targetActor = actor;
        this.validData = validData;
        this.cancelled = cancelled;
    }

    /**
     * Unreal's {@code WaitTargetData}: makes a target actor of the given kind — {@code targetClass} returns it
     * with its settings already given (the {@code ExposeOnSpawn} pins) — on every copy that should have one.
     */
    public static WaitTargetDataTask waitTargetData(AbilityActivation run, ConfirmationType confirmationType,
                                                    Supplier<? extends GameplayAbilityTargetActor> targetClass,
                                                    Consumer<TargetDataHandle> validData,
                                                    Consumer<TargetDataHandle> cancelled) {
        return new WaitTargetDataTask(run, confirmationType, targetClass, null, validData, cancelled);
    }

    /** Unreal's {@code WaitTargetDataUsingActor}: an actor already made — taken away again where it should not be up. */
    public static WaitTargetDataTask usingActor(AbilityActivation run, ConfirmationType confirmationType,
                                                GameplayAbilityTargetActor actor,
                                                Consumer<TargetDataHandle> validData,
                                                Consumer<TargetDataHandle> cancelled) {
        return new WaitTargetDataTask(run, confirmationType, null, actor, validData, cancelled);
    }

    @Nullable
    public GameplayAbilityTargetActor targetActor() {
        return targetActor;
    }

    @Override
    public void activate() {
        if (targetClass != null) {
            // Unreal's BeginSpawningActor → (the pins) → FinishSpawningActor, in one: the supplier is the pins
            GameplayAbilityTargetActor made = targetClass.get();
            if (made == null) {
                endTask();
                return;
            }
            boolean spawn = shouldSpawnTargetActor(made);
            if (spawn) {
                targetActor = made;
                initializeTargetActor(made);
            }
            registerTargetDataCallbacks(made);
            if (ended || !spawn) {
                return;
            }
            finishSpawning(made);
            return;
        }
        GameplayAbilityTargetActor given = targetActor;
        if (given == null) {
            endTask();
            return;
        }
        registerTargetDataCallbacks(given);
        if (ended) {
            return;
        }
        if (shouldSpawnTargetActor(given)) {
            initializeTargetActor(given);
            if (given.level() == null) {
                // made in Java and never placed: ours has no world until it is put somewhere
                finishSpawning(given);
            } else {
                finalizeTargetActor(given);
            }
        } else {
            // "We may need a better solution here. We don't know the target actor isn't needed till after it's already been spawned."
            targetActor = null;
            given.destroy();
        }
    }

    /**
     * Unreal's {@code ShouldSpawnTargetActor}: on the copy the player steers, or wherever the actor does its
     * work on the server. (Unreal's third reason, a replicating actor, has no counterpart: ours do not replicate.)
     */
    private boolean shouldSpawnTargetActor(GameplayAbilityTargetActor actor) {
        return run.system().isLocallyControlled() || actor.shouldProduceTargetDataOnServer();
    }

    /** Unreal's {@code InitializeTargetActor}: whose player aims it, and the task hears what it hands back. */
    private void initializeTargetActor(GameplayAbilityTargetActor actor) {
        Entity avatar = run.system().hostEntity();
        actor.setPrimaryPC(avatar == null ? null : ESEntityRuntime.controllingPlayer(avatar));
        unbind.add(actor.onTargetDataReady(this::onTargetDataReadyCallback));
        unbind.add(actor.onCanceled(this::onTargetDataCancelledCallback));
    }

    /** Unreal's {@code FinishSpawningActor}: placed at the ability system's owner, then {@code FinalizeTargetActor}. */
    private void finishSpawning(GameplayAbilityTargetActor actor) {
        Entity avatar = run.system().hostEntity();
        if (avatar != null) {
            actor.place(avatar.level(), avatar.position());
        }
        finalizeTargetActor(actor);
    }

    /**
     * Unreal's {@code FinalizeTargetActor}: listed on the ability system, started, and — where it produces
     * data — confirmed at once ({@code Instant}) or bound to the player's confirm and cancel ({@code UserConfirmed}).
     */
    private void finalizeTargetActor(GameplayAbilityTargetActor actor) {
        AbilitySystemComponent system = run.system();
        system.addSpawnedTargetActor(actor);
        actor.startTargeting(run);
        if (actor.level() != null) {
            TargetActors.add(actor);
        }
        if (actor.shouldProduceTargetData()) {
            if (confirmationType == ConfirmationType.INSTANT) {
                actor.confirmTargeting();
            } else if (confirmationType == ConfirmationType.USER_CONFIRMED) {
                actor.bindToConfirmCancelInputs();
            }
        }
    }

    /**
     * Unreal's {@code RegisterTargetDataCallbacks}: the server's copy of a player's run waits for the data the
     * player's copy sends — answering at once if it is already here — unless the actor does its work on the server.
     */
    private void registerTargetDataCallbacks(GameplayAbilityTargetActor actor) {
        AbilitySystemComponent system = run.system();
        if (system.isLocallyControlled() || actor.shouldProduceTargetDataOnServer()) {
            return;
        }
        int handle = run.spec().handle();
        unbind.add(system.addTargetDataSetListener(handle, run.activationKey(), this::onTargetDataReplicatedCallback));
        unbind.add(system.addTargetDataCancelledListener(handle, run.activationKey(), this::onTargetDataReplicatedCancelledCallback));
        system.callReplicatedTargetDataDelegatesIfSet(handle, run.activationKey());
        if (!ended) {
            waitingOnPlayer = true;
            run.notifyTaskWaitingOnPlayerData();
        }
    }

    /**
     * <b>The player's aim arrived</b> (the server's copy) — Unreal's {@code OnTargetDataReplicatedCallback}: used
     * up, offered to the actor (which may turn it into a cancel), and handed on.
     */
    private void onTargetDataReplicatedCallback(TargetDataHandle data, GameplayTag applicationTag) {
        if (ended) {
            return;
        }
        run.system().consumeClientReplicatedTargetData(run.spec().handle(), run.activationKey());
        GameplayAbilityTargetActor actor = targetActor;
        boolean last = confirmationType != ConfirmationType.CUSTOM_MULTI;
        // ⚠️ refused under CustomMulti, it is a cancel that does not end the wait — Unreal's
        handOn(actor != null && !actor.onReplicatedTargetDataReceived(data) ? cancelled : validData, data, last);
        if (last) {
            endTask();
        }
    }

    /** The player cancelled (the server's copy) — Unreal's {@code OnTargetDataReplicatedCancelledCallback}. */
    private void onTargetDataReplicatedCancelledCallback() {
        if (ended) {
            return;
        }
        handOn(cancelled, TargetDataHandle.EMPTY, true);
        endTask();
    }

    /**
     * <b>The actor this copy put up handed back its data</b> — Unreal's {@code OnTargetDataReadyCallback}: a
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
                    // "Fixme: where would this be useful?" — Unreal sends an empty application tag, and so do we
                    system.sendServerSetReplicatedTargetData(run.spec().handle(), run.activationKey(), data,
                            GameplayTag.NONE, system.scopedPredictionKey());
                } else if (confirmationType == ConfirmationType.USER_CONFIRMED) {
                    system.sendServerSetReplicatedEvent(GenericReplicatedEvent.GENERIC_CONFIRM, run.spec().handle(),
                            run.activationKey(), system.scopedPredictionKey());
                }
            }
            boolean last = confirmationType != ConfirmationType.CUSTOM_MULTI;
            handOn(validData, data, last);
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
                    system.sendServerSetReplicatedTargetDataCancelled(run.spec().handle(), run.activationKey(),
                            system.scopedPredictionKey());
                } else {
                    system.sendServerSetReplicatedEvent(GenericReplicatedEvent.GENERIC_CANCEL, run.spec().handle(),
                            run.activationKey(), system.scopedPredictionKey());
                }
            }
            handOn(cancelled, data, true);
            endTask();
        }
    }

    /**
     * Unreal's {@code ExternalConfirm}: the ability confirms it ({@code Confirm Task By Instance Name}) — the
     * actor hands back its data without being asked whether it may.
     */
    public void externalConfirm(boolean endTask) {
        GameplayAbilityTargetActor actor = targetActor;
        if (actor != null && actor.shouldProduceTargetData()) {
            actor.confirmTargetingAndContinue();
        }
        if (endTask) {
            endTask();
        }
    }

    /** Unreal's {@code ExternalCancel}: cancelled from outside, with nothing handed back. */
    public void externalCancel() {
        if (!ended) {
            handOn(cancelled, TargetDataHandle.EMPTY, true);
        }
        endTask();
    }

    private void handOn(Consumer<TargetDataHandle> pin, TargetDataHandle data, boolean last) {
        lastAnswer = last;
        pin.accept(data);
    }

    /**
     * Whether the answer being handed on is the wait's last — the task ends right after it. What a node reads
     * to take its wait off before it runs on (under {@code CustomMulti} only a cancel is, and not every one).
     */
    public boolean isLastAnswer() {
        return lastAnswer;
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
        unbind.forEach(Runnable::run);
        unbind.clear();
        if (targetActor != null) {
            targetActor.destroy();
        }
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }

    /** Where a test reads the actor's spot from — the aim's end, while it is up. */
    @Nullable
    public Vec3 aimPoint() {
        return targetActor == null ? null : targetActor.position();
    }
}
