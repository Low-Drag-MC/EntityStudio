package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * What a <b>latent</b> node needs from whoever started the run — {@code Delay}, {@code Set Timer
 * by Event}: a clock to wait on, an owner to set timers under, and a way back into the graph
 * once the wait is over (design doc 24 §14.3).
 *
 * <p>The way back is Unreal's: the node that started the wait is executed again with a
 * {@link EsLatentNodes.LatentResume} as the run's extra, sees it is being resumed rather than
 * asked to wait, and fires its {@code completed} pin — the same road the {@code Play Montage}
 * callbacks travel. KilaGraph has no "continue from this pin" and does not need one for that.
 *
 * <p>Implemented by {@link ScriptComponent}. A context with no latent host — a notify script, a
 * test's stub — makes every latent node say so once and do nothing, as Unreal refuses a latent
 * node in a function graph.
 */
public interface LatentHost {

    /** The tree's timers, or null while the host is on no tree. */
    @Nullable
    ESTimers timers();

    /** What the host's timers are set under — what goes away with it. */
    Object timerOwner();

    /**
     * Runs {@code node} again with {@code extra} as the run's extra — queued if a run is under way,
     * dropped if the host no longer runs scripts.
     */
    void resume(NodeModel node, Object extra);

    /** The timer a latent node last set, by the node, or null — what tells a re-trigger apart. */
    @Nullable
    ESTimers.Handle latentHandle(UUID node);

    /** Remembers (or, with {@link ESTimers.Handle#NONE}, forgets) the timer a latent node set. */
    void rememberLatent(UUID node, ESTimers.Handle handle);

    /**
     * Runs the graph's {@code Custom Script Event} entries named {@code name} with {@code args} — the
     * arguments by parameter name — on their pins; what a timer set by event fires. False when the
     * graph declares no such event.
     */
    boolean callCustomScriptEvent(String name, Map<String, Object> args);

    /** What the graph bound with {@code Bind Event}, whose firings come back through {@link #resume} — let go with the graph. */
    BoundEvents boundEvents();

    /**
     * A wait a node started on something outside the graph — an async search — that comes back through
     * {@link #resume}: held until then, so what the chain before the node published stays readable, and let go
     * with the graph, which runs {@code cancel}.
     *
     * @return what the wait runs once it has come back, before it resumes the node
     */
    Runnable holdExternalWait(Runnable cancel);
}
