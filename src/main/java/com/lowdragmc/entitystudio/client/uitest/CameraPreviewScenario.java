package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.CameraGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.CameraOverlay;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.entitystudio.gui.editor.view.OverlayOptions;
import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportOverlays;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * <b>Select a camera's object and see what it sees</b> — the viewport overlay framework with its
 * first overlay on it, the frame it sits in, and the camera gizmo drawn where that picture is taken
 * from.
 *
 * <h2>What is asserted, and against what</h2>
 *
 * <p>Where the picture looks from is compared with {@code CameraComponent.restView} — the view
 * {@code es_camera} holds to the camera the game really draws. So "the preview is right" is two
 * checks in two scenarios, and neither is a picture compared with a picture.
 *
 * <p>Everything the overlay host decides — up on select, down on deselect, kept by a pin, let go by
 * the menu or a disabled component, docked, floated, sized, folded, stacked, remembered — is asserted
 * through the host and done through the real buttons, the real title bar and the real edges, because
 * a framework that only a test calls into is not the one an author uses.
 */
@LDLRegisterClient(name = "es_camera_preview", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CameraPreviewScenario implements UIScenario {

    private static final String BOOM = "es.camera_preview_boom";
    private static final String LENS = "es.camera_preview_lens";
    private static final String OTHER = "es.camera_preview_other";
    private static final String SECOND = "es.camera_preview_second";
    private static final String CAMERA = "es.camera_preview_camera";
    private static final String RECT = "es.camera_preview_rect";
    private static final String FROM = "es.camera_preview_from";
    private static final String TO = "es.camera_preview_to";
    private static final String BUTTON = "#" + OverlayOptions.BUTTON_ID;

    /** Off the origin, so a check that ignored the arm's object would look in the wrong place. */
    private static final float BOOM_X = 0.5f;
    /** How far the lens's object is tipped down off the end of the arm. */
    private static final float TILT = 15f;

    /** The frame's margin from the viewport's edges, which the host keeps. */
    private static final float MARGIN = 4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "camera").guiScale(2).scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("a camera on an arm, and another object", ctx -> {
            // ⚠️ Preferences, so set on entry: a run must not start on what the last one left —
            // including where the last one left the frame
            ComponentOverlays.setShown(CameraOverlay.KIND, true);
            ComponentGizmos.setShown(CameraGizmo.KIND, true);
            ComponentGizmos.setShowAll(CameraGizmo.KIND, false);
            ViewportOverlays.forget(CameraOverlay.KIND);
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);

            ESObject boom = new ESObject("CameraBoom");
            boom.transform().localPosition(BOOM_X, 0f, 0f);
            SpringArmComponent arm = new SpringArmComponent();
            arm.targetArmLength = 3f;
            arm.socketOffset.set(0.5f, 0f, 0f);
            boom.addComponent(arm);
            ESObject lens = new ESObject("CameraLens");
            lens.addComponent(new CameraComponent());
            boom.addChild(lens);
            root.addChild(boom);
            ESObject other = new ESObject("Other");
            root.addChild(other);
            ctx.put(BOOM, boom);
            ctx.put(LENS, lens);
            ctx.put(OTHER, other);
            ctx.put(CAMERA, lens.getComponent(CameraComponent.class));

            EsUiTest.editor(ctx).onObjectSelected(lens);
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
                return said.contains("CameraLens") && preview(ctx) != null;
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
                int backdrop = EsUiTest.countPixels(preview, CameraOverlay.BACKDROP & 0xFFFFFF, 6);
                ctx.log(backdrop + " of " + area + " pixels are the backdrop");
                return area > 0 && backdrop < area * 0.9;
            });
            // Unreal's previews sit bottom right, and so does a kind that has never been moved
            g.check("docked in the bottom right corner", ctx -> {
                float[] gap = gapToCorner(ctx, DockSlot.BOTTOM_RIGHT);
                ctx.log("slot " + overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) + ", "
                        + gap[0] + " from the right and " + gap[1] + " from the bottom");
                return overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) == DockSlot.BOTTOM_RIGHT
                        && Math.abs(gap[0] - MARGIN) < 1f && Math.abs(gap[1] - MARGIN) < 1f;
            });
            g.check("and the picture is the game window's shape", ctx -> pictureIsTheGamesShape(ctx));
            // a camera with no field of view of its own renders at the player's, and says so
            g.check("the caption says the field of view is the player's own", ctx -> {
                String said = caption(ctx);
                ctx.log("caption: " + said);
                return said.equals(Component.translatable("es.overlay.camera_preview.fov_player",
                        String.format(Locale.ROOT, "%.0f", ScenePreview.lensFov(0f))).getString());
            });
            g.screenshot("10_camera_preview");
        });

        // ⭐⭐ The gizmo is drawn from the same view, so the thing to click is on the lens — and not
        // at the arm's object, which is where a camera sat when it disagreed with the game.
        s.group("the gizmo is on the lens the picture looks through", g -> {
            g.settleMs(300).step("select something else, and ask for every camera's gizmo", ctx -> {
                EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER));
                ComponentGizmos.setShowAll(CameraGizmo.KIND, true);
            });
            g.check("a click on the lens selects the camera's object", ctx -> {
                Vector3f lens = lensPosition(ctx);
                boolean took = click(ctx, lens);
                ctx.log("lens at " + lens + ", consumed " + took + ", selected "
                        + EsUiTest.editor(ctx).selectedObject());
                return took && EsUiTest.editor(ctx).selectedObject() == ctx.get(LENS);
            });
            g.settleMs(300).step("select something else again", ctx ->
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER)));
            g.check("and a click on the arm's object, where the camera used to be drawn, does not",
                    ctx -> !click(ctx, new Vector3f(BOOM_X, 0f, 0f)));
            g.step("gizmos back to the selection only", ctx ->
                    ComponentGizmos.setShowAll(CameraGizmo.KIND, false));
        });

        s.group("selecting something else takes it down", g ->
                g.timeoutMs(5_000).waitUntil("no overlay is up", ctx -> overlays(ctx).count() == 0));

        // ⚠️ The picture is asked for every frame: an edit shows at once, which is what makes it
        // worth having while a camera is tuned
        s.group("it follows the rig as it is edited", g -> {
            g.step("select the camera again", ctx -> EsUiTest.editor(ctx).onObjectSelected(ctx.get(LENS)));
            g.timeoutMs(5_000).waitUntil("it is back", ctx -> preview(ctx) != null);
            g.settleMs(300).step("pull the arm out to six", ctx ->
                    camera(ctx).arm().targetArmLength = 6f);
            g.check("the picture moved back with it", ctx -> looksThrough(ctx, true));
            g.screenshot("11_camera_preview_further");
            // ⭐ what the split into an arm and a lens is for: the lens's own object turns the shot
            g.settleMs(300).step("tip the lens's object down", ctx ->
                    ctx.<ESObject>get(LENS).transform().localRotation(
                            new Quaternionf().rotationX((float) Math.toRadians(-TILT))));
            g.check("the picture looks down by as much", ctx -> {
                ScenePreview preview = preview(ctx);
                ctx.require("the preview is up", preview != null && preview.getRenderer() != null);
                var renderer = preview.getRenderer();
                Vector3f look = new Vector3f(renderer.getLookAt()).sub(renderer.getEyePos()).normalize();
                float down = (float) Math.toDegrees(Math.asin(-look.y));
                ctx.log("the picture looks " + down + " deg down");
                return Math.abs(down - TILT) < 0.5f && looksThrough(ctx, true);
            });
            g.screenshot("12_camera_preview_tilted");
            g.step("level it again", ctx ->
                    ctx.<ESObject>get(LENS).transform().localRotation(new Quaternionf()));
            g.settleMs(300).step("give the camera a field of view of its own", ctx -> camera(ctx).fov = 50f);
            g.check("and the caption is the camera's", ctx -> {
                String said = caption(ctx);
                ctx.log("caption: " + said);
                return said.equals(Component.translatable("es.overlay.camera_preview.fov", "50").getString());
            });
            g.step("back to the player's", ctx -> camera(ctx).fov = 0f);
        });

        s.group("first person looks from the eyes", g -> {
            g.settleMs(300).step("switch it to first person", ctx ->
                    EsUiTest.pressIn(ctx, frame(ctx), CameraOverlay.PERSPECTIVE_ID));
            g.check("the picture is taken from the pivot", ctx -> looksThrough(ctx, false));
            g.screenshot("13_camera_preview_first_person");
            g.settleMs(300).step("and back", ctx ->
                    EsUiTest.pressIn(ctx, frame(ctx), CameraOverlay.PERSPECTIVE_ID));
            g.check("third person again", ctx -> looksThrough(ctx, true));
        });

        // ---- the frame: Unity's overlay ----

        s.group("it folds down to its title", g -> {
            g.step("remember how big it is", ctx -> ctx.put(RECT, rect(ctx)));
            g.settleMs(300).step("fold it", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.FOLD_ID));
            g.check("folded: only the title bar, still in its corner", ctx -> {
                float[] now = rect(ctx);
                float[] gap = gapToCorner(ctx, DockSlot.BOTTOM_RIGHT);
                ctx.log("height " + ctx.<float[]>get(RECT)[3] + " -> " + now[3] + ", bottom gap " + gap[1]);
                return overlays(ctx).isCollapsed(camera(ctx), CameraOverlay.KIND)
                        && now[3] < 20f && !onScreen(preview(ctx)) && Math.abs(gap[1] - MARGIN) < 1f;
            });
            g.screenshot("14_camera_preview_folded");
            g.settleMs(300).step("open it again", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.FOLD_ID));
            g.check("as big as it was", ctx -> {
                float[] was = ctx.get(RECT);
                float[] now = rect(ctx);
                return !overlays(ctx).isCollapsed(camera(ctx), CameraOverlay.KIND)
                        && Math.abs(now[2] - was[2]) < 1f && Math.abs(now[3] - was[3]) < 1f
                        && onScreen(preview(ctx));
            });
        });

        // ⭐ Dragged by its title into another corner, the corner lighting up on the way
        float[] from = new float[2];
        float[] to = new float[2];
        s.step("aim at the title bar", ctx -> {
            System.arraycopy(titleCentre(ctx), 0, from, 0, 2);
            UIElement layer = overlays(ctx).layer();
            to[0] = layer.getPositionX() + 10f;
            to[1] = layer.getPositionY() + 10f;
            ctx.input().moveTo(from[0], from[1]);
        });
        s.step("press on it", ctx -> ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT));
        s.step("nudge it", ctx -> ctx.input().dragTo(from[0] + 1f, from[1] + 1f, Keys.MOUSE_LEFT));
        s.step("carry it across", ctx -> ctx.input().dragTo((from[0] + to[0]) / 2f, (from[1] + to[1]) / 2f,
                Keys.MOUSE_LEFT));
        s.settleMs(300).step("into the top left corner", ctx -> ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT));
        s.group("the corner it would dock in lights up", g -> g.check("lit, in the top left", ctx -> {
            UIElement highlight = highlight(ctx);
            ctx.log("highlight shown " + highlight.isDisplayed() + " at " + highlight.getLayoutX() + ","
                    + highlight.getLayoutY());
            return highlight.isDisplayed() && Math.abs(highlight.getLayoutX() - MARGIN) < 1f
                    && Math.abs(highlight.getLayoutY() - MARGIN) < 1f;
        }));
        s.settleMs(300).step("let go", ctx -> ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT));
        s.group("let go in a corner, it docks there", g -> {
            g.check("docked top left, and the light is out", ctx -> {
                float[] gap = gapToCorner(ctx, DockSlot.TOP_LEFT);
                ctx.log("slot " + overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) + ", gap " + gap[0]
                        + "," + gap[1]);
                return overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) == DockSlot.TOP_LEFT
                        && Math.abs(gap[0] - MARGIN) < 1f && Math.abs(gap[1] - MARGIN) < 1f
                        && !highlight(ctx).isDisplayed();
            });
            g.screenshot("15_camera_preview_top_left");
        });

        // ⭐ Let go anywhere else, it floats where it was let go
        EsUiTest.drag(s, "drag it into the middle", ctx -> {
            float[] at = titleCentre(ctx);
            ctx.put(FROM, at);
            ctx.put(RECT, rect(ctx));
            return at;
        }, ctx -> {
            UIElement layer = overlays(ctx).layer();
            float[] at = {layer.getPositionX() + layer.getSizeWidth() * 0.45f,
                    layer.getPositionY() + layer.getSizeHeight() * 0.4f};
            ctx.put(TO, at);
            return at;
        });
        s.settleMs(300).step("let it land", ctx -> { });
        s.group("it floats where it was let go", g -> g.check("floating, moved as far as the mouse", ctx -> {
            float[] was = ctx.get(RECT);
            float[] now = rect(ctx);
            float[] start = ctx.get(FROM);
            float[] end = ctx.get(TO);
            // ⚠️ the drag's last move is a pixel right of where it lets go (EsUiTest.drag's settle)
            float wantX = was[0] + (end[0] + 1f - start[0]);
            float wantY = was[1] + (end[1] - start[1]);
            ctx.log("slot " + overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) + ", at " + now[0] + ","
                    + now[1] + ", the mouse took it to " + wantX + "," + wantY);
            return overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) == DockSlot.CENTER
                    && Math.abs(now[0] - wantX) < 1.5f && Math.abs(now[1] - wantY) < 1.5f;
        }));

        // ⭐ Sized from its edges: floating, from any of them
        EsUiTest.drag(s, "pull its bottom right corner out", ctx -> {
            ctx.put(RECT, rect(ctx));
            UIElement frame = frame(ctx);
            return new float[]{frame.getPositionX() + frame.getSizeWidth() - 0.5f,
                    frame.getPositionY() + frame.getSizeHeight() - 0.5f};
        }, ctx -> {
            UIElement frame = frame(ctx);
            return new float[]{frame.getPositionX() + frame.getSizeWidth() + 40f,
                    frame.getPositionY() + frame.getSizeHeight() + 24f};
        });
        s.settleMs(300).step("let it settle", ctx -> { });
        s.group("it sizes from its edges", g -> {
            g.check("bigger, from the same top left", ctx -> {
                float[] was = ctx.get(RECT);
                float[] now = rect(ctx);
                ctx.log("was " + was[0] + "," + was[1] + " " + was[2] + "x" + was[3] + ", now " + now[0] + ","
                        + now[1] + " " + now[2] + "x" + now[3]);
                return now[2] > was[2] + 25f && now[3] > was[3] + 15f
                        && Math.abs(now[0] - was[0]) < 1f && Math.abs(now[1] - was[1]) < 1f;
            });
            // ⚠️ the frame is the author's shape, the picture stays the game's
            g.check("and the picture in it is still the game window's shape", ctx -> pictureIsTheGamesShape(ctx));
            g.screenshot("16_camera_preview_floating_bigger");
        });

        // ⭐ Unity's overlays come back where they were left: the next frame of the kind opens there
        s.group("it comes back where it was left", g -> {
            g.step("remember where that is, and select something else", ctx -> {
                ctx.put(RECT, rect(ctx));
                EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER));
            });
            g.timeoutMs(5_000).waitUntil("it goes", ctx -> overlays(ctx).count() == 0);
            g.step("select the camera once more", ctx -> EsUiTest.editor(ctx).onObjectSelected(ctx.get(LENS)));
            g.timeoutMs(5_000).waitUntil("it is back", ctx -> preview(ctx) != null);
            g.settleMs(300).step("let it be placed", ctx -> { });
            g.check("floating where it was, as big as it was", ctx -> {
                float[] was = ctx.get(RECT);
                float[] now = rect(ctx);
                ctx.log("was " + was[0] + "," + was[1] + " " + was[2] + "x" + was[3] + ", now " + now[0] + ","
                        + now[1] + " " + now[2] + "x" + now[3]);
                return overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) == DockSlot.CENTER
                        && Math.abs(now[0] - was[0]) < 1f && Math.abs(now[1] - was[1]) < 1f
                        && Math.abs(now[2] - was[2]) < 1f && Math.abs(now[3] - was[3]) < 1f;
            });
        });

        // back to the bottom right, by the title, for the rest
        EsUiTest.drag(s, "dock it bottom right again", ctx -> titleCentre(ctx), ctx -> {
            UIElement layer = overlays(ctx).layer();
            return new float[]{layer.getPositionX() + layer.getSizeWidth() - 10f,
                    layer.getPositionY() + layer.getSizeHeight() - 10f};
        });
        s.settleMs(300).step("let it land", ctx -> { });

        // ⭐ Docked, only the edges away from its corner size it — and it stays in the corner
        EsUiTest.drag(s, "pull its top left corner in", ctx -> {
            ctx.put(RECT, rect(ctx));
            UIElement frame = frame(ctx);
            return new float[]{frame.getPositionX() + 0.5f, frame.getPositionY() + 0.5f};
        }, ctx -> {
            UIElement frame = frame(ctx);
            return new float[]{frame.getPositionX() + 30f, frame.getPositionY() + 20f};
        });
        s.settleMs(300).step("let it settle", ctx -> { });
        s.group("docked, it sizes from the edges its corner leaves free", g -> g.check(
                "smaller, and still in the bottom right corner", ctx -> {
                    float[] was = ctx.get(RECT);
                    float[] now = rect(ctx);
                    float[] gap = gapToCorner(ctx, DockSlot.BOTTOM_RIGHT);
                    ctx.log("was " + was[2] + "x" + was[3] + ", now " + now[2] + "x" + now[3] + ", gap " + gap[0]
                            + "," + gap[1]);
                    return overlays(ctx).slotOf(camera(ctx), CameraOverlay.KIND) == DockSlot.BOTTOM_RIGHT
                            && now[2] < was[2] - 20f && now[3] < was[3] - 10f
                            && Math.abs(gap[0] - MARGIN) < 1f && Math.abs(gap[1] - MARGIN) < 1f;
                }));

        // ⭐ Unreal's pin: watch the camera while the thing it looks at is selected and dragged
        s.group("a pinned preview outlives the selection", g -> {
            g.settleMs(200).step("pin it", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.PIN_ID));
            g.check("it says it is pinned", ctx ->
                    overlays(ctx).isPinned(camera(ctx), CameraOverlay.KIND));
            g.settleMs(400).step("select something else", ctx ->
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(OTHER)));
            g.check("and it is still up", ctx -> overlays(ctx).count() == 1 && preview(ctx) != null);
        });

        // ⭐ Two in one corner stack away from it, in the order they came up
        s.group("two docked in one corner stack", g -> {
            g.settleMs(400).step("select a second camera, with the first still pinned", ctx -> {
                ESObject second = new ESObject("SecondCamera");
                second.addComponent(new CameraComponent());
                EsUiTest.editor(ctx).prefabRoot().addChild(second);
                ctx.put(SECOND, second);
                EsUiTest.editor(ctx).onObjectSelected(second);
            });
            g.timeoutMs(5_000).waitUntil("both are up", ctx -> overlays(ctx).count() == 2);
            g.settleMs(300).step("let them be placed", ctx -> { });
            g.check("the second sits above the first", ctx -> {
                UIElement first = frame(ctx);
                UIElement second = secondFrame(ctx);
                ctx.require("both frames are up", first != null && second != null);
                float gap = first.getLayoutY() - (second.getLayoutY() + second.getSizeHeight());
                float rightFirst = first.getLayoutX() + first.getSizeWidth();
                float rightSecond = second.getLayoutX() + second.getSizeWidth();
                ctx.log("first at y " + first.getLayoutY() + ", second ends at "
                        + (second.getLayoutY() + second.getSizeHeight()) + " (" + gap + " apart); right edges "
                        + rightFirst + " / " + rightSecond);
                return Math.abs(gap - MARGIN) < 1f && Math.abs(rightFirst - rightSecond) < 1f;
            });
            g.screenshot("17_camera_previews_stacked");
            g.step("unpin the first", ctx -> EsUiTest.pressIn(ctx, frame(ctx), ViewportOverlays.PIN_ID));
            g.timeoutMs(5_000).waitUntil("and now it goes", ctx -> overlays(ctx).count() == 1
                    && frame(ctx) == null);
            g.settleMs(300).step("let the other close the gap", ctx -> { });
            g.check("the second moved down into the corner", ctx -> {
                UIElement second = secondFrame(ctx);
                UIElement layer = overlays(ctx).layer();
                float bottomGap = layer.getSizeHeight() - (second.getLayoutY() + second.getSizeHeight());
                ctx.log("bottom gap " + bottomGap);
                return Math.abs(bottomGap - MARGIN) < 1f;
            });
            g.step("take the second camera away", ctx -> ctx.<ESObject>get(SECOND).setParent(null, false));
            g.timeoutMs(5_000).waitUntil("its preview goes with it", ctx -> overlays(ctx).count() == 0);
        });

        // ⚠️ A component switched off has nothing to show, pinned or selected
        s.group("a disabled camera shows nothing", g -> {
            g.settleMs(400).step("select it and switch the camera off", ctx -> {
                EsUiTest.editor(ctx).onObjectSelected(ctx.get(LENS));
                camera(ctx).setEnabled(false);
            });
            g.check("no overlay comes up", ctx -> overlays(ctx).count() == 0);
            g.step("switch it back on", ctx -> camera(ctx).setEnabled(true));
            g.timeoutMs(5_000).waitUntil("and it does", ctx -> overlays(ctx).count() == 1);
        });

        // ⚠️ The menu is the registry: its entry is there because the overlay was registered, and
        // its tick is the preference the host reads — pressed here through the real row
        EsUiTest.openViewOptions(s, "open the Overlays menu", BUTTON);
        EsUiTest.clickMenuLeaf(s, "switch camera previews off", "Camera Preview");
        s.group("switched off in the menu, it is taken down", g -> {
            g.check("the preference took", ctx -> !ComponentOverlays.shown(CameraOverlay.KIND));
            g.timeoutMs(5_000).waitUntil("and the preview goes", ctx -> overlays(ctx).count() == 0);
        });
        EsUiTest.clickMenuLeaf(s, "and back on", "Camera Preview");
        s.group("and back on, it returns", g ->
                g.timeoutMs(5_000).waitUntil("the preview is back", ctx -> overlays(ctx).count() == 1));
        EsUiTest.closeViewOptions(s, "put the menu away", BUTTON);

        s.teardown("put the preferences back to their defaults", ctx -> {
            ComponentOverlays.setShown(CameraOverlay.KIND, true);
            ComponentGizmos.setShowAll(CameraGizmo.KIND, false);
            ViewportOverlays.forget(CameraOverlay.KIND);
            ctx.mc().setScreen(null);
        });
    }

    private static ViewportOverlays overlays(TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.overlays;
    }

    private static CameraComponent camera(TestContext ctx) {
        return ctx.get(CAMERA);
    }

    @Nullable
    private static UIElement frame(TestContext ctx) {
        return overlays(ctx).frameOf(camera(ctx), CameraOverlay.KIND);
    }

    @Nullable
    private static UIElement secondFrame(TestContext ctx) {
        ESObject second = ctx.get(SECOND);
        return overlays(ctx).frameOf(second.getComponent(CameraComponent.class), CameraOverlay.KIND);
    }

    private static UIElement highlight(TestContext ctx) {
        var found = EsUiTest.descendantsWithIdPrefix(overlays(ctx).layer(), ViewportOverlays.HIGHLIGHT_ID);
        ctx.require("the layer has a dock highlight", !found.isEmpty());
        return found.get(0);
    }

    @Nullable
    private static ScenePreview preview(TestContext ctx) {
        UIElement frame = frame(ctx);
        if (frame == null) {
            return null;
        }
        var found = EsUiTest.descendantsWithIdPrefix(frame, CameraOverlay.PREVIEW_ID);
        return found.isEmpty() ? null : (ScenePreview) found.get(0);
    }

    /**
     * Whether an element is laid out at all. ⚠️ Its own {@code isDisplayed} is only its own switch:
     * the fold hides the frame's body, and the picture inside it still says it is displayed.
     */
    private static boolean onScreen(UIElement element) {
        for (UIElement up = element; up != null; up = up.getParent()) {
            if (!up.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    /** What the caption under the picture says. */
    private static String caption(TestContext ctx) {
        var found = EsUiTest.descendantsWithIdPrefix(frame(ctx), CameraOverlay.FOV_ID);
        ctx.require("the frame has a field-of-view caption", !found.isEmpty());
        return EsUiTest.textOf(found.get(0));
    }

    /** The frame's place and size in the viewport: {@code x, y, width, height}. */
    private static float[] rect(TestContext ctx) {
        UIElement frame = frame(ctx);
        ctx.require("the camera's frame is up", frame != null);
        return new float[]{frame.getLayoutX(), frame.getLayoutY(), frame.getSizeWidth(), frame.getSizeHeight()};
    }

    /** How far the frame is from the two edges that meet at {@code corner}. */
    private static float[] gapToCorner(TestContext ctx, DockSlot corner) {
        float[] r = rect(ctx);
        UIElement layer = overlays(ctx).layer();
        boolean left = corner == DockSlot.TOP_LEFT || corner == DockSlot.BOTTOM_LEFT;
        boolean top = corner == DockSlot.TOP_LEFT || corner == DockSlot.TOP_RIGHT;
        return new float[]{left ? r[0] : layer.getSizeWidth() - (r[0] + r[2]),
                top ? r[1] : layer.getSizeHeight() - (r[1] + r[3])};
    }

    /** The middle of the frame's title bar, on the screen — where it is picked up. */
    private static float[] titleCentre(TestContext ctx) {
        var found = EsUiTest.descendantsWithIdPrefix(frame(ctx), ViewportOverlays.TITLE_ID);
        ctx.require("the frame has a title bar", !found.isEmpty());
        UIElement title = found.get(0);
        return new float[]{title.getPositionX() + title.getSizeWidth() / 2f,
                title.getPositionY() + title.getSizeHeight() / 2f};
    }

    private static boolean pictureIsTheGamesShape(TestContext ctx) {
        ScenePreview preview = preview(ctx);
        ctx.require("the preview is up", preview != null);
        float aspect = preview.getSizeWidth() / preview.getSizeHeight();
        ctx.log("picture " + preview.getSizeWidth() + "x" + preview.getSizeHeight() + " = " + aspect
                + ", the game's " + ScenePreview.gameAspect());
        return Math.abs(aspect - ScenePreview.gameAspect()) < 0.02f * ScenePreview.gameAspect();
    }

    private static Vector3f lensPosition(TestContext ctx) {
        var at = camera(ctx).restView(true, new CameraView()).position;
        return at.get(new Vector3f());
    }

    /** Whether the picture's renderer is looking from and along the camera's resting view. */
    private static boolean looksThrough(TestContext ctx, boolean thirdPerson) {
        ScenePreview preview = preview(ctx);
        ctx.require("the preview is up", preview != null && preview.getRenderer() != null);
        CameraView want = camera(ctx).restView(thirdPerson, new CameraView());
        var renderer = preview.getRenderer();
        Vector3f eye = new Vector3f(renderer.getEyePos());
        Vector3f look = new Vector3f(renderer.getLookAt()).sub(eye);
        float apart = (float) want.position.distance(eye.x, eye.y, eye.z);
        float off = (float) Math.toDegrees(look.angle(want.forward(new Vector3f())));
        ctx.log("preview eye " + eye + ", camera at " + want.position + " (" + apart + " apart), look "
                + off + " deg off");
        return apart < 1e-3f && off < 0.5f;
    }

    /** A click straight down onto {@code at} through the lens's proxy — whether it selected the lens. */
    private static boolean click(TestContext ctx, Vector3f at) {
        var proxy = EsUiTest.editor(ctx).sceneView.adapter.proxyFor(ctx.get(LENS));
        ctx.require("the lens has a proxy in the scene", proxy != null);
        Ray ray = new Ray(new Vector3f(at.x, at.y + 8f, at.z), new Vector3f(at.x, at.y - 8f, at.z));
        return proxy.onMouseClick(ray);
    }
}
