package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.checkerboard;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderCompiler;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.GraphShader;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.compiler.FragmentOutputs;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.SplitNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentRefractionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.TangentNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.RenderEnvironmentSwitchNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneDepthNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.ScreenPositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelNormalBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A shader graph as a shader (design doc 77 §3.1): what a material on it may set, the state it draws with, and the
 * GLSL our draws run. The draw itself is the uitests'; this is the half that needs no GL.
 *
 * <p>GameTests because a graph is built from LDLib2's node registries, which a JUnit run does not have.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ShaderGraphGameTest {

    private static final String BATCH = "shader_graph";

    private static final String ALPHA_CLAMP = "kg_alpha = clamp(kg_alpha, 0.0, 1.0);";

    private ShaderGraphGameTest() {}

    /**
     * The blackboard's exposed variables the graph reads are the shader's parameters, in the blackboard's order, typed
     * as a material's rows edit them, with the graph's defaults and the tooltip its author wrote. One declared and
     * never read is not: it is in no GLSL a material could set.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphDeclaresWhatItExposes(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase intensity = exposed(graph, "Intensity", TypeHandles.FLOAT, 0.25f);
        intensity.setTooltips(Tooltips.of(Component.literal("How strong the glow is")));
        VariableDeclarationModelBase accent = exposed(graph, "Accent", TypeHandles.COLOR, 0xFF336699);
        exposed(graph, "Unread", TypeHandles.FLOAT, 1f);
        VariableDeclarationModelBase mask = exposed(
                graph,
                "Mask",
                RenderTypeGraphTypes.SAMPLER2D,
                RenderTypeGraphTypes.Sampler2DValue.defaultValue().withLocation("minecraft:textures/block/stone.png"));
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, intensity));
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, accent));
        NodeModel sample = addNode(graph, SamplerTexture2DNode.class);
        wire(graph, sample, "sampler", read(graph, mask));
        wire(
                graph,
                addBlock(graph, fragment, FragmentEmissionBlock.class),
                "color",
                sample.getOutputsById().get("color"));

        GraphShader shader = GraphShader.compile("es_test:glow", graph);
        assertTrue(helper, "it compiles", shader.error() == null);
        ShaderDescription description = shader.description();
        assertEq(helper, "under the id it was compiled for", "es_test:glow", description.id());
        assertEq(
                helper,
                "its parameters are the read ones, in the blackboard's order",
                List.of("Intensity", "Accent", "Mask"),
                description.params().stream().map(MaterialParam::name).toList());

        MaterialParam scalar = description.param("Intensity");
        assertEq(helper, "a float is a float", MaterialParamType.FLOAT, scalar.type());
        assertEq(helper, "at the graph's value", 0.25f, scalar.defaultValue().asFloat(), 1e-6f);
        assertEq(helper, "with the author's tooltip", "How strong the glow is", scalar.tip());
        assertTrue(helper, "and no range a material is held to", !(scalar.max() > scalar.min()));

        MaterialParam colour = description.param("Accent");
        assertEq(helper, "a colour variable is a colour", MaterialParamType.COLOR, colour.type());
        float[] rgba = colour.defaultValue().floats();
        assertEq(helper, "red", 0x33 / 255f, rgba[0], 1e-4f);
        assertEq(helper, "green", 0x66 / 255f, rgba[1], 1e-4f);
        assertEq(helper, "blue", 0x99 / 255f, rgba[2], 1e-4f);
        assertEq(helper, "alpha", 1f, rgba[3], 1e-4f);
        assertEq(helper, "no tooltip, no tip", "", colour.tip());

        MaterialParam texture = description.param("Mask");
        assertEq(helper, "a sampler is a texture", MaterialParamType.TEXTURE, texture.type());
        assertTrue(
                helper,
                "bound by default to the graph's texture",
                texture.defaultValue().asTexture().source() instanceof GameTextureSource source
                        && source.location().equals(ResourceLocation.withDefaultNamespace("textures/block/stone.png"))
                        && !source.blur());

        assertEq(
                helper,
                "a parameter reaches the GLSL through the graph's uniform",
                "kg_Intensity",
                shader.uniformOf("Intensity"));
        assertEq(helper, "and a texture through its sampler", "kg_Mask", shader.uniformOf("Mask"));
        assertTrue(helper, "it reads nothing behind it", !shader.samplesScene());
        helper.succeed();
    }

    /**
     * Two exposed variables renamed to one name, which the blackboard allows: still a shader, with one parameter of
     * that name, rather than one that throws wherever a material on it is drawn or edited.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void twoVariablesOfOneNameAreOneParameter(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase first = exposed(graph, "Amount", TypeHandles.FLOAT, 0.25f);
        VariableDeclarationModelBase second = exposed(graph, "Other", TypeHandles.COLOR, 0xFF336699);
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, first));
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, second));
        second.setName("Amount");

        GraphShader shader = GraphShader.compile("es_test:twice", graph);
        assertEq(
                helper,
                "one parameter of that name",
                List.of("Amount"),
                shader.description().params().stream().map(MaterialParam::name).toList());
        helper.succeed();
    }

    /**
     * What only the side of a Render Environment switch for shader packs reads is the material's to set as well, whether
     * a pack could draw here or not: which parameters a material has must not depend on the mods installed. And a graph
     * whose pack side alone reads the object's own space reads it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void bothSidesOfAnEnvironmentSwitchAreTheMaterials(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase vanilla = exposed(graph, "Vanilla", TypeHandles.COLOR, 0xFF336699);
        VariableDeclarationModelBase pack = exposed(graph, "Pack", TypeHandles.FLOAT, 0.5f);
        VariableDeclarationModelBase mask = exposed(
                graph, "PackMask", RenderTypeGraphTypes.SAMPLER2D, RenderTypeGraphTypes.Sampler2DValue.defaultValue());
        exposed(graph, "Unread", TypeHandles.FLOAT, 1f);

        NodeModel normal = addNode(graph, NormalNode.class);
        option(normal, "space", "object");
        NodeModel scaled = addNode(graph, MultiplyNode.class);
        wire(graph, scaled, "a", out(normal, "out"));
        wire(graph, scaled, "b", read(graph, pack));
        NodeModel color = addNode(graph, RenderEnvironmentSwitchNode.class);
        wire(graph, color, "vanilla", read(graph, vanilla));
        wire(graph, color, "shaderPack", out(scaled, "out"));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(color, "out"));

        NodeModel sample = addNode(graph, SamplerTexture2DNode.class);
        wire(graph, sample, "sampler", read(graph, mask));
        NodeModel channels = addNode(graph, SplitNode.class);
        wire(graph, channels, "in", out(sample, "color"));
        NodeModel alpha = addNode(graph, RenderEnvironmentSwitchNode.class);
        wire(graph, alpha, "shaderPack", out(channels, "a"));
        wire(graph, addBlock(graph, fragment(graph), FragmentAlphaBlock.class), "alpha", out(alpha, "out"));

        GraphShader shader = GraphShader.compile("es_test:switched", graph);
        assertTrue(helper, "it compiles", shader.error() == null);
        ShaderDescription description = shader.description();
        assertEq(
                helper,
                "both sides' parameters, in the blackboard's order",
                List.of("Vanilla", "Pack", "PackMask"),
                description.params().stream().map(MaterialParam::name).toList());
        assertEq(
                helper,
                "the pack side's number at the graph's value",
                0.5f,
                description.param("Pack").defaultValue().asFloat(),
                1e-6f);
        assertEq(
                helper,
                "and its texture a texture",
                MaterialParamType.TEXTURE,
                description.param("PackMask").type());
        assertTrue(
                helper,
                "our own program reads neither",
                !shader.compiled().uniformFields().containsKey("Pack")
                        && !shader.compiled().variableSamplers().containsKey("PackMask"));
        assertEq(
                helper,
                "it reads the object's space where a pack can draw it, and nowhere else",
                LDLib2.isIrisLoaded(),
                shader.readsObjectSpace());

        ESShaderGraph plain = emptyGraph();
        assertTrue(
                helper,
                "a graph with neither does not",
                !GraphShader.compile("es_test:plain", plain).readsObjectSpace());
        helper.succeed();
    }

    /**
     * A lit graph's glow drawn over what a pack drew of it is the glow it has for packs: from a program of its own,
     * which only a graph that differs there has.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatIsDrawnOverAPacksSurfaceIsForPacksToo(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(graph.getSettings().withShadingModel(RenderTypeGraph.Settings.ShadingModel.LIT));
        VariableDeclarationModelBase vanilla = exposed(graph, "Vanilla", TypeHandles.COLOR, 0xFF336699);
        VariableDeclarationModelBase pack = exposed(graph, "Pack", TypeHandles.COLOR, 0xFF996633);
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        NodeModel color = addNode(graph, RenderEnvironmentSwitchNode.class);
        wire(graph, color, "vanilla", read(graph, vanilla));
        wire(graph, color, "shaderPack", read(graph, pack));
        NodeModel emission = addBlock(graph, fragment, FragmentEmissionBlock.class);

        GraphShader same = GraphShader.compile("es_test:same", graph);
        assertTrue(helper, "one that is the same for packs has no other", same.besidePack() == null);

        wire(graph, emission, "color", out(color, "out"));
        GraphShader shader = GraphShader.compile("es_test:beside", graph);
        assertTrue(
                helper,
                "the other side has a program where packs can be used",
                (shader.besidePack() != null) == LDLib2.isIrisLoaded());
        CompiledShaderGraph beside = graph.createCompiler().besideShaderPack().compile();
        assertTrue(
                helper,
                "of that side alone",
                beside.uniformFields().containsKey("Pack")
                        && !beside.uniformFields().containsKey("Vanilla"));
        assertTrue(
                helper,
                "which can draw the glow by itself",
                beside.builtinUniforms().containsKey(ESShaderCompiler.EMISSION_MODE));
        assertEq(
                helper,
                "read through the uniform the material sets",
                shader.uniformOf("Pack"),
                beside.uniformFields().get("Pack").name());
        helper.succeed();
    }

    /**
     * A material's cutoff means on a graph what it means on {@code es:lit}: the generated fragment discards below it,
     * through the {@code AlphaCutoff} uniform every shader of ours is given, just before it writes its colour.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphCutsOffWhereAMaterialSays(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase alpha = exposed(graph, "Opacity", TypeHandles.FLOAT, 0.4f);
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", read(graph, alpha));

        CompiledShaderGraph compiled = GraphShader.compile("es_test:cut", graph).compiled();
        assertTrue(helper, "it compiles", compiled != null);
        String fragmentSource = compiled.fragmentSource();
        int discard = fragmentSource.indexOf("if (kg_alpha < " + ESShaderCompiler.ALPHA_CUTOFF + ") discard;");
        int output = fragmentSource.lastIndexOf("fragColor = vec4(kg_baseColor, kg_alpha);");
        int clamp = fragmentSource.indexOf(ALPHA_CLAMP);
        assertTrue(helper, "it discards below the cutoff", discard >= 0);
        assertTrue(helper, "then keeps the alpha in range, before it writes the colour", clamp > discard);
        assertTrue(helper, "which is last", output > clamp);
        assertTrue(
                helper,
                "a pack is handed an alpha in range too",
                surfaceOf(graph).fragmentSource().contains(ALPHA_CLAMP));
        assertTrue(
                helper,
                "from the uniform it declares",
                fragmentSource.contains("uniform float " + ESShaderCompiler.ALPHA_CUTOFF + ";"));
        assertTrue(
                helper,
                "which the program is told to expect",
                compiled.builtinUniforms().containsKey(ESShaderCompiler.ALPHA_CUTOFF));
        assertTrue(
                helper,
                "and which is no parameter of the material's",
                GraphShader.compile("es_test:cut", graph).description().param(ESShaderCompiler.ALPHA_CUTOFF) == null);
        helper.succeed();
    }

    /**
     * What glows on a lit graph can be drawn alone, over what a shader pack drew of the rest, and the rest without it: a
     * switch leaves the lit colour out before the glow is added, or the glow. A graph that nothing lights has no such
     * rest.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLitGraphsGlowCanBeDrawnAlone(GameTestHelper helper) {
        for (var shading : RenderTypeGraph.Settings.ShadingModel.values()) {
            boolean lit = shading == RenderTypeGraph.Settings.ShadingModel.LIT;
            ESShaderGraph graph = emptyGraph();
            graph.setSettings(graph.getSettings().withShadingModel(shading));
            ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
            VariableDeclarationModelBase glow = exposed(graph, "Glow", TypeHandles.COLOR, 0xFF804020);
            wire(graph, addBlock(graph, fragment, FragmentEmissionBlock.class), "color", read(graph, glow));

            CompiledShaderGraph compiled =
                    GraphShader.compile("es_test:glow", graph).compiled();
            assertTrue(helper, shading + " compiles", compiled != null);
            String source = compiled.fragmentSource();
            int alone = source.indexOf("if (" + ESShaderCompiler.EMISSION_MODE + " > 0) kg_baseColor = vec3(0.0);");
            int unlessLeftOut = source.indexOf("if (" + ESShaderCompiler.EMISSION_MODE + " >= 0) {");
            int added = source.indexOf("kg_baseColor += ");
            assertTrue(helper, shading + " adds its glow", added >= 0);
            assertTrue(
                    helper,
                    shading + ": the rest left out before that, if it is lit",
                    lit ? alone >= 0 && alone < unlessLeftOut : alone < 0);
            assertTrue(
                    helper,
                    shading + ": the glow only unless it is left out, if it is lit",
                    lit ? unlessLeftOut < added : unlessLeftOut < 0);
            assertTrue(
                    helper,
                    shading + ": the program is told to expect the switch",
                    compiled.builtinUniforms().containsKey(ESShaderCompiler.EMISSION_MODE) == lit);
        }
        helper.succeed();
    }

    /**
     * The graph's blend and culling are the defaults a material may override, and its depth test and write are the
     * shader's, as a registered shader's description carries them. A blend a material has no mode for takes the
     * nearest one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphsSettingsAreItsRenderState(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.OPAQUE, RenderTypeGraph.Settings.DepthTest.LEQUAL, true, true));
        ShaderDescription opaque = GraphShader.compile("es_test:opaque", graph).description();
        assertEq(helper, "opaque", BlendMode.OPAQUE, opaque.defaults().blend());
        assertTrue(helper, "culled", !opaque.defaults().twoSided());
        assertEq(helper, "depth tested", ShaderDescription.DepthTest.LEQUAL, opaque.depthTest());
        assertTrue(helper, "and written", opaque.depthWrite());

        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.LIGHTNING, RenderTypeGraph.Settings.DepthTest.NONE, false, false));
        ShaderDescription glow =
                GraphShader.compile("es_test:glow_through", graph).description();
        assertEq(helper, "lightning adds", BlendMode.ADDITIVE, glow.defaults().blend());
        assertTrue(helper, "both faces", glow.defaults().twoSided());
        assertEq(helper, "no depth test passes everything", ShaderDescription.DepthTest.ALWAYS, glow.depthTest());
        assertTrue(helper, "and writes none", !glow.depthWrite());

        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.TRANSLUCENT_PREMULTIPLIED_ALPHA,
                RenderTypeGraph.Settings.DepthTest.EQUAL,
                false,
                true));
        ShaderDescription decal = GraphShader.compile("es_test:decal", graph).description();
        assertEq(
                helper,
                "premultiplied is translucent",
                BlendMode.TRANSLUCENT,
                decal.defaults().blend());
        assertEq(helper, "equal stays equal", ShaderDescription.DepthTest.EQUAL, decal.depthTest());
        helper.succeed();
    }

    /**
     * A graph of any blend may read what is behind it, an opaque one too: whatever reads the scene is drawn late, over a
     * copy of the frame, so nothing about its blend leaves it nothing to read (doc 77 §8.7).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anyBlendMayReadTheScene(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        NodeModel screen = addNode(graph, ScreenPositionNode.class);
        NodeModel scene = addNode(graph, SceneColorNode.class);
        wire(graph, scene, "uv", screen.getOutputsById().get("out"));
        wire(
                graph,
                addBlock(graph, fragment, FragmentBaseColorBlock.class),
                "color",
                scene.getOutputsById().get("out"));

        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.OPAQUE, RenderTypeGraph.Settings.DepthTest.LEQUAL, true, true));
        GraphShader opaque = GraphShader.compile("es_test:refract_opaque", graph);
        assertTrue(helper, "an opaque one compiles", opaque.error() == null);
        assertTrue(helper, "and asks for the scene", opaque.samplesScene());
        assertEq(
                helper,
                "and stays opaque",
                BlendMode.OPAQUE,
                opaque.description().defaults().blend());

        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.TRANSLUCENT,
                RenderTypeGraph.Settings.DepthTest.LEQUAL,
                false,
                true));
        GraphShader translucent = GraphShader.compile("es_test:refract", graph);
        assertTrue(helper, "a translucent one compiles", translucent.error() == null);
        assertTrue(helper, "and asks for the scene", translucent.samplesScene());
        assertTrue(
                helper,
                "through our sampler, not KilaGraph's capture",
                translucent.compiled().layout().samplers().contains(ESShaderCompiler.SCENE_COLOR)
                        && !translucent.compiled().fragmentSource().contains("KG_SceneColor"));
        helper.succeed();
    }

    /**
     * A Refraction block is a program of its own: a variable it alone reads is a parameter of the material as any other,
     * read through one uniform by both; and what the surface's program is made of is not its.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatARefractionReadsIsOnTheMaterialToo(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        VariableDeclarationModelBase opacity = exposed(graph, "Opacity", TypeHandles.FLOAT, 0.4f);
        VariableDeclarationModelBase bend = exposed(graph, "Bend", RenderTypeGraphTypes.VEC2, new Vector2f(0.1f, 0f));
        wire(graph, addBlock(graph, fragment(graph), FragmentAlphaBlock.class), "alpha", read(graph, opacity));
        String surface =
                GraphShader.compile("es_test:plain_glass", graph).compiled().fragmentSource();
        assertTrue(
                helper,
                "without the block there is none",
                GraphShader.compile("es_test:plain_glass", graph).refraction() == null);

        wire(graph, addBlock(graph, fragment(graph), FragmentRefractionBlock.class), "offset", read(graph, bend));
        GraphShader shader = GraphShader.compile("es_test:bent_glass", graph);
        assertTrue(helper, "it compiles", shader.error() == null && shader.refraction() != null);
        assertEq(
                helper,
                "what either reads is a parameter, in the blackboard's order",
                List.of("Opacity", "Bend"),
                shader.description().params().stream().map(MaterialParam::name).toList());
        assertEq(
                helper,
                "at the graph's value",
                0.1f,
                shader.description().param("Bend").defaultValue().floats()[0],
                1e-6f);
        assertTrue(
                helper,
                "the refraction reads it by the name the material sets",
                shader.refraction().fragmentSource().contains(shader.uniformOf("Bend")));
        assertEq(
                helper,
                "the surface is drawn as without it",
                surface,
                shader.compiled().fragmentSource());
        helper.succeed();
    }

    /**
     * A refraction may read the depth of what is behind it, which asks for no copy of the picture for the surface; and
     * the object's space, which is then written for the draw. It may not read the picture it is to bend: that says so at
     * the node.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRefractionReadsAnythingButThePicture(GameTestHelper helper) {
        ESShaderGraph byDepth = emptyGraph();
        refractBy(byDepth, out(addNode(byDepth, SceneDepthNode.class), "out"));
        GraphShader depth = GraphShader.compile("es_test:bent_by_depth", byDepth);
        assertTrue(helper, "by the scene's depth it compiles", depth.error() == null);
        assertTrue(
                helper,
                "which it reads",
                depth.refraction() != null && depth.refraction().usesSceneDepth());
        assertTrue(helper, "and the surface does not", !depth.samplesScene());

        ESShaderGraph byObject = emptyGraph();
        NodeModel normal = addNode(byObject, NormalNode.class);
        option(normal, "space", "object");
        refractBy(byObject, first(byObject, out(normal, "out")));
        GraphShader object = GraphShader.compile("es_test:bent_by_object", byObject);
        assertTrue(helper, "by the object's normal it compiles", object.error() == null);
        assertTrue(helper, "and has the object's space written", object.readsObjectSpace());

        ESShaderGraph byPicture = emptyGraph();
        refractBy(byPicture, first(byPicture, out(addNode(byPicture, SceneColorNode.class), "out")));
        GraphShader picture = GraphShader.compile("es_test:bent_by_picture", byPicture);
        assertTrue(
                helper,
                "by the picture it does not, and says why at the node",
                picture.error() != null
                        && picture.error().getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("es.shader_graph.error.node")
                        && contents.getArgs().length == 2
                        && contents.getArgs()[0] instanceof String name
                        && !name.isEmpty()
                        && contents.getArgs()[1] instanceof Component reason
                        && reason.getContents() instanceof TranslatableContents reasonKey
                        && reasonKey.getKey().equals("rendertypegraph.error.refraction_scene_color"));
        helper.succeed();
    }

    /** The editor warns of a refraction only where nothing bends: a graph of ours is drawn with it, unless it is opaque. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRefractionIsWarnedOfOnlyWhereNothingBends(GameTestHelper helper) {
        for (var blend : RenderTypeGraph.Settings.BlendMode.values()) {
            ESShaderGraph graph = emptyGraph();
            graph.setSettings(settings(blend, RenderTypeGraph.Settings.DepthTest.LEQUAL, true, true));
            addBlock(graph, fragment(graph), FragmentRefractionBlock.class);
            assertEq(
                    helper,
                    blend + " warns of",
                    blend == RenderTypeGraph.Settings.BlendMode.OPAQUE
                            ? List.of("rendertypegraph.warn.refraction_opaque")
                            : List.of(),
                    warnings(graph, "rendertypegraph.warn.refraction"));
        }
        helper.succeed();
    }

    /** The editor's checks read a graph's shader pack side too, as a pack draws graphs of ours. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAPackDrawsIsCheckedToo(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(graph.getSettings().withShadingModel(RenderTypeGraph.Settings.ShadingModel.LIT));
        NodeModel mixed = addNode(graph, VertexColorNode.class);
        option(mixed, "mode", VertexColorNode.MODE_MIX_LIGHT);
        NodeModel color = addNode(graph, RenderEnvironmentSwitchNode.class);
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(color, "out"));
        assertEq(helper, "nothing lights itself", List.of(), warnings(graph, "rendertypegraph.warn.lights_twice"));

        wire(graph, color, "shaderPack", out(mixed, "out"));
        assertEq(
                helper,
                "lit once by the graph and once by the pack",
                List.of("rendertypegraph.warn.lights_twice"),
                warnings(graph, "rendertypegraph.warn.lights_twice"));
        helper.succeed();
    }

    /** The keys of the editor's warnings of {@code graph} that start with {@code prefix}. */
    private static List<String> warnings(ESShaderGraph graph, String prefix) {
        GraphLogger log = new GraphLogger();
        graph.onGraphChanged(log);
        return log.getEntries().stream()
                .filter(entry -> entry.message().getContents() instanceof TranslatableContents contents
                        && contents.getKey().startsWith(prefix))
                .map(entry -> ((TranslatableContents) entry.message().getContents()).getKey())
                .toList();
    }

    private static void refractBy(ESShaderGraph graph, PortModel ior) {
        NodeModel refraction = addBlock(graph, fragment(graph), FragmentRefractionBlock.class);
        option(refraction, "mode", FragmentOutputs.REFRACTION_IOR);
        wire(graph, refraction, "ior", ior);
    }

    private static PortModel first(ESShaderGraph graph, PortModel vector) {
        NodeModel channels = addNode(graph, SplitNode.class);
        wire(graph, channels, "in", vector);
        return out(channels, "r");
    }

    /** A node in a stage it cannot run in names the node and the stage it can, as the editor shows it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNodeInTheWrongStageSaysWhichAndWhere(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        NodeModel scene = addNode(graph, SceneColorNode.class);
        wire(
                graph,
                addBlock(graph, (ContextNodeModel) graph.getVertexStageModel(), VertexModelPositionBlock.class),
                "position",
                scene.getOutputsById().get("out"));
        GraphShader shader = GraphShader.compile("es_test:wrong_stage", graph);
        assertTrue(
                helper,
                "it says so, naming the node and the fragment stage",
                shader.error() != null
                        && shader.error().getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("es.shader_graph.error.stage")
                        && contents.getArgs().length == 2
                        && contents.getArgs()[0] instanceof String name
                        && !name.isEmpty()
                        && contents.getArgs()[1] instanceof Component stage
                        && stage.getContents() instanceof TranslatableContents stageKey
                        && stageKey.getKey().equals("es.shader_graph.stage.fragment"));
        helper.succeed();
    }

    /**
     * A graph registered in code is a graph asset: saved as one, read back as one, declaring the same, its variables'
     * descriptions with it. Tooltips set in code are not saved; a description is (doc 77 §8.4).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRegisteredGraphDeclaresWhatItWasBuiltWith(GameTestHelper helper) {
        ESShaderGraph graph = emptyGraph();
        ContextNodeModel fragment = (ContextNodeModel) graph.getFragmentStageModel();
        VariableDeclarationModelBase intensity = exposed(graph, "Intensity", TypeHandles.FLOAT, 0.75f);
        intensity.setDescription("How strong the glow is\n\nzero for none");
        PortModel reading = read(graph, intensity);
        wire(graph, addBlock(graph, fragment, FragmentAlphaBlock.class), "alpha", reading);
        assertEq(
                helper,
                "a node reading it shows it under the name on hover",
                List.of("Intensity", "How strong the glow is", "", "zero for none"),
                reading.getNodeModel().getTitleTooltips().asList().stream()
                        .map(Component::getString)
                        .toList());
        // a colour too: read back, its type handle is a new object, and a colour has to stay a colour
        VariableDeclarationModelBase accent = exposed(graph, "Accent", TypeHandles.COLOR, 0xFF336699);
        wire(graph, addBlock(graph, fragment, FragmentBaseColorBlock.class), "color", read(graph, accent));
        graph.setSettings(settings(
                RenderTypeGraph.Settings.BlendMode.ADDITIVE, RenderTypeGraph.Settings.DepthTest.LEQUAL, false, false));

        String id = "es_test:registered_glow";
        try {
            var saved = ShaderGraphs.register(id, graph);
            var read = ESShaderGraphResource.INSTANCE.deserializeGraph(saved, null);
            assertTrue(helper, "it reads back as a shader graph", read instanceof ESShaderGraph);
            ShaderDescription built = GraphShader.compile(id, graph).description();
            ShaderDescription back =
                    GraphShader.compile(id, (ESShaderGraph) read).description();
            assertEq(helper, "with the same parameters", built.params(), back.params());
            assertEq(
                    helper,
                    "the description is the parameter's tip, line by line",
                    "How strong the glow is\n\nzero for none",
                    back.param("Intensity").tip());
            assertEq(helper, "and the same state", built.defaults(), back.defaults());
            assertEq(helper, "and depth", built.depthWrite(), back.depthWrite());
        } finally {
            ShaderGraphs.unregister(id);
        }
        helper.succeed();
    }

    /**
     * A graph's vertex stage is ours: it fetches the vertex through {@code es_vertex.glsl} and places it with the macro
     * the built-in shaders place theirs with, whether or not a Position block that moves nothing is on the stage. GLSL
     * only promises the same {@code gl_Position} for the same code, and a glint drawn over the graph's pass tests depth
     * EQUAL (doc 77 §3.3).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphPlacesItsVerticesAsOurShadersDo(GameTestHelper helper) {
        List<ESShaderGraph> graphs = List.of(emptyGraph(), checkerboard());
        for (int i = 0; i < graphs.size(); i++) {
            String which = i == 0 ? "with no Position block: " : "with an unwired Position block: ";
            CompiledShaderGraph compiled =
                    GraphShader.compile("es_test:placed", graphs.get(i)).compiled();
            assertTrue(helper, which + "it compiles", compiled != null);
            String vertex = compiled.vertexSource();
            assertTrue(
                    helper, which + "it includes our vertex stage", vertex.contains("#moj_import <es:es_vertex.glsl>"));
            assertTrue(
                    helper,
                    which + "fetches the vertex through it",
                    vertex.contains("ESVertexData es_vd = getESVertexData();"));
            assertTrue(
                    helper,
                    which + "and places it as the built-in shaders do",
                    vertex.contains("gl_Position = es_clipPosition(es_vd.Position);"));
        }
        String stage = shaderSource(helper, "include/es_vertex.glsl");
        assertTrue(
                helper,
                "the stage declares the position invariant and the macro",
                stage.contains("invariant gl_Position;") && stage.contains("#define es_clipPosition(position)"));
        assertTrue(
                helper,
                "with which the built-in shaders place theirs",
                shaderSource(helper, "include/es_vertex_main.glsl")
                        .contains("gl_Position = es_clipPosition(vertex.Position);"));
        for (String core : List.of(
                "es_mesh",
                "es_mesh_instanced",
                "es_skinned",
                "es_skinned_instanced",
                "es_deformed",
                "es_deformed_instanced")) {
            String source = shaderSource(helper, "core/" + core + ".vsh");
            assertTrue(
                    helper,
                    core + " is that main, not one of its own",
                    source.contains("#moj_import <es:es_vertex_main.glsl>") && !source.contains("void main"));
        }
        helper.succeed();
    }

    /**
     * A new graph is lit, so a shader pack lights it: it lights and fogs nothing in its own nodes, which the pack would
     * do over again. One saved unlit comes back as it was saved, given none of a new graph's nodes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNewGraphIsLit(GameTestHelper helper) {
        ESShaderGraph graph = new ESShaderGraph();
        assertTrue(helper, "it is lit", graph.getSettings().isLit());
        GraphShader shader = GraphShader.compile("es_test:new", graph);
        assertTrue(helper, "it compiles", shader.error() == null);
        assertTrue(helper, "and reads no scene", !shader.samplesScene());
        CompiledSurface surface = surfaceOf(graph);
        assertTrue(helper, "a pack takes it", GraphShader.packsDraw(surface));
        for (String own : List.of("FogStart", "FogColor", "minecraft_mix_light", "ColorModulator")) {
            assertTrue(
                    helper,
                    "it leaves " + own + " to what draws it",
                    !surface.vertexSource().contains(own)
                            && !surface.fragmentSource().contains(own));
        }

        ESShaderGraph unlit = emptyGraph();
        RenderTypeGraph read =
                ESShaderGraphResource.INSTANCE.deserializeGraph(ESShaderGraphResource.INSTANCE.serializeGraph(unlit));
        assertTrue(
                helper, "an unlit one is read back unlit", !read.getSettings().isLit());
        assertEq(
                helper,
                "with the nodes it had",
                unlit.graphModel.getNodeModels().size(),
                read.graphModel.getNodeModels().size());

        CompoundTag old = ESShaderGraphResource.INSTANCE.serializeGraph(graph);
        CompoundTag settings = old.getCompound("settings");
        assertTrue(helper, "a graph is saved with its shading model", settings.contains("shadingModel"));
        settings.remove("shadingModel");
        assertTrue(
                helper,
                "one saved before there was any is read back unlit",
                !ESShaderGraphResource.INSTANCE
                        .deserializeGraph(old)
                        .getSettings()
                        .isLit());
        helper.succeed();
    }

    /**
     * Which graphs a shader pack's programs take the surface of (doc 85), to light it and cast its shadow, or for one that
     * is not lit the shadow alone: any that lies on the world as a surface does. One seen through walls, one laid only on
     * what is there, one reading the scene and an unlit one that writes no depth, so casts no shadow, are ours alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whichGraphsAShaderPackDraws(GameTestHelper helper) {
        ESShaderGraph graph = checkerboard();
        for (var blend : List.of(
                RenderTypeGraph.Settings.BlendMode.OPAQUE,
                RenderTypeGraph.Settings.BlendMode.TRANSLUCENT,
                RenderTypeGraph.Settings.BlendMode.ADDITIVE)) {
            for (var shading : RenderTypeGraph.Settings.ShadingModel.values()) {
                boolean lit = shading == RenderTypeGraph.Settings.ShadingModel.LIT;
                String which = shading + " " + blend;
                var lequal = RenderTypeGraph.Settings.DepthTest.LEQUAL;
                graph.setSettings(settings(blend, lequal, true, true).withShadingModel(shading));
                assertTrue(helper, which + " goes to the pack", GraphShader.packsDraw(surfaceOf(graph)));
                graph.setSettings(settings(blend, lequal, false, true).withShadingModel(shading));
                assertEq(
                        helper,
                        which + " writing no depth does when the pack has to light it",
                        lit,
                        GraphShader.packsDraw(surfaceOf(graph)));
                for (var depthTest :
                        List.of(RenderTypeGraph.Settings.DepthTest.NONE, RenderTypeGraph.Settings.DepthTest.EQUAL)) {
                    graph.setSettings(settings(blend, depthTest, true, true).withShadingModel(shading));
                    assertTrue(
                            helper,
                            which + " testing " + depthTest + " stays ours",
                            !GraphShader.packsDraw(surfaceOf(graph)));
                }
            }
        }

        ESShaderGraph refracting = emptyGraph();
        NodeModel scene = addNode(refracting, SceneColorNode.class);
        wire(refracting, scene, "uv", out(addNode(refracting, ScreenPositionNode.class), "out"));
        wire(
                refracting,
                addBlock(refracting, fragment(refracting), FragmentBaseColorBlock.class),
                "color",
                out(scene, "out"));
        assertTrue(helper, "one reading the scene stays ours", !GraphShader.packsDraw(surfaceOf(refracting)));
        helper.succeed();
    }

    /**
     * A graph's world is the world: a normal its vertex stage drives, given in object space, is turned into it by the
     * object's own transform; and the world's tangent frame is not worked out from the draw's matrices, which have none
     * of ours in them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphsWorldSpaceIsTheWorlds(GameTestHelper helper) {
        ESShaderGraph driven = emptyGraph();
        NodeModel object = addNode(driven, NormalNode.class);
        option(object, "space", "object");
        wire(
                driven,
                addBlock(driven, ShaderGraphBuilder.vertexStage(driven), VertexModelNormalBlock.class),
                "normal",
                out(object, "out"));
        NodeModel normal = addNode(driven, NormalNode.class);
        option(normal, "space", "world");
        wire(driven, addBlock(driven, fragment(driven), FragmentBaseColorBlock.class), "color", out(normal, "out"));
        GraphShader shader = GraphShader.compile("es_test:driven", driven);
        assertTrue(helper, "a driven normal compiles", shader.error() == null);
        assertTrue(
                helper,
                "and is turned into the world",
                shader.compiled().vertexSource().contains("esNormalToWorld(mat3(es_vd.ObjectToWorld)"));

        ESShaderGraph framed = emptyGraph();
        NodeModel tangent = addNode(framed, TangentNode.class);
        option(tangent, "space", "world");
        wire(framed, addBlock(framed, fragment(framed), FragmentBaseColorBlock.class), "color", out(tangent, "out"));
        GraphShader frame = GraphShader.compile("es_test:framed", framed);
        assertTrue(helper, "a tangent compiles", frame.error() == null);
        String fragment = frame.compiled().fragmentSource();
        assertTrue(helper, "it follows the mesh uv", fragment.contains("kg_tangentFrameFromUv("));
        assertTrue(helper, "in the world, by no matrix of the draw's", !fragment.contains("ModelViewMat"));
        helper.succeed();
    }

    /** The graph compiled for a shader pack's programs, as {@link GraphShader} does it where Iris is installed. */
    private static CompiledSurface surfaceOf(ESShaderGraph graph) {
        return graph.createCompiler().compileSurface();
    }

    private static String shaderSource(GameTestHelper helper, String name) {
        String path = "/assets/" + EntityStudio.MODID + "/shaders/" + name;
        try (var in = ShaderGraphGameTest.class.getResourceAsStream(path)) {
            assertTrue(helper, path + " is on the classpath", in != null);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
