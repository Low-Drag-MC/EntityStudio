package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.CameraOverlay;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
            g.step("select it", ctx -> EsUiTest.editor(ctx).hierarchyView.select(object(ctx, ANY)));
            g.timeoutMs(5_000)
                    .waitUntil("its preview is up", ctx -> one(ctx, CameraOverlay.PREVIEW_ID) != null)
                    .waitUntil(
                            "with a switch, no fixed word, and its own picture in third person",
                            ctx -> shown(ctx, CameraOverlay.PERSPECTIVE_ID)
                                    && !shown(ctx, CameraOverlay.FIXED_PERSPECTIVE_ID)
                                    && shown(ctx, CameraOverlay.PREVIEW_ID)
                                    && !shown(ctx, CameraOverlay.COVER_ID));
            g.screenshot("cp_01_any_third_person");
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
            g.step("select it", ctx -> EsUiTest.editor(ctx).hierarchyView.select(object(ctx, HEAD)));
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
            g.screenshot("cp_03_first_person_camera");
        });
    }

    private static ESObject object(TestContext ctx, String name) {
        return EsUiTest.editor(ctx).prefabRoot().findByName(name);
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
