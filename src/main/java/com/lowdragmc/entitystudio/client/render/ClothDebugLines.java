package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothColliders;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.gui.editor.physics.ShapeTessellation;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A running cloth's debug views as lines (doc 72 §5): the simulated surface (moving points white, pinned ones purple),
 * how far each point may move, the backstops, the colliders (red while the cloth is on one), the pull back to the
 * animation, the tethers, the wind and the facings. What the cloth editor's viewport draws while it simulates and what
 * F3+B draws over a cloth in the world ({@link ClothOutlines}): one drawing, two places.
 *
 * <p>Everything is read in the simulation's space, as the last step left it, and carried into the buffer's by the
 * matrix the caller gives: the tree's space for the editor, the camera's offset for the world. Read after the step's
 * worker is done, on the render thread.
 *
 * <p>Allocates nothing: every vector is this object's, so one is kept per place that draws.
 */
public final class ClothDebugLines {

    /** The views, each a switch: a bit each in the set {@link #draw} is given. */
    public enum View {
        /** The simulated surface, moving points white and pinned ones purple */
        SIMULATION_MESH("simulated_surface"),
        /** Pinned points as red crosses, the others a line along the surface's facing as long as they may move */
        MAX_DISTANCES("max_distances"),
        BACKSTOPS("backstops"),
        /** The shapes the cloth hits, red while it touches them */
        COLLIDERS("colliders"),
        /** A line from where the animation has each point to where it is, as bright as it is pulled */
        ANIM_DRIVE("animation_pull"),
        /** Each point's tie to the pinned point it hangs from */
        TETHERS("tethers"),
        WIND("wind"),
        NORMALS("facings");

        private final String command;

        View(String command) {
            this.command = command;
        }

        public int bit() {
            return 1 << ordinal();
        }

        /** What {@code /es cloth show} and {@code hide} call it: its name in the cloth editor, in snake case. */
        public String command() {
            return command;
        }

        /** Its name in the cloth editor's Show menu, a lang key. */
        public String labelKey() {
            return "es.cloth.show.debug." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final int MOVING = 0xFFF0F0F0;
    public static final int PINNED = 0xFFB040FF;
    public static final int PINNED_DOT = 0xFFFF3030;
    public static final int DISTANCE = 0xC0FFFFFF;
    public static final int BACKSTOP = 0xFF6080A0;
    public static final int COLLIDER = 0xFF30D0E0;
    public static final int TOUCHED = 0xFFFF3030;
    public static final int ANIM_DRIVE = 0xFF30E0E0;
    public static final int WIND = 0xFF4080FF;

    /** How close to a collider, past its thickness, counts as touching it */
    private static final float TOUCHING = 0.01f;

    private static final int SEGMENTS = 24;
    private static final float[] SIN = new float[SEGMENTS + 1];
    private static final float[] COS = new float[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double t = 2 * Math.PI * i / SEGMENTS;
            SIN[i] = (float) Math.sin(t);
            COS[i] = (float) Math.cos(t);
        }
    }

    /** A capsule's four sides, as offsets along its local X and Z */
    private static final float[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static final int[][] BOX_EDGES = {
        {0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private final Matrix4f toDrawn = new Matrix4f();
    private final Vector3f a = new Vector3f(), b = new Vector3f(), d = new Vector3f(), side = new Vector3f();
    private final Vector3f p0 = new Vector3f(), p1 = new Vector3f();
    private final Vector3f centre = new Vector3f();
    private final Quaternionf q = new Quaternionf();
    private final float[] frame = new float[7];
    private final float[] sphere = new float[4];
    private final Vector3f[] corners = new Vector3f[8];
    private int segments;

    public ClothDebugLines() {
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vector3f();
        }
    }

    /** A set of views, as {@link #draw} takes them. */
    public static int bits(View... views) {
        int bits = 0;
        for (View view : views) {
            bits |= view.bit();
        }
        return bits;
    }

    /**
     * Draws the views in {@code views} of one cloth, from what its last step left.
     *
     * @param lines      a lines buffer, positions in the space {@code simToDrawn} carries into
     * @param simToDrawn the simulation's space into the buffer's
     * @param views      the views to draw, a {@link View#bit} each
     * @return how many lines it wrote
     */
    public int draw(VertexConsumer lines, ClothInstance instance, Matrix4fc simToDrawn, int views) {
        ClothBuild build = instance.build();
        ClothSimulation simulation = instance.simulation();
        segments = 0;
        if (build == null || simulation == null || !instance.hasResult() || views == 0) {
            return 0;
        }
        toDrawn.set(simToDrawn);
        float[] x = simulation.positions();
        int n = Math.min(build.particleCount(), x.length / 3);
        float size = Math.max(1.0e-3f, extent(simulation.bounds()));
        if (on(views, View.SIMULATION_MESH)) {
            for (long edge : build.surfaceEdges()) {
                int i = (int) (edge >>> 32), j = (int) edge;
                if (i < n && j < n) {
                    int colour = build.kinematic(i) && build.kinematic(j) ? PINNED : MOVING;
                    line(lines, at(x, i, a), at(x, j, b), colour);
                }
            }
        }
        float[] anim = simulation.animatedPositions();
        float[] animNormals = simulation.animatedNormals();
        if (on(views, View.MAX_DISTANCES)) {
            for (int i = 0; i < n; i++) {
                at(anim, i, a);
                if (build.kinematic(i)) {
                    cross(lines, a, size * 0.006f, PINNED_DOT);
                    continue;
                }
                float reach = simulation.maxDistanceOf(i);
                place(
                        anim[3 * i] + animNormals[3 * i] * reach,
                        anim[3 * i + 1] + animNormals[3 * i + 1] * reach,
                        anim[3 * i + 2] + animNormals[3 * i + 2] * reach,
                        b);
                line(lines, a, b, DISTANCE);
            }
        }
        if (on(views, View.BACKSTOPS)) {
            for (int i = 0; i < n; i++) {
                if (!simulation.backstopOf(i, sphere)) {
                    continue;
                }
                // to the sphere's near side, the surface the point is kept outside of
                float r = sphere[3];
                place(
                        sphere[0] + animNormals[3 * i] * r,
                        sphere[1] + animNormals[3 * i + 1] * r,
                        sphere[2] + animNormals[3 * i + 2] * r,
                        b);
                line(lines, at(anim, i, a), b, BACKSTOP);
            }
        }
        if (on(views, View.ANIM_DRIVE)) {
            for (int i = 0; i < n; i++) {
                float pull = simulation.animDriveOf(i);
                if (build.kinematic(i) || !(pull > 0)) {
                    continue;
                }
                int alpha = Math.round(80 + 175 * Math.min(pull, 1));
                line(lines, at(anim, i, a), at(x, i, b), alpha << 24 | (ANIM_DRIVE & 0xFFFFFF));
            }
        }
        if (on(views, View.TETHERS)) {
            for (int t = 0; t < build.tetherCount(); t++) {
                int anchor = build.tetherStart(t), free = build.tetherEnd(t);
                if (anchor >= n || free >= n) {
                    continue;
                }
                int colour = 0xFF000000 | (anchor * 0x9E3779B1 >>> 8) & 0xFFFFFF | 0x404040;
                line(lines, at(x, anchor, a), at(x, free, b), colour);
            }
        }
        if (on(views, View.NORMALS)) {
            float[] normals = simulation.normals();
            float length = size * 0.04f;
            for (int i = 0; i < n; i++) {
                at(x, i, a);
                place(
                        x[3 * i] + normals[3 * i] * length,
                        x[3 * i + 1] + normals[3 * i + 1] * length,
                        x[3 * i + 2] + normals[3 * i + 2] * length,
                        b);
                line(lines, a, b, build.kinematic(i) ? PINNED : MOVING);
            }
        }
        if (on(views, View.COLLIDERS)) {
            colliders(lines, simulation);
        }
        if (on(views, View.WIND)) {
            wind(lines, simulation, size);
        }
        return segments;
    }

    private static boolean on(int views, View view) {
        return (views & view.bit()) != 0;
    }

    /** Particle {@code i} of a simulation-space array, carried into the buffer's space. */
    private Vector3f at(float[] xyz, int i, Vector3f out) {
        return place(xyz[3 * i], xyz[3 * i + 1], xyz[3 * i + 2], out);
    }

    private Vector3f place(float x, float y, float z, Vector3f out) {
        return toDrawn.transformPosition(x, y, z, out);
    }

    private static float extent(float[] box) {
        return (float) Math.sqrt((box[3] - box[0]) * (box[3] - box[0])
                + (box[4] - box[1]) * (box[4] - box[1])
                + (box[5] - box[2]) * (box[5] - box[2]));
    }

    /** The level's wind on the cloth, an arrow over it as long as it is strong; a cross where the air is still. */
    private void wind(VertexConsumer lines, ClothSimulation simulation, float size) {
        Vector3fc wind = simulation.wind();
        float[] box = simulation.bounds();
        place((box[0] + box[3]) / 2, box[4] + size * 0.15f, (box[2] + box[5]) / 2, centre);
        float speed = wind.length();
        if (speed > 1.0e-4f) {
            // the wind is along the level's axes, which are the simulation's
            toDrawn.transformDirection(wind.x(), wind.y(), wind.z(), d).normalize();
            float length = size * (0.3f + Math.min(1f, speed / 10f) * 0.5f);
            arrow(lines, centre, b.set(d).mul(length).add(centre), WIND);
        } else {
            cross(lines, centre, size * 0.03f, WIND);
        }
    }

    /**
     * Each collider as the solver has it this frame, red while a point the solver moves is on it: a point the animation
     * holds is never pushed off one, so one inside a collider says nothing.
     */
    private void colliders(VertexConsumer lines, ClothSimulation simulation) {
        ClothColliders colliders = simulation.colliders();
        for (int c = 0; c < colliders.count(); c++) {
            if (!colliders.active(c)) {
                continue;
            }
            int colour = simulation.touches(c, TOUCHING) ? TOUCHED : COLLIDER;
            colliders.frame(c, frame);
            q.set(frame[3], frame[4], frame[5], frame[6]);
            centre.set(frame[0], frame[1], frame[2]);
            switch (colliders.kind(c)) {
                case SPHERE -> capsule(lines, colliders.size(c, 0), 0, colour);
                case CAPSULE -> capsule(lines, colliders.size(c, 0), colliders.size(c, 1), colour);
                case BOX -> box(lines, colliders.size(c, 0), colliders.size(c, 1), colliders.size(c, 2), colour);
                // a hull's outline is not kept: a small box marks where it is
                case CONVEX -> box(lines, 0.02f, 0.02f, 0.02f, colour);
                case TAPERED_CAPSULE ->
                    tapered(
                            lines,
                            colliders.size(c, 0),
                            colliders.size(c, 1),
                            colliders.size(c, 2),
                            0,
                            colliders.size(c, 3) != 0,
                            colour);
                case EXTRUDED_TAPERED_CAPSULE ->
                    tapered(
                            lines,
                            colliders.size(c, 0),
                            colliders.size(c, 1),
                            colliders.size(c, 2),
                            colliders.size(c, 3),
                            false,
                            colour);
            }
        }
    }

    /**
     * A tapered capsule along its local Y: each end's three rings, its own radius, at both edges of its width; four sides
     * from end to end. One-sided, its -X half is faint, as the physics asset editor draws it.
     */
    private void tapered(
            VertexConsumer lines, float top, float bottom, float half, float width, boolean oneSided, int colour) {
        int faint = oneSided ? ShapeTessellation.faint(colour) : colour;
        int shifts = width > 0 ? 2 : 1;
        for (int s = 0; s < shifts; s++) {
            float shift = width > 0 ? (s == 0 ? -width : width) : 0;
            for (int end = -1; end <= 1; end += 2) {
                float r = end > 0 ? top : bottom, oy = half * end;
                for (int plane = 0; plane < 3; plane++) {
                    for (int i = 0; i < SEGMENTS; i++) {
                        ring(plane, r, i, p0);
                        ring(plane, r, i + 1, p1);
                        p0.add(shift, oy, 0);
                        p1.add(shift, oy, 0);
                        int drawn = p0.x + p1.x < -1e-6f ? faint : colour;
                        line(lines, local(p0, a), local(p1, b), drawn);
                    }
                }
            }
            for (float[] edge : SIDES) {
                local(p0.set(edge[0] * bottom + shift, -half, edge[1] * bottom), a);
                local(p1.set(edge[0] * top + shift, half, edge[1] * top), b);
                line(lines, a, b, edge[0] < 0 ? faint : colour);
            }
        }
    }

    /** A sphere, or a capsule along its local Y with {@code half} the straight part: three rings at each end, four sides. */
    private void capsule(VertexConsumer lines, float r, float half, int colour) {
        for (int end = -1; end <= 1; end += 2) {
            if (half == 0 && end > 0) {
                break;
            }
            float oy = half * end;
            for (int plane = 0; plane < 3; plane++) {
                for (int i = 0; i < SEGMENTS; i++) {
                    ring(plane, r, i, p0);
                    ring(plane, r, i + 1, p1);
                    p0.y += oy;
                    p1.y += oy;
                    line(lines, local(p0, a), local(p1, b), colour);
                }
            }
        }
        if (half > 0) {
            for (float[] edge : SIDES) {
                local(p0.set(edge[0] * r, -half, edge[1] * r), a);
                local(p1.set(edge[0] * r, half, edge[1] * r), b);
                line(lines, a, b, colour);
            }
        }
    }

    private static void ring(int plane, float r, int i, Vector3f out) {
        float c = COS[i] * r, s = SIN[i] * r;
        switch (plane) {
            case 0 -> out.set(c, s, 0);
            case 1 -> out.set(c, 0, s);
            default -> out.set(0, c, s);
        }
    }

    private void box(VertexConsumer lines, float hx, float hy, float hz, int colour) {
        for (int i = 0; i < 8; i++) {
            local(p0.set((i & 1) == 0 ? -hx : hx, (i & 2) == 0 ? -hy : hy, (i & 4) == 0 ? -hz : hz), corners[i]);
        }
        for (int[] edge : BOX_EDGES) {
            line(lines, corners[edge[0]], corners[edge[1]], colour);
        }
    }

    /** A point in the current collider's own frame ({@link #q}, {@link #centre}, simulation space), into the buffer's. */
    private Vector3f local(Vector3f point, Vector3f out) {
        q.transform(point, out).add(frame[0], frame[1], frame[2]);
        return toDrawn.transformPosition(out);
    }

    private void line(VertexConsumer out, Vector3f from, Vector3f to, int colour) {
        if (line(out, from.x, from.y, from.z, to.x, to.y, to.z, colour)) {
            segments++;
        }
    }

    /** An arrow from {@code from} to {@code to}, a head a fifth of its length. */
    private void arrow(VertexConsumer out, Vector3f from, Vector3f to, int colour) {
        line(out, from, to, colour);
        d.set(to).sub(from);
        float length = d.length();
        if (length < 1.0e-5f) {
            return;
        }
        d.div(length);
        if (Math.abs(d.y) < 0.9f) {
            side.set(0, 1, 0).cross(d);
        } else {
            side.set(1, 0, 0).cross(d);
        }
        side.normalize().mul(length * 0.12f);
        // back from the tip a fifth of the way, either side
        p0.set(d).mul(-length * 0.2f).add(to);
        line(out, to, p1.set(p0).add(side), colour);
        line(out, to, p1.set(p0).sub(side), colour);
    }

    /** A small cross: a point you can see from every side. */
    private void cross(VertexConsumer out, Vector3f at, float r, int colour) {
        segments += line(out, at.x - r, at.y, at.z, at.x + r, at.y, at.z, colour) ? 1 : 0;
        segments += line(out, at.x, at.y - r, at.z, at.x, at.y + r, at.z, colour) ? 1 : 0;
        segments += line(out, at.x, at.y, at.z - r, at.x, at.y, at.z + r, colour) ? 1 : 0;
    }

    /**
     * One segment of a lines buffer, with the normal the lines' shader widens it by (its direction); nothing for one too
     * short to have a direction.
     *
     * @return whether it was written
     */
    public static boolean line(
            VertexConsumer out, float x0, float y0, float z0, float x1, float y1, float z1, int colour) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0e-6f) {
            return false;
        }
        dx /= length;
        dy /= length;
        dz /= length;
        out.addVertex(x0, y0, z0).setColor(colour).setNormal(dx, dy, dz);
        out.addVertex(x1, y1, z1).setColor(colour).setNormal(dx, dy, dz);
        return true;
    }
}
