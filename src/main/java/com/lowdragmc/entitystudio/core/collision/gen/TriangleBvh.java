package com.lowdragmc.entitystudio.core.collision.gen;

import com.lowdragmc.entitystudio.core.collision.Triangles;
import java.util.Arrays;

/**
 * The two questions the collider generator asks of a model about a place, without going through every triangle: how
 * far the place is from the surface, and whether it is inside. A bounding volume tree, split down the middle of its
 * longest side until four triangles or fewer are left.
 *
 * <p>Inside is the generalised winding number (Jacobson et al. 2013): the solid angle the triangles take up seen from
 * the place, over the whole sphere — 1 inside a closed model whose faces point out, 0 outside it, and still about
 * right for a model with faces missing (a crate without its unseen bottom) or crossing each other, where counting ray
 * crossings goes wrong. A model wound inside out (a room seen from within) comes out negative inside, so its room is
 * not solid, which is the truth. Far clusters are taken as one dipole each, after Barill et al. 2018 ("Fast Winding
 * Numbers"), which keeps it to a few dozen nodes a place.
 */
final class TriangleBvh {

    private static final int LEAF = 4;
    /** How many cluster radii away a cluster is taken as its dipole; Barill et al. use about 2. */
    private static final double FAR = 2.0;
    /** Per node: area-weighted centre x, y, z; summed vector area x, y, z; radius about the centre; area. */
    private static final int DIPOLE = 8;

    private final float[] p;
    private final int[] tri;
    /** Triangles in tree order. */
    private final int[] order;
    /** Six floats per node: min x, y, z, max x, y, z. */
    private final float[] box;
    /** Two ints per node: a leaf's first triangle in {@link #order} and its count (negative), or its two children. */
    private final int[] node;

    private final double[] dipole;

    private int nodes;

    TriangleBvh(TriangleSoup soup) {
        this.p = soup.positions();
        this.tri = soup.triangles();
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
        int most = Math.max(1, 2 * count);
        this.box = new float[most * 6];
        this.node = new int[most * 2];
        this.dipole = new double[most * DIPOLE];
        if (count > 0) {
            build(0, count, centre);
        }
    }

    private int build(int from, int to, float[] centre) {
        int at = nodes++;
        float[] b = {
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        };
        float[] c = {
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        };
        for (int i = from; i < to; i++) {
            int t = order[i];
            for (int corner = 0; corner < 3; corner++) {
                int v = tri[t * 3 + corner] * 3;
                for (int k = 0; k < 3; k++) {
                    b[k] = Math.min(b[k], p[v + k]);
                    b[k + 3] = Math.max(b[k + 3], p[v + k]);
                }
            }
            for (int k = 0; k < 3; k++) {
                c[k] = Math.min(c[k], centre[t * 3 + k]);
                c[k + 3] = Math.max(c[k + 3], centre[t * 3 + k]);
            }
        }
        System.arraycopy(b, 0, box, at * 6, 6);
        if (to - from <= LEAF) {
            node[at * 2] = from;
            node[at * 2 + 1] = -(to - from);
            leafDipole(at, from, to);
            return at;
        }
        int axis = 0;
        for (int k = 1; k < 3; k++) {
            if (c[k + 3] - c[k] > c[axis + 3] - c[axis]) {
                axis = k;
            }
        }
        int mid = (from + to) >>> 1;
        select(from, to - 1, mid, axis, centre);
        int left = build(from, mid, centre);
        int right = build(mid, to, centre);
        node[at * 2] = left;
        node[at * 2 + 1] = right;
        int l = left * DIPOLE, r = right * DIPOLE;
        double al = dipole[l + 7], ar = dipole[r + 7];
        writeDipole(
                at,
                al + ar,
                dipole[l] * al + dipole[r] * ar,
                dipole[l + 1] * al + dipole[r + 1] * ar,
                dipole[l + 2] * al + dipole[r + 2] * ar,
                dipole[l + 3] + dipole[r + 3],
                dipole[l + 4] + dipole[r + 4],
                dipole[l + 5] + dipole[r + 5]);
        return at;
    }

    private void leafDipole(int at, int from, int to) {
        double area = 0, cx = 0, cy = 0, cz = 0, nx = 0, ny = 0, nz = 0;
        for (int i = from; i < to; i++) {
            int t = order[i] * 3;
            int a = tri[t] * 3, b = tri[t + 1] * 3, c = tri[t + 2] * 3;
            double ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
            double vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
            double x = (uy * vz - uz * vy) * 0.5, y = (uz * vx - ux * vz) * 0.5, z = (ux * vy - uy * vx) * 0.5;
            double weight = Math.sqrt(x * x + y * y + z * z);
            nx += x;
            ny += y;
            nz += z;
            area += weight;
            cx += weight * (p[a] + p[b] + p[c]) / 3;
            cy += weight * (p[a + 1] + p[b + 1] + p[c + 1]) / 3;
            cz += weight * (p[a + 2] + p[b + 2] + p[c + 2]) / 3;
        }
        writeDipole(at, area, cx, cy, cz, nx, ny, nz);
    }

    /** {@code cx, cy, cz} are the centre times {@code area}. */
    private void writeDipole(int at, double area, double cx, double cy, double cz, double nx, double ny, double nz) {
        int bo = at * 6;
        if (area > 0) {
            cx /= area;
            cy /= area;
            cz /= area;
        } else {
            cx = (box[bo] + box[bo + 3]) / 2.0;
            cy = (box[bo + 1] + box[bo + 4]) / 2.0;
            cz = (box[bo + 2] + box[bo + 5]) / 2.0;
        }
        int o = at * DIPOLE;
        dipole[o] = cx;
        dipole[o + 1] = cy;
        dipole[o + 2] = cz;
        dipole[o + 3] = nx;
        dipole[o + 4] = ny;
        dipole[o + 5] = nz;
        double rx = Math.max(Math.abs(box[bo] - cx), Math.abs(box[bo + 3] - cx));
        double ry = Math.max(Math.abs(box[bo + 1] - cy), Math.abs(box[bo + 4] - cy));
        double rz = Math.max(Math.abs(box[bo + 2] - cz), Math.abs(box[bo + 5] - cz));
        dipole[o + 6] = Math.sqrt(rx * rx + ry * ry + rz * rz);
        dipole[o + 7] = area;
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

    /** The squared distance to the nearest triangle; {@link Double#MAX_VALUE} with none. */
    double distanceSqr(double x, double y, double z) {
        if (nodes == 0) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        int[] stack = new int[64];
        int top = 0;
        stack[top++] = 0;
        while (top > 0) {
            int at = stack[--top];
            if (boxDistanceSqr(at, x, y, z) >= best) {
                continue;
            }
            int first = node[at * 2], second = node[at * 2 + 1];
            if (second <= 0) {
                for (int i = first; i < first - second; i++) {
                    int t = order[i] * 3;
                    int a = tri[t] * 3, b = tri[t + 1] * 3, c = tri[t + 2] * 3;
                    best = Math.min(
                            best,
                            Triangles.distanceSqr(
                                    x, y, z, p[a], p[a + 1], p[a + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1],
                                    p[c + 2]));
                }
                continue;
            }
            double toFirst = boxDistanceSqr(first, x, y, z), toSecond = boxDistanceSqr(second, x, y, z);
            if (top + 2 > stack.length) {
                stack = Arrays.copyOf(stack, stack.length * 2);
            }
            // the nearer one last, so it is walked first
            if (toFirst < toSecond) {
                stack[top++] = second;
                stack[top++] = first;
            } else {
                stack[top++] = first;
                stack[top++] = second;
            }
        }
        return best;
    }

    /** The winding number about the place: about 1 inside, 0 outside. */
    double winding(double x, double y, double z) {
        if (nodes == 0) {
            return 0;
        }
        double sum = 0;
        int[] stack = new int[64];
        int top = 0;
        stack[top++] = 0;
        while (top > 0) {
            int at = stack[--top];
            int o = at * DIPOLE;
            double dx = dipole[o] - x, dy = dipole[o + 1] - y, dz = dipole[o + 2] - z;
            double far = dx * dx + dy * dy + dz * dz;
            double radius = dipole[o + 6] * FAR;
            int first = node[at * 2], second = node[at * 2 + 1];
            if (far > radius * radius) {
                double length = Math.sqrt(far);
                sum += (dx * dipole[o + 3] + dy * dipole[o + 4] + dz * dipole[o + 5]) / (far * length);
                continue;
            }
            if (second <= 0) {
                for (int i = first; i < first - second; i++) {
                    int t = order[i] * 3;
                    sum += solidAngle(tri[t] * 3, tri[t + 1] * 3, tri[t + 2] * 3, x, y, z);
                }
                continue;
            }
            if (top + 2 > stack.length) {
                stack = Arrays.copyOf(stack, stack.length * 2);
            }
            stack[top++] = first;
            stack[top++] = second;
        }
        return sum / (4 * Math.PI);
    }

    /** The signed solid angle of one triangle seen from the place (Van Oosterom and Strackee), positive from behind. */
    private double solidAngle(int a, int b, int c, double x, double y, double z) {
        double ax = p[a] - x, ay = p[a + 1] - y, az = p[a + 2] - z;
        double bx = p[b] - x, by = p[b + 1] - y, bz = p[b + 2] - z;
        double cx = p[c] - x, cy = p[c + 1] - y, cz = p[c + 2] - z;
        double la = Math.sqrt(ax * ax + ay * ay + az * az);
        double lb = Math.sqrt(bx * bx + by * by + bz * bz);
        double lc = Math.sqrt(cx * cx + cy * cy + cz * cz);
        double triple = ax * (by * cz - bz * cy) + ay * (bz * cx - bx * cz) + az * (bx * cy - by * cx);
        double under = la * lb * lc
                + (ax * bx + ay * by + az * bz) * lc
                + (ax * cx + ay * cy + az * cz) * lb
                + (bx * cx + by * cy + bz * cz) * la;
        return 2 * Math.atan2(triple, under);
    }

    private double boxDistanceSqr(int at, double x, double y, double z) {
        int o = at * 6;
        double dx = Math.max(Math.max(box[o] - x, 0.0), x - box[o + 3]);
        double dy = Math.max(Math.max(box[o + 1] - y, 0.0), y - box[o + 4]);
        double dz = Math.max(Math.max(box[o + 2] - z, 0.0), z - box[o + 5]);
        return dx * dx + dy * dy + dz * dz;
    }
}
