package com.lowdragmc.entitystudio.client.uitest;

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
@LDLRegisterClient(name = "es_gizmo_options", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GizmoOptionsScenario implements UIScenario {

    private static final String WITH_COLLIDER = "es.gizmo_collider_object";
    private static final String BUTTON = "#" + GizmoOptions.BUTTON_ID;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "collision").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("an object carrying a collider", ctx -> {
            // ⚠️ On every entry, because a scenario that left this off would leave the editor's
            // preference at whatever the last run set — and the first assertion below would then be
            // testing a leftover rather than the default
            ComponentGizmos.setShown(ColliderGizmo.KIND, true);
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
                var shape = ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER));
                ctx.log("pick shape = " + (shape.isEmpty() ? "empty" : shape.bounds()));
                return !shape.isEmpty();
            });
            g.screenshot("10_collider_gizmo");
        });

        // ⚠️ The list is the registry, and this is what catches a kind that was registered without
        // a name or a menu that was built before the registration ran — both of which look like an
        // empty dropdown and nothing else.
        EsUiTest.openViewOptions(s, "open the Gizmos menu", BUTTON);
        s.group("it lists every registered kind", g -> {
            g.check("Colliders and Cameras are both offered", ctx -> {
                var said = EsUiTest.menuLeaves(ctx);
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

        // ⚠️⚠️ The whole point of the menu form: a click ticks the entry and LEAVES IT OPEN, so
        // several can be set in one go. Asserted by clicking one and then finding the entries still
        // there — a menu that closed on click would have none.
        EsUiTest.clickMenuLeaf(s, "turn Colliders off", "Colliders");
        s.group("the click took effect and the menu stayed open", g -> {
            g.settleMs(300).check("colliders are off", ctx ->
                    !ComponentGizmos.shown(ColliderGizmo.KIND));
            g.check("and the menu is still open", ctx -> {
                var said = EsUiTest.menuLeaves(ctx);
                ctx.log("still says " + said);
                return said.stream().anyMatch(e -> e.contains("Colliders"));
            });
            // ⚠️ The consequence, not the flag. A hidden gizmo must stop being clickable too, or the
            // viewport answers a click with something the author cannot see.
            g.check("and a hidden collider is not clickable either", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER)).isEmpty());
            // ...while the other kind is untouched, which a switch that turned everything off
            // would fail
            g.check("cameras are still on", ctx -> ComponentGizmos.shown(FollowCameraGizmo.KIND));
            g.screenshot("12_colliders_off");
        });

        EsUiTest.closeViewOptions(s, "click away", BUTTON);
        s.group("clicking outside closes it", g ->
                g.settleMs(300).check("the menu is gone", ctx ->
                        EsUiTest.menuLeaves(ctx).stream().noneMatch(e -> e.contains("Colliders"))));

        // and back on, so the preference this scenario changed does not outlive it
        EsUiTest.pickViewOption(s, "turn Colliders back on", BUTTON, "Colliders");
        s.group("and it comes back", g -> {
            g.settleMs(300).check("colliders are on again", ctx ->
                    ComponentGizmos.shown(ColliderGizmo.KIND));
            g.check("and clickable again", ctx ->
                    !ComponentGizmos.pickShape(ctx.get(WITH_COLLIDER)).isEmpty());
            g.screenshot("13_colliders_back");
        });
    }
}
