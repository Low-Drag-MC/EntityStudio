package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.prefab.ColliderGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.view.ESObjectTreeNode;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A click in the prefab editor's viewport selects what is drawn under it</b>, as in Unreal's Blueprint editor: the
 * Hierarchy's row selected with it, unfolded to; the selected object outlined in Unreal's orange; a click where nothing
 * is drawn clears the selection, a renderer's culling box included (a box far bigger than its block here, as a skinned
 * arm's box is most of its body); a press that drags turns the camera and selects nothing; a hidden object is not
 * there to click; and the transform tool chosen survives a click on nothing.
 *
 * <p>All through the real mouse, and the outline read off the frame.
 */
@LDLRegisterClient(
        name = "es_viewport_selection",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ViewportSelectionScenario implements UIScenario {

    private static final String STONE = "es.viewport_selection.stone";
    private static final String FOLDER = "es.viewport_selection.folder";
    private static final String DIAMOND = "es.viewport_selection.diamond";
    private static final String TOOL = "es.viewport_selection.tool";
    private static final String CAMERA = "es.viewport_selection.camera";
    private static final String FRAMES = "es.viewport_selection.frames";
    private static final String TRIGGER = "es.viewport_selection.trigger";
    private static final String FOLDER_TRIGGER = "es.viewport_selection.folder_trigger";
    private static final String CLICKED_AT = "es.viewport_selection.clicked_at";

    /** {@code ViewportSelection}'s colour, Unreal's selection orange. */
    private static final int OUTLINE = 0xFFEBA20A;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "selection").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("a stone block, and a diamond block in a folder beside it; nothing selected", ctx -> {
            var session = EsUiTest.prefab(ctx);
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject stone = new ESObject("PickStone");
            stone.addComponent(new BlockRendererComponent()).setBlockState(Blocks.STONE.defaultBlockState());
            root.addChild(stone);
            ESObject folder = new ESObject("PickFolder");
            root.addChild(folder);
            ESObject diamond = new ESObject("PickDiamond");
            // above the stone's height on screen as well as beside it: a click read back upside down misses it
            diamond.transform().localPosition().set(2f, 1.2f, 0f);
            diamond.addComponent(new BlockRendererComponent()).setBlockState(Blocks.DIAMOND_BLOCK.defaultBlockState());
            folder.addChild(diamond);
            ctx.put(STONE, stone);
            ctx.put(FOLDER, folder);
            ctx.put(DIAMOND, diamond);
            TransformGizmo tool = gizmo(ctx);
            ctx.put(TOOL, tool.getMode());
            tool.setMode(TransformGizmo.Mode.NONE);
            session.clearSelection();
            // a layout saved with the Game view in front is put back over the Scene as the project opens
            ESEditor.bringForward(session.sceneView);
            Scene scene = session.sceneView.sceneEditor.scene;
            ctx.put(CAMERA, new Object[] {
                new Vector3f(scene.getCenter()), scene.getRotationYaw(), scene.getRotationPitch(), scene.getZoom()
            });
            // both blocks in view, from a little above
            scene.setCenter(new Vector3f(1f, 0.6f, 0f));
            scene.setCameraYawAndPitch(-90f, 25f);
            scene.setZoom(8f);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        s.step("the folder shut, and the stone's culling box four blocks wide round it", ctx -> {
            var tree = EsUiTest.prefab(ctx).hierarchyView.treeList;
            tree.collapseNode(node(ctx, ctx.get(FOLDER)));
            BlockRendererComponent look = renderer(ctx, STONE);
            look.boundsSettings().useCustomBounds = true;
            look.boundsSettings().customSize.set(4f, 4f, 4f);
            RenderBox box = new RenderBox();
            ctx.require(
                    "the stone's box is the big one", RenderBounds.boxOf(look, box) && box.maxY() - box.minY() > 3.9f);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        s.check(
                "the folder shut",
                ctx -> !EsUiTest.prefab(ctx).hierarchyView.treeList.isNodeExpanded(node(ctx, ctx.get(FOLDER))));
        s.check("no outline with nothing selected", ctx -> outline(ctx)[0] < 3);

        // a click on the diamond: it, its row, its row's folder opened, the Inspector on it, the outline round it
        EsUiTest.clickPoint(s, "click the diamond", ctx -> at(ctx, DIAMOND));
        s.timeoutMs(3_000)
                .waitUntil("the diamond selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND));
        s.check("its Hierarchy row selected, its folder opened to it", ctx -> {
            var tree = EsUiTest.prefab(ctx).hierarchyView.treeList;
            Set<ESObjectTreeNode> rows = tree.getSelected();
            return rows.size() == 1
                    && rows.iterator().next().getKey() == ctx.get(DIAMOND)
                    && tree.isNodeExpanded(node(ctx, ctx.get(FOLDER)))
                    && tree.getNodeUIs().containsKey(node(ctx, ctx.get(DIAMOND)));
        });
        s.check("the Inspector on it", ctx -> inspected(ctx) == ctx.get(DIAMOND));
        s.timeoutMs(3_000)
                .waitUntil("outlined: the orange round the diamond, not the stone", ctx -> outlines(ctx, DIAMOND));
        s.screenshot("viewport_selection_diamond");

        // a press that moves turns the camera, and selects nothing, the stone under it included
        EsUiTest.drag(s, "drag from the stone", ctx -> at(ctx, STONE), ctx -> {
            float[] from = at(ctx, STONE);
            return new float[] {from[0] + 40, from[1] + 6};
        });
        s.check("the camera turned, the diamond still selected", ctx -> {
            Object[] was = ctx.get(CAMERA);
            Scene scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
            return scene.getRotationYaw() != (float) was[1]
                    && EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND);
        });
        s.step("the camera back", ctx -> {
            restoreCamera(ctx);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);

        EsUiTest.clickPoint(s, "click the stone", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil("the stone selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(STONE));
        s.timeoutMs(3_000).waitUntil("the outline moved round the stone", ctx -> outlines(ctx, STONE));

        // inside the stone's culling box, off the stone: nothing is drawn there, so nothing is clicked
        EsUiTest.clickPoint(s, "click above the stone, inside its box", ctx -> {
            // a block's outline reaches at most 0.87 of a block from its middle, the box 2
            float[] point = EsUiTest.prefabViewPoint(
                    ctx, middleOf(ctx, STONE).add(cameraUp(ctx).mul(1.4f)));
            float[] stone = at(ctx, STONE);
            ctx.log("clicking " + (int) (stone[1] - point[1]) + " GUI pixels above the stone's middle");
            return point;
        });
        s.timeoutMs(3_000)
                .waitUntil("nothing selected", ctx -> EsUiTest.prefab(ctx).selected() == null);
        s.check(
                "no row selected",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.treeList.getSelected().isEmpty());
        s.check("the Inspector let go of the stone", ctx -> inspected(ctx) == null);
        s.timeoutMs(3_000).waitUntil("no outline", ctx -> outline(ctx)[0] < 3);

        // the tool chosen stays for the next thing selected
        s.step("the stone selected from the Hierarchy, the move tool chosen", ctx -> {
            EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(STONE));
            gizmo(ctx).setMode(TransformGizmo.Mode.TRANSLATE);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the move tool on the stone",
                        ctx -> gizmo(ctx).isActive() && EsUiTest.prefab(ctx).selected() == ctx.get(STONE));
        EsUiTest.clickPoint(s, "click the empty sky", ctx -> {
            var bounds = ElementBounds.of(EsUiTest.prefab(ctx).sceneView.sceneEditor.scene);
            return new float[] {bounds.x() + bounds.width() * 0.2f, bounds.y() + bounds.height() * 0.2f};
        });
        s.timeoutMs(3_000)
                .waitUntil("nothing selected", ctx -> EsUiTest.prefab(ctx).selected() == null);
        s.check(
                "the move tool kept, with nothing to move",
                ctx -> gizmo(ctx).getMode() == TransformGizmo.Mode.TRANSLATE
                        && !gizmo(ctx).isActive());
        EsUiTest.clickPoint(s, "click the diamond", ctx -> at(ctx, DIAMOND));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the diamond selected, the move tool on it",
                        ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND)
                                && gizmo(ctx).isActive()
                                && gizmo(ctx).getTargetTransform()
                                        == ctx.<ESObject>get(DIAMOND).transform());

        // gizmos: another object's is clicked before the meshes, the selected one's only where no mesh is
        s.step(
                "the move tool put away; a trigger sphere round the stone, its outline drawn only when selected",
                ctx -> {
                    gizmo(ctx).setMode(TransformGizmo.Mode.NONE);
                    ComponentGizmos.setShown(ColliderGizmo.KIND, true);
                    ComponentGizmos.setShowAll(ColliderGizmo.KIND, false);
                    ESObject trigger = new ESObject("PickTrigger");
                    trigger.addComponent(ColliderComponent.trigger(EsShape.sphere(1.5f)));
                    EsUiTest.editor(ctx).prefabRoot().addChild(trigger);
                    ctx.put(TRIGGER, trigger);
                });
        s.step(
                "the trigger selected from the Hierarchy",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(TRIGGER)));
        s.timeoutMs(3_000)
                .waitUntil("the trigger selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(TRIGGER));
        EsUiTest.clickPoint(s, "click the stone, inside the selected trigger's box", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil("the stone selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(STONE));
        s.step(
                "the trigger selected again",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(TRIGGER)));
        s.timeoutMs(3_000)
                .waitUntil("the trigger selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(TRIGGER));
        EsUiTest.clickPoint(
                s,
                "click inside the trigger's box, off the stone",
                ctx -> EsUiTest.prefabViewPoint(
                        ctx, middleOf(ctx, STONE).add(cameraUp(ctx).mul(1.3f))));
        s.step("note the time", ctx -> ctx.put(CLICKED_AT, System.currentTimeMillis()));
        s.timeoutMs(3_000)
                .waitUntil("half a second on", ctx -> System.currentTimeMillis() > ctx.<Long>get(CLICKED_AT) + 500);
        s.check(
                "still the trigger: its own box, with nothing drawn there",
                ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(TRIGGER));
        s.step("colliders drawn for every object; the diamond selected", ctx -> {
            ComponentGizmos.setShowAll(ColliderGizmo.KIND, true);
            EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(DIAMOND));
        });
        s.timeoutMs(3_000)
                .waitUntil("the diamond selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND));
        EsUiTest.clickPoint(s, "click the stone, under the trigger's box", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the trigger selected: its gizmo is drawn over the stone",
                        ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(TRIGGER));
        s.step("colliders for the selected object only; the trigger switched off; the diamond selected", ctx -> {
            ComponentGizmos.setShowAll(ColliderGizmo.KIND, false);
            ctx.<ESObject>get(TRIGGER).setEnabled(false);
            EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(DIAMOND));
        });
        s.timeoutMs(3_000)
                .waitUntil("the diamond selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND));

        // hidden for the session: not drawn, so not there to click
        s.step("the stone hidden", ctx -> {
            EditorVisibility.setHidden(ctx.get(STONE), true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        EsUiTest.clickPoint(s, "click where the stone was", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil("nothing selected", ctx -> EsUiTest.prefab(ctx).selected() == null);

        // a gizmo under a hidden object is not there to click either
        s.step("colliders drawn for every object; a trigger in the folder, round where the stone was", ctx -> {
            ComponentGizmos.setShowAll(ColliderGizmo.KIND, true);
            ESObject trigger = new ESObject("PickFolderTrigger");
            trigger.addComponent(ColliderComponent.trigger(EsShape.sphere(1.5f)));
            trigger.transform().localPosition().set(middleOf(ctx, STONE));
            ctx.<ESObject>get(FOLDER).addChild(trigger);
            ctx.put(FOLDER_TRIGGER, trigger);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        EsUiTest.clickPoint(s, "click where the stone was", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the folder's trigger selected",
                        ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(FOLDER_TRIGGER));
        s.step("the folder hidden, the diamond selected", ctx -> {
            EditorVisibility.setHidden(ctx.get(FOLDER), true);
            EsUiTest.prefab(ctx).hierarchyView.select(ctx.<ESObject>get(DIAMOND));
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        s.check("the diamond selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(DIAMOND));
        EsUiTest.clickPoint(s, "click where the stone was", ctx -> at(ctx, STONE));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the click taken: nothing selected, not the hidden trigger",
                        ctx -> EsUiTest.prefab(ctx).selected() == null);

        s.teardown("the stone and the folder shown again", ctx -> {
            for (String key : List.of(STONE, FOLDER)) {
                ESObject object = ctx.get(key);
                if (object != null) {
                    EditorVisibility.setHidden(object, false);
                }
            }
        });
        s.teardown("the camera and the tool as they were", ctx -> {
            if (ctx.get(CAMERA) != null) {
                restoreCamera(ctx);
            }
            TransformGizmo.Mode tool = ctx.get(TOOL);
            if (tool != null) {
                gizmo(ctx).setMode(tool);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static TransformGizmo gizmo(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo();
    }

    private static BlockRendererComponent renderer(TestContext ctx, String key) {
        return ctx.<ESObject>get(key).getComponent(BlockRendererComponent.class);
    }

    /** The middle of an object's block, which is drawn round its object's origin. */
    private static Vector3f middleOf(TestContext ctx, String key) {
        return ctx.<ESObject>get(key).transform().localToWorld().getTranslation(new Vector3f());
    }

    /** The middle of an object's block on screen. */
    private static float[] at(TestContext ctx, String key) {
        return EsUiTest.prefabViewPoint(ctx, middleOf(ctx, key));
    }

    private static Vector3f cameraUp(TestContext ctx) {
        var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
        ctx.require("the viewport has a renderer", camera != null);
        Vector3f forward =
                new Vector3f(camera.getLookAt()).sub(camera.getEyePos()).normalize();
        Vector3f right = new Vector3f(forward).cross(camera.getWorldUp()).normalize();
        return right.cross(forward).normalize();
    }

    private static void restoreCamera(TestContext ctx) {
        Object[] was = ctx.get(CAMERA);
        Scene scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
        scene.setCenter((Vector3f) was[0]);
        scene.setCameraYawAndPitch((float) was[1], (float) was[2]);
        scene.setZoom((float) was[3]);
    }

    @Nullable
    private static ESObject inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof ESObjectInspector shown
                ? shown.object()
                : null;
    }

    private static ESObjectTreeNode node(TestContext ctx, ESObject object) {
        ESObjectTreeNode found = find(new ESObjectTreeNode(EsUiTest.editor(ctx).prefabRoot()), object);
        ctx.require("the Hierarchy has a row for " + object.name(), found != null);
        return found;
    }

    @Nullable
    private static ESObjectTreeNode find(ESObjectTreeNode node, ESObject object) {
        if (node.getKey() == object) {
            return node;
        }
        for (var child : node.getChildren()) {
            var found = find(child, object);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    /** Whether the outline is there, and nearer the middle of {@code key}'s block on screen than of the other's. */
    private static boolean outlines(TestContext ctx, String key) {
        float[] found = outline(ctx);
        if (found[0] < 20) {
            return false;
        }
        float[] own = at(ctx, key);
        float[] other = at(ctx, key.equals(STONE) ? DIAMOND : STONE);
        double toOwn = Math.hypot(found[1] - own[0], found[2] - own[1]);
        double toOther = Math.hypot(found[1] - other[0], found[2] - other[1]);
        ctx.log((int) found[0] + " outline pixels about (" + (int) found[1] + ", " + (int) found[2] + "), "
                + (int) toOwn + " from the selected block's middle, " + (int) toOther + " from the other's");
        return toOwn < toOther;
    }

    /** How many of the viewport's pixels are the outline's colour, and where they are on average, in GUI units. */
    private static float[] outline(TestContext ctx) {
        var view = EsUiTest.prefab(ctx).sceneView;
        int[][] pixels = EsUiTest.pixelRows(view);
        var bounds = ElementBounds.of(view);
        int wantR = (OUTLINE >> 16) & 0xFF, wantG = (OUTLINE >> 8) & 0xFF, wantB = OUTLINE & 0xFF;
        long sumX = 0, sumY = 0;
        int count = 0;
        for (int y = 0; y < pixels.length; y++) {
            for (int x = 0; x < pixels[y].length; x++) {
                int abgr = pixels[y][x];
                if (Math.abs((abgr & 0xFF) - wantR) <= 30
                        && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= 30
                        && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= 30) {
                    sumX += x;
                    sumY += y;
                    count++;
                }
            }
        }
        if (count == 0 || pixels.length == 0) {
            return new float[] {0, -1, -1};
        }
        float scale = pixels[0].length / bounds.width();
        return new float[] {count, bounds.x() + sumX / (float) count / scale, bounds.y() + sumY / (float) count / scale
        };
    }
}
