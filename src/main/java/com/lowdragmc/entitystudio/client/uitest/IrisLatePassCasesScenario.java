package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * <b>Places the late pass under a shader pack may go wrong</b> (design doc 77 §3.5):
 * <ul>
 *   <li>The first-person hand. A pack whose own passes would misread what the late pass leaves in its target has the
 *       late layer laid over its finished frame instead, after the hand: a graph behind the hand may come out over it.
 *       A big sphere wearing a graph stands behind the hand; where the hand is, none of its colour may come through.</li>
 *   <li>A morphed mesh in es:lit: its own copy of the deformed vertices, drawn by the pack's program like the rest of
 *       the level, grown on screen as its weight says, and not in the late pass.</li>
 *   <li>Under water, an es:lit sphere and the morphed one are both seen through the surface. A graph is not: the late
 *       pass tests against the pack's depth once the water has written its own (doc 77 §8.4, accepted).</li>
 * </ul>
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_late_cases verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_late_cases",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisLatePassCasesScenario implements UIScenario {

    private static final String CHECKER = "es_uitest:iris_late_checker";

    private static final String BACKDROP = "Backdrop";
    private static final String UNDER_LIT = "UnderLit";
    private static final String MORPHED = "Morphed";
    static final String GROW = "Grow";

    private static final String PREFAB = "es.iris_late_cases.prefab";
    private static final String POOL = "es.iris_late_cases.pool";
    private static final String HAND = "es.iris_late_cases.hand";
    private static final String NO_SPHERE = "es.iris_late_cases.no_sphere";
    private static final String NEITHER = "es.iris_late_cases.neither";
    private static final String NEITHER_AGAIN = "es.iris_late_cases.neither_again";
    private static final String BOTH = "es.iris_late_cases.both";
    private static final String NO_MORPHED = "es.iris_late_cases.no_morphed";
    private static final String PLAIN = "es.iris_late_cases.plain";
    private static final String GROWN = "es.iris_late_cases.grown";
    private static final String GROWN_LATE = "es.iris_late_cases.grown_late";

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_late_cases_white");

    private static final float RADIUS = 0.85f;
    private static final float BACKDROP_SCALE = 3f;
    private static final double BACKDROP_BACK = 3.2;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("unregister the graph", ctx -> ShaderGraphs.unregister(CHECKER));
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardown("the hand drawn, the GUI hidden as the others have it", ctx -> {
            ctx.mc().gameRenderer.setRenderHand(true);
            ctx.mc().options.hideGui = true;
        });
        s.teardownServer("take the pool down", sc -> pool(sc, false));
        PackScenes.requirePack(s);

        s.step(
                "register a checker graph; a big sphere wearing it, a small es:lit one, and a morphed es:lit one",
                ctx -> {
                    ShaderGraphs.register(CHECKER, IrisCustomShaderScenario.lateChecker());
                    PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
                    String mesh = ShaderGraphScenario.write(
                            ctx,
                            MeshResource.INSTANCE,
                            "LateSphere",
                            IrisPbrScenario.uvSphere("LateSphere", RADIUS, 32, 20));
                    String checker = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "LateChecker",
                            MaterialData.defaultMaterial("LateChecker").withShader(CHECKER));
                    String lit = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "LateLit",
                            MaterialData.defaultMaterial("LateLit")
                                    .withParam(
                                            BuiltinShaders.BASE_COLOR,
                                            MaterialValue.texture(
                                                    TextureBinding.of(new GameTextureSource(WHITE, false)))));
                    ESObject root = new ESObject("LateCases");
                    sphere(root, BACKDROP, 0f, BACKDROP_SCALE, mesh, checker);
                    sphere(root, UNDER_LIT, -1.5f, 1f, mesh, lit);
                    String grown =
                            ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "LateMorphed", morphedSphere());
                    sphere(root, MORPHED, 1.5f, 1f, grown, lit);
                    ctx.put(PREFAB, EsFixtures.writePrefab("LateCases", root));
                });

        hand(s);
        morphed(s);
        underWater(s);
        EsUiTest.clearSubjects(s);
    }

    private static void hand(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("in the air at noon, flying, the big sphere before the camera", sc -> {
                    PackScenes.lift(sc, 6000);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), BACKDROP_BACK);
                    var player = sc.player();
                    player.getAbilities().flying = true;
                    player.onUpdateAbilities();
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> PackScenes.renderer(ctx, BACKDROP) != null)
                .step("none of them yet; the hand drawn, as a player has it", ctx -> {
                    PackScenes.visible(ctx, UNDER_LIT, false);
                    PackScenes.visible(ctx, MORPHED, false);
                    PackScenes.visible(ctx, BACKDROP, false);
                    ctx.mc().options.hideGui = false;
                    ctx.mc().gameRenderer.setRenderHand(true);
                });
        // something this large and bright keeps the pack from coming to the exposure it has without it
        PackScenes.waitUntilStill(s, "the pack at noon").step("the big sphere, casting no shadow on the hand", ctx -> {
            PackScenes.visible(ctx, BACKDROP, true);
            PackScenes.renderer(ctx, BACKDROP).setCastShadow(false);
        });
        PackScenes.waitUntilStill(s, "the sphere at noon")
                .step("photograph the hand before the sphere", ctx -> ctx.put(HAND, EsUiTest.screenSnapshot()))
                .screenshot("10_hand_before_a_graph");
        PackScenes.change(s, "both away", ctx -> {
                    PackScenes.visible(ctx, BACKDROP, false);
                    ctx.mc().gameRenderer.setRenderHand(false);
                })
                .step("photograph neither", ctx -> ctx.put(NEITHER, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "the hand back", ctx -> ctx.mc().gameRenderer.setRenderHand(true))
                .step("photograph the hand alone", ctx -> ctx.put(NO_SPHERE, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "and away again", ctx -> ctx.mc().gameRenderer.setRenderHand(false))
                .step("photograph neither again", ctx -> ctx.put(NEITHER_AGAIN, EsUiTest.screenSnapshot()))
                .step("the hand and the sphere back", ctx -> {
                    ctx.mc().gameRenderer.setRenderHand(true);
                    PackScenes.visible(ctx, BACKDROP, true);
                })
                .check("the hand stays over the graph", ctx -> {
                    // where the hand is, found with nothing behind it; then how much of it turns the checker's magenta
                    // with the sphere behind. Not "how much of it changes": a pack's bloom and exposure follow a
                    // bright sphere filling the view, and the hand with them
                    int[] before = ctx.get(HAND);
                    int[] alone = ctx.get(NO_SPHERE);
                    boolean[] hand = PackScenes.inner(ctx, outside(alone, ctx.get(NEITHER), ctx.get(NEITHER_AGAIN)), 4);
                    int handPixels = PackScenes.count(hand);
                    int magenta = 0;
                    for (int i = 0; i < hand.length && i < before.length && i < alone.length; i++) {
                        if (hand[i] && magenta(before[i]) && !magenta(alone[i])) {
                            magenta++;
                        }
                    }
                    ctx.log("the hand covers " + handPixels + " pixels; " + magenta
                            + " of them turn the checker's magenta with the sphere behind");
                    ctx.require("the hand is drawn", handPixels > 2000);
                    return magenta < handPixels * 0.05;
                });
    }

    /**
     * Where a picture is not between the one before it and the one after it, in one channel at least: clouds and an
     * exposure that drift by are.
     */
    private static boolean[] outside(int[] picture, int[] earlier, int[] later) {
        boolean[] outside = new boolean[picture.length];
        for (int i = 0; i < picture.length; i++) {
            int p = picture[i];
            int a = earlier[i];
            int b = later[i];
            outside[i] = outside(PackScenes.red(p), PackScenes.red(a), PackScenes.red(b))
                    || outside(PackScenes.green(p), PackScenes.green(a), PackScenes.green(b))
                    || outside(PackScenes.blue(p), PackScenes.blue(a), PackScenes.blue(b));
        }
        return outside;
    }

    private static boolean outside(int value, int one, int other) {
        return value < Math.min(one, other) - PackScenes.TOLERANCE
                || value > Math.max(one, other) + PackScenes.TOLERANCE;
    }

    private static boolean magenta(int abgr) {
        int g = PackScenes.green(abgr);
        return PackScenes.red(abgr) - g > 25 && PackScenes.blue(abgr) - g > 25;
    }

    private static void morphed(ScenarioBuilder s) {
        s.step("only the morphed sphere, as authored; the GUI and the hand hidden", ctx -> {
            PackScenes.visible(ctx, BACKDROP, false);
            PackScenes.visible(ctx, MORPHED, true);
            ctx.mc().options.hideGui = true;
        });
        PackScenes.waitUntilStill(s, "the morphed sphere")
                .step("photograph it", ctx -> ctx.put(PLAIN, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "grow it", ctx -> PackScenes.renderer(ctx, MORPHED).setMorphWeight(GROW, 1f))
                .step("photograph it grown, and count the late draws", ctx -> {
                    ctx.put(GROWN, EsUiTest.screenSnapshot());
                    ctx.put(GROWN_LATE, LatePass.drawsLastFrame());
                })
                .screenshot("15_morphed");
        PackScenes.change(s, "it away", ctx -> PackScenes.visible(ctx, MORPHED, false))
                .check("a morphed mesh is drawn by the pack, as it is deformed", ctx -> {
                    int[] none = EsUiTest.screenSnapshot();
                    int plain = PackScenes.count(PackScenes.mask(ctx, ctx.get(PLAIN), none, MORPHED, RADIUS + 0.2));
                    int grown = PackScenes.count(PackScenes.mask(ctx, ctx.get(GROWN), none, MORPHED, RADIUS + 0.2));
                    int late = ctx.get(GROWN_LATE);
                    ctx.log("the sphere covers " + plain + " pixels, grown " + grown + "; late draws " + late);
                    // 0.2 further out on a radius of 0.85 covers half as much again
                    return plain > 1000 && grown > plain * 1.3 && late == 0;
                });
    }

    /** The sphere with one morph target pushing every vertex 0.2 out along its normal. */
    static Mesh morphedSphere() {
        SubMesh sphere = IrisPbrScenario.uvSphere("LateMorphed", RADIUS, 32, 20).submesh(0);
        float[] normals = sphere.normals();
        int[] vertices = new int[sphere.vertexCount()];
        float[] deltas = new float[normals.length];
        for (int v = 0; v < vertices.length; v++) {
            vertices[v] = v;
        }
        for (int i = 0; i < deltas.length; i++) {
            deltas[i] = normals[i] * 0.2f;
        }
        return new Mesh("LateMorphed", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(
                    0,
                    sphere.positions(),
                    normals,
                    sphere.uv0(),
                    null,
                    null,
                    null,
                    sphere.indices(),
                    new MorphTarget[] {new MorphTarget(GROW, vertices, deltas, null)})
        });
    }

    private static void underWater(ScenarioBuilder s) {
        s.setGameMode(GameType.SPECTATOR)
                .step("the es:lit sphere and the grown one; the GUI hidden again", ctx -> {
                    PackScenes.visible(ctx, BACKDROP, false);
                    PackScenes.visible(ctx, MORPHED, true);
                    PackScenes.visible(ctx, UNDER_LIT, true);
                    ctx.mc().options.hideGui = true;
                })
                .server("a pool of water over them, the camera above it looking down", sc -> {
                    pool(sc, true);
                    Vec3 at = sc.get(PackScenes.SUBJECT_AT);
                    // eye 4.6 over the spheres and 4.5 before them: looking down at them through the surface
                    sc.player().connection.teleport(at.x, at.y + 5.5 - 1.62, at.z - 4.5, 0f, 45f);
                });
        PackScenes.waitUntilStill(s, "the pool")
                .step("photograph both under the water", ctx -> ctx.put(BOTH, EsUiTest.screenSnapshot()))
                .screenshot("20_under_water");
        PackScenes.change(s, "the grown one away", ctx -> PackScenes.visible(ctx, MORPHED, false))
                .step("photograph without it", ctx -> ctx.put(NO_MORPHED, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "it back, the other away", ctx -> {
                    PackScenes.visible(ctx, MORPHED, true);
                    PackScenes.visible(ctx, UNDER_LIT, false);
                })
                .check("both are seen through the water", ctx -> {
                    int[] both = ctx.get(BOTH);
                    int morphed =
                            PackScenes.count(PackScenes.mask(ctx, both, ctx.get(NO_MORPHED), MORPHED, RADIUS + 0.2));
                    int lit =
                            PackScenes.count(PackScenes.mask(ctx, both, EsUiTest.screenSnapshot(), UNDER_LIT, RADIUS));
                    PackScenes.visible(ctx, UNDER_LIT, true);
                    ctx.log("under the water, the es:lit sphere covers " + lit + " pixels, the grown one " + morphed);
                    return lit > 1000 && morphed > 1000;
                });
    }

    /**
     * Water over the two small spheres, three blocks deep over their tops, in a glass basin so it stays; its corners kept
     * so the teardown takes all of it down.
     */
    private static void pool(ServerContext sc, boolean place) {
        BlockPos[] corners = sc.get(POOL);
        if (place) {
            Vec3 at = sc.get(PackScenes.SUBJECT_AT);
            BlockPos min = BlockPos.containing(at.x - 3, at.y - 1, at.z - 2);
            BlockPos max = BlockPos.containing(at.x + 3, at.y + 3, at.z + 2);
            corners = sc.put(POOL, new BlockPos[] {min.offset(-1, -1, -1), max.offset(1, 0, 1)});
            for (BlockPos pos : BlockPos.betweenClosed(corners[0], corners[1])) {
                boolean inside = pos.getX() >= min.getX()
                        && pos.getX() <= max.getX()
                        && pos.getY() >= min.getY()
                        && pos.getZ() >= min.getZ()
                        && pos.getZ() <= max.getZ();
                sc.level()
                        .setBlockAndUpdate(
                                pos, inside ? Blocks.WATER.defaultBlockState() : Blocks.GLASS.defaultBlockState());
            }
        } else if (corners != null) {
            sc.state().remove(POOL);
            for (BlockPos pos : BlockPos.betweenClosed(corners[0], corners[1])) {
                sc.level().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void sphere(ESObject root, String name, float x, float scale, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, 0.9f, 0f);
        child.transform().localScale(scale, scale, scale);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
    }
}
