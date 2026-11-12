package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * <b>The wireframe is the shape.</b>
 *
 * <p>Every drawing of a volume — the editor's gizmo, F3+B, an open attack window, a notify's shape
 * being placed — goes through {@link ShapeOutline}, so an outline that does not match the volume is a
 * picture of a lie in four places at once. And the failure is <i>quiet</i>: a capsule drawn a radius
 * too tall looks like a capsule, and the author sizes it against the model until the drawing agrees
 * with their eye and the runtime does not.
 *
 * <p>Asserted as geometry rather than as line counts wherever possible: a count would pass against
 * every wrong radius.
 */
class ShapeOutlineTest {

    private static final float EPS = 1e-4f;

    @Test
    void aBoxIsTwelveDistinctEdgesOverAllEightCorners() {
        List<float[]> lines = ShapeOutline.edges(EsShape.box(1f, 2f, 3f));
        assertEquals(12, lines.size(), "a cube has twelve edges");
        // ⚠️⚠️ Distinct edges and all eight corners, not merely "twelve lines that each look like an
        // edge". Review broke the earlier version on paper: duplicating one entry of the pair table and
        // dropping another kept the count at twelve and every corner at its half extents, so a box drawn
        // with one edge missing and one doubled was green.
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
     * ⚠️ Every point of a sphere's outline is exactly a radius from the middle — and the three rings are
     * in three <b>different</b> planes.
     *
     * <p>⚠️⚠️ The plane count is the half review broke on paper: make all three circles the same one and
     * the count is still {@code 3 × SEGMENTS} and every point is still exactly a radius out, so a sphere
     * drawn as one flat disc outline three times over was green. That is precisely the failure the
     * builder's own note names — "an author placing a sphere is judging where its edge is".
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
     * ⚠️⚠️ <b>A capsule's rings are at ±halfHeight and its caps stand on top of them.</b>
     *
     * <p>Which is what the field means to the runtime, and the thing every drawing of a capsule gets
     * wrong in the same direction: rings at {@code ±(halfHeight + radius)} draw a capsule shorter than
     * the one being swept, so an author shortens a volume that was already right.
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
                // ⚠️ Anywhere on the capsule, not just the rings: this is the test that a point never
                // leaves the surface, which is what a wrong cap arc does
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
        // ⚠️ Counted per end, not together: "at least two rings' worth of points at ±halfHeight" would
        // survive losing one ring entirely, since the other one plus the side lines and the caps' first
        // points make the total up on their own.
        assertTrue(
                onTopRing >= ShapeOutline.SEGMENTS,
                "the top ring is drawn at the half height: " + onTopRing + " points");
        assertTrue(onBottomRing >= ShapeOutline.SEGMENTS, "and the bottom one: " + onBottomRing + " points");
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
