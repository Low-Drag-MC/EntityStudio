package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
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
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.joml.Matrix4f;

/**
 * Back faces of a two-sided material lit facing the camera (doc 37 §10), with or without a shader pack. Yellow panels in
 * the air at noon, seen from above:
 *
 * <ul>
 *   <li>{@code Up}: one-sided, facing up — how the top of a surface looks;
 *   <li>{@code Misnormalled}: one-sided, facing up, its normals pointing down — the control: it must come out darker, or
 *       this light cannot tell a face lit from above from one lit from below and the rest prove nothing;
 *   <li>{@code Back}: two-sided, facing down — what is seen is its back;
 *   <li>{@code BackToBack}: two-sided, one face up and one down in the same place, as an imported floor can be;
 *   <li>{@code GraphUp} and {@code GraphBack}: the same up and back in a shader graph's lit surface, which lights by the
 *       normal in its fragment stage rather than {@code es:lit}'s vertex colour, and {@code GraphMisnormalled} its
 *       control;
 *   <li>{@code Mirrored} and {@code MirroredOneSided}: {@code Up}'s mesh on an object scaled by -1 along x, two-sided
 *       and one-sided. Mirrored, its faces are wound the other way round on the screen: the side seen is still the top.
 * </ul>
 *
 * The backs must look like their fronts. Each is measured over the pixels it covers, found by photographing the frame
 * without it.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_two_sided_light -PldTestHeadless
 *   SCENARIO=es_two_sided_light bash tools/iris_pack_sweep.sh photon
 * </pre>
 */
@LDLRegisterClient(
        name = "es_two_sided_light",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TwoSidedLightScenario implements UIScenario {

    private static final String UP = "Up";
    private static final String MISNORMALLED = "Misnormalled";
    private static final String BACK = "Back";
    private static final String BACK_TO_BACK = "BackToBack";
    private static final String GRAPH_UP = "GraphUp";
    private static final String GRAPH_BACK = "GraphBack";
    private static final String GRAPH_MISNORMALLED = "GraphMisnormalled";
    private static final String MIRRORED = "Mirrored";
    private static final String MIRRORED_ONE_SIDED = "MirroredOneSided";
    private static final String[] PANELS = {
        UP, MISNORMALLED, BACK, BACK_TO_BACK, GRAPH_UP, GRAPH_BACK, GRAPH_MISNORMALLED, MIRRORED, MIRRORED_ONE_SIDED
    };

    private static final String PREFAB = "es.two_sided.prefab";
    private static final String ALL = "es.two_sided.all";
    private static final String LIGHT = "es.two_sided.light";

    /**
     * Yellow: a panel is found by what taking it away changes, and grey lit by a warm sun can come out the colour of the
     * fogged ground behind it (Robobo's). Bright, as a pack adds light of its own whatever the colour (sky, haze): on a
     * dark one, that light is most of what is measured, and lit from above or below looks much the same.
     */
    private static final ResourceLocation YELLOW =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_two_sided_yellow");

    private static final float HALF = 0.75f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));

        s.step("author the panels", ctx -> {
            ctx.log("pack '" + IrisCompat.packName() + "', in use " + IrisCompat.isUsingShaderPack());
            PackScenes.registerSolidTexture(YELLOW, 0xFF_30_C0_E0);
            String oneSided =
                    ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, "TwoSidedTestOne", yellow("One"));
            String twoSided = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "TwoSidedTestTwo",
                    yellow("Two").withTwoSided(true));
            // the dissolve graph with nothing dissolved and no edge: its lit surface alone
            String graph = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "TwoSidedTestGraph",
                    yellow("Graph")
                            .withShader(BuiltinShaderGraphs.DISSOLVE)
                            .withParam(BuiltinShaderGraphs.PROGRESS, MaterialValue.scalar(0f))
                            .withParam(BuiltinShaderGraphs.EDGE_WIDTH, MaterialValue.scalar(0f))
                            .withTwoSided(true));
            String up = panelMesh(ctx, UP, new Quad(true, 1f));
            String back = panelMesh(ctx, BACK, new Quad(false, -1f));
            String misnormalled = panelMesh(ctx, MISNORMALLED, new Quad(true, -1f));
            ESObject root = new ESObject("TwoSidedTest");
            panel(root, UP, -5f, 1f, up, oneSided);
            panel(root, MISNORMALLED, -3f, 1f, misnormalled, oneSided);
            panel(root, BACK, -1f, 1f, back, twoSided);
            panel(
                    root,
                    BACK_TO_BACK,
                    1f,
                    1f,
                    panelMesh(ctx, BACK_TO_BACK, new Quad(true, 1f), new Quad(false, -1f)),
                    twoSided);
            panel(root, GRAPH_UP, 3f, 1f, up, graph);
            panel(root, GRAPH_BACK, 5f, 1f, back, graph);
            // a row behind: on the same plane, nothing in front of it hides it from above
            panel(root, GRAPH_MISNORMALLED, 4f, 3f, misnormalled, graph);
            panel(root, MIRRORED, -4f, 3f, up, twoSided).transform().localScale(-1f, 1f, 1f);
            panel(root, MIRRORED_ONE_SIDED, 0f, 3f, up, oneSided).transform().localScale(-1f, 1f, 1f);
            ctx.put(PREFAB, EsFixtures.writePrefab("TwoSidedTest", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, above the panels", sc -> {
                    PackScenes.lift(sc, 6000);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 5.0);
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, BACK_TO_BACK) != null);
        PackScenes.waitUntilStill(s, "the panels").step("photograph them all", ctx -> {
            ctx.put(ALL, EsUiTest.screenSnapshot());
            ctx.put(LIGHT, new double[PANELS.length]);
            RenderPaths.resetTotals();
        });
        for (int i = 0; i < PANELS.length; i++) {
            int panel = i;
            PackScenes.change(s, "take " + PANELS[i] + " away", ctx -> PackScenes.visible(ctx, PANELS[panel], false))
                    .step("measure it, and bring it back", ctx -> {
                        boolean[] covered = PackScenes.mask(
                                ctx, ctx.get(ALL), EsUiTest.screenSnapshot(), PANELS[panel], HALF * 1.5);
                        boolean[] inside = PackScenes.inner(ctx, covered, 4);
                        ctx.<double[]>get(LIGHT)[panel] = PackScenes.luminance(ctx.<int[]>get(ALL), inside);
                        ctx.log(PANELS[panel] + ": " + PackScenes.count(inside) + " px, luminance "
                                + String.format("%.1f", ctx.<double[]>get(LIGHT)[panel]));
                        ctx.require(PANELS[panel] + " is seen", PackScenes.count(inside) > 2000);
                        PackScenes.visible(ctx, PANELS[panel], true);
                    });
        }

        s.group("back faces lit facing the camera", g -> g.check(
                        "the light tells a face lit from above from one lit from below", ctx -> {
                            double[] light = ctx.get(LIGHT);
                            return control(ctx, light[0], light[1]);
                        })
                .check("a two-sided face seen from behind is lit as the top of the surface", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return asTop(light[2], light[0], light[1]);
                })
                .check("two faces back to back are lit as one", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return asTop(light[3], light[0], light[1]);
                })
                .check("a shader graph's own program drew them, not es:lit in its place", ctx -> {
                    ctx.log("plain " + RenderPaths.plainFallbacks());
                    return RenderPaths.plainFallbacks() == 0;
                })
                .check("and its light tells above from below too", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return control(ctx, light[4], light[6]);
                })
                .check("and in a shader graph, a back is lit as its front", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return asTop(light[5], light[4], light[6]);
                })
                .check("a mirrored two-sided face is lit as the top it shows", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return asTop(light[7], light[0], light[1]);
                })
                .check("and a mirrored one-sided face is not culled for its back, and lit as its top", ctx -> {
                    double[] light = ctx.get(LIGHT);
                    return asTop(light[8], light[0], light[1]);
                }));
        EsUiTest.clearSubjects(s);
    }

    private static boolean tellsSides(double top, double under) {
        return under < top * 0.75;
    }

    /**
     * Whether a control came out darker. Under a pack, one that did not passes, and the rest are asked only to look like
     * the top: a pack may light by a normal of its own (from the depth, say), so that nothing here is ours, or add so
     * much light of its own that the sides come close.
     */
    private static boolean control(TestContext ctx, double top, double under) {
        if (tellsSides(top, under)) {
            return true;
        }
        ctx.log(String.format(
                "the light does not tell the sides apart (%.1f under %.1f): each is asked only to look like the top",
                under, top));
        return IrisCompat.isUsingShaderPack();
    }

    /**
     * Within a third of the way from {@code top} to {@code under}, the same surface lit from below: a pack's vignette and
     * ambient occlusion move a panel by where it stands on the screen, a side by the whole of that gap. Where the light
     * does not tell the two apart, within half of {@code top} (where it stands moves it by a third there): it has not
     * gone black.
     */
    private static boolean asTop(double seen, double top, double under) {
        double room = tellsSides(top, under) ? (top - under) / 3 : top / 2;
        return Math.abs(seen - top) < room;
    }

    private static MaterialData yellow(String name) {
        return MaterialData.defaultMaterial("TwoSidedTest" + name)
                .withParam(
                        BuiltinShaders.BASE_COLOR,
                        MaterialValue.texture(TextureBinding.of(new GameTextureSource(YELLOW, false))));
    }

    /** A square in the XZ plane wound to face up or down, its normals pointing {@code normalY}. */
    private record Quad(boolean facingUp, float normalY) {}

    private static String panelMesh(TestContext ctx, String name, Quad... quads) {
        float[] corners = {-HALF, 0, -HALF, -HALF, 0, HALF, HALF, 0, HALF, HALF, 0, -HALF};
        float[] positions = new float[quads.length * 12];
        float[] normals = new float[quads.length * 12];
        float[] uv0 = new float[quads.length * 8];
        int[] indices = new int[quads.length * 6];
        for (int q = 0; q < quads.length; q++) {
            System.arraycopy(corners, 0, positions, q * 12, 12);
            for (int v = 0; v < 4; v++) {
                normals[q * 12 + v * 3 + 1] = quads[q].normalY();
            }
            int[] winding = quads[q].facingUp() ? new int[] {0, 1, 2, 0, 2, 3} : new int[] {0, 2, 1, 0, 3, 2};
            for (int i = 0; i < 6; i++) {
                indices[q * 6 + i] = winding[i] + q * 4;
            }
        }
        Mesh mesh = new Mesh("TwoSided" + name, new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, uv0, null, null, null, indices)
        });
        return ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "TwoSided" + name, mesh);
    }

    private static ESObject panel(ESObject root, String name, float x, float z, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, -1.5f, z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
        return child;
    }
}
