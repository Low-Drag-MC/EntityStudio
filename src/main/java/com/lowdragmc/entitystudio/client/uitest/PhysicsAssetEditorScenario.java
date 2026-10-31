package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorState;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsSelection;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsToolsPanel;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsViewOptions;
import com.lowdragmc.entitystudio.gui.editor.physics.SizeHandles;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * <b>The physics asset editor</b> (doc 56 §17.11, 2b-1), the way an author would use it: an empty asset shown on mc_man,
 * Generate All Bodies, a body picked in the tree, a shape clicked in the viewport and a second Ctrl+clicked, a radius typed
 * for both and undone in one step, a click on nothing letting go, Save.
 *
 * <p>Every assertion reads the tab's asset, its state or the library — never a widget back.
 */
@LDLRegisterClient(name = "es_physics_asset_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsAssetEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioPhysicsAsset";
    private static final String PATH = "physics_scenario_path";
    private static final String HEAD = "physics_scenario_head";
    private static final String FIRST = "physics_scenario_first";
    private static final String FIRST_AT = "physics_scenario_first_at";
    private static final String SECOND = "physics_scenario_second";
    private static final String SECOND_AT = "physics_scenario_second_at";
    private static final String RADII = "physics_scenario_radii";
    private static final String CENTERS = "physics_scenario_centers";
    private static final String CENTER = "physics_scenario_center";
    private static final String WORLD = "physics_scenario_world";
    private static final String SCALE = "physics_scenario_scale";
    private static final String BEFORE = "physics_scenario_before";
    private static final String FAR_END = "physics_scenario_far_end";
    private static final String BEFORE_BODY = "physics_scenario_before_body";
    private static final String DRAG_TO = "physics_scenario_drag_to";
    private static final String PREFS = "physics_scenario_prefs";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "physics", "physics_asset").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(600).step("an empty physics asset, opened", ctx ->
                        ctx.put(PATH, EsUiTest.addAndOpen(ctx, PhysicsAssetResource.INSTANCE, NAME, new PhysicsAsset())))
                .waitUntil("its tab is open", ctx -> view(ctx) != null);
        EsUiTest.collapseScene(s, PhysicsAssetEditorScenario::view);
        s.settleMs(500).check("with no preview model it says to choose one", ctx -> view(ctx).preview().previewedSkeleton() == null)
                .screenshot("physics_01_empty");

        s.group("shown on mc_man: its rig resolves and its bones fill the tree", g -> g
                .step("choose mc_man as the preview model", ctx -> {
                    String ref = EsUiTest.firstRef(SourceModelResource.INSTANCE, "mc_man");
                    ctx.require("mc_man is in the library", ref != null);
                    // what the Preview Model row does when a model is picked in it
                    state(ctx).document.setPreviewSubject(PreviewSubject.source(ref));
                })
                .waitUntil("the model's rig", ctx -> view(ctx).preview().previewedSkeleton() != null)
                .waitUntil("its bones in the tree", ctx -> view(ctx).tree().tree().getNodeUIs().size() > 3));

        s.group("Generate All Bodies fits bodies and joints to it, as one undo step", g -> g
                .click("#es_physics_generate")
                .waitUntil("bodies on it", ctx -> asset(ctx).bodies.size() >= 6)
                .check("each with shapes, joined in one tree", ctx -> {
                    PhysicsAsset asset = asset(ctx);
                    ctx.log("bodies " + asset.bodies.stream().map(b -> b.bone + ":" + b.shapes.size()).toList()
                            + ", constraints " + asset.constraints.size());
                    return asset.bodies.stream().allMatch(b -> !b.shapes.isEmpty())
                            && asset.constraints.size() == asset.bodies.size() - 1;
                })
                .check("unsaved", ctx -> view(ctx).isDirty())
                .step("the head, by name or the highest", ctx -> {
                    ctx.put(HEAD, head(ctx));
                    var rig = view(ctx).preview().previewedSkeleton();
                    List<String> joints = new java.util.ArrayList<>();
                    for (int i = 0; i < rig.jointCount(); i++) {
                        joints.add(rig.joint(i).name() + "<" + rig.joint(i).parent());
                    }
                    ctx.log("head = " + ctx.get(HEAD) + "; joints " + joints);
                })
                .settleMs(600)
                .screenshot("physics_02_generated"));

        s.group("a body picked in the tree is the selection: Details shows its fields", g -> {
            EsUiTest.clickPoint(g, "the head's body row", ctx -> center(ctx.el("#es_physics_body_" + (String) ctx.get(HEAD)).element()));
            g.waitUntil("the head's body is selected", ctx -> state(ctx).selection()
                            .equals(List.of(new PhysicsSelection.Body(ctx.get(HEAD)))))
                    .awaitElement("#es_physics_physicsbody_physicsType")
                    .settleMs(300)
                    .screenshot("physics_03_body");
        });

        s.group("a shape clicked in the viewport is selected; Ctrl+click adds a second", g -> {
            g.waitUntil("the cursor on a body, the viewport says", ctx -> seek(ctx, FIRST_AT, FIRST, null));
            EsUiTest.clickPoint(g, "click it", ctx -> ctx.get(FIRST_AT));
            g.waitUntil("that shape alone is selected", ctx -> state(ctx).selection().equals(List.of(first(ctx))));
            g.waitUntil("the cursor on another body", ctx -> seek(ctx, SECOND_AT, SECOND, first(ctx).bone()));
            g.step("hold Ctrl", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_MOD_CONTROL));
            EsUiTest.clickPoint(g, "Ctrl+click it", ctx -> ctx.get(SECOND_AT));
            g.step("let go of Ctrl", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0))
                    .waitUntil("both shapes", ctx -> state(ctx).selection().equals(List.of(first(ctx), second(ctx))))
                    .awaitElement("#es_physics_physicsshape_radius")
                    .settleMs(300)
                    .screenshot("physics_04_two_shapes");
        });

        s.group("a radius typed for two shapes is both shapes'; one undo puts both back", g -> g
                .step("remember the radii, type 0.31", ctx -> {
                    ctx.put(RADII, new float[]{shape(ctx, first(ctx)).radius, shape(ctx, second(ctx)).radius});
                    NumberConfigurator row = (NumberConfigurator) ctx.el("#es_physics_physicsshape_radius").element();
                    row.textField.setText("0.3", true);
                    row.textField.setText("0.31", true);
                })
                .waitUntil("both 0.31", ctx -> Math.abs(shape(ctx, first(ctx)).radius - 0.31f) < 1e-4f
                        && Math.abs(shape(ctx, second(ctx)).radius - 0.31f) < 1e-4f)
                .settleMs(300)
                .screenshot("physics_05_radius")
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("both back, the typing one step", ctx -> {
                    float[] radii = ctx.get(RADII);
                    return shape(ctx, first(ctx)).radius == radii[0] && shape(ctx, second(ctx)).radius == radii[1];
                })
                .check("still selected after the undo", ctx -> state(ctx).selection().size() == 2));

        s.group("a centre's X typed for two shapes is both shapes' X, their Y and Z still each their own; one undo", g -> g
                .step("remember the centres, type 0.05 in X", ctx -> {
                    Vector3f a = new Vector3f(shape(ctx, first(ctx)).center), b = new Vector3f(shape(ctx, second(ctx)).center);
                    ctx.log("centres " + a + " and " + b);
                    ctx.require("the two centres differ in Y or Z, or keeping them their own shows nothing", a.y != b.y || a.z != b.z);
                    ctx.put(CENTERS, new Vector3f[]{a, b});
                    Configurator row = (Configurator) ctx.el("#es_physics_physicsshape_center").element();
                    ((NumberConfigurator) row.inlineContainer.getChildren().getFirst()).textField.setText("0.05", true);
                })
                .waitUntil("both at X 0.05, each its own Y and Z", ctx -> {
                    Vector3f[] before = ctx.get(CENTERS);
                    Vector3f a = shape(ctx, first(ctx)).center, b = shape(ctx, second(ctx)).center;
                    return Math.abs(a.x - 0.05f) < 1e-5f && Math.abs(b.x - 0.05f) < 1e-5f
                            && a.y == before[0].y && a.z == before[0].z && b.y == before[1].y && b.z == before[1].z;
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("both back", ctx -> {
                    Vector3f[] before = ctx.get(CENTERS);
                    return shape(ctx, first(ctx)).center.equals(before[0]) && shape(ctx, second(ctx)).center.equals(before[1]);
                }));

        s.group("the gizmo moves the selected shape along X, and the whole drag is one undo step", g -> g
                .step("the first shape alone selected, the gizmo in world axes", ctx -> {
                    state(ctx).select(first(ctx));
                    gizmo(ctx).setSpace(TransformGizmo.Space.GLOBAL);
                })
                .key(GLFW.GLFW_KEY_W, 0)
                .waitUntil("the gizmo is on the shape, moving", ctx -> gizmo(ctx).getTargetTransform() != null
                        && gizmo(ctx).getMode() == TransformGizmo.Mode.TRANSLATE)
                .step("remember where it is; hover the X arrow", ctx -> {
                    ctx.put(CENTER, new Vector3f(shape(ctx, first(ctx)).center));
                    ctx.put(WORLD, worldCenter(ctx, first(ctx)));
                    ctx.put(SCALE, gizmo(ctx).getGizmoScale());
                    move(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH));
                })
                .frames(3)
                .check("the X arrow is hovered", ctx -> gizmo(ctx).getHoverHandle() == TransformGizmo.Handle.AXIS_X)
                .step("press on it", ctx -> press(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH)))
                .frames(2)
                .step("drag it out along X", ctx -> dragTo(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f)))
                .frames(2)
                .step("let go", ctx -> release(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f)))
                .check("moved along world X by what was dragged", ctx -> {
                    Vector3f moved = worldCenter(ctx, first(ctx)).sub(ctx.<Vector3f>get(WORLD));
                    float scale = ctx.get(SCALE);
                    ctx.log("moved " + moved + ", gizmo scale " + scale);
                    return Math.abs(moved.x - 0.5f * scale) < 0.1f * scale && Math.abs(moved.y) < 0.1f * scale
                            && Math.abs(moved.z) < 0.1f * scale;
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("back where it was: the drag was one step", ctx ->
                        shape(ctx, first(ctx)).center.distance(ctx.<Vector3f>get(CENTER)) < 1e-5f));

        s.group("a size handle pulls the capsule's end: both ends apart, or with Alt only the end pulled", g -> g
                .step("park the gizmo; aim at the top end's handle", ctx -> {
                    view(ctx).preview().setGizmoMode(TransformGizmo.Mode.NONE);
                    ctx.put(BEFORE, shape(ctx, first(ctx)).copy());
                    move(ctx, handlePoint(ctx));
                })
                .frames(4)
                .check("the handle is under the cursor", ctx -> topHandle(ctx).equals(view(ctx).preview().hoveredHandle()))
                .step("press on it", ctx -> press(ctx, handlePoint(ctx)))
                .frames(2)
                .step("drag 30 pixels outward", ctx -> dragTo(ctx, ctx.put(DRAG_TO, outward(ctx, 30))))
                .frames(3)
                .screenshot("physics_06_resizing")
                .step("let go", ctx -> release(ctx, ctx.get(DRAG_TO)))
                .check("longer, its middle where it was", ctx -> {
                    PhysicsShape before = ctx.get(BEFORE), now = shape(ctx, first(ctx));
                    ctx.log("half height " + before.halfHeight + " -> " + now.halfHeight);
                    return now.halfHeight > before.halfHeight + 0.01f && now.center.distance(before.center) < 1e-5f;
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("as it was", ctx -> shape(ctx, first(ctx)).equals(ctx.get(BEFORE)))
                .step("hold Alt; aim at the handle again", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_MOD_ALT);
                    ctx.put(FAR_END, end(ctx, -1));
                    move(ctx, handlePoint(ctx));
                })
                .frames(4)
                .step("press on it", ctx -> press(ctx, handlePoint(ctx)))
                .frames(2)
                .step("drag 30 pixels outward", ctx -> dragTo(ctx, ctx.put(DRAG_TO, outward(ctx, 30))))
                .frames(3)
                .step("let go, and of Alt", ctx -> {
                    release(ctx, ctx.get(DRAG_TO));
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                })
                .check("longer, the far end where it was", ctx -> {
                    PhysicsShape before = ctx.get(BEFORE), now = shape(ctx, first(ctx));
                    float stayed = end(ctx, -1).distance(ctx.<Vector3f>get(FAR_END));
                    ctx.log("half height " + before.halfHeight + " -> " + now.halfHeight + ", far end moved " + stayed);
                    return now.halfHeight > before.halfHeight + 0.005f && stayed < 1e-4f;
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("as it was", ctx -> shape(ctx, first(ctx)).equals(ctx.get(BEFORE))));

        s.group("Ctrl+2 on a bone with no body gives it a capsule; Delete takes it away with the body; undo brings it back", g -> {
            EsUiTest.clickPoint(g, "the Knee_L bone", EsUiTest.at("#es_physics_bone_Knee_L"));
            g.waitUntil("the bone is selected", ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Bone("Knee_L"))))
                    .key(GLFW.GLFW_KEY_2, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil("a body with one capsule, named as UE names it, selected", ctx -> {
                        PhysicsBody knee = asset(ctx).body("Knee_L");
                        return knee != null && knee.shapes.size() == 1 && knee.shapes.getFirst().name.equals("Knee_L_capsule")
                                && state(ctx).selection().equals(List.of(new PhysicsSelection.Shape("Knee_L", 0)));
                    })
                    .settleMs(300)
                    .screenshot("physics_07_added")
                    .key(GLFW.GLFW_KEY_DELETE, 0)
                    .waitUntil("gone, and its body with it", ctx -> asset(ctx).body("Knee_L") == null)
                    .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("back", ctx -> asset(ctx).body("Knee_L") != null)
                    .step("undo the adding too", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("no body on the knee again", ctx -> asset(ctx).body("Knee_L") == null);
        });

        // mc_man's Leg_L hangs from Thigh_L beside the bare Knee_L: the one body below the thigh's
        s.group("a body's menu: Physics Type, All Below: Kinematic — the thigh and the leg under it, nothing else", g -> {
            EsUiTest.rightClickPoint(g, "the Thigh_L body row", ctx -> center(ctx.el("#es_physics_body_Thigh_L").element()));
            EsUiTest.hoverMenuBranch(g, "open Physics Type", "Physics Type");
            g.frames(2);
            EsUiTest.clickMenuLeaf(g, "All Below: Kinematic", "All Below: Kinematic");
            g.waitUntil("the thigh and the leg kinematic", ctx -> type(ctx, "Thigh_L") == PhysicsType.KINEMATIC
                            && type(ctx, "Leg_L") == PhysicsType.KINEMATIC)
                    .check("the rest as they were", ctx -> asset(ctx).bodies.stream()
                            .filter(body -> !body.bone.equals("Thigh_L") && !body.bone.equals("Leg_L"))
                            .allMatch(body -> body.physicsType == PhysicsType.DEFAULT))
                    .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("default again, both", ctx -> type(ctx, "Thigh_L") == PhysicsType.DEFAULT
                            && type(ctx, "Leg_L") == PhysicsType.DEFAULT);
        });

        s.group("G shows only the selected body; Shift+G shows everything again", g -> {
            // a click, as an author's would: after the menu closed nothing holds the keys
            EsUiTest.clickPoint(g, "the head's body row", ctx -> center(ctx.el("#es_physics_body_" + (String) ctx.get(HEAD)).element()));
            g.waitUntil("the head's body is selected", ctx -> state(ctx).selection()
                            .equals(List.of(new PhysicsSelection.Body(ctx.get(HEAD)))))
                    .key(GLFW.GLFW_KEY_G, 0)
                    .waitUntil("every other body hidden", ctx -> hidden(ctx).size() == asset(ctx).bodies.size() - 1
                            && !hidden(ctx).contains((String) ctx.get(HEAD)))
                    .settleMs(300)
                    .screenshot("physics_08_isolated")
                    .key(GLFW.GLFW_KEY_G, GLFW.GLFW_MOD_SHIFT)
                    .waitUntil("all shown", ctx -> hidden(ctx).isEmpty());
        });

        s.group("a body's properties copied onto another: its shapes and settings, on its own bone; one undo", g -> g
                .step("the head's body selected", ctx -> state(ctx).select(new PhysicsSelection.Body(ctx.get(HEAD))))
                .key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                .step("the second body selected", ctx -> {
                    ctx.put(BEFORE_BODY, asset(ctx).body(second(ctx).bone()).copy());
                    state(ctx).select(new PhysicsSelection.Body(second(ctx).bone()));
                })
                .key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                .waitUntil("the second body has the head's shapes, on its own bone", ctx -> {
                    PhysicsBody head = asset(ctx).body(ctx.get(HEAD)), other = asset(ctx).body(second(ctx).bone());
                    return other != null && other.shapes.equals(head.shapes) && other.bone.equals(second(ctx).bone());
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("its own again", ctx -> asset(ctx).body(second(ctx).bone()).equals(ctx.get(BEFORE_BODY))));

        s.group("the Tools button follows the selection: Add Bodies fits one on a bare bone, joined to the body above", g -> {
            // a bone that has a body is asked for by name too: its body fitted again, not the whole asset generated (UE)
            EsUiTest.clickPoint(g, "the Thigh_L bone", EsUiTest.at("#es_physics_bone_Thigh_L"));
            g.waitUntil("it says Add Bodies", ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Bone("Thigh_L")))
                    && view(ctx).tools().mode() == PhysicsToolsPanel.Mode.ADD_BODIES);
            EsUiTest.clickPoint(g, "the Knee_L bone", EsUiTest.at("#es_physics_bone_Knee_L"));
            g.waitUntil("it says Add Bodies", ctx -> view(ctx).tools().mode() == PhysicsToolsPanel.Mode.ADD_BODIES
                            && EsUiTest.textOf(ctx.el("#es_physics_generate").element()).contains("Add Bodies"))
                    .click("#es_physics_generate")
                    .waitUntil("a fitted body on the knee, joined to the thigh, selected", ctx -> {
                        PhysicsBody knee = asset(ctx).body("Knee_L");
                        return knee != null && !knee.shapes.isEmpty() && asset(ctx).constraintBetween("Knee_L", "Thigh_L") != null
                                && state(ctx).selection().equals(List.of(new PhysicsSelection.Body("Knee_L")));
                    })
                    .settleMs(300)
                    .screenshot("physics_09_added_body")
                    .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("no body on the knee again", ctx -> asset(ctx).body("Knee_L") == null);
        });

        s.group("Re-generate Bodies fits a selected body again, over what was edited by hand", g -> {
            EsUiTest.clickPoint(g, "the head's body row", ctx -> center(ctx.el("#es_physics_body_" + (String) ctx.get(HEAD)).element()));
            g.waitUntil("it says Re-generate Bodies", ctx -> view(ctx).tools().mode() == PhysicsToolsPanel.Mode.REGENERATE_BODIES)
                    .step("remember its fitted shapes; make it twice as wide by hand", ctx -> {
                        ctx.put(BEFORE_BODY, asset(ctx).body(ctx.get(HEAD)).copy());
                        view(ctx).edit(net.minecraft.network.chat.Component.literal("widen"), null, () -> {
                            PhysicsBody head = asset(ctx).body(ctx.get(HEAD));
                            head.shapes.getFirst().radius *= 2;
                            com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits.shapesEdited(head);
                        });
                    })
                    .click("#es_physics_generate")
                    .waitUntil("fitted as before", ctx -> asset(ctx).body(ctx.get(HEAD)).shapes
                            .equals(ctx.<PhysicsBody>get(BEFORE_BODY).shapes));
        });

        s.group("the Show menu's Mass Labels write each body's mass on it", g -> {
            g.step("keep the editor's settings to put back", ctx -> ctx.put(PREFS, EditorPrefs.snapshot()));
            g.click("#es_physics_show");
            EsUiTest.hoverMenuBranch(g, "open Model", "Model");
            g.frames(2);
            EsUiTest.clickMenuLeaf(g, "Mass Labels", "Mass Labels");
            g.waitUntil("on", ctx -> PhysicsViewOptions.massLabels());
            // the menu stays open for more ticks; a click anywhere else puts it away
            EsUiTest.clickPoint(g, "the toolbar's status", EsUiTest.at("#es_physics_status"));
            g.waitUntil("the menu is gone", ctx -> !ctx.exists(".__menu_branch-node__"))
                    .settleMs(400)
                    .screenshot("physics_10_mass_labels");
        });

        s.group("a body on a bone the model does not have is pointed out, and taken away with one click", g -> g
                .step("a body on a ghost bone, nothing selected", ctx -> {
                    view(ctx).edit(net.minecraft.network.chat.Component.literal("ghost"), null,
                            () -> com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits.addShape(asset(ctx), "Ghost",
                                    PhysicsShape.Kind.SPHERE, false));
                    state(ctx).clearSelection();
                })
                .awaitElement("#es_physics_remove_missing")
                .check("the tree lists it apart", ctx -> view(ctx).tree().tree().getNodeUIs().keySet().stream()
                        .anyMatch(node -> node.kind() == com.lowdragmc.entitystudio.gui.editor.physics.PhysicsTreeNode.Kind.MISSING))
                .settleMs(300)
                .screenshot("physics_11_missing_bone"));
        // a point, not the element: a button acts on the press, and this one goes with what it removed
        s.group("…the one click", g -> {
            EsUiTest.clickPoint(g, "Remove Those Bodies", EsUiTest.at("#es_physics_remove_missing"));
            g.waitUntil("gone", ctx -> asset(ctx).body("Ghost") == null);
        });

        s.group("a click on nothing lets go", g -> {
            g.step("a shape selected", ctx -> state(ctx).select(first(ctx)))
                    .waitUntil("it is", ctx -> state(ctx).selection().equals(List.of(first(ctx))));
            EsUiTest.clickPoint(g, "an empty corner of the viewport", ctx -> {
                UIElement scene = view(ctx).preview().sceneEditor().scene;
                return new float[]{scene.getPositionX() + 12, scene.getPositionY() + scene.getSizeHeight() - 12};
            });
            g.waitUntil("nothing selected", ctx -> state(ctx).selection().isEmpty());
        });

        s.group("Save writes the asset to the library", g -> g
                .click("#es_physics_save")
                .waitUntil("saved", ctx -> !view(ctx).isDirty())
                .check("the library's asset is the tab's", ctx -> {
                    PhysicsAsset saved = EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE).getResource(ctx.get(PATH));
                    return saved != null && saved.equals(asset(ctx));
                }));

        s.teardown("put the editor's settings back", ctx -> {
            net.minecraft.nbt.CompoundTag saved = ctx.get(PREFS);
            if (saved != null) {
                EditorPrefs.restore(saved);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's asset back out", ctx -> {
            var provider = EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (provider != null && path != null && provider.hasResource(path)) {
                provider.removeResource(path);
            }
        });
    }

    // ---- the tab ----

    @Nullable
    private static PhysicsAssetEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        return path == null ? null : PhysicsAssetContainer.openOn(path);
    }

    private static PhysicsAssetEditorState state(TestContext ctx) {
        PhysicsAssetEditorView view = view(ctx);
        ctx.require("the physics asset tab is open", view != null);
        return view.state();
    }

    private static PhysicsAsset asset(TestContext ctx) {
        return state(ctx).asset();
    }

    @Nullable
    private static PhysicsType type(TestContext ctx, String bone) {
        PhysicsBody body = asset(ctx).body(bone);
        return body == null ? null : body.physicsType;
    }

    private static PhysicsShape shape(TestContext ctx, PhysicsSelection.Shape key) {
        PhysicsBody body = asset(ctx).body(key.bone());
        ctx.require("a shape " + key, body != null && key.index() < body.shapes.size());
        return body.shapes.get(key.index());
    }

    private static PhysicsSelection.Shape first(TestContext ctx) {
        return ctx.get(FIRST);
    }

    private static PhysicsSelection.Shape second(TestContext ctx) {
        return ctx.get(SECOND);
    }

    /** The head's body: by name, else the highest one. */
    private static String head(TestContext ctx) {
        for (PhysicsBody body : asset(ctx).bodies) {
            if (body.bone.toLowerCase(Locale.ROOT).contains("head")) {
                return body.bone;
            }
        }
        return asset(ctx).bodies.stream().max(Comparator.comparingDouble(b -> world(ctx, b.bone).m31())).orElseThrow().bone;
    }

    private static Matrix4f world(TestContext ctx, String bone) {
        Matrix4f world = view(ctx).preview().boneWorld(bone);
        ctx.require("the bone " + bone + " on the preview model", world != null);
        return world;
    }

    /**
     * Moves the cursor over the viewport, outward from its middle in rings, until the viewport says the cursor is on a shape
     * of a body other than {@code notBone} — its own pick under a real cursor, nothing the test works out itself. One poll a
     * frame; each spot is given a few frames for the hover to catch up.
     */
    private static boolean seek(TestContext ctx, String atKey, String shapeKey, @Nullable String notBone) {
        int[] seeking = ctx.get(atKey + "_seek");
        if (seeking == null) {
            seeking = new int[]{0, -1};
            ctx.put(atKey + "_seek", seeking);
        }
        if (seeking[1] < 0) {
            float[] at = spiral(ctx, seeking[0]);
            ctx.require("a body somewhere under the cursor in the viewport", at != null);
            ctx.put(atKey, at);
            ctx.input().moveTo(at[0], at[1]);
            seeking[1] = 0;
            return false;
        }
        if (++seeking[1] < 4) {
            return false;
        }
        PhysicsSelection.Shape hovered = state(ctx).hovered();
        if (hovered != null && !hovered.bone().equals(notBone)) {
            ctx.put(shapeKey, hovered);
            ctx.log("the cursor at spot " + seeking[0] + " is on " + hovered);
            return true;
        }
        seeking[0]++;
        seeking[1] = -1;
        return false;
    }

    /** The n-th spot of a square spiral over the viewport's middle, a fourteenth of its height apart; null past the last. */
    @Nullable
    private static float[] spiral(TestContext ctx, int n) {
        UIElement scene = view(ctx).preview().sceneEditor().scene;
        float step = scene.getSizeHeight() / 14f;
        float cx = scene.getPositionX() + scene.getSizeWidth() / 2f, cy = scene.getPositionY() + scene.getSizeHeight() / 2f;
        int index = 0;
        for (int ring = 0; ring <= 6; ring++) {
            for (int dy = -ring; dy <= ring; dy++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) {
                        continue;
                    }
                    if (index++ == n) {
                        return new float[]{cx + dx * step, cy + dy * step};
                    }
                }
            }
        }
        return null;
    }

    private static float[] center(UIElement element) {
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
    }

    // ---- aiming in the viewport ----

    private static TransformGizmo gizmo(TestContext ctx) {
        return view(ctx).preview().sceneEditor().getTransformGizmo();
    }

    private static java.util.Set<String> hidden(TestContext ctx) {
        return view(ctx).preview().hiddenBodies();
    }

    /** A shape's middle in the scene. */
    private static Vector3f worldCenter(TestContext ctx, PhysicsSelection.Shape key) {
        return world(ctx, key.bone()).transformPosition(new Vector3f(shape(ctx, key).center));
    }

    /** A point on the gizmo's X arrow as it stood when the drag began, so a drag does not chase what it moves. */
    private static float[] xArrow(TestContext ctx, float length) {
        float scale = ctx.get(SCALE);
        return project(ctx, new Vector3f(ctx.<Vector3f>get(WORLD)).add(length * scale, 0, 0));
    }

    private static SizeHandles.Handle topHandle(TestContext ctx) {
        for (SizeHandles.Handle handle : view(ctx).preview().sizeHandles().handles()) {
            if (handle.measure() == SizeHandles.Measure.LENGTH && handle.sign() > 0) {
                return handle;
            }
        }
        throw new IllegalStateException("the selected shape has no length handle: it is not a capsule");
    }

    private static float[] handlePoint(TestContext ctx) {
        return project(ctx, view(ctx).preview().sizeHandles().worldPoint(topHandle(ctx)));
    }

    /** {@code pixels} on screen from the top handle, the way its capsule runs. */
    private static float[] outward(TestContext ctx, float pixels) {
        Vector3f at = view(ctx).preview().sizeHandles().worldPoint(topHandle(ctx));
        float[] from = project(ctx, at);
        float[] toward = project(ctx, new Vector3f(at).add(frame(ctx).transformDirection(new Vector3f(0, 0.05f, 0))));
        float dx = toward[0] - from[0], dy = toward[1] - from[1];
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        ctx.require("the capsule is not end-on to the camera", length > 1e-3f);
        return new float[]{from[0] + dx / length * pixels, from[1] + dy / length * pixels};
    }

    /** The first shape's frame in the scene. */
    private static Matrix4f frame(TestContext ctx) {
        PhysicsShape shape = shape(ctx, first(ctx));
        return world(ctx, first(ctx).bone()).translate(shape.center).rotate(shape.rotation);
    }

    /** One end of the first (capsule) shape in the scene: {@code sign} 1 its top, -1 its bottom. */
    private static Vector3f end(TestContext ctx, int sign) {
        PhysicsShape shape = shape(ctx, first(ctx));
        return frame(ctx).transformPosition(new Vector3f(0, sign * (shape.halfHeight + shape.radius), 0));
    }

    /**
     * A point in the scene on screen — recomputed from the camera, as LDLib2's own gizmo scenarios do: the scene editor's
     * {@code project} reads the live GL state and means nothing outside the scene's render pass.
     */
    private static float[] project(TestContext ctx, Vector3f world) {
        var scene = view(ctx).preview().sceneEditor().scene;
        var renderer = scene.getRenderer();
        ctx.require("the viewport has a renderer", renderer != null);
        Vector3f eye = renderer.getEyePos();
        Vector3f forward = new Vector3f(renderer.getLookAt()).sub(eye).normalize();
        Vector3f right = new Vector3f(forward).cross(renderer.getWorldUp()).normalize();
        Vector3f up = new Vector3f(right).cross(forward).normalize();
        Vector3f offset = new Vector3f(world).sub(eye);
        float width = scene.getContentWidth(), height = scene.getPaddingHeight();
        float depth = offset.dot(forward);
        ctx.require("the point is in front of the camera", depth > 1e-4f);
        float tan = (float) Math.tan(Math.toRadians(renderer.getFov() * 0.5));
        float x = offset.dot(right) / (depth * tan * (width / height));
        float y = offset.dot(up) / (depth * tan);
        ctx.require("the point is inside the viewport", Math.abs(x) <= 1 && Math.abs(y) <= 1);
        return new float[]{scene.getContentX() + (x * 0.5f + 0.5f) * width, scene.getContentY() + (0.5f - y * 0.5f) * height};
    }

    private static void move(TestContext ctx, float[] at) {
        ctx.input().moveTo(at[0], at[1]);
    }

    private static void press(TestContext ctx, float[] at) {
        ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
    }

    private static void dragTo(TestContext ctx, float[] at) {
        ctx.input().dragTo(at[0], at[1], Keys.MOUSE_LEFT);
    }

    private static void release(TestContext ctx, float[] at) {
        ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
    }
}
