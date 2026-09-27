package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * <b>What a follow camera sees</b>, over the viewport while its object is selected — Unreal's camera
 * picture in picture ({@code bPreviewSelectedCameras}), which looks through
 * {@code UCameraComponent::GetEditorPreviewInfo}, which is the game's own {@code GetCameraView}
 * ({@code CameraComponent.cpp:520}).
 *
 * <p>Ours looks through {@link FollowCameraComponent#restingView}, the view the gizmo draws: the same
 * composition the game makes, for a body standing still. So the picture is the one the player gets
 * with the prefab on and the mouse left alone — the arm, the shoulder, the roll, the field of view —
 * and it follows every edit, because the view is asked for again on every frame.
 *
 * <p>Two things beyond Unreal's:
 * <ul>
 *   <li><b>Third or first person.</b> Half this component's settings only mean anything behind the
 *       body ({@link FollowCameraComponent#distance}, the shoulder offsets), and Minecraft plays in
 *       both; the button under the picture switches which one it shows.</li>
 *   <li>The field of view says whether it is the camera's or the player's own — a camera with no
 *       opinion renders at the player's setting, in the game and here.</li>
 * </ul>
 */
public class FollowCameraOverlay implements IComponentOverlay<FollowCameraComponent> {

    /** The kind's name in the viewport's Overlays menu. */
    public static final String KIND = "es.overlay.camera_preview";
    /** The picture, for a test. */
    public static final String PREVIEW_ID = "es_camera_preview";
    /** The third / first person switch, for a test. */
    public static final String PERSPECTIVE_ID = "es_camera_preview_perspective";
    /** The field-of-view caption, for a test. */
    public static final String FOV_ID = "es_camera_preview_fov";

    /**
     * How big the picture is — Unreal's {@code CameraPreviewSize}, in its units: the height is
     * {@code size × 6.3%} of the viewport's ({@code SActorPreview::OnReadHeight},
     * {@code SLevelViewport.cpp:4367-4381}). Unreal's default is 5 ({@code CameraPreviewSize=5.0},
     * {@code BaseEditorPerProjectUserSettings.ini}).
     */
    private static final String SIZE_PREF = "overlay.camera_preview.size";
    private static final float SMALL = 3f;
    private static final float MEDIUM = 5f;
    private static final float LARGE = 8f;
    /** Unreal's {@code PreviewScalingFactor}. */
    private static final float SCALING = 0.06308f;
    /** Unreal's floor, and a ceiling that keeps the picture inside a small viewport. */
    private static final float MIN_HEIGHT = 32f;
    private static final float MAX_HEIGHT = 428f;

    /** What the picture is drawn over where the scene has nothing — a test counts what is not this. */
    public static final int BACKDROP = 0xFF2A2F36;
    private static final int CAPTION = 0xFFB4B4B4;

    @Override
    public UIElement create(FollowCameraComponent camera, ESObject owner, OverlayContext context) {
        boolean[] firstPerson = {false};
        CameraView view = new CameraView();
        ScenePreview picture = new ScenePreview(context, () -> camera.restingView(!firstPerson[0], view));
        picture.setId(PREVIEW_ID);
        // ⚠️ Opaque: the preview's level has no sky, and the scene only clears depth, so without a
        // backdrop of its own the picture is drawn over whatever the viewport has behind it
        picture.style(style -> style.backgroundTexture(new ColorRectTexture(BACKDROP)));

        Button perspective = new Button();
        perspective.setText(perspectiveKey(false), true);
        perspective.setOnClick(e -> {
            firstPerson[0] = !firstPerson[0];
            perspective.setText(perspectiveKey(firstPerson[0]), true);
        });
        perspective.setId(PERSPECTIVE_ID);
        perspective.layout(l -> l.height(14));
        perspective.style(style -> style.tooltips(Component.translatable("es.overlay.camera_preview.perspective.tips")));

        Label fov = new Label();
        fov.setId(FOV_ID);
        fov.textStyle(style -> style.textColor(CAPTION).textShadow(true)
                .textAlignHorizontal(Horizontal.RIGHT).textAlignVertical(Vertical.CENTER));
        fov.layout(l -> {
            l.flex(1);
            l.height(10);
        });

        UIElement footer = new UIElement();
        footer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        footer.addChildren(perspective, fov);

        UIElement content = new UIElement();
        content.layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(1);
        });
        content.addChildren(picture, footer);
        // Sized on the tick rather than once, like Unreal's OnReadHeight: the viewport is resized
        // by docking, and the game window by the player, and the picture has to be that window's shape
        float[] fitted = {-1f, -1f};
        String[] said = {""};
        Runnable follow = () -> {
            float aspect = ScenePreview.gameAspect();
            float height = pictureHeight(context.viewportWidth(), context.viewportHeight(), aspect);
            float width = height * aspect;
            if (Math.abs(fitted[0] - width) > 0.5f || Math.abs(fitted[1] - height) > 0.5f) {
                fitted[0] = width;
                fitted[1] = height;
                picture.layout(l -> {
                    l.width(width);
                    l.height(height);
                });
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
     * How tall the picture is in a viewport this size, at the size the author picked.
     *
     * <p>⚠️ Unreal only limits the height; a pane docked tall and narrow then has the picture wider
     * than itself, clipped on the left. So it also fits the width — and never under Unreal's floor.
     */
    static float pictureHeight(float viewportWidth, float viewportHeight, float aspect) {
        float height = Math.min(MAX_HEIGHT, size() * viewportHeight * SCALING);
        height = Math.min(height, Math.min(viewportHeight * 0.8f, (viewportWidth - 12f) / aspect));
        return Math.max(MIN_HEIGHT, height);
    }

    private static String perspectiveKey(boolean firstPerson) {
        return firstPerson ? "es.overlay.camera_preview.first_person"
                : "es.overlay.camera_preview.third_person";
    }

    /** "FOV 70°", and whose it is. */
    static String caption(FollowCameraComponent camera) {
        String degrees = String.format(Locale.ROOT, "%.0f", ScenePreview.lensFov(camera.fov));
        return Component.translatable(camera.fov > 0f ? "es.overlay.camera_preview.fov"
                : "es.overlay.camera_preview.fov_player", degrees).getString();
    }

    private static float size() {
        return EditorPrefs.number(SIZE_PREF, MEDIUM);
    }

    @Override
    public List<PreviewOptionsMenu.Option> options() {
        return List.of(sizeOption("es.overlay.camera_preview.small", SMALL),
                sizeOption("es.overlay.camera_preview.medium", MEDIUM),
                sizeOption("es.overlay.camera_preview.large", LARGE));
    }

    /** One of three sizes, ticked while it is the one: a menu of switches standing in for a slider. */
    private static PreviewOptionsMenu.Option sizeOption(String nameKey, float size) {
        return new PreviewOptionsMenu.Option(nameKey, () -> size() == size,
                on -> EditorPrefs.setNumber(SIZE_PREF, size));
    }
}
