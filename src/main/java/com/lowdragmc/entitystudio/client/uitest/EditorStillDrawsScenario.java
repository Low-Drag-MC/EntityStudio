package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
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
import com.lowdragmc.entitystudio.gui.editor.view.PreviewStats;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The editor's view of a still tree draws it from its list, and draws what walking it draws</b> (doc 79 §6.18): a
 * prop of four cubes, one a level down, a fifth twelve blocks off, and a camera. Each change is made at the start of a
 * frame, that frame's last flush summed up ({@link InstanceBatcher#lastFlushSum}), then the same state drawn by walking
 * the tree (the bounds cache off) and summed up the same way: the two equal. An object hidden by its eye and shown
 * again, one moved, a renderer switched off: written down again on that frame; the frame after, drawn from the list. The
 * viewport's statistics: the tree found still under one number frame after frame, counted again when an object is set
 * hidden, under another, and when the eye hides one, under the same. The
 * camera's preview up, two views in a frame, the sum the preview's, drawn second: a change written down by the viewport,
 * the preview drawing from what it wrote; the camera dragged by the gizmo, whose drag lands between the two, walked in
 * both while it drags. The viewport's camera on the far cube with the rest behind it: from the list, culled as the walk
 * culls, the very draws of the far cube alone. A second tree in a group with the prop's, each with a list of its own: a
 * change to one writes that one down again.
 */
@LDLRegisterClient(
        name = "es_editor_still_draws",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorStillDrawsScenario implements UIScenario {

    private static final String MATERIAL_CACHE_WAS = "es.editor_still_draws.material_cache_was";
    private static final String BOUNDS_CACHE_WAS = "es.editor_still_draws.bounds_cache_was";
    private static final String CUBE_REF = "es.editor_still_draws.cube";
    private static final String RED_REF = "es.editor_still_draws.red";
    private static final String TOOL_WAS = "es.editor_still_draws.tool_was";
    private static final String CAM_AT = "es.editor_still_draws.cam_at";
    private static final String GIZMO_SCALE = "es.editor_still_draws.gizmo_scale";
    private static final String STILL_AS = "es.editor_still_draws.still_as";
    private static final String TRIS_BEFORE = "es.editor_still_draws.tris_before";

    private static final String CUBE_MESH = "EditorStillDrawsCube";
    private static final String RED_NAME = "EditorStillDrawsRed";
    private static final String BLUE_NAME = "EditorStillDrawsBlue";
    private static final String PROP = "EditorStillDrawsProp";

    private static final String A = "A";
    private static final String B = "B";
    private static final String BELOW = "Below";
    private static final String C = "C";
    private static final String FAR = "Far";
    private static final String CAM = "Cam";
    private static final String WORN = "Worn";

    /** What the next frame runs at its start, and at its end. */
    @Nullable
    private static Runnable startArmed, endArmed, endRunning;

    private static boolean caught;
    private static int replayedLastFrame;
    private static long listSum, walkSum, farSum;
    private static int listTrees, walkTrees;

    /** Lists a frame draws from while nothing changes: one a tree, each view. */
    private static int steady = 1;

    /** The tree joined to the prop's in a group. */
    @Nullable
    private static PrefabInstance worn;

    /** The gizmo whose drag is watched: frames it dragged in from start to end, and lists drawn in them. */
    @Nullable
    private static TransformGizmo dragged;

    private static boolean draggingAtStart;
    private static int dragFrames, dragLists;

    /** The root whose number an editor's view found it still as ({@link RenderBounds#stillInEditorAs}) is kept. */
    @Nullable
    private static ESObject watched;

    private static long stillAs;

    private static final Consumer<RenderFrameEvent.Pre> FRAME_START = event -> {
        TransformGizmo gizmo = dragged;
        draggingAtStart = gizmo != null && gizmo.isDragging();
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
        ESObject root = watched;
        stillAs = root == null ? 0 : RenderBounds.stillInEditorAs(root);
        TransformGizmo gizmo = dragged;
        if (gizmo != null && draggingAtStart && gizmo.isDragging()) {
            dragFrames++;
            dragLists += replayedLastFrame;
        }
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
        s.teardown("nothing hidden, the second tree gone, both caches as they were, nothing summed or watched", ctx -> {
            ESEditor editor = ESEditor.current();
            ESObject root = editor == null ? null : editor.prefabRoot();
            if (root != null) {
                EditorVisibility.forget(root);
            }
            PrefabInstance joined = worn;
            worn = null;
            if (joined != null) {
                joined.destroy();
            }
            steady = 1;
            dragged = null;
            watched = null;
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
            ctx.put(CUBE_REF, cube);
            ctx.put(RED_REF, red);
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

        // the viewport's statistics are held under the number the tree is found still as, and counted when it moves
        s.step(
                "the prop's number watched",
                ctx -> watched = EsUiTest.editor(ctx).prefabRoot());
        s.timeoutMs(5_000).waitUntil("the statistics count what a fresh count does", ctx -> readoutCounted(ctx) > 0);
        s.step("the number it is found still as", ctx -> ctx.put(STILL_AS, stillAs));
        s.settleMs(400).check("the same number, frames and a quarter second on", ctx -> {
            long before = ctx.get(STILL_AS);
            ctx.log("found still as " + before + ", then " + stillAs);
            return before != 0 && stillAs == before;
        });
        s.step("B set hidden, the one below it with it", ctx -> {
            ctx.put(TRIS_BEFORE, readoutCounted(ctx));
            object(ctx, B).setVisible(false);
        });
        s.timeoutMs(5_000).waitUntil("the statistics count without them", ctx -> {
            int tris = readoutCounted(ctx);
            return tris > 0 && tris < (int) ctx.get(TRIS_BEFORE);
        });
        s.check("found still again, as another number", ctx -> stillAs != 0 && stillAs != (long) ctx.get(STILL_AS));
        s.step("B shown again", ctx -> object(ctx, B).setVisible(true));
        s.timeoutMs(5_000)
                .waitUntil("the statistics count them again", ctx -> readoutCounted(ctx) == (int) ctx.get(TRIS_BEFORE));
        // the eye is not part of what a still tree is found as: the readout has to hear of it on its own. Still as the
        // same number before and after, a still tree's count is held but for the eye's own (no quarter-second recount)
        s.timeoutMs(5_000).waitUntil("found still before the eye", ctx -> stillAs != 0);
        s.step("B's eye off", ctx -> {
            ctx.put(STILL_AS, stillAs);
            EditorVisibility.setHidden(object(ctx, B), true);
        });
        s.timeoutMs(5_000).waitUntil("the statistics count without them", ctx -> {
            int tris = readoutCounted(ctx);
            return tris > 0 && tris < (int) ctx.get(TRIS_BEFORE);
        });
        s.check("still as the same number: held but for the eye", ctx -> stillAs == (long) ctx.get(STILL_AS));
        s.step("B's eye on", ctx -> EditorVisibility.setHidden(object(ctx, B), false));
        s.timeoutMs(5_000)
                .waitUntil("the statistics count them again", ctx -> readoutCounted(ctx) == (int) ctx.get(TRIS_BEFORE));
        s.check("still as the same number again", ctx -> stillAs == (long) ctx.get(STILL_AS));

        // two views in a frame: the first finds whether the tree is still, the second draws from what the first wrote
        s.step("the camera selected, its preview up", ctx -> {
            EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, CAM));
            steady = 2;
        });
        s.timeoutMs(5_000).waitUntil("both views drew it from its list", ctx -> replayedLastFrame == 2);
        sameAsWalking(s, "in both views", true, ctx -> {});
        sameAsWalking(
                s,
                "C moved back: written down by the first view, drawn from that by the second",
                false,
                ctx -> object(ctx, C).transform().localPosition().y = 1f);
        sameAsWalking(s, "both views from the list again", true, ctx -> {});

        // the gizmo's drag lands after the viewport has drawn and before the preview does
        s.step("the move tool on the camera, in world axes", ctx -> {
            TransformGizmo gizmo = gizmo(ctx);
            ctx.put(TOOL_WAS, gizmo.getMode());
            gizmo.setMode(TransformGizmo.Mode.TRANSLATE);
            gizmo.setSpace(TransformGizmo.Space.GLOBAL);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the gizmo on the camera",
                        ctx -> gizmo(ctx).isActive()
                                && gizmo(ctx).getTargetTransform()
                                        == object(ctx, CAM).transform())
                .step("hover its Y arrow", ctx -> {
                    ctx.put(CAM_AT, position(ctx, CAM));
                    ctx.put(GIZMO_SCALE, gizmo(ctx).getGizmoScale());
                    float[] at = yArrow(ctx, TransformGizmo.AXIS_LENGTH);
                    ctx.input().moveTo(at[0], at[1]);
                })
                .frames(3)
                .check("the Y arrow is hovered", ctx -> gizmo(ctx).getHoverHandle() == TransformGizmo.Handle.AXIS_Y)
                .step("press on it, the frames it drags in watched", ctx -> {
                    dragFrames = 0;
                    dragLists = 0;
                    dragged = gizmo(ctx);
                    float[] at = yArrow(ctx, TransformGizmo.AXIS_LENGTH);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .frames(2)
                .step("drag it up", ctx -> {
                    float[] at = yArrow(ctx, TransformGizmo.AXIS_LENGTH + 1f);
                    ctx.input().dragTo(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .frames(3)
                .step("let go", ctx -> {
                    float[] at = yArrow(ctx, TransformGizmo.AXIS_LENGTH + 1f);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                    dragged = null;
                })
                .check("both views walked the tree while it dragged, and the camera went up", ctx -> {
                    float y = object(ctx, CAM).transform().localPosition().y;
                    ctx.log(dragFrames + " frame(s) dragging throughout, " + dragLists + " drawn from lists; the camera"
                            + " at y " + y);
                    return dragFrames > 0 && dragLists == 0 && y > 1.1f;
                })
                .step("the tool as it was", ctx -> gizmo(ctx).setMode(ctx.get(TOOL_WAS)));
        s.timeoutMs(5_000).waitUntil("both views from the list again", ctx -> replayedLastFrame == 2);
        sameAsWalking(s, "the camera where it was dragged to", true, ctx -> {});

        s.step("nothing selected, the preview gone", ctx -> {
            EsUiTest.prefab(ctx).hierarchyView.select(List.of());
            steady = 1;
        });
        s.timeoutMs(5_000).waitUntil("one view drew it from its list", ctx -> replayedLastFrame == 1);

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

        // as a preview of a prefab with Pre-mounts draws the trees worn with it
        s.step("a second tree in a group with the prop's", ctx -> {
            look(ctx, new Vector3f(9f, 1.5f, 0f), 16f, 90f, 20f);
            ESObject root = new ESObject(WORN);
            root.addChild(mesh(WORN, ctx.get(CUBE_REF), 9f, 1f, 1.5f, ctx.get(RED_REF)));
            worn = PrefabInstance.forEditor(() -> true).adopt(root);
            ESObject prop = ESEditor.current().prefabRoot();
            ctx.require("the prop is in a tree", prop != null && prop.tree() != null);
            PrefabGroup group = new PrefabGroup();
            ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "worn");
            group.join(new ESMount("main", prefab, ESMountFlags.CONTROL), prop.tree());
            group.join(new ESMount("worn", prefab, ESMountFlags.NONE), worn);
            steady = 2;
        });
        s.timeoutMs(5_000).waitUntil("both trees drawn from their lists", ctx -> replayedLastFrame == 2);
        sameAsWalking(s, "both trees", true, ctx -> {});
        sameAsWalking(
                s,
                "the second tree's cube moved: that tree alone written down again",
                false,
                ctx -> worn.root().childObjects().get(0).transform().localPosition().y = 2f);
        sameAsWalking(s, "both from their lists again", true, ctx -> {});
    }

    /**
     * {@code change} made at the start of a frame, which draws every list ({@code listed}) or writes one down again;
     * the same state then drawn by walking the trees; the two sums equal.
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
            ctx.log("from the lists: sum " + listSum + ", " + listTrees + " drawn from lists; walked: sum " + walkSum
                    + ", " + walkTrees);
            return listSum != 0 && listSum == walkSum && listTrees == (listed ? steady : steady - 1) && walkTrees == 0;
        });
        s.timeoutMs(5_000).waitUntil("drawn from the lists again", ctx -> replayedLastFrame == steady);
    }

    /**
     * Four cubes about the middle, one of them a level down; a fifth twelve blocks off along x; a camera between them
     * looking along x, which sees one side and not the other.
     */
    private static ESObject prop(String cube, String red, String blue) {
        ESObject root = new ESObject(PROP);
        root.addChild(mesh(A, cube, 0f, 1f, 0f, red));
        ESObject b = mesh(B, cube, 0f, 1f, 1.5f, blue);
        b.addChild(mesh(BELOW, cube, 0f, 1f, 0f, red));
        root.addChild(b);
        root.addChild(mesh(C, cube, 0f, 1f, -1.5f, red));
        root.addChild(mesh(FAR, cube, 12f, 1f, 0f, blue));
        ESObject cam = new ESObject(CAM);
        cam.transform().localPosition(6f, 1f, 0f);
        cam.transform().localRotation().rotationY((float) Math.PI / 2f);
        cam.addComponent(new CameraComponent());
        root.addChild(cam);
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

    /** The viewport's statistics' triangles, when a fresh count of the prop agrees with them; -1 otherwise. */
    private static int readoutCounted(TestContext ctx) {
        List<PreviewStatsOverlay> overlays =
                EsUiTest.descendantsOfType(EsUiTest.prefab(ctx).sceneView, PreviewStatsOverlay.class);
        ctx.require("the viewport has its statistics", !overlays.isEmpty());
        String line = overlays.getFirst().lines().get(1);
        int shown = Integer.parseInt(line.substring(0, line.indexOf(' ')));
        int fresh = PreviewStats.of(EsUiTest.editor(ctx).prefabRoot(), EditorVisibility.NOW)
                .triangles();
        ctx.log("statistics: " + shown + " triangles, a fresh count " + fresh);
        return shown == fresh ? shown : -1;
    }

    private static TransformGizmo gizmo(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo();
    }

    /** Where on screen the gizmo's Y arrow is {@code length} long, from where the camera stood when it was hovered. */
    private static float[] yArrow(TestContext ctx, float length) {
        float scale = ctx.get(GIZMO_SCALE);
        return EsUiTest.prefabViewPoint(ctx, new Vector3f(ctx.<Vector3f>get(CAM_AT)).add(0, length * scale, 0));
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
