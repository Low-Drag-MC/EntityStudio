package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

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

    /**
     * The run's extra when a {@code Custom Event} entry is entered: which event, with what — the
     * arguments by parameter name ({@link EventParams}).
     */
    public record EventCall(String name, Map<String, Object> args) {
    }

    /** What every {@code Custom Event} entry node answers, so a component can index them by name and mirror their pins. */
    public interface CustomEventEntry {
        String eventName();

        /** The parameters it declares, in pin order. */
        List<EventParams.Param> params();
    }

    /**
     * What every node that names an event to call answers — so a changed declaration can find its
     * callers, and so they can write down what they mirror ({@link EventParams#mirrorCallers}).
     */
    public interface CustomEventCaller {
        String eventName();

        /** The script asset the event is looked up in; empty for this graph's own. */
        String scriptRef();

        /** The declaration this caller last wrote down, packed — what it falls back to when the event cannot be found. */
        String mirror();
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

        @Override
        public String eventName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public List<EventParams.Param> params() {
            return EventParams.parse(optionValue(EventParams.OPTION, String.class, ""));
        }

        /**
         * The parameter list, Unreal's Inputs in the event's Details: a row per parameter, its
         * name and type. Every edit goes through {@link EventParams#redeclare}, which re-defines
         * this node and every caller naming this event, carrying the wires with the parameters.
         */
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(EventParams.OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                            EventParams.rows(this::params,
                                    after -> EventParams.redeclare(graphOf(this),
                                            getNodeModel() instanceof NodeModel self ? self : null,
                                            eventName(), params(), after),
                                    this::parameterTypes))))
                    .build();
        }

        /** One output per parameter, by position, labelled with its name — see {@link EventParams#portId}. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            List<EventParams.Param> params = params();
            for (int i = 0; i < params.size(); i++) {
                EventParams.Param param = params.get(i);
                ctx.addOutputPort(EventParams.portId(i), param.type())
                        .withDisplayName(Component.literal(param.name()))
                        .build();
            }
        }

        /** What a parameter may be: whatever the script's blackboard lets a variable be. */
        private Collection<TypeHandle> parameterTypes() {
            return graphOf(this) instanceof CustomGraphModelImpl model ? model.getVariableSupportTypes() : List.of();
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            EventCall call = context == null ? null : context.extra(EventCall.class);
            Map<String, Object> args = call == null ? null : call.args();
            List<EventParams.Param> params = params();
            for (int i = 0; i < params.size(); i++) {
                ctx.setOutput(EventParams.portId(i), EventParams.valueFor(params.get(i), args));
            }
            ctx.flow("next");
        }
    }

    /**
     * Runs the {@code Custom Event} named {@code event} on the scripts of the target object
     * (unwired: this script's own owner) — Unreal's call of a custom event on an actor
     * reference. The event runs now, or is queued when this is inside a run of the same script.
     */
    @NodeAttribute(name = "es_call_custom_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallCustomEvent extends AnnotatedNode implements CustomEventCaller {

        /**
         * The script asset whose event this calls — what the event dropdown lists and what the
         * parameter pins mirror. Empty, the common case: this graph's own declaration, for a call
         * on the owner or on another object running the same script.
         */
        public static final String SCRIPT_OPTION = "script";
        public static final String EVENT_OPTION = "event";
        /** Hidden: the declaration this caller mirrors, written before a save — see {@link EventParams#mirrorCallers}. */
        public static final String MIRROR_OPTION = "mirror";

        @ExecInputPort
        public ExecutionFlow trigger;
        /**
         * Whose event: an object — every script component on it — or one exact script component.
         * Unwired, the script's owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public boolean ok;

        @Override
        public String eventName() {
            return optionValue(EVENT_OPTION, String.class, "");
        }

        @Override
        public String scriptRef() {
            return optionValue(SCRIPT_OPTION, String.class, "");
        }

        @Override
        public String mirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOptions(ctx, this::scriptRef, () -> graphOf(this));
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineParameterInputs(ctx, paramsFor(scriptRef(), graphOf(this), eventName(), mirror()));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ESTarget aimed = ScriptTargets.aimedAt(ctx, context, "Call Custom Event");
            String name = ctx.getOption(EVENT_OPTION, String.class, "");
            Map<String, Object> args = readParameterInputs(ctx, paramsFor(ctx.getOption(SCRIPT_OPTION, String.class, ""),
                    graphOf(this), name, ctx.getOption(MIRROR_OPTION, String.class, "")));
            boolean any = false;
            if (aimed instanceof ScriptComponent one) {
                // aimed at one exact script: only that one, which is what naming it means. The pin
                // could not carry a component before ESTarget, so an object with three scripts was
                // the finest aim an author had.
                any = !name.isEmpty() && one.callEvent(name, args);
            } else {
                // ⚠️ The object's OWN scripts, not the subtree's: a component an object may have
                // several of is not the same question as "the one blueprint under here", and fanning
                // an event down into a child prefab's scripts is not what naming the parent means.
                ESObject object = aimed == null ? null : aimed.targetObject();
                if (object != null && !name.isEmpty()) {
                    for (ESComponent component : object.components()) {
                        if (component instanceof ScriptComponent script) {
                            any |= script.callEvent(name, args);
                        }
                    }
                }
            }
            ctx.setOutput("ok", any);
            ctx.flow("next");
        }
    }

    // ---- what the callers share: the event option and the mirrored parameter pins ----

    @Nullable
    static GraphModel graphOf(AnnotatedNode node) {
        return node.getNodeModel() == null ? null : node.getNodeModel().getGraphModel();
    }

    /**
     * The {@code event} option — a dropdown of the events the named script (given a
     * {@code scriptRef}) or this graph declares, a text field while it declares none — and, when
     * {@code scriptRef} is given, the script asset option before it. A name the declaration no
     * longer has stays visible in the dropdown rather than being switched out from under the author.
     */
    static void defineEventOptions(IOptionDefinitionContext ctx, @Nullable Supplier<String> scriptRef,
                                   Supplier<GraphModel> graph) {
        if (scriptRef != null) {
            ctx.addOption(CallCustomEvent.SCRIPT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(InspectorFields.assetRef("es.node.option.script",
                                    ESAssetKinds.SCRIPT,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))))
                    .build();
        }
        ctx.addOption(CallCustomEvent.EVENT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    List<String> names = new ArrayList<>(
                            declaredEvents(scriptRef == null ? "" : scriptRef.get(), graph.get()).keySet());
                    Supplier<String> current = () -> value.getValue() instanceof String s ? s : "";
                    if (names.isEmpty()) {
                        group.addConfigurator(new StringConfigurator("es.node.option.event", current, value::setValue, "", false));
                    } else {
                        if (!current.get().isEmpty() && !names.contains(current.get())) {
                            names.add(current.get());
                        }
                        group.addConfigurator(new SelectorConfigurator<>("es.node.option.event", current, value::setValue,
                                "", false, names, Function.identity()));
                    }
                }))
                .build();
        // storage only, never shown: what the caller mirrors, for a load that cannot yet find the event
        ctx.addOption(CallCustomEvent.MIRROR_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
    }

    /**
     * The parameters a caller's pins mirror: the event's declaration where it can be found — in
     * this graph, or in the named script — and otherwise what the caller last wrote down
     * ({@link CustomEventCaller#mirror}), so a graph loading in an order that builds the caller
     * first, or a script that cannot be read yet, costs no pins and nothing wired to them.
     */
    static List<EventParams.Param> paramsFor(String scriptRef, @Nullable GraphModel graph, String event, String mirror) {
        List<EventParams.Param> declared = declaredEvents(scriptRef, graph).get(event);
        return declared != null ? declared : EventParams.parse(mirror);
    }

    /** The events a caller may name, with their parameters: the named script's, or — no script — this graph's own. */
    static Map<String, List<EventParams.Param>> declaredEvents(String scriptRef, @Nullable GraphModel graph) {
        return scriptRef.isEmpty() ? EventParams.declaredIn(graph) : ScriptAssets.customEvents(scriptRef);
    }

    /** One input per parameter, by position, labelled with its name — the mirror of the event's outputs. */
    static void defineParameterInputs(IPortDefinitionContext ctx, List<EventParams.Param> params) {
        for (int i = 0; i < params.size(); i++) {
            EventParams.Param param = params.get(i);
            var port = ctx.addInputPort(EventParams.portId(i), param.type())
                    .withDisplayName(Component.literal(param.name()));
            // ⭐ The declaration's own default, so the pin an author has not touched sends what the
            // author said rather than zero — and so the box shows it, which is the only way anybody
            // finds out a parameter has a default at all.
            if (param.declaredDefault() != null) {
                port.withDefaultValue(param.declaredDefault());
            }
            port.build();
        }
    }

    /** The call's arguments by name, read off the mirrored pins. */
    static Map<String, Object> readParameterInputs(ExecContext ctx, List<EventParams.Param> params) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < params.size(); i++) {
            args.put(params.get(i).name(), ctx.getInputRaw(EventParams.portId(i)));
        }
        return args;
    }

    // ---- timers by handle (Unreal's Set Timer by Event and the handle nodes) ----

    /**
     * Sets a timer on the tree that runs the script's {@code Custom Event} named {@code event}
     * when it fires — Unreal's {@code Set Timer by Event}. {@code handle} is what the other timer
     * nodes take; a time that is not above zero sets nothing and answers no handle.
     */
    @NodeAttribute(name = "es_set_timer_by_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTimerByEvent extends AnnotatedNode implements CustomEventCaller {

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public float time = 1f;
        @InputPort
        public boolean looping = false;
        @InputPort
        public float firstDelay = -1f;
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public ESTimers.Handle handle;

        @Override
        public String eventName() {
            return optionValue(CallCustomEvent.EVENT_OPTION, String.class, "");
        }

        /** Always this script's own. */
        @Override
        public String scriptRef() {
            return "";
        }

        @Override
        public String mirror() {
            return optionValue(CallCustomEvent.MIRROR_OPTION, String.class, "");
        }

        /** This script's events only — Unreal's takes a delegate of the blueprint it is in. */
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOptions(ctx, null, () -> graphOf(this));
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineParameterInputs(ctx, paramsFor("", graphOf(this), eventName(), mirror()));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            LatentHost host = context == null ? null : context.latent();
            ESTimers timers = host == null ? null : host.timers();
            ESTimers.Handle set = ESTimers.Handle.NONE;
            String name = ctx.getOption(CallCustomEvent.EVENT_OPTION, String.class, "");
            if (timers == null) {
                WarnOnce.warn("latent-no-host:Set Timer by Event:" + (context == null ? "?" : context.owner()),
                        "Set Timer by Event needs a script component to run on; it does nothing here");
            } else if (!name.isEmpty()) {
                // read now, handed over on every firing: what the pins said when the timer was set
                Map<String, Object> captured = readParameterInputs(ctx,
                        paramsFor("", graphOf(this), name, ctx.getOption(CallCustomEvent.MIRROR_OPTION, String.class, "")));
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
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null || context.tree() == null ? null : context.tree().timers();
    }

    @Nullable
    private static ESTimers treeTimers(EvalContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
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
        ScriptContext context = EsScriptEnv.contextOf(ctx);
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
