package com.lowdragmc.entitystudio.runtime.ability;

import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link TargetData#facing}, the rotation an origin or end point is handed out with: its front, −Z, along the direction
 * (doc 84), so a prefab spawned with it faces down the line. No roll: its right stays level.
 */
class TargetDataFacingTest {

    @ParameterizedTest
    @CsvSource({"0, 0, -1", "1, 0, 0", "-3, 0, 0", "0, 0, 2", "1, 1, 1", "0, 5, 0", "0, -1, 0", "-2, -1, 3"})
    void itsFrontPointsAlongTheDirection(double x, double y, double z) {
        Vec3 direction = new Vec3(x, y, z);
        Quaternionf rotation = TargetData.facing(direction, new Quaternionf());
        Vector3f front = rotation.transform(new Vector3f(0f, 0f, -1f));
        Vec3 along = direction.normalize();
        assertTrue(
                front.distance((float) along.x, (float) along.y, (float) along.z) < 1e-5f,
                "front " + front + " for " + along);
        Vector3f right = rotation.transform(new Vector3f(1f, 0f, 0f));
        assertTrue(Math.abs(right.y) < 1e-5f, "no roll: the right is level, " + right);
    }

    @ParameterizedTest
    @CsvSource({"0, 0, 0", "1e-12, 0, 0"})
    void noDirectionIsNoTurn(double x, double y, double z) {
        assertTrue(TargetData.facing(new Vec3(x, y, z), new Quaternionf()).equals(new Quaternionf(), 0f));
    }
}
