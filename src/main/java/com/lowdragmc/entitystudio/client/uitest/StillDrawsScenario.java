package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.prefab.MaterialPassCache;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.prefab.StillDraws;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * <b>A still tree drawn from its list draws what walking it draws, on the very frame anything changes</b> (doc 79
 * §6.12): a prop of four mesh renderers (one of two sections, one a level down, one under an overlay), a block, one
 * object switched off and one hidden. Each change is made, the very next frame's instanced draws summed up
 * ({@link InstanceBatcher#lastFlushSum}), then the same state drawn by walking the tree (the bounds cache off, on which
 * the list rests) and summed up the same way: the two are equal, every float of every instance in the order queued.
 *
 * <p>The changes are the ones the tree's boxes do not see, which the list is drawn from regardless and each renderer
 * has to notice by itself: a slot's material swapped, a value set on the renderer, an overlay taken off, a section
 * hidden and shown, every kept pass let go, the programs rebuilt, the mesh's buffers deleted, a material saved; and
 * the ones the boxes see, which write the list down again: a renderer's mesh swapped, an object put first among its
 * siblings, one moved through the vector its transform hands out, one switched on, a renderer switched off. Last, the
 * material cache off: every renderer drawn the usual way from the list.
 */
@LDLRegisterClient(
        name = "es_still_draws",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StillDrawsScenario implements UIScenario {

    private static final String PREFAB = "es.still_draws.prefab";
    private static final String RED = "es.still_draws.red";
    private static final String BLUE = "es.still_draws.blue";
    private static final String CUBE_REF = "es.still_draws.cube";
    private static final String MATERIAL_CACHE_WAS = "es.still_draws.material_cache_was";
    private static final String BOUNDS_CACHE_WAS = "es.still_draws.bounds_cache_was";

    private static final String RED_NAME = "StillDrawsRed";
    private static final String BLUE_NAME = "StillDrawsBlue";
    private static final String CUBE_MESH = "StillDrawsCube";
    private static final String TWO_MESH = "StillDrawsTwo";
    private static final String PROP = "StillDrawsProp";

    private static final String TWO = "Two";
    private static final String CUBE = "Cube";
    private static final String BELOW = "Below";
    private static final String OVERLAID = "Overlaid";
    private static final String OFF = "Off";
    private static final String HIDDEN = "Hidden";
    private static final String STONE = "Stone";

    /** What a step asks of the first whole frame after it: a step runs between a frame's level and its end. */
    @Nullable
    private static Runnable armed, running;

    private static boolean caught;

    /** The first whole frame after the change, then the one after the bounds cache went off. */
    private static long listSum, walkSum;

    private static int listKept, walkKept, listTrees, walkTrees;

    private static final Consumer<RenderFrameEvent.Pre> FRAME_START = event -> {
        running = armed;
        armed = null;
    };

    private static final Consumer<RenderFrameEvent.Post> FRAME_END = event -> {
        Runnable then = running;
        running = null;
        if (then != null) {
            then.run();
            caught = true;
        }
    };

    private static void afterNextFrame(Runnable then) {
        caught = false;
        running = null;
        armed = then;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardownServer("the prop gone", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("both caches as they were, nothing summed or watched", ctx -> {
            NeoForge.EVENT_BUS.unregister(FRAME_START);
            NeoForge.EVENT_BUS.unregister(FRAME_END);
            armed = null;
            running = null;
            InstanceBatcher.sumFlushes(false);
            Boolean materials = ctx.get(MATERIAL_CACHE_WAS);
            Boolean bounds = ctx.get(BOUNDS_CACHE_WAS);
            ESClientConfig.setMaterialCache(materials == null || materials);
            ESClientConfig.setStaticBoundsCache(bounds == null || bounds);
        });
        s.teardown("the prop's assets out of the library", ctx -> {
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, CUBE_MESH);
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, TWO_MESH);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, RED_NAME);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, BLUE_NAME);
            EsFixtures.deletePrefabNamed(ctx, PROP);
        });
        s.step("both caches on; the prop written", ctx -> {
            ctx.put(MATERIAL_CACHE_WAS, ESClientConfig.materialCache());
            ctx.put(BOUNDS_CACHE_WAS, ESClientConfig.staticBoundsCache());
            ESClientConfig.setMaterialCache(true);
            ESClientConfig.setStaticBoundsCache(true);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderFrameEvent.Pre.class, FRAME_START);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderFrameEvent.Post.class, FRAME_END);
            InstanceBatcher.sumFlushes(true);
            String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE_MESH, EsFixtures.propCube());
            String two = CharacterExample.writeAsset(MeshResource.INSTANCE, TWO_MESH, twoSections());
            String red = CharacterExample.writeAsset(MaterialResource.INSTANCE, RED_NAME, tinted(RED_NAME, 1f, 0f, 0f));
            String blue =
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, BLUE_NAME, tinted(BLUE_NAME, 0f, 0f, 1f));
            ctx.put(RED, red);
            ctx.put(BLUE, blue);
            ctx.put(CUBE_REF, cube);
            ctx.put(
                    PREFAB,
                    EsFixtures.writePrefab(PROP, prop(cube, two, red, blue)).toString());
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 260, z = player.getZ() - 120;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("the prop, three blocks ahead", sc -> command(sc, "es spawn " + sc.get(PREFAB)));
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(10_000).waitUntil("on this client: the prop built", ctx -> tree(ctx) != null);
        s.step(
                "look at it",
                ctx -> aim(ctx, EsUiTest.nearestStudioEntity(ctx).position().add(0, 1, 0)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "a frame that drew the four renderers shown from the list",
                        ctx -> MeshDrawing.keptDrawnLastFrame() == 4);

        sameAsWalking(s, "as it stands", true, 4, ctx -> {});
        sameAsWalking(s, "the first section of the two swapped to blue", true, 3, ctx -> renderer(ctx, TWO)
                .setMaterials(new String[] {ctx.get(BLUE), ctx.get(BLUE)}));
        sameAsWalking(s, "the cube's tint set green on its renderer", true, 3, ctx -> renderer(ctx, CUBE)
                .setColorParameterValueOnMaterials(BuiltinShaders.TINT, new Vector4f(0f, 1f, 0f, 1f)));
        sameAsWalking(s, "the overlay taken off", true, 3, ctx -> renderer(ctx, OVERLAID)
                .setOverlayMaterial("", false, 0));
        // shown or not is asked every frame, so the list draws the rest of the renderer as it is
        sameAsWalking(s, "the second section of the two hidden", true, 4, ctx -> renderer(ctx, TWO)
                .showSection(1, false));
        sameAsWalking(s, "and shown", true, 4, ctx -> renderer(ctx, TWO).showSection(1, true));
        sameAsWalking(s, "every kept pass let go", true, 0, ctx -> MaterialPassCache.releaseAll());
        sameAsWalking(
                s,
                "the programs rebuilt, as a resource reload does",
                true,
                0,
                ctx -> ShaderPrograms.rebuild(ctx.mc().getResourceManager()));
        // the three cubes share the mesh; the two has its own
        sameAsWalking(
                s,
                "the cube mesh's buffers deleted",
                true,
                1,
                ctx -> MeshRenderCache.release(renderer(ctx, CUBE).mesh()));
        sameAsWalking(s, "a material saved", true, 0, ctx -> MeshRendererBase.notifyMaterialsChanged());
        sameAsWalking(s, "the two's mesh swapped for the cube", false, 0, ctx -> renderer(ctx, TWO)
                .setMeshName(ctx.get(CUBE_REF)));
        // the red ones the other way round: a list written down in the old order sums up different
        sameAsWalking(s, "the overlaid one put first among its siblings", false, 0, ctx -> object(ctx, OVERLAID)
                .setSiblingIndex(0));
        sameAsWalking(s, "drawn from the list written down since", true, 4, ctx -> {});
        // what the tree's boxes see: walked, and the list written down again
        sameAsWalking(
                s,
                "the one a level down moved through its vector",
                false,
                0,
                ctx -> object(ctx, BELOW).transform().localPosition().y = 2f);
        // and drawn from the list written down where it is now
        sameAsWalking(s, "still where it was moved to", true, 4, ctx -> {});
        sameAsWalking(s, "the object switched off switched on", false, 0, ctx -> object(ctx, OFF)
                .setEnabled(true));
        s.timeoutMs(5_000).waitUntil("all five drawn from the list", ctx -> MeshDrawing.keptDrawnLastFrame() == 5);
        sameAsWalking(s, "the two's renderer switched off", false, 0, ctx -> renderer(ctx, TWO)
                .setEnabled(false));
        s.timeoutMs(5_000)
                .waitUntil("the other four drawn from the list", ctx -> MeshDrawing.keptDrawnLastFrame() == 4);

        s.step("the material cache off", ctx -> ESClientConfig.setMaterialCache(false));
        sameAsWalking(s, "the material cache off", true, 0, ctx -> {});
        s.step("the material cache on", ctx -> ESClientConfig.setMaterialCache(true));
    }

    /**
     * {@code change} made; the very next frame drawn from the list ({@code listed}) or by walking the tree to write it
     * down again, at most {@code fromList} renderers drawn from what was kept of them; the same state then drawn by
     * walking the tree; the two equal. At most: a renderer whose kept passes come of age that frame is worked out
     * afresh ({@code MaterialPassCache}), and goes the usual way.
     */
    private static void sameAsWalking(
            ScenarioBuilder s, String what, boolean listed, int fromList, Consumer<TestContext> change) {
        s.step(what, ctx -> {
            change.accept(ctx);
            afterNextFrame(() -> {
                listSum = InstanceBatcher.lastFlushSum();
                listKept = MeshDrawing.keptDrawnThisFrame();
                listTrees = StillDraws.replayedThisFrame();
            });
        });
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.step(what + ": the bounds cache off, so the tree is walked", ctx -> {
            ESClientConfig.setStaticBoundsCache(false);
            afterNextFrame(() -> {
                walkSum = InstanceBatcher.lastFlushSum();
                walkKept = MeshDrawing.keptDrawnThisFrame();
                walkTrees = StillDraws.replayedThisFrame();
            });
        });
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.step("the bounds cache on", ctx -> ESClientConfig.setStaticBoundsCache(true));
        s.check(what + ": the very next frame drew what walking the tree draws", ctx -> {
            ctx.log("from the list: sum " + listSum + ", " + listTrees + " tree(s) from lists, " + listKept
                    + " renderer(s) from what was kept; walked: sum " + walkSum + ", " + walkTrees + ", " + walkKept);
            return listSum != 0
                    && listSum == walkSum
                    && listTrees == (listed ? 1 : 0)
                    && listKept <= fromList
                    && walkTrees == 0
                    && walkKept == 0;
        });
        // the next change starts from a list drawn from again
        s.timeoutMs(5_000)
                .waitUntil(
                        "drawn from the list again",
                        ctx -> MeshDrawing.keptDrawnLastFrame() > 0 || !ESClientConfig.materialCache());
    }

    /**
     * A two-section mesh in two slots, a two-section renderer over it, a cube, a cube under it a level down, a cube
     * under a blue overlay, a block; a cube on an object switched off, one on an object hidden.
     */
    private static ESObject prop(String cube, String two, String red, String blue) {
        ESObject root = new ESObject(PROP);
        ESObject twoOf = mesh(TWO, two, 0f, 1f, 0f, red, blue);
        root.addChild(twoOf);
        ESObject cubeOf = mesh(CUBE, cube, 0f, 1f, 1.5f, blue);
        cubeOf.addChild(mesh(BELOW, cube, 0f, 1f, 0f, red));
        root.addChild(cubeOf);
        ESObject overlaid = mesh(OVERLAID, cube, 0f, 1f, -1.5f, red);
        overlaid.getComponent(MeshRendererComponent.class).setOverlayMaterial(blue, false, 0);
        root.addChild(overlaid);
        ESObject off = mesh(OFF, cube, 0f, 3f, 0f, red);
        off.setEnabled(false);
        root.addChild(off);
        ESObject hidden = mesh(HIDDEN, cube, 0f, 3f, 1.5f, red);
        hidden.setVisible(false);
        root.addChild(hidden);
        ESObject stone = new ESObject(STONE);
        stone.transform().localPosition(2f, 1f, 0f);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(Blocks.STONE.defaultBlockState());
        stone.addComponent(look);
        root.addChild(stone);
        return root;
    }

    private static ESObject mesh(String name, String mesh, float x, float y, float z, String... materials) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(materials);
        return object;
    }

    /** The prop cube, and the same a block higher in a second slot. */
    private static Mesh twoSections() {
        SubMesh cube = EsFixtures.propCube().submesh(0);
        float[] above = cube.positions().clone();
        for (int i = 1; i < above.length; i += 3) {
            above[i] += 1f;
        }
        return new Mesh("StillDrawsTwo", new String[0], new Matrix4f[0], new SubMesh[] {
            cube, new SubMesh(1, above, cube.normals(), cube.uv0(), null, null, null, cube.indices())
        });
    }

    private static MaterialData tinted(String name, float r, float g, float b) {
        return MaterialData.defaultMaterial(name).withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, 1f));
    }

    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
        ESEntityRuntime runtime = prop == null ? null : ESEntityRuntime.of(prop);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            if (!tree.root().findAllByName(TWO).isEmpty()) {
                return tree;
            }
        }
        return null;
    }

    private static ESObject object(TestContext ctx, String name) {
        PrefabInstance tree = tree(ctx);
        ctx.require("the prop is built", tree != null);
        for (ESObject found : tree.root().findAllByName(name)) {
            return found;
        }
        throw new IllegalStateException("no " + name + " in the prop");
    }

    private static MeshRendererBase renderer(TestContext ctx, String name) {
        return object(ctx, name).getComponent(MeshRendererComponent.class);
    }

    private static void aim(TestContext ctx, Vec3 at) {
        var player = ctx.mc().player;
        Vec3 eye = player.getEyePosition();
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
