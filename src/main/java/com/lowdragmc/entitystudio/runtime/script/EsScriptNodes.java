package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgHandles;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgPins;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptEnums;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The nodes every script gets, whoever hosts it: where it is running (doc 24 §5.2), the entries a
 * {@link ScriptComponent} fires (§5.3), and the entries a notify script is entered from (§3.2, {@code es:script}).
 *
 * <p>Everything here reads the run's {@link ScriptContext} and nothing else. The input nodes in {@code EsInputNodes}
 * read the context's extra as a {@code ScriptInputHost}; these read the parts every run has. A node asked outside a
 * run — the editor drawing a pin — answers its declared default rather than throwing, the same tolerance every node in
 * this project extends.
 *
 * <p>Two kinds of reference pin. {@code Get Host Entity} publishes a KilaGraph {@link Entity}, the type its whole
 * {@code mc/entity}, {@code mc/action} and {@code mc/world} libraries take: position, health, damage, effects, sounds,
 * particles, commands. The prefab side has its own pair (doc 24 §12.3): an {@code ESObject} of the tree — what every
 * {@code target} pin takes, published by {@code Get Owner} / {@code Find Object} and by an exposed ESObject variable —
 * and an {@code ESComponent} of one, published by {@code Get Component} and consumed by
 * {@code Set Component Enabled}. A pin nothing can be wired to is a dead pin (doc 24 §9), which is why each type
 * arrived together with its first consumer.
 */
public final class EsScriptNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_script";

    private EsScriptNodes() {}

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {}

    // ---- lifecycle entries: what a ScriptComponent fires ----

    /**
     * Runs once when the component starts running — Unreal's {@code BeginPlay}, on the actor blueprint. On both
     * sides: a server copy and every client copy each get one.
     *
     * <p>Fires on every activation, not only the first, because that is what {@code onEnable} means here: a component
     * switched off and on again has begun play again.
     */
    @NodeAttribute(name = "es_begin_play", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BeginPlay extends AnnotatedNode implements ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** Runs once when the component stops running — Unreal's {@code EndPlay}. Pairs with {@link BeginPlay}. */
    @NodeAttribute(name = "es_end_play", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class EndPlay extends AnnotatedNode implements ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * Runs every simulation tick, on both sides — Unreal's {@code Event Tick}, on the 20 Hz clock rather than the
     * frame. A graph with none of these costs its component nothing per tick.
     */
    @NodeAttribute(name = "es_tick", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Tick extends AnnotatedNode implements ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** Seconds this tick covers. */
        @OutputPort
        public float deltaSeconds;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("deltaSeconds", context == null ? 0f : context.deltaSeconds());
            ctx.flow("next");
        }
    }

    // ---- where am I ----
    // Get Owner, Get Host Entity and Get Level are the run's own queries: ScriptContext's script functions; Find
    // Object(s) and Get Component(s) / Get Component In Parent are ESObject's, Get Entity Prefabs and Find Component(s)
    // On Entity ESEntityRuntime's, and Is / Set Component Enabled and Get Component Owner ESComponent's (doc 47)

    // ---- a value of an enum ----

    /** The Enum Constant's two options: which enum, by its class name, and which of its values. */
    public static final String ENUM_OPTION = "enum";

    public static final String ENUM_VALUE_OPTION = "value";

    /**
     * One value of an enum, picked: what a member's enum answer is compared with ({@code Equals}), chosen between
     * ({@code Select}) or handed on — Unreal's literal enum. The enum is one a script member uses
     * ({@link ScriptEnums}); the pin takes its type, so it also wires into any input of that enum.
     *
     * <p>In both kinds of graph by registration rather than by being a script node shown in the other: an Animation
     * Blueprint's update is kept on the game thread for a node that is only a script's, and this reads nothing.
     */
    @NodeAttribute(
            name = "es_enum_constant",
            group = GROUP,
            graphTypes = {EsScriptGraph.class, EsEventGraph.class})
    public static class EnumConstant extends AnnotatedNode {

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(ENUM_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    // a search, not a dropdown: every enum any function takes or gives back is in it, dozens and
                    // growing with every mod's members
                    .withConfigurable((value, type) -> IConfigurable.create(group -> {
                        var search = new SearchComponentConfigurator<>(
                                "es.node.option.enum_type",
                                () -> value.getValue() instanceof String s ? s : "",
                                chosen -> value.setValue(chosen == null ? "" : chosen),
                                "",
                                true,
                                EnumConstant::search,
                                EnumConstant::label,
                                UIElementProvider.text(chosen ->
                                        Component.literal(chosen == null || chosen.isEmpty() ? "---" : label(chosen))));
                        // as wide as the node title alone leaves it, a chosen enum's name is cut after a dozen letters,
                        // and the list that opens under it is no wider
                        search.searchComponent.layout(l -> l.minWidth(SEARCH_WIDTH));
                        group.addConfigurator(search);
                    }))
                    .build();
            ctx.addOption(ENUM_VALUE_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable(
                            (value, type) -> IConfigurable.create(group -> group.addConfigurator(new EnumValuePicker(
                                    () -> optionValue(ENUM_OPTION, String.class, ""),
                                    () -> value.getValue() instanceof String s ? s : "",
                                    value::setValue))))
                    .build();
        }

        /**
         * The Value row: the chosen enum's values, built again whenever another enum is chosen. Picking one changes a
         * value, not the set of options, so the Inspector would keep the old row ({@code MoveInputDocs.fieldChecklist}
         * rebuilds itself for the same reason). A value the new enum does not have is let go, back to its first.
         */
        private static final class EnumValuePicker extends ConfiguratorGroup {
            private final Supplier<String> enumName;
            private final Supplier<String> value;
            private final Consumer<String> setValue;

            @Nullable
            private String builtFor;

            EnumValuePicker(Supplier<String> enumName, Supplier<String> value, Consumer<String> setValue) {
                super("", false);
                hideTitle();
                this.enumName = enumName;
                this.value = value;
                this.setValue = setValue;
                rebuild();
            }

            private void rebuild() {
                removeAllConfigurators();
                builtFor = enumName.get();
                Class<?> chosen = ScriptEnums.byName(builtFor);
                boolean any = chosen != null && chosen.getEnumConstants().length > 0;
                // empty, the group would still draw its frame: a blank bar under the enum search. The frame is hidden,
                // not the group: a hidden element is not ticked, and the tick is what rebuilds this once one is chosen
                configuratorContainer.setDisplay(any);
                if (!any) {
                    return;
                }
                List<String> names = new ArrayList<>();
                for (Object constant : chosen.getEnumConstants()) {
                    names.add(((Enum<?>) constant).name());
                }
                if (!value.get().isEmpty() && !names.contains(value.get())) {
                    setValue.accept("");
                }
                addConfigurator(new SelectorConfigurator<>(
                        "es.node.option.enum_value",
                        () -> value.get().isEmpty() ? names.getFirst() : value.get(),
                        setValue,
                        names.getFirst(),
                        false,
                        names,
                        name -> EnumAccessor.getEnumDisplayKey((Enum<?>) ScriptEnums.constant(chosen, name))));
            }

            @Override
            public void screenTick() {
                super.screenTick();
                if (!Objects.equals(builtFor, enumName.get())) {
                    rebuild();
                }
            }
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            Class<?> chosen = ScriptEnums.byName(optionValue(ENUM_OPTION, String.class, ""));
            ctx.addOutputPort("out", chosen == null ? TypeHandles.UNKNOWN : KGTypeHandles.handleFor(chosen))
                    .withDisplayName(Component.translatable("kg.pin.value"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            String enumName = ctx.getOption(ENUM_OPTION, String.class, "");
            Class<?> chosen = ScriptEnums.byName(enumName);
            String name = ctx.getOption(ENUM_VALUE_OPTION, String.class, "");
            Object constant = ScriptEnums.constant(chosen, name);
            if (constant == null && name.isEmpty() && chosen != null && chosen.getEnumConstants().length > 0) {
                // nothing picked yet: the first, as the selector shows it
                constant = chosen.getEnumConstants()[0];
            } else if (constant == null && !name.isEmpty()) {
                // a name the enum no longer has is nothing, not its first value — which is the "none" of most enums
                // and would compare equal to an empty hand — as a member's own enum pin reads it (MemberCall)
                WarnOnce.warn(
                        "enum-constant:" + enumName + ":" + name,
                        "Enum Constant: {} has no value '{}' — it gives nothing",
                        enumName,
                        name);
            }
            ctx.setOutput("out", constant);
        }

        private static final float SEARCH_WIDTH = 120f;

        /** How many of an enum's values its row shows, so two enums of the same name can be told apart. */
        private static final int HINTED_VALUES = 3;

        /** An enum's row: its name, and what its first values are called. */
        private static String label(String className) {
            Class<?> type = ScriptEnums.byName(className);
            if (type == null) {
                return className;
            }
            Object[] constants = type.getEnumConstants();
            List<String> shown = new ArrayList<>();
            for (int i = 0; i < Math.min(HINTED_VALUES, constants.length); i++) {
                shown.add(valueName((Enum<?>) constants[i]));
            }
            String more = constants.length > HINTED_VALUES ? ", …" : "";
            return type.getSimpleName() + "  (" + String.join(", ", shown) + more + ")";
        }

        /**
         * The enums whose name, or any of whose values' names as the Inspector shows them, has {@code word} in it: so
         * "bow" — or 拉弓 — finds the arm pose and the item use. Runs off the UI thread, so it checks for interruption:
         * the query moves on while a worker is still walking the list.
         */
        private static void search(String word, Consumer<String> handler) {
            String query = word.toLowerCase(Locale.ROOT);
            for (Class<?> type : ScriptEnums.all()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (type.getSimpleName().toLowerCase(Locale.ROOT).contains(query) || anyValueNamed(type, query)) {
                    handler.accept(type.getName());
                }
            }
        }

        private static boolean anyValueNamed(Class<?> type, String query) {
            for (Object constant : type.getEnumConstants()) {
                Enum<?> value = (Enum<?>) constant;
                if (value.name().toLowerCase(Locale.ROOT).contains(query)
                        || valueName(value).toLowerCase(Locale.ROOT).contains(query)) {
                    return true;
                }
            }
            return false;
        }

        private static String valueName(Enum<?> value) {
            return Component.translatable(EnumAccessor.getEnumDisplayKey(value)).getString();
        }
    }

    // ---- another script's exposed variables (doc 24 §12.3): Unreal's Target.Var ----

    /** The two options the script variable nodes share: which script asset, and which of its exposed variables. */
    public static final String SCRIPT_OPTION = "script";

    public static final String VARIABLE_OPTION = "name";

    /**
     * Unreal's {@code Cast To BP_X} folded into the node: the {@code script} option names the asset, the {@code name}
     * option is then a list of that script's exposed variables (a free text field while the asset cannot be read), and
     * the value pin takes the declaration's type — see {@link #variablePinType}. Left empty, the node stays untyped and
     * matches by name alone, the dynamic case Unreal has no equivalent for.
     */
    static void defineScriptVariableOptions(IOptionDefinitionContext ctx, Supplier<String> scriptRef) {
        ctx.addOption(SCRIPT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable(
                        (value, type) -> IConfigurable.create(group -> group.addConfigurator(InspectorFields.assetRef(
                                "es.node.option.script",
                                ESAssetKinds.SCRIPT,
                                () -> value.getValue() instanceof String ref ? ref : "",
                                value::setValue))))
                .build();
        ctx.addOption(VARIABLE_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    List<String> names = new ArrayList<>();
                    for (ScriptAssets.Exposed variable : ScriptAssets.exposedVariables(scriptRef.get())) {
                        names.add(variable.name());
                    }
                    Supplier<String> current = () -> value.getValue() instanceof String s ? s : "";
                    if (names.isEmpty()) {
                        group.addConfigurator(
                                new StringConfigurator("es.node.option.variable", current, value::setValue, "", false));
                    } else {
                        group.addConfigurator(new SelectorConfigurator<>(
                                "es.node.option.variable",
                                current,
                                value::setValue,
                                "",
                                false,
                                names,
                                Function.identity()));
                    }
                }))
                .build();
    }

    /** The value pin's type: the named declaration's when the script asset can be read, else untyped. */
    static TypeHandle variablePinType(String scriptRef, String name) {
        TypeHandle declared = ScriptAssets.exposedType(scriptRef, name);
        return declared == null ? TypeHandles.UNKNOWN : declared;
    }

    /**
     * Reads an exposed variable of a script on the target object (unwired: this script's own) — the value its running
     * script sees, which is the instance's value when one was given and the declaration's default otherwise. Unreal's
     * {@code Get <Var>} on another actor's reference, the cast included: with a script asset chosen the value pin has
     * the variable's type and only a component running that script answers. {@code ok} is false, and {@code value}
     * null, when nothing on the target matches; a private variable is private.
     */
    @NodeAttribute(name = "es_get_script_variable", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetScriptVariable extends AnnotatedNode {

        /** What to ask: an object, or a component of one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineScriptVariableOptions(ctx, () -> optionValue(SCRIPT_OPTION, String.class, ""));
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(
                            "value",
                            variablePinType(
                                    optionValue(SCRIPT_OPTION, String.class, ""),
                                    optionValue(VARIABLE_OPTION, String.class, "")))
                    .withDisplayName(Component.translatable("kg.pin.value"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getOption(VARIABLE_OPTION, String.class, "");
            String scriptRef = ctx.getOption(SCRIPT_OPTION, String.class, "");
            ScriptComponent script = scriptExposing(
                    ScriptTargets.aimedAt(ctx, context, "Get Script Variable"), scriptRef, name, context);
            ctx.setOutput("value", script == null ? null : script.readVariable(name));
            ctx.setOutput("ok", script != null);
        }
    }

    /**
     * Writes an exposed variable of a script on the target object (unwired: this script's own) — Unreal's
     * {@code Set <Var>} on another actor's reference, the cast included (see {@link GetScriptVariable}). The running
     * script reads the new value on its next node; the write is for the game, not the asset — it is not saved with the
     * component the way a value typed into the Inspector is. An Object variable takes an object of the target's tree.
     * {@code ok} is false when nothing on the target matches.
     */
    @NodeAttribute(name = "es_set_script_variable", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetScriptVariable extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;
        /** What to ask: an object, or a component of one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineScriptVariableOptions(ctx, () -> optionValue(SCRIPT_OPTION, String.class, ""));
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            // no build(): an input builder is registered as it is made — KilaGraph's own Set Var and Print declare
            // theirs this way, and building it again leaves the node without it
            ctx.addInputPort(
                            "value",
                            variablePinType(
                                    optionValue(SCRIPT_OPTION, String.class, ""),
                                    optionValue(VARIABLE_OPTION, String.class, "")))
                    .withDisplayName(Component.translatable("kg.pin.value"));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getOption(VARIABLE_OPTION, String.class, "");
            String scriptRef = ctx.getOption(SCRIPT_OPTION, String.class, "");
            ScriptComponent script = scriptExposing(
                    ScriptTargets.aimedAt(ctx, context, "Set Script Variable"), scriptRef, name, context);
            boolean ok = script != null && script.writeVariable(name, ctx.getInputRaw("value"));
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /**
     * The script component the target names that exposes the variable and runs the chosen script when one is chosen —
     * the cast. Aimed straight at a script component, that one and no other; aimed at an object, its own components
     * first and then below it, with the running script's component ahead of both when the object is its owner, so a
     * script with a sibling script on the same object reads its own {@code speed} and not the sibling's. Null when none
     * matches.
     */
    @Nullable
    static ScriptComponent scriptExposing(
            @Nullable ESTarget aimed, String scriptRef, String name, @Nullable ScriptContext context) {
        if (aimed == null || name.isEmpty()) {
            return null;
        }
        if (aimed instanceof ScriptComponent one) {
            // naming one script means that script: a failed cast here is the author's mistake to see
            return matches(one, scriptRef, name) ? one : null;
        }
        ESObject object = aimed.targetObject();
        if (object == null) {
            return null;
        }
        if (context != null
                && context.component() instanceof ScriptComponent own
                && own.owner() == object
                && matches(own, scriptRef, name)) {
            return own;
        }
        List<ScriptComponent> scripts = object.getComponentsInChildren(ScriptComponent.class, new ArrayList<>());
        for (ScriptComponent script : scripts) {
            if (matches(script, scriptRef, name)) {
                return script;
            }
        }
        return null;
    }

    private static boolean matches(ScriptComponent script, String scriptRef, String name) {
        boolean casts = scriptRef.isEmpty() || scriptRef.equals(script.scriptRef());
        return casts && script.exposes(name);
    }

    // Is Server / Is Client / Is Dedicated Server / Is Locally Controlled / Get Net Role / Delta Seconds are the
    // run's own queries: ScriptContext's script functions (doc 47)

    /**
     * Unreal's {@code Switch Has Authority} macro: one wire in, and the run continues down {@code authority} on the
     * server and down {@code remote} on a client. The node an attack graph splits on, so that the same script decides
     * on the server and merely shows on a client.
     */
    @NodeAttribute(name = "es_switch_has_authority", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SwitchHasAuthority extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow authority;

        @ExecOutputPort
        public ExecutionFlow remote;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.flow(context == null || context.isServer() ? "authority" : "remote");
        }
    }

    // ---- notify entries: what an es:script / es:script_state notify enters from ----

    @Nullable
    private static NotifyContext notifyOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(NotifyContext.class);
    }

    /** The pins every notify entry publishes. Null is normal — see {@link AnimNotify}. */
    private static void publishNotify(
            ExecContext ctx, @Nullable ScriptContext context, @Nullable NotifyContext notify) {
        ctx.setOutput("name", notify == null ? "" : notify.name());
        Entity host = context == null ? null : context.hostEntity();
        ctx.setOutput("entity", host);
    }

    /**
     * Runs when an {@code es:script} notify whose script asset is this one fires — Unreal's
     * {@code UAnimNotify::Notify}, as the event node of a notify blueprint.
     *
     * <p>Unreal's notify blueprint is a shared {@code const} object with the mesh component as a parameter; ours is a
     * shared runner entered here, with the animated entity on the pin. So, as in Unreal, the graph has no memory per
     * entity: a node that keeps state across runs ({@code Interp To}, a counter in a variable) shares it between every
     * entity that plays the clip.
     *
     * <p>An empty {@code notify} matches every notify this script is attached to, which is what {@code name} is for; a
     * non-empty one is compared exactly. A script attached to one notify normally leaves it empty.
     */
    @NodeAttribute(name = "es_script_anim_notify", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AnimNotify extends AnnotatedNode implements EsEventNodes.NotifyEntry {

        /** Which notify name this reacts to; empty matches all of them. */
        @Option
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";
        /** The entity being animated, or null in a preview. */
        @OutputPort
        public Entity entity;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.POINT;
        }

        @Override
        public void execute(ExecContext ctx) {
            publishNotify(ctx, EsScriptEnv.contextOf(ctx), notifyOf(ctx));
            ctx.flow("next");
        }
    }

    /** Runs when the playhead enters a state notify's window — {@code UAnimNotifyState::NotifyBegin}. */
    @NodeAttribute(name = "es_script_anim_notify_state_begin", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AnimNotifyStateBegin extends AnnotatedNode implements EsEventNodes.NotifyEntry {

        @Option
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";

        @OutputPort
        public Entity entity;
        /** How long the window is, in seconds of clip time. */
        @OutputPort
        public float totalDuration;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.BEGIN;
        }

        @Override
        public void execute(ExecContext ctx) {
            NotifyContext notify = notifyOf(ctx);
            publishNotify(ctx, EsScriptEnv.contextOf(ctx), notify);
            ctx.setOutput("totalDuration", notify == null ? 0f : notify.totalDuration());
            ctx.flow("next");
        }
    }

    /** Runs every delivery the playhead is inside the window — {@code UAnimNotifyState::NotifyTick}. */
    @NodeAttribute(name = "es_script_anim_notify_state_tick", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AnimNotifyStateTick extends AnnotatedNode implements EsEventNodes.NotifyEntry {

        @Option
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";

        @OutputPort
        public Entity entity;
        /** How much source time this delivery covered. */
        @OutputPort
        public float frameDelta;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.TICK;
        }

        @Override
        public void execute(ExecContext ctx) {
            NotifyContext notify = notifyOf(ctx);
            publishNotify(ctx, EsScriptEnv.contextOf(ctx), notify);
            ctx.setOutput("frameDelta", notify == null ? 0f : notify.frameDelta());
            ctx.flow("next");
        }
    }

    /**
     * Runs when the window closes — {@code UAnimNotifyState::NotifyEnd}. {@code reachedEnd} is false when the window
     * was cut short: the animation stopped, blended out, or was reset.
     */
    @NodeAttribute(name = "es_script_anim_notify_state_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AnimNotifyStateEnd extends AnnotatedNode implements EsEventNodes.NotifyEntry {

        @Option
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";

        @OutputPort
        public Entity entity;

        @OutputPort
        public boolean reachedEnd;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.END;
        }

        @Override
        public void execute(ExecContext ctx) {
            NotifyContext notify = notifyOf(ctx);
            publishNotify(ctx, EsScriptEnv.contextOf(ctx), notify);
            ctx.setOutput("reachedEnd", notify != null && notify.reachedEnd());
            ctx.flow("next");
        }
    }

    // ---- remote calls: what a ScriptComponent's rpc table is made of (doc 24 §6.2) ----

    /** What the three rpc entries have in common, for {@link ScriptComponent} to index them by. */
    public interface RpcEntry extends ScriptHostedEntry {
        String rpcName();

        RpcKind rpcKind();

        /**
         * The parameters this entry declares, by name and type — what its output pins are, what the caller's input
         * pins mirror, and what the wire's {@code RpcArgs} is built from. Empty for an entry that declares none, which
         * carries nothing.
         */
        List<EventParams.Param> rpcParams();
    }

    /**
     * What the three call nodes have in common: which entry they name. A caller has to be findable from the entry, not
     * only the other way round — when the declaration changes, every node drawing pins that mirror it has to be
     * re-defined, or it goes on drawing the old ones.
     */
    public interface RpcCaller {
        String rpcName();

        RpcKind rpcKind();

        /** The declaration this caller last wrote down. See {@link #MIRROR_OPTION}. */
        String rpcMirror();
    }

    /**
     * Storage only, never shown: the declaration a call node's pins mirror, written before the save.
     *
     * <p>Without it the pins depend on load order. A load builds one node at a time and each defines itself as it
     * arrives, so a call node saved before its entry reads a declaration that is not there yet, comes back with no
     * argument pins, and the wires and embedded constants on them are dropped — silently, every load. Which node is
     * first is the order the author made them in, and dropping the Call and then writing the entry is the order that
     * follows the execution flow. Custom events answer this the same way ({@code EventParams.mirrorCallers}).
     */
    public static final String MIRROR_OPTION = "mirror";

    /** The mirror option every call node carries. */
    private static void defineRpcMirror(IOptionDefinitionContext ctx) {
        ctx.addOption(MIRROR_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
    }

    /**
     * Writes onto every call node in {@code model} the declaration it mirrors, before the graph is written out. A
     * caller whose entry cannot be found keeps what it last wrote.
     */
    public static void mirrorRpcCallers(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (!(node instanceof NodeModel nodeModel)
                    || !(node instanceof ICustomNodeModel custom)
                    || !(custom.getNode() instanceof RpcCaller caller)) {
                continue;
            }
            List<EventParams.Param> declared = declaredRpc(model, caller.rpcKind(), caller.rpcName());
            if (declared == null) {
                continue;
            }
            String packed = EventParams.write(declared);
            if (!packed.equals(caller.rpcMirror())) {
                GraphAuthoring.setOption(nodeModel, MIRROR_OPTION, packed);
            }
        }
    }

    /** The declaration of the entry {@code kind}/{@code name} in {@code model}, or null when there is none. */
    @Nullable
    private static List<EventParams.Param> declaredRpc(@Nullable GraphModel model, RpcKind kind, String name) {
        if (model == null || name.isEmpty()) {
            return null;
        }
        for (var candidate : model.getNodeModels()) {
            if (candidate instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RpcEntry entry
                    && entry.rpcKind() == kind
                    && name.equals(entry.rpcName())) {
                return entry.rpcParams();
            }
        }
        return null;
    }

    /** Every node in {@code model} that calls the entry {@code kind}/{@code name}. */
    static List<NodeModel> rpcCallersOf(@Nullable GraphModel model, RpcKind kind, String name) {
        List<NodeModel> callers = new ArrayList<>();
        if (model == null || name.isEmpty()) {
            return callers;
        }
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RpcCaller caller
                    && caller.rpcKind() == kind
                    && name.equals(caller.rpcName())) {
                callers.add(nodeModel);
            }
        }
        return callers;
    }

    @Nullable
    private static RpcContext rpcOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(RpcContext.class);
    }

    /**
     * The parameters an rpc entry declares, in the same rows and the same packed option a custom event's use
     * ({@link EventParams}) — one mechanism for "this entry takes these, by name and type", not two.
     *
     * <p>The types on offer are narrower: a custom event's call is a method call in this process and may pass
     * anything, an rpc's arguments are bytes. {@link RpcArgHandles#pickable()} is that subset, derived from the
     * registry rather than listed a second time.
     */
    static void defineRpcParams(IOptionDefinitionContext ctx, AnnotatedNode node) {
        ctx.addOption(EventParams.OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(EventParams.rows(
                        () -> node instanceof RpcEntry entry ? entry.rpcParams() : List.of(),
                        after -> commitRpcParams(node, after),
                        RpcArgHandles::pickable))))
                .build();
    }

    /**
     * An edit to an rpc entry's parameter list, through the same path a custom event's takes.
     *
     * <p>{@link EventParams#redeclare}, never {@code setOption} on its own: writing the option re-defines the entry and
     * nothing else, so its own pins would follow while every {@code Call} node naming it went on drawing the pins of
     * the old declaration. No test that builds a graph and loads it can see that, because a load defines both ends
     * from the same declaration.
     */
    private static void commitRpcParams(AnnotatedNode node, List<EventParams.Param> after) {
        if (!(node.getNodeModel() instanceof NodeModel model) || !(node instanceof RpcEntry entry)) {
            return;
        }
        EventParams.redeclare(
                model.getGraphModel(),
                model,
                rpcCallersOf(model.getGraphModel(), entry.rpcKind(), entry.rpcName()),
                entry.rpcParams(),
                after);
    }

    /** What an entry declares; empty for one that never has. */
    static List<EventParams.Param> rpcParamsOf(@Nullable NodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof RpcEntry entry
                ? entry.rpcParams()
                : List.of();
    }

    /**
     * The wire types an rpc entry's declaration comes to. An entry that declares nothing carries nothing —
     * {@link RpcArgs#NONE} — exactly as an Unreal event with no inputs does.
     *
     * <p>Deliberately no untyped fallback. Every rpc used to carry one {@code CompoundTag} the caller built and the
     * receiver took apart, whose keys agreed only because one author typed both. Keeping that as the shape of an
     * undeclared entry would have left it as the default an author meets first, so a compound is now something you
     * declare ({@code nbt} is a registered argument type like any other) rather than something you get for not
     * declaring.
     */
    public static RpcArgs rpcArgsOf(NodeModel node) {
        List<EventParams.Param> params = rpcParamsOf(node);
        if (params.isEmpty()) {
            return RpcArgs.NONE;
        }
        RpcArgType[] types = new RpcArgType[params.size()];
        for (int i = 0; i < types.length; i++) {
            RpcArgType type = RpcArgHandles.typeOf(params.get(i).type());
            if (type == null) {
                // a declaration naming a type this side does not have: the whole schema would disagree with the
                // other end, so say so rather than guessing a width
                ESRpc.warnOnce(
                        "rpc-arg-type:" + params.get(i).type(),
                        "an rpc parameter is declared as '{}', which no registered argument type "
                                + "carries — it is sent as an empty compound",
                        params.get(i).type());
                type = RpcArgTypes.NBT;
            }
            types[i] = type;
        }
        return RpcArgs.of(types);
    }

    /** An entry's outputs: one per declared parameter, and none at all for an entry that declares none. */
    private static void defineRpcOutputs(IPortDefinitionContext ctx, List<EventParams.Param> params) {
        for (int i = 0; i < params.size(); i++) {
            ctx.addOutputPort(EventParams.portId(i), params.get(i).type())
                    .withDisplayName(Component.literal(params.get(i).name()))
                    .build();
        }
    }

    private static void publishRpc(ExecContext ctx, @Nullable RpcContext call, List<EventParams.Param> params) {
        for (int i = 0; i < params.size(); i++) {
            ctx.setOutput(EventParams.portId(i), call == null ? null : arrived(ctx, call.value(i)));
        }
        ctx.setOutput("local", call != null && call.local());
    }

    /**
     * An address that crossed the wire becomes the thing it names, here — the counterpart of the conversion
     * {@code EsRpcArgTypes} does on the way out: the pin is an {@code Entity}, an {@code ESObject} or an
     * {@code ESComponent}, so that is what the entry hands the graph.
     *
     * <p>Resolved against the receiver's own tree: every copy of a prefab shares ids, so the id names "the hand" and
     * the receiver's tree decides whose.
     *
     * <p>Null is a legitimate answer: the entity may have died or never have been sent to this client, and a reference
     * may name a part of the tree this copy does not have. A handler reads an unwired-looking pin, as every other
     * reference in this codebase does on the same question.
     *
     * <p>Which types those are is the types' own to say — {@link RpcArgPins}, declared beside the registration that
     * says how they go the other way. A chain of {@code instanceof} here would be a third place that has to agree
     * about one pair, and the one whose omission is silent: the handler is handed the address and does nothing with
     * it.
     */
    @Nullable
    private static Object arrived(ExecContext ctx, @Nullable Object value) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESObject owner = context == null ? null : context.owner();
        return RpcArgPins.arrive(
                value,
                new RpcArgPins.Side(context == null ? null : context.level(), owner == null ? null : owner.root()));
    }

    /**
     * Runs on the server when a client that owns this entity called it — Unreal's {@code Server} RPC as an event node.
     * A call from a copy that does not own the entity never arrives: it is absorbed on the caller's side, and the
     * server drops anything else.
     *
     * <p>Its outputs are the parameters it declares; {@code sender} is the player who called, or null when the server
     * called it on itself. No validate entry, as Unreal's Blueprint events have none (doc 24 §6.2): check the arguments in
     * the graph and do nothing when they are wrong.
     */
    @NodeAttribute(name = "es_server_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ServerRpc extends AnnotatedNode implements RpcEntry {

        /** The call's name — what a Call Server RPC node names. */
        @Option
        public String name = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** The player who called, or null when the server called it on itself. */
        @OutputPort
        public Entity sender;
        /** True when the call never left this machine. */
        @OutputPort
        public boolean local;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public List<EventParams.Param> rpcParams() {
            return EventParams.parse(optionValue(EventParams.OPTION, String.class, ""));
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcParams(ctx, this);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcOutputs(ctx, rpcParams());
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.SERVER;
        }

        @Override
        public void execute(ExecContext ctx) {
            RpcContext call = rpcOf(ctx);
            publishRpc(ctx, call, rpcParams());
            ctx.setOutput("sender", call == null ? null : call.sender());
            ctx.flow("next");
        }
    }

    /** Runs on the client that owns this entity when the server called it — Unreal's {@code Client} RPC. */
    @NodeAttribute(name = "es_client_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClientRpc extends AnnotatedNode implements RpcEntry {

        @Option
        public String name = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public boolean local;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public List<EventParams.Param> rpcParams() {
            return EventParams.parse(optionValue(EventParams.OPTION, String.class, ""));
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcParams(ctx, this);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcOutputs(ctx, rpcParams());
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.CLIENT;
        }

        @Override
        public void execute(ExecContext ctx) {
            publishRpc(ctx, rpcOf(ctx), rpcParams());
            ctx.flow("next");
        }
    }

    /**
     * Runs on the server and on every client told about this entity when the server called it — Unreal's
     * {@code NetMulticast} RPC. The node an attack's effects hang off: the server decides, everybody sees.
     */
    @NodeAttribute(name = "es_multicast_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MulticastRpc extends AnnotatedNode implements RpcEntry {

        @Option
        public String name = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public boolean local;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public List<EventParams.Param> rpcParams() {
            return EventParams.parse(optionValue(EventParams.OPTION, String.class, ""));
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcParams(ctx, this);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcOutputs(ctx, rpcParams());
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.MULTICAST;
        }

        @Override
        public void execute(ExecContext ctx) {
            publishRpc(ctx, rpcOf(ctx), rpcParams());
            ctx.flow("next");
        }
    }

    /**
     * A call node's inputs: the entry's parameters when it declares any, mirrored the way a custom event's caller
     * mirrors its event's — the entry is in this same graph, so the declaration is read from it rather than kept in
     * two places.
     */
    private static void defineRpcInputs(IPortDefinitionContext ctx, AnnotatedNode node, RpcKind kind, String name) {
        List<EventParams.Param> params = rpcEntryParams(node, kind, name);
        for (int i = 0; i < params.size(); i++) {
            ctx.addInputPort(EventParams.portId(i), params.get(i).type())
                    .withDisplayName(Component.literal(params.get(i).name()))
                    .build();
        }
    }

    /**
     * The declaration a call node's pins mirror: the entry's where it can be found in this graph, and otherwise what
     * the caller last wrote down ({@link #MIRROR_OPTION}) — so a load that builds the caller before its entry costs no
     * pins and nothing wired to them.
     */
    private static List<EventParams.Param> rpcEntryParams(AnnotatedNode node, RpcKind kind, String name) {
        var model = node.getNodeModel();
        var graph = model == null ? null : model.getGraphModel();
        List<EventParams.Param> declared = declaredRpc(graph, kind, name == null ? "" : name);
        if (declared != null) {
            return declared;
        }
        return node instanceof RpcCaller caller ? EventParams.parse(caller.rpcMirror()) : List.of();
    }

    /** The one body of the three call nodes: hand the arguments to the component's call of that kind. */
    private static void call(ExecContext ctx, RpcKind kind, AnnotatedNode node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        String name = ctx.getOption("name", String.class, "");
        boolean sent = false;
        if (context != null && context.component() instanceof ScriptComponent script && !name.isEmpty()) {
            List<EventParams.Param> params = rpcEntryParams(node, kind, name);
            Object[] args = new Object[params.size()];
            for (int i = 0; i < args.length; i++) {
                args[i] = ctx.getInputRaw(EventParams.portId(i));
            }
            sent = script.callRpc(name, kind, args);
        } else if (context != null && !name.isEmpty()) {
            // a notify script, most likely: it is entered for an animated object, not for a component, and a call
            // has nothing to be addressed to. Said once, like every other misuse in this layer, rather than a pin
            // that silently reads false
            ESRpc.warnOnce(
                    "rpc-call-no-component:" + name,
                    "Call RPC '{}' ran in a script no component owns (a notify script?); there is "
                            + "nothing to call it on",
                    name);
        }
        ctx.setOutput("sent", sent);
        ctx.flow("next");
    }

    /**
     * Calls this script's {@code Server RPC} of that name — sent to the server from the client that owns the entity,
     * run at once on the server, absorbed on any other copy. {@code sent} says which of the three happened.
     */
    @NodeAttribute(name = "es_call_server_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallServerRpc extends AnnotatedNode implements RpcCaller {

        @Option
        public String name = "";

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public boolean sent;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.SERVER;
        }

        @Override
        public String rpcMirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcMirror(ctx);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcInputs(ctx, this, RpcKind.SERVER, rpcName());
        }

        @Override
        public void execute(ExecContext ctx) {
            call(ctx, RpcKind.SERVER, this);
        }
    }

    /** Calls this script's {@code Client RPC} of that name — from the server, to the entity's own player. */
    @NodeAttribute(name = "es_call_client_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallClientRpc extends AnnotatedNode implements RpcCaller {

        @Option
        public String name = "";

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public boolean sent;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.CLIENT;
        }

        @Override
        public String rpcMirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcMirror(ctx);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcInputs(ctx, this, RpcKind.CLIENT, rpcName());
        }

        @Override
        public void execute(ExecContext ctx) {
            call(ctx, RpcKind.CLIENT, this);
        }
    }

    /** Calls this script's {@code Multicast RPC} of that name — from the server, to itself and everyone watching. */
    @NodeAttribute(name = "es_call_multicast_rpc", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallMulticastRpc extends AnnotatedNode implements RpcCaller {

        @Option
        public String name = "";

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public boolean sent;

        @Override
        public String rpcName() {
            return optionValue("name", String.class, "");
        }

        @Override
        public RpcKind rpcKind() {
            return RpcKind.MULTICAST;
        }

        @Override
        public String rpcMirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineRpcMirror(ctx);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineRpcInputs(ctx, this, RpcKind.MULTICAST, rpcName());
        }

        @Override
        public void execute(ExecContext ctx) {
            call(ctx, RpcKind.MULTICAST, this);
        }
    }
}
