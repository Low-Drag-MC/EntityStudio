package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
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
 * new lines in at the far edge instead of revealing an end.
 *
 * <p><b>Two levels, not one.</b> Spacing follows the zoom in decades, and the first version drew
 * one level of it: close in, that was 0.1-unit cells out to 2.4 units and then nothing — a model
 * standing on a small mat in a void, which read as floating. Now the fine level is drawn inside a
 * coarse level ten times its size (Blender's and Unity's grids do the same), so a close-up still
 * shows the floor reaching to the horizon, and a wide shot still counts its cells.
 *
 * <p><b>Orthographic views are a depth slab</b>, not a frustum: the scene's ortho box is
 * {@code ±zoom} deep about the target, and anything beyond is clipped — which cut the grid off in a
 * straight line where the floor left the box. Lines now fade to nothing as they approach the slab's
 * depth, so the floor ends the way it ends in perspective: by fading, not by being sliced.
 */
public final class PreviewGrid {

    /** Cells from the centre to the patch edge, per axis, per level. */
    private static final int HALF_CELLS = 24;
    /** Segments each line is split into — the radial alpha falloff is per-vertex. */
    private static final int SEGMENTS = 12;
    /** The coarse level's patch never grows past this, whatever the zoom. */
    private static final float MAX_EXTENT = 600f;

    private static final int MINOR_COLOR = 0xFF8A8A8A;
    /** Every tenth line, so the eye can count cells. */
    private static final int MAJOR_COLOR = 0xFFC4C4C4;

    private static final int AXIS_X_COLOR = 0xFFE06A6A;
    private static final int AXIS_Z_COLOR = 0xFF6A8AE0;
    /**
     * The scene's orthographic range multiplier — {@code Scene.range}, which has no getter and which
     * no viewport here ever changes from its default of 1.
     */
    private static final float ORTHO_RANGE = 1f;

    private PreviewGrid() {}

    /** Draws the grid for a scene: its target, zoom, projection and view direction all come from it. */
    public static void draw(PoseStack poseStack, MultiBufferSource buffers, Scene scene) {
        float depthLimit = scene.isUseOrtho() ? scene.getZoom() * ORTHO_RANGE : Float.POSITIVE_INFINITY;
        Vector3f forward = ViewAxes.basis(scene.getRotationYaw(), scene.getRotationPitch())[2];
        draw(poseStack, buffers, scene.getCenter(), scene.getZoom(), forward, depthLimit);
    }

    /**
     * @param center     what the camera looks at — the patch follows it so the grid never runs out
     * @param zoom       the scene's camera distance; drives the cell size
     * @param forward    the view direction, for the depth fade
     * @param depthLimit how far along {@code forward}, either way from {@code center}, the view
     *                   still reaches — the ortho slab's half-depth, or infinity in perspective
     */
    public static void draw(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Vector3f center,
            float zoom,
            Vector3f forward,
            float depthLimit) {
        float fine = cellSize(zoom);
        float coarse = fine * 10f;
        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose pose = poseStack.last();
        Fade fade = new Fade(center, forward, depthLimit);
        // coarse first and fine over it: where they coincide (every tenth fine line) only the coarse
        // one is drawn, in the major colour, so the two levels never double a line
        level(consumer, pose, center, coarse, Math.min(coarse * HALF_CELLS, MAX_EXTENT), fade, 0f);
        level(consumer, pose, center, fine, fine * HALF_CELLS, fade, coarse);
    }

    /**
     * One level of the grid: lines every {@code step} out to {@code extent}, skipping those that
     * fall on a multiple of {@code skipEvery} (0 = skip none).
     */
    private static void level(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vector3f center,
            float step,
            float extent,
            Fade fade,
            float skipEvery) {
        int halfCells = Math.max(1, Math.round(extent / step));
        // snapping the patch origin to the spacing is what makes panning look like an endless grid
        // rather than a plate sliding along under the model
        float originX = Math.round(center.x / step) * step;
        float originZ = Math.round(center.z / step) * step;
        for (int i = -halfCells; i <= halfCells; i++) {
            // constant-x line: runs along Z, so at x=0 it IS the Z axis
            float x = originX + i * step;
            if (!onMultiple(x, skipEvery, step)) {
                line(
                        consumer,
                        pose,
                        x,
                        originZ - extent,
                        x,
                        originZ + extent,
                        colorOf(x, step, AXIS_Z_COLOR),
                        originX,
                        originZ,
                        extent,
                        false,
                        fade);
            }
            // constant-z line: runs along X
            float z = originZ + i * step;
            if (!onMultiple(z, skipEvery, step)) {
                line(
                        consumer,
                        pose,
                        originX - extent,
                        z,
                        originX + extent,
                        z,
                        colorOf(z, step, AXIS_X_COLOR),
                        originX,
                        originZ,
                        extent,
                        true,
                        fade);
            }
        }
    }

    private static boolean onMultiple(float coordinate, float of, float step) {
        if (of <= 0f) {
            return false;
        }
        return Math.abs(coordinate - Math.round(coordinate / of) * of) < step * 0.01f;
    }

    /** Decade-stepped cell size: keeps roughly 3–24 cells across the visible area at any zoom. */
    static float cellSize(float zoom) {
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
        return Math.abs(coordinate - Math.round(coordinate / decade) * decade) < epsilon ? MAJOR_COLOR : MINOR_COLOR;
    }

    /**
     * Emits one grid line as {@link #SEGMENTS} segments so the alpha can fall off with the
     * distance from the patch centre (vertex colours interpolate along a segment, but a single
     * segment could only fade linearly end to end).
     */
    private static void line(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            float x1,
            float z1,
            float x2,
            float z2,
            int color,
            float centreX,
            float centreZ,
            float extent,
            boolean alongX,
            Fade fade) {
        float prevX = x1, prevZ = z1;
        float prevAlpha = falloff(prevX, prevZ, centreX, centreZ, extent) * fade.at(prevX, prevZ);
        for (int s = 1; s <= SEGMENTS; s++) {
            float t = s / (float) SEGMENTS;
            float nextX = x1 + (x2 - x1) * t;
            float nextZ = z1 + (z2 - z1) * t;
            float nextAlpha = falloff(nextX, nextZ, centreX, centreZ, extent) * fade.at(nextX, nextZ);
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

    /** The depth fade: full inside the view's depth reach, gone at its limit. Identity in perspective. */
    private record Fade(Vector3f center, Vector3f forward, float depthLimit) {
        float at(float x, float z) {
            if (Float.isInfinite(depthLimit)) {
                return 1f;
            }
            float depth =
                    Math.abs((x - center.x) * forward.x + (0f - center.y) * forward.y + (z - center.z) * forward.z);
            float start = depthLimit * 0.7f;
            if (depth <= start) {
                return 1f;
            }
            if (depth >= depthLimit) {
                return 0f;
            }
            float t = (depthLimit - depth) / (depthLimit - start);
            return t * t;
        }
    }

    private static void vertex(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            float x,
            float z,
            int color,
            float alphaScale,
            boolean alongX) {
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
