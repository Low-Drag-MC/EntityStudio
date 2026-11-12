package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>Which way the camera is facing</b> — the small XYZ triad in the bottom-left corner of every
 * 3D viewport (Unreal's, Blender's, Unity's), drawn over a {@link Scene}.
 *
 * <p>Three world axes rotated into view space and projected orthographically, farthest first so
 * the nearer ones draw on top; only the positive halves, labelled, as Unreal draws them. Minecraft's
 * frame: X east (red), Y up (green), Z south (blue) — the same colours the ground grid gives the X
 * and Z lines, so the two agree at a glance.
 *
 * <p>The basis comes from the scene's yaw and pitch, the same numbers its own camera is placed
 * from ({@code WorldSceneRenderer.setCameraLookAt}), so it is right in orthographic views too,
 * where the renderer's eye position is a formality. Not hit-tested: it is a readout, never a
 * control.
 */
public final class ViewAxes extends UIElement {

    private static final int SIZE = 36;
    private static final float ARM = 12f;
    private static final int COLOR_X = 0xFFE05A5A;
    private static final int COLOR_Y = 0xFF6ACC5A;
    private static final int COLOR_Z = 0xFF5A8AE0;
    private static final float LABEL_SCALE = 0.6f;

    private final Scene scene;

    public ViewAxes(Scene scene) {
        this.scene = scene;
        addClass("es-view-axes");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(2);
            l.bottom(2);
            l.width(SIZE);
            l.height(SIZE);
        });
        setAllowHitTest(false);
    }

    /** Puts the triad on a scene, bottom-left. */
    public static ViewAxes attachTo(Scene scene) {
        ViewAxes axes = new ViewAxes(scene);
        scene.addChild(axes);
        return axes;
    }

    /**
     * The camera basis for a yaw and pitch, in the renderer's own convention: the eye sits on
     * {@code normalize(cos yaw, tan pitch, sin yaw)} from the target, looking back at it, with the
     * world's Y as up.
     *
     * @return right, up, forward — forward points <i>into</i> the screen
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

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        super.drawBackgroundAdditional(context);
        Vector3f[] basis = basis(scene.getRotationYaw(), scene.getRotationPitch());
        float ox = getPositionX() + SIZE / 2f;
        float oy = getPositionY() + SIZE / 2f;
        // farthest first, so the axis pointing at the viewer is drawn over the others
        List<float[]> arms = new ArrayList<>(3);
        arms.add(project(basis, 1f, 0f, 0f, COLOR_X));
        arms.add(project(basis, 0f, 1f, 0f, COLOR_Y));
        arms.add(project(basis, 0f, 0f, 1f, COLOR_Z));
        arms.sort((a, b) -> Float.compare(b[2], a[2]));
        String[] labels = {"X", "Y", "Z"};
        for (float[] arm : arms) {
            int color = (int) arm[3];
            float tx = ox + arm[0] * ARM;
            float ty = oy + arm[1] * ARM;
            DrawerHelper.drawLines(
                    context.graphics, List.of(new Vector2f(ox, oy), new Vector2f(tx, ty)), color, color, 1.2f);
            String label = labels[(int) arm[4]];
            DrawerHelper.drawText(
                    context.graphics, label, tx + arm[0] * 4f - 2f, ty + arm[1] * 4f - 3f, LABEL_SCALE, color);
        }
    }

    /** Screen x, screen y (down), depth (positive = away), colour, axis index. */
    private static float[] project(Vector3f[] basis, float x, float y, float z, int color) {
        Vector3f axis = new Vector3f(x, y, z);
        float sx = axis.dot(basis[0]);
        float sy = -axis.dot(basis[1]);
        float depth = axis.dot(basis[2]);
        int index = x > 0f ? 0 : y > 0f ? 1 : 2;
        return new float[] {sx, sy, depth, color, index};
    }
}
