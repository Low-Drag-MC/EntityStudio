package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.NodeResume;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.kilagraph.graph.util.NodeTooltipHelper;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.IInputPortBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortConnectorUI;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;

/**
 * The nodes every script member is placed as — Unreal's {@code UK2Node_CallFunction}, {@code UK2Node_VariableGet},
 * {@code UK2Node_VariableSet} and {@code UK2Node_BreakStruct}, plus a task's node and a latent function's: one class
 * each, whatever the member, which store the member's name (Unreal's {@code FMemberReference}) and build their pins
 * from it every time they are defined. The node menu offers one entry per member, as Unreal's action database does,
 * which is why these classes are not in it themselves ({@link #CLASSES}).
 *
 * <p>A member that is gone keeps its node's pins. Every node writes down the pins it was drawn with
 * ({@link #mirror}, as a spawn node and a move-graph caller do), and draws those when the member no longer
 * resolves — a class moved, a mod removed — so its wires and typed-in values survive to be re-pointed. Unreal keeps
 * orphaned pins the same way and says "Could not find a function named …"; here the title says it, and running it
 * says so once.
 */
public final class MemberNodes {

    /**
     * The member nodes' group, and the menu folder of every member whose class names none of its own —
     * {@code es_members/<class>}. The nodes themselves are not in the menu: each member is, as its own entry.
     */
    public static final String GROUP = "es_members";
    /** The member, as {@link Member#ref}. */
    public static final String MEMBER_OPTION = "member";
    /** Hidden: the pins the node was last drawn with. */
    public static final String MIRROR_OPTION = "mirror";

    public static final String TRIGGER = "trigger";
    public static final String NEXT = "next";
    /** A latent call's one way on, in place of {@link #NEXT} — taken when what it started finishes. */
    public static final String COMPLETED = "completed";

    public static final String RESULT = "returnValue";
    /** A property's value — the Get node's output, and the Set node's input. */
    public static final String VALUE = "value";
    /**
     * The Set node's output: what the property holds after the write — Unreal's {@code Output_Get}. Not {@link #VALUE}
     * again: LDLib2's paste finds a wire's ends by id alone, inputs first, so an output sharing its input's id is
     * pasted as a wire from the input.
     */
    public static final String OUTPUT = "output";
    /** A Break node's input: the value it takes apart. */
    public static final String STRUCT = "struct";

    private MemberNodes() {}

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {}

    /** The six classes — which a graph keeps out of its menu, since its members are there instead. */
    public static final List<Class<?>> CLASSES = List.of(
            CallFunction.class,
            GetProperty.class,
            SetProperty.class,
            BreakStruct.class,
            CallTask.class,
            CallLatent.class);

    // ---- placing one ----

    /** The node class that calls {@code function}: a task's, a latent function's, or a plain call. */
    public static Class<? extends MemberNode<MemberFunction>> nodeFor(MemberFunction function) {
        if (ScriptMembers.isTask(function)) {
            return CallTask.class;
        }
        return function.latent() ? CallLatent.class : CallFunction.class;
    }

    /** A node for {@code member}, the way the menu places one: the node, then its member, which gives it its pins. */
    public static GraphElementModel create(GraphNodeCreationData data, Member member, boolean set) {
        Class<? extends MemberNode<?>> type =
                switch (member) {
                    case MemberFunction function -> nodeFor(function);
                    case MemberProperty property -> set ? SetProperty.class : GetProperty.class;
                    case MemberStruct struct -> BreakStruct.class;
                };
        GraphElementModel created = CustomGraphModelImpl.createNodeFromData(data, type);
        if (created instanceof NodeModel node) {
            GraphAuthoring.setOption(node, MEMBER_OPTION, member.ref());
        }
        return created;
    }

    /**
     * Before a graph is written out, every member node writes down the pins it is drawn with: a node whose pins come
     * from elsewhere — a member's table, a class an expansion reads — would come back with none of them where that is
     * not loaded, and drop every wire on them.
     */
    public static void mirror(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        // a plain copy: the node list keeps a null hole where a deleted node was
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNode<?> memberNode
                    && node instanceof NodeModel nodeModel) {
                Shape live = memberNode.liveShape();
                if (live != null) {
                    String written = live.write();
                    if (!written.equals(memberNode.mirror())) {
                        GraphAuthoring.setOption(nodeModel, MIRROR_OPTION, written);
                    }
                }
            }
        }
    }

    // ---- the pins a node was drawn with ----

    /**
     * A node's pins by id and type — what {@link #mirror} writes and a node whose member is gone draws — and the options
     * its parameters expand by ({@link PinExpansion}), so their choices are kept too. One line per pin, tab between the
     * fields, so no type id can be mistaken for a separator.
     *
     * @param exec   {@code Trigger} in, {@code Then} out
     * @param latent {@code Trigger} in, {@code Completed} out — a latent call's ({@link CallLatent})
     */
    record Shape(
            boolean exec,
            boolean latent,
            @Nullable TypeHandle target,
            List<Pin> options,
            List<Pin> inputs,
            List<Pin> outputs,
            List<String> flows) {

        record Pin(String id, TypeHandle type) {}

        Shape(boolean exec, @Nullable TypeHandle target, List<Pin> inputs, List<Pin> outputs) {
            this(exec, false, target, List.of(), inputs, outputs, List.of());
        }

        String write() {
            StringBuilder out = new StringBuilder();
            if (exec) {
                out.append("exec\n");
            }
            if (latent) {
                out.append("latent\n");
            }
            for (String flow : flows) {
                out.append("flow\t").append(flow).append('\n');
            }
            if (target != null) {
                out.append("target\t").append(target.getIdentification()).append('\n');
            }
            write(out, "option", options);
            write(out, "in", inputs);
            write(out, "out", outputs);
            return out.toString();
        }

        private static void write(StringBuilder out, String kind, List<Pin> pins) {
            for (Pin pin : pins) {
                out.append(kind)
                        .append('\t')
                        .append(pin.id())
                        .append('\t')
                        .append(pin.type().getIdentification())
                        .append('\n');
            }
        }

        static Shape parse(String text) {
            boolean exec = false;
            boolean latent = false;
            TypeHandle target = null;
            List<Pin> options = new ArrayList<>();
            List<Pin> inputs = new ArrayList<>();
            List<Pin> outputs = new ArrayList<>();
            List<String> flows = new ArrayList<>();
            for (String line : text.split("\n")) {
                String[] fields = line.split("\t");
                List<Pin> pins =
                        switch (fields[0]) {
                            case "option" -> options;
                            case "in" -> inputs;
                            case "out" -> outputs;
                            default -> null;
                        };
                if (pins != null) {
                    if (fields.length > 2) {
                        pins.add(new Pin(fields[1], TypeHandle.create(fields[2])));
                    }
                    continue;
                }
                switch (fields[0]) {
                    case "exec" -> exec = true;
                    case "latent" -> latent = true;
                    case "flow" -> {
                        if (fields.length > 1) {
                            flows.add(fields[1]);
                        }
                    }
                    case "target" -> target = fields.length > 1 ? TypeHandle.create(fields[1]) : null;
                    default -> {}
                }
            }
            return new Shape(exec, latent, target, options, inputs, outputs, flows);
        }

        /** The pins {@code param} expanded into, as saved. */
        List<Pin> expandedFrom(String param) {
            String prefix = PinExpansions.pinId(param, "");
            List<Pin> pins = new ArrayList<>();
            for (Pin pin : inputs) {
                if (pin.id().startsWith(prefix)) {
                    pins.add(pin);
                }
            }
            return pins;
        }
    }

    /**
     * The pins {@code node}, which stands for {@code member} in a graph of {@code graphType}, is drawn with — a
     * property's Set node's when {@code set}.
     */
    static Shape shapeOf(Member member, boolean set, Class<?> graphType, MemberNode<?> node) {
        return switch (member) {
            case MemberFunction function -> {
                List<Shape.Pin> options = new ArrayList<>();
                List<Shape.Pin> inputs = new ArrayList<>();
                for (MemberParam param : function.params()) {
                    if (param.runContext()) {
                        continue;
                    }
                    PinExpansion<?> expansion = PinExpansions.of(param.type());
                    if (expansion == null) {
                        inputs.add(new Shape.Pin(param.name(), param.pin().handle()));
                        continue;
                    }
                    options.add(new Shape.Pin(param.name(), expansion.optionType()));
                    List<PinExpansion.Pin> pins = node.expanded(expansion, param);
                    if (pins == null) {
                        inputs.addAll(Shape.parse(node.mirror()).expandedFrom(param.name()));
                    } else {
                        for (PinExpansion.Pin pin : pins) {
                            inputs.add(new Shape.Pin(PinExpansions.pinId(param.name(), pin.name()), pin.type()));
                        }
                    }
                }
                List<Shape.Pin> outputs = new ArrayList<>();
                MemberStruct split = splitOf(function);
                if (split != null) {
                    for (MemberProperty field : split.fields()) {
                        outputs.add(new Shape.Pin(field.name(), field.pin().handle()));
                    }
                } else if (function.result() != null) {
                    outputs.add(new Shape.Pin(RESULT, function.result().pin().handle()));
                }
                List<String> flows = new ArrayList<>();
                if (ScriptMembers.isTask(function)) {
                    for (MemberDelegate delegate :
                            ScriptMembers.delegatesOf(function.result().type())) {
                        flows.add(delegate.name());
                    }
                    MemberStruct payload = CallTask.payloadOf(function);
                    if (payload != null) {
                        for (MemberProperty field : payload.fields()) {
                            outputs.add(new Shape.Pin(field.name(), field.pin().handle()));
                        }
                    }
                }
                yield new Shape(
                        !function.pure() && !function.latent(),
                        function.latent(),
                        targetPin(function.owner(), function.isStatic(), graphType),
                        options,
                        inputs,
                        outputs,
                        flows);
            }
            case MemberProperty property -> {
                Shape.Pin value = new Shape.Pin(VALUE, property.pin().handle());
                yield set
                        ? new Shape(
                                true,
                                targetPin(property.owner(), false, graphType),
                                List.of(value),
                                List.of(new Shape.Pin(OUTPUT, property.pin().handle())))
                        : new Shape(false, targetPin(property.owner(), false, graphType), List.of(), List.of(value));
            }
            case MemberStruct struct -> {
                List<Shape.Pin> outputs = new ArrayList<>();
                for (MemberProperty field : struct.fields()) {
                    outputs.add(new Shape.Pin(field.name(), field.pin().handle()));
                }
                yield new Shape(
                        false, null, List.of(new Shape.Pin(STRUCT, struct.pin().handle())), outputs);
            }
        };
    }

    // ---- what the nodes share ----

    /** A node standing for one member. */
    public abstract static class MemberNode<M extends Member> extends AnnotatedNode {

        /** The member the node was last defined with. */
        private record Resolved<M>(@Nullable M member) {}

        @Nullable
        private volatile Resolved<M> resolved;
        /** This node's calls: one object, bound to each as it is made ({@link MemberCall}). */
        final MemberCall call = new MemberCall();
        /** Where a shared graph's executors keep this node's calls ({@link MemberCallScope}); -1 until it is numbered. */
        int slot = -1;
        /** How many times the node has been defined — what a call kept per executor checks it is still current by. */
        volatile int definitions;

        /**
         * This node's call state for the run in hand: its own, in a graph one runner has; the running executor's, in
         * a graph a crowd shares — an Animation Blueprint's — so two entities on two workers never write one object.
         */
        final MemberCall callFor(GraphExecutor executor) {
            return executor.getEnvironment() instanceof MemberCallScope.Holder holder
                    ? holder.memberCalls().of(this)
                    : call;
        }

        /** The kind of graph this node sits in — what its target is aimed by ({@link MemberGraphModel}). */
        Class<?> graphType() {
            AbstractNodeModel model = getNodeModel();
            return graphTypeOf(model == null ? null : model.getGraphModel());
        }

        /** The member the node names, as saved. */
        public String memberRef() {
            return optionValue(MEMBER_OPTION, String.class, "");
        }

        String mirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        /**
         * The member, or null when this build does not have it. Found when the node is defined — which it is again
         * whenever its member option changes — so a running node reads a field: reading the option allocates, and
         * this is asked on every call.
         */
        @Nullable
        public M member() {
            Resolved<M> known = resolved;
            return (known != null ? known : resolve()).member();
        }

        private Resolved<M> resolve() {
            String ref = memberRef();
            Resolved<M> found = new Resolved<>(ref.isEmpty() ? null : lookUp(ref));
            resolved = found;
            definitions++;
            call.forget();
            return found;
        }

        @Nullable
        protected abstract M lookUp(String ref);

        /** The node's pins as the member gives them, or null when the member is gone. */
        @Nullable
        protected abstract Shape liveShape();

        /** Defines the pins from the member. */
        protected abstract void definePins(IPortDefinitionContext ctx, M member);

        /** The title for a member that is gone. */
        protected Component missingTitle(String ref) {
            return Component.translatableWithFallback(
                    "es.node.member.missing", "Missing: %s", ref.substring(ref.indexOf('#') + 1));
        }

        /**
         * The member, then the options its parameters expand by ({@link PinExpansion}) — found here, as the options are
         * defined, since an option the node's first definition after loading leaves out loses its saved value. A member
         * that is gone keeps the ones it was saved with.
         */
        @Override
        protected final void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(MEMBER_OPTION, TypeHandles.STRING)
                    .withDefaultValue("")
                    .withoutConfigurator()
                    .build();
            ctx.addOption(MIRROR_OPTION, TypeHandles.STRING)
                    .withDefaultValue("")
                    .withoutConfigurator()
                    .build();
            M member = resolve().member();
            if (member instanceof MemberFunction function) {
                for (MemberParam param : function.params()) {
                    PinExpansion<?> expansion = param.runContext() ? null : PinExpansions.of(param.type());
                    if (expansion != null) {
                        Component label = MemberDocs.label(function, param);
                        var option = ctx.addOption(param.name(), expansion.optionType())
                                .withDisplayName(label);
                        expansion.defineOption(option, param, label);
                        option.build();
                    }
                }
            } else if (member == null) {
                for (Shape.Pin option : Shape.parse(mirror()).options()) {
                    ctx.addOption(option.id(), option.type())
                            .withoutConfigurator()
                            .build();
                }
            }
        }

        @Override
        protected final void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            M member = member();
            if (member != null) {
                definePins(ctx, member);
            } else {
                defineMirrored(ctx, Shape.parse(mirror()));
            }
            // the model takes a node's title and hover once, when it is made and before its member is set,
            // so the node hands them over again every time it is defined — the Event node does the same
            AbstractNodeModel model = getNodeModel();
            if (model != null) {
                model.setTitle(getDisplayName());
                if (model instanceof NodeModel nodeModel) {
                    NodeTooltipHelper.apply(nodeModel, getNodeTooltip());
                }
            }
        }

        private void defineMirrored(IPortDefinitionContext ctx, Shape shape) {
            if (shape.exec()) {
                execPins(ctx);
            } else if (shape.latent()) {
                latentPins(ctx);
            }
            for (String flow : shape.flows()) {
                ctx.addOutputPort(flow, TypeHandles.EXECUTION_FLOW)
                        .withConnectorUI(PortConnectorUI.FLOW)
                        .build();
            }
            if (shape.target() != null) {
                ctx.addInputPort(ScriptTargets.PORT, shape.target())
                        .withDisplayName(Component.translatable("es.node.member.target"))
                        .withoutConfigurator()
                        .build();
            }
            for (Shape.Pin pin : shape.inputs()) {
                mirroredInput(ctx, pin);
            }
            for (Shape.Pin pin : shape.outputs()) {
                ctx.addOutputPort(pin.id(), pin.type()).build();
            }
        }

        /** The pins {@code param} expands into as the node's choice stands, or null to keep the ones it was saved with. */
        @Nullable
        final List<PinExpansion.Pin> expanded(PinExpansion<?> expansion, MemberParam param) {
            return expansion.pins(choice(param));
        }

        /** What the node chose for an expanding parameter, as its option holds it. */
        @Nullable
        final Object choice(MemberParam param) {
            return optionValue(param.name(), Object.class, null);
        }

        /**
         * A function's parameters' pins, in order: one each, but a parameter of a type that expands
         * ({@link PinExpansion}) as the pins its choice gives — where it stands, so an expansion between two plain
         * parameters is drawn between them — or as it was saved when the choice cannot be read here.
         *
         * <p>An expanded pin named as one of the function's own parameters is left out, as Unreal's
         * {@code CreatePinsForClass} skips a property whose name the node already has a pin of — a spawned class's
         * {@code location} beside the spawn's own; so is one whose name no pin can carry (a {@code .} is LDLib2's
         * sub-pin separator), said once.
         */
        final void parameterPins(IPortDefinitionContext ctx, MemberFunction function) {
            for (MemberParam param : function.params()) {
                if (param.runContext()) {
                    continue;
                }
                PinExpansion<?> expansion = PinExpansions.of(param.type());
                if (expansion == null) {
                    inputPin(ctx, param, MemberDocs.label(function, param), MemberDocs.doc(function, param));
                    continue;
                }
                List<PinExpansion.Pin> pins = expanded(expansion, param);
                if (pins == null) {
                    for (Shape.Pin pin : Shape.parse(mirror()).expandedFrom(param.name())) {
                        mirroredInput(ctx, pin);
                    }
                    continue;
                }
                for (PinExpansion.Pin pin : pins) {
                    MemberParam named = function.param(pin.name());
                    if (named != null && named != param && !named.runContext()) {
                        continue;
                    }
                    if (pin.name().indexOf('.') >= 0) {
                        WarnOnce.warn(
                                "expanded-pin-name:" + pin.name(),
                                "{} would expand into a pin named '{}', "
                                        + "and a pin's name cannot hold a '.' — it is left off the node",
                                param.name(),
                                pin.name());
                        continue;
                    }
                    IInputPortBuilder<?> port = ctx.addInputPort(
                                    PinExpansions.pinId(param.name(), pin.name()), pin.type())
                            .withDisplayName(pin.label());
                    if (pin.tooltip() != null) {
                        port.withTooltips(Tooltips.of(pin.tooltip()));
                    }
                    if (!hasEditor(pin.type())) {
                        port.withoutConfigurator();
                    } else {
                        if (pin.defaultValue() != null) {
                            port.withDefaultValue(pin.defaultValue());
                        }
                        if (pin.editor() != null) {
                            port.withConfigurable(pin.editor());
                        }
                    }
                    port.build();
                }
            }
        }

        @Override
        public Component getDisplayName() {
            M member = member();
            if (member == null) {
                String ref = memberRef();
                return ref.isEmpty() ? super.getDisplayName() : missingTitle(ref);
            }
            return title(member);
        }

        protected abstract Component title(M member);

        @Override
        @Nullable
        protected Component getNodeTooltip() {
            M member = member();
            return member == null ? super.getNodeTooltip() : MemberDocs.tooltip(member);
        }

        @Override
        @Nullable
        public UIElement createDescriptionUI() {
            M member = member();
            if (member == null) {
                return super.createDescriptionUI();
            }
            return MemberDocs.describe(
                    this,
                    member.category(),
                    member,
                    targetPin(member.owner(), isStatic(member), graphType()),
                    graphType());
        }

        protected boolean isStatic(M member) {
            return false;
        }

        /**
         * A member is any Java method or field of a game object — off the game thread only when it says so
         * ({@code ScriptCallable.threadSafe}), which each kind of node asks; a node naming nothing stays here.
         */
        @Override
        public boolean isThreadSafe() {
            return false;
        }

        /** Says once that a node names a member this build does not have. */
        protected void warnMissing() {
            String ref = memberRef();
            WarnOnce.warn(
                    "member-missing:" + ref,
                    "a script names {}, which this build does not have — the node "
                            + "does nothing; re-point it or remove it",
                    ref);
        }
    }

    // ---- building pins ----

    /** The target pin's type for a member of {@code owner} in a graph of {@code graphType}, or null for none. */
    @Nullable
    static TypeHandle targetPin(Class<?> owner, boolean isStatic, Class<?> graphType) {
        return isStatic ? null : MemberTargets.ruleFor(owner, graphType).pin(owner);
    }

    /** The kind of graph a model is — a script's unless it says ({@link MemberGraphModel}). */
    static Class<?> graphTypeOf(@Nullable Object graphModel) {
        return graphModel instanceof MemberGraphModel typed ? typed.memberGraphType() : EsScriptGraph.class;
    }

    /**
     * Numbers the member nodes of a graph a crowd of executors will share — its own and its subgraphs' — so each
     * executor keeps their calls in an array ({@link MemberCallScope}). Before the graph is handed to anyone.
     */
    public static void numberShared(GraphModel model) {
        numberShared(model, new int[1]);
    }

    /**
     * What a graph's member nodes chose for their parameters of {@code type} — a Spawn Prefab's class — subgraphs
     * included. Read off the options, so on the thread the graph is read on.
     */
    public static List<Object> choicesFor(GraphModel model, Class<?> type) {
        List<Object> choices = new ArrayList<>();
        choicesFor(model, type, choices);
        return choices;
    }

    private static void choicesFor(GraphModel model, Class<?> type, List<Object> into) {
        for (var node : model.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNode<?> member
                    && member.resolve().member() instanceof MemberFunction function) {
                for (MemberParam param : function.params()) {
                    if (param.type() == type) {
                        Object choice = member.choice(param);
                        if (choice != null) {
                            into.add(choice);
                        }
                    }
                }
            }
        }
        var subGraphs = model.getLocalSubGraphs();
        if (subGraphs != null) {
            for (var sub : subGraphs) {
                choicesFor(sub, type, into);
            }
        }
    }

    private static void numberShared(GraphModel model, int[] next) {
        for (var node : model.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNode<?> member) {
                member.slot = next[0]++;
            }
        }
        var subGraphs = model.getLocalSubGraphs();
        if (subGraphs != null) {
            for (var sub : subGraphs) {
                numberShared(sub, next);
            }
        }
    }

    /** Named as a custom node's are ({@code kg.pin.<id>}, KilaGraph's {@code NodeMetadata.label}). */
    private static void execPins(IPortDefinitionContext ctx) {
        ctx.addInputPort(TRIGGER, TypeHandles.EXECUTION_FLOW)
                .withDisplayName(Component.translatableWithFallback("kg.pin." + TRIGGER, "Trigger"))
                .withConnectorUI(PortConnectorUI.FLOW)
                .build();
        ctx.addOutputPort(NEXT, TypeHandles.EXECUTION_FLOW)
                .withDisplayName(Component.translatableWithFallback("kg.pin." + NEXT, "Next"))
                .withConnectorUI(PortConnectorUI.FLOW)
                .build();
    }

    /** The struct a function's result is split into ({@code ScriptPin.split}), or null when it is handed over whole. */
    @Nullable
    static MemberStruct splitOf(MemberFunction function) {
        MemberFunction.MemberResult result = function.result();
        return result == null || !result.split()
                ? null
                : ScriptMembers.of(result.type()).struct();
    }

    /** One output per property of {@code struct}, named and described as the property is. */
    private static void fieldOutputs(IPortDefinitionContext ctx, MemberStruct struct) {
        for (MemberProperty field : struct.fields()) {
            var port = ctx.addOutputPort(field.name(), field.pin().handle()).withDisplayName(MemberDocs.name(field));
            Component tooltip = MemberDocs.tooltip(field);
            if (tooltip != null) {
                port.withTooltips(Tooltips.of(tooltip));
            }
            port.build();
        }
    }

    private static void latentPins(IPortDefinitionContext ctx) {
        ctx.addInputPort(TRIGGER, TypeHandles.EXECUTION_FLOW)
                .withConnectorUI(PortConnectorUI.FLOW)
                .build();
        ctx.addOutputPort(COMPLETED, TypeHandles.EXECUTION_FLOW)
                .withConnectorUI(PortConnectorUI.FLOW)
                .build();
    }

    /**
     * The target pin, when the member has one. Left unwired it means the script's own — the label says so,
     * as every target pin here does — unless the class has no "own" (a plain value), where it says nothing.
     */
    private static void targetPin(IPortDefinitionContext ctx, Class<?> owner, boolean isStatic, Class<?> graphType) {
        TypeHandle type = targetPin(owner, isStatic, graphType);
        if (type == null) {
            return;
        }
        IInputPortBuilder<?> port = ctx.addInputPort(ScriptTargets.PORT, type)
                .withDisplayName(Component.translatable("es.node.member.target"));
        MemberTargets.Rule rule = MemberTargets.ruleFor(owner, graphType);
        if (rule.ownWhenUnwired(owner)) {
            port.withConfigurable(EsScriptTypeHandles.OWN_TARGET);
        } else {
            port.withoutConfigurator();
        }
        port.build();
    }

    /** A pin as it was saved: its id and type, and nothing to type into unless the type has an editor. */
    private static void mirroredInput(IPortDefinitionContext ctx, Shape.Pin pin) {
        IInputPortBuilder<?> port = ctx.addInputPort(pin.id(), pin.type());
        if (!hasEditor(pin.type())) {
            port.withoutConfigurator();
        }
        port.build();
    }

    /** An argument's pin: its label and doc, and the value it starts with when it has an editor. */
    private static void inputPin(
            IPortDefinitionContext ctx, MemberParam param, Component label, @Nullable Component doc) {
        PinType pin = param.pin();
        IInputPortBuilder<?> port = ctx.addInputPort(param.name(), pin.handle()).withDisplayName(label);
        if (doc != null) {
            port.withTooltips(Tooltips.of(doc));
        }
        if (param.defaultToSelf()) {
            port.withConfigurable(EsScriptTypeHandles.OWN_TARGET);
        } else if (hasEditor(pin.handle())) {
            Object value = defaultOf(param);
            if (value != null) {
                port.withDefaultValue(value);
            }
            if (pin.editor() != null) {
                port.withConfigurable(pin.editor());
            }
        } else {
            port.withoutConfigurator();
        }
        port.build();
    }

    /**
     * Whether a pin of this type has something to type into — an accessor, or an editor of its own. Without
     * one the pin takes a wire and nothing else, as KilaGraph's own field-declared pins decide
     * ({@code NodeMetadata.applyPort}). Remembered per type: every member node of every graph a spawning entity
     * loads asks, and the registry answers "no" by throwing.
     */
    private static boolean hasEditor(TypeHandle handle) {
        return EDITABLE.computeIfAbsent(handle.getIdentification(), id -> {
            if (handle.resolveConfigurable() != ITypeConfigurable.DEFAULT) {
                return true;
            }
            Type type = handle.resolve();
            try {
                AccessorRegistries.findByType(type);
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        });
    }

    private static final Map<String, Boolean> EDITABLE = new ConcurrentHashMap<>();

    /**
     * What an argument's pin starts with: its {@code @ScriptPin(defaultValue)} — Unreal's C++ default argument —
     * read as the parameter's type and then carried through its pin's conversion; a colour's is read as a colour
     * whatever its parameter keeps it as ({@code Colors#parse}). Without one, an enum starts on its first entry, as
     * Unreal's enum pins do; anything else on its type's own default. Null for that, or for a value that cannot be
     * read.
     */
    @Nullable
    static Object defaultOf(MemberParam param) {
        String text = param.defaultValue();
        if (text.isEmpty()) {
            // an enum pin with no default shows its first choice and hands over null (KilaGraph's note on DIRECTION in
            // KGTypeHandles), so it is given that choice — here, on this pin, not on the type every node shares
            return param.type().isEnum() && param.pin().handle().getDefaultValue() == null
                    ? PinTypes.zero(param.type())
                    : null;
        }
        Class<?> type = PinTypes.box(param.type());
        if (TypeHandles.HDR_COLOR.equals(param.pin().handle())) {
            // a colour is written one way whatever the Java side keeps it as: 0xAARRGGBB, or r, g, b[, a]
            Vector4f rgba = Colors.parse(text);
            if (rgba == null) {
                WarnOnce.warn(
                        "member-default:" + param.name() + ":" + text,
                        "'{}' is not a colour (0xAARRGGBB, or r, g, b, a) — {}'s pin starts empty",
                        text,
                        param.name());
                return null;
            }
            return HDRColor.fromPremultiplied(rgba);
        }
        Object value;
        try {
            if (type == Boolean.class) {
                value = Boolean.parseBoolean(text);
            } else if (type == Integer.class) {
                // decoded as a long, so an ARGB colour's 0xFFFFFFFF is the int it means
                value = Long.decode(text).intValue();
            } else if (type == Short.class) {
                value = Short.decode(text);
            } else if (type == Byte.class) {
                value = Byte.decode(text);
            } else if (type == Long.class) {
                value = Long.decode(text);
            } else if (type == Float.class) {
                value = Float.parseFloat(text);
            } else if (type == Double.class) {
                value = Double.parseDouble(text);
            } else {
                // text as the pin reads text: a string itself, an enum by its name, a tag by its name
                value = param.pin().java(text);
            }
        } catch (NumberFormatException e) {
            value = null;
        }
        if (value == null) {
            WarnOnce.warn(
                    "member-default:" + param.name() + ":" + text,
                    "'{}' is not a {} — {}'s pin starts empty",
                    text,
                    type.getSimpleName(),
                    param.name());
            return null;
        }
        return param.pin().pin(value);
    }

    // ---- the nodes ----

    /**
     * Call Function — one {@code @ScriptCallable} method: its parameters as pins, its result as
     * {@code Return Value}, and a {@code Target} for what it is called on unless it is static. A pure one has
     * no execution pins and is called when its result is read.
     */
    @NodeAttribute(
            name = "es_call_function",
            group = GROUP,
            graphTypes = {EsScriptGraph.class, EsEventGraph.class})
    public static class CallFunction extends MemberNode<MemberFunction> {

        @Override
        @Nullable
        protected MemberFunction lookUp(String ref) {
            MemberFunction function = ScriptMembers.function(ref);
            // not one that hands back a task: called as a plain function it would start the task and drop it, with
            // nothing waiting and nothing said — a node saved before the function's class had delegates is a missing
            // one. Nor a latent one, which would start its wait and go on at once, then again when the wait was over
            return function == null
                            || ScriptMembers.returnsTask(function)
                            || function.latent()
                            || ScriptMembers.problemOf(function) != null
                    ? null
                    : function;
        }

        @Override
        protected boolean isStatic(MemberFunction member) {
            return member.isStatic();
        }

        @Override
        protected Component title(MemberFunction member) {
            return MemberDocs.title(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberFunction function) {
            if (!function.pure()) {
                execPins(ctx);
            }
            targetPin(ctx, function.owner(), function.isStatic(), graphType());
            parameterPins(ctx, function);
            MemberStruct split = splitOf(function);
            if (split != null) {
                fieldOutputs(ctx, split);
            } else if (function.result() != null) {
                var port = ctx.addOutputPort(RESULT, function.result().pin().handle())
                        .withDisplayName(MemberDocs.label(function, function.result()));
                Component doc = MemberDocs.doc(function, function.result());
                if (doc != null) {
                    port.withTooltips(Tooltips.of(doc));
                }
                port.build();
            }
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberFunction function = member();
            return function == null ? null : shapeOf(function, false, graphType(), this);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberFunction function = member();
            if (function == null) {
                warnMissing();
                return;
            }
            if (function.result() == null) {
                return;
            }
            if (function.pure()) {
                callFor(ctx.getExecutor()).evaluate(function, ctx);
            } else {
                // what the call handed back when it ran, served to a pull after the run's cache was cleared while
                // something the run started is still pending (KilaGraph CONVENTIONS §10) — until its runner lets go
                callFor(ctx.getExecutor()).republishResult(ctx, function.result());
            }
        }

        @Override
        public void execute(ExecContext ctx) {
            MemberFunction function = member();
            if (function == null) {
                warnMissing();
            } else {
                callFor(ctx.getExecutor()).execute(function, ctx);
            }
            ctx.flow(NEXT);
        }

        /** As its function declares — {@code ScriptCallable.threadSafe}. */
        @Override
        public boolean isThreadSafe() {
            MemberFunction function = member();
            return function != null && function.threadSafe();
        }
    }

    /**
     * A task's node — Unreal's {@code UK2Node_BaseAsyncTask}, which an ability task's factory is placed as
     * ({@code UK2Node_LatentAbilityCall}): one {@code @ScriptCallable} function returning a {@link ScriptTask} with
     * {@code @ScriptDelegate}s. Its parameters are pins as a call's are; it starts the task, hands it to the run to hold
     * and activates it, and goes on by {@code Then} — and then fires the output of whichever delegate the task
     * broadcasts, each time it does, with the payload's properties on the outputs after them. {@code Async Task} is the
     * task itself (Unreal's {@code ExposedAsyncProxy}, which every gameplay task has).
     *
     * <p>A delegate's chain runs inside the broadcast, as Unreal's VM runs the event bound to it
     * ({@link ScriptTaskHost#fireTask}): one the task broadcasts from inside its own activation — an invalid handle,
     * answered at once — runs before {@code Then}, and one broadcast while the ability's graph is running is done
     * before that run goes on, not queued behind it (where it used to run after the {@code End Ability} that followed).
     *
     * <p>Reached again while its task still waits, the node starts another beside it, as Unreal's calls its factory on
     * every execution; both come back through this node.
     */
    @NodeAttribute(
            name = "es_call_task",
            group = GROUP,
            graphTypes = {EsScriptGraph.class})
    public static class CallTask extends MemberNode<MemberFunction> {

        /**
         * The run's extra when a task's delegate comes back into its node: which delegate's output to fire, and what it
         * handed over. Taken once ({@link NodeResume}), so a chain that reaches the node again starts a task.
         */
        private static final class TaskResume extends NodeResume {
            private final String pin;

            @Nullable
            private final Object value;

            TaskResume(NodeModel node, String pin, @Nullable Object value) {
                super(node);
                this.pin = pin;
                this.value = value;
            }
        }

        /** The struct every delegate of {@code function}'s task hands over — the first that hands anything's — or null. */
        @Nullable
        static MemberStruct payloadOf(MemberFunction function) {
            if (function.result() == null) {
                return null;
            }
            for (MemberDelegate delegate :
                    ScriptMembers.delegatesOf(function.result().type())) {
                if (delegate.handsOver()) {
                    return ScriptMembers.of(delegate.payload()).struct();
                }
            }
            return null;
        }

        @Override
        @Nullable
        protected MemberFunction lookUp(String ref) {
            MemberFunction function = ScriptMembers.function(ref);
            return function != null && ScriptMembers.isTask(function) && ScriptMembers.problemOf(function) == null
                    ? function
                    : null;
        }

        @Override
        protected boolean isStatic(MemberFunction member) {
            return member.isStatic();
        }

        @Override
        protected Component title(MemberFunction member) {
            return MemberDocs.title(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberFunction function) {
            execPins(ctx);
            targetPin(ctx, function.owner(), function.isStatic(), graphType());
            parameterPins(ctx, function);
            ctx.addOutputPort(RESULT, function.result().pin().handle())
                    .withDisplayName(Component.translatableWithFallback("es.node.member.async_task", "Async Task"))
                    .build();
            for (MemberDelegate delegate :
                    ScriptMembers.delegatesOf(function.result().type())) {
                var port = ctx.addOutputPort(delegate.name(), TypeHandles.EXECUTION_FLOW)
                        .withConnectorUI(PortConnectorUI.FLOW)
                        .withDisplayName(MemberDocs.delegateLabel(delegate));
                Component doc = MemberDocs.delegateTooltip(delegate);
                if (doc != null) {
                    port.withTooltips(Tooltips.of(doc));
                }
                port.build();
            }
            MemberStruct payload = payloadOf(function);
            if (payload != null) {
                fieldOutputs(ctx, payload);
            }
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberFunction function = member();
            return function == null ? null : shapeOf(function, false, graphType(), this);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberFunction function = member();
            if (function == null) {
                warnMissing();
                return;
            }
            // what the node handed over when it last ran, for a pull while its task waits — as CallFunction's result
            callFor(ctx.getExecutor()).republishTask(function, payloadOf(function), ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MemberFunction function = member();
            ScriptContext run = EsScriptEnv.contextOf(ctx);
            TaskResume resume = run == null ? null : run.extra(TaskResume.class);
            if (resume != null && resume.take(ctx.getNode())) {
                // the task came back: what its delegate handed over onto the outputs, and on by the delegate's own
                MemberStruct payload = function == null ? null : payloadOf(function);
                if (payload != null) {
                    callFor(ctx.getExecutor()).handOver(payload, resume.value, ctx);
                }
                ctx.flow(resume.pin);
                return;
            }
            if (function == null) {
                warnMissing();
                ctx.flow(NEXT);
                return;
            }
            LatentHost host = run == null ? null : run.latent();
            if (!(host instanceof ScriptTaskHost tasks)) {
                // Unreal refuses a latent node outside the graphs that can hold one; one reached here waits on nothing
                WarnOnce.warn(
                        "member-task-no-host:" + memberRef(),
                        "{} starts a task, which only a run that can hold "
                                + "one — an ability's, a character script's — can; it does nothing here",
                        function.displayName());
                ctx.flow(NEXT);
                return;
            }
            Object made = callFor(ctx.getExecutor()).startTask(function, ctx);
            if (made instanceof ScriptTask task) {
                NodeModel node = ctx.getNode();
                // each delegate comes back into this node, there and then — Unreal's AddDynamic of a custom event per
                // delegate, before the task is activated. Only while its host still holds it: a broadcast under way
                // as the task was let go of (ended, or swept with the run) still calls this listener, since a
                // MulticastDelegate reads what was subscribed when it began, and the chain would run in whatever the
                // host runs next — a Per Actor ability's next run; Unreal's ended task is garbage that nothing
                // reaches. What it says as it is let go of is still heard, as Unreal's OnDestroy broadcasts are
                // (Start Ability State's)
                for (MemberDelegate delegate :
                        ScriptMembers.delegatesOf(function.result().type())) {
                    String pin = delegate.name();
                    delegate.binder().bind(task, handed -> {
                        if (tasks.hasTask(task) || tasks.isLettingGo(task)) {
                            fire(tasks, node, pin, handed);
                        }
                    });
                }
                if (!tasks.beginTask(task)) {
                    WarnOnce.warn(
                            "member-task-after-end:" + memberRef(),
                            "{} was reached after its run ended — the " + "task was not started",
                            function.displayName());
                }
            }
            ctx.flow(NEXT);
        }

        /** How deep delegate chains run inside one another — Unreal's {@code GScriptRecurseLimit}, the same number. */
        public static final int RECURSE_LIMIT = 120;

        private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

        /**
         * Runs a delegate's chain — unless chains are already {@link #RECURSE_LIMIT} deep in one another on this thread:
         * a chain that re-triggers its own wait inside the broadcast ({@code Wait Gameplay Event(X) → Send Gameplay
         * Event(X)}) runs on the stack, and Unreal stops one like it at its script recursion limit rather than let it
         * take the game down. Said once.
         */
        private static void fire(ScriptTaskHost tasks, NodeModel node, String pin, @Nullable Object handed) {
            int[] depth = DEPTH.get();
            if (depth[0] >= RECURSE_LIMIT) {
                WarnOnce.warn(
                        "member-task-recursion:" + node.getUid(),
                        "a task's '{}' ran its chain inside itself {} "
                                + "deep — its wait is set off by what the chain does; stopped there",
                        pin,
                        RECURSE_LIMIT);
                return;
            }
            depth[0]++;
            try {
                tasks.fireTask(node, new TaskResume(node, pin, handed));
            } finally {
                depth[0]--;
            }
        }
    }

    /**
     * A latent function's node — Unreal's {@code UK2Node_CallFunction} for a {@code meta=(Latent)} function
     * ({@code Delay}, {@code Move Component To}): one {@code @ScriptCallable} taking a {@link LatentInfo}. Its parameters
     * are pins as a call's are, and its one way on is {@code Completed}: the call starts what it waits on and the run
     * stops here; when that finishes ({@link LatentInfo#finish}) the run's host runs this node again, which goes on from
     * {@code Completed} — Unreal's {@code FinishAndTriggerIf}, which re-enters the blueprint at the node's output link.
     *
     * <p>Reached again while it waits, it calls the function again, which decides: {@code Delay} lets its wait run on,
     * {@code Retriggerable Delay} starts it over. A run with no host to wait under — a notify script — says so once
     * and stops, as Unreal refuses a latent node in a function graph.
     */
    @NodeAttribute(
            name = "es_call_latent",
            group = GROUP,
            graphTypes = {EsScriptGraph.class})
    public static class CallLatent extends MemberNode<MemberFunction> {

        @Override
        @Nullable
        protected MemberFunction lookUp(String ref) {
            MemberFunction function = ScriptMembers.function(ref);
            return function != null && function.latent() && ScriptMembers.problemOf(function) == null ? function : null;
        }

        @Override
        protected boolean isStatic(MemberFunction member) {
            return member.isStatic();
        }

        @Override
        protected Component title(MemberFunction member) {
            return MemberDocs.title(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberFunction function) {
            latentPins(ctx);
            targetPin(ctx, function.owner(), function.isStatic(), graphType());
            parameterPins(ctx, function);
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberFunction function = member();
            return function == null ? null : shapeOf(function, false, graphType(), this);
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext run = EsScriptEnv.contextOf(ctx);
            LatentInfo.Resume resume = run == null ? null : run.extra(LatentInfo.Resume.class);
            if (resume != null && resume.take(ctx.getNode())) {
                if (resume.completes()) {
                    ctx.flow(COMPLETED);
                }
                return;
            }
            MemberFunction function = member();
            if (function == null) {
                // stops, where a missing plain call goes on: Completed means later, and a Delay whose Completed
                // leads back into it — the every-N-seconds loop — would go round at once, for ever
                warnMissing();
                return;
            }
            if (run == null || run.latent() == null) {
                // nothing here would ever run the node again — said once rather than left as a pin that never fires
                WarnOnce.warn(
                        "member-latent-no-host:" + memberRef(),
                        "{} waits, which only a run that can hold a "
                                + "wait — an ability's, a character script's — can; it does nothing here",
                        function.displayName());
                return;
            }
            callFor(ctx.getExecutor()).execute(function, ctx);
        }
    }

    /** Get — one {@code @ScriptProperty}'s value, read when the pin is. */
    @NodeAttribute(
            name = "es_get_property",
            group = GROUP,
            graphTypes = {EsScriptGraph.class, EsEventGraph.class})
    public static class GetProperty extends MemberNode<MemberProperty> {

        @Override
        @Nullable
        protected MemberProperty lookUp(String ref) {
            return ScriptMembers.property(ref);
        }

        @Override
        protected Component title(MemberProperty member) {
            return MemberDocs.getTitle(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberProperty property) {
            targetPin(ctx, property.owner(), false, graphType());
            ctx.addOutputPort(VALUE, property.pin().handle())
                    .withDisplayName(MemberDocs.name(property))
                    .build();
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberProperty property = member();
            return property == null ? null : shapeOf(property, false, graphType(), this);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberProperty property = member();
            if (property == null) {
                warnMissing();
            } else {
                callFor(ctx.getExecutor()).get(property, ctx);
            }
        }

        /** As its property declares — {@code ScriptProperty.threadSafe}. */
        @Override
        public boolean isThreadSafe() {
            MemberProperty property = member();
            return property != null && property.threadSafe();
        }
    }

    /**
     * Set — one writable {@code @ScriptProperty}, through its setter when it has one; hands back the
     * value it holds afterwards, which is what Unreal's Set node does, and which shows a setter's clamp.
     */
    @NodeAttribute(
            name = "es_set_property",
            group = GROUP,
            graphTypes = {EsScriptGraph.class, EsEventGraph.class})
    public static class SetProperty extends MemberNode<MemberProperty> {

        @Override
        @Nullable
        protected MemberProperty lookUp(String ref) {
            return ScriptMembers.property(ref);
        }

        @Override
        protected Component title(MemberProperty member) {
            return MemberDocs.setTitle(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberProperty property) {
            execPins(ctx);
            targetPin(ctx, property.owner(), false, graphType());
            Component label = MemberDocs.name(property);
            inputPin(ctx, property.argument().getFirst(), label, MemberDocs.tooltip(property));
            ctx.addOutputPort(OUTPUT, property.pin().handle())
                    .withDisplayName(label)
                    .build();
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberProperty property = member();
            return property == null ? null : shapeOf(property, true, graphType(), this);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberProperty property = member();
            if (property != null) {
                // what the write left, for a pull after the run — as CallFunction's result
                callFor(ctx.getExecutor()).republish(ctx, OUTPUT, property.pin(), property.type());
            }
        }

        @Override
        public void execute(ExecContext ctx) {
            MemberProperty property = member();
            if (property == null) {
                warnMissing();
            } else if (!property.readOnly()) {
                callFor(ctx.getExecutor()).set(property, ctx);
            }
            ctx.flow(NEXT);
        }
    }

    /**
     * Break — one {@code @ScriptStruct} taken apart: the value in, each of its properties out. Unreal's
     * {@code K2Node_BreakStruct}; the struct's Make, where it has one, is a function of its own.
     */
    @NodeAttribute(
            name = "es_break_struct",
            group = GROUP,
            graphTypes = {EsScriptGraph.class, EsEventGraph.class})
    public static class BreakStruct extends MemberNode<MemberStruct> {

        @Override
        @Nullable
        protected MemberStruct lookUp(String ref) {
            return ScriptMembers.struct(ref);
        }

        /** Nothing to call it on: the value it takes apart is its input. */
        @Override
        protected boolean isStatic(MemberStruct member) {
            return true;
        }

        @Override
        protected Component title(MemberStruct member) {
            return MemberDocs.breakTitle(member);
        }

        @Override
        protected void definePins(IPortDefinitionContext ctx, MemberStruct struct) {
            ctx.addInputPort(STRUCT, struct.pin().handle())
                    .withDisplayName(MemberDocs.name(struct))
                    .withoutConfigurator()
                    .build();
            for (MemberProperty field : struct.fields()) {
                var port =
                        ctx.addOutputPort(field.name(), field.pin().handle()).withDisplayName(MemberDocs.name(field));
                Component tooltip = MemberDocs.tooltip(field);
                if (tooltip != null) {
                    port.withTooltips(Tooltips.of(tooltip));
                }
                port.build();
            }
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberStruct struct = member();
            return struct == null ? null : shapeOf(struct, false, graphType(), this);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberStruct struct = member();
            if (struct == null) {
                warnMissing();
            } else {
                callFor(ctx.getExecutor()).split(struct, ctx);
            }
        }

        /**
         * As its properties declare, every one of them — a struct's computed property is code, and one that reads the
         * world is no safer for being read through a Break.
         */
        @Override
        public boolean isThreadSafe() {
            MemberStruct struct = member();
            if (struct == null) {
                return false;
            }
            for (MemberProperty field : struct.fields()) {
                if (!field.threadSafe()) {
                    return false;
                }
            }
            return true;
        }
    }
}
