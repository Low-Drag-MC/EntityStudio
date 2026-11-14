package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.LatentAction;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * The Animation Blueprint a graph is running for — Unreal's AnimInstance as {@code self} in its own graph: what an
 * Event Graph asks about the blueprint itself rather than about a component, with no Target pin
 * ({@code AnimationBlueprintTargets.blueprint}). One per entity's run, pointed at its animation instance as the run
 * starts, so a call allocates nothing.
 *
 * <p>Its members are offered in an Animation Blueprint's graph alone: nothing else runs for a blueprint.
 *
 * <p>And the host of its graph's waits, tasks and bound events, as Unreal's AnimInstance owns its latent actions: a
 * {@code Delay} comes back here, and goes when the graph does ({@link #retire}). Reached by the graph's runs as their
 * latent host ({@code ScriptContext.latent}), which is how the blueprint's own functions find it too.
 */
@ScriptClass(category = "es_anim", threadSafe = true)
public final class AnimationBlueprintRun implements LatentHost, ScriptTaskHost {

    @Nullable
    private AnimGraphInstance instance;
    /** What runs its graph's entries again; null for a run that has no graph behind it (a pin drawn in an editor) */
    @Nullable
    private final EventGraphExecution execution;

    private final Map<UUID, LatentAction> latentActions = new HashMap<>(0);
    private final List<ScriptTask> tasks = new ArrayList<>(0);
    private final BoundEvents boundEvents = new BoundEvents(this::side);
    /** Whether its graph runs — until it is retired */
    private boolean live = true;

    AnimationBlueprintRun(@Nullable EventGraphExecution execution) {
        this.execution = execution;
        boundEvents.open();
    }

    void bind(@Nullable AnimGraphInstance instance) {
        this.instance = instance;
    }

    /** The animation instance the run drives, or null outside a run. */
    @Nullable
    public AnimGraphInstance instance() {
        return instance;
    }

    /**
     * The mover this blueprint animates — the nearest one above it in its prefab, while it is moving a body — or
     * nothing. Nothing in an editor preview, whose mover moves no body and still holds the numbers it was built with; a
     * Not Null on it is the guard every update opens with. Wire it into the Target of what reads the mover — left
     * unwired, a Target reads nothing.
     *
     * @implNote Unreal's {@code TryGetPawnOwner()->GetMovementComponent()}; the Not Null guard is Unreal's Is Valid.
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"try get pawn owner", "movement component", "mover"})
    public MovementComponent getOwningMovement() {
        AnimGraphInstance bound = instance;
        Object source = bound == null ? null : bound.movementSource();
        return source instanceof MovementComponent mover && mover.hasBody() ? mover : null;
    }

    /**
     * What a named curve of the playing animation is at: the value the last update blended, so one update behind a
     * graph that reads it; 0 for a curve nothing plays.
     *
     * @param curveName the curve's name, as the clip names it
     * @implNote Unreal's {@code UAnimInstance::GetCurveValue} reads the proxy's curves, filled during evaluation, so
     * its {@code BlueprintUpdateAnimation} sees the previous frame's too. A linear walk over a handful of interned
     * names, which is what every per-frame reader of a curve does.
     */
    @ScriptCallable(pure = true)
    public float getCurveValue(String curveName) {
        AnimGraphInstance bound = instance;
        return bound == null || curveName == null || curveName.isEmpty() ? 0f : bound.curveValue(curveName);
    }

    // ---- the host of its graph's waits, tasks and bound events ----

    /** Takes waits and bindings again — its graph playing again after it was retired (a component switched back on). */
    void open() {
        if (!live) {
            live = true;
            boundEvents.open();
        }
    }

    /**
     * Everything its graph started let go — waits, tasks, bindings, timers — and nothing taken from now on: the graph
     * is going, as Unreal's AnimInstance takes its latent actions with it. Once. One that throws as it is let go of is
     * said once, and the rest let go all the same.
     */
    void retire() {
        if (!live) {
            return;
        }
        live = false;
        letGo(boundEvents::close);
        List<ScriptTask> running = List.copyOf(tasks);
        tasks.clear();
        for (ScriptTask task : running) {
            letGo(task::cancel);
        }
        List<LatentAction> pending = List.copyOf(latentActions.values());
        latentActions.clear();
        for (LatentAction action : pending) {
            letGo(action::cancel);
        }
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
    }

    private void letGo(Runnable step) {
        try {
            step.run();
        } catch (Exception | LinkageError e) {
            StackTraceElement[] at = e.getStackTrace();
            WarnOnce.warn(
                    "abp-let-go-threw-" + side() + "#" + e.getClass().getName() + "@"
                            + (at.length == 0 ? "?" : at[0].toString()),
                    e,
                    "something an Animation Blueprint's Event Graph was letting go of threw; the rest is let go "
                            + "all the same");
        }
    }

    @Override
    @Nullable
    public ESTimers timers() {
        return instance != null && instance.blueprint() instanceof ESComponent component ? component.timers() : null;
    }

    /** The run, not the component: its graph going clears its own timers, not a script's on the same object. */
    @Override
    public Object timerOwner() {
        return this;
    }

    @Override
    public void resume(NodeModel node, Object extra) {
        if (live && execution != null) {
            execution.runEntries(extra, List.of(node), false);
        } else if (extra instanceof LatentInfo.Resume finished) {
            finished.completes();
        }
    }

    @Override
    public void resumeNow(NodeModel node, Object extra) {
        if (live && execution != null) {
            execution.runEntries(extra, List.of(node), true);
        }
    }

    @Override
    @Nullable
    public LatentAction latentAction(UUID node) {
        return latentActions.get(node);
    }

    /** Not once retired: nothing would ever take a wait started then back. */
    @Override
    public void putLatentAction(UUID node, @Nullable LatentAction action) {
        if (action == null) {
            latentActions.remove(node);
        } else if (!live) {
            action.cancel();
        } else {
            latentActions.put(node, action);
        }
    }

    /** A custom event of its graph called — there and then, before the calling node goes on, as Unreal's call. */
    @Override
    public boolean callCustomScriptEvent(String name, @Nullable Map<String, Object> args) {
        List<NodeModel> named =
                execution == null ? null : execution.customEvents().get(name);
        if (named == null || named.isEmpty()) {
            return false;
        }
        if (live) {
            execution.runEntries(
                    new EsLatentNodes.CustomScriptEventCall(name, args == null ? Map.of() : args), named, true);
        }
        return true;
    }

    @Override
    public BoundEvents boundEvents() {
        return boundEvents;
    }

    @Override
    public boolean beginTask(ScriptTask task) {
        if (task == null) {
            return false;
        }
        if (!live) {
            task.cancel();
            return false;
        }
        tasks.add(task);
        task.activate();
        return true;
    }

    @Override
    public void endTask(ScriptTask task) {
        if (tasks.remove(task)) {
            task.cancel();
            if (execution != null) {
                execution.settle();
            }
        }
    }

    @Override
    public boolean hasTask(ScriptTask task) {
        return tasks.contains(task);
    }

    @Override
    public void fireTask(NodeModel node, Object extra) {
        if (live && execution != null) {
            execution.runEntries(extra, List.of(node), true);
        }
    }

    /** Whether its graph runs — not retired. */
    boolean isLive() {
        return live;
    }

    /** Whether a wait or a task of its graph is pending — what keeps an entry's outputs readable to its chain. */
    boolean hasPending() {
        return !latentActions.isEmpty() || !tasks.isEmpty();
    }

    String side() {
        Object host = instance == null ? null : instance.host();
        var level = host instanceof ESObject object && object.tree() != null
                ? object.tree().level()
                : null;
        return level != null && level.isClientSide() ? "client" : "server";
    }
}
