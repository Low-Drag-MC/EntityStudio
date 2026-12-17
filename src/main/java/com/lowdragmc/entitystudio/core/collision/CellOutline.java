package com.lowdragmc.entitystudio.core.collision;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionfc;

/**
 * What of a collider is in one block's cell, as a wireframe: the crosshair's outline on a buildable collider (doc 83),
 * as vanilla outlines a block by its own shape rather than by its cell. In the cell's space — its least corner at the
 * origin, a block on a side — as flat {@code [ax, ay, az, bx, by, bz]} rows, like {@link ShapeOutline}'s.
 *
 * <p>Three kinds of line, each drawn once however many of them give it:
 *
 * <ul>
 *   <li>the shape's own edges inside the cell: a box's, a hull's or a mesh's creases and open rims (what
 *       {@link ShapeOutline} draws of them), a round shape's circles;
 *   <li>where its surface crosses a side of the cell;
 *   <li>the cell's own edges where a solid shape fills them. Not a mesh's: which side of a mesh is in is not known,
 *       and most are open sheets. Those lines are inside the model, where only a see-through one shows them.
 * </ul>
 */
public final class CellOutline {

    /** How near a plane a point is on it, in blocks. */
    private static final double EPS = 1.0e-5;
    /** How near two lines are one, in blocks. */
    private static final double SAME = 1.0e-4;
    /**
     * How near a side of the cell a round shape's own line lies in it, in blocks: where the shape crosses that side, the
     * cut drawn there stands in for it, rather than the two drawn a hair apart.
     */
    private static final double ON_SIDE = 1.0e-3;
    /** Lines shorter than this all told are a speck where the shape only touches the cell: none. */
    private static final double SPECK = 1.0e-3;
    /** The most of a mesh's triangles one cell is cut out of; past it, it is not (null). */
    public static final int MAX_TRIANGLES = 2048;
    /**
     * The most triangles looked at for one cell, those near it in the mesh's own space: the box around the cell turned
     * into it holds up to five cells' worth.
     */
    private static final int MAX_NEAR = 8 * MAX_TRIANGLES;
    /** The most of a shape's own edges drawn in one cell; past it, none are (null) — a part would look torn. */
    static final int MAX_CREASES = 512;
    /** A mesh of more triangles than this is best looked through with a {@link TriangleTree}. */
    public static final int MESH_SCAN = 2048;
    /** How many squares a side of the cell is marched in each way, finding where a round shape crosses it. */
    private static final int MARCH = 32;
    /**
     * The longest step of a round shape's circle, in blocks: a chord lies inside the surface, and a long one inside a
     * large sphere is hidden by the model drawn over it.
     */
    private static final double ARC_STEP = 0.05;

    private static final int MAX_ARC_SEGMENTS = 4096;
    /**
     * How far inside a round shape a point on a side of the cell has to be to be in it, for the marching: where the
     * shape only touches the side, along a line, its float size and the rounding would otherwise put a few points in
     * and draw bits of it.
     */
    private static final double TOUCH = 1.0e-6;

    private CellOutline() {}

    /**
     * The edges of what of {@code shape} is in the cell, the shape's origin at {@code x, y, z} from the cell's least
     * corner and turned by {@code turn}; empty when none of it is there, or only a speck where it touches the cell. Null
     * where there is too much of it in the cell to draw: more than {@link #MAX_TRIANGLES} of a mesh's triangles near it
     * ({@link #MAX_NEAR}) or in it, or {@link #MAX_CREASES} of its edges. {@code tree} is the mesh's, or null to go
     * through all of it.
     */
    @Nullable
    public static float[] of(
            EsShape shape, double x, double y, double z, Quaternionfc turn, @Nullable TriangleTree tree) {
        Place place = new Place(turn, x, y, z);
        Lines out = new Lines();
        boolean drawn =
                switch (shape.kind) {
                    case BOX -> box(shape, place, out);
                    case CONVEX -> hull(shape.hullPoints(), shape.hullTriangles(), place, out);
                    case SPHERE, CAPSULE -> {
                        round(shape, place, out);
                        yield true;
                    }
                    case MESH -> mesh(shape, place, tree, out);
                };
        if (!drawn) {
            return null;
        }
        float[] rows = out.merged();
        return length(rows) < SPECK ? new float[0] : rows;
    }

    private static double length(float[] rows) {
        double length = 0;
        for (int i = 0; i < rows.length; i += 6) {
            double dx = rows[i + 3] - rows[i], dy = rows[i + 4] - rows[i + 1], dz = rows[i + 5] - rows[i + 2];
            length += Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return length;
    }

    // ---- the flat-faced ----

    /** Each side of a box as its four corners in turn; a corner's bit {@code k} is its sign on axis {@code k}. */
    private static final int[][] BOX_SIDES = {
        {0, 2, 6, 4}, {1, 3, 7, 5}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 5, 7, 6}
    };

    private static boolean box(EsShape shape, Place place, Lines out) {
        double hx = size(shape.halfExtents.x), hy = size(shape.halfExtents.y), hz = size(shape.halfExtents.z);
        Solid solid = new Solid(8, 12);
        for (int i = 0; i < 8; i++) {
            float lx = (float) ((i & 1) == 0 ? -hx : hx);
            float ly = (float) ((i & 2) == 0 ? -hy : hy);
            float lz = (float) ((i & 4) == 0 ? -hz : hz);
            solid.vertex(lx, ly, lz, place);
        }
        for (int[] side : BOX_SIDES) {
            solid.triangle(side[0], side[1], side[2]);
            solid.triangle(side[0], side[2], side[3]);
        }
        solid.faceOutward();
        return polyhedron(solid, true, out);
    }

    /** A hull as the physics makes it: of its faces, or the box around its corners when they make none. */
    private static boolean hull(float[] points, int[] triangles, Place place, Lines out) {
        int count = points.length / 3;
        if (count == 0) {
            return true;
        }
        if (count < 4 || triangles.length < 12) {
            float x0 = Float.MAX_VALUE, y0 = x0, z0 = x0, x1 = -Float.MAX_VALUE, y1 = x1, z1 = x1;
            for (int i = 0; i < count; i++) {
                x0 = Math.min(x0, points[i * 3]);
                y0 = Math.min(y0, points[i * 3 + 1]);
                z0 = Math.min(z0, points[i * 3 + 2]);
                x1 = Math.max(x1, points[i * 3]);
                y1 = Math.max(y1, points[i * 3 + 1]);
                z1 = Math.max(z1, points[i * 3 + 2]);
            }
            EsShape around = EsShape.box((x1 - x0) / 2, (y1 - y0) / 2, (z1 - z0) / 2);
            Place middle = place.shifted((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2);
            return box(around, middle, out);
        }
        Solid solid = new Solid(count, triangles.length / 3);
        for (int i = 0; i < count; i++) {
            solid.vertex(points[i * 3], points[i * 3 + 1], points[i * 3 + 2], place);
        }
        boolean whole = true;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            if (corner(triangles[t], count) && corner(triangles[t + 1], count) && corner(triangles[t + 2], count)) {
                solid.triangle(triangles[t], triangles[t + 1], triangles[t + 2]);
            } else {
                whole = false;
            }
        }
        solid.faceOutward();
        // a triangle lost to a bad corner leaves the rest bounding no inside
        return polyhedron(solid, whole, out);
    }

    private static boolean corner(int index, int count) {
        return index >= 0 && index < count;
    }

    /** False when the cell holds more of it than {@link #MAX_TRIANGLES}, or of its edges than {@link #MAX_CREASES}. */
    private static boolean mesh(EsShape shape, Place place, @Nullable TriangleTree tree, Lines out) {
        CollisionMesh mesh = shape.collisionMesh;
        if (mesh == null) {
            return true;
        }
        double sx = size(shape.meshScale.x), sy = size(shape.meshScale.y), sz = size(shape.meshScale.z);
        // the cell in the mesh's own space, as the box around its corners there
        float x0 = Float.MAX_VALUE, y0 = x0, z0 = x0, x1 = -Float.MAX_VALUE, y1 = x1, z1 = x1;
        double[] local = new double[3];
        for (int i = 0; i < 8; i++) {
            place.local(
                    (i & 1) == 0 ? -EPS : 1 + EPS, (i & 2) == 0 ? -EPS : 1 + EPS, (i & 4) == 0 ? -EPS : 1 + EPS, local);
            float lx = (float) (local[0] / sx), ly = (float) (local[1] / sy), lz = (float) (local[2] / sz);
            x0 = Math.min(x0, lx);
            y0 = Math.min(y0, ly);
            z0 = Math.min(z0, lz);
            x1 = Math.max(x1, lx);
            y1 = Math.max(y1, ly);
            z1 = Math.max(z1, lz);
        }
        // a float's own step at the mesh's size, so a triangle on the cell's side is not lost to rounding
        float slack = Math.ulp(Math.max(Math.max(Math.abs(x0), Math.abs(x1)), Math.max(Math.abs(y0), Math.abs(y1))))
                + Math.ulp(Math.max(Math.abs(z0), Math.abs(z1)));
        x0 -= slack;
        y0 -= slack;
        z0 -= slack;
        x1 += slack;
        y1 += slack;
        z1 += slack;
        IntArrayList near = new IntArrayList();
        float[] p = mesh.positions();
        int[] tri = mesh.indices();
        if (tree != null) {
            if (!tree.query(x0, y0, z0, x1, y1, z1, t -> {
                near.add(t);
                return near.size() <= MAX_NEAR;
            })) {
                return false;
            }
        } else {
            for (int t = 0; t < tri.length / 3; t++) {
                int a = tri[t * 3] * 3, b = tri[t * 3 + 1] * 3, c = tri[t * 3 + 2] * 3;
                if (Math.max(p[a], Math.max(p[b], p[c])) >= x0
                        && Math.min(p[a], Math.min(p[b], p[c])) <= x1
                        && Math.max(p[a + 1], Math.max(p[b + 1], p[c + 1])) >= y0
                        && Math.min(p[a + 1], Math.min(p[b + 1], p[c + 1])) <= y1
                        && Math.max(p[a + 2], Math.max(p[b + 2], p[c + 2])) >= z0
                        && Math.min(p[a + 2], Math.min(p[b + 2], p[c + 2])) <= z1) {
                    near.add(t);
                    if (near.size() > MAX_NEAR) {
                        return false;
                    }
                }
            }
        }
        if (near.isEmpty()) {
            return true;
        }
        Solid solid = new Solid(Math.min(near.size(), MAX_TRIANGLES) * 3, Math.min(near.size(), MAX_TRIANGLES));
        Int2IntOpenHashMap compact = new Int2IntOpenHashMap();
        compact.defaultReturnValue(-1);
        double[] at = new double[9];
        int[] corners = new int[3];
        for (int i = 0; i < near.size(); i++) {
            int t = near.getInt(i);
            for (int k = 0; k < 3; k++) {
                int v = tri[t * 3 + k];
                place.apply(
                        (float) (p[v * 3] * sx), (float) (p[v * 3 + 1] * sy), (float) (p[v * 3 + 2] * sz), at, k * 3);
            }
            if (!meetsCell(at, 0, 1, 2)) {
                continue;
            }
            if (solid.triangles == MAX_TRIANGLES) {
                return false;
            }
            for (int k = 0; k < 3; k++) {
                int v = tri[t * 3 + k];
                int corner = compact.get(v);
                if (corner < 0) {
                    corner = solid.vertex(
                            (float) (p[v * 3] * sx), (float) (p[v * 3 + 1] * sy), (float) (p[v * 3 + 2] * sz), at, k);
                    compact.put(v, corner);
                }
                corners[k] = corner;
            }
            solid.triangle(corners[0], corners[1], corners[2]);
        }
        return polyhedron(solid, false, out);
    }

    /**
     * Whether the box around corners {@code a, b, c} of {@code p} (three a corner, in the cell's space) meets the cell:
     * whether there is anything of them to cut.
     */
    private static boolean meetsCell(double[] p, int a, int b, int c) {
        for (int axis = 0; axis < 3; axis++) {
            double lo = Math.min(p[a * 3 + axis], Math.min(p[b * 3 + axis], p[c * 3 + axis]));
            double hi = Math.max(p[a * 3 + axis], Math.max(p[b * 3 + axis], p[c * 3 + axis]));
            if (lo > 1 + EPS || hi < -EPS) {
                return false;
            }
        }
        return true;
    }

    /**
     * Triangles in the cell's space; corners in the same place are one corner ({@link #weld}), so a seam the renderer
     * split for its UVs is not taken for an edge — as {@link ShapeOutline#creases} welds them.
     */
    private static final class Solid {
        double[] p;
        int[] weld;
        int vertices;
        int[] t;
        int triangles;
        final Object2IntOpenHashMap<Own> places = new Object2IntOpenHashMap<>();

        Solid(int vertices, int triangles) {
            p = new double[Math.max(1, vertices) * 3];
            weld = new int[Math.max(1, vertices)];
            t = new int[Math.max(1, triangles) * 3];
            places.defaultReturnValue(-1);
        }

        /** A corner, at {@code lx, ly, lz} in the shape's own space; its index. */
        int vertex(float lx, float ly, float lz, Place place) {
            int at = next(lx, ly, lz);
            place.apply(lx, ly, lz, p, at * 3);
            return at;
        }

        /** {@link #vertex(float, float, float, Place)}, already placed: corner {@code from} of {@code cell}. */
        int vertex(float lx, float ly, float lz, double[] cell, int from) {
            int at = next(lx, ly, lz);
            System.arraycopy(cell, from * 3, p, at * 3, 3);
            return at;
        }

        private int next(float lx, float ly, float lz) {
            if (vertices == weld.length) {
                p = Arrays.copyOf(p, p.length * 2);
                weld = Arrays.copyOf(weld, weld.length * 2);
            }
            int at = vertices++;
            // + 0 makes a negative zero a zero, which a record's float equality tells apart
            int first = places.putIfAbsent(new Own(lx + 0f, ly + 0f, lz + 0f), at);
            weld[at] = first < 0 ? at : first;
            return at;
        }

        void triangle(int a, int b, int c) {
            if (triangles * 3 == t.length) {
                t = Arrays.copyOf(t, t.length * 2);
            }
            t[triangles * 3] = a;
            t[triangles * 3 + 1] = b;
            t[triangles * 3 + 2] = c;
            triangles++;
        }

        /** Each face wound to point away from the middle, which a convex solid's are. */
        void faceOutward() {
            double mx = 0, my = 0, mz = 0;
            for (int i = 0; i < vertices; i++) {
                mx += p[i * 3];
                my += p[i * 3 + 1];
                mz += p[i * 3 + 2];
            }
            mx /= vertices;
            my /= vertices;
            mz /= vertices;
            double[] n = new double[3];
            for (int f = 0; f < triangles; f++) {
                normal(f, n);
                int a = t[f * 3] * 3;
                if (n[0] * (p[a] - mx) + n[1] * (p[a + 1] - my) + n[2] * (p[a + 2] - mz) < 0) {
                    int swap = t[f * 3 + 1];
                    t[f * 3 + 1] = t[f * 3 + 2];
                    t[f * 3 + 2] = swap;
                }
            }
        }

        /** The face's unit normal by its winding; zero for a face of no area, its corners in a line. */
        void normal(int f, double[] out) {
            int a = t[f * 3] * 3, b = t[f * 3 + 1] * 3, c = t[f * 3 + 2] * 3;
            double ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
            double vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            double squared = nx * nx + ny * ny + nz * nz;
            double line = ShapeOutline.LINE;
            if (squared <= line * line * (ux * ux + uy * uy + uz * uz) * (vx * vx + vy * vy + vz * vz)) {
                out[0] = out[1] = out[2] = 0;
                return;
            }
            double length = Math.sqrt(squared);
            out[0] = nx / length;
            out[1] = ny / length;
            out[2] = nz / length;
        }
    }

    private record Own(float x, float y, float z) {}

    private static final class Edge {
        final int face;
        final int from;
        final int to;
        int faces = 1;
        /** How far from flat the faces on it are ({@link ShapeOutline#bend}); {@link #OPEN} for one face. */
        double sharpness = OPEN;

        static final double OPEN = 2;

        Edge(int face, int from, int to) {
            this.face = face;
            this.from = from;
            this.to = to;
        }
    }

    /**
     * {@code solid}: the triangles close a convex solid, so the cell's own edges inside it are drawn too. False when
     * more than {@link #MAX_CREASES} of its edges reach the cell.
     */
    private static boolean polyhedron(Solid s, boolean solid, Lines out) {
        double[] p = s.p;
        int[] t = s.t;
        double[] normals = new double[s.triangles * 3];
        double[] n = new double[3];
        LongOpenHashSet faces = new LongOpenHashSet();
        for (int f = 0; f < s.triangles; f++) {
            s.normal(f, n);
            // a face twice — its back a copy wound the other way — is one face: else its rim would be a fold
            int a = s.weld[t[f * 3]], b = s.weld[t[f * 3 + 1]], c = s.weld[t[f * 3 + 2]];
            int lo = Math.min(a, Math.min(b, c)), hi = Math.max(a, Math.max(b, c));
            if (faces.add(((long) lo << 42) | ((long) (a + b + c - lo - hi) << 21) | hi)) {
                System.arraycopy(n, 0, normals, f * 3, 3);
            }
        }
        Long2ObjectOpenHashMap<Edge> edges = new Long2ObjectOpenHashMap<>();
        int sharp = 0;
        for (int f = 0; f < s.triangles; f++) {
            if (noArea(normals, f)) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                int from = t[f * 3 + k], to = t[f * 3 + (k + 1) % 3];
                int a = s.weld[from], b = s.weld[to];
                if (a == b) {
                    continue;
                }
                long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                Edge edge = edges.get(key);
                if (edge == null) {
                    edges.put(key, new Edge(f, from, to));
                } else {
                    int g = edge.face;
                    double bend = ShapeOutline.bend(
                            normals[f * 3] * normals[g * 3]
                                    + normals[f * 3 + 1] * normals[g * 3 + 1]
                                    + normals[f * 3 + 2] * normals[g * 3 + 2],
                            a == s.weld[edge.from]);
                    edge.sharpness = ++edge.faces == 2 ? bend : Math.max(edge.sharpness, bend);
                    // a dense, finely bent mesh has its creases counted before it is all gone through
                    if (edge.faces == 2
                            && bend > ShapeOutline.FLAT
                            && meetsCell(p, from, to, to)
                            && ++sharp > MAX_CREASES) {
                        return false;
                    }
                }
            }
        }
        int kept = 0;
        for (Edge edge : edges.values()) {
            if (edge.sharpness > ShapeOutline.FLAT && meetsCell(p, edge.from, edge.to, edge.to)) {
                if (++kept > MAX_CREASES) {
                    return false;
                }
                out.clipped(
                        p[edge.from * 3],
                        p[edge.from * 3 + 1],
                        p[edge.from * 3 + 2],
                        p[edge.to * 3],
                        p[edge.to * 3 + 1],
                        p[edge.to * 3 + 2]);
            }
        }
        Clip clip = new Clip();
        for (int f = 0; f < s.triangles; f++) {
            if (!noArea(normals, f)) {
                clip.cut(p, t[f * 3], t[f * 3 + 1], t[f * 3 + 2], out);
            }
        }
        if (solid) {
            insideEdges(s, normals, out);
        }
        return true;
    }

    private static boolean noArea(double[] normals, int f) {
        return normals[f * 3] == 0 && normals[f * 3 + 1] == 0 && normals[f * 3 + 2] == 0;
    }

    /** The cell's edges where they are inside a convex solid: each clipped by every face's plane. */
    private static void insideEdges(Solid s, double[] normals, Lines out) {
        double[] p = s.p;
        for (int axis = 0; axis < 3; axis++) {
            for (int corner = 0; corner < 4; corner++) {
                double[] a = new double[3];
                a[(axis + 1) % 3] = corner & 1;
                a[(axis + 2) % 3] = corner >> 1;
                double from = 0, to = 1;
                for (int f = 0; f < s.triangles && from < to; f++) {
                    double nx = normals[f * 3], ny = normals[f * 3 + 1], nz = normals[f * 3 + 2];
                    if (nx == 0 && ny == 0 && nz == 0) {
                        continue;
                    }
                    int v = s.t[f * 3] * 3;
                    // inside: n . (a + e t) <= n . v, along e, the axis; an edge lying in a face is in
                    double room = nx * (p[v] - a[0]) + ny * (p[v + 1] - a[1]) + nz * (p[v + 2] - a[2]);
                    double rate = axis == 0 ? nx : axis == 1 ? ny : nz;
                    if (Math.abs(rate) < 1.0e-9) {
                        if (room < -EPS) {
                            from = to;
                        }
                    } else if (rate > 0) {
                        to = Math.min(to, room / rate);
                    } else {
                        from = Math.max(from, room / rate);
                    }
                }
                if (to - from > EPS) {
                    double[] b = a.clone();
                    a[axis] = from;
                    b[axis] = to;
                    out.add(a[0], a[1], a[2], b[0], b[1], b[2]);
                }
            }
        }
    }

    /**
     * A triangle cut down to the cell side by side (Sutherland–Hodgman), each edge of what is left knowing whether it
     * is a piece of one of the triangle's or lies on a side the cut made: those are the lines where the surface crosses
     * the cell's sides.
     */
    private static final class Clip {
        private double[] poly = new double[48];
        private double[] next = new double[48];
        /** Per corner, the side the edge into it lies on, or -1 for a piece of the triangle's own. */
        private int[] sides = new int[16];

        private int[] nextSides = new int[16];

        void cut(double[] p, int a, int b, int c, Lines out) {
            if (!meetsCell(p, a, b, c)) {
                return;
            }
            System.arraycopy(p, a * 3, poly, 0, 3);
            System.arraycopy(p, b * 3, poly, 3, 3);
            System.arraycopy(p, c * 3, poly, 6, 3);
            sides[0] = sides[1] = sides[2] = -1;
            int count = 3;
            for (int side = 0; side < 6 && count > 0; side++) {
                int axis = side >> 1;
                boolean high = (side & 1) == 1;
                int made = 0;
                for (int i = 0; i < count; i++) {
                    int before = (i + count - 1) % count;
                    boolean inBefore = inside(poly[before * 3 + axis], high);
                    boolean in = inside(poly[i * 3 + axis], high);
                    if (in) {
                        if (!inBefore) {
                            made = crossing(before, i, axis, high, side, made);
                        }
                        System.arraycopy(poly, i * 3, next, made * 3, 3);
                        nextSides[made++] = sides[i];
                    } else if (inBefore) {
                        made = crossing(before, i, axis, high, sides[i], made);
                    }
                }
                double[] swap = poly;
                poly = next;
                next = swap;
                int[] swapSides = sides;
                sides = nextSides;
                nextSides = swapSides;
                count = made;
            }
            for (int i = 0; i < count; i++) {
                if (sides[i] >= 0) {
                    int before = (i + count - 1) % count;
                    out.add(
                            poly[before * 3],
                            poly[before * 3 + 1],
                            poly[before * 3 + 2],
                            poly[i * 3],
                            poly[i * 3 + 1],
                            poly[i * 3 + 2]);
                }
            }
        }

        private static boolean inside(double value, boolean high) {
            return high ? value <= 1 + EPS : value >= -EPS;
        }

        private int crossing(int from, int to, int axis, boolean high, int side, int made) {
            double bound = high ? 1 : 0;
            double a = poly[from * 3 + axis], b = poly[to * 3 + axis];
            double t = b == a ? 0 : Math.min(1, Math.max(0, (bound - a) / (b - a)));
            for (int k = 0; k < 3; k++) {
                next[made * 3 + k] = poly[from * 3 + k] + t * (poly[to * 3 + k] - poly[from * 3 + k]);
            }
            next[made * 3 + axis] = bound;
            nextSides[made] = side;
            return made + 1;
        }
    }

    // ---- the round ----

    private static void round(EsShape shape, Place place, Lines out) {
        double r = size(shape.radius);
        double h = shape.kind == EsShape.Kind.CAPSULE ? ShapeOutline.halfHeight(shape) : 0;
        Capsule body = new Capsule(place, h, r);
        if (body.distance(0.5, 0.5, 0.5) > Math.sqrt(3) / 2 + EPS) {
            return;
        }
        int segments = (int)
                Math.min(MAX_ARC_SEGMENTS, Math.max(ShapeOutline.SEGMENTS, 2 * Math.ceil(Math.PI * r / ARC_STEP)));
        boolean[] marched = new boolean[6];
        for (int side = 0; side < 6; side++) {
            marched[side] = march(body, side, out);
        }
        // the cell's middle in the shape's own space, to pass over the rows of a large one that are nowhere near
        double[] middle = new double[3];
        place.local(0.5, 0.5, 0.5, middle);
        double reach = Math.sqrt(3) / 2 + EPS;
        double[] ends = new double[6];
        ShapeOutline.edges(shape, segments, (ax, ay, az, bx, by, bz) -> {
            if (distanceToSegment(middle, ax, ay, az, bx, by, bz) > reach) {
                return;
            }
            place.apply(ax, ay, az, ends, 0);
            place.apply(bx, by, bz, ends, 3);
            // a line in a side of the cell the surface crosses is where the marching drew the cut; not a line the
            // surface only touches the side along, which it did not
            int side = sideOf(ends, 0, 3, ON_SIDE);
            if (side < 0 || !marched[side]) {
                out.clipped(ends[0], ends[1], ends[2], ends[3], ends[4], ends[5]);
            }
        });
        for (int axis = 0; axis < 3; axis++) {
            for (int corner = 0; corner < 4; corner++) {
                insideEdge(body, axis, corner & 1, corner >> 1, out);
            }
        }
    }

    /** A capsule — a sphere being one of no length — in the cell's space, by its distance from a point. */
    private static final class Capsule {
        final double ax, ay, az, ux, uy, uz, length, radius;
        /** The box around it: least x, y, z, then most. */
        final double[] bounds = new double[6];

        Capsule(Place place, double halfHeight, double radius) {
            double[] up = new double[3];
            double[] middle = new double[3];
            place.apply(0, 0, 0, middle, 0);
            place.turn(0, 1, 0, up);
            this.ux = up[0];
            this.uy = up[1];
            this.uz = up[2];
            this.ax = middle[0] - ux * halfHeight;
            this.ay = middle[1] - uy * halfHeight;
            this.az = middle[2] - uz * halfHeight;
            this.length = 2 * halfHeight;
            this.radius = radius;
            for (int k = 0; k < 3; k++) {
                double end = middle[k] - up[k] * halfHeight, other = middle[k] + up[k] * halfHeight;
                bounds[k] = Math.min(end, other) - radius;
                bounds[k + 3] = Math.max(end, other) + radius;
            }
        }

        /** How far outside the surface a point is; negative inside. */
        double distance(double x, double y, double z) {
            double wx = x - ax, wy = y - ay, wz = z - az;
            double along = Math.min(length, Math.max(0, wx * ux + wy * uy + wz * uz));
            double dx = wx - ux * along, dy = wy - uy * along, dz = wz - uz * along;
            return Math.sqrt(dx * dx + dy * dy + dz * dz) - radius;
        }

        double distance(double[] at) {
            return distance(at[0], at[1], at[2]);
        }
    }

    /**
     * Where the surface crosses one side of the cell, by marching squares; whether it crosses it. Over the rectangle
     * around the cut, lined up with the shape's core as seen on the side and kept to the side: however thin the cut —
     * a rod through the side at a slant, a log lying on it a hair sunk — it is sampled as finely across as along.
     */
    private static boolean march(Capsule body, int side, Lines out) {
        int axis = side >> 1;
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        double bound = side & 1;
        double[] a = {body.ax, body.ay, body.az};
        double[] d = {body.ux, body.uy, body.uz};
        // the stretch of the core within a radius of the side's plane, and how near the plane it comes
        double off = a[axis] - bound, rate = d[axis];
        double from = 0, to = body.length;
        if (Math.abs(rate) < 1.0e-12) {
            if (Math.abs(off) > body.radius) {
                return false;
            }
        } else {
            double t0 = (-body.radius - off) / rate, t1 = (body.radius - off) / rate;
            from = Math.max(from, Math.min(t0, t1));
            to = Math.min(to, Math.max(t0, t1));
            if (from > to) {
                return false;
            }
        }
        double near = off + rate * from, far = off + rate * to;
        double closest = near * far <= 0 ? 0 : Math.min(Math.abs(near), Math.abs(far));
        double spread = Math.sqrt(Math.max(0, body.radius * body.radius - closest * closest));
        // e along the core as seen on the side, f square to it; a sphere's, and a core standing up from the side, the
        // cell's own
        double eu = d[u], ev = d[v];
        double run = Math.sqrt(eu * eu + ev * ev);
        if (run < 1.0e-9 || body.length == 0) {
            eu = 1;
            ev = 0;
        } else {
            eu /= run;
            ev /= run;
        }
        double fu = -ev, fv = eu;
        double e0 = (a[u] + d[u] * from) * eu + (a[v] + d[v] * from) * ev;
        double e1 = (a[u] + d[u] * to) * eu + (a[v] + d[v] * to) * ev;
        double f = a[u] * fu + a[v] * fv;
        double eLo = Math.max(Math.min(e0, e1) - spread, Math.min(0, eu) + Math.min(0, ev));
        double eHi = Math.min(Math.max(e0, e1) + spread, Math.max(0, eu) + Math.max(0, ev));
        double fLo = Math.max(f - spread, Math.min(0, fu) + Math.min(0, fv));
        double fHi = Math.min(f + spread, Math.max(0, fu) + Math.max(0, fv));
        if (eLo > eHi || fLo > fHi) {
            return false;
        }
        int n = MARCH + 1;
        double[] pu = new double[n * n];
        double[] pv = new double[n * n];
        double[] values = new double[n * n];
        double[] at = new double[3];
        at[axis] = bound;
        boolean any = false;
        boolean all = true;
        for (int i = 0; i <= MARCH; i++) {
            double e = i == MARCH ? eHi : eLo + (eHi - eLo) * i / MARCH;
            for (int j = 0; j <= MARCH; j++) {
                double g = j == MARCH ? fHi : fLo + (fHi - fLo) * j / MARCH;
                int k = i * n + j;
                pu[k] = e * eu + g * fu;
                pv[k] = e * ev + g * fv;
                at[u] = pu[k];
                at[v] = pv[k];
                double value = body.distance(at) + TOUCH;
                values[k] = value;
                any |= value < 0;
                all &= value < 0;
            }
        }
        if (!any || all) {
            return false;
        }
        int before = out.count;
        // each grid edge's crossing found once, for both squares on it: along i from (i, j), along j from (i, j)
        double[][] alongI = new double[n * n][];
        double[][] alongJ = new double[n * n][];
        double[][] cross = new double[4][];
        boolean[] crossed = new boolean[4];
        int[] ci = new int[4];
        int[] cj = new int[4];
        for (int i = 0; i < MARCH; i++) {
            for (int j = 0; j < MARCH; j++) {
                // corners in turn round the square: (i, j), (i+1, j), (i+1, j+1), (i, j+1)
                ci[0] = i;
                cj[0] = j;
                ci[1] = i + 1;
                cj[1] = j;
                ci[2] = i + 1;
                cj[2] = j + 1;
                ci[3] = i;
                cj[3] = j + 1;
                int mask = 0;
                for (int k = 0; k < 4; k++) {
                    if (values[ci[k] * n + cj[k]] < 0) {
                        mask |= 1 << k;
                    }
                }
                if (mask == 0 || mask == 15) {
                    continue;
                }
                for (int k = 0; k < 4; k++) {
                    int l = (k + 1) % 4;
                    crossed[k] = ((mask >> k) & 1) != ((mask >> l) & 1);
                    if (crossed[k]) {
                        // the edge from its lesser corner: edges 0 and 2 run along i, 1 and 3 along j
                        int i0 = Math.min(ci[k], ci[l]), j0 = Math.min(cj[k], cj[l]);
                        double[][] cache = ci[k] != ci[l] ? alongI : alongJ;
                        int lesser = i0 * n + j0;
                        double[] found = cache[lesser];
                        if (found == null) {
                            found = new double[3];
                            int greater = Math.max(ci[k], ci[l]) * n + Math.max(cj[k], cj[l]);
                            found[axis] = bound;
                            edgeCrossing(
                                    body,
                                    values[lesser],
                                    values[greater],
                                    u,
                                    pu[lesser],
                                    pu[greater],
                                    v,
                                    pv[lesser],
                                    pv[greater],
                                    found);
                            cache[lesser] = found;
                        }
                        cross[k] = found;
                    }
                }
                if (mask == 5 || mask == 10) {
                    at[u] = (pu[i * n + j] + pu[(i + 1) * n + j + 1]) / 2;
                    at[v] = (pv[i * n + j] + pv[(i + 1) * n + j + 1]) / 2;
                    boolean middleIn = body.distance(at) + TOUCH < 0;
                    // the middle joins the two corners on its side, so the other two are cut off one each
                    boolean cutOffOdd = (mask == 5) == middleIn;
                    if (cutOffOdd) {
                        out.clipped(cross[0], cross[1]);
                        out.clipped(cross[2], cross[3]);
                    } else {
                        out.clipped(cross[3], cross[0]);
                        out.clipped(cross[1], cross[2]);
                    }
                } else {
                    double[] first = null;
                    for (int k = 0; k < 4; k++) {
                        if (crossed[k]) {
                            if (first == null) {
                                first = cross[k];
                            } else {
                                out.clipped(first, cross[k]);
                            }
                        }
                    }
                }
            }
        }
        return out.count > before;
    }

    /**
     * Where the surface crosses a grid edge, from {@code (u0, v0)} with distance {@code fa} to {@code (u1, v1)} with
     * {@code fb}, one in and the other out: false position (the Illinois way), the distance being smooth along it, to
     * a millionth of a block. {@code out} holds the side's own coordinate already.
     */
    private static void edgeCrossing(
            Capsule body,
            double fa,
            double fb,
            int u,
            double u0,
            double u1,
            int v,
            double v0,
            double v1,
            double[] out) {
        double ta = 0, tb = 1, t = 0;
        int kept = 0;
        for (int step = 0; step < 32; step++) {
            t = fb == fa ? (ta + tb) / 2 : (ta * fb - tb * fa) / (fb - fa);
            out[u] = u0 + t * (u1 - u0);
            out[v] = v0 + t * (v1 - v0);
            double f = body.distance(out) + TOUCH;
            if (Math.abs(f) < 1.0e-7 || tb - ta < 1.0e-7) {
                return;
            }
            if ((f < 0) == (fa < 0)) {
                ta = t;
                fa = f;
                if (kept == -1) {
                    fb /= 2;
                }
                kept = -1;
            } else {
                tb = t;
                fb = f;
                if (kept == 1) {
                    fa /= 2;
                }
                kept = 1;
            }
        }
    }

    /**
     * The part of one of the cell's edges inside the shape: one stretch, the shape being convex — about where the
     * edge comes nearest its core, however short.
     */
    private static void insideEdge(Capsule body, int axis, int first, int second, Lines out) {
        int u = (axis + 1) % 3, v = (axis + 2) % 3;
        if (body.bounds[u] > first
                || body.bounds[u + 3] < first
                || body.bounds[v] > second
                || body.bounds[v + 3] < second) {
            return;
        }
        double start = Math.max(0, body.bounds[axis]), end = Math.min(1, body.bounds[axis + 3]);
        if (start > end) {
            return;
        }
        double[] at = new double[3];
        at[u] = first;
        at[v] = second;
        // the distance is convex along a line, so its least is found by narrowing in on it
        double lo = start, hi = end;
        for (int step = 0; step < 50; step++) {
            double a = lo + (hi - lo) / 3, b = hi - (hi - lo) / 3;
            at[axis] = a;
            double da = body.distance(at);
            at[axis] = b;
            if (da < body.distance(at)) {
                hi = b;
            } else {
                lo = a;
            }
        }
        double nearest = (lo + hi) / 2;
        at[axis] = nearest;
        if (body.distance(at) > 0) {
            return;
        }
        at[axis] = start;
        double from = body.distance(at) <= 0 ? start : boundary(body, at, axis, start, nearest);
        at[axis] = end;
        double to = body.distance(at) <= 0 ? end : boundary(body, at, axis, end, nearest);
        double[] b = at.clone();
        at[axis] = from;
        b[axis] = to;
        out.add(at, b);
    }

    /** Between a point outside and one inside along {@code axis}, where the surface is. */
    private static double boundary(Capsule body, double[] at, int axis, double outside, double inside) {
        double[] probe = at.clone();
        for (int step = 0; step < 24; step++) {
            double mid = (outside + inside) / 2;
            probe[axis] = mid;
            if (body.distance(probe) <= 0) {
                inside = mid;
            } else {
                outside = mid;
            }
        }
        return (outside + inside) / 2;
    }

    // ---- shared ----

    /** A size as the physics makes a shape of it ({@code ShapeGeometry.size}): at least its smallest, and finite. */
    private static double size(float value) {
        return value > 1.0e-3f && value < Float.POSITIVE_INFINITY ? value : 1.0e-3f;
    }

    private static double distanceToSegment(
            double[] point, double ax, double ay, double az, double bx, double by, double bz) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double wx = point[0] - ax, wy = point[1] - ay, wz = point[2] - az;
        double squared = dx * dx + dy * dy + dz * dz;
        double t = squared == 0 ? 0 : Math.min(1, Math.max(0, (wx * dx + wy * dy + wz * dz) / squared));
        double ex = wx - dx * t, ey = wy - dy * t, ez = wz - dz * t;
        return Math.sqrt(ex * ex + ey * ey + ez * ez);
    }

    /**
     * The side of the cell the segment from {@code p[a..a+2]} to {@code p[b..b+2]} lies in, both ends within
     * {@code near} of it, as {@code axis * 2 + (high ? 1 : 0)}; -1 for none.
     */
    private static int sideOf(double[] p, int a, int b, double near) {
        for (int axis = 0; axis < 3; axis++) {
            for (int bound = 0; bound <= 1; bound++) {
                if (Math.abs(p[a + axis] - bound) <= near && Math.abs(p[b + axis] - bound) <= near) {
                    return axis * 2 + bound;
                }
            }
        }
        return -1;
    }

    /** A turn and then a move: the shape's own space to the cell's. */
    private static final class Place {
        final double m00, m01, m02, m10, m11, m12, m20, m21, m22;
        final double ox, oy, oz;

        Place(Quaternionfc turn, double ox, double oy, double oz) {
            double x = turn.x(), y = turn.y(), z = turn.z(), w = turn.w();
            double length = Math.sqrt(x * x + y * y + z * z + w * w);
            if (length > 0 && Double.isFinite(length)) {
                x /= length;
                y /= length;
                z /= length;
                w /= length;
            } else {
                x = y = z = 0;
                w = 1;
            }
            m00 = 1 - 2 * (y * y + z * z);
            m01 = 2 * (x * y - z * w);
            m02 = 2 * (x * z + y * w);
            m10 = 2 * (x * y + z * w);
            m11 = 1 - 2 * (x * x + z * z);
            m12 = 2 * (y * z - x * w);
            m20 = 2 * (x * z - y * w);
            m21 = 2 * (y * z + x * w);
            m22 = 1 - 2 * (x * x + y * y);
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
        }

        private Place(Place turn, double ox, double oy, double oz) {
            m00 = turn.m00;
            m01 = turn.m01;
            m02 = turn.m02;
            m10 = turn.m10;
            m11 = turn.m11;
            m12 = turn.m12;
            m20 = turn.m20;
            m21 = turn.m21;
            m22 = turn.m22;
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
        }

        /** This, with the origin moved by {@code x, y, z} in the shape's own space. */
        Place shifted(double x, double y, double z) {
            double[] to = new double[3];
            apply(x, y, z, to, 0);
            return new Place(this, to[0], to[1], to[2]);
        }

        void apply(double x, double y, double z, double[] out, int at) {
            out[at] = m00 * x + m01 * y + m02 * z + ox;
            out[at + 1] = m10 * x + m11 * y + m12 * z + oy;
            out[at + 2] = m20 * x + m21 * y + m22 * z + oz;
        }

        void turn(double x, double y, double z, double[] out) {
            out[0] = m00 * x + m01 * y + m02 * z;
            out[1] = m10 * x + m11 * y + m12 * z;
            out[2] = m20 * x + m21 * y + m22 * z;
        }

        /** A point of the cell's space in the shape's own, unscaled. */
        void local(double x, double y, double z, double[] out) {
            double dx = x - ox, dy = y - oy, dz = z - oz;
            out[0] = m00 * dx + m10 * dy + m20 * dz;
            out[1] = m01 * dx + m11 * dy + m21 * dz;
            out[2] = m02 * dx + m12 * dy + m22 * dz;
        }
    }

    /**
     * The rows, each kept to the cell. A line on a side of the cell may come twice — a crease along it and the cut beside
     * it, a box's side lying in it and the cell's own edge — and a line drawn twice is drawn darker, so those on a side
     * are merged where they run along each other.
     */
    private static final class Lines {
        private double[] rows = new double[96];
        private int count;

        void add(double[] a, double[] b) {
            add(a[0], a[1], a[2], b[0], b[1], b[2]);
        }

        void add(double ax, double ay, double az, double bx, double by, double bz) {
            ax = clamp(ax);
            ay = clamp(ay);
            az = clamp(az);
            bx = clamp(bx);
            by = clamp(by);
            bz = clamp(bz);
            double dx = bx - ax, dy = by - ay, dz = bz - az;
            if (dx * dx + dy * dy + dz * dz < EPS * EPS) {
                return;
            }
            if (count * 6 == rows.length) {
                rows = Arrays.copyOf(rows, rows.length * 2);
            }
            int at = count++ * 6;
            rows[at] = ax;
            rows[at + 1] = ay;
            rows[at + 2] = az;
            rows[at + 3] = bx;
            rows[at + 4] = by;
            rows[at + 5] = bz;
        }

        void clipped(double[] a, double[] b) {
            clipped(a[0], a[1], a[2], b[0], b[1], b[2]);
        }

        /** The part of a segment in the cell (Liang–Barsky). */
        void clipped(double ax, double ay, double az, double bx, double by, double bz) {
            double from = 0, to = 1;
            double[] start = {ax, ay, az};
            double[] step = {bx - ax, by - ay, bz - az};
            for (int axis = 0; axis < 3 && from <= to; axis++) {
                if (Math.abs(step[axis]) < 1.0e-15) {
                    if (start[axis] < -EPS || start[axis] > 1 + EPS) {
                        return;
                    }
                    continue;
                }
                double t0 = (-EPS - start[axis]) / step[axis];
                double t1 = (1 + EPS - start[axis]) / step[axis];
                from = Math.max(from, Math.min(t0, t1));
                to = Math.min(to, Math.max(t0, t1));
            }
            if (from < to) {
                add(
                        ax + step[0] * from,
                        ay + step[1] * from,
                        az + step[2] * from,
                        ax + step[0] * to,
                        ay + step[1] * to,
                        az + step[2] * to);
            }
        }

        private static double clamp(double value) {
            return Math.min(1, Math.max(0, value));
        }

        float[] merged() {
            IntArrayList[] bySide = new IntArrayList[6];
            float[] out = new float[count * 6];
            int written = 0;
            for (int i = 0; i < count; i++) {
                int side = sideOf(rows, i * 6, i * 6 + 3, SAME);
                if (side >= 0) {
                    if (bySide[side] == null) {
                        bySide[side] = new IntArrayList();
                    }
                    bySide[side].add(i);
                } else {
                    for (int k = 0; k < 6; k++) {
                        out[written * 6 + k] = (float) rows[i * 6 + k];
                    }
                    written++;
                }
            }
            double[] length = new double[count];
            for (int side = 0; side < 6; side++) {
                if (bySide[side] != null) {
                    written = mergeAlong(bySide[side], length, out, written);
                }
            }
            return written * 6 == out.length ? out : Arrays.copyOf(out, written * 6);
        }

        /**
         * The rows of one side, those along one line merged where they overlap or meet; how many rows are written. The
         * longest first, so each line runs the way its longest row does, and a shorter one along it — both ends within
         * {@link #SAME} of it — is found there however short.
         */
        private int mergeAlong(IntArrayList rowsOnSide, double[] length, float[] out, int written) {
            int[] order = rowsOnSide.toIntArray();
            for (int i : order) {
                int at = i * 6;
                double dx = rows[at + 3] - rows[at], dy = rows[at + 4] - rows[at + 1], dz = rows[at + 5] - rows[at + 2];
                length[i] = Math.sqrt(dx * dx + dy * dy + dz * dz);
            }
            IntArrays.quickSort(order, (x, y) -> Double.compare(length[y], length[x]));
            DoubleArrayList lines = new DoubleArrayList(); // per line: x, y, z, dx, dy, dz
            List<DoubleArrayList> spans = new ArrayList<>(); // per line: from, to, from, to...
            for (int i : order) {
                int at = i * 6;
                double dx = (rows[at + 3] - rows[at]) / length[i];
                double dy = (rows[at + 4] - rows[at + 1]) / length[i];
                double dz = (rows[at + 5] - rows[at + 2]) / length[i];
                // the most a row with both ends that near a line turns from it, as a sine: lines turned more are passed
                double turn = 2 * SAME / length[i];
                int found = -1;
                for (int line = 0; line < spans.size() && found < 0; line++) {
                    int l = line * 6;
                    double dot =
                            dx * lines.getDouble(l + 3) + dy * lines.getDouble(l + 4) + dz * lines.getDouble(l + 5);
                    if (1 - dot * dot <= turn * turn + 1.0e-12
                            && off(lines, line, rows, at) <= SAME
                            && off(lines, line, rows, at + 3) <= SAME) {
                        found = line;
                    }
                }
                if (found < 0) {
                    found = spans.size();
                    lines.addElements(lines.size(), new double[] {rows[at], rows[at + 1], rows[at + 2], dx, dy, dz});
                    spans.add(new DoubleArrayList());
                }
                double t0 = along(lines, found, rows, at), t1 = along(lines, found, rows, at + 3);
                spans.get(found).add(Math.min(t0, t1));
                spans.get(found).add(Math.max(t0, t1));
            }
            for (int line = 0; line < spans.size(); line++) {
                DoubleArrayList each = spans.get(line);
                int[] byStart = new int[each.size() / 2];
                for (int k = 0; k < byStart.length; k++) {
                    byStart[k] = k;
                }
                IntArrays.quickSort(byStart, (x, y) -> Double.compare(each.getDouble(x * 2), each.getDouble(y * 2)));
                double from = each.getDouble(byStart[0] * 2), to = each.getDouble(byStart[0] * 2 + 1);
                for (int k = 1; k <= byStart.length; k++) {
                    if (k < byStart.length && each.getDouble(byStart[k] * 2) <= to + SAME) {
                        to = Math.max(to, each.getDouble(byStart[k] * 2 + 1));
                        continue;
                    }
                    for (int c = 0; c < 3; c++) {
                        double start = lines.getDouble(line * 6 + c), step = lines.getDouble(line * 6 + 3 + c);
                        out[written * 6 + c] = (float) (start + step * from);
                        out[written * 6 + 3 + c] = (float) (start + step * to);
                    }
                    written++;
                    if (k < byStart.length) {
                        from = each.getDouble(byStart[k] * 2);
                        to = each.getDouble(byStart[k] * 2 + 1);
                    }
                }
            }
            return written;
        }

        private static double along(DoubleArrayList lines, int line, double[] rows, int at) {
            int l = line * 6;
            return (rows[at] - lines.getDouble(l)) * lines.getDouble(l + 3)
                    + (rows[at + 1] - lines.getDouble(l + 1)) * lines.getDouble(l + 4)
                    + (rows[at + 2] - lines.getDouble(l + 2)) * lines.getDouble(l + 5);
        }

        private static double off(DoubleArrayList lines, int line, double[] rows, int at) {
            int l = line * 6;
            double t = along(lines, line, rows, at);
            double dx = rows[at] - lines.getDouble(l) - lines.getDouble(l + 3) * t;
            double dy = rows[at + 1] - lines.getDouble(l + 1) - lines.getDouble(l + 4) * t;
            double dz = rows[at + 2] - lines.getDouble(l + 2) - lines.getDouble(l + 5) * t;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }
}
