package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** The arithmetic the batcher puts what blends in order with (doc 77 §8.15.2). */
class InstanceBatcherTest {

    @Test
    void recordsAreRearrangedInPlaceIntoAnyOrder() {
        Random random = new Random(7);
        for (int trial = 0; trial < 200; trial++) {
            int count = random.nextInt(40);
            int size = 1 + random.nextInt(9);
            float[] data = new float[count * size + 3];
            for (int i = 0; i < data.length; i++) {
                data[i] = i;
            }
            float[] before = data.clone();
            int[] order = new int[count];
            for (int i = 0; i < count; i++) {
                order[i] = i;
            }
            for (int i = count - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int t = order[i];
                order[i] = order[j];
                order[j] = t;
            }
            int[] wanted = order.clone();

            InstanceBatcher.moveInto(order, count, data, size);

            for (int k = 0; k < count; k++) {
                for (int f = 0; f < size; f++) {
                    assertEquals(before[wanted[k] * size + f], data[k * size + f], "record " + k);
                }
            }
            for (int i = count * size; i < data.length; i++) {
                assertEquals(before[i], data[i], "what lies past the records is left alone");
            }
        }
    }

    @Test
    void theEyesDistanceIsTheViewsAndAlongItWhenOrthographic() {
        Matrix4f view = new Matrix4f().lookAt(0, 0, 10, 0, 0, 0, 0, 1, 0);

        assertEquals(100f, InstanceBatcher.fromEye(view, false, 0, 0, 0), 1e-3f);
        assertEquals(
                InstanceBatcher.fromEye(view, false, 0, 0, 0) + 9f,
                InstanceBatcher.fromEye(view, false, 3, 0, 0),
                1e-3f,
                "off to the side is farther");
        assertEquals(10f, InstanceBatcher.fromEye(view, true, 0, 0, 0), 1e-4f);
        assertEquals(
                InstanceBatcher.fromEye(view, true, 0, 0, 0),
                InstanceBatcher.fromEye(view, true, 30, 0, 0),
                1e-4f,
                "looking from everywhere at once, off to the side is as far");
        assertTrue(InstanceBatcher.fromEye(view, true, 0, 0, -5) > InstanceBatcher.fromEye(view, true, 0, 0, 5));
    }
}
