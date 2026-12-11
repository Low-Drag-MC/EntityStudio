package com.lowdragmc.entitystudio.core.physics.gen;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The convex hull of points as outward triangles (QuickHull). It adds the point farthest outside first, so stopped at a
 * number of corners it is the greedy best hull of that size — UE's MaxHullVerts.
 */
public final class QuickHull {

    /** {@code vertices} {@code [x, y, z, ...]}, {@code triangles} three indices each, counter-clockwise from outside */
    public record Hull(float[] vertices, int[] triangles) {
        public int vertexCount() {
            return vertices.length / 3;
        }
    }

    private static final class Face {
        final int a, b, c;
        final double nx, ny, nz, d;
        final IntArrayList outside = new IntArrayList();
        boolean dead;
        boolean visible;

        Face(int a, int b, int c, double[] p) {
            this.a = a;
            this.b = b;
            this.c = c;
            double ux = p[3 * b] - p[3 * a], uy = p[3 * b + 1] - p[3 * a + 1], uz = p[3 * b + 2] - p[3 * a + 2];
            double vx = p[3 * c] - p[3 * a], vy = p[3 * c + 1] - p[3 * a + 1], vz = p[3 * c + 2] - p[3 * a + 2];
            double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
            double length = Math.sqrt(x * x + y * y + z * z);
            nx = length > 0 ? x / length : 0;
            ny = length > 0 ? y / length : 0;
            nz = length > 0 ? z / length : 0;
            d = nx * p[3 * a] + ny * p[3 * a + 1] + nz * p[3 * a + 2];
        }

        double distance(double[] p, int i) {
            return nx * p[3 * i] + ny * p[3 * i + 1] + nz * p[3 * i + 2] - d;
        }

        int vertex(int k) {
            return k == 0 ? a : k == 1 ? b : c;
        }
    }

    private QuickHull() {}

    /** The hull of {@code count} points, at most {@code maxVertices} corners; null when they span no volume. */
    @Nullable
    public static Hull build(float[] points, int count, int maxVertices) {
        if (count < 4) {
            return null;
        }
        double[] p = new double[3 * count];
        double scale = 0;
        for (int i = 0; i < 3 * count; i++) {
            p[i] = points[i];
            scale = Math.max(scale, Math.abs(p[i]));
        }
        double epsilon = Math.max(scale, 1.0e-3) * 1.0e-6 * 3;

        int[] simplex = initialSimplex(p, count, epsilon);
        if (simplex == null) {
            return null;
        }

        List<Face> faces = new ArrayList<>();
        Long2ObjectOpenHashMap<Face> edges = new Long2ObjectOpenHashMap<>();
        int s0 = simplex[0], s1 = simplex[1], s2 = simplex[2], s3 = simplex[3];
        // the fourth point is below the first face, so these four all face out
        addFace(new Face(s0, s1, s2, p), faces, edges);
        addFace(new Face(s0, s3, s1, p), faces, edges);
        addFace(new Face(s1, s3, s2, p), faces, edges);
        addFace(new Face(s2, s3, s0, p), faces, edges);

        IntArrayList pending = new IntArrayList();
        for (int i = 0; i < count; i++) {
            if (i != s0 && i != s1 && i != s2 && i != s3) {
                pending.add(i);
            }
        }
        assign(pending, faces, p, epsilon);

        int vertices = 4;
        while (vertices < maxVertices) {
            Face from = null;
            int eye = -1;
            double farthest = epsilon;
            for (Face face : faces) {
                if (face.dead) {
                    continue;
                }
                for (int k = 0; k < face.outside.size(); k++) {
                    int i = face.outside.getInt(k);
                    double distance = face.distance(p, i);
                    if (distance > farthest) {
                        farthest = distance;
                        from = face;
                        eye = i;
                    }
                }
            }
            if (from == null) {
                break;
            }
            addPoint(eye, from, faces, edges, p, epsilon);
            vertices = countVertices(faces);
        }

        return output(faces, p);
    }

    /** Four points spanning a volume: the two farthest of the extremes, the farthest from their line, from their plane. */
    @Nullable
    private static int[] initialSimplex(double[] p, int count, double epsilon) {
        int[] extremes = new int[6];
        for (int i = 1; i < count; i++) {
            for (int axis = 0; axis < 3; axis++) {
                if (p[3 * i + axis] < p[3 * extremes[2 * axis] + axis]) {
                    extremes[2 * axis] = i;
                }
                if (p[3 * i + axis] > p[3 * extremes[2 * axis + 1] + axis]) {
                    extremes[2 * axis + 1] = i;
                }
            }
        }
        int a = 0, b = 0;
        double best = -1;
        for (int i = 0; i < 6; i++) {
            for (int j = i + 1; j < 6; j++) {
                double d = distanceSquared(p, extremes[i], extremes[j]);
                if (d > best) {
                    best = d;
                    a = extremes[i];
                    b = extremes[j];
                }
            }
        }
        if (best < epsilon * epsilon) {
            return null;
        }

        double ux = p[3 * b] - p[3 * a], uy = p[3 * b + 1] - p[3 * a + 1], uz = p[3 * b + 2] - p[3 * a + 2];
        int c = -1;
        best = 0;
        for (int i = 0; i < count; i++) {
            double vx = p[3 * i] - p[3 * a], vy = p[3 * i + 1] - p[3 * a + 1], vz = p[3 * i + 2] - p[3 * a + 2];
            double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
            double d = x * x + y * y + z * z;
            if (d > best) {
                best = d;
                c = i;
            }
        }
        if (c < 0 || Math.sqrt(best) / Math.sqrt(distanceSquared(p, a, b)) < epsilon) {
            return null;
        }

        Face plane = new Face(a, b, c, p);
        int d = -1;
        best = 0;
        for (int i = 0; i < count; i++) {
            double distance = Math.abs(plane.distance(p, i));
            if (distance > best) {
                best = distance;
                d = i;
            }
        }
        if (d < 0 || best < epsilon) {
            return null;
        }
        // the face (a, b, c) must have d below it
        return plane.distance(p, d) < 0 ? new int[] {a, b, c, d} : new int[] {a, c, b, d};
    }

    private static double distanceSquared(double[] p, int i, int j) {
        double x = p[3 * i] - p[3 * j], y = p[3 * i + 1] - p[3 * j + 1], z = p[3 * i + 2] - p[3 * j + 2];
        return x * x + y * y + z * z;
    }

    private static long edge(int from, int to) {
        return (long) from << 32 | (to & 0xFFFFFFFFL);
    }

    private static void addFace(Face face, List<Face> faces, Long2ObjectOpenHashMap<Face> edges) {
        faces.add(face);
        edges.put(edge(face.a, face.b), face);
        edges.put(edge(face.b, face.c), face);
        edges.put(edge(face.c, face.a), face);
    }

    /** Each point to the first face it is outside of; the rest are inside and go. */
    private static void assign(IntArrayList points, List<Face> faces, double[] p, double epsilon) {
        for (int k = 0; k < points.size(); k++) {
            int i = points.getInt(k);
            for (Face face : faces) {
                if (!face.dead && face.distance(p, i) > epsilon) {
                    face.outside.add(i);
                    break;
                }
            }
        }
    }

    private static void addPoint(
            int eye, Face start, List<Face> faces, Long2ObjectOpenHashMap<Face> edges, double[] p, double epsilon) {
        // the faces the eye sees, and the horizon around them in order of the visible faces' own edges
        List<Face> visible = new ArrayList<>();
        ArrayDeque<Face> queue = new ArrayDeque<>();
        start.visible = true;
        queue.add(start);
        while (!queue.isEmpty()) {
            Face face = queue.poll();
            visible.add(face);
            for (int k = 0; k < 3; k++) {
                Face other = edges.get(edge(face.vertex((k + 1) % 3), face.vertex(k)));
                if (other != null && !other.visible && !other.dead && other.distance(p, eye) > epsilon) {
                    other.visible = true;
                    queue.add(other);
                }
            }
        }

        IntArrayList horizon = new IntArrayList();
        for (Face face : visible) {
            for (int k = 0; k < 3; k++) {
                int u = face.vertex(k), v = face.vertex((k + 1) % 3);
                Face other = edges.get(edge(v, u));
                if (other == null || !other.visible) {
                    horizon.add(u);
                    horizon.add(v);
                }
            }
        }

        IntArrayList orphans = new IntArrayList();
        for (Face face : visible) {
            face.dead = true;
            for (int k = 0; k < 3; k++) {
                long key = edge(face.vertex(k), face.vertex((k + 1) % 3));
                if (edges.get(key) == face) {
                    edges.remove(key);
                }
            }
            for (int k = 0; k < face.outside.size(); k++) {
                int i = face.outside.getInt(k);
                if (i != eye) {
                    orphans.add(i);
                }
            }
            face.outside.clear();
        }

        List<Face> created = new ArrayList<>();
        for (int k = 0; k < horizon.size(); k += 2) {
            Face face = new Face(horizon.getInt(k), horizon.getInt(k + 1), eye, p);
            addFace(face, faces, edges);
            created.add(face);
        }
        assign(orphans, created, p, epsilon);
        faces.removeIf(face -> face.dead);
    }

    private static int countVertices(List<Face> faces) {
        BitSet used = new BitSet();
        for (Face face : faces) {
            used.set(face.a);
            used.set(face.b);
            used.set(face.c);
        }
        return used.cardinality();
    }

    private static Hull output(List<Face> faces, double[] p) {
        int[] remap = new int[p.length / 3];
        Arrays.fill(remap, -1);
        IntArrayList order = new IntArrayList();
        int[] triangles = new int[3 * faces.size()];
        int t = 0;
        for (Face face : faces) {
            for (int k = 0; k < 3; k++) {
                int v = face.vertex(k);
                if (remap[v] < 0) {
                    remap[v] = order.size();
                    order.add(v);
                }
                triangles[t++] = remap[v];
            }
        }
        float[] vertices = new float[3 * order.size()];
        for (int i = 0; i < order.size(); i++) {
            int v = order.getInt(i);
            vertices[3 * i] = (float) p[3 * v];
            vertices[3 * i + 1] = (float) p[3 * v + 1];
            vertices[3 * i + 2] = (float) p[3 * v + 2];
        }
        return new Hull(vertices, triangles);
    }

    /** Cubic units, from the outward triangles. */
    public static double volume(Hull hull) {
        double six = 0;
        float[] v = hull.vertices;
        int[] t = hull.triangles;
        for (int i = 0; i + 2 < t.length; i += 3) {
            int a = 3 * t[i], b = 3 * t[i + 1], c = 3 * t[i + 2];
            six += v[a] * ((double) v[b + 1] * v[c + 2] - (double) v[b + 2] * v[c + 1])
                    - v[a + 1] * ((double) v[b] * v[c + 2] - (double) v[b + 2] * v[c])
                    + v[a + 2] * ((double) v[b] * v[c + 1] - (double) v[b + 1] * v[c]);
        }
        return six / 6;
    }
}
