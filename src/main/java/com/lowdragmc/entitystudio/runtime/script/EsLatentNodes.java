package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import net.minecraft.nbt.CompoundTag;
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

    /** The run's extra when a {@code Custom Event} entry is entered: which event, with what. */
    public record EventCall(String name, CompoundTag args) {
    }

    /** What every {@code Custom Event} entry node answers, so a component can index them by name. */
    public interface CustomEventEntry {
        String eventName();
    }

    // ---- custom events (Unreal's Custom Event / Call Function on a script) ----

    /**
     * An entry the script itself names — Unreal's {@code Custom Event}: entered by {@code Call
     * Custom Event}, by a timer set by event, or from Java through
     * {@code ScriptComponent.callEvent}. {@code args} is whatever the caller sent.
     */
    @NodeAttribute(name = "es_custom_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CustomEvent extends AnnotatedNode implements CustomEventEntry {

        @Option
        public String name = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public CompoundTag args = new CompoundTag();

        @Override
        public String eventName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsMontageNodes.contextOf(ctx);
            EventCall call = context == null ? null : context.extra(EventCall.class);
            ctx.setOutput("args", call == null ? new CompoundTag() : call.args());
            ctx.flow("next");
        }
    }

    /**
     * Runs the {@code Custom Event} named {@code event} on the scripts of the target object
     * (unwired: this script's own owner) — Unreal's call of a custom event on an actor
     * reference. The event runs now, or is queued when this is inside a run of the same script.
     */
    @NodeAttribute(name = "es_call_custom_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallCustomEvent extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public ESObject target;
        @Option
        public String event = "";
        @InputPort
        public CompoundTag args = new CompoundTag();
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsMontageNodes.contextOf(ctx);
            ESObject object = ScriptTargets.of(ctx, context, "Call Custom Event");
            String name = ctx.getOption("event", String.class, "");
            CompoundTag sent = ctx.getInput("args", CompoundTag.class, null);
            boolean any = false;
            if (object != null && !name.isEmpty()) {
                for (ESComponent component : object.components()) {
                    if (component instanceof ScriptComponent script) {
                        any |= script.callEvent(name, sent == null ? new CompoundTag() : sent.copy());
                    }
                }
            }
            ctx.setOutput("ok", any);
            ctx.flow("next");
        }
    }

    // ---- timers by handle (Unreal's Set Timer by Event and the handle nodes) ----

    /**
     * Sets a timer on the tree that runs the script's {@code Custom Event} named {@code event}
     * when it fires — Unreal's {@code Set Timer by Event}. {@code handle} is what the other timer
     * nodes take; a time that is not above zero sets nothing and answers no handle.
     */
    @NodeAttribute(name = "es_set_timer_by_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTimerByEvent extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @Option
        public String event = "";
        @InputPort
        public float time = 1f;
        @InputPort
        public boolean looping = false;
        @InputPort
        public float firstDelay = -1f;
        @InputPort
        public CompoundTag args = new CompoundTag();
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public ESTimers.Handle handle;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsMontageNodes.contextOf(ctx);
            LatentHost host = context == null ? null : context.latent();
            ESTimers timers = host == null ? null : host.timers();
            ESTimers.Handle set = ESTimers.Handle.NONE;
            String name = ctx.getOption("event", String.class, "");
            if (timers == null) {
                WarnOnce.warn("latent-no-host:Set Timer by Event:" + (context == null ? "?" : context.owner()),
                        "Set Timer by Event needs a script component to run on; it does nothing here");
            } else if (!name.isEmpty()) {
                CompoundTag sent = ctx.getInput("args", CompoundTag.class, null);
                CompoundTag captured = sent == null ? new CompoundTag() : sent.copy();
                set = timers.set(host.timerOwner(), ctx.getFloat("time", 1f), ctx.getBool("looping", false),
                        ctx.getFloat("firstDelay", -1f), () -> host.callEvent(name, captured));
            }
            ctx.setOutput("handle", set);
            ctx.flow("next");
        }
    }

    /** Unreal's {@code Clear and Invalidate Timer by Handle}: the timer stops; nothing for no such timer. */
    @NodeAttribute(name = "es_clear_timer", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearTimer extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public ESTimers.Handle handle;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ESTimers timers = treeTimers(ctx);
            if (timers != null) {
                timers.clear(ctx.getInput("handle", ESTimers.Handle.class, null));
            }
            ctx.flow("next");
        }
    }

    /** Unreal's {@code Pause Timer by Handle}: it stops counting until unpaused. */
    @NodeAttribute(name = "es_pause_timer", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PauseTimer extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public ESTimers.Handle handle;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ESTimers timers = treeTimers(ctx);
            if (timers != null) {
                timers.pause(ctx.getInput("handle", ESTimers.Handle.class, null));
            }
            ctx.flow("next");
        }
    }

    /** Unreal's {@code Unpause Timer by Handle}: it goes on from where it was paused. */
    @NodeAttribute(name = "es_unpause_timer", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class UnpauseTimer extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public ESTimers.Handle handle;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ESTimers timers = treeTimers(ctx);
            if (timers != null) {
                timers.unpause(ctx.getInput("handle", ESTimers.Handle.class, null));
            }
            ctx.flow("next");
        }
    }

    /** Unreal's {@code Is Timer Active by Handle}: set and not paused. */
    @NodeAttribute(name = "es_is_timer_active", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsTimerActive extends AnnotatedNode {

        @InputPort
        public ESTimers.Handle handle;
        @OutputPort
        public boolean active;

        @Override
        public void evaluate(EvalContext ctx) {
            ESTimers timers = treeTimers(ctx);
            ctx.setOutput("active", timers != null && timers.isActive(ctx.getInput("handle", ESTimers.Handle.class, null)));
        }
    }

    /** Unreal's {@code Get Timer Remaining Time by Handle}: seconds until it next fires, -1 for none. */
    @NodeAttribute(name = "es_get_timer_remaining", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTimerRemaining extends AnnotatedNode {

        @InputPort
        public ESTimers.Handle handle;
        @OutputPort
        public float remaining;

        @Override
        public void evaluate(EvalContext ctx) {
            ESTimers timers = treeTimers(ctx);
            ctx.setOutput("remaining", timers == null ? -1f : timers.remaining(ctx.getInput("handle", ESTimers.Handle.class, null)));
        }
    }

    /**
     * Seconds the tree has been ticking — Unreal's {@code Get Game Time Since Creation} for the
     * prefab; 0 in the editor. World time in ticks is the blueprint library's own level node.
     */
    @NodeAttribute(name = "es_get_time_since_creation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTimeSinceCreation extends AnnotatedNode {

        @OutputPort
        public float seconds;

        @Override
        public void evaluate(EvalContext ctx) {
            ESTimers timers = treeTimers(ctx);
            ctx.setOutput("seconds", timers == null ? 0f : timers.now());
        }
    }

    /** The tree's timers from a run's context, or null off any tree. */
    @Nullable
    private static ESTimers treeTimers(ExecContext ctx) {
        ScriptContext context = EsMontageNodes.contextOf(ctx);
        return context == null || context.tree() == null ? null : context.tree().timers();
    }

    @Nullable
    private static ESTimers treeTimers(EvalContext ctx) {
        ScriptContext context = EsMontageNodes.contextOf(ctx);
        return context == null || context.tree() == null ? null : context.tree().timers();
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
