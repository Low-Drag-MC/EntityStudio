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
        edges(shape, segments, (ax, ay, az, bx, by, bz) -> lines.add(new float[] {ax, ay, az, bx, by, bz}));
        return lines;
    }

    /** Where the rows go, one at a time. */
    @FunctionalInterface
    interface Rows {
        void add(float ax, float ay, float az, float bx, float by, float bz);
    }

    /** {@link #edges(EsShape, int)} handed to {@code lines} as made, for one that keeps few of many. */
    static void edges(EsShape shape, int segments, Rows lines) {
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
                float h = halfHeight(shape);
                circle(lines, r, h, 0, 2, segments);
                // one of no length is a sphere: its two rings one, drawn once
                if (h > 0f) {
                    circle(lines, r, -h, 0, 2, segments);
                    lines.add(r, -h, 0f, r, h, 0f);
                    lines.add(-r, -h, 0f, -r, h, 0f);
                    lines.add(0f, -h, r, 0f, h, r);
                    lines.add(0f, -h, -r, 0f, h, -r);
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
    }

    /**
     * The most edges a mesh's outline draws. A scanned statue is a hundred thousand of them, drawn every frame while it
     * is selected; past this many only the sharpest are kept, which still draws its silhouette and its corners.
     */
    public static final int MAX_MESH_EDGES = 20_000;

    /** A capsule's half height as the physics takes it ({@code EsShape.size}): its size, and none when not a number. */
    static float halfHeight(EsShape shape) {
        return Float.isFinite(shape.halfHeight) ? Math.abs(shape.halfHeight) : 0f;
    }

    /** A dihedral flatter than this ({@link #bend}) is not an edge anyone drew. */
    static final float FLAT = 1.0E-4f;

    /**
     * How far from flat two faces meeting at an edge are, by the cosine between their normals, from 0 to 2.
     * {@code sameWay}: both run along the edge the same way, so one is wound the other way from its neighbour — which
     * nobody sees in a model, though the physics does — and its normal is taken turned round.
     */
    static double bend(double cos, boolean sameWay) {
        return 1 - (sameWay ? -cos : cos);
    }

    /** The sine of a triangle's angle below which its corners are in a line: a face of no area. */
    static final double LINE = 1.0e-6;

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
                    float bend = (float) bend(
                            normals[t * 3] * normals[other * 3]
                                    + normals[t * 3 + 1] * normals[other * 3 + 1]
                                    + normals[t * 3 + 2] * normals[other * 3 + 2],
                            from == edge.from);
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
        /** One face only: a rim, always drawn. A fin, of more than two, is as sharp as its sharpest pair. */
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

    private static void addEdges(Rows lines, float[] edges, float sx, float sy, float sz) {
        for (int i = 0; i + 5 < edges.length; i += 6) {
            lines.add(
                    edges[i] * sx,
                    edges[i + 1] * sy,
                    edges[i + 2] * sz,
                    edges[i + 3] * sx,
                    edges[i + 4] * sy,
                    edges[i + 5] * sz);
        }
    }

    private static void box(Rows lines, Vector3f half) {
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
            lines.add(a[0], a[1], a[2], b[0], b[1], b[2]);
        }
    }

    /**
     * One circle of {@code radius} in the plane of two axes, offset along the third.
     *
     * @param axisA the axis the cosine goes on, {@code 0..2}
     * @param axisB the axis the sine goes on
     * @param along how far along the remaining axis the circle sits
     */
    private static void circle(Rows lines, float radius, float along, int axisA, int axisB, int segments) {
        float[] previous = new float[3];
        float[] point = new float[3];
        float[] first = new float[3];
        for (int i = 0; i <= segments; i++) {
            if (i == segments) {
                System.arraycopy(first, 0, point, 0, 3);
            } else {
                double angle = i * 2 * Math.PI / segments;
                point[axisA] = (float) (Math.cos(angle) * radius);
                point[axisB] = (float) (Math.sin(angle) * radius);
                point[3 - axisA - axisB] = along;
            }
            if (i == 0) {
                System.arraycopy(point, 0, first, 0, 3);
            } else {
                lines.add(previous[0], previous[1], previous[2], point[0], point[1], point[2]);
            }
            System.arraycopy(point, 0, previous, 0, 3);
        }
    }

    /** Two arcs over one end of a capsule, in the XY and ZY planes. */
    private static void cap(Rows lines, float radius, float halfHeight, float direction, int segments) {
        int steps = segments / 2;
        for (int plane = 0; plane < 2; plane++) {
            float lastFlat = 0, lastUp = 0;
            for (int i = 0; i <= steps; i++) {
                double angle = i * Math.PI / steps;
                float flat = (float) (Math.cos(angle) * radius);
                float up = halfHeight * direction + (float) (Math.sin(angle) * radius) * direction;
                if (i > 0) {
                    if (plane == 0) {
                        lines.add(lastFlat, lastUp, 0f, flat, up, 0f);
                    } else {
                        lines.add(0f, lastUp, lastFlat, 0f, up, flat);
                    }
                }
                lastFlat = flat;
                lastUp = up;
            }
        }
    }
}
