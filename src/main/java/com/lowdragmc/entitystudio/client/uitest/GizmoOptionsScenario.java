package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.prefab.ColliderGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.FollowCameraGizmo;
import com.lowdragmc.entitystudio.gui.editor.view.GizmoOptions;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

/**
 * <b>The viewport's Gizmos menu</b>: what it lists, that a click ticks an entry without closing it,
 * and that a switched-off kind stops being drawn <i>and</i> stops being clickable.
 *
 * <h2>⚠️ What a weaker version of this would have proved</h2>
 *
 * <p>That the button exists. A button with an empty handler passes that, and so does a menu built
 * from a hard-coded list that no longer matches the registry. So every check here goes through the
 * real control and then reads the consequence somewhere else: the entries come from
 * {@link ComponentGizmos#kinds()}, the click goes through the actual menu row, and what is asserted
 * afterwards is the <b>pick shape</b> — which is the thing the viewport uses, not a flag this test
 * just wrote.
 */
@LDLRegisterClient(name = "es_gizmo_options", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GizmoOptionsScenario implements UIScenario {

    private static final String WITH_COLLIDER = "es.gizmo_collider_object";
    private static final String BUTTON = "#" + GizmoOptions.BUTTON_ID;
    private static final String BOX_PIXELS = "es.gizmo_box_pixels";
    private static final String SPHERE_PIXELS = "es.gizmo_sphere_pixels";
    private static final String CAPSULE_PIXELS = "es.gizmo_capsule_pixels";

    /** {@code ColliderGizmo.SELECTED} — the object under test is the selected one throughout. */
    private static final int IDLE_OR_SELECTED = 0xFFC83C;
    /** {@code ColliderGizmo.IDLE} — the colour an unselected volume is drawn in under Show All. */
    private static final int IDLE = 0x56C271;

    /** The 3D viewport alone — the panel around it is full of near-white UI a colour count would eat. */
    private static com.lowdragmc.lowdraglib2.gui.ui.UIElement scenePanel(
            com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.sceneEditor.scene;
    }

    /**
     * Switches the collider's shape and measures what gets drawn.
     *
     * <p>⚠️ The shape is changed on the live component rather than by building a second object, so
     * the camera, the light and the panel are identical between the three measurements — which is
     * what makes comparing their pixel counts mean anything at all.
     */
    private static void shape(ScenarioBuilder s, String what, EsShape.Kind kind, String key,
                              String shot) {
        s.step("make it " + what, ctx -> {
            ColliderComponent collider = ctx.<ESObject>get(WITH_COLLIDER)
                    .getComponent(ColliderComponent.class);
            collider.shape().kind = kind;
            collider.shape().radius = 0.5f;
            collider.shape().halfHeight = 0.7f;
        }).settleMs(500);
        s.group(what + " is drawn", g -> {
            g.check("its outline is on screen", ctx -> {
                int drawn = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                ctx.put(key, drawn);
                ctx.log(what + " outline pixels = " + drawn);
                return drawn > 20;
            });
            g.screenshot(shot);
        });
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "collision").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("an object carrying a collider", ctx -> {
            // ⚠️ On every entry, because a scenario that left this off would leave the editor's
            // preference at whatever the last run set — and the first assertion below would then be
            // testing a leftover rather than the default
            ComponentGizmos.setShown(ColliderGizmo.KIND, true);
            ComponentGizmos.setShowAll(ColliderGizmo.KIND, false);
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);

            ESObject volume = new ESObject("HurtBox");
            volume.transform().localPosition(0f, 1f, 0f);
            ESComponent collider = ESComponents.create(ColliderComponent.TYPE);
            ctx.require("the collider component type is registered", collider != null);
            volume.addComponent(collider);
            root.addChild(volume);
            ctx.put(WITH_COLLIDER, volume);

            EsUiTest.editor(ctx).onObjectSelected(volume);
        }).settleMs(500);

        s.group("a collider draws itself and can be clicked", g -> {
            g.check("the collider's object has a pick shape", ctx -> {
                var shape = ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), true);
                ctx.log("pick shape = " + (shape.isEmpty() ? "empty" : shape.bounds()));
                return !shape.isEmpty();
            });
            g.check("and the outline is on screen", ctx -> {
                int drawn = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                ctx.put(BOX_PIXELS, drawn);
                ctx.log("box outline pixels = " + drawn);
                return drawn > 20;
            });
            g.screenshot("10_collider_gizmo");
        });

        // ⚠️⚠️ The three shapes are three different pieces of hand-written geometry, and only the
        // box was ever drawn above. A sphere is three great circles and a capsule is two rings, four
        // sides and four cap arcs — none of which any other check in this project reaches. Asserted
        // by pixels because the failure mode is "the maths is wrong and it draws a smear", which a
        // count of line segments would happily report as fine.
        shape(s, "a sphere", EsShape.Kind.SPHERE, SPHERE_PIXELS, "14_sphere");
        shape(s, "a capsule", EsShape.Kind.CAPSULE, CAPSULE_PIXELS, "15_capsule");

        s.group("each shape draws its own outline", g -> {
            g.check("a sphere draws more than a small box", ctx ->
                    ctx.<Integer>get(SPHERE_PIXELS) > ctx.<Integer>get(BOX_PIXELS));
            // the capsule is 1.4 blocks of straight section plus two caps against a 0.5 sphere:
            // if the caps or the sides were missing it would not be the biggest of the three
            g.check("and a capsule more than the sphere", ctx -> {
                ctx.log("box=" + ctx.get(BOX_PIXELS) + " sphere=" + ctx.get(SPHERE_PIXELS)
                        + " capsule=" + ctx.get(CAPSULE_PIXELS));
                return ctx.<Integer>get(CAPSULE_PIXELS) > ctx.<Integer>get(SPHERE_PIXELS);
            });
        });

        // ⚠️ The list is the registry, and this is what catches a kind that was registered without
        // a name or a menu that was built before the registration ran — both of which look like an
        // empty dropdown and nothing else.
        // ⚠️⚠️ X-ray, and measured against real opaque geometry: the viewport's own checkerboard is a
        // slab of concrete at y = -1 (PreviewSceneView), so a small sphere at y = -0.5 is entirely
        // INSIDE it. Depth-tested, that is zero pixels — which is exactly what a collider outline
        // used to be whenever it was doing its job, since a volume lives inside the body it wraps.
        s.group("an outline buried in solid geometry is still drawn", g -> {
            g.step("sink a small sphere into the floor", ctx -> {
                ESObject volume = ctx.get(WITH_COLLIDER);
                ColliderComponent collider = volume.getComponent(ColliderComponent.class);
                collider.shape().kind = EsShape.Kind.SPHERE;
                collider.shape().radius = 0.3f;
                volume.transform().localPosition(0f, -0.5f, 0f);
            }).settleMs(500);
            g.check("it is on screen through the concrete", ctx -> {
                int drawn = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                ctx.log("px with the volume buried in the floor = " + drawn);
                return drawn > 20;
            });
            g.screenshot("20_through_the_floor");
            g.step("put it back above ground", ctx -> {
                ESObject volume = ctx.get(WITH_COLLIDER);
                ColliderComponent collider = volume.getComponent(ColliderComponent.class);
                collider.shape().kind = EsShape.Kind.CAPSULE;
                collider.shape().radius = 0.5f;
                volume.transform().localPosition(0f, 1f, 0f);
            }).settleMs(500);
        });

        // ⚠️⚠️ The default, and the thing this whole rule exists for: deselect the object and its
        // outline goes with it. Asserted by PIXELS and not by the flag — "does the viewport still
        // draw it" is the question, and a rule that only changed a preference would pass a flag
        // check perfectly.
        s.group("an unselected volume is not drawn and not clickable", g -> {
            g.step("select the root instead", ctx ->
                            EsUiTest.editor(ctx).onObjectSelected(EsUiTest.editor(ctx).prefabRoot()))
                    .settleMs(500);
            g.check("no outline of either colour is left", ctx -> {
                int selected = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                int idle = EsUiTest.countPixels(scenePanel(ctx), IDLE, 20);
                ctx.log("selected-colour px = " + selected + ", idle-colour px = " + idle);
                return selected < 20 && idle < 20;
            });
            g.check("and the object has nothing to click on", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), false).isEmpty());
            g.screenshot("16_unselected_nothing");
        });

        // ⚠️ The list is the registry, and this is what catches a kind that was registered without
        // a name or a menu that was built before the registration ran — both of which look like an
        // empty dropdown and nothing else.
        EsUiTest.openViewOptions(s, "open the Gizmos menu", BUTTON);
        s.group("it lists every registered kind", g -> {
            g.check("Colliders and Cameras are both offered", ctx -> {
                var said = EsUiTest.menuBranches(ctx);
                ctx.log("gizmo menu says " + said);
                return said.stream().anyMatch(e -> e.contains("Colliders"))
                        && said.stream().anyMatch(e -> e.contains("Cameras"));
            });
            g.check("and the registry agrees", ctx -> {
                ctx.log("kinds = " + ComponentGizmos.kinds());
                return ComponentGizmos.kinds().contains(ColliderGizmo.KIND)
                        && ComponentGizmos.kinds().contains(FollowCameraGizmo.KIND);
            });
            g.screenshot("11_gizmo_menu_open");
        });

        EsUiTest.hoverMenuBranch(s, "open the Colliders submenu", "Colliders");
        s.group("a kind asks two questions, not one", g -> {
            g.settleMs(300).check("Visible and Show All are both offered", ctx -> {
                var said = EsUiTest.menuLeaves(ctx);
                ctx.log("submenu says " + said);
                return said.stream().anyMatch(e -> e.contains("Visible"))
                        && said.stream().anyMatch(e -> e.contains("Show All"));
            });
            g.screenshot("17_collider_submenu");
        });

        // ⚠️⚠️ The whole point of the menu form: a click ticks the entry and LEAVES IT OPEN, so
        // several can be set in one go. Asserted by clicking one and then finding the entries still
        // there — a menu that closed on click would have none.
        EsUiTest.clickMenuLeaf(s, "ask for every collider", "Show All");
        s.group("Show All brings the unselected one back", g -> {
            g.settleMs(500).check("the preference took", ctx ->
                    ComponentGizmos.showAll(ColliderGizmo.KIND));
            g.check("and the outline is on screen again, in the idle colour", ctx -> {
                int idle = EsUiTest.countPixels(scenePanel(ctx), IDLE, 20);
                ctx.log("idle-colour px = " + idle);
                return idle > 20;
            });
            g.check("and it is clickable again", ctx ->
                    !ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), false).isEmpty());
            g.check("the menu is still open", ctx -> {
                var said = EsUiTest.menuLeaves(ctx);
                ctx.log("still says " + said);
                return said.stream().anyMatch(e -> e.contains("Show All"));
            });
            g.screenshot("18_show_all");
        });

        EsUiTest.clickMenuLeaf(s, "turn Colliders off entirely", "Visible");
        s.group("Visible off beats Show All", g -> {
            g.settleMs(500).check("colliders are off", ctx ->
                    !ComponentGizmos.shown(ColliderGizmo.KIND));
            // ⚠️ The consequence, not the flag. A hidden gizmo must stop being clickable too, or the
            // viewport answers a click with something the author cannot see.
            g.check("and a hidden collider is not clickable either", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), true).isEmpty());
            g.check("nor drawn, Show All or not", ctx -> {
                int idle = EsUiTest.countPixels(scenePanel(ctx), IDLE, 20);
                ctx.log("idle-colour px = " + idle + ", showAll = "
                        + ComponentGizmos.showAll(ColliderGizmo.KIND));
                return idle < 20 && ComponentGizmos.showAll(ColliderGizmo.KIND);
            });
            // ...while the other kind is untouched, which a switch that turned everything off
            // would fail
            g.check("cameras are still on", ctx -> ComponentGizmos.shown(FollowCameraGizmo.KIND));
            g.screenshot("12_colliders_off");
        });

        EsUiTest.closeViewOptions(s, "click away", BUTTON);
        s.group("clicking outside closes it", g ->
                g.settleMs(300).check("the menu is gone", ctx ->
                        EsUiTest.menuBranches(ctx).stream().noneMatch(e -> e.contains("Colliders"))));

        // and back on, so the preference this scenario changed does not outlive it
        EsUiTest.openViewOptions(s, "reopen", BUTTON);
        EsUiTest.hoverMenuBranch(s, "open the Colliders submenu again", "Colliders");
        EsUiTest.clickMenuLeaf(s, "turn Colliders back on", "Visible");
        s.group("and it comes back", g -> {
            g.settleMs(300).check("colliders are on again", ctx ->
                    ComponentGizmos.shown(ColliderGizmo.KIND));
            g.check("and clickable again", ctx ->
                    !ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), true).isEmpty());
            g.screenshot("13_colliders_back");
        });
        EsUiTest.closeViewOptions(s, "put the menu away", BUTTON);

        // ⚠️⚠️ Switching the COMPONENT off, which is a different question from switching the KIND
        // off and used to be answered wrong: the outline stayed on screen for a volume that had
        // stopped existing as far as every query was concerned.
        s.group("a disabled component draws nothing", g -> {
            g.step("select it again and switch the collider off", ctx -> {
                EsUiTest.editor(ctx).onObjectSelected(ctx.<ESObject>get(WITH_COLLIDER));
                ctx.<ESObject>get(WITH_COLLIDER)
                        .getComponent(ColliderComponent.class).setEnabled(false);
            }).settleMs(500);
            g.check("no outline is left", ctx -> {
                int drawn = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                ctx.log("selected-colour px with the component off = " + drawn);
                return drawn < 20;
            });
            g.check("and nothing to click on", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER), true).isEmpty());
            g.step("switch it back on", ctx -> ctx.<ESObject>get(WITH_COLLIDER)
                    .getComponent(ColliderComponent.class).setEnabled(true)).settleMs(500);
            g.check("and it returns", ctx -> {
                int drawn = EsUiTest.countPixels(scenePanel(ctx), IDLE_OR_SELECTED, 20);
                ctx.log("selected-colour px with it back on = " + drawn);
                return drawn > 20;
            });
            g.screenshot("19_component_disabled");
        });

        s.teardown("leave the preferences as they were", ctx ->
                ComponentGizmos.setShowAll(ColliderGizmo.KIND, false));
    }
}
