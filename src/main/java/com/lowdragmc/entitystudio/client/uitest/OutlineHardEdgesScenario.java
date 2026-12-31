package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The built-in outline on a model whose every face has normals of its own</b> goes all the way round it, as it does
 * round a smooth one, and nowhere on it: a cube on its corner, whole, in two halves, turned by a shape, by a bone in the
 * vertex shader, and in the pool; and a lens, as sharp as no cube is.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_outline_hard_edges verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_outline_hard_edges",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class OutlineHardEdgesScenario implements UIScenario {

    private static final String SMOOTH = "Smooth";
    private static final String RIGID = "Rigid";
    private static final String STACKED = "Stacked";
    private static final String LENS = "Lens";
    private static final String SHAPED = "Shaped";
    private static final String SKINNED = "Skinned";
    private static final String BONE = "OutlineEdgesBone";
    private static final Quaternionf BOUND = new Quaternionf().rotationZ((float) Math.toRadians(-30));
    private static final String TURNED = "turned";
    private static final String TIPPED = "tipped";

    private static final String PLACED = "es.outline_edges.placed";
    private static final String CLOUDS_WAS = "es.outline_edges.clouds_was";
    private static final String OUTLINE = "es.outline_edges.outline";
    private static final String NONE = "es.outline_edges.none";
    private static final String BARE = "es.outline_edges.bare";
    private static final String OUTLINED = "es.outline_edges.outlined";
    private static final String CUBE = "es.outline_edges.cube";
    private static final String FLAT = "es.outline_edges.flat";

    private static final float WIDTH = 0.06f;
    private static final float AHEAD = 4f;
    /** How far out of the body's silhouette the outline is looked for, of its own width. */
    private static final float LOOKED_FOR = 0.5f;

    private static final int DARKER = 64;
    /** Pixels a pack moves what it draws by to smooth its edges, and some. */
    private static final int EDGE = 3;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the bodies gone, the pool as it decides, the clouds back", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            DeformPolicy.forceDeform(null);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air at noon", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 6000");
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, 0f);
        });
        PackScenes.waitUntilThere(s).settleMs(2000).step("the bodies before a wall, none shown", ctx -> {
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            ctx.put(PLACED, place(ctx));
        });
        PackScenes.waitUntilStill(s, "the wall").step("photograph it", ctx -> ctx.put(NONE, EsUiTest.screenSnapshot()));

        around(s, SMOOTH, "a smooth body", false, RenderPath.RIGID);
        around(s, RIGID, "a cube", false, RenderPath.RIGID);
        s.step("keep the cube's", ctx -> ctx.put(CUBE, outline(ctx)));
        around(s, STACKED, "the two halves of a cube", false, RenderPath.RIGID);
        s.check("the halves' outline is the whole cube's", ctx -> {
            boolean[] whole = ctx.get(CUBE), halves = outline(ctx);
            int differ = 0;
            for (int i = 0; i < whole.length; i++) {
                differ += whole[i] != halves[i] ? 1 : 0;
            }
            int all = PackScenes.count(whole);
            ctx.log(differ + " pixel(s) differ, of an outline of " + all);
            return differ < all * 0.03;
        });
        around(s, LENS, "a lens", false, RenderPath.RIGID);
        // the first shape's when the copy's hull is made, the second's when it is already there
        for (String shape : List.of(TURNED, TIPPED)) {
            s.step("a cube, " + shape + " by its shape", ctx -> {
                for (String each : List.of(TURNED, TIPPED)) {
                    renderer(ctx, SHAPED).setMorphWeight(each, each.equals(shape) ? 1f : 0f);
                }
            });
            around(s, SHAPED, "a cube " + shape + " by its shape", false, RenderPath.RIGID);
        }
        around(s, SKINNED, "a cube on a bone", false, RenderPath.VERTEX_SKINNED);
        if (GlCaps.canDeformOnGpu()) {
            around(s, SKINNED, "a cube on a bone, in the pool", true, RenderPath.COMPUTE_DEFORMED);
        }
        s.step("the bone scaled to nothing along one axis", ctx -> {
            PrefabInstance tree = ctx.get(PLACED);
            tree.root().findAllByName(BONE).get(0).transform().localScale(0f, 1f, 1f);
        });
        around(s, SKINNED, "a cube its bone flattens", false, RenderPath.VERTEX_SKINNED);
        if (GlCaps.canDeformOnGpu()) {
            s.step("keep it bare", ctx -> ctx.put(FLAT, ctx.get(BARE)));
            around(s, SKINNED, "a cube its bone flattens, in the pool", true, RenderPath.COMPUTE_DEFORMED);
            s.check("what is left of it is lit as it was", ctx -> {
                if (IrisCompat.isUsingShaderPack()) {
                    ctx.log("not looked at: a pack lights the one in the pool, our programs the other");
                    return true;
                }
                int[] flat = ctx.get(FLAT), pooled = ctx.get(BARE);
                boolean[] seen = PackScenes.mask(pooled, ctx.get(NONE));
                int differ = PackScenes.count(PackScenes.mask(flat, pooled));
                ctx.log(String.format(
                        "%d pixel(s) differ; luminance %.1f, in the pool %.1f",
                        differ, PackScenes.luminance(flat, seen), PackScenes.luminance(pooled, seen)));
                return differ < PackScenes.count(seen) * 0.01;
            });
        }
    }

    private static void around(ScenarioBuilder s, String body, String what, boolean pooled, RenderPath path) {
        s.step(what + ", bare", ctx -> {
            DeformPolicy.forceDeform(pooled);
            for (String each : List.of(SMOOTH, RIGID, STACKED, LENS, SHAPED, SKINNED)) {
                renderer(ctx, each).owner().setVisible(each.equals(body));
            }
            renderer(ctx, body).setOverlayMaterials(List.of(), false, 0);
        });
        PackScenes.waitUntilStill(s, what + ", bare").step("photograph it", ctx -> {
            ctx.put(BARE, EsUiTest.screenSnapshot());
            renderer(ctx, body).setOverlayMaterials(List.of(ctx.<String>get(OUTLINE)), false, 0);
        });
        PackScenes.waitUntilStill(s, what + ", outlined")
                .step("photograph it", ctx -> ctx.put(OUTLINED, EsUiTest.screenSnapshot()))
                .screenshot(what.replaceAll("\\W+", "_"));
        s.check("the outline goes all the way round " + what, ctx -> {
            Vec3 centre = renderer(ctx, body).owner().levelPosition(1f);
            boolean[] silhouette = PackScenes.within(ctx, silhouette(ctx.get(BARE), ctx.get(NONE)), centre, 0.9);
            boolean[] onBody = PackScenes.inner(ctx, silhouette, EDGE);
            boolean[] drawn = PackScenes.mask(ctx.get(OUTLINED), ctx.get(BARE));
            boolean[] ring = ring(ctx, silhouette);
            int around = PackScenes.count(ring);
            int inside = PackScenes.count(silhouette);
            int found = 0;
            int over = 0;
            for (int i = 0; i < ring.length; i++) {
                found += ring[i] && drawn[i] ? 1 : 0;
                over += onBody[i] && drawn[i] ? 1 : 0;
            }
            ctx.log(String.format(
                    "%s: %.1f%% of the %d pixels round it, %d of the %d on it; %s",
                    what, 100.0 * found / around, around, over, inside, RenderPaths.summary()));
            return inside > 20_000
                    && around > 2_000
                    && RenderPaths.lastFrame(IrisCompat.isUsingShaderPack() ? RenderPath.SHADER_PACK : path) > 0
                    && found > around * 0.98
                    && over < inside * 0.0005;
        });
    }

    /** Where the dark body stands before the light wall: the shadow a pack lays round it there is not as dark. */
    private static boolean[] silhouette(int[] with, int[] without) {
        boolean[] dark = new boolean[with.length];
        for (int i = 0; i < dark.length; i++) {
            dark[i] = PackScenes.luminance(without[i]) - PackScenes.luminance(with[i]) > DARKER;
        }
        return dark;
    }

    private static boolean[] outline(TestContext ctx) {
        Vec3 centre = renderer(ctx, RIGID).owner().levelPosition(1f);
        return PackScenes.within(ctx, PackScenes.mask(ctx.get(OUTLINED), ctx.get(BARE)), centre, 1.1);
    }

    /** What lies outside the silhouette, no farther than {@link #LOOKED_FOR} of the outline's width. */
    private static boolean[] ring(TestContext ctx, boolean[] silhouette) {
        double tan = Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
        int width = ctx.mc().getMainRenderTarget().width;
        int height = ctx.mc().getMainRenderTarget().height;
        int reach = Math.max(1, (int) (LOOKED_FOR * WIDTH / AHEAD / tan * height / 2));
        boolean[] outside = new boolean[silhouette.length];
        for (int i = 0; i < outside.length; i++) {
            outside[i] = !silhouette[i];
        }
        boolean[] beyond = PackScenes.inner(ctx, outside, reach);
        // inner() leaves out the screen's own edge, which is not round the body
        for (int y = reach; y < height - reach; y++) {
            for (int x = reach; x < width - reach; x++) {
                beyond[y * width + x] ^= outside[y * width + x];
            }
        }
        return beyond;
    }

    private static PrefabInstance place(TestContext ctx) {
        String grey = painted(ctx, "OutlineEdgesGrey", 0.25f);
        String cube = IrisGraphSurfaceScenario.mesh(ctx, "OutlineEdgesCube", EsFixtures.propCube());
        ctx.put(
                OUTLINE,
                IrisGraphSurfaceScenario.material(
                        ctx,
                        "OutlineEdgesOutline",
                        MaterialData.defaultMaterial("")
                                .withShader(RegistryRefs.pickerRef(BuiltinShaderGraphs.OUTLINE))
                                .withParam(BuiltinShaderGraphs.OUTLINE_WIDTH, MaterialValue.scalar(WIDTH))));
        ESObject root = new ESObject("OutlineEdges");
        // a pack's clouds drift behind them otherwise, between one picture and the next
        ESObject wall = new ESObject("Wall");
        wall.transform().localPosition(0f, 0f, 3f);
        wall.transform().localScale(8f, 8f, 0.5f);
        MeshRendererComponent side = wall.addComponent(new MeshRendererComponent());
        side.setMeshName(cube);
        side.setMaterials(new String[] {painted(ctx, "OutlineEdgesWall", 1f)});
        root.addChild(wall);
        add(
                root,
                SMOOTH,
                new MeshRendererComponent(),
                IrisGraphSurfaceScenario.mesh(
                        ctx, "OutlineEdgesSphere", IrisPbrScenario.uvSphere("OutlineEdgesSphere", 0.7f, 48, 24)),
                grey);
        add(root, RIGID, new MeshRendererComponent(), cube, grey);
        add(
                root,
                STACKED,
                new MeshRendererComponent(),
                IrisGraphSurfaceScenario.mesh(ctx, "OutlineEdgesHalves", halves()),
                grey);
        add(
                root,
                LENS,
                new MeshRendererComponent(),
                IrisGraphSurfaceScenario.mesh(ctx, "OutlineEdgesLens", lens()),
                grey);
        add(
                root,
                SHAPED,
                new MeshRendererComponent(),
                IrisGraphSurfaceScenario.mesh(ctx, "OutlineEdgesShapedCube", shapedCube()),
                grey);
        SkinnedMeshRendererComponent skinned = new SkinnedMeshRendererComponent();
        ESObject body = add(
                root, SKINNED, skinned, IrisGraphSurfaceScenario.mesh(ctx, "OutlineEdgesBoneCube", boneCube()), grey);
        ESObject bone = new ESObject(BONE);
        bone.transform().localRotation(BOUND);
        body.addChild(bone);
        skinned.setBones(new ESObject[] {bone});
        Vec3 eye = ctx.mc().player.getEyePosition();
        return LocalPrefabs.spawn(ctx.mc().level, root, eye.add(0, 0, AHEAD), new Quaternionf(), null);
    }

    private static String painted(TestContext ctx, String name, float grey) {
        return IrisGraphSurfaceScenario.material(
                ctx,
                name,
                MaterialData.defaultMaterial("")
                        .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                        .withParam(BuiltinShaders.TINT, MaterialValue.color(grey, grey, grey, 1f)));
    }

    /** On a corner: its silhouette is six edges, each between a face seen and one turned away. */
    private static ESObject add(ESObject root, String name, MeshRendererBase renderer, String mesh, String material) {
        ESObject body = new ESObject(name);
        body.transform().localRotation(new Quaternionf().rotateX(0.6f).rotateY(0.7f));
        body.setVisible(false);
        body.addComponent(renderer);
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(body);
        return body;
    }

    /** The cube cut across its middle, each half with the face it turns to the other. */
    private static Mesh halves() {
        SubMesh cube = EsFixtures.propCube().submesh(0);
        int vertices = cube.vertexCount();
        int corners = cube.indices().length;
        float[] positions = new float[vertices * 6];
        float[] normals = new float[vertices * 6];
        float[] uv0 = new float[vertices * 4];
        int[] indices = new int[corners * 2];
        for (int half = 0; half < 2; half++) {
            System.arraycopy(cube.positions(), 0, positions, half * vertices * 3, vertices * 3);
            System.arraycopy(cube.normals(), 0, normals, half * vertices * 3, vertices * 3);
            System.arraycopy(cube.uv0(), 0, uv0, half * vertices * 2, vertices * 2);
            for (int v = half * vertices; v < (half + 1) * vertices; v++) {
                positions[v * 3 + 1] = positions[v * 3 + 1] / 2 + (half == 0 ? -0.25f : 0.25f);
            }
            for (int i = 0; i < corners; i++) {
                indices[half * corners + i] = cube.indices()[i] + half * vertices;
            }
        }
        return new Mesh("OutlineEdgesHalves", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, uv0, null, null, null, indices)
        });
    }

    /** Two cones of flat faces, rim to rim, each rising by 2 degrees: at the rim no face looks the way the rim does. */
    private static Mesh lens() {
        int sides = 48;
        int vertices = sides * 2 * 3;
        float height = 0.6f * (float) Math.tan(Math.toRadians(2));
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        int[] indices = new int[vertices];
        Arrays.setAll(indices, i -> i);
        for (int face = 0; face < sides * 2; face++) {
            boolean upper = face < sides;
            Vector3f[] corners = {
                rim(upper ? face + 1 : face, sides),
                rim(upper ? face : face + 1, sides),
                new Vector3f(0f, upper ? height : -height, 0f)
            };
            Vector3f normal = corners[1]
                    .sub(corners[0], new Vector3f())
                    .cross(corners[2].sub(corners[0], new Vector3f()))
                    .normalize();
            for (int c = 0; c < 3; c++) {
                for (int axis = 0; axis < 3; axis++) {
                    positions[(face * 3 + c) * 3 + axis] = corners[c].get(axis);
                    normals[(face * 3 + c) * 3 + axis] = normal.get(axis);
                }
            }
        }
        return new Mesh("OutlineEdgesLens", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, new float[vertices * 2], null, null, null, indices)
        });
    }

    private static Vector3f rim(int corner, int of) {
        double angle = 2 * Math.PI * (corner % of) / of;
        return new Vector3f(0.6f * (float) Math.cos(angle), 0f, 0.6f * (float) Math.sin(angle));
    }

    /** The cube with two shapes that turn it by 45 degrees, its normals with it. */
    private static Mesh shapedCube() {
        SubMesh cube = EsFixtures.propCube().submesh(0);
        Quaternionf turned = new Quaternionf().rotateY((float) Math.PI / 4);
        Quaternionf tipped = new Quaternionf().rotateX((float) Math.PI / 4);
        return new Mesh("OutlineEdgesShapedCube", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(
                    0,
                    cube.positions(),
                    cube.normals(),
                    cube.uv0(),
                    null,
                    null,
                    null,
                    cube.indices(),
                    new MorphTarget[] {shape(TURNED, cube, turned), shape(TIPPED, cube, tipped)})
        });
    }

    private static MorphTarget shape(String name, SubMesh of, Quaternionf turn) {
        int[] vertices = new int[of.vertexCount()];
        Arrays.setAll(vertices, v -> v);
        return new MorphTarget(name, vertices, deltas(of.positions(), turn), deltas(of.normals(), turn));
    }

    private static float[] deltas(float[] vectors, Quaternionf turn) {
        float[] deltas = turned(vectors, turn);
        for (int i = 0; i < vectors.length; i++) {
            deltas[i] -= vectors[i];
        }
        return deltas;
    }

    private static float[] turned(float[] vectors, Quaternionf turn) {
        float[] turned = new float[vectors.length];
        Vector3f vector = new Vector3f();
        for (int i = 0; i < vectors.length; i += 3) {
            vector.set(vectors[i], vectors[i + 1], vectors[i + 2]).rotate(turn);
            turned[i] = vector.x;
            turned[i + 1] = vector.y;
            turned[i + 2] = vector.z;
        }
        return turned;
    }

    /** The cube and its bone bound both turned: no normal along the bone is one that 8 bits hold as it is. */
    private static Mesh boneCube() {
        SubMesh cube = EsFixtures.propCube().submesh(0);
        Matrix4f inverseBind = new Matrix4f().rotation(BOUND).invert();
        int vertices = cube.vertexCount();
        float[] weights = new float[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            weights[v * 4] = 1f;
        }
        return new Mesh("OutlineEdgesBoneCube", new String[] {BONE}, new Matrix4f[] {inverseBind}, new SubMesh[] {
            new SubMesh(
                    0,
                    turned(cube.positions(), BOUND),
                    turned(cube.normals(), BOUND),
                    cube.uv0(),
                    null,
                    new byte[vertices * 4],
                    weights,
                    cube.indices())
        });
    }

    private static MeshRendererBase renderer(TestContext ctx, String name) {
        PrefabInstance tree = ctx.get(PLACED);
        ctx.require("they are placed", tree != null);
        for (ESObject found : tree.root().findAllByName(name)) {
            return found.getComponent(MeshRendererBase.class);
        }
        throw new IllegalStateException("no " + name);
    }
}
