package com.lowdragmc.entitystudio.client.fx.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Where a chain's links are along it, and how they are turned. */
class RopeTest {

    private static Rope hung(Vector3f from, Vector3f to) {
        Rope rope = new Rope(false);
        rope.hang(from, to, 0f);
        return rope;
    }

    @Test
    void linksGoFromTheFirstEndToTheOtherWithTheirOwnUpAlongTheChain() {
        for (Vector3f to : new Vector3f[] {new Vector3f(3, 0, 0), new Vector3f(0, 3, 0), new Vector3f(1, -2, 2)}) {
            Rope rope = hung(new Vector3f(), to);
            int count = rope.count(0.5f);
            assertEquals(6, count);
            Vector3f point = new Vector3f();
            Quaternionf turn = new Quaternionf();
            float before = 0f;
            for (int i = 0; i < count; i++) {
                rope.link(i, count, Mth.HALF_PI, point, turn);
                assertEquals((i + 0.5f) * 0.5f, point.length(), 1e-3f);
                assertTrue(point.length() > before);
                before = point.length();
                assertEquals(1f, turn.transform(new Vector3f(0, 1, 0)).dot(new Vector3f(to).normalize()), 1e-3f);
            }
        }
    }

    @Test
    void eachLinkIsTurnedByItsTwistAgainstTheLast() {
        Rope rope = hung(new Vector3f(), new Vector3f(0, 3, 0));
        Vector3f point = new Vector3f();
        Vector3f first = new Quaternionf().transform(new Vector3f());
        Quaternionf turn = new Quaternionf();
        rope.link(0, 6, Mth.HALF_PI, point, turn);
        turn.transform(first.set(1, 0, 0));
        rope.link(1, 6, Mth.HALF_PI, point, turn);
        assertEquals(0f, first.dot(turn.transform(new Vector3f(1, 0, 0))), 1e-3f);
    }

    @Test
    void oneMoreOrLessLinkComesOnlyWhenItIsClearlyLongerOrShorter() {
        Rope rope = hung(new Vector3f(), new Vector3f(5, 0, 0));
        assertEquals(10, rope.count(0.5f));
        rope.hang(new Vector3f(), new Vector3f(5.6f, 0, 0), 0f);
        assertEquals(10, rope.count(0.5f));
        assertEquals(11, rope.fitting(0.5f), "one that is only looked at has as many as fit it best");
        rope.hang(new Vector3f(), new Vector3f(7f, 0, 0), 0f);
        assertEquals(14, rope.count(0.5f));
    }

    @Test
    void oneThatGrowsFromBothEndsMeetsInTheMiddle() {
        Rope rope = new Rope(true);
        rope.hang(new Vector3f(), new Vector3f(4, 0, 0), 0f);
        Vector3f point = new Vector3f();
        rope.link(0, 4, 0f, point, new Quaternionf());
        assertEquals(0.5f, point.x, 1e-4f);
        rope.link(1, 4, 0f, point, new Quaternionf());
        assertEquals(3.5f, point.x, 1e-4f);
        rope.link(3, 4, 0f, point, new Quaternionf());
        assertEquals(2.5f, point.x, 1e-4f);
    }

    @Test
    void anAngleIsTakenTheShortWayRound() {
        assertEquals(Mth.PI + 0.1f, BodyChains.nearest(-Mth.PI + 0.1f, Mth.PI - 0.1f), 1e-4f);
        assertEquals(0.2f, BodyChains.nearest(0.2f + 2 * Mth.TWO_PI, 0.1f), 1e-3f);
    }
}
