package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The pose this layer's caller passed in (Unreal's {@code Input Pose}) — the "input Pose →" half
 * of what makes a layer a function rather than just another graph.
 *
 * <p>Only offered inside an {@link AnimLayerGraph} and the graphs nested in it (a state machine's
 * states); see that class for why the restriction is on the node library rather than on the compiler
 * alone.
 *
 * <p>The input is chosen by name and resolved to a position when the graph is translated.
 * Names are what an author sees on both ends of the call, and renaming one rewrites the nodes that
 * reference it (the same treatment a variable rename gets).
 */
@NodeAttribute(name = "es.node.layer_input_pose", group = "pose", graphTypes = AnimLayerGraph.class)
public class LayerInputPoseEditorNode extends AnimEditorNode {

    public static final String OPTION_INPUT = "input";

    @Override
    public String irTypeId() {
        return "anim.layer_input_pose";
    }

    /**
     * The option is a dropdown over the layer's declared inputs, resolved every time the row is
     * built so an input added after this node was placed is immediately selectable.
     */
    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption(OPTION_INPUT, TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.node.option.input"))
                .withConfigurable((value, type) -> ChoiceOptions.build(value, () -> {
                    AbpLayer layer = layer();
                    return layer == null ? List.<String>of() : List.copyOf(layer.inputs());
                }))
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.literal(inputName()))
                .build();
    }

    /** The declared input this node reads, falling back to the layer's first. */
    public String inputName() {
        String chosen = readStringOption(OPTION_INPUT, "");
        if (!chosen.isEmpty()) {
            return chosen;
        }
        AbpLayer layer = layer();
        return layer == null || layer.inputs().isEmpty()
                ? "In Pose"
                : layer.inputs().getFirst();
    }

    /**
     * Position of {@link #inputName()} in the signature.
     *
     * @return {@code -1} when this node names an input the layer no longer declares, which the compiler reports.
     *         Falling back to input 0 would read somebody else's pose under a label naming the input that is gone, a
     *         wrong pose that looks deliberate. Nothing chosen yet, or no layer to resolve against, gives {@code 0}.
     */
    public int inputIndex() {
        AbpLayer layer = layer();
        if (layer == null || layer.inputs().isEmpty()) {
            return 0;
        }
        if (readStringOption(OPTION_INPUT, "").isEmpty()) {
            return 0; // never chosen: the first input is the sane default, and inputName() agrees
        }
        return layer.inputs().indexOf(inputName());
    }

    /**
     * The layer whose body this node sits in, walking out through nested graphs (a state machine
     * inside a layer is still inside that layer).
     */
    @Nullable
    public AbpLayer layer() {
        var model = getNodeModel();
        var graphModel = model == null ? null : model.getGraphModel();
        while (graphModel != null) {
            if (graphModel instanceof CustomGraphModelImpl custom
                    && custom.getGraph() instanceof AnimLayerGraph layerGraph) {
                AbpLayer layer = layerGraph.layer();
                if (layer != null) {
                    return layer;
                }
            }
            graphModel = graphModel.getParentGraph();
        }
        return null;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("es.node.layer_input_pose");
    }
}
