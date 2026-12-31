package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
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
import net.minecraft.client.CloudStatus;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * <b>Under a shader pack, skinned bodies the pool of deformed vertices has no room for</b>: a body over the picture,
 * whose shadow falls on the slab in it, casts the same shadow with a place in the pool and with none; and so many of
 * them turned away that their vertices written on the CPU pass 2 GB a frame, which used to write outside the buffer and
 * take the client down.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_pool_full verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_pool_full",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisPoolFullScenario implements UIScenario {

    private static final String PLACED = "es.iris_pool_full.placed";
    private static final String CLOUDS_WAS = "es.iris_pool_full.clouds_was";
    private static final String REFS = "es.iris_pool_full.refs";
    private static final String BARE = "es.iris_pool_full.bare";
    private static final String POOLED = "es.iris_pool_full.pooled";
    private static final String TURNED_AWAY = "es.iris_pool_full.turned_away";
    private static final String FRAME = "es.iris_pool_full.frame";

    private static final String SLAB_MESH = "IrisPoolFullSlab";
    private static final String DENSE_MESH = "IrisPoolFullSphere";
    private static final String GREY = "IrisPoolFullGrey";
    private static final String BONE = "IrisPoolFullBone";

    private static final int SEGMENTS = 640;
    private static final int RINGS = 320;
    /** What a pack's shadow pass is given of a body on the CPU: four vertices a triangle. */
    private static final long CPU_VERTICES = SEGMENTS * RINGS * 2L * 4L;
    /** A shader pack's entity vertex. */
    private static final int VERTEX_BYTES = 54;

    /** One body, and as many as pass an int's bytes once each is written on the CPU. */
    private static final int BODIES = (int) ((1L << 31) / (CPU_VERTICES * VERTEX_BYTES)) + 2;

    private static final int SHADOW_PIXELS = 5_000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shadow").guiScale(2).scenarioTimeoutMs(600_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the bodies gone, the pool as it decides, the clouds as they were", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            DeformPolicy.forceDeform(null);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        s.teardown("their assets out of the library", ctx -> {
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, SLAB_MESH);
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, DENSE_MESH);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, GREY);
        });
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("high up at noon, looking down", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 6000");
            player.connection.teleport(
                    Math.floor(player.getX()) + 400.5, player.getY() + 60, Math.floor(player.getZ()) + 0.5, 0f, 45f);
        });
        PackScenes.waitUntilThere(s);
        s.settleMs(2000).step("a slab under the camera; over the picture, bodies all in one place", ctx -> {
            ctx.log("pack '" + IrisCompat.packName() + "', shadows entities " + PackScenes.packShadowsEntities() + "; "
                    + BODIES + " bodies of " + CPU_VERTICES + " vertices each on the CPU");
            ctx.require("the pack draws entities into its shadow map", PackScenes.packShadowsEntities());
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            DeformPolicy.forceDeform(true);
            ctx.put(REFS, new String[] {
                CharacterExample.writeAsset(MeshResource.INSTANCE, SLAB_MESH, EsFixtures.propCube()),
                CharacterExample.writeAsset(MeshResource.INSTANCE, DENSE_MESH, denseSphere()),
                CharacterExample.writeAsset(
                        MaterialResource.INSTANCE,
                        GREY,
                        MaterialData.defaultMaterial(GREY)
                                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.6f, 0.6f, 0.6f, 1f)))
            });
            ctx.put(PLACED, place(ctx));
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "their meshes there",
                        ctx -> renderer(ctx, "Slab").mesh() != null
                                && renderer(ctx, body(0)).mesh() != null);

        shoot(s, "the slab alone", BARE);
        show(s, "one body, with a place in the pool", 1);
        shoot(s, "its shadow", POOLED);
        s.check("the pack's shadow program drew it", ctx -> {
            ctx.log("into the shadow map " + IrisDrawCall.shadowDrawsLastFrame() + ", on the CPU "
                    + RenderPaths.lastFrame(RenderPath.CPU));
            return IrisDrawCall.shadowDrawsLastFrame() > 0 && RenderPaths.lastFrame(RenderPath.CPU) == 0;
        });
        s.step("the same body, turned away", ctx -> DeformPolicy.forceDeform(false));
        shoot(s, "its shadow then", TURNED_AWAY);
        s.check("the shadow of one turned away is the shadow of one with a place", ctx -> {
            int[] bare = ctx.get(BARE), pooled = ctx.get(POOLED), turnedAway = ctx.get(TURNED_AWAY);
            int shadow = PackScenes.count(PackScenes.mask(pooled, bare));
            int moved = PackScenes.count(PackScenes.mask(turnedAway, pooled));
            int onCpu = RenderPaths.lastFrame(RenderPath.CPU);
            ctx.log("the shadow covers " + shadow + " pixel(s), " + moved + " of the picture differ; on the CPU "
                    + onCpu);
            return shadow > SHADOW_PIXELS && moved < shadow / 20 && onCpu > 0;
        });

        show(s, "more of them than a buffer's int can count the bytes of", BODIES);
        s.step("counting", ctx -> ctx.put(FRAME, ESFrameDriver.drawnFrame()));
        s.timeoutMs(180_000)
                .waitUntil("eight frames drawn", ctx -> ESFrameDriver.drawnFrame() - ctx.<Integer>get(FRAME) >= 8)
                .check("each of them on the CPU", ctx -> {
                    int onCpu = RenderPaths.lastFrame(RenderPath.CPU);
                    ctx.log("on the CPU last frame " + onCpu + ", " + RenderPaths.drawCallsLastFrame() + " draws");
                    return onCpu >= BODIES;
                })
                .screenshot("iris_pool_full");
    }

    private static void show(ScenarioBuilder s, String what, int bodies) {
        s.step(what, ctx -> {
            for (int i = 0; i < BODIES; i++) {
                renderer(ctx, body(i)).owner().setVisible(i < bodies);
            }
        });
    }

    private static void shoot(ScenarioBuilder s, String what, String key) {
        PackScenes.waitUntilStill(s, what);
        s.screenshot(key.substring(key.lastIndexOf('.') + 1));
        s.step(what + ": the picture", ctx -> ctx.put(key, EsUiTest.screenSnapshot()));
    }

    private static PrefabInstance place(TestContext ctx) {
        String[] refs = ctx.get(REFS);
        ESObject root = new ESObject("IrisPoolFull");
        ESObject slab = new ESObject("Slab");
        slab.transform().localPosition(0f, -8f, 8f);
        slab.transform().localScale(48f, 1f, 48f);
        MeshRendererComponent floor = slab.addComponent(new MeshRendererComponent());
        floor.setMeshName(refs[0]);
        floor.setMaterials(new String[] {refs[2]});
        root.addChild(slab);
        for (int i = 0; i < BODIES; i++) {
            ESObject body = new ESObject(body(i));
            body.transform().localPosition(0f, 4f, 12f);
            body.setVisible(false);
            ESObject bone = new ESObject(BONE);
            body.addChild(bone);
            SkinnedMeshRendererComponent renderer = body.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(refs[1]);
            renderer.setMaterials(new String[] {refs[2]});
            renderer.setBones(new ESObject[] {bone});
            root.addChild(body);
        }
        Vec3 eye = ctx.mc().player.getEyePosition();
        return LocalPrefabs.spawn(ctx.mc().level, root, eye, new Quaternionf(), null);
    }

    private static Mesh denseSphere() {
        SubMesh rigid =
                IrisPbrScenario.uvSphere(DENSE_MESH, 3f, SEGMENTS, RINGS).submesh(0);
        int vertices = rigid.positions().length / 3;
        float[] weights = new float[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            weights[v * 4] = 1f;
        }
        SubMesh skinned = new SubMesh(
                0,
                rigid.positions(),
                rigid.normals(),
                rigid.uv0(),
                null,
                new byte[vertices * 4],
                weights,
                rigid.indices());
        return new Mesh(DENSE_MESH, new String[] {BONE}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {skinned});
    }

    private static String body(int i) {
        return "Body" + i;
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
