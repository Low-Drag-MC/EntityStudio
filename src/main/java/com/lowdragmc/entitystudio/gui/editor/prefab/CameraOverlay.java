package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

/**
 * What a camera sees, over the viewport while its object is selected: Unreal's camera picture in picture
 * ({@code bPreviewSelectedCameras}), which looks through {@code UCameraComponent::GetEditorPreviewInfo}, the game's
 * own {@code GetCameraView}.
 *
 * <p>Ours looks through {@link CameraComponent#restView}, the view the gizmo draws: the placement the game makes for
 * a body standing still. So the picture is the one the player gets with the prefab on and the mouse left alone (the
 * arm, the socket offset, the lens's own tilt, the roll, the field of view), and it follows every edit, because the
 * view is asked for again every frame.
 *
 * <p>The frame is sized by the author like any overlay; the picture keeps the game window's shape inside it, with
 * bars where the frame is another shape, because that is the picture the camera fills. Two things beyond Unreal's:
 * <ul>
 *   <li>Third or first person: Minecraft plays in both, and an arm is a third-person thing (a spring arm folds away
 *       in first person, and a camera with no arm hangs off vanilla's own in third).</li>
 *   <li>The field of view says whether it is the camera's or the player's own: a camera with no opinion renders at
 *       the player's setting, in the game and here.</li>
 * </ul>
 */
public class CameraOverlay implements IComponentOverlay<CameraComponent> {

    /** The kind's name in the viewport's Overlays menu. */
    public static final String KIND = "es.overlay.camera_preview";
    /** The picture, for a test. */
    public static final String PREVIEW_ID = "es_camera_preview";
    /** The third / first person switch, for a test. */
    public static final String PERSPECTIVE_ID = "es_camera_preview_perspective";
    /** The field-of-view caption, for a test. */
    public static final String FOV_ID = "es_camera_preview_fov";

    /**
     * How tall the picture first comes up, as a share of the viewport's height: Unreal's default
     * {@code CameraPreviewSize=5.0} ({@code BaseEditorPerProjectUserSettings.ini}) in its units, each
     * {@code PreviewScalingFactor = 0.06308} of the viewport ({@code SLevelViewport}).
     */
    private static final float FIRST_HEIGHT = 5f * 0.06308f;
    /** Unreal's floor for the picture, and a ceiling that keeps a first one inside a big viewport. */
    private static final float MIN_HEIGHT = 32f;

    private static final float MAX_HEIGHT = 428f;
    private static final float FOOTER = 14f;
    private static final float GAP = 1f;

    /** What the picture is drawn over where the scene has nothing — a test counts what is not this. */
    public static final int BACKDROP = 0xFF2A2F36;
    /** Around the picture, where the frame is not the game window's shape. */
    private static final int LETTERBOX = 0xFF0C0C0C;

    private static final int CAPTION = 0xFFB4B4B4;

    @Override
    public UIElement create(CameraComponent camera, ESObject owner, OverlayContext context) {
        // the switch's own state, for a camera that serves both perspectives; one for a single perspective shows it
        boolean[] chosen = {false};
        BooleanSupplier firstPerson = () -> switch (camera.perspective) {
            case FIRST_PERSON -> true;
            case THIRD_PERSON -> false;
            case ANY -> chosen[0];
        };
        CameraView view = new CameraView();
        ScenePreview picture = new ScenePreview(context, () -> camera.restView(!firstPerson.getAsBoolean(), view))
                // first person as the game draws it (doc 67): the body's first-person objects, its layer at the
                // camera's first-person field of view, Minecraft's 70 when that says nothing
                .lookingOutOfTheBody(firstPerson, () -> camera.firstPersonFov > 0f ? camera.firstPersonFov : 70.0);
        picture.setId(PREVIEW_ID);
        // Opaque: the preview's level has no sky, and the scene only clears depth, so without a backdrop of its own
        // the picture is drawn over whatever the viewport has behind it
        picture.style(style -> style.backgroundTexture(new ColorRectTexture(BACKDROP)));

        UIElement stage = new UIElement();
        stage.layout(l -> {
            l.flex(1);
            // or a flex item is never smaller than what is in it, and the picture fitted to it would hold the frame
            // at whatever size it had last
            l.minWidth(0);
            l.minHeight(0);
            l.alignItems(AlignItems.CENTER);
            l.justifyContent(AlignContent.CENTER);
        });
        stage.style(style ->
                style.backgroundTexture(new ColorRectTexture(LETTERBOX)).overflowVisible(false));
        stage.addChild(picture);

        Button perspective = new Button();
        perspective.setText(perspectiveKey(firstPerson.getAsBoolean()), true);
        perspective.setOnClick(e -> {
            if (camera.perspective == PerspectiveFilter.ANY) {
                chosen[0] = !chosen[0];
            }
        });
        perspective.setId(PERSPECTIVE_ID);
        perspective.layout(l -> l.height(FOOTER));
        perspective.style(
                style -> style.tooltips(Component.translatable("es.overlay.camera_preview.perspective.tips")));

        Label fov = new Label();
        fov.setId(FOV_ID);
        fov.textStyle(style -> style.textColor(CAPTION)
                .textShadow(true)
                .textAlignHorizontal(Horizontal.RIGHT)
                .textAlignVertical(Vertical.CENTER));
        fov.layout(l -> {
            l.flex(1);
            l.height(10);
        });

        UIElement footer = new UIElement();
        footer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(FOOTER);
            l.gapAll(2);
        });
        footer.addChildren(perspective, fov);

        UIElement content = new UIElement();
        content.layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(GAP);
        });
        content.addChildren(stage, footer);
        // On the tick rather than once: the frame is sized by the author and the game window by the
        // player, and the picture has to be that window's shape inside this frame
        float[] fitted = {-1f, -1f};
        String[] said = {""};
        boolean[] shown = {firstPerson.getAsBoolean()};
        Runnable follow = () -> {
            // the camera's perspective can be changed in the inspector while this is up
            boolean now = firstPerson.getAsBoolean();
            if (now != shown[0]) {
                shown[0] = now;
                perspective.setText(perspectiveKey(now), true);
            }
            perspective.setActive(camera.perspective == PerspectiveFilter.ANY);
            float aspect = ScenePreview.gameAspect();
            float roomWidth = stage.getSizeWidth();
            float roomHeight = stage.getSizeHeight();
            if (roomWidth > 0f && roomHeight > 0f) {
                float width = Math.min(roomWidth, roomHeight * aspect);
                float height = width / aspect;
                if (Math.abs(fitted[0] - width) > 0.5f || Math.abs(fitted[1] - height) > 0.5f) {
                    fitted[0] = width;
                    fitted[1] = height;
                    picture.layout(l -> {
                        l.width(width);
                        l.height(height);
                    });
                }
            }
            String caption = caption(camera);
            if (!caption.equals(said[0])) {
                said[0] = caption;
                fov.setText(caption, false);
            }
        };
        content.addEventListener(UIEvents.TICK, e -> follow.run());
        follow.run();
        return content;
    }

    /**
     * The first size: the picture as tall as Unreal's default preview in this viewport, the game
     * window's shape, and the footer under it.
     */
    @Override
    public Vector2f defaultSize(OverlayContext context) {
        float height = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, context.viewportHeight() * FIRST_HEIGHT));
        return new Vector2f(height * ScenePreview.gameAspect(), height + GAP + FOOTER);
    }

    /** Unreal's floor for the picture, and room for the footer. */
    @Override
    public Vector2f minSize() {
        return new Vector2f(96f, MIN_HEIGHT + GAP + FOOTER);
    }

    private static String perspectiveKey(boolean firstPerson) {
        return firstPerson ? "es.overlay.camera_preview.first_person" : "es.overlay.camera_preview.third_person";
    }

    /** "FOV 70°", and whose it is. */
    private static String caption(CameraComponent camera) {
        String degrees = String.format(Locale.ROOT, "%.0f", ScenePreview.lensFov(camera.fov));
        return Component.translatable(
                        camera.fov > 0f ? "es.overlay.camera_preview.fov" : "es.overlay.camera_preview.fov_player",
                        degrees)
                .getString();
    }
}
