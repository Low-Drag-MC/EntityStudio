package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.Arrays;

/**
 * A part of a cloth as the cloth editor paints it (doc 72 §5): its vertices welded into the points a layer holds one
 * value each for — the weld a {@link ClothBuild} makes, so on the simulated part value {@code i} of a layer is point
 * {@code i} here — the triangles over them, and each point's neighbours along the surface, which smoothing, filling and
 * the gradient's distances walk. The skin blend, kept a vertex of the cloth part, is painted on the cloth part's points
 * and handed back to its vertices ({@link #gather}, {@link #scatter}).
 *
 * <p>Made once per part; posing it is {@link #pointsFrom}, from the part's vertices skinned for the frame.
 */
public final class ClothPaintMesh {

    private final int count;
    private final float[] rest;
    private final int[] triangles;
    private final int[] vertexToPoint;
    /** A vertex of each point: what it is posed by and coloured from */
    private final int[] pointVertex;
    /** Compressed rows: point {@code p}'s neighbours are {@code neighbours[start[p] .. start[p + 1])} */
    private final int[] start;

    private final int[] neighbours;

    private ClothPaintMesh(ClothGeometry.Weld weld) {
        count = weld.particleCount();
        rest = weld.positions();
        triangles = weld.triangles();
        vertexToPoint = weld.vertexToParticle();
        pointVertex = new int[count];
        Arrays.fill(pointVertex, -1);
        for (int v = 0; v < vertexToPoint.length; v++) {
            int p = vertexToPoint[v];
            if (p >= 0 && pointVertex[p] < 0) {
                pointVertex[p] = v;
            }
        }
        int[][] lists = ClothTethers.neighbours(triangles, count);
        start = new int[count + 1];
        for (int p = 0; p < count; p++) {
            start[p + 1] = start[p] + lists[p].length;
        }
        neighbours = new int[start[count]];
        for (int p = 0; p < count; p++) {
            System.arraycopy(lists[p], 0, neighbours, start[p], lists[p].length);
        }
    }

    public static ClothPaintMesh of(SubMesh part) {
        return of(part.positions(), part.indices());
    }

    public static ClothPaintMesh of(float[] positions, int[] indices) {
        return new ClothPaintMesh(ClothGeometry.weld(positions, indices));
    }

    public int pointCount() {
        return count;
    }

    /** Where each point is in the mesh's own space, at rest. Do not write. */
    public float[] restPositions() {
        return rest;
    }

    /** Three points a triangle. Do not write. */
    public int[] triangles() {
        return triangles;
    }

    public int neighbourCount(int point) {
        return start[point + 1] - start[point];
    }

    public int neighbour(int point, int k) {
        return neighbours[start[point] + k];
    }

    /** The point a vertex of the part was welded into, -1 for a vertex no triangle uses. */
    public int pointOf(int vertex) {
        return vertexToPoint[vertex];
    }

    /** How many vertices the part has: what a value kept a vertex (the skin blend) is as long as. */
    public int vertexCount() {
        return vertexToPoint.length;
    }

    /**
     * Values kept a vertex as values a point: each point takes its first vertex's. A {@code vertexValues} shorter than
     * the part — the empty skin blend of a cloth nothing was painted on — reads as zeros.
     */
    public void gather(float[] vertexValues, float[] out) {
        for (int p = 0; p < count; p++) {
            int v = pointVertex[p];
            out[p] = v < vertexValues.length ? vertexValues[v] : 0;
        }
    }

    /**
     * Values a point back onto the vertices: every vertex welded into a point takes the point's value, so the two sides
     * of a seam are painted as one. A vertex no triangle uses keeps what it had.
     */
    public void scatter(float[] pointValues, float[] vertexValues) {
        int n = Math.min(vertexToPoint.length, vertexValues.length);
        for (int v = 0; v < n; v++) {
            int p = vertexToPoint[v];
            if (p >= 0) {
                vertexValues[v] = pointValues[p];
            }
        }
    }

    /** The points posed: each where its first vertex is in {@code vertexPositions} (xyz a vertex of the part). */
    public void pointsFrom(float[] vertexPositions, float[] out) {
        for (int p = 0; p < count; p++) {
            System.arraycopy(vertexPositions, 3 * pointVertex[p], out, 3 * p, 3);
        }
    }

    /**
     * One channel of the part's vertex colours as a value a point, 0..1 times {@code scale}: each point takes its first
     * vertex's. Null when the part has no colours.
     *
     * @param channel 0 red, 1 green, 2 blue, 3 alpha
     */
    public float[] fromVertexColours(SubMesh part, int channel, float scale) {
        byte[] colours = part.colors();
        if (colours == null) {
            return null;
        }
        float[] values = new float[count];
        for (int p = 0; p < count; p++) {
            values[p] = (colours[4 * pointVertex[p] + channel] & 0xFF) / 255f * scale;
        }
        return values;
    }
}
