package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The body of an animation layer (design doc 06 §5.15): an {@link AnimGraph} that may also read
 * the poses its caller passed in.
 *
 * <p>Its own graph class purely so {@link LayerInputPoseEditorNode} can be offered here and
 * nowhere else. "You cannot pick it" is a stronger rule than "picking it is an error", and the
 * error an Input Pose in the Main Anim Graph would produce ("only available inside an animation
 * layer") is the kind that reads like a limitation rather than a mistake.
 *
 * <p>Everything else is inherited: the same pose nodes, the same connection rules, the same fixed
 * Output Pose, and state machines still dive as local subgraphs.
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
     * Everything an Anim Graph offers, plus the layer-only nodes.
     *
     * <p>Composed rather than re-annotated: {@code GraphNodeRegistry} populates itself from the
     * {@code graphTypes} on each node, so listing this class on all fourteen existing pose nodes
     * would be the alternative — fourteen edits to say "the same as before".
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
     * Drops in an {@code Input Pose} for input 0 if the graph has none — the "→ processing →"
     * half of the shape the layer is for. A layer that genuinely ignores its input can delete it;
     * unlike Output Pose it is not fixed, because a full-body layer overriding everything is a
     * perfectly good layer.
     */
    public void ensureInputPose() {
        if (findTopLevelNode(LayerInputPoseEditorNode.class) != null) {
            return;
        }
        var node = createNode(LayerInputPoseEditorNode.class, -240, 0);
        // Name the input explicitly instead of leaning on the node's "first input" fallback. The
        // fallback keeps the PIN right but leaves the dropdown blank, and — worse — a later rename
        // has no stored value to rewrite, so the node silently stops tracking the input it shows.
        if (node != null && layer != null && !layer.inputs().isEmpty()) {
            AnimEditorNode.writeOption(
                    node, LayerInputPoseEditorNode.OPTION_INPUT, layer.inputs().getFirst());
        }
    }
}
