package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.CLOAK;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.DISSOLVE;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.ENERGY_SHIELD;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.HOLOGRAM;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.OUTLINE;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.RIM_LIGHT;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.SWEEP;
import static com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs.XRAY;

import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The built-in shader graphs under a shader pack</b>: each of the eight before the open sky, where a pack has no
 * surface behind it to blend with, and before a wall. Every one has to show, by day and at night; how it looks is for
 * the screenshots. Three are lit, by the pack, and glow; the other five are ours to draw after it, and that glow in a
 * pack that cannot be told of it.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_builtin_graphs verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_builtin_graphs",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisBuiltinGraphsScenario implements UIScenario {

    /** Drawn over a sphere of {@code es:lit}; the others are the sphere's own material. */
    private static final List<String> OVERLAYS = List.of(OUTLINE, XRAY, ENERGY_SHIELD);

    /** Those bigger than that sphere, looked for where it is not: before the sky there is nothing of a pack's there. */
    private static final List<String> AROUND = List.of(OUTLINE, ENERGY_SHIELD);

    /** From the screen's left. What moves by itself held still, what shows faintly by default made plain. */
    private static final Map<String, Map<String, MaterialValue>> GRAPHS = Map.of(
            RIM_LIGHT, Map.of("Tint", grey(0.25f)),
            OUTLINE, Map.of("OutlineWidth", MaterialValue.scalar(0.08f)),
            XRAY, Map.of(),
            HOLOGRAM, Map.of("ScanlineSpeed", MaterialValue.scalar(0f)),
            DISSOLVE, Map.of("Progress", MaterialValue.scalar(0.5f)),
            ENERGY_SHIELD, Map.of("Inflate", MaterialValue.scalar(0.12f)),
            CLOAK, Map.of(),
            // its band below the middle
            SWEEP, Map.of("Tint", grey(0.3f), "SweepSpeed", MaterialValue.scalar(0f)));

    private static final List<String> COLUMNS =
            List.of(RIM_LIGHT, OUTLINE, XRAY, HOLOGRAM, DISSOLVE, ENERGY_SHIELD, CLOAK, SWEEP);

    private static final String[] LIT = {RIM_LIGHT, DISSOLVE, SWEEP};
    /** Those that are not, in two rows. */
    private static final int UNLIT_DRAWS = 2 * (COLUMNS.size() - LIT.length);
    /** The glows of those that are, and of the white rim light. */
    private static final int GLOWS = 2 * LIT.length + 1;

    private static final String BODIES = "Bodies";
    private static final String WITH = "Graphs";

    private static final String PLACED = "es.iris_builtin.placed";
    private static final String CLOUDS_WAS = "es.iris_builtin.clouds_was";
    private static final String NONE = "es.iris_builtin.none";
    private static final String BARE = "es.iris_builtin.bare";
    private static final String DRAWN = "es.iris_builtin.drawn";

    private static final float RADIUS = 0.75f;
    private static final float APART = 2.1f;
    private static final int AHEAD = 9;
    /** One more rim light, on a white body, between the two rows. */
    private static final Vector3f WHITE_AT = new Vector3f();

    /** What one has to change of the picture at the least: a rim or an outline is thin. */
    private static final int SEEN = 250;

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
        s.teardown("the spheres gone, the clouds back", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air in the morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 3000");
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, 0f);
        });
        PackScenes.waitUntilThere(s)
                .settleMs(2000)
                .step("no clouds; a row before the sky, a row before a wall", ctx -> {
                    ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
                    ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
                    IrisGraphSurfaceScenario.registerTextures();
                    ctx.put(PLACED, place(ctx));
                    show(ctx, false, false);
                });
        for (boolean day : new boolean[] {true, false}) {
            String when = day ? "by day" : "at night";
            if (!day) {
                s.server("night", sc -> PackScenes.command(sc, "time set 18000"));
            }
            PackScenes.waitUntilStill(s, "nothing but the wall " + when).step("photograph it", ctx -> {
                ctx.put(NONE, EsUiTest.screenSnapshot());
                show(ctx, true, false);
            });
            PackScenes.waitUntilStill(s, "what the overlays go over " + when).step("photograph it", ctx -> {
                ctx.put(BARE, EsUiTest.screenSnapshot());
                show(ctx, false, true);
            });
            PackScenes.waitUntilPackLights(s, when, LIT);
            PackScenes.waitUntilStill(s, "the graphs " + when)
                    .step("photograph them", ctx -> ctx.put(DRAWN, EsUiTest.screenSnapshot()))
                    .screenshot(day ? "10_day" : "20_night")
                    .check("what is not lit is ours, and a glow the pack cannot be told of, " + when, ctx -> {
                        boolean glowIsOurs = PackScenes.graphGlowIsOurs();
                        ctx.log(LatePass.drawsLastFrame() + " drawn late, the glows by "
                                + (glowIsOurs ? "ours" : "the pack"));
                        return LatePass.drawsLastFrame() == UNLIT_DRAWS + (glowIsOurs ? GLOWS : 0);
                    })
                    .check("each shows, before the sky and before the wall, " + when, ctx -> eachShows(ctx, when))
                    .check("a faint glow blacks nothing out " + when, ctx -> glowAdds(ctx, when));
            if (!day) {
                s.check("a white body does not whiten its glow", IrisBuiltinGraphsScenario::glowKeepsItsColor);
            }
            s.step("away again", ctx -> show(ctx, false, false));
        }
    }

    private static boolean eachShows(TestContext ctx, String when) {
        int[] none = ctx.get(NONE);
        int[] bare = ctx.get(BARE);
        int[] drawn = ctx.get(DRAWN);
        boolean[] overNothing = PackScenes.mask(drawn, none);
        boolean[] overBodies = PackScenes.mask(drawn, bare);
        boolean[] beside = overBodies.clone();
        boolean[] bodies = PackScenes.mask(bare, none);
        for (int i = 0; i < beside.length; i++) {
            beside[i] &= !bodies[i];
        }
        Vec3 origin = ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f);
        boolean all = true;
        for (int column = 0; column < COLUMNS.size(); column++) {
            String graph = COLUMNS.get(column);
            boolean[] changed = AROUND.contains(graph) ? beside : OVERLAYS.contains(graph) ? overBodies : overNothing;
            for (int row = 0; row < 2; row++) {
                Vec3 centre = origin.add(new Vec3(at(column, row)));
                int seen = PackScenes.count(PackScenes.within(ctx, changed, centre, RADIUS));
                // a cloak shows what is behind it: of a clear sky, nothing but its rim
                boolean ok = seen > (graph.equals(CLOAK) ? 0 : SEEN);
                ctx.log(String.format(
                        "%s, %-17s before the %s: %d px%s",
                        when, graph, row == 0 ? "sky" : "wall", seen, ok ? "" : ", UNSEEN"));
                all &= ok;
            }
        }
        return all;
    }

    /**
     * Half way out a rim light hardly glows, so it is as light there as in the middle, where it does not at all; and so
     * is the rim itself, or lighter, but on a white body in a pack that has it glow instead of being white. A glow that
     * replaced what is under it rather than adding to it would show as a black ring.
     */
    private static boolean glowAdds(TestContext ctx, String when) {
        int[] drawn = ctx.get(DRAWN);
        Vec3 origin = ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f);
        boolean adds = true;
        for (String body : List.of("before the sky", "before the wall", "on white")) {
            boolean white = body.equals("on white");
            int row = body.equals("before the sky") ? 0 : 1;
            Vec3 centre = origin.add(new Vec3(white ? WHITE_AT : at(COLUMNS.indexOf(RIM_LIGHT), row)));
            double middle = PackScenes.luminance(drawn, ring(ctx, drawn.length, centre, 0, 0.15));
            double half = PackScenes.luminance(drawn, ring(ctx, drawn.length, centre, 0.4, 0.55));
            double rim = PackScenes.luminance(drawn, ring(ctx, drawn.length, centre, 0.6, 0.75));
            // at night next to nothing is lit
            boolean ok = middle < 12 || half > middle * 0.85 && rim > middle * (white ? 0.6 : 0.85);
            ctx.log(String.format(
                    "%s, rim light %s: %.1f in the middle, %.1f half way out, %.1f at the rim%s",
                    when, body, middle, half, rim, ok ? "" : ", BLACKED OUT"));
            adds &= ok;
        }
        return adds;
    }

    /** What is between two shares of a sphere's radius, which are a quarter more on the screen. */
    private static boolean[] ring(TestContext ctx, int pixels, Vec3 centre, double from, double to) {
        boolean[] all = new boolean[pixels];
        Arrays.fill(all, true);
        boolean[] ring = PackScenes.within(ctx, all, centre, RADIUS * to);
        if (from > 0) {
            boolean[] inside = PackScenes.within(ctx, all, centre, RADIUS * from);
            for (int i = 0; i < ring.length; i++) {
                ring[i] &= !inside[i];
            }
        }
        return ring;
    }

    /** The rim of the white one glows in the rim light's colour, not in the body's. */
    private static boolean glowKeepsItsColor(TestContext ctx) {
        int[] drawn = ctx.get(DRAWN);
        Vec3 centre = ctx.<PrefabInstance>get(PLACED).root().levelPosition(1f).add(new Vec3(WHITE_AT));
        boolean[] ring = ring(ctx, drawn.length, centre, 0.6, 0.75);
        double blueOverRed = 0;
        for (int i = 0; i < ring.length; i++) {
            if (ring[i]) {
                blueOverRed += PackScenes.blue(drawn[i]) - PackScenes.red(drawn[i]);
            }
        }
        blueOverRed /= Math.max(1, PackScenes.count(ring));
        double light = PackScenes.luminance(drawn, ring);
        ctx.log(String.format("the rim of the white one: luminance %.1f, blue over red %.1f", light, blueOverRed));
        // a pack may expose the night so far that it burns out to white: iterationRP comes close, at 25
        return light < 12 || light > 220 || blueOverRed > 22;
    }

    private static PrefabInstance place(TestContext ctx) {
        String sphere = IrisGraphSurfaceScenario.mesh(
                ctx, "PackBuiltinSphere", IrisPbrScenario.uvSphere("PackBuiltinSphere", RADIUS, 32, 20));
        String cube = IrisGraphSurfaceScenario.mesh(ctx, "PackBuiltinCube", EsFixtures.propCube());
        String body = IrisGraphSurfaceScenario.material(
                ctx,
                "PackBuiltinBody",
                IrisGraphSurfaceScenario.lit("")
                        .withParam(BuiltinShaders.TINT, MaterialValue.color(0.7f, 0.4f, 0.3f, 1f)));

        ESObject root = new ESObject("PackBuiltins");
        ESObject wall = new ESObject("Wall");
        wall.transform().localPosition(0f, -5.2f, 4f);
        wall.transform().localScale(60f, 10f, 0.5f);
        MeshRendererComponent side = wall.addComponent(new MeshRendererComponent());
        side.setMeshName(cube);
        side.setMaterials(new String[] {
            IrisGraphSurfaceScenario.material(
                    ctx, "PackBuiltinWall", IrisGraphSurfaceScenario.lit("").withParam(BuiltinShaders.TINT, grey(0.5f)))
        });
        root.addChild(wall);
        ESObject bodies = new ESObject(BODIES);
        ESObject graphs = new ESObject(WITH);
        root.addChild(bodies);
        root.addChild(graphs);
        for (int column = 0; column < COLUMNS.size(); column++) {
            String graph = COLUMNS.get(column);
            MaterialData material = MaterialData.defaultMaterial("").withShader(graph);
            for (var param : GRAPHS.get(graph).entrySet()) {
                material = material.withParam(param.getKey(), param.getValue());
            }
            String on = IrisGraphSurfaceScenario.material(
                    ctx, "PackBuiltin" + graph.substring(graph.indexOf(':') + 1), material);
            boolean overlay = OVERLAYS.contains(graph);
            for (int row = 0; row < 2; row++) {
                Vector3f at = at(column, row);
                sphere(graphs, at, sphere, overlay ? body : on, overlay ? on : null);
                if (overlay) {
                    sphere(bodies, at, sphere, body, null);
                }
                if (graph.equals(XRAY)) {
                    // what it is seen through
                    Vector3f before = new Vector3f(at).add(0f, 0f, -1.7f);
                    sphere(graphs, before, sphere, body, null);
                    sphere(bodies, before, sphere, body, null);
                }
            }
        }
        sphere(
                graphs,
                WHITE_AT,
                sphere,
                IrisGraphSurfaceScenario.material(
                        ctx,
                        "PackBuiltinWhiteRim",
                        MaterialData.defaultMaterial("").withShader(RIM_LIGHT)),
                null);
        var player = ctx.mc().player;
        return LocalPrefabs.spawn(
                ctx.mc().level,
                root,
                new Vec3(player.getX(), player.getEyeY(), player.getZ() + AHEAD),
                new Quaternionf(),
                null);
    }

    /** @param row 0 before the sky, 1 before the wall */
    private static Vector3f at(int column, int row) {
        // +x is the screen's left
        return new Vector3f((3.5f - column) * APART, row == 0 ? 1.8f : -1.8f, 0f);
    }

    private static void sphere(ESObject parent, Vector3f at, String mesh, String material, @Nullable String overlay) {
        ESObject child = new ESObject("Sphere");
        child.transform().localPosition(at.x, at.y, at.z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        if (overlay != null) {
            renderer.setOverlayMaterials(List.of(overlay), false, 0);
        }
        parent.addChild(child);
    }

    private static void show(TestContext ctx, boolean bodies, boolean graphs) {
        ESObject root = ctx.<PrefabInstance>get(PLACED).root();
        root.findByName(BODIES).setVisible(bodies);
        root.findByName(WITH).setVisible(graphs);
    }

    private static MaterialValue grey(float level) {
        return MaterialValue.color(level, level, level, 1f);
    }
}
