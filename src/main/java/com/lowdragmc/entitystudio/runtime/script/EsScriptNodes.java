package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The nodes every script gets, whoever hosts it</b>: where it is running (doc 24 §5.2), the
 * entries a {@link ScriptComponent} fires (§5.3), and the entries a notify script is entered from
 * (§3.2, {@code es:script}).
 *
 * <p>Everything here reads the run's {@link ScriptContext} and nothing else. The input nodes in
 * {@code EsInputNodes} read the context's extra as a {@code ScriptInputHost}; these read the parts
 * every run has. A node asked outside a run — the editor drawing a pin — answers its declared
 * default rather than throwing, the same tolerance every node in this project extends.
 *
 * <h2>Two kinds of reference pin</h2>
 *
 * <p>{@code Get Host Entity} publishes a KilaGraph {@link Entity}, which is the type its whole
 * {@code mc/entity}, {@code mc/action} and {@code mc/world} libraries take: position, health,
 * damage, effects, sounds, particles, commands. The prefab side has its own pair (doc 24 §12.3):
 * an {@code ESObject} of the tree — what every {@code target} pin takes, published by
 * {@code Get Owner} / {@code Get ESObject} and by an exposed ESObject variable — and an
 * {@code ESComponent} of one, published by {@code Get ESComponent} and consumed by
 * {@code Set ESComponent Enabled}. A pin nothing can be wired to is a dead pin (doc 24 §9), which
 * is why each type arrived together with its first consumer.
 */
public final class EsScriptNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_script";

    private EsScriptNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    // ---- lifecycle entries: what a ScriptComponent fires ----

    /**
     * Runs once when the component starts running — Unreal's {@code BeginPlay}, on the actor
     * blueprint. On both sides: a server copy and every client copy each get one.
     *
     * <p>Fires on every activation, not only the first, because that is what {@code onEnable}
     * means here: a component switched off and on again has begun play again.
     */
    @NodeAttribute(name = "es_begin_play", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BeginPlay extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /** Runs once when the component stops running — Unreal's {@code EndPlay}. Pairs with {@link BeginPlay}. */
    @NodeAttribute(name = "es_end_play", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class EndPlay extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * Runs every simulation tick, on both sides — Unreal's {@code Event Tick}, on the 20 Hz clock
     * rather than the frame. A graph with none of these costs its component nothing per tick.
     */
    @NodeAttribute(name = "es_tick", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Tick extends AnnotatedNode {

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

    /**
     * The entity this script's prefab is on — Unreal's {@code GetOwner}, typed for KilaGraph's
     * entity library. {@code ok} is false, and {@code entity} null, for a run with no entity behind
     * it: a document in the editor, or a preview.
     */
    @NodeAttribute(name = "es_get_host_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetHostEntity extends AnnotatedNode {

        @OutputPort
        public Entity entity;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Entity host = context == null ? null : context.hostEntity();
            ctx.setOutput("entity", host);
            ctx.setOutput("ok", host != null);
        }
    }

    /**
     * Unreal's {@code Self}: the object the script component sits on. What every {@code target}
     * pin means when left unwired; wire this when the same object is wanted explicitly.
     */
    @NodeAttribute(name = "es_get_owner", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetOwner extends AnnotatedNode {

        @OutputPort
        public ESObject object;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("object", context == null ? null : context.owner());
        }
    }

    /**
     * An object of the tree by <b>path</b>, from {@code from} down (unwired: from the owner).
     *
     * <p>Unity's {@code transform.Find}: {@code "arm/hand/sword"} walks the children by name, one
     * segment per level. A single name searches the whole subtree, depth first, and takes the first
     * match — the convenience for a tree whose names are unique, and what a grandchild is reached by
     * without spelling the path. {@code ok} is false and {@code object} null when nothing matches;
     * feed that into a target pin and the node it reaches does nothing, by design. Several matches
     * are {@code Get ESObjects}' business.
     */
    @NodeAttribute(name = "es_get_object", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetObject extends AnnotatedNode {

        /** Where to search from: an object, or one whose component arrived. Unwired, the owner. */
        @InputPort
        public ESTarget from;
        @InputPort
        public String path = "";
        @OutputPort
        public ESObject object;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject root = fromOf(ctx);
            String path = ctx.getInput("path", String.class, "");
            ESObject found = findByPath(root, path);
            ctx.setOutput("object", found);
            ctx.setOutput("ok", found != null);
        }
    }

    /**
     * Every object of the subtree with that name, in hierarchy order — for the case a name is
     * shared on purpose (every {@code socket}, every {@code hitbox}). Empty name: every object
     * below {@code from}. Feed it to the list nodes, or to {@code For Each}.
     */
    @NodeAttribute(name = "es_get_objects", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetObjects extends AnnotatedNode {

        /** Where to search from: an object, or one whose component arrived. Unwired, the owner. */
        @InputPort
        public ESTarget from;
        @InputPort
        public String name = "";
        @OutputPort
        public List<ESObject> objects;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject root = fromOf(ctx);
            String name = ctx.getInput("name", String.class, "");
            List<ESObject> found = new ArrayList<>();
            if (root != null) {
                String wanted = name == null ? "" : name;
                // From itself counts when it has the name — the same rule as Get ESObject, whose
                // findByName answers the root first; an empty name lists what is below it
                if (!wanted.isEmpty() && wanted.equals(root.name())) {
                    found.add(root);
                }
                collectObjects(root, wanted, found);
            }
            ctx.setOutput("objects", found);
            ctx.setOutput("count", found.size());
        }
    }

    /**
     * The {@code from} pin: wired, where what arrived is — an object, or the object a component sits
     * on (null included); unwired, the owner.
     */
    @Nullable
    private static ESObject fromOf(EvalContext ctx) {
        if (ScriptTargets.wired(ctx.getNode(), "from")) {
            ESTarget arrived = ctx.getInput("from", ESTarget.class, null);
            return arrived == null ? null : arrived.targetObject();
        }
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.owner();
    }

    /** {@code a/b/c} walks children by name from {@code root}; a bare name searches the subtree. */
    @Nullable
    static ESObject findByPath(@Nullable ESObject root, @Nullable String path) {
        if (root == null || path == null || path.isEmpty()) {
            return null;
        }
        if (path.indexOf('/') < 0) {
            return root.findByName(path);
        }
        ESObject at = root;
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            ESObject next = null;
            for (ESObject child : at.childObjects()) {
                if (segment.equals(child.name())) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            at = next;
        }
        return at == root ? null : at;
    }

    /** Every object strictly below {@code root} named {@code name} (or all of them, for an empty name), depth first. */
    private static void collectObjects(ESObject root, String name, List<ESObject> out) {
        for (ESObject child : root.childObjects()) {
            if (name.isEmpty() || name.equals(child.name())) {
                out.add(child);
            }
            collectObjects(child, name, out);
        }
    }

    /** The component-type option the component nodes share: a list of the ids the Add Component menu offers. */
    static void defineComponentTypeOption(IOptionDefinitionContext ctx) {
        ctx.addOption(TYPE_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    List<String> ids = new ArrayList<>();
                    for (ESComponentType candidate : ESComponents.all()) {
                        ids.add(candidate.id());
                    }
                    Collections.sort(ids);
                    group.addConfigurator(new SelectorConfigurator<>("es.node.option.component_type",
                            () -> value.getValue() instanceof String id ? id : "",
                            value::setValue, "", false, ids, Function.identity()));
                }))
                .build();
    }

    public static final String TYPE_OPTION = "type";

    /** The object's own components of that type, in the order they sit on it — empty type: all of them. */
    /**
     * Whether a component is of the chosen kind — <b>the</b> definition of the type option's empty
     * value meaning "any", which four nodes ask and none of them should spell out again.
     */
    static boolean matchesType(@Nullable ESComponent candidate, @Nullable String type) {
        return candidate != null && (type == null || type.isEmpty() || type.equals(candidate.type()));
    }

    static List<ESComponent> componentsOf(@Nullable ESObject object, @Nullable String type) {
        List<ESComponent> found = new ArrayList<>();
        if (object == null) {
            return found;
        }
        for (ESComponent candidate : object.components()) {
            if (matchesType(candidate, type)) {
                found.add(candidate);
            }
        }
        return found;
    }

    /**
     * Unreal's {@code Get Component By Class}: the component of the chosen type on an object
     * (unwired: the owner). The object's own only — a component on a child is another object's.
     * {@code index} picks among several of the type (a second script component), from 0;
     * {@code Get ESComponents} lists them all.
     */
    @NodeAttribute(name = "es_get_component", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetComponent extends AnnotatedNode {

        /** Kept for the graphs and tests that name it here. */
        public static final String TYPE_OPTION = EsScriptNodes.TYPE_OPTION;

        /** What to ask: an object, or a component of one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        /** Which one, when the object has several of the type — 0 is the first. */
        @InputPort
        public int index = 0;
        @OutputPort
        public ESComponent component;
        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineComponentTypeOption(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ESObject object = ScriptTargets.of(ctx, context, "Get ESComponent");
            String id = ctx.getOption(TYPE_OPTION, String.class, "");
            Integer index = ctx.getInput("index", Integer.class, 0);
            int at = index == null ? 0 : index;
            // an empty type means any kind, as it does on Get ESComponents: the object's Nth component
            List<ESComponent> candidates = componentsOf(object, id);
            ESComponent found = at >= 0 && at < candidates.size() ? candidates.get(at) : null;
            ctx.setOutput("component", found);
            ctx.setOutput("ok", found != null);
        }
    }

    /**
     * Unreal's {@code Get Components By Class}: every component of the chosen type on the object
     * (unwired: the owner), in the order they sit on it. Empty type: all of the object's components.
     */
    @NodeAttribute(name = "es_get_components", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetComponents extends AnnotatedNode {

        /** What to ask: an object, or a component of one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<ESComponent> components;
        @OutputPort
        public int count;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineComponentTypeOption(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ESObject object = ScriptTargets.of(ctx, context, "Get ESComponents");
            List<ESComponent> found = componentsOf(object, ctx.getOption(TYPE_OPTION, String.class, ""));
            ctx.setOutput("components", found);
            ctx.setOutput("count", found.size());
        }
    }

    /** Whether a component is switched on — the reading half of {@code Set ESComponent Enabled}. */
    @NodeAttribute(name = "es_is_component_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsComponentEnabled extends AnnotatedNode {

        @InputPort
        public ESComponent component;
        @OutputPort
        public boolean enabled;

        @Override
        public void evaluate(EvalContext ctx) {
            ESComponent component = ctx.getInput("component", ESComponent.class, null);
            ctx.setOutput("enabled", component != null && component.isEnabled());
        }
    }

    /** The object a component sits on — back from a component to an {@code ESObject} pin. */
    @NodeAttribute(name = "es_get_component_owner", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetComponentOwner extends AnnotatedNode {

        @InputPort
        public ESComponent component;
        @OutputPort
        public ESObject object;

        @Override
        public void evaluate(EvalContext ctx) {
            ESComponent component = ctx.getInput("component", ESComponent.class, null);
            ctx.setOutput("object", component == null ? null : component.owner());
        }
    }

    /**
     * Unity's {@code Behaviour.enabled} from a graph: switches a component on or off — the same
     * switch as the one on its bar in the Inspector. Off, a component stops ticking, a script stops
     * hearing input, rpc and montage events, a renderer stops drawing. The first consumer of an
     * {@code ESComponent} pin, which is what {@code Get ESComponent} is for.
     */
    @NodeAttribute(name = "es_set_component_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetComponentEnabled extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESComponent component;
        @InputPort
        public boolean enabled = true;
        /** False when no component arrived. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESComponent component = ctx.getInput("component", ESComponent.class, null);
            if (component != null) {
                component.setEnabled(ctx.getInput("enabled", Boolean.class, true));
            }
            ctx.setOutput("ok", component != null);
            ctx.flow("next");
        }
    }

    // ---- another script's exposed variables (doc 24 §12.3): Unreal's Target.Var ----

    /** The two options the script variable nodes share: which script asset, and which of its exposed variables. */
    public static final String SCRIPT_OPTION = "script";
    public static final String VARIABLE_OPTION = "name";

    /**
     * Unreal's {@code Cast To BP_X} folded into the node: the {@code script} option names the
     * asset, the {@code name} option is then a list of that script's exposed variables (a free
     * text field while the asset cannot be read), and the value pin takes the declaration's type
     * — see {@link #variablePinType}. Left empty, the node stays untyped and matches by name
     * alone, which is the dynamic case Unreal has no equivalent for.
     */
    static void defineScriptVariableOptions(IOptionDefinitionContext ctx, Supplier<String> scriptRef) {
        ctx.addOption(SCRIPT_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(InspectorFields.assetRef("es.node.option.script",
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
                        group.addConfigurator(new StringConfigurator("es.node.option.variable", current, value::setValue, "", false));
                    } else {
                        group.addConfigurator(new SelectorConfigurator<>("es.node.option.variable", current, value::setValue,
                                "", false, names, Function.identity()));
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
     * Reads an <b>exposed</b> variable of a script on the target object (unwired: this script's
     * own) — the value its running script sees, which is the instance's value when one was given
     * and the declaration's default otherwise. Unreal's {@code Get <Var>} on another actor's
     * reference, the cast included: with a script asset chosen the value pin has the variable's
     * type and only a component running that script answers. {@code ok} is false, and
     * {@code value} null, when nothing on the target matches; a private variable is private.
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
            ctx.addOutputPort("value", variablePinType(optionValue(SCRIPT_OPTION, String.class, ""),
                    optionValue(VARIABLE_OPTION, String.class, ""))).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getOption(VARIABLE_OPTION, String.class, "");
            String scriptRef = ctx.getOption(SCRIPT_OPTION, String.class, "");
            ScriptComponent script = scriptExposing(ScriptTargets.aimedAt(ctx, context, "Get Script Variable"),
                    scriptRef, name, context);
            ctx.setOutput("value", script == null ? null : script.readVariable(name));
            ctx.setOutput("ok", script != null);
        }
    }

    /**
     * Writes an <b>exposed</b> variable of a script on the target object (unwired: this script's
     * own) — Unreal's {@code Set <Var>} on another actor's reference, the cast included (see
     * {@link GetScriptVariable}). The running script reads the new value on its next node; the
     * write is for the game, not the asset — it is not saved with the component the way a value
     * typed into the Inspector is. An Object variable takes an object of the target's tree.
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
            // no build(): an input builder is registered as it is made — KilaGraph's own Set Var
            // and Print declare theirs this way, and building it again leaves the node without it
            ctx.addInputPort("value", variablePinType(optionValue(SCRIPT_OPTION, String.class, ""),
                    optionValue(VARIABLE_OPTION, String.class, "")));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getOption(VARIABLE_OPTION, String.class, "");
            String scriptRef = ctx.getOption(SCRIPT_OPTION, String.class, "");
            ScriptComponent script = scriptExposing(ScriptTargets.aimedAt(ctx, context, "Set Script Variable"),
                    scriptRef, name, context);
            boolean ok = script != null && script.writeVariable(name, ctx.getInputRaw("value"));
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /**
     * The script component the target names that exposes the variable <b>and runs the chosen
     * script</b> when one is chosen — the cast. Aimed straight at a script component, that one and no
     * other; aimed at an object, its own components first and then below it, with the <i>running</i>
     * script's component ahead of both when the object is its owner, so a script with a sibling
     * script on the same object reads its own {@code speed} and not the sibling's. Null when none
     * matches.
     */
    @Nullable
    static ScriptComponent scriptExposing(@Nullable ESTarget aimed, String scriptRef, String name,
                                          @Nullable ScriptContext context) {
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
        if (context != null && context.component() instanceof ScriptComponent own
                && own.owner() == object && matches(own, scriptRef, name)) {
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

    /** Unreal's {@code HasAuthority}: the server, or a world with no server to defer to. */
    @NodeAttribute(name = "es_is_server", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsServer extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("out", context == null || context.isServer());
        }
    }

    /** The opposite of {@link IsServer}: a copy that is told what happened. */
    @NodeAttribute(name = "es_is_client", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsClient extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("out", context != null && context.isClient());
        }
    }

    /** A dedicated server — no player is looking at this process, so skip sounds and particles. */
    @NodeAttribute(name = "es_is_dedicated_server", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsDedicatedServer extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("out", context != null && context.isDedicatedServer());
        }
    }

    /** Unreal's {@code IsLocallyControlled}: the thing steering this entity is on this machine. */
    @NodeAttribute(name = "es_is_locally_controlled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsLocallyControlled extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("out", context != null && context.isLocallyControlled());
        }
    }

    /** Which copy this is, by name: {@code AUTHORITY}, {@code AUTONOMOUS} or {@code SIMULATED}. */
    @NodeAttribute(name = "es_get_net_role", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetNetRole extends AnnotatedNode {

        @OutputPort
        public String role = "";

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("role", (context == null ? NetRole.AUTHORITY : context.role()).name());
        }
    }

    /**
     * Unreal's {@code Switch Has Authority} macro: one wire in, and the run continues down
     * {@code authority} on the server and down {@code remote} on a client. The node an attack graph
     * splits on, so that the same script decides on the server and merely shows on a client.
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

    /** Seconds owed to the current run: a tick's, a frame's, a notify state's step. */
    @NodeAttribute(name = "es_delta_seconds", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class DeltaSeconds extends AnnotatedNode {

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput("out", context == null ? 0f : context.deltaSeconds());
        }
    }

    // ---- notify entries: what an es:script / es:script_state notify enters from ----

    @Nullable
    private static NotifyContext notifyOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(NotifyContext.class);
    }

    /** The pins every notify entry publishes. Null is normal — see {@link AnimNotify}. */
    private static void publishNotify(ExecContext ctx, @Nullable ScriptContext context,
                                      @Nullable NotifyContext notify) {
        ctx.setOutput("name", notify == null ? "" : notify.name());
        Entity host = context == null ? null : context.hostEntity();
        ctx.setOutput("entity", host);
    }

    /**
     * Runs when an {@code es:script} notify whose script asset is this one fires — Unreal's
     * {@code UAnimNotify::Notify}, as the event node of a notify blueprint.
     *
     * <p>Unreal's notify blueprint is a shared {@code const} object with the mesh component as a
     * parameter; ours is a shared runner entered here, with the animated entity on the pin. ⚠️ The
     * consequence is the same as Unreal's: <b>the graph has no memory per entity</b>. A node that
     * keeps state across runs ({@code Interp To}, a counter in a variable) shares it between every
     * entity that plays the clip.
     *
     * <p>An empty {@code notify} matches every notify this script is attached to, which is what
     * {@code name} is for; a non-empty one is compared exactly. A script attached to one notify
     * normally leaves it empty.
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
     * Runs when the window closes — {@code UAnimNotifyState::NotifyEnd}. {@code reachedEnd} is
     * false when the window was cut short: the animation stopped, blended out, or was reset.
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
    public interface RpcEntry {
        String rpcName();

        RpcKind rpcKind();

        /**
         * The parameters this entry declares, by name and type — what its output pins are, what the
         * caller's input pins mirror, and what the wire's {@code RpcArgs} is built from. Empty for
         * an entry that declares none, which carries the one compound rpcs always did.
         */
        List<EventParams.Param> rpcParams();
    }

    /**
     * What the three call nodes have in common: which entry they name. A caller has to be findable
     * from the entry, not only the other way round — when the declaration changes, every node
     * drawing pins that mirror it has to be re-defined, or it goes on drawing the old ones.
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
     * <p>⚠️ Without it the pins depend on <b>load order</b>. A load builds one node at a time and
     * each defines itself as it arrives, so a call node saved before its entry reads a declaration
     * that is not there yet, comes back with no argument pins, and the wires and embedded constants
     * on them are dropped — silently, every load. Which node is first is the order the author made
     * them in, and dropping the Call and then writing the entry is the order that follows the
     * execution flow. Custom events answered this the same way ({@code EventParams.mirrorCallers});
     * rpc inherited the parameter list from them but not the mirror, and three built-in blueprints
     * had a "declare the entry first" comment standing in for it.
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
     * Writes onto every call node in {@code model} the declaration it mirrors, before the graph is
     * written out. A caller whose entry cannot be found keeps what it last wrote.
     */
    public static void mirrorRpcCallers(@Nullable com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model) {
        if (model == null) {
            return;
        }
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (!(node instanceof NodeModel nodeModel) || !(node instanceof ICustomNodeModel custom)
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
    private static List<EventParams.Param> declaredRpc(
            @Nullable com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            RpcKind kind, String name) {
        if (model == null || name.isEmpty()) {
            return null;
        }
        for (var candidate : model.getNodeModels()) {
            if (candidate instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RpcEntry entry
                    && entry.rpcKind() == kind && name.equals(entry.rpcName())) {
                return entry.rpcParams();
            }
        }
        return null;
    }

    /** Every node in {@code model} that calls the entry {@code kind}/{@code name}. */
    static List<NodeModel> rpcCallersOf(
            @Nullable com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            RpcKind kind, String name) {
        List<NodeModel> callers = new ArrayList<>();
        if (model == null || name.isEmpty()) {
            return callers;
        }
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RpcCaller caller
                    && caller.rpcKind() == kind && name.equals(caller.rpcName())) {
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
     * The parameters an rpc entry declares, in the same rows and the same packed option a custom
     * event's use ({@link EventParams}) — one mechanism for "this entry takes these, by name and
     * type", not two.
     *
     * <p>⚠️ The types on offer are narrower: a custom event's call is a method call in this process
     * and may pass anything, an rpc's arguments are bytes. {@link RpcArgHandles#pickable()} is that
     * subset, derived from the registry rather than listed a second time.
     */
    static void defineRpcParams(IOptionDefinitionContext ctx, AnnotatedNode node) {
        ctx.addOption(EventParams.OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        EventParams.rows(() -> node instanceof RpcEntry entry ? entry.rpcParams() : List.of(),
                                after -> commitRpcParams(node, after),
                                RpcArgHandles::pickable))))
                .build();
    }

    /**
     * An edit to an rpc entry's parameter list, through the same path a custom event's takes.
     *
     * <p>⚠️ <b>{@link EventParams#redeclare}, never {@code setOption} on its own.</b> Writing the
     * option re-defines the entry and nothing else, so its own pins would follow while every
     * {@code Call} node naming it went on drawing the pins of the old declaration — for an entry
     * that had declared nothing, the single {@code args} compound. That is what this did for one
     * commit, and it is invisible to any test that builds a graph and loads it, because a load
     * defines both ends from the same declaration.
     */
    private static void commitRpcParams(AnnotatedNode node, List<EventParams.Param> after) {
        if (!(node.getNodeModel() instanceof NodeModel model) || !(node instanceof RpcEntry entry)) {
            return;
        }
        EventParams.redeclare(model.getGraphModel(), model,
                rpcCallersOf(model.getGraphModel(), entry.rpcKind(), entry.rpcName()),
                entry.rpcParams(), after);
    }

    /** What an entry declares; empty for one that never has. */
    static List<EventParams.Param> rpcParamsOf(@Nullable NodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof RpcEntry entry
                ? entry.rpcParams() : List.of();
    }

    /**
     * <b>The wire types an rpc entry's declaration comes to.</b> An entry that declares nothing
     * carries nothing — {@link RpcArgs#NONE} — exactly as an Unreal event with no inputs does.
     *
     * <p>⚠️ There is deliberately <b>no untyped fallback</b>. Every rpc used to carry one
     * {@code CompoundTag} that the caller built with the {@code mc/nbt} nodes and the receiver took
     * apart with them; the keys agreed only because one author typed both, and the types agreed with
     * nothing at all. Keeping that as the shape of an <i>undeclared</i> entry would have left it as
     * the default an author meets first — the very thing declarations replaced — so a compound is
     * now something you <b>declare</b> ({@code nbt} is a registered argument type like any other)
     * rather than something you get for not declaring.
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
                // a declaration naming a type this side does not have: the whole schema would
                // disagree with the other end, so say so rather than guessing a width
                ESRpc.warnOnce("rpc-arg-type:" + params.get(i).type(),
                        "an rpc parameter is declared as '{}', which no registered argument type "
                                + "carries — it is sent as an empty compound", params.get(i).type());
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
                    .withDisplayName(Component.literal(params.get(i).name())).build();
        }
    }

    private static void publishRpc(ExecContext ctx, @Nullable RpcContext call, List<EventParams.Param> params) {
        for (int i = 0; i < params.size(); i++) {
            ctx.setOutput(EventParams.portId(i), call == null ? null : arrived(ctx, call.value(i)));
        }
        ctx.setOutput("local", call != null && call.local());
    }

    /**
     * <b>An address that crossed the wire becomes the thing it names, here.</b> The counterpart of
     * the conversion {@code EsRpcArgTypes} does on the way out: the pin is an {@code Entity}, an
     * {@code ESObject} or an {@code ESComponent}, so that is what the entry hands the graph.
     *
     * <p>⚠️ <b>Against the receiver's own tree</b>, which is the whole reason these travel as
     * references at all — the same uuid on two entities is two different objects, and after a
     * {@code deepCopy} it is not even the same uuid ({@code EsRpcArgTypes}). Resolving against the
     * sender's would be resolving against a tree this side does not have.
     *
     * <p>Null is a legitimate answer and always was: the entity may have died or never have been
     * sent to this client, and a reference may name a part of the tree this copy does not have. A
     * handler reads an unwired-looking pin, which is what every other reference in this codebase
     * does on the same question.
     */
    @Nullable
    private static Object arrived(ExecContext ctx, @Nullable Object value) {
        if (value instanceof EsRpcArgTypes.EntityRef ref) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            return ref.resolve(context == null ? null : context.level());
        }
        if (value instanceof ESObjectRef ref) {
            return ref.resolve(receiverRoot(ctx));
        }
        if (value instanceof ESComponentRef ref) {
            return ref.resolve(receiverRoot(ctx));
        }
        return value;
    }

    /** The root of the tree a reference argument is looked up in — this script's own. */
    @Nullable
    private static ESObject receiverRoot(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESObject owner = context == null ? null : context.owner();
        return owner == null ? null : owner.root();
    }

    /**
     * Runs on the <b>server</b> when a client that owns this entity called it — Unreal's
     * {@code Server} RPC as an event node. A call from a copy that does not own the entity never
     * arrives: it is absorbed on the caller's side, and the server drops anything else.
     *
     * <p>{@code args} is the compound the caller built; {@code sender} is the player who called,
     * or null when the server called it on itself. ⚠️ No validate entry in this version (§9):
     * check the arguments in the graph and do nothing when they are wrong.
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

    /** Runs on the <b>client that owns</b> this entity when the server called it — Unreal's {@code Client} RPC. */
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
     * Runs on the server <b>and</b> on every client told about this entity when the server called
     * it — Unreal's {@code NetMulticast} RPC. The node an attack's effects hang off: the server
     * decides, everybody sees.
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
     * A call node's inputs: the entry's parameters when it declares any, mirrored the way a custom
     * event's caller mirrors its event's — the entry is in this same graph, so the declaration is
     * read from it rather than kept in two places.
     */
    private static void defineRpcInputs(IPortDefinitionContext ctx, AnnotatedNode node, RpcKind kind, String name) {
        List<EventParams.Param> params = rpcEntryParams(node, kind, name);
        for (int i = 0; i < params.size(); i++) {
            ctx.addInputPort(EventParams.portId(i), params.get(i).type())
                    .withDisplayName(Component.literal(params.get(i).name())).build();
        }
    }

    /**
     * The declaration a call node's pins mirror: the entry's where it can be found in this graph,
     * and otherwise what the caller last wrote down ({@link #MIRROR_OPTION}) — so a load that builds
     * the caller before its entry costs no pins and nothing wired to them.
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
            // a notify script, most likely: it is entered for an animated object, not for a
            // component, and a call has nothing to be addressed to. Said once, like every other
            // misuse in this layer, rather than a pin that silently reads false
            ESRpc.warnOnce("rpc-call-no-component:" + name,
                    "Call RPC '{}' ran in a script no component owns (a notify script?); there is "
                            + "nothing to call it on", name);
        }
        ctx.setOutput("sent", sent);
        ctx.flow("next");
    }

    /**
     * Calls this script's {@code Server RPC} of that name — sent to the server from the client that
     * owns the entity, run at once on the server, <b>absorbed</b> on any other copy. {@code sent}
     * says which of the three happened.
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
