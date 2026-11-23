package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * "Drag an animation asset into the graph" — the asset counterpart of {@link
 * com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes}. As in Unreal, dropping on an AnimGraph gives a
 * player node (a clip a Sequence Player, a blend space a Blend Space Player) and dropping on a state machine a whole
 * state.
 *
 * <p>Like the other structural helpers in this editor (Add State, Add State Machine) these mutate the model outside the
 * undo stack — a known gap.
 */
public final class AnimAssetNodes {

    private AnimAssetNodes() {}

    /**
     * Resolves a drag payload to a stored clip reference, or {@code null} when it is not a clip. Tiles that decode a
     * fresh copy carry their path in a {@link DraggedAsset} (the Source Model drawer); a plain resource panel drags the
     * library value itself, which reverse-maps by identity.
     */
    @Nullable
    public static String clipRefOf(@Nullable Object payload) {
        return refOf(payload, Clip.class, ClipResource.INSTANCE);
    }

    /** The same, for a dragged {@code es_blendspace}. */
    @Nullable
    public static String blendSpaceRefOf(@Nullable Object payload) {
        return refOf(payload, BlendSpace.class, BlendSpaceResource.INSTANCE);
    }

    /**
     * The same, for a dragged Control Rig. A rig's value is a tag, as a blueprint's and a script's are, so the class
     * of what is dragged does not say it is a rig: the file's kind does, or the rig library knowing the value.
     */
    @Nullable
    public static String controlRigRefOf(@Nullable Object payload) {
        if (payload instanceof DraggedAsset dragged) {
            // a rig file by its type; a rig registered in Java by being the very entry of the rigs' registered folder
            boolean rig = dragged.path().getResourceName().endsWith("." + ControlRigResource.INSTANCE.getName())
                    || AssetLookup.holdsBuiltin(ControlRigResource.INSTANCE, dragged.path(), dragged.value());
            return rig ? dragged.path().getPathWithType() : null;
        }
        if (payload instanceof CompoundTag tag) {
            var path = ControlRigResource.INSTANCE.getResourceInstance().findResourcePath(tag);
            return path == null ? null : path.getPathWithType();
        }
        return null;
    }

    /** Creates a Control Rig node running {@code rigRef} at {@code position}: the node says the rig's name itself. */
    @Nullable
    public static NodeModel createControlRig(GraphModel model, String rigRef, Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        if (!(CustomGraphModelImpl.createNodeFromData(data, ControlRigEditorNode.class) instanceof NodeModel node)) {
            return null;
        }
        GraphAuthoring.setOption(node, ControlRigEditorNode.OPTION_RIG, rigRef);
        return node;
    }

    @Nullable
    private static <T> String refOf(@Nullable Object payload, Class<T> type, Resource<T> resource) {
        if (payload instanceof DraggedAsset dragged) {
            return type.isInstance(dragged.value()) ? dragged.path().getPathWithType() : null;
        }
        if (type.isInstance(payload)) {
            var path = resource.getResourceInstance().findResourcePath(type.cast(payload));
            return path == null ? null : path.getPathWithType();
        }
        return null;
    }

    /** Creates a Sequence Player playing {@code clipRef} at {@code position}, titled after the clip. */
    @Nullable
    public static NodeModel createSequencePlayer(GraphModel model, String clipRef, Vector2f position) {
        return createPlayer(model, SequencePlayerEditorNode.class, "clip", clipRef, position);
    }

    /** Creates a Blend Space Player referencing {@code blendSpaceRef} — the {@code es_blendspace} drop. */
    @Nullable
    public static NodeModel createBlendSpacePlayer(GraphModel model, String blendSpaceRef, Vector2f position) {
        return createPlayer(model, BlendSpacePlayerEditorNode.class, "blendSpace", blendSpaceRef, position);
    }

    @Nullable
    private static NodeModel createPlayer(
            GraphModel model, Class<? extends Node> nodeClass, String option, String ref, Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        if (!(CustomGraphModelImpl.createNodeFromData(data, nodeClass) instanceof NodeModel node)) {
            return null;
        }
        GraphAuthoring.setOption(node, option, ref);
        String name = AssetLookup.displayName(ref);
        if (!name.isEmpty()) {
            // so a graph full of players reads as the animations it plays, not as rows of "Sequence Player"
            node.setTitle(Component.literal(name));
        }
        return node;
    }

    /**
     * Creates a state whose body already plays {@code ref} — the state machine level's answer to the
     * same drag, since a state machine graph holds no pose nodes of its own.
     *
     * @param blendSpace true when {@code ref} names an {@code es_blendspace} rather than a clip
     */
    @Nullable
    public static AbstractNodeModel createStateForAsset(
            GraphModel model, String ref, Vector2f position, boolean blendSpace) {
        String name = AssetLookup.displayName(ref);
        AnimGraph body = new AnimGraph(true);
        model.addLocalSubgraph(body.graphModel);
        var state = model.createNodeWithType(
                StateNodeModel.class,
                name.isEmpty() ? "State" : name,
                position,
                null,
                node -> node.setLocalSubgraph(body.graphModel),
                SpawnFlags.DEFAULT);
        if (state == null) {
            return null;
        }
        state.defineNode();
        if (!name.isEmpty()) {
            state.setTitle(Component.literal(name));
        }
        // body: player → the fixed Output Pose, what the user would have wired by hand
        NodeModel player = blendSpace
                ? createBlendSpacePlayer(body.graphModel, ref, new Vector2f(40, 0))
                : createSequencePlayer(body.graphModel, ref, new Vector2f(40, 0));
        NodeModel output = findOutputPose(body.graphModel);
        if (player != null && output != null) {
            PortModel pose = port(player, "pose", false);
            PortModel result = port(output, "result", true);
            if (pose != null && result != null) {
                body.graphModel.createWire(result, pose);
            }
        }
        return state;
    }

    @Nullable
    private static NodeModel findOutputPose(GraphModel model) {
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                return nodeModel;
            }
        }
        return null;
    }

    @Nullable
    private static PortModel port(NodeModel node, String portId, boolean input) {
        for (PortModel port : input ? node.getInputsByDisplayOrder() : node.getOutputsByDisplayOrder()) {
            if (portId.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }
}
