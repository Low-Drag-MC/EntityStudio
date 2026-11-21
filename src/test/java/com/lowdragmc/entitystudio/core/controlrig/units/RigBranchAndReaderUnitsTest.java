package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The solver for several ends at once, and the node that reads a pose off a bone as a number, called as the
 * methods they are from inside a rig's solve. The rig: a spine of two bones up from a root, with two arms of two
 * bones each out to either side from the top of it; and a bone of its own under a holder, for reading.
 */
class RigBranchAndReaderUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey CHEST = RigElementKey.bone("chest");
    private static final RigElementKey HAND_L = RigElementKey.bone("hand_l");
    private static final RigElementKey HAND_R = RigElementKey.bone("hand_r");
    private static final RigElementKey HOLDER = RigElementKey.bone("holder");
    private static final RigElementKey DRIVER = RigElementKey.bone("driver");
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    /** Turns the regions from the frame's z to its x, which is the way the driver's axis points as it starts. */
    private static final Vector3fc ALONG_X = new Vector3f(0f, 90f, 0f);

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, null);
                    var spine = h.addBone("spine", root, move(0f, 1f, 0f));
                    var chest = h.addBone("chest", spine, move(0f, 1f, 0f));
                    var armL = h.addBone("arm_l", chest, move(1f, 0f, 0f));
                    h.addBone("hand_l", armL, move(1f, 0f, 0f));
                    var armR = h.addBone("arm_r", chest, move(-1f, 0f, 0f));
                    h.addBone("hand_r", armR, move(-1f, 0f, 0f));
                    var holder = h.addBone("holder", null, move(0f, 0f, 9f));
                    h.addBone("driver", holder, null);
                })
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        solve.accept(context);
                    }
                })
                .build());
        rig.evaluate();
        assertFalse(rig.hasFailed());
        return rig;
    }

    private static Vector3f at(RigContext context, String bone) {
        RigHierarchy h = context.hierarchy();
        return new Vector3f(h.getGlobalTransform(h.findBone(bone), new Trs()).translation);
    }

    private static RigArray keys(RigElementKey... keys) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (RigElementKey key : keys) {
            array.add(key);
        }
        return array;
    }

    private static RigArray places(Vector3f... places) {
        RigArray array = new RigArray(RigType.VECTOR3);
        for (Vector3f place : places) {
            array.add(place);
        }
        return array;
    }

    // ------------------------------------------------------------------------------------- several ends

    @Test
    void twoHandsReachTwoGoalsFromOneSpine() {
        ControlRig rig = solving(context -> {
            RigMultiFabrikUnits.Tree state = new RigMultiFabrikUnits.Tree();
            // both hands forward, further than the arms alone reach from where the chest is: the spine has to lean
            Vector3f left = new Vector3f(1f, 2.2f, 1.9f);
            Vector3f right = new Vector3f(-1f, 2.2f, 1.9f);
            RigMultiFabrikUnits.multiFabrik(
                    ROOT, keys(HAND_L, HAND_R), places(left, right), 0.001f, true, 60, state, context);
            assertTrue(at(context, "hand_l").distance(left) < 0.02f, "left hand at " + at(context, "hand_l"));
            assertTrue(at(context, "hand_r").distance(right) < 0.02f, "right hand at " + at(context, "hand_r"));
            // the root has not moved, and every bone is as long as it was
            assertEquals(new Vector3f(), at(context, "root"));
            assertEquals(1f, at(context, "spine").distance(at(context, "root")), 1e-3f);
            assertEquals(1f, at(context, "chest").distance(at(context, "spine")), 1e-3f);
            assertEquals(1f, at(context, "arm_l").distance(at(context, "chest")), 1e-3f);
            assertEquals(1f, at(context, "hand_l").distance(at(context, "arm_l")), 1e-3f);
            assertEquals(1f, at(context, "hand_r").distance(at(context, "arm_r")), 1e-3f);
            // pulled the same from both sides, the spine stays in the middle
            assertEquals(0f, at(context, "chest").x, 1e-3f);
            assertTrue(at(context, "chest").z > 0.05f, "the chest leans to the goals: " + at(context, "chest"));
        });
        assertEquals(List.of(), rig.context().messages());
    }

    @Test
    void anEndOnItsGoalAlreadyMovesNothingAndWhatIsNotUnderTheRootIsLeftOut() {
        ControlRig rig = solving(context -> {
            RigMultiFabrikUnits.Tree state = new RigMultiFabrikUnits.Tree();
            RigMultiFabrikUnits.multiFabrik(
                    ROOT,
                    keys(HAND_L, HAND_R, DRIVER),
                    places(new Vector3f(2f, 2f, 0f), new Vector3f(-2f, 2f, 0f), new Vector3f(5f, 5f, 5f)),
                    0.001f,
                    true,
                    8,
                    state,
                    context);
            assertTrue(at(context, "hand_l").distance(2f, 2f, 0f) < 1e-4f);
            assertTrue(at(context, "chest").distance(0f, 2f, 0f) < 1e-4f);
            assertEquals(new Vector3f(0f, 0f, 9f), at(context, "driver"));
            // out of reach from a root that stays put: the arm points at the goal as far as it goes
            RigMultiFabrikUnits.multiFabrik(
                    CHEST, keys(HAND_L), places(new Vector3f(9f, 2f, 0f)), 0.001f, true, 8, state, context);
            assertTrue(at(context, "hand_l").distance(2f, 2f, 0f) < 1e-3f, "straight out: " + at(context, "hand_l"));
            // one goal for two ends does nothing
            RigMultiFabrikUnits.multiFabrik(
                    ROOT, keys(HAND_L, HAND_R), places(new Vector3f()), 0.001f, true, 8, state, context);
            assertTrue(at(context, "hand_l").distance(2f, 2f, 0f) < 1e-3f);
        });
        assertEquals(
                List.of(
                        "Multi Effector FABRIK: " + DRIVER + " does not hang under " + ROOT,
                        "Multi Effector FABRIK: 1 locations for 2 effectors"),
                rig.context().messages().stream().map(RigContext.Message::text).toList());
    }

    // ---------------------------------------------------------------------------------------- reading

    private static float read(RigContext context, float falloffNegativeWidth, boolean flip, RigElementKey parent) {
        return RigPoseReaderUnits.sphericalPoseReader(
                DRIVER,
                X,
                ALONG_X,
                0.1f,
                1f,
                1f,
                1f,
                1f,
                0.2f,
                1f,
                falloffNegativeWidth,
                1f,
                1f,
                flip,
                false,
                parent,
                new RigPoseReaderUnits.Reader(),
                context);
    }

    private static void turn(RigContext context, String bone, float degreesAboutY) {
        RigHierarchy h = context.hierarchy();
        Trs local = h.getLocalTransform(h.findBone(bone), new Trs());
        local.rotation.rotationY((float) Math.toRadians(degreesAboutY));
        h.setLocalTransform(h.findBone(bone), local, true);
    }

    @Test
    void howNearlyABonePointsAWayIsReadAsANumber() {
        solving(context -> {
            // the region that gives one is a tenth of the sphere, eighteen degrees out; it falls to nothing by
            // thirty-six
            assertEquals(1f, read(context, 1f, false, RigElementKey.NONE));
            turn(context, "driver", 9f);
            assertEquals(1f, read(context, 1f, false, RigElementKey.NONE));
            turn(context, "driver", 27f);
            assertEquals(0.5f, read(context, 1f, false, RigElementKey.NONE), 1e-3f);
            turn(context, "driver", 31.5f);
            assertEquals(0.25f, read(context, 1f, false, RigElementKey.NONE), 1e-3f);
            turn(context, "driver", 45f);
            assertEquals(0f, read(context, 1f, false, RigElementKey.NONE));
            turn(context, "driver", 180f);
            assertEquals(0f, read(context, 1f, false, RigElementKey.NONE));

            // with no falloff on one side, the edge of the region is the end of it there and not on the other
            turn(context, "driver", -27f);
            float oneSide = read(context, 0f, false, RigElementKey.NONE);
            turn(context, "driver", 27f);
            float otherSide = read(context, 0f, false, RigElementKey.NONE);
            assertEquals(0.5f, Math.max(oneSide, otherSide), 1e-3f);
            assertEquals(0f, Math.min(oneSide, otherSide));
            // and flipped, the sides change places
            assertEquals(oneSide, read(context, 0f, true, RigElementKey.NONE), 1e-3f);
            turn(context, "driver", -27f);
            assertEquals(otherSide, read(context, 0f, true, RigElementKey.NONE), 1e-3f);
        });
        solving(context -> {
            // it is how the bone is turned from its parent that is read: the parent turning carries the regions
            turn(context, "holder", 70f);
            assertEquals(1f, read(context, 1f, false, RigElementKey.NONE));
            // fixed to something else, here the root that has not turned, the same pose is far outside them
            assertEquals(0f, read(context, 1f, false, ROOT));
            // a bone that is not there reads as nothing
            assertEquals(
                    0f,
                    RigPoseReaderUnits.sphericalPoseReader(
                            RigElementKey.bone("no such bone"),
                            X,
                            ALONG_X,
                            0.1f,
                            1f,
                            1f,
                            1f,
                            1f,
                            0.2f,
                            1f,
                            1f,
                            1f,
                            1f,
                            false,
                            false,
                            RigElementKey.NONE,
                            new RigPoseReaderUnits.Reader(),
                            context));
        });
    }
}
