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
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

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
 *
 * <p>A script that holds no task — a montage notify's — searches with {@link #executeTargetingRequest} instead.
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

    private PerformTargetingAction(
            ScriptTaskHost host,
            TargetingPreset preset,
            TargetingSourceContext source,
            List<Entity> initialTargets,
            boolean useAsyncTargeting) {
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
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) Entity sourceActor,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String targetingPreset,
            boolean useAsyncTargeting,
            @Nullable Entity instigator) {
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
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) Entity sourceActor,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String targetingPreset,
            boolean useAsyncTargeting,
            List<Entity> inTargets,
            @Nullable Entity instigator) {
        return make(host, context, sourceActor, targetingPreset, useAsyncTargeting, inTargets, instigator);
    }

    /**
     * Runs a targeting preset now and hands over what it found — Unreal's {@code ExecuteTargetingRequest}
     * ({@code TargetingSubsystem.h:131-133}), whose completion is told before it returns; here what it found is what
     * it returns. For a script that holds no task — a montage notify's — where Perform Targeting Async Action could
     * not wait on anything.
     *
     * @param context         the run
     * @param sourceActor     the body to search from; unwired, the script's own
     * @param targetingPreset the preset
     * @param inTargets       bodies to run the preset's filters and sorts over rather than select; empty to select
     * @param instigator      who is responsible, when that is someone else — what "ignore the instigator" leaves out
     * @return what the search found; nothing found for a preset the library has not got or no body to search from
     */
    @ScriptCallable(keywords = {"perform targeting", "find targets"})
    public static TargetingResults executeTargetingRequest(
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) Entity sourceActor,
            @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String targetingPreset,
            List<Entity> inTargets,
            @Nullable Entity instigator) {
        TargetingPreset preset = presetOf(context, targetingPreset);
        TargetingSourceContext source = preset == null ? null : sourceOf(context, sourceActor, instigator);
        return source == null
                ? TargetingResults.NONE
                : TargetingResults.of(Targeting.execute(preset, source, inTargets == null ? List.of() : inTargets));
    }

    /** Unreal's factories hand back nothing for no preset or no world, and the node goes on having started nothing. */
    @Nullable
    private static PerformTargetingAction make(
            ScriptTaskHost host,
            @Nullable ScriptContext context,
            @Nullable Entity sourceActor,
            @Nullable String ref,
            boolean useAsyncTargeting,
            @Nullable List<Entity> targets,
            @Nullable Entity instigator) {
        TargetingPreset preset = presetOf(context, ref);
        TargetingSourceContext source = preset == null ? null : sourceOf(context, sourceActor, instigator);
        return source == null
                ? null
                : new PerformTargetingAction(
                        host, preset, source, targets == null ? List.of() : targets, useAsyncTargeting);
    }

    /** The preset a reference names in the run's library, or null — said once for a name the library has not got. */
    @Nullable
    private static TargetingPreset presetOf(@Nullable ScriptContext context, @Nullable String ref) {
        PrefabInstance tree = context == null ? null : context.tree();
        if (tree == null || ref == null || ref.isEmpty()) {
            return null;
        }
        TargetingPreset preset = tree.assets().get(ESAssetKinds.TARGETING_PRESET, ref);
        if (preset == null) {
            WarnOnce.warn(
                    "targeting-preset-missing:" + ref,
                    "[es] Perform Targeting names a targeting preset the library cannot resolve: '{}'",
                    ref);
        }
        return preset;
    }

    /**
     * Where the search starts: the body, or — for a prefab put in the level by itself, which is no actor — where it
     * stands, for whoever it was spawned for (the level comes from them, as Unreal's context has no world of its own).
     * Null, said once, for neither.
     */
    @Nullable
    private static TargetingSourceContext sourceOf(
            ScriptContext context, @Nullable Entity sourceActor, @Nullable Entity instigator) {
        if (sourceActor != null) {
            return TargetingSourceContext.of(sourceActor).withInstigator(instigator);
        }
        PrefabInstance tree = context.tree();
        if (tree != null && tree.isPlaced()) {
            return new TargetingSourceContext(
                    null, instigator != null ? instigator : tree.instigator(), tree.levelOrigin(1f), "", null);
        }
        WarnOnce.warn(
                "targeting-no-source",
                "[es] Perform Targeting has no body to search from — Unreal's hands back nothing then too");
        return null;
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
