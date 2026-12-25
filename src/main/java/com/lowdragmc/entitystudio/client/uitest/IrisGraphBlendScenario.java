package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Unlit graphs that blend, under a shader pack</b> (doc 85): laid over what the pack drew, though they write depth. In
 * the pack's own program for glowing eyes they would blend into what the pack is still to light, and most packs made a
 * black or a solid ball of one. One blended by its alpha, one added on, and one whose alpha comes out past one, each half
 * over an orange ball the pack lights.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_graph_blend verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_graph_blend",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphBlendScenario implements UIScenario {

    private static final String VEIL = "es_uitest:pack_blend_veil";
    private static final String GLOW = "es_uitest:pack_blend_glow";
    private static final String SOLID = "es_uitest:pack_blend_solid";

    private static final String PLACED = "es.iris_blend.placed";
    private static final String BALLS = "es.iris_blend.balls";
    private static final String ALL = "es.iris_blend.all";
    private static final String IN_BLUE = "es.iris_blend.in_blue";
    private static final String OWN_IN_THE_DRY = "es.iris_blend.own_in_the_dry";
    private static final float RADIUS = 0.6f;

    // no colour of the sky's or a cloud's, which the balls are told from
    private static final MaterialValue ORANGE = MaterialValue.color(0.9f, 0.35f, 0.1f, 1f);
    /** As light as {@link #ORANGE}: a pack exposes both alike. */
    private static final MaterialValue GREEN = MaterialValue.color(0.1f, 0.55f, 0.35f, 1f);

    private static final MaterialValue BLUE = MaterialValue.color(0.1f, 0.3f, 0.9f, 1f);
    /** Of which some more still shows: a pack's fog of light makes the other one as bright as can be shown. */
    private static final MaterialValue DARK_BLUE = MaterialValue.color(0.04f, 0.12f, 0.4f, 1f);

    private static final MaterialValue DARK_RED = MaterialValue.color(0.4f, 0.12f, 0.04f, 1f);

    /** How far the colour of the ball behind it moves that of what is seen through at the least. */
    private static final float SHINES_THROUGH = 4f;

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
            ShaderGraphs.unregister(VEIL);
            ShaderGraphs.unregister(GLOW);
            ShaderGraphs.unregister(SOLID);
        });
        s.teardownServer("and the rain", sc -> sc.level().setWeatherParameters(1_000_000, 0, false, false));
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air in the morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 3000");
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, -10f);
        });
        PackScenes.waitUntilThere(s).settleMs(2000).step("the balls", ctx -> {
            ShaderGraphs.register(VEIL, graph(BlendMode.TRANSLUCENT, 0.5f));
            ShaderGraphs.register(GLOW, graph(BlendMode.ADDITIVE, 0.5f));
            ShaderGraphs.register(SOLID, graph(BlendMode.TRANSLUCENT, 3f));
            place(ctx, ORANGE, null);
        });
        // the balls in another colour rather than gone: a pack may fog what is laid over it by the depth behind that
        PackScenes.waitUntilStill(s, "the balls")
                .step("photograph them", ctx -> ctx.put(BALLS, EsUiTest.screenSnapshot()))
                .step("the see-through ones before them", ctx -> place(ctx, ORANGE, BLUE));
        waitUntilLate(s);
        PackScenes.waitUntilStill(s, "all of them")
                .step("photograph all", ctx -> ctx.put(ALL, EsUiTest.screenSnapshot()))
                .screenshot("10_over_the_balls")
                .step("the balls in another colour", ctx -> place(ctx, GREEN, BLUE));
        waitUntilLate(s);
        PackScenes.waitUntilStill(s, "over the other balls")
                .screenshot("20_over_the_other_balls")
                .check("each blends with what the pack drew behind it", IrisGraphBlendScenario::blends);
        blueThenRed(s, "in the dry");
        s.step("how much of its own the one half there shows", ctx -> ctx.put(OWN_IN_THE_DRY, own(ctx)))
                .server("rain", sc -> sc.level().setWeatherParameters(0, 1_000_000, true, false))
                .timeoutMs(30_000)
                .waitUntil("full rain", ctx -> ctx.mc().level.getRainLevel(1f) > 0.99f);
        // the last a pack draws, by a blend function of its own
        blueThenRed(s, "in the rain");
        s.screenshot("30_in_the_rain").check("it shows no more of its own in the rain", ctx -> {
            double dry = ctx.<Double>get(OWN_IN_THE_DRY);
            return own(ctx) < dry + (1 - dry) * 0.6;
        });
    }

    /** Twice the same but for their colour, which leaves out what is behind them and what the pack lays over them. */
    private static void blueThenRed(ScenarioBuilder s, String when) {
        s.step("dark blue ones " + when, ctx -> place(ctx, GREEN, DARK_BLUE));
        waitUntilLate(s);
        PackScenes.waitUntilStill(s, "the blue ones " + when)
                .step("photograph them " + when, ctx -> ctx.put(IN_BLUE, EsUiTest.screenSnapshot()))
                .step("dark red ones " + when, ctx -> place(ctx, GREEN, DARK_RED));
        waitUntilLate(s);
        PackScenes.waitUntilStill(s, "the red ones " + when);
    }

    /** How much of its colour the one half there shows, next to the one all there. */
    private static double own(TestContext ctx) {
        int[] blue = ctx.get(IN_BLUE);
        int[] red = EsUiTest.screenSnapshot();
        float half = mean(blue, overBall(ctx, 0)).z - mean(red, overBall(ctx, 0)).z;
        float whole = mean(blue, overBall(ctx, 2)).z - mean(red, overBall(ctx, 2)).z;
        ctx.log(String.format("of its blue %.1f show, of the whole one's %.1f", half, whole));
        ctx.require("the whole one shows its colour", whole > 20);
        return half / whole;
    }

    private static void waitUntilLate(ScenarioBuilder s) {
        s.timeoutMs(60_000)
                .waitUntil("all after the pack", ctx -> ctx.attempt() > 10 && LatePass.drawsLastFrame() == 3);
    }

    private static boolean blends(TestContext ctx) {
        int[] balls = ctx.get(BALLS);
        int[] all = ctx.get(ALL);
        int[] overGreen = EsUiTest.screenSnapshot();
        boolean[] veil = overBall(ctx, 0);
        double before = PackScenes.luminance(balls, veil);
        double veiled = PackScenes.luminance(all, veil);
        Vector3f through = mean(all, veil);
        Vector3f ball = mean(balls, veil);
        double bluer = blueShare(through) - blueShare(ball);
        Vector3f behind = mean(overGreen, veil).sub(through).absolute();

        boolean[] glow = overBall(ctx, 1);
        double beforeGlow = PackScenes.luminance(balls, glow);
        double added = PackScenes.luminance(all, glow);

        // an alpha past one not held to it takes away what is behind that many times over
        boolean[] solid = overBall(ctx, 2);
        Vector3f behindSolid = mean(overGreen, solid).sub(mean(all, solid)).absolute();

        ctx.log(String.format(
                "blended by alpha: brightness %.1f -> %.1f, the share of blue %+.3f, the ball's colour makes %.1f %.1f %.1f;"
                        + " added on: brightness %.1f -> %.1f; alpha past one: the ball's colour makes %.1f %.1f %.1f",
                before,
                veiled,
                bluer,
                behind.x,
                behind.y,
                behind.z,
                beforeGlow,
                added,
                behindSolid.x,
                behindSolid.y,
                behindSolid.z));
        float shinesThrough = behind.get(behind.maxComponent());
        return veiled > before * 0.4
                && bluer > 0.02
                && shinesThrough > SHINES_THROUGH
                && added > beforeGlow * 0.95
                && behindSolid.get(behindSolid.maxComponent()) < shinesThrough / 2;
    }

    /**
     * Where one of them is seen over its ball. Not over the sky: some packs paint theirs after the late pass, and not
     * where that wrote depth.
     */
    private static boolean[] overBall(TestContext ctx, int column) {
        Vec3 origin = ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f);
        boolean[] mask = new boolean[ctx.<int[]>get(ALL).length];
        Arrays.fill(mask, true);
        mask = PackScenes.within(ctx, mask, origin.add(new Vec3(front(column))), RADIUS / 2);
        return PackScenes.within(ctx, mask, origin.add(new Vec3(back(column))), RADIUS / 2);
    }

    private static Vector3f mean(int[] frame, boolean[] mask) {
        Vector3f sum = new Vector3f();
        for (int i = 0; i < frame.length; i++) {
            if (mask[i]) {
                sum.add(PackScenes.red(frame[i]), PackScenes.green(frame[i]), PackScenes.blue(frame[i]));
            }
        }
        return sum.div(Math.max(1, PackScenes.count(mask)));
    }

    private static double blueShare(Vector3f color) {
        return color.z / Math.max(1f, color.x + color.y + color.z);
    }

    /** Its tint, unlit, writing depth. */
    private static ESShaderGraph graph(BlendMode blend, float alpha) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(settings(blend, DepthTest.LEQUAL, true, true));
        wire(
                graph,
                addBlock(graph, fragment(graph), FragmentBaseColorBlock.class),
                "color",
                read(graph, exposed(graph, BuiltinShaders.TINT, TypeHandles.COLOR, 0xFFFFFFFF)));
        ShaderGraphBuilder.constant(addBlock(graph, fragment(graph), FragmentAlphaBlock.class), "alpha", alpha);
        return graph;
    }

    private static Vector3f front(int column) {
        return column == 2 ? new Vector3f(0f, 3.2f, 0f) : new Vector3f(1f - 2f * column, 1.4f, 0f);
    }

    private static Vector3f back(int column) {
        return front(column).add(0f, 0.9f, 1.5f);
    }

    /** @param fronts the colour of those before them, null for none */
    private static void place(TestContext ctx, MaterialValue balls, @Nullable MaterialValue fronts) {
        LocalPrefabs.destroy(ctx.get(PLACED));
        IrisGraphSurfaceScenario.registerTextures();
        String mesh = IrisGraphSurfaceScenario.mesh(
                ctx, "PackBlendSphere", IrisPbrScenario.uvSphere("PackBlendSphere", RADIUS, 32, 20));
        ESObject root = new ESObject("PackBlend");
        List<String> graphs = List.of(VEIL, GLOW, SOLID);
        for (int i = 0; i < graphs.size(); i++) {
            MaterialData ball = IrisGraphSurfaceScenario.lit("").withParam(BuiltinShaders.TINT, balls);
            sphere(ctx, root, mesh, "Ball" + i, back(i), ball);
            if (fronts != null) {
                MaterialData look = MaterialData.defaultMaterial("")
                        .withShader(graphs.get(i))
                        .withParam(BuiltinShaders.TINT, fronts);
                sphere(ctx, root, mesh, "SeeThrough" + i, front(i), look);
            }
        }
        var player = ctx.mc().player;
        ctx.put(
                PLACED,
                LocalPrefabs.spawn(
                        ctx.mc().level,
                        root,
                        new Vec3(player.getX(), player.getEyeY(), player.getZ() + 5),
                        new Quaternionf(),
                        null));
    }

    private static void sphere(
            TestContext ctx, ESObject parent, String mesh, String name, Vector3f at, MaterialData look) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(at.x, at.y, at.z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {IrisGraphSurfaceScenario.material(ctx, "PackBlend" + name, look)});
        parent.addChild(child);
    }
}
