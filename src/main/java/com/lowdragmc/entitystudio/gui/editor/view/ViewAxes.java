package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Which way the camera is facing, and a way to turn it: the XYZ triad in the bottom-left corner of every preview
 * viewport, as Blender's navigation gizmo and Unity's scene gizmo are. A click on an axis looks along it (from its
 * side), a click on the middle switches between perspective and orthographic ({@link ViewportNavigation}) — or, while
 * the camera looks along an axis, turns it round to look from the other end, as Blender's does.
 *
 * <p>Six handles, as theirs: the positive ends labelled, the negative ends rings. Minecraft's frame: X east (red), Y up
 * (green), Z south (blue), the colours the ground grid gives the X and Z lines. Drawn farthest first, so the handle
 * nearest the viewer is on top, and picked the same way.
 *
 * <p>The basis comes from the scene's yaw and pitch, the same numbers its own camera is placed from
 * ({@code WorldSceneRenderer.setCameraLookAt}), so it is right in orthographic views too, where the renderer's eye
 * position is a formality.
 */
public final class ViewAxes extends UIElement {

    private static final int SIZE = 46;
    private static final float ARM = 15f;
    private static final float HEAD = 4.5f;
    private static final float TAIL = 3.5f;
    private static final float MIDDLE = 2.5f;
    /** How near a click must land to a handle, in pixels. */
    private static final float PICK = 6f;

    private static final int COLOR_X = 0xFFE05A5A;
    private static final int COLOR_Y = 0xFF6ACC5A;
    private static final int COLOR_Z = 0xFF5A8AE0;
    private static final int COLOR_MIDDLE = 0xFFB0B0B0;
    private static final int COLOR_HOVER = 0xFFFFFFFF;
    private static final float LABEL_SCALE = 0.6f;

    private final ViewportNavigation navigation;

    @Nullable
    private Handle hovered;

    /**
     * One clickable place on the triad: an axis end, or the middle ({@code view} null).
     *
     * @param x     screen offset from the middle
     * @param y     screen offset from the middle, down
     * @param depth positive is away from the viewer
     */
    public record Handle(@Nullable ViewportNavigation.View view, float x, float y, float depth) {}

    ViewAxes(ViewportNavigation navigation) {
        this.navigation = navigation;
        addClass("es-view-axes");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(2);
            l.bottom(2);
            l.width(SIZE);
            l.height(SIZE);
        });
        addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
    }

    public ViewportNavigation navigation() {
        return navigation;
    }

    /**
     * The camera basis for a yaw and pitch, in the renderer's own convention: the eye sits on
     * {@code normalize(cos yaw, tan pitch, sin yaw)} from the target, looking back at it, with the
     * world's Y as up.
     *
     * @return right, up, forward — forward points into the screen
     */
    static Vector3f[] basis(float yawDegrees, float pitchDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        Vector3f toEye =
                new Vector3f((float) Math.cos(yaw), (float) Math.tan(pitch), (float) Math.sin(yaw)).normalize();
        Vector3f forward = new Vector3f(toEye).negate();
        Vector3f up = new Vector3f(0f, 1f, 0f);
        Vector3f right = new Vector3f(forward).cross(up);
        if (right.lengthSquared() < 1e-8f) {
            right.set(0f, 0f, -1f); // looking straight down: any horizontal right will do
        }
        right.normalize();
        Vector3f cameraUp = new Vector3f(right).cross(forward).normalize();
        return new Vector3f[] {right, cameraUp, forward};
    }

    /** Every handle where it is drawn now, farthest first. */
    public List<Handle> handles() {
        Scene scene = navigation.scene();
        Vector3f[] basis = basis(scene.getRotationYaw(), scene.getRotationPitch());
        List<Handle> handles = new ArrayList<>(7);
        for (ViewportNavigation.View view : ViewportNavigation.View.values()) {
            Vector3f axis = view.toEye();
            handles.add(new Handle(view, axis.dot(basis[0]) * ARM, -axis.dot(basis[1]) * ARM, axis.dot(basis[2])));
        }
        handles.add(new Handle(null, 0f, 0f, 0f));
        handles.sort(Comparator.comparingDouble(handle -> -handle.depth()));
        return handles;
    }

    /**
     * The handle under a point given relative to the triad's middle, nearest the viewer among those in reach; the middle
     * itself on its own dot, whatever axis points at the viewer through it (that one is the view already shown).
     */
    @Nullable
    Handle pick(float x, float y) {
        if (x * x + y * y <= (MIDDLE + 1.5f) * (MIDDLE + 1.5f)) {
            return new Handle(null, 0f, 0f, 0f);
        }
        Handle best = null;
        for (Handle handle : handles()) { // farthest first: a later one in reach is nearer the viewer
            float dx = x - handle.x();
            float dy = y - handle.y();
            if (dx * dx + dy * dy <= PICK * PICK) {
                best = handle;
            }
        }
        return best;
    }

    /** The middle of the triad on screen. */
    public Vector2f middle() {
        return new Vector2f(getPositionX() + SIZE / 2f, getPositionY() + SIZE / 2f);
    }

    /**
     * Only a handle takes the mouse: the rest of the corner is the viewport's, to click away a selection in or to start
     * turning the camera from.
     */
    @Override
    public boolean isIntersectWithPoint(double localX, double localY) {
        if (!super.isIntersectWithPoint(localX, localY)) {
            return false;
        }
        Vector2f middle = middle();
        return pick((float) localX - middle.x, (float) localY - middle.y) != null;
    }

    private void onMouseDown(UIEvent event) {
        if (event.button != 0) {
            return;
        }
        Vector2f middle = middle();
        Handle handle = pick(event.x - middle.x, event.y - middle.y);
        if (handle == null) {
            return;
        }
        // the triad's, not the scene's: a click on a handle must not start turning the camera by hand
        event.stopPropagation();
        // looking along an axis, its end pointing at you sits on the middle: as in Blender, a click on either turns
        // round to the other end
        ViewportNavigation.View aligned = navigation.alignedView();
        if (handle.view() != null) {
            navigation.look(handle.view() == aligned ? aligned.opposite() : handle.view());
        } else if (aligned != null) {
            navigation.look(aligned.opposite());
        } else {
            navigation.toggleProjection();
        }
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        super.drawBackgroundAdditional(context);
        navigation.update();
        Vector2f middle = middle();
        hovered = isHover() ? pick(context.localMouseX - middle.x, context.localMouseY - middle.y) : null;
        GuiGraphics graphics = context.graphics;
        for (Handle handle : handles()) {
            float x = middle.x + handle.x();
            float y = middle.y + handle.y();
            boolean hover = hovered != null && hovered.view() == handle.view();
            if (handle.view() == null) {
                disc(graphics, x, y, MIDDLE, hover ? COLOR_HOVER : COLOR_MIDDLE);
                continue;
            }
            int color = colorOf(handle.view());
            if (handle.view().positive()) {
                DrawerHelper.drawLines(graphics, List.of(new Vector2f(middle), new Vector2f(x, y)), color, color, 1.4f);
                disc(graphics, x, y, HEAD, color);
                if (hover) {
                    ring(graphics, x, y, HEAD + 1f, COLOR_HOVER);
                }
                String label = handle.view().axisLabel();
                DrawerHelper.drawText(graphics, label, x - 1.6f, y - 2.4f, LABEL_SCALE, 0xFF202020, false);
            } else {
                disc(graphics, x, y, TAIL, (color & 0x00FFFFFF) | 0x66000000);
                ring(graphics, x, y, TAIL, hover ? COLOR_HOVER : color);
            }
        }
        if (hovered != null && getModularUI() != null) {
            ViewportNavigation.View aligned = navigation.alignedView();
            Component tip = hovered.view() != null
                    ? Component.translatable(
                            (hovered.view() == aligned ? aligned.opposite() : hovered.view()).nameKey())
                    : aligned != null
                            ? Component.translatable(aligned.opposite().nameKey())
                            : Component.translatable(
                                    navigation.scene().isUseOrtho()
                                            ? "es.viewport.view.to_perspective"
                                            : "es.viewport.view.to_ortho");
            getModularUI().setHoverTooltip(List.of(tip), ItemStack.EMPTY, null, null);
        }
    }

    private static int colorOf(ViewportNavigation.View view) {
        Vector3f axis = view.toEye();
        return axis.x != 0f ? COLOR_X : axis.y != 0f ? COLOR_Y : COLOR_Z;
    }

    /** A filled circle, one pixel row at a time: small enough that rows are all it takes. */
    private static void disc(GuiGraphics graphics, float x, float y, float radius, int color) {
        for (float dy = -radius + 0.5f; dy < radius; dy += 1f) {
            float half = (float) Math.sqrt(radius * radius - dy * dy);
            DrawerHelper.drawSolidRect(graphics, x - half, y + dy - 0.5f, half * 2f, 1f, color);
        }
    }

    private static void ring(GuiGraphics graphics, float x, float y, float radius, int color) {
        List<Vector2f> points = new ArrayList<>(17);
        for (int i = 0; i <= 16; i++) {
            double angle = Math.PI * 2 * i / 16;
            points.add(new Vector2f(x + (float) Math.cos(angle) * radius, y + (float) Math.sin(angle) * radius));
        }
        DrawerHelper.drawLines(graphics, points, color, color, 1f);
    }
}
