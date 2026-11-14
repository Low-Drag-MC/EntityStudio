package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Spawning a getter (or, in an Event Graph, a setter) node for a blueprint variable — the payload behind "drag a
 * variable into the graph" (design doc 14 §2.4). The getter is picked by the variable's shape so the wire type stays
 * honest: see {@link #getterFor}.
 */
public final class AbpVariableNodes {

    /** Drag payload carried from the outliner to a graph canvas. */
    public record DraggingAbpVariable(VariableDeclarationModelBase variable) {}

    private AbpVariableNodes() {}

    public static Class<? extends Node> getterFor(VarType type) {
        // a reference has no width to go by — its pin is minted from the type it was declared with
        if (type.isReference()) {
            return GetVariableEditorNodes.GetRef.class;
        }
        // by shape, not by identity: a type nobody here has heard of still gets a usable getter
        if (type.width() == 3) {
            return GetVariableEditorNodes.GetVector.class;
        }
        if (type.widget() == VarType.Widget.BOOLEAN) {
            return GetVariableEditorNodes.GetBool.class;
        }
        return GetVariableEditorNodes.GetFloat.class;
    }

    /**
     * Creates the variable's getter at {@code position} with its {@code var} option prefilled. Like the other
     * structural helpers in this editor (Add State, Add State Machine) this mutates the model outside the undo stack —
     * a known gap.
     *
     * @param eventGraph whether the destination is an Event Graph, which decides which node carries a
     *                   {@link VarType#isReference() reference} variable
     * @return the node, or {@code null} when it could not be created
     */
    @Nullable
    public static NodeModel create(
            CustomGraphModelImpl model, VariableDeclarationModelBase variable, Vector2f position, boolean eventGraph) {
        VarType type = AnimationBlueprint.typeOf(variable);
        Class<? extends Node> nodeClass;
        if (type.isReference()) {
            // A pose graph accepts it too. It used to refuse silently, because ExprProgram is a register
            // machine over floats; since the instance has a reference lane and a node setting can be
            // promoted to an asset-typed port, there is somewhere to keep the value and something to plug
            // it into. Doc 14 §7.4, revisited by doc 39 §8.
            nodeClass = eventGraph ? EsEventNodes.GetVariable.class : GetVariableEditorNodes.GetRef.class;
        } else {
            nodeClass = getterFor(type);
        }
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        if (!(CustomGraphModelImpl.createNodeFromData(data, nodeClass) instanceof NodeModel node)) {
            return null;
        }
        AnimEditorNode.writeOption(node, "var", variable.getName());
        return node;
    }

    /**
     * Creates a {@code Set} statement for the variable — the other half of what dropping a variable onto an Event Graph
     * offers, as in Unreal. The Event Graph's own node: it writes straight into the parameter block rather than into
     * KilaGraph's variable store.
     */
    @Nullable
    public static NodeModel createSetter(
            CustomGraphModelImpl model, VariableDeclarationModelBase variable, Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        if (!(CustomGraphModelImpl.createNodeFromData(data, EsEventNodes.SetVariable.class)
                instanceof NodeModel node)) {
            return null;
        }
        AnimEditorNode.writeOption(node, "var", variable.getName());
        return node;
    }
}
