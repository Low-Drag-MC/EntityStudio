package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask.MontageEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Plays a montage and waits for it</b> — Unreal's {@code UAbilityTask_PlayMontageAndWait}
 * ({@code AbilityTask_PlayMontageAndWait.cpp}), the task most abilities are built out of: played through the ability
 * system ({@code AbilitySystemComponent.playMontage}), so it is the body's current montage and this ability the one
 * animating — what the ability's own Montage Jump To Section, Set Next Section Name and Stop act on. While it is still the
 * ability's — the ability the one animating and this montage the body's current one — an ability cut short stops it
 * ({@code bStopWhenAbilityEnds}, on by default), and a cancel stops it and says {@code On Interrupted}.
 *
 * <p>What Unreal's has not got: the two notify delegates with the notify's name (Unreal's
 * {@code PlayMontageAndWaitForEvent} is sample content), and so the name on every delegate, empty on the others; whose
 * montage player it plays on; whether it stops the others in its group; the prediction key; and how its root motion mixes
 * with the movement mode's. ⚠️ Not Unreal's {@code AnimRootMotionTranslationScale}: the root motion is a Mover layered
 * move here, which has no scale to set. Nor its {@code SetWaitingOnAvatar} ({@code :186}), which cancels an ability whose
 * avatar is gone: a run here ends with its body (doc 33 §37.2).
 */
@ScriptClass(category = "es_ability_task")
public final class PlayMontageAndWaitTask implements AbilityTask {

    /** It played to its end. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onCompleted = new MulticastDelegate<>();

    /** The blend-in finished. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onBlendedIn = new MulticastDelegate<>();

    /** It began blending out, not interrupted. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onBlendOut = new MulticastDelegate<>();

    /** Something cut it short — another montage, or the ability being cancelled while the montage was still its own. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onInterrupted = new MulticastDelegate<>();

    /** It could not play, or the ability cancelled the task by name. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onCancelled = new MulticastDelegate<>();

    /** A notify window of this play opened. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onNotifyBegin = new MulticastDelegate<>();

    /** A notify window of this play closed. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onNotifyEnd = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String instanceName;

    @Nullable
    private final String montage;

    private final float rate;

    @Nullable
    private final String startSection;

    private final boolean stopWhenAbilityEnds;
    private final float startTimeSeconds;
    private boolean allowInterruptAfterBlendOut;

    @Nullable
    private final ESObject object;

    private final boolean stopAllMontages;
    private final int predictionKey;
    private final RootMotionMix mix;
    private MontagePlays.Played played = MontagePlays.Played.NONE;
    /** The play itself — what tells it from another play of the same montage (see {@link #onBlendingOut}). */
    @Nullable
    private MontageInstance play;

    @Nullable
    private MontageListener listener;

    @Nullable
    private Subscription cancelled;

    private PlayMontageAndWaitTask(
            AbilityActivation run,
            @Nullable String instanceName,
            @Nullable String montage,
            float rate,
            @Nullable String startSection,
            boolean stopWhenAbilityEnds,
            float startTimeSeconds,
            boolean allowInterruptAfterBlendOut,
            @Nullable ESObject object,
            boolean stopAllMontages,
            int predictionKey,
            RootMotionMix mix) {
        this.run = run;
        this.instanceName = instanceName == null ? "" : instanceName;
        this.montage = montage;
        this.rate = rate;
        this.startSection = startSection;
        this.stopWhenAbilityEnds = stopWhenAbilityEnds;
        this.startTimeSeconds = startTimeSeconds;
        this.allowInterruptAfterBlendOut = allowInterruptAfterBlendOut;
        this.object = object;
        this.stopAllMontages = stopAllMontages;
        this.predictionKey = predictionKey;
        this.mix = mix;
    }

    /**
     * Plays a montage and waits for it — Unreal's {@code PlayMontageAndWait}; sped up as it is made by the cheats' global
     * ability scale ({@code :109}).
     *
     * @param owningAbility               the ability it plays in
     * @param taskInstanceName            a name to end or cancel it by
     * @param montageToPlay               the montage
     * @param rate                        how fast
     * @param startSection                the section to start at; empty for the montage's start
     * @param stopWhenAbilityEnds         stop the montage if the ability ends first, while it is still the ability's
     * @param startTimeSeconds            where to start, in seconds
     * @param allowInterruptAfterBlendOut still say On Interrupted for an interruption after the blend-out began
     * @param object                      whose animation blueprint plays it — the object's own, else the first below it;
     *                                    unwired, the ability's body
     * @param stopAllMontages             stop whatever else plays in the montage's group first
     * @param predictionKey               the key this play is made under; 0 for the run's own
     * @param rootMotionMixMode           how this play's root motion combines with the movement mode's
     * @param turnDuringRootMotion        whether the movement may still turn the body while this play carries it
     * @return the task
     */
    @ScriptCallable
    public static PlayMontageAndWaitTask playMontageAndWait(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            String taskInstanceName,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageToPlay,
            @ScriptPin(defaultValue = "1") float rate,
            String startSection,
            @ScriptPin(defaultValue = "true") boolean stopWhenAbilityEnds,
            float startTimeSeconds,
            boolean allowInterruptAfterBlendOut,
            @ScriptPin(defaultToSelf = true) ESObject object,
            @ScriptPin(defaultValue = "true") boolean stopAllMontages,
            int predictionKey,
            @ScriptPin(defaultValue = "OVERRIDE_ALL") MoveMixMode rootMotionMixMode,
            RootMotionTurn turnDuringRootMotion) {
        return new PlayMontageAndWaitTask(
                owningAbility,
                taskInstanceName,
                montageToPlay,
                AbilitySystemCheats.scaleRate(rate),
                startSection,
                stopWhenAbilityEnds,
                startTimeSeconds,
                allowInterruptAfterBlendOut,
                object,
                stopAllMontages,
                predictionKey,
                new RootMotionMix(rootMotionMixMode, turnDuringRootMotion));
    }

    /** This play — what the {@code On Montage} events name it by; -1 when nothing played. */
    @ScriptProperty
    public int instanceId() {
        return played.instanceId();
    }

    /** The montage's length in seconds; 0 when nothing played. */
    @ScriptProperty
    public float length() {
        return played.length();
    }

    /** The prediction key the play was made under. */
    @ScriptProperty
    public int key() {
        return played.key();
    }

    @Override
    public String instanceName() {
        return instanceName;
    }

    /**
     * Unreal's: what it was asked to play, and what is playing ({@code AbilityTask_PlayMontageAndWait.cpp:261-276}) —
     * here its own play while that goes on.
     */
    @Override
    public String debugString() {
        return "PlayMontageAndWait. MontageToPlay: " + montage + "  (Currently Playing): "
                + (play != null && play.isPlaying() ? play.assetRef() : "None");
    }

    /** Unreal's {@code Activate} ({@code :123-187}). */
    @Override
    public void activate() {
        played = run.system()
                .playMontage(
                        run,
                        MontagePlays.blueprintOf(object),
                        montage,
                        rate,
                        startSection,
                        startTimeSeconds,
                        stopAllMontages,
                        predictionKey,
                        mix,
                        "Play Montage And Wait");
        MontagePlayer player = played.player();
        play = player == null || !played.played() ? null : player.instance(played.instanceId());
        if (play == null) {
            if (run.shouldBroadcastTaskDelegates()) {
                onCancelled.broadcast(MontageEvent.NONE);
            }
            return;
        }
        // "Playing a montage could potentially fire off a callback into game code which could kill this ability!"
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        // ⚠️ not once it has been let go (cancel closes this): a cancel broadcast under way as it went still calls it,
        // and
        // it would stop a montage it was told to leave playing — Unreal removes the binding as the task goes
        cancelled = run.onGameplayAbilityCancelled.add(cancel -> {
            if (cancelled != null) {
                onGameplayAbilityCancelled();
            }
        });
        int id = played.instanceId();
        listener = new MontageListener() {
            @Override
            public void onMontageBlendedIn(MontageInstance instance) {
                if (instance.instanceId() == id && run.shouldBroadcastTaskDelegates()) {
                    onBlendedIn.broadcast(MontageEvent.NONE);
                }
            }

            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                if (instance.instanceId() == id) {
                    onBlendingOut(interrupted);
                }
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                if (instanceId == id) {
                    onEnded(interrupted);
                }
            }

            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                if (instanceId == id && run.shouldBroadcastTaskDelegates()) {
                    onNotifyBegin.broadcast(new MontageEvent(notifyName));
                }
            }

            @Override
            public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                if (instanceId == id && run.shouldBroadcastTaskDelegates()) {
                    onNotifyEnd.broadcast(new MontageEvent(notifyName));
                }
            }
        };
        player.addListener(listener);
    }

    /**
     * Unreal's {@code OnMontageBlendingOut} ({@code :18-57}): while this play is still the ability's montage, a cut —
     * or any blend-out, unless it may still be interrupted afterwards — lets the ability go as the one animating
     * ({@code :32-38}), whatever the delegates then say.
     *
     * <p>⚠️ Compares this play, where Unreal compares the montage ({@code :20}): ours always hear a cut late, at the
     * montages' next advance, so by the montage an ability playing the same montage again would be let go of by its
     * first play's cut, and its Stop When Ability Ends and Montage Jump To Section would never reach its montage again.
     * Unreal hears a cut from gameplay code at once, before the new play is recorded; only a play made while the anim
     * instance's montage events are queued — an ability started from an anim notify ({@code AnimInstance.cpp:960}
     * before {@code :963}; the queue is open {@code :2275-2579}) — hears it late there (doc 33 §35.33).
     */
    private void onBlendingOut(boolean interrupted) {
        if (play != null && run.currentMontagePlay() == play && (interrupted || !allowInterruptAfterBlendOut)) {
            run.system().clearAnimatingAbility(run);
        }
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        if (interrupted) {
            allowInterruptAfterBlendOut = false;
            onInterrupted.broadcast(MontageEvent.NONE);
            run.endTask(this); // GUseAggressivePlayMontageAndWaitEndTask, on by default (:12)
        } else {
            onBlendOut.broadcast(MontageEvent.NONE);
        }
    }

    /** Unreal's {@code OnMontageEnded} ({@code :85-103}). */
    private void onEnded(boolean interrupted) {
        if (run.shouldBroadcastTaskDelegates()) {
            if (!interrupted) {
                onCompleted.broadcast(MontageEvent.NONE);
            } else if (allowInterruptAfterBlendOut) {
                onInterrupted.broadcast(MontageEvent.NONE);
            }
        }
        run.endTask(this);
    }

    /** Unreal's {@code OnGameplayAbilityCancelled} ({@code :67-83}): the montage stopped, said as an interruption. */
    private void onGameplayAbilityCancelled() {
        if ((stopPlayingMontage() || allowInterruptAfterBlendOut) && run.shouldBroadcastTaskDelegates()) {
            allowInterruptAfterBlendOut = false;
            onInterrupted.broadcast(MontageEvent.NONE);
        }
        run.endTask(this);
    }

    /** Unreal's {@code ExternalCancel} ({@code :189-196}); the activation ends it after. */
    @Override
    public void externalCancel() {
        if (run.shouldBroadcastTaskDelegates()) {
            onCancelled.broadcast(MontageEvent.NONE);
        }
    }

    /**
     * Unreal's {@code StopPlayingMontage} ({@code :217-259}): while this ability is the one animating and its montage the
     * body's current one, still active — paused included — the current montage stops over its own blend-out, without
     * this task hearing its own stop, as Unreal unbinds the delegates first. Once another ability's montage has taken
     * the body over, nothing.
     *
     * @return whether it stopped one
     */
    private boolean stopPlayingMontage() {
        AbilitySystemComponent system = run.system();
        if (play == null
                || system.getAnimatingAbility() != run
                || !play.assetRef().equals(system.getCurrentMontage())) {
            return false;
        }
        unlisten();
        system.currentMontageStop();
        return true;
    }

    private void unlisten() {
        MontagePlayer player = played.player();
        if (listener != null && player != null) {
            player.removeListener(listener);
            listener = null;
        }
    }

    /** Unreal's {@code OnDestroy} ({@code :198-215}): an ability that ended with the montage still on stops it. */
    @Override
    public void cancel() {
        if (cancelled != null) {
            cancelled.close();
            cancelled = null;
        }
        if (run.hasEnded() && stopWhenAbilityEnds) {
            stopPlayingMontage();
        }
        unlisten();
    }
}
