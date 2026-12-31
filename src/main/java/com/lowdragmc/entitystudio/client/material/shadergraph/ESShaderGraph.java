package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.kilagraph.graph.exec.EvaluationEnvironment;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslFormat;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.SplitNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.vertex.VertexAttributeInputNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexPositionBlock;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.IVariable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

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

    /** The nodes only a graph of ours has, beside {@link RenderTypeGraph#NODE_REGISTRY}. */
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
                        false)
                .withShadingModel(base.shadingModel());
    }

    @Override
    public void setSettings(Settings settings) {
        super.setSettings(normalizeSettings(settings));
    }

    /**
     * What a new graph starts as: a texture times the vertices' own colour, lit, so a shader pack lights it as it
     * lights {@code es:lit}. A graph saved before there was a shading model is unlit, and has its lighting in its nodes.
     *
     * @implNote Unreal's new material is Default Lit too.
     */
    @Override
    protected void initializeDefaultEntityShader() {
        ContextNodeModel vertex = ShaderGraphBuilder.vertexStage(this);
        ContextNodeModel fragment = ShaderGraphBuilder.fragmentStage(this);
        boolean fresh = vertex.getBlocks().isEmpty()
                && fragment.getBlocks().isEmpty()
                && graphModel.getNodeModels().stream().allMatch(node -> node == vertex || node == fragment);
        if (!fresh) {
            // a loaded graph that lost a stage: given an empty one back
            return;
        }
        NodeModel texture = createDefaultTextureSource();
        NodeModel sample = ShaderGraphBuilder.node(this, SamplerTexture2DNode.class, 208, -128);
        NodeModel vertexColor = ShaderGraphBuilder.node(this, VertexColorNode.class, 208, 112);
        vertexColor.setPreviewExpanded(false);
        NodeModel color = ShaderGraphBuilder.node(this, MultiplyNode.class, 384, -128);
        color.setPreviewExpanded(false);
        NodeModel channels = ShaderGraphBuilder.node(this, SplitNode.class, 544, 0);
        ShaderGraphBuilder.wire(this, sample, "sampler", ShaderGraphBuilder.out(texture, "sampler"));
        ShaderGraphBuilder.wire(this, color, "a", ShaderGraphBuilder.out(sample, "color"));
        ShaderGraphBuilder.wire(this, color, "b", ShaderGraphBuilder.out(vertexColor, "out"));
        ShaderGraphBuilder.wire(this, channels, "in", ShaderGraphBuilder.out(color, "out"));

        ShaderGraphBuilder.placeStages(this, 704, -320, -128);
        ShaderGraphBuilder.block(this, vertex, VertexModelPositionBlock.class);
        ShaderGraphBuilder.wire(
                this,
                ShaderGraphBuilder.block(this, fragment, FragmentBaseColorBlock.class),
                "color",
                ShaderGraphBuilder.out(color, "out"));
        ShaderGraphBuilder.wire(
                this,
                ShaderGraphBuilder.block(this, fragment, FragmentAlphaBlock.class),
                "alpha",
                ShaderGraphBuilder.out(channels, "a"));
        setSettings(getSettings().withShadingModel(Settings.ShadingModel.LIT));
    }

    @Override
    public ShaderGraphCompiler createCompiler() {
        return new ESShaderCompiler(this);
    }

    /** So its author is told what a pack leaves out of it. */
    @Override
    public boolean drawnWithShaderPackPrograms() {
        return true;
    }

    /** Ours are: by their own program, over the frame the pack has lit ({@code LatePass}). */
    @Override
    protected boolean drawsSceneReadersUnderShaderPacks() {
        return true;
    }

    @Override
    protected boolean drawsRefraction() {
        return true;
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

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new ESShaderGraphModel(this);
    }

    /**
     * One variable on the blackboard a material may set.
     *
     * @param color whether it is a colour rather than four numbers — the editor's colour picker
     * @param tip   the variable's description as its author wrote it, then any tooltip set in code; empty for none
     * @param primitiveDataIndex where in the drawn object's custom primitive data it is read from, or -1 for a value the
     *                           material sets ({@link ESShaderVariable#readsFrom()})
     * @param primitiveDataDefault for one read from there, its value on the blackboard, which is what filling an
     *                             object's defaults from its materials gives it; empty otherwise
     */
    public record ExposedVar(
            String name,
            GlslType type,
            boolean color,
            String tip,
            int primitiveDataIndex,
            float[] primitiveDataDefault) {

        public boolean usesCustomPrimitiveData() {
            return primitiveDataIndex >= 0;
        }
    }

    /** The blackboard's exposed variables, in its order: what a material on this graph may set. */
    public List<ExposedVar> exposedVariables() {
        List<ExposedVar> result = new ArrayList<>();
        Set<String> named = new HashSet<>();
        for (var decl : graphModel.getGraphVariableModels()) {
            if (decl instanceof VariableDeclarationModelBase vd && listed(vd)) {
                String name = vd.getName();
                GlslType glslType = GlslType.of(vd.getDataTypeHandle());
                // equals, not ==: a graph read back from its file has handles of its own
                boolean color = TypeHandles.COLOR.equals(vd.getDataTypeHandle())
                        || TypeHandles.HDR_COLOR.equals(vd.getDataTypeHandle());
                boolean first = named.add(name);
                int primitiveDataIndex = first && vd instanceof ESShaderVariable variable ? variable.readsFrom() : -1;
                float[] primitiveDataDefault = primitiveDataIndex < 0
                        ? new float[0]
                        : GlslFormat.components(EvaluationEnvironment.defaultValueOf(vd), glslType);
                result.add(new ExposedVar(
                        name,
                        glslType,
                        color,
                        tipOf(vd.getCustomTooltips()),
                        primitiveDataIndex,
                        primitiveDataDefault));
            }
        }
        return result;
    }

    /**
     * Where in the drawn object's custom primitive data {@code variable} is read from, or -1 for a value the material
     * sets. A name's first exposed variable says, for every exposed number of the name, whatever their own tick says,
     * since a material has one parameter of a name: the parameter, the program and the batch then agree on which
     * floats there are (blackboard renames do not keep names apart).
     */
    public int primitiveDataIndexOf(IVariable variable) {
        if (!(variable instanceof ESShaderVariable shaderVariable)
                || shaderVariable.getScope() != VariableScope.EXPOSED
                || !ESShaderVariable.readable(GlslType.of(shaderVariable.getDataTypeHandle()))) {
            return -1;
        }
        for (var decl : graphModel.getGraphVariableModels()) {
            if (decl instanceof VariableDeclarationModelBase vd
                    && listed(vd)
                    && vd.getName().equals(shaderVariable.getName())) {
                return vd instanceof ESShaderVariable first ? first.readsFrom() : -1;
            }
        }
        return -1;
    }

    /**
     * How many four-float texels of custom primitive data its programs read, from every exposed variable read from
     * there whether the graph uses it or not: what its shader declares ({@code ShaderDescription
     * #customPrimitiveDataTexels}), which a batch's instances must carry exactly, the program and the batcher agreeing.
     */
    public int customPrimitiveDataTexels() {
        int floats = 0;
        for (ExposedVar variable : exposedVariables()) {
            if (variable.usesCustomPrimitiveData()) {
                floats = Math.max(
                        floats, variable.primitiveDataIndex() + variable.type().components());
            }
        }
        return (Math.min(floats, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS) + 3) / 4;
    }

    /**
     * The floats of custom primitive data the exposed variables read, one bit each, but for those of {@code name}: what
     * a variable of that name keeps clear of not to share a value with another.
     */
    public long customPrimitiveDataTaken(String name) {
        long taken = 0L;
        for (ExposedVar variable : exposedVariables()) {
            if (variable.usesCustomPrimitiveData() && !variable.name().equals(name)) {
                taken |= ESShaderVariable.floats(
                        variable.primitiveDataIndex(), variable.type().components());
            }
        }
        return taken;
    }

    /** The exposed variables, but those of {@code name}, that read any of {@code floats} (one bit each), in order. */
    public List<String> customPrimitiveDataReaders(String name, long floats) {
        List<String> readers = new ArrayList<>();
        for (ExposedVar variable : exposedVariables()) {
            if (variable.usesCustomPrimitiveData()
                    && !variable.name().equals(name)
                    && (ESShaderVariable.floats(
                                            variable.primitiveDataIndex(),
                                            variable.type().components())
                                    & floats)
                            != 0L) {
                readers.add(variable.name());
            }
        }
        return readers;
    }

    /** An exposed variable with a name and a type GLSL has: one a material may set. */
    private static boolean listed(VariableDeclarationModelBase variable) {
        String name = variable.getName();
        return variable.getScope() == VariableScope.EXPOSED
                && name != null
                && !name.isBlank()
                && GlslType.of(variable.getDataTypeHandle()) != null;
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
}
