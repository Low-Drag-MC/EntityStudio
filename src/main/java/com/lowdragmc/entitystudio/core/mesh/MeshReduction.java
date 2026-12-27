package com.lowdragmc.entitystudio.core.mesh;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Makes a mesh's coarser levels of detail (doc 99 §2.2): the same vertices, fewer triangles over them.
 *
 * <p>Edge collapse by quadric error (Garland and Heckbert), one end onto the other, so no vertex is made or moved and
 * every channel of a vertex that is kept is exactly what it was. Corners are neighbours by where they are and not by
 * their index: a hard-edged model has a vertex of its own for every face at a corner. A corner moves only along an edge
 * its texture runs on across ({@link #chartOf}), so no triangle takes its picture from another part of the texture; of
 * the vertices there that differ by their normal alone it takes the nearest.
 *
 * <p>All submeshes at once, so no gap opens between two materials. A part of the mesh connected to nothing else goes as
 * a whole once it is smaller than what the collapses change by then.
 *
 * <p>Pure and deterministic: the same mesh gives the same levels.
 */
public final class MeshReduction {

    /** A mesh with fewer triangles is not worth another level. */
    public static final int MIN_TRIANGLES = 500;

    /** How many levels are made besides the mesh itself, each of half the triangles of the last. */
    public static final int LEVELS = 3;

    /** A level with more than this share of the last one's triangles is not worth its place. */
    public static final double WORTH = 0.8;

    /** The furthest a level may be from the mesh, of the mesh's radius. */
    private static final double MAX_ERROR = 0.125;

    /** How much an open edge, and one where the texture is cut, holds on to its line. */
    private static final double OPEN_EDGE = 10, SEAM = 1;

    /** A triangle turned further than this by a collapse (75 degrees) would show its back or its edge. */
    private static final double MOST_TURN = 0.25;

    /**
     * How much of what an edge is longer than any the mesh has there counts as being off. Light, and what a shader works
     * out per vertex, runs straight between two of them, so a flat surface does not look the same with fewer.
     */
    private static final double STRETCH = 1 / 32.0;

    /**
     * How much a normal turned away shows beside a colour as far off, squared: much of the light is the same from all
     * sides, and of the rest only what comes from the side it turned to changes.
     */
    private static final double LIGHT = 0.25;

    /**
     * A triangle that shows a line of the texture is taken to show this share as much across it as along it: nothing
     * says how far off a colour beside the line would be on the surface.
     */
    private static final double ACROSS_A_LINE = 1 / 8.0;

    /** How wide a strip of the texture is still a line: a texel of a large one. */
    private static final double LINE_WIDTH = 1 / 4096.0;

    /**
     * The most of the mesh's surface that goes: one leaf too small to see is not missed, but most of a tree's are, and
     * so is the half of each.
     */
    private static final double MOST_GONE = 0.25;

    /** A corner where more triangles than this meet stays: each look at it is a look at all of them. */
    private static final int MOST_TRIANGLES_ROUND = 64;

    // the mesh, every submesh's vertices one after another
    private final Mesh mesh;
    private final int[] firstVertex;
    private final int vertexCount;
    private final float[] position;
    private final float[] normal;
    private final float[] uv;

    /** Null for a mesh without vertex colours. */
    private final byte @Nullable [] colour;

    /** The vertices of any triangle: the rest, those of a level an author made say, are at no point and in no chart. */
    private final boolean[] used;

    // by how much each morph target moves each vertex: those of vertex v from morphFrom[v] on
    private int morphTargets;
    private int[] morphFrom;
    private int[] morphTarget;
    private float[] morphBy;
    private double[] morphed;

    /** Where each joint turns, in the mesh's space. */
    private final double[] pivot;

    /** Which corner of the mesh each vertex is at: all at one place are one point. */
    private int[] pointOf;

    /** Which of a point's charts: its vertices alike but for the normal, over which the texture runs on. */
    private int[] chartOf;

    private int points;
    private int charts;
    private double[] at;
    private int[] chartPoint;
    private int[] chartFirst;
    private int[] nextInChart;

    // triangles, by corner: three to each
    private final int[] submeshOf;
    private final int[] vertexAt;
    private final boolean[] dead;
    private int live;

    /** The corners at a point, as a list through {@link #nextCorner}. */
    private int[] firstCorner;

    private final int[] nextCorner;

    // what each point has been moved onto, or itself
    private int[] pointInto;

    private double[] quadric;
    private double[] area;

    /** The longest edge the mesh has at each point, or had at one moved onto it. */
    private double[] reach;

    /** By how much the edges made so far are longer than those, at most, as {@link #stretch} has it. */
    private double stretched;

    // the best move of each point, and the points in a heap by what it costs
    private int[] moveTo;
    private double[] cost;
    private int[] heap;
    private int[] heapPlace;
    private int heapSize;

    // the parts connected to nothing else, smallest first
    private int[][] partTriangles;
    private double[] partSize;
    private int nextPart;
    private double largestGone;

    // twice the surface the mesh has, and twice what is gone of it
    private double areaWhole, areaGone;

    // scratch
    private final IntArrayList round = new IntArrayList();
    private final IntArrayList near = new IntArrayList();
    private final IntArrayList turns = new IntArrayList();
    private final IntArrayList chartFrom = new IntArrayList();
    private final IntArrayList chartTo = new IntArrayList();
    private final double[] closest = new double[3];
    private final double[] facing = new double[3];
    private final double[] place = new double[3];

    // by joint, of those in `followed`
    private final double[] pull = new double[256], pulled = new double[256 * 3];
    private final IntArrayList followed = new IntArrayList();
    private double nearest, leastOff;
    private int nearestTriangle, leastOffTriangle;

    private MeshReduction(Mesh mesh) {
        this.mesh = mesh;
        int submeshes = mesh.submeshCount();
        firstVertex = new int[submeshes + 1];
        int triangles = 0;
        boolean coloured = false;
        for (int s = 0; s < submeshes; s++) {
            firstVertex[s + 1] = firstVertex[s] + mesh.submesh(s).vertexCount();
            triangles += mesh.submesh(s).indices().length / 3;
            coloured |= mesh.submesh(s).colors() != null;
        }
        vertexCount = firstVertex[submeshes];
        position = new float[vertexCount * 3];
        normal = new float[vertexCount * 3];
        uv = new float[vertexCount * 2];
        colour = coloured ? new byte[vertexCount * 4] : null;
        used = new boolean[vertexCount];
        submeshOf = new int[triangles];
        vertexAt = new int[triangles * 3];
        dead = new boolean[triangles];
        nextCorner = new int[triangles * 3];
        int corner = 0;
        for (int s = 0; s < submeshes; s++) {
            SubMesh submesh = mesh.submesh(s);
            int first = firstVertex[s];
            System.arraycopy(submesh.positions(), 0, position, first * 3, submesh.positions().length);
            System.arraycopy(submesh.normals(), 0, normal, first * 3, submesh.normals().length);
            System.arraycopy(submesh.uv0(), 0, uv, first * 2, submesh.uv0().length);
            if (submesh.colors() != null) {
                System.arraycopy(submesh.colors(), 0, colour, first * 4, submesh.colors().length);
            }
            for (int index : submesh.indices()) {
                submeshOf[corner / 3] = s;
                used[first + index] = true;
                vertexAt[corner++] = first + index;
            }
        }
        live = triangles;
        gatherMorphs();
        pivot = new double[mesh.skinJointCount() * 3];
        for (int j = 0; j < mesh.skinJointCount(); j++) {
            Vector3f turns = new Matrix4f(mesh.inverseBind(j)).invert().getTranslation(new Vector3f());
            for (int axis = 0; axis < 3; axis++) {
                pivot[j * 3 + axis] = turns.get(axis);
            }
        }
    }

    private void gatherMorphs() {
        int[] from = new int[vertexCount + 1];
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            for (int m = 0; m < submesh.morphTargetCount(); m++) {
                morphTargets = Math.max(morphTargets, m + 1);
                for (int vertex : submesh.morphTarget(m).vertices()) {
                    from[firstVertex[s] + vertex + 1]++;
                }
            }
        }
        for (int v = 0; v < vertexCount; v++) {
            from[v + 1] += from[v];
        }
        morphFrom = from;
        morphTarget = new int[from[vertexCount]];
        morphBy = new float[from[vertexCount] * 3];
        int[] next = from.clone();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            for (int m = 0; m < submesh.morphTargetCount(); m++) {
                MorphTarget target = submesh.morphTarget(m);
                for (int i = 0; i < target.vertices().length; i++) {
                    int entry = next[firstVertex[s] + target.vertices()[i]]++;
                    morphTarget[entry] = m;
                    System.arraycopy(target.positionDeltas(), i * 3, morphBy, entry * 3, 3);
                }
            }
        }
        morphed = new double[morphTargets * 3];
    }

    /**
     * The coarser levels of {@code mesh}, finest first, each of about half the triangles of the one before; fewer than
     * {@link #LEVELS}, or none, where it has too few triangles or cannot lose more without showing it. The error of each
     * is how far its surface, the texture, colours and light on it, or its surface under one morph target and a joint
     * bent at a right angle, is from the mesh's vertices, and no less than its longer edges count for
     * ({@link #STRETCH}).
     */
    public static List<MeshLod> levels(Mesh mesh) {
        if (mesh.triangleCount(0) < MIN_TRIANGLES) {
            return List.of();
        }
        return new MeshReduction(mesh).reduce();
    }

    private List<MeshLod> reduce() {
        findPoints();
        findCharts();
        dropWithoutArea();
        linkCorners();
        measureQuadrics();
        findParts();
        heap = new int[points];
        heapPlace = new int[points];
        Arrays.fill(heapPlace, -1);
        moveTo = new int[points];
        cost = new double[points];
        for (int p = 0; p < points; p++) {
            weigh(p);
        }
        List<MeshLod> levels = new ArrayList<>();
        double furthest = square(mesh.diagonal() / 2 * MAX_ERROR);
        int whole = live;
        int last = live;
        float error = 0f;
        for (int level = 1; level <= LEVELS; level++) {
            int target = whole >> level;
            boolean stuck = false;
            while (live > target && !stuck) {
                double move = heapSize == 0 ? Double.POSITIVE_INFINITY : cost[heap[0]];
                double part = nextPart == partSize.length ? Double.POSITIVE_INFINITY : partSize[nextPart];
                double next = Math.min(move, part);
                if (next == Double.POSITIVE_INFINITY || !(next <= furthest)) { // nor when one is not a number
                    stuck = true;
                } else if (part <= move) {
                    dropPart(nextPart++);
                } else {
                    collapse(heap[0], moveTo[heap[0]]);
                }
            }
            if (live == 0 || live > last * WORTH) {
                break;
            }
            error = Math.max(error, (float) error());
            levels.add(new MeshLod(triangles(), error));
            last = live;
            if (stuck) {
                break;
            }
        }
        return levels;
    }

    // ---- what the mesh is

    private void findPoints() {
        Map<Place, Integer> found = new HashMap<>(vertexCount * 2);
        pointOf = new int[vertexCount];
        at = new double[vertexCount * 3];
        for (int v = 0; v < vertexCount; v++) {
            if (!used[v]) {
                pointOf[v] = -1;
                continue;
            }
            // adding zero makes one of the two zeros there are
            float x = position[v * 3] + 0f, y = position[v * 3 + 1] + 0f, z = position[v * 3 + 2] + 0f;
            Integer point = found.putIfAbsent(new Place(x, y, z), points);
            if (point == null) {
                point = points++;
                at[point * 3] = x;
                at[point * 3 + 1] = y;
                at[point * 3 + 2] = z;
            }
            pointOf[v] = point;
        }
        at = Arrays.copyOf(at, points * 3);
        pointInto = identity(points);
    }

    private record Place(float x, float y, float z) {}

    private record Chart(int point, int submesh, int u, int v, int colour, int joints, int weights) {}

    private void findCharts() {
        Map<Chart, Integer> found = new HashMap<>(vertexCount * 2);
        chartOf = new int[vertexCount];
        chartPoint = new int[vertexCount];
        chartFirst = new int[vertexCount];
        nextInChart = new int[vertexCount];
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            for (int i = 0, v = firstVertex[s]; v < firstVertex[s + 1]; i++, v++) {
                if (!used[v]) {
                    chartOf[v] = -1;
                    continue;
                }
                Chart key = new Chart(
                        pointOf[v],
                        s,
                        Math.round(uv[v * 2] * 65536f),
                        Math.round(uv[v * 2 + 1] * 65536f),
                        submesh.colors() == null ? 0 : four(submesh.colors(), i),
                        submesh.joints() == null ? 0 : four(submesh.joints(), i),
                        submesh.weights() == null ? 0 : weights(submesh.weights(), i));
                Integer chart = found.putIfAbsent(key, charts);
                if (chart == null) {
                    chart = charts++;
                    chartPoint[chart] = pointOf[v];
                    chartFirst[chart] = v;
                    nextInChart[v] = -1;
                } else {
                    nextInChart[v] = nextInChart[chartFirst[chart]];
                    nextInChart[chartFirst[chart]] = v;
                }
                chartOf[v] = chart;
            }
        }
    }

    private static int four(byte[] of, int vertex) {
        int i = vertex * 4;
        return of[i] & 0xFF | (of[i + 1] & 0xFF) << 8 | (of[i + 2] & 0xFF) << 16 | of[i + 3] << 24;
    }

    private static int weights(float[] of, int vertex) {
        int i = vertex * 4, packed = 0;
        for (int k = 0; k < 4; k++) {
            packed = packed << 8 | Math.round(Math.max(0f, Math.min(1f, of[i + k])) * 255f);
        }
        return packed;
    }

    /** A triangle with two corners at one point covers nothing, and would be taken for an open edge. */
    private void dropWithoutArea() {
        for (int t = 0; t < dead.length; t++) {
            int a = pointOf[vertexAt[t * 3]], b = pointOf[vertexAt[t * 3 + 1]], c = pointOf[vertexAt[t * 3 + 2]];
            if (a == b || b == c || c == a) {
                dead[t] = true;
                live--;
            }
        }
    }

    private void linkCorners() {
        firstCorner = new int[points];
        Arrays.fill(firstCorner, -1);
        for (int c = vertexAt.length - 1; c >= 0; c--) {
            if (!dead[c / 3]) {
                link(c, pointOf[vertexAt[c]]);
            }
        }
    }

    private void link(int corner, int point) {
        nextCorner[corner] = firstCorner[point];
        firstCorner[point] = corner;
    }

    private void measureQuadrics() {
        quadric = new double[points * 10];
        area = new double[points];
        reach = new double[points];
        LongOpenHashSet edges = new LongOpenHashSet(vertexAt.length);
        LongOpenHashSet textured = new LongOpenHashSet(vertexAt.length);
        for (int c = 0; c < vertexAt.length; c++) {
            if (!dead[c / 3]) {
                int from = vertexAt[c], to = vertexAt[after(c)];
                edges.add(pair(pointOf[from], pointOf[to]));
                textured.add(pair(chartOf[from], chartOf[to]));
                double length = Math.sqrt(apart(pointOf[from], pointOf[to]));
                reach[pointOf[from]] = Math.max(reach[pointOf[from]], length);
                reach[pointOf[to]] = Math.max(reach[pointOf[to]], length);
            }
        }
        double[] n = new double[3];
        for (int t = 0; t < dead.length; t++) {
            if (dead[t]) {
                continue;
            }
            int a = pointOf[vertexAt[t * 3]], b = pointOf[vertexAt[t * 3 + 1]], c = pointOf[vertexAt[t * 3 + 2]];
            double twice = across(a, b, c, n);
            areaWhole += twice;
            if (twice > 0) {
                double d = -(n[0] * at[a * 3] + n[1] * at[a * 3 + 1] + n[2] * at[a * 3 + 2]);
                for (int p : new int[] {a, b, c}) {
                    plane(p, n[0], n[1], n[2], d, twice);
                    area[p] += twice;
                }
            }
            for (int k = 0; k < 3; k++) {
                int corner = t * 3 + k;
                int from = vertexAt[corner], to = vertexAt[after(corner)];
                int p = pointOf[from], q = pointOf[to];
                double hold = !edges.contains(pair(q, p))
                        ? OPEN_EDGE
                        : textured.contains(pair(chartOf[to], chartOf[from])) ? 0 : SEAM;
                if (hold == 0) {
                    continue;
                }
                // the plane that stands on the triangle along that edge
                double ex = at[q * 3] - at[p * 3],
                        ey = at[q * 3 + 1] - at[p * 3 + 1],
                        ez = at[q * 3 + 2] - at[p * 3 + 2];
                double x = ey * n[2] - ez * n[1], y = ez * n[0] - ex * n[2], z = ex * n[1] - ey * n[0];
                double length = Math.sqrt(x * x + y * y + z * z);
                if (length > 0) {
                    x /= length;
                    y /= length;
                    z /= length;
                    double d = -(x * at[p * 3] + y * at[p * 3 + 1] + z * at[p * 3 + 2]);
                    plane(p, x, y, z, d, hold * length * length);
                    plane(q, x, y, z, d, hold * length * length);
                }
            }
        }
    }

    private void plane(int point, double x, double y, double z, double d, double weight) {
        int i = point * 10;
        quadric[i] += x * x * weight;
        quadric[i + 1] += y * y * weight;
        quadric[i + 2] += z * z * weight;
        quadric[i + 3] += x * y * weight;
        quadric[i + 4] += y * z * weight;
        quadric[i + 5] += z * x * weight;
        quadric[i + 6] += x * d * weight;
        quadric[i + 7] += y * d * weight;
        quadric[i + 8] += z * d * weight;
        quadric[i + 9] += d * d * weight;
    }

    /** How far {@code point} is from the planes {@code of} has gathered, squared, by how much of the surface each is. */
    private double off(int of, int point) {
        if (area[of] <= 0) {
            return 0;
        }
        double x = at[point * 3], y = at[point * 3 + 1], z = at[point * 3 + 2];
        int i = of * 10;
        double sum = quadric[i] * x * x
                + quadric[i + 1] * y * y
                + quadric[i + 2] * z * z
                + 2 * (quadric[i + 3] * x * y + quadric[i + 4] * y * z + quadric[i + 5] * z * x)
                + 2 * (quadric[i + 6] * x + quadric[i + 7] * y + quadric[i + 8] * z)
                + quadric[i + 9];
        return Math.max(0, sum / area[of]);
    }

    private void findParts() {
        int[] into = identity(points);
        for (int t = 0; t < dead.length; t++) {
            if (!dead[t]) {
                int a = root(into, pointOf[vertexAt[t * 3]]);
                into[root(into, pointOf[vertexAt[t * 3 + 1]])] = a;
                into[root(into, pointOf[vertexAt[t * 3 + 2]])] = a;
            }
        }
        Map<Integer, IntArrayList> byRoot = new HashMap<>();
        List<IntArrayList> parts = new ArrayList<>();
        for (int t = 0; t < dead.length; t++) {
            if (!dead[t]) {
                byRoot.computeIfAbsent(root(into, pointOf[vertexAt[t * 3]]), key -> {
                            IntArrayList part = new IntArrayList();
                            parts.add(part);
                            return part;
                        })
                        .add(t);
            }
        }
        record Part(int[] triangles, double size, int turn) {}
        List<Part> sized = new ArrayList<>(parts.size());
        for (IntArrayList part : parts) {
            double[] box = {
                Double.MAX_VALUE,
                Double.MAX_VALUE,
                Double.MAX_VALUE,
                -Double.MAX_VALUE,
                -Double.MAX_VALUE,
                -Double.MAX_VALUE
            };
            for (int t : part) {
                for (int c = t * 3; c < t * 3 + 3; c++) {
                    int p = pointOf[vertexAt[c]];
                    for (int axis = 0; axis < 3; axis++) {
                        box[axis] = Math.min(box[axis], at[p * 3 + axis]);
                        box[axis + 3] = Math.max(box[axis + 3], at[p * 3 + axis]);
                    }
                }
            }
            sized.add(new Part(
                    part.toIntArray(),
                    square(box[3] - box[0]) + square(box[4] - box[1]) + square(box[5] - box[2]),
                    Integer.reverse(sized.size())));
        }
        // of one size, from all over the mesh and not from one end of it on: by their numbers read backwards
        sized.sort(
                (x, y) -> x.size == y.size ? Integer.compareUnsigned(x.turn, y.turn) : Double.compare(x.size, y.size));
        partTriangles = new int[sized.size()][];
        partSize = new double[sized.size()];
        for (int i = 0; i < partSize.length; i++) {
            partTriangles[i] = sized.get(i).triangles;
            partSize[i] = sized.get(i).size;
        }
    }

    // ---- what a move costs

    /** Finds the point's cheapest move again and puts it in its place in the heap, or takes it out for having none. */
    private void weigh(int point) {
        gather(point);
        double best = Double.POSITIVE_INFINITY;
        int to = -1;
        if (!round.isEmpty() && round.size() <= MOST_TRIANGLES_ROUND) {
            int open = 0;
            for (int i = 0; i < turns.size(); i++) {
                if (turns.getInt(i) != 0) {
                    open++;
                }
            }
            // on an open edge it moves along that edge; where several end it stays
            for (int i = 0; i < near.size() && (open == 0 || open == 2); i++) {
                if (open == 2 && turns.getInt(i) == 0) {
                    continue;
                }
                double cost = costOf(point, near.getInt(i), best);
                if (cost < best) {
                    best = cost;
                    to = near.getInt(i);
                }
            }
        }
        moveTo[point] = to;
        place(point, best);
    }

    /**
     * The live corners at {@code point} into {@link #round}, the points an edge runs to into {@link #near}, and into
     * {@link #turns} how many more triangles have that edge one way round than the other: none, unless it is open. Where
     * more than {@link #MOST_TRIANGLES_ROUND} meet, some of the corners alone.
     */
    private void gather(int point) {
        round.clear();
        near.clear();
        turns.clear();
        int before = -1;
        for (int c = firstCorner[point]; c >= 0; c = nextCorner[c]) {
            if (dead[c / 3]) {
                if (before < 0) {
                    firstCorner[point] = nextCorner[c];
                } else {
                    nextCorner[before] = nextCorner[c];
                }
                continue;
            }
            before = c;
            round.add(c);
            if (round.size() > MOST_TRIANGLES_ROUND) {
                return;
            }
        }
        for (int i = 0; i < round.size(); i++) {
            int c = round.getInt(i);
            turn(pointAt(after(c)), 1);
            turn(pointAt(after(after(c))), -1);
        }
    }

    private void turn(int point, int by) {
        int i = near.indexOf(point);
        if (i < 0) {
            near.add(point);
            turns.add(by);
        } else {
            turns.set(i, turns.getInt(i) + by);
        }
    }

    /**
     * What moving {@code from}, whose triangles are {@link #gather gathered}, onto {@code to} costs: how far off the
     * surface and the texture then are, squared; infinite when it may not.
     */
    private double costOf(int from, int to, double best) {
        double cost = off(from, to);
        double stretch = stretch(from, to);
        if (Math.max(cost, stretch) >= best || !mapCharts(to)) {
            return Double.POSITIVE_INFINITY;
        }
        double ax = at[from * 3], ay = at[from * 3 + 1], az = at[from * 3 + 2];
        double bx = at[to * 3], by = at[to * 3 + 1], bz = at[to * 3 + 2];
        double along = square(bx - ax) + square(by - ay) + square(bz - az);
        double nearest = Double.POSITIVE_INFINITY;
        double slid = 0, shaded = 0, carried = 0;
        for (int i = 0; i < round.size(); i++) {
            int c = round.getInt(i);
            int d = after(c), e = after(d);
            int p = pointAt(d), q = pointAt(e);
            if (p == to || q == to) {
                continue;
            }
            double px = at[p * 3], py = at[p * 3 + 1], pz = at[p * 3 + 2];
            double qx = at[q * 3], qy = at[q * 3 + 1], qz = at[q * 3 + 2];
            double ox = (py - ay) * (qz - az) - (pz - az) * (qy - ay);
            double oy = (pz - az) * (qx - ax) - (px - ax) * (qz - az);
            double oz = (px - ax) * (qy - ay) - (py - ay) * (qx - ax);
            double nx = (py - by) * (qz - bz) - (pz - bz) * (qy - by);
            double ny = (pz - bz) * (qx - bx) - (px - bx) * (qz - bz);
            double nz = (px - bx) * (qy - by) - (py - by) * (qx - bx);
            double old = ox * ox + oy * oy + oz * oz, now = nx * nx + ny * ny + nz * nz;
            double same = ox * nx + oy * ny + oz * nz;
            if (now <= 0 || old > 0 && same <= MOST_TURN * Math.sqrt(old * now)) {
                return Double.POSITIVE_INFINITY;
            }
            double away = fromTriangle(ax, ay, az, bx, by, bz, px, py, pz, qx, qy, qz, closest);
            if (away < nearest) {
                nearest = away;
                int chart = chartOf[vertexAt[c]];
                int own = chartFirst[chart], onto = chartFirst[mapped(chart)];
                slid = slide(own, onto, vertexAt[d], vertexAt[e]);
                shaded = fade(own, onto, vertexAt[d], vertexAt[e])
                        + relight(vertexAt[c], likest(mapped(chart), vertexAt[c]), vertexAt[d], vertexAt[e]);
                carried = carried(submeshOf[c / 3], own, onto, vertexAt[d], vertexAt[e]);
            }
        }
        cost += Math.min(slid, along) + shaded * along + carried * carried;
        // the nearest too: planes alone say nothing of a corner moved in from the rim of a sheet that has a back
        return Math.max(Math.max(cost, stretch), nearest);
    }

    /** What the edges {@code from}'s triangles have once it is moved onto {@code to} count for, squared. */
    private double stretch(int from, int to) {
        double most = 0;
        for (int i = 0; i < near.size(); i++) {
            int p = near.getInt(i);
            if (p != to) {
                most = Math.max(most, Math.sqrt(apart(to, p)) - Math.min(reach[from], reach[p]));
            }
        }
        return square(most * STRETCH);
    }

    /**
     * For each chart round the point {@link #gather gathered}, which chart at {@code to} an edge of its own goes to.
     *
     * @return whether each that stays in use has one, and something stays
     */
    private boolean mapCharts(int to) {
        chartFrom.clear();
        chartTo.clear();
        for (int i = 0; i < round.size(); i++) {
            int c = round.getInt(i);
            int other = pointAt(after(c)) == to ? after(c) : pointAt(after(after(c))) == to ? after(after(c)) : -1;
            if (other < 0) {
                continue;
            }
            int known = chartFrom.indexOf(chartOf[vertexAt[c]]);
            if (known < 0) {
                chartFrom.add(chartOf[vertexAt[c]]);
                chartTo.add(chartOf[vertexAt[other]]);
            } else if (chartTo.getInt(known) != chartOf[vertexAt[other]]) {
                return false; // two parts of the texture that only meet here
            }
        }
        boolean any = false;
        for (int i = 0; i < round.size(); i++) {
            int c = round.getInt(i);
            if (pointAt(after(c)) != to && pointAt(after(after(c))) != to) {
                any = true;
                if (chartFrom.indexOf(chartOf[vertexAt[c]]) < 0) {
                    return false;
                }
            }
        }
        return any;
    }

    private int mapped(int chart) {
        return chartTo.getInt(chartFrom.indexOf(chart));
    }

    /**
     * How far along the surface what the texture has at {@code vertex} is from where that was, squared: where the
     * triangle of {@code a}, {@code b} and {@code c}, carried on past its edges, shows it. Infinite for a triangle that
     * shows a point of the texture, and not that one.
     *
     * <p>Many models take their colours from a small picture of gradients, every triangle a line of it: that line is
     * followed as any texture is, and what is off it counts as {@link #ACROSS_A_LINE} says.
     */
    private double slide(int vertex, int a, int b, int c) {
        double u = -uv[vertex * 2], v = -uv[vertex * 2 + 1];
        int[] of = {a, b, c};
        for (int k = 0; k < 3; k++) {
            u += closest[k] * uv[of[k] * 2];
            v += closest[k] * uv[of[k] * 2 + 1];
        }
        if (u * u + v * v < 1e-10) {
            return 0;
        }
        // the triangle laid flat: a at zero, b on the first axis
        int p = pointOf[a] * 3, q = pointOf[b] * 3, r = pointOf[c] * 3, was = pointOf[vertex] * 3;
        double[] n = new double[3];
        double twice = across(pointOf[a], pointOf[b], pointOf[c], n);
        double bx = Math.sqrt(apart(pointOf[a], pointOf[b]));
        if (twice <= 0) {
            return Double.POSITIVE_INFINITY;
        }
        double x = (at[q] - at[p]) / bx, y = (at[q + 1] - at[p + 1]) / bx, z = (at[q + 2] - at[p + 2]) / bx;
        double cx = (at[r] - at[p]) * x + (at[r + 1] - at[p + 1]) * y + (at[r + 2] - at[p + 2]) * z, cy = twice / bx;
        double dx = at[was] - at[p], dy = at[was + 1] - at[p + 1], dz = at[was + 2] - at[p + 2];
        double wx = dx * x + dy * y + dz * z;
        double wy = dx * (n[1] * z - n[2] * y) + dy * (n[2] * x - n[0] * z) + dz * (n[0] * y - n[1] * x);
        // how much of the texture it shows for each step along either axis
        double ux = (uv[b * 2] - (double) uv[a * 2]) / bx, vx = (uv[b * 2 + 1] - (double) uv[a * 2 + 1]) / bx;
        double uy = (uv[c * 2] - (double) uv[a * 2] - ux * cx) / cy;
        double vy = (uv[c * 2 + 1] - (double) uv[a * 2 + 1] - vx * cx) / cy;
        double du = uv[vertex * 2] - (double) uv[a * 2] - ux * wx - uy * wy;
        double dv = uv[vertex * 2 + 1] - (double) uv[a * 2 + 1] - vx * wx - vy * wy;
        // the way through the texture it shows the most of, and the way across that
        double uu = ux * ux + uy * uy, vv = vx * vx + vy * vy, both = ux * vx + uy * vy;
        double spread = Math.hypot((uu - vv) / 2, both);
        double most = (uu + vv) / 2 + spread, least = Math.max(0, (uu + vv) / 2 - spread);
        if (most * twice < 1e-14) {
            return Double.POSITIVE_INFINITY;
        }
        if (least * longest(pointOf[a], pointOf[b], pointOf[c]) < square(LINE_WIDTH)) {
            least = Math.max(least, most * square(ACROSS_A_LINE));
        }
        double turn = Math.atan2(2 * both, uu - vv) / 2, cos = Math.cos(turn), sin = Math.sin(turn);
        return square(cos * du + sin * dv) / most + square(cos * dv - sin * du) / least;
    }

    /**
     * How much of a colour is lost at {@code vertex} where the triangle of {@code a}, {@code b} and {@code c} is nearest
     * it, as the share, squared, of the triangle's size it counts as being off.
     */
    private double fade(int vertex, int a, int b, int c) {
        if (colour == null) {
            return 0;
        }
        double most = 0;
        for (int k = 0; k < 4; k++) {
            double shown = closest[0] * (colour[a * 4 + k] & 0xFF)
                    + closest[1] * (colour[b * 4 + k] & 0xFF)
                    + closest[2] * (colour[c * 4 + k] & 0xFF);
            most = Math.max(most, Math.abs(shown - (colour[vertex * 4 + k] & 0xFF)) / 255);
        }
        return most * most * 0.25;
    }

    /** {@link #fade} for the light: by how much {@code vertex} faces another way than the triangle where it is nearest. */
    private double relight(int vertex, int a, int b, int c) {
        double length = 0, along = 0;
        for (int axis = 0; axis < 3; axis++) {
            double at = closest[0] * normal[a * 3 + axis]
                    + closest[1] * normal[b * 3 + axis]
                    + closest[2] * normal[c * 3 + axis];
            length += at * at;
            along += at * normal[vertex * 3 + axis];
        }
        return length == 0 ? 0 : Math.max(0, 1 - along / Math.sqrt(length)) * 0.5;
    }

    /**
     * How far from each other one morph target and a joint bent at a right angle carry {@code vertex} and the place
     * nearest it on the triangle of {@code a}, {@code b} and {@code c}, all of {@code submesh}.
     */
    private double carried(int submesh, int vertex, int a, int b, int c) {
        double morphs = 0;
        if (morphTargets > 0) {
            morph(vertex, 1);
            morph(a, -closest[0]);
            morph(b, -closest[1]);
            morph(c, -closest[2]);
            morphs = Math.sqrt(mostMorphed());
        }
        return mesh.submesh(submesh).isSkinned() ? morphs + bent(submesh, vertex, a, b, c) : morphs;
    }

    /** {@link #carried} by a joint alone: about the nearest to {@code vertex} of those the two do not follow alike. */
    private double bent(int submesh, int vertex, int a, int b, int c) {
        for (int axis = 0; axis < 3; axis++) {
            place[axis] = closest[0] * position[a * 3 + axis]
                    + closest[1] * position[b * 3 + axis]
                    + closest[2] * position[c * 3 + axis];
        }
        follow(submesh, vertex, 1);
        follow(submesh, a, -closest[0]);
        follow(submesh, b, -closest[1]);
        follow(submesh, c, -closest[2]);
        double lever = Double.POSITIVE_INFINITY;
        int about = 0;
        for (int i = 0; i < followed.size(); i++) {
            int joint = followed.getInt(i);
            if (Math.abs(pull[joint]) > 1e-3 && joint * 3 < pivot.length) {
                double from = square(position[vertex * 3] - pivot[joint * 3])
                        + square(position[vertex * 3 + 1] - pivot[joint * 3 + 1])
                        + square(position[vertex * 3 + 2] - pivot[joint * 3 + 2]);
                if (from < lever) {
                    lever = from;
                    about = joint;
                }
            }
        }
        double moved = 0;
        for (int i = 0; i < followed.size(); i++) {
            int joint = followed.getInt(i);
            double by = 0;
            for (int axis = 0; axis < 3; axis++) {
                double arm =
                        lever == Double.POSITIVE_INFINITY ? 0 : position[vertex * 3 + axis] - pivot[about * 3 + axis];
                by += square(pull[joint] * arm + pulled[joint * 3 + axis]);
                pulled[joint * 3 + axis] = 0;
            }
            pull[joint] = 0;
            moved += Math.sqrt(by);
        }
        followed.clear();
        // what one follows more another it follows less: each is counted twice
        return moved / 2 * Math.sqrt(2);
    }

    /**
     * Adds how much each joint has of {@code vertex}, and by how much more it has of one side of {@link #place}: between
     * corners that follow two joints in turn, a place follows neither as its share of each would have it.
     */
    private void follow(int submesh, int vertex, double share) {
        byte[] joints = mesh.submesh(submesh).joints();
        float[] weights = mesh.submesh(submesh).weights();
        int first = (vertex - firstVertex[submesh]) * 4;
        for (int i = first; i < first + 4; i++) {
            if (weights[i] == 0) {
                continue;
            }
            int joint = joints[i] & 0xFF;
            if (followed.indexOf(joint) < 0) {
                followed.add(joint);
            }
            pull[joint] += share * weights[i];
            for (int axis = 0; axis < 3 && share < 0; axis++) {
                pulled[joint * 3 + axis] += share * weights[i] * (position[vertex * 3 + axis] - place[axis]);
            }
        }
    }

    /** Adds what each morph target moves {@code vertex} by. */
    private void morph(int vertex, double share) {
        for (int i = morphFrom[vertex]; i < morphFrom[vertex + 1]; i++) {
            for (int axis = 0; axis < 3; axis++) {
                morphed[morphTarget[i] * 3 + axis] += share * morphBy[i * 3 + axis];
            }
        }
    }

    /** The furthest one target goes by what was added, squared; and starts over. */
    private double mostMorphed() {
        double most = 0;
        for (int i = 0; i < morphed.length; i += 3) {
            most = Math.max(most, square(morphed[i]) + square(morphed[i + 1]) + square(morphed[i + 2]));
        }
        Arrays.fill(morphed, 0);
        return most;
    }

    // ---- moving

    private void collapse(int from, int to) {
        gather(from);
        double lost = 0;
        for (int i = 0; i < round.size(); i++) {
            int p = pointAt(after(round.getInt(i))), q = pointAt(after(after(round.getInt(i))));
            lost += across(from, p, q, facing);
            if (p != to && q != to) {
                lost -= across(to, p, q, facing);
            }
        }
        if (!lose(lost)) {
            remove(from);
            return;
        }
        mapCharts(to);
        int[] around = near.toIntArray();
        stretched = Math.max(stretched, stretch(from, to));
        reach[to] = Math.max(reach[to], reach[from]);
        for (int i = 0; i < round.size(); i++) {
            int c = round.getInt(i);
            if (pointAt(after(c)) == to || pointAt(after(after(c))) == to) {
                dead[c / 3] = true;
                live--;
            } else {
                vertexAt[c] = likest(mapped(chartOf[vertexAt[c]]), vertexAt[c]);
                link(c, to);
            }
        }
        firstCorner[from] = -1;
        pointInto[from] = to;
        for (int i = 0; i < 10; i++) {
            quadric[to * 10 + i] += quadric[from * 10 + i];
        }
        area[to] += area[from];
        remove(from);
        // `to` among them; of the others at `to` no triangle has changed
        for (int point : around) {
            weigh(point);
        }
    }

    /** Of the vertices of a chart, the one that faces most as {@code vertex} does. */
    private int likest(int chart, int vertex) {
        int best = -1;
        double most = Double.NEGATIVE_INFINITY;
        for (int v = chartFirst[chart]; v >= 0; v = nextInChart[v]) {
            double alike = normal[v * 3] * (double) normal[vertex * 3]
                    + normal[v * 3 + 1] * (double) normal[vertex * 3 + 1]
                    + normal[v * 3 + 2] * (double) normal[vertex * 3 + 2];
            if (alike > most || best < 0) {
                most = alike;
                best = v;
            }
        }
        return best;
    }

    private void dropPart(int part) {
        int left = live;
        double lost = 0;
        for (int t : partTriangles[part]) {
            if (!dead[t]) {
                left--;
                lost += across(pointAt(t * 3), pointAt(t * 3 + 1), pointAt(t * 3 + 2), facing);
            }
        }
        if (!lose(lost)) {
            nextPart = partSize.length;
            return;
        }
        largestGone = Math.max(largestGone, partSize[part]);
        live = left;
        for (int t : partTriangles[part]) {
            dead[t] = true;
            for (int c = t * 3; c < t * 3 + 3; c++) {
                remove(pointAt(c));
            }
        }
    }

    /** @return whether that much of the surface, twice its area, may go too; what is gained back is less than none */
    private boolean lose(double twice) {
        if (twice > 0 && areaGone + twice > areaWhole * MOST_GONE) {
            return false;
        }
        areaGone += twice;
        return true;
    }

    // ---- a level

    private int[][] triangles() {
        IntArrayList[] of = new IntArrayList[mesh.submeshCount()];
        Arrays.setAll(of, s -> new IntArrayList());
        for (int t = 0; t < dead.length; t++) {
            if (!dead[t]) {
                int s = submeshOf[t];
                for (int c = t * 3; c < t * 3 + 3; c++) {
                    of[s].add(vertexAt[c] - firstVertex[s]);
                }
            }
        }
        int[][] all = new int[of.length][];
        Arrays.setAll(all, s -> of[s].toIntArray());
        return all;
    }

    /**
     * How far off the level is now: every vertex moved away from, against the triangles about where it was. Looked for
     * from where it went, always on toward the nearest found so far; one missed is a level said to be further off than
     * it is.
     */
    private double error() {
        double worst = Math.max(largestGone, stretched);
        IntArrayList looked = new IntArrayList();
        for (int chart = 0; chart < charts; chart++) {
            int point = root(pointInto, chartPoint[chart]);
            if (point == chartPoint[chart]) {
                continue;
            }
            looked.clear();
            looked.add(point);
            nearest = leastOff = Double.POSITIVE_INFINITY;
            lookRound(point, chart, Integer.MAX_VALUE);
            for (boolean on = nearest < Double.POSITIVE_INFINITY; on; ) {
                on = lookOn(nearestTriangle, chart, looked) || lookOn(leastOffTriangle, chart, looked);
            }
            if (leastOff < Double.POSITIVE_INFINITY) { // or it is gone with its part
                worst = Math.max(worst, leastOff);
            }
        }
        return Math.sqrt(worst);
    }

    /** @return whether the triangle had a corner not looked round before */
    private boolean lookOn(int triangle, int chart, IntArrayList looked) {
        for (int c = triangle * 3; c < triangle * 3 + 3; c++) {
            if (looked.indexOf(pointAt(c)) < 0) {
                looked.add(pointAt(c));
                lookRound(pointAt(c), chart, MOST_TRIANGLES_ROUND);
                return true;
            }
        }
        return false;
    }

    private void lookRound(int point, int chart, int most) {
        for (int c = firstCorner[point], left = most; c >= 0 && left > 0; c = nextCorner[c]) {
            if (!dead[c / 3]) {
                lookAt(c / 3, chart);
                left--;
            }
        }
    }

    /**
     * How far {@code chart}, by itself and with its place in the texture, its colour, its light and what carries it, is
     * from a triangle.
     */
    private void lookAt(int triangle, int chart) {
        int v = vertexAt[triangle * 3], w = vertexAt[triangle * 3 + 1], x = vertexAt[triangle * 3 + 2];
        int was = chartPoint[chart], a = pointOf[v], b = pointOf[w], c = pointOf[x], own = chartFirst[chart];
        double away = fromTriangle(
                at[was * 3],
                at[was * 3 + 1],
                at[was * 3 + 2],
                at[a * 3],
                at[a * 3 + 1],
                at[a * 3 + 2],
                at[b * 3],
                at[b * 3 + 1],
                at[b * 3 + 2],
                at[c * 3],
                at[c * 3 + 1],
                at[c * 3 + 2],
                closest);
        if (away < nearest) {
            nearest = away;
            nearestTriangle = triangle;
        }
        if (away >= leastOff) {
            return;
        }
        double size = longest(a, b, c);
        double slid = size;
        if (submeshOf[triangle] == submeshAt(own)) {
            double light = Double.POSITIVE_INFINITY;
            for (int each = own; each >= 0; each = nextInChart[each]) {
                light = Math.min(light, relight(each, v, w, x));
            }
            double shaded = Math.max(fade(own, v, w, x), light * LIGHT);
            slid = Math.max(Math.min(size, slide(own, v, w, x)), shaded * size);
            away = square(Math.sqrt(away) + carried(submeshOf[triangle], own, v, w, x));
        }
        double off = Math.max(away, slid);
        if (off < leastOff) {
            leastOff = off;
            leastOffTriangle = triangle;
        }
    }

    // ---- the heap

    private void place(int point, double by) {
        cost[point] = by;
        if (by == Double.POSITIVE_INFINITY) {
            remove(point);
            return;
        }
        int i = heapPlace[point];
        if (i < 0) {
            i = heapSize++;
        }
        sift(point, i);
    }

    private void remove(int point) {
        int i = heapPlace[point];
        if (i < 0) {
            return;
        }
        heapPlace[point] = -1;
        int last = heap[--heapSize];
        if (last != point) {
            sift(last, i);
        }
    }

    /** Puts {@code point} at {@code i} and moves it up or down to where it belongs; equal costs go by the point. */
    private void sift(int point, int i) {
        while (i > 0 && before(point, heap[(i - 1) / 2])) {
            put(heap[(i - 1) / 2], i);
            i = (i - 1) / 2;
        }
        while (true) {
            int child = i * 2 + 1;
            if (child + 1 < heapSize && before(heap[child + 1], heap[child])) {
                child++;
            }
            if (child >= heapSize || !before(heap[child], point)) {
                break;
            }
            put(heap[child], i);
            i = child;
        }
        put(point, i);
    }

    private boolean before(int a, int b) {
        return cost[a] < cost[b] || cost[a] == cost[b] && a < b;
    }

    private void put(int point, int i) {
        heap[i] = point;
        heapPlace[point] = i;
    }

    // ---- small things

    private int pointAt(int corner) {
        return pointOf[vertexAt[corner]];
    }

    private int submeshAt(int vertex) {
        int s = Arrays.binarySearch(firstVertex, vertex);
        if (s < 0) {
            return -s - 2;
        }
        while (firstVertex[s + 1] == vertex) {
            s++; // one without vertices starts where the next does
        }
        return s;
    }

    private static int after(int corner) {
        return corner % 3 == 2 ? corner - 2 : corner + 1;
    }

    private static long pair(int a, int b) {
        return (long) a << 32 | b;
    }

    private static int[] identity(int size) {
        int[] all = new int[size];
        Arrays.setAll(all, i -> i);
        return all;
    }

    private static int root(int[] into, int i) {
        while (into[i] != i) {
            into[i] = into[into[i]];
            i = into[i];
        }
        return i;
    }

    private static double square(double x) {
        return x * x;
    }

    private double longest(int a, int b, int c) {
        return Math.max(apart(a, b), Math.max(apart(b, c), apart(c, a)));
    }

    private double apart(int a, int b) {
        return square(at[a * 3] - at[b * 3])
                + square(at[a * 3 + 1] - at[b * 3 + 1])
                + square(at[a * 3 + 2] - at[b * 3 + 2]);
    }

    /** The triangle's normal into {@code n}, of length one; twice its area back, 0 for one with none. */
    private double across(int a, int b, int c, double[] n) {
        double ux = at[b * 3] - at[a * 3], uy = at[b * 3 + 1] - at[a * 3 + 1], uz = at[b * 3 + 2] - at[a * 3 + 2];
        double vx = at[c * 3] - at[a * 3], vy = at[c * 3 + 1] - at[a * 3 + 1], vz = at[c * 3 + 2] - at[a * 3 + 2];
        n[0] = uy * vz - uz * vy;
        n[1] = uz * vx - ux * vz;
        n[2] = ux * vy - uy * vx;
        double length = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (length > 0) {
            n[0] /= length;
            n[1] /= length;
            n[2] /= length;
        }
        return length;
    }

    /**
     * How far a place is from a triangle, squared; how much of each corner the nearest place on it is, into {@code
     * share} (Ericson, Real-Time Collision Detection §5.1.5).
     */
    private static double fromTriangle(
            double x,
            double y,
            double z,
            double ax,
            double ay,
            double az,
            double bx,
            double by,
            double bz,
            double cx,
            double cy,
            double cz,
            double[] share) {
        double abx = bx - ax, aby = by - ay, abz = bz - az;
        double acx = cx - ax, acy = cy - ay, acz = cz - az;
        double d1 = abx * (x - ax) + aby * (y - ay) + abz * (z - az);
        double d2 = acx * (x - ax) + acy * (y - ay) + acz * (z - az);
        double d3 = abx * (x - bx) + aby * (y - by) + abz * (z - bz);
        double d4 = acx * (x - bx) + acy * (y - by) + acz * (z - bz);
        double d5 = abx * (x - cx) + aby * (y - cy) + abz * (z - cz);
        double d6 = acx * (x - cx) + acy * (y - cy) + acz * (z - cz);
        double va = d3 * d6 - d5 * d4, vb = d5 * d2 - d1 * d6, vc = d1 * d4 - d3 * d2;
        double v, w;
        if (d1 <= 0 && d2 <= 0) {
            v = 0;
            w = 0;
        } else if (d3 >= 0 && d4 <= d3) {
            v = 1;
            w = 0;
        } else if (d6 >= 0 && d5 <= d6) {
            v = 0;
            w = 1;
        } else if (vc <= 0 && d1 >= 0 && d3 <= 0) {
            v = d1 / (d1 - d3);
            w = 0;
        } else if (vb <= 0 && d2 >= 0 && d6 <= 0) {
            v = 0;
            w = d2 / (d2 - d6);
        } else if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
            w = (d4 - d3) / (d4 - d3 + (d5 - d6));
            v = 1 - w;
        } else {
            double whole = 1 / (va + vb + vc);
            v = vb * whole;
            w = vc * whole;
        }
        share[0] = 1 - v - w;
        share[1] = v;
        share[2] = w;
        return square(ax + abx * v + acx * w - x)
                + square(ay + aby * v + acy * w - y)
                + square(az + abz * v + acz * w - z);
    }
}
