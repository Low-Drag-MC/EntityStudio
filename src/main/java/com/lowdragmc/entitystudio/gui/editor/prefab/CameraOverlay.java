package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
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
 *       in first person, and a camera with no arm hangs off vanilla's own in third). A switch for a camera used in
 *       third person, between behind and in front (the game's second F5, the camera turned round), and for one used
 *       for any perspective, through all three; one for first person only says so. When
 *       another camera of the prefab is the one looked through in the perspective shown ({@link
 *       CameraComponent#inChargeIn}), a line says so in the picture's place, as the game would never show it.</li>
 *   <li>The field of view says whether it is the camera's or the player's own: a camera with no opinion renders at
 *       the player's setting, in the game and here; in first person, the first-person layer's beside it.</li>
 * </ul>
 */
public class CameraOverlay implements IComponentOverlay<CameraComponent> {

    /** The kind's name in the viewport's Overlays menu. */
    public static final String KIND = "es.overlay.camera_preview";
    /** The picture, for a test. */
    public static final String PREVIEW_ID = "es_camera_preview";
    /** The perspective switch, for a test. */
    public static final String PERSPECTIVE_ID = "es_camera_preview_perspective";
    /** The field-of-view caption, for a test. */
    public static final String FOV_ID = "es_camera_preview_fov";
    /** The perspective a camera for one of them is for, said in place of the switch. */
    public static final String FIXED_PERSPECTIVE_ID = "es_camera_preview_fixed_perspective";
    /** What stands in for the picture when another camera is the one looked through. */
    public static final String COVER_ID = "es_camera_preview_cover";

    /** Minecraft's own field of view for its hands' pass, which the first-person layer is drawn in. */
    private static final double VANILLA_HANDS_FOV = 70.0;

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
        // the switch's own state; what the camera is for decides which of it shows (see shownOf)
        ViewPerspective[] chosen = {ViewPerspective.THIRD_PERSON_BACK};
        Supplier<ViewPerspective> shownView = () -> shownOf(camera.perspective, chosen[0]);
        BooleanSupplier firstPerson = () -> shownView.get() == ViewPerspective.FIRST_PERSON;
        CameraView view = new CameraView();
        ScenePreview picture = new ScenePreview(
                        context,
                        () -> camera.restView(
                                !firstPerson.getAsBoolean(),
                                shownView.get() == ViewPerspective.THIRD_PERSON_FRONT,
                                view))
                // first person as the game draws it (doc 67): the body's first-person objects, its layer at the
                // camera's first-person field of view, Minecraft's 70 when that says nothing
                .lookingOutOfTheBody(
                        firstPerson, () -> camera.firstPersonFov > 0f ? camera.firstPersonFov : VANILLA_HANDS_FOV);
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
        // in the picture's place when another camera is the one looked through in this perspective: a picture of
        // this one would be one the game never shows
        Label coverLabel = new Label();
        coverLabel.setId(COVER_ID);
        // wrapped: a long camera name in a small frame would otherwise be cut off, and it is the point of the line
        coverLabel.textStyle(style -> style.textColor(CAPTION)
                .textShadow(true)
                .textWrap(TextWrap.WRAP)
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER));
        coverLabel.layout(l -> {
            l.flex(1);
            l.minWidth(0);
            l.minHeight(0);
            l.paddingAll(4);
        });
        coverLabel.style(style -> style.backgroundTexture(new ColorRectTexture(LETTERBOX)));
        coverLabel.setDisplay(false);

        // a switch for a camera that looks different in more than one view; one for first person just says so. On in
        // the game's F5 order: first person, behind, in front
        Button perspective = new Button();
        perspective.setText(perspectiveKey(shownView.get()), true);
        perspective.setOnClick(e -> chosen[0] = nextOf(camera.perspective, shownView.get()));
        perspective.setId(PERSPECTIVE_ID);
        perspective.layout(l -> {
            l.height(FOOTER);
            l.flexShrink(0);
        });
        perspective.style(
                style -> style.tooltips(Component.translatable("es.overlay.camera_preview.perspective.tips")));
        Label fixedPerspective = new Label();
        fixedPerspective.setId(FIXED_PERSPECTIVE_ID);
        // as wide as its word, which the layout does not measure on its own
        fixedPerspective.textStyle(style ->
                style.textColor(CAPTION).textShadow(true).adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
        fixedPerspective.layout(l -> {
            l.height(10);
            l.flexShrink(0);
        });

        Label fov = new Label();
        fov.setId(FOV_ID);
        // the caption can be wider than a small frame: cut at its box and rolled under the mouse. Aligned right, a line
        // wider than its box starts left of it, over the word beside it — so one that does not fit is aligned left
        // (on the tick, below)
        fov.textStyle(style -> style.textColor(CAPTION)
                .textShadow(true)
                .textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.RIGHT)
                .textAlignVertical(Vertical.CENTER));
        fov.layout(l -> {
            l.flex(1);
            l.minWidth(0);
            l.height(10);
        });
        fov.style(style -> style.overflowVisible(false));

        UIElement footer = new UIElement();
        footer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(FOOTER);
            // wide enough that the word and the caption beside it do not read as one phrase
            l.gapAll(6);
        });
        footer.addChildren(perspective, fixedPerspective, fov);

        UIElement content = new UIElement();
        content.layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(GAP);
        });
        // the cover in the whole picture area's place, not beside the picture in it
        content.addChildren(stage, coverLabel, footer);
        // On the tick rather than once: the frame is sized by the author and the game window by the
        // player, and the picture has to be that window's shape inside this frame
        float[] fitted = {-1f, -1f};
        String[] said = {""};
        String[] covered = {""};
        ViewPerspective[] shown = {null};
        Runnable follow = () -> {
            // the camera's perspective can be changed in the inspector while this is up
            ViewPerspective nowView = shownView.get();
            boolean now = nowView == ViewPerspective.FIRST_PERSON;
            if (nowView != shown[0]) {
                shown[0] = nowView;
                perspective.setText(perspectiveKey(nowView), true);
                fixedPerspective.setText(perspectiveKey(nowView), true);
            }
            boolean switchable = camera.perspective != PerspectiveFilter.FIRST_PERSON;
            perspective.setDisplay(switchable);
            fixedPerspective.setDisplay(!switchable);
            String cover = coverText(camera, owner, nowView);
            if (!cover.equals(covered[0])) {
                covered[0] = cover;
                coverLabel.setText(cover, false);
            }
            stage.setDisplay(cover.isEmpty());
            coverLabel.setDisplay(!cover.isEmpty());
            float window = ScenePreview.gameAspect();
            float roomWidth = stage.getSizeWidth();
            float roomHeight = stage.getSizeHeight();
            if (roomWidth > 0f && roomHeight > 0f) {
                float windowWidth = Math.min(roomWidth, roomHeight * window);
                float windowHeight = windowWidth / window;
                // a camera constraining its aspect ratio: its film inside the window's shape, the rest bars, as the
                // game draws it; the lens's angle spans the film's height there too
                float film = camera.filmAspect();
                float width = windowWidth * CameraView.pictureWidth(film, window);
                float height = windowHeight * CameraView.pictureHeight(film, window);
                if (Math.abs(fitted[0] - width) > 0.5f || Math.abs(fitted[1] - height) > 0.5f) {
                    fitted[0] = width;
                    fitted[1] = height;
                    picture.layout(l -> {
                        l.width(width);
                        l.height(height);
                    });
                }
            }
            String caption = caption(camera, now);
            if (!caption.equals(said[0])) {
                said[0] = caption;
                fov.setText(caption, false);
            }
            Horizontal align = captionFits(fov, caption) ? Horizontal.RIGHT : Horizontal.LEFT;
            if (fov.getTextStyle().textAlignHorizontal() != align) {
                fov.textStyle(style -> style.textAlignHorizontal(align));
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

    /** The view shown for what a camera is for: first person only, behind or in front, or any of the three. */
    private static ViewPerspective shownOf(PerspectiveFilter filter, ViewPerspective chosen) {
        return switch (filter) {
            case FIRST_PERSON -> ViewPerspective.FIRST_PERSON;
            case THIRD_PERSON ->
                chosen == ViewPerspective.THIRD_PERSON_FRONT ? chosen : ViewPerspective.THIRD_PERSON_BACK;
            case ANY -> chosen;
        };
    }

    private static ViewPerspective nextOf(PerspectiveFilter filter, ViewPerspective now) {
        return switch (now) {
            case FIRST_PERSON -> ViewPerspective.THIRD_PERSON_BACK;
            case THIRD_PERSON_BACK -> ViewPerspective.THIRD_PERSON_FRONT;
            default ->
                filter == PerspectiveFilter.ANY ? ViewPerspective.FIRST_PERSON : ViewPerspective.THIRD_PERSON_BACK;
        };
    }

    private static String perspectiveKey(ViewPerspective shown) {
        return switch (shown) {
            case FIRST_PERSON -> "es.overlay.camera_preview.first_person";
            case THIRD_PERSON_FRONT -> "es.overlay.camera_preview.third_person_front";
            default -> "es.overlay.camera_preview.third_person";
        };
    }

    /** Whether the caption fits its box as it is now laid out. */
    private static boolean captionFits(Label fov, String caption) {
        float wide = fov.getFont().width(caption) * fov.getTextStyle().fontSize() / fov.getFont().lineHeight;
        return wide <= fov.getContentWidth();
    }

    /** "FOV 70°", and whose it is: the angle the lens renders at, which a Focal Length sets over Field Of View. */
    private static String caption(CameraComponent camera, boolean firstPerson) {
        float lens = camera.lensFov();
        String degrees = String.format(Locale.ROOT, "%.0f", ScenePreview.lensFov(lens));
        Component world = Component.translatable(
                lens > 0f ? "es.overlay.camera_preview.fov" : "es.overlay.camera_preview.fov_player", degrees);
        if (!firstPerson) {
            return world.getString();
        }
        // the first-person layer has a field of view of its own, Minecraft's hands' 70 unless the camera says another
        String layer = String.format(
                Locale.ROOT, "%.0f", camera.firstPersonFov > 0f ? camera.firstPersonFov : VANILLA_HANDS_FOV);
        return Component.translatable("es.overlay.camera_preview.layer_fov", world, layer)
                .getString();
    }

    /**
     * What stands in for the picture when this camera is not the one looked through in the perspective shown — another
     * of the prefab's is — or empty when it is.
     */
    private static String coverText(CameraComponent camera, ESObject owner, ViewPerspective shown) {
        CameraComponent inCharge = CameraComponent.inChargeIn(owner.root(), shown);
        // none at all only for the tick a camera is switched off, which closes this overlay: its picture is left up
        ESObject other = inCharge == null || inCharge == camera ? null : inCharge.owner();
        if (other == null) {
            return "";
        }
        return Component.translatable(
                        "es.overlay.camera_preview.not_in_charge",
                        Component.translatable(perspectiveKey(shown)),
                        other.name())
                .getString();
    }
}
