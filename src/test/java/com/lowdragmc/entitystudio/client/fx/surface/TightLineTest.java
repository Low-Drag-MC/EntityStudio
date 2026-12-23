package com.lowdragmc.entitystudio.client.fx.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** What of a body is cut out, and the line drawn round or over that. */
class TightLineTest {

    private static final Vector3f X = new Vector3f(1, 0, 0);
    private static final Vector3f Y = new Vector3f(0, 1, 0);
    private static final Vector3f Z = new Vector3f(0, 0, 1);

    /** The twelve edges of a box. */
    private static void box(Cut cut, float x0, float y0, float z0, float x1, float y1, float z1) {
        float[][] c = {
            {x0, y0, z0},
            {x1, y0, z0},
            {x1, y1, z0},
            {x0, y1, z0},
            {x0, y0, z1},
            {x1, y0, z1},
            {x1, y1, z1},
            {x0, y1, z1}
        };
        int[] ends = {0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7};
        for (int i = 0; i < ends.length; i += 2) {
            float[] a = c[ends[i]];
            float[] b = c[ends[i + 1]];
            cut.edge(a[0], a[1], a[2], b[0], b[1], b[2]);
        }
    }

    @Test
    void aCutHoldsWhatIsBetweenItsPlanesAlsoOfAnEdgeThatGoesRightThrough() {
        Cut cut = new Cut().begin(Z, 4, 5, X, Y);
        box(cut, -1, 0, 0, 1, 2, 10);
        assertTrue(cut.size() > 0);
        assertEquals(-1f, cut.furthest(false).x, 1e-5f);
        assertEquals(1f, cut.furthest(true).x, 1e-5f);
        cut.begin(Z, 11, 12, X, Y);
        box(cut, -1, 0, 0, 1, 2, 10);
        assertEquals(0, cut.size());
        assertFalse(Float.isFinite(cut.furthest(true).x));
    }

    @Test
    void aCutWithinLimitsKeepsThePartOfAWingThatCrossesThem() {
        Cut cut = new Cut().begin(Z, -1, 1, X, Y).within(-1, 1);
        cut.edge(-8, 4, 0, 8, 4, 0);
        assertEquals(2, cut.size());
        for (int i = 0; i < cut.size(); i++) {
            assertEquals(1f, Math.abs(cut.across(i)), 1e-5f);
            assertEquals(4f, cut.along(i), 1e-5f);
        }
        assertEquals(-8f, cut.furthest(false).x, 1e-5f);
        assertEquals(8f, cut.furthest(true).x, 1e-5f);
    }

    @Test
    void whatIsNowhereIsLeftOut() {
        Cut cut = new Cut().begin(Z, -1, 1, X, Y);
        cut.edge(0, 0, Float.NaN, 1, 1, 0);
        cut.edge(0, 0, Float.POSITIVE_INFINITY, 1, 1, 0);
        assertEquals(0, cut.size());
    }

    @Test
    void aLineRoundABoxIsAsLongAsTheWayRoundItAndPutsItsMiddleInItsMiddle() {
        Cut cut = new Cut().begin(Y, 0, 1, X, Z);
        box(cut, 1, 0, 1, 3, 2, 2);
        TightLine line = new TightLine().take(cut);
        line.round(0f, 0f, 1f);
        assertEquals(6f, line.length(), 1e-4f);
        assertEquals(2f, line.middle().x, 1e-4f);
        assertEquals(1.5f, line.middle().y, 1e-4f);
        // it starts where it was told to face
        Vector2f start = line.at(0f, new Vector2f());
        assertEquals(2f, start.x, 1e-4f);
        assertEquals(2f, start.y, 1e-4f);
        Vector2f behind = line.at(3f, new Vector2f());
        assertEquals(1f, behind.y, 1e-4f);
        assertEquals(line.at(6.5f, new Vector2f()).x, line.at(0.5f, new Vector2f()).x, 1e-4f);
    }

    @Test
    void aLineOverABoxGoesUpOneSideAndDownTheOther() {
        Cut cut = new Cut().begin(Z, -1, 1, X, Y);
        box(cut, -1, 1, 0, 1, 3, 0);
        TightLine line = new TightLine().take(cut);
        line.over(0f, -2f, 0f, 2f, 0f);
        assertEquals(-2f, line.x(0), 1e-5f);
        assertEquals(2f, line.x(line.size() - 1), 1e-5f);
        float top = 0f;
        for (int i = 1; i < line.size(); i++) {
            assertTrue(line.x(i) >= line.x(i - 1) - 1e-4f);
            top = Math.max(top, line.y(i));
        }
        assertEquals(3f, top, 1e-4f);
        assertEquals(2 * Math.sqrt(10) + 2, line.length(), 0.05f);
    }

    @Test
    void aLineOverNothingIsStraight() {
        TightLine line = new TightLine().take(new Cut().begin(Z, -1, 1, X, Y));
        assertTrue(line.isEmpty());
        line.over(0.1f, 0f, 0f, 4f, 3f);
        assertEquals(5f, line.length(), 1e-5f);
        line.round(0.1f, 0f, 1f);
        assertEquals(0f, line.length());
        assertEquals(new Vector2f(), line.at(1f, new Vector2f(7f)));
    }
}
