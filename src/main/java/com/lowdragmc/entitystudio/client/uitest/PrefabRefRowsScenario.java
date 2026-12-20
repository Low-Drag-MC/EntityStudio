package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import com.lowdragmc.lowdraglib2.uitest.target.Texts;
import java.io.File;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Object and component reference rows, as an author sets them</b>: the barrel with a lid's hinge — its Component 1
 * picked from the prefab's tree (only the objects with a rigid body under them offered, a search keeping the tree, None
 * clearing it), a Hierarchy row dropped on it (the object's rigid body taken, an object with none refused), a figure's
 * pose source dropped on it bringing the bone row (its physics asset's bones to choose from, gone with a rigid body
 * again), and the jump button selecting the lid with its rigid body open in the Inspector; the figure's rows of its
 * bodies in the level (Collision Preset and the like) shown only while it has a physics asset; then a row taking any
 * component, the lid dropped on it, which asks which of its two.
 */
@LDLRegisterClient(
        name = "es_prefab_ref_rows",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabRefRowsScenario implements UIScenario {

    private static final String PREFAB = "es.prefab_ref_rows.prefab";
    private static final String PHYSICS = "es.prefab_ref_rows.physics";
    private static final String ROOT = "RefRows";
    private static final String SLOT = "#es_ref_slot";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("write the barrel with a lid, and a figure by it whose bodies a physics asset gives", ctx -> {
            var physics = EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE);
            ctx.require("a physics asset folder to write in", physics != null);
            IResourcePath path = physics.createSubPath("uitest_prefab_ref_rows_figure");
            GeneratorSettings settings = new GeneratorSettings();
            settings.minBoneSize = 0.05f;
            PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
            physics.addResource(path, PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings));
            ctx.put(PHYSICS, path);
            ESObject root = PhysicsAssetExample.lidCrate(ROOT);
            ESObject figure = new ESObject("Figure");
            AnimationComponent rig = figure.addComponent(new AnimationComponent());
            rig.setPhysicsAssetRef(AssetRef.of(path.getPathWithType()));
            root.addChild(figure);
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_prefab_ref_rows", root));
        });
        s.step("open the prefab", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // the project open asks whether to save it first — "no", answered when it is asked, however late it comes
        s.step("not saving the open project, until the prefab is in", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            if (object(ctx, "Hinge") == null) {
                ctx.repeat("the prefab to come in");
            }
        });
        s.waitUntil(
                "the prefab in the editor",
                ctx -> object(ctx, "Hinge") != null
                        && ctx.query().type(Dialog.class).count() == 0);
        showComponent(s, "Hinge", PhysicsConstraintComponent.TYPE);
        s.check("Component 1 is the lid's rigid body", ctx -> end1(ctx) == body(ctx, "Lid"));
        s.screenshot("prefab_ref_rows_00_rows");

        s.group("picked from the prefab's tree", g -> {
            EsUiTest.clickPoint(g, "open Component 1's picker", slot(0));
            g.awaitElement("#es_ref_search")
                    .check(
                            "None, the two rigid bodies and the figure's pose source are offered",
                            ctx -> ctx.exists("#es_ref_pick_none")
                                    && ctx.exists("#es_ref_pick_refrows_rigid_body")
                                    && ctx.exists("#es_ref_pick_lid_rigid_body")
                                    && ctx.exists("#es_ref_pick_figure_animation"))
                    .check(
                            "nothing with neither under it is",
                            ctx -> !ctx.exists("#es_ref_pick_barrel") && !ctx.exists("#es_ref_pick_hinge"))
                    .screenshot("prefab_ref_rows_01_picker")
                    .typeInto("#es_ref_search", "refrows")
                    .waitUntil(
                            "the search keeps the barrel's body, and not the lid's",
                            ctx -> ctx.exists("#es_ref_found_refrows_rigid_body")
                                    && !ctx.exists("#es_ref_found_lid_rigid_body"));
            EsUiTest.doubleClick(g, "choose it", EsUiTest.at("#es_ref_found_refrows_rigid_body"));
            g.waitUntil("Component 1 is the barrel's rigid body", ctx -> end1(ctx) == body(ctx, ROOT));
            EsUiTest.clickPoint(g, "open the picker again", slot(0));
            g.awaitElement("#es_ref_pick_none");
            EsUiTest.doubleClick(g, "choose None", EsUiTest.at("#es_ref_pick_none"));
            g.waitUntil("Component 1 is cleared", ctx -> end1(ctx) == null);
        });

        s.group("a Hierarchy row dropped on it", g -> {
            EsUiTest.drag(g, "drop the lid's row on Component 1", EsUiTest.at("#es_hier_Lid"), slot(0));
            g.waitUntil("Component 1 is the lid's rigid body, its one", ctx -> end1(ctx) == body(ctx, "Lid"));
            EsUiTest.drag(g, "drop the barrel model's row on it", EsUiTest.at("#es_hier_Barrel"), slot(0));
            g.settleMs(300).check("refused: it has no rigid body", ctx -> end1(ctx) == body(ctx, "Lid"));
        });

        s.group("a pose source and its bone", g -> {
            g.check("no bone row for a rigid body", ctx -> !boneRow(ctx).isDisplayed());
            EsUiTest.drag(g, "drop the figure's row on Component 1", EsUiTest.at("#es_hier_Figure"), slot(0));
            g.waitUntil("Component 1 is the figure's pose source", ctx -> end1(ctx) == figure(ctx))
                    .waitUntil("and the bone row under it", ctx -> boneRow(ctx).isDisplayed())
                    .check("offering the root body and every bone its physics asset has a body for", ctx -> {
                        List<String> offered = boneRow(ctx).selector.getCandidates();
                        ctx.log("bones offered = " + offered);
                        return offered.getFirst().isEmpty()
                                && offered.containsAll(List.of("head", "rightArm", "leftLeg"));
                    });
            EsUiTest.clickPoint(g, "open the bone row", ctx -> centre(boneRow(ctx).selector));
            g.waitUntil("its list open", ctx -> boneRow(ctx).selector.isOpen() && candidate(ctx, "rightArm") != null)
                    .screenshot("prefab_ref_rows_03_bones");
            EsUiTest.clickPoint(g, "choose the right arm", ctx -> {
                UIElement arm = candidate(ctx, "rightArm");
                ctx.require("the right arm listed", arm != null);
                return centre(arm);
            });
            g.waitUntil("Constraint Bone 1 is the right arm", ctx -> "rightArm"
                            .equals(joint(ctx).getConstrainedComponents().boneName1()))
                    .waitUntil("its list closed", ctx -> !boneRow(ctx).selector.isOpen())
                    .screenshot("prefab_ref_rows_04_bone");
            EsUiTest.drag(g, "drop the lid's row on Component 1 again", EsUiTest.at("#es_hier_Lid"), slot(0));
            g.waitUntil(
                    "a rigid body again: its bone gone, its row hidden",
                    ctx -> end1(ctx) == body(ctx, "Lid")
                            && joint(ctx).getConstrainedComponents().boneName1().isEmpty()
                            && !boneRow(ctx).isDisplayed());
        });

        s.group("the jump button", g -> {
            EsUiTest.clickPoint(g, "press Component 1's jump button", ctx -> {
                List<UIElement> buttons = ctx.query().select("#es_ref_reveal").list().stream()
                        .map(ref -> ref.element())
                        .filter(UIElement::isDisplayed)
                        .toList();
                ctx.require("a jump button beside the set row", !buttons.isEmpty());
                return centre(buttons.getFirst());
            });
            g.waitUntil("the lid is selected, its rigid body open and in view", ctx -> {
                var editor = EsUiTest.editor(ctx);
                if (EsUiTest.prefab(ctx).selected() != object(ctx, "Lid")
                        || !(editor.inspectorView.inspector.getInspectedConfigurable()
                                instanceof ESObjectInspector shown)) {
                    return false;
                }
                var group = shown.groupOf(body(ctx, "Lid"));
                var port = editor.inspectorView.inspector.scrollerView.viewPort;
                return group != null
                        && !group.isCollapse()
                        && group.getSizeHeight() > 0
                        && group.getPositionY() >= port.getPositionY() - 0.5f
                        && group.getPositionY() < port.getPositionY() + port.getSizeHeight();
            });
            g.screenshot("prefab_ref_rows_02_jumped");
        });

        s.group("the figure's rows of its bodies in the level", g -> {
            showComponent(g, "Figure", "animation", BODY_ROW);
            g.waitUntil("⭐ with a physics asset, its bodies' rows are shown", ctx -> bodyRowsShown(ctx, true));
            g.step("its physics asset taken off", ctx -> figure(ctx).setPhysicsAssetRef(AssetRef.EMPTY))
                    .timeoutMs(2_000)
                    .waitUntil("⭐ with none, they are gone", ctx -> bodyRowsShown(ctx, false))
                    .check("the radial pushes stay: a Rigid Body node's bodies take them", ctx -> {
                        Configurator row = rowOf(ctx, "ignoreRadialImpulse");
                        return row != null && row.isDisplayed();
                    })
                    .screenshot("prefab_ref_rows_06_no_bodies")
                    .step("given back", ctx -> figure(ctx)
                            .setPhysicsAssetRef(
                                    AssetRef.of(ctx.<IResourcePath>get(PHYSICS).getPathWithType())))
                    .timeoutMs(2_000)
                    .waitUntil("⭐ and they are back", ctx -> bodyRowsShown(ctx, true));
        });

        // ⚠️ the rows of this prefab's components each take a kind an object holds one of — a rigid body, a pose source
        // —
        // so the row a script's component variable is drawn with, which takes any, is put in the Inspector here
        s.group("an object with two of what the row takes", g -> {
            ESComponentRef any = new ESComponentRef();
            g.step("a row taking any component in the Inspector, as a script's component variable is drawn", ctx -> {
                        ESObject root = EsUiTest.editor(ctx).prefabRoot();
                        EsUiTest.editor(ctx).inspectorView.inspect(new IConfigurable() {
                            @Override
                            public void buildConfigurator(ConfiguratorGroup father) {
                                father.addConfigurators(
                                        InspectorFields.componentRef("Any", () -> any, any::set, () -> root));
                            }
                        });
                    })
                    .awaitElement(SLOT);
            EsUiTest.drag(g, "drop the lid's row, a collider and a rigid body", EsUiTest.at("#es_hier_Lid"), slot(0));
            g.waitUntil("a menu asks which", ctx -> ctx.exists(".__menu_leaf-node__"));
            g.screenshot("prefab_ref_rows_05_which");
            EsUiTest.clickMenuLeaf(g, "pick the rigid body", "Rigid Body");
            g.waitUntil(
                    "the row holds the lid's rigid body",
                    ctx -> any.resolve(EsUiTest.editor(ctx).prefabRoot()) == body(ctx, "Lid"));
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab this wrote", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
        s.teardown("and the physics asset", ctx -> {
            IResourcePath path = ctx.get(PHYSICS);
            var physics = EsUiTest.fileProvider(PhysicsAssetResource.INSTANCE);
            if (path != null && physics != null && physics.hasResource(path)) {
                physics.removeResource(path);
            }
        });
    }

    /** Selects {@code name} and unfolds its component of {@code type} by its bar, as an author does. */
    private static void showComponent(ScenarioBuilder s, String name, String type) {
        showComponent(s, name, type, ctx -> ctx.exists(SLOT));
    }

    private static void showComponent(ScenarioBuilder s, String name, String type, Predicate<TestContext> open) {
        s.step("select " + name, ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, name)))
                .waitUntil(name + "'s " + type + " shown", ctx -> ctx.exists("#es_component_icon_" + type));
        // folded as it opens: its bar unfolds it (a settle waits after its own step)
        s.settleMs(400)
                .step("unfold it", ctx -> {
                    var bounds = ElementBounds.of(
                            ctx.el("#es_component_icon_" + type).element());
                    ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("its rows shown", open::test);
    }

    /** The rows a pose source has for the bodies its physics asset makes in the level, by the fields they edit. */
    private static final List<String> BODY_ROWS = List.of(
            "kinematicBonesUpdateType", "updateJointsFromAnimation", "collisionProfile", "canCharacterStepUpOn");

    private static final Predicate<TestContext> BODY_ROW = ctx -> rowOf(ctx, "physicsAsset") != null;

    /** The Inspector's row editing {@code field} of a pose source, wherever it is; null when there is none. */
    @Nullable
    private static Configurator rowOf(TestContext ctx, String field) {
        UIElement inspector = EsUiTest.editor(ctx).inspectorView.inspector;
        for (Configurator row : EsUiTest.descendantsOfType(inspector, Configurator.class)) {
            var source = row.getSourceField();
            if (source != null
                    && source.getDeclaringClass() == PoseSourceComponent.class
                    && source.getName().equals(field)) {
                return row;
            }
        }
        return null;
    }

    private static boolean bodyRowsShown(TestContext ctx, boolean expected) {
        for (String field : BODY_ROWS) {
            Configurator row = rowOf(ctx, field);
            if (row == null || row.isDisplayed() != expected) {
                ctx.log(field + (row == null ? " has no row" : expected ? " is hidden" : " is shown"));
                return false;
            }
        }
        return true;
    }

    private static Function<TestContext, float[]> slot(int index) {
        return ctx -> {
            var slots = ctx.query().select(SLOT).list();
            ctx.require("reference row " + index + " of " + slots.size(), slots.size() > index);
            return centre(slots.get(index).element());
        };
    }

    private static float[] centre(UIElement element) {
        var bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    @Nullable
    private static ESObject object(TestContext ctx, String name) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        return root == null ? null : name.equals(root.name()) ? root : root.findByName(name);
    }

    @Nullable
    private static RigidBodyComponent body(TestContext ctx, String name) {
        ESObject object = object(ctx, name);
        return object == null ? null : object.getComponent(RigidBodyComponent.class);
    }

    @Nullable
    private static PhysicsConstraintComponent joint(TestContext ctx) {
        ESObject hinge = object(ctx, "Hinge");
        return hinge == null ? null : hinge.getComponent(PhysicsConstraintComponent.class);
    }

    @Nullable
    private static ESComponent end1(TestContext ctx) {
        PhysicsConstraintComponent joint = joint(ctx);
        return joint == null ? null : joint.getConstrainedComponents().component1();
    }

    @Nullable
    private static AnimationComponent figure(TestContext ctx) {
        ESObject figure = object(ctx, "Figure");
        return figure == null ? null : figure.getComponent(AnimationComponent.class);
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> boneRow(TestContext ctx) {
        return ctx.el("#es_physics_constraint_bone1").as(SelectorConfigurator.class);
    }

    /** A bone in the bone row's open list, by its name. */
    @Nullable
    private static UIElement candidate(TestContext ctx, String bone) {
        return find(
                boneRow(ctx).selector.dialog, element -> element instanceof Label && bone.equals(Texts.of(element)));
    }

    @Nullable
    private static UIElement find(UIElement under, Predicate<UIElement> wanted) {
        for (UIElement child : under.getChildren()) {
            if (wanted.test(child)) {
                return child;
            }
            UIElement found = find(child, wanted);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
