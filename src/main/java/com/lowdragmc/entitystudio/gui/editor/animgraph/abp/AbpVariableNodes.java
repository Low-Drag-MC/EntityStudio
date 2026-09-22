package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Spawning a getter node for a blueprint variable — the payload behind "drag a variable into the
 * graph" (design doc 14 §2.4). There are only two getter nodes so the wire type stays honest:
 * the Float variant covers FLOAT/INT, the Bool variant covers BOOL.
 */
public final class AbpVariableNodes {

    /** Drag payload carried from the outliner to a graph canvas. */
    public record DraggingAbpVariable(VariableDeclarationModelBase variable) {
    }

    private AbpVariableNodes() {
    }

    public static Class<? extends Node> getterFor(VarType type) {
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
     * Creates the variable's getter at {@code position} with its {@code var} option prefilled.
     * Like the other structural helpers in this editor (Add State, Add State Machine) this
     * mutates the model outside the undo stack — a known v1 gap.
     *
     * @param eventGraph whether the destination is an Event Graph. It decides two things for a
     *                   {@link VarType#isReference() reference} variable: which node can carry it,
     *                   and whether it may be dropped there at all.
     * @return the node, or {@code null} when there is no getter this variable can have here
     */
    @Nullable
    public static NodeModel create(CustomGraphModelImpl model,
                                   VariableDeclarationModelBase variable, Vector2f position,
                                   boolean eventGraph) {
        VarType type = AnimationBlueprint.typeOf(variable);
        Class<? extends Node> nodeClass;
        if (type.isReference()) {
            // A pose graph and a transition rule both run on ExprProgram, which is a register
            // machine over floats — so there is nothing here that could hold this value. Refusing
            // the drop is the whole difference between an author learning that in one second and
            // learning it from a compile error later: the shape-based fallback below would hand
            // them a Float getter that looks entirely reasonable and reads a different variable's
            // number. Doc 14 §7.4.
            if (!eventGraph) {
                return null;
            }
            nodeClass = EsEventNodes.GetVariable.class;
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
     * Creates a {@code Set} statement for the variable — the other half of what dropping a variable
     * onto an Event Graph offers, exactly as Unreal does it.
     *
     * <p>The Event Graph's node, not the pose graph's: it writes straight into the parameter block
     * rather than into KilaGraph's variable store.
     */
    @Nullable
    public static NodeModel createSetter(CustomGraphModelImpl model,
                                         VariableDeclarationModelBase variable, Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        if (!(CustomGraphModelImpl.createNodeFromData(data, EsEventNodes.SetVariable.class) instanceof NodeModel node)) {
            return null;
        }
        AnimEditorNode.writeOption(node, "var", variable.getName());
        return node;
    }
}
