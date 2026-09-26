package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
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
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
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
     * The run's extra when a {@code Custom Script Event} entry is entered: which event, with what —
     * the arguments by parameter name ({@link EventParams}).
     */
    public record CustomScriptEventCall(String name, Map<String, Object> args) {
    }

    /** What every {@code Custom Script Event} entry node answers, so a component can index them by name and mirror their pins. */
    public interface CustomScriptEventEntry {
        String eventName();

        /** The parameters it declares, in pin order. */
        List<EventParams.Param> params();
    }

    /**
     * What every node that names a custom script event to call answers — so a changed declaration
     * can find its callers, and so they can write down what they mirror ({@link EventParams#mirrorCallers}).
     */
    public interface CustomScriptEventCaller {
        String eventName();

        /** The script asset the event is looked up in; empty for this graph's own. */
        String scriptRef();

        /** The declaration this caller last wrote down, packed — what it falls back to when the event cannot be found. */
        String mirror();
    }

    // ---- custom script events (Unreal's Custom Event / Call Function on a script) ----

    /**
     * An entry the script itself names — Unreal's {@code Custom Event}, called {@code Custom Script
     * Event} here so it is not taken for the {@code Event} node, whose events a class declares
     * ({@code ESEvent}). Entered by {@code Call Custom Script Event}, by a timer set by event, by
     * whatever its {@code delegate} pin was bound to, or from Java through
     * {@code ScriptComponent.callCustomScriptEvent}. {@code args} is whatever the caller sent.
     *
     * <p>Its {@code delegate} output is Unreal's red pin in the node's corner: wired into
     * {@code Bind Event}, the event is what a firing runs, and — as in Unreal — its parameters are
     * then the bound event's ({@link ScriptDelegates#syncSignatures}), not editable while the wire is there.
     */
    @NodeAttribute(name = "es_custom_script_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CustomScriptEvent extends AnnotatedNode implements CustomScriptEventEntry {

        public static final String DELEGATE_PORT = "delegate";

        @Option
        public String name = "";
        @ExecOutputPort
        public ExecutionFlow next;
        /** This event, as something to bind — Unreal's delegate output pin on a custom event. */
        @OutputPort
        public ScriptDelegate delegate;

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
         *
         * <p>While the {@code delegate} pin is bound the list is the bound event's and is shown, not
         * edited — Unreal's {@code UK2Node_CustomEvent::IsEditable} is false while that pin is linked.
         */
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(EventParams.OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group -> {
                        NodeModel self = getNodeModel() instanceof NodeModel model ? model : null;
                        Component boundTo = ScriptDelegates.signatureSourceOf(graphOf(this), self);
                        if (boundTo != null) {
                            group.addConfigurator(ScriptDelegates.boundParameters(boundTo, this::params));
                            return;
                        }
                        group.addConfigurator(EventParams.rows(this::params,
                                after -> {
                                    // a row list built before the wire went in must not write over the bound signature
                                    if (ScriptDelegates.signatureSourceOf(graphOf(this), self) == null) {
                                        EventParams.redeclare(graphOf(this), self, eventName(), params(), after);
                                    }
                                },
                                this::parameterTypes));
                    }))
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

        /** Pulled by a {@code Bind Event} before this event ever ran: the delegate is all it can answer. */
        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput(DELEGATE_PORT, delegateOf(EsScriptEnv.contextOf(ctx)));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            CustomScriptEventCall call = context == null ? null : context.extra(CustomScriptEventCall.class);
            Map<String, Object> args = call == null ? null : call.args();
            List<EventParams.Param> params = params();
            for (int i = 0; i < params.size(); i++) {
                ctx.setOutput(EventParams.portId(i), EventParams.valueFor(params.get(i), args));
            }
            ctx.setOutput(DELEGATE_PORT, delegateOf(context));
            ctx.flow("next");
        }

        /** This event on whoever runs the graph — a script component, an ability's run — or none off any. */
        private ScriptDelegate delegateOf(@Nullable ScriptContext context) {
            LatentHost host = context == null ? null : context.latent();
            String name = eventName();
            return host == null || name.isEmpty() ? ScriptDelegate.NONE : new ScriptDelegate(host, name);
        }
    }

    /**
     * Runs the {@code Custom Script Event} named {@code event} on the scripts of the target object
     * (unwired: this script's own owner) — Unreal's call of a custom event on an actor
     * reference. The event runs now, or is queued when this is inside a run of the same script.
     */
    @NodeAttribute(name = "es_call_custom_script_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallCustomScriptEvent extends AnnotatedNode implements CustomScriptEventCaller {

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
            ESTarget aimed = ScriptTargets.aimedAt(ctx, context, "Call Custom Script Event");
            String name = ctx.getOption(EVENT_OPTION, String.class, "");
            Map<String, Object> args = readParameterInputs(ctx, paramsFor(ctx.getOption(SCRIPT_OPTION, String.class, ""),
                    graphOf(this), name, ctx.getOption(MIRROR_OPTION, String.class, "")));
            ctx.setOutput("ok", !name.isEmpty() && ScriptComponent.callCustomScriptEvent(aimed, name, args));
            ctx.flow("next");
        }
    }

    /**
     * <b>Create Event</b> — Unreal's {@code Create Event} ({@code UK2Node_CreateDelegate}): a custom script
     * event by name, on the target's script (unwired: this one), as a delegate for {@code Bind Event} — the
     * other way to fill its red pin than a wire from the event itself. Answers no delegate when the target has
     * no script declaring the event.
     */
    @NodeAttribute(name = "es_create_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CreateEvent extends AnnotatedNode {

        public static final String EVENT_PIN = "event";

        /** Whose event: an object — the first of its scripts that declares it — or one exact script. Unwired, this one. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public ScriptDelegate delegate;

        /**
         * The event's name, as a pin: nothing here depends on which it is before it runs — ⚠️ where Unreal's
         * picks the function when the blueprint compiles. Unwired, it is edited as the list of this graph's events,
         * a text box while there are none, since a target's script may declare one this graph does not.
         */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(EVENT_PIN, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option.event"))
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(eventNameField("", value, graphOf(this)))))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Object picked = ctx.getInputRaw(EVENT_PIN);
            String name = picked == null ? "" : picked.toString();
            ESTarget target = ctx.getInput("target", ESTarget.class, null);
            LatentHost self = context == null ? null : context.latent();
            ScriptDelegate made;
            if (name.isEmpty()) {
                made = ScriptDelegate.NONE;
            } else if (target == null) {
                // unwired is this graph's own — the script, or the ability run it is the graph of
                made = self == null ? ScriptDelegate.NONE : new ScriptDelegate(self, name);
            } else {
                made = ScriptDelegate.on(target, name);
            }
            ctx.setOutput("delegate", made);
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
            ctx.addOption(CallCustomScriptEvent.SCRIPT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(InspectorFields.assetRef("es.node.option.script",
                                    ESAssetKinds.SCRIPT,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))))
                    .build();
        }
        ctx.addOption(CallCustomScriptEvent.EVENT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        eventNameField("es.node.option.event", value,
                                declaredEvents(scriptRef == null ? "" : scriptRef.get(), graph.get()).keySet()))))
                .build();
        // storage only, never shown: what the caller mirrors, for a load that cannot yet find the event
        ctx.addOption(CallCustomScriptEvent.MIRROR_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
    }

    /**
     * A custom script event's name, edited: a dropdown of the events declared, a text box while there are none.
     * A name the declaration no longer has stays visible rather than being switched out from under the author.
     */
    static Configurator eventNameField(String label, IFieldValueConfigurable value, Collection<String> declared) {
        List<String> names = new ArrayList<>(declared);
        Supplier<String> current = () -> value.getValue() instanceof String s ? s : "";
        if (names.isEmpty()) {
            return new StringConfigurator(label, current, value::setValue, "", false);
        }
        if (!current.get().isEmpty() && !names.contains(current.get())) {
            names.add(current.get());
        }
        return new SelectorConfigurator<>(label, current, value::setValue, "", false, names, Function.identity());
    }

    /** The same for a pin: the events this graph declares. */
    private static Configurator eventNameField(String label, IFieldValueConfigurable value, @Nullable GraphModel graph) {
        return eventNameField(label, value, EventParams.declaredIn(graph).keySet());
    }

    /**
     * The parameters a caller's pins mirror: the event's declaration where it can be found — in
     * this graph, or in the named script — and otherwise what the caller last wrote down
     * ({@link CustomScriptEventCaller#mirror}), so a graph loading in an order that builds the caller
     * first, or a script that cannot be read yet, costs no pins and nothing wired to them.
     */
    static List<EventParams.Param> paramsFor(String scriptRef, @Nullable GraphModel graph, String event, String mirror) {
        List<EventParams.Param> declared = declaredEvents(scriptRef, graph).get(event);
        return declared != null ? declared : EventParams.parse(mirror);
    }

    /** The events a caller may name, with their parameters: the named script's, or — no script — this graph's own. */
    static Map<String, List<EventParams.Param>> declaredEvents(String scriptRef, @Nullable GraphModel graph) {
        return scriptRef.isEmpty() ? EventParams.declaredIn(graph) : ScriptAssets.customScriptEvents(scriptRef);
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
     * Sets a timer on the tree that runs the script's {@code Custom Script Event} named {@code event}
     * when it fires — Unreal's {@code Set Timer by Event}. {@code handle} is what the other timer
     * nodes take; a time that is not above zero sets nothing and answers no handle.
     *
     * <p>⚠️ The event is picked, not wired as Unreal's red pin is: the parameter pins here are the picked
     * event's, captured when the timer is set, and pins cannot follow a wire. Unreal's timer delegate
     * takes no parameters at all.
     */
    @NodeAttribute(name = "es_set_timer_by_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTimerByEvent extends AnnotatedNode implements CustomScriptEventCaller {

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
            return optionValue(CallCustomScriptEvent.EVENT_OPTION, String.class, "");
        }

        /** Always this script's own. */
        @Override
        public String scriptRef() {
            return "";
        }

        @Override
        public String mirror() {
            return optionValue(CallCustomScriptEvent.MIRROR_OPTION, String.class, "");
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
            String name = ctx.getOption(CallCustomScriptEvent.EVENT_OPTION, String.class, "");
            if (timers == null) {
                WarnOnce.warn("latent-no-host:Set Timer by Event:" + (context == null ? "?" : context.owner()),
                        "Set Timer by Event needs a script component to run on; it does nothing here");
            } else if (!name.isEmpty()) {
                // read now, handed over on every firing: what the pins said when the timer was set
                Map<String, Object> captured = readParameterInputs(ctx,
                        paramsFor("", graphOf(this), name, ctx.getOption(CallCustomScriptEvent.MIRROR_OPTION, String.class, "")));
                set = timers.set(host.timerOwner(), ctx.getFloat("time", 1f), ctx.getBool("looping", false),
                        ctx.getFloat("firstDelay", -1f), () -> host.callCustomScriptEvent(name, captured));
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
