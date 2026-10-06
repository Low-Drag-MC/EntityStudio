package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * <b>Shows a target actor without waiting for what it aims at</b> — Unreal's {@code UAbilityTask_VisualizeTargeting}
 * ({@code AbilityTask_VisualizeTargeting.cpp:12-175}): a reticle put up and left to aim while something else decides —
 * never confirmed, never bound to the player's confirm or cancel. Up only where the ability is locally controlled (Unreal
 * also puts up one whose class replicates; ours do not replicate), at the body the ability system is on, its player set
 * and its targeting started; or an actor already up, started here, or taken down where it should not be. With a duration,
 * {@code Time Elapsed} once it is up and the task ends. The actor goes as the task does — one handed in as well.
 *
 * <p>⚠️ Unreal starts the duration as the task is made and checks the class is there ({@code check}, a crash); this starts
 * it as the task starts, and an unpicked or wrong class is said once and the task ends, as Wait Target Data's does.
 */
@ScriptClass(category = "es_ability_task")
public final class VisualizeTargetingTask implements AbilityTask {

    /** The duration ran out. */
    @ScriptDelegate
    public final MulticastDelegate<Void> timeElapsed = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final String instanceName;
    /** Whether it puts up an actor of a class, rather than one handed in. */
    private final boolean spawns;
    @Nullable
    private final PrefabClass<GameplayAbilityTargetActor> targetClass;
    private final float duration;
    @Nullable
    private GameplayAbilityTargetActor targetActor;
    @Nullable
    private ESTimers.Handle timer;

    private VisualizeTargetingTask(AbilityActivation run, boolean spawns,
                                   @Nullable PrefabClass<GameplayAbilityTargetActor> targetClass,
                                   @Nullable GameplayAbilityTargetActor actor, @Nullable String instanceName,
                                   float duration) {
        this.run = run;
        this.spawns = spawns;
        this.targetClass = targetClass;
        this.targetActor = actor;
        this.instanceName = instanceName == null ? "" : instanceName;
        this.duration = duration;
    }

    /**
     * Puts up a target actor of a class to show where it aims — Unreal's {@code VisualizeTargeting}.
     *
     * @param owningAbility    the ability it runs in
     * @param targetClass      the target actor class, and what to set on it
     * @param taskInstanceName a name to end or cancel it by
     * @param duration         seconds until Time Elapsed ends it; none for as long as the ability runs
     * @return the task
     */
    @ScriptCallable
    public static VisualizeTargetingTask visualizeTargeting(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                            @ScriptPin(name = "Class")
                                                            PrefabClass<GameplayAbilityTargetActor> targetClass,
                                                            String taskInstanceName,
                                                            @ScriptPin(defaultValue = "-1") float duration) {
        return new VisualizeTargetingTask(owningAbility, true, targetClass, null, taskInstanceName, duration);
    }

    /**
     * The same with a target actor already up — Unreal's {@code VisualizeTargetingUsingActor}: taken down where it
     * should not be.
     *
     * @param owningAbility    the ability it runs in
     * @param targetActor      the actor
     * @param taskInstanceName a name to end or cancel it by
     * @param duration         seconds until Time Elapsed ends it; none for as long as the ability runs
     * @return the task
     */
    @ScriptCallable
    public static VisualizeTargetingTask visualizeTargetingUsingActor(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, @Nullable GameplayAbilityTargetActor targetActor,
            String taskInstanceName, @ScriptPin(defaultValue = "-1") float duration) {
        return new VisualizeTargetingTask(owningAbility, false, null, targetActor, taskInstanceName, duration);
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
        // Unreal's SetDuration (:111-117)
        ESTimers timers = run.timers();
        if (duration > 0f && timers != null) {
            timer = timers.set(run, duration, this::onTimeElapsed);
        }
        if (spawns) {
            // Unreal's BeginSpawningActor / FinishSpawningActor (:67-109); its check of the class is a crash
            if (targetClass == null) {
                WarnOnce.warn("visualize-targeting-no-class", "[es] Visualize Targeting has no class picked, so it "
                        + "shows nothing");
                run.endTask(this);
                return;
            }
            if (classDefaults(targetClass.prefab()) == null) {
                WarnOnce.warn("visualize-targeting-class:" + targetClass.prefab(),
                        "[es] Visualize Targeting's class '{}' is no target actor class here — no prefab of that id with "
                                + "a target actor at its root — so it shows nothing", targetClass.prefab());
                run.endTask(this);
                return;
            }
            if (shouldSpawnTargetActor()) {
                spawnTargetActor(targetClass);
            }
            return;
        }
        // Unreal's Activate (:35-65): an actor handed in
        GameplayAbilityTargetActor given = targetActor;
        if (given == null) {
            run.endTask(this);
            return;
        }
        if (shouldSpawnTargetActor()) {
            initializeTargetActor(given);
            finalizeTargetActor(given);
        } else {
            // "We may need a better solution here. We don't know the target actor isn't needed till after it's already
            // been spawned."
            targetActor = null;
            given.destroy();
        }
    }

    /** The class's own target actor — Unreal's CDO: the prefab's template, never spawned. */
    @Nullable
    private GameplayAbilityTargetActor classDefaults(ResourceLocation prefabClass) {
        Entity avatar = run.system().hostEntity();
        ESObject template = avatar == null ? null
                : SpawnParameters.classTemplate(prefabClass, ESAssets.installed(avatar.level().isClientSide()));
        return template == null ? null : template.getComponent(GameplayAbilityTargetActor.class);
    }

    /** Unreal's {@code ShouldSpawnTargetActor} ({@code :119-133}), less the class that replicates: ours do not. */
    private boolean shouldSpawnTargetActor() {
        return run.system().isLocallyControlled();
    }

    /** At the body the ability system is on, its spawn values set, then started. */
    private void spawnTargetActor(PrefabClass<GameplayAbilityTargetActor> prefabClass) {
        Entity avatar = run.system().hostEntity();
        if (avatar == null) {
            return;
        }
        Quaternionf facing = new Quaternionf().rotationY(-avatar.getYRot() * Mth.DEG_TO_RAD);
        LocalPrefabs.spawn(avatar.level(), prefabClass.prefab(), avatar.position(), facing, tree -> {
            SpawnParameters.apply(tree, prefabClass.parameters());
            GameplayAbilityTargetActor actor = tree.root().getComponent(GameplayAbilityTargetActor.class);
            if (actor != null) {
                targetActor = actor;
                initializeTargetActor(actor);
            }
        });
        GameplayAbilityTargetActor spawned = targetActor;
        if (spawned != null) {
            finalizeTargetActor(spawned);
        }
    }

    /** Unreal's {@code InitializeTargetActor} ({@code :135-141}): whose player aims it — nothing else. */
    private void initializeTargetActor(GameplayAbilityTargetActor actor) {
        Entity avatar = run.system().hostEntity();
        actor.setPrimaryPC(avatar == null ? null : ESEntityRuntime.controllingPlayer(avatar));
    }

    /** Unreal's {@code FinalizeTargetActor} ({@code :143-154}): listed on the ability system, and started. */
    private void finalizeTargetActor(GameplayAbilityTargetActor actor) {
        run.system().addSpawnedTargetActor(actor);
        actor.startTargeting(run);
    }

    /** Unreal's {@code OnTimeElapsed} ({@code :168-175}). */
    private void onTimeElapsed() {
        timer = null;
        if (run.shouldBroadcastTaskDelegates()) {
            timeElapsed.broadcast(null);
        }
        run.endTask(this);
    }

    /** Unreal's {@code OnDestroy} ({@code :156-166}): the actor taken down — one handed in too — and the timer cleared. */
    @Override
    public void cancel() {
        GameplayAbilityTargetActor actor = targetActor;
        targetActor = null;
        if (actor != null) {
            actor.destroy();
        }
        ESTimers timers = run.timers();
        if (timer != null && timers != null) {
            timers.clear(timer);
        }
        timer = null;
    }
}
