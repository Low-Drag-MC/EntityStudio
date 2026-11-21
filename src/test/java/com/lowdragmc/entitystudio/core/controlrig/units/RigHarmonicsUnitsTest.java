package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.List;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/** The wave node, run as a rig's solve: three bones side by side, swayed about y. */
class RigHarmonicsUnitsTest {

    private static final float QUARTER = (float) (Math.PI / 2);

    private static RigArray bones() {
        RigArray array = new RigArray(RigElementKey.TYPE);
        array.add(RigElementKey.bone("b0"));
        array.add(RigElementKey.bone("gone"));
        array.add(RigElementKey.bone("b1"));
        array.add(RigElementKey.bone("b2"));
        return array;
    }

    private static RigArray ratios() {
        RigArray array = new RigArray(RigType.FLOAT);
        array.addFloat(0f);
        array.addFloat(0f);
        array.addFloat(0.5f);
        array.addFloat(1f);
        return array;
    }

    /** A rig whose solve sways the three bones; the angle about y each is turned to, in degrees. */
    private static ControlRig waving(Vector3fc speed, Vector3fc frequency, Vector3fc offset, float least, float most) {
        return new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    for (int i = 0; i < 3; i++) {
                        h.addBone("b" + i, null, null);
                    }
                })
                .logic(() -> new RigLogic() {
                    private final RigHarmonicsUnits.Waves state = new RigHarmonicsUnits.Waves();

                    @Override
                    public void forwardsSolve(RigContext context) {
                        // a host puts the bones back each frame; here the solve does
                        context.hierarchy()
                                .resetPoseToInitial(
                                        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType.ALL);
                        RigHarmonicsUnits.harmonics(
                                bones(),
                                ratios(),
                                speed,
                                frequency,
                                new Vector3f(0f, 90f, 0f),
                                offset,
                                0f,
                                RigEasingType.LINEAR,
                                least,
                                most,
                                EulerRotationOrder.YZX,
                                state,
                                context);
                    }
                })
                .build());
    }

    private static float degrees(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        Vector3f x = h.getGlobalTransform(h.findBone(bone), new Trs()).rotation.transform(new Vector3f(1f, 0f, 0f));
        return (float) Math.toDegrees(Math.atan2(-x.z, x.x));
    }

    @Test
    void elementsSwayAsTheWaveSaysWhereTheySitInIt() {
        // the wave at its crest for all of them, and the strength of the sway going from none to all along them
        ControlRig rig = waving(new Vector3f(), new Vector3f(), new Vector3f(0f, QUARTER, 0f), 0f, 1f);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(0f, degrees(rig, "b0"), 1e-3f);
        assertEquals(45f, degrees(rig, "b1"), 1e-3f);
        assertEquals(90f, degrees(rig, "b2"), 1e-3f);
        assertEquals(
                List.of("Harmonics: the rig has no Bone(gone)"),
                rig.context().messages().stream().map(RigContext.Message::text).toList());

        // each further along the wave than the last: a quarter of a wave from the first to the last
        rig = waving(new Vector3f(), new Vector3f(0f, QUARTER, 0f), new Vector3f(), 1f, 1f);
        rig.evaluate();
        assertEquals(0f, degrees(rig, "b0"), 1e-3f);
        assertEquals((float) (90.0 * Math.sin(Math.PI / 4)), degrees(rig, "b1"), 1e-3f);
        assertEquals(90f, degrees(rig, "b2"), 1e-3f);
    }

    @Test
    void theWaveRunsOnWithTime() {
        ControlRig rig = waving(new Vector3f(0f, 2f, 0f), new Vector3f(), new Vector3f(), 1f, 1f);
        rig.setDeltaTime(0.25f);
        rig.evaluate();
        assertEquals(0f, degrees(rig, "b2"), 1e-3f, "the first frame is the start of the wave");
        rig.setDeltaTime(0.25f);
        rig.evaluate();
        assertEquals((float) (90.0 * Math.sin(0.5)), degrees(rig, "b2"), 1e-3f, "half a radian on");
        rig.setDeltaTime(0f);
        rig.evaluate();
        assertEquals((float) (90.0 * Math.sin(1.0)), degrees(rig, "b2"), 1e-3f, "and half a radian more");
        rig.evaluate();
        assertEquals((float) (90.0 * Math.sin(1.0)), degrees(rig, "b2"), 1e-3f, "with no time passing it stays");
    }
}
