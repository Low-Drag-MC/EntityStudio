package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothColliders;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintOps;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.gui.editor.physics.ShapeTessellation;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.ref.WeakReference;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The cloth editor's debug views while it simulates (doc 72 §5), each a switch in the viewport's Show menu: the
 * simulated surface, how far each point may move, the backstops, the colliders (red while touched), the pull back to the
 * animation, the tethers, the wind and the facings. Drawn from what the last step left, over everything.
 */
final class ClothDebugDraw {

    static final int MOVING = 0xFFF0F0F0;
    static final int PINNED = 0xFFB040FF;
    static final int PINNED_DOT = 0xFFFF3030;
    static final int DISTANCE = 0xC0FFFFFF;
    static final int BACKSTOP = 0xFF6080A0;
    static final int COLLIDER = 0xFF30D0E0;
    static final int TOUCHED = 0xFFFF3030;
    static final int ANIM_DRIVE = 0xFF30E0E0;
    static final int WIND = 0xFF4080FF;
    /** How close to a collider, past its thickness, counts as touching it */
    private static final float TOUCHING = 0.01f;

    private ClothDebugDraw() {}

    /** Whether any debug view is on: the caller draws nothing else while none is. */
    static boolean any() {
        for (ClothViewOptions.Debug view : ClothViewOptions.Debug.values()) {
            if (ClothViewOptions.debug(view)) {
                return true;
            }
        }
        return false;
    }

    static void draw(MultiBufferSource buffers, ClothInstance instance) {
        ClothBuild build = instance.build();
        ClothSimulation simulation = instance.simulation();
        if (build == null || simulation == null || !instance.hasResult()) {
            return;
        }
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.thinLines(false));
        float[] x = instance.positions();
        float[] normals = instance.normals();
        int n = build.particleCount();
        float size = Math.max(1.0e-3f, extent(instance.bounds()));
        Matrix4fc back = simulation.simToModel();
        if (ClothViewOptions.debug(ClothViewOptions.Debug.SIMULATION_MESH)) {
            for (long edge : edgesOf(build)) {
                int a = (int) (edge >>> 32), b = (int) edge;
                int colour = build.kinematic(a) && build.kinematic(b) ? PINNED : MOVING;
                ClothDraw.line(
                        lines, x[3 * a], x[3 * a + 1], x[3 * a + 2], x[3 * b], x[3 * b + 1], x[3 * b + 2], colour);
            }
        }
        float[] anim = simulation.animatedPositions();
        float[] animNormals = simulation.animatedNormals();
        Vector3f a = new Vector3f(), b = new Vector3f(), d = new Vector3f();
        if (ClothViewOptions.debug(ClothViewOptions.Debug.MAX_DISTANCES)) {
            for (int i = 0; i < n; i++) {
                back.transformPosition(anim[3 * i], anim[3 * i + 1], anim[3 * i + 2], a);
                if (build.kinematic(i)) {
                    ClothDraw.cross(lines, a.x, a.y, a.z, size * 0.006f, PINNED_DOT);
                    continue;
                }
                float reach = simulation.maxDistanceOf(i);
                back.transformPosition(
                        anim[3 * i] + animNormals[3 * i] * reach,
                        anim[3 * i + 1] + animNormals[3 * i + 1] * reach,
                        anim[3 * i + 2] + animNormals[3 * i + 2] * reach,
                        b);
                ClothDraw.line(lines, a, b, DISTANCE);
            }
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.BACKSTOPS)) {
            float[] sphere = new float[4];
            for (int i = 0; i < n; i++) {
                if (!simulation.backstopOf(i, sphere)) {
                    continue;
                }
                back.transformPosition(anim[3 * i], anim[3 * i + 1], anim[3 * i + 2], a);
                // to the sphere's near side, the surface the point is kept outside of
                float r = sphere[3];
                back.transformPosition(
                        sphere[0] + animNormals[3 * i] * r,
                        sphere[1] + animNormals[3 * i + 1] * r,
                        sphere[2] + animNormals[3 * i + 2] * r,
                        b);
                ClothDraw.line(lines, a, b, BACKSTOP);
            }
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.ANIM_DRIVE)) {
            for (int i = 0; i < n; i++) {
                float pull = simulation.animDriveOf(i);
                if (build.kinematic(i) || !(pull > 0)) {
                    continue;
                }
                back.transformPosition(anim[3 * i], anim[3 * i + 1], anim[3 * i + 2], a);
                int alpha = Math.round(80 + 175 * pull);
                ClothDraw.line(
                        lines,
                        a.x,
                        a.y,
                        a.z,
                        x[3 * i],
                        x[3 * i + 1],
                        x[3 * i + 2],
                        alpha << 24 | (ANIM_DRIVE & 0xFFFFFF));
            }
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.TETHERS)) {
            for (int t = 0; t < build.tetherCount(); t++) {
                int anchor = build.tetherStart(t), free = build.tetherEnd(t);
                int colour = 0xFF000000 | (anchor * 0x9E3779B1 >>> 8) & 0xFFFFFF | 0x404040;
                ClothDraw.line(
                        lines,
                        x[3 * anchor],
                        x[3 * anchor + 1],
                        x[3 * anchor + 2],
                        x[3 * free],
                        x[3 * free + 1],
                        x[3 * free + 2],
                        colour);
            }
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.NORMALS)) {
            float length = size * 0.04f;
            for (int i = 0; i < n; i++) {
                ClothDraw.line(
                        lines,
                        x[3 * i],
                        x[3 * i + 1],
                        x[3 * i + 2],
                        x[3 * i] + normals[3 * i] * length,
                        x[3 * i + 1] + normals[3 * i + 1] * length,
                        x[3 * i + 2] + normals[3 * i + 2] * length,
                        build.kinematic(i) ? PINNED : MOVING);
            }
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.COLLIDERS)) {
            colliders(lines, simulation, back);
        }
        if (ClothViewOptions.debug(ClothViewOptions.Debug.WIND)) {
            Vector3fc wind = simulation.wind();
            float[] box = instance.bounds();
            Vector3f centre = new Vector3f((box[0] + box[3]) / 2, box[4] + size * 0.15f, (box[2] + box[5]) / 2);
            float speed = wind.length();
            if (speed > 1.0e-4f) {
                // the wind is in the level's axes, which the tree's are in the editor
                back.transformDirection(wind.x(), wind.y(), wind.z(), d).normalize();
                float length = size * (0.3f + Math.min(1f, speed / 10f) * 0.5f);
                ClothDraw.arrow(lines, centre, new Vector3f(centre).add(d.mul(length)), WIND);
            } else {
                ClothDraw.cross(lines, centre.x, centre.y, centre.z, size * 0.03f, WIND);
            }
        }
    }

    /**
     * The build the edges were listed for: a build is not changed once made, so its edges are listed once. Weak: the
     * editor closed, nothing here keeps its cloth.
     */
    private static WeakReference<ClothBuild> edgesFor = new WeakReference<>(null);

    private static long[] edges = new long[0];

    private static long[] edgesOf(ClothBuild build) {
        if (build != edgesFor.get()) {
            edgesFor = new WeakReference<>(build);
            edges = ClothPaintOps.edges(build.triangles());
        }
        return edges;
    }

    private static float extent(float[] box) {
        return (float) Math.sqrt((box[3] - box[0]) * (box[3] - box[0])
                + (box[4] - box[1]) * (box[4] - box[1])
                + (box[5] - box[2]) * (box[5] - box[2]));
    }

    /** Each collider as the solver has it this frame, red while some point of the cloth is on it. */
    private static void colliders(VertexConsumer lines, ClothSimulation simulation, Matrix4fc back) {
        ClothColliders colliders = simulation.colliders();
        float[] x = simulation.positions();
        float thickness = simulation.collisionThickness() + TOUCHING;
        float[] frame = new float[7];
        for (int c = 0; c < colliders.count(); c++) {
            if (!colliders.active(c)) {
                continue;
            }
            boolean touched = false;
            for (int i = 0; i + 2 < x.length && !touched; i += 3) {
                touched = colliders.distance(c, x[i], x[i + 1], x[i + 2]) <= thickness;
            }
            int colour = touched ? TOUCHED : COLLIDER;
            colliders.frame(c, frame);
            Quaternionf q = new Quaternionf(frame[3], frame[4], frame[5], frame[6]);
            Vector3f centre = new Vector3f(frame[0], frame[1], frame[2]);
            switch (colliders.kind(c)) {
                case SPHERE -> sphere(lines, back, centre, q, colliders.size(c, 0), 0, colour);
                case CAPSULE -> sphere(lines, back, centre, q, colliders.size(c, 0), colliders.size(c, 1), colour);
                case BOX ->
                    box(
                            lines,
                            back,
                            centre,
                            q,
                            colliders.size(c, 0),
                            colliders.size(c, 1),
                            colliders.size(c, 2),
                            colour);
                case CONVEX -> box(lines, back, centre, q, 0.02f, 0.02f, 0.02f, colour);
                case TAPERED_CAPSULE ->
                    tapered(
                            lines,
                            back,
                            centre,
                            q,
                            colliders.size(c, 0),
                            colliders.size(c, 1),
                            colliders.size(c, 2),
                            0,
                            colliders.size(c, 3) != 0,
                            colour);
                case EXTRUDED_TAPERED_CAPSULE ->
                    tapered(
                            lines,
                            back,
                            centre,
                            q,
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
    private static void tapered(
            VertexConsumer lines,
            Matrix4fc back,
            Vector3f centre,
            Quaternionf q,
            float top,
            float bottom,
            float half,
            float width,
            boolean oneSided,
            int colour) {
        int segments = 24;
        int faint = oneSided ? ShapeTessellation.faint(colour) : colour;
        Vector3f p0 = new Vector3f(), p1 = new Vector3f(), w0 = new Vector3f(), w1 = new Vector3f();
        float[] shifts = width > 0 ? new float[] {-width, width} : new float[] {0};
        for (float shift : shifts) {
            for (int end = -1; end <= 1; end += 2) {
                float r = end > 0 ? top : bottom, oy = half * end;
                for (int plane = 0; plane < 3; plane++) {
                    for (int i = 0; i < segments; i++) {
                        double t0 = 2 * Math.PI * i / segments, t1 = 2 * Math.PI * (i + 1) / segments;
                        ring(plane, r, t0, p0);
                        ring(plane, r, t1, p1);
                        p0.add(shift, oy, 0);
                        p1.add(shift, oy, 0);
                        int drawn = p0.x + p1.x < -1e-6f ? faint : colour;
                        toWorld(back, centre, q, p0, w0);
                        toWorld(back, centre, q, p1, w1);
                        ClothDraw.line(lines, w0, w1, drawn);
                    }
                }
            }
            float[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (float[] side : sides) {
                toWorld(back, centre, q, p0.set(side[0] * bottom + shift, -half, side[1] * bottom), w0);
                toWorld(back, centre, q, p1.set(side[0] * top + shift, half, side[1] * top), w1);
                ClothDraw.line(lines, w0, w1, side[0] < 0 ? faint : colour);
            }
        }
    }

    /** A sphere, or a capsule along its local Y with {@code half} the straight part: three rings at each end, four sides. */
    private static void sphere(
            VertexConsumer lines, Matrix4fc back, Vector3f centre, Quaternionf q, float r, float half, int colour) {
        int segments = 24;
        Vector3f p0 = new Vector3f(), p1 = new Vector3f(), w0 = new Vector3f(), w1 = new Vector3f();
        for (int end = -1; end <= 1; end += 2) {
            if (half == 0 && end > 0) {
                break;
            }
            float oy = half * end;
            for (int plane = 0; plane < 3; plane++) {
                for (int i = 0; i < segments; i++) {
                    double t0 = 2 * Math.PI * i / segments, t1 = 2 * Math.PI * (i + 1) / segments;
                    ring(plane, r, t0, p0);
                    ring(plane, r, t1, p1);
                    p0.y += oy;
                    p1.y += oy;
                    toWorld(back, centre, q, p0, w0);
                    toWorld(back, centre, q, p1, w1);
                    ClothDraw.line(lines, w0, w1, colour);
                }
            }
        }
        if (half > 0) {
            float[][] sides = {{r, 0}, {-r, 0}, {0, r}, {0, -r}};
            for (float[] side : sides) {
                toWorld(back, centre, q, p0.set(side[0], -half, side[1]), w0);
                toWorld(back, centre, q, p1.set(side[0], half, side[1]), w1);
                ClothDraw.line(lines, w0, w1, colour);
            }
        }
    }

    private static void ring(int plane, float r, double t, Vector3f out) {
        float c = (float) Math.cos(t) * r, s = (float) Math.sin(t) * r;
        switch (plane) {
            case 0 -> out.set(c, s, 0);
            case 1 -> out.set(c, 0, s);
            default -> out.set(0, c, s);
        }
    }

    private static void box(
            VertexConsumer lines,
            Matrix4fc back,
            Vector3f centre,
            Quaternionf q,
            float hx,
            float hy,
            float hz,
            int colour) {
        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            Vector3f local = new Vector3f((i & 1) == 0 ? -hx : hx, (i & 2) == 0 ? -hy : hy, (i & 4) == 0 ? -hz : hz);
            corners[i] = toWorld(back, centre, q, local, new Vector3f());
        }
        int[][] edges = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}
        };
        for (int[] edge : edges) {
            ClothDraw.line(lines, corners[edge[0]], corners[edge[1]], colour);
        }
    }

    private static Vector3f toWorld(Matrix4fc back, Vector3f centre, Quaternionf q, Vector3f local, Vector3f out) {
        q.transform(local, out).add(centre);
        return back.transformPosition(out);
    }
}
