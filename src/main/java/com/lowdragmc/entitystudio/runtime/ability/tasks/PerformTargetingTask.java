package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Runs a targeting preset from this ability's body</b> — Unreal's {@code UAbilityTask_PerformTargeting}
 * ({@code AbilityTask_PerformTargeting.cpp}): {@code PerformTargetingRequest}, and {@code PerformFilteringRequest} over
 * bodies found some other way.
 *
 * <p>Now, {@code On Target Ready} is told before the node goes on and the task is over; with {@code allowAsync} it is told
 * from the tick that finishes the search, and the ability ending first takes the search out of the queue.
 *
 * <p>⚠️ Two differences, both kept from before. What is handed over is the search's results, where Unreal's hands a
 * request handle to read them from. And the body is both source <b>and instigator</b>: Unreal's task never sets the
 * instigator, so a preset's "ignore the instigator" does nothing there; here it leaves this body out, as its name says.
 */
@ScriptClass(category = "es_ability_task")
public final class PerformTargetingTask implements AbilityTask {

    /**
     * What {@link #onTargetReady} hands over: what the search found.
     *
     * @param targets    the bodies, in the preset's order
     * @param hitResults where each was found
     * @param targetData the same as target data, for an effect or a wait
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record TargetReady(@ScriptProperty List<Entity> targets, @ScriptProperty List<HitResult> hitResults,
                              @ScriptProperty TargetDataHandle targetData) {

        static TargetReady of(TargetingRequest request) {
            return new TargetReady(request.actors(), request.hitResults(), request.toTargetData());
        }
    }

    /** The search finished. */
    @ScriptDelegate
    public final MulticastDelegate<TargetReady> onTargetReady = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final TargetingPreset preset;
    private final List<Entity> initialTargets;
    private final boolean allowAsync;
    @Nullable
    private TargetingRequest request;

    private PerformTargetingTask(AbilityActivation run, TargetingPreset preset, List<Entity> initialTargets,
                                 boolean allowAsync) {
        this.run = run;
        this.preset = preset;
        this.initialTargets = initialTargets;
        this.allowAsync = allowAsync;
    }

    /**
     * Runs a targeting preset from this ability's body — Unreal's {@code PerformTargetingRequest}.
     *
     * @param owningAbility     the ability it runs in
     * @param inTargetingPreset the preset
     * @param allowAsync        spread the search over ticks, answering later
     * @return the task, or nothing for a preset the library has not got
     */
    @ScriptCallable
    @Nullable
    public static PerformTargetingTask performTargetingRequest(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String inTargetingPreset,
            boolean allowAsync) {
        return make(owningAbility, inTargetingPreset, List.of(), allowAsync);
    }

    /**
     * Runs a preset's filters and sorts over bodies found some other way — Unreal's {@code PerformFilteringRequest}.
     *
     * @param owningAbility     the ability it runs in
     * @param inTargetingPreset the preset
     * @param inTargets         the bodies to start from
     * @param allowAsync        spread the search over ticks, answering later
     * @return the task, or nothing for a preset the library has not got
     */
    @ScriptCallable
    @Nullable
    public static PerformTargetingTask performFilteringRequest(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String inTargetingPreset,
            List<Entity> inTargets, boolean allowAsync) {
        return make(owningAbility, inTargetingPreset, inTargets, allowAsync);
    }

    /** Unreal's factories hand back nothing for no preset, and the node goes on having started nothing. */
    @Nullable
    private static PerformTargetingTask make(AbilityActivation run, @Nullable String ref, @Nullable List<Entity> targets,
                                             boolean allowAsync) {
        TargetingPreset preset = ref == null || ref.isEmpty() ? null
                : GameplayAssets.get(ESAssetKinds.TARGETING_PRESET, run.system(), ref);
        if (preset == null) {
            WarnOnce.warn("targeting-preset-missing:" + ref,
                    "[es] Perform Targeting names a targeting preset the library cannot resolve: '{}'", ref);
            return null;
        }
        return new PerformTargetingTask(run, preset, targets == null ? List.of() : targets, allowAsync);
    }

    @Override
    public void activate() {
        Entity avatar = run.system().hostEntity();
        if (avatar == null) {
            run.endTask(this);
            return;
        }
        TargetingSourceContext searching = TargetingSourceContext.of(avatar).withInstigator(avatar);
        if (allowAsync) {
            request = Targeting.startAsync(preset, searching, initialTargets,
                    done -> onTargetReady.broadcast(TargetReady.of(done)));
        } else {
            onTargetReady.broadcast(TargetReady.of(Targeting.execute(preset, searching, initialTargets)));
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (request != null) {
            Targeting.remove(request);
            request = null;
        }
    }
}
