package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A control's value as the numbers a timeline keys (doc 70 §13.13): how many, what each is, set and added. */
class RigControlChannelsTest {

    private static final float EPS = 1e-4f;
    private static final float NAN = Float.NaN;
    private static final EulerRotationOrder XYZ = EulerRotationOrder.XYZ;

    @Test
    void eachKindHasAsManyChannelsAsItHasNumbers() {
        assertEquals(1, RigControlChannels.count(RigControlType.BOOL));
        assertEquals(1, RigControlChannels.count(RigControlType.SCALE_FLOAT));
        assertEquals(2, RigControlChannels.count(RigControlType.VECTOR2D));
        assertEquals(3, RigControlChannels.count(RigControlType.ROTATOR));
        assertEquals(6, RigControlChannels.count(RigControlType.TRANSFORM_NO_SCALE));
        assertEquals(9, RigControlChannels.count(RigControlType.EULER_TRANSFORM));
        for (RigControlType type : RigControlType.values()) {
            assertEquals(true, RigControlChannels.count(type) <= RigControlChannels.MAX, type.name());
        }
    }

    @Test
    void aTransformsChannelsAreItsLocationRotationAndScale() {
        assertEquals(RigControlChannels.Part.LOCATION, RigControlChannels.part(RigControlType.TRANSFORM, 2));
        assertEquals(RigControlChannels.Part.ROTATION, RigControlChannels.part(RigControlType.TRANSFORM, 3));
        assertEquals(RigControlChannels.Part.SCALE, RigControlChannels.part(RigControlType.EULER_TRANSFORM, 8));
        assertEquals(RigControlChannels.Part.ROTATION, RigControlChannels.part(RigControlType.ROTATOR, 0));
        assertEquals(1f, RigControlChannels.identity(RigControlType.SCALE, 1));
        assertEquals(1f, RigControlChannels.identity(RigControlType.SCALE_FLOAT, 0));
        assertEquals(0f, RigControlChannels.identity(RigControlType.EULER_TRANSFORM, 4));
    }

    @Test
    void aChannelGivenAsNothingKeepsWhatTheValueHas() {
        RigControlValue value = new RigControlValue().setIdentity(RigControlType.POSITION);
        value.values[0] = 5f;
        RigControlChannels.set(value, RigControlType.POSITION, XYZ, new float[] {NAN, 2f, 3f});
        assertEquals(5f, value.values[0]);
        assertEquals(2f, value.values[1]);
        assertEquals(3f, value.values[2]);
    }

    @Test
    void aChannelThatIsNoFiniteNumberIsLeftAsItIs() {
        RigControlValue value = new RigControlValue().setIdentity(RigControlType.SCALE);
        RigControlChannels.set(
                value, RigControlType.SCALE, XYZ, new float[] {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 2f});
        assertEquals(1f, value.values[0]);
        assertEquals(1f, value.values[1]);
        assertEquals(2f, value.values[2]);
        RigControlChannels.add(value, RigControlType.SCALE, XYZ, new float[] {Float.POSITIVE_INFINITY, NAN, 2f});
        assertEquals(1f, value.values[0]);
        assertEquals(4f, value.values[2]);
    }

    @Test
    void aSwitchIsOnPastHalfAndAWholeNumberIsRounded() {
        RigControlValue flag = new RigControlValue().setIdentity(RigControlType.BOOL);
        RigControlChannels.set(flag, RigControlType.BOOL, XYZ, new float[] {0.7f});
        assertEquals(1f, flag.values[0]);
        RigControlChannels.set(flag, RigControlType.BOOL, XYZ, new float[] {0.2f});
        assertEquals(0f, flag.values[0]);
        RigControlValue count = new RigControlValue().setIdentity(RigControlType.INTEGER);
        RigControlChannels.set(count, RigControlType.INTEGER, XYZ, new float[] {2.6f});
        assertEquals(3f, count.values[0]);
        RigControlChannels.add(count, RigControlType.INTEGER, XYZ, new float[] {1.4f});
        assertEquals(4f, count.values[0]);
    }

    @Test
    void addingAddsPlacesAndTurnsAndMultipliesScales() {
        RigControlValue value = new RigControlValue().setIdentity(RigControlType.EULER_TRANSFORM);
        value.values[0] = 1f;
        value.values[5] = 30f;
        value.values[6] = 2f;
        RigControlChannels.add(
                value, RigControlType.EULER_TRANSFORM, XYZ, new float[] {0.5f, NAN, NAN, NAN, NAN, 15f, 3f, NAN, NAN});
        assertEquals(1.5f, value.values[0], EPS);
        assertEquals(45f, value.values[5], EPS);
        assertEquals(6f, value.values[6], EPS);
        assertEquals(1f, value.values[7], EPS, "a channel added nothing keeps its own");
    }

    @Test
    void aTransformsQuaternionFollowsItsAnglesBothWays() {
        RigControlValue value = new RigControlValue().setIdentity(RigControlType.TRANSFORM);
        value.rotation.set(new Quaternionf().rotationZ((float) Math.toRadians(40)));
        assertEquals(40f, RigControlChannels.get(value, RigControlType.TRANSFORM, XYZ, 5), 1e-3f);
        RigControlChannels.add(
                value, RigControlType.TRANSFORM, XYZ, new float[] {NAN, NAN, NAN, NAN, NAN, 20f, NAN, NAN, NAN});
        Vector3f turned = XYZ.fromQuaternion(value.rotation, new Vector3f());
        assertEquals(60f, turned.z, 1e-3f, "the quaternion is what a transform holds, and it moved");
        RigControlChannels.set(
                value, RigControlType.TRANSFORM, XYZ, new float[] {NAN, NAN, NAN, 10f, NAN, NAN, NAN, NAN, NAN});
        turned = XYZ.fromQuaternion(value.rotation, new Vector3f());
        assertEquals(10f, turned.x, 1e-3f);
        assertEquals(60f, turned.z, 1e-3f, "the angles not keyed are the ones it had");
    }
}
