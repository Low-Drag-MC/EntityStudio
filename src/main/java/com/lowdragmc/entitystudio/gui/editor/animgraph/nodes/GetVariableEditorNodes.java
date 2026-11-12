package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Blueprint variable readers. The variable is referenced by name (an option); the compiler
 * resolves it against the Animation Blueprint's variable table and errors on unknown names. Two nodes so
 * the wire type stays honest: Float variant for Float/Int variables, Bool variant for
 * Bool/Trigger (a trigger reads as bool; referencing one inside a transition rule makes the
 * transition consume it, design doc 06 §6.4).
 */
public final class GetVariableEditorNodes {

    private GetVariableEditorNodes() {}

    abstract static class Base extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "var.get";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("var", TypeHandles.STRING)
                    .withDefaultValue("")
                    .withDisplayName(Component.translatable("es.node.option.var"))
                    .showInInspectorOnly()
                    .build();
        }

        /**
         * ⚠️ <b>The variable's name, in the title.</b> The name is a Details row now, and a graph
         * reads six identical boxes without this — Unreal titles a variable getter with the
         * variable for exactly that reason.
         */
        @Override
        public Component getDisplayName() {
            String name = readStringOption("var", "");
            return name.isEmpty() ? super.getDisplayName() : Component.translatable("es.node.get_var.named", name);
        }

        /**
         * The output pin follows the <b>variable</b>, not the node class.
         *
         * <p>This is what makes the type registry reach the graph: a variable of a type nobody here
         * has heard of still produces a pin of the right shape, so it can be wired into the vector
         * nodes — which work on any width. Changing the option re-runs this automatically
         * (LDLib2 re-defines the node), and a wire that stops being legal parks on a conflict
         * marker rather than vanishing.
         *
         * <p>Falls back to the class's historical type when the name resolves to nothing — which is
         * the normal state while a document is still loading.
         */
        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            VarType type = variableType();
            context.addOutputPort("out", type == null ? fallbackType() : EsTypeHandles.forVarType(type))
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
            refreshTitle();
        }

        abstract TypeHandle fallbackType();
    }

    @NodeAttribute(
            name = "es.node.get_var_float",
            group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class GetFloat extends Base {
        @Override
        TypeHandle fallbackType() {
            return TypeHandles.FLOAT;
        }
    }

    @NodeAttribute(
            name = "es.node.get_var_vector",
            group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class GetVector extends Base {
        @Override
        TypeHandle fallbackType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    @NodeAttribute(
            name = "es.node.get_var_bool",
            group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class GetBool extends Base {
        @Override
        TypeHandle fallbackType() {
            return TypeHandles.BOOL;
        }
    }

    /**
     * <b>A reference variable's getter, in a pose graph</b> — design doc 39 §8.
     *
     * <p>⚠️⚠️ Dropping a Clip variable on a pose graph used to do <b>nothing</b> — a silent refusal
     * in {@code AbpVariableNodes.create}, on the grounds that {@code ExprProgram} is a float
     * register machine with nowhere to keep an object. True until the reference lane and the
     * asset-typed pin landed; now there is both somewhere to keep it and something to plug it into.
     *
     * <p>The output pin follows the variable, like every other getter here — which is what makes it
     * connect: it and a pinned Sequence Player's clip port are the same handle.
     */
    @NodeAttribute(
            name = "es.node.get_var_ref",
            group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class})
    public static class GetRef extends Base {
        @Override
        TypeHandle fallbackType() {
            // a reference whose variable has not resolved yet: no pin type anything wires to, which
            // is the honest answer while a document is still loading
            return TypeHandles.UNKNOWN;
        }
    }
}
