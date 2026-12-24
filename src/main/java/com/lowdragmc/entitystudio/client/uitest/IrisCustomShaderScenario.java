package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.ShaderGraphFixtures;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.compat.iris.IrisCompat;
import com.lowdragmc.photon.client.compat.iris.IrisCompositeMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A material on a shader graph a shader pack's own programs do not take</b> (design doc 77 §3.4, §3.5; which those
 * are, doc 85 §8.2): drawn with our own program after the pack has lit the frame, into a target laid over it, its depth
 * tested against the pack's.
 *
 * <ul>
 *   <li>Two rigid spheres on a checker graph share one instanced draw, and the target is laid over the frame.</li>
 *   <li>The pack's terrain hides them: stone put in front of one takes its pixels away and leaves the other's.</li>
 *   <li>A graph reading the scene is drawn too, where it stands.</li>
 *   <li>A character wears the graph, deformed as every skinned body is under a pack; writing no depth it casts no shadow.
 *       In one that does it casts its shadow through the pack's shadow program, and with its renderers' Cast Shadow off
 *       nothing of it reaches the shadow map.</li>
 * </ul>
 *
 * <p>Each sphere is judged over the pixels it covers, found by photographing the same frame without it and kept to its
 * outline, and there by hue, loosely: the pack's own passes after ours (bloom, tone mapping) move its colours.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_custom_shader verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_custom_shader",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisCustomShaderScenario implements UIScenario {

    private static final String CHECKER = "es_uitest:iris_checker";
    private static final String SEE_THROUGH = "es_uitest:iris_see_through";
    private static final String SOLID = "es_uitest:iris_checker_solid";
    private static final List<String> GRAPHS = List.of(CHECKER, SEE_THROUGH, SOLID);

    private static final String CHECKER_A = "CheckerA";
    private static final String CHECKER_B = "CheckerB";
    private static final String SEE_THROUGH_SPHERE = "SeeThrough";
    private static final float CHECKER_X = 2.5f;
    private static final float RADIUS = 0.85f;

    private static final String PREFAB = "es.iris_custom_shader.prefab";
    private static final String CHECKER_MATERIAL = "es.iris_custom_shader.checker_material";
    private static final String SOLID_MATERIAL = "es.iris_custom_shader.solid_material";
    private static final String CHECKER_SEEN = "es.iris_custom_shader.checker_seen";
    private static final String CHECKER_BEHIND_STONE = "es.iris_custom_shader.checker_behind_stone";
    private static final String STONE = "es.iris_custom_shader.stone";
    private static final String WITH = "es.iris_custom_shader.with";
    private static final String WITHOUT = "es.iris_custom_shader.without";
    private static final String SHADOW_DRAWS = "es.iris_custom_shader.shadow_draws";
    private static final String SHADOW_ENTRIES = "es.iris_custom_shader.shadow_entries";
    private static final String SHADOW_DRAWS_ON = "es.iris_custom_shader.shadow_draws_on";

    /** Well under a sphere's pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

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
        s.teardown("unregister the graphs", ctx -> GRAPHS.forEach(ShaderGraphs::unregister));
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("take the stone down", sc -> stone(sc, false));
        PackScenes.requirePack(s);

        props(s);
        hiddenByTerrain(s);
        character(s);
        EsUiTest.clearSubjects(s);
    }

    /** A checker the pack's programs do not draw: an unlit graph that writes no depth is ours, after the pack. */
    static ESShaderGraph lateChecker() {
        ESShaderGraph graph = ShaderGraphFixtures.checkerboard();
        graph.setSettings(ShaderGraphFixtures.settings(BlendMode.OPAQUE, DepthTest.LEQUAL, false, true));
        return graph;
    }

    private static void props(ScenarioBuilder s) {
        s.step("register a checker graph and one reading the scene; spheres wearing them", ctx -> {
            ShaderGraphs.register(CHECKER, lateChecker());
            ShaderGraphs.register(SEE_THROUGH, ShaderGraphScenario.seeThroughGraph());
            String mesh = ShaderGraphScenario.write(
                    ctx,
                    MeshResource.INSTANCE,
                    "IrisSgSphere",
                    IrisPbrScenario.uvSphere("IrisSgSphere", RADIUS, 32, 20));
            String checker = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "IrisSgChecker",
                    MaterialData.defaultMaterial("IrisSgChecker").withShader(CHECKER));
            String seeThrough = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "IrisSgSeeThrough",
                    MaterialData.defaultMaterial("IrisSgSeeThrough").withShader(SEE_THROUGH));
            ctx.put(CHECKER_MATERIAL, checker);
            ShaderGraphs.register(SOLID, ShaderGraphFixtures.checkerboard());
            ctx.put(
                    SOLID_MATERIAL,
                    ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "IrisSgSolid",
                            MaterialData.defaultMaterial("IrisSgSolid").withShader(SOLID)));
            ESObject root = new ESObject("IrisShaderGraphProps");
            sphere(root, CHECKER_A, -CHECKER_X, mesh, checker);
            sphere(root, CHECKER_B, CHECKER_X, mesh, checker);
            sphere(root, SEE_THROUGH_SPHERE, 0f, mesh, seeThrough);
            ctx.put(PREFAB, EsFixtures.writePrefab("IrisShaderGraphProps", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, the spheres before the sky", sc -> {
                    PackScenes.lift(sc, 6000);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 6.0);
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, SEE_THROUGH_SPHERE) != null);
        PackScenes.waitUntilStill(s, "the pack at noon")
                .settleMs(600)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .step("let them draw", ctx -> {})
                .screenshot("10_graphs_under_pack");

        s.group("the graphs are drawn after the pack, over its frame", g -> g.check(
                        "the checkers in one instanced draw, the scene reader in one of its own, laid over the frame",
                        ctx -> {
                            ctx.log("late draws " + LatePass.drawsLastFrame() + ", batches "
                                    + LatePass.batchesLastFrame() + ", layers "
                                    + LatePass.layersLastFrame());
                            // where it waits for the pack's picture, its depth goes ahead of it into the pack's
                            var target = IrisCompat.diagnosticsTarget();
                            boolean waits = target != null && target.compositeMode() == IrisCompositeMode.AFTER_PACK;
                            return LatePass.drawsLastFrame() == 3
                                    && LatePass.batchesLastFrame() == (waits ? 3 : 2)
                                    && LatePass.layersLastFrame() > 0;
                        })
                .check("and nothing fell back to the plain lit shader", ctx -> {
                    ctx.log(RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
                    return RenderPaths.plainFallbacks() == 0;
                }));

        measureCheckers(s, CHECKER_SEEN);
        s.check("both checkers are on the screen, in the checker's colours", ctx -> {
            int[] seen = ctx.get(CHECKER_SEEN);
            return seen[0] > SEEN && seen[1] > SEEN && seen[2] > seen[0] / 4 && seen[3] > seen[1] / 4;
        });

        PackScenes.change(
                        s,
                        "take the sphere reading the scene away",
                        ctx -> PackScenes.visible(ctx, SEE_THROUGH_SPHERE, false))
                .step("photograph what is behind it", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back", ctx -> PackScenes.visible(ctx, SEE_THROUGH_SPHERE, true))
                .check("the sphere reading the scene is drawn where it stands", ctx -> {
                    int[] with = EsUiTest.screenSnapshot();
                    boolean[] mask = PackScenes.mask(ctx, with, ctx.get(WITHOUT), SEE_THROUGH_SPHERE, RADIUS);
                    // what the pack has in its colour target by then is its own business (a lit frame, albedo still,
                    // or black under Kappa), so only "drawn" is asked of it here
                    ctx.log("pixels it changed " + PackScenes.count(mask) + ", their luminance "
                            + PackScenes.luminance(with, mask) + " over "
                            + PackScenes.luminance(ctx.get(WITHOUT), mask) + " behind it");
                    return PackScenes.count(mask) > SEEN / 2;
                });
    }

    /** Stone between the camera and one checker: the late pass tests against the pack's depth. */
    private static void hiddenByTerrain(ScenarioBuilder s) {
        s.settleMs(800).server("stone in front of one checker", sc -> stone(sc, true));
        PackScenes.waitUntilStill(s, "the stone in place").screenshot("20_graph_behind_stone");
        measureCheckers(s, CHECKER_BEHIND_STONE);
        s.check("the stone hides that checker and leaves the other", ctx -> {
                    int[] before = ctx.get(CHECKER_SEEN);
                    int[] after = ctx.get(CHECKER_BEHIND_STONE);
                    return after[1] < before[1] * 0.2 && after[0] > before[0] * 0.8;
                })
                .server("take it down", sc -> stone(sc, false));
    }

    /**
     * A wall of stone two blocks before CheckerB, five wide and three high: closer to the camera than the sphere, wide
     * enough to cover it wherever in its block the subject stands, short of CheckerA. The subject's axes are the world's
     * (see {@link PackScenes#spawnAndFrame}), so CheckerB stands at the world's +x, on the screen's left.
     */
    private static void stone(ServerContext sc, boolean place) {
        BlockPos centre = sc.get(STONE);
        if (place) {
            Vec3 at = sc.get(PackScenes.SUBJECT_AT);
            centre = sc.put(STONE, BlockPos.containing(at.x + CHECKER_X, at.y + 0.9, at.z - 2));
        } else if (centre == null) {
            return;
        } else {
            sc.state().remove(STONE);
        }
        var block = place ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                sc.level().setBlockAndUpdate(centre.offset(dx, dy, 0), block);
            }
        }
    }

    /** The built-in player model in the checker: deformed, as a pack needs, and casting through the pack's shadows. */
    private static void character(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.server("the built-in player model where the props were", sc -> {
                    Vec3 at = sc.get(PackScenes.SUBJECT_AT);
                    sc.player().connection.teleport(at.x, at.y, at.z - 3, 0f, 0f);
                    PackScenes.spawnAndFrame(sc, PlayerPrefab.ID_STRING, 4.0);
                })
                .timeoutMs(20_000)
                .waitUntil("its tree reaches the client", ctx -> PackScenes.tree(ctx) != null)
                .settleMs(800)
                .step("the checker on every mesh it has", ctx -> wear(ctx, ctx.get(CHECKER_MATERIAL)));
        PackScenes.waitUntilStill(s, "the pack around it")
                .settleMs(600)
                .step("count from here", ctx -> RenderPaths.resetTotals())
                .step("let it draw", ctx -> ctx.put(WITH, EsUiTest.screenSnapshot()))
                .step("count its shadow", IrisCustomShaderScenario::countShadow)
                .screenshot("30_character_in_a_graph");
        PackScenes.change(s, "take it away", ctx -> PackScenes.tree(ctx).root().setVisible(false))
                .step("photograph without it", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back", ctx -> PackScenes.tree(ctx).root().setVisible(true))
                .check("it draws the graph, deformed", ctx -> {
                    int[] with = ctx.get(WITH);
                    // the body stands 1.8 high from its feet: a sphere around its middle holds it
                    Vec3 middle = PackScenes.tree(ctx).root().levelPosition(1f).add(0, 0.9, 0);
                    boolean[] mask = PackScenes.within(ctx, PackScenes.mask(with, ctx.get(WITHOUT)), middle, 1.2);
                    int covered = PackScenes.count(mask);
                    int checker = checker(with, mask);
                    ctx.log("it covers " + covered + " pixels, " + checker + " in the checker's magenta; "
                            + RenderPaths.summary() + ", plain " + RenderPaths.plainFallbacks());
                    return covered > SEEN / 2
                            && checker > covered / 4
                            && RenderPaths.total(RenderPath.COMPUTE_DEFORMED) > 0
                            && RenderPaths.plainFallbacks() == 0;
                })
                .check(
                        "writing no depth, it is not drawn into the shadow map",
                        ctx -> ctx.<Integer>get(SHADOW_DRAWS) == 0);
        PackScenes.change(s, "a checker that does write it", ctx -> wear(ctx, ctx.get(SOLID_MATERIAL)))
                .step("count its shadow", IrisCustomShaderScenario::countShadow)
                .check("it casts its shadow through the pack's shadow program", ctx -> {
                    int draws = ctx.get(SHADOW_DRAWS);
                    int entries = ctx.get(SHADOW_ENTRIES);
                    ctx.put(SHADOW_DRAWS_ON, draws);
                    if (!PackScenes.packShadowsEntities()) {
                        ctx.log("this pack draws no entities into a shadow map");
                        return draws == 0 && entries == 0;
                    }
                    return draws > 0;
                });
        PackScenes.change(s, "its renderers' Cast Shadow off", ctx -> renderers(ctx)
                        .forEach(r -> r.setCastShadow(false)))
                .step("count its shadow again", IrisCustomShaderScenario::countShadow)
                .check("and then nothing of it reaches the shadow map", ctx -> {
                    int draws = ctx.get(SHADOW_DRAWS);
                    int entries = ctx.get(SHADOW_ENTRIES);
                    if (ctx.<Integer>get(SHADOW_DRAWS_ON) == 0) {
                        ctx.log("not judged: it cast nothing with Cast Shadow on either");
                    }
                    return draws == 0 && entries == 0;
                });
    }

    private static void wear(TestContext ctx, String material) {
        for (MeshRendererBase renderer : renderers(ctx)) {
            String[] materials = new String[Math.max(1, renderer.materials().length)];
            Arrays.fill(materials, material);
            renderer.setMaterials(materials);
        }
    }

    private static void countShadow(TestContext ctx) {
        ctx.put(SHADOW_DRAWS, IrisDrawCall.shadowDrawsLastFrame());
        ctx.put(SHADOW_ENTRIES, IrisDrawCall.shadowEntriesLastFrame());
        ctx.log("shadow pass: reached us " + IrisDrawCall.shadowEntriesLastFrame() + " time(s), drew "
                + IrisDrawCall.shadowDrawsLastFrame() + "; pack shadows entities " + PackScenes.packShadowsEntities());
    }

    private static List<MeshRendererBase> renderers(TestContext ctx) {
        PrefabInstance tree = PackScenes.tree(ctx);
        ctx.require("it is on this side", tree != null);
        List<MeshRendererBase> renderers =
                tree.root().getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
        ctx.require("it has meshes", !renderers.isEmpty());
        return renderers;
    }

    /**
     * What each checker covers, from the frame with both against the frame without each, and how much of that is in the
     * checker's magenta: {A's pixels, B's pixels, A's magenta, B's magenta}.
     */
    private static void measureCheckers(ScenarioBuilder s, String into) {
        s.step("photograph both checkers", ctx -> ctx.put(WITH, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "take the first away", ctx -> PackScenes.visible(ctx, CHECKER_A, false))
                .step("photograph without it", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, take the second away", ctx -> {
                    PackScenes.visible(ctx, CHECKER_A, true);
                    PackScenes.visible(ctx, CHECKER_B, false);
                })
                // what follows waits for the pack to take the second back in
                .step("photograph without it, bring it back, and measure", ctx -> {
                    int[] with = ctx.get(WITH);
                    boolean[] a = PackScenes.mask(ctx, with, ctx.get(WITHOUT), CHECKER_A, RADIUS);
                    boolean[] b = PackScenes.mask(ctx, with, EsUiTest.screenSnapshot(), CHECKER_B, RADIUS);
                    PackScenes.visible(ctx, CHECKER_B, true);
                    int[] seen = {PackScenes.count(a), PackScenes.count(b), checker(with, a), checker(with, b)};
                    ctx.log("CheckerA covers " + seen[0] + " pixels, " + seen[2]
                            + " in the checker's magenta; CheckerB " + seen[1] + ", " + seen[3]);
                    ctx.put(into, seen);
                });
    }

    /**
     * Pixels under the mask in the checker's magenta, by hue alone (red and blue over green): half the checker. Its cyan
     * is left out, a hue a pack can tone the sky's blue towards.
     */
    private static int checker(int[] screen, boolean[] mask) {
        int count = 0;
        for (int i = 0; i < mask.length && i < screen.length; i++) {
            int r = PackScenes.red(screen[i]);
            int g = PackScenes.green(screen[i]);
            int b = PackScenes.blue(screen[i]);
            if (mask[i] && r - g > 25 && b - g > 25) {
                count++;
            }
        }
        return count;
    }

    private static void sphere(ESObject root, String name, float x, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, 0.9f, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
    }
}
