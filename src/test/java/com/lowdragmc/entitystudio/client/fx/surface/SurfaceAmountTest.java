package com.lowdragmc.entitystudio.client.fx.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import org.junit.jupiter.api.Test;

/** Very many particles on bodies are brought down to as many as there may be, and stay there. */
class SurfaceAmountTest {

    /** Particles that live {@code life} ticks, {@code perTick} of them each tick at a share of 1, for {@code ticks}. */
    private static float[] run(float perTick, int life, int ticks, float share) {
        ArrayDeque<Float> born = new ArrayDeque<>();
        float[] alive = new float[ticks];
        for (int i = 0; i < ticks; i++) {
            float sum = 0;
            for (float each : born) {
                sum += each;
            }
            alive[i] = sum;
            share = SurfaceAmount.next(share, Math.round(sum));
            born.add(perTick * share);
            if (born.size() > life) {
                born.remove();
            }
        }
        return alive;
    }

    @Test
    void fewAreLeftAsTheyAre() {
        float[] alive = run(40, 20, 300, 1f);
        assertEquals(800f, alive[299], 1f);
    }

    @Test
    void manySettleAtTheMost() {
        for (int life : new int[] {5, 20, 60}) {
            float[] alive = run(12_000f / life, life, 1000, 1f);
            for (int i = 800; i < alive.length; i++) {
                assertEquals(SurfaceAmount.MANY, alive[i], SurfaceAmount.MANY * 0.05f, life + " ticks, at " + i);
            }
        }
    }

    @Test
    void theyComeBackOnceThereAreFew() {
        float share = 0.1f;
        for (int i = 0; i < 200; i++) {
            share = SurfaceAmount.next(share, Math.round(500 * share));
        }
        assertEquals(1f, share, 0.01f);
        assertTrue(share <= 1f);
    }
}
