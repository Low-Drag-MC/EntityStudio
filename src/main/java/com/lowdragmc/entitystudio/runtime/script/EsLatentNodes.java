package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The nodes that call a script's own events — Unreal's {@code Custom Event}, its call, and {@code Create Event}, the
 * event as a value that {@code Set Timer by Event} ({@link TimerLibrary}) runs later (design doc 24 §14, doc 47 §13.5).
 * The waits themselves — {@code Delay} and its kin — are latent functions ({@link FlowControlLibrary}); the name is
 * from when they lived here.
 */
public final class EsLatentNodes {

    private static final String GROUP = "es_script";

    private EsLatentNodes() {}

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {}

    /**
     * The run's extra when a {@code Custom Script Event} entry is entered: which event, with what —
     * the arguments by parameter name ({@link EventParams}).
     */
    public record CustomScriptEventCall(String name, Map<String, Object> args) {}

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
     * ({@code ESEvent}). Entered by {@code Call Custom Script Event}, by a timer set by event, or
     * from Java through {@code ScriptComponent.callCustomScriptEvent}. {@code args} is whatever the
     * caller sent.
     *
     * <p>⚠️ Only ever called by name: it has no delegate pin to bind, as Unreal's has — a declared
     * event is heard by {@code Bind Event} itself, at its own {@code On Fired} pin.
     */
    @NodeAttribute(name = "es_custom_script_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CustomScriptEvent extends AnnotatedNode implements CustomScriptEventEntry {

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
                    .withConfigurable(
                            (value, type) -> IConfigurable.create(group -> group.addConfigurator(EventParams.rows(
                                    this::params,
                                    after -> EventParams.redeclare(
                                            graphOf(this),
                                            getNodeModel() instanceof NodeModel self ? self : null,
                                            eventName(),
                                            params(),
                                            after),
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
            CustomScriptEventCall call = context == null ? null : context.extra(CustomScriptEventCall.class);
            Map<String, Object> args = call == null ? null : call.args();
            List<EventParams.Param> params = params();
            for (int i = 0; i < params.size(); i++) {
                ctx.setOutput(EventParams.portId(i), EventParams.valueFor(params.get(i), args));
            }
            ctx.flow("next");
        }
    }

    /**
     * Runs the {@code Custom Script Event} named {@code event} on the scripts of the target object
     * (unwired: this script's own owner) — Unreal's call of a custom event on an actor
     * reference. The event runs now — inside a run of the same script too, before this node goes on,
     * as Unreal's call. Unwired in a graph that is no object's script — a state tree node's, an ability's — and
     * naming no other script, it is the graph's own event, as a Blueprint calls a custom event on
     * {@code self} (doc 52 §4.6 ②); one naming another script still goes to the owner's.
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
            LatentHost host = context == null ? null : context.latent();
            String script = ctx.getOption(SCRIPT_OPTION, String.class, "");
            // unwired, a graph run by no object's script — a state tree node's, an ability's — calling an event of its
            // own declaration is its own self
            boolean own = host != null
                    && !(host instanceof ScriptComponent)
                    && script.isEmpty()
                    && ctx.getNode() != null
                    && !ScriptTargets.wired(ctx.getNode());
            ESTarget aimed = own ? null : ScriptTargets.aimedAt(ctx, context, "Call Custom Script Event");
            String name = ctx.getOption(EVENT_OPTION, String.class, "");
            Map<String, Object> args = readParameterInputs(
                    ctx, paramsFor(script, graphOf(this), name, ctx.getOption(MIRROR_OPTION, String.class, "")));
            ctx.setOutput(
                    "ok",
                    !name.isEmpty()
                            && (own
                                    ? host.callCustomScriptEvent(name, args)
                                    : ScriptComponent.callCustomScriptEvent(aimed, name, args)));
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
    static void defineEventOptions(
            IOptionDefinitionContext ctx, @Nullable Supplier<String> scriptRef, Supplier<GraphModel> graph) {
        if (scriptRef != null) {
            ctx.addOption(CallCustomScriptEvent.SCRIPT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(InspectorFields.assetRef(
                                    "es.node.option.script",
                                    ESAssetKinds.SCRIPT,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))))
                    .build();
        }
        ctx.addOption(CallCustomScriptEvent.EVENT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    List<String> names =
                            new ArrayList<>(declaredEvents(scriptRef == null ? "" : scriptRef.get(), graph.get())
                                    .keySet());
                    Supplier<String> current = () -> value.getValue() instanceof String s ? s : "";
                    if (names.isEmpty()) {
                        group.addConfigurator(
                                new StringConfigurator("es.node.option.event", current, value::setValue, "", false));
                    } else {
                        if (!current.get().isEmpty() && !names.contains(current.get())) {
                            names.add(current.get());
                        }
                        group.addConfigurator(new SelectorConfigurator<>(
                                "es.node.option.event",
                                current,
                                value::setValue,
                                "",
                                false,
                                names,
                                Function.identity()));
                    }
                }))
                .build();
        // storage only, never shown: what the caller mirrors, for a load that cannot yet find the event
        ctx.addOption(CallCustomScriptEvent.MIRROR_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
    }

    /**
     * The parameters a caller's pins mirror: the event's declaration where it can be found — in
     * this graph, or in the named script — and otherwise what the caller last wrote down
     * ({@link CustomScriptEventCaller#mirror}), so a graph loading in an order that builds the caller
     * first, or a script that cannot be read yet, costs no pins and nothing wired to them.
     */
    static List<EventParams.Param> paramsFor(
            String scriptRef, @Nullable GraphModel graph, String event, String mirror) {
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

    /** The same, read where a pure node is worked out. */
    static Map<String, Object> readParameterInputs(EvalContext ctx, List<EventParams.Param> params) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < params.size(); i++) {
            args.put(params.get(i).name(), ctx.getInputRaw(EventParams.portId(i)));
        }
        return args;
    }

    // ---- an event as a value (Unreal's Create Event) ----

    /**
     * <b>Create Event</b> — one of this script's {@code Custom Script Event}s as a value, for a function that runs it
     * later: Unreal's {@code Create Event} ({@code K2Node_CreateDelegate}), whose red pin feeds {@code Set Timer by
     * Event}'s. Graph language, as Unreal's is: what it names is declared in this graph.
     *
     * <p>Ours: the picked event's parameter pins, read when the value is made — when the function it is wired into
     * runs — and handed to the event every time it is run, what Unreal's C++ binds as a payload. Unreal's timer
     * delegate takes no parameters.
     */
    @NodeAttribute(name = "es_create_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CreateEvent extends AnnotatedNode implements CustomScriptEventCaller {

        @OutputPort
        public ScriptEventRef event;

        @Override
        public String eventName() {
            return optionValue(CallCustomScriptEvent.EVENT_OPTION, String.class, "");
        }

        /** Always this script's own — Unreal's binds a function of the blueprint it is in. */
        @Override
        public String scriptRef() {
            return "";
        }

        @Override
        public String mirror() {
            return optionValue(CallCustomScriptEvent.MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOptions(ctx, null, () -> graphOf(this));
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineParameterInputs(ctx, paramsFor("", graphOf(this), eventName(), mirror()));
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            LatentHost host = context == null ? null : context.latent();
            String name = ctx.getOption(CallCustomScriptEvent.EVENT_OPTION, String.class, "");
            if (host == null || name == null || name.isEmpty()) {
                ctx.setOutput("event", ScriptEventRef.NONE);
                return;
            }
            Map<String, Object> args = readParameterInputs(
                    ctx,
                    paramsFor(
                            "",
                            graphOf(this),
                            name,
                            ctx.getOption(CallCustomScriptEvent.MIRROR_OPTION, String.class, "")));
            ctx.setOutput("event", new ScriptEventRef(host, name, args));
        }
    }
}
