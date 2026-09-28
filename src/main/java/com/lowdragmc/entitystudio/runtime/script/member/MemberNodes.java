package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.UIActions;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.util.NodeTooltipHelper;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.configurator.ui.HeaderConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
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
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>The three nodes every script member is placed as</b> — Unreal's {@code UK2Node_CallFunction},
 * {@code UK2Node_VariableGet} and {@code UK2Node_VariableSet}: one class each, whatever the member, which
 * store the member's name ({@code FMemberReference}, {@code K2Node_CallFunction.h:69-71}) and build their
 * pins from it every time they are defined. The node menu offers one entry per member
 * ({@code BlueprintActionDatabase.cpp:696-709, 775-778}), which is why these three are not in it themselves.
 *
 * <p>⚠️ <b>A member that is gone keeps its node's pins.</b> Every node writes down the pins it was drawn with
 * ({@link #mirror}, as a spawn node and a move-graph caller do), and draws those when the member no longer
 * resolves — a class moved, a mod removed — so its wires and typed-in values survive to be re-pointed.
 * Unreal keeps orphaned pins the same way and says "Could not find a function named …"
 * ({@code K2Node_CallFunction.cpp:2099-2115}); here the title says it, and running it says so once.
 */
public final class MemberNodes {

    /** Not a folder of the menu: these three are reached through their members' entries. */
    public static final String GROUP = "es_members";
    /** The member, as {@link Member#ref}. */
    public static final String MEMBER_OPTION = "member";
    /** Hidden: the pins the node was last drawn with. */
    public static final String MIRROR_OPTION = "mirror";
    public static final String TRIGGER = "trigger";
    public static final String NEXT = "next";
    public static final String RESULT = "returnValue";
    /** A property's value — the Get node's output, and the Set node's input and output alike. */
    public static final String VALUE = "value";

    private MemberNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    /** The three classes, which a graph lists to load them and keeps out of its menu. */
    public static final List<Class<?>> CLASSES = List.of(CallFunction.class, GetProperty.class, SetProperty.class);

    // ---- placing one ----

    /** A node for {@code member}, the way the menu places one: the node, then its member, which gives it its pins. */
    public static GraphElementModel create(GraphNodeCreationData data, Member member, boolean set) {
        Class<? extends MemberNode<?>> type = member instanceof MemberFunction ? CallFunction.class
                : set ? SetProperty.class : GetProperty.class;
        GraphElementModel created = CustomGraphModelImpl.createNodeFromData(data, type);
        if (created instanceof NodeModel node) {
            GraphAuthoring.setOption(node, MEMBER_OPTION, member.ref());
        }
        return created;
    }

    /**
     * Before a graph is written out, every member node writes down the pins it is drawn with — see
     * {@code SpawnClassPins.mirror} for why a node whose pins come from elsewhere must.
     */
    public static void mirror(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        // a plain copy: the node list keeps a null hole where a deleted node was
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNode<?> memberNode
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
     * A node's pins by id and type — what {@link #mirror} writes and a node whose member is gone draws.
     * One line per pin, tab between the fields, so no type id can be mistaken for a separator.
     */
    record Shape(boolean exec, @Nullable TypeHandle target, List<Pin> inputs, List<Pin> outputs) {

        record Pin(String id, TypeHandle type) {
        }

        String write() {
            StringBuilder out = new StringBuilder();
            if (exec) {
                out.append("exec\n");
            }
            if (target != null) {
                out.append("target\t").append(target.getIdentification()).append('\n');
            }
            for (Pin pin : inputs) {
                out.append("in\t").append(pin.id()).append('\t').append(pin.type().getIdentification()).append('\n');
            }
            for (Pin pin : outputs) {
                out.append("out\t").append(pin.id()).append('\t').append(pin.type().getIdentification()).append('\n');
            }
            return out.toString();
        }

        /** Whether the node has a pin, either way, of this id. */
        boolean has(String id) {
            if (exec && (id.equals(TRIGGER) || id.equals(NEXT)) || target != null && id.equals(ScriptTargets.PORT)) {
                return true;
            }
            return inputs.stream().anyMatch(pin -> pin.id().equals(id))
                    || outputs.stream().anyMatch(pin -> pin.id().equals(id));
        }

        static Shape parse(String text) {
            boolean exec = false;
            TypeHandle target = null;
            List<Pin> inputs = new ArrayList<>();
            List<Pin> outputs = new ArrayList<>();
            for (String line : text.split("\n")) {
                String[] fields = line.split("\t");
                switch (fields[0]) {
                    case "exec" -> exec = true;
                    case "target" -> target = fields.length > 1 ? TypeHandle.create(fields[1]) : null;
                    case "in" -> {
                        if (fields.length > 2) {
                            inputs.add(new Pin(fields[1], TypeHandle.create(fields[2])));
                        }
                    }
                    case "out" -> {
                        if (fields.length > 2) {
                            outputs.add(new Pin(fields[1], TypeHandle.create(fields[2])));
                        }
                    }
                    default -> {
                    }
                }
            }
            return new Shape(exec, target, inputs, outputs);
        }
    }

    /** The pins a node for {@code member} is drawn with — a property's Set node's when {@code set}. */
    static Shape shapeOf(Member member, boolean set) {
        return switch (member) {
            case MemberFunction function -> {
                List<Shape.Pin> inputs = new ArrayList<>();
                for (MemberParam param : function.params()) {
                    inputs.add(new Shape.Pin(param.name(), param.pin().handle()));
                }
                List<Shape.Pin> outputs = function.result() == null ? List.of()
                        : List.of(new Shape.Pin(RESULT, function.result().pin().handle()));
                yield new Shape(!function.pure(), targetPin(function.owner(), function.isStatic()), inputs, outputs);
            }
            case MemberProperty property -> {
                Shape.Pin value = new Shape.Pin(VALUE, property.pin().handle());
                yield set ? new Shape(true, targetPin(property.owner(), false), List.of(value), List.of(value))
                        : new Shape(false, targetPin(property.owner(), false), List.of(), List.of(value));
            }
        };
    }

    // ---- what the three share ----

    /** A node standing for one member. */
    public abstract static class MemberNode<M extends Member> extends AnnotatedNode {

        @Nullable
        private volatile M resolved;
        @Nullable
        private volatile String resolvedRef;

        /** The member the node names, as saved. */
        public String memberRef() {
            return optionValue(MEMBER_OPTION, String.class, "");
        }

        String mirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        /** The member, or null when this build does not have it. Resolved once per name. */
        @Nullable
        public M member() {
            String ref = memberRef();
            if (!ref.equals(resolvedRef)) {
                resolved = ref.isEmpty() ? null : lookUp(ref);
                resolvedRef = ref;
            }
            return resolved;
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
            return Component.translatableWithFallback("es.node.member.missing", "Missing: %s",
                    ref.substring(ref.indexOf('#') + 1));
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(MEMBER_OPTION, TypeHandles.STRING).withDefaultValue("").withoutConfigurator().build();
            ctx.addOption(MIRROR_OPTION, TypeHandles.STRING).withDefaultValue("").withoutConfigurator().build();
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
            }
            if (shape.target() != null) {
                ctx.addInputPort(ScriptTargets.PORT, shape.target())
                        .withDisplayName(Component.translatable("es.node.member.target"))
                        .withoutConfigurator()
                        .build();
            }
            for (Shape.Pin pin : shape.inputs()) {
                IInputPortBuilder<?> port = ctx.addInputPort(pin.id(), pin.type());
                if (!hasEditor(pin.type())) {
                    port.withoutConfigurator();
                }
                port.build();
            }
            for (Shape.Pin pin : shape.outputs()) {
                ctx.addOutputPort(pin.id(), pin.type()).build();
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
            return MemberDocs.describe(this, member.category(), member, targetPin(member.owner(), isStatic(member)));
        }

        protected boolean isStatic(M member) {
            return false;
        }

        /** Says once that a node names a member this build does not have. */
        protected void warnMissing() {
            String ref = memberRef();
            WarnOnce.warn("member-missing:" + ref, "a script names {}, which this build does not have — the node "
                    + "does nothing; re-point it or remove it", ref);
        }
    }

    // ---- building pins ----

    /** The target pin's type for a member of {@code owner}, or null for none. */
    @Nullable
    static TypeHandle targetPin(Class<?> owner, boolean isStatic) {
        return isStatic ? null : MemberTargets.ruleFor(owner).pin(owner);
    }

    private static void execPins(IPortDefinitionContext ctx) {
        ctx.addInputPort(TRIGGER, TypeHandles.EXECUTION_FLOW).withConnectorUI(PortConnectorUI.FLOW).build();
        ctx.addOutputPort(NEXT, TypeHandles.EXECUTION_FLOW).withConnectorUI(PortConnectorUI.FLOW).build();
    }

    /**
     * The target pin, when the member has one. Left unwired it means the script's own — the label says so,
     * as every target pin here does — unless the class has no "own" (a plain value), where it says nothing.
     */
    private static void targetPin(IPortDefinitionContext ctx, Class<?> owner, boolean isStatic) {
        TypeHandle type = targetPin(owner, isStatic);
        if (type == null) {
            return;
        }
        IInputPortBuilder<?> port = ctx.addInputPort(ScriptTargets.PORT, type)
                .withDisplayName(Component.translatable("es.node.member.target"));
        if (MemberTargets.ruleFor(owner).ownWhenUnwired()) {
            port.withConfigurable(OWN_LABEL);
        } else {
            port.withoutConfigurator();
        }
        port.build();
    }

    /** ⚠️ A label, not a control: a target cannot be typed in, but leaving it alone means the script's own. */
    private static final ITypeConfigurable OWN_LABEL = (value, type) -> IConfigurable.create(group ->
            group.addConfigurator(new HeaderConfigurator(Component.translatable("es.node.target.owner"), 0)));

    private static void inputPin(IPortDefinitionContext ctx, String id, Component label, String doc, PinType pin,
                                 @Nullable Object defaultValue, boolean self) {
        IInputPortBuilder<?> port = ctx.addInputPort(id, pin.handle()).withDisplayName(label);
        if (!doc.isEmpty()) {
            port.withTooltips(Tooltips.of(Component.literal(doc)));
        }
        if (self) {
            port.withConfigurable(OWN_LABEL);
        } else if (hasEditor(pin.handle())) {
            if (defaultValue != null) {
                port.withDefaultValue(defaultValue);
            }
        } else {
            port.withoutConfigurator();
        }
        port.build();
    }

    /**
     * Whether a pin of this type has something to type into — an accessor, or an editor of its own. Without
     * one the pin takes a wire and nothing else, as KilaGraph's own field-declared pins decide
     * ({@code NodeMetadata.applyPort}).
     */
    private static boolean hasEditor(TypeHandle handle) {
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
    }

    /** A {@code @ScriptPin(defaultValue)} as the pin's value, or null when it has none or cannot be read. */
    @Nullable
    static Object defaultOf(MemberParam param) {
        String text = param.defaultValue();
        if (text.isEmpty()) {
            return null;
        }
        Class<?> type = PinTypes.box(param.type());
        try {
            if (type == Boolean.class) {
                return Boolean.parseBoolean(text);
            }
            if (type == Integer.class || type == Short.class || type == Byte.class) {
                return Integer.parseInt(text);
            }
            if (type == Long.class) {
                return Long.parseLong(text);
            }
            if (type == Float.class) {
                return Float.parseFloat(text);
            }
            if (type == Double.class) {
                return Double.parseDouble(text);
            }
            if (type == String.class) {
                return text;
            }
            if (type.isEnum()) {
                return param.pin().java(text);
            }
        } catch (NumberFormatException e) {
            WarnOnce.warn("member-default:" + param.name() + ":" + text, "'{}' is not a {} — {}'s pin starts empty",
                    text, type.getSimpleName(), param.name());
        }
        return null;
    }

    // ---- the three ----

    /**
     * <b>Call Function</b> — one {@code @ScriptCallable} method: its parameters as pins, its result as
     * {@code Return Value}, and a {@code Target} for what it is called on unless it is static. A pure one has
     * no execution pins and is called when its result is read.
     */
    @NodeAttribute(name = "es_call_function", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CallFunction extends MemberNode<MemberFunction> {

        @Override
        @Nullable
        protected MemberFunction lookUp(String ref) {
            return ScriptMembers.function(ref);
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
            targetPin(ctx, function.owner(), function.isStatic());
            for (MemberParam param : function.params()) {
                inputPin(ctx, param.name(), MemberDocs.label(param), param.doc(), param.pin(), defaultOf(param),
                        param.defaultToSelf());
            }
            if (function.result() != null) {
                var port = ctx.addOutputPort(RESULT, function.result().pin().handle())
                        .withDisplayName(MemberDocs.label(function.result()));
                if (!function.result().doc().isEmpty()) {
                    port.withTooltips(Tooltips.of(Component.literal(function.result().doc())));
                }
                port.build();
            }
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberFunction function = member();
            return function == null ? null : shapeOf(function, false);
        }

        @Override
        public boolean isThreadSafe() {
            MemberFunction function = member();
            return function != null && function.threadSafe();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberFunction function = member();
            if (function == null || function.result() == null) {
                return;
            }
            if (!function.pure()) {
                // what the call handed back when it ran, served to every later pull
                UIActions.republish(ctx, RESULT);
                return;
            }
            Object result = MemberCalls.call(function, ctx::getInputRaw, ctx.getNode(), EsScriptEnv.contextOf(ctx),
                    getDisplayName().getString());
            ctx.setOutput(RESULT, resultPin(function, result));
        }

        /**
         * A call that was not made — no target, the wrong side, a throw — hands over its type's default, as
         * Unreal's outputs are when a call on None is skipped: false, not nothing, for a boolean.
         */
        private static Object resultPin(MemberFunction function, @Nullable Object result) {
            Object value = result != null ? result : PinTypes.zero(function.result().type());
            return function.result().pin().pin(value);
        }

        @Override
        public void execute(ExecContext ctx) {
            MemberFunction function = member();
            if (function == null) {
                warnMissing();
                ctx.flow(NEXT);
                return;
            }
            Object result = MemberCalls.call(function, ctx::getInputRaw, ctx.getNode(), EsScriptEnv.contextOf(ctx),
                    getDisplayName().getString());
            if (function.result() != null) {
                // an exec node publishes through node state as well, so a pull after a cache clear — a loop's
                // next iteration — still gets what this run made (KilaGraph CONVENTIONS §10)
                UIActions.produce(ctx, RESULT, resultPin(function, result));
            }
            ctx.flow(NEXT);
        }
    }

    /** <b>Get</b> — one {@code @ScriptProperty}'s value, read when the pin is. */
    @NodeAttribute(name = "es_get_property", group = GROUP, graphTypes = EsScriptGraph.class)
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
            targetPin(ctx, property.owner(), false);
            ctx.addOutputPort(VALUE, property.pin().handle())
                    .withDisplayName(Component.literal(MemberDocs.words(property.name())))
                    .build();
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberProperty property = member();
            return property == null ? null : shapeOf(property, false);
        }

        @Override
        public boolean isThreadSafe() {
            return false;
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MemberProperty property = member();
            if (property == null) {
                return;
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String title = getDisplayName().getString();
            List<Object> targets = MemberCalls.targets(property.owner(), false, ctx::getInputRaw, ctx.getNode(),
                    context, title);
            Object value = targets.isEmpty() ? null : MemberCalls.read(property, targets.getFirst(), title);
            ctx.setOutput(VALUE, property.pin().pin(value != null ? value : PinTypes.zero(property.type())));
        }
    }

    /**
     * <b>Set</b> — one writable {@code @ScriptProperty}, through its setter when it has one; hands back the
     * value it holds afterwards, which is what Unreal's Set node does, and which shows a setter's clamp.
     */
    @NodeAttribute(name = "es_set_property", group = GROUP, graphTypes = EsScriptGraph.class)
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
            targetPin(ctx, property.owner(), false);
            Component label = Component.literal(MemberDocs.words(property.name()));
            inputPin(ctx, VALUE, label, MemberDocs.summary(property.doc()), property.pin(), null, false);
            ctx.addOutputPort(VALUE, property.pin().handle()).withDisplayName(label).build();
        }

        @Override
        @Nullable
        protected Shape liveShape() {
            MemberProperty property = member();
            return property == null ? null : shapeOf(property, true);
        }

        @Override
        public boolean isThreadSafe() {
            return false;
        }

        @Override
        public void evaluate(EvalContext ctx) {
            UIActions.republish(ctx, VALUE);
        }

        @Override
        public void execute(ExecContext ctx) {
            MemberProperty property = member();
            if (property == null || property.readOnly()) {
                if (property == null) {
                    warnMissing();
                }
                ctx.flow(NEXT);
                return;
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String title = getDisplayName().getString();
            Object value = property.pin().java(ctx.getInputRaw(VALUE));
            if (value == null) {
                value = PinTypes.zero(property.type());
            }
            Object after = null;
            for (Object target : MemberCalls.targets(property.owner(), false, ctx::getInputRaw, ctx.getNode(),
                    context, title)) {
                MemberCalls.write(property, target, value, title);
                after = MemberCalls.read(property, target, title);
            }
            UIActions.produce(ctx, VALUE, property.pin().pin(after != null ? after : PinTypes.zero(property.type())));
            ctx.flow(NEXT);
        }
    }
}
