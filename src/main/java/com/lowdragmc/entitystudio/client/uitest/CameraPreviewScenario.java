package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.entitystudio.gui.editor.prefab.FollowCameraGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.FollowCameraOverlay;
import com.lowdragmc.entitystudio.gui.editor.view.OverlayOptions;
import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportOverlays;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Select a camera's object and see what it sees</b> — the viewport overlay framework with its
 * first overlay on it, and the camera gizmo drawn where that picture is taken from.
 *
 * <h2>What is asserted, and against what</h2>
 *
 * <p>Where the picture looks from is compared with {@code FollowCameraComponent.restingView} — the
 * view {@code es_camera} holds to the camera the game really draws. So "the preview is right" is two
 * checks in two scenarios, and neither is a picture compared with a picture.
 *
 * <p>Everything the overlay host decides — up on select, down on deselect, kept by a pin, let go by
 * the menu or a disabled component — is asserted through the host and pressed through the real
 * buttons and the real menu, because a framework that only a test calls into is not the one an
 * author uses.
 */
@LDLRegisterClient(name = "es_camera_preview", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CameraPreviewScenario implements UIScenario {

    private static final String RIG = "es.camera_preview_rig";
    private static final String OTHER = "es.camera_preview_other";
    private static final String CAMERA = "es.camera_preview_camera";
    private static final String HEIGHT = "es.camera_preview_height";
    private static final String BUTTON = "#" + OverlayOptions.BUTTON_ID;

    /** Off the origin, so a check that ignored the object's offset would look in the wrong place. */
    private static final float RIG_X = 0.5f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "camera").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("a camera on an object, and another object", ctx -> {
            // ⚠️ Preferences, so set on entry: a run must not start on what the last one left
            ComponentOverlays.setShown(FollowCameraOverlay.KIND, true);
            ComponentGizmos.setShown(FollowCameraGizmo.KIND, true);
            ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, false);
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);

            ESObject rig = new ESObject("CameraRig");
            rig.transform().localPosition(RIG_X, 0f, 0f);
            FollowCameraComponent camera = new FollowCameraComponent();
            camera.distance = 3f;
            camera.sideOffset = 0.5f;
            rig.addComponent(camera);
            root.addChild(rig);
            ESObject other = new ESObject("Other");
            root.addChild(other);
            ctx.put(RIG, rig);
            ctx.put(OTHER, other);
            ctx.put(CAMERA, rig.getComponent(FollowCameraComponent.class));

            EsUiTest.editor(ctx).onObjectSelected(rig);
        });

        // ⚠️⚠️ Every settle below hangs off the step that CAUSES the change, never off the check
        // that measures it: a settle runs after its own step, so `settleMs(n).check(...)` checks at
        // once and waits afterwards. The picture's camera is only set when the picture draws, which
        // is a frame after whatever changed it.
        s.group("selecting the camera's object brings up what it sees", g -> {
            g.timeoutMs(5_000).waitUntil("one overlay is up", ctx -> overlays(ctx).count() == 1);
            g.settleMs(300).step("let it draw", ctx -> { });
            g.check("it is the camera's preview, titled with its object", ctx -> {
                UIElement frame = frame(ctx);
                ctx.require("the camera's frame is up", frame != null);
                String said = EsUiTest.textOf(frame);
                ctx.log("frame says " + said);
                return said.contains("CameraRig") && preview(ctx) != null;
            });
            // ⭐ THE assertion: the picture is taken from where the game puts this camera
            g.check("it looks through the camera, from where the game puts it", ctx ->
                    looksThrough(ctx, true));
            // ⚠️ and the picture has the world in it, not only its own backdrop — measured on the
            // screen, because a preview whose camera is right and whose scene never draws passes
            // every other check here
            g.check("and it draws the scene", ctx -> {
                ScenePreview preview = preview(ctx);
                int[][] rows = EsUiTest.pixelRows(preview);
                int area = rows.length == 0 ? 0 : rows.length * rows[0].length;
                int backdrop = EsUiTest.countPixels(preview, FollowCameraOverlay.BACKDROP & 0xFFFFFF, 6);
                ctx.log(backdrop + " of " + area + " pixels are the backdrop");
                return area > 0 && backdrop < area * 0.9;
            });
            g.screenshot("10_camera_preview");
        });

        // ⭐⭐ The gizmo is drawn from the same view, so the thing to click is on the lens — and not
        // at the object any more, which is where it sat when it disagreed with the game.
        s.group("the gizmo is on the lens the picture looks through", g -> {
            g.settleMs(300).step("select something else, and ask for every camera's gizmo", ctx -> {
                EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER));
                ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, true);
            });
            g.check("a click on the lens selects the camera's object", ctx -> {
                Vector3f lens = camera(ctx).restingView(true, new CameraView()).position;
                boolean took = click(ctx, lens);
                ctx.log("lens at " + lens + ", consumed " + took + ", selected "
                        + EsUiTest.editor(ctx).selectedObject());
                return took && EsUiTest.editor(ctx).selectedObject() == ctx.get(RIG);
            });
            g.settleMs(300).step("select something else again", ctx ->
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER)));
            g.check("and a click on the object itself, where it used to be drawn, does not",
                    ctx -> !click(ctx, new Vector3f(RIG_X, 0f, 0f)));
            g.step("gizmos back to the selection only", ctx ->
                    ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, false));
        });

        s.group("selecting something else takes it down", g ->
                g.timeoutMs(5_000).waitUntil("no overlay is up", ctx -> overlays(ctx).count() == 0));

        // ⚠️ The picture is asked for every frame: an edit shows at once, which is what makes it
        // worth having while a camera is tuned
        s.group("it follows the component as it is edited", g -> {
            g.step("select the camera again", ctx -> EsUiTest.editor(ctx).onObjectSelected(ctx.get(RIG)));
            g.timeoutMs(5_000).waitUntil("it is back", ctx -> preview(ctx) != null);
            g.settleMs(300).step("pull the arm out to six", ctx -> camera(ctx).distance = 6f);
            g.check("the picture moved back with it", ctx -> looksThrough(ctx, true));
            g.screenshot("11_camera_preview_further");
        });

        s.group("first person looks from the eyes", g -> {
            g.settleMs(300).step("switch it to first person", ctx ->
                    EsUiTest.pressIn(ctx, frame(ctx), FollowCameraOverlay.PERSPECTIVE_ID));
            g.check("the picture is taken from the pivot", ctx -> looksThrough(ctx, false));
            g.screenshot("12_camera_preview_first_person");
            g.settleMs(300).step("and back", ctx ->
                    EsUiTest.pressIn(ctx, frame(ctx), FollowCameraOverlay.PERSPECTIVE_ID));
            g.check("third person again", ctx -> looksThrough(ctx, true));
        });

        // ⭐ Unreal's pin: watch the camera while the thing it looks at is selected and dragged
        s.group("a pinned preview outlives the selection", g -> {
            g.settleMs(200).step("pin it", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.PIN_ID));
            g.check("it says it is pinned", ctx ->
                    overlays(ctx).isPinned(camera(ctx), FollowCameraOverlay.KIND));
            g.settleMs(400).step("select something else", ctx ->
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER)));
            g.check("and it is still up", ctx -> overlays(ctx).count() == 1 && preview(ctx) != null);
            g.step("unpin it", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.PIN_ID));
            g.timeoutMs(5_000).waitUntil("and now it goes", ctx -> overlays(ctx).count() == 0);
        });

        // ⚠️ A component switched off has nothing to show, pinned or selected
        s.group("a disabled camera shows nothing", g -> {
            g.settleMs(400).step("select it and switch the camera off", ctx -> {
                EsUiTest.editor(ctx).onObjectSelected(ctx.get(RIG));
                camera(ctx).setEnabled(false);
            });
            g.check("no overlay comes up", ctx -> overlays(ctx).count() == 0);
            g.step("switch it back on", ctx -> camera(ctx).setEnabled(true));
            g.timeoutMs(5_000).waitUntil("and it does", ctx -> overlays(ctx).count() == 1);
        });

        // ⚠️ The menu is the registry: its entry is there because the overlay was registered, and
        // its switches are the preference the host reads — pressed here through the real rows
        EsUiTest.openViewOptions(s, "open the Overlays menu", BUTTON);
        EsUiTest.hoverMenuBranch(s, "open the Camera Preview entry", "Camera Preview");
        // ⚠️ Small against Large rather than Medium against Large: the picture also has to fit the
        // pane, and in a pane docked narrow the two bigger sizes can both be the pane's width
        EsUiTest.clickMenuLeaf(s, "make it small", "Small");
        s.settleMs(400).step("let it take the size", ctx -> { });
        s.step("remember how tall the picture is", ctx -> ctx.put(HEIGHT, preview(ctx).getSizeHeight()));
        EsUiTest.clickMenuLeaf(s, "make it large", "Large");
        s.settleMs(400).step("let it take that one", ctx -> { });
        s.group("the size is Unreal's Camera Preview Size", g ->
                g.check("the picture grew", ctx -> {
                    float before = ctx.get(HEIGHT);
                    float after = preview(ctx).getSizeHeight();
                    ctx.log("height " + before + " -> " + after);
                    return after > before * 1.3f;
                }));
        EsUiTest.clickMenuLeaf(s, "back to medium", "Medium");
        EsUiTest.clickMenuLeaf(s, "switch camera previews off", "Visible");
        s.group("switched off in the menu, it is taken down", g -> {
            g.check("the preference took", ctx -> !ComponentOverlays.shown(FollowCameraOverlay.KIND));
            g.timeoutMs(5_000).waitUntil("and the preview goes", ctx -> overlays(ctx).count() == 0);
        });
        EsUiTest.clickMenuLeaf(s, "and back on", "Visible");
        s.group("and back on, it returns", g ->
                g.timeoutMs(5_000).waitUntil("the preview is back", ctx -> overlays(ctx).count() == 1));
        EsUiTest.closeViewOptions(s, "put the menu away", BUTTON);

        s.teardown("leave the preferences as they were", ctx -> {
            ComponentOverlays.setShown(FollowCameraOverlay.KIND, true);
            ComponentGizmos.setShowAll(FollowCameraGizmo.KIND, false);
            ctx.mc().setScreen(null);
        });
    }

    private static ViewportOverlays overlays(TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.overlays;
    }

    private static FollowCameraComponent camera(TestContext ctx) {
        return ctx.get(CAMERA);
    }

    @Nullable
    private static UIElement frame(TestContext ctx) {
        return overlays(ctx).frameOf(camera(ctx), FollowCameraOverlay.KIND);
    }

    @Nullable
    private static ScenePreview preview(TestContext ctx) {
        UIElement frame = frame(ctx);
        if (frame == null) {
            return null;
        }
        var found = EsUiTest.descendantsWithIdPrefix(frame, FollowCameraOverlay.PREVIEW_ID);
        return found.isEmpty() ? null : (ScenePreview) found.get(0);
    }

    /** Whether the picture's renderer is looking from and along the camera's resting view. */
    private static boolean looksThrough(TestContext ctx, boolean thirdPerson) {
        ScenePreview preview = preview(ctx);
        ctx.require("the preview is up", preview != null && preview.getRenderer() != null);
        CameraView want = camera(ctx).restingView(thirdPerson, new CameraView());
        var renderer = preview.getRenderer();
        Vector3f eye = new Vector3f(renderer.getEyePos());
        Vector3f look = new Vector3f(renderer.getLookAt()).sub(eye);
        float apart = eye.distance(want.position);
        float off = (float) Math.toDegrees(look.angle(want.forward(new Vector3f())));
        ctx.log("preview eye " + eye + ", camera at " + want.position + " (" + apart + " apart), look "
                + off + " deg off");
        return apart < 1e-3f && off < 0.5f;
    }

    /** A click straight down onto {@code at} through the rig's proxy — whether it selected the rig. */
    private static boolean click(TestContext ctx, Vector3f at) {
        var proxy = EsUiTest.editor(ctx).sceneView.adapter.proxyFor(ctx.get(RIG));
        ctx.require("the rig has a proxy in the scene", proxy != null);
        Ray ray = new Ray(new Vector3f(at.x, at.y + 8f, at.z), new Vector3f(at.x, at.y - 8f, at.z));
        return proxy.onMouseClick(ray);
    }
}
