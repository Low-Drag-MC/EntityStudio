package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Plays a clip as a montage and waits for it</b> — Unreal's {@code UAbilityTask_PlayAnimAndWait}
 * ({@code AbilityTask_PlayAnimAndWait.cpp}): the clip made into a montage on a slot ({@link DynamicMontage}) and played
 * through the ability system as {@code Play Montage And Wait} plays one — the body's current montage, this ability the one
 * animating, so the ability's own Montage Jump To Section, Set Next Section Name and Stop act on it too. While it is still
 * the ability's, an ability that ends stops it ({@code Stop When Ability Ends}), and a cancel stops it and says
 * {@code On Interrupted}.
 *
 * <p>Unreal's own ways, kept: a slot must be named — its default names none, and none plays; interrupted it says
 * {@code On Interrupted} but goes only when the montage has ended; cut after it began blending out it says neither result;
 * cancelled by name it says {@code On Cancelled} and leaves the montage playing; it knows "its own" montage by the clip
 * ({@code :231-232}), so an older task of the same ability can stop a newer play of the same clip; and one that could not
 * play says {@code On Cancelled} and waits on until the ability ends.
 *
 * <p>⚠️ Not Unreal's {@code AnimRootMotionTranslationScale}, as Play Montage And Wait has not (doc 33 §35.31): Unreal sets it
 * on an {@code ACharacter} only, and under Mover it does nothing. Nor its {@code SetWaitingOnAvatar} ({@code :176}): a run
 * here ends with its body (§37.2). A play that did not happen is not taken for one: Unreal's ability system hands back the
 * montage it made whether or not it played ({@code AbilitySystemComponent_Abilities.cpp:3762-3769}), and the task then
 * waits on a montage that never plays.
 */
@ScriptClass(category = "es_ability_task")
public final class PlayAnimAndWaitTask implements AbilityTask {

    /** It played to its end. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onCompleted = new MulticastDelegate<>();

    /** It began blending out, not interrupted. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onBlendOut = new MulticastDelegate<>();

    /** The blend-in finished. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onBlendIn = new MulticastDelegate<>();

    /** Something cut it short — another montage, or the ability being cancelled while the montage was still its own. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onInterrupted = new MulticastDelegate<>();

    /** It could not play, or the ability cancelled the task by name. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onCancelled = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String instanceName;
    private final DynamicMontage recipe;
    private final float playRate;
    private final float startTimeSeconds;
    private final boolean stopWhenAbilityEnds;
    private MontagePlays.Played played = MontagePlays.Played.NONE;
    /** The play itself — what tells it from another play of the same clip (see {@link #onMontageBlendingOut}). */
    @Nullable
    private MontageInstance play;
    @Nullable
    private MontageListener listener;
    @Nullable
    private Subscription cancelled;

    private PlayAnimAndWaitTask(AbilityActivation run, @Nullable String instanceName, DynamicMontage recipe,
                                float playRate, float startTimeSeconds, boolean stopWhenAbilityEnds) {
        this.run = run;
        this.instanceName = instanceName == null ? "" : instanceName;
        this.recipe = recipe;
        this.playRate = playRate;
        this.startTimeSeconds = startTimeSeconds;
        this.stopWhenAbilityEnds = stopWhenAbilityEnds;
    }

    /**
     * Plays a clip as a montage on a slot and waits for it — Unreal's {@code Play Anim And Wait}
     * ({@code CreatePlayAnimAndWaitProxy}).
     *
     * @param owningAbility       the ability it plays in
     * @param taskInstanceName    a name to end or cancel it by
     * @param animSequence        the clip
     * @param slotName            the Slot node it plays on — one must be named
     * @param blendInTime         seconds it blends in over
     * @param blendOutTime        seconds it blends out over
     * @param inPlayRate          how fast
     * @param startTimeSeconds    where to start, in seconds
     * @param stopWhenAbilityEnds stop it if the ability ends first, while it is still the ability's
     * @param inPlayCount         how many times the clip plays; a fraction plays part of it
     * @return the task
     */
    @ScriptCallable
    public static PlayAnimAndWaitTask playAnimAndWait(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                      String taskInstanceName,
                                                      @ScriptPin(kind = "asset:" + ESAssetKinds.CLIP_ID)
                                                      String animSequence, String slotName,
                                                      @ScriptPin(defaultValue = "0.25") float blendInTime,
                                                      @ScriptPin(defaultValue = "0.25") float blendOutTime,
                                                      @ScriptPin(defaultValue = "1") float inPlayRate,
                                                      float startTimeSeconds,
                                                      @ScriptPin(defaultValue = "true") boolean stopWhenAbilityEnds,
                                                      @ScriptPin(defaultValue = "1") float inPlayCount) {
        return new PlayAnimAndWaitTask(owningAbility, taskInstanceName,
                new DynamicMontage(animSequence, slotName, blendInTime, blendOutTime, inPlayCount), inPlayRate,
                startTimeSeconds, stopWhenAbilityEnds);
    }

    @Override
    public String instanceName() {
        return instanceName;
    }

    /**
     * Unreal's: the clip it was asked to play, and the dynamic montage playing it
     * ({@code AbilityTask_PlayAnimAndWait.cpp:251-275}) — here its own play while that goes on, in Unreal's two forms.
     */
    @Override
    public String debugString() {
        if (play != null && play.isPlaying()) {
            return "PlayAnimAndWait. AnimSequenceToPlay: " + recipe.clip() + " Currently Playing: " + play.assetRef()
                    + " IsDynamic: 1 AnimSequence: " + recipe.clip();
        }
        return "PlayAnimAndWait. AnimSequenceToPlay: " + recipe.clip() + "  (Currently Playing): None";
    }

    /** Unreal's {@code Activate} ({@code :111-177}). */
    @Override
    public void activate() {
        played = run.system().playDynamicMontage(run, recipe, playRate, startTimeSeconds, "Play Anim And Wait");
        MontagePlayer player = played.player();
        play = player == null || !played.played() ? null : player.instance(played.instanceId());
        if (play == null) {
            // :167-174, the task left waiting as Unreal leaves it
            WarnOnce.warn("play-anim-and-wait-failed:" + run.spec().def().id() + ":" + recipe.ref(),
                    "[es] Play Anim And Wait in '{}' failed to play '{}' as a montage; task instance name '{}'",
                    run.spec().def().id(), recipe.clip(), instanceName);
            if (run.shouldBroadcastTaskDelegates()) {
                onCancelled.broadcast(null);
            }
            return;
        }
        // "Playing a montage could potentially fire off a callback into game code which could kill this ability!"
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        // ⚠️ not once it has been let go (cancel closes this): a cancel broadcast under way as it went still calls it
        cancelled = run.onGameplayAbilityCancelled.add(cancel -> {
            if (cancelled != null) {
                onMontageInterrupted();
            }
        });
        int id = played.instanceId();
        listener = new MontageListener() {
            @Override
            public void onMontageBlendedIn(MontageInstance instance) {
                if (instance.instanceId() == id && run.shouldBroadcastTaskDelegates()) {
                    onBlendIn.broadcast(null);
                }
            }

            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                if (instance.instanceId() == id) {
                    PlayAnimAndWaitTask.this.onMontageBlendingOut(interrupted);
                }
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                if (instanceId == id) {
                    PlayAnimAndWaitTask.this.onMontageEnded(interrupted);
                }
            }
        };
        player.addListener(listener);
    }

    /**
     * Unreal's {@code OnMontageBlendingOut} ({@code :13-49}): while this play is still the ability's montage, the ability
     * is let go as the one animating; then {@code On Interrupted} or {@code On Blend Out} — the task waits on for the end.
     *
     * <p>⚠️ <b>This play</b>, where Unreal compares the montage ({@code :15}) — for the reason Play Montage And Wait gives
     * (doc 33 §35.33): ours hear a cut late, after a newer play of the same clip has been recorded.
     */
    private void onMontageBlendingOut(boolean interrupted) {
        if (play != null && run.currentMontagePlay() == play) {
            run.system().clearAnimatingAbility(run);
        }
        if (!run.shouldBroadcastTaskDelegates()) {
            return;
        }
        if (interrupted) {
            onInterrupted.broadcast(null);
        } else {
            onBlendOut.broadcast(null);
        }
    }

    /** Unreal's {@code OnMontageInterrupted} ({@code :59-69}): the ability cancelled — the montage stopped, said so. */
    private void onMontageInterrupted() {
        if (stopPlayingMontage() && run.shouldBroadcastTaskDelegates()) {
            onInterrupted.broadcast(null);
        }
    }

    /** Unreal's {@code OnMontageEnded} ({@code :71-82}). */
    private void onMontageEnded(boolean interrupted) {
        if (!interrupted && run.shouldBroadcastTaskDelegates()) {
            onCompleted.broadcast(null);
        }
        run.endTask(this);
    }

    /** Unreal's {@code ExternalCancel} ({@code :179-186}); the activation ends it after, the montage playing on. */
    @Override
    public void externalCancel() {
        if (run.shouldBroadcastTaskDelegates()) {
            onCancelled.broadcast(null);
        }
    }

    /**
     * Unreal's {@code StopPlayingMontage} ({@code :207-249}): while this ability is the one animating and the body's
     * current montage is one made of this clip, it stops over its own blend-out, without this task hearing its own stop.
     *
     * @return whether it stopped one
     */
    private boolean stopPlayingMontage() {
        AbilitySystemComponent system = run.system();
        if (system.getAnimatingAbility() != run || !recipe.clip().equals(DynamicMontage.clipOf(system.getCurrentMontage()))) {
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

    /** Unreal's {@code OnDestroy} ({@code :188-205}): an ability that ended with the montage still its own stops it. */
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
