package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Events a script hears</b> — one node for every event any class declares ({@link ESEvent}), and the
 * three that bind one at run time.
 *
 * <table>
 *   <tr><th>node</th><th>Unreal</th></tr>
 *   <tr><td>{@code Event}</td><td>a component-bound event ({@code UK2Node_ComponentBoundEvent}) and an
 *       overridden actor event: the script's own sources, heard from the moment it starts</td></tr>
 *   <tr><td>{@code Bind Event}</td><td>an ability task / async action ({@code AbilityTask_WaitGameplayEvent},
 *       {@code UBlueprintAsyncActionBase}): heard from when it runs, on a source picked then, continuing at its
 *       own {@code On Fired} pin with the event's values on it</td></tr>
 *   <tr><td>{@code Unbind Event}</td><td>{@code Unbind Event from …} — by the handle {@code Bind Event} gave</td></tr>
 *   <tr><td>{@code Unbind All Events}</td><td>{@code Unbind all Events from …} ({@code UK2Node_ClearDelegate})</td></tr>
 * </table>
 *
 * <p>⚠️ <b>Not Unreal's {@code Bind Event to}</b>, whose red pin takes a separate custom event to run: the
 * binding and what it does sat in two places joined by a wire, and the custom event became two things at
 * once — a function to call and a handler to bind. Here the binding node is where the handling goes on, the
 * way Unreal's own latent listeners are, and a {@code Custom Script Event} is only ever called by name.
 *
 * <p>What stays an option here is what has to be known before anything runs — which event (it decides the
 * pins) and, for an entry, which object it is subscribed on. Everything else is a pin: an event's filters
 * are read when the firing arrives, so they can be wired.
 *
 * <p>Nothing about any one event is written here, nor in {@code ScriptComponent}: a class that declares an
 * event and registers it is heard.
 */
public final class EsDelegateNodes {

    public static final String GROUP = "es_event";
    public static final String EVENT_OPTION = "event";
    public static final String OBJECT_OPTION = "object";
    /** Unbind All Events' event, as a pin. */
    public static final String EVENT_PIN = "event";
    /** Bind Event's pin that runs on every firing. */
    public static final String ON_FIRED = "onFired";
    /** What Bind Event bound, for Unbind Event. */
    public static final String BINDING_PIN = "binding";

    /**
     * The run's extra when a firing comes back into the {@code Bind Event} that bound it — which node, and the
     * firing itself, so a node after it that reads a hit reads it as it would after an {@code Event} entry. Taken
     * once: a wire from {@code On Fired} back into the node binds again ({@link NodeResume}).
     */
    public static final class BoundEventFired extends NodeResume {
        private final ESEventCall call;

        public BoundEventFired(NodeModel node, ESEventCall call) {
            super(node);
            this.call = call;
        }

        public ESEventCall call() {
            return call;
        }
    }

    private EsDelegateNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    // ---- what the nodes share ----

    /**
     * The pin of a filter — prefixed, because a filter may be called anything its event likes, and an
     * {@code event} filter would otherwise be the node's own {@code event} option.
     */
    public static String filterPin(String filterName) {
        return "filter_" + filterName;
    }

    /** The event list: searchable, filed by category, with a button that opens the picked event's description. */
    static void defineEventOption(IOptionDefinitionContext ctx) {
        ctx.addOption(EVENT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        ESEventDocs.picker(() -> value.getValue() instanceof String id ? id : "", value::setValue))))
                .build();
    }

    /** One pin per filter of the event, edited as its type says; blank hears every firing. */
    static void defineFilterPins(IPortDefinitionContext ctx, @Nullable ESEvent<?, ?> event) {
        if (event == null) {
            return;
        }
        for (ESEvent.Filter<?> filter : event.filters()) {
            ctx.addInputPort(filterPin(filter.name()), filter.type())
                    .withDisplayName(Component.translatable(filter.label()))
                    .build();
        }
    }

    /**
     * The title follows the picked event, as Unreal's does ({@code UK2Node_ComponentBoundEvent::GetNodeTitle},
     * {@code UK2Node_AddDelegate::GetNodeTitle}): the node model takes a node's name once, when it is made and
     * before any option is set, so the node hands it over again every time it is defined.
     */
    static void retitle(AnnotatedNode node) {
        AbstractNodeModel model = node.getNodeModel();
        if (model != null) {
            model.setTitle(node.getDisplayName());
        }
    }

    /** One output per value the event hands over. */
    static void defineValuePins(IPortDefinitionContext ctx, @Nullable ESEvent<?, ?> event) {
        if (event == null) {
            return;
        }
        for (ESEvent.Param<?> param : event.params()) {
            ctx.addOutputPort(param.name(), param.type())
                    .withDisplayName(Component.translatable(param.label()))
                    .build();
        }
    }

    /** What the filter pins say now, by filter name — blank ones left out, as they let everything through. */
    static Map<String, String> readFilters(ExecContext ctx, ESEvent<?, ?> event) {
        if (event.filters().isEmpty()) {
            return Map.of();
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (ESEvent.Filter<?> filter : event.filters()) {
            Object value = ctx.getInputRaw(filterPin(filter.name()));
            String text = value == null ? "" : value.toString();
            if (!text.isEmpty()) {
                values.put(filter.name(), text);
            }
        }
        return values;
    }

    // ---- the entry ----

    /**
     * <b>Event</b> — the entry for any declared event: pick it, and the node's pins are what it hands over.
     * Subscribed on whatever the event's locator finds for this script — its own object's component, or the
     * named object's; the tree's; the entity the tree rides — and run for every firing its filter pins let
     * through.
     */
    @NodeAttribute(name = "es_on_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnEvent extends AnnotatedNode implements BoundEventEntry, ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;

        private String option(String id) {
            return optionValue(id, String.class, "");
        }

        @Override
        @Nullable
        public ESEvent<?, ?> event() {
            return ESEvents.byId(option(EVENT_OPTION));
        }

        @Override
        public String objectName() {
            return option(OBJECT_OPTION);
        }

        /** None: the filters are pins, read when the firing arrives. */
        @Override
        public Map<String, String> filterOptions() {
            return Map.of();
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOption(ctx);
            ESEvent<?, ?> event = event();
            if (event != null && event.locator().takesObjectName()) {
                ctx.addOption(OBJECT_OPTION, TypeHandles.STRING)
                        .withDisplayName(Component.translatable("es.node.option.event_object"))
                        .withDefaultValue("")
                        .build();
            }
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ESEvent<?, ?> event = event();
            defineFilterPins(ctx, event);
            defineValuePins(ctx, event);
            retitle(this);
        }

        /** The picked event's own description, under this node's header — what the library panel shows. */
        @Override
        @Nullable
        public UIElement createDescriptionUI() {
            ESEvent<?, ?> event = event();
            if (event == null) {
                return super.createDescriptionUI();
            }
            NodeDescriptionUI ui = NodeDescriptionUI.create().header(this, GROUP);
            ESEventDocs.write(event, ui);
            return ui.build();
        }

        /** The event's own name — "On Component Begin Overlap" — and the object it is bound to, when named. */
        @Override
        public Component getDisplayName() {
            ESEvent<?, ?> event = event();
            if (event == null) {
                return super.getDisplayName();
            }
            String object = objectName();
            return object.isEmpty() ? Component.translatable(event.label())
                    : Component.translatable(event.label()).append(" (" + object + ")");
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ESEventCall call = context == null ? null : context.extra(ESEventCall.class);
            ESEvent<?, ?> event = ESEvents.byId(ctx.getOption(EVENT_OPTION, String.class, ""));
            if (event == null) {
                ctx.flow("next");
                return;
            }
            Object payload = call != null && call.event() == event ? call.payload() : null;
            // the filter pins, read now — a wired one may say something different on every firing
            if (payload != null && !event.accepts(readFilters(ctx, event), payload)) {
                return;
            }
            // null is normal: the editor pulls the pins to draw them before anything fired
            event.arguments(payload).forEach(ctx::setOutput);
            ctx.flow("next");
        }
    }

    // ---- binding at run time ----

    /**
     * The sources a binding node means: the wired component when it is the event's kind, the entity pin
     * for an event an entity raises, else whatever the event's locator finds from the target object — the
     * same answer an entry on that object would get.
     */
    private static List<Object> sourcesOf(ExecContext ctx, ESEvent<?, ?> event, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget aimed = ScriptTargets.aimedAt(ctx, context, node);
        if (event.sourceType() == Entity.class || Entity.class.isAssignableFrom(event.sourceType())) {
            Entity entity = ctx.getInput("entity", Entity.class, null);
            if (entity == null) {
                ESObject object = aimed == null ? null : aimed.targetObject();
                PrefabInstance tree = object == null ? null : object.tree();
                entity = tree == null ? null : tree.host();
            }
            return entity == null ? List.of() : List.of(entity);
        }
        if (aimed != null && event.sourceType().isInstance(aimed)) {
            return List.of(aimed);
        }
        ESObject object = aimed == null ? null : aimed.targetObject();
        return object == null ? List.of() : event.locateUnchecked(object, "");
    }

    @Nullable
    private static ESEvent<?, ?> pickedEvent(ExecContext ctx, String node) {
        String id = ctx.getOption(EVENT_OPTION, String.class, "");
        ESEvent<?, ?> event = ESEvents.byId(id);
        if (event == null) {
            WarnOnce.warn("event-node-none:" + node + ":" + id, "{} names no registered event ('{}')", node, id);
        }
        return event;
    }

    /** Who holds the bindings and runs the graph again — a script component, an ability's run — or none, said once. */
    @Nullable
    private static LatentHost hostOf(ExecContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        LatentHost host = context == null ? null : context.latent();
        if (host == null) {
            WarnOnce.warn("event-node-host:" + node, "{} ran where nothing can hold a binding", node);
        }
        return host;
    }

    /**
     * {@link #hostOf}, and none once the host has let go of its bindings — a {@code Bind Event} in {@code End Play}
     * or {@code On End Ability} would fire into a graph that is gone; said once.
     */
    @Nullable
    private static LatentHost openHostOf(ExecContext ctx, String node) {
        LatentHost host = hostOf(ctx, node);
        if (host != null && !host.boundEvents().isOpen()) {
            WarnOnce.warn("event-node-closed:" + node, "{} ran after its graph let go of what it binds (End Play, "
                    + "On End Ability) and bound nothing", node);
            return null;
        }
        return host;
    }

    /**
     * <b>Bind Event</b> — from now on, every firing of the event on the target runs this node again at
     * {@code On Fired}, with the event's values on its pins; {@code Then} goes on at once. The shape of Unreal's
     * ability tasks and async actions, for any declared event. Bound once per source however often this runs, as
     * Unreal's {@code Bind Event} adds a function once; let go with the graph, or by {@code Unbind Event} on the
     * {@code Binding} it hands back.
     *
     * <p>The filter pins are read on every firing, as an {@code Event} entry reads its own.
     */
    @NodeAttribute(name = "es_bind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class BindEvent extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        /** Goes on at once, bound or not — Unreal's {@code Then}. */
        @ExecOutputPort
        public ExecutionFlow next;
        /** Every firing the filter pins let through, with the event's values on this node's pins. */
        @ExecOutputPort
        public ExecutionFlow onFired;
        /** Whose event; unwired, this script's own object. See {@link ScriptTargets}. */
        @InputPort
        public ESTarget target;
        /** For an event an entity raises: which entity; unwired, the one the target rides. */
        @InputPort
        public Entity entity;
        /** What this run bound, for {@code Unbind Event}. */
        @OutputPort
        public BoundEvents.Handle binding;
        /** Whether anything was bound — false when the target has nothing that raises the event. */
        @OutputPort
        public boolean bound;

        @Nullable
        private ESEvent<?, ?> event() {
            return ESEvents.byId(optionValue(EVENT_OPTION, String.class, ""));
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOption(ctx);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ESEvent<?, ?> event = event();
            defineFilterPins(ctx, event);
            defineValuePins(ctx, event);
            retitle(this);
        }

        /** "Bind Event to On Tag Changed" — Unreal's title for its {@code Bind Event}. */
        @Override
        public Component getDisplayName() {
            ESEvent<?, ?> event = event();
            return event == null ? super.getDisplayName()
                    : Component.translatable("es.node.bind_event.title", Component.translatable(event.label()));
        }

        @Override
        @Nullable
        public UIElement createDescriptionUI() {
            ESEvent<?, ?> event = event();
            if (event == null) {
                return super.createDescriptionUI();
            }
            NodeDescriptionUI ui = NodeDescriptionUI.create().header(this, GROUP);
            ui.paragraphKey("kg.node.es_bind_event.tooltip");
            ui.section("es.event.doc.bound");
            ESEventDocs.write(event, ui);
            return ui.build();
        }

        @Override
        public void execute(ExecContext ctx) {
            NodeModel node = ctx.getNode();
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            BoundEventFired fired = context == null ? null : context.extra(BoundEventFired.class);
            if (fired != null && fired.take(node)) {
                ESEventCall call = fired.call();
                // the filter pins, read now — a wired one may say something different on every firing
                if (call.event().accepts(readFilters(ctx, call.event()), call.payload())) {
                    call.event().arguments(call.payload()).forEach(ctx::setOutput);
                    // the binding that fired, not whichever this node made last — bound on several targets, an
                    // Unbind Event here lets go of the one that answered
                    ctx.setOutput(BINDING_PIN, new BoundEvents.Handle(call.event(), List.of(call.source()), node));
                    ctx.setOutput("bound", true);
                    ctx.flow(ON_FIRED);
                }
                return;
            }
            ESEvent<?, ?> event = pickedEvent(ctx, "Bind Event");
            LatentHost host = openHostOf(ctx, "Bind Event");
            List<Object> sources = event == null || host == null ? List.of() : sourcesOf(ctx, event, "Bind Event");
            for (Object source : sources) {
                host.boundEvents().bind(event, source, node, () -> event.listenUnchecked(source, Map.of(),
                        payload -> host.resume(node, new BoundEventFired(node, new ESEventCall(event, source, payload)))));
            }
            ctx.setOutput(BINDING_PIN, sources.isEmpty() ? BoundEvents.Handle.NONE
                    : new BoundEvents.Handle(event, sources, node));
            ctx.setOutput("bound", !sources.isEmpty());
            ctx.flow("next");
        }
    }

    /**
     * <b>Unbind Event</b> — what one {@code Bind Event} run bound, off again, by the {@code Binding} it handed
     * back: Unreal's {@code Unbind Event from}, which names the event and the dispatcher where this takes the
     * handle, as {@code Clear Timer by Handle} does. Nothing for a binding already let go.
     */
    @NodeAttribute(name = "es_unbind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class UnbindEvent extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public BoundEvents.Handle binding;

        @Override
        public void execute(ExecContext ctx) {
            LatentHost host = hostOf(ctx, "Unbind Event");
            if (host != null) {
                host.boundEvents().unbind(ctx.getInput(BINDING_PIN, BoundEvents.Handle.class, null));
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Unbind All Events</b> — Unreal's {@code Unbind all Events from}: every event this graph bound to the event on
     * the target. The event is a pin: nothing here depends on which it is before it runs — ⚠️ where Unreal's node is
     * made for one dispatcher.
     */
    @NodeAttribute(name = "es_unbind_all_events", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class UnbindAllEvents extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Entity entity;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(EVENT_PIN, EsScriptTypeHandles.EVENT)
                    .withDisplayName(Component.translatable("es.node.option.event"))
                    .build();
        }

        @Override
        public void execute(ExecContext ctx) {
            Object id = ctx.getInputRaw(EVENT_PIN);
            ESEvent<?, ?> event = ESEvents.byId(id == null ? "" : id.toString());
            if (event == null) {
                WarnOnce.warn("event-node-none:Unbind All Events:" + id,
                        "Unbind All Events names no registered event ('{}')", id);
            }
            LatentHost host = hostOf(ctx, "Unbind All Events");
            if (event != null && host != null) {
                for (Object source : sourcesOf(ctx, event, "Unbind All Events")) {
                    host.boundEvents().unbindAll(event, source);
                }
            }
            ctx.flow("next");
        }
    }
}
