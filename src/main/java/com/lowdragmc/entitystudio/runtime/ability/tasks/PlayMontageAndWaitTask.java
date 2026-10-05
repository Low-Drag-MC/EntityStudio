package com.lowdragmc.entitystudio.runtime.ability.tasks;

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
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask.MontageEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Plays a montage and waits for it</b> — Unreal's {@code UAbilityTask_PlayMontageAndWait}
 * ({@code AbilityTask_PlayMontageAndWait.cpp}), the task most abilities are built out of: the montage is the ability's,
 * so an ability cut short stops it ({@code bStopWhenAbilityEnds}, on by default), and a cancel says {@code On Interrupted}.
 *
 * <p>What Unreal's has not got, kept from before: the two notify delegates with the notify's name (Unreal's
 * {@code PlayMontageAndWaitForEvent} is sample content), and so the name on every delegate, empty on the others; whose
 * montage player it plays on; whether it stops the others in its group; the prediction key; and how its root motion mixes
 * with the movement mode's. ⚠️ Not Unreal's {@code AnimRootMotionTranslationScale}: the root motion is a Mover layered
 * move here, which has no scale to set.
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

    /** Something cut it short — another montage, or the ability being cancelled. */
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
    private final ScriptContext context;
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
    @Nullable
    private MontageListener listener;
    @Nullable
    private Subscription cancelled;

    private PlayMontageAndWaitTask(AbilityActivation run, ScriptContext context, @Nullable String instanceName,
                                   @Nullable String montage, float rate, @Nullable String startSection,
                                   boolean stopWhenAbilityEnds, float startTimeSeconds,
                                   boolean allowInterruptAfterBlendOut, @Nullable ESObject object,
                                   boolean stopAllMontages, int predictionKey, RootMotionMix mix) {
        this.run = run;
        this.context = context;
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
     * Plays a montage and waits for it — Unreal's {@code PlayMontageAndWait}.
     *
     * @param owningAbility               the ability it plays in
     * @param context                     the run
     * @param taskInstanceName            a name to end or cancel it by
     * @param montageToPlay               the montage
     * @param rate                        how fast
     * @param startSection                the section to start at; empty for the montage's start
     * @param stopWhenAbilityEnds         stop the montage if the ability ends first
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
            @ScriptPin(hidden = true) AbilityActivation owningAbility, ScriptContext context, String taskInstanceName,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageToPlay,
            @ScriptPin(defaultValue = "1") float rate, String startSection,
            @ScriptPin(defaultValue = "true") boolean stopWhenAbilityEnds, float startTimeSeconds,
            boolean allowInterruptAfterBlendOut, @ScriptPin(defaultToSelf = true) ESObject object,
            @ScriptPin(defaultValue = "true") boolean stopAllMontages, int predictionKey,
            @ScriptPin(defaultValue = "OVERRIDE_ALL") MoveMixMode rootMotionMixMode,
            RootMotionTurn turnDuringRootMotion) {
        return new PlayMontageAndWaitTask(owningAbility, context, taskInstanceName, montageToPlay, rate, startSection,
                stopWhenAbilityEnds, startTimeSeconds, allowInterruptAfterBlendOut, object, stopAllMontages,
                predictionKey, new RootMotionMix(rootMotionMixMode, turnDuringRootMotion));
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

    /** Unreal's {@code Activate} ({@code :123-187}). */
    @Override
    public void activate() {
        played = MontagePlays.play(context, MontagePlays.blueprintOf(object), montage, rate, startTimeSeconds,
                startSection, stopAllMontages, predictionKey, mix, "Play Montage And Wait");
        MontagePlayer player = played.player();
        if (!played.played() || player == null) {
            if (run.shouldBroadcastTaskDelegates()) {
                onCancelled.broadcast(MontageEvent.NONE);
            }
            return;
        }
        // "Playing a montage could potentially fire off a callback into game code which could kill this ability!"
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        // ⚠️ not once it has been let go (cancel closes this): a cancel broadcast under way as it went still calls it, and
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

    /** Unreal's {@code OnMontageBlendingOut} ({@code :18-57}). */
    private void onBlendingOut(boolean interrupted) {
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        if (interrupted) {
            allowInterruptAfterBlendOut = false;
            onInterrupted.broadcast(MontageEvent.NONE);
            run.endTask(this);   // GUseAggressivePlayMontageAndWaitEndTask, on by default (:12)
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
     * Unreal's {@code StopPlayingMontage} ({@code :217}): this play, if it still plays — without hearing its own
     * stop, as Unreal unbinds the instance's delegates first.
     *
     * @return whether it stopped one
     */
    private boolean stopPlayingMontage() {
        MontagePlayer player = played.player();
        MontageInstance instance = player == null ? null : player.instance(played.instanceId());
        if (instance == null || !instance.isPlaying()) {
            return false;
        }
        unlisten();
        player.stopInstance(played.instanceId(), -1f);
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
