package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.vertex.VertexAttributeInputNode;
import com.lowdragmc.kilagraph.rendertype.nodes.procedural.CheckerboardNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexPositionBlock;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.CustomBlockNodeModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A shader graph: a {@link RenderTypeGraph} compiled through {@link ESShaderCompiler} over our vertex stages, and a
 * shader a material runs on as it runs on {@code es:lit} (design doc 77 §3.1) — Unreal's Material, a material on it
 * its Material Instance.
 *
 * <p>Vertex format, primitive mode and the vanilla render-type flags are ours, pinned by
 * {@link #normalizeSettings(Settings)}. Blend and culling are the defaults a material may override; the depth test
 * and write are the shader's alone, as every shader's are ({@code ShaderDescription}).
 */
public class ESShaderGraph extends RenderTypeGraph {

    /** ES-specific shader-graph node registry for future ES-only nodes. */
    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shader_graph"), ESShaderGraph.class);

    /** KilaGraph nodes that bypass ES's vertex factories (rigid/skinned/deformed/instanced). */
    private static final Set<Class<? extends Node>> EXCLUDED_NODES =
            Set.of(VertexAttributeInputNode.class, VertexPositionBlock.class);

    public ESShaderGraph() {
        super();
        super.setSettings(normalizeSettings(super.getSettings()));
    }

    public ESShaderGraph(boolean initialize) {
        super(initialize);
        super.setSettings(normalizeSettings(super.getSettings()));
    }

    public static Settings normalizeSettings(Settings s) {
        Settings base = s == null ? Settings.defaults() : s;
        return new Settings(
                VertexFormatPresets.ENTITY,
                Settings.VertexFormatMode.TRIANGLES,
                base.blend(),
                base.depthTest(),
                base.depthWrite(),
                base.cull(),
                Settings.OutputTarget.MAIN,
                false,
                false);
    }

    @Override
    public void setSettings(Settings settings) {
        super.setSettings(normalizeSettings(settings));
    }

    @Override
    public ShaderGraphCompiler createCompiler() {
        return new ESShaderCompiler(this);
    }

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        var nodes = new ArrayList<Class<? extends Node>>();
        for (var node : RenderTypeGraph.NODE_REGISTRY.getNodeClasses()) {
            if (!EXCLUDED_NODES.contains(node)) {
                nodes.add(node);
            }
        }
        nodes.addAll(NODE_REGISTRY.getNodeClasses());
        return nodes;
    }

    /**
     * One variable on the blackboard a material may set.
     *
     * @param color whether it is a colour rather than four numbers — the editor's colour picker
     * @param tip   the variable's description as its author wrote it, then any tooltip set in code; empty for none
     */
    public record ExposedVar(String name, GlslType type, boolean color, String tip) {}

    /** The blackboard's exposed variables, in its order: what a material on this graph may set. */
    public List<ExposedVar> exposedVariables() {
        List<ExposedVar> result = new ArrayList<>();
        for (var decl : graphModel.getGraphVariableModels()) {
            if (decl instanceof VariableDeclarationModelBase vd && vd.getScope() == VariableScope.EXPOSED) {
                String name = vd.getName();
                GlslType glslType = GlslType.of(vd.getDataTypeHandle());
                if (name == null || name.isBlank() || glslType == null) {
                    continue;
                }
                // equals, not ==: a graph read back from its file has handles of its own
                boolean color = TypeHandles.COLOR.equals(vd.getDataTypeHandle())
                        || TypeHandles.HDR_COLOR.equals(vd.getDataTypeHandle());
                result.add(new ExposedVar(name, glslType, color, tipOf(vd.getCustomTooltips())));
            }
        }
        return result;
    }

    private static String tipOf(@Nullable Tooltips tooltips) {
        if (tooltips == null || tooltips.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Component line : tooltips.asList()) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(line.getString());
        }
        return text.toString();
    }

    /** Starter graph: procedural magenta/cyan checkerboard wired to BaseColor (great for quick Iris testing). */
    public static ESShaderGraph createCheckerboardStarter() {
        return new ESShaderGraph() {
            @Override
            protected void initializeDefaultEntityShader() {
                if (!(getVertexStageModel() instanceof ContextNodeModel vertexStage)
                        || !(getFragmentStageModel() instanceof ContextNodeModel fragmentStage)) {
                    return;
                }
                addBlock(vertexStage, new VertexModelPositionBlock());
                NodeModel checker = createNode(CheckerboardNode.class, 0, 0);
                setConst(checker, "colorA", new Vector3f(1.0f, 0.1f, 0.85f));
                setConst(checker, "colorB", new Vector3f(0.0f, 0.95f, 1.0f));
                setConst(checker, "frequency", new Vector2f(8f, 6f));

                NodeModel baseColor = addBlock(fragmentStage, new FragmentBaseColorBlock());
                PortModel out = checker.getOutputsById().get("out");
                PortModel in = baseColor.getInputsById().get("color");
                if (out != null && in != null) {
                    graphModel.createWire(in, out);
                }
            }

            private NodeModel addBlock(ContextNodeModel contextModel, BlockNode userNode) {
                var block = new CustomBlockNodeModelImpl();
                block.setGraphModel(graphModel);
                block.setSpawnFlags(SpawnFlags.DEFAULT);
                block.initCustomNode(userNode);
                block.setContextNodeModel(contextModel);
                block.onCreateNode();
                contextModel.insertBlock(block, -1);
                return block;
            }

            private static void setConst(NodeModel node, String portId, Object value) {
                var constant = node.getInputConstantsById().get(portId);
                if (constant != null) {
                    constant.setValue(value);
                }
            }
        };
    }
}
