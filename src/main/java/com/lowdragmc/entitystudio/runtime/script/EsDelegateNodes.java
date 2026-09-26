package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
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
 *   <tr><td>{@code Bind Event}</td><td>{@code Bind Event to …} ({@code UK2Node_AddDelegate})</td></tr>
 *   <tr><td>{@code Unbind Event}</td><td>{@code Unbind Event from …} ({@code UK2Node_RemoveDelegate})</td></tr>
 *   <tr><td>{@code Unbind All Events}</td><td>{@code Unbind all Events from …} ({@code UK2Node_ClearDelegate})</td></tr>
 * </table>
 *
 * <p>Nothing about any one event is written here, nor in {@code ScriptComponent}: a class that declares an
 * event and registers it is heard.
 */
public final class EsDelegateNodes {

    public static final String GROUP = "es_event";
    public static final String EVENT_OPTION = "event";
    public static final String OBJECT_OPTION = "object";
    /** The {@code Custom Event} a binding runs — Unreal's red delegate wire, by name. */
    public static final String HANDLER_OPTION = "handler";

    private EsDelegateNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    // ---- what the nodes share ----

    /** Reads an option off whichever kind of node or context asks. */
    @FunctionalInterface
    interface AnnotatedNodeOptions {
        String option(String id);
    }

    /** The event list, None first. */
    static void defineEventOption(IOptionDefinitionContext ctx) {
        ctx.addOption(EVENT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    for (ESEvent<?, ?> event : ESEvents.all()) {
                        ids.add(event.id());
                    }
                    group.addConfigurator(new SelectorConfigurator<>("es.node.option.event",
                            () -> value.getValue() instanceof String id ? id : "",
                            value::setValue, "", true, ids, EsDelegateNodes::labelOf));
                }))
                .build();
    }

    private static String labelOf(String id) {
        ESEvent<?, ?> event = ESEvents.byId(id);
        return event == null ? (id.isEmpty() ? "es.node.option.event.none" : id) : event.label();
    }

    /** One option per filter of the event, each with the editor its kind wants. */
    static void defineFilterOptions(IOptionDefinitionContext ctx, AnnotatedNode node, @Nullable ESEvent<?, ?> event) {
        if (event == null) {
            return;
        }
        for (ESEvent.Filter<?> filter : event.filters()) {
            switch (filter.kind()) {
                case TEXT -> ctx.addOption(filter.name(), TypeHandles.STRING)
                        .withDisplayName(Component.translatable(filter.label()))
                        .withDefaultValue("")
                        .build();
                case GAMEPLAY_TAG -> ctx.addOption(filter.name(), EsTagTypeHandles.TAG)
                        .withDisplayName(Component.translatable(filter.label()))
                        .withDefaultValue("")
                        .build();
                case MONTAGE -> MontageFilterOption.define(ctx, node, filter.name(), filter.label());
                case INPUT_ACTION -> ctx.addOption(filter.name(), TypeHandles.STRING)
                        .withDisplayName(Component.empty())
                        .withDefaultValue("")
                        .withConfigurable((value, type) -> IConfigurable.create(group ->
                                group.addConfigurator(InspectorFields.assetRef(filter.label(),
                                        ESAssetKinds.INPUT_ACTION,
                                        () -> value.getValue() instanceof String ref ? ref : "",
                                        value::setValue))))
                        .build();
            }
        }
    }

    static Map<String, String> filterOptionsOf(@Nullable ESEvent<?, ?> event, AnnotatedNodeOptions node) {
        if (event == null || event.filters().isEmpty()) {
            return Map.of();
        }
        Map<String, String> options = new LinkedHashMap<>();
        for (ESEvent.Filter<?> filter : event.filters()) {
            String value = node.option(filter.name());
            if (!value.isEmpty()) {
                options.put(filter.name(), value);
            }
        }
        return options;
    }

    /** What a firing hands over, by parameter name — a {@code Custom Event}'s arguments. */
    static Map<String, Object> argumentsOf(ESEvent<?, ?> event, Object payload) {
        Map<String, Object> args = new LinkedHashMap<>();
        publish(event, payload, args::put);
        return args;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void publish(ESEvent<?, ?> event, @Nullable Object payload, java.util.function.BiConsumer<String, Object> sink) {
        boolean ours = payload != null && event.payloadType().isInstance(payload);
        for (ESEvent.Param param : event.params()) {
            sink.accept(param.name(), ours ? param.value().apply(payload) : param.type().getDefaultValue());
        }
    }

    // ---- the entry ----

    /**
     * <b>Event</b> — the entry for any declared event: pick it, and the node's pins are what it hands over.
     * Subscribed on whatever the event's locator finds for this script — its own object's component, or the
     * named object's; the tree's; the entity the tree rides — and run for every firing its filters let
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

        @Override
        public Map<String, String> filterOptions() {
            return filterOptionsOf(event(), this::option);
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
            defineFilterOptions(ctx, this, event);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ESEvent<?, ?> event = event();
            if (event == null) {
                return;
            }
            for (ESEvent.Param<?> param : event.params()) {
                ctx.addOutputPort(param.name(), param.type())
                        .withDisplayName(Component.translatable(param.label()))
                        .build();
            }
        }

        /**
         * The picked event's documentation — what it is and what each pin hands over — where a node's panel reads
         * its own: the event says where its keys are ({@link ESEvent#docs()}).
         */
        @Override
        @Nullable
        public com.lowdragmc.lowdraglib2.gui.ui.UIElement createDescriptionUI() {
            ESEvent<?, ?> event = event();
            if (event == null || event.docs().isEmpty()) {
                return super.createDescriptionUI();
            }
            String base = event.docs();
            var ui = com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI.create().header(this, GROUP);
            ui.paragraphKey(base + ".tooltip");
            ui.paragraphSeries(base + ".desc");
            if (getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.InputOutputPortsNodeModel model) {
                boolean titled = false;
                for (var port : model.getOutputsByDisplayOrder()) {
                    String key = base + ".out." + port.getName();
                    if (!com.lowdragmc.lowdraglib2.utils.LocalizationUtils.exist(key)) {
                        continue;
                    }
                    if (!titled) {
                        ui.section("kg.desc.section.ports");
                        titled = true;
                    }
                    var type = port.getDataTypeHandle();
                    ui.entry(port.getDisplayName(), TypeHandles.EXECUTION_FLOW.equals(type) ? null : type,
                            Component.translatable(key));
                }
            }
            return ui.hasContent() ? ui.build() : null;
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
            if (event != null) {
                // null is normal: the editor pulls the pins to draw them before anything fired
                publish(event, call != null && call.event() == event ? call.payload() : null, ctx::setOutput);
            }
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

    /**
     * <b>Bind Event</b> — Unreal's {@code Bind Event to}: from now on, every firing of the event on the target
     * runs this graph's {@code Custom Event} named in {@code handler}, with the event's values as its
     * arguments by name. Bound once however often this runs; let go with the graph.
     */
    @NodeAttribute(name = "es_bind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class BindEvent extends AnnotatedNode {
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

        private String option(String id) {
            return optionValue(id, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOption(ctx);
            ctx.addOption(HANDLER_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option.event_handler"))
                    .withDefaultValue("")
                    .build();
            defineFilterOptions(ctx, this, ESEvents.byId(option(EVENT_OPTION)));
        }

        @Override
        public void execute(ExecContext ctx) {
            boolean any = false;
            ESEvent<?, ?> event = pickedEvent(ctx, "Bind Event");
            String handler = ctx.getOption(HANDLER_OPTION, String.class, "");
            BoundEvents bound = boundEventsOf(ctx, "Bind Event");
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            LatentHost host = context == null ? null : context.latent();
            if (event != null && bound != null && host != null && !handler.isEmpty()) {
                Map<String, String> options = filterOptionsOf(event, this::option);
                for (Object source : sourcesOf(ctx, event, "Bind Event")) {
                    Subscription subscription = event.listenUnchecked(source, options,
                            payload -> host.callEvent(handler, argumentsOf(event, payload)));
                    bound.bind(event, source, handler, subscription);
                    any = true;
                }
            }
            ctx.setOutput("bound", any);
            ctx.flow("next");
        }
    }

    /** <b>Unbind Event</b> — Unreal's {@code Unbind Event from}: that handler off the event on the target. */
    @NodeAttribute(name = "es_unbind_event", group = GROUP, graphTypes = {EsScriptGraph.class, EsAbilityGraph.class})
    public static class UnbindEvent extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Entity entity;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOption(ctx);
            ctx.addOption(HANDLER_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option.event_handler"))
                    .withDefaultValue("")
                    .build();
        }

        @Override
        public void execute(ExecContext ctx) {
            ESEvent<?, ?> event = pickedEvent(ctx, "Unbind Event");
            String handler = ctx.getOption(HANDLER_OPTION, String.class, "");
            BoundEvents bound = boundEventsOf(ctx, "Unbind Event");
            if (event != null && bound != null) {
                for (Object source : sourcesOf(ctx, event, "Unbind Event")) {
                    bound.unbind(event, source, handler);
                }
            }
            ctx.flow("next");
        }
    }

    /** <b>Unbind All Events</b> — Unreal's {@code Unbind all Events from}: every handler this graph bound to the event on the target. */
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
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEventOption(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            ESEvent<?, ?> event = pickedEvent(ctx, "Unbind All Events");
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
