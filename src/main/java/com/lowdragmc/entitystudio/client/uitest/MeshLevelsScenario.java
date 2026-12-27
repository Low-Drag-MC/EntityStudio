package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.render.mesh.MeshLevels;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Each mesh is drawn at the level its size on the screen asks for, however it is drawn</b> (doc 99 §2.2). Two copies
 * of a row of subjects, dark before a bright sky, one near and one far: a rigid one, one with its triangles sorted, one
 * its bones scale, one a shape moves, two merged by static batching. Their mesh is made so that a level is told apart
 * in the picture: itself it is a box above and a small one in the middle, its coarser level a box below and nothing in
 * the middle.
 *
 * <p>In one picture the near row is the mesh itself and the far one the coarser level. The far row made larger, or
 * looked at through a narrower view, is the mesh itself; the near one moved off is the coarser level, also with nothing
 * kept from one frame to the next and nothing merged.
 */
@LDLRegisterClient(
        name = "es_mesh_levels",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MeshLevelsScenario implements UIScenario {

    static final String NEAR = "es.mesh_levels.near";
    static final String FAR = "es.mesh_levels.far";
    private static final String REFS = "es.mesh_levels.refs";
    private static final String BARE = "es.mesh_levels.bare";
    private static final String FRAME = "es.mesh_levels.frame";
    private static final String CLOUDS_WAS = "es.mesh_levels.clouds_was";
    private static final String BATCHING_WAS = "es.mesh_levels.batching_was";
    private static final String MATERIALS_WAS = "es.mesh_levels.materials_was";
    private static final String FOV_WAS = "es.mesh_levels.fov_was";

    private static final String MESH = "MeshLevelsRigid";
    private static final String SKINNED = "MeshLevelsSkinned";
    private static final String MORPHED = "MeshLevelsMorphed";
    private static final String DARK = "MeshLevelsDark";
    private static final String GLASS = "MeshLevelsGlass";
    private static final String SHAPE = "aside";

    private static final String[] SUBJECTS = {"MergedA", "MergedB", "Rigid", "Sorted", "Skinned", "Morphed"};
    /** Renderers merged, times the submeshes of each. */
    private static final int MERGED_PARTS = 4;

    private static final float SIZE = 3f;
    private static final float NEAR_AT = 24f, FAR_AT = 60f;
    /** Where the coarser level takes over, from the nearest point of a mesh of that size. */
    private static final float SWITCH_AT = 36f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        begin(s);
        waitDrawn(s, "both rows drawn, two of each merged");
        s.step("the picture without them", ctx -> shown(ctx, false));
        frames(s, 3);
        s.step("photographed", ctx -> {
            ctx.put(BARE, EsUiTest.screenSnapshot());
            shown(ctx, true);
        });
        waitDrawn(s, "drawn again");
        checkRows(s, "near and far", NEAR, true, FAR, false);
        s.screenshot("near_and_far");

        change(s, "the far row three times the size", ctx -> root(ctx, FAR).localScale(3f, 3f, 3f));
        checkRow(s, "far off and as large", FAR, true);
        change(s, "and as it was", ctx -> root(ctx, FAR).localScale(1f, 1f, 1f));
        checkRow(s, "small again", FAR, false);

        change(s, "the near row hidden, a narrower view", ctx -> {
            tree(ctx, NEAR).root().setVisible(false);
            ctx.put(FOV_WAS, ctx.mc().options.fov().get());
            ctx.mc().options.fov().set(30);
        });
        checkRow(s, "larger on the screen", FAR, true);
        change(s, "the view as it was", ctx -> {
            ctx.mc().options.fov().set(ctx.<Integer>get(FOV_WAS));
            tree(ctx, NEAR).root().setVisible(true);
        });

        change(s, "the far row hidden, the near one moved off to as far", ctx -> {
            tree(ctx, FAR).root().setVisible(false);
            root(ctx, NEAR).localPosition(0f, 8f, FAR_AT - NEAR_AT);
        });
        checkRow(s, "moved off", NEAR, false);
        change(s, "nothing kept from a frame to the next, nothing merged", ctx -> {
            ESClientConfig.setMaterialCache(false);
            ESClientConfig.setStaticBatching(false);
        });
        checkRow(s, "moved off, each drawn on its own", NEAR, false);
        change(s, "and near again", ctx -> root(ctx, NEAR).localPosition(0f, 0f, 0f));
        checkRow(s, "near, each drawn on its own", NEAR, true);

        s.check("without perspective it is by how large that shows it, however far off", ctx -> {
            Mesh mesh = mesh(MESH, 1f);
            int half = pickWithoutPerspective(mesh, 0.5f, 2f), halfFar = pickWithoutPerspective(mesh, 0.5f, 900f);
            int two = pickWithoutPerspective(mesh, 2f, 2f), twoFar = pickWithoutPerspective(mesh, 2f, 900f);
            ctx.log("half a pixel a block: " + half + ", " + halfFar + "; two: " + two + ", " + twoFar);
            return half == 1 && halfFar == 1 && two == 0 && twoFar == 0;
        });
    }

    private static int pickWithoutPerspective(Mesh mesh, float pixelsPerBlock, float away) {
        float up = GlStateManager.Viewport.height() / pixelsPerBlock / 2;
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(
                new Matrix4f().setOrtho(-up, up, -up, up, 0.05f, 1000f), VertexSorting.ORTHOGRAPHIC_Z);
        try {
            return MeshLevels.pick(mesh, new Matrix4f().translation(0f, 0f, -away), null);
        } finally {
            RenderSystem.restoreProjectionMatrix();
        }
    }

    // ---- shared with the scenario under a shader pack

    /** The teardown, the open sky, and both rows placed before the camera. */
    static void begin(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the rows gone, the settings and the view as they were", ctx -> {
            LocalPrefabs.destroy(ctx.get(NEAR));
            LocalPrefabs.destroy(ctx.get(FAR));
            Boolean batching = ctx.get(BATCHING_WAS);
            ESClientConfig.setStaticBatching(batching == null || batching);
            Boolean materials = ctx.get(MATERIALS_WAS);
            ESClientConfig.setMaterialCache(materials == null || materials);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
            Integer fov = ctx.get(FOV_WAS);
            if (fov != null) {
                ctx.mc().options.fov().set(fov);
            }
            for (String mesh : new String[] {MESH, SKINNED, MORPHED}) {
                EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, mesh);
            }
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, DARK);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, GLASS);
        });
        EsUiTest.clearSubjects(s);
        StaticBatchingScenario.upIntoTheSky(s);
        s.settleMs(2000).step("no clouds; a near row and a far one held up before the camera", ctx -> {
            ctx.put(BATCHING_WAS, ESClientConfig.staticBatching());
            ESClientConfig.setStaticBatching(true);
            ctx.put(MATERIALS_WAS, ESClientConfig.materialCache());
            ESClientConfig.setMaterialCache(true);
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            writeAssets(ctx);
            ctx.put(NEAR, place(ctx, -12f, NEAR_AT));
            ctx.put(FAR, place(ctx, 3f, FAR_AT));
        });
        StaticBatchingScenario.waitResolved(s, NEAR);
        StaticBatchingScenario.waitResolved(s, FAR);
    }

    static void waitDrawn(ScenarioBuilder s, String what) {
        StaticBatchingScenario.waitLive(s, what + ": the near row", NEAR, MERGED_PARTS, 2);
        StaticBatchingScenario.waitLive(s, what + ": the far row", FAR, MERGED_PARTS, 2);
        frames(s, 3);
    }

    static void shown(TestContext ctx, boolean shown) {
        tree(ctx, NEAR).root().setVisible(shown);
        tree(ctx, FAR).root().setVisible(shown);
    }

    /** Whether every subject of {@code row} is drawn as the mesh itself, or as its coarser level. */
    static boolean drawnAs(TestContext ctx, int[] bare, int[] now, String row, boolean itself) {
        return drawnAs(ctx, bare, now, row, itself, 25, 12);
    }

    /**
     * @param shown  of 255, how much darker a place is on average with a box there
     * @param hidden and at most without one
     */
    static boolean drawnAs(
            TestContext ctx, int[] bare, int[] now, String row, boolean itself, double shown, double hidden) {
        boolean all = true;
        for (int i = 0; i < SUBJECTS.length; i++) {
            double above = changed(ctx, bare, now, row, i, 1f, 0.27f);
            double middle = changed(ctx, bare, now, row, i, 0f, 0.13f);
            double below = changed(ctx, bare, now, row, i, -1f, 0.27f);
            boolean as = itself
                    ? above > shown && middle > shown && below < hidden
                    : above < hidden && middle < hidden && below > shown;
            all &= as;
            ctx.log(String.format(
                    Locale.ROOT,
                    "%s: above %.0f, middle %.0f, below %.0f%s",
                    SUBJECTS[i],
                    above,
                    middle,
                    below,
                    as ? "" : "  <- not as the " + (itself ? "mesh itself" : "coarser level")));
        }
        return all;
    }

    private static double changed(
            TestContext ctx, int[] bare, int[] now, String row, int subject, float up, float radius) {
        PrefabInstance tree = tree(ctx, row);
        Matrix4f toRoot = tree.root().transform().localToWorld();
        Vector3f at = toRoot.transformPosition(new Vector3f(column(subject), MIDDLE + up * SIZE, 0f));
        tree.placedRotation().transform(at);
        double scale = toRoot.getScale(new Vector3f()).x;
        return PackScenes.changed(ctx, bare, now, tree.placedPosition().add(at.x, at.y, at.z), radius * SIZE * scale);
    }

    // ---- steps

    static void frames(ScenarioBuilder s, int count) {
        s.step("counting frames", ctx -> ctx.put(FRAME, ESFrameDriver.drawnFrame()));
        s.timeoutMs(10_000)
                .waitUntil(
                        count + " frames drawn", ctx -> ESFrameDriver.drawnFrame() - ctx.<Integer>get(FRAME) >= count);
    }

    private static void change(ScenarioBuilder s, String what, Consumer<TestContext> change) {
        s.step(what, change);
        frames(s, 3);
    }

    private static void checkRow(ScenarioBuilder s, String what, String row, boolean itself) {
        s.check(
                what + ": " + (itself ? "the mesh itself" : "the coarser level"),
                ctx -> drawnAs(ctx, ctx.get(BARE), EsUiTest.screenSnapshot(), row, itself));
    }

    private static void checkRows(
            ScenarioBuilder s, String what, String one, boolean oneItself, String other, boolean otherItself) {
        s.check(what + ", in one picture", ctx -> {
            int[] bare = ctx.get(BARE), now = EsUiTest.screenSnapshot();
            return drawnAs(ctx, bare, now, one, oneItself) & drawnAs(ctx, bare, now, other, otherItself);
        });
    }

    // ---- the rows

    /** The middle of every subject, in the tree: all of a row within one cell of a merge. */
    private static final float MIDDLE = 7f;

    private static float column(int subject) {
        return 2f + subject * 1.3f * SIZE;
    }

    private static void writeAssets(TestContext ctx) {
        float error = (float) (SWITCH_AT / SIZE / MeshLevels.from(mesh(MESH, 1f), 1));
        MaterialData dark = MaterialData.defaultMaterial(DARK)
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.02f, 0.02f, 0.02f, 1f));
        ctx.log("the coarser level is off by " + error + ", so drawn from " + SWITCH_AT + " blocks");
        ctx.put(REFS, new String[] {
            CharacterExample.writeAsset(MeshResource.INSTANCE, MESH, mesh(MESH, error)),
            CharacterExample.writeAsset(MeshResource.INSTANCE, SKINNED, skinned(error)),
            CharacterExample.writeAsset(MeshResource.INSTANCE, MORPHED, morphed(error)),
            CharacterExample.writeAsset(MaterialResource.INSTANCE, DARK, dark),
            CharacterExample.writeAsset(
                    MaterialResource.INSTANCE,
                    GLASS,
                    MaterialData.defaultMaterial(GLASS)
                            .withBlend(BlendMode.TRANSLUCENT)
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(0.02f, 0.02f, 0.02f, 0.9f)))
        });
    }

    /** A row across the view, {@code up} from its middle and {@code away} along it. */
    private static PrefabInstance place(TestContext ctx, float up, float away) {
        String[] refs = ctx.get(REFS);
        ESObject root = new ESObject("MeshLevelsRow");
        for (int i = 0; i < SUBJECTS.length; i++) {
            ESObject object = new ESObject(SUBJECTS[i]);
            object.transform().localPosition(column(i), MIDDLE, 0f);
            object.transform().localScale(SIZE, SIZE, SIZE);
            root.addChild(object);
            boolean skin = SUBJECTS[i].equals("Skinned");
            MeshRendererBase renderer =
                    object.addComponent(skin ? new SkinnedMeshRendererComponent() : new MeshRendererComponent());
            renderer.setMeshName(refs[skin ? 1 : SUBJECTS[i].equals("Morphed") ? 2 : 0]);
            String material = refs[SUBJECTS[i].equals("Sorted") ? 4 : 3];
            renderer.setMaterials(new String[] {material, material});
            switch (SUBJECTS[i]) {
                case "MergedA", "MergedB" -> ((MeshRendererComponent) renderer).setStaticBatching(true);
                case "Sorted" -> ((MeshRendererComponent) renderer).setSortMode(MeshSortMode.DISTANCE);
                case "Morphed" -> renderer.setMorphWeight(SHAPE, 1f);
                case "Skinned" -> {
                    ESObject bone = new ESObject("bone");
                    object.addChild(bone);
                    ((SkinnedMeshRendererComponent) renderer).setRootBone(bone);
                    ((SkinnedMeshRendererComponent) renderer).setBones(new ESObject[] {bone});
                }
                default -> {}
            }
        }
        Quaternionf view = new Quaternionf().rotationX((float) Math.toRadians(-40));
        Vec3 eye = ctx.mc().player.getEyePosition();
        float across = (column(0) + column(SUBJECTS.length - 1)) / 2;
        Vector3f corner = view.transform(new Vector3f(-across, up, away));
        return LocalPrefabs.spawn(ctx.mc().level, root, eye.add(corner.x, corner.y, corner.z), view, null);
    }

    /** A box above and a small one in the middle; at the coarser level a box below, without its top and bottom. */
    private static Mesh mesh(String name, float error) {
        return mesh(name, new String[0], error);
    }

    private static Mesh mesh(String name, String[] joints, float error, MorphTarget... shapes) {
        SubMesh box = EsFixtures.propCube().submesh(0);
        int corners = box.vertexCount();
        float[] positions = new float[corners * 6], normals = new float[corners * 6], uv0 = new float[corners * 4];
        float[] small = new float[corners * 3];
        for (int v = 0; v < corners * 2; v++) {
            int of = v % corners;
            for (int axis = 0; axis < 3; axis++) {
                positions[v * 3 + axis] = box.positions()[of * 3 + axis] * 0.8f;
                normals[v * 3 + axis] = box.normals()[of * 3 + axis];
                small[of * 3 + axis] = box.positions()[of * 3 + axis] * 0.4f;
            }
            positions[v * 3 + 1] += v < corners ? 1f : -1f;
            uv0[v * 2] = box.uv0()[of * 2];
            uv0[v * 2 + 1] = box.uv0()[of * 2 + 1];
        }
        int[] below = Arrays.copyOf(box.indices(), 24);
        for (int i = 0; i < below.length; i++) {
            below[i] += corners;
        }
        Matrix4f[] binds = new Matrix4f[joints.length];
        Arrays.setAll(binds, joint -> new Matrix4f());
        boolean skin = joints.length > 0;
        return new Mesh(
                name,
                joints,
                binds,
                new SubMesh[] {
                    new SubMesh(
                            0,
                            positions,
                            normals,
                            uv0,
                            null,
                            skin ? new byte[corners * 8] : null,
                            skin ? wholly(corners * 2) : null,
                            box.indices(),
                            shapes),
                    new SubMesh(
                            1,
                            small,
                            box.normals(),
                            box.uv0(),
                            null,
                            skin ? new byte[corners * 4] : null,
                            skin ? wholly(corners) : null,
                            box.indices())
                },
                new MeshLod[] {new MeshLod(new int[][] {below, {}}, error)});
    }

    /** Every vertex wholly on the first joint. */
    private static float[] wholly(int vertices) {
        float[] weights = new float[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            weights[v * 4] = 1f;
        }
        return weights;
    }

    private static Mesh skinned(float error) {
        return mesh(SKINNED, new String[] {"bone"}, error);
    }

    /** Both boxes made a block to the side and moved back by the shape, so one drawn without it is not where it is. */
    private static Mesh morphed(float error) {
        Mesh plain = mesh(MORPHED, error);
        SubMesh boxes = plain.submesh(0);
        float[] positions = boxes.positions().clone(), back = new float[positions.length];
        int[] vertices = new int[boxes.vertexCount()];
        for (int v = 0; v < vertices.length; v++) {
            vertices[v] = v;
            positions[v * 3 + 2] += 1f;
            back[v * 3 + 2] = -1f;
        }
        SubMesh moved = new SubMesh(
                0, positions, boxes.normals(), boxes.uv0(), null, null, null, boxes.indices(), new MorphTarget[] {
                    new MorphTarget(SHAPE, vertices, back, null)
                });
        return new Mesh(
                MORPHED, new String[0], new Matrix4f[0], new SubMesh[] {moved, plain.submesh(1)}, new MeshLod[] {
                    plain.lod(1)
                });
    }

    private static ESTransform root(TestContext ctx, String key) {
        return tree(ctx, key).root().transform();
    }

    private static PrefabInstance tree(TestContext ctx, String key) {
        return StaticBatchingScenario.tree(ctx, key);
    }
}
