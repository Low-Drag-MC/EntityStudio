package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * What a <b>latent</b> call needs from whoever started the run — {@code Delay}, {@code Set Timer
 * by Event}: a clock to wait on, an owner to set timers under, the action each node waits on —
 * Unreal's {@code FLatentActionManager} — and a way back into the graph once the wait is over
 * (design doc 24 §14.3).
 *
 * <p>The way back is Unreal's: the node that started the wait is executed again with a
 * {@link LatentInfo.Resume} as the run's extra, sees it is being resumed rather than asked to
 * wait, and fires its {@code Completed} pin — the same road a task's delegates travel. KilaGraph
 * has no "continue from this pin" and does not need one for that.
 *
 * <p>Implemented by {@link ScriptComponent} and an ability's run. A context with no latent host —
 * a notify script, a test's stub — makes every latent call say so once and do nothing, as Unreal
 * refuses a latent node in a function graph.
 */
public interface LatentHost {

    /** The tree's timers, or null while the host is on no tree. */
    @Nullable
    ESTimers timers();

    /** What the host's timers are set under — what goes away with it. */
    Object timerOwner();

    /**
     * Runs {@code node} again with {@code extra} as the run's extra — queued if a run is under way,
     * dropped if the host no longer runs scripts: a wait coming back, which Unreal's latent action
     * manager runs on a tick of its own, never inside a flow.
     */
    void resume(NodeModel node, Object extra);

    /**
     * {@link #resume} there and then — inside a run under way too, before the node that set it off goes
     * on: a bound event's firing, which Unreal's delegate runs inside its broadcast
     * ({@code ScriptDelegates.h:1436-1447}).
     */
    void resumeNow(NodeModel node, Object extra);

    /** The action a latent node waits on, by the node, or null — what tells a second call apart. */
    @Nullable
    LatentAction latentAction(UUID node);

    /**
     * Keeps {@code action} as what the node waits on — or, null, forgets it. Kept until it finishes or the graph goes,
     * which cancels it.
     */
    void putLatentAction(UUID node, @Nullable LatentAction action);

    /**
     * Runs the graph's {@code Custom Script Event} entries named {@code name} with {@code args} — the
     * arguments by parameter name — on their pins; what a timer set by event fires. There and then, as
     * Unreal calls a custom event: called from inside a run of the graph, its chain has run before the
     * calling node goes on. False when the graph declares no such event.
     */
    boolean callCustomScriptEvent(String name, Map<String, Object> args);

    /** What the graph bound with {@code Bind Event}, whose firings come back through {@link #resumeNow} — let go with the graph. */
    BoundEvents boundEvents();
}
