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

    private ShapeTessellation(float[] positions, float[] normals, float[] edges) {
        this.positions = positions;
        this.normals = normals;
        this.edges = edges;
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
        }
        return new ShapeTessellation(b.positions.toFloatArray(), b.normals.toFloatArray(), b.edges.toFloatArray());
    }

    private static final class Builder {
        final Vector3f center;
        final Quaternionf rotation;
        final FloatArrayList positions = new FloatArrayList();
        final FloatArrayList normals = new FloatArrayList();
        final FloatArrayList edges = new FloatArrayList();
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
            rotation.transform(p.set(ax, ay, az)).add(center);
            edges.add(p.x);
            edges.add(p.y);
            edges.add(p.z);
            rotation.transform(p.set(bx, by, bz)).add(center);
            edges.add(p.x);
            edges.add(p.y);
            edges.add(p.z);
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
