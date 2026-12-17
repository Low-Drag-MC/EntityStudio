package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The wireframe is the shape.
 *
 * <p>Every drawing of a volume — the editor's gizmo, F3+B, an open attack window, a notify's shape being placed — goes
 * through {@link ShapeOutline}, so an outline that does not match the volume is a picture of a lie in four places at
 * once. And the failure is quiet: a capsule drawn a radius too tall looks like a capsule, and the author sizes it
 * against the model until the drawing agrees with their eye and the runtime does not.
 *
 * <p>Asserted as geometry rather than as line counts wherever possible: a count would pass against every wrong radius.
 */
class ShapeOutlineTest {

    private static final float EPS = 1e-4f;

    @Test
    void aBoxIsTwelveDistinctEdgesOverAllEightCorners() {
        List<float[]> lines = ShapeOutline.edges(EsShape.box(1f, 2f, 3f));
        assertEquals(12, lines.size(), "a cube has twelve edges");
        // distinct edges and all eight corners, not merely "twelve lines that each look like an edge": duplicating one
        // entry of the pair table and dropping another keeps the count at twelve and every corner at its half
        // extents, so a box drawn with one edge missing and one doubled would be green
        Set<String> edges = new HashSet<>();
        Set<String> corners = new HashSet<>();
        for (float[] line : lines) {
            for (int end = 0; end < 2; end++) {
                assertEquals(1f, Math.abs(line[end * 3]), EPS);
                assertEquals(2f, Math.abs(line[end * 3 + 1]), EPS);
                assertEquals(3f, Math.abs(line[end * 3 + 2]), EPS);
                corners.add(corner(line, end));
            }
            // an edge joins two corners that differ in exactly one axis
            int differing = 0;
            for (int axis = 0; axis < 3; axis++) {
                if (Math.abs(line[axis] - line[axis + 3]) > EPS) {
                    differing++;
                }
            }
            assertEquals(1, differing, "an edge of a box runs along one axis");
            // unordered, so the same edge drawn the other way round is still the same edge
            String a = corner(line, 0);
            String b = corner(line, 1);
            assertTrue(
                    edges.add(a.compareTo(b) < 0 ? a + "-" + b : b + "-" + a),
                    "the same edge is drawn twice: " + a + " to " + b);
        }
        assertEquals(8, corners.size(), "every corner of the box is reached");
    }

    /** A corner as the signs of its three coordinates — which is all that distinguishes eight of them. */
    private static String corner(float[] line, int end) {
        return (line[end * 3] > 0 ? "+" : "-")
                + (line[end * 3 + 1] > 0 ? "+" : "-")
                + (line[end * 3 + 2] > 0 ? "+" : "-");
    }

    /**
     * Every point of a sphere's outline is exactly a radius from the middle — and the three rings are in three
     * different planes.
     *
     * <p>The plane count matters: make all three circles the same one and the count is still {@code 3 × SEGMENTS} and
     * every point still exactly a radius out, so a sphere drawn as one flat disc outline three times over would be
     * green. That is the failure {@link ShapeOutline}'s own note names — "an author placing a sphere is judging where
     * its edge is".
     */
    @Test
    void aSpheresThreeRingsSitOnItsSurfaceInThreeDifferentPlanes() {
        List<float[]> lines = ShapeOutline.edges(EsShape.sphere(2.5f));
        assertEquals(72, lines.size(), "three great circles of 24 segments each");
        int[] flatIn = new int[3];
        for (float[] line : lines) {
            assertEquals(2.5f, length(line, 0), 1e-3f);
            assertEquals(2.5f, length(line, 1), 1e-3f);
            // a great circle lies in the plane of two axes, so the third is zero the whole way round
            for (int axis = 0; axis < 3; axis++) {
                if (Math.abs(line[axis]) < EPS && Math.abs(line[axis + 3]) < EPS) {
                    flatIn[axis]++;
                }
            }
        }
        for (int axis = 0; axis < 3; axis++) {
            assertEquals(
                    ShapeOutline.SEGMENTS,
                    flatIn[axis],
                    "one ring should be flat in axis " + axis + ", got " + flatIn[axis] + " segments");
        }
    }

    /**
     * A capsule's rings are at ±halfHeight and its caps stand on top of them.
     *
     * <p>Which is what the field means to the runtime, and the thing every drawing of a capsule gets wrong in the same
     * direction: rings at {@code ±(halfHeight + radius)} draw a capsule shorter than the one being swept, so an author
     * shortens a volume that was already right.
     */
    @Test
    void aCapsulesRingsAreAtItsHalfHeightAndItsCapsReachARadiusFurther() {
        float radius = 0.5f;
        float halfHeight = 2f;
        List<float[]> lines = ShapeOutline.edges(EsShape.capsule(radius, halfHeight));

        float highest = Float.NEGATIVE_INFINITY;
        float lowest = Float.POSITIVE_INFINITY;
        int onTopRing = 0;
        int onBottomRing = 0;
        for (float[] line : lines) {
            for (int end = 0; end < 2; end++) {
                float y = line[end * 3 + 1];
                highest = Math.max(highest, y);
                lowest = Math.min(lowest, y);
                // anywhere on the capsule, not just the rings: this is the test that a point never leaves the surface,
                // which is what a wrong cap arc does
                assertTrue(
                        distanceToSurface(line, end, radius, halfHeight) < 1e-3f,
                        "a point off the capsule's surface: " + line[end * 3] + ", " + y + ", " + line[end * 3 + 2]);
                if (Math.abs(y - halfHeight) < EPS) {
                    onTopRing++;
                } else if (Math.abs(y + halfHeight) < EPS) {
                    onBottomRing++;
                }
            }
        }
        assertEquals(halfHeight + radius, highest, 1e-3f, "the cap stands a radius above the ring");
        assertEquals(-(halfHeight + radius), lowest, 1e-3f);
        // counted per end, not together: "at least two rings' worth of points at ±halfHeight" would survive losing one
        // ring entirely, since the other one plus the side lines and the caps' first points make the total up
        assertTrue(
                onTopRing >= ShapeOutline.SEGMENTS,
                "the top ring is drawn at the half height: " + onTopRing + " points");
        assertTrue(onBottomRing >= ShapeOutline.SEGMENTS, "and the bottom one: " + onBottomRing + " points");
    }

    /** A hull's square sides are drawn as the squares they are, not as the two triangles each was cut into. */
    @Test
    void aCubeHullIsItsTwelveEdgesWithoutTheDiagonals() {
        float[] points = new float[24];
        int i = 0;
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    points[i++] = x;
                    points[i++] = y;
                    points[i++] = z;
                }
            }
        }
        int[] triangles = {
            0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3
        };
        List<float[]> lines = ShapeOutline.edges(EsShape.convex(points, triangles));
        assertEquals(12, lines.size());
        for (float[] line : lines) {
            int differ = 0;
            for (int axis = 0; axis < 3; axis++) {
                differ += line[axis] != line[axis + 3] ? 1 : 0;
            }
            assertEquals(1, differ, "an edge runs along one axis; a diagonal along two");
        }
    }

    /**
     * A mesh's outline: a quad split for its UVs into corners at the same places is still one square — four edges,
     * no seam, no diagonal — at the mesh's stretch.
     */
    @Test
    void aMeshQuadIsFourEdgesAtItsStretch() {
        // six corners for two triangles, as an importer that splits every corner leaves them
        float[] positions = {0, 0, 0, 1, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 1, 0, 1};
        EsShape mesh = EsShape.mesh(AssetRef.EMPTY);
        mesh.collisionMesh = CollisionMesh.of(positions, new int[] {0, 1, 2, 3, 4, 5});
        mesh.meshScale.set(2f, 1f, 3f);

        List<float[]> lines = ShapeOutline.edges(mesh);

        assertEquals(4, lines.size());
        for (float[] line : lines) {
            for (int end = 0; end < 2; end++) {
                assertTrue(line[end * 3] == 0f || line[end * 3] == 2f, "x stretched by two");
                assertTrue(line[end * 3 + 2] == 0f || line[end * 3 + 2] == 3f, "z stretched by three");
            }
        }
    }

    /** However its faces are wound, twice over, or with a face of no area along the diagonal, a quad is its square. */
    @Test
    void aMeshQuadWoundEitherWayIsFourEdges() {
        float[] corners = {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1, 0.5f, 0, 0.5f};
        int[][] windings = {{0, 1, 2, 0, 3, 2}, {0, 1, 2, 0, 2, 3, 0, 2, 1, 0, 3, 2}, {0, 1, 2, 0, 2, 3, 0, 4, 2}};
        for (int[] winding : windings) {
            EsShape mesh = EsShape.mesh(AssetRef.EMPTY);
            mesh.collisionMesh = CollisionMesh.of(corners, winding);
            List<float[]> lines = ShapeOutline.edges(mesh);
            assertEquals(4, lines.size(), winding.length / 3 + " faces");
            for (float[] line : lines) {
                assertEquals(
                        1f, Math.abs(line[3] - line[0]) + Math.abs(line[5] - line[2]), EPS, "a side, not the diagonal");
            }
        }
    }

    /** Two faces folded nearly onto each other — a blade — meet at an edge as sharp as any. */
    @Test
    void aBladesEdgeIsDrawn() {
        double fold = Math.toRadians(0.5);
        float[] corners = {0, 0, 0, 1, 0, 0, 0.5f, 0, 1, 0.5f, (float) Math.sin(fold), (float) Math.cos(fold)};
        EsShape mesh = EsShape.mesh(AssetRef.EMPTY);
        mesh.collisionMesh = CollisionMesh.of(corners, new int[] {0, 1, 2, 1, 0, 3});
        List<float[]> lines = ShapeOutline.edges(mesh);
        assertEquals(5, lines.size(), "both rims and the fold");
        assertTrue(
                lines.stream().anyMatch(line -> line[1] == 0 && line[4] == 0 && line[2] == 0 && line[5] == 0),
                "the fold, along x");
    }

    @Test
    void aCapsuleOfNegativeHalfHeightIsDrawnAtItsSize() {
        List<float[]> negative = ShapeOutline.edges(EsShape.capsule(0.5f, -2f));
        List<float[]> positive = ShapeOutline.edges(EsShape.capsule(0.5f, 2f));
        assertEquals(positive.size(), negative.size());
        for (int i = 0; i < positive.size(); i++) {
            assertArrayEquals(positive.get(i), negative.get(i), EPS);
        }
    }

    @Test
    void aMeshNotReadYetDrawsNothing() {
        assertEquals(0, ShapeOutline.edges(EsShape.mesh(AssetRef.EMPTY)).size());
    }

    /** A dense mesh keeps its sharpest edges and stops at the cap, rather than drawing a hundred thousand lines. */
    @Test
    void aDenseMeshKeepsOnlyItsSharpestEdges() {
        // a zigzag strip: every other crease sharp, the rest gentle, more of them than the cap
        int strips = ShapeOutline.MAX_MESH_EDGES;
        float[] positions = new float[(strips + 1) * 2 * 3];
        for (int k = 0; k <= strips; k++) {
            float height = k % 2 == 0 ? 0f : (k % 4 == 1 ? 1f : 0.01f);
            positions[k * 6] = k;
            positions[k * 6 + 1] = height;
            positions[k * 6 + 3] = k;
            positions[k * 6 + 4] = height;
            positions[k * 6 + 5] = 1f;
        }
        int[] indices = new int[strips * 6];
        for (int k = 0; k < strips; k++) {
            int a = k * 2, b = a + 1, c = a + 2, d = a + 3;
            indices[k * 6] = a;
            indices[k * 6 + 1] = b;
            indices[k * 6 + 2] = d;
            indices[k * 6 + 3] = a;
            indices[k * 6 + 4] = d;
            indices[k * 6 + 5] = c;
        }
        EsShape mesh = EsShape.mesh(AssetRef.EMPTY);
        mesh.collisionMesh = CollisionMesh.of(positions, indices);

        List<float[]> lines = ShapeOutline.edges(mesh);

        assertEquals(ShapeOutline.MAX_MESH_EDGES, lines.size());
    }

    /** How far a point is from the capsule's surface — zero on it. */
    private static float distanceToSurface(float[] line, int end, float radius, float halfHeight) {
        float x = line[end * 3];
        float y = line[end * 3 + 1];
        float z = line[end * 3 + 2];
        float clamped = Math.max(-halfHeight, Math.min(halfHeight, y));
        double distance = Math.sqrt(x * x + (y - clamped) * (y - clamped) + z * z);
        return (float) Math.abs(distance - radius);
    }

    private static float length(float[] line, int end) {
        float x = line[end * 3];
        float y = line[end * 3 + 1];
        float z = line[end * 3 + 2];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
