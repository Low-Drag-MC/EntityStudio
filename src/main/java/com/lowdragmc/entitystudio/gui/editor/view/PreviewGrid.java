package com.lowdragmc.entitystudio.gui.editor.view;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Vector3f;

/**
 * The wireframe ground plane of a preview viewport — the orientation reference every DCC and
 * engine viewport has (Unity's grid, Unreal Persona's floor). Drawn on the y=0 plane, which is
 * where an imported model's feet sit.
 *
 * <p>"Infinite" without infinite geometry: the patch is re-centred on the camera target every
 * frame and snapped to the line spacing, and every line fades out radially — so panning slides
 * new lines in at the far edge instead of revealing an end. Spacing follows the zoom in decades,
 * so a close-up gets 0.1-unit cells and a wide shot 10-unit cells, and the grid never degenerates
 * into a solid fill or a single cross.
 */
public final class PreviewGrid {

    /** Cells from the centre to the patch edge, per axis. */
    private static final int HALF_CELLS = 24;
    /** Segments each line is split into — the radial alpha falloff is per-vertex. */
    private static final int SEGMENTS = 12;
    private static final int MINOR_COLOR = 0xFF8A8A8A;
    /** Every tenth line, so the eye can count cells. */
    private static final int MAJOR_COLOR = 0xFFC4C4C4;
    private static final int AXIS_X_COLOR = 0xFFE06A6A;
    private static final int AXIS_Z_COLOR = 0xFF6A8AE0;

    private PreviewGrid() {
    }

    /**
     * @param center what the camera looks at — the patch follows it so the grid never runs out
     * @param zoom   the scene's camera distance; drives the cell size
     */
    public static void draw(PoseStack poseStack, MultiBufferSource buffers, Vector3f center, float zoom) {
        float step = cellSize(zoom);
        float extent = step * HALF_CELLS;
        // snapping the patch origin to the spacing is what makes panning look like an endless grid
        // rather than a plate sliding along under the model
        float originX = Math.round(center.x / step) * step;
        float originZ = Math.round(center.z / step) * step;

        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose pose = poseStack.last();
        for (int i = -HALF_CELLS; i <= HALF_CELLS; i++) {
            // constant-x line: runs along Z, so at x=0 it IS the Z axis
            float x = originX + i * step;
            line(consumer, pose, x, originZ - extent, x, originZ + extent,
                    colorOf(x, step, AXIS_Z_COLOR), originX, originZ, extent, false);
            // constant-z line: runs along X
            float z = originZ + i * step;
            line(consumer, pose, originX - extent, z, originX + extent, z,
                    colorOf(z, step, AXIS_X_COLOR), originX, originZ, extent, true);
        }
    }

    /** Decade-stepped cell size: keeps roughly 3–24 cells across the visible area at any zoom. */
    private static float cellSize(float zoom) {
        float step = 1f;
        float distance = Math.max(0.01f, zoom);
        while (distance / step > HALF_CELLS && step < 100f) {
            step *= 10f;
        }
        while (distance / step < 3f && step > 0.01f) {
            step /= 10f;
        }
        return step;
    }

    /**
     * A line's colour from its own world coordinate (not from its patch index — the patch slides
     * with the camera, the decade rhythm must stay pinned to the world): the world axis wins,
     * then every tenth line, then plain.
     */
    private static int colorOf(float coordinate, float step, int axisColor) {
        float epsilon = step * 0.01f;
        if (Math.abs(coordinate) < epsilon) {
            return axisColor;
        }
        float decade = step * 10f;
        return Math.abs(coordinate - Math.round(coordinate / decade) * decade) < epsilon
                ? MAJOR_COLOR : MINOR_COLOR;
    }

    /**
     * Emits one grid line as {@link #SEGMENTS} segments so the alpha can fall off with the
     * distance from the patch centre (vertex colours interpolate along a segment, but a single
     * segment could only fade linearly end to end).
     */
    private static void line(VertexConsumer consumer, PoseStack.Pose pose,
                             float x1, float z1, float x2, float z2, int color,
                             float centreX, float centreZ, float extent, boolean alongX) {
        float prevX = x1, prevZ = z1;
        float prevAlpha = falloff(prevX, prevZ, centreX, centreZ, extent);
        for (int s = 1; s <= SEGMENTS; s++) {
            float t = s / (float) SEGMENTS;
            float nextX = x1 + (x2 - x1) * t;
            float nextZ = z1 + (z2 - z1) * t;
            float nextAlpha = falloff(nextX, nextZ, centreX, centreZ, extent);
            if (prevAlpha > 0.01f || nextAlpha > 0.01f) {
                vertex(consumer, pose, prevX, prevZ, color, prevAlpha, alongX);
                vertex(consumer, pose, nextX, nextZ, color, nextAlpha, alongX);
            }
            prevX = nextX;
            prevZ = nextZ;
            prevAlpha = nextAlpha;
        }
    }

    /**
     * Radial fade — this is what hides the finite extent. Flat across the inner core so the grid
     * near the subject stays at full strength, then squared falloff to nothing at the rim.
     */
    private static float falloff(float x, float z, float centreX, float centreZ, float extent) {
        float dx = (x - centreX) / extent;
        float dz = (z - centreZ) / extent;
        float distance = (float) Math.sqrt(dx * dx + dz * dz);
        if (distance <= 0.35f) {
            return 1f;
        }
        if (distance >= 1f) {
            return 0f;
        }
        float t = (1f - distance) / 0.65f;
        return t * t;
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float z,
                               int color, float alphaScale, boolean alongX) {
        int alpha = (int) (((color >>> 24) & 0xFF) * alphaScale);
        consumer.addVertex(pose, x, 0f, z)
                .setColor((color & 0x00FFFFFF) | (alpha << 24))
                // The lines shader reads the normal as the LINE DIRECTION (that is what vanilla's
                // renderLineBox feeds it) and expands the segment perpendicular to it in screen
                // space. Hand it anything else — a surface normal, say — and every segment is
                // shifted sideways instead of widened, which draws the grid as broken dashes.
                .setNormal(pose, alongX ? 1f : 0f, 0f, alongX ? 0f : 1f);
    }
}
