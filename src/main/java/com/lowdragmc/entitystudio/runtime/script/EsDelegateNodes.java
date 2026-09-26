package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.Subscription;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Events a script hears</b> — one node for every event any class declares ({@link ESEvent}), and the
 * three Unreal uses to bind one at run time.
 *
 * <table>
 *   <tr><th>node</th><th>Unreal</th></tr>
 *   <tr><td>{@code Event}</td><td>a component-bound event ({@code UK2Node_ComponentBoundEvent}) and an
 *       overridden actor event: pick the event, the pins are what it hands over</td></tr>
 *   <tr><td>{@code Bind Event}</td><td>{@code Bind Event to …} ({@code UK2Node_AddDelegate}): its red pin takes
 *       the {@code Custom Script Event} that a firing runs</td></tr>
 *   <tr><td>{@code Unbind Event}</td><td>{@code Unbind Event from …} ({@code UK2Node_RemoveDelegate})</td></tr>
 *   <tr><td>{@code Unbind All Events}</td><td>{@code Unbind all Events from …} ({@code UK2Node_ClearDelegate})</td></tr>
 * </table>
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
    /** Bind Event's red pin — the custom script event a firing runs; Unreal labels it {@code Event}. */
    public static final String DELEGATE_PIN = "delegate";
    /** Unbind All Events' event, as a pin. */
    public static final String EVENT_PIN = "event";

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
            if (event == null) {
                return;
            }
            defineFilterPins(ctx, event);
            for (ESEvent.Param<?> param : event.params()) {
                ctx.addOutputPort(param.name(), param.type())
                        .withDisplayName(Component.translatable(param.label()))
                        .build();
            }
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

    @Nullable
    private static BoundEvents boundEventsOf(ExecContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        LatentHost host = context == null ? null : context.latent();
        if (host == null) {
            WarnOnce.warn("event-node-host:" + node, "{} ran where nothing can hold a binding", node);
        }
        return host == null ? null : host.boundEvents();
    }

    /** The delegate on the red pin, or none — said once, since a binding to nothing is a wire the author forgot. */
    private static ScriptDelegate delegateOf(ExecContext ctx, String node) {
        ScriptDelegate delegate = ctx.getInput(DELEGATE_PIN, ScriptDelegate.class, null);
        if (delegate == null || !delegate.isBound()) {
            WarnOnce.warn("event-node-delegate:" + node, "{} has nothing on its Event pin — wire a Custom Script "
                    + "Event's delegate pin, or a Create Event, into it", node);
            return ScriptDelegate.NONE;
        }
        return delegate;
    }

    /**
     * What the bound event's parameters follow while its delegate pin is wired into one of these — the picked
     * event's pins, by name and type.
     */
    @Nullable
    private static List<EventParams.Param> signatureOf(@Nullable ESEvent<?, ?> event) {
        if (event == null) {
            return null;
        }
        List<EventParams.Param> signature = new ArrayList<>(event.params().size());
        for (ESEvent.Param<?> param : event.params()) {
            signature.add(new EventParams.Param(param.name(), param.type()));
        }
        return List.copyOf(signature);
    }

    /** The name the bound event's read-only parameters say they follow. */
    private static Component signatureNameOf(String node, @Nullable ESEvent<?, ?> event) {
        return Component.translatable(node).append(": ")
                .append(event == null ? Component.literal("?") : Component.translatable(event.label()));
    }

    /**
     * <b>Bind Event</b> — Unreal's {@code Bind Event to}: from now on, every firing of the event on the target
     * runs the {@code Custom Script Event} wired into the red {@code Event} pin, with the event's values as its
     * arguments by name. That event's parameters become the picked event's while the wire stands, as in
     * Unreal. Bound once however often this runs; let go with the graph.
     */
    @NodeAttribute(name = "es_bind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class BindEvent extends AnnotatedNode implements ScriptDelegates.SignatureSource {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Whose event; unwired, this script's own object. See {@link ScriptTargets}. */
        @InputPort
        public ESTarget target;
        /** For an event an entity raises: which entity; unwired, the one the target rides. */
        @InputPort
        public Entity entity;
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
            ctx.addInputPort(DELEGATE_PIN, EsScriptTypeHandles.SCRIPT_DELEGATE)
                    .withDisplayName(Component.translatable("es.node.pin.delegate"))
                    .build();
            defineFilterPins(ctx, event());
            // a changed event is a changed signature for whatever is bound here — Unreal reconstructs it too
            ScriptDelegates.syncSignatures(EsLatentNodes.graphOf(this));
        }

        @Override
        public String delegatePort() {
            return DELEGATE_PIN;
        }

        @Override
        @Nullable
        public List<EventParams.Param> delegateSignature() {
            return signatureOf(event());
        }

        @Override
        public Component signatureName() {
            return signatureNameOf("kg.node.es_bind_event", event());
        }

        @Override
        @Nullable
        public UIElement createDescriptionUI() {
            ESEvent<?, ?> event = event();
            UIElement own = super.createDescriptionUI();
            if (event == null) {
                return own;
            }
            NodeDescriptionUI ui = NodeDescriptionUI.create().header(this, GROUP);
            ui.paragraphKey("kg.node.es_bind_event.tooltip");
            ui.section("es.event.doc.bound");
            ESEventDocs.write(event, ui);
            return ui.build();
        }

        @Override
        public void execute(ExecContext ctx) {
            boolean any = false;
            ESEvent<?, ?> event = pickedEvent(ctx, "Bind Event");
            BoundEvents bound = boundEventsOf(ctx, "Bind Event");
            ScriptDelegate delegate = delegateOf(ctx, "Bind Event");
            if (event != null && bound != null && delegate.isBound()) {
                Map<String, String> filters = readFilters(ctx, event);
                for (Object source : sourcesOf(ctx, event, "Bind Event")) {
                    Subscription subscription = event.listenUnchecked(source, filters,
                            payload -> delegate.execute(event.arguments(payload)));
                    bound.bind(event, source, delegate, subscription);
                    any = true;
                }
            }
            ctx.setOutput("bound", any);
            ctx.flow("next");
        }
    }

    /** <b>Unbind Event</b> — Unreal's {@code Unbind Event from}: the event on the red pin off the event on the target. */
    @NodeAttribute(name = "es_unbind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class UnbindEvent extends AnnotatedNode implements ScriptDelegates.SignatureSource {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Entity entity;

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
            ctx.addInputPort(DELEGATE_PIN, EsScriptTypeHandles.SCRIPT_DELEGATE)
                    .withDisplayName(Component.translatable("es.node.pin.delegate"))
                    .build();
            ScriptDelegates.syncSignatures(EsLatentNodes.graphOf(this));
        }

        @Override
        public String delegatePort() {
            return DELEGATE_PIN;
        }

        @Override
        @Nullable
        public List<EventParams.Param> delegateSignature() {
            return signatureOf(event());
        }

        @Override
        public Component signatureName() {
            return signatureNameOf("kg.node.es_unbind_event", event());
        }

        @Override
        public void execute(ExecContext ctx) {
            ESEvent<?, ?> event = pickedEvent(ctx, "Unbind Event");
            BoundEvents bound = boundEventsOf(ctx, "Unbind Event");
            ScriptDelegate delegate = delegateOf(ctx, "Unbind Event");
            if (event != null && bound != null && delegate.isBound()) {
                for (Object source : sourcesOf(ctx, event, "Unbind Event")) {
                    bound.unbind(event, source, delegate);
                }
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
            BoundEvents bound = boundEventsOf(ctx, "Unbind All Events");
            if (event != null && bound != null) {
                for (Object source : sourcesOf(ctx, event, "Unbind All Events")) {
                    bound.unbindAll(event, source);
                }
            }
            ctx.flow("next");
        }
    }
}
