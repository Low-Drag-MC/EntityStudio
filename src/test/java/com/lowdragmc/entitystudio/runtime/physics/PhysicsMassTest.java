package com.lowdragmc.entitystudio.runtime.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>A body's mass and inertia as UE 5.8 makes them</b> ({@code BodyUtils::ApplyMassPropertiesModifiers}). */
class PhysicsMassTest {

    @Test
    void aScaledBodyWeighsItsScaledShapesRaisedToThePowerAfterwards() {
        PhysicsBody body = new PhysicsBody("box");
        body.shapes.add(PhysicsShape.box(0.25f, 0.25f, 0.25f));
        // 0.125 m³ of water: 125 kg, to the 0.75 is 37.4 kg
        assertEquals(Math.pow(125, 0.75), body.mass(1, 0.75f), 0.01);
        // at twice the size, eight times the volume weighs 1000 kg first: 177.8 kg, not 37.4 · 8 = 299
        assertEquals(Math.pow(1000, 0.75), body.mass(1, 0.75f, 2), 0.05);
        body.overrideMass = true;
        body.massKg = 0;
        assertEquals(0.001f, body.mass(1, 0.75f, 2), 1e-9f, "an override no lighter than a gram, and no scale");
    }

    @Test
    void anInertiaScaleStretchesTheBodyItReadsTheInertiaAs() {
        // a 1 kg box 0.2 × 1 × 0.2: about its length it turns easily
        Matrix3f inertia =
                new Matrix3f().scaling(1 / 3f * (0.25f + 0.01f), 1 / 3f * (0.01f + 0.01f), 1 / 3f * (0.25f + 0.01f));
        PhysicsAssetInstance.scaleInertia(inertia, new Vector3f(1, 2, 1));
        // as the box 0.2 × 2 × 0.2 of the same mass: harder about the other two axes, its own unchanged
        assertEquals(1 / 3f * (1 + 0.01f), inertia.m00, 1e-6f);
        assertEquals(1 / 3f * (0.01f + 0.01f), inertia.m11, 1e-6f);
        assertEquals(1 / 3f * (1 + 0.01f), inertia.m22, 1e-6f);
    }
}
