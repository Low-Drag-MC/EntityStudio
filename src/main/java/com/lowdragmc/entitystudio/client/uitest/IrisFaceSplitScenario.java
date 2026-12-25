package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.entitystudio.client.render.iris.PackFaceSplit;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Long faces cut under a shader pack with shadows (doc 37 §9). A cube stretched into an 8-block floor and one at its
 * own size share a mesh; beside them a skinned mesh whose bones scale it fourfold and a morphed cube three times its
 * size. Each mesh is cut once, the shadow pass and the level draw the same cuts, they are kept frame after frame, cut
 * again when the setting changes and let go of with every buffer of theirs when it goes to 0. A pack with no shadow
 * pass cuts nothing.
 */
@LDLRegisterClient(
        name = "es_iris_face_split",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisFaceSplitScenario implements UIScenario {

    private static final String CUBE_MESH = "FaceSplitCube";
    private static final String SKINNED_MESH = "FaceSplitSkinned";
    private static final String MORPHED_MESH = "FaceSplitMorphed";
    private static final String MATERIAL = "FaceSplitMaterial";
    private static final String GROW = "grow";
    private static final String PLACED = "es.face_split.placed";
    private static final String SETTING_WAS = "es.face_split.setting_was";
    private static final String FRAME = "es.face_split.frame";
    private static final String CUTS = "es.face_split.cuts";
    private static final String BYTES_UNCUT = "es.face_split.bytes_uncut";
    private static final String BYTES = "es.face_split.bytes";
    private static final int FRAMES = 30;
    /** The floor, the skinned mesh and the morphed cube; the cube at its own size has nothing to cut at 2. */
    private static final int CUT_AT_2 = 3;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "iris").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardown("the tree, its assets and the setting gone back", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            for (String mesh : new String[] {CUBE_MESH, SKINNED_MESH, MORPHED_MESH}) {
                EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, mesh);
            }
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, MATERIAL);
            Double was = ctx.get(SETTING_WAS);
            if (was != null) {
                ESClientConfig.setShaderPackFaceSize(was);
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("high up, at noon, looking down", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 6000");
            player.connection.teleport(
                    Math.floor(player.getX()) + 400.5, player.getY() + 60, Math.floor(player.getZ()) + 0.5, 0f, 60f);
        });
        PackScenes.waitUntilThere(s).settleMs(2000).step("the four, faces drawn as they are", ctx -> {
            ctx.put(SETTING_WAS, (double) ESClientConfig.shaderPackFaceSize());
            ESClientConfig.setShaderPackFaceSize(0);
            ctx.put(PLACED, place(ctx));
            ctx.log("pack '" + IrisCompat.packName() + "', shadow pass " + IrisCompat.hasShadowPass());
            ctx.put(FRAME, ESFrameDriver.frame());
        });
        frames(s, "drawn uncut");
        s.step("nothing kept at 0", ctx -> {
            ctx.require("nothing looked at", PackFaceSplit.size() == 0);
            ctx.put(BYTES_UNCUT, meshBytes());
            setting(ctx, 2);
        });
        frames(s, "drawn at 2");
        s.step("at 2: each mesh cut once, the cuts drawn in both passes", ctx -> {
            int cuts = PackFaceSplit.cutsMade() - ctx.<Integer>get(CUTS);
            long bytes = meshBytes();
            ctx.log(drawn(cuts) + ", mesh bytes " + ctx.get(BYTES_UNCUT) + " -> " + bytes);
            if (!IrisCompat.hasShadowPass()) {
                ctx.require("a pack with no shadow pass cuts nothing", cuts == 0 && PackFaceSplit.size() == 0);
                return;
            }
            // the cube mesh on the floor's step and on its own, which has nothing to cut; one more would be a pass
            // that put a mesh on another step
            ctx.require("three meshes looked at, four steps", PackFaceSplit.size() == 3 && cuts == 4);
            ctx.require("the level drew the cuts", PackFaceSplit.cutDrawsLastFrame(false) >= CUT_AT_2);
            if (PackScenes.packShadowsEntities()) {
                ctx.require("the shadow pass drew the cuts", PackFaceSplit.cutDrawsLastFrame(true) >= CUT_AT_2);
            }
            ctx.require("nothing fell back to the CPU", RenderPaths.total(RenderPath.CPU) == 0);
            ctx.require("the cuts' buffers made", bytes > ctx.<Long>get(BYTES_UNCUT));
            ctx.put(BYTES, bytes);
            ctx.put(CUTS, PackFaceSplit.cutsMade());
            ctx.put(FRAME, ESFrameDriver.frame());
        });
        frames(s, "drawn on at 2");
        s.step("kept, not cut again", ctx -> {
            if (IrisCompat.hasShadowPass()) {
                ctx.require("no cut since", PackFaceSplit.cutsMade() == ctx.<Integer>get(CUTS));
                ctx.require("no buffer made or freed since", meshBytes() == ctx.<Long>get(BYTES));
            }
            setting(ctx, 1);
        });
        frames(s, "drawn at 1");
        s.step("at 1: cut afresh, the cube at its own size too", ctx -> {
            int cuts = PackFaceSplit.cutsMade() - ctx.<Integer>get(CUTS);
            ctx.log(drawn(cuts) + ", mesh bytes " + meshBytes());
            if (IrisCompat.hasShadowPass()) {
                ctx.require("every step cut afresh", PackFaceSplit.size() == 3 && cuts == 4);
                ctx.require("the level drew the cuts", PackFaceSplit.cutDrawsLastFrame(false) >= CUT_AT_2 + 1);
                ctx.require("nothing fell back to the CPU", RenderPaths.total(RenderPath.CPU) == 0);
            }
            setting(ctx, 0);
        });
        frames(s, "drawn at 0 again");
        s.step("at 0: every cut let go of", ctx -> {
            ctx.require("nothing kept", PackFaceSplit.size() == 0);
            ctx.require(
                    "the buffers back to the uncut meshes': " + meshBytes() + " vs " + ctx.get(BYTES_UNCUT),
                    meshBytes() == ctx.<Long>get(BYTES_UNCUT));
        });
    }

    private static Object place(TestContext ctx) {
        String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE_MESH, EsFixtures.propCube());
        String skinned = CharacterExample.writeAsset(MeshResource.INSTANCE, SKINNED_MESH, EsFixtures.skinnedTestMesh());
        String morphed = CharacterExample.writeAsset(MeshResource.INSTANCE, MORPHED_MESH, grown(EsFixtures.propCube()));
        String material = CharacterExample.writeAsset(
                MaterialResource.INSTANCE, MATERIAL, MaterialData.defaultMaterial(MATERIAL));
        ESObject root = new ESObject("FaceSplit");
        root.addChild(rigid("Floor", cube, material, 0f, 6f, 0.25f, 8f));
        root.addChild(rigid("Cube", cube, material, 5f, 1f, 1f, 1f));
        ESObject grownCube = rigid("Morphed", morphed, material, 9f, 3f, 3f, 3f);
        grownCube.getComponent(MeshRendererComponent.class).setMorphWeight(GROW, 1f);
        root.addChild(grownCube);
        // the bones carry the scale: a skinned mesh is drawn at the tree's root, so only its palette has it
        ESObject body = new ESObject("Skinned");
        body.transform().localPosition(-6f, 0f, 0f);
        body.transform().localScale(4f, 4f, 4f);
        ESObject[] bones = {new ESObject("joint_a"), new ESObject("joint_b")};
        body.addChild(bones[0]);
        bones[0].addChild(bones[1]);
        SkinnedMeshRendererComponent renderer = body.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(skinned);
        renderer.setMaterials(new String[] {material});
        renderer.setRootBone(bones[0]);
        renderer.setBones(bones);
        root.addChild(body);
        var player = ctx.mc().player;
        return LocalPrefabs.spawn(
                ctx.mc().level,
                root,
                new Vec3(player.getX(), player.getY() - 10, player.getZ() + 6),
                new Quaternionf(),
                null);
    }

    /** The cube with a shape that pushes every vertex out along its normal. */
    private static Mesh grown(Mesh cube) {
        SubMesh solid = cube.submesh(0);
        int[] vertices = new int[solid.vertexCount()];
        float[] deltas = new float[solid.normals().length];
        for (int v = 0; v < vertices.length; v++) {
            vertices[v] = v;
        }
        for (int i = 0; i < deltas.length; i++) {
            deltas[i] = solid.normals()[i] * 0.1f;
        }
        return new Mesh(MORPHED_MESH, new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(
                    0,
                    solid.positions(),
                    solid.normals(),
                    solid.uv0(),
                    null,
                    null,
                    null,
                    solid.indices(),
                    new MorphTarget[] {new MorphTarget(GROW, vertices, deltas, null)})
        });
    }

    private static String drawn(int cuts) {
        return "cuts " + cuts + ", kept " + PackFaceSplit.size() + ", cut draws last frame "
                + PackFaceSplit.cutDrawsLastFrame(false) + " in the level, " + PackFaceSplit.cutDrawsLastFrame(true)
                + " in the shadow pass";
    }

    private static void setting(TestContext ctx, double blocks) {
        ESClientConfig.setShaderPackFaceSize(blocks);
        RenderPaths.resetTotals();
        ctx.put(CUTS, PackFaceSplit.cutsMade());
        ctx.put(FRAME, ESFrameDriver.frame());
    }

    private static void frames(ScenarioBuilder s, String what) {
        s.timeoutMs(20_000)
                .waitUntil(
                        what + ", " + FRAMES + " frames",
                        ctx -> ESFrameDriver.frame() - ctx.<Integer>get(FRAME) >= FRAMES);
    }

    private static long meshBytes() {
        return MeshRenderCache.gpuBytes() + IrisMeshCache.gpuBytes();
    }

    private static ESObject rigid(String name, String mesh, String material, float x, float sx, float sy, float sz) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, 0f, 0f);
        object.transform().localScale(sx, sy, sz);
        var renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        return object;
    }
}
