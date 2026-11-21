package com.lowdragmc.entitystudio.core.controlrig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shapes a control can be drawn as, by the name its settings hold ({@code RigControlSettings.shapeName}). A shape
 * is line segments in the control's own frame, about one unit across, which the control's shape transform then
 * places and sizes.
 *
 * <p>A few come registered. A mod adds its own with {@link #register} in common setup; the name is then offered
 * wherever a control's shape is chosen and drawn wherever controls are.
 *
 * @implNote Unreal keeps shapes as meshes in a {@code UControlRigShapeLibrary} asset each rig names. Lines in a
 *     table here: a control is drawn as an outline in every viewport this has, and a rig names no library.
 */
public final class RigShapeLibrary {

    private RigShapeLibrary() {}

    /**
     * @param lines the segments, six numbers each: one end's x, y, z and the other's
     */
    public record Shape(String name, float[] lines) {
        public int segmentCount() {
            return lines.length / 6;
        }
    }

    private static final Map<String, Shape> SHAPES = Collections.synchronizedMap(new LinkedHashMap<>());

    private static final int ROUND = 24;

    static {
        float[] circle = circle(0.5f, 1, ROUND);
        register("Default", circle);
        register("Circle", circle);
        register("Square", loop(-0.5f, 0f, -0.5f, 0.5f, 0f, -0.5f, 0.5f, 0f, 0.5f, -0.5f, 0f, 0.5f));
        register("Box", box(0.5f));
        register("Sphere", concat(circle(0.5f, 0, ROUND), circle, circle(0.5f, 2, ROUND)));
        register("Diamond", diamond(0.5f));
        register("Cross", new float[] {-0.5f, 0, 0, 0.5f, 0, 0, 0, -0.5f, 0, 0, 0.5f, 0, 0, 0, -0.5f, 0, 0, 0.5f});
        register("Arrow", new float[] {
            0, 0, -0.5f, 0, 0, 0.5f, //
            0, 0, 0.5f, -0.2f, 0, 0.2f, //
            0, 0, 0.5f, 0.2f, 0, 0.2f
        });
        register("Hexagon", circle(0.5f, 1, 6));
        register("Triangle", circle(0.5f, 1, 3));
        register("Pyramid", pyramid(0.5f));
        register("Half Circle", arc(0.5f, 1, ROUND / 2));
    }

    /**
     * Registers a shape, in place of any of that name.
     *
     * @param lines six numbers a segment; copied
     */
    public static void register(String name, float[] lines) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("a shape needs a name");
        }
        if (lines.length % 6 != 0) {
            throw new IllegalArgumentException("a shape is segments of six numbers: " + name);
        }
        SHAPES.put(name, new Shape(name, lines.clone()));
    }

    /** The shape of a name, or the default one for a name nothing is registered under. */
    public static Shape get(String name) {
        Shape shape = name == null ? null : SHAPES.get(name);
        return shape != null ? shape : SHAPES.get("Default");
    }

    public static boolean has(String name) {
        return SHAPES.containsKey(name);
    }

    /** Every name registered, in the order they were. */
    public static List<String> names() {
        synchronized (SHAPES) {
            return new ArrayList<>(SHAPES.keySet());
        }
    }

    // ---------------------------------------------------------------------------------------------------- shapes

    /** A circle about an axis (0 x, 1 y, 2 z), as {@code sides} segments. */
    private static float[] circle(float radius, int axis, int sides) {
        float[] lines = new float[sides * 6];
        for (int i = 0; i < sides; i++) {
            put(lines, i * 6, radius, axis, i * Math.PI * 2 / sides);
            put(lines, i * 6 + 3, radius, axis, (i + 1) * Math.PI * 2 / sides);
        }
        return lines;
    }

    /** Half a circle about an axis, and the straight side that closes it. */
    private static float[] arc(float radius, int axis, int sides) {
        float[] lines = new float[(sides + 1) * 6];
        for (int i = 0; i < sides; i++) {
            put(lines, i * 6, radius, axis, i * Math.PI / sides);
            put(lines, i * 6 + 3, radius, axis, (i + 1) * Math.PI / sides);
        }
        put(lines, sides * 6, radius, axis, Math.PI);
        put(lines, sides * 6 + 3, radius, axis, 0);
        return lines;
    }

    private static void put(float[] lines, int at, float radius, int axis, double angle) {
        float a = (float) Math.cos(angle) * radius;
        float b = (float) Math.sin(angle) * radius;
        switch (axis) {
            case 0 -> {
                lines[at] = 0;
                lines[at + 1] = a;
                lines[at + 2] = b;
            }
            case 1 -> {
                lines[at] = a;
                lines[at + 1] = 0;
                lines[at + 2] = b;
            }
            default -> {
                lines[at] = a;
                lines[at + 1] = b;
                lines[at + 2] = 0;
            }
        }
    }

    /** The corners given, joined in turn and back to the first. */
    private static float[] loop(float... corners) {
        int count = corners.length / 3;
        float[] lines = new float[count * 6];
        for (int i = 0; i < count; i++) {
            int next = (i + 1) % count;
            System.arraycopy(corners, i * 3, lines, i * 6, 3);
            System.arraycopy(corners, next * 3, lines, i * 6 + 3, 3);
        }
        return lines;
    }

    private static float[] box(float h) {
        float[] bottom = loop(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h);
        float[] top = loop(-h, h, -h, h, h, -h, h, h, h, -h, h, h);
        float[] sides = {
            -h, -h, -h, -h, h, -h, //
            h, -h, -h, h, h, -h, //
            h, -h, h, h, h, h, //
            -h, -h, h, -h, h, h
        };
        return concat(bottom, top, sides);
    }

    private static float[] diamond(float h) {
        float[] waist = loop(-h, 0, 0, 0, 0, -h, h, 0, 0, 0, 0, h);
        float[] ribs = new float[8 * 6];
        float[][] corners = {{-h, 0, 0}, {0, 0, -h}, {h, 0, 0}, {0, 0, h}};
        for (int i = 0; i < 4; i++) {
            System.arraycopy(corners[i], 0, ribs, i * 12, 3);
            ribs[i * 12 + 4] = h;
            System.arraycopy(corners[i], 0, ribs, i * 12 + 6, 3);
            ribs[i * 12 + 10] = -h;
        }
        return concat(waist, ribs);
    }

    private static float[] pyramid(float h) {
        float[] base = loop(-h, 0, -h, h, 0, -h, h, 0, h, -h, 0, h);
        float[] edges = {
            -h, 0, -h, 0, 2 * h, 0, //
            h, 0, -h, 0, 2 * h, 0, //
            h, 0, h, 0, 2 * h, 0, //
            -h, 0, h, 0, 2 * h, 0
        };
        return concat(base, edges);
    }

    private static float[] concat(float[]... parts) {
        int length = 0;
        for (float[] part : parts) {
            length += part.length;
        }
        float[] all = new float[length];
        int at = 0;
        for (float[] part : parts) {
            System.arraycopy(part, 0, all, at, part.length);
            at += part.length;
        }
        return all;
    }
}
