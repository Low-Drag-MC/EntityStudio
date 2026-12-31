package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.GraphShader;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The shader graphs EntityStudio ships (doc 77 §8.9), as a material finds them: what each declares and draws with,
 * read back from the form they are registered in, and named in both languages. Their draws are the uitest's
 * ({@code es_builtin_shader_graphs}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class BuiltinShaderGraphsGameTest {

    private static final String BATCH = "shader_graph";

    private BuiltinShaderGraphsGameTest() {}

    /** What one graph should declare and draw with. */
    private record Expected(
            List<String> params,
            BlendMode blend,
            ShaderDescription.DepthTest depthTest,
            boolean depthWrite,
            boolean twoSided) {}

    private static final Map<String, Expected> EXPECTED = Map.of(
            BuiltinShaderGraphs.RIM_LIGHT,
            new Expected(
                    List.of("BaseColor", "Tint", "RimColor", "RimPower"),
                    BlendMode.OPAQUE,
                    ShaderDescription.DepthTest.LEQUAL,
                    true,
                    false),
            BuiltinShaderGraphs.OUTLINE,
            new Expected(
                    List.of("OutlineColor", "OutlineWidth"),
                    BlendMode.OPAQUE,
                    ShaderDescription.DepthTest.LEQUAL,
                    true,
                    true),
            BuiltinShaderGraphs.XRAY,
            new Expected(
                    List.of("RimColor", "Fill", "RimPower"),
                    BlendMode.ADDITIVE,
                    ShaderDescription.DepthTest.ALWAYS,
                    false,
                    false),
            BuiltinShaderGraphs.HOLOGRAM,
            new Expected(
                    List.of("BaseColor", "Tint", "ScanlineDensity", "ScanlineSpeed", "RimPower", "Opacity"),
                    BlendMode.TRANSLUCENT,
                    ShaderDescription.DepthTest.LEQUAL,
                    false,
                    false),
            BuiltinShaderGraphs.DISSOLVE,
            new Expected(
                    List.of("BaseColor", "Tint", "Progress", "EdgeColor", "EdgeWidth", "NoiseScale"),
                    BlendMode.OPAQUE,
                    ShaderDescription.DepthTest.LEQUAL,
                    true,
                    false),
            BuiltinShaderGraphs.ENERGY_SHIELD,
            new Expected(
                    List.of("ShieldColor", "Inflate", "RimPower", "NoiseScale", "Speed"),
                    BlendMode.ADDITIVE,
                    ShaderDescription.DepthTest.LEQUAL,
                    false,
                    false),
            BuiltinShaderGraphs.CLOAK,
            new Expected(
                    List.of("Distortion", "NoiseScale", "Speed", "RimColor", "RimPower"),
                    BlendMode.OPAQUE,
                    ShaderDescription.DepthTest.LEQUAL,
                    true,
                    false),
            BuiltinShaderGraphs.SWEEP,
            new Expected(
                    List.of("BaseColor", "Tint", "SweepColor", "SweepWidth", "SweepSpeed", "SweepInterval"),
                    BlendMode.OPAQUE,
                    ShaderDescription.DepthTest.LEQUAL,
                    true,
                    false));

    /**
     * Each graph, saved as it is registered and read back as a material's draw reads it, compiles, declares its
     * parameters in order, and draws with its state; read back, it declares what it was built with.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void eachDeclaresWhatItIsBuiltFor(GameTestHelper helper) {
        assertEq(
                helper,
                "every one is checked",
                EXPECTED.keySet(),
                BuiltinShaderGraphs.all().keySet());
        for (Map.Entry<String, Supplier<ESShaderGraph>> entry :
                BuiltinShaderGraphs.all().entrySet()) {
            String id = entry.getKey();
            Expected expected = EXPECTED.get(id);
            ESShaderGraph built = entry.getValue().get();
            GraphShader shader = GraphShader.compile(id, readBack(helper, id, built));
            assertTrue(
                    helper,
                    id + " compiles: "
                            + (shader.error() == null ? "" : shader.error().getString()),
                    shader.error() == null && shader.compiled() != null);
            assertTrue(
                    helper,
                    id + " has no stage errors",
                    shader.compiled().stageErrors().isEmpty());
            ShaderDescription description = shader.description();
            assertEq(
                    helper,
                    id + " parameters",
                    expected.params(),
                    description.params().stream().map(MaterialParam::name).toList());
            assertEq(
                    helper,
                    id + " the same as built",
                    GraphShader.compile(id, built).description().params(),
                    description.params());
            assertEq(
                    helper,
                    id + " blend",
                    expected.blend(),
                    description.defaults().blend());
            assertEq(helper, id + " depth test", expected.depthTest(), description.depthTest());
            assertEq(helper, id + " depth write", expected.depthWrite(), description.depthWrite());
            assertEq(
                    helper,
                    id + " two-sided",
                    expected.twoSided(),
                    description.defaults().twoSided());
            assertEq(helper, id + " reads the scene", id.equals(BuiltinShaderGraphs.CLOAK), shader.samplesScene());
        }
        helper.succeed();
    }

    /**
     * The lit ones are lit as our shaders light an entity: the level's light from the lightmap, vanilla's two
     * directional lights; the ones that move their vertices move them in object space, through the object's
     * transform; the two that cut themselves out clip whatever the material's blend. And every stage declares what of
     * vanilla's it reads: an undeclared one compiles, and the program fails only when it is linked.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theyLightMoveAndClipAsOurShadersDo(GameTestHelper helper) {
        for (String id :
                List.of(BuiltinShaderGraphs.RIM_LIGHT, BuiltinShaderGraphs.DISSOLVE, BuiltinShaderGraphs.SWEEP)) {
            CompiledShaderGraph compiled = compiled(helper, id);
            assertTrue(helper, id + " reads the lightmap", compiled.usesLightmap());
            assertTrue(
                    helper,
                    id + " and the directional lights",
                    compiled.fragmentSource().contains("Light0_Direction")
                            && compiled.fragmentSource().contains("Light1_Direction"));
        }
        for (String id : BuiltinShaderGraphs.all().keySet()) {
            CompiledShaderGraph compiled = compiled(helper, id);
            for (String source : List.of(compiled.vertexSource(), compiled.fragmentSource())) {
                for (String name : List.of("Light0_Direction", "Light1_Direction", "Sampler1", "Sampler2")) {
                    assertTrue(
                            helper,
                            id + " declares " + name + " where it reads it",
                            !Pattern.compile("\\b" + name + "\\b")
                                            .matcher(source)
                                            .find()
                                    || Pattern.compile("uniform\\s+\\w+\\s+" + name + "\\s*;")
                                            .matcher(source)
                                            .find());
                }
            }
        }
        for (String id : List.of(BuiltinShaderGraphs.OUTLINE, BuiltinShaderGraphs.ENERGY_SHIELD)) {
            String vertex = compiled(helper, id).vertexSource();
            assertTrue(
                    helper,
                    id + " places its moved position through the object's transform",
                    vertex.contains("gl_Position = es_clipPosition((es_vd.ObjectToWorld * vec4("));
        }
        for (String id : BuiltinShaderGraphs.all().keySet()) {
            String vertex = compiled(helper, id).vertexSource();
            boolean pushesOut = id.equals(BuiltinShaderGraphs.OUTLINE) || id.equals(BuiltinShaderGraphs.ENERGY_SHIELD);
            assertEq(helper, id + " reads the hull's normal", pushesOut, vertex.contains("es_vd.ObjectHullNormal"));
            int asked = vertex.indexOf("#define ES_HULL_NORMAL\n");
            assertEq(
                    helper,
                    id + " has the vertex stage work it out, only then",
                    pushesOut,
                    asked >= 0 && asked < vertex.indexOf("#moj_import <es:es_vertex.glsl>"));
        }
        for (String id : List.of(BuiltinShaderGraphs.OUTLINE, BuiltinShaderGraphs.DISSOLVE)) {
            String fragment = compiled(helper, id).fragmentSource();
            assertEq(
                    helper,
                    id + " clips by itself, and by the material's cutoff",
                    2,
                    fragment.split("\\) discard;", -1).length - 1);
        }
        String unmoved = compiled(helper, BuiltinShaderGraphs.RIM_LIGHT).vertexSource();
        assertTrue(
                helper,
                "one that moves nothing is placed as the built-in shaders place theirs",
                unmoved.contains("gl_Position = es_clipPosition(es_vd.Position);"));
        helper.succeed();
    }

    /** Each one's name and description, and every parameter's label and tip, in English and Chinese. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void eachIsNamedInBothLanguages(GameTestHelper helper) {
        for (String lang : List.of("en_us", "zh_cn")) {
            JsonObject keys = lang(helper, lang);
            for (Map.Entry<String, Supplier<ESShaderGraph>> entry :
                    BuiltinShaderGraphs.all().entrySet()) {
                String name = "es.registered." + entry.getKey().replace(':', '.');
                assertTrue(helper, lang + " names " + name, keys.has(name) && keys.has(name + ".desc"));
                for (ESShaderGraph.ExposedVar variable : entry.getValue().get().exposedVariables()) {
                    String label = "es.material.param." + variable.name();
                    assertTrue(helper, lang + " labels " + label, keys.has(label) && keys.has(label + ".tip"));
                }
            }
        }
        helper.succeed();
    }

    private static ESShaderGraph readBack(GameTestHelper helper, String id, ESShaderGraph graph) {
        var read = ESShaderGraphResource.INSTANCE.deserializeGraph(
                ESShaderGraphResource.INSTANCE.serializeGraph(graph), null);
        assertTrue(helper, id + " reads back as a shader graph", read instanceof ESShaderGraph);
        return (ESShaderGraph) read;
    }

    /**
     * The ones that read their object's own space say so, and are drawn on their own rather than merged into a static
     * batch, where the object is the tree's root (doc 86): the two that push their surface out along the object's
     * normals, and the sweep, which runs along the object's position; none of the rest, a rim of light reading the
     * world's among them, is kept from a merge.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theOnesReadingTheirObjectsSpaceSaySo(GameTestHelper helper) {
        Set<String> reading = new TreeSet<>();
        for (String id : BuiltinShaderGraphs.all().keySet()) {
            boolean reads = GraphShader.compile(
                            id,
                            readBack(
                                    helper,
                                    id,
                                    BuiltinShaderGraphs.all().get(id).get()))
                    .readsObjectSpace();
            if (reads) {
                reading.add(id);
            }
        }
        assertTrue(
                helper,
                "the rim of light is among the graphs checked",
                BuiltinShaderGraphs.all().containsKey(BuiltinShaderGraphs.RIM_LIGHT));
        assertEq(
                helper,
                "the built-in graphs reading their object's space",
                Set.of(BuiltinShaderGraphs.OUTLINE, BuiltinShaderGraphs.ENERGY_SHIELD, BuiltinShaderGraphs.SWEEP),
                reading);
        helper.succeed();
    }

    private static CompiledShaderGraph compiled(GameTestHelper helper, String id) {
        GraphShader shader = GraphShader.compile(
                id, readBack(helper, id, BuiltinShaderGraphs.all().get(id).get()));
        assertTrue(helper, id + " compiles", shader.compiled() != null);
        return shader.compiled();
    }

    private static JsonObject lang(GameTestHelper helper, String lang) {
        String path = "/assets/" + EntityStudio.MODID + "/lang/" + lang + ".json";
        try (var in = BuiltinShaderGraphsGameTest.class.getResourceAsStream(path)) {
            assertTrue(helper, path + " is on the classpath", in != null);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
