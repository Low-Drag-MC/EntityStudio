package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.FollowCameraGizmo;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.math.Ray;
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
@LDLRegisterClient(name = "es_component_gizmo", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ComponentGizmoScenario implements UIScenario {

    private static final String WITH_CAMERA = "es.gizmo_with_camera";
    private static final String WITHOUT = "es.gizmo_without";

    /** Pushed off the origin so the frustum is not drawn inside whatever the root holds. */
    private static final float ASIDE = 1.5f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "camera").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("two objects, one of them carrying a camera", ctx -> {
            // ⚠️ Both switches on entry: they are editor preferences, so a run would otherwise start
            // on whatever the last one left behind and the defaults below would be testing a leftover
            ComponentGizmos.setShown(FollowCameraGizmo.KIND, true);
            ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, false);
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
                var shape = ComponentGizmos.pickShape(ctx.get(WITH_CAMERA), true);
                ctx.log("pick shape bounds = " + (shape.isEmpty() ? "empty" : shape.bounds()));
                return !shape.isEmpty();
            });
            // ⚠️ And the control. Without it "everything has a pick shape" would pass just as well,
            // which is what a registry that answered for every type would do.
            g.check("and an object with no such component has none", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITHOUT), true).isEmpty());
            // ⚠️ The other control, and the new rule: the SAME object, not selected, has nothing to
            // click. Without this the check above passes under "draw everything always", which is
            // what this used to do.
            g.check("and it has none while it is not the selected object", ctx ->
                    ComponentGizmos.pickShape(ctx.get(WITH_CAMERA), false).isEmpty());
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
                        && !ComponentGizmos.pickShape(ctx.get(WITH_CAMERA), true).isEmpty();
            });
            g.screenshot("91_camera_gizmo_moved");
        });

        // ⚠️⚠️ THE assertion for picking, and the reason the shape is moved into scene space at
        // all: a ray fired at the object's pivot has to select it. Driven through the proxy's own
        // ISceneInteractable rather than through a synthetic mouse click, because aiming a real
        // click needs the scene camera's projection — which is what LDLib2's own picking already
        // tested. What is ours is that the shape is in the right SPACE: built in the component's
        // local frame and moved by the object's transform, which is exactly what a ray at the
        // object's world position proves and a ray at the origin would not.
        s.group("clicking the frustum selects its object", g -> {
            g.step("select something else first, so the check cannot pass by accident", ctx ->
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(WITHOUT)));
            // ⚠️ …which, by the default rule, also takes the frustum off screen — so the click below
            // would hit nothing. That is the point of the switch and it is asserted first, through
            // the very same path: the proxy, not the registry.
            g.settleMs(300).check("while Show All is off, a ray at it consumes nothing", ctx -> {
                ESObject target = ctx.get(WITH_CAMERA);
                var at = lens(target);
                Ray ray = new Ray(new Vector3f(at.x, at.y + 8f, at.z),
                        new Vector3f(at.x, at.y - 8f, at.z));
                var proxy = EsUiTest.editor(ctx).sceneView.adapter.proxyFor(target);
                ctx.require("the object has a proxy in the scene", proxy != null);
                return !proxy.onMouseClick(ray);
            });
            g.step("ask for every camera, the way the Gizmos menu does", ctx ->
                    ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, true));
            g.settleMs(300).check("a ray at the camera's lens selects the camera's object", ctx -> {
                ESObject target = ctx.get(WITH_CAMERA);
                // ⚠️ the lens, where the gizmo is drawn — an arm's length behind the eyes the object
                // offsets, not the object itself (CameraPreviewScenario checks the object misses)
                var at = lens(target);
                // straight down onto the lens, from well above it
                Ray ray = new Ray(new Vector3f(at.x, at.y + 8f, at.z),
                        new Vector3f(at.x, at.y - 8f, at.z));
                var proxy = EsUiTest.editor(ctx).sceneView.adapter.proxyFor(target);
                ctx.require("the object has a proxy in the scene", proxy != null);
                boolean consumed = proxy.onMouseClick(ray);
                ctx.log("consumed = " + consumed + ", selected = "
                        + EsUiTest.editor(ctx).selectedObject());
                return consumed && EsUiTest.editor(ctx).selectedObject() == target;
            });
            // ⚠️ And the control: a ray nowhere near it must not consume the click, or "everything
            // selects everything" would pass the check above just as well.
            g.check("and a ray that misses it does not", ctx -> {
                ESObject target = ctx.get(WITH_CAMERA);
                Ray away = new Ray(new Vector3f(40f, 8f, 40f), new Vector3f(40f, -8f, 40f));
                return !EsUiTest.editor(ctx).sceneView.adapter.proxyFor(target).onMouseClick(away);
            });
        });

        s.teardown("close the editor", ctx -> {
            // the preference is the editor's, not this run's — leaving it on would change what the
            // next scenario's default means
            ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, false);
            ctx.mc().setScreen(null);
        });
    }

    /** Where the camera on {@code object} is drawn, in the scene. */
    private static Vector3f lens(ESObject object) {
        return object.getComponent(FollowCameraComponent.class)
                .restingView(true, new CameraView()).position;
    }
}
