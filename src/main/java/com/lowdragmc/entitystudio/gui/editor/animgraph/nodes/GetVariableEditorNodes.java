package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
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

    private GetVariableEditorNodes() {
    }

    static abstract class Base extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "var.get";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("var", TypeHandles.STRING).withDefaultValue("")
                    .withDisplayName(Component.translatable("es.node.option.var"))
                    .showInInspectorOnly().build();
        }

        /**
         * ⚠️ <b>The variable's name, in the title.</b> The name is a Details row now, and a graph
         * reads six identical boxes without this — Unreal titles a variable getter with the
         * variable for exactly that reason.
         */
        @Override
        public Component getDisplayName() {
            String name = readStringOption("var", "");
            return name.isEmpty() ? super.getDisplayName()
                    : Component.translatable("es.node.get_var.named", name);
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

    @NodeAttribute(name = "es.node.get_var_float", group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class GetFloat extends Base {
        @Override
        TypeHandle fallbackType() {
            return TypeHandles.FLOAT;
        }
    }

    @NodeAttribute(name = "es.node.get_var_vector", group = "variable",
            graphTypes = {AnimGraph.class, TransitionRuleGraph.class, MoveGraph.class})
    public static class GetVector extends Base {
        @Override
        TypeHandle fallbackType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    @NodeAttribute(name = "es.node.get_var_bool", group = "variable",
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
     * <p>⚠️⚠️⚠️ This did not exist, and dropping a Clip variable on a pose graph did <b>nothing</b>
     * — a silent refusal in {@code AbpVariableNodes.create} whose stated reason was that a pose
     * graph runs on {@code ExprProgram}, a register machine over floats, with nothing that could
     * hold an object. That was true right up until two things landed: a reference lane on the
     * instance, and a setting an author can promote to an asset-typed port. Now there is both
     * somewhere to keep the value and something to plug it into, so the refusal is just a refusal.
     *
     * <p>The output pin follows the variable like every other getter here, which is what makes it
     * connect: a Clip variable's pin and a pinned Sequence Player's clip port are the same handle,
     * because both ask {@code EsTypeHandles.forVarType} / {@code EsAssetTypeHandles.of} for the
     * asset kind's own.
     */
    @NodeAttribute(name = "es.node.get_var_ref", group = "variable",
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
