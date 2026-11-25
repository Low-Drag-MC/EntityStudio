package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.*;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.physics.ChainPreset;
import com.lowdragmc.entitystudio.gui.editor.physics.LimitHandles;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorState;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsSelection;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsSimulation;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsToolsPanel;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsTreeNode;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsViewOptions;
import com.lowdragmc.entitystudio.gui.editor.physics.ShapeTessellation;
import com.lowdragmc.entitystudio.gui.editor.physics.SizeHandles;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportNavigation;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The physics asset editor</b> (doc 56 §17.11, 2b-1), the way an author would use it: an empty asset shown on mc_man,
 * Generate All Bodies, a body picked in the tree, a shape clicked in the viewport and a second Ctrl+clicked, a radius typed
 * for both and undone in one step, a click on nothing letting go, Save.
 *
 * <p>Every assertion reads the tab's asset, its state or the library — never a widget back.
 */
@LDLRegisterClient(
        name = "es_physics_asset_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsAssetEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioPhysicsAsset";
    private static final String PATH = "physics_scenario_path";
    private static final String HEAD = "physics_scenario_head";
    private static final String VIEW_ANGLES = "physics_scenario_view_angles";
    private static final String FIRST = "physics_scenario_first";
    private static final String FIRST_AT = "physics_scenario_first_at";
    private static final String SECOND = "physics_scenario_second";
    private static final String SECOND_AT = "physics_scenario_second_at";
    private static final String RADII = "physics_scenario_radii";
    private static final String CENTERS = "physics_scenario_centers";
    private static final String JOINT = "physics_scenario_joint";
    private static final String JOINT_AT = "physics_scenario_joint_at";
    private static final String BEFORE_JOINT = "physics_scenario_before_joint";
    private static final String CAMERA = "physics_scenario_camera";
    private static final String JOINTS_BEFORE = "physics_scenario_joints_before";
    private static final String BEFORE_FRAME = "physics_scenario_before_frame";
    private static final String BEFORE_ENDS = "physics_scenario_before_ends";
    private static final String LIMIT = "physics_scenario_limit";
    private static final String OTHER_JOINT = "physics_scenario_other_joint";
    private static final String CENTER = "physics_scenario_center";
    private static final String WORLD = "physics_scenario_world";
    private static final String SCALE = "physics_scenario_scale";
    private static final String BEFORE = "physics_scenario_before";
    private static final String CHAIN_BEFORE = "physics_scenario_chain_before";
    private static final String FAR_END = "physics_scenario_far_end";
    private static final String BEFORE_BODY = "physics_scenario_before_body";
    private static final String DRAG_TO = "physics_scenario_drag_to";
    private static final String PREFS = "physics_scenario_prefs";
    private static final String POKE = "physics_scenario_poke";
    private static final String BLEND = "physics_scenario_blend";
    private static final String CALM = "physics_scenario_calm";
    private static final String VIEW_WAS = "physics_scenario_view_was";
    private static final String OPTIONS_WAS = "physics_scenario_options_was";
    private static final String HAND_AT = "physics_scenario_hand_at";
    private static final String SIM_PREFS = "physics_scenario_sim_prefs";
    private static final String HOME = "physics_scenario_home";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "physics", "physics_asset").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // the simulation's scope, motion, view and options are kept for the next session: put back whatever happens
        s.step(
                "keep the editor's settings and the simulation's options to put back; the viewport's as they come",
                ctx -> {
                    CompoundTag kept = EditorPrefs.snapshot();
                    ctx.put(PREFS, kept);
                    ctx.put(OPTIONS_WAS, new float[] {
                        PhysicsSimulation.OPTIONS.physicsBlend, PhysicsSimulation.OPTIONS.pokeStrength
                    });
                    // what an earlier run or a hand in this window left switched on (Only Selected Constraints, once)
                    // is not what
                    // these steps look at
                    for (String key : kept.getAllKeys()) {
                        if (key.startsWith("physics.") && !key.equals("physics.simulation.options")) {
                            EditorPrefs.remove(key);
                        }
                    }
                });
        EsUiTest.reimportSources(s);
        s.settleMs(600)
                .step(
                        "an empty physics asset, opened",
                        ctx -> ctx.put(
                                PATH,
                                EsUiTest.addAndOpen(ctx, PhysicsAssetResource.INSTANCE, NAME, new PhysicsAsset())))
                .waitUntil("its tab is open", ctx -> view(ctx) != null);
        EsUiTest.collapseScene(s, PhysicsAssetEditorScenario::view);
        s.settleMs(500)
                .check(
                        "with no preview model it says to choose one",
                        ctx -> view(ctx).preview().previewedSkeleton() == null)
                .screenshot("physics_01_empty");

        s.group("shown on mc_man: its rig resolves and its bones fill the tree", g -> g.step(
                        "choose mc_man as the preview model", ctx -> {
                            String ref = EsUiTest.firstRef(SourceModelResource.INSTANCE, "mc_man");
                            ctx.require("mc_man is in the library", ref != null);
                            // what the Preview Model row does when a model is picked in it
                            state(ctx).document.setPreviewSubject(PreviewSubject.source(ref));
                        })
                .waitUntil("the model's rig", ctx -> view(ctx).preview().previewedSkeleton() != null)
                .waitUntil(
                        "its bones in the tree",
                        ctx -> view(ctx).tree().tree().getNodeUIs().size() > 3));

        s.group("Generate All Bodies fits bodies and joints to it, as one undo step", g -> g.click(
                        "#es_physics_generate")
                .waitUntil("bodies on it", ctx -> asset(ctx).bodies.size() >= 6)
                .check("each with shapes, joined in one tree", ctx -> {
                    PhysicsAsset asset = asset(ctx);
                    ctx.log("bodies "
                            + asset.bodies.stream()
                                    .map(b -> b.bone + ":" + b.shapes.size())
                                    .toList() + ", constraints " + asset.constraints.size());
                    return asset.bodies.stream().allMatch(b -> !b.shapes.isEmpty())
                            && asset.constraints.size() == asset.bodies.size() - 1;
                })
                .check("unsaved", ctx -> view(ctx).isDirty())
                .step("the head, by name or the highest", ctx -> {
                    ctx.put(HEAD, head(ctx));
                    var rig = view(ctx).preview().previewedSkeleton();
                    List<String> joints = new ArrayList<>();
                    for (int i = 0; i < rig.jointCount(); i++) {
                        joints.add(rig.joint(i).name() + "<" + rig.joint(i).parent());
                    }
                    ctx.log("head = " + ctx.get(HEAD) + "; joints " + joints);
                })
                .settleMs(600)
                .screenshot("physics_02_generated"));

        s.group("a body picked in the tree is the selection: Details shows its fields", g -> {
            EsUiTest.clickPoint(
                    g,
                    "the head's body row",
                    ctx -> center(
                            ctx.el("#es_physics_body_" + (String) ctx.get(HEAD)).element()));
            g.waitUntil(
                            "the head's body is selected",
                            ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Body(ctx.get(HEAD)))))
                    .awaitElement("#es_physics_physicsbody_physicsType")
                    .settleMs(300)
                    .screenshot("physics_03_body");
        });

        s.group("a shape clicked in the viewport is selected; Ctrl+click adds a second", g -> {
            g.waitUntil("the cursor on a body, the viewport says", ctx -> seek(ctx, FIRST_AT, FIRST, null));
            EsUiTest.clickPoint(g, "click it", ctx -> ctx.get(FIRST_AT));
            g.waitUntil(
                    "that shape alone is selected",
                    ctx -> state(ctx).selection().equals(List.of(first(ctx))));
            g.waitUntil(
                    "the cursor on another body",
                    ctx -> seek(ctx, SECOND_AT, SECOND, first(ctx).bone()));
            g.step("hold Ctrl", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_MOD_CONTROL));
            EsUiTest.clickPoint(g, "Ctrl+click it", ctx -> ctx.get(SECOND_AT));
            g.step("let go of Ctrl", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0))
                    .waitUntil("both shapes", ctx -> state(ctx).selection().equals(List.of(first(ctx), second(ctx))))
                    .awaitElement("#es_physics_physicsshape_radius")
                    .settleMs(300)
                    .screenshot("physics_04_two_shapes");
        });

        s.group("a radius typed for two shapes is both shapes'; one undo puts both back", g -> g.step(
                        "remember the radii, type 0.31", ctx -> {
                            ctx.put(RADII, new float[] {shape(ctx, first(ctx)).radius, shape(ctx, second(ctx)).radius});
                            NumberConfigurator row = (NumberConfigurator)
                                    ctx.el("#es_physics_physicsshape_radius").element();
                            row.textField.setText("0.3", true);
                            row.textField.setText("0.31", true);
                        })
                .waitUntil(
                        "both 0.31",
                        ctx -> Math.abs(shape(ctx, first(ctx)).radius - 0.31f) < 1e-4f
                                && Math.abs(shape(ctx, second(ctx)).radius - 0.31f) < 1e-4f)
                .settleMs(300)
                .screenshot("physics_05_radius")
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("both back, the typing one step", ctx -> {
                    float[] radii = ctx.get(RADII);
                    return shape(ctx, first(ctx)).radius == radii[0] && shape(ctx, second(ctx)).radius == radii[1];
                })
                .check(
                        "still selected after the undo",
                        ctx -> state(ctx).selection().size() == 2));

        s.group(
                "a centre's X typed for two shapes is both shapes' X, their Y and Z still each their own; one undo",
                g -> g.step("remember the centres, type 0.05 in X", ctx -> {
                            Vector3f a = new Vector3f(shape(ctx, first(ctx)).center),
                                    b = new Vector3f(shape(ctx, second(ctx)).center);
                            ctx.log("centres " + a + " and " + b);
                            ctx.require(
                                    "the two centres differ in Y or Z, or keeping them their own shows nothing",
                                    a.y != b.y || a.z != b.z);
                            ctx.put(CENTERS, new Vector3f[] {a, b});
                            Configurator row = (Configurator)
                                    ctx.el("#es_physics_physicsshape_center").element();
                            ((NumberConfigurator)
                                            row.inlineContainer.getChildren().getFirst())
                                    .textField.setText("0.05", true);
                        })
                        .waitUntil("both at X 0.05, each its own Y and Z", ctx -> {
                            Vector3f[] before = ctx.get(CENTERS);
                            Vector3f a = shape(ctx, first(ctx)).center, b = shape(ctx, second(ctx)).center;
                            return Math.abs(a.x - 0.05f) < 1e-5f
                                    && Math.abs(b.x - 0.05f) < 1e-5f
                                    && a.y == before[0].y
                                    && a.z == before[0].z
                                    && b.y == before[1].y
                                    && b.z == before[1].z;
                        })
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("both back", ctx -> {
                            Vector3f[] before = ctx.get(CENTERS);
                            return shape(ctx, first(ctx)).center.equals(before[0])
                                    && shape(ctx, second(ctx)).center.equals(before[1]);
                        }));

        s.group("the gizmo moves the selected shape along X, and the whole drag is one undo step", g -> g.step(
                        "the first shape alone selected, the gizmo in world axes", ctx -> {
                            state(ctx).select(first(ctx));
                            gizmo(ctx).setSpace(TransformGizmo.Space.GLOBAL);
                        })
                .key(GLFW.GLFW_KEY_W, 0)
                .waitUntil(
                        "the gizmo is on the shape, moving",
                        ctx -> gizmo(ctx).getTargetTransform() != null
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
                    return Math.abs(moved.x - 0.5f * scale) < 0.1f * scale
                            && Math.abs(moved.y) < 0.1f * scale
                            && Math.abs(moved.z) < 0.1f * scale;
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil(
                        "back where it was: the drag was one step",
                        ctx -> shape(ctx, first(ctx)).center.distance(ctx.<Vector3f>get(CENTER)) < 1e-5f));

        s.group("a size handle pulls the capsule's end: both ends apart, or with Alt only the end pulled", g -> g.step(
                        "park the gizmo; aim at the top end's handle", ctx -> {
                            view(ctx).preview().setGizmoMode(TransformGizmo.Mode.NONE);
                            ctx.put(BEFORE, shape(ctx, first(ctx)).copy());
                            move(ctx, handlePoint(ctx));
                        })
                .frames(4)
                .check("the handle is under the cursor", ctx -> topHandle(ctx)
                        .equals(view(ctx).preview().hoveredHandle()))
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

        s.group(
                "Ctrl+2 on a bone with no body gives it a capsule; Delete takes it away with the body; undo brings it back",
                g -> {
                    EsUiTest.clickPoint(g, "the Knee_L bone", EsUiTest.at("#es_physics_bone_Knee_L"));
                    g.waitUntil(
                                    "the bone is selected",
                                    ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Bone("Knee_L"))))
                            .key(GLFW.GLFW_KEY_2, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("a body with one capsule, named as UE names it, selected", ctx -> {
                                PhysicsBody knee = asset(ctx).body("Knee_L");
                                return knee != null
                                        && knee.shapes.size() == 1
                                        && knee.shapes.getFirst().name.equals("Knee_L_capsule")
                                        && state(ctx)
                                                .selection()
                                                .equals(List.of(new PhysicsSelection.Shape("Knee_L", 0)));
                            })
                            .settleMs(300)
                            .screenshot("physics_07_added")
                            .key(GLFW.GLFW_KEY_DELETE, 0)
                            .waitUntil(
                                    "gone, and its body with it",
                                    ctx -> asset(ctx).body("Knee_L") == null)
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil("back", ctx -> asset(ctx).body("Knee_L") != null)
                            .step(
                                    "undo the adding too",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "no body on the knee again",
                                    ctx -> asset(ctx).body("Knee_L") == null);
                });

        s.group(
                "Add Shape on a bare bone gives it a tapered capsule, a rigid shape with mass and collision; its two"
                        + " radii typed, each end's handle on its own end; One Sided hidden while it has a width, and"
                        + " its faint half shown once on; undo takes each back; Ctrl+4 adds one too",
                g -> {
                    EsUiTest.rightClickPoint(
                            g,
                            "the Knee_L bone row",
                            ctx -> center(ctx.el("#es_physics_bone_Knee_L").element()));
                    EsUiTest.hoverMenuBranch(g, "open Add Shape", "Add Shape");
                    g.frames(2);
                    EsUiTest.clickMenuLeaf(g, "Tapered Capsule (Ctrl+4)", "Tapered Capsule");
                    g.waitUntil("a body with one tapered capsule, named as UE names it, selected", ctx -> {
                                PhysicsBody knee = asset(ctx).body("Knee_L");
                                return knee != null
                                        && knee.shapes.size() == 1
                                        && knee.shapes.getFirst().kind == PhysicsShape.Kind.TAPERED_CAPSULE
                                        && knee.shapes.getFirst().name.equals("Knee_L_tapered_capsule")
                                        && state(ctx)
                                                .selection()
                                                .equals(List.of(new PhysicsSelection.Shape("Knee_L", 0)));
                            })
                            .awaitElement("#es_physics_physicsshape_radius_top")
                            .awaitElement("#es_physics_physicsshape_bottomRadius")
                            .awaitElement("#es_physics_physicsshape_halfHeight")
                            .awaitElement("#es_physics_physicsshape_halfWidth")
                            .awaitElement("#es_physics_physicsshape_oneSided")
                            .awaitElement("#es_physics_physicsshape_contributeToMass")
                            .awaitElement("#es_physics_physicsshape_collisionEnabled")
                            .check(
                                    "a rigid body takes it as a straight capsule: it weighs something",
                                    ctx -> !ctx.exists("#es_physics_physicsshape_radius")
                                            && asset(ctx).body("Knee_L").massVolume() > 0)
                            .step("type 0.2 for the top radius", ctx -> {
                                NumberConfigurator row =
                                        (NumberConfigurator) ctx.el("#es_physics_physicsshape_radius_top")
                                                .element();
                                row.textField.setText("0.2", true);
                            })
                            .waitUntil("the top end's radius", ctx -> knee(ctx).radius == 0.2f)
                            .step("type 0.08 for the bottom radius", ctx -> {
                                NumberConfigurator row =
                                        (NumberConfigurator) ctx.el("#es_physics_physicsshape_bottomRadius")
                                                .element();
                                row.textField.setText("0.08", true);
                            })
                            .waitUntil(
                                    "the bottom end's, the top's as typed",
                                    ctx -> knee(ctx).bottomRadius == 0.08f && knee(ctx).radius == 0.2f)
                            .check("each radius's handle stands on its own end, at its own radius", ctx -> {
                                SizeHandles handles = view(ctx).preview().sizeHandles();
                                PhysicsShape shape = knee(ctx);
                                Matrix4f frame = world(ctx, "Knee_L")
                                        .translate(shape.center)
                                        .rotate(shape.rotation);
                                boolean top = false, bottom = false;
                                for (SizeHandles.Handle handle : handles.handles()) {
                                    Vector3f local =
                                            frame.invert(new Matrix4f()).transformPosition(handles.worldPoint(handle));
                                    if (handle.measure() == SizeHandles.Measure.TOP_RADIUS && handle.sign() > 0) {
                                        top = local.distance(0, shape.halfHeight, 0.2f) < 1e-4f;
                                    } else if (handle.measure() == SizeHandles.Measure.BOTTOM_RADIUS
                                            && handle.sign() > 0) {
                                        bottom = local.distance(0, -shape.halfHeight, 0.08f) < 1e-4f;
                                    }
                                }
                                ctx.log("top handle on its end: " + top + ", bottom: " + bottom);
                                return top && bottom;
                            })
                            .settleMs(300)
                            .screenshot("physics_07b_tapered")
                            .step("type 0.1 for the half width", ctx -> {
                                NumberConfigurator row =
                                        (NumberConfigurator) ctx.el("#es_physics_physicsshape_halfWidth")
                                                .element();
                                row.textField.setText("0.1", true);
                            })
                            .waitUntil(
                                    "widened: One Sided does nothing, so its row is gone",
                                    ctx -> knee(ctx).halfWidth == 0.1f
                                            && !ctx.exists("#es_physics_physicsshape_oneSided"))
                            .step(
                                    "undo the width",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "no width, the row back",
                                    ctx -> knee(ctx).halfWidth == 0 && ctx.exists("#es_physics_physicsshape_oneSided"))
                            .click("#es_physics_physicsshape_oneSided")
                            .waitUntil("one-sided", ctx -> knee(ctx).oneSided)
                            .check("its -X half's outline is the faint part", ctx -> {
                                ShapeTessellation mesh = ShapeTessellation.of(knee(ctx));
                                ctx.log(mesh.edges.length / 6 + " edges, faint from " + mesh.faintFrom / 6);
                                return mesh.faintFrom > 0 && mesh.faintFrom < mesh.edges.length;
                            })
                            .settleMs(300)
                            .screenshot("physics_07c_one_sided")
                            .step(
                                    "undo the one side",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil("both sides again", ctx -> !knee(ctx).oneSided)
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "the bottom radius back, the top's still typed",
                                    ctx -> knee(ctx).bottomRadius == PhysicsAssetEdits.NEW_SHAPE_SIZE
                                            && knee(ctx).radius == 0.2f)
                            .step("undo the top radius and the adding", ctx -> {
                                EsUiTest.editor(ctx).historyView.undo();
                                EsUiTest.editor(ctx).historyView.undo();
                            })
                            .waitUntil(
                                    "no body on the knee again",
                                    ctx -> asset(ctx).body("Knee_L") == null);
                    EsUiTest.clickPoint(g, "the Knee_L bone", EsUiTest.at("#es_physics_bone_Knee_L"));
                    g.waitUntil(
                                    "the bone is selected",
                                    ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Bone("Knee_L"))))
                            .key(GLFW.GLFW_KEY_4, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("Ctrl+4: a body with one tapered capsule", ctx -> {
                                PhysicsBody knee = asset(ctx).body("Knee_L");
                                return knee != null
                                        && knee.shapes.size() == 1
                                        && knee.shapes.getFirst().kind == PhysicsShape.Kind.TAPERED_CAPSULE;
                            })
                            .step(
                                    "undo it",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "no body on the knee again",
                                    ctx -> asset(ctx).body("Knee_L") == null);
                });

        // mc_man's Leg_L hangs from Thigh_L beside the bare Knee_L: the one body below the thigh's
        s.group(
                "a body's menu: Physics Type, All Below: Kinematic — the thigh and the leg under it, nothing else",
                g -> {
                    EsUiTest.rightClickPoint(
                            g,
                            "the Thigh_L body row",
                            ctx -> center(ctx.el("#es_physics_body_Thigh_L").element()));
                    EsUiTest.hoverMenuBranch(g, "open Physics Type", "Physics Type");
                    g.frames(2);
                    EsUiTest.clickMenuLeaf(g, "All Below: Kinematic", "All Below: Kinematic");
                    g.waitUntil(
                                    "the thigh and the leg kinematic",
                                    ctx -> type(ctx, "Thigh_L") == PhysicsType.KINEMATIC
                                            && type(ctx, "Leg_L") == PhysicsType.KINEMATIC)
                            .check("the rest as they were", ctx -> asset(ctx).bodies.stream()
                                    .filter(body -> !body.bone.equals("Thigh_L") && !body.bone.equals("Leg_L"))
                                    .allMatch(body -> body.physicsType == PhysicsType.DEFAULT))
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "default again, both",
                                    ctx -> type(ctx, "Thigh_L") == PhysicsType.DEFAULT
                                            && type(ctx, "Leg_L") == PhysicsType.DEFAULT);
                });

        s.group(
                "G shows only the selected body; Shift+G shows everything again; Ctrl+G hides everything, and again shows it",
                g -> {
                    // a click, as an author's would: after the menu closed nothing holds the keys
                    EsUiTest.clickPoint(
                            g,
                            "the head's body row",
                            ctx -> center(ctx.el("#es_physics_body_" + (String) ctx.get(HEAD))
                                    .element()));
                    g.waitUntil("the head's body is selected", ctx -> state(ctx)
                                    .selection()
                                    .equals(List.of(new PhysicsSelection.Body(ctx.get(HEAD)))))
                            .key(GLFW.GLFW_KEY_G, 0)
                            .waitUntil(
                                    "every other body hidden",
                                    ctx -> hidden(ctx).size()
                                                    == asset(ctx).bodies.size() - 1
                                            && !hidden(ctx).contains((String) ctx.get(HEAD)))
                            .settleMs(300)
                            .screenshot("physics_08_isolated")
                            .key(GLFW.GLFW_KEY_G, GLFW.GLFW_MOD_SHIFT)
                            .waitUntil("all shown", ctx -> hidden(ctx).isEmpty())
                            .key(GLFW.GLFW_KEY_G, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "all hidden",
                                    ctx -> hidden(ctx).size()
                                            == asset(ctx).bodies.size())
                            .key(GLFW.GLFW_KEY_G, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("all shown again, by the same key", ctx -> hidden(ctx)
                                    .isEmpty());
                    // with Alt, H and G are the viewport's views, not hiding or isolating; the camera is put back
                    // after,
                    // the drags further on aim from where it was
                    g.step("remember where the camera looks from", ctx -> {
                        var scene = view(ctx).preview().sceneEditor().scene;
                        ctx.put(VIEW_ANGLES, new float[] {scene.getRotationYaw(), scene.getRotationPitch()});
                    });
                    EsUiTest.pressBound(g, ESEditorActions.VIEW_FRONT);
                    g.timeoutMs(3_000).waitUntil("Alt+H turns the viewport to the front, and hides nothing", ctx -> {
                        var navigation =
                                ViewportNavigation.of(view(ctx).preview().sceneEditor());
                        var scene = view(ctx).preview().sceneEditor().scene;
                        return hidden(ctx).isEmpty()
                                && navigation != null
                                && !navigation.isTurning()
                                && Math.abs(scene.getRotationPitch()) < 0.01f
                                && Math.abs(Mth.wrapDegrees(scene.getRotationYaw() + 90f)) < 0.01f;
                    });
                    EsUiTest.pressBound(g, ESEditorActions.VIEW_PERSPECTIVE);
                    g.check(
                                    "Alt+G goes back to perspective, and isolates nothing",
                                    ctx -> hidden(ctx).isEmpty()
                                            && !view(ctx)
                                                    .preview()
                                                    .sceneEditor()
                                                    .scene
                                                    .isUseOrtho())
                            .step("put the camera back", ctx -> {
                                float[] was = ctx.get(VIEW_ANGLES);
                                view(ctx).preview().sceneEditor().scene.setCameraYawAndPitch(was[0], was[1]);
                            });
                });

        s.group(
                "with a body selected only its path is drawn and taken by a click — the bones above it and below; a click on "
                        + "nothing lets go and shows every body again",
                g -> {
                    g.step("Hand_L selected", ctx -> state(ctx).select(new PhysicsSelection.Body("Hand_L")))
                            .step(
                                    "over the arm it hangs from",
                                    ctx -> move(
                                            ctx,
                                            project(ctx, worldCenter(ctx, new PhysicsSelection.Shape("Arm_L", 0)))))
                            // what it hangs from is on its path, whichever of them is nearest the eye there
                            .waitUntil(
                                    "the arm, on its path, is under the cursor",
                                    ctx -> state(ctx).hovered() != null
                                            && List.of("Arm_L", "Chest", "Torso")
                                                    .contains(
                                                            state(ctx).hovered().bone()))
                            .settleMs(300)
                            .screenshot("physics_08b_selection_path")
                            .step(
                                    "over the right leg, off its path",
                                    ctx -> move(
                                            ctx,
                                            ctx.put(
                                                    DRAG_TO,
                                                    project(
                                                            ctx,
                                                            worldCenter(ctx, new PhysicsSelection.Shape("Leg_R", 0))))))
                            .frames(3)
                            .waitUntil(
                                    "nothing under the cursor: the leg is not drawn",
                                    ctx -> state(ctx).hovered() == null
                                            && state(ctx).hoveredConstraint() == null);
                    EsUiTest.clickPoint(g, "click there", ctx -> ctx.get(DRAG_TO));
                    g.waitUntil(
                                    "a click on nothing: nothing selected",
                                    ctx -> state(ctx).selection().isEmpty())
                            .frames(3)
                            .waitUntil(
                                    "every body drawn again: the leg under the cursor",
                                    ctx -> state(ctx).hovered() != null
                                            && state(ctx).hovered().bone().equals("Leg_R"));
                });

        s.group(
                "a body's properties copied onto another: its shapes and settings, on its own bone; one undo",
                g -> g.step("the head's body selected", ctx -> state(ctx)
                                .select(new PhysicsSelection.Body(ctx.get(HEAD))))
                        .key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                        .step("the second body selected", ctx -> {
                            ctx.put(
                                    BEFORE_BODY,
                                    asset(ctx).body(second(ctx).bone()).copy());
                            state(ctx)
                                    .select(new PhysicsSelection.Body(
                                            second(ctx).bone()));
                        })
                        .key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                        .waitUntil("the second body has the head's shapes, on its own bone", ctx -> {
                            PhysicsBody head = asset(ctx).body(ctx.get(HEAD)),
                                    other = asset(ctx).body(second(ctx).bone());
                            return other != null
                                    && other.shapes.equals(head.shapes)
                                    && other.bone.equals(second(ctx).bone());
                        })
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "its own again",
                                ctx -> asset(ctx).body(second(ctx).bone()).equals(ctx.get(BEFORE_BODY))));

        s.group(
                "the Tools button follows the selection: Add Bodies fits one on a bare bone, joined to the body above;"
                        + " with Shape Type set to Tapered Capsule, a tapered capsule",
                g -> {
                    GeneratorSettings.ShapeType[] was = {GeneratorSettings.ShapeType.CAPSULE};
                    // a bone that has a body is asked for by name too: its body fitted again, not the whole asset
                    // generated (UE)
                    EsUiTest.clickPoint(g, "the Thigh_L bone", EsUiTest.at("#es_physics_bone_Thigh_L"));
                    g.waitUntil(
                            "it says Add Bodies",
                            ctx -> state(ctx).selection().equals(List.of(new PhysicsSelection.Bone("Thigh_L")))
                                    && view(ctx).tools().mode() == PhysicsToolsPanel.Mode.ADD_BODIES);
                    EsUiTest.clickPoint(g, "the Knee_L bone", EsUiTest.at("#es_physics_bone_Knee_L"));
                    g.waitUntil(
                                    "it says Add Bodies",
                                    ctx -> view(ctx).tools().mode() == PhysicsToolsPanel.Mode.ADD_BODIES
                                            && EsUiTest.textOf(ctx.el("#es_physics_generate")
                                                            .element())
                                                    .contains("Add Bodies"))
                            .step("Shape Type: Tapered Capsule, scrolled into view", ctx -> {
                                was[0] = shapeType(ctx).getValue();
                                shapeType(ctx).selector.setSelected(GeneratorSettings.ShapeType.TAPERED_CAPSULE);
                                scrollTo(shapeType(ctx));
                            })
                            .settleMs(300)
                            .screenshot("physics_09a_tapered_option")
                            .step(
                                    "the Tools pane scrolled back",
                                    ctx -> scrollTo(ctx.el("#es_physics_simulationoptions_physicsBlend")
                                            .element()))
                            .click("#es_physics_generate")
                            .waitUntil("a fitted tapered capsule on the knee, joined to the thigh, selected", ctx -> {
                                PhysicsBody knee = asset(ctx).body("Knee_L");
                                return knee != null
                                        && knee.shapes.size() == 1
                                        && knee.shapes.getFirst().kind == PhysicsShape.Kind.TAPERED_CAPSULE
                                        && asset(ctx).constraintBetween("Knee_L", "Thigh_L") != null
                                        && state(ctx).selection().equals(List.of(new PhysicsSelection.Body("Knee_L")));
                            })
                            .step(
                                    "Shape Type back to what it was, for the rest of the run",
                                    ctx -> shapeType(ctx).selector.setSelected(was[0]))
                            .settleMs(300)
                            .screenshot("physics_09_added_body")
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "no body on the knee again",
                                    ctx -> asset(ctx).body("Knee_L") == null);
                });

        s.group("Re-generate Bodies fits a selected body again, over what was edited by hand", g -> {
            EsUiTest.clickPoint(
                    g,
                    "the head's body row",
                    ctx -> center(
                            ctx.el("#es_physics_body_" + (String) ctx.get(HEAD)).element()));
            g.waitUntil(
                            "it says Re-generate Bodies",
                            ctx -> view(ctx).tools().mode() == PhysicsToolsPanel.Mode.REGENERATE_BODIES)
                    .step("remember its fitted shapes; make it twice as wide by hand", ctx -> {
                        ctx.put(BEFORE_BODY, asset(ctx).body(ctx.get(HEAD)).copy());
                        view(ctx).edit(Component.literal("widen"), null, () -> {
                            PhysicsBody head = asset(ctx).body(ctx.get(HEAD));
                            head.shapes.getFirst().radius *= 2;
                            PhysicsAssetEdits.shapesEdited(head);
                        });
                    })
                    .click("#es_physics_generate")
                    .waitUntil("fitted as before", ctx -> asset(ctx)
                            .body(ctx.get(HEAD))
                            .shapes
                            .equals(ctx.<PhysicsBody>get(BEFORE_BODY).shapes));
        });

        s.group(
                "a joint's marker under the cursor is what the viewport says it is on, and a click selects that joint",
                g -> g.step("nothing selected; the cursor on the head's joint", ctx -> {
                            PhysicsConstraint neck = asset(ctx).constraint(ctx.get(HEAD));
                            ctx.require("the head hangs by a joint named after it", neck != null);
                            state(ctx).clearSelection();
                            ctx.put(JOINT_AT, project(ctx, jointAt(ctx, neck.name)));
                            move(ctx, ctx.get(JOINT_AT));
                        })
                        .waitUntil("the viewport says the cursor is on a joint", ctx -> {
                            ctx.log("hovered joint " + state(ctx).hoveredConstraint() + ", shape "
                                    + state(ctx).hovered());
                            return state(ctx).hoveredConstraint() != null
                                    && state(ctx).hovered() == null;
                        })
                        .step("remember which", ctx -> ctx.put(JOINT, state(ctx).hoveredConstraint())));
        s.group("…the click", g -> {
            EsUiTest.clickPoint(g, "click it", ctx -> ctx.get(JOINT_AT));
            g.waitUntil("that joint alone is selected", ctx -> state(ctx)
                            .selection()
                            .equals(List.of(new PhysicsSelection.Constraint(ctx.get(JOINT)))))
                    .waitUntil(
                            "its row shows in the tree",
                            ctx -> ctx.exists("#es_physics_constraint_" + (String) ctx.get(JOINT)))
                    .awaitElement("#es_physics_constraintprofile_swing1Limit")
                    .step(
                            "remember the camera",
                            ctx -> ctx.put(
                                    CAMERA,
                                    new Vector3f(view(ctx)
                                            .preview()
                                            .sceneEditor()
                                            .scene
                                            .getRenderer()
                                            .getEyePos())))
                    .key(GLFW.GLFW_KEY_F, 0)
                    .waitUntil("F frames the joint: the camera came close to it", ctx -> {
                        Vector3f eye = view(ctx)
                                .preview()
                                .sceneEditor()
                                .scene
                                .getRenderer()
                                .getEyePos();
                        Vector3f joint = jointAt(ctx, ctx.get(JOINT));
                        return eye.distance(joint) < ctx.<Vector3f>get(CAMERA).distance(joint) * 0.8f;
                    })
                    .settleMs(400)
                    .screenshot("physics_12_constraint");
        });

        s.group("a joint's swing limit typed in Details is the joint's; one undo puts it back", g -> g.step(
                        "remember it, type 30", ctx -> {
                            ctx.put(
                                    BEFORE_JOINT,
                                    asset(ctx)
                                            .constraint(ctx.get(JOINT))
                                            .profile
                                            .copy());
                            NumberConfigurator row =
                                    (NumberConfigurator) ctx.el("#es_physics_constraintprofile_swing1Limit")
                                            .element();
                            row.textField.setText("30", true);
                        })
                .waitUntil("30", ctx -> asset(ctx).constraint(ctx.get(JOINT)).profile.swing1Limit == 30)
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("as it was", ctx -> asset(ctx)
                        .constraint(ctx.get(JOINT))
                        .profile
                        .equals(ctx.<ConstraintProfile>get(BEFORE_JOINT))));

        s.group("Ctrl+T: the joint becomes its child body and back; Ctrl+Shift+A selects every joint", g -> g.key(
                        GLFW.GLFW_KEY_T, GLFW.GLFW_MOD_CONTROL)
                .waitUntil("its child body", ctx -> state(ctx)
                        .selection()
                        .equals(List.of(new PhysicsSelection.Body(asset(ctx).constraint(ctx.get(JOINT)).childBone))))
                .key(GLFW.GLFW_KEY_T, GLFW.GLFW_MOD_CONTROL)
                .waitUntil(
                        "the joint again",
                        ctx -> state(ctx).selection().contains(new PhysicsSelection.Constraint(ctx.get(JOINT))))
                .key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT)
                .waitUntil(
                        "every joint",
                        ctx -> state(ctx).selectedConstraints().size()
                                        == asset(ctx).constraints.size()
                                && state(ctx).selection().size()
                                        == asset(ctx).constraints.size())
                .settleMs(300)
                .screenshot("physics_13_all_constraints")
                .step("let go", ctx -> state(ctx).clearSelection())
                // F with nothing selected: the whole model again, as the steps after this one expect
                .key(GLFW.GLFW_KEY_F, 0)
                .settleMs(300));

        s.group(
                "Ctrl+Y hangs the selected body from the one picked last: a new joint, selected, the pair kept apart; undo takes it",
                g -> g
                        // two branches: the joint, selected, brings the thigh's line into view with the hand's
                        .step("Hand_L, then Thigh_R", ctx -> {
                            ctx.put(JOINTS_BEFORE, asset(ctx).constraints.size());
                            state(ctx)
                                    .select(List.of(
                                            new PhysicsSelection.Body("Hand_L"), new PhysicsSelection.Body("Thigh_R")));
                        })
                        // generated bodies start apart: made to collide first, so it is the joint that parts them
                        .key(GLFW.GLFW_KEY_LEFT_BRACKET, 0)
                        .waitUntil("the two collide", ctx -> asset(ctx).collides("Hand_L", "Thigh_R", null))
                        .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                        .waitUntil("UserConstraint: Hand_L from Thigh_R, selected", ctx -> {
                            PhysicsConstraint made = asset(ctx).constraint("UserConstraint");
                            return made != null
                                    && made.childBone.equals("Hand_L")
                                    && made.parentBone.equals("Thigh_R")
                                    && state(ctx)
                                            .selection()
                                            .equals(List.of(new PhysicsSelection.Constraint("UserConstraint")));
                        })
                        .check("the joint keeps the two apart", ctx -> !asset(ctx)
                                .collides("Hand_L", "Thigh_R", null))
                        .step(
                                "over the thigh it hangs from",
                                ctx -> move(
                                        ctx, project(ctx, worldCenter(ctx, new PhysicsSelection.Shape("Thigh_R", 0)))))
                        .waitUntil(
                                "the thigh drawn, under the cursor",
                                ctx -> state(ctx).hovered() != null
                                        && state(ctx).hovered().bone().equals("Thigh_R"))
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "gone",
                                ctx -> asset(ctx).constraint("UserConstraint") == null
                                        && asset(ctx).constraints.size() == ctx.<Integer>get(JOINTS_BEFORE))
                        .step(
                                "undo the [ too",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "apart again, as generated", ctx -> !asset(ctx).collides("Hand_L", "Thigh_R", null))
                        .step("one body selected", ctx -> state(ctx).select(new PhysicsSelection.Body("Hand_L")))
                        .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                        .waitUntil(
                                "with no two bodies to join, Ctrl+Y is Redo (UE): the [ back",
                                ctx -> asset(ctx).collides("Hand_L", "Thigh_R", null)
                                        && asset(ctx).constraint("UserConstraint") == null)
                        .step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("apart", ctx -> !asset(ctx).collides("Hand_L", "Thigh_R", null)));

        s.group(
                "on a joint: Q turns its axes round, 1 locks or limits swing 1, Delete takes it, each one undo",
                g -> g.step("the head's joint", ctx -> {
                            PhysicsConstraint joint = asset(ctx).constraint(ctx.get(JOINT));
                            ctx.put(BEFORE_FRAME, new Quaternionf(joint.parentRotation));
                            ctx.put(BEFORE_JOINT, joint.profile.copy());
                            state(ctx).select(new PhysicsSelection.Constraint(ctx.get(JOINT)));
                        })
                        .key(GLFW.GLFW_KEY_Q, 0)
                        .waitUntil("its x where its y was", ctx -> {
                            Quaternionf was = ctx.get(BEFORE_FRAME);
                            Vector3f x = asset(ctx)
                                    .constraint(ctx.get(JOINT))
                                    .parentRotation
                                    .transform(new Vector3f(1, 0, 0));
                            return x.distance(was.transform(new Vector3f(0, 1, 0))) < 1e-4f;
                        })
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "its axes as they were",
                                ctx -> Math.abs(asset(ctx)
                                                .constraint(ctx.get(JOINT))
                                                .parentRotation
                                                .dot(ctx.<Quaternionf>get(BEFORE_FRAME)))
                                        > 1 - 1e-5f)
                        .key(GLFW.GLFW_KEY_1, 0)
                        .waitUntil(
                                "swing 1 the other way: limited ↔ locked",
                                ctx -> asset(ctx).constraint(ctx.get(JOINT)).profile.swing1Motion
                                        != ctx.<ConstraintProfile>get(BEFORE_JOINT).swing1Motion)
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("as it was", ctx -> asset(ctx)
                                .constraint(ctx.get(JOINT))
                                .profile
                                .equals(ctx.<ConstraintProfile>get(BEFORE_JOINT)))
                        .key(GLFW.GLFW_KEY_DELETE, 0)
                        .waitUntil(
                                "the joint gone, its bodies not",
                                ctx -> asset(ctx).constraint(ctx.get(JOINT)) == null
                                        && asset(ctx).body(ctx.get(HEAD)) != null)
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("back", ctx -> asset(ctx).constraint(ctx.get(JOINT)) != null));

        s.group(
                "the gizmo on a joint moves the whole joint; with Alt only its parent frame; each drag one undo",
                g -> g.step("the head's joint alone selected, the gizmo moving in world axes", ctx -> {
                            state(ctx).select(new PhysicsSelection.Constraint(ctx.get(JOINT)));
                            gizmo(ctx).setSpace(TransformGizmo.Space.GLOBAL);
                        })
                        .key(GLFW.GLFW_KEY_W, 0)
                        .waitUntil(
                                "the gizmo is on the joint",
                                ctx -> gizmo(ctx).getTargetTransform() != null
                                        && gizmo(ctx).getMode() == TransformGizmo.Mode.TRANSLATE
                                        && gizmo(ctx)
                                                        .getTargetTransform()
                                                        .position()
                                                        .distance(jointAt(ctx, ctx.get(JOINT)))
                                                < 1e-4f)
                        .step("remember both frames; hover the X arrow", ctx -> {
                            ctx.put(BEFORE_ENDS, ends(ctx, ctx.get(JOINT)));
                            ctx.put(WORLD, jointAt(ctx, ctx.get(JOINT)));
                            ctx.put(SCALE, gizmo(ctx).getGizmoScale());
                            move(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH));
                        })
                        .frames(3)
                        .waitUntil(
                                "the X arrow is hovered",
                                ctx -> gizmo(ctx).getHoverHandle() == TransformGizmo.Handle.AXIS_X)
                        .step("press on it", ctx -> press(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH)))
                        .frames(2)
                        .step("drag it out along X", ctx -> dragTo(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f)))
                        .frames(2)
                        .step("let go", ctx -> release(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f)))
                        .check("both frames moved along X by the same", ctx -> {
                            Vector3f[] was = ctx.get(BEFORE_ENDS), now = ends(ctx, ctx.get(JOINT));
                            Vector3f parentMoved = new Vector3f(now[0]).sub(was[0]),
                                    childMoved = new Vector3f(now[1]).sub(was[1]);
                            ctx.log("parent moved " + parentMoved + ", child " + childMoved);
                            return parentMoved.x > 0.25f * ctx.<Float>get(SCALE)
                                    && parentMoved.distance(childMoved) < 1e-4f;
                        })
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("both back", ctx -> sameEnds(ends(ctx, ctx.get(JOINT)), ctx.get(BEFORE_ENDS)))
                        .step("hold Alt; hover the X arrow", ctx -> {
                            ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_MOD_ALT);
                            move(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH));
                        })
                        .frames(3)
                        .step("press on it", ctx -> press(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH)))
                        .frames(2)
                        .step("drag it out along X", ctx -> dragTo(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f)))
                        .frames(2)
                        .step("let go, and of Alt", ctx -> {
                            release(ctx, xArrow(ctx, TransformGizmo.AXIS_LENGTH + 0.5f));
                            ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                        })
                        .check("only the parent frame moved", ctx -> {
                            Vector3f[] was = ctx.get(BEFORE_ENDS), now = ends(ctx, ctx.get(JOINT));
                            ctx.log("parent moved " + new Vector3f(now[0]).sub(was[0]) + ", child "
                                    + new Vector3f(now[1]).sub(was[1]));
                            return now[0].x - was[0].x > 0.25f * ctx.<Float>get(SCALE)
                                    && now[1].distance(was[1]) < 1e-5f;
                        })
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("as it was", ctx -> sameEnds(ends(ctx, ctx.get(JOINT)), ctx.get(BEFORE_ENDS)))
                        // left on as the rotate ring, whose circle runs by the joint's limit dots: a press on a dot is
                        // still the dot's
                        .step(
                                "E: the gizmo turns",
                                ctx -> view(ctx).preview().setGizmoMode(TransformGizmo.Mode.ROTATE)));

        s.group(
                "a twist dot dragged round the fan widens the range about its middle — the gizmo on the joint does not take "
                        + "the press; one undo",
                g -> g.step("aim at the twist's upper dot", ctx -> {
                            LimitHandles.Handle upper =
                                    new LimitHandles.Handle(ctx.get(JOINT), LimitHandles.Kind.TWIST_UPPER, 1);
                            ctx.require(
                                    "the head's twist is limited, so it has dots",
                                    view(ctx).preview().limitHandles().handles().contains(upper));
                            ctx.put(LIMIT, upper);
                            ctx.put(
                                    BEFORE_JOINT,
                                    asset(ctx)
                                            .constraint(ctx.get(JOINT))
                                            .profile
                                            .copy());
                            move(
                                    ctx,
                                    project(
                                            ctx,
                                            view(ctx).preview().limitHandles().worldPoint(upper)));
                        })
                        .frames(4)
                        .waitUntil(
                                "the viewport says the cursor is on it — and so does the gizmo, which would have taken the press",
                                ctx -> {
                                    ctx.log("the gizmo, on the joint, hovers "
                                            + gizmo(ctx).getHoverHandle());
                                    return ctx.get(LIMIT)
                                                    .equals(view(ctx).preview().hoveredLimit())
                                            && gizmo(ctx).getHoverHandle() != null;
                                })
                        .step(
                                "press on it",
                                ctx -> press(
                                        ctx,
                                        project(
                                                ctx,
                                                view(ctx)
                                                        .preview()
                                                        .limitHandles()
                                                        .worldPoint(ctx.get(LIMIT)))))
                        .frames(2)
                        .step(
                                "drag it 20° on round the fan",
                                ctx -> dragTo(ctx, ctx.put(DRAG_TO, project(ctx, roundTheFan(ctx, 20)))))
                        .frames(3)
                        .screenshot("physics_14_twist_dot")
                        .step("let go", ctx -> release(ctx, ctx.get(DRAG_TO)))
                        .check("the upper limit about 20° further, the lower back by just as much", ctx -> {
                            var was = ctx.<ConstraintProfile>get(BEFORE_JOINT);
                            var now = asset(ctx).constraint(ctx.get(JOINT)).profile;
                            ctx.log("twist " + was.lowerTwistLimit + ".." + was.upperTwistLimit + " -> "
                                    + now.lowerTwistLimit + ".." + now.upperTwistLimit);
                            float up = now.upperTwistLimit - was.upperTwistLimit,
                                    down = was.lowerTwistLimit - now.lowerTwistLimit;
                            // the fan is small and seen nearly edge on from here: a pixel of the cursor is a few
                            // degrees round it
                            return Math.abs(up - 20) < 5 && Math.abs(up - down) < 0.01f;
                        })
                        .check(
                                "the joint's frames not turned: the press was the dot's",
                                ctx -> sameEnds(ends(ctx, ctx.get(JOINT)), ctx.get(BEFORE_ENDS)))
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("as it was", ctx -> asset(ctx)
                                .constraint(ctx.get(JOINT))
                                .profile
                                .equals(ctx.<ConstraintProfile>get(BEFORE_JOINT)))
                        .step("park the gizmo", ctx -> view(ctx).preview().setGizmoMode(TransformGizmo.Mode.NONE)));

        s.group("a joint's settings copied onto another: what it does, not where it is; one undo", g -> g.step(
                        "the head's joint", ctx -> state(ctx).select(new PhysicsSelection.Constraint(ctx.get(JOINT))))
                .key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                .step("Arm_L's joint", ctx -> {
                    ctx.put(OTHER_JOINT, asset(ctx).constraint("Arm_L").copy());
                    state(ctx).select(new PhysicsSelection.Constraint("Arm_L"));
                })
                .key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                .waitUntil("the head's settings, its own frames", ctx -> {
                    PhysicsConstraint arm = asset(ctx).constraint("Arm_L"),
                            head = asset(ctx).constraint(ctx.get(JOINT));
                    PhysicsConstraint was = ctx.get(OTHER_JOINT);
                    return arm.profile.equals(head.profile)
                            && arm.parentPosition.equals(was.parentPosition)
                            && arm.childRotation.equals(was.childRotation)
                            && arm.parentBone.equals(was.parentBone);
                })
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil(
                        "its own again", ctx -> asset(ctx).constraint("Arm_L").equals(ctx.get(OTHER_JOINT))));

        s.group(
                "the joint menu's Convert To Skeletal: UE's 45° cone and ±15° twist, which Details then writes as a cone",
                g -> {
                    g.step("the head's joint", ctx -> state(ctx)
                            .select(new PhysicsSelection.Constraint(ctx.get(JOINT))));
                    EsUiTest.rightClickPoint(
                            g,
                            "its row in the tree",
                            ctx -> center(ctx.el("#es_physics_constraint_" + (String) ctx.get(JOINT))
                                    .element()));
                    EsUiTest.hoverMenuBranch(g, "open Convert To", "Convert To");
                    g.frames(2);
                    EsUiTest.clickMenuLeaf(g, "Skeletal", "Skeletal");
                    g.waitUntil("45°, 45°, ±15°", ctx -> {
                                var p = asset(ctx).constraint(ctx.get(JOINT)).profile;
                                return p.swing1Limit == 45
                                        && p.swing2Limit == 45
                                        && p.upperTwistLimit == 15
                                        && p.lowerTwistLimit == -15;
                            })
                            .awaitElement("#es_physics_constraint_cone")
                            .settleMs(300)
                            .screenshot("physics_15_skeletal_cone")
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "as it was",
                                    ctx -> asset(ctx).constraint(ctx.get(JOINT)).profile.swing2Limit
                                            == ctx.<ConstraintProfile>get(BEFORE_JOINT).swing2Limit)
                            .step("let go", ctx -> state(ctx).clearSelection());
                });

        s.group(
                "Profiles: New makes a constraint profile and edits it; the head's joint, not in it, shows greyed and takes nothing",
                g -> g.step("the Profiles tab in front; the head's joint", ctx -> {
                            EsUiTest.bringToFront((View) view(ctx).profiles().getParent());
                            state(ctx).select(new PhysicsSelection.Constraint(ctx.get(JOINT)));
                            ctx.put(
                                    BEFORE_JOINT,
                                    asset(ctx).constraint(ctx.get(JOINT)).copy());
                        })
                        .awaitElement("#es_physics_profile_constraint_new")
                        .click("#es_physics_profile_constraint_new")
                        .waitUntil(
                                "New, being edited",
                                ctx -> asset(ctx).constraintProfiles.equals(List.of("New"))
                                        && "New".equals(state(ctx).constraintProfile()))
                        .awaitElement("#es_physics_profile_constraint_name")
                        .waitUntil("the joint's settings shown greyed", ctx -> !swingRow(ctx)
                                .isActiveInHierarchy())
                        .step(
                                "the cursor off the buttons",
                                ctx -> move(
                                        ctx, EsUiTest.at("#es_physics_status").apply(ctx)))
                        .settleMs(300)
                        .screenshot("physics_19_not_in_profile")
                        .step(
                                "type 12 into its swing 1 limit anyway",
                                ctx -> swingRow(ctx).textField.setText("12", true))
                        .frames(3)
                        .check(
                                "nothing taken: the joint as it was, in no profile",
                                ctx -> asset(ctx).constraint(ctx.get(JOINT)).equals(ctx.get(BEFORE_JOINT))));

        s.group(
                "Profiles: Assign puts the joint in with its settings; typed there, they are the profile's, its default as it was",
                g -> g.click("#es_physics_profile_constraint_assign")
                        .waitUntil("in New with what it had", ctx -> {
                            PhysicsConstraint joint = asset(ctx).constraint(ctx.get(JOINT));
                            return joint.profiles.containsKey("New")
                                    && joint.profiles.get("New").equals(joint.profile);
                        })
                        .waitUntil("its rows take typing again", ctx -> swingRow(ctx)
                                .isActiveInHierarchy())
                        .step("type 12", ctx -> swingRow(ctx).textField.setText("12", true))
                        .waitUntil("New's 12, the default's own", ctx -> {
                            PhysicsConstraint joint = asset(ctx).constraint(ctx.get(JOINT));
                            return joint.profiles.get("New").swing1Limit == 12
                                    && joint.profile.equals(ctx.<PhysicsConstraint>get(BEFORE_JOINT).profile);
                        })
                        .waitUntil("its tree row reads New's", ctx -> {
                            String row = EsUiTest.textOf(ctx.el("#es_physics_constraint_" + (String) ctx.get(JOINT))
                                    .element());
                            ctx.log("row: " + row);
                            // a swing that is free or locked reads so, not as a number
                            return asset(ctx)
                                                    .constraint(ctx.get(JOINT))
                                                    .profiles
                                                    .get("New")
                                                    .swing1Motion
                                            != JointMotion.LIMITED
                                    || row.contains("12°");
                        })
                        .settleMs(300)
                        .screenshot("physics_16_profiles")
                        .step(
                                "pick None for the current profile",
                                ctx -> profileSelector(ctx).selector.setSelected("", true))
                        .waitUntil(
                                "none edited; the row reads the default again",
                                ctx -> state(ctx).constraintProfile() == null
                                        && swingRow(ctx).getValue().floatValue()
                                                == ctx.<PhysicsConstraint>get(BEFORE_JOINT).profile.swing1Limit)
                        .step("undo twice: the 12, then the assign", ctx -> {
                            EsUiTest.editor(ctx).historyView.undo();
                            EsUiTest.editor(ctx).historyView.undo();
                        })
                        .waitUntil(
                                "the joint in no profile",
                                ctx -> asset(ctx).constraint(ctx.get(JOINT)).equals(ctx.get(BEFORE_JOINT)))
                        .step(
                                "undo the New",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "no profile on the asset",
                                ctx -> asset(ctx).constraintProfiles.isEmpty()
                                        && state(ctx).constraintProfile() == null));

        s.group(
                "Profiles: a name typed is one rename when Enter is pressed, not one a letter; one undo puts it back",
                g -> g.click("#es_physics_profile_constraint_new")
                        .waitUntil(
                                "New, being edited",
                                ctx -> asset(ctx).constraintProfiles.equals(List.of("New"))
                                        && "New".equals(state(ctx).constraintProfile()))
                        .awaitElement("#es_physics_profile_constraint_name_field")
                        .typeInto("#es_physics_profile_constraint_name_field", "Ragdoll\n")
                        .waitUntil(
                                "Ragdoll, still the one being edited",
                                ctx -> asset(ctx).constraintProfiles.equals(List.of("Ragdoll"))
                                        && "Ragdoll".equals(state(ctx).constraintProfile()))
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "New again: the whole name was one step",
                                ctx -> asset(ctx).constraintProfiles.equals(List.of("New")))
                        .step(
                                "undo the New",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "no profile",
                                ctx -> asset(ctx).constraintProfiles.isEmpty()));

        s.group(
                "Profiles: a body's pull toward the animation is edited in the physical animation profile it is assigned to",
                g -> g.step("Hand_L", ctx -> {
                            ctx.put(BEFORE, asset(ctx).copy());
                            state(ctx).select(new PhysicsSelection.Body("Hand_L"));
                        })
                        .click("#es_physics_profile_animation_new")
                        .waitUntil(
                                "New, being edited",
                                ctx -> asset(ctx).physicalAnimationProfiles.equals(List.of("New"))
                                        && "New".equals(state(ctx).animationProfile()))
                        .waitUntil(
                                "Select is there to press, Unassign not: Hand_L is in no profile yet",
                                ctx -> ctx.el("#es_physics_profile_animation_select")
                                                .element()
                                                .isActive()
                                        && !ctx.el("#es_physics_profile_animation_unassign")
                                                .element()
                                                .isActive())
                        .click("#es_physics_profile_animation_assign")
                        .waitUntil("Hand_L in it, pulling nothing", ctx -> new PhysicalAnimationSettings()
                                .equals(asset(ctx)
                                        .body("Hand_L")
                                        .physicalAnimation
                                        .get("New")))
                        .awaitElement("#es_physics_springsetting_frequency_animation_orientation")
                        .step("type 6 Hz for its orientation", ctx -> ((NumberConfigurator)
                                        ctx.el("#es_physics_springsetting_frequency_animation_orientation")
                                                .element())
                                .textField.setText("6", true))
                        .waitUntil(
                                "its pull in New",
                                ctx -> asset(ctx)
                                                .body("Hand_L")
                                                .physicalAnimation
                                                .get("New")
                                                .orientation
                                                .frequency
                                        == 6)
                        .step("undo three times: the 6, the assign, the New", ctx -> {
                            for (int i = 0; i < 3; i++) {
                                EsUiTest.editor(ctx).historyView.undo();
                            }
                        })
                        .waitUntil(
                                "as before, none edited",
                                ctx -> asset(ctx).equals(ctx.get(BEFORE))
                                        && state(ctx).animationProfile() == null));

        s.group(
                "[ and ] turn collision on and off between the selected bodies, Ctrl+[ between one and every body; each one undo",
                g -> g.step("Hand_L and Hand_R, apart as generated", ctx -> {
                            ctx.put(BEFORE, asset(ctx).copy());
                            ctx.require(
                                    "generated bodies start apart", !asset(ctx).collides("Hand_L", "Hand_R", null));
                            state(ctx)
                                    .select(List.of(
                                            new PhysicsSelection.Body("Hand_L"), new PhysicsSelection.Body("Hand_R")));
                        })
                        .key(GLFW.GLFW_KEY_LEFT_BRACKET, 0)
                        .waitUntil("they collide", ctx -> asset(ctx).collides("Hand_L", "Hand_R", null))
                        .key(GLFW.GLFW_KEY_RIGHT_BRACKET, 0)
                        .waitUntil("apart again", ctx -> !asset(ctx).collides("Hand_L", "Hand_R", null))
                        .step("undo twice", ctx -> {
                            EsUiTest.editor(ctx).historyView.undo();
                            EsUiTest.editor(ctx).historyView.undo();
                        })
                        .waitUntil("as generated", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                        .step("Torso alone", ctx -> state(ctx).select(new PhysicsSelection.Body("Torso")))
                        .key(GLFW.GLFW_KEY_LEFT_BRACKET, GLFW.GLFW_MOD_CONTROL)
                        .waitUntil(
                                "Torso collides with every body it is not joined to", ctx -> asset(ctx).bodies.stream()
                                        .filter(body -> !body.bone.equals("Torso")
                                                && asset(ctx).constraintBetween("Torso", body.bone) == null)
                                        .allMatch(body -> asset(ctx).collides("Torso", body.bone, null)))
                        .settleMs(300)
                        .screenshot("physics_17_collides_with_torso"));

        s.group("…the body menu's Disable Collision With All takes that back", g -> {
            EsUiTest.rightClickPoint(
                    g,
                    "Torso's row in the tree",
                    ctx -> center(ctx.el("#es_physics_body_Torso").element()));
            EsUiTest.hoverMenuBranch(g, "open Collision", "Collision");
            g.frames(2);
            EsUiTest.clickMenuLeaf(g, "Disable Collision With All", "Disable Collision With All");
            g.waitUntil("Torso collides with nothing", ctx -> asset(ctx).bodies.stream()
                            .noneMatch(body -> asset(ctx).collides("Torso", body.bone, null)))
                    .step("undo twice", ctx -> {
                        EsUiTest.editor(ctx).historyView.undo();
                        EsUiTest.editor(ctx).historyView.undo();
                    })
                    .waitUntil("as generated", ctx -> asset(ctx).equals(ctx.get(BEFORE)));
        });

        s.group(
                "a collision group made of the selected bodies: listed on the asset with its members; one undo",
                g -> g.step("Hand_L and Hand_R", ctx -> state(ctx)
                                .select(List.of(
                                        new PhysicsSelection.Body("Hand_L"), new PhysicsSelection.Body("Hand_R"))))
                        .awaitElement("#es_physics_collision_group_new")
                        // the button sits low in the body's Details: wheel down to it, as the author would
                        .waitUntil("Details scrolled down to New Group From Selected", ctx -> {
                            UIElement pane = ctx.el(".es-physics-details").element();
                            UIElement button =
                                    ctx.el("#es_physics_collision_group_new").element();
                            if (button.getPositionY() + button.getSizeHeight()
                                    < pane.getPositionY() + pane.getSizeHeight() - 4) {
                                return true;
                            }
                            ctx.input()
                                    .scroll(
                                            pane.getPositionX() + pane.getSizeWidth() / 2,
                                            pane.getPositionY() + pane.getSizeHeight() / 2,
                                            -1);
                            return false;
                        })
                        .frames(2)
                        .click("#es_physics_collision_group_new")
                        .waitUntil("a group of the two, out of the generator's", ctx -> {
                            CollisionGroup made = asset(ctx).groupOf("Hand_L");
                            return made != null
                                    && made.name.equals("Group")
                                    && made.bones.equals(List.of("Hand_L", "Hand_R"));
                        })
                        .waitUntil("the bodies' group row reads it", ctx -> "Group"
                                .equals(groupRow(ctx).getValue()))
                        .step("nothing selected: the asset's own Details", ctx -> state(ctx)
                                .clearSelection())
                        .awaitElement("#es_physics_collision_group_name_1")
                        .settleMs(300)
                        .screenshot("physics_18_collision_groups")
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("as generated", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                        .step(
                                "Tools in front again",
                                ctx -> EsUiTest.bringToFront(
                                        (View) view(ctx).tools().getParent())));

        s.group(
                "the Physics Asset tab: the asset's own settings with a body selected; New Group there adds an empty one; one undo",
                g -> g.step("Hand_L selected; the Physics Asset tab in front", ctx -> {
                            ctx.put(BEFORE, asset(ctx).copy());
                            state(ctx).select(new PhysicsSelection.Body("Hand_L"));
                            EsUiTest.bringToFront((View)
                                    ctx.el(".es-physics-asset-page").element().getParent());
                        })
                        .awaitElement("#es_physics_physicsasset_solverType_page")
                        .waitUntil(
                                "the Details still the body's", ctx -> ctx.exists("#es_physics_body_collision_group"))
                        .awaitElement("#es_physics_collision_group_add_page")
                        .waitUntil("the page scrolled down to New Group", ctx -> {
                            UIElement pane = ctx.el(".es-physics-asset-page").element();
                            UIElement button = ctx.el("#es_physics_collision_group_add_page")
                                    .element();
                            if (button.getPositionY() + button.getSizeHeight()
                                    < pane.getPositionY() + pane.getSizeHeight() - 4) {
                                return true;
                            }
                            ctx.input()
                                    .scroll(
                                            pane.getPositionX() + pane.getSizeWidth() / 2,
                                            pane.getPositionY() + pane.getSizeHeight() / 2,
                                            -1);
                            return false;
                        })
                        .frames(2)
                        .click("#es_physics_collision_group_add_page")
                        .waitUntil(
                                "an empty group added",
                                ctx -> asset(ctx).collisionGroups.size()
                                                == ctx.<PhysicsAsset>get(BEFORE)
                                                                .collisionGroups
                                                                .size()
                                                        + 1
                                        && asset(ctx)
                                                .collisionGroups
                                                .getLast()
                                                .bones
                                                .isEmpty())
                        .waitUntil(
                                "the page lists it",
                                ctx -> ctx.exists("#es_physics_collision_group_name_"
                                        + ctx.<PhysicsAsset>get(BEFORE)
                                                .collisionGroups
                                                .size() + "_page"))
                        .waitUntil(
                                "New Group still under the cursor",
                                ctx -> ctx.exists("#es_physics_collision_group_add_page")
                                        && ctx.el("#es_physics_collision_group_add_page")
                                                .element()
                                                .isMouseOverElement(
                                                        ctx.input().cursorX(),
                                                        ctx.input().cursorY()))
                        .step("wheel down to the new group", ctx -> {
                            UIElement pane = ctx.el(".es-physics-asset-page").element();
                            for (int i = 0; i < 6; i++) {
                                ctx.input()
                                        .scroll(
                                                pane.getPositionX() + pane.getSizeWidth() / 2,
                                                pane.getPositionY() + pane.getSizeHeight() / 2,
                                                -1);
                            }
                        })
                        .settleMs(300)
                        .screenshot("physics_18b_asset_tab")
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("as before", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                        .step(
                                "Tools in front again",
                                ctx -> EsUiTest.bringToFront(
                                        (View) view(ctx).tools().getParent())));

        s.group(
                "a chain made from the selected bone: a body on every bone below it, each joined to the one above; a setting "
                        + "changed is made into them at once, but for what was edited by hand, which goes back to it when given back; "
                        + "deleted with what it made",
                g -> {
                    g.step("Arm_L's body selected; the Chains page in front", ctx -> {
                                ctx.put(BEFORE, asset(ctx).copy());
                                state(ctx).select(new PhysicsSelection.Body("Arm_L"));
                                EsUiTest.bringToFront((View)
                                        ctx.el(".es-physics-chains").element().getParent());
                            })
                            .awaitElement("#es_physics_chain_new")
                            .waitUntil("a chain can be made from it", ctx -> ctx.el("#es_physics_chain_new")
                                    .element()
                                    .isActive());
                    EsUiTest.clickPoint(g, "New Chain…", EsUiTest.at("#es_physics_chain_new"));
                    g.awaitElement("#es_physics_chain_cancel");
                    EsUiTest.clickPoint(g, "Cancel", EsUiTest.at("#es_physics_chain_cancel"));
                    g.waitUntil(
                            "cancelled: no dialog, no chain",
                            ctx -> !ctx.exists("#es_physics_chain_new_dialog")
                                    && asset(ctx).chains.isEmpty());
                    EsUiTest.clickPoint(g, "New Chain… again", EsUiTest.at("#es_physics_chain_new"));
                    g.awaitElement("#es_physics_chain_create")
                            .waitUntil("the dialog starts it at the selected bone, and can make it", ctx -> ctx.el(
                                            "#es_physics_chain_create")
                                    .element()
                                    .isActive())
                            .settleMs(200)
                            .screenshot("physics_25_new_chain_dialog")
                            .waitUntil(
                                    "its window in the middle of the screen and as tall as its title, rows and buttons; "
                                            + "the dialog's own box takes no clicks",
                                    ctx -> {
                                        var dialog = (Dialog) ctx.el("#es_physics_chain_new_dialog")
                                                .element();
                                        var screen = ElementBounds.of(dialog.getModularUI().ui.rootElement);
                                        var window = ElementBounds.of(dialog.overlay);
                                        var title = ElementBounds.of(dialog.titleBar);
                                        var rows = ElementBounds.of(dialog.contentContainer);
                                        var buttons = ElementBounds.of(dialog.buttonContainer);
                                        var create = ElementBounds.of(ctx.el("#es_physics_chain_create")
                                                .element());
                                        var own = ElementBounds.of(dialog);
                                        var hit = dialog.getModularUI()
                                                .ui
                                                .rootElement
                                                .hitTest(own.centerX(), own.centerY());
                                        boolean stacked = title.height() > 8
                                                && Math.abs(title.y() - window.y()) < 1
                                                && Math.abs(rows.y() - title.bottom()) < 1
                                                && Math.abs(buttons.y() - rows.bottom()) < 1
                                                && Math.abs(window.bottom() - buttons.bottom()) < 1
                                                && create.y() >= buttons.y()
                                                && create.bottom() <= buttons.bottom()
                                                && create.height() > 8;
                                        return stacked
                                                && Math.abs(window.centerX() - screen.centerX()) < 2
                                                && Math.abs(window.centerY() - screen.centerY()) < 2
                                                && (own.centerX() < window.x()
                                                        || own.centerX() > window.right()
                                                        || own.centerY() < window.y()
                                                        || own.centerY() > window.bottom())
                                                && (hit == null || hit.getA() != dialog);
                                    });
                    EsUiTest.clickPoint(g, "× its start bone", EsUiTest.at("#es_physics_chain_new_bones_remove_0"));
                    g.waitUntil(
                                    "no start bone: it cannot be made, and says why",
                                    ctx -> !ctx.el("#es_physics_chain_create")
                                                    .element()
                                                    .isActive()
                                            && ctx.el("#es_physics_chain_new_why")
                                                    .element()
                                                    .isDisplayed())
                            .step("Arm_L picked from the search", ctx -> {
                                @SuppressWarnings("unchecked")
                                var add =
                                        (SearchComponentConfigurator<String>) ctx.el("#es_physics_chain_new_bones_add")
                                                .element();
                                add.searchComponent.setSelected("Arm_L", true);
                            })
                            .waitUntil("it can be made again", ctx -> ctx.el("#es_physics_chain_create")
                                    .element()
                                    .isActive());
                    // by the point: the page is built again as the chain is made
                    EsUiTest.clickPoint(g, "Create", EsUiTest.at("#es_physics_chain_create"));
                    g.waitUntil(
                                    "a chain from Arm_L: the arm and the hand below it simulated, the hand hung from the arm",
                                    ctx -> {
                                        var chains = asset(ctx).chains;
                                        if (chains.size() != 1
                                                || !chains.getFirst().roots.equals(List.of("Arm_L"))) {
                                            return false;
                                        }
                                        String source = Provenance.chain(chains.getFirst().id);
                                        PhysicsBody arm = asset(ctx).body("Arm_L"),
                                                hand = asset(ctx).body("Hand_L");
                                        PhysicsConstraint wrist = asset(ctx).constraint("Hand_L");
                                        return arm != null
                                                && hand != null
                                                && wrist != null
                                                && source.equals(arm.provenance.source)
                                                && source.equals(hand.provenance.source)
                                                && hand.physicsType == PhysicsType.SIMULATED
                                                && "Arm_L".equals(wrist.parentBone)
                                                && source.equals(wrist.provenance.source);
                                    })
                            .waitUntil(
                                    "its bodies selected",
                                    ctx -> state(ctx).selectedBodies().containsAll(List.of("Arm_L", "Hand_L")))
                            .awaitElement("#es_physics_physicschain_swing_0")
                            .settleMs(300)
                            .screenshot("physics_26_chain")
                            .step("the hand selected", ctx -> state(ctx).select(new PhysicsSelection.Body("Hand_L")))
                            .awaitElement("#es_physics_chain_excluded_0_add_selected")
                            .waitUntil("it can be left out", ctx -> ctx.el("#es_physics_chain_excluded_0_add_selected")
                                    .element()
                                    .isActive());
                    EsUiTest.clickPoint(
                            g,
                            "Add Selected Bones (left out)",
                            EsUiTest.at("#es_physics_chain_excluded_0_add_selected"));
                    g.waitUntil(
                                    "the hand left out: its body gone, the chain the arm alone",
                                    ctx -> asset(ctx).chains.getFirst().excluded.equals(List.of("Hand_L"))
                                            && asset(ctx).body("Hand_L") == null
                                            && asset(ctx).body("Arm_L") != null)
                            .awaitElement("#es_physics_chain_excluded_0_remove_0")
                            .settleMs(200)
                            .screenshot("physics_26_chain_left_out");
                    EsUiTest.clickPoint(g, "× (take it back)", EsUiTest.at("#es_physics_chain_excluded_0_remove_0"));
                    g.waitUntil(
                                    "taken back: the hand's body made again, hung from the arm",
                                    ctx -> asset(ctx).chains.getFirst().excluded.isEmpty()
                                            && asset(ctx).body("Hand_L") != null
                                            && asset(ctx).constraint("Hand_L") != null)
                            .awaitElement("#es_physics_chain_excluded_0_add")
                            .drag(
                                    "the hand's row off the skeleton tree onto Left Out's Add Bone",
                                    ctx -> treeRow(ctx, PhysicsTreeNode.Kind.BODY, "Hand_L"),
                                    ctx -> {
                                        var at = ElementBounds.of(ctx.el("#es_physics_chain_excluded_0_add")
                                                .element());
                                        return new float[] {at.centerX(), at.centerY()};
                                    })
                            .waitUntil(
                                    "dropped: left out, its body gone",
                                    ctx -> asset(ctx).chains.getFirst().excluded.equals(List.of("Hand_L"))
                                            && asset(ctx).body("Hand_L") == null)
                            .step(
                                    "undo once",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "one undo puts the hand back in the chain, its body and joint too",
                                    ctx -> asset(ctx).chains.getFirst().excluded.isEmpty()
                                            && asset(ctx).body("Hand_L") != null
                                            && asset(ctx).constraint("Hand_L") != null)
                            .awaitElement("#es_physics_physicschain_swing_0")
                            .step("Swing 20", ctx -> {
                                NumberConfigurator row = (NumberConfigurator) ctx.el("#es_physics_physicschain_swing_0")
                                        .element();
                                row.textField.setText("2", true);
                                row.textField.setText("20", true);
                            })
                            .waitUntil(
                                    "the wrist bends 20° every way: the chain's joints take it at once",
                                    ctx -> asset(ctx).constraint("Hand_L").profile.swing1Limit == 20
                                            && asset(ctx).constraint("Hand_L").profile.swing2Limit == 20)
                            .step("the hand alone", ctx -> state(ctx).select(new PhysicsSelection.Body("Hand_L")))
                            .awaitElement("#es_physics_physicsbody_massKg")
                            .step("its mass 3 kg, by hand", ctx -> {
                                NumberConfigurator row = (NumberConfigurator)
                                        ctx.el("#es_physics_physicsbody_massKg").element();
                                row.textField.setText("3", true);
                            })
                            .waitUntil(
                                    "the hand's mass is the author's",
                                    ctx -> asset(ctx).body("Hand_L").massKg == 3
                                            && asset(ctx)
                                                    .body("Hand_L")
                                                    .provenance
                                                    .isOverridden(Provenance.MASS))
                            .awaitElement("#es_physics_chain_give_back")
                            .step("the chain's mass 0.5", ctx -> {
                                NumberConfigurator row = (NumberConfigurator) ctx.el("#es_physics_physicschain_mass_0")
                                        .element();
                                row.textField.setText("0.5", true);
                            })
                            .waitUntil(
                                    "the arm takes it, the hand keeps the author's",
                                    ctx -> asset(ctx).body("Arm_L").massKg == 0.5f
                                            && asset(ctx).body("Hand_L").massKg == 3)
                            .settleMs(300)
                            .screenshot("physics_27_chain_edited_by_hand")
                            // the button heads the body's Details, which the mass row's typing scrolled away from:
                            // wheel up to it
                            .waitUntil("Details scrolled up to Give Back to the Chain", ctx -> {
                                UIElement pane = ctx.el(".es-physics-details").element();
                                UIElement button =
                                        ctx.el("#es_physics_chain_give_back").element();
                                if (button.getPositionY() > pane.getPositionY() + 4) {
                                    return true;
                                }
                                ctx.input()
                                        .scroll(
                                                pane.getPositionX() + pane.getSizeWidth() / 2,
                                                pane.getPositionY() + pane.getSizeHeight() / 2,
                                                1);
                                return false;
                            })
                            .frames(2);
                    EsUiTest.clickPoint(g, "Give Back to the Chain", EsUiTest.at("#es_physics_chain_give_back"));
                    g.waitUntil(
                                    "given back: the chain's mass again",
                                    ctx -> asset(ctx).body("Hand_L").massKg == 0.5f
                                            && asset(ctx)
                                                    .body("Hand_L")
                                                    .provenance
                                                    .overrides()
                                                    .isEmpty())
                            .step("no preset left saved where Save as Preset puts it", ctx -> deleteSavedPreset())
                            // wholly inside the pane: how far it has to scroll depends on the editor's layout
                            .waitUntil("the page scrolled to Load Preset", ctx -> {
                                UIElement pane = ctx.el(".es-physics-chains").element();
                                UIElement button =
                                        ctx.el("#es_physics_chain_load_0").element();
                                float top = pane.getPositionY() + 4;
                                float bottom = pane.getPositionY() + pane.getSizeHeight() - 4;
                                if (button.getPositionY() >= top
                                        && button.getPositionY() + button.getSizeHeight() <= bottom) {
                                    return true;
                                }
                                ctx.input()
                                        .scroll(
                                                pane.getPositionX() + pane.getSizeWidth() / 2,
                                                pane.getPositionY() + pane.getSizeHeight() / 2,
                                                button.getPositionY() < top ? 1 : -1);
                                return false;
                            })
                            .frames(2);
                    EsUiTest.clickPoint(g, "Load Preset", EsUiTest.at("#es_physics_chain_load_0"));
                    g.waitUntil("the library's picker", ctx -> ctx.exists("#es_physics_chain_preset_picker"))
                            .step("Long Hair picked", ctx -> {
                                ctx.put(
                                        CHAIN_BEFORE,
                                        asset(ctx).chains.getFirst().copy());
                                pickBuiltin(ctx, "long_hair");
                            })
                            .waitUntil("the built-in ones listed by the names they are known by", ctx -> {
                                String said = EsUiTest.textOf(ctx.el("#es_physics_chain_preset_picker")
                                        .element());
                                return ChainPresets.ALL.stream()
                                        .allMatch(p -> said.contains(Component.translatable(p.nameKey())
                                                .getString()));
                            })
                            .screenshot("physics_28_chain_presets")
                            .check(
                                    "a pick alone loads nothing",
                                    ctx -> asset(ctx).chains.getFirst().equals(ctx.get(CHAIN_BEFORE)));
                    EsUiTest.clickPoint(g, "Cancel", ctx -> centreOf(pickerButton(ctx, "__cancel-button__")));
                    g.waitUntil(
                            "cancelled: closed, nothing loaded",
                            ctx -> !ctx.exists("#es_physics_chain_preset_picker")
                                    && asset(ctx).chains.getFirst().equals(ctx.get(CHAIN_BEFORE)));
                    EsUiTest.clickPoint(g, "Load Preset again", EsUiTest.at("#es_physics_chain_load_0"));
                    g.waitUntil("the picker again", ctx -> ctx.exists("#es_physics_chain_preset_picker"))
                            .step("Long Hair picked", ctx -> pickBuiltin(ctx, "long_hair"));
                    EsUiTest.clickPoint(g, "Confirm", ctx -> centreOf(pickerButton(ctx, "__confirm-button__")));
                    // the hand is the tip though mc_man's Tool_L is below it: a bone with no body is no link
                    g.waitUntil(
                                    "Long Hair's settings copied in and made into the bodies at once: the root held to the preset's "
                                            + "swing at the root, the hand to its swing at the tip",
                                    ctx -> {
                                        PhysicsChain chain = asset(ctx).chains.getFirst();
                                        PhysicsChain longHair = longHair();
                                        float root = PhysicsChain.at(longHair.swing, longHair.swingAlong, 0);
                                        float tip = PhysicsChain.at(longHair.swing, longHair.swingAlong, 1);
                                        return chain.settingsEqual(longHair)
                                                && "Long Hair".equals(chain.preset)
                                                && root < tip
                                                && Math.abs(asset(ctx).body("Hand_L").massKg - longHair.mass) < 1e-6f
                                                && Math.abs(asset(ctx).constraint("Arm_L").profile.swing1Limit - root)
                                                        < 1e-3f
                                                && Math.abs(asset(ctx).constraint("Hand_L").profile.swing1Limit - tip)
                                                        < 1e-3f;
                                    })
                            .settleMs(300)
                            .screenshot("physics_29_chain_preset_loaded");
                    EsUiTest.clickPoint(g, "Save as Preset", EsUiTest.at("#es_physics_chain_save_0"));
                    g.waitUntil(
                            "asked where", ctx -> ctx.query().type(Dialog.class).count() > 0);
                    EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
                    g.waitUntil(
                                    "a library preset of the chain's settings",
                                    ctx -> savedPreset() != null
                                            && savedPreset()
                                                    .settingsEqual(
                                                            asset(ctx).chains.getFirst()))
                            .step(
                                    "undo the load",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil("one undo: the chain's own settings again, made into its bodies", ctx -> {
                                PhysicsChain chain = asset(ctx).chains.getFirst();
                                return chain.mass == 0.5f
                                        && chain.swing == 20
                                        && chain.preset.isEmpty()
                                        && asset(ctx).body("Hand_L").massKg == 0.5f;
                            })
                            .check("the saved preset kept what it was saved with", ctx -> savedPreset()
                                    .settingsEqual(longHair()));
                    // typed a letter at a time, as a person types: each prefix would be made a group if the row took
                    // every key
                    g.typeInto("#es_physics_chain_group_0", "Arms").key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil(
                                    "its bodies in the group Arms, in one step: no group of what was typed on the way",
                                    ctx -> {
                                        CollisionGroup arms = null;
                                        for (CollisionGroup group : asset(ctx).collisionGroups) {
                                            if (List.of("A", "Ar", "Arm").contains(group.name)) {
                                                return false;
                                            }
                                            arms = group.name.equals("Arms") ? group : arms;
                                        }
                                        return arms != null
                                                && arms.bones.containsAll(List.of("Arm_L", "Hand_L"))
                                                && "Arms"
                                                        .equals(asset(ctx)
                                                                .chains
                                                                .getFirst()
                                                                .group);
                                    })
                            .step(
                                    "undo it",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "one undo: back in the group chains share",
                                    ctx -> PhysicsChain.DEFAULT_GROUP.equals(
                                                    asset(ctx).chains.getFirst().group)
                                            && asset(ctx).collisionGroups.stream()
                                                    .noneMatch(group -> group.name.equals("Arms")))
                            .waitUntil("the page scrolled down to Delete Chain", ctx -> {
                                UIElement pane = ctx.el(".es-physics-chains").element();
                                UIElement button =
                                        ctx.el("#es_physics_chain_delete_0").element();
                                if (button.getPositionY() + button.getSizeHeight()
                                        < pane.getPositionY() + pane.getSizeHeight() - 4) {
                                    return true;
                                }
                                ctx.input()
                                        .scroll(
                                                pane.getPositionX() + pane.getSizeWidth() / 2,
                                                pane.getPositionY() + pane.getSizeHeight() / 2,
                                                -1);
                                return false;
                            })
                            .frames(2);
                    EsUiTest.clickPoint(g, "Delete Chain", EsUiTest.at("#es_physics_chain_delete_0"));
                    g.waitUntil(
                                    "the chain gone with what it made",
                                    ctx -> asset(ctx).chains.isEmpty()
                                            && asset(ctx).body("Arm_L") == null
                                            && asset(ctx).body("Hand_L") == null)
                            .step("undo all of it", ctx -> {
                                for (int i = 0; i < 20 && !asset(ctx).equals(ctx.get(BEFORE)); i++) {
                                    EsUiTest.editor(ctx).historyView.undo();
                                }
                            })
                            .waitUntil("as before", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                            .step("Arm_L selected again", ctx -> state(ctx).select(new PhysicsSelection.Body("Arm_L")))
                            .awaitElement("#es_physics_chain_new");
                    EsUiTest.clickPoint(g, "New Chain… with a preset", EsUiTest.at("#es_physics_chain_new"));
                    g.awaitElement("#es_physics_chain_new_preset")
                            .waitUntil("none picked: the defaults", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_physics_chain_new_preset")
                                                    .element())
                                    .contains(Component.translatable("es.physics.chain.preset.defaults")
                                            .getString()));
                    EsUiTest.clickPoint(g, "its preset row: the library's picker", ctx -> centreOf(presetPick(ctx)));
                    g.waitUntil("the picker open", ctx -> picker(ctx) != null)
                            .step("Long Hair picked in it", ctx -> pickBuiltin(ctx, "long_hair"))
                            .waitUntil("the row says so, by the name it is listed as", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_physics_chain_new_preset")
                                                    .element())
                                    .contains(Component.translatable("es.physics.chain.preset.long_hair")
                                            .getString()));
                    EsUiTest.clickPoint(g, "Confirm", EsUiTest.at(".__confirm-button__"));
                    g.waitUntil(
                            "the picker closed, and it can be made",
                            ctx -> picker(ctx) == null
                                    && ctx.el("#es_physics_chain_create")
                                            .element()
                                            .isActive());
                    EsUiTest.clickPoint(g, "Create with Long Hair", EsUiTest.at("#es_physics_chain_create"));
                    g.waitUntil(
                                    "made with Long Hair's settings, and says so",
                                    ctx -> asset(ctx).chains.size() == 1
                                            && asset(ctx).chains.getFirst().settingsEqual(longHair())
                                            && ChainPresets.byId("long_hair")
                                                    .name()
                                                    .equals(asset(ctx).chains.getFirst().preset))
                            .step(
                                    "undo it",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil("as before again", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                            .step(
                                    "Tools in front again",
                                    ctx -> EsUiTest.bringToFront(
                                            (View) view(ctx).tools().getParent()));
                });

        s.group(
                "Symmetry on: a damping typed on the left arm is the right's too, and one undo takes back both",
                g -> g.step("symmetry on; the left arm's body selected", ctx -> {
                            ctx.put(BEFORE, asset(ctx).copy());
                            PhysicsViewOptions.setSymmetry(true);
                            state(ctx).select(new PhysicsSelection.Body("Arm_L"));
                        })
                        .awaitElement("#es_physics_physicsbody_linearDamping")
                        .step("its linear damping 0.5", ctx -> {
                            NumberConfigurator row =
                                    (NumberConfigurator) ctx.el("#es_physics_physicsbody_linearDamping")
                                            .element();
                            row.textField.setText("0.5", true);
                        })
                        .waitUntil(
                                "the right arm's 0.5 too",
                                ctx -> asset(ctx).body("Arm_L").linearDamping == 0.5f
                                        && asset(ctx).body("Arm_R").linearDamping == 0.5f)
                        .screenshot("physics_30_symmetry")
                        .step(
                                "undo once",
                                ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil("both as before", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                        .step("symmetry off", ctx -> PhysicsViewOptions.setSymmetry(false))
                        .key(GLFW.GLFW_KEY_F1)
                        .waitUntil(
                                "F1: the keys listed in the viewport",
                                ctx -> view(ctx).preview().helpShown())
                        .settleMs(200)
                        .screenshot("physics_31_keys")
                        .key(GLFW.GLFW_KEY_F1)
                        .waitUntil("F1 again: gone", ctx -> !view(ctx).preview().helpShown()));

        s.group("a Preview Animation plays on the model, looping, and the bodies go with it", g -> g.step(
                        "the walk, the model's own; where the left hand is now", ctx -> {
                            String walk = EsUiTest.firstRef(ClipResource.INSTANCE, "走路");
                            ctx.require("mc_man's walk is in the library", walk != null);
                            state(ctx).clearSelection();
                            ctx.put(WORLD, world(ctx, "Hand_L").getTranslation(new Vector3f()));
                            // what the Preview Animation row does when a clip is picked in it
                            state(ctx).document.setPreviewAnimation(walk);
                        })
                .waitUntil(
                        "the hand swings",
                        ctx -> world(ctx, "Hand_L")
                                        .getTranslation(new Vector3f())
                                        .distance(ctx.get(WORLD))
                                > 0.02f)
                .settleMs(300)
                .screenshot("physics_20_preview_animation")
                // ours: the bar under the viewport pauses and plays it with nothing simulating
                .click("#es_physics_anim_play")
                .waitUntil("paused", ctx -> !view(ctx).preview().driver().isPlaying())
                .frames(10)
                .step(
                        "where the hand is, paused",
                        ctx -> ctx.put(WORLD, world(ctx, "Hand_L").getTranslation(new Vector3f())))
                .frames(10)
                .check(
                        "the hand held where it was",
                        ctx -> world(ctx, "Hand_L")
                                        .getTranslation(new Vector3f())
                                        .distance(ctx.get(WORLD))
                                < 1e-4f)
                .click("#es_physics_anim_play")
                .waitUntil(
                        "the hand swings again",
                        ctx -> world(ctx, "Hand_L")
                                        .getTranslation(new Vector3f())
                                        .distance(ctx.get(WORLD))
                                > 0.02f));

        s.group(
                "Simulate: the model falls to the floor as the game would drop it, and Stop gives the animation back",
                g -> g.step("nothing selected; where the head is", ctx -> {
                            state(ctx).clearSelection();
                            ctx.put(WORLD, world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()));
                        })
                        // what the animation's bar does with its rate: one rate for the animation and the simulation
                        .step("x0.5", ctx -> view(ctx).preview().simulation().setRate(0.5f))
                        // paused on its bar, it plays again with the simulation: the bar it was paused on is gone while
                        // simulating
                        .click("#es_physics_anim_play")
                        .waitUntil(
                                "the animation paused",
                                ctx -> !view(ctx).preview().driver().isPlaying())
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "simulating, every body",
                                ctx -> view(ctx).preview().simulation().isRunning()
                                        && view(ctx)
                                                .preview()
                                                .driver()
                                                .physics()
                                                .isSimulatingPhysics(ctx.get(HEAD)))
                        .check(
                                "still x0.5",
                                ctx -> view(ctx).preview().simulation().rate() == 0.5f)
                        .check(
                                "the animation playing again",
                                ctx -> view(ctx).preview().driver().isPlaying())
                        .step(
                                "x1 again",
                                ctx -> view(ctx).preview().simulation().setRate(1))
                        .waitUntil(
                                "the head came down, and everything lies still",
                                ctx -> world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                                < ctx.<Vector3f>get(WORLD).y - 0.5f
                                        && still(ctx))
                        .check("lying on the floor, not through it", ctx -> {
                            for (String bone : List.of(ctx.<String>get(HEAD), "Torso", "Hand_L", "Leg_R")) {
                                if (world(ctx, bone).getTranslation(new Vector3f()).y < -0.1f) {
                                    ctx.log(bone + " under the floor");
                                    return false;
                                }
                            }
                            return true;
                        })
                        .screenshot("physics_21_simulated")
                        // what the Tools row does: World with every body, as UE's SetPhysicsBlendWeight — 0 turns the
                        // Default bodies off
                        .step("Physics Blend 0", ctx -> {
                            ctx.put(BLEND, PhysicsSimulation.OPTIONS.physicsBlend);
                            PhysicsSimulation.OPTIONS.physicsBlend = 0;
                            view(ctx).preview().simulation().optionsChanged();
                        })
                        .waitUntil(
                                "the head no longer simulating",
                                ctx -> !view(ctx).preview().driver().physics().isSimulatingPhysics(ctx.get(HEAD)))
                        .step("Physics Blend 1", ctx -> {
                            PhysicsSimulation.OPTIONS.physicsBlend = 1;
                            view(ctx).preview().simulation().optionsChanged();
                        })
                        .waitUntil(
                                "simulating again",
                                ctx -> view(ctx).preview().driver().physics().isSimulatingPhysics(ctx.get(HEAD)))
                        .step("Physics Blend as it was", ctx -> {
                            PhysicsSimulation.OPTIONS.physicsBlend = ctx.get(BLEND);
                            view(ctx).preview().simulation().optionsChanged();
                        })
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "stopped: no bodies, the head walking where the animation has it again",
                                ctx -> !view(ctx).preview().simulation().isRunning()
                                        && view(ctx)
                                                        .preview()
                                                        .driver()
                                                        .physics()
                                                        .instance()
                                                == null
                                        && world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                                > ctx.<Vector3f>get(WORLD).y - 0.2f));

        s.group(
                "Simulate Selected (Alt+Shift+I): the selected arm and what hangs below it, the rest held; Alt+I stops",
                g -> g.step("the left arm selected", ctx -> state(ctx).select(new PhysicsSelection.Body("Arm_L")))
                        .key(GLFW.GLFW_KEY_I, GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SHIFT)
                        .waitUntil("the arm and the hand simulate, the torso and the head do not", ctx -> {
                            var physics = view(ctx).preview().driver().physics();
                            return view(ctx).preview().simulation().isRunning()
                                    && physics.isSimulatingPhysics("Arm_L")
                                    && physics.isSimulatingPhysics("Hand_L")
                                    && !physics.isSimulatingPhysics("Torso")
                                    && !physics.isSimulatingPhysics(ctx.get(HEAD));
                        })
                        // what was selected when it started simulates: selecting another body to tune it changes
                        // nothing
                        .step("the torso selected, its damping edited", ctx -> {
                            state(ctx).select(new PhysicsSelection.Body("Torso"));
                            view(ctx)
                                    .edit(
                                            Component.literal("damping"),
                                            null,
                                            () -> asset(ctx).body("Torso").linearDamping += 0.5f);
                        })
                        .frames(3)
                        .check("still the arm and the hand, not the torso", ctx -> {
                            var physics = view(ctx).preview().driver().physics();
                            return physics.isSimulatingPhysics("Arm_L")
                                    && physics.isSimulatingPhysics("Hand_L")
                                    && !physics.isSimulatingPhysics("Torso");
                        })
                        // the hand looks past what follows the animation: the held torso in front, the arm behind it is
                        // what it takes
                        .step("nothing selected; the reference pose, so the held torso stands still", ctx -> {
                            state(ctx).clearSelection();
                            state(ctx).document.setPreviewAnimation("");
                        })
                        // still for a while, not caught at the end of a swing — undamped, it can take a while to stop
                        .timeoutMs(20_000)
                        .waitUntil("the arm hanging still", ctx -> {
                            Integer calm = ctx.get(CALM);
                            calm = speed(ctx, "Arm_L") < 0.1f ? (calm == null ? 1 : calm + 1) : 0;
                            ctx.put(CALM, calm);
                            return calm >= 20;
                        })
                        .step("the eye beyond the torso, level with the arm; Ctrl held", ctx -> {
                            Vector3f arm = worldCenter(ctx, new PhysicsSelection.Shape("Arm_L", 0));
                            Vector3f away = worldCenter(ctx, new PhysicsSelection.Shape("Torso", 0))
                                    .sub(arm);
                            away.y = 0;
                            keepView(ctx);
                            var scene = view(ctx).preview().sceneEditor().scene;
                            scene.setCenter(new Vector3f(arm));
                            scene.setCameraYawAndPitch((float) Math.toDegrees(Math.atan2(away.z, away.x)), 0);
                            ctx.put(CENTER, arm);
                            ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_MOD_CONTROL);
                        })
                        .frames(2)
                        .step(
                                "over the arm, the torso in front of it",
                                ctx -> move(ctx, ctx.put(HAND_AT, project(ctx, ctx.get(CENTER)))))
                        .frames(2)
                        .screenshot("physics_21b_hand_past_held")
                        // a grab, not a poke: which body the hand took is told by it, not by how a jointed arm can
                        // move. Aimed where
                        // the arm is as it is pressed: one at rest for a fifth of a second can still be drifting
                        .step("Ctrl + right press", ctx -> {
                            float[] at = ctx.put(
                                    HAND_AT, project(ctx, worldCenter(ctx, new PhysicsSelection.Shape("Arm_L", 0))));
                            move(ctx, at);
                            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
                        })
                        .waitUntil(
                                "the arm behind the torso is the one held",
                                ctx -> view(ctx).preview().simulation().isGrabbing()
                                        && "Arm_L"
                                                .equals(view(ctx)
                                                        .preview()
                                                        .simulation()
                                                        .grabbedBone()))
                        .step("let go", ctx -> ctx.input()
                                .mouseUp(ctx.<float[]>get(HAND_AT)[0], ctx.<float[]>get(HAND_AT)[1], Keys.MOUSE_RIGHT))
                        .waitUntil(
                                "let go, no menu",
                                ctx -> !view(ctx).preview().simulation().isGrabbing()
                                        && !ctx.exists(".__menu_branch-node__"))
                        .step("Ctrl up; the eye as it was", ctx -> {
                            ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                            viewBack(ctx);
                        })
                        .step("nothing selected", ctx -> state(ctx).clearSelection())
                        .key(GLFW.GLFW_KEY_I, GLFW.GLFW_MOD_ALT)
                        .waitUntil(
                                "stopped",
                                ctx -> !view(ctx).preview().simulation().isRunning())
                        .step(
                                "the reference pose again",
                                ctx -> state(ctx).document.setPreviewAnimation("")));

        s.group(
                "While simulating, the hand: Ctrl + left pokes, Ctrl + right drags a body on a spring, Ctrl + Shift + left pins one, "
                        + "B held pulls them all back to the animation",
                g -> g
                        // UE's poke (1 N·s) barely stirs mc_man's 25 kg head on the floor; this one slides it a block
                        // or so
                        .step("nothing selected; where the head stands; a poke strong enough to see on a head", ctx -> {
                            state(ctx).clearSelection();
                            ctx.put(WORLD, world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()));
                            ctx.put(POKE, PhysicsSimulation.OPTIONS.pokeStrength);
                            PhysicsSimulation.OPTIONS.pokeStrength = 200;
                        })
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "simulating",
                                ctx -> view(ctx).preview().simulation().isRunning())
                        .waitUntil(
                                "fallen, and lying still",
                                ctx -> world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                                < ctx.<Vector3f>get(WORLD).y - 0.5f
                                        && still(ctx))
                        .step("every body selected, to frame where it all lies", ctx -> state(ctx)
                                .select(asset(ctx).bodies.stream()
                                        .<PhysicsSelection>map(body -> new PhysicsSelection.Body(body.bone))
                                        .toList()))
                        .key(GLFW.GLFW_KEY_F, 0)
                        .step("nothing selected", ctx -> state(ctx).clearSelection())
                        .frames(3)
                        .step("where every body lies; Ctrl held", ctx -> {
                            ctx.put(BEFORE, places(ctx));
                            ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_MOD_CONTROL);
                        })
                        // the viewport aims a press where the cursor last moved: over the body first, as a hand would
                        .step(
                                "over the torso",
                                ctx -> move(
                                        ctx,
                                        ctx.put(
                                                HAND_AT,
                                                project(
                                                        ctx,
                                                        worldCenter(ctx, new PhysicsSelection.Shape("Torso", 0))))))
                        .frames(2)
                        .step("Ctrl + left click", ctx -> {
                            press(ctx, ctx.get(HAND_AT));
                            release(ctx, ctx.get(HAND_AT));
                        })
                        .waitUntil("what was under the cursor was pushed", ctx -> moved(ctx, ctx.get(BEFORE)) > 0.05f)
                        .check(
                                "a poke is not a selection",
                                ctx -> state(ctx).selection().isEmpty())
                        .waitUntil("lying still again", ctx -> still(ctx))
                        .step("over the head", ctx -> {
                            ctx.put(CENTER, worldCenter(ctx, new PhysicsSelection.Shape(ctx.get(HEAD), 0)));
                            float[] at = ctx.put(HAND_AT, project(ctx, ctx.get(CENTER)));
                            ctx.put(DRAG_TO, new float[] {at[0], at[1] - 90});
                            move(ctx, at);
                        })
                        .frames(2)
                        .step("Ctrl + right press", ctx -> ctx.input()
                                .mouseDown(
                                        ctx.<float[]>get(HAND_AT)[0], ctx.<float[]>get(HAND_AT)[1], Keys.MOUSE_RIGHT))
                        .waitUntil(
                                "holding a body",
                                ctx -> view(ctx).preview().simulation().isGrabbing())
                        .step("drag 90 pixels up", ctx -> ctx.input()
                                .dragTo(ctx.<float[]>get(DRAG_TO)[0], ctx.<float[]>get(DRAG_TO)[1], Keys.MOUSE_RIGHT))
                        .waitUntil("the body held came up after the cursor", ctx -> {
                            var grab = view(ctx).preview().simulation().grabHandle();
                            var held = grab == null ? null : grab.heldPoint(0, new Vector3d());
                            return held != null && held.y > ctx.<Vector3f>get(CENTER).y + 0.3f;
                        })
                        .settleMs(300)
                        .screenshot("physics_22_grab")
                        .step("let go", ctx -> ctx.input()
                                .mouseUp(ctx.<float[]>get(DRAG_TO)[0], ctx.<float[]>get(DRAG_TO)[1], Keys.MOUSE_RIGHT))
                        .waitUntil(
                                "let go, no menu",
                                ctx -> !view(ctx).preview().simulation().isGrabbing()
                                        && !ctx.exists(".__menu_branch-node__"))
                        .waitUntil("lying still again", ctx -> still(ctx))
                        .step("Shift held too; over the torso", ctx -> {
                            ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT);
                            move(
                                    ctx,
                                    ctx.put(
                                            HAND_AT,
                                            project(ctx, worldCenter(ctx, new PhysicsSelection.Shape("Torso", 0)))));
                        })
                        .frames(2)
                        .step("Ctrl + Shift + left click", ctx -> {
                            press(ctx, ctx.get(HAND_AT));
                            release(ctx, ctx.get(HAND_AT));
                        })
                        .waitUntil(
                                "a body pinned",
                                ctx -> view(ctx).preview().simulation().pinned().size() == 1)
                        .settleMs(300)
                        .screenshot("physics_23_pin")
                        .step("again, the same spot: let go", ctx -> {
                            press(ctx, ctx.get(HAND_AT));
                            release(ctx, ctx.get(HAND_AT));
                        })
                        .waitUntil(
                                "none pinned",
                                ctx -> view(ctx).preview().simulation().pinned().isEmpty())
                        .step("pinned again", ctx -> {
                            press(ctx, ctx.get(HAND_AT));
                            release(ctx, ctx.get(HAND_AT));
                        })
                        .waitUntil(
                                "one pinned",
                                ctx -> view(ctx).preview().simulation().pinned().size() == 1)
                        // a pin is let go of by its own mark, whatever body is drawn there: seen from beyond another
                        // body, which hides
                        // the pin, a click that missed the mark would pin that one instead
                        .step("the eye beyond another body, the pin behind it", ctx -> {
                            var simulation = view(ctx).preview().simulation();
                            ctx.require("one body pinned", simulation.pinned().size() == 1);
                            String pinned = simulation.pinned().iterator().next();
                            String front = pinned.equals(ctx.get(HEAD)) ? "Torso" : ctx.get(HEAD);
                            ctx.log(pinned + " pinned, " + front + " in front of it");
                            var held = simulation.pin(pinned).heldPoint(0, new Vector3d());
                            Vector3f pin = new Vector3f((float) held.x, (float) held.y, (float) held.z);
                            Vector3f toward = worldCenter(ctx, new PhysicsSelection.Shape(front, 0))
                                    .sub(pin);
                            var scene = view(ctx).preview().sceneEditor().scene;
                            ctx.require("the eye is beyond the head", scene.camZoom() > toward.length() + 0.5f);
                            toward.normalize();
                            keepView(ctx);
                            scene.setCenter(new Vector3f(pin));
                            scene.setCameraYawAndPitch((float) Math.toDegrees(Math.atan2(toward.z, toward.x)), (float)
                                    Math.toDegrees(Math.atan2(toward.y, Math.hypot(toward.x, toward.z))));
                            ctx.put(CENTER, pin);
                        })
                        .frames(2)
                        .step("over the pin's mark", ctx -> move(ctx, ctx.put(DRAG_TO, project(ctx, ctx.get(CENTER)))))
                        .frames(2)
                        .step("Ctrl + Shift + left click on the mark", ctx -> {
                            press(ctx, ctx.get(DRAG_TO));
                            release(ctx, ctx.get(DRAG_TO));
                        })
                        .waitUntil(
                                "let go by its mark, the body in front of it not pinned",
                                ctx -> view(ctx).preview().simulation().pinned().isEmpty())
                        .step("the eye as it was", PhysicsAssetEditorScenario::viewBack)
                        .frames(2)
                        .step("pinned once more", ctx -> {
                            move(ctx, ctx.get(HAND_AT));
                            press(ctx, ctx.get(HAND_AT));
                            release(ctx, ctx.get(HAND_AT));
                        })
                        .waitUntil(
                                "one pinned",
                                ctx -> view(ctx).preview().simulation().pinned().size() == 1)
                        .waitUntil(
                                "the bar offers to let go of every pin", ctx -> ctx.el("#es_physics_sim_release_pins")
                                        .element()
                                        .isDisplayed())
                        .step("let go of Shift and Ctrl", ctx -> {
                            ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_MOD_CONTROL);
                            ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                        })
                        // by the point, not the button: it acts as it is pressed and is gone before the release
                        .step(
                                "over Let Go of Pins",
                                ctx -> move(
                                        ctx,
                                        ctx.put(
                                                DRAG_TO,
                                                EsUiTest.at("#es_physics_sim_release_pins")
                                                        .apply(ctx))))
                        .step("click it", ctx -> {
                            press(ctx, ctx.get(DRAG_TO));
                            release(ctx, ctx.get(DRAG_TO));
                        })
                        .waitUntil(
                                "every pin let go from the bar, its button gone",
                                ctx -> view(ctx).preview().simulation().pinned().isEmpty()
                                        && !ctx.el("#es_physics_sim_release_pins")
                                                .element()
                                                .isDisplayed())
                        .step("B held", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_B, 0))
                        .waitUntil(
                                "pulling back",
                                ctx -> view(ctx).preview().simulation().isPullingBack())
                        .waitUntil(
                                "the head back up where the animation stands it",
                                ctx -> world(ctx, ctx.get(HEAD))
                                                .getTranslation(new Vector3f())
                                                .distance(ctx.get(WORLD))
                                        < 0.25f)
                        .step("B up", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_B, 0))
                        .waitUntil(
                                "no longer pulling",
                                ctx -> !view(ctx).preview().simulation().isPullingBack())
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "stopped",
                                ctx -> !view(ctx).preview().simulation().isRunning())
                        .step("the poke as it was", ctx -> PhysicsSimulation.OPTIONS.pokeStrength = ctx.get(POKE)));

        s.group(
                "The bar under the viewport while simulating: pause holds everything, a tick on moves it, the last seconds can "
                        + "be looked back on, and play carries on from where it was",
                g -> g.step("nothing selected; where the head stands", ctx -> {
                            state(ctx).clearSelection();
                            ctx.put(WORLD, world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()));
                        })
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "the bar is shown",
                                ctx -> ctx.el("#es_physics_sim_bar").element().isDisplayed())
                        .waitUntil(
                                "the head coming down",
                                ctx -> world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                        < ctx.<Vector3f>get(WORLD).y - 0.15f)
                        .click("#es_physics_sim_play")
                        .waitUntil(
                                "paused",
                                ctx -> view(ctx).preview().simulation().isPaused())
                        .step(
                                "where the head is",
                                ctx -> ctx.put(CENTER, world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f())))
                        .frames(10)
                        .check(
                                "nothing moved while paused",
                                ctx -> world(ctx, ctx.get(HEAD))
                                                .getTranslation(new Vector3f())
                                                .distance(ctx.get(CENTER))
                                        < 1e-5f)
                        .click("#es_physics_sim_step_forward")
                        .waitUntil(
                                "a tick on, the head moved",
                                ctx -> world(ctx, ctx.get(HEAD))
                                                .getTranslation(new Vector3f())
                                                .distance(ctx.get(CENTER))
                                        > 1e-4f)
                        .click("#es_physics_sim_to_start")
                        .waitUntil(
                                "looking back at the start: the head drawn standing again",
                                ctx -> view(ctx).preview().simulation().reviewing() != null
                                        && world(ctx, ctx.get(HEAD))
                                                        .getTranslation(new Vector3f())
                                                        .distance(ctx.get(WORLD))
                                                < 0.05f)
                        .settleMs(300)
                        .screenshot("physics_24_looking_back")
                        .click("#es_physics_sim_play")
                        .waitUntil(
                                "live again",
                                ctx -> !view(ctx).preview().simulation().isPaused()
                                        && view(ctx).preview().simulation().reviewing() == null)
                        .frames(2)
                        // started again from what was looked at, the head would be up at the standing pose
                        .check(
                                "carrying on from the moment paused and stepped, not from the start",
                                ctx -> world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                        < ctx.<Vector3f>get(CENTER).y + 0.01f)
                        .waitUntil(
                                "and on down",
                                ctx -> world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                        < ctx.<Vector3f>get(CENTER).y - 0.3f)
                        .click("#es_physics_simulate")
                        .waitUntil(
                                "stopped, the bar gone",
                                ctx -> !view(ctx).preview().simulation().isRunning()
                                        && !ctx.el("#es_physics_sim_bar")
                                                .element()
                                                .isDisplayed()));

        s.group(
                "A teleport moves the model three blocks aside and back at once while it simulates: every body goes with it, "
                        + "lying as it lay",
                g -> {
                    g.step("keep the editor's settings to put back; nothing selected", ctx -> {
                        ctx.put(SIM_PREFS, EditorPrefs.snapshot());
                        state(ctx).clearSelection();
                    });
                    g.click("#es_physics_simulate")
                            .waitUntil(
                                    "simulating, fallen and lying still",
                                    ctx -> view(ctx).preview().simulation().isRunning()
                                            && world(ctx, ctx.get(HEAD)).getTranslation(new Vector3f()).y
                                                    < ctx.<Vector3f>get(WORLD).y - 0.5f
                                            && still(ctx))
                            .step("where the model stands", ctx -> ctx.put(HOME, poseRootAt(ctx)));
                    chooseMotion(g, "Teleport", PhysicsSimulation.Motion.TELEPORT);
                    g.waitUntil(
                                    "three blocks aside, every body with it",
                                    ctx -> Math.abs(poseRootAt(ctx).x - ctx.<Vector3f>get(HOME).x - 3) < 1e-3f
                                            && together(ctx))
                            .waitUntil(
                                    "and back, every body with it",
                                    ctx -> Math.abs(poseRootAt(ctx).x - ctx.<Vector3f>get(HOME).x) < 1e-3f
                                            && together(ctx));
                    chooseMotion(g, "None", PhysicsSimulation.Motion.NONE);
                    g.click("#es_physics_simulate")
                            .waitUntil(
                                    "stopped",
                                    ctx -> !view(ctx).preview().simulation().isRunning());
                });

        s.group(
                "Walking in a circle with the left arm simulated: the arm swings as the body goes round, and the simulation's "
                        + "own displays show contacts, speeds and the animation's target",
                g -> {
                    for (String display : List.of("Contacts", "Velocities", "Animation Target")) {
                        g.click("#es_physics_show");
                        EsUiTest.hoverMenuBranch(g, "open While Simulating", "While Simulating");
                        g.frames(2);
                        EsUiTest.clickMenuLeaf(g, display, display);
                        EsUiTest.clickPoint(g, "the toolbar's status", EsUiTest.at("#es_physics_status"));
                        g.waitUntil("the menu is gone", ctx -> !ctx.exists(".__menu_branch-node__"));
                    }
                    g.check(
                                    "the three displays on",
                                    ctx -> PhysicsViewOptions.contacts()
                                            && PhysicsViewOptions.velocities()
                                            && PhysicsViewOptions.animationTarget())
                            .step("the left arm selected; where the model stands", ctx -> {
                                state(ctx).select(new PhysicsSelection.Body("Arm_L"));
                                ctx.put(HOME, poseRootAt(ctx));
                            })
                            .key(GLFW.GLFW_KEY_I, GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SHIFT)
                            .waitUntil(
                                    "the arm simulates, the torso does not",
                                    ctx -> view(ctx).preview().simulation().isRunning()
                                            && view(ctx)
                                                    .preview()
                                                    .driver()
                                                    .physics()
                                                    .isSimulatingPhysics("Arm_L")
                                            && !view(ctx)
                                                    .preview()
                                                    .driver()
                                                    .physics()
                                                    .isSimulatingPhysics("Torso"))
                            .step("nothing selected", ctx -> state(ctx).clearSelection());
                    chooseMotion(g, "Walk in a Circle", PhysicsSimulation.Motion.CIRCLE);
                    g.waitUntil(
                                    "a quarter of the way round",
                                    ctx -> poseRootAt(ctx).distance(ctx.get(HOME)) > 2f)
                            .check("every body came along", ctx -> together(ctx))
                            .screenshot("physics_25_circle_walk");
                    chooseMotion(g, "None", PhysicsSimulation.Motion.NONE);
                    g.waitUntil("back where it stood", ctx -> poseRootAt(ctx).distance(ctx.get(HOME)) < 1e-4f)
                            .key(GLFW.GLFW_KEY_I, GLFW.GLFW_MOD_ALT)
                            .waitUntil(
                                    "stopped",
                                    ctx -> !view(ctx).preview().simulation().isRunning())
                            .step("the editor's settings back", ctx -> EditorPrefs.restore(ctx.get(SIM_PREFS)));
                });

        s.group("the Show menu's Mass Labels write each body's mass on it", g -> {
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

        s.group("a body on a bone the model does not have is pointed out, and taken away with one click", g -> g.step(
                        "a body on a ghost bone, nothing selected", ctx -> {
                            view(ctx)
                                    .edit(
                                            Component.literal("ghost"),
                                            null,
                                            () -> PhysicsAssetEdits.addShape(
                                                    asset(ctx), "Ghost", PhysicsShape.Kind.SPHERE, false));
                            state(ctx).clearSelection();
                        })
                .awaitElement("#es_physics_remove_missing")
                .check("the tree lists it apart", ctx -> view(ctx).tree().tree().getNodeUIs().keySet().stream()
                        .anyMatch(node -> node.kind() == PhysicsTreeNode.Kind.MISSING))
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
                return new float[] {scene.getPositionX() + 12, scene.getPositionY() + scene.getSizeHeight() - 12};
            });
            g.waitUntil("nothing selected", ctx -> state(ctx).selection().isEmpty());
        });

        s.group("Save writes the asset to the library", g -> g.click("#es_physics_save")
                .waitUntil("saved", ctx -> !view(ctx).isDirty())
                .check("the library's asset is the tab's", ctx -> {
                    PhysicsAsset saved =
                            EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE).getResource(ctx.get(PATH));
                    return saved != null && saved.equals(asset(ctx));
                }));

        s.teardown("put the editor's settings back", ctx -> {
            CompoundTag saved = ctx.get(PREFS);
            if (saved != null) {
                EditorPrefs.restore(saved);
            }
            // the options as the editor holds them, not only as kept
            float[] options = ctx.get(OPTIONS_WAS);
            if (options != null) {
                PhysicsSimulation.OPTIONS.physicsBlend = options[0];
                PhysicsSimulation.OPTIONS.pokeStrength = options[1];
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's asset back out", ctx -> {
            var provider = EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (provider != null && path != null && provider.hasResource(path)) {
                provider.removeResource(path);
            }
            deleteSavedPreset();
        });
    }

    // ---- chain presets ----

    private static PhysicsChain longHair() {
        return ChainPresets.byId("long_hair").settings().get();
    }

    /**
     * The built-in preset of {@code id} picked in the library picker open last — located with its selection told, as a
     * click on its cell tells it.
     */
    @SuppressWarnings("unchecked")
    private static void pickBuiltin(TestContext ctx, String id) {
        var picker = (ResourceContainer<ChainPreset>) picker(ctx);
        ctx.require("a picker open", picker != null);
        for (var entry : ChainPresetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath
                    && ChainPresets.byId(id).name().equals(entry.getResourceName())) {
                ctx.require("located in the picker", picker.locateResource(entry.provider(), entry.path(), true));
                return;
            }
        }
        ctx.require("a built-in " + id, false);
    }

    /** The library picker open, or null: ⚠️ the one in a dialog — the Resources panel is a resource container too. */
    @Nullable
    private static ResourceContainer<?> picker(TestContext ctx) {
        for (var ref : ctx.query().type(ResourceContainer.class).list()) {
            for (UIElement up = ref.element().getParent(); up != null; up = up.getParent()) {
                if (up instanceof Dialog) {
                    return (ResourceContainer<?>) ref.element();
                }
            }
        }
        return null;
    }

    /** The New Chain dialog's preset row's own picker button. */
    private static UIElement presetPick(TestContext ctx) {
        return descendant(ctx.el("#es_physics_chain_new_preset").element(), e -> "es_asset_pick".equals(e.getId()));
    }

    /** The Load Preset picker's button of that class. */
    private static UIElement pickerButton(TestContext ctx, String cls) {
        return descendant(ctx.el("#es_physics_chain_preset_picker").element(), e -> e.hasClass(cls));
    }

    private static UIElement descendant(UIElement under, Predicate<UIElement> which) {
        ArrayDeque<UIElement> left = new ArrayDeque<>(under.getChildren());
        while (!left.isEmpty()) {
            UIElement element = left.pop();
            if (which.test(element)) {
                return element;
            }
            left.addAll(element.getChildren());
        }
        throw new IllegalStateException("nothing such under " + under.getId());
    }

    private static float[] centreOf(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    /** Where Save as Preset puts the chain's settings to begin with: the library, under the chain's name (its root's). */
    @Nullable
    private static File savedPresetFile() {
        var library = ResourceFolders.library(ChainPresetResource.INSTANCE);
        return library == null
                ? null
                : new File(library.resourceLocation, "Arm_L" + ChainPresetResource.INSTANCE.getFileExtension());
    }

    @Nullable
    private static PhysicsChain savedPreset() {
        File file = savedPresetFile();
        var preset = file == null || !file.isFile()
                ? null
                : ChainPresetResource.INSTANCE.getResourceInstance().getResource(new FilePath(file));
        return preset == null ? null : preset.settings;
    }

    private static void deleteSavedPreset() {
        File file = savedPresetFile();
        if (file == null) {
            return;
        }
        var presets = EsUiTest.fileProvider(ChainPresetResource.INSTANCE);
        IResourcePath path = new FilePath(file);
        if (presets != null && presets.hasResource(path)) {
            presets.removeResource(path);
        }
        if (file.isFile()) {
            file.delete();
        }
    }

    // ---- the tab ----

    /** The skeleton tree's row for a node, as drawn. */
    private static UIElement treeRow(TestContext ctx, PhysicsTreeNode.Kind kind, String bone) {
        for (var entry : view(ctx).tree().tree().getNodeUIs().entrySet()) {
            if (entry.getKey().kind() == kind && entry.getKey().bone().equals(bone)) {
                return entry.getValue();
            }
        }
        throw new IllegalStateException("no " + kind + " row for " + bone);
    }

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
        return asset(ctx).bodies.stream()
                .max(Comparator.comparingDouble(b -> world(ctx, b.bone).m31()))
                .orElseThrow()
                .bone;
    }

    private static Matrix4f world(TestContext ctx, String bone) {
        Matrix4f world = view(ctx).preview().boneWorld(bone);
        ctx.require("the bone " + bone + " on the preview model", world != null);
        return world;
    }

    /** The Simulation menu's Test Motion, as an author picks one. */
    private static void chooseMotion(ScenarioBuilder g, String label, PhysicsSimulation.Motion motion) {
        g.click("#es_physics_simulate_options");
        EsUiTest.hoverMenuBranch(g, "open Test Motion", "Test Motion");
        g.frames(2);
        EsUiTest.clickMenuLeaf(g, label, label);
        g.waitUntil(label + " chosen", ctx -> view(ctx).preview().simulation().motion() == motion);
        EsUiTest.clickPoint(g, "the toolbar's status", EsUiTest.at("#es_physics_status"));
        g.waitUntil("the menu is gone", ctx -> !ctx.exists(".__menu_branch-node__"));
    }

    /** Where the preview model's pose root is — what a test motion moves. */
    private static Vector3f poseRootAt(TestContext ctx) {
        var root = view(ctx).preview().driver().poseRoot();
        ctx.require("the preview model has a pose root", root != null);
        return new Matrix4f(root.transform().localToWorld()).getTranslation(new Vector3f());
    }

    /** Every body within two and a half blocks of the pose root: none left behind or flung away. */
    private static boolean together(TestContext ctx) {
        Vector3f root = poseRootAt(ctx);
        for (PhysicsBody body : asset(ctx).bodies) {
            if (world(ctx, body.bone).getTranslation(new Vector3f()).distance(root) > 2.5f) {
                ctx.log(body.bone + " is "
                        + world(ctx, body.bone).getTranslation(new Vector3f()).distance(root) + " from the root");
                return false;
            }
        }
        return true;
    }

    /** Every simulated body at rest, or asleep. */
    private static boolean still(TestContext ctx) {
        var bodies = view(ctx).preview().driver().physics().instance();
        if (bodies == null) {
            return false;
        }
        for (int i = 0; i < bodies.bodyCount(); i++) {
            if (bodies.body(i).linearVelocity(new Vector3f()).length() > 0.05f) {
                return false;
            }
        }
        return true;
    }

    /** Where the eye is, for {@link #viewBack}: the groups after aim and shoot from it. */
    private static void keepView(TestContext ctx) {
        var scene = view(ctx).preview().sceneEditor().scene;
        ctx.put(
                VIEW_WAS,
                new Object[] {new Vector3f(scene.getCenter()), scene.getRotationYaw(), scene.getRotationPitch()});
    }

    private static void viewBack(TestContext ctx) {
        Object[] was = ctx.get(VIEW_WAS);
        var scene = view(ctx).preview().sceneEditor().scene;
        scene.setCenter(new Vector3f((Vector3f) was[0]));
        scene.setCameraYawAndPitch((Float) was[1], (Float) was[2]);
    }

    /** How fast the body on {@code bone} goes, blocks a second; 0 with no bodies. */
    private static float speed(TestContext ctx, String bone) {
        var bodies = view(ctx).preview().driver().physics().instance();
        int index = bodies == null ? -1 : bodies.indexOf(bone);
        return index < 0 ? 0 : bodies.body(index).linearVelocity(new Vector3f()).length();
    }

    /** Where each body's bone is drawn now. */
    private static Map<String, Vector3f> places(TestContext ctx) {
        Map<String, Vector3f> places = new HashMap<>();
        for (PhysicsBody body : asset(ctx).bodies) {
            places.put(body.bone, world(ctx, body.bone).getTranslation(new Vector3f()));
        }
        return places;
    }

    /** The furthest any body's bone has gone from {@code before}. */
    private static float moved(TestContext ctx, Map<String, Vector3f> before) {
        float most = 0;
        for (var entry : places(ctx).entrySet()) {
            Vector3f was = before.get(entry.getKey());
            if (was != null) {
                most = Math.max(most, entry.getValue().distance(was));
            }
        }
        return most;
    }

    /**
     * Moves the cursor over the viewport, outward from its middle in rings, until the viewport says the cursor is on a shape
     * of a body other than {@code notBone} — its own pick under a real cursor, nothing the test works out itself. One poll a
     * frame; each spot is given a few frames for the hover to catch up.
     */
    private static boolean seek(TestContext ctx, String atKey, String shapeKey, @Nullable String notBone) {
        int[] seeking = ctx.get(atKey + "_seek");
        if (seeking == null) {
            seeking = new int[] {0, -1};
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
        float cx = scene.getPositionX() + scene.getSizeWidth() / 2f,
                cy = scene.getPositionY() + scene.getSizeHeight() / 2f;
        int index = 0;
        for (int ring = 0; ring <= 6; ring++) {
            for (int dy = -ring; dy <= ring; dy++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) {
                        continue;
                    }
                    if (index++ == n) {
                        return new float[] {cx + dx * step, cy + dy * step};
                    }
                }
            }
        }
        return null;
    }

    private static float[] center(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }

    // ---- aiming in the viewport ----

    private static TransformGizmo gizmo(TestContext ctx) {
        return view(ctx).preview().sceneEditor().getTransformGizmo();
    }

    private static Set<String> hidden(TestContext ctx) {
        return view(ctx).preview().hiddenBodies();
    }

    /** Where a joint is in the scene: its parent frame's origin, where its marker is drawn. */
    private static Vector3f jointAt(TestContext ctx, String name) {
        PhysicsConstraint constraint = asset(ctx).constraint(name);
        ctx.require("a joint " + name, constraint != null);
        return world(ctx, constraint.parentBone).transformPosition(new Vector3f(constraint.parentPosition));
    }

    /** A joint's two frames' places in the scene: the parent's, then the child's. */
    private static Vector3f[] ends(TestContext ctx, String name) {
        PhysicsConstraint constraint = asset(ctx).constraint(name);
        ctx.require("a joint " + name, constraint != null);
        return new Vector3f[] {
            world(ctx, constraint.parentBone).transformPosition(new Vector3f(constraint.parentPosition)),
            world(ctx, constraint.childBone).transformPosition(new Vector3f(constraint.childPosition))
        };
    }

    private static boolean sameEnds(Vector3f[] a, Vector3f[] b) {
        return a[0].distance(b[0]) < 1e-5f && a[1].distance(b[1]) < 1e-5f;
    }

    /**
     * Where the dragged twist dot would be {@code degrees} further on: turned about the joint's twist axis — the parent
     * frame's x — worked out here from the joint's own frame, not by the editor's handles.
     */
    private static Vector3f roundTheFan(TestContext ctx, float degrees) {
        PhysicsConstraint constraint = asset(ctx).constraint(ctx.get(JOINT));
        Matrix4f parentFrame = world(ctx, constraint.parentBone)
                .translate(constraint.parentPosition)
                .rotate(constraint.parentRotation);
        Vector3f joint = parentFrame.getTranslation(new Vector3f());
        Vector3f axis = parentFrame.transformDirection(new Vector3f(1, 0, 0)).normalize();
        Vector3f dot = new Vector3f(view(ctx).preview().limitHandles().worldPoint(ctx.get(LIMIT))).sub(joint);
        return new Quaternionf()
                .rotationAxis((float) Math.toRadians(degrees), axis)
                .transform(dot)
                .add(joint);
    }

    /** A shape's middle in the scene. */
    /** The Details row of the selected joint's swing 1 limit, as it is now — the pane builds it again on a profile change */
    private static NumberConfigurator swingRow(TestContext ctx) {
        return (NumberConfigurator)
                ctx.el("#es_physics_constraintprofile_swing1Limit").element();
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> profileSelector(TestContext ctx) {
        return (SelectorConfigurator<String>)
                ctx.el("#es_physics_profile_constraint_current").element();
    }

    /** Scrolls the nearest scroller holding {@code element} so it shows. */
    private static void scrollTo(UIElement element) {
        for (UIElement at = element.getParent(); at != null; at = at.getParent()) {
            if (at instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView scroller
                    && scroller.scrollToChild(element)) {
                return;
            }
        }
    }

    /** The Tools pane's Shape Type: what Add Bodies and Generate fit. */
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<GeneratorSettings.ShapeType> shapeType(TestContext ctx) {
        return (SelectorConfigurator<GeneratorSettings.ShapeType>)
                ctx.el("#es_physics_generatorsettings_shapeType").element();
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> groupRow(TestContext ctx) {
        return (SelectorConfigurator<String>)
                ctx.el("#es_physics_body_collision_group").element();
    }

    private static Vector3f worldCenter(TestContext ctx, PhysicsSelection.Shape key) {
        return world(ctx, key.bone()).transformPosition(new Vector3f(shape(ctx, key).center));
    }

    /** A point on the gizmo's X arrow as it stood when the drag began, so a drag does not chase what it moves. */
    private static float[] xArrow(TestContext ctx, float length) {
        float scale = ctx.get(SCALE);
        return project(ctx, new Vector3f(ctx.<Vector3f>get(WORLD)).add(length * scale, 0, 0));
    }

    /** The tapered capsule the knee was given. */
    private static PhysicsShape knee(TestContext ctx) {
        return asset(ctx).body("Knee_L").shapes.getFirst();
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
        return new float[] {from[0] + dx / length * pixels, from[1] + dy / length * pixels};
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
        return new float[] {
            scene.getContentX() + (x * 0.5f + 0.5f) * width, scene.getContentY() + (0.5f - y * 0.5f) * height
        };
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
