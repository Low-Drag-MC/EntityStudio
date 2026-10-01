package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Runs a targeting preset from a body</b> — Unreal's {@code Perform Targeting Async Action}
 * ({@code UAsyncAction_PerformTargeting}, {@code AsyncAction_PerformTargeting.cpp}): any script's, where
 * {@link com.lowdragmc.entitystudio.runtime.ability.tasks.PerformTargetingTask} is an ability's.
 *
 * <p>Now, {@code Targeted} is told before the node goes on and the action is over; with {@code useAsyncTargeting} it is
 * told from the tick that finishes the search, and the script stopping first takes the search out of the queue.
 *
 * <p>⚠️ Different from Unreal's: what is handed over is the search's results, where Unreal's hands a request handle to
 * read them from. Added: an {@code instigator}, which Unreal's leaves unset; and a prefab placed in the level by itself,
 * which has no body, searches from where it stands for whoever it was spawned for.
 */
@ScriptClass(category = "es_targeting")
public final class PerformTargetingAction implements ScriptTask {

    /** The search finished — Unreal's {@code Targeted}. */
    @ScriptDelegate
    public final MulticastDelegate<TargetingResults> targeted = new MulticastDelegate<>();

    private final ScriptTaskHost host;
    private final TargetingPreset preset;
    private final TargetingSourceContext source;
    private final List<Entity> initialTargets;
    private final boolean useAsyncTargeting;
    @Nullable
    private TargetingRequest request;

    private PerformTargetingAction(ScriptTaskHost host, TargetingPreset preset, TargetingSourceContext source,
                                   List<Entity> initialTargets, boolean useAsyncTargeting) {
        this.host = host;
        this.preset = preset;
        this.source = source;
        this.initialTargets = initialTargets;
        this.useAsyncTargeting = useAsyncTargeting;
    }

    /**
     * Runs a targeting preset from a body — Unreal's {@code PerformTargetingRequest}, which its menu calls
     * {@code Perform Targeting Async Action}.
     *
     * @param host              the run holding it
     * @param context           the run
     * @param sourceActor       the body to search from; unwired, the script's own
     * @param targetingPreset   the preset
     * @param useAsyncTargeting spread the search over ticks, 10 ms of each at most, answering later
     * @param instigator        who is responsible, when that is someone else — what "ignore the instigator" leaves out
     * @return the action, or nothing for a preset the library has not got or no body to search from
     */
    @ScriptCallable(name = "performTargetingAsyncAction", keywords = "perform targeting request")
    @Nullable
    public static PerformTargetingAction performTargetingRequest(
            @ScriptPin(hidden = true) ScriptTaskHost host, ScriptContext context,
            @ScriptPin(defaultToSelf = true) Entity sourceActor,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String targetingPreset,
            boolean useAsyncTargeting, @Nullable Entity instigator) {
        return make(host, context, sourceActor, targetingPreset, useAsyncTargeting, List.of(), instigator);
    }

    /**
     * Runs a preset's filters and sorts over bodies found some other way — Unreal's {@code PerformFilteringRequest},
     * which its menu calls {@code Perform Filtering Async Action}.
     *
     * @param host              the run holding it
     * @param context           the run
     * @param sourceActor       the body to search from; unwired, the script's own
     * @param targetingPreset   the preset
     * @param useAsyncTargeting spread the search over ticks, 10 ms of each at most, answering later
     * @param inTargets         the bodies to start from
     * @param instigator        who is responsible, when that is someone else — what "ignore the instigator" leaves out
     * @return the action, or nothing for a preset the library has not got or no body to search from
     */
    @ScriptCallable(name = "performFilteringAsyncAction", keywords = "perform filtering request")
    @Nullable
    public static PerformTargetingAction performFilteringRequest(
            @ScriptPin(hidden = true) ScriptTaskHost host, ScriptContext context,
            @ScriptPin(defaultToSelf = true) Entity sourceActor,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String targetingPreset,
            boolean useAsyncTargeting, List<Entity> inTargets, @Nullable Entity instigator) {
        return make(host, context, sourceActor, targetingPreset, useAsyncTargeting, inTargets, instigator);
    }

    /** Unreal's factories hand back nothing for no preset or no world, and the node goes on having started nothing. */
    @Nullable
    private static PerformTargetingAction make(ScriptTaskHost host, @Nullable ScriptContext context,
                                               @Nullable Entity sourceActor, @Nullable String ref,
                                               boolean useAsyncTargeting, @Nullable List<Entity> targets,
                                               @Nullable Entity instigator) {
        PrefabInstance tree = context == null ? null : context.tree();
        TargetingPreset preset = tree == null || ref == null || ref.isEmpty() ? null
                : tree.assets().get(ESAssetKinds.TARGETING_PRESET, ref);
        if (preset == null) {
            WarnOnce.warn("targeting-preset-missing:" + ref,
                    "[es] Perform Targeting names a targeting preset the library cannot resolve: '{}'", ref);
            return null;
        }
        TargetingSourceContext source;
        if (sourceActor != null) {
            source = TargetingSourceContext.of(sourceActor).withInstigator(instigator);
        } else if (tree.isPlaced()) {
            // a tree put in the level by itself is no actor: it searches from where it stands, for whoever it was
            // spawned for — the level comes from them, as Unreal's context has no world of its own
            source = new TargetingSourceContext(null, instigator != null ? instigator : tree.instigator(),
                    tree.levelOrigin(1f), "", null);
        } else {
            WarnOnce.warn("targeting-no-source",
                    "[es] Perform Targeting has no body to search from — Unreal's hands back nothing then too");
            return null;
        }
        return new PerformTargetingAction(host, preset, source, targets == null ? List.of() : targets,
                useAsyncTargeting);
    }

    @Override
    public void activate() {
        if (useAsyncTargeting) {
            request = Targeting.startAsync(preset, source, initialTargets, done -> {
                request = null;
                targeted.broadcast(TargetingResults.of(done));
                host.endTask(this);
            });
        } else {
            targeted.broadcast(TargetingResults.of(Targeting.execute(preset, source, initialTargets)));
            host.endTask(this);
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
