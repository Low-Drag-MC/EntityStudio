package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addNode;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.out;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.ShadingModel;
import com.lowdragmc.kilagraph.rendertype.compiler.WorldValue;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.ExpressionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.WorldEnvironmentNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.uniforms.CelestialUniforms;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * <b>What a graph reads of the world under a shader pack</b> (the World Environment node, doc 85): the pack's light,
 * tilted as the pack tilts it, the time and the weather, each shown as a colour and compared with the same colour worked
 * out from Iris and the level. By day and dry, then at night in the rain.
 *
 * <p>Each graph twice, in the pack's program and in ours: lit, against an {@code es:lit} sphere of the colour in its
 * place, a light beside it for the night; and unlit, against a graph given the colour.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_graph_world verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_graph_world",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphWorldScenario implements UIScenario {

    private static final List<String> SHOWN = List.of("light", "clock", "weather");
    private static final String GRAPH = "es_uitest:pack_world_";
    private static final String UNLIT = "_unlit";
    /** Drawn as the unlit one is, its colour given. */
    private static final String GIVEN = "_given";

    private static final String LIGHT_AT = "es.iris_world.light_at";
    private static final String PLACED = "es.iris_world.placed";
    private static final String NONE = "es.iris_world.none";
    private static final String REFERENCES = "es.iris_world.references";
    private static final String GRAPHS = "es.iris_world.graphs";
    private static final float RADIUS = 0.6f;
    private static final int AHEAD = 5;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the spheres and the graphs gone", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            for (String shown : SHOWN) {
                ShaderGraphs.unregister(GRAPH + shown);
                ShaderGraphs.unregister(GRAPH + shown + UNLIT);
                ShaderGraphs.unregister(GRAPH + shown + GIVEN);
            }
        });
        s.teardownServer("clear skies again, the light gone", sc -> {
            PackScenes.command(sc, "weather clear");
            if (sc.get(LIGHT_AT) != null) {
                sc.level().removeBlock(sc.get(LIGHT_AT), false);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air on a clear morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 3000");
            PackScenes.command(sc, "weather clear 1000000");
            // not where others go: the light may still be in that chunk's light when it is unloaded, and there again
            // later
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ() + 200, 0f, -20f);
            BlockPos light = BlockPos.containing(
                    player.position().add(0, player.getEyeHeight(), AHEAD).add(new Vec3(at(1, true))));
            sc.put(LIGHT_AT, light);
            sc.level().setBlockAndUpdate(light, Blocks.LIGHT.defaultBlockState());
        });
        PackScenes.waitUntilThere(s).settleMs(2000).step("the graphs", ctx -> {
            for (String shown : SHOWN) {
                ShaderGraphs.register(GRAPH + shown, graph(shown, ShadingModel.LIT));
                ShaderGraphs.register(GRAPH + shown + UNLIT, graph(shown, ShadingModel.UNLIT));
            }
        });
        compare(s, "by day", false);

        s.server("a rainy night", sc -> {
            PackScenes.command(sc, "time set 15000");
            PackScenes.command(sc, "weather rain 1000000");
        });
        compare(s, "on a rainy night", true);
    }

    private static void compare(ScenarioBuilder s, String when, boolean rain) {
        s.timeoutMs(30_000)
                .waitUntil(
                        "the weather is here " + when,
                        ctx -> ctx.mc().level.getRainLevel(1f) == (rain ? 1f : 0f) && ctx.elapsedMs() > 1500)
                .step("none of them", ctx -> LocalPrefabs.destroy(ctx.get(PLACED)));
        PackScenes.waitUntilStill(s, "the sky " + when)
                .step("photograph it", ctx -> ctx.put(NONE, EsUiTest.screenSnapshot()))
                .step("spheres of the colours they should be", ctx -> place(ctx, false));
        waitUntilDrawn(s);
        PackScenes.waitUntilStill(s, "the references " + when)
                .step("photograph those", ctx -> ctx.put(REFERENCES, EsUiTest.screenSnapshot()))
                .step("the graphs' spheres", ctx -> place(ctx, true));
        waitUntilDrawn(s);
        PackScenes.waitUntilStill(s, "the graphs " + when)
                .step("photograph them", ctx -> ctx.put(GRAPHS, EsUiTest.screenSnapshot()))
                .screenshot(rain ? "20_rainy_night" : "10_day")
                .step("the references again", ctx -> place(ctx, false));
        waitUntilDrawn(s);
        PackScenes.waitUntilStill(s, "the references again " + when)
                .check("each is that colour, " + when, ctx -> same(ctx, when, rain));
    }

    private static void waitUntilDrawn(ScenarioBuilder s) {
        s.timeoutMs(60_000)
                .waitUntil(
                        "three drawn by the pack, three after it",
                        ctx -> ctx.attempt() > 10
                                && LatePass.drawsLastFrame() == SHOWN.size()
                                && RenderPaths.drawCallsLastFrame() > 0);
    }

    /**
     * Each graph against its reference photographed before and after it: a pack's exposure may still be moving, and
     * where it was when the graph was photographed lies between the two.
     */
    private static boolean same(TestContext ctx, String when, boolean rain) {
        int[] before = ctx.get(REFERENCES);
        int[] graphs = ctx.get(GRAPHS);
        int[] after = EsUiTest.screenSnapshot();
        boolean[] everywhere = new boolean[graphs.length];
        Arrays.fill(everywhere, true);
        boolean[] seen = PackScenes.mask(graphs, ctx.get(NONE));
        boolean[] referenceSeen = PackScenes.mask(before, ctx.get(NONE));
        Vec3 origin = ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f);
        boolean all = true;
        for (boolean lit : new boolean[] {true, false}) {
            int shown = 0;
            for (int i = 0; i < SHOWN.size(); i++) {
                Vector3f right = expected(ctx.mc().level, SHOWN.get(i));
                boolean[] disc = PackScenes.within(ctx, everywhere, origin.add(new Vec3(at(i, lit))), RADIUS / 2);
                int pixels = PackScenes.count(disc);
                int covered = IrisGraphSurfaceScenario.overlap(disc, seen);
                Vector3f drawn = median(graphs, disc);
                Vector3f first = median(before, disc);
                Vector3f second = median(after, disc);
                Vector3f nearest =
                        new Vector3f(drawn).max(new Vector3f(first).min(second)).min(new Vector3f(first).max(second));
                Vector3f off = new Vector3f(drawn).sub(nearest).absolute();
                // clouds and rain drift over what a pack draws, a few of 255 between two frames, and at night its lamps
                // may flicker
                float flicker = lit && rain ? 0.1f : 0f;
                // the others go into its picture by what was measured of its exposure, which is that of some frames ago
                float limit = lit ? 6f : 20f;
                boolean ok = off.x < limit + nearest.x * flicker
                        && off.y < limit + nearest.y * flicker
                        && off.z < limit + nearest.z * flicker;
                // a pack's rain may hide its reference as well
                boolean hidden = IrisGraphSurfaceScenario.overlap(disc, referenceSeen) <= pixels / 2;
                shown += hidden || covered > pixels / 2 ? 1 : 0;
                ctx.log(String.format(
                        "%s, %s %s: %.3f %.3f %.3f, drawn as %s, expected %s then %s, %d of %d px not the sky's%s",
                        when,
                        SHOWN.get(i),
                        lit ? "by the pack" : "after the pack",
                        right.x,
                        right.y,
                        right.z,
                        rounded(drawn),
                        rounded(first),
                        rounded(second),
                        covered,
                        pixels,
                        ok ? "" : ", WRONG"));
                all &= ok;
            }
            // one of them may come to the sky's own colour
            all &= shown >= SHOWN.size() - 1;
        }
        return all;
    }

    private static String rounded(Vector3f color) {
        return String.format("%.1f %.1f %.1f", color.x, color.y, color.z);
    }

    /** Each channel's middle value, which the rain falling before it does not move as it does the mean. */
    private static Vector3f median(int[] frame, boolean[] where) {
        int[][] histograms = new int[3][256];
        int count = 0;
        for (int i = 0; i < frame.length; i++) {
            if (where[i]) {
                histograms[0][PackScenes.red(frame[i])]++;
                histograms[1][PackScenes.green(frame[i])]++;
                histograms[2][PackScenes.blue(frame[i])]++;
                count++;
            }
        }
        Vector3f median = new Vector3f();
        for (int channel = 0; channel < 3; channel++) {
            int value = 0;
            for (int below = histograms[channel][0]; below <= count / 2 && value < 255; ) {
                below += histograms[channel][++value];
            }
            median.setComponent(channel, value);
        }
        return median;
    }

    /** The colour a graph should come to, not asked of KilaGraph. */
    private static Vector3f expected(ClientLevel level, String shown) {
        return switch (shown) {
            case "light" -> OfIris.light().mul(0.5f).add(0.5f, 0.5f, 0.5f);
            case "clock" ->
                new Vector3f(OfIris.sunAngle(), level.getDayTime() % 24000 / 24000f, level.getMoonPhase() / 8f);
            // the camera is in the open air
            case "weather" -> new Vector3f(level.getRainLevel(1f), level.getThunderLevel(1f), 1f);
            default -> throw new IllegalArgumentException(shown);
        };
    }

    private static ESShaderGraph graph(String shown, ShadingModel shading) {
        ESShaderGraph graph =
                switch (shown) {
                    case "light" -> graph("color = a * 0.5 + 0.5;", WorldValue.LIGHT_DIRECTION);
                    case "clock" ->
                        graph(
                                "color = vec3(a, float(b) / 24000.0, float(c) / 8.0);",
                                WorldValue.SUN_ANGLE,
                                WorldValue.DAY_TIME,
                                WorldValue.MOON_PHASE);
                    case "weather" ->
                        graph("color = vec3(a, b, c.y);", WorldValue.RAIN, WorldValue.THUNDER, WorldValue.EYE_LIGHT);
                    default -> throw new IllegalArgumentException(shown);
                };
        return opaque(graph, shading);
    }

    private static ESShaderGraph given(Vector3f color) {
        return opaque(
                graph(String.format(Locale.ROOT, "color = vec3(%f, %f, %f);", color.x, color.y, color.z)),
                ShadingModel.UNLIT);
    }

    private static ESShaderGraph opaque(ESShaderGraph graph, ShadingModel shading) {
        graph.setSettings(
                settings(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true).withShadingModel(shading));
        return graph;
    }

    /** Its base colour {@code code} of the values, which it reads as a, b and c. */
    private static ESShaderGraph graph(String code, WorldValue... values) {
        ESShaderGraph graph = emptyGraph();
        NodeModel expression = addNode(graph, ExpressionNode.class);
        List<ExpressionNode.PortSpec> inputs = IntStream.range(0, values.length)
                .mapToObj(i ->
                        new ExpressionNode.PortSpec(name(i), values[i].type().name()))
                .toList();
        option(
                expression,
                ExpressionNode.OPTION,
                ExpressionNode.toJson(new ExpressionNode.ExpressionSpec(
                        inputs, List.of(new ExpressionNode.PortSpec("color", "VEC3")), code)));
        for (int i = 0; i < values.length; i++) {
            NodeModel value = addNode(graph, WorldEnvironmentNode.class);
            option(value, "value", values[i].id());
            wire(graph, expression, name(i), out(value, "out"));
        }
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(expression, "color"));
        return graph;
    }

    private static String name(int input) {
        return String.valueOf((char) ('a' + input));
    }

    /** The spheres on the graphs, or on references in the colour each should be. */
    private static void place(TestContext ctx, boolean graphs) {
        LocalPrefabs.destroy(ctx.get(PLACED));
        IrisGraphSurfaceScenario.registerTextures();
        String sphere = IrisGraphSurfaceScenario.mesh(
                ctx, "PackWorldSphere", IrisPbrScenario.uvSphere("PackWorldSphere", RADIUS, 32, 20));
        ESObject root = new ESObject("PackWorld");
        for (int i = 0; i < SHOWN.size(); i++) {
            String shown = SHOWN.get(i);
            Vector3f color = expected(ctx.mc().level, shown);
            MaterialData graph = MaterialData.defaultMaterial("").withShader(GRAPH + shown);
            MaterialData lit =
                    IrisGraphSurfaceScenario.unlit(color.x, color.y, color.z).withShader(BuiltinShaders.LIT_ID);
            // not es:unlit: the pack draws that as well, or it leaves no depth, and packs veil a place by its depth
            if (!graphs) {
                ShaderGraphs.unregister(GRAPH + shown + GIVEN);
                ShaderGraphs.register(GRAPH + shown + GIVEN, given(color));
            }
            sphere(ctx, root, sphere, shown, at(i, true), graphs ? graph : lit);
            sphere(
                    ctx,
                    root,
                    sphere,
                    shown + UNLIT,
                    at(i, false),
                    graph.withShader(GRAPH + shown + (graphs ? UNLIT : GIVEN)));
        }
        var player = ctx.mc().player;
        ctx.put(
                PLACED,
                LocalPrefabs.spawn(
                        ctx.mc().level,
                        root,
                        new Vec3(player.getX(), player.getEyeY(), player.getZ() + AHEAD),
                        new Quaternionf(),
                        null));
    }

    private static Vector3f at(int column, boolean lit) {
        return new Vector3f((1 - column) * 1.8f, lit ? 2.6f : 1f, 0f);
    }

    private static void sphere(
            TestContext ctx, ESObject parent, String mesh, String name, Vector3f at, MaterialData material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(at.x, at.y, at.z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {IrisGraphSurfaceScenario.material(ctx, "PackWorld" + name, material)});
        parent.addChild(child);
    }

    /** Everything naming Iris's own types, asked only once a pack is known to be in use. */
    private static final class OfIris {

        /** Towards the sun or the moon, whichever is up. */
        private static Vector3f light() {
            float tilt = Iris.getPipelineManager().getPipelineNullable().getSunPathRotation();
            Vector4f light = new CelestialUniforms(tilt).getShadowLightPositionInWorldSpace();
            return new Vector3f(light.x, light.y, light.z).normalize();
        }

        private static float sunAngle() {
            return CelestialUniforms.getSunAngle();
        }
    }
}
