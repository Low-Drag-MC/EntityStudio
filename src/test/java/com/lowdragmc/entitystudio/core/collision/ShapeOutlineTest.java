package com.lowdragmc.entitystudio.core.collision;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void aBoxIsTwelveEdgesAndEveryCornerIsItsHalfExtents() {
        List<float[]> lines = ShapeOutline.edges(EsShape.box(1f, 2f, 3f));
        assertEquals(12, lines.size(), "a cube has twelve edges");
        for (float[] line : lines) {
            for (int end = 0; end < 2; end++) {
                assertEquals(1f, Math.abs(line[end * 3]), EPS);
                assertEquals(2f, Math.abs(line[end * 3 + 1]), EPS);
                assertEquals(3f, Math.abs(line[end * 3 + 2]), EPS);
            }
            // an edge joins two corners that differ in exactly one axis
            int differing = 0;
            for (int axis = 0; axis < 3; axis++) {
                if (Math.abs(line[axis] - line[axis + 3]) > EPS) {
                    differing++;
                }
            }
            assertEquals(1, differing, "an edge of a box runs along one axis");
        }
    }

    /** ⚠️ Every point of a sphere's outline is exactly a radius from the middle, on all three rings. */
    @Test
    void aSpheresRingsAllSitOnItsSurface() {
        List<float[]> lines = ShapeOutline.edges(EsShape.sphere(2.5f));
        assertEquals(3 * ShapeOutline.SEGMENTS, lines.size(), "three great circles");
        for (float[] line : lines) {
            assertEquals(2.5f, length(line, 0), 1e-3f);
            assertEquals(2.5f, length(line, 1), 1e-3f);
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
        int onTheRings = 0;
        for (float[] line : lines) {
            for (int end = 0; end < 2; end++) {
                float y = line[end * 3 + 1];
                highest = Math.max(highest, y);
                lowest = Math.min(lowest, y);
                // ⚠️ Anywhere on the capsule, not just the rings: this is the test that a point never
                // leaves the surface, which is what a wrong cap arc does
                assertTrue(distanceToSurface(line, end, radius, halfHeight) < 1e-3f,
                        "a point off the capsule's surface: " + line[end * 3] + ", " + y + ", "
                                + line[end * 3 + 2]);
                if (Math.abs(Math.abs(y) - halfHeight) < EPS) {
                    onTheRings++;
                }
            }
        }
        assertEquals(halfHeight + radius, highest, 1e-3f, "the cap stands a radius above the ring");
        assertEquals(-(halfHeight + radius), lowest, 1e-3f);
        assertTrue(onTheRings >= 2 * ShapeOutline.SEGMENTS,
                "both rings are drawn at the half height, not at the ends: " + onTheRings);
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
