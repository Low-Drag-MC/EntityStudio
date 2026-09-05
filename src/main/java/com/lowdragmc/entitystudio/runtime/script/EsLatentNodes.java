package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The <b>latent</b> nodes — Unreal's {@code Delay}, {@code Retriggerable Delay} and
 * {@code Delay Until Next Tick} (design doc 24 §14): the run stops at the node, and the graph is
 * entered again at its {@code completed} pin when the tree's timers say so.
 *
 * <p>All three are shells over {@link ESTimers}, the Java API, through the run's
 * {@link LatentHost}. Their difference is only what a second trigger does while one is pending —
 * exactly Unreal's ({@code KismetSystemLibrary.cpp}: {@code Delay} finds an existing
 * {@code FDelayAction} for the node and does nothing; {@code RetriggerableDelay} resets it).
 *
 * <p>⚠️ The clock is the tick, not the frame: a delay started from an input handler on the
 * client's frame still ends on a tick, so the two sides of a replicated entity agree on when.
 */
public final class EsLatentNodes {

    private static final String GROUP = "es_script";

    private EsLatentNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    /**
     * The run's extra when a latent node is entered again after its wait: the node sees itself
     * named here and fires {@code completed} instead of waiting again.
     */
    public record LatentResume(NodeModel node) {
    }

    /** What a second trigger does to a wait that is still pending. */
    private enum Retrigger { IGNORE, RESTART }

    /**
     * Waits {@code duration} seconds of tick time, then fires {@code completed}. A trigger while
     * a wait is pending is ignored, as Unreal's is. Zero waits for the next tick.
     */
    @NodeAttribute(name = "es_delay", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Delay extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public float duration = 0.2f;
        @ExecOutputPort
        public ExecutionFlow completed;

        @Override
        public void execute(ExecContext ctx) {
            awaitTimer(ctx,ctx.getInput("duration", Float.class, 0.2f), Retrigger.IGNORE, "Delay");
        }
    }

    /**
     * {@code Delay} whose wait starts over on every trigger — Unreal's {@code Retriggerable
     * Delay}: fires {@code completed} only once {@code duration} has passed with no trigger.
     */
    @NodeAttribute(name = "es_retriggerable_delay", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RetriggerableDelay extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public float duration = 0.2f;
        @ExecOutputPort
        public ExecutionFlow completed;

        @Override
        public void execute(ExecContext ctx) {
            awaitTimer(ctx,ctx.getInput("duration", Float.class, 0.2f), Retrigger.RESTART, "Retriggerable Delay");
        }
    }

    /**
     * Fires {@code completed} on the next tick, before the components — Unreal's {@code Delay
     * Until Next Tick}: what lets a Begin Play finish before something acts on what it set up.
     */
    @NodeAttribute(name = "es_delay_until_next_tick", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class DelayUntilNextTick extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow completed;

        @Override
        public void execute(ExecContext ctx) {
            awaitTimer(ctx,0f, Retrigger.IGNORE, "Delay Until Next Tick");
        }
    }

    /**
     * The one wait: resumed, fire; pending and told to ignore, do nothing; otherwise set the timer
     * that will resume this node, under the host's owner, and remember it by the node.
     */
    private static void awaitTimer(ExecContext ctx, @Nullable Float duration, Retrigger onRetrigger, String what) {
        NodeModel node = ctx.getNode();
        ScriptContext context = EsMontageNodes.contextOf(ctx);
        LatentResume resume = context == null ? null : context.extra(LatentResume.class);
        LatentHost host = context == null ? null : context.latent();
        UUID id = node.getUid();
        if (resume != null && resume.node() == node) {
            if (host != null) {
                host.rememberLatent(id, ESTimers.Handle.NONE);
            }
            ctx.flow("completed");
            return;
        }
        ESTimers timers = host == null ? null : host.timers();
        if (timers == null) {
            // a notify script, a standalone run: nothing here ticks, so nothing could ever resume
            // it — said once rather than left as a pin that never fires
            WarnOnce.warn("latent-no-host:" + what + ":" + (context == null ? "?" : context.owner()),
                    "{} needs a script component to run on; it does nothing here", what);
            return;
        }
        ESTimers.Handle pending = host.latentHandle(id);
        if (pending != null && timers.exists(pending)) {
            if (onRetrigger == Retrigger.IGNORE) {
                return;
            }
            timers.clear(pending);
        }
        float seconds = duration == null || Float.isNaN(duration) ? 0f : Math.max(0f, duration);
        Object owner = host.timerOwner();
        Runnable resumeNode = () -> host.resume(node, new LatentResume(node));
        ESTimers.Handle handle = seconds > 0f
                ? timers.set(owner, seconds, resumeNode)
                : timers.setForNextTick(owner, resumeNode);
        host.rememberLatent(id, handle);
    }
}
