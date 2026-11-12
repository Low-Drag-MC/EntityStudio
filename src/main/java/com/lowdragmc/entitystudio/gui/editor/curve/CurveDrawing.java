package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.UISurface;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.joml.Vector2f;

/**
 * <b>How the curve editors draw</b> — lines and shapes whose edges fade out over one screen pixel, so a slope reads as a slope
 * and not as a staircase, and a handle is round.
 *
 * <p>Built here rather than taken from LDLib2: {@code DrawerHelper.drawLines} is a hard-edged quad per segment (a cubic segment
 * drawn a pixel at a time was a stair of them), and an {@code SDFRectTexture} smooths only inside its quad — the shape's own box
 * — so its straight edges, and a circle's four sides where it touches the box, come out cut; it also blends its edge twice, and
 * draws each shape on its own. Here every line and shape carries a fringe a pixel wide that fades to nothing — the segments of a
 * line joined at mitres, so that their fringes neither overlap nor gap — all in one batch.
 *
 * <p>Drawn on the render thread only: the scratch arrays are shared.
 */
public final class CurveDrawing {

    /** The mark round the key or handle the mouse is over — what a press there takes — in its shape, a screen pixel out. */
    static final int HOVER_COLOR = 0xCCFFFFFF;
    /** A marquee's inside and its edge. */
    static final int MARQUEE_FILL = 0x26FFFFFF;

    static final int MARQUEE_BORDER = 0xB3FFFFFF;

    /** A mitre longer than this, in widths, is cut: the two segments end square there instead. */
    private static final float MITER_LIMIT = 4f;

    private static final float EPSILON = 1e-4f;

    // per draw, grown as needed
    private static float[] xs = new float[64];
    private static float[] ys = new float[64];
    private static float[] normalX = new float[64];
    private static float[] normalY = new float[64];
    private static float[] offsetX = new float[64];
    private static float[] offsetY = new float[64];
    private static boolean[] mitred = new boolean[64];

    private CurveDrawing() {}

    /** One screen pixel, in the units being drawn in. */
    public static float pixel(GUIContext context) {
        return pixel(context.graphics, context.surface);
    }

    /** {@link #pixel(GUIContext)} where only the graphics are at hand — a texture's draw — on the surface being drawn. */
    public static float pixel(GuiGraphics graphics) {
        return pixel(graphics, UISurface.current());
    }

    private static float pixel(GuiGraphics graphics, UISurface surface) {
        Matrix4f pose = graphics.pose().last().pose();
        double scale = surface.guiScale() * Math.hypot(pose.m00(), pose.m01());
        return scale > 0 ? (float) (1 / scale) : 1f;
    }

    // ------------------------------------------------------------------------------------------------------------
    // lines

    /** A line {@code width} wide through {@code points}; one thinner than a pixel is a pixel wide and fainter. */
    public static void polyline(GuiGraphics graphics, float pixel, List<Vector2f> points, int color, float width) {
        int n = 0;
        ensure(points.size());
        for (Vector2f point : points) {
            n = append(n, point.x, point.y);
        }
        stroke(graphics, pixel, n, false, color, width);
    }

    /** {@link #polyline} from one point to another. */
    public static void line(
            GuiGraphics graphics, float pixel, float x1, float y1, float x2, float y2, int color, float width) {
        ensure(2);
        int n = append(append(0, x1, y1), x2, y2);
        stroke(graphics, pixel, n, false, color, width);
    }

    /** A hollow circle: a line {@code stroke} wide just inside {@code radius}. */
    public static void ring(
            GuiGraphics graphics, float pixel, float centerX, float centerY, float radius, int color, float stroke) {
        int sides = sides(radius, pixel);
        ensure(sides);
        float r = radius - stroke / 2;
        int n = 0;
        for (int i = 0; i < sides; i++) {
            double angle = Math.PI * 2 * i / sides;
            n = append(n, centerX + (float) Math.cos(angle) * r, centerY + (float) Math.sin(angle) * r);
        }
        stroke(graphics, pixel, n, true, color, stroke);
    }

    /** Appends a point unless it is where the last one was; the new count. */
    private static int append(int n, float x, float y) {
        if (n > 0 && Math.abs(x - xs[n - 1]) < EPSILON && Math.abs(y - ys[n - 1]) < EPSILON) {
            return n;
        }
        xs[n] = x;
        ys[n] = y;
        return n + 1;
    }

    /** The first {@code n} scratch points as a line, the last joined back to the first when {@code closed}. */
    private static void stroke(GuiGraphics graphics, float pixel, int n, boolean closed, int color, float width) {
        if (closed && n > 2 && Math.abs(xs[n - 1] - xs[0]) < EPSILON && Math.abs(ys[n - 1] - ys[0]) < EPSILON) {
            n--;
        }
        if (n < 2 || (closed && n < 3)) {
            return;
        }
        float alpha = (color >>> 24) / 255f;
        if (width < pixel) {
            alpha *= width / pixel;
            width = pixel;
        }
        float inner = Math.max(0f, (width - pixel) / 2);
        float outer = (width + pixel) / 2;
        int segments = closed ? n : n - 1;
        // each segment's normal, to the left of its way
        for (int s = 0; s < segments; s++) {
            int next = (s + 1) % n;
            float dx = xs[next] - xs[s];
            float dy = ys[next] - ys[s];
            float length = (float) Math.sqrt(dx * dx + dy * dy);
            normalX[s] = length < EPSILON ? 0 : -dy / length;
            normalY[s] = length < EPSILON ? 0 : dx / length;
        }
        // each joint's mitre, or none where the turn is too sharp for one
        for (int i = 0; i < n; i++) {
            mitred[i] = false;
            boolean joint = closed || (i > 0 && i < n - 1);
            if (!joint) {
                continue;
            }
            int before = (i + segments - 1) % segments;
            float mx = normalX[before] + normalX[i % segments];
            float my = normalY[before] + normalY[i % segments];
            float length = (float) Math.sqrt(mx * mx + my * my);
            if (length < EPSILON) {
                continue;
            }
            mx /= length;
            my /= length;
            float cos = mx * normalX[i % segments] + my * normalY[i % segments];
            if (cos < 1 / MITER_LIMIT) {
                continue;
            }
            offsetX[i] = mx / cos;
            offsetY[i] = my / cos;
            mitred[i] = true;
        }
        Shapes shapes = new Shapes(graphics, color);
        for (int s = 0; s < segments; s++) {
            int next = (s + 1) % n;
            float ax = mitred[s] ? offsetX[s] : normalX[s];
            float ay = mitred[s] ? offsetY[s] : normalY[s];
            float bx = mitred[next] ? offsetX[next] : normalX[s];
            float by = mitred[next] ? offsetY[next] : normalY[s];
            float x0 = xs[s];
            float y0 = ys[s];
            float x1 = xs[next];
            float y1 = ys[next];
            if (inner > 0) {
                shapes.quad(
                        x0 + ax * inner,
                        y0 + ay * inner,
                        alpha,
                        x1 + bx * inner,
                        y1 + by * inner,
                        alpha,
                        x1 - bx * inner,
                        y1 - by * inner,
                        alpha,
                        x0 - ax * inner,
                        y0 - ay * inner,
                        alpha);
            }
            shapes.quad(
                    x0 + ax * outer,
                    y0 + ay * outer,
                    0,
                    x1 + bx * outer,
                    y1 + by * outer,
                    0,
                    x1 + bx * inner,
                    y1 + by * inner,
                    alpha,
                    x0 + ax * inner,
                    y0 + ay * inner,
                    alpha);
            shapes.quad(
                    x0 - ax * inner,
                    y0 - ay * inner,
                    alpha,
                    x1 - bx * inner,
                    y1 - by * inner,
                    alpha,
                    x1 - bx * outer,
                    y1 - by * outer,
                    0,
                    x0 - ax * outer,
                    y0 - ay * outer,
                    0);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // shapes

    /** A filled convex polygon through {@code xs, ys}, in either order. */
    public static void polygon(GuiGraphics graphics, float pixel, float[] xs, float[] ys, int color) {
        int n = xs.length;
        if (n < 3) {
            return;
        }
        float alpha = (color >>> 24) / 255f;
        float[][] inside = offset(xs, ys, -pixel / 2);
        float[][] outside = offset(xs, ys, pixel / 2);
        Shapes shapes = new Shapes(graphics, color);
        for (int i = 1; i < n - 1; i++) {
            shapes.triangle(
                    inside[0][0],
                    inside[1][0],
                    alpha,
                    inside[0][i],
                    inside[1][i],
                    alpha,
                    inside[0][i + 1],
                    inside[1][i + 1],
                    alpha);
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            shapes.quad(
                    inside[0][i],
                    inside[1][i],
                    alpha,
                    inside[0][j],
                    inside[1][j],
                    alpha,
                    outside[0][j],
                    outside[1][j],
                    0,
                    outside[0][i],
                    outside[1][i],
                    0);
        }
    }

    /** {@link #polygon} in {@code fill}, inside an edge {@code stroke} wide in {@code outline} (none for 0). */
    public static void polygon(
            GuiGraphics graphics, float pixel, float[] xs, float[] ys, int fill, int outline, float stroke) {
        if (stroke <= 0) {
            polygon(graphics, pixel, xs, ys, fill);
            return;
        }
        polygon(graphics, pixel, xs, ys, outline);
        float[][] inside = offset(xs, ys, -stroke);
        polygon(graphics, pixel, inside[0], inside[1], fill);
    }

    /**
     * <b>A key's or a handle's shape</b>, {@code size} across, centred on its point: drawn filled, and drawn round — the mark of
     * the one the mouse is over, which follows the shape it marks.
     */
    public enum Shape {
        /** A key: corner to corner. */
        DIAMOND,
        /** A Constant key in the curve asset editor. */
        SQUARE,
        /** A Linear key in the curve asset editor: as wide as high, apex up. */
        TRIANGLE,
        /** A tangent handle. */
        CIRCLE;

        /** Filled in {@code fill}, inside an edge {@code stroke} wide in {@code outline} (none for 0). */
        public void fill(
                GuiGraphics graphics,
                float pixel,
                float centerX,
                float centerY,
                float size,
                int fill,
                int outline,
                float stroke) {
            float[][] corners = corners(pixel, centerX, centerY, size);
            polygon(graphics, pixel, corners[0], corners[1], fill, outline, stroke);
        }

        /** A line {@code stroke} wide running round the shape {@code gap} out from it, the same shape. */
        public void around(
                GuiGraphics graphics,
                float pixel,
                float centerX,
                float centerY,
                float size,
                float gap,
                int color,
                float stroke) {
            if (this == CIRCLE) {
                ring(graphics, pixel, centerX, centerY, size / 2 + gap + stroke, color, stroke);
                return;
            }
            float[][] corners = corners(pixel, centerX, centerY, size);
            float[][] round = offset(corners[0], corners[1], gap + stroke / 2);
            int n = round[0].length;
            ensure(n);
            int count = 0;
            for (int i = 0; i < n; i++) {
                count = append(count, round[0][i], round[1][i]);
            }
            stroke(graphics, pixel, count, true, color, stroke);
        }

        private float[][] corners(float pixel, float centerX, float centerY, float size) {
            float half = size / 2;
            return switch (this) {
                case DIAMOND ->
                    new float[][] {
                        {centerX, centerX + half, centerX, centerX - half},
                        {centerY - half, centerY, centerY + half, centerY}
                    };
                case SQUARE ->
                    new float[][] {
                        {centerX - half, centerX + half, centerX + half, centerX - half},
                        {centerY - half, centerY - half, centerY + half, centerY + half}
                    };
                case TRIANGLE ->
                    new float[][] {
                        {centerX, centerX + half, centerX - half}, {centerY - half, centerY + half, centerY + half}
                    };
                case CIRCLE -> {
                    int sides = sides(half, pixel);
                    float[][] circle = new float[2][sides];
                    for (int i = 0; i < sides; i++) {
                        double angle = Math.PI * 2 * i / sides;
                        circle[0][i] = centerX + (float) Math.cos(angle) * half;
                        circle[1][i] = centerY + (float) Math.sin(angle) * half;
                    }
                    yield circle;
                }
            };
        }
    }

    /** Enough sides that a circle's are shorter than two pixels: round however close it is looked at. */
    private static int sides(float radius, float pixel) {
        return Math.clamp((long) Math.ceil(Math.PI * radius / pixel), 12, 96);
    }

    /**
     * The polygon's corners moved {@code distance} out (in, for a negative one) along their mitres — every edge moved that far,
     * parallel to itself.
     */
    private static float[][] offset(float[] xs, float[] ys, float distance) {
        int n = xs.length;
        float centerX = 0;
        float centerY = 0;
        for (int i = 0; i < n; i++) {
            centerX += xs[i] / n;
            centerY += ys[i] / n;
        }
        // each edge's outward normal
        float[] edgeX = new float[n];
        float[] edgeY = new float[n];
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float dx = xs[j] - xs[i];
            float dy = ys[j] - ys[i];
            float length = (float) Math.sqrt(dx * dx + dy * dy);
            float nx = length < EPSILON ? 0 : -dy / length;
            float ny = length < EPSILON ? 0 : dx / length;
            float midX = (xs[i] + xs[j]) / 2;
            float midY = (ys[i] + ys[j]) / 2;
            if (nx * (centerX - midX) + ny * (centerY - midY) > 0) {
                nx = -nx;
                ny = -ny;
            }
            edgeX[i] = nx;
            edgeY[i] = ny;
        }
        float[][] moved = new float[2][n];
        for (int i = 0; i < n; i++) {
            int previous = (i + n - 1) % n;
            float mx = edgeX[previous] + edgeX[i];
            float my = edgeY[previous] + edgeY[i];
            float length = (float) Math.sqrt(mx * mx + my * my);
            float scale = 0;
            if (length > EPSILON) {
                mx /= length;
                my /= length;
                float cos = mx * edgeX[i] + my * edgeY[i];
                scale = cos > EPSILON ? distance / cos : 0;
            }
            moved[0][i] = xs[i] + mx * scale;
            moved[1][i] = ys[i] + my * scale;
        }
        return moved;
    }

    private static void ensure(int count) {
        if (xs.length < count) {
            int size = Math.max(count, xs.length * 2);
            xs = new float[size];
            ys = new float[size];
            normalX = new float[size];
            normalY = new float[size];
            offsetX = new float[size];
            offsetY = new float[size];
            mitred = new boolean[size];
        }
    }

    /** Triangles of one colour with their own alpha, wound to face the screen whichever way they were given. */
    private static final class Shapes {
        private final VertexConsumer buffer;
        private final Matrix4f pose;
        private final float red;
        private final float green;
        private final float blue;

        Shapes(GuiGraphics graphics, int color) {
            this.buffer = graphics.bufferSource().getBuffer(LDLibRenderTypes.rect());
            this.pose = graphics.pose().last().pose();
            this.red = (color >> 16 & 0xFF) / 255f;
            this.green = (color >> 8 & 0xFF) / 255f;
            this.blue = (color & 0xFF) / 255f;
        }

        void quad(
                float x0,
                float y0,
                float a0,
                float x1,
                float y1,
                float a1,
                float x2,
                float y2,
                float a2,
                float x3,
                float y3,
                float a3) {
            triangle(x0, y0, a0, x1, y1, a1, x2, y2, a2);
            triangle(x0, y0, a0, x2, y2, a2, x3, y3, a3);
        }

        void triangle(float x0, float y0, float a0, float x1, float y1, float a1, float x2, float y2, float a2) {
            // the GUI's y runs down: a triangle faces the screen when it turns the other way to the maths'
            if ((x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0) > 0) {
                vertex(x0, y0, a0);
                vertex(x2, y2, a2);
                vertex(x1, y1, a1);
            } else {
                vertex(x0, y0, a0);
                vertex(x1, y1, a1);
                vertex(x2, y2, a2);
            }
        }

        private void vertex(float x, float y, float alpha) {
            buffer.addVertex(pose, x, y, 0).setColor(red, green, blue, alpha);
        }
    }
}
