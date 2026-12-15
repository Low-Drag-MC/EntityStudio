package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.prefab.StillDraws;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.function.Consumer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The editor's view of a still tree draws it from its list, and draws what walking it draws</b> (doc 79 §6.18): a
 * prop of four cubes, one a level down, and a fifth twelve blocks off. Each change is made at the start of a frame, that
 * frame's instanced draws summed up ({@link InstanceBatcher#lastFlushSum}), then the same state drawn by walking the
 * tree (the bounds cache off) and summed up the same way: the two equal. An object hidden by its eye and shown again, one
 * moved, a renderer switched off: written down again on that frame; the frame after, drawn from the list. The camera
 * on the far cube with the rest behind it: from the list, culled as the walk culls, the very draws of the far cube
 * alone.
 */
@LDLRegisterClient(
        name = "es_editor_still_draws",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorStillDrawsScenario implements UIScenario {

    private static final String MATERIAL_CACHE_WAS = "es.editor_still_draws.material_cache_was";
    private static final String BOUNDS_CACHE_WAS = "es.editor_still_draws.bounds_cache_was";

    private static final String CUBE_MESH = "EditorStillDrawsCube";
    private static final String RED_NAME = "EditorStillDrawsRed";
    private static final String BLUE_NAME = "EditorStillDrawsBlue";
    private static final String PROP = "EditorStillDrawsProp";

    private static final String A = "A";
    private static final String B = "B";
    private static final String BELOW = "Below";
    private static final String C = "C";
    private static final String FAR = "Far";

    /** What the next frame runs at its start, and at its end. */
    @Nullable
    private static Runnable startArmed, endArmed, endRunning;

    private static boolean caught;
    private static int replayedLastFrame;
    private static long listSum, walkSum, farSum;
    private static int listTrees, walkTrees;

    private static final Consumer<RenderFrameEvent.Pre> FRAME_START = event -> {
        Runnable start = startArmed;
        if (start != null) {
            startArmed = null;
            start.run();
            endRunning = endArmed;
            endArmed = null;
        }
    };

    private static final Consumer<RenderFrameEvent.Post> FRAME_END = event -> {
        replayedLastFrame = StillDraws.replayedThisFrame();
        Runnable then = endRunning;
        endRunning = null;
        if (then != null) {
            then.run();
            caught = true;
        }
    };

    private static void nextFrame(Runnable start, Runnable end) {
        caught = false;
        endRunning = null;
        endArmed = end;
        startArmed = start;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "render").scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("nothing hidden, both caches as they were, nothing summed or watched", ctx -> {
            ESEditor editor = ESEditor.current();
            ESObject root = editor == null ? null : editor.prefabRoot();
            if (root != null) {
                EditorVisibility.forget(root);
            }
            NeoForge.EVENT_BUS.unregister(FRAME_START);
            NeoForge.EVENT_BUS.unregister(FRAME_END);
            startArmed = endArmed = endRunning = null;
            InstanceBatcher.sumFlushes(false);
            Boolean materials = ctx.get(MATERIAL_CACHE_WAS);
            Boolean bounds = ctx.get(BOUNDS_CACHE_WAS);
            ESClientConfig.setMaterialCache(materials == null || materials);
            ESClientConfig.setStaticBoundsCache(bounds == null || bounds);
        });
        s.teardown("the prop and its assets out of the library", ctx -> {
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, CUBE_MESH);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, RED_NAME);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, BLUE_NAME);
            EsFixtures.deletePrefabNamed(ctx, PROP);
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // the level draws behind the editor and flushes too: nothing may stand in it
        EsUiTest.clearSubjects(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1500).step("both caches on; the prop written and opened", ctx -> {
            ctx.put(MATERIAL_CACHE_WAS, ESClientConfig.materialCache());
            ctx.put(BOUNDS_CACHE_WAS, ESClientConfig.staticBoundsCache());
            ESClientConfig.setMaterialCache(true);
            ESClientConfig.setStaticBoundsCache(true);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderFrameEvent.Pre.class, FRAME_START);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderFrameEvent.Post.class, FRAME_END);
            InstanceBatcher.sumFlushes(true);
            String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE_MESH, EsFixtures.propCube());
            String red = CharacterExample.writeAsset(MaterialResource.INSTANCE, RED_NAME, tinted(RED_NAME, 1f, 0f, 0f));
            String blue =
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, BLUE_NAME, tinted(BLUE_NAME, 0f, 0f, 1f));
            ESEditor.current().openPrefab(EsFixtures.writePrefab(PROP, prop(cube, red, blue)));
        });
        s.timeoutMs(10_000).waitUntil("the prop is in the editor", ctx -> object(ctx, FAR) != null);
        s.step("the editor's camera on all of it", ctx -> look(ctx, new Vector3f(6f, 1.5f, 0f), 20f, 90f, 20f));
        s.timeoutMs(5_000).waitUntil("a frame that drew it from its list", ctx -> replayedLastFrame == 1);

        sameAsWalking(s, "as it stands", true, ctx -> {});
        sameAsWalking(
                s,
                "B hidden by its eye, the one below it with it",
                false,
                ctx -> EditorVisibility.setHidden(object(ctx, B), true));
        sameAsWalking(s, "drawn from the list written down since", true, ctx -> {});
        sameAsWalking(s, "B shown again", false, ctx -> EditorVisibility.setHidden(object(ctx, B), false));
        sameAsWalking(
                s,
                "C moved through its vector",
                false,
                ctx -> object(ctx, C).transform().localPosition().y = 2.5f);
        sameAsWalking(s, "still where it was moved to", true, ctx -> {});
        sameAsWalking(s, "A's renderer switched off", false, ctx -> object(ctx, A)
                .getComponent(MeshRendererComponent.class)
                .setEnabled(false));
        sameAsWalking(s, "and drawn from the list again", true, ctx -> {});

        // culled from the list by the view's own frustum, as the walk culls
        sameAsWalking(
                s,
                "the camera on the far cube, the rest behind it",
                true,
                ctx -> look(ctx, new Vector3f(12f, 1f, 0f), 4f, 180f, 0f));
        s.check("the far cube in front of the camera, every other one behind it", ctx -> {
            float far = depth(ctx, position(ctx, FAR));
            float nearest = Float.NEGATIVE_INFINITY;
            for (String name : new String[] {A, B, BELOW, C}) {
                nearest = Math.max(nearest, depth(ctx, position(ctx, name)));
            }
            ctx.log("in front of the camera: far " + far + ", the nearest of the rest " + nearest);
            return far > 2 && nearest < -2;
        });
        s.step("what the far cube drew, the rest culled", ctx -> farSum = listSum);
        sameAsWalking(s, "the rest switched off", false, ctx -> {
            for (String name : new String[] {A, B, C}) {
                object(ctx, name).setEnabled(false);
            }
        });
        sameAsWalking(s, "the far cube alone, from the list", true, ctx -> {});
        s.check("drawn as when the rest was there and culled", ctx -> {
            ctx.log("the rest culled: " + farSum + "; switched off: " + listSum);
            return farSum == listSum;
        });
    }

    /**
     * {@code change} made at the start of a frame, which is drawn from the list ({@code listed}) or by walking the tree
     * to write it down again; the same state then drawn by walking it; the two sums equal.
     */
    private static void sameAsWalking(ScenarioBuilder s, String what, boolean listed, Consumer<TestContext> change) {
        s.step(
                what,
                ctx -> nextFrame(() -> change.accept(ctx), () -> {
                    listSum = InstanceBatcher.lastFlushSum();
                    listTrees = StillDraws.replayedThisFrame();
                }));
        s.timeoutMs(5_000).waitUntil("the frame drawn", ctx -> caught);
        s.step(
                what + ": the bounds cache off, so the tree is walked",
                ctx -> nextFrame(() -> ESClientConfig.setStaticBoundsCache(false), () -> {
                    walkSum = InstanceBatcher.lastFlushSum();
                    walkTrees = StillDraws.replayedThisFrame();
                    ESClientConfig.setStaticBoundsCache(true);
                }));
        s.timeoutMs(5_000).waitUntil("the frame drawn", ctx -> caught);
        s.check(what + ": that frame drew what walking the tree draws", ctx -> {
            ctx.log("from the list: sum " + listSum + ", " + listTrees + " tree(s) from lists; walked: sum " + walkSum
                    + ", " + walkTrees);
            return listSum != 0 && listSum == walkSum && listTrees == (listed ? 1 : 0) && walkTrees == 0;
        });
        s.timeoutMs(5_000).waitUntil("drawn from the list again", ctx -> replayedLastFrame == 1);
    }

    /** Four cubes about the middle, one of them a level down; a fifth twelve blocks off along x. */
    private static ESObject prop(String cube, String red, String blue) {
        ESObject root = new ESObject(PROP);
        root.addChild(mesh(A, cube, 0f, 1f, 0f, red));
        ESObject b = mesh(B, cube, 0f, 1f, 1.5f, blue);
        b.addChild(mesh(BELOW, cube, 0f, 1f, 0f, red));
        root.addChild(b);
        root.addChild(mesh(C, cube, 0f, 1f, -1.5f, red));
        root.addChild(mesh(FAR, cube, 12f, 1f, 0f, blue));
        return root;
    }

    private static ESObject mesh(String name, String mesh, float x, float y, float z, String material) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        return object;
    }

    private static MaterialData tinted(String name, float r, float g, float b) {
        return MaterialData.defaultMaterial(name).withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, 1f));
    }

    @Nullable
    private static ESObject object(TestContext ctx, String name) {
        ESEditor editor = ESEditor.current();
        ESObject root = editor == null ? null : editor.prefabRoot();
        return root == null || !PROP.equals(root.name()) ? null : root.findByName(name);
    }

    /** The middle of {@code name}'s cube in the editor, whose scene is the tree's own space. */
    private static Vector3f position(TestContext ctx, String name) {
        ESObject found = object(ctx, name);
        ctx.require(name + " is in the editor", found != null);
        return found.transform().localToWorld().getTranslation(new Vector3f());
    }

    private static void look(TestContext ctx, Vector3f center, float zoom, float yaw, float pitch) {
        var scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
        scene.setZoom(zoom);
        scene.setCenter(center);
        scene.setCameraYawAndPitch(yaw, pitch);
    }

    /** How far in front of the editor's camera {@code at} is; behind it, below zero. */
    private static float depth(TestContext ctx, Vector3f at) {
        var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
        ctx.require("the viewport has a renderer", camera != null);
        Vector3f eye = new Vector3f(camera.getEyePos());
        Vector3f forward = new Vector3f(camera.getLookAt()).sub(eye).normalize();
        return new Vector3f(at).sub(eye).dot(forward);
    }
}
