package com.lowdragmc.entitystudio.core.collision;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * The wireframe of an {@link EsShape}, in the volume's own space, as flat {@code [ax, ay, az, bx, by, bz]} rows.
 *
 * <p>One builder, because the places that draw a volume — the collider gizmo in the editor viewport, the debug
 * outlines in the world (F3+B), the damage volume an attack window is swinging, an attack notify's shape while its
 * author places it — have to draw the same volume. Two of them were once the same eighty lines twice, already drifting
 * in how many segments a circle has, which makes an author think the two pictures are of different things.
 *
 * <p>In {@code core}, not a renderer, because it is arithmetic about a shape and nothing else: no colour, matrix or
 * buffer. Each drawing applies its own rotation and offset and turns the rows into whatever its vertex sink wants.
 *
 * <p>Flat arrays rather than a pair type: this runs per volume per frame behind a debug switch, and the shapes are
 * static, so the allocation that matters is the one that is not made.
 */
public final class ShapeOutline {

    private ShapeOutline() {}

    /**
     * How many segments a drawn circle has. Twenty-four, not the twelve this started at: a twelve-sided ring reads as
     * a polygon against a smooth model, and an author placing a sphere is judging where its edge is.
     */
    public static final int SEGMENTS = 24;

    /** The shape's edges in its own space, unrotated and unoffset. */
    public static List<float[]> edges(EsShape shape) {
        List<float[]> lines = new ArrayList<>();
        switch (shape.kind) {
            case BOX -> box(lines, shape.halfExtents);
            case SPHERE -> {
                // three great circles: the shape has no orientation, but whatever it hangs on does
                circle(lines, shape.radius, 0f, 0, 2);
                circle(lines, shape.radius, 0f, 0, 1);
                circle(lines, shape.radius, 0f, 2, 1);
            }
            case CAPSULE -> {
                // The rings are at ±halfHeight and the caps sit on top of them, which is what the field means to
                // the runtime and what an author gets wrong. Rings at ±(halfHeight + radius) would draw a shorter
                // capsule than the one being queried.
                circle(lines, shape.radius, shape.halfHeight, 0, 2);
                circle(lines, shape.radius, -shape.halfHeight, 0, 2);
                float r = shape.radius;
                float h = shape.halfHeight;
                lines.add(new float[] {r, -h, 0f, r, h, 0f});
                lines.add(new float[] {-r, -h, 0f, -r, h, 0f});
                lines.add(new float[] {0f, -h, r, 0f, h, r});
                lines.add(new float[] {0f, -h, -r, 0f, h, -r});
                cap(lines, r, h, 1f);
                cap(lines, r, h, -1f);
            }
        }
        return lines;
    }

    private static void box(List<float[]> lines, Vector3f half) {
        float[][] corners = new float[8][];
        int i = 0;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    corners[i++] = new float[] {sx * half.x, sy * half.y, sz * half.z};
                }
            }
        }
        // the index pairs of a cube whose corners were generated in (x, y, z) sign order
        int[][] pairs = {
            {0, 1}, {2, 3}, {4, 5}, {6, 7},
            {0, 2}, {1, 3}, {4, 6}, {5, 7},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
        };
        for (int[] pair : pairs) {
            float[] a = corners[pair[0]];
            float[] b = corners[pair[1]];
            lines.add(new float[] {a[0], a[1], a[2], b[0], b[1], b[2]});
        }
    }

    /**
     * One circle of {@code radius} in the plane of two axes, offset along the third.
     *
     * @param axisA the axis the cosine goes on, {@code 0..2}
     * @param axisB the axis the sine goes on
     * @param along how far along the remaining axis the circle sits
     */
    private static void circle(List<float[]> lines, float radius, float along, int axisA, int axisB) {
        float[] previous = null;
        float[] first = null;
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = i * 2 * Math.PI / SEGMENTS;
            float[] point = new float[3];
            point[axisA] = (float) (Math.cos(angle) * radius);
            point[axisB] = (float) (Math.sin(angle) * radius);
            point[3 - axisA - axisB] = along;
            if (previous != null) {
                lines.add(new float[] {previous[0], previous[1], previous[2], point[0], point[1], point[2]});
            } else {
                first = point;
            }
            previous = point;
        }
        lines.add(new float[] {previous[0], previous[1], previous[2], first[0], first[1], first[2]});
    }

    /** Two arcs over one end of a capsule, in the XY and ZY planes. */
    private static void cap(List<float[]> lines, float radius, float halfHeight, float direction) {
        int steps = SEGMENTS / 2;
        for (int plane = 0; plane < 2; plane++) {
            float[] previous = null;
            for (int i = 0; i <= steps; i++) {
                double angle = i * Math.PI / steps;
                float flat = (float) (Math.cos(angle) * radius);
                float up = (float) (Math.sin(angle) * radius) * direction;
                float[] point = plane == 0
                        ? new float[] {flat, halfHeight * direction + up, 0f}
                        : new float[] {0f, halfHeight * direction + up, flat};
                if (previous != null) {
                    lines.add(new float[] {previous[0], previous[1], previous[2], point[0], point[1], point[2]});
                }
                previous = point;
            }
        }
    }
}
