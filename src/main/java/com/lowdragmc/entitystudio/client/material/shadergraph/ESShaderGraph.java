package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslFormat;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.vertex.VertexAttributeInputNode;
import com.lowdragmc.kilagraph.rendertype.nodes.procedural.CheckerboardNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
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
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * EntityStudio's shader graph: a {@link RenderTypeGraph} compiled through {@link ESShaderCompiler} for ES's
 * rigid/skinned/deformed (+ instanced) mesh vertex factories (design doc 75).
 *
 * <p>Vertex format, primitive mode ({@code TRIANGLES}), and MC {@code RenderType} output/outline/sort flags are
 * owned by ES and pinned via {@link #normalizeSettings(Settings)}; the real render-state defaults ({@code blend},
 * {@code depthTest}, {@code depthWrite}, {@code cull}) remain authorable on the graph (so live preview matches
 * in-world draws) and may optionally be overridden per {@code ShaderGraphMaterial}.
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

    /** One exposed variable declared on an {@link ESShaderGraph} blackboard, for Material Inspector overrides. */
    public record ExposedVar(String name, GlslType type, float[] defaultComponents) {}

    public List<ExposedVar> exposedVariables() {
        List<ExposedVar> result = new ArrayList<>();
        for (var decl : graphModel.getGraphVariableModels()) {
            if (decl instanceof VariableDeclarationModelBase vd && vd.getScope() == VariableScope.EXPOSED) {
                String name = vd.getName();
                GlslType glslType = GlslType.of(vd.getDataTypeHandle());
                if (name == null || name.isBlank() || glslType == null) {
                    continue;
                }
                Object defVal = com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment.defaultValueOf(vd);
                float[] comps = glslType == GlslType.SAMPLER2D ? new float[0] : GlslFormat.components(defVal, glslType);
                result.add(new ExposedVar(name, glslType, comps != null ? comps : new float[0]));
            }
        }
        return result;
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
