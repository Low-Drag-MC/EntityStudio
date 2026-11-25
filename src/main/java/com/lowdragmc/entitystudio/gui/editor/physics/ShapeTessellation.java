package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ShapeOutline;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.HashMap;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A physics shape as triangles to draw it solid, and its outline edges to draw it as wire — in its bone's space, the
 * shape's own centre and turn applied. Capsules run along their local Y (our convention); hulls get one flat normal a face.
 * The outline of a sphere, capsule or box is {@link ShapeOutline}'s, so a body reads the same as a collider.
 */
public final class ShapeTessellation {

    /** Segments round a circle — half an outline's: the solid is shaded smooth under its outline */
    private static final int ROUND = ShapeOutline.SEGMENTS / 2;
    /** Rings from pole to equator */
    private static final int RINGS = 4;

    /** Three vertices a triangle, counter-clockwise from outside: {@code [x, y, z, ...]} and the matching normals */
    public final float[] positions;

    public final float[] normals;
    /** Two points a segment */
    public final float[] edges;
    /**
     * Where in {@link #edges} the faint ones start: a one-sided tapered capsule's -X half, the side it pushes nothing
     * towards — UE's {@code HalfTaperedColor} ({@code PhysDrawing.cpp:431, 477-538}). The array's length when none are.
     */
    public final int faintFrom;

    /**
     * What a faint edge's colour is multiplied by, ARGB. UE takes a fifth of the colour in linear space, alpha too —
     * under half the brightness on screen; a fifth of our outlines' alpha (under half already when not selected) would
     * not be seen at all, so a little over a third.
     */
    public static final int FAINT = 0x60707070;

    private ShapeTessellation(float[] positions, float[] normals, float[] edges, int faintFrom) {
        this.positions = positions;
        this.normals = normals;
        this.edges = edges;
        this.faintFrom = faintFrom;
    }

    /** The colour edge {@code at} (an index into {@link #edges}) is drawn in, of {@code argb} the shape's. */
    public int edgeColor(int at, int argb) {
        return at >= faintFrom ? faint(argb) : argb;
    }

    /** {@code argb} as a faint edge is drawn. */
    public static int faint(int argb) {
        return times(argb, FAINT);
    }

    private static int times(int a, int b) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            out |= ((a >>> shift & 0xFF) * (b >>> shift & 0xFF) / 255) << shift;
        }
        return out;
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    public int edgeCount() {
        return edges.length / 6;
    }

    public static ShapeTessellation of(PhysicsShape shape) {
        Builder b = new Builder(shape.center, shape.rotation);
        switch (shape.kind) {
            case SPHERE -> {
                b.capsule(shape.radius, 0);
                b.outline(EsShape.sphere(shape.radius));
            }
            case CAPSULE -> {
                b.capsule(shape.radius, shape.halfHeight);
                b.outline(EsShape.capsule(shape.radius, shape.halfHeight));
            }
            case BOX -> {
                b.box(shape.halfExtents);
                b.outline(EsShape.box(shape.halfExtents.x, shape.halfExtents.y, shape.halfExtents.z));
            }
            case CONVEX -> b.hull(shape.convexPoints, shape.convexTriangles);
            case TAPERED_CAPSULE -> {
                b.splitFaint = shape.pushesOneSide();
                b.taperedCapsule(shape.radius, shape.bottomRadius, shape.halfHeight, shape.halfWidth);
            }
        }
        int faintFrom = b.edges.size();
        b.edges.addAll(b.faint);
        return new ShapeTessellation(
                b.positions.toFloatArray(), b.normals.toFloatArray(), b.edges.toFloatArray(), faintFrom);
    }

    private static final class Builder {
        final Vector3f center;
        final Quaternionf rotation;
        final FloatArrayList positions = new FloatArrayList();
        final FloatArrayList normals = new FloatArrayList();
        final FloatArrayList edges = new FloatArrayList();
        final FloatArrayList faint = new FloatArrayList();
        /** A segment on the shape's -X side goes to {@link #faint} */
        boolean splitFaint;

        private final Vector3f p = new Vector3f(), n = new Vector3f();

        Builder(Vector3f center, Quaternionf rotation) {
            this.center = center;
            this.rotation = rotation;
        }

        void vertex(float x, float y, float z, float nx, float ny, float nz) {
            rotation.transform(p.set(x, y, z)).add(center);
            rotation.transform(n.set(nx, ny, nz));
            positions.add(p.x);
            positions.add(p.y);
            positions.add(p.z);
            normals.add(n.x);
            normals.add(n.y);
            normals.add(n.z);
        }

        void edge(float ax, float ay, float az, float bx, float by, float bz) {
            // UE splits at the plane through the axis: the YZ meridians on it are drawn in full
            FloatArrayList into = splitFaint && ax + bx < -1e-6f ? faint : edges;
            rotation.transform(p.set(ax, ay, az)).add(center);
            into.add(p.x);
            into.add(p.y);
            into.add(p.z);
            rotation.transform(p.set(bx, by, bz)).add(center);
            into.add(p.x);
            into.add(p.y);
            into.add(p.z);
        }

        /**
         * Two hemispheres {@code halfHeight} either side of the centre on Y with a cylinder between — a sphere at no height.
         * Latitude 0 is the top pole.
         */
        void capsule(float radius, float halfHeight) {
            // the top cap's bands at +halfHeight down to its equator, the bottom cap's at -halfHeight from its own
            for (int lat = 0; lat < 2 * RINGS; lat++) {
                float offset = lat < RINGS ? halfHeight : -halfHeight;
                for (int lon = 0; lon < ROUND; lon++) {
                    float[] a = ring(lat, lon, radius, offset), b = ring(lat, lon + 1, radius, offset);
                    float[] c = ring(lat + 1, lon + 1, radius, offset), d = ring(lat + 1, lon, radius, offset);
                    // the bands at the poles are fans: their quads' other halves have no area
                    if (lat == 0) {
                        tri(a, c, d);
                    } else if (lat == 2 * RINGS - 1) {
                        tri(a, b, c);
                    } else {
                        quad(a, b, c, d);
                    }
                }
            }
            if (halfHeight > 0) {
                // the cylinder between the two equators
                for (int lon = 0; lon < ROUND; lon++) {
                    quad(
                            ring(RINGS, lon, radius, halfHeight),
                            ring(RINGS, lon + 1, radius, halfHeight),
                            ring(RINGS, lon + 1, radius, -halfHeight),
                            ring(RINGS, lon, radius, -halfHeight));
                }
            }
        }

        /**
         * The hull of a sphere of {@code top} at +{@code halfHeight} on Y and one of {@code bottom} at -{@code halfHeight}
         * — the cone between them touches both at the latitude where their surfaces share a normal — and, with a
         * {@code halfWidth}, that stretched along X: each side moved out by it and a flat strip across the middle. Its
         * outline: the two rings the cone touches, and meridians from pole to pole a quarter turn apart.
         */
        void taperedCapsule(float top, float bottom, float halfHeight, float halfWidth) {
            float[][] lats = taperedLatitudes(top, bottom, halfHeight);
            float w = halfWidth;
            int seamA = ROUND / 4, seamB = 3 * ROUND / 4;
            for (int band = 0; band + 1 < lats.length; band++) {
                for (int lon = 0; lon < ROUND; lon++) {
                    float shift = w * Math.signum((float) Math.cos(2 * Math.PI * (lon + 0.5) / ROUND));
                    float[] a = tapered(lats[band], lon, ROUND, shift), b = tapered(lats[band], lon + 1, ROUND, shift);
                    float[] c = tapered(lats[band + 1], lon + 1, ROUND, shift);
                    float[] d = tapered(lats[band + 1], lon, ROUND, shift);
                    if (lats[band][0] == 0) {
                        tri(a, c, d);
                    } else if (lats[band + 1][0] == (float) Math.PI) {
                        tri(a, b, c);
                    } else {
                        quad(a, b, c, d);
                    }
                }
                if (w > 0) {
                    // the strips the width opens where the two moved sides part, a quarter turn either way of +X
                    for (int seam : new int[] {seamA, seamB}) {
                        float before = seam == seamA ? w : -w;
                        quad(
                                tapered(lats[band], seam, ROUND, before),
                                tapered(lats[band], seam, ROUND, -before),
                                tapered(lats[band + 1], seam, ROUND, -before),
                                tapered(lats[band + 1], seam, ROUND, before));
                    }
                }
            }
            // the rings the cone touches: the last latitude of the top sphere and the first of the bottom one
            for (int i = 0; i < lats.length; i++) {
                boolean ring =
                        i + 1 < lats.length && lats[i][0] == lats[i + 1][0] || i > 0 && lats[i - 1][0] == lats[i][0];
                if (!ring && lats.length > 1 && i == lats.length / 2 && noCone(lats)) {
                    ring = true; // one sphere holds the other: its equator
                }
                if (ring && Math.sin(lats[i][0]) > 1e-6f) {
                    int round = ShapeOutline.SEGMENTS;
                    for (int j = 0; j < round; j++) {
                        float shift = w * Math.signum((float) Math.cos(2 * Math.PI * (j + 0.5) / round));
                        segment(tapered(lats[i], j, round, shift), tapered(lats[i], j + 1, round, shift));
                        if (w > 0 && (j == round / 4 || j == 3 * round / 4)) {
                            segment(tapered(lats[i], j, round, -w), tapered(lats[i], j, round, w));
                        }
                    }
                }
            }
            // the meridians: +X and -X on their sides, the two across the width at both of its edges
            int round = ShapeOutline.SEGMENTS;
            float[][] meridians = w > 0
                    ? new float[][] {
                        {0, w},
                        {round / 4f, w},
                        {round / 4f, -w},
                        {round / 2f, -w},
                        {3 * round / 4f, w},
                        {3 * round / 4f, -w}
                    }
                    : new float[][] {{0, 0}, {round / 4f, 0}, {round / 2f, 0}, {3 * round / 4f, 0}};
            for (float[] meridian : meridians) {
                for (int i = 0; i + 1 < lats.length; i++) {
                    segment(
                            tapered(lats[i], meridian[0], round, meridian[1]),
                            tapered(lats[i + 1], meridian[0], round, meridian[1]));
                }
            }
            if (w > 0) {
                segment(tapered(lats[0], 0, round, -w), tapered(lats[0], 0, round, w));
                float[] last = lats[lats.length - 1];
                segment(tapered(last, 0, round, -w), tapered(last, 0, round, w));
            }
        }

        private static boolean noCone(float[][] lats) {
            for (int i = 0; i + 1 < lats.length; i++) {
                if (lats[i][0] == lats[i + 1][0]) {
                    return false;
                }
            }
            return true;
        }

        private void segment(float[] a, float[] b) {
            edge(a[0], a[1], a[2], b[0], b[1], b[2]);
        }

        /**
         * A point of the tapered capsule at a latitude {@code {theta, centre y, radius}} and longitude {@code lon} of
         * {@code round}, moved {@code shift} along X: position and normal, six floats.
         */
        private static float[] tapered(float[] lat, float lon, int round, float shift) {
            double phi = 2 * Math.PI * lon / round;
            float s = (float) Math.sin(lat[0]);
            float nx = s * (float) Math.cos(phi), ny = (float) Math.cos(lat[0]), nz = s * (float) Math.sin(phi);
            return new float[] {nx * lat[2] + shift, ny * lat[2] + lat[1], nz * lat[2], nx, ny, nz};
        }

        /**
         * Latitudes from the top pole to the bottom one, each {@code {theta, centre y, radius}}: down the top sphere to
         * where the cone touches it, then on the bottom sphere from where the cone touches that. The two spheres'
         * outward normals agree there: {@code cos theta = (bottom - top) / (2 halfHeight)}. When one sphere holds the
         * other there is no cone, and only the bigger one.
         */
        private static float[][] taperedLatitudes(float top, float bottom, float halfHeight) {
            float tangent;
            if (2 * halfHeight > Math.abs(bottom - top) + 1e-6f) {
                tangent = (float) Math.acos((bottom - top) / (2 * halfHeight));
            } else {
                tangent = top >= bottom ? (float) Math.PI : 0;
            }
            int topBands = tangent > 1e-4f ? Math.max(1, Math.round(2 * RINGS * tangent / (float) Math.PI)) : 0;
            float rest = (float) Math.PI - tangent;
            int bottomBands = rest > 1e-4f ? Math.max(1, Math.round(2 * RINGS * rest / (float) Math.PI)) : 0;
            float[][] lats = new float[(topBands > 0 ? topBands + 1 : 0) + (bottomBands > 0 ? bottomBands + 1 : 0)][];
            int k = 0;
            for (int i = 0; topBands > 0 && i <= topBands; i++) {
                lats[k++] = new float[] {tangent * i / topBands, halfHeight, top};
            }
            for (int i = 0; bottomBands > 0 && i <= bottomBands; i++) {
                float theta = i == bottomBands ? (float) Math.PI : tangent + rest * i / bottomBands;
                lats[k++] = new float[] {theta, -halfHeight, bottom};
            }
            if (topBands > 0 && bottomBands == 0) {
                lats[k - 1][0] = (float) Math.PI;
            }
            return lats;
        }

        void outline(EsShape primitive) {
            for (float[] line : ShapeOutline.edges(primitive)) {
                edge(line[0], line[1], line[2], line[3], line[4], line[5]);
            }
        }

        /**
         * A point at latitude {@code lat} (0 the top pole, {@code 2 RINGS} the bottom) and longitude {@code lon}, raised by
         * {@code offset}: position and normal, six floats.
         */
        private float[] ring(int lat, int lon, float radius, float offset) {
            double theta = Math.PI * lat / (2 * RINGS);
            double phi = 2 * Math.PI * lon / ROUND;
            float ny = (float) Math.cos(theta);
            float s = (float) Math.sin(theta);
            float nx = s * (float) Math.cos(phi), nz = s * (float) Math.sin(phi);
            return new float[] {nx * radius, ny * radius + offset, nz * radius, nx, ny, nz};
        }

        private void quad(float[] a, float[] b, float[] c, float[] d) {
            tri(a, b, c);
            tri(a, c, d);
        }

        private void tri(float[] a, float[] b, float[] c) {
            vertex(a[0], a[1], a[2], a[3], a[4], a[5]);
            vertex(b[0], b[1], b[2], b[3], b[4], b[5]);
            vertex(c[0], c[1], c[2], c[3], c[4], c[5]);
        }

        void box(Vector3f h) {
            float[][] corners = new float[8][];
            for (int i = 0; i < 8; i++) {
                corners[i] =
                        new float[] {(i & 1) == 0 ? -h.x : h.x, (i & 2) == 0 ? -h.y : h.y, (i & 4) == 0 ? -h.z : h.z};
            }
            // faces wound outward: -x, +x, -y, +y, -z, +z
            int[][] faces = {{0, 4, 6, 2}, {1, 3, 7, 5}, {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}};
            float[][] normals = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
            for (int f = 0; f < 6; f++) {
                int[] q = faces[f];
                float[] nn = normals[f];
                int[][] tris = {{q[0], q[1], q[2]}, {q[0], q[2], q[3]}};
                for (int[] t : tris) {
                    for (int v : t) {
                        vertex(corners[v][0], corners[v][1], corners[v][2], nn[0], nn[1], nn[2]);
                    }
                }
            }
        }

        /** A hull's own triangles, a flat normal each; the edges between faces that are not in one plane. */
        void hull(float[] points, int[] triangles) {
            Vector3f u = new Vector3f(), w = new Vector3f(), normal = new Vector3f();
            int count = triangles.length / 3;
            float[] faceNormals = new float[3 * count];
            for (int t = 0; t < count; t++) {
                int a = 3 * triangles[3 * t], b = 3 * triangles[3 * t + 1], c = 3 * triangles[3 * t + 2];
                u.set(points[b] - points[a], points[b + 1] - points[a + 1], points[b + 2] - points[a + 2]);
                w.set(points[c] - points[a], points[c + 1] - points[a + 1], points[c + 2] - points[a + 2]);
                u.cross(w, normal);
                if (normal.lengthSquared() > 0) {
                    normal.normalize();
                }
                faceNormals[3 * t] = normal.x;
                faceNormals[3 * t + 1] = normal.y;
                faceNormals[3 * t + 2] = normal.z;
                for (int k : new int[] {a, b, c}) {
                    vertex(points[k], points[k + 1], points[k + 2], normal.x, normal.y, normal.z);
                }
            }
            // an edge shared by two triangles is drawn when their faces turn by more than a few degrees
            Map<Long, Integer> firstFace = new HashMap<>();
            for (int t = 0; t < count; t++) {
                for (int k = 0; k < 3; k++) {
                    int i = triangles[3 * t + k], j = triangles[3 * t + (k + 1) % 3];
                    long key = (long) Math.min(i, j) << 32 | Math.max(i, j);
                    Integer other = firstFace.putIfAbsent(key, t);
                    if (other != null) {
                        float dot = faceNormals[3 * t] * faceNormals[3 * other]
                                + faceNormals[3 * t + 1] * faceNormals[3 * other + 1]
                                + faceNormals[3 * t + 2] * faceNormals[3 * other + 2];
                        if (dot < 0.995f) {
                            edge(
                                    points[3 * i],
                                    points[3 * i + 1],
                                    points[3 * i + 2],
                                    points[3 * j],
                                    points[3 * j + 1],
                                    points[3 * j + 2]);
                        }
                    }
                }
            }
        }
    }
}
