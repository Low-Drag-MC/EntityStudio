package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.CameraOverlay;
import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportOverlays;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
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
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The camera preview over the viewport (doc 67 §9 → §11.7): the perspective switch only for a camera used for any
 * perspective, a plain word for one used for one; a line in the picture's place when another camera is the one looked
 * through in the perspective shown; the first-person layer's field of view in first person.
 *
 * <p>Two cameras: one for any perspective on the root's child, one for first person on the head, after it in the
 * tree — the case where, before a perspective's own camera came first, the head's was never used.
 */
@LDLRegisterClient(
        name = "es_camera_preview",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CameraPreviewScenario implements UIScenario {

    private static final String PREFAB = "es.cp_prefab";
    private static final String BEFORE = "es.cp_before";
    private static final String BEHIND = "es.cp_behind";
    private static final String ANY = "AnyCamera";
    private static final String HEAD = "HeadCamera";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("a prefab with a camera for any perspective, and one for first person after it", ctx -> {
            ESObject root = new ESObject("CameraPreviewSubject");
            ESObject any = new ESObject(ANY);
            any.transform().localPosition(0f, 1.6f, 0f);
            any.addComponent(new CameraComponent());
            root.addChild(any);
            ESObject head = new ESObject(HEAD);
            head.transform().localPosition(0f, 1.6f, 0f);
            CameraComponent firstPerson = new CameraComponent();
            firstPerson.perspective = PerspectiveFilter.FIRST_PERSON;
            firstPerson.firstPersonFov = 80f;
            head.addComponent(firstPerson);
            root.addChild(head);
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_camera_preview", root));
        });
        s.step("open it", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    ctx.put(BEFORE, Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to save it, or to open this one in a new editor: no,
        // here — answered whenever the question is up, as it may come a frame or two later
        s.timeoutMs(10_000).waitUntil("the prefab is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            Optional<ESObject> before = ctx.get(BEFORE);
            return root != null
                    && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName(HEAD) != null
                    && ctx.query().type(Dialog.class).count() == 0;
        });

        s.group("the camera for any perspective: a switch, and in first person the head's is the one", g -> {
            g.step("select it", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, ANY)));
            g.timeoutMs(5_000)
                    .waitUntil("its preview is up", ctx -> one(ctx, CameraOverlay.PREVIEW_ID) != null)
                    .waitUntil(
                            "with a switch, no fixed word, and its own picture in third person",
                            ctx -> shown(ctx, CameraOverlay.PERSPECTIVE_ID)
                                    && !shown(ctx, CameraOverlay.FIXED_PERSPECTIVE_ID)
                                    && shown(ctx, CameraOverlay.PREVIEW_ID)
                                    && !shown(ctx, CameraOverlay.COVER_ID));
            g.screenshot("cp_01_any_third_person");
            // Constrain Aspect Ratio: the film's shape inside the window's, bars around it, as the game draws it
            g.step("constrain it to a square film", ctx -> {
                CameraComponent any = camera(ctx, ANY);
                any.constrainAspectRatio = true;
                any.sensorWidth = 14f;
                any.sensorHeight = 14f;
            });
            g.timeoutMs(3_000).waitUntil("⭐ its picture square", ctx -> {
                UIElement picture = one(ctx, CameraOverlay.PREVIEW_ID);
                ctx.log("picture " + picture.getSizeWidth() + " x " + picture.getSizeHeight());
                return picture.getSizeHeight() > 0f
                        && Math.abs(picture.getSizeWidth() / picture.getSizeHeight() - 1f) < 0.05f;
            });
            g.screenshot("cp_01a_any_square_film");
            g.step("its own shape again", ctx -> {
                CameraComponent any = camera(ctx, ANY);
                any.constrainAspectRatio = false;
                any.sensorWidth = 24.89f;
            });
            g.timeoutMs(3_000).waitUntil("the window's shape again", ctx -> {
                UIElement picture = one(ctx, CameraOverlay.PREVIEW_ID);
                return picture.getSizeHeight() > 0f
                        && Math.abs(picture.getSizeWidth() / picture.getSizeHeight() - ScenePreview.gameAspect())
                                < 0.05f;
            });
            // on in the game's F5 order: behind, in front, first person
            g.step(
                    "note the picture from behind",
                    ctx -> ctx.put(BEHIND, EsUiTest.pixelSnapshot(one(ctx, CameraOverlay.PREVIEW_ID))));
            g.click("#" + CameraOverlay.PERSPECTIVE_ID);
            g.timeoutMs(3_000)
                    .waitUntil(
                            "in front: its own picture, and the switch says so",
                            ctx -> shown(ctx, CameraOverlay.PREVIEW_ID)
                                    && !shown(ctx, CameraOverlay.COVER_ID)
                                    && EsUiTest.textOf(one(ctx, CameraOverlay.PERSPECTIVE_ID))
                                            .contains(Component.translatable(
                                                            "es.overlay.camera_preview.third_person_front")
                                                    .getString()))
                    .settleMs(300)
                    .check("⭐ looking another way than from behind", ctx -> {
                        int differing = EsUiTest.pixelsDiffering(
                                ctx.get(BEHIND), EsUiTest.pixelSnapshot(one(ctx, CameraOverlay.PREVIEW_ID)), 24);
                        ctx.log(differing + " pixels differ from the picture from behind");
                        return differing > 500;
                    });
            g.screenshot("cp_01b_any_third_person_front");
            g.click("#" + CameraOverlay.PERSPECTIVE_ID);
            g.timeoutMs(3_000)
                    .waitUntil(
                            "switched to first person: the head's camera is looked through, said in the picture's place",
                            ctx -> !shown(ctx, CameraOverlay.PREVIEW_ID)
                                    && shown(ctx, CameraOverlay.COVER_ID)
                                    && text(ctx, CameraOverlay.COVER_ID).contains(HEAD));
            g.screenshot("cp_02_any_first_person_covered");
        });

        s.group("the camera for first person: no switch, its picture, and the layer's field of view", g -> {
            g.step("select it", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, HEAD)));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "a fixed word instead of a switch, and its own picture",
                            ctx -> !shown(ctx, CameraOverlay.PERSPECTIVE_ID)
                                    && shown(ctx, CameraOverlay.FIXED_PERSPECTIVE_ID)
                                    && text(ctx, CameraOverlay.FIXED_PERSPECTIVE_ID)
                                            .equals(Component.translatable("es.overlay.camera_preview.first_person")
                                                    .getString())
                                    && shown(ctx, CameraOverlay.PREVIEW_ID)
                                    && !shown(ctx, CameraOverlay.COVER_ID));
            g.check("the caption gives the layer's 80", ctx -> {
                String caption = text(ctx, CameraOverlay.FOV_ID);
                ctx.log("caption: " + caption);
                return caption.contains("80");
            });
            g.settleMs(300).check("looking level, the lower part of the picture is floor", ctx -> {
                int[][] rows = EsUiTest.pixelRows(one(ctx, CameraOverlay.PREVIEW_ID));
                int r = (CameraOverlay.BACKDROP >> 16) & 0xFF;
                int gr = (CameraOverlay.BACKDROP >> 8) & 0xFF;
                int light = 0;
                int counted = 0;
                // This camera is 1.6 above the eyes, so the floor's far edge is about 11 degrees under the horizon,
                // at 64% of the height; the old 5 by 5 floor was out of the picture altogether. Its light squares are
                // counted: its dark ones are near the backdrop's colour.
                for (int y = rows.length * 7 / 10; y < rows.length * 95 / 100; y++) {
                    for (int abgr : rows[y]) { // NativeImage packs ABGR
                        counted++;
                        if ((abgr & 0xFF) > r + 40 && ((abgr >> 8) & 0xFF) > gr + 40) {
                            light++;
                        }
                    }
                }
                ctx.log(light + " of " + counted + " pixels in the lower part are the floor's light squares");
                return counted > 0 && light * 4 > counted;
            });
            g.screenshot("cp_03_first_person_camera");
            // 35 mm on the default 14 mm film is about 23 degrees, which is what the picture renders at
            g.step("give it a lens", ctx -> camera(ctx, HEAD).focalLength = 35f);
            g.timeoutMs(3_000).waitUntil("the caption gives the lens's angle, not Field Of View's", ctx -> {
                String caption = text(ctx, CameraOverlay.FOV_ID);
                ctx.log("caption: " + caption);
                return caption.contains("23") && caption.contains("80");
            });
            g.step("and no lens again", ctx -> camera(ctx, HEAD).focalLength = 0f);
        });

        // narrowed by its left edge to about the least it can be, the way an author makes room in the viewport
        EsUiTest.drag(
                s,
                "drag the frame's left edge right",
                ctx -> {
                    ElementBounds frame = ElementBounds.of(frame(ctx));
                    return new float[] {frame.x() + 1f, frame.centerY()};
                },
                ctx -> {
                    ElementBounds frame = ElementBounds.of(frame(ctx));
                    return new float[] {frame.right() - 40f, frame.centerY()};
                });
        s.timeoutMs(3_000)
                .waitUntil("the frame is narrow", ctx -> {
                    float width = ElementBounds.of(frame(ctx)).width();
                    ctx.log("frame width " + width);
                    return width < 160f;
                })
                .check(
                        "first person's long caption is cut inside its own box, not drawn over the word",
                        ctx -> captionInside(ctx, CameraOverlay.FIXED_PERSPECTIVE_ID))
                .screenshot("cp_04_narrow_first_person");
        s.step(
                "select the camera for any perspective",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, ANY)));
        s.timeoutMs(5_000)
                .waitUntil("its preview is up, with the switch", ctx -> shown(ctx, CameraOverlay.PERSPECTIVE_ID))
                .check("nor over the switch", ctx -> captionInside(ctx, CameraOverlay.PERSPECTIVE_ID))
                .screenshot("cp_05_narrow_third_person");
        // behind, in front, then first person
        s.click("#" + CameraOverlay.PERSPECTIVE_ID);
        s.click("#" + CameraOverlay.PERSPECTIVE_ID);
        s.timeoutMs(3_000)
                .waitUntil(
                        "switched to first person: the line in the picture's place, wrapped in the narrow frame",
                        ctx -> shown(ctx, CameraOverlay.COVER_ID))
                .check("and the caption still inside its box", ctx -> captionInside(ctx, CameraOverlay.PERSPECTIVE_ID))
                .screenshot("cp_06_narrow_first_person_covered");

        s.teardown("forget the narrowed frame", ctx -> ViewportOverlays.forget(CameraOverlay.KIND));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab this wrote", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
    }

    /**
     * The caption's line starts inside its box — aligned right, one wider than the box would start left of it, over
     * the word beside it — and the word ends before the box begins.
     */
    private static boolean captionInside(TestContext ctx, String wordId) {
        if (!(one(ctx, CameraOverlay.FOV_ID) instanceof Label fov) || one(ctx, wordId) == null) {
            return false;
        }
        String caption = fov.getText().getString();
        float line = fov.getFont().width(caption) * fov.getTextStyle().fontSize() / fov.getFont().lineHeight;
        float box = fov.getContentWidth();
        float start = fov.getTextStyle().textAlignHorizontal() == Horizontal.RIGHT ? box - line : 0f;
        float wordRight = ElementBounds.of(one(ctx, wordId)).right();
        float boxLeft = ElementBounds.of(fov).x();
        ctx.log("caption '" + caption + "' " + line + " wide in " + box + ", starting at " + start + "; word ends at "
                + wordRight + ", box begins at " + boxLeft);
        // the case this is about: a caption that does not fit
        return line > box && start >= 0f && wordRight <= boxLeft + 0.5f;
    }

    /** The frame the preview sits in. */
    private static UIElement frame(TestContext ctx) {
        UIElement element = one(ctx, CameraOverlay.FOV_ID);
        while (element != null && !element.hasClass("es-viewport-overlay")) {
            element = element.getParent();
        }
        if (element == null) {
            throw new IllegalStateException("no frame around the preview");
        }
        return element;
    }

    private static ESObject object(TestContext ctx, String name) {
        return EsUiTest.editor(ctx).prefabRoot().findByName(name);
    }

    private static CameraComponent camera(TestContext ctx, String name) {
        return object(ctx, name).getComponent(CameraComponent.class);
    }

    @Nullable
    private static UIElement one(TestContext ctx, String id) {
        var found = ctx.query().select("#" + id).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }

    /** Displayed, and so is what holds it: the picture is hidden by hiding the area it sits in. */
    private static boolean shown(TestContext ctx, String id) {
        UIElement element = one(ctx, id);
        return element != null
                && element.isDisplayed()
                && (element.getParent() == null || element.getParent().isDisplayed());
    }

    private static String text(TestContext ctx, String id) {
        return one(ctx, id) instanceof Label label ? label.getText().getString() : "";
    }
}
