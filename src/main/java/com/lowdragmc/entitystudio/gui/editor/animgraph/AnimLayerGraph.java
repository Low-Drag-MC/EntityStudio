package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The body of an animation layer (design doc 06 §5.15): an {@link AnimGraph} that may also read the poses its caller
 * passed in.
 *
 * <p>Its own graph class only so {@link LayerInputPoseEditorNode} can be offered here, and in the graphs nested in it
 * ({@link AnimGraph#isInsideLayer}), and nowhere else: "you cannot pick it" is a stronger rule than an error saying an
 * Input Pose in the Main Anim Graph is "only available inside an animation layer", which reads like a limitation rather
 * than a mistake. Everything else is inherited.
 */
public class AnimLayerGraph extends AnimGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "anim_layer_graph"), AnimLayerGraph.class);

    /** The layer this graph is the body of — set by {@link AbpLayer}'s constructor. */
    @Nullable
    private AbpLayer layer;

    public AnimLayerGraph() {
        super();
    }

    public AnimLayerGraph(boolean initialize) {
        super(initialize);
    }

    @Nullable
    public AbpLayer layer() {
        return layer;
    }

    public void attachLayer(AbpLayer layer) {
        this.layer = layer;
    }

    /**
     * Everything an Anim Graph offers, plus the layer-only nodes. Composed rather than re-annotated:
     * {@code GraphNodeRegistry} populates itself from the {@code graphTypes} on each node, so the alternative was
     * listing this class on every pose node.
     */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> nodes = new ArrayList<>(AnimGraph.NODE_REGISTRY.getNodeClasses());
        for (Class<? extends Node> layerNode : NODE_REGISTRY.getNodeClasses()) {
            if (!nodes.contains(layerNode)) {
                nodes.add(layerNode);
            }
        }
        return nodes;
    }

    /**
     * Drops in an {@code Input Pose} for input 0 if the graph has none. Unlike Output Pose it is not fixed: a full-body
     * layer that ignores its input is a good layer, and can delete it.
     */
    public void ensureInputPose() {
        if (findTopLevelNode(LayerInputPoseEditorNode.class) != null) {
            return;
        }
        var node = createNode(LayerInputPoseEditorNode.class, -240, 0);
        // Name the input explicitly rather than lean on the node's "first input" fallback, which leaves
        // the dropdown blank and gives a later rename no stored value to rewrite, so the node would
        // silently stop tracking the input it shows.
        if (node != null && layer != null && !layer.inputs().isEmpty()) {
            AnimEditorNode.writeOption(
                    node, LayerInputPoseEditorNode.OPTION_INPUT, layer.inputs().getFirst());
        }
    }

    /**
     * Wires the Input Pose into an Output Pose nothing feeds yet, so a layer nobody has edited passes its input on
     * rather than the reference pose. The editor's Add Layer does this; a layer built in code is left as it is, since
     * wiring a pose into its Output Pose would then add a second wire beside this one.
     */
    public void passInputThrough() {
        NodeModel input = findTopLevelNode(LayerInputPoseEditorNode.class);
        NodeModel output = findTopLevelNode(OutputPoseEditorNode.class);
        PortModel from = input == null ? null : port(input, "pose", false);
        PortModel to = output == null ? null : port(output, "result", true);
        if (from != null && to != null && !to.isConnected()) {
            graphModel.createWire(to, from);
        }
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
