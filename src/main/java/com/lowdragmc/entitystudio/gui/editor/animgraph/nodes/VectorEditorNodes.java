package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunctions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * Vector maths, and the one node that calls a registered function.
 *
 * <p>None of these are instructions. A vector is three consecutive registers, so the compiler
 * lowers Add and Scale into three scalar ops and Length into a dot plus a square root; and
 * {@link Call} is how the library grows past what lowering can express — a hundred more functions
 * cost zero changes to the machine.
 */
public final class VectorEditorNodes {

    private VectorEditorNodes() {}

    private abstract static class Expr extends AnimEditorNode {}

    @NodeAttribute(
            name = "es.node.vec.make",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Make extends Expr {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_MAKE_VECTOR;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            for (String axis : new String[] {"x", "y", "z"}) {
                context.addInputPort(axis, TypeHandles.FLOAT)
                        .withDisplayName(Component.literal(axis.toUpperCase()))
                        .build();
            }
            context.addOutputPort("out", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }
    }

    /** Three output pins over one value: which component a reader gets is the pin it wires from. */
    @NodeAttribute(
            name = "es.node.vec.break",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Break extends Expr {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_BREAK_VECTOR;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
            for (String axis : new String[] {"x", "y", "z"}) {
                context.addOutputPort(axis, TypeHandles.FLOAT)
                        .withDisplayName(Component.literal(axis.toUpperCase()))
                        .build();
            }
        }
    }

    private abstract static class VectorBinary extends Expr {
        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("a", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.literal("A"))
                    .build();
            context.addInputPort("b", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.literal("B"))
                    .build();
            context.addOutputPort("out", outputType())
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }

        TypeHandle outputType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.add",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Add extends VectorBinary {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_VEC_ADD;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.sub",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Sub extends VectorBinary {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_VEC_SUB;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.dot",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Dot extends VectorBinary {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_DOT;
        }

        @Override
        TypeHandle outputType() {
            return TypeHandles.FLOAT;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.scale",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Scale extends Expr {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_VEC_SCALE;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("vector", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
            context.addInputPort("scale", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.scale"))
                    .withDefaultValue(1f)
                    .build();
            context.addOutputPort("out", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }
    }

    private abstract static class VectorUnary extends Expr {
        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
            context.addOutputPort("out", outputType())
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }

        TypeHandle outputType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.length",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Length extends VectorUnary {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_LENGTH;
        }

        @Override
        TypeHandle outputType() {
            return TypeHandles.FLOAT;
        }
    }

    @NodeAttribute(
            name = "es.node.vec.normalize",
            group = "vector",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Normalize extends VectorUnary {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_NORMALIZE;
        }
    }

    /**
     * Calls a registered {@link NativeFunction}. Its pins come from the function's own signature,
     * so a mod that registers a function gets a working node with no editor code at all.
     */
    @NodeAttribute(
            name = "es.node.call",
            group = "function",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Call extends Expr {
        @Override
        public String irTypeId() {
            return NodeTypeIds.EXPR_CALL;
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("fn", TypeHandles.STRING)
                    .withDefaultValue("")
                    .withDisplayName(Component.translatable("es.node.option.fn"))
                    .withConfigurable(FittedRows.of(
                            (value, type) -> IConfigurable.create(group -> group.addConfigurator(functionPicker(
                                    () -> value.getValue() instanceof String fn ? fn : "", value::setValue)))))
                    .showInInspectorOnly()
                    .build();
        }

        /**
         * Picked from what is registered rather than typed: a name nothing registered compiles to nothing. A name
         * already saved that is no longer registered stays listed, so opening the node does not quietly change it.
         */
        private static SelectorConfigurator<String> functionPicker(Supplier<String> current, Consumer<String> set) {
            List<String> names = new ArrayList<>();
            names.add("");
            NativeFunctions.all().stream().map(NativeFunction::name).sorted().forEach(names::add);
            String saved = current.get();
            if (!names.contains(saved)) {
                names.add(saved);
            }
            return new SelectorConfigurator<>(
                    "", current, set, "", true, names, name -> name.isEmpty() ? "es.node.option.fn.none" : name);
        }

        /** Which function, in the title — the setting that says so is a Details row now. */
        @Override
        public Component getDisplayName() {
            String fn = readStringOption("fn", "");
            return fn.isEmpty() ? super.getDisplayName() : Component.translatable("es.node.call.named", fn);
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("fn");
        }

        /**
         * Ports follow the {@code fn} option, so choosing a different function reshapes the node, as Layered Blend Per
         * Bone's pins follow its layer list.
         *
         * <p>An unknown name gets no pins rather than a guess: the compiler will name it, and a node
         * with invented pins would let an author wire something that can never compile.
         */
        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            refreshTitle();
            NativeFunction function = NativeFunctions.get(readStringOption("fn", ""));
            if (function == null) {
                return;
            }
            int[] widths = function.argWidths();
            for (int i = 0; i < widths.length; i++) {
                context.addInputPort("arg" + i, widths[i] == 3 ? AnimTypeHandles.VECTOR : TypeHandles.FLOAT)
                        .withDisplayName(Component.literal("arg" + i))
                        .build();
            }
            context.addOutputPort("out", function.resultWidth() == 3 ? AnimTypeHandles.VECTOR : TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }
    }
}
