package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderVariable;
import com.lowdragmc.entitystudio.client.material.shadergraph.GraphShader;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Custom primitive data (design doc 77 §9): a graph's exposed number read from the drawn object's own floats, and the
 * renderer that gives them. What a graph declares and the GLSL it reads them with, that the flag is saved with the
 * graph, and the renderer's half: which index a parameter's name reads, the defaults and the values set over them, and
 * how a value set tick after tick is drawn. That the GLSL links and the objects drawn in one batch differ on the screen
 * is the uitest's ({@code es_custom_primitive_data}).
 *
 * <p>GameTests because a graph is built from LDLib2's node registries, which a JUnit run does not have.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CustomPrimitiveDataGameTest {

    private static final String BATCH = "custom_primitive_data";

    private CustomPrimitiveDataGameTest() {}

    /**
     * An exposed number said to read custom primitive data is a parameter with its index and no uniform, declared
     * whether the graph reads it or not; the program reads it from the row the vertex stage hands the fragment stage,
     * and is told how many texels of it each object carries. A variable not said to is a uniform as before.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVariableReadsTheDrawnObjectsData(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase glow = flagged(exposed(graph, "Glow", TypeHandles.FLOAT, 0.25f), 5);
        VariableDeclarationModelBase tint = flagged(exposed(graph, "Tint", TypeHandles.COLOR, 0xFF336699), 8);
        flagged(exposed(graph, "Spare", RenderTypeGraphTypes.VEC3, new Vector3f(1f, 2f, 3f)), 12);
        VariableDeclarationModelBase plain = exposed(graph, "Plain", TypeHandles.FLOAT, 0.5f);
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, glow));
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, tint));
        wire(graph, addBlock(graph, fragment, FragmentEmissionBlock.class), "color", read(graph, plain));

        GraphShader shader = GraphShader.compile("es_test:cpd", graph);
        assertTrue(helper, "it compiles: " + shader.error(), shader.error() == null);
        ShaderDescription description = shader.description();
        assertEq(
                helper,
                "every exposed one is a parameter, the unread one read from the data too",
                List.of("Glow", "Tint", "Spare", "Plain"),
                description.params().stream().map(MaterialParam::name).toList());
        MaterialParam scalar = description.param("Glow");
        assertEq(helper, "a float reads its index", 5, scalar.primitiveDataIndex());
        assertEq(helper, "at the graph's value", 0.25f, scalar.defaultValue().asFloat(), 1e-6f);
        MaterialParam colour = description.param("Tint");
        assertEq(helper, "a colour is still a colour", MaterialParamType.COLOR, colour.type());
        assertEq(helper, "reading from its index", 8, colour.primitiveDataIndex());
        assertEq(helper, "its red", 0x33 / 255f, colour.defaultValue().floats()[0], 1e-4f);
        MaterialParam spare = description.param("Spare");
        assertEq(helper, "a vector of three", MaterialParamType.VEC3, spare.type());
        assertEq(helper, "with the graph's value", 3f, spare.defaultValue().floats()[2], 1e-6f);
        assertEq(
                helper,
                "one not said to reads the material",
                -1,
                description.param("Plain").primitiveDataIndex());
        assertEq(
                helper,
                "four texels: the floats up to the unread vector's last, 14",
                4,
                description.customPrimitiveDataTexels());

        CompiledShaderGraph compiled = shader.compiled();
        assertTrue(
                helper,
                "no uniform for one read from the data",
                compiled.uniformFields().get("Glow") == null
                        && compiled.uniformFields().get("Tint") == null);
        assertTrue(helper, "a uniform for the other", compiled.uniformFields().get("Plain") != null);
        assertEq(helper, "which the material sets", "kg_Plain", shader.uniformOf("Plain"));
        String fragmentSource = compiled.fragmentSource();
        String vertexSource = compiled.vertexSource();
        assertTrue(
                helper,
                "the fragment stage is told the count and reads the include",
                fragmentSource.contains("#define ES_CUSTOM_DATA_TEXELS 4")
                        && fragmentSource.contains("#define ES_CUSTOM_DATA_FRAGMENT")
                        && fragmentSource.contains("#moj_import <es:es_custom_data.glsl>"));
        assertTrue(
                helper,
                "a float, at its lane of its texel: " + fragmentSource,
                fragmentSource.contains("es_customData(es_customDataRow, 1).y"));
        assertTrue(
                helper,
                "four floats in one texel, as one read",
                fragmentSource.contains("es_customData(es_customDataRow, 2).xyzw"));
        assertTrue(
                helper,
                "nothing reads their uniforms",
                !fragmentSource.contains("kg_Glow") && !fragmentSource.contains("kg_Tint"));
        assertTrue(
                helper,
                "the vertex stage is told the count before its include, and hands down the row: " + vertexSource,
                vertexSource.contains("#define ES_CUSTOM_DATA_TEXELS 4\n#moj_import <es:es_vertex.glsl>")
                        && vertexSource.contains("es_customDataRow = es_customRow();"));
        helper.succeed();
    }

    /** Floats past the 36th read 0, and a vector across two texels reads each of its floats where it is. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVectorPastTheLastFloatReadsZero(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase edge =
                flagged(exposed(graph, "Edge", RenderTypeGraphTypes.VEC4, new Vector4f(1f, 1f, 1f, 1f)), 34);
        VariableDeclarationModelBase across =
                flagged(exposed(graph, "Across", RenderTypeGraphTypes.VEC2, new Vector2f()), 3);
        NodeModel add = addNode(graph, AddNode.class);
        wire(graph, add, "a", read(graph, edge));
        wire(graph, add, "b", read(graph, across));
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", out(add, "out"));

        GraphShader shader = GraphShader.compile("es_test:cpd_edge", graph);
        assertTrue(helper, "it compiles: " + shader.error(), shader.error() == null);
        assertEq(
                helper,
                "nine texels, the most there are",
                9,
                shader.description().customPrimitiveDataTexels());
        String source = shader.compiled().fragmentSource();
        assertTrue(
                helper,
                "the last two floats, then 0: " + source,
                source.contains("vec4(es_customData(es_customDataRow, 8).z, es_customData(es_customDataRow, 8).w,"
                        + " 0.0, 0.0)"));
        assertTrue(
                helper,
                "a texel's last float and the next one's first",
                source.contains("vec2(es_customData(es_customDataRow, 0).w, es_customData(es_customDataRow, 1).x)"));
        helper.succeed();
    }

    /**
     * A script graph's vector, whose name in Java differs from a shader graph's by its class alone, is refused where a
     * graph is built: it has no GLSL, and what read it drew with 0 whatever the object's data held.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptGraphsVectorIsRefused(GameTestHelper helper) {
        assertTrue(helper, "it has no GLSL", GlslType.of(KGTypeHandles.VEC4) == null);
        ESShaderGraph graph = emptyGraph();
        IllegalArgumentException refused = null;
        try {
            exposed(graph, "Tint", KGTypeHandles.VEC4, new Vector4f());
        } catch (IllegalArgumentException e) {
            refused = e;
        }
        assertTrue(
                helper,
                "refused, by the variable's name: " + refused,
                refused != null && refused.getMessage().contains("'Tint'"));
        assertTrue(
                helper,
                "and nothing of it is left on the blackboard",
                graph.exposedVariables().isEmpty()
                        && graph.graphModel.getGraphVariableModels().isEmpty());

        flagged(exposed(graph, "Tint", RenderTypeGraphTypes.VEC4, new Vector4f()), 0);
        assertEq(helper, "a shader graph's own is read", 1, graph.customPrimitiveDataTexels());
        helper.succeed();
    }

    /**
     * Two exposed variables renamed to one name (a rename does not keep names apart): the first says, for both,
     * whether the name reads the data, so the parameter, the texels the shader declares and what the program reads
     * agree. Here the first is the material's, and the second, said to read the data at 8, reads the material too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNamesFirstVariableSaysForEveryOneOfIt(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        exposed(graph, "Mask", TypeHandles.FLOAT, 0.5f);
        VariableDeclarationModelBase second = flagged(exposed(graph, "Mask2", TypeHandles.FLOAT, 0.5f), 8);
        second.setName("Mask");
        VariableDeclarationModelBase paint = flagged(exposed(graph, "Paint", TypeHandles.COLOR, 0xFFFFFFFF), 0);
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, second));
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, paint));

        GraphShader shader = GraphShader.compile("es_test:cpd_renamed", graph);
        assertTrue(helper, "it compiles: " + shader.error(), shader.error() == null);
        ShaderDescription description = shader.description();
        assertEq(
                helper,
                "the name is the material's",
                -1,
                description.param("Mask").primitiveDataIndex());
        assertEq(
                helper,
                "the colour reads the data",
                0,
                description.param("Paint").primitiveDataIndex());
        assertEq(helper, "one texel, the colour's", 1, description.customPrimitiveDataTexels());
        CompiledShaderGraph compiled = shader.compiled();
        String source = compiled.fragmentSource();
        assertTrue(
                helper,
                "the program is told the same: " + source,
                source.contains("#define ES_CUSTOM_DATA_TEXELS 1\n"));
        assertTrue(
                helper,
                "and the second reads the material's uniform",
                compiled.uniformFields().get("Mask") != null && !source.contains("float(0.0)"));
        helper.succeed();
    }

    /** The other way round: a name's first variable reads the data, so a later one of the name does, ticked or not. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLaterVariableOfANameReadsWhereTheFirstDoes(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        ESShaderVariable first = (ESShaderVariable) flagged(exposed(graph, "Mask", TypeHandles.FLOAT, 0.5f), 8);
        ESShaderVariable second = (ESShaderVariable) exposed(graph, "Mask2", TypeHandles.FLOAT, 0.5f);
        second.setName("Mask");
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, second));
        assertEq(helper, "the second, unticked, reads where the first does", 8, graph.primitiveDataIndexOf(second));
        ESShaderVariable glow = (ESShaderVariable) flagged(exposed(graph, "Glow", TypeHandles.FLOAT, 0f), 8);
        assertEq(helper, "and is told whose floats it shares", List.of("Glow"), second.overlapping());
        glow.setCustomPrimitiveData(false);

        GraphShader shader = GraphShader.compile("es_test:cpd_renamed_first", graph);
        assertTrue(helper, "it compiles: " + shader.error(), shader.error() == null);
        assertEq(
                helper,
                "the name reads the data",
                8,
                shader.description().param("Mask").primitiveDataIndex());
        assertEq(
                helper,
                "three texels, to the first's float",
                3,
                shader.description().customPrimitiveDataTexels());
        CompiledShaderGraph compiled = shader.compiled();
        String source = compiled.fragmentSource();
        assertTrue(
                helper,
                "the alpha is the third texel's first float, and no uniform is left for it: " + source,
                source.contains(", 2).x") && compiled.uniformFields().get("Mask") == null);

        first.setCustomPrimitiveData(false);
        assertEq(helper, "the first unticked, neither reads it", -1, graph.primitiveDataIndexOf(second));
        assertTrue(helper, "nor is told of any", second.overlapping().isEmpty());
        helper.succeed();
    }

    /**
     * Ticked as the editor's box does, a variable moves off floats another reads: to the first clear ones within one
     * texel, a vector's one fetch, and only when where it is is not clear; with none clear it stays. And it says whose
     * it shares.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void tickingOneMovesItOffAnothersFloats(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ESShaderVariable paint = (ESShaderVariable) flagged(exposed(graph, "Paint", TypeHandles.COLOR, 0xFFFFFFFF), 0);
        ESShaderVariable glow = (ESShaderVariable) exposed(graph, "Glow", TypeHandles.FLOAT, 0f);
        glow.useCustomPrimitiveData(true);
        assertEq(helper, "a number goes to the first clear float", 4, glow.getPrimitiveDataIndex());
        ESShaderVariable tint = (ESShaderVariable) exposed(graph, "Tint", RenderTypeGraphTypes.VEC4, new Vector4f());
        tint.useCustomPrimitiveData(true);
        assertEq(helper, "four go to the next whole texel, not across two", 8, tint.getPrimitiveDataIndex());
        ESShaderVariable uv = (ESShaderVariable) exposed(graph, "Uv", RenderTypeGraphTypes.VEC2, new Vector2f());
        uv.useCustomPrimitiveData(true);
        assertEq(helper, "two fill what a texel has left", 5, uv.getPrimitiveDataIndex());
        ESShaderVariable lift = (ESShaderVariable) exposed(graph, "Lift", TypeHandles.FLOAT, 0f);
        lift.setPrimitiveDataIndex(20);
        lift.useCustomPrimitiveData(true);
        assertEq(helper, "one where nothing is stays", 20, lift.getPrimitiveDataIndex());
        assertTrue(
                helper,
                "none shares: " + paint.overlapping() + glow.overlapping() + tint.overlapping() + uv.overlapping(),
                paint.overlapping().isEmpty()
                        && glow.overlapping().isEmpty()
                        && tint.overlapping().isEmpty()
                        && uv.overlapping().isEmpty());

        glow.setPrimitiveDataIndex(2);
        assertEq(helper, "moved onto the colour, it says so", List.of("Paint"), glow.overlapping());
        assertEq(helper, "and so does the colour", List.of("Glow"), paint.overlapping());
        glow.useCustomPrimitiveData(false);
        assertTrue(
                helper,
                "unticked, it reads none and the colour shares none",
                glow.overlapping().isEmpty() && paint.overlapping().isEmpty());

        ESShaderGraph full = emptyGraph();
        for (int i = 0; i < 9; i++) {
            flagged(exposed(full, "V" + i, RenderTypeGraphTypes.VEC4, new Vector4f()), i * 4);
        }
        ESShaderVariable late = (ESShaderVariable) exposed(full, "Late", TypeHandles.FLOAT, 0f);
        late.setPrimitiveDataIndex(7);
        late.useCustomPrimitiveData(true);
        assertEq(helper, "with no float clear it stays", 7, late.getPrimitiveDataIndex());
        assertEq(helper, "and says whose it reads", List.of("V1"), late.overlapping());
        helper.succeed();
    }

    /** Read in the vertex stage, it is read where the object is: no row is handed down. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theVertexStageReadsItWhereTheObjectIs(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase offset =
                flagged(exposed(graph, "Offset", RenderTypeGraphTypes.VEC3, new Vector3f()), 0);
        NodeModel position = addNode(graph, PositionNode.class);
        ShaderGraphBuilder.option(position, "space", "object");
        NodeModel add = addNode(graph, AddNode.class);
        wire(graph, add, "a", out(position, "out"));
        wire(graph, add, "b", read(graph, offset));
        wire(
                graph,
                addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                out(add, "out"));

        GraphShader shader = GraphShader.compile("es_test:cpd_vertex", graph);
        assertTrue(helper, "it compiles: " + shader.error(), shader.error() == null);
        CompiledShaderGraph compiled = shader.compiled();
        assertTrue(
                helper,
                "the vertex stage reads its own row: " + compiled.vertexSource(),
                compiled.vertexSource().contains("es_customData(es_customRow(), 0).xyz"));
        assertTrue(helper, "and hands nothing down", !compiled.fragmentSource().contains("es_customDataRow"));
        helper.succeed();
    }

    /**
     * Saved and read back, a variable still says so and where, and the shader built from it declares the same; a
     * variable no longer exposed, or not a number, reads the material.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphSavesWhatItReadsFromTheData(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase tint = flagged(exposed(graph, "Tint", TypeHandles.COLOR, 0xFF336699), 20);
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, tint));
        String id = "es_test:cpd_saved";
        try {
            var saved = ShaderGraphs.register(id, graph);
            var back = (ESShaderGraph) ESShaderGraphResource.INSTANCE.deserializeGraph(saved, null);
            ESShaderVariable variable = back.graphModel.getGraphVariableModels().stream()
                    .filter(ESShaderVariable.class::isInstance)
                    .map(ESShaderVariable.class::cast)
                    .filter(v -> v.getName().equals("Tint"))
                    .findFirst()
                    .orElse(null);
            assertTrue(helper, "it reads back as the graph's own kind of variable", variable != null);
            assertTrue(helper, "still said to", variable.isCustomPrimitiveData());
            assertEq(helper, "at the same index", 20, variable.getPrimitiveDataIndex());
            assertEq(
                    helper,
                    "and the shader declares the same",
                    GraphShader.compile(id, graph).description().params(),
                    GraphShader.compile(id, back).description().params());
        } finally {
            ShaderGraphs.unregister(id);
        }
        ESShaderVariable sampler = (ESShaderVariable) exposed(
                graph, "Mask", RenderTypeGraphTypes.SAMPLER2D, RenderTypeGraphTypes.Sampler2DValue.defaultValue());
        sampler.setCustomPrimitiveData(true);
        assertEq(helper, "a texture cannot be read from there", -1, sampler.readsFrom());
        ((ESShaderVariable) tint).setScope(VariableScope.LOCAL);
        assertEq(helper, "nor one the material does not see", -1, ((ESShaderVariable) tint).readsFrom());
        helper.succeed();
    }

    // ---- the renderer

    private static final String SHADER_A = "estest:cpd_a";
    private static final String SHADER_B = "estest:cpd_b";
    private static final String SHADER_OVERLAY = "estest:cpd_overlay";

    /** Built once: the tests of a batch start together, and a shader registered again must be the same one. */
    @Nullable
    private static List<ShaderDescription> shaders;

    private static void registerShaders() {
        if (shaders == null) {
            shaders = describeShaders();
        }
        shaders.forEach(Shaders::register);
    }

    /**
     * Slot 0's material: a float at 5, a colour at 8, a two-float vector at the last two, and a float the material
     * sets. Slot 1's says its float of the same name is at 20, and the overlay's has one only it reads.
     */
    private static List<ShaderDescription> describeShaders() {
        return List.of(
                new ShaderDescription(
                        SHADER_A,
                        List.of(
                                new MaterialParam(
                                        "Glow",
                                        MaterialParamType.FLOAT,
                                        MaterialValue.scalar(0.25f),
                                        0f,
                                        0f,
                                        null,
                                        "",
                                        5),
                                new MaterialParam(
                                        "Tint",
                                        MaterialParamType.COLOR,
                                        MaterialValue.color(0.2f, 0.4f, 0.6f, 1f),
                                        0f,
                                        0f,
                                        null,
                                        "",
                                        8),
                                new MaterialParam(
                                        "Wind",
                                        MaterialParamType.VEC2,
                                        MaterialValue.vec2(0.5f, 0.75f),
                                        0f,
                                        0f,
                                        null,
                                        "",
                                        34),
                                MaterialParam.scalar("Plain", 0.5f, 0f, 1f)),
                        BuiltinShaders.LIT.defaults()),
                new ShaderDescription(
                        SHADER_B,
                        List.of(new MaterialParam(
                                "Glow", MaterialParamType.FLOAT, MaterialValue.scalar(0.9f), 0f, 0f, null, "", 20)),
                        BuiltinShaders.LIT.defaults()),
                new ShaderDescription(
                        SHADER_OVERLAY,
                        List.of(new MaterialParam(
                                "Flash", MaterialParamType.FLOAT, MaterialValue.scalar(1f), 0f, 0f, null, "", 30)),
                        BuiltinShaders.LIT.defaults()));
    }

    /**
     * A renderer of a two-slot mesh, a material on each and an overlay, from a library of its own. The overlay's
     * material sets its float's value itself.
     */
    private static MeshRendererComponent rendererWithMaterials() {
        ESCommonComponents.register();
        registerShaders();
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.MESH, "two_slots", twoSlots())
                .put(ESAssetKinds.MATERIAL, "a", material("a", SHADER_A))
                .put(ESAssetKinds.MATERIAL, "b", material("b", SHADER_B))
                .put(
                        ESAssetKinds.MATERIAL,
                        "flash",
                        new MaterialData(
                                "flash",
                                SHADER_OVERLAY,
                                Map.of("Flash", MaterialValue.scalar(0.4f)),
                                RenderStateOverrides.NONE))
                .build();
        MeshRendererComponent renderer = new MeshRendererComponent() {
            @Override
            protected ESAssets assets() {
                return library;
            }
        };
        renderer.setMeshName("two_slots");
        renderer.setMaterials(new String[] {"a", "b"});
        renderer.setOverlayMaterials(List.of("flash"), false, 0);
        return renderer;
    }

    /**
     * A parameter's name reads the index the first material with one says, of the kind asked for; set by name, it
     * writes as many floats as the parameter has, and the overlays answer after the slots.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aParametersNameSaysWhereItReads(GameTestHelper helper) {
        MeshRendererComponent renderer = rendererWithMaterials();
        assertEq(helper, "the first slot's answers", 5, renderer.getCustomPrimitiveDataIndexForScalarParameter("Glow"));
        assertEq(helper, "a colour is a vector", 8, renderer.getCustomPrimitiveDataIndexForVectorParameter("Tint"));
        assertEq(helper, "and not a scalar", -1, renderer.getCustomPrimitiveDataIndexForScalarParameter("Tint"));
        assertEq(helper, "a scalar not a vector", -1, renderer.getCustomPrimitiveDataIndexForVectorParameter("Glow"));
        assertEq(helper, "one the material sets", -1, renderer.getCustomPrimitiveDataIndexForScalarParameter("Plain"));
        assertEq(
                helper,
                "one only the overlay has",
                30,
                renderer.getCustomPrimitiveDataIndexForScalarParameter("Flash"));
        assertEq(helper, "one nobody has", -1, renderer.getCustomPrimitiveDataIndexForScalarParameter("Nothing"));
        assertTrue(helper, "nothing set, nothing drawn", renderer.customPrimitiveDataForDraw() == null);

        renderer.setScalarParameterForCustomPrimitiveData("Glow", 0.7f);
        assertFloats(
                helper,
                "by name, at its index, grown with zeros",
                new float[] {0, 0, 0, 0, 0, 0.7f},
                renderer.getCustomPrimitiveData());
        renderer.setVectorParameterForCustomPrimitiveData("Wind", new Vector4f(1f, 2f, 3f, 4f));
        float[] data = renderer.getCustomPrimitiveData();
        assertEq(helper, "a two-float vector writes two, the last two there are", 36, data.length);
        assertEq(helper, "its x", 1f, data[34], 0f);
        assertEq(helper, "its y", 2f, data[35], 0f);
        renderer.setVectorParameterForCustomPrimitiveData("Plain", new Vector4f(9f, 9f, 9f, 9f));
        renderer.setScalarParameterForCustomPrimitiveData("Plain", 9f);
        renderer.setCustomPrimitiveDataFloat(36, 9f);
        renderer.setCustomPrimitiveDataFloat(-1, 9f);
        assertFloats(
                helper,
                "nothing written for a parameter the material sets, or past the ends",
                data,
                renderer.getCustomPrimitiveData());
        renderer.setCustomPrimitiveDataVector4(33, new Vector4f(5f, 6f, 7f, 8f));
        data = renderer.getCustomPrimitiveData();
        assertTrue(
                helper,
                "a vector over the end keeps what fits: " + Arrays.toString(data),
                data.length == 36 && data[33] == 5f && data[34] == 6f && data[35] == 7f);
        renderer.setCustomPrimitiveDataFloatArray(0, List.of(1f, 2f));
        assertTrue(helper, "a list from its index", renderer.getCustomPrimitiveData()[1] == 2f);
        helper.succeed();
    }

    /**
     * Defaults are what the data starts as and goes back to; setting one puts the data back to them. Filled from the
     * materials, they are as long as the last float any of them reads, each parameter's value where it reads (the
     * material's own where it sets one), and keep what was set where none does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void defaultsAreWhatTheDataGoesBackTo(GameTestHelper helper) {
        MeshRendererComponent renderer = rendererWithMaterials();
        renderer.setCustomPrimitiveDataFloat(0, 4f);
        renderer.setDefaultCustomPrimitiveDataFloat(2, 9f);
        assertFloats(helper, "the defaults", new float[] {0, 0, 9f}, renderer.getDefaultCustomPrimitiveData());
        assertFloats(
                helper, "and the data put back to them", new float[] {0, 0, 9f}, renderer.getCustomPrimitiveData());
        renderer.setCustomPrimitiveDataFloat(0, 4f);
        renderer.setDefaultCustomPrimitiveDataFloat(2, 9f);
        assertEq(helper, "a default set to what it was leaves the data", 4f, renderer.getCustomPrimitiveData()[0], 0f);
        renderer.resetCustomPrimitiveData();
        assertEq(helper, "reset puts it back", 0f, renderer.getCustomPrimitiveData()[0], 0f);

        renderer.setScalarParameterForDefaultCustomPrimitiveData("Glow", 3f);
        assertEq(helper, "a default by name", 3f, renderer.getDefaultCustomPrimitiveData()[5], 0f);
        renderer.setupDefaultCustomPrimitiveDataFromMaterials();
        float[] defaults = renderer.getDefaultCustomPrimitiveData();
        assertEq(helper, "as long as the last float read, the vector's at 35", 36, defaults.length);
        assertEq(helper, "kept where nothing reads", 9f, defaults[2], 0f);
        assertEq(helper, "slot 0's float", 0.25f, defaults[5], 0f);
        assertFloats(helper, "its colour", new float[] {0.2f, 0.4f, 0.6f, 1f}, Arrays.copyOfRange(defaults, 8, 12));
        assertEq(helper, "slot 1's float of the same name, where it reads", 0.9f, defaults[20], 0f);
        assertEq(helper, "the overlay material's own value, over its shader's", 0.4f, defaults[30], 0f);
        assertFloats(helper, "the vector", new float[] {0.5f, 0.75f}, Arrays.copyOfRange(defaults, 34, 36));
        assertFloats(helper, "and the data put back to them", defaults, renderer.getCustomPrimitiveData());
        assertTrue(
                helper,
                "drawn with them",
                renderer.customPrimitiveDataForDraw() != null && renderer.customPrimitiveDataForDraw()[20] == 0.9f);
        helper.succeed();
    }

    /** The defaults are saved with the renderer; what was set over them is not. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theDefaultsAreSavedAndTheValuesAreNot(GameTestHelper helper) {
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setDefaultCustomPrimitiveDataVector3(0, new Vector3f(1f, 2f, 3f));
        renderer.setCustomPrimitiveDataFloat(0, 7f);
        MeshRendererComponent reloaded = (MeshRendererComponent) ESComponents.create(renderer.type());
        reloaded.deserialize(renderer.serialize());
        assertFloats(helper, "the defaults", new float[] {1f, 2f, 3f}, reloaded.getDefaultCustomPrimitiveData());
        assertFloats(helper, "the data starts as them", new float[] {1f, 2f, 3f}, reloaded.getCustomPrimitiveData());
        MeshRendererComponent plain = new MeshRendererComponent();
        MeshRendererComponent plainBack = (MeshRendererComponent) ESComponents.create(plain.type());
        plainBack.deserialize(plain.serialize());
        assertTrue(
                helper,
                "none saved, none read back",
                plainBack.getDefaultCustomPrimitiveData().length == 0
                        && plainBack.customPrimitiveDataForDraw() == null);
        helper.succeed();
    }

    /** How far into the tick the frame being drawn is, as the client's timer says. */
    private static float along = 1f;

    /**
     * Set in a tick and the tick before it, a float is drawn between the two as a material parameter is; one set
     * alone shows at once; with the renderer's smoothing off, every one does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aValueSetTickAfterTickIsDrawnBetweenThem(GameTestHelper helper) {
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        FrameTime.install(() -> along);
        try {
            tick(() -> renderer.setCustomPrimitiveDataVector2(0, new Vector2f(0.2f, 1f)));
            assertEq(helper, "the first value shows at once", 0.2f, drawn(renderer, 0, 0f), 1e-6f);
            tick(() -> renderer.setCustomPrimitiveDataVector2(0, new Vector2f(0.6f, 1f)));
            assertEq(helper, "set again a tick later, at the tick's start", 0.2f, drawn(renderer, 0, 0f), 1e-6f);
            assertEq(helper, "half way", 0.4f, drawn(renderer, 0, 0.5f), 1e-6f);
            assertEq(helper, "the one set to what it was holds", 1f, drawn(renderer, 1, 0.5f), 0f);
            assertEq(helper, "the whole tick in, what it set", 0.6f, drawn(renderer, 0, 1f), 0f);
            tick(() -> {});
            assertEq(helper, "the tick after, which sets nothing, holds it", 0.6f, drawn(renderer, 0, 0.5f), 0f);
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 1f));
            assertEq(helper, "set after a tick that left it alone, at once", 1f, drawn(renderer, 0, 0f), 0f);
            renderer.setCustomPrimitiveDataFloat(0, 0.3f);
            assertEq(helper, "set during a frame, that frame draws it", 0.3f, drawn(renderer, 0, 0.5f), 0f);

            renderer.setSmoothParameters(false);
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 0f));
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 1f));
            assertEq(helper, "smoothing off, what the tick set", 1f, drawn(renderer, 0, 0.5f), 0f);
            renderer.setSmoothParameters(true);
            renderer.setDefaultCustomPrimitiveDataFloat(0, 0.8f);
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 0f));
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 0.2f));
            assertEq(helper, "moving again", 0.1f, drawn(renderer, 0, 0.5f), 1e-6f);
            tick(() -> renderer.resetCustomPrimitiveData());
            assertEq(helper, "reset the tick after, the default at once", 0.8f, drawn(renderer, 0, 0.5f), 0f);
            tick(() -> renderer.setCustomPrimitiveDataFloat(0, 0.4f));
            assertEq(helper, "and a set after it starts afresh", 0.4f, drawn(renderer, 0, 0.5f), 0f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
        }
        helper.succeed();
    }

    // ---- fixtures

    private static VariableDeclarationModelBase flagged(VariableDeclarationModelBase variable, int index) {
        ESShaderVariable shaderVariable = (ESShaderVariable) variable;
        shaderVariable.setCustomPrimitiveData(true);
        shaderVariable.setPrimitiveDataIndex(index);
        return variable;
    }

    private static Material material(String name, String shader) {
        return new MaterialData(name, shader, Map.of(), RenderStateOverrides.NONE);
    }

    private static Mesh twoSlots() {
        float[] positions = {0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f};
        SubMesh first = new SubMesh(0, positions, new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        SubMesh second = new SubMesh(1, positions, new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        return new Mesh("two_slots", new String[0], new Matrix4f[0], new SubMesh[] {first, second});
    }

    /** One client tick, as the client's driver brackets it. */
    private static void tick(Runnable sets) {
        FrameTime.beginTick();
        try {
            sets.run();
        } finally {
            FrameTime.endTick();
        }
    }

    private static float drawn(MeshRendererComponent renderer, int index, float at) {
        along = at;
        float[] data = renderer.customPrimitiveDataForDraw();
        return data == null || index >= data.length ? 0f : data[index];
    }

    private static void assertFloats(GameTestHelper helper, String label, float[] expected, float[] actual) {
        boolean near = actual.length == expected.length;
        for (int i = 0; near && i < expected.length; i++) {
            near = Math.abs(actual[i] - expected[i]) < 1e-6f;
        }
        assertTrue(
                helper, label + ": expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual), near);
    }
}
