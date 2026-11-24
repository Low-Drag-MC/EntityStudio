package com.lowdragmc.entitystudio.gui.editor.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The arm's rig on its own: the hand where Reach says between rest and the target, and each segment turned to point
 * at the joint after it, which is what the blocks hung off the bones are drawn along.
 */
class RigArmExampleTest {

    private static ControlRig solved(Vector3f target, float reach) {
        ControlRig rig = new ControlRig(RigArmExample.definition());
        rig.context().setWorld(RigWorld.NONE);
        rig.constructIfRequired();
        RigHierarchy hierarchy = rig.hierarchy();
        Trs at = new Trs();
        at.translation.set(target);
        hierarchy.setGlobalTransform(hierarchy.findControl(RigArmExample.TARGET), at, true);
        rig.setControlFloat(RigArmExample.REACH, reach);
        rig.setDeltaTime(1f / 60f);
        rig.evaluate();
        return rig;
    }

    private static Vector3f at(ControlRig rig, String bone) {
        return rig.hierarchy().getGlobalTransform(rig.hierarchy().findBone(bone), new Trs()).translation;
    }

    /** How far off pointing at the next joint the bone's own up is, as one minus the cosine between them. */
    private static float misaligned(ControlRig rig, String bone, String next) {
        Trs global = rig.hierarchy().getGlobalTransform(rig.hierarchy().findBone(bone), new Trs());
        Vector3f up = global.rotation.transform(new Vector3f(0f, 1f, 0f));
        Vector3f toward = at(rig, next).sub(global.translation).normalize();
        return 1f - up.dot(toward);
    }

    @Test
    void reachingOutTheSegmentsPointAlongTheArmAndTheHandIsAtTheTarget() {
        Vector3f target = new Vector3f(1.4f, 1.3f, 0.6f);
        ControlRig rig = solved(target, 1f);
        assertEquals(0f, at(rig, "hand").distance(target), 1e-3f, "the hand at the target");
        assertEquals(0f, misaligned(rig, "upper", "lower"), 1e-4f, "the upper segment points at the elbow");
        assertEquals(0f, misaligned(rig, "lower", "hand"), 1e-4f, "the lower segment points at the hand");
        assertTrue(at(rig, "lower").y > at(rig, "upper").y, "the elbow up");
    }

    @Test
    void drawnBackTheArmStandsStraightUp() {
        ControlRig rig = solved(new Vector3f(1.4f, 1.3f, 0.6f), 0f);
        Vector3f shoulder = at(rig, "upper");
        assertEquals(0f, at(rig, "hand").x - shoulder.x, 1e-3f, "the hand over the shoulder");
        assertEquals(0f, at(rig, "hand").z - shoulder.z, 1e-3f, "and not out to the side");
        assertEquals(0f, misaligned(rig, "upper", "lower"), 1e-4f, "the upper segment points up the arm");
        assertEquals(0f, misaligned(rig, "lower", "hand"), 1e-4f, "and so does the lower");
    }
}
