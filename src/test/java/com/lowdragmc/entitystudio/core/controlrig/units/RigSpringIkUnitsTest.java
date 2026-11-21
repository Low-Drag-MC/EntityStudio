package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import java.util.List;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The spring solver, run as a rig's solve. Two rigs: an elbow of three bones, {@code a0} at the origin, {@code a1}
 * one along and one up, {@code a2} two along, whose one bone between the ends can be followed by hand; and a chain
 * of five, {@code s0} to {@code s4}, four long and bowed a little upwards, as a limb at rest is.
 */
class RigSpringIkUnitsTest {

    private static final Vector3fc UP = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc FORWARD = new Vector3f(0f, 0f, 1f);

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static RigElementKey bone(String name) {
        return RigElementKey.bone(name);
    }

    /** A rig that each frame puts the last bone of a chain somewhere and lets the springs fill in the rest. */
    private static ControlRig rig(
            String prefix,
            Vector3fc endAt,
            Vector3fc pole,
            boolean flip,
            boolean live,
            int iterations,
            boolean limit,
            RigElementKey start,
            RigElementKey end) {
        return new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var link = h.addBone("a0", null, null);
                    link = h.addBone("a1", link, move(1f, 1f, 0f));
                    h.addBone("a2", link, move(1f, -1f, 0f));
                    link = h.addBone("s0", null, null);
                    link = h.addBone("s1", link, move(1f, 0.3f, 0f));
                    link = h.addBone("s2", link, move(1f, 0.1f, 0f));
                    link = h.addBone("s3", link, move(1f, -0.1f, 0f));
                    h.addBone("s4", link, move(1f, -0.3f, 0f));
                    h.addBone("apart", null, move(0f, 9f, 0f));
                })
                .logic(() -> new RigLogic() {
                    private final RigSpringIkUnits.Springs state = new RigSpringIkUnits.Springs();

                    @Override
                    public void forwardsSolve(RigContext context) {
                        RigHierarchy h = context.hierarchy();
                        var last = h.findBone(prefix + (prefix.equals("a") ? "2" : "4"));
                        h.setGlobalTransform(last, move(endAt.x(), endAt.y(), endAt.z()), true);
                        RigSpringIkUnits.springIk(
                                start,
                                end,
                                256f,
                                64f,
                                0.5f,
                                64f,
                                0.5f,
                                0.4f,
                                pole,
                                flip,
                                RigVectorKind.DIRECTION,
                                RigElementKey.NONE,
                                new Vector3f(1f, 0f, 0f),
                                new Vector3f(0f, 1f, 0f),
                                live,
                                iterations,
                                limit,
                                true,
                                state,
                                context);
                    }
                })
                .build());
    }

    private static ControlRig chain(Vector3fc pole, boolean flip, boolean live, boolean limit) {
        return rig("s", new Vector3f(3.7f, 0f, 0f), pole, flip, live, 10, limit, bone("s0"), bone("s4"));
    }

    private static Vector3f at(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return new Vector3f(h.getGlobalTransform(h.findBone(bone), new Trs()).translation);
    }

    private static Vector3f facing(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return h.getGlobalTransform(h.findBone(bone), new Trs()).rotation.transform(new Vector3f(1f, 0f, 0f));
    }

    /** Which way the chain's second bone stands out from the line between the bones either side of it. */
    private static Vector3f bend(ControlRig rig) {
        return at(rig, "s1").sub(at(rig, "s0").add(at(rig, "s2")).mul(0.5f));
    }

    @Test
    void oneStepOfOneBoneBetweenTwoEndsIsWhatTheSpringsSay() {
        // the end brought half a unit nearer: the spring from the elbow to it, the square root of two long at
        // rest, is now the root of 1.25 long, and pushes the elbow away from the end with 256 times what it is
        // short by. One step of a sixtieth of a second from rest moves the elbow by that push times the step
        // squared; the other spring is as long as it wants to be and does nothing
        ControlRig rig = rig("a", new Vector3f(1.5f, 0f, 0f), UP, false, false, 1, false, bone("a0"), bone("a2"));
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(List.of(), rig.context().messages());
        double length = Math.sqrt(1.25);
        double push = (Math.sqrt(2.0) - length) * 256.0 / 3600.0;
        Vector3f elbow = at(rig, "a1");
        assertEquals(1.0 - 0.5 / length * push, elbow.x, 1e-5);
        assertEquals(1.0 + 1.0 / length * push, elbow.y, 1e-5);
        assertEquals(0f, elbow.z, 1e-6f);
        // the ends are where they were put, and each bone's x lies along it
        assertEquals(new Vector3f(), at(rig, "a0"));
        assertEquals(new Vector3f(1.5f, 0f, 0f), at(rig, "a2"));
        assertTrue(facing(rig, "a0").distance(new Vector3f(elbow).normalize()) < 1e-4f);
        assertTrue(
                facing(rig, "a1").distance(new Vector3f(1.5f, 0f, 0f).sub(elbow).normalize()) < 1e-4f);

        // more steps go further the same way, and the same input gives the same answer to the last digit
        ControlRig more = rig("a", new Vector3f(1.5f, 0f, 0f), UP, false, false, 10, false, bone("a0"), bone("a2"));
        more.evaluate();
        assertTrue(at(more, "a1").y > elbow.y + 0.05f, "ten steps on: " + at(more, "a1"));
        ControlRig again = rig("a", new Vector3f(1.5f, 0f, 0f), UP, false, false, 10, false, bone("a0"), bone("a2"));
        again.evaluate();
        assertEquals(at(more, "a1"), at(again, "a1"));

        // kept at its own length from the bone before, the elbow is the root of two from the start whatever the
        // springs did, and the end hangs the root of two from the elbow, towards where it was put
        ControlRig limited = rig("a", new Vector3f(1.5f, 0f, 0f), UP, false, false, 10, true, bone("a0"), bone("a2"));
        limited.evaluate();
        assertEquals(Math.sqrt(2.0), at(limited, "a1").length(), 1e-4);
        assertEquals(Math.sqrt(2.0), at(limited, "a2").distance(at(limited, "a1")), 1e-4);
    }

    @Test
    void theBonesAreKeptInThePlaneOfThePoleAndBendTowardsIt() {
        ControlRig rig = chain(UP, false, false, true);
        rig.evaluate();
        assertEquals(List.of(), rig.context().messages());
        for (int i = 1; i <= 4; i++) {
            assertEquals(0f, at(rig, "s" + i).z, 1e-4f, "s" + i + " stays in the plane");
            assertTrue(at(rig, "s" + i).isFinite());
        }
        assertTrue(bend(rig).y > 0.01f, "bent up: " + bend(rig));
        // no bone is stretched
        float[] lengths = {(float) Math.hypot(1.0, 0.3), (float) Math.hypot(1.0, 0.1)};
        assertEquals(lengths[0], at(rig, "s1").distance(at(rig, "s0")), 1e-3f);
        assertEquals(lengths[1], at(rig, "s2").distance(at(rig, "s1")), 1e-3f);
        assertEquals(lengths[1], at(rig, "s3").distance(at(rig, "s2")), 1e-3f);
        assertEquals(lengths[0], at(rig, "s4").distance(at(rig, "s3")), 1e-3f);

        // the pole forwards: the bend is swung round the line between the ends, out of the way it lay at rest
        rig = chain(FORWARD, false, false, true);
        rig.evaluate();
        assertTrue(bend(rig).z > 0.01f, "bent forwards: " + bend(rig));
        for (int i = 1; i <= 3; i++) {
            assertEquals(0f, at(rig, "s" + i).y, 1e-3f, "s" + i + " in the pole's plane");
        }
        // and flipped, away from the pole
        rig = chain(FORWARD, true, false, true);
        rig.evaluate();
        assertTrue(bend(rig).z < -0.01f, "bent backwards: " + bend(rig));
    }

    @Test
    void leftRunningTheBonesSwayAndSettle() {
        ControlRig rig = chain(UP, false, true, false);
        rig.setDeltaTime(1f / 60f);
        rig.evaluate();
        Vector3f first = at(rig, "s2");
        rig.setDeltaTime(1f / 60f);
        rig.evaluate();
        Vector3f second = at(rig, "s2");
        assertTrue(first.distance(second) > 1e-3f, "still moving a frame on: " + first + " then " + second);
        Vector3f before = second;
        for (int frame = 0; frame < 300; frame++) {
            before = at(rig, "s2");
            rig.setDeltaTime(1f / 60f);
            rig.evaluate();
            for (int i = 1; i <= 3; i++) {
                Vector3f here = at(rig, "s" + i);
                assertTrue(here.isFinite() && here.length() < 10f, "s" + i + " at " + here);
            }
        }
        assertTrue(at(rig, "s2").distance(before) < 1e-4f, "come to rest: " + before + " then " + at(rig, "s2"));
        // the ends are where they were put all along, and the bend is still the pole's way
        assertEquals(new Vector3f(3.7f, 0f, 0f), at(rig, "s4"));
        assertTrue(bend(rig).y > 0.01f, "bent up: " + bend(rig));
        // with no time passing nothing moves
        Vector3f rested = at(rig, "s2");
        rig.evaluate();
        assertTrue(at(rig, "s2").distance(rested) < 1e-5f);
    }

    @Test
    void aChainIsThreeBonesOrMoreOneUnderAnother() {
        Vector3f end = new Vector3f(3.7f, 0f, 0f);
        ControlRig rig = rig("s", end, UP, false, false, 10, true, bone("s3"), bone("s4"));
        rig.evaluate();
        assertEquals(new Vector3f(1f, 0.3f, 0f), at(rig, "s1"));
        ControlRig apart = rig("s", end, UP, false, false, 10, true, bone("apart"), bone("s4"));
        apart.evaluate();
        assertEquals(new Vector3f(1f, 0.3f, 0f), at(apart, "s1"));
        ControlRig missing = rig("s", end, UP, false, false, 10, true, bone("no such bone"), bone("s4"));
        missing.evaluate();
        assertEquals(
                List.of("Spring IK: a chain is three bones or more"),
                rig.context().messages().stream().map(RigContext.Message::text).toList());
        assertEquals(
                List.of("Spring IK: " + bone("s4") + " does not hang under Bone(apart)"),
                apart.context().messages().stream()
                        .map(RigContext.Message::text)
                        .toList());
        assertEquals(List.of(), missing.context().messages());
    }
}
