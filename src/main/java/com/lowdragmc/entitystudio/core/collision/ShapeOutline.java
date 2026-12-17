package com.lowdragmc.entitystudio.core.collision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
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
        return edges(shape, SEGMENTS);
    }

    /** {@link #edges(EsShape)} with {@code segments} to a circle, an even number: a capsule's cap is half of one. */
    public static List<float[]> edges(EsShape shape, int segments) {
        List<float[]> lines = new ArrayList<>();
        switch (shape.kind) {
            case BOX -> box(lines, shape.halfExtents);
            case SPHERE -> {
                // three great circles: the shape has no orientation, but whatever it hangs on does
                circle(lines, shape.radius, 0f, 0, 2, segments);
                circle(lines, shape.radius, 0f, 0, 1, segments);
                circle(lines, shape.radius, 0f, 2, 1, segments);
            }
            case CAPSULE -> {
                // The rings are at ±halfHeight and the caps sit on top of them, which is what the field means to
                // the runtime and what an author gets wrong. Rings at ±(halfHeight + radius) would draw a shorter
                // capsule than the one being queried.
                float r = shape.radius;
                float h = Math.max(0f, shape.halfHeight);
                circle(lines, r, h, 0, 2, segments);
                // one of no length is a sphere: its two rings one, drawn once
                if (h > 0f) {
                    circle(lines, r, -h, 0, 2, segments);
                    lines.add(new float[] {r, -h, 0f, r, h, 0f});
                    lines.add(new float[] {-r, -h, 0f, -r, h, 0f});
                    lines.add(new float[] {0f, -h, r, 0f, h, r});
                    lines.add(new float[] {0f, -h, -r, 0f, h, -r});
                }
                cap(lines, r, h, 1f, segments);
                cap(lines, r, h, -1f, segments);
            }
            case CONVEX -> addEdges(lines, creases(shape.hullPoints(), shape.hullTriangles()), 1f, 1f, 1f);
            case MESH -> {
                CollisionMesh mesh = shape.collisionMesh;
                if (mesh != null) {
                    float[] edges = MESH_CREASES.computeIfAbsent(mesh, m -> creases(m.positions(), m.indices()));
                    addEdges(lines, edges, shape.meshScale.x, shape.meshScale.y, shape.meshScale.z);
                }
            }
        }
        return lines;
    }

    /**
     * The most edges a mesh's outline draws. A scanned statue is a hundred thousand of them, drawn every frame while it
     * is selected; past this many only the sharpest are kept, which still draws its silhouette and its corners.
     */
    public static final int MAX_MESH_EDGES = 20_000;

    /** A dihedral flatter than this ({@link #bend}) is not an edge anyone drew. */
    static final float FLAT = 1.0E-4f;

    /**
     * How far from flat two faces meeting at an edge are, by the cosine between their normals: one minus its size, so
     * a face wound the other way from its neighbour — which a collider does not mind, and nobody sees in a model — or a
     * face's own copy wound backwards for its back is flat with it.
     */
    static double bend(double cos) {
        return 1 - Math.abs(cos);
    }

    /** Each mesh's creases, worked out once: the triangles do not change while the mesh is the same object. */
    private static final Map<CollisionMesh, float[]> MESH_CREASES = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * The edges of a triangle set worth drawing, as flat {@code [ax, ay, az, bx, by, bz]} runs: every edge but the
     * one between two faces in the same plane — a hull's square side and a floor's two triangles are drawn as one
     * face, the way they were modelled. Corners in the same place are one corner here, so a seam the renderer split
     * for its UVs is not drawn as a crease. At most {@link #MAX_MESH_EDGES}, the sharpest first.
     */
    static float[] creases(float[] positions, int[] indices) {
        int vertices = positions.length / 3;
        // one id per place
        int[] place = new int[vertices];
        Map<Place, Integer> first = new HashMap<>();
        for (int i = 0; i < vertices; i++) {
            // + 0 makes a negative zero a zero, which a record's float equality tells apart
            Place at = new Place(positions[i * 3] + 0f, positions[i * 3 + 1] + 0f, positions[i * 3 + 2] + 0f);
            Integer seen = first.putIfAbsent(at, i);
            place[i] = seen == null ? i : seen;
        }
        int triangles = indices.length / 3;
        float[] normals = new float[triangles * 3];
        Map<Long, Edge> edges = new HashMap<>();
        Set<Face> faces = new HashSet<>();
        for (int t = 0; t < triangles; t++) {
            int a = place[indices[t * 3]], b = place[indices[t * 3 + 1]], c = place[indices[t * 3 + 2]];
            // a face of no area, its corners in a line, is drawn as nothing and bends no edge; a face twice — its
            // back a copy wound the other way — is one face, else its rim would be a fold
            int lo = Math.min(a, Math.min(b, c)), hi = Math.max(a, Math.max(b, c));
            if (!normal(positions, a, b, c, normals, t) || !faces.add(new Face(lo, a + b + c - lo - hi, hi))) {
                continue;
            }
            int[] corners = {a, b, c};
            for (int k = 0; k < 3; k++) {
                int from = corners[k], to = corners[(k + 1) % 3];
                long key = ((long) Math.min(from, to) << 32) | Math.max(from, to);
                Edge edge = edges.get(key);
                if (edge == null) {
                    edges.put(key, new Edge(t, from, to));
                } else {
                    int other = edge.face;
                    float bend = (float) bend(normals[t * 3] * normals[other * 3]
                            + normals[t * 3 + 1] * normals[other * 3 + 1]
                            + normals[t * 3 + 2] * normals[other * 3 + 2]);
                    edge.sharpness = ++edge.faces == 2 ? bend : Math.max(edge.sharpness, bend);
                }
            }
        }
        List<Edge> kept = new ArrayList<>();
        for (Edge edge : edges.values()) {
            if (edge.sharpness > FLAT) {
                kept.add(edge);
            }
        }
        if (kept.size() > MAX_MESH_EDGES) {
            kept.sort((x, y) -> Float.compare(y.sharpness, x.sharpness));
            kept = kept.subList(0, MAX_MESH_EDGES);
        }
        float[] out = new float[kept.size() * 6];
        for (int i = 0; i < kept.size(); i++) {
            System.arraycopy(positions, kept.get(i).from * 3, out, i * 6, 3);
            System.arraycopy(positions, kept.get(i).to * 3, out, i * 6 + 3, 3);
        }
        return out;
    }

    private record Place(float x, float y, float z) {}

    /** A triangle by its corners, least first. */
    private record Face(int a, int b, int c) {}

    private static final class Edge {
        /** One face only, or more than two: a rim or a fin, always drawn. */
        static final float OPEN = 2f;

        final int face;
        final int from;
        final int to;
        int faces = 1;
        float sharpness = OPEN;

        Edge(int face, int from, int to) {
            this.face = face;
            this.from = from;
            this.to = to;
        }
    }

    /** The sine of a triangle's angle below which its corners are in a line. */
    private static final double LINE = 1.0e-6;

    /** The face's unit normal by its winding; false, and none, for a face of no area. */
    private static boolean normal(float[] p, int a, int b, int c, float[] out, int slot) {
        double abx = p[b * 3] - p[a * 3], aby = p[b * 3 + 1] - p[a * 3 + 1], abz = p[b * 3 + 2] - p[a * 3 + 2];
        double acx = p[c * 3] - p[a * 3], acy = p[c * 3 + 1] - p[a * 3 + 1], acz = p[c * 3 + 2] - p[a * 3 + 2];
        double nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
        double squared = nx * nx + ny * ny + nz * nz;
        if (squared <= LINE * LINE * (abx * abx + aby * aby + abz * abz) * (acx * acx + acy * acy + acz * acz)) {
            return false;
        }
        double length = Math.sqrt(squared);
        out[slot * 3] = (float) (nx / length);
        out[slot * 3 + 1] = (float) (ny / length);
        out[slot * 3 + 2] = (float) (nz / length);
        return true;
    }

    private static void addEdges(List<float[]> lines, float[] edges, float sx, float sy, float sz) {
        for (int i = 0; i + 5 < edges.length; i += 6) {
            lines.add(new float[] {
                edges[i] * sx,
                edges[i + 1] * sy,
                edges[i + 2] * sz,
                edges[i + 3] * sx,
                edges[i + 4] * sy,
                edges[i + 5] * sz
            });
        }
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
    private static void circle(List<float[]> lines, float radius, float along, int axisA, int axisB, int segments) {
        float[] previous = null;
        float[] first = null;
        for (int i = 0; i < segments; i++) {
            double angle = i * 2 * Math.PI / segments;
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
    private static void cap(List<float[]> lines, float radius, float halfHeight, float direction, int segments) {
        int steps = segments / 2;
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
