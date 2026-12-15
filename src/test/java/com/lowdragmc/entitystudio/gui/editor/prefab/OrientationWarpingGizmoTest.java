package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The green arrow points where the node turned the lower body: for a positive angle, the body's right — the direction
 * {@code OrientationWarpingNodeTest} reads off the warped pose for the same angle.
 */
class OrientationWarpingGizmoTest {

    private static final float EPS = 1e-5f;

    @Test
    void thePositiveAngleArrowPointsToTheBodysRightLikeTheWarpedPose() {
        Vector3f rightInTheRig = Orientation.right(0f, 0f, 0f, new Vector3f())
                .rotateY((float) -Math.toRadians(MontageRootMotion.MODEL_HALF_TURN));
        Vector3f up = new Vector3f(0f, 1f, 0f);

        Vector3f right = OrientationWarpingGizmo.turned(new Vector3f(0f, 0f, -1f), 90f, up);
        assertEquals(rightInTheRig.x, right.x, EPS);
        assertEquals(rightInTheRig.y, right.y, EPS);
        assertEquals(rightInTheRig.z, right.z, EPS);

        Vector3f left = OrientationWarpingGizmo.turned(new Vector3f(0f, 0f, -1f), -90f, up);
        assertEquals(-rightInTheRig.x, left.x, EPS);
        assertEquals(-rightInTheRig.z, left.z, EPS);
    }
}
