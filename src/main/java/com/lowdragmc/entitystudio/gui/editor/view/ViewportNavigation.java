package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * How a preview viewport's camera is driven beyond LDLib2's own drags: the clickable {@link ViewAxes}, the views along
 * the axes (Unreal's Alt+H/J/K, perspective on Alt+G), F to frame what is selected, the wheel zooming by a fraction of
 * the distance, and the snap steps ({@link ViewportSnap}) given to the viewport's gizmo.
 *
 * <p>A view along an axis turns the camera there over a quarter second and then goes orthographic, as Blender's Auto
 * Perspective does; turning the camera away from it goes back to perspective. An orthographic view the author picked
 * themselves stays orthographic.
 */
public final class ViewportNavigation {

    /**
     * Where the eye stands, looking back at the middle. A prefab faces -Z with +X to its right, so Front looks at its
     * face and Left at its left side.
     */
    public enum View {
        FRONT(0, 0, -1),
        BACK(0, 0, 1),
        LEFT(-1, 0, 0),
        RIGHT(1, 0, 0),
        TOP(0, 1, 0),
        BOTTOM(0, -1, 0);

        private final Vector3f toEye;

        View(float x, float y, float z) {
            this.toEye = new Vector3f(x, y, z);
        }

        public Vector3f toEye() {
            return new Vector3f(toEye);
        }

        /** Whether the eye stands on the positive end of its axis: those ends are the labelled ones. */
        boolean positive() {
            return toEye.x + toEye.y + toEye.z > 0f;
        }

        /** The view from the other end of the same axis. */
        public View opposite() {
            return switch (this) {
                case FRONT -> BACK;
                case BACK -> FRONT;
                case LEFT -> RIGHT;
                case RIGHT -> LEFT;
                case TOP -> BOTTOM;
                case BOTTOM -> TOP;
            };
        }

        String axisLabel() {
            return toEye.x != 0f ? "X" : toEye.y != 0f ? "Y" : "Z";
        }

        public String nameKey() {
            return "es.viewport.view." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** How long a turn to a view or a framing takes. */
    private static final long TURN_NANOS = 250_000_000L;
    /** One wheel notch moves the camera this fraction of the way in or out. */
    private static final float WHEEL_STEP = 1.15f;
    /** Scene's own drag limit: straight up or straight down has no up on screen. */
    private static final float MAX_PITCH = 89.9f;

    private static final String PROJECTION_CLASS = "__ui-editor-view_header-projection-mode__";

    private final SceneEditor editor;
    private final Scene scene;
    private final Supplier<PreviewCamera.@Nullable Framing> focus;

    @Nullable
    private final Selector<Boolean> projection;

    @Nullable
    private Turn turn;
    /** Orthographic because a view along an axis was picked: perspective again once the camera turns from it. */
    private boolean autoOrtho;

    private float autoYaw;
    private float autoPitch;

    /**
     * The view along an axis a turn last ended on, and at what yaw and pitch: the camera looks along it while it still
     * stands there, as Blender's view stays Top until it is turned by hand, however little.
     */
    @Nullable
    private View shown;

    private float shownYaw;
    private float shownPitch;

    /** Where the camera stood when the viewport was made: what {@link #resetCamera} turns back to. */
    private final float homeYaw;

    private final float homePitch;
    private final Vector3f homeCenter;
    private final float homeZoom;
    private final boolean homeOrtho;

    private record Turn(
            long start,
            float fromYaw,
            float fromPitch,
            float toYaw,
            float toPitch,
            Vector3f fromCenter,
            Vector3f toCenter,
            float fromZoom,
            float toZoom,
            boolean orthoAtEnd,
            @Nullable View view) {}

    private ViewportNavigation(SceneEditor editor, Supplier<PreviewCamera.@Nullable Framing> focus) {
        this.editor = editor;
        this.scene = editor.scene;
        this.focus = focus;
        this.projection = findProjection(editor.topBar);
        this.homeYaw = scene.getRotationYaw();
        this.homePitch = scene.getRotationPitch();
        this.homeCenter = new Vector3f(scene.getCenter());
        this.homeZoom = scene.getZoom();
        this.homeOrtho = scene.isUseOrtho();
    }

    /**
     * Puts the triad on {@code editor}'s scene and its wheel and snap steps on the viewport.
     *
     * @param focus what F frames: the selection, or everything when nothing is selected; null frames nothing
     */
    public static ViewportNavigation install(SceneEditor editor, Supplier<PreviewCamera.@Nullable Framing> focus) {
        ViewportNavigation navigation = new ViewportNavigation(editor, focus);
        editor.scene.addChild(new ViewAxes(navigation));
        // a capture listener on the editor, so it runs before the scene's own, which steps half a block whatever the
        // distance (and, added later, before the editor's own too: a listener list is newest first)
        editor.addEventListener(UIEvents.MOUSE_WHEEL, navigation::onWheel, true);
        editor.addEventListener(UIEvents.TICK, e -> ViewportSnap.applyTo(editor.getTransformGizmo()));
        return navigation;
    }

    /** F on a viewport whose selection is what its gizmo is on: that, or the whole of {@code root} with nothing on it. */
    public static Supplier<PreviewCamera.@Nullable Framing> gizmoOr(
            SceneEditor editor, Supplier<@Nullable ESObject> root) {
        return () -> {
            ITransform target = editor.getTransformGizmo().getTargetTransform();
            if (target != null) {
                return new PreviewCamera.Framing(new Vector3f(target.position()), PreviewCamera.CLOSEST);
            }
            ESObject whole = root.get();
            return whole == null ? null : PreviewCamera.framing(whole);
        };
    }

    /** F on a viewport with a selection of objects: the selected one and what hangs under it. */
    public static Supplier<PreviewCamera.@Nullable Framing> subtree(Supplier<@Nullable ESObject> selected) {
        return () -> {
            ESObject object = selected.get();
            return object == null ? null : PreviewCamera.framing(object);
        };
    }

    /** The navigation installed on {@code editor}, or null. */
    @Nullable
    public static ViewportNavigation of(@Nullable SceneEditor editor) {
        if (editor == null) {
            return null;
        }
        for (UIElement child : editor.scene.getChildren()) {
            if (child instanceof ViewAxes axes) {
                return axes.navigation();
            }
        }
        return null;
    }

    public Scene scene() {
        return scene;
    }

    public SceneEditor editor() {
        return editor;
    }

    /** Turns the camera to look from {@code view}'s side, then goes orthographic unless the author chose it already. */
    public void look(View view) {
        Vector3f toEye = view.toEye();
        float yaw;
        float pitch;
        if (toEye.y != 0f) {
            // straight down or up keeps the heading, squared to the nearest axis so the grid lines run straight
            yaw = Math.round(scene.getRotationYaw() / 90f) * 90f;
            pitch = toEye.y > 0f ? MAX_PITCH : -MAX_PITCH;
        } else {
            yaw = (float) Math.toDegrees(Math.atan2(toEye.z, toEye.x));
            pitch = 0f;
        }
        boolean chosenOrtho = scene.isUseOrtho() && !autoOrtho;
        startTurn(yaw, pitch, new Vector3f(scene.getCenter()), scene.getZoom(), !chosenOrtho, view);
    }

    /** Unreal's Alt+G: the perspective view, from wherever the camera is. */
    public void perspective() {
        finishTurn();
        autoOrtho = false;
        setOrtho(false);
    }

    /**
     * The view along an axis the camera was turned to and has not been turned from since, or null: the middle of the
     * triad then turns it round to the opposite side.
     */
    @Nullable
    public View alignedView() {
        return turn == null
                        && shown != null
                        && scene.getRotationYaw() == shownYaw
                        && scene.getRotationPitch() == shownPitch
                ? shown
                : null;
    }

    /** The middle of the triad: perspective to orthographic or back, chosen by the author. */
    public void toggleProjection() {
        finishTurn();
        autoOrtho = false;
        setOrtho(!scene.isUseOrtho());
    }

    /**
     * Unreal's F: moves the camera to hold what is selected, or everything when nothing is, without turning it.
     *
     * @return whether there was anything to frame
     */
    public boolean frameFocus() {
        PreviewCamera.Framing framing = focus.get();
        if (framing == null) {
            return false;
        }
        frame(framing);
        return true;
    }

    /** Moves the camera to hold {@code framing}, without turning it, as {@link #frameFocus} does. */
    public void frame(PreviewCamera.Framing framing) {
        Turn running = turn;
        float yaw = running != null ? running.toYaw() : scene.getRotationYaw();
        float pitch = running != null ? running.toPitch() : scene.getRotationPitch();
        startTurn(
                yaw,
                pitch,
                framing.center(),
                framing.zoom(),
                running != null && running.orthoAtEnd(),
                running != null ? running.view() : null);
    }

    /** Turns the camera back to where it stood when the viewport was made, in the projection it had then. */
    public void resetCamera() {
        finishTurn();
        autoOrtho = false;
        setOrtho(homeOrtho);
        startTurn(homeYaw, homePitch, homeCenter, homeZoom, false, null);
    }

    /** Whether a turn is still running. */
    public boolean isTurning() {
        return turn != null;
    }

    /** Whether the view is orthographic only because an axis was picked. */
    public boolean isAutoOrtho() {
        return autoOrtho;
    }

    /** @param view the view along an axis the turn ends on, or null for a turn to anywhere else */
    private void startTurn(
            float yaw, float pitch, Vector3f center, float zoom, boolean orthoAtEnd, @Nullable View view) {
        turn = new Turn(
                System.nanoTime(),
                scene.getRotationYaw(),
                scene.getRotationPitch(),
                yaw,
                pitch,
                new Vector3f(scene.getCenter()),
                new Vector3f(center),
                scene.getZoom(),
                zoom,
                orthoAtEnd,
                view);
    }

    private void finishTurn() {
        if (turn != null) {
            step(1f);
        }
    }

    /** Once a frame, from the triad's draw: runs the turn, and leaves an automatic orthographic view turned away from. */
    void update() {
        if (turn != null) {
            step(Math.min(1f, (System.nanoTime() - turn.start()) / (float) TURN_NANOS));
        } else if (autoOrtho
                && (!scene.isUseOrtho()
                        || scene.getRotationYaw() != autoYaw
                        || scene.getRotationPitch() != autoPitch)) {
            autoOrtho = false;
            setOrtho(false);
        }
        if (projection != null && !Boolean.valueOf(scene.isUseOrtho()).equals(projection.getValue())) {
            projection.setValue(scene.isUseOrtho(), false);
        }
    }

    private void step(float t) {
        Turn running = turn;
        if (running == null) {
            return;
        }
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        float yawDelta = Mth.wrapDegrees(running.toYaw() - running.fromYaw());
        float yaw = t >= 1f ? running.toYaw() : running.fromYaw() + yawDelta * eased;
        float pitch = Mth.lerp(eased, running.fromPitch(), running.toPitch());
        // a new vector each time: the scene keeps the one it is handed
        scene.setCenter(new Vector3f(running.fromCenter()).lerp(running.toCenter(), eased));
        scene.setZoom(Mth.lerp(eased, running.fromZoom(), running.toZoom()));
        scene.setCameraYawAndPitch(yaw, pitch);
        if (t >= 1f) {
            turn = null;
            if (running.view() != null) {
                shown = running.view();
                shownYaw = scene.getRotationYaw();
                shownPitch = scene.getRotationPitch();
            }
            if (running.orthoAtEnd()) {
                setOrtho(true);
                autoOrtho = true;
                autoYaw = yaw;
                autoPitch = pitch;
            }
        }
    }

    private void onWheel(UIEvent event) {
        // the right button held makes the wheel the fly speed: the editor's own listener, after this one, has it
        if (editor.isCameraMoving()
                || event.propagationStopped
                || event.target != scene
                || !scene.isIntractable()
                || !scene.isScalable()
                || event.deltaY == 0) {
            return;
        }
        finishTurn();
        float zoom = event.deltaY > 0 ? scene.getZoom() / WHEEL_STEP : scene.getZoom() * WHEEL_STEP;
        scene.setZoom(Mth.clamp(zoom, 0.1f, 999f));
        event.stopPropagation();
    }

    private void setOrtho(boolean ortho) {
        if (scene.isUseOrtho() != ortho) {
            scene.useOrtho(ortho);
        }
        if (projection != null) {
            projection.setValue(ortho, false);
        }
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static Selector<Boolean> findProjection(UIElement bar) {
        for (UIElement child : bar.getChildren()) {
            if (child instanceof Selector<?> selector && child.hasClass(PROJECTION_CLASS)) {
                return (Selector<Boolean>) selector;
            }
        }
        return null;
    }
}
