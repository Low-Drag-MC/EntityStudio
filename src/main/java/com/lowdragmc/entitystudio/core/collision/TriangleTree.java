package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.IntPredicate;
import org.jetbrains.annotations.Nullable;

/**
 * Which triangles of a {@link CollisionMesh} are near a box or on a ray, without going through all of them: a bounding
 * volume tree, split down the middle of its longest side until {@link #LEAF} triangles or fewer are left. In the mesh's
 * own space.
 *
 * <p>At most about twelve bytes a triangle: the triangles in tree order, and per node its box and either its two
 * children or its run of triangles.
 */
public final class TriangleTree {

    private static final int LEAF = 16;

    private final float[] p;
    private final int[] tri;
    private final int[] order;
    /** Six floats per node: min x, y, z, max x, y, z. */
    private float[] box;
    /** Two ints per node: a leaf's first triangle in {@link #order} and its count (negative), or its two children. */
    private int[] node;

    private int nodes;

    private TriangleTree(CollisionMesh mesh) {
        this.p = mesh.positions();
        this.tri = mesh.indices();
        int count = tri.length / 3;
        this.order = new int[count];
        float[] centre = new float[count * 3];
        for (int t = 0; t < count; t++) {
            order[t] = t;
            for (int k = 0; k < 3; k++) {
                centre[t * 3 + k] =
                        (p[tri[t * 3] * 3 + k] + p[tri[t * 3 + 1] * 3 + k] + p[tri[t * 3 + 2] * 3 + k]) / 3f;
            }
        }
        // halving a run of more than LEAF leaves at least LEAF / 2 in each leaf
        int most = 2 * (count / (LEAF / 2) + 1);
        this.box = new float[most * 6];
        this.node = new int[most * 2];
        if (count > 0) {
            build(0, count, centre);
        }
        box = Arrays.copyOf(box, nodes * 6);
        node = Arrays.copyOf(node, nodes * 2);
    }

    public static TriangleTree of(CollisionMesh mesh) {
        return new TriangleTree(mesh);
    }

    /**
     * The mesh's tree, built once on {@code executor} on first asking and kept with the mesh; null until it is built,
     * and for good when building it failed or the executor would not take it.
     */
    @Nullable
    public static TriangleTree ready(CollisionMesh mesh, Executor executor) {
        CompletableFuture<TriangleTree> tree = mesh.tree;
        if (tree == null) {
            synchronized (mesh) {
                tree = mesh.tree;
                if (tree == null) {
                    tree = build(mesh, executor);
                    mesh.tree = tree;
                }
            }
        }
        return tree.getNow(null);
    }

    /**
     * The mesh's tree as {@link #ready} keeps it, built here and now when it is not yet: for a caller whose answer is
     * kept and cannot be asked again once the tree is there. Null only when building it failed.
     */
    @Nullable
    public static TriangleTree now(CollisionMesh mesh, Executor executor) {
        TriangleTree tree = ready(mesh, executor);
        if (tree != null) {
            return tree;
        }
        CompletableFuture<TriangleTree> building = mesh.tree;
        if (!building.isDone()) {
            // the build under way finishes into a future already answered, and is dropped
            try {
                building.complete(of(mesh));
            } catch (RuntimeException failure) {
                WarnOnce.warn("triangle-tree-failed", failure, "A mesh of {} triangles", mesh.triangleCount());
                building.complete(null);
            }
        }
        return building.getNow(null);
    }

    private static CompletableFuture<TriangleTree> build(CollisionMesh mesh, Executor executor) {
        int triangles = mesh.triangleCount();
        try {
            return CompletableFuture.supplyAsync(() -> of(mesh), executor).exceptionally(failure -> {
                WarnOnce.warn("triangle-tree-failed", failure, "A mesh of {} triangles", triangles);
                return null;
            });
        } catch (RejectedExecutionException shutDown) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private int build(int from, int to, float[] centre) {
        int at = nodes++;
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, z0 = Float.MAX_VALUE;
        float x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE, z1 = -Float.MAX_VALUE;
        float cx0 = Float.MAX_VALUE, cy0 = Float.MAX_VALUE, cz0 = Float.MAX_VALUE;
        float cx1 = -Float.MAX_VALUE, cy1 = -Float.MAX_VALUE, cz1 = -Float.MAX_VALUE;
        for (int i = from; i < to; i++) {
            int t = order[i];
            for (int corner = 0; corner < 3; corner++) {
                int v = tri[t * 3 + corner] * 3;
                x0 = Math.min(x0, p[v]);
                y0 = Math.min(y0, p[v + 1]);
                z0 = Math.min(z0, p[v + 2]);
                x1 = Math.max(x1, p[v]);
                y1 = Math.max(y1, p[v + 1]);
                z1 = Math.max(z1, p[v + 2]);
            }
            cx0 = Math.min(cx0, centre[t * 3]);
            cy0 = Math.min(cy0, centre[t * 3 + 1]);
            cz0 = Math.min(cz0, centre[t * 3 + 2]);
            cx1 = Math.max(cx1, centre[t * 3]);
            cy1 = Math.max(cy1, centre[t * 3 + 1]);
            cz1 = Math.max(cz1, centre[t * 3 + 2]);
        }
        int b = at * 6;
        box[b] = x0;
        box[b + 1] = y0;
        box[b + 2] = z0;
        box[b + 3] = x1;
        box[b + 4] = y1;
        box[b + 5] = z1;
        if (to - from <= LEAF) {
            node[at * 2] = from;
            node[at * 2 + 1] = -(to - from);
            return at;
        }
        float dx = cx1 - cx0, dy = cy1 - cy0, dz = cz1 - cz0;
        int axis = dx >= dy && dx >= dz ? 0 : dy >= dz ? 1 : 2;
        int mid = (from + to) >>> 1;
        select(from, to - 1, mid, axis, centre);
        int left = build(from, mid, centre);
        int right = build(mid, to, centre);
        node[at * 2] = left;
        node[at * 2 + 1] = right;
        return at;
    }

    /** Puts the {@code k}th smallest along {@code axis} at {@code k}, smaller ones before it (quickselect). */
    private void select(int lo, int hi, int k, int axis, float[] centre) {
        while (lo < hi) {
            float pivot = centre[order[(lo + hi) >>> 1] * 3 + axis];
            int i = lo, j = hi;
            while (i <= j) {
                while (centre[order[i] * 3 + axis] < pivot) {
                    i++;
                }
                while (centre[order[j] * 3 + axis] > pivot) {
                    j--;
                }
                if (i <= j) {
                    int swap = order[i];
                    order[i] = order[j];
                    order[j] = swap;
                    i++;
                    j--;
                }
            }
            if (k <= j) {
                hi = j;
            } else if (k >= i) {
                lo = i;
            } else {
                return;
            }
        }
    }

    /**
     * Each triangle whose box meets the box from {@code x0, y0, z0} to {@code x1, y1, z1}, until {@code each} says
     * stop by answering false; whether it was let finish.
     */
    public boolean query(float x0, float y0, float z0, float x1, float y1, float z1, IntPredicate each) {
        if (nodes == 0) {
            return true;
        }
        int[] stack = new int[STACK];
        int top = 0;
        stack[top++] = 0;
        while (top > 0) {
            int at = stack[--top];
            int b = at * 6;
            if (box[b] > x1
                    || box[b + 3] < x0
                    || box[b + 1] > y1
                    || box[b + 4] < y0
                    || box[b + 2] > z1
                    || box[b + 5] < z0) {
                continue;
            }
            int count = node[at * 2 + 1];
            if (count <= 0) {
                int from = node[at * 2];
                for (int i = from; i < from - count; i++) {
                    int t = order[i];
                    if (meets(t, x0, y0, z0, x1, y1, z1) && !each.test(t)) {
                        return false;
                    }
                }
            } else {
                if (top + 2 > stack.length) {
                    stack = Arrays.copyOf(stack, stack.length * 2);
                }
                stack[top++] = node[at * 2];
                stack[top++] = count;
            }
        }
        return true;
    }

    /**
     * Whether the ray from {@code o} along {@code d} meets a triangle at a fraction of {@code d} above 0 and under
     * {@code before}: from a triangle's front only — counter-clockwise as the ray sees it — unless {@code bothSides}. What
     * Box3D's ray cast against the mesh answers (doc 83 §14.4).
     */
    public boolean ray(
            double ox, double oy, double oz, double dx, double dy, double dz, double before, boolean bothSides) {
        return ray(ox, oy, oz, dx, dy, dz, before, bothSides, new int[STACK]);
    }

    /** A walk's stack, enough for any tree but a deep one, which grows its own copy. */
    public static final int STACK = 64;

    /** The same, {@code stack} the scratch its walk keeps: for a caller asking many rays on one thread. */
    public boolean ray(
            double ox,
            double oy,
            double oz,
            double dx,
            double dy,
            double dz,
            double before,
            boolean bothSides,
            int[] stack) {
        if (nodes == 0) {
            return false;
        }
        int top = 0;
        stack[top++] = 0;
        while (top > 0) {
            int at = stack[--top];
            if (!boxMeets(at * 6, ox, oy, oz, dx, dy, dz, before)) {
                continue;
            }
            int count = node[at * 2 + 1];
            if (count <= 0) {
                int from = node[at * 2];
                for (int i = from; i < from - count; i++) {
                    if (along(order[i], ox, oy, oz, dx, dy, dz, before, bothSides ? FRONT | BACK : FRONT) >= 0) {
                        return true;
                    }
                }
            } else {
                if (top + 2 > stack.length) {
                    stack = Arrays.copyOf(stack, stack.length * 2);
                }
                stack[top++] = node[at * 2];
                stack[top++] = count;
            }
        }
        return false;
    }

    /** A side of a triangle {@link #first} takes: its front, counter-clockwise as the ray sees it. */
    public static final int FRONT = 1;

    /** A side of a triangle {@link #first} takes: its back. */
    public static final int BACK = 2;

    /**
     * The first triangle the ray from {@code o} along {@code d} meets at a fraction of {@code d} above 0 and under
     * {@code before}, from a side {@code sides} takes ({@link #FRONT}, {@link #BACK} or both): its index in the mesh, -1
     * when there is none; how far along the ray in {@code along[0]}. {@code stack} as {@link #ray}'s.
     */
    public int first(
            double ox,
            double oy,
            double oz,
            double dx,
            double dy,
            double dz,
            double before,
            int sides,
            int[] stack,
            double[] along) {
        int found = -1;
        double nearest = before;
        int top = 0;
        if (nodes > 0) {
            stack[top++] = 0;
        }
        while (top > 0) {
            int at = stack[--top];
            if (!boxMeets(at * 6, ox, oy, oz, dx, dy, dz, nearest)) {
                continue;
            }
            int count = node[at * 2 + 1];
            if (count <= 0) {
                int from = node[at * 2];
                for (int i = from; i < from - count; i++) {
                    double met = along(order[i], ox, oy, oz, dx, dy, dz, nearest, sides);
                    if (met >= 0) {
                        nearest = met;
                        found = order[i];
                    }
                }
            } else {
                if (top + 2 > stack.length) {
                    stack = Arrays.copyOf(stack, stack.length * 2);
                }
                stack[top++] = node[at * 2];
                stack[top++] = count;
            }
        }
        along[0] = nearest;
        return found;
    }

    private boolean boxMeets(int b, double ox, double oy, double oz, double dx, double dy, double dz, double before) {
        // a hair wider: a triangle lying on the box's face is met on it
        double padX = 1.0E-6 * (1 + Math.abs(box[b]) + Math.abs(box[b + 3]));
        double padY = 1.0E-6 * (1 + Math.abs(box[b + 1]) + Math.abs(box[b + 4]));
        double padZ = 1.0E-6 * (1 + Math.abs(box[b + 2]) + Math.abs(box[b + 5]));
        return entersBox(
                        box[b] - padX,
                        box[b + 1] - padY,
                        box[b + 2] - padZ,
                        box[b + 3] + padX,
                        box[b + 4] + padY,
                        box[b + 5] + padZ,
                        ox,
                        oy,
                        oz,
                        dx,
                        dy,
                        dz,
                        before)
                >= 0;
    }

    /**
     * Where the segment {@code o + t d}, {@code t} in [0, {@code before}], first is in the box: 0 when it starts in it;
     * negative when it never is.
     */
    public static double entersBox(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            double ox,
            double oy,
            double oz,
            double dx,
            double dy,
            double dz,
            double before) {
        double near = 0, far = before;
        for (int axis = 0; axis < 3; axis++) {
            double o = axis == 0 ? ox : axis == 1 ? oy : oz;
            double d = axis == 0 ? dx : axis == 1 ? dy : dz;
            double lo = axis == 0 ? minX : axis == 1 ? minY : minZ;
            double hi = axis == 0 ? maxX : axis == 1 ? maxY : maxZ;
            if (d == 0) {
                if (o < lo || o > hi) {
                    return -1;
                }
                continue;
            }
            double t0 = (lo - o) / d, t1 = (hi - o) / d;
            near = Math.max(near, Math.min(t0, t1));
            far = Math.min(far, Math.max(t0, t1));
            if (near > far) {
                return -1;
            }
        }
        return near;
    }

    /**
     * How far along the ray triangle {@code t} is met from a side {@code sides} takes, above 0 and under
     * {@code before}; -1 when it is not.
     */
    private double along(
            int t, double ox, double oy, double oz, double dx, double dy, double dz, double before, int sides) {
        int a = tri[t * 3] * 3, b = tri[t * 3 + 1] * 3, c = tri[t * 3 + 2] * 3;
        double ax = p[a], ay = p[a + 1], az = p[a + 2];
        double e1x = p[b] - ax, e1y = p[b + 1] - ay, e1z = p[b + 2] - az;
        double e2x = p[c] - ax, e2y = p[c + 1] - ay, e2z = p[c + 2] - az;
        double px = dy * e2z - dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y - dy * e2x;
        // -(d · (e1 × e2)): above 0 when the ray comes at the triangle's front
        double det = e1x * px + e1y * py + e1z * pz;
        if (det == 0 || (sides & (det > 0 ? FRONT : BACK)) == 0) {
            return -1;
        }
        double inverse = 1 / det;
        double sx = ox - ax, sy = oy - ay, sz = oz - az;
        double u = (sx * px + sy * py + sz * pz) * inverse;
        if (u < 0 || u > 1) {
            return -1;
        }
        double qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
        double v = (dx * qx + dy * qy + dz * qz) * inverse;
        if (v < 0 || u + v > 1) {
            return -1;
        }
        double along = (e2x * qx + e2y * qy + e2z * qz) * inverse;
        return along > 0 && along < before ? along : -1;
    }

    private boolean meets(int t, float x0, float y0, float z0, float x1, float y1, float z1) {
        int a = tri[t * 3] * 3, b = tri[t * 3 + 1] * 3, c = tri[t * 3 + 2] * 3;
        return Math.max(p[a], Math.max(p[b], p[c])) >= x0
                && Math.min(p[a], Math.min(p[b], p[c])) <= x1
                && Math.max(p[a + 1], Math.max(p[b + 1], p[c + 1])) >= y0
                && Math.min(p[a + 1], Math.min(p[b + 1], p[c + 1])) <= y1
                && Math.max(p[a + 2], Math.max(p[b + 2], p[c + 2])) >= z0
                && Math.min(p[a + 2], Math.min(p[b + 2], p[c + 2])) <= z1;
    }
}
