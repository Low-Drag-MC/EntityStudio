package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.SelectionTransform;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportNavigation;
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
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>Several objects selected in the prefab editor act together</b>: Ctrl+click on Hierarchy rows or in the viewport
 * adds to the selection or takes out of it; the Inspector shows the last selected and says so; Duplicate and Remove
 * take them all, each as one History step; the transform gizmo stands on the last selected and moves them all, one
 * step too. Then the viewport's right-click menu: on an object it keeps the selection and hides it all, on nothing it
 * puts the camera back where the viewport began.
 *
 * <p>All through the real mouse and keys.
 */
@LDLRegisterClient(
        name = "es_multi_select",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MultiSelectScenario implements UIScenario {

    private static final String STONE = "es.multi_select.stone";
    private static final String DIAMOND = "es.multi_select.diamond";
    private static final String TOOL = "es.multi_select.tool";
    private static final String HOME = "es.multi_select.home";
    private static final String CHILDREN = "es.multi_select.children";
    private static final String STEPS = "es.multi_select.steps";
    private static final String WORLD = "es.multi_select.world";
    private static final String SCALE = "es.multi_select.scale";
    private static final String STARTS = "es.multi_select.starts";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "selection").guiScale(2).scenarioTimeoutMs(150_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // in a prefab file, not added to an open document: an undo that reaches the History's first entry puts the
        // document back as it was opened
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_multi_select",
                () -> {
                    ESObject root = new ESObject("MultiSelectSubject");
                    ESObject stone = new ESObject("MultiStone");
                    stone.addComponent(new BlockRendererComponent()).setBlockState(Blocks.STONE.defaultBlockState());
                    root.addChild(stone);
                    ESObject diamond = new ESObject("MultiDiamond");
                    diamond.transform().localPosition().set(2f, 1.2f, 0f);
                    diamond.addComponent(new BlockRendererComponent())
                            .setBlockState(Blocks.DIAMOND_BLOCK.defaultBlockState());
                    root.addChild(diamond);
                    return root;
                },
                "MultiDiamond");
        s.step("a stone block and a diamond block beside it, their rows shown; nothing selected", ctx -> {
            var session = EsUiTest.prefab(ctx);
            Scene scene = session.sceneView.sceneEditor.scene;
            // the viewport is new with the document: where it stands now is where Reset Camera goes back to
            ctx.put(HOME, new Object[] {
                new Vector3f(scene.getCenter()), scene.getRotationYaw(), scene.getRotationPitch(), scene.getZoom()
            });
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ESObject stone = root.findByName("MultiStone");
            ctx.put(STONE, stone);
            ctx.put(DIAMOND, root.findByName("MultiDiamond"));
            TransformGizmo tool = gizmo(ctx);
            ctx.put(TOOL, tool.getMode());
            tool.setMode(TransformGizmo.Mode.NONE);
            // selecting unfolds the rows down to it
            session.hierarchyView.select(stone);
            session.clearSelection();
            ESEditor.bringForward(session.sceneView);
            EsUiTest.bringToFront(session.hierarchyView);
            scene.setCenter(new Vector3f(1f, 0.6f, 0f));
            scene.setCameraYawAndPitch(-90f, 25f);
            scene.setZoom(8f);
        });
        s.settleMs(500);

        // ---- the Hierarchy: a click, then Ctrl+click ----
        EsUiTest.clickPoint(s, "click the stone's row", EsUiTest.at("#es_hier_MultiStone"));
        s.timeoutMs(3_000).waitUntil("the stone selected", ctx -> selection(ctx).equals(List.of(get(ctx, STONE))));
        withCtrl(s, () -> EsUiTest.clickPoint(s, "Ctrl+click the diamond's row", EsUiTest.at("#es_hier_MultiDiamond")));
        s.timeoutMs(3_000)
                .waitUntil("both selected, the diamond last", ctx -> selection(ctx)
                        .equals(List.of(get(ctx, STONE), get(ctx, DIAMOND))))
                .check(
                        "both rows selected",
                        ctx -> EsUiTest.prefab(ctx)
                                        .hierarchyView
                                        .treeList
                                        .getSelected()
                                        .size()
                                == 2)
                .check("the Inspector on the diamond, saying it edits that one only", ctx -> {
                    var notes = ctx.query().select("#es_multiple_selected_note").list();
                    return EsUiTest.prefab(ctx).selected() == get(ctx, DIAMOND) && notes.size() == 1;
                })
                .check(
                        "the gizmo holds them together",
                        ctx -> gizmo(ctx).getTargetTransform() instanceof SelectionTransform group
                                && group.active() == get(ctx, DIAMOND)
                                && group.moving().size() == 2)
                .settleMs(300)
                .screenshot("multi_select_01_two_rows");

        // ---- Duplicate and Remove take both, as one step each ----
        s.step("note the objects and the History", ctx -> remember(ctx));
        s.key(GLFW.GLFW_KEY_D, Keys.MOD_CONTROL);
        s.timeoutMs(3_000)
                .waitUntil(
                        "Ctrl+D duplicated both",
                        ctx -> root(ctx).childObjects().size() == children(ctx) + 2)
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1)
                .check("the two copies selected, the diamond's last", ctx -> {
                    List<ESObject> now = selection(ctx);
                    return now.size() == 2
                            && now.stream()
                                    .noneMatch(object -> object == get(ctx, STONE) || object == get(ctx, DIAMOND))
                            && "MultiStone".equals(now.get(0).name())
                            && "MultiDiamond".equals(now.get(1).name());
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "both copies gone in the one step",
                        ctx -> root(ctx).childObjects().size() == children(ctx))
                .waitUntil("and nothing left selected that is gone", ctx -> selection(ctx)
                        .isEmpty());

        EsUiTest.clickPoint(s, "click the stone's row again", EsUiTest.at("#es_hier_MultiStone"));
        withCtrl(s, () -> EsUiTest.clickPoint(s, "Ctrl+click the diamond's row", EsUiTest.at("#es_hier_MultiDiamond")));
        s.timeoutMs(3_000)
                .waitUntil("both selected", ctx -> selection(ctx).size() == 2)
                .step("note the objects and the History", ctx -> remember(ctx));
        s.key(GLFW.GLFW_KEY_DELETE, 0);
        s.timeoutMs(3_000)
                .waitUntil(
                        "Delete removed both", ctx -> root(ctx).childObjects().size() == children(ctx) - 2)
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1)
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "both back in the one step",
                        ctx -> root(ctx).childObjects().size() == children(ctx))
                .check("in their places", ctx -> {
                    List<ESObject> children = root(ctx).childObjects();
                    int stone = children.indexOf(get(ctx, STONE));
                    return stone >= 0 && children.indexOf(get(ctx, DIAMOND)) == stone + 1;
                });

        // ---- the viewport: a click, then Ctrl+click adds and takes out ----
        EsUiTest.clickPoint(s, "click the stone in the viewport", at(STONE));
        s.timeoutMs(3_000).waitUntil("the stone alone", ctx -> selection(ctx).equals(List.of(get(ctx, STONE))));
        withCtrl(s, () -> EsUiTest.clickPoint(s, "Ctrl+click the diamond in the viewport", at(DIAMOND)));
        s.timeoutMs(3_000)
                .waitUntil(
                        "the diamond added", ctx -> selection(ctx).equals(List.of(get(ctx, STONE), get(ctx, DIAMOND))))
                .check(
                        "its row selected with the stone's",
                        ctx -> EsUiTest.prefab(ctx)
                                        .hierarchyView
                                        .treeList
                                        .getSelected()
                                        .size()
                                == 2);
        withCtrl(s, () -> EsUiTest.clickPoint(s, "Ctrl+click the stone in the viewport", at(STONE)));
        s.timeoutMs(3_000)
                .waitUntil("the stone taken out", ctx -> selection(ctx).equals(List.of(get(ctx, DIAMOND))));
        withCtrl(s, () -> EsUiTest.clickPoint(s, "Ctrl+click the stone again", at(STONE)));
        s.timeoutMs(3_000).waitUntil("back in, last: the active one now", ctx -> selection(ctx)
                .equals(List.of(get(ctx, DIAMOND), get(ctx, STONE))));

        // ---- the gizmo on the stone moves both, as one step ----
        s.step("the move tool, in world axes", ctx -> {
            gizmo(ctx).setMode(TransformGizmo.Mode.TRANSLATE);
            gizmo(ctx).setSpace(TransformGizmo.Space.GLOBAL);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the gizmo on the stone",
                        ctx -> gizmo(ctx).isActive() && gizmo(ctx).getTargetTransform() instanceof SelectionTransform)
                .step("note where both are; hover the X arrow", ctx -> {
                    remember(ctx);
                    ctx.put(STARTS, new Vector3f[] {
                        new Vector3f(get(ctx, STONE).transform().localPosition()),
                        new Vector3f(get(ctx, DIAMOND).transform().localPosition())
                    });
                    ctx.put(WORLD, get(ctx, STONE).transform().position());
                    ctx.put(SCALE, gizmo(ctx).getGizmoScale());
                    move(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH));
                })
                .frames(3)
                .check("the X arrow is hovered", ctx -> gizmo(ctx).getHoverHandle() == TransformGizmo.Handle.AXIS_X)
                .step("press on it", ctx -> {
                    float[] at = xArrow(ctx, TransformGizmo.AXIS_LENGTH);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .frames(2)
                .step("drag it out along X", ctx -> {
                    float[] at = xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f);
                    ctx.input().dragTo(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .frames(2)
                .step("let go", ctx -> {
                    float[] at = xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .check("both moved along X by the same amount", ctx -> {
                    Vector3f[] starts = ctx.get(STARTS);
                    Vector3f stone = new Vector3f(get(ctx, STONE).transform().localPosition()).sub(starts[0]);
                    Vector3f diamond =
                            new Vector3f(get(ctx, DIAMOND).transform().localPosition()).sub(starts[1]);
                    float scale = ctx.get(SCALE);
                    ctx.log("stone moved " + stone + ", diamond " + diamond + ", gizmo scale " + scale);
                    return stone.x > 0.25f * scale && stone.distance(diamond) < 1e-4f && Math.abs(stone.y) < 1e-4f;
                })
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1)
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("both back exactly", ctx -> {
                    Vector3f[] starts = ctx.get(STARTS);
                    return get(ctx, STONE).transform().localPosition().equals(starts[0])
                            && get(ctx, DIAMOND).transform().localPosition().equals(starts[1]);
                });

        // ---- the right-click menu ----
        s.step("the gizmo put away", ctx -> gizmo(ctx).setMode(TransformGizmo.Mode.NONE));
        EsUiTest.rightClickPoint(s, "right-click the diamond", at(DIAMOND));
        s.timeoutMs(3_000)
                .waitUntil(
                        "a menu opens",
                        ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty())
                .check("the diamond was selected already: both still are", ctx -> selection(ctx)
                        .equals(List.of(get(ctx, DIAMOND), get(ctx, STONE))))
                .settleMs(200)
                .screenshot("multi_select_02_object_menu");
        EsUiTest.clickMenuLeafExactly(
                s,
                "pick Hide in Editor",
                Component.translatable("es.viewport.menu.hide").getString());
        s.timeoutMs(3_000)
                .waitUntil(
                        "both hidden",
                        ctx -> EditorVisibility.isHidden(get(ctx, STONE))
                                && EditorVisibility.isHidden(get(ctx, DIAMOND)))
                .step("both shown again", ctx -> {
                    EditorVisibility.setHidden(get(ctx, STONE), false);
                    EditorVisibility.setHidden(get(ctx, DIAMOND), false);
                });

        EsUiTest.rightClickPoint(s, "right-click the empty sky", ctx -> {
            var bounds = ElementBounds.of(EsUiTest.prefab(ctx).sceneView.sceneEditor.scene);
            return new float[] {bounds.x() + bounds.width() * 0.2f, bounds.y() + bounds.height() * 0.2f};
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "a menu opens",
                        ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty())
                .check("the selection kept", ctx -> selection(ctx).size() == 2)
                .settleMs(200)
                .screenshot("multi_select_03_empty_menu");
        EsUiTest.clickMenuLeafExactly(
                s,
                "pick Reset Camera",
                Component.translatable("es.viewport.menu.reset_camera").getString());
        s.timeoutMs(3_000)
                .waitUntil("the camera turns back", ctx -> !navigation(ctx).isTurning())
                .check("to where the viewport began", ctx -> {
                    Object[] home = ctx.get(HOME);
                    Scene scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
                    ctx.log("camera " + scene.getCenter() + " " + scene.getRotationYaw() + "/"
                            + scene.getRotationPitch() + " zoom " + scene.getZoom() + ", began "
                            + home[0] + " " + home[1] + "/" + home[2] + " zoom " + home[3]);
                    return scene.getCenter().distance((Vector3f) home[0]) < 1e-3f
                            && Math.abs(Mth.wrapDegrees(scene.getRotationYaw() - (float) home[1])) < 1e-2f
                            && Math.abs(scene.getRotationPitch() - (float) home[2]) < 1e-2f
                            && Math.abs(scene.getZoom() - (float) home[3]) < 1e-3f;
                });

        s.teardown("Ctrl let go", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0));
        s.teardown("the blocks shown", ctx -> {
            for (String key : List.of(STONE, DIAMOND)) {
                ESObject object = ctx.get(key);
                if (object != null) {
                    EditorVisibility.setHidden(object, false);
                }
            }
        });
        s.teardown("the camera and the tool as they were", ctx -> {
            Object[] home = ctx.get(HOME);
            if (home != null) {
                Scene scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
                scene.setCenter((Vector3f) home[0]);
                scene.setCameraYawAndPitch((float) home[1], (float) home[2]);
                scene.setZoom((float) home[3]);
            }
            TransformGizmo.Mode tool = ctx.get(TOOL);
            if (tool != null) {
                gizmo(ctx).setMode(tool);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /** What {@code clicks} adds, with Ctrl held down round it. */
    private static void withCtrl(ScenarioBuilder s, Runnable clicks) {
        s.step("hold Ctrl", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0));
        clicks.run();
        s.step("let Ctrl go", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0));
    }

    private static void remember(TestContext ctx) {
        ctx.put(CHILDREN, root(ctx).childObjects().size());
        ctx.put(STEPS, steps(ctx));
    }

    private static int children(TestContext ctx) {
        return ctx.get(CHILDREN);
    }

    private static int steps(TestContext ctx) {
        return EsUiTest.editor(ctx).historyView.getUndoStack().size();
    }

    private static ESObject root(TestContext ctx) {
        return EsUiTest.editor(ctx).prefabRoot();
    }

    private static ESObject get(TestContext ctx, String key) {
        return ctx.get(key);
    }

    private static List<ESObject> selection(TestContext ctx) {
        return EsUiTest.prefab(ctx).selection();
    }

    private static TransformGizmo gizmo(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo();
    }

    private static ViewportNavigation navigation(TestContext ctx) {
        ViewportNavigation navigation = ViewportNavigation.of(EsUiTest.prefab(ctx).sceneView.sceneEditor);
        ctx.require("the viewport has its navigation", navigation != null);
        return navigation;
    }

    /** The middle of an object's block on screen: the block is drawn round its object's origin. */
    private static Function<TestContext, float[]> at(String key) {
        return ctx -> EsUiTest.prefabViewPoint(ctx, get(ctx, key).transform().position());
    }

    private static float[] xArrow(TestContext ctx, float length) {
        float scale = ctx.get(SCALE);
        return EsUiTest.prefabViewPoint(ctx, new Vector3f(ctx.<Vector3f>get(WORLD)).add(length * scale, 0, 0));
    }

    private static void move(TestContext ctx, float[] at) {
        ctx.input().moveTo(at[0], at[1]);
    }
}
