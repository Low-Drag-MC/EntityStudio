package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The v1a expression node set (design doc 06 §5.13) — shared between value-pin islands in
 * ANIMGRAPH graphs and transition-rule graphs. Constants live on unconnected pins (no
 * dedicated constant node). All of these compile to ExprProgram ops.
 */
public final class ExprEditorNodes {

    private ExprEditorNodes() {}

    /** Two same-typed inputs {@code a}/{@code b}, one output {@code out}. */
    abstract static class Binary extends AnimEditorNode {
        private final TypeHandle inType;
        private final TypeHandle outType;
        private final float defaultValue;

        Binary(TypeHandle inType, TypeHandle outType, float defaultValue) {
            this.inType = inType;
            this.outType = outType;
            this.defaultValue = defaultValue;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            Object def = inType.equals(TypeHandles.BOOL)
                    ? Boolean.valueOf(defaultValue > 0.5f)
                    : Float.valueOf(defaultValue);
            context.addInputPort("a", inType)
                    .withDisplayName(Component.literal("A"))
                    .withDefaultValue(def)
                    .build();
            context.addInputPort("b", inType)
                    .withDisplayName(Component.literal("B"))
                    .withDefaultValue(def)
                    .build();
            context.addOutputPort("out", outType)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.add",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Add extends Binary {
        public Add() {
            super(TypeHandles.FLOAT, TypeHandles.FLOAT, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.add";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.sub",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Sub extends Binary {
        public Sub() {
            super(TypeHandles.FLOAT, TypeHandles.FLOAT, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.sub";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.mul",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Mul extends Binary {
        public Mul() {
            super(TypeHandles.FLOAT, TypeHandles.FLOAT, 1f);
        }

        @Override
        public String irTypeId() {
            return "expr.mul";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.gt",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Gt extends Binary {
        public Gt() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.gt";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.lt",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Lt extends Binary {
        public Lt() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.lt";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.ge",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Ge extends Binary {
        public Ge() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.ge";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.le",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Le extends Binary {
        public Le() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.le";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.eq",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Eq extends Binary {
        public Eq() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.eq";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.ne",
            group = "compare",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Ne extends Binary {
        public Ne() {
            super(TypeHandles.FLOAT, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.ne";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.and",
            group = "logic",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class And extends Binary {
        public And() {
            super(TypeHandles.BOOL, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.and";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.or",
            group = "logic",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Or extends Binary {
        public Or() {
            super(TypeHandles.BOOL, TypeHandles.BOOL, 0f);
        }

        @Override
        public String irTypeId() {
            return "expr.or";
        }
    }

    @NodeAttribute(
            name = "es.node.expr.not",
            group = "logic",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Not extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "expr.not";
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(false)
                    .build();
            context.addOutputPort("out", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.clamp",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Clamp extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "expr.clamp";
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("value", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("min", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.min"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("max", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.max"))
                    .withDefaultValue(1f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.select",
            group = "logic",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Select extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "expr.select";
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("cond", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.cond"))
                    .withDefaultValue(false)
                    .build();
            context.addInputPort("true", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.true"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("false", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.false"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.sqrt",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Sqrt extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_SQRT;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.abs",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Abs extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_ABS;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.sin",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Sin extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_SIN;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.cos",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Cos extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_COS;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.wrap_degrees",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class WrapDegrees extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_WRAP_DEGREES;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.in"))
                    .withDefaultValue(0f)
                    .build();
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.out"))
                    .build();
        }
    }

    @NodeAttribute(
            name = "es.node.expr.div",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Div extends Binary {
        public Div() {
            super(TypeHandles.FLOAT, TypeHandles.FLOAT, 1f);
        }

        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_DIV;
        }
    }

    /** {@code atan2(y, x)} in degrees — a 2D direction's heading. */
    @NodeAttribute(
            name = "es.node.expr.atan2",
            group = "math",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class Atan2 extends Binary {
        public Atan2() {
            super(TypeHandles.FLOAT, TypeHandles.FLOAT, 0f);
        }

        @Override
        public String irTypeId() {
            return com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds.EXPR_ATAN2;
        }
    }
}
