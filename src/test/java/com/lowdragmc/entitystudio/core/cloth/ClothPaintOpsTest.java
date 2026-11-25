package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * The cloth editor's tools as arithmetic (doc 72 §5): the brush's reach, strength and hardness, smoothing, the fill that
 * follows the cloth, the gradient along it, the one-click changes, picking the cloth under a ray, a stroke kept as only
 * what it changed, and one layer on per use.
 */
class ClothPaintOpsTest {

    /** A 5 × 5 sheet a block on a side, hanging in the XY plane: points 0.25 apart, point (r, c) at r * 5 + c. */
    private static final int N = 5;

    private static SubMesh sheet() {
        return ClothFixtures.sheet(N, N, 1, 1, false, 0);
    }

    private static ClothPaintMesh mesh() {
        return ClothPaintMesh.of(sheet());
    }

    private static int point(int row, int column) {
        return row * N + column;
    }

    // ------------------------------------------------------------------ the mesh

    @Test
    void neighboursFollowTheEdges() {
        ClothPaintMesh mesh = mesh();
        // a corner has two edge neighbours and the diagonal its triangles share
        assertEquals(3, mesh.neighbourCount(point(0, 0)));
        // an inner point: four along the grid and two diagonals
        assertEquals(6, mesh.neighbourCount(point(2, 2)));
    }

    /**
     * A 3 × 3 sheet cut down its middle column, as a UV seam cuts a model: a left half of columns 0–1 (vertices 0–5,
     * {@code 2 * row + column}) and a right half of columns 1–2 (vertices 6–11, {@code 6 + 2 * row + column - 1}), the
     * middle column's three vertices there twice. Rows 0.5 apart going down, columns 0.5 apart.
     */
    private static SubMesh seamSheet() {
        float[] positions = new float[12 * 3];
        float[] normals = new float[12 * 3];
        byte[] colours = new byte[12 * 4];
        byte[] joints = new byte[12 * 4];
        float[] weights = new float[12 * 4];
        for (int half = 0; half < 2; half++) {
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 2; c++) {
                    int v = 6 * half + 2 * r + c;
                    positions[3 * v] = -0.5f + 0.5f * (half + c);
                    positions[3 * v + 1] = -0.5f * r;
                    normals[3 * v + 2] = 1;
                    // the middle column red on the left half, black on the right: two vertices, one point
                    colours[4 * v] = (byte) (half == 0 && c == 1 ? 255 : 0);
                    weights[4 * v] = 1;
                }
            }
        }
        int[] indices = new int[2 * 2 * 6];
        int k = 0;
        for (int half = 0; half < 2; half++) {
            for (int r = 0; r < 2; r++) {
                int v00 = 6 * half + 2 * r, v01 = v00 + 1, v10 = v00 + 2, v11 = v00 + 3;
                for (int v : new int[] {v00, v10, v11, v00, v11, v01}) {
                    indices[k++] = v;
                }
            }
        }
        return new SubMesh(0, positions, normals, new float[12 * 2], colours, joints, weights, indices);
    }

    /** The left half's vertex at a row and column 0–1 of the seam sheet. */
    private static int left(int row, int column) {
        return 2 * row + column;
    }

    /** The right half's vertex at a row and column 1–2 of the seam sheet. */
    private static int right(int row, int column) {
        return 6 + 2 * row + column - 1;
    }

    @Test
    void theWeldIsTheBuildsAndJoinsTheTwoSidesOfASeam() {
        SubMesh part = seamSheet();
        ClothPaintMesh mesh = ClothPaintMesh.of(part);
        ClothAsset asset = ClothAsset.create("test:cloth", ClothFixtures.mesh(part), 0, -1);
        assertEquals(12, mesh.vertexCount());
        assertEquals(9, mesh.pointCount(), "the middle column's twelve vertices are nine points");
        assertEquals(asset.particleCount(), mesh.pointCount());
        assertArrayEquals(asset.particlePositions, mesh.restPositions(), "value i of a layer is point i");
        for (int r = 0; r < 3; r++) {
            assertEquals(mesh.pointOf(left(r, 1)), mesh.pointOf(right(r, 1)), "row " + r + " of the seam");
            assertTrue(mesh.pointOf(left(r, 0)) != mesh.pointOf(right(r, 2)));
        }
        // the middle of the sheet has its six neighbours from both halves
        assertEquals(6, mesh.neighbourCount(mesh.pointOf(left(1, 1))));
    }

    @Test
    void aPointIsPosedAndColouredFromItsFirstVertex() {
        SubMesh part = seamSheet();
        ClothPaintMesh mesh = ClothPaintMesh.of(part);
        // posed: every vertex moved up a block, the right half's copy of the seam a little further, as a skinning
        // that splits a seam would — the point follows the vertex it was welded from first
        float[] posed = part.positions().clone();
        for (int v = 0; v < 12; v++) {
            posed[3 * v + 1] += v >= 6 ? 1.25f : 1;
        }
        float[] points = new float[3 * mesh.pointCount()];
        mesh.pointsFrom(posed, points);
        for (int v = 0; v < 6; v++) {
            int p = mesh.pointOf(v);
            assertEquals(part.positions()[3 * v + 1] + 1, points[3 * p + 1], 1e-6f, "left vertex " + v);
        }
        int far = mesh.pointOf(right(0, 2));
        assertEquals(1.25f, points[3 * far + 1], 1e-6f, "a right-only point from its own vertex");
        float[] red = mesh.fromVertexColours(part, 0, 1);
        assertEquals(1, red[mesh.pointOf(right(2, 1))], 1e-6f, "the seam reads its first (left) vertex");
        assertEquals(0, red[mesh.pointOf(right(2, 2))], 1e-6f);
    }

    @Test
    void theFillAndTheGradientCrossASeam() {
        ClothPaintMesh mesh = ClothPaintMesh.of(seamSheet());
        float[] values = new float[mesh.pointCount()];
        assertEquals(9, ClothPaintOps.fill(values, mesh, mesh.pointOf(left(0, 0)), 0, 1), "one piece of cloth");
        int[] lows = {mesh.pointOf(left(0, 0)), mesh.pointOf(left(1, 0)), mesh.pointOf(left(2, 0))};
        int[] highs = {mesh.pointOf(right(0, 2)), mesh.pointOf(right(1, 2)), mesh.pointOf(right(2, 2))};
        ClothPaintOps.gradient(values, mesh, mesh.restPositions(), lows, highs, 0, 1);
        for (int r = 0; r < 3; r++) {
            assertEquals(0.5f, values[mesh.pointOf(right(r, 1))], 1e-5f, "half way, across the seam, row " + r);
        }
    }

    @Test
    void valuesAPointGoBackToEveryVertexWeldedIntoIt() {
        ClothPaintMesh mesh = ClothPaintMesh.of(seamSheet());
        float[] points = new float[mesh.pointCount()];
        points[mesh.pointOf(left(1, 1))] = 0.75f;
        float[] vertices = new float[mesh.vertexCount()];
        mesh.scatter(points, vertices);
        assertEquals(0.75f, vertices[left(1, 1)]);
        assertEquals(0.75f, vertices[right(1, 1)], "the other side of the seam too");
        assertEquals(0, vertices[left(1, 0)]);
        // and back: each point from its first vertex; nothing at all reads as zeros
        float[] again = new float[mesh.pointCount()];
        mesh.gather(vertices, again);
        assertArrayEquals(points, again);
        Arrays.fill(again, 0.3f);
        mesh.gather(new float[0], again);
        assertArrayEquals(new float[mesh.pointCount()], again);
    }

    // ------------------------------------------------------------------ the skin blend

    @Test
    void aSkinBlendStrokeIsOneStepOfTheVerticesItChangedAndUndoesToNone() {
        SubMesh part = seamSheet();
        ClothAsset asset = ClothAsset.create("test:cloth", ClothFixtures.mesh(part), 0, -1);
        ClothPaintMesh mesh = ClothPaintMesh.of(part);
        assertEquals(0, asset.skinBlend.length, "a new cloth: all cloth, nothing painted");
        ClothAsset saved = asset.copy();

        // a stroke on the seam's middle point, painted on the points and handed to the vertices
        float[] before = asset.skinBlend;
        asset.skinBlend = new float[mesh.vertexCount()];
        float[] points = new float[mesh.pointCount()];
        mesh.gather(asset.skinBlend, points);
        float[] p = mesh.restPositions();
        int middle = mesh.pointOf(left(1, 1));
        ClothPaintOps.paint(points, p, p[3 * middle], p[3 * middle + 1], p[3 * middle + 2], 0, 0, 1, 0.1f, 1, 1, 1);
        mesh.scatter(points, asset.skinBlend);
        float[] after = asset.skinBlend.clone();

        ClothValueEdit edit = ClothValueEdit.diffSkinBlend(before, asset.skinBlend);
        assertNotNull(edit);
        assertEquals(2, edit.size(), "the two vertices of the seam's middle point, nothing else");
        edit.undo(asset);
        assertEquals(0, asset.skinBlend.length, "undone to nothing painted, not to zeros");
        assertEquals(saved, asset, "the cloth exactly as it was: not unsaved");
        edit.redo(asset);
        assertArrayEquals(after, asset.skinBlend);

        // a second stroke over a blend there is: only what it changed, undone to the first stroke's
        float[] second = asset.skinBlend.clone();
        second[left(0, 0)] = 0.5f;
        ClothValueEdit next = ClothValueEdit.diffSkinBlend(asset.skinBlend.clone(), second);
        assertEquals(1, next.size());
        asset.skinBlend = second;
        next.undo(asset);
        assertArrayEquals(after, asset.skinBlend);
    }

    // ------------------------------------------------------------------ the edges drawn

    @Test
    void everyEdgeIsListedOnceWhicheverWayItsTrianglesWindIt() {
        // 3 × 3 points: 6 along the rows, 6 down the columns, 4 diagonals
        ClothPaintMesh mesh = ClothPaintMesh.of(ClothFixtures.sheet(3, 3, 1, 1, false, 0));
        long[] edges = ClothPaintOps.edges(mesh.triangles());
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (long edge : edges) {
            int a = (int) (edge >>> 32), b = (int) edge;
            assertTrue(a < b, "kept low to high");
            assertTrue(seen.add(edge), "once");
        }
        assertEquals(16, edges.length);
        // the top edge, which the sheet's triangles only wind from right to left
        assertTrue(seen.contains(0L << 32 | 1), "0 – 1");
        assertTrue(seen.contains(1L << 32 | 2), "1 – 2");
    }

    // ------------------------------------------------------------------ the brush

    @Test
    void falloffIsFullInsideTheHardCoreAndFadesToTheEdge() {
        assertEquals(1, ClothPaintOps.falloff(0, 1, 0.5f));
        assertEquals(1, ClothPaintOps.falloff(0.5f, 1, 0.5f));
        assertEquals(0.5f, ClothPaintOps.falloff(0.75f, 1, 0.5f), 1e-6f);
        assertEquals(0, ClothPaintOps.falloff(1, 1, 0.5f));
        assertEquals(0, ClothPaintOps.falloff(2, 1, 0.5f));
        // hardness 1: a disc; 0: a cone
        assertEquals(1, ClothPaintOps.falloff(0.99f, 1, 1));
        assertEquals(0.75f, ClothPaintOps.falloff(0.25f, 1, 0), 1e-6f);
    }

    @Test
    void aDabChangesOnlyThePointsUnderTheBrush() {
        ClothPaintMesh mesh = mesh();
        float[] values = new float[mesh.pointCount()];
        float[] p = mesh.restPositions();
        int centre = point(2, 2);
        // a radius just past one step: the centre and its four grid neighbours, not the diagonals (0.354 away)
        int changed = ClothPaintOps.paint(
                values, p, p[3 * centre], p[3 * centre + 1], p[3 * centre + 2], 0, 0, 1, 0.3f, 1, 1, 1);
        assertEquals(5, changed);
        for (int i = 0; i < values.length; i++) {
            float dx = p[3 * i] - p[3 * centre], dy = p[3 * i + 1] - p[3 * centre + 1];
            boolean under = dx * dx + dy * dy <= 0.3f * 0.3f;
            assertEquals(under ? 1 : 0, values[i], 1e-6f, "point " + i);
        }
    }

    @Test
    void strengthMovesPartOfTheWayAndHardnessShapesTheEdge() {
        ClothPaintMesh mesh = mesh();
        float[] p = mesh.restPositions();
        int centre = point(2, 2), side = point(2, 3);
        float[] values = new float[mesh.pointCount()];
        Arrays.fill(values, 0.2f);
        // half strength, hard: the centre goes half of the way from 0.2 to 1
        ClothPaintOps.paint(values, p, p[3 * centre], p[3 * centre + 1], 0, 0, 0, 1, 0.5f, 1, 0.5f, 1);
        assertEquals(0.6f, values[centre], 1e-6f);
        assertEquals(0.6f, values[side], 1e-6f);
        // a cone of radius 0.5: the side point, 0.25 out, is half reached
        Arrays.fill(values, 0);
        ClothPaintOps.paint(values, p, p[3 * centre], p[3 * centre + 1], 0, 0, 0, 1, 0.5f, 0, 1, 1);
        assertEquals(1, values[centre], 1e-6f);
        assertEquals(0.5f, values[side], 1e-5f);
    }

    @Test
    void theFalloffIsMeasuredAcrossTheBrushNotThroughIt() {
        // a point straight behind the centre, along the facing, is at the core however far behind
        float[] p = {0, 0, 0, 0, 0, 0.4f};
        float[] values = new float[2];
        ClothPaintOps.paint(values, p, 0, 0, 0, 0, 0, 1, 0.5f, 0, 1, 1);
        assertEquals(1, values[1], 1e-6f);
    }

    @Test
    void erasingIsPaintingNought() {
        ClothPaintMesh mesh = mesh();
        float[] p = mesh.restPositions();
        float[] values = new float[mesh.pointCount()];
        Arrays.fill(values, 1);
        ClothPaintOps.paint(values, p, p[0], p[1], p[2], 0, 0, 1, 0.1f, 1, 1, 0);
        assertEquals(0, values[0]);
        assertEquals(1, values[1]);
    }

    @Test
    void smoothingMovesTowardTheNeighboursMeanWhateverTheOrder() {
        ClothPaintMesh mesh = mesh();
        float[] p = mesh.restPositions();
        float[] values = new float[mesh.pointCount()];
        int centre = point(2, 2);
        values[centre] = 1;
        // the values before the dab go in a buffer kept from dab to dab, its old contents whatever they were
        float[] scratch = new float[values.length];
        Arrays.fill(scratch, 9);
        ClothPaintOps.smooth(values, p, mesh, p[3 * centre], p[3 * centre + 1], 0, 0, 0, 1, 0.3f, 1, 1, scratch);
        // its neighbours were all 0: it goes all the way to 0; each grid neighbour, one of whose six is the spike, to
        // 1/6
        assertEquals(0, values[centre], 1e-6f);
        assertEquals(1 / 6f, values[point(2, 3)], 1e-6f);
        assertEquals(1 / 6f, values[point(1, 2)], 1e-6f);
        // out of reach: untouched
        assertEquals(0, values[point(0, 0)]);
    }

    @Test
    void smoothAllAtFullStrengthIsTheNeighboursMean() {
        ClothPaintMesh mesh = mesh();
        float[] values = new float[mesh.pointCount()];
        values[point(0, 0)] = 1;
        ClothPaintOps.smoothAll(values, mesh, 1);
        assertEquals(0, values[point(0, 0)], 1e-6f);
        // its four: (0,0), (1,1), (1,2), (0,2), one of them the spike
        assertEquals(1 / 4f, values[point(0, 1)], 1e-6f);
    }

    // ------------------------------------------------------------------ the fill

    @Test
    void theFillSpreadsWithinTheThresholdAndStopsAtADifferentValue() {
        ClothPaintMesh mesh = mesh();
        float[] values = new float[mesh.pointCount()];
        // a wall of 1 down the middle column
        for (int r = 0; r < N; r++) {
            values[point(r, 2)] = 1;
        }
        values[point(0, 0)] = 0.04f; // within 0.05 of the seed's 0
        int changed = ClothPaintOps.fill(values, mesh, point(4, 0), 0.05f, 0.5f);
        assertEquals(10, changed); // the two left columns
        for (int r = 0; r < N; r++) {
            assertEquals(0.5f, values[point(r, 0)]);
            assertEquals(0.5f, values[point(r, 1)]);
            assertEquals(1, values[point(r, 2)]);
            assertEquals(0, values[point(r, 3)]);
        }
    }

    @Test
    void theFillDoesNotCrossToAnotherPieceOfCloth() {
        // two sheets side by side, not joined: one submesh, two islands
        SubMesh a = ClothFixtures.sheet(3, 3, 1, 1, false, 0);
        SubMesh b = ClothFixtures.sheet(3, 3, 1, 1, false, 2);
        float[] positions = concat(a.positions(), b.positions());
        int[] indices = new int[a.indices().length + b.indices().length];
        System.arraycopy(a.indices(), 0, indices, 0, a.indices().length);
        for (int i = 0; i < b.indices().length; i++) {
            indices[a.indices().length + i] = b.indices()[i] + 9;
        }
        ClothPaintMesh mesh = ClothPaintMesh.of(positions, indices);
        float[] values = new float[mesh.pointCount()];
        ClothPaintOps.fill(values, mesh, 0, 1, 1);
        for (int i = 0; i < 9; i++) {
            assertEquals(1, values[i]);
            assertEquals(0, values[9 + i]);
        }
    }

    // ------------------------------------------------------------------ the gradient

    @Test
    void theGradientRunsAlongTheClothFromTheLowsToTheHighs() {
        ClothPaintMesh mesh = mesh();
        float[] values = new float[mesh.pointCount()];
        int[] top = new int[N], bottom = new int[N];
        for (int c = 0; c < N; c++) {
            top[c] = point(0, c);
            bottom[c] = point(N - 1, c);
        }
        ClothPaintOps.gradient(values, mesh, mesh.restPositions(), top, bottom, 0, 1);
        for (int r = 0; r < N; r++) {
            for (int c = 0; c < N; c++) {
                assertEquals(r / (N - 1f), values[point(r, c)], 1e-5f, "row " + r + " column " + c);
            }
        }
        // the ends need not be 0 and 1
        ClothPaintOps.gradient(values, mesh, mesh.restPositions(), top, bottom, 0.2f, 0.6f);
        assertEquals(0.4f, values[point(2, 2)], 1e-5f);
    }

    @Test
    void theGradientMeasuresAlongTheSurfaceNotThroughTheAir() {
        // a ribbon half a block wide, two blocks along +X at z = 0, folded up at x = 2 and back at z = 0.2: its two
        // ends
        // are 0.2 apart in the air and 4.2 apart along it. Point pairs (a, b) across it, in order along it.
        float[][] along = {{0, 0}, {1, 0}, {2, 0}, {2, 0.2f}, {1, 0.2f}, {0, 0.2f}};
        float[] positions = new float[12 * 3];
        for (int i = 0; i < along.length; i++) {
            positions[6 * i] = along[i][0];
            positions[6 * i + 2] = along[i][1];
            positions[6 * i + 3] = along[i][0];
            positions[6 * i + 4] = 0.5f;
            positions[6 * i + 5] = along[i][1];
        }
        int[] indices = new int[6 * 5];
        for (int i = 0; i < 5; i++) {
            int a = 2 * i;
            System.arraycopy(new int[] {a, a + 2, a + 3, a, a + 3, a + 1}, 0, indices, 6 * i, 6);
        }
        ClothPaintMesh mesh = ClothPaintMesh.of(positions, indices);
        float[] values = new float[mesh.pointCount()];
        ClothPaintOps.gradient(values, mesh, mesh.restPositions(), new int[] {0, 1}, new int[] {10, 11}, 0, 1);
        // a block from the low end, 3.2 from the high one along the ribbon: about a quarter (through the air it is
        // about as far from either, and would be half)
        assertEquals(1 / 4.2f, values[2], 1e-4f);
        assertEquals(2 / 4.2f, values[4], 1e-4f);
    }

    @Test
    void theGradientNeedsBothEnds() {
        ClothPaintMesh mesh = mesh();
        float[] values = new float[mesh.pointCount()];
        assertEquals(0, ClothPaintOps.gradient(values, mesh, mesh.restPositions(), new int[] {0}, new int[0], 0, 1));
    }

    // ------------------------------------------------------------------ one click

    @Test
    void fillAllClearInvertAndMultiply() {
        float[] values = {0, 0.25f, 0.5f, 1};
        ClothPaintOps.invert(values);
        assertArrayEquals(new float[] {1, 0.75f, 0.5f, 0}, values, 1e-6f);
        ClothPaintOps.multiply(values, 2);
        assertArrayEquals(new float[] {1, 1, 1, 0}, values, 1e-6f); // kept within 0..1
        values = new float[] {0.2f, 0.4f};
        ClothPaintOps.multiply(values, 0.5f);
        assertArrayEquals(new float[] {0.1f, 0.2f}, values, 1e-6f);
        assertEquals(2, ClothPaintOps.setAll(values, 0.7f));
        assertEquals(0, ClothPaintOps.setAll(values, 0.7f));
    }

    // ------------------------------------------------------------------ picking

    @Test
    void aRayFindsTheNearestTriangleFromEitherSide() {
        ClothPaintMesh mesh = mesh();
        float[] p = mesh.restPositions();
        // the sheet is at z = 0, x -0.5..0.5, y 0..-1; from the front
        ClothPaintOps.Hit front = ClothPaintOps.raycast(p, mesh.triangles(), 0.1f, -0.3f, 5, 0, 0, -1);
        assertNotNull(front);
        assertEquals(5, front.t(), 1e-5f);
        float[] at = new float[3];
        front.point(p, mesh.triangles(), at);
        assertArrayEquals(new float[] {0.1f, -0.3f, 0}, at, 1e-5f);
        // from behind: the back is paintable too
        assertNotNull(ClothPaintOps.raycast(p, mesh.triangles(), 0.1f, -0.3f, -5, 0, 0, 1));
        // beside it: nothing
        assertNull(ClothPaintOps.raycast(p, mesh.triangles(), 3, -0.3f, 5, 0, 0, -1));
        // the value there, from the triangle's corners
        float[] values = new float[mesh.pointCount()];
        Arrays.fill(values, 0.3f);
        assertEquals(0.3f, front.value(values, mesh.triangles()), 1e-6f);
    }

    @Test
    void aRayJustOffTheEdgeGrazesTheNearestVertexWithinReach() {
        ClothPaintMesh mesh = mesh();
        float[] p = mesh.restPositions();
        // the top edge is y = 0; a ray just above the corner at x = -0.5, straight in
        assertNull(ClothPaintOps.raycast(p, mesh.triangles(), -0.5f, 0.02f, 5, 0, 0, -1));
        ClothPaintOps.Hit grazed = ClothPaintOps.graze(p, mesh.triangles(), -0.5f, 0.02f, 5, 0, 0, -1, 0.05f);
        assertNotNull(grazed);
        float[] at = new float[3];
        grazed.point(p, mesh.triangles(), at);
        assertArrayEquals(new float[] {-0.5f, 0, 0}, at, 1e-6f, "on the corner vertex itself");
        assertEquals(point(0, 0), grazed.nearestCorner(mesh.triangles()));
        // out of reach: nothing
        assertNull(ClothPaintOps.graze(p, mesh.triangles(), -0.5f, 0.2f, 5, 0, 0, -1, 0.05f));
        // behind the ray's start: nothing
        assertNull(ClothPaintOps.graze(p, mesh.triangles(), -0.5f, 0.02f, -5, 0, 0, -1, 0.05f));
    }

    // ------------------------------------------------------------------ undo

    @Test
    void aStrokeIsKeptAsOnlyThePointsItChangedAndUndoesExactly() {
        Mesh mesh = ClothFixtures.mesh(sheet());
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        ClothMask layer = asset.masks.get(0);
        Arrays.fill(layer.values, 0.123f);
        float[] before = layer.values.clone();
        float[] p = asset.particlePositions;
        ClothPaintOps.paint(layer.values, p, p[0], p[1], p[2], 0, 0, 1, 0.3f, 0.5f, 0.7f, 1);
        ClothPaintOps.paint(layer.values, p, p[3], p[4], p[5], 0, 0, 1, 0.3f, 0.5f, 0.7f, 1);
        float[] after = layer.values.clone();
        ClothValueEdit edit = ClothValueEdit.diff(0, before, after);
        assertNotNull(edit);
        int changed = 0;
        for (int i = 0; i < before.length; i++) {
            changed += before[i] != after[i] ? 1 : 0;
        }
        assertEquals(changed, edit.size());
        assertTrue(edit.size() < before.length, "only what the brush reached");
        int version = asset.version();
        edit.undo(asset);
        assertArrayEquals(before, layer.values);
        assertTrue(asset.version() > version, "undoing it is a change the preview builds again for");
        edit.redo(asset);
        assertArrayEquals(after, layer.values);
        // bit for bit, and nothing for nothing
        assertNull(ClothValueEdit.diff(0, after, after.clone()));
    }

    @Test
    void anEditKnowsItsLayerByPlace() {
        Mesh mesh = ClothFixtures.mesh(sheet());
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        asset.masks.add(new ClothMask("Second", ClothTarget.DRAG, true, new float[asset.particleCount()]));
        float[] before = asset.masks.get(1).values.clone();
        float[] after = before.clone();
        after[3] = 0.5f;
        ClothValueEdit edit = ClothValueEdit.diff(1, before, after);
        edit.redo(asset);
        assertEquals(0.5f, asset.masks.get(1).values[3]);
        assertEquals(0, asset.masks.get(0).values[3]);
    }

    // ------------------------------------------------------------------ layers

    @Test
    void turningALayerOnTurnsTheOtherOfItsUseOffAndSaysWhich() {
        Mesh mesh = ClothFixtures.mesh(sheet());
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        ClothMask first = asset.masks.get(0);
        ClothMask second = new ClothMask("Second", ClothTarget.MAX_DISTANCE, false, new float[asset.particleCount()]);
        ClothMask drag = new ClothMask("Drag", ClothTarget.DRAG, true, new float[asset.particleCount()]);
        asset.masks.add(second);
        asset.masks.add(drag);
        assertSame(first, asset.enable(second));
        assertTrue(second.enabled);
        assertTrue(!first.enabled);
        assertTrue(drag.enabled, "another use is left alone");
        assertSame(second, asset.enabledMask(ClothTarget.MAX_DISTANCE));
        assertNull(asset.enable(second), "already the one on");
    }

    @Test
    void changingAnEnabledLayersUseTakesThePlaceOfTheOneOnThere() {
        Mesh mesh = ClothFixtures.mesh(sheet());
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        ClothMask distance = asset.masks.get(0);
        ClothMask drag = new ClothMask("Drag", ClothTarget.DRAG, true, new float[asset.particleCount()]);
        asset.masks.add(drag);
        assertSame(drag, asset.retarget(distance, ClothTarget.DRAG));
        assertTrue(distance.enabled && !drag.enabled);
        assertNull(asset.enabledMask(ClothTarget.MAX_DISTANCE));
        // a layer that is off changes use and turns nothing off
        assertNull(asset.retarget(drag, ClothTarget.LIFT));
        assertTrue(distance.enabled);
    }

    @Test
    void setPutsBackTheWholeClothAsItWas() {
        Mesh mesh = ClothFixtures.mesh(sheet());
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        ClothAsset before = asset.copy();
        asset.masks.get(0).values[2] = 0.9f;
        asset.masks.add(new ClothMask("Extra", ClothTarget.LIFT, true, new float[asset.particleCount()]));
        asset.config.damping = 0.5f;
        asset.set(before);
        assertEquals(before, asset);
        before.masks.get(0).values[0] = 0.4f;
        assertEquals(0, asset.masks.get(0).values[0], "copied, not shared");
    }

    private static float[] concat(float[] a, float[] b) {
        float[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
