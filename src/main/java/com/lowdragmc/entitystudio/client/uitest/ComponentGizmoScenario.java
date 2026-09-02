package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.joml.Vector3f;

/**
 * <b>A component with nothing to look at can still be seen and grabbed in the viewport.</b>
 *
 * <p>{@code IComponentGizmo} is the editor's half of the split that {@code IComponentDrawer} starts:
 * that one says how a component looks <i>in the game</i>, this says how it looks <i>to the author</i>
 * and what a click on it hits. A follow camera is its first user and the reason it exists — before
 * it, adding one gave you an object you could drag with nothing on screen to drag.
 *
 * <h2>⚠️ What this proves and what it does not</h2>
 *
 * <p>{@code FollowCameraGizmoTest} owns the numbers — that the cone is the field of view, that the
 * arm runs backwards. Those are arithmetic and need no window.
 *
 * <p>What only a real client can say is that any of it is <b>reached</b>: that the registry was
 * populated during client setup, that a camera on a live object resolves to a gizmo, and that the
 * object it is on is clickable in the scene when it would otherwise have no geometry at all. That is
 * what is asserted here.
 *
 * <p>⚠️ It does not assert pixels. The screenshot is for a human; a scenario that claimed to check
 * the drawing would be checking that a line buffer was handed some vertices, which the unit test
 * already covers better.
 */
@LDLRegisterClient(name = "es_component_gizmo", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ComponentGizmoScenario implements UIScenario {

    private static final String WITH_CAMERA = "es.gizmo_with_camera";
    private static final String WITHOUT = "es.gizmo_without";

    /** Pushed off the origin so the frustum is not drawn inside whatever the root holds. */
    private static final float ASIDE = 1.5f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "camera").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("two objects, one of them carrying a camera", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);

            ESObject bare = new ESObject("NoGizmo");
            root.addChild(bare);
            ctx.put(WITHOUT, bare);

            ESObject withCamera = new ESObject("CameraHere");
            withCamera.transform().localPosition(ASIDE, ASIDE, 0f);
            ESComponent camera = ESComponents.create(FollowCameraComponent.TYPE);
            ctx.require("the camera component type is registered", camera != null);
            withCamera.addComponent(camera);
            root.addChild(withCamera);
            ctx.put(WITH_CAMERA, withCamera);

            EsUiTest.editor(ctx).onObjectSelected(withCamera);
        }).settleMs(500);

        // ⚠️ THE assertion, and the one that fails if ESEditorGizmos is never called: the registry
        // is populated at client setup, from the editor layer, because client/prefab may not name
        // anything under gui. A gizmo registered nowhere leaves this empty and draws nothing, with
        // no error anywhere — the same silent shape an unregistered drawer has.
        s.group("a camera gives its object something to click on", g -> {
            g.check("the camera's object has a pick shape", ctx -> {
                var shape = ComponentGizmos.pickShape(ctx.get(WITH_CAMERA));
                ctx.log("pick shape bounds = " + (shape.isEmpty() ? "empty" : shape.bounds()));
                return !shape.isEmpty();
            });
            // ⚠️ And the control. Without it "everything has a pick shape" would pass just as well,
            // which is what a registry that answered for every type would do.
            g.check("and an object with no such component has none", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITHOUT)).isEmpty());
            g.screenshot("90_camera_gizmo");
        });

        // ⚠️ Moving the object moves the drawing, because the gizmo is drawn from the object's own
        // transform rather than from the tree root — the same thing the camera's pivot does at
        // runtime, and the reason dragging the object in the viewport means anything.
        s.group("the drawing follows the object it is on", g -> {
            g.step("drag the object across", ctx ->
                    ctx.<ESObject>get(WITH_CAMERA).transform()
                            .localPosition(new Vector3f(-ASIDE, ASIDE, 0f)));
            g.settleMs(400).check("the object moved and the gizmo is still its own", ctx -> {
                var moved = ctx.<ESObject>get(WITH_CAMERA).transform().localPosition();
                ctx.log("object now at " + moved);
                return Math.abs(moved.x + ASIDE) < 1e-4f
                        && !ComponentGizmos.pickShape(ctx.get(WITH_CAMERA)).isEmpty();
            });
            g.screenshot("91_camera_gizmo_moved");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }
}
