package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * {@link WalkingRig} end to end on a four-legged table of a skeleton: a pose in, the rig evaluated, a pose out, with
 * the rig carried along a floor. What is asserted is read off the pose that comes out, in the world.
 */
class WalkingRigTest {

    private static final float DT = 1f / 60f;
    /** x, z of each foot at rest; legs 0 and 1 are the front pair, 2 and 3 the back. */
    private static final float[][] FEET = {{-1f, -0.5f}, {1f, -0.5f}, {-1f, 0.5f}, {1f, 0.5f}};

    /** root, body, then per leg: hip (under body), shin (under hip), and a foot marker (under root). */
    private static Skeleton skeleton() {
        return skeleton(0.4f, 0.3f);
    }

    /** {@link #skeleton()} with each knee (the shin's start) at {@code out, up} from its hip. */
    private static Skeleton skeleton(float kneeOut, float kneeUp) {
        List<Joint> joints = new ArrayList<>();
        joints.add(new Joint("root", -1));
        joints.add(new Joint("body", 0));
        for (int i = 0; i < FEET.length; i++) {
            joints.add(new Joint("hip_" + i, 1));
            joints.add(new Joint("shin_" + i, 2 + i * 3));
            joints.add(new Joint("foot_" + i, 0));
        }
        LocalPose bind = new LocalPose(joints.size());
        bind.setTranslation(1, 0f, 1f, 0f);
        for (int i = 0; i < FEET.length; i++) {
            float side = Math.signum(FEET[i][0]);
            bind.setTranslation(2 + i * 3, side * 0.3f, 0f, FEET[i][1]);
            bind.setTranslation(3 + i * 3, side * kneeOut, kneeUp, 0f);
            bind.setTranslation(4 + i * 3, FEET[i][0], 0f, FEET[i][1]);
        }
        return new Skeleton(joints.toArray(new Joint[0]), bind);
    }

    private static WalkingRig.Config config() {
        WalkingRig.Config config = new WalkingRig.Config();
        config.pelvisBone = "body";
        for (int i = 0; i < FEET.length; i++) {
            config.legs.add(new WalkingRig.Leg("hip_" + i, "shin_" + i, "foot_" + i, i / 2));
        }
        // front pair, back pair half a stride behind: a trot, each foot with its diagonal
        config.footSetPhaseOffsets = new float[] {0f, 0.5f};
        config.settings.movement.minimumStepLength = 0.15f;
        config.settings.movement.speedMin = 0.8f;
        config.settings.movement.speedMax = 2f;
        config.settings.movement.acceleration = 4f;
        config.settings.stepping.stepHeight = 0.2f;
        return config;
    }

    private static final class Walk {
        final Skeleton skeleton;
        final ControlRig rig;
        final RigPoseMapping mapping = new RigPoseMapping();
        final LocalPose bind;
        final LocalPose pose;
        final ModelPose model;
        final Trs stand = new Trs();
        final RigWorld world = RigWorld.flat(64f);

        Walk() {
            this(WalkingRig.definition(config()));
        }

        /** One instance of a definition that others may be instances of too. */
        Walk(com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition definition) {
            this(definition, skeleton());
        }

        Walk(com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition definition, Skeleton skeleton) {
            this.skeleton = skeleton;
            bind = new LocalPose(skeleton.jointCount());
            pose = new LocalPose(skeleton.jointCount());
            model = new ModelPose(skeleton.jointCount());
            rig = new ControlRig(definition);
            skeleton.copyBindPoseTo(bind);
            stand.translation.set(0f, 64f, 0f);
            rig.bind(skeleton);
            rig.context().setWorld(world);
            rig.context().setToWorldTransform(stand);
            rig.constructIfRequired();
            mapping.rebuild(rig.hierarchy(), skeleton);
        }

        void frame() {
            rig.context().setToWorldTransform(stand);
            pose.copyFrom(bind);
            mapping.input(pose, true);
            rig.setDeltaTime(DT);
            rig.evaluate();
            mapping.output(pose);
        }

        /** Where the end of leg {@code i} is in the world, read off the pose that came out. */
        Vector3f footInWorld(int i) {
            RigHierarchy h = rig.hierarchy();
            RigTransformElement foot = h.findNull("shin_" + i + "_foot");
            Trs global = h.getGlobalTransform(foot, new Trs());
            return rig.context().toWorldPosition(new Vector3f(global.translation));
        }
    }

    /**
     * The rig's two input variables, set by whoever hosts it: one instance raised and stepping high, another of the
     * same definition left alone beside it, which is the point of each having settings of its own.
     */
    @Test
    void itsVariablesRaiseTheBodyAndTheStepsOfOneInstanceAndNoOther() {
        WalkingRig.Config config = config();
        var definition = WalkingRig.definition(config);
        Walk changed = new Walk(definition);
        Walk plain = new Walk(definition);
        var variables = changed.rig.variables();
        assertEquals(0.2f, variables.getFloat(variables.index(WalkingRig.STEP_HEIGHT)), 1e-6f, "the configured one");
        variables.setFloat(variables.index(WalkingRig.STEP_HEIGHT), 0.5f);
        variables.setFloat(variables.index(WalkingRig.BODY_HEIGHT), 0.3f);
        float highestChanged = 0f;
        float highestPlain = 0f;
        for (int frame = 0; frame < 400; frame++) {
            for (Walk w : new Walk[] {changed, plain}) {
                w.stand.translation.z -= 1.2f * DT;
                w.frame();
            }
            for (int i = 0; i < FEET.length; i++) {
                highestChanged =
                        Math.max(highestChanged, locomotor(changed).foot(i).heightOffset());
                highestPlain = Math.max(highestPlain, locomotor(plain).foot(i).heightOffset());
            }
        }
        // how high a step goes also grows with how fast the walk is, so the two are held against each other: the
        // same walk, with two and a half times the step height
        assertTrue(highestPlain > 0.02f && highestPlain <= 0.2f + 1e-3f, "as configured: " + highestPlain);
        assertEquals(2.5f, highestChanged / highestPlain, 0.25f, "steps as high as it was told to");
        assertEquals(0.2f, config.settings.stepping.stepHeight, 0f, "and what both were configured with is as it was");

        // the body rides that much higher, bob and all, over the same feet
        changed.model.computeFrom(changed.skeleton, changed.pose);
        plain.model.computeFrom(plain.skeleton, plain.pose);
        float difference = changed.model.matrix(1).m31() - plain.model.matrix(1).m31();
        assertEquals(0.3f, difference, 0.08f, "raised by its Body Height");
    }

    @Test
    void theRigFindsItsLegsAndStandsOnThem() {
        Walk w = new Walk();
        assertTrue(
                w.rig.context().messages().isEmpty(), () -> "" + w.rig.context().messages());
        for (int frame = 0; frame < 30; frame++) {
            w.frame();
        }
        for (int i = 0; i < FEET.length; i++) {
            Vector3f foot = w.footInWorld(i);
            assertEquals(FEET[i][0], foot.x, 0.02f);
            assertEquals(64f, foot.y, 0.02f);
            assertEquals(FEET[i][1], foot.z, 0.02f);
        }
        // nothing walked: the pose that comes out is the one that went in
        w.model.computeFrom(w.skeleton, w.pose);
        assertEquals(1f, w.model.matrix(1).m31(), 1e-3f, "the body is where the pose had it");
    }

    /**
     * The knee goes to the side the pole says, whichever way the pose handed in has it bent, and the foot is still
     * where it was put: FABRIK alone kept whatever bend the pose came in with, and folded through when that was the
     * wrong one.
     */
    @Test
    void aKneeBendsTheWayThePoleSaysWhicheverWayThePoseHasIt() {
        // a knee well below the line from hip to foot, the pole up; and the usual knee above it, the pole down
        float[][] cases = {{0.1f, -0.8f, 1f}, {0.4f, 0.3f, -1f}};
        for (float[] each : cases) {
            WalkingRig.Config config = config();
            config.kneePole.set(0f, each[2], 0f);
            Walk w = new Walk(WalkingRig.definition(config), skeleton(each[0], each[1]));
            for (int frame = 0; frame < 30; frame++) {
                w.frame();
            }
            RigHierarchy h = w.rig.hierarchy();
            for (int i = 0; i < FEET.length; i++) {
                Vector3f hip = h.getGlobalTransform(h.findBone("hip_" + i), new Trs()).translation;
                Vector3f knee = h.getGlobalTransform(h.findBone("shin_" + i), new Trs()).translation;
                Vector3f foot = h.getGlobalTransform(h.findNull("shin_" + i + "_foot"), new Trs()).translation;
                Vector3f along = new Vector3f(foot).sub(hip).normalize();
                Vector3f off = new Vector3f(knee).sub(hip);
                off.fma(-off.dot(along), along);
                assertTrue(
                        off.y * each[2] > 0.05f,
                        "leg " + i + " with the pole " + (each[2] > 0 ? "up" : "down") + ": knee " + off.y
                                + " off the line from hip to foot");
                assertEquals(FEET[i][0], w.footInWorld(i).x, 0.02f, "and its foot where it was put");
            }
        }
    }

    /**
     * A body turning on the spot over its feet, legs of three bones arched up as a spider's are: every leg stays
     * arched the way it was at rest, each joint bent the same way, frame after frame. The feet left behind by the turn
     * end up far round the hip from where the pose has them, and a leg bent from the pose's leg as it was folded into
     * a zigzag, a different one from frame to frame.
     */
    @Test
    void aBodyTurningOnTheSpotKeepsEveryLegArchedTheSameWay() {
        float[][] feet = {{-1.4f, -0.6f}, {1.4f, -0.6f}, {-1.4f, 0.6f}, {1.4f, 0.6f}};
        List<Joint> joints = new ArrayList<>();
        joints.add(new Joint("root", -1));
        joints.add(new Joint("body", 0));
        LocalPose bind = new LocalPose(2 + feet.length * 4);
        bind.setTranslation(1, 0f, 1f, 0f);
        WalkingRig.Config config = config();
        config.legs.clear();
        for (int i = 0; i < feet.length; i++) {
            float side = Math.signum(feet[i][0]);
            int hip = joints.size();
            joints.add(new Joint("hip_" + i, 1));
            joints.add(new Joint("knee_" + i, hip));
            joints.add(new Joint("ankle_" + i, hip + 1));
            joints.add(new Joint("foot_" + i, 0));
            bind.setTranslation(hip, side * 0.3f, 0f, feet[i][1]);
            bind.setTranslation(hip + 1, side * 0.4f, 0.3f, 0f);
            bind.setTranslation(hip + 2, side * 0.4f, -0.2f, 0f);
            bind.setTranslation(hip + 3, feet[i][0], 0f, feet[i][1]);
            config.legs.add(new WalkingRig.Leg("hip_" + i, "ankle_" + i, "foot_" + i, i / 2));
        }
        Walk w = new Walk(WalkingRig.definition(config), new Skeleton(joints.toArray(new Joint[0]), bind));
        RigHierarchy h = w.rig.hierarchy();
        String[][] legs = new String[feet.length][];
        for (int i = 0; i < feet.length; i++) {
            legs[i] = new String[] {"hip_" + i, "knee_" + i, "ankle_" + i};
        }
        String[] atRest = new String[feet.length];
        int lifted = 0;
        int bent = 0;
        for (int frame = 0; frame < 420; frame++) {
            if (frame >= 60) {
                w.stand.rotation.rotateY((float) Math.toRadians(180f * DT));
            }
            w.frame();
            for (int i = 0; i < feet.length; i++) {
                Vector3f[] at = new Vector3f[4];
                for (int k = 0; k < 3; k++) {
                    at[k] = new Vector3f(h.getGlobalTransform(h.findBone(legs[i][k]), new Trs()).translation);
                }
                at[3] = new Vector3f(h.getGlobalTransform(h.findNull("ankle_" + i + "_foot"), new Trs()).translation);
                Vector3f side = new Vector3f(at[3]).sub(at[0]).cross(0f, 1f, 0f);
                StringBuilder bends = new StringBuilder();
                for (int k = 1; k < 3; k++) {
                    Vector3f in = new Vector3f(at[k]).sub(at[k - 1]);
                    Vector3f out = new Vector3f(at[k + 1]).sub(at[k]);
                    bends.append(in.cross(out).dot(side) > 0f ? '+' : '-');
                }
                float length = at[0].distance(at[1]) + at[1].distance(at[2]) + at[2].distance(at[3]);
                if (frame < 60) {
                    atRest[i] = bends.toString();
                } else if (at[0].distance(at[3]) < 0.95f * length) {
                    // a leg stretched out straight, its foot left as far as it reaches, has no bend to speak of
                    bent++;
                    assertEquals(atRest[i], bends.toString(), "leg " + i + " at frame " + frame + ", bent each way");
                }
            }
            if (frame >= 60 && locomotor(w).foot(0).isInSwingPhase()) {
                lifted++;
            }
        }
        assertTrue(lifted > 20, "and the turn had its feet stepping: " + lifted + " frames with the first one lifted");
        assertTrue(bent > 1000, "and its legs bent while it turned: " + bent + " leg-frames");
    }

    /**
     * {@link #skeleton()}'s legs where they are, each bone turned in its bind pose so that one of its own axes runs along
     * it and twisted about that: {@code along} for the legs on the right, {@code leftAlong} for those on the left, as a
     * model whose sides were built mirrored has them.
     */
    private static Skeleton turnedLegs(Vector3f along, float twist, Vector3f leftAlong, float leftTwist) {
        Skeleton plain = skeleton();
        LocalPose bind = new LocalPose(plain.jointCount());
        plain.copyBindPoseTo(bind);
        for (int i = 0; i < FEET.length; i++) {
            boolean right = FEET[i][0] > 0f;
            Vector3f own = right ? along : leftAlong;
            float turn = right ? twist : leftTwist;
            int hip = 2 + i * 3;
            int shin = 3 + i * 3;
            // the hip's way to the knee, and the knee's to the foot, as the plain skeleton has them in the body's space
            Vector3f thigh = new Vector3f(bind.tx(shin), bind.ty(shin), bind.tz(shin));
            Vector3f hipAt = new Vector3f(bind.tx(hip), bind.ty(hip), bind.tz(hip)).add(0f, 1f, 0f);
            Vector3f footAt = new Vector3f(bind.tx(4 + i * 3), bind.ty(4 + i * 3), bind.tz(4 + i * 3));
            Vector3f calf = new Vector3f(footAt).sub(hipAt).sub(thigh);
            Quaternionf hipTurn = alongWith(own, thigh, turn);
            Quaternionf shinTurn = alongWith(own, calf, turn);
            bind.setRotation(hip, hipTurn.x, hipTurn.y, hipTurn.z, hipTurn.w);
            Quaternionf shinLocal = new Quaternionf(hipTurn).conjugate().mul(shinTurn);
            bind.setRotation(shin, shinLocal.x, shinLocal.y, shinLocal.z, shinLocal.w);
            Vector3f thighLocal = new Quaternionf(hipTurn).conjugate().transform(new Vector3f(thigh));
            bind.setTranslation(shin, thighLocal.x, thighLocal.y, thighLocal.z);
        }
        Joint[] joints = new Joint[plain.jointCount()];
        for (int j = 0; j < joints.length; j++) {
            joints[j] = plain.joint(j);
        }
        return new Skeleton(joints, bind);
    }

    /** A turn that puts {@code own} along {@code direction}, then twists by {@code twist} degrees about it. */
    private static Quaternionf alongWith(Vector3f own, Vector3f direction, float twist) {
        Vector3f to = new Vector3f(direction).normalize();
        return new Quaternionf()
                .rotationAxis((float) Math.toRadians(twist), to)
                .mul(new Quaternionf().rotationTo(new Vector3f(own).normalize(), to));
    }

    private static float degrees(Quaternionf a, Quaternionf b) {
        return (float) Math.toDegrees(2 * Math.acos(Math.min(1.0, Math.abs((double) a.dot(b)))));
    }

    private static float degrees(Vector3f a, Vector3f b) {
        return (float) Math.toDegrees(a.angle(b));
    }

    /**
     * However a model's leg bones are turned, the walk keeps each one turned about itself as the pose has it and
     * pointing at its next joint: standing where its pose stands, a leg comes out as it went in; walking, each bone's
     * next joint is where the bone's own geometry has it. Spring IK turns its bones to two axes the rig is given, which
     * on any skeleton but one whose bones run along those axes turned every hip, even at rest.
     */
    @Test
    void legBonesKeepTheirOwnTurnWhicheverWayTheirAxesRun() {
        Skeleton[] skeletons = {
            skeleton(),
            turnedLegs(new Vector3f(0f, -1f, 0f), 30f, new Vector3f(0f, -1f, 0f), 30f),
            turnedLegs(new Vector3f(0f, -1f, 0f), 25f, new Vector3f(0f, 1f, 0f), -40f),
            turnedLegs(new Vector3f(1f, 0f, 0f), 0f, new Vector3f(-1f, 0f, 0f), 0f)
        };
        String[] named = {"axes as the rig's", "-Y along every bone", "mirrored", "along X, mirrored"};
        for (int s = 0; s < skeletons.length; s++) {
            Walk w = new Walk(WalkingRig.definition(config()), skeletons[s]);
            for (int frame = 0; frame < 60; frame++) {
                w.frame();
            }
            for (int i = 0; i < FEET.length; i++) {
                for (int joint : new int[] {2 + i * 3, 3 + i * 3}) {
                    float turned = degrees(
                            new Quaternionf(w.bind.rx(joint), w.bind.ry(joint), w.bind.rz(joint), w.bind.rw(joint)),
                            new Quaternionf(w.pose.rx(joint), w.pose.ry(joint), w.pose.rz(joint), w.pose.rw(joint)));
                    assertTrue(
                            turned < 0.5f,
                            named[s] + ", standing: " + w.skeleton.joint(joint).name() + " turned " + turned + "°");
                }
            }
            float worst = 0f;
            for (int frame = 0; frame < 300; frame++) {
                w.stand.translation.z -= 1.2f * DT;
                w.frame();
                RigHierarchy h = w.rig.hierarchy();
                for (int i = 0; i < FEET.length; i++) {
                    int shin = 3 + i * 3;
                    // the knee where the thigh's own geometry has it, the foot where the shin's has it
                    worst = Math.max(
                            worst,
                            degrees(
                                    new Vector3f(w.bind.tx(shin), w.bind.ty(shin), w.bind.tz(shin)),
                                    new Vector3f(w.pose.tx(shin), w.pose.ty(shin), w.pose.tz(shin))));
                    RigTransformElement foot = h.findNull("shin_" + i + "_foot");
                    worst = Math.max(
                            worst,
                            degrees(
                                    h.getInitialLocalTransform(foot, new Trs()).translation,
                                    h.getLocalTransform(foot, new Trs()).translation));
                }
            }
            assertTrue(worst < 0.5f, named[s] + ", walking: a bone points " + worst + "° off its next joint");
        }
    }

    @Test
    void carriedAlongTheLegsStepAfterTheBodyWithoutSliding() {
        Walk w = new Walk();
        int feet = FEET.length;
        Vector3f[] plantedAt = new Vector3f[feet];
        boolean[] wasPlanted = new boolean[feet];
        int[] steps = new int[feet];
        float worstReach = 0f;
        for (int frame = 0; frame < 600; frame++) {
            w.stand.translation.z -= 1.2f * DT;
            w.frame();
            RigLocomotor locomotor = locomotor(w);
            for (int i = 0; i < feet; i++) {
                Vector3f foot = w.footInWorld(i);
                Vector3f wanted = locomotor.foot(i).currentWorld().translation;
                worstReach = Math.max(worstReach, foot.distance(wanted));
                if (locomotor.foot(i).isInSwingPhase()) {
                    if (wasPlanted[i]) {
                        steps[i]++;
                    }
                    wasPlanted[i] = false;
                } else {
                    if (wasPlanted[i]) {
                        assertEquals(0f, plantedAt[i].distance(foot), 0.03f, "a planted foot stays put in the world");
                    } else {
                        plantedAt[i] = new Vector3f(foot);
                    }
                    wasPlanted[i] = true;
                }
            }
        }
        assertTrue(worstReach < 0.03f, "the legs reach their feet: worst miss " + worstReach);
        for (int i = 0; i < feet; i++) {
            assertTrue(steps[i] >= 3, "leg " + i + " took " + steps[i] + " steps");
            Vector3f foot = w.footInWorld(i);
            assertTrue(
                    Math.abs(foot.z - (w.stand.translation.z + FEET[i][1])) < 1.2f,
                    "leg " + i + " kept up: its foot is at z " + foot.z + " under a body at " + w.stand.translation.z);
        }
        // the leg bones did not stretch to get there
        w.model.computeFrom(w.skeleton, w.pose);
        for (int i = 0; i < feet; i++) {
            Vector3f hip = w.model.matrix(2 + i * 3).getTranslation(new Vector3f());
            Vector3f shin = w.model.matrix(3 + i * 3).getTranslation(new Vector3f());
            assertEquals(0.5f, hip.distance(shin), 0.01f, "the thigh of leg " + i + " kept its length");
        }
    }

    @Test
    void aBodyMovedFarInOneFrameSetsItsFeetDownWhereItLands() {
        Walk w = new Walk();
        for (int frame = 0; frame < 10; frame++) {
            w.frame();
        }
        w.stand.translation.set(500f, 64f, -300f);
        w.frame();
        w.frame();
        for (int i = 0; i < FEET.length; i++) {
            Vector3f foot = w.footInWorld(i);
            assertEquals(500f + FEET[i][0], foot.x, 0.03f);
            assertEquals(-300f + FEET[i][1], foot.z, 0.03f);
        }
        assertTrue(locomotor(w).isFullyAtRest());
    }

    @Test
    void aLegWithAMissingBoneIsReportedAndTheRestWalk() {
        WalkingRig.Config config = config();
        config.legs.add(new WalkingRig.Leg("hip_9", "shin_9", "foot_9", 0));
        ControlRig rig = new ControlRig(WalkingRig.definition(config));
        rig.bind(skeleton());
        rig.context().setWorld(RigWorld.flat(0f));
        rig.evaluate();
        // what is wrong with the leg, and what comes of it
        List<String> said =
                rig.context().messages().stream().map(RigContext.Message::text).toList();
        assertEquals(2, said.size(), said.toString());
        assertTrue(said.get(0).contains("Bone(hip_9) is not in the rig"), said.toString());
        assertTrue(said.get(1).contains("hip_9") && said.get(1).contains("will not walk"), said.toString());
        assertFalse(rig.hasFailed());
        assertNotNull(rig.hierarchy().findNull("shin_0_foot"));
        assertNull(rig.hierarchy().findNull("shin_9_foot"));
    }

    @Test
    void aFrameOfWalkingAllocatesNothing() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        Walk w = new Walk();
        w.rig.context().draw().setEnabled(false);
        for (int frame = 0; frame < 2000; frame++) {
            w.stand.translation.z -= 1.2f * DT;
            w.frame();
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int frame = 0; frame < 2000; frame++) {
            w.stand.translation.z -= 1.2f * DT;
            w.frame();
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 8192, "allocated " + allocated + " bytes over 2000 frames");
    }

    private static RigLocomotor locomotor(Walk w) {
        return ((WalkingRig) w.rig.logic()).locomotor();
    }

    // ---------------------------------------------------------------------------------- the rig as a graph

    /**
     * The rig written as a graph does to every bone what the rig written in Java does, to the bit, frame after frame:
     * standing, walking, turning, with its variables changed as it goes, put down somewhere else, and through a
     * frame that takes no time. They are the same calls in the same order, one list made by a class and the other by
     * a compiled program; this is what says the program is that list.
     */
    @Test
    void theRigAsAGraphDoesWhatTheRigInJavaDoesToTheBit() {
        int steps = walkBoth(config(), 4, 900);
        assertTrue(steps > 200, "and it was walking while they were compared: " + steps + " feet-in-the-air frames");
    }

    /**
     * And where the character is not what the rig was told to expect: a leg whose foot marker is not there, one whose
     * last bone does not hang under its first, one with a bone missing, and no leg left at all. Each written version
     * leaves such a leg alone and walks on the rest, the same way.
     */
    @Test
    void theTwoAgreeAboutLegsThatAreNotAllThere() {
        WalkingRig.Config noMarker = config();
        noMarker.legs.set(1, new WalkingRig.Leg("hip_1", "shin_1", "no_such_marker", 0));
        assertTrue(walkBoth(noMarker, 3, 300) > 50);

        WalkingRig.Config notAChain = config();
        // the other leg's shin is under the other leg's hip
        notAChain.legs.set(2, new WalkingRig.Leg("hip_2", "shin_3", "foot_2", 1));
        assertTrue(walkBoth(notAChain, 3, 300) > 50);

        WalkingRig.Config noBone = config();
        noBone.legs.set(0, new WalkingRig.Leg("no_such_hip", "shin_0", "foot_0", 0));
        noBone.legs.add(new WalkingRig.Leg("hip_9", "shin_9", "foot_9", 1));
        assertTrue(walkBoth(noBone, 3, 300) > 50);

        WalkingRig.Config none = new WalkingRig.Config();
        none.pelvisBone = "body";
        none.legs.add(new WalkingRig.Leg("hip_9", "shin_9", "foot_9", 0));
        assertEquals(0, walkBoth(none, 0, 60), "with no leg to walk on neither touches anything");

        WalkingRig.Config noBody = config();
        noBody.pelvisBone = "";
        assertTrue(walkBoth(noBody, 4, 300) > 50);
    }

    /**
     * Walks the rig written in Java and the rig written as a graph side by side through the same frames, and has
     * every bone of the two the same at each.
     *
     * @param legs how many of the configured legs are all there
     * @return how many feet were in the air, over all the frames
     */
    private static int walkBoth(WalkingRig.Config config, int legs, int frames) {
        return walkBoth(config, WalkingRig.graphDefinition(config), legs, frames);
    }

    /**
     * Saved, and read back from what was saved, the rig as a graph is still the rig: it walks as the one in Java does
     * to the bit. So a file holds everything of a rig that its walking depends on.
     */
    @Test
    void theRigSavedAndReadBackStillDoesWhatTheRigInJavaDoes() {
        var saved = ControlRigCodec.write(WalkingRig.graphAsset(config()));
        int steps = walkBoth(config(), ControlRigCodec.read(saved), 4, 600);
        assertTrue(steps > 150, "and it was walking while they were compared: " + steps + " feet-in-the-air frames");
        // and what was read back saves as what was saved
        assertEquals(saved, ControlRigCodec.write(ControlRigCodec.readAsset(saved)));
    }

    private static int walkBoth(
            WalkingRig.Config config,
            com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition graphDefinition,
            int legs,
            int frames) {
        assertEquals(List.of(), graphDefinition.graphMessages(), "the graph compiled clean");
        Walk java = new Walk(WalkingRig.definition(config));
        Walk graph = new Walk(graphDefinition);
        assertTrue(graph.rig.logic() instanceof com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic);
        java.rig.context().draw().setEnabled(true);
        graph.rig.context().draw().setEnabled(true);
        int stepHeight = java.rig.variables().index(WalkingRig.STEP_HEIGHT);
        int bodyHeight = java.rig.variables().index(WalkingRig.BODY_HEIGHT);
        int steps = 0;
        for (int frame = 0; frame < frames; frame++) {
            for (Walk w : new Walk[] {java, graph}) {
                if (frame >= 30 && frame < 400) {
                    w.stand.translation.z -= 1.4f * DT;
                } else if (frame >= 400 && frame < 600) {
                    // turning as it goes, and faster than it can walk
                    w.stand.rotation.rotateY((float) Math.toRadians(0.6f));
                    w.stand.translation.x += 2.6f * DT;
                } else if (frame == 700) {
                    w.stand.translation.add(40f, 0f, -25f);
                }
                if (frame == 200) {
                    w.rig.variables().setFloat(stepHeight, 0.45f);
                    w.rig.variables().setFloat(bodyHeight, 0.2f);
                } else if (frame == 500) {
                    w.rig.variables().setFloat(stepHeight, -3f);
                    w.rig.variables().setFloat(bodyHeight, -0.1f);
                }
                w.rig.context().setToWorldTransform(w.stand);
                w.pose.copyFrom(w.bind);
                w.mapping.input(w.pose, true);
                w.rig.setDeltaTime(frame % 97 == 50 ? 0f : frame % 13 == 0 ? DT * 3f : DT);
                w.rig.evaluate();
                w.mapping.output(w.pose);
            }
            assertFalse(java.rig.hasFailed() || graph.rig.hasFailed(), "frame " + frame);
            for (int joint = 0; joint < java.skeleton.jointCount(); joint++) {
                String at = "frame " + frame + ", " + java.skeleton.joint(joint).name();
                assertTrue(java.pose.tx(joint) == graph.pose.tx(joint), at + " tx");
                assertTrue(java.pose.ty(joint) == graph.pose.ty(joint), at + " ty");
                assertTrue(java.pose.tz(joint) == graph.pose.tz(joint), at + " tz");
                assertTrue(java.pose.rx(joint) == graph.pose.rx(joint), at + " rx");
                assertTrue(java.pose.ry(joint) == graph.pose.ry(joint), at + " ry");
                assertTrue(java.pose.rz(joint) == graph.pose.rz(joint), at + " rz");
                assertTrue(java.pose.rw(joint) == graph.pose.rw(joint), at + " rw");
                assertTrue(java.pose.sx(joint) == graph.pose.sx(joint), at + " sx");
                assertTrue(java.pose.sy(joint) == graph.pose.sy(joint), at + " sy");
                assertTrue(java.pose.sz(joint) == graph.pose.sz(joint), at + " sz");
            }
            // and they drew as many marks for whoever is looking
            assertEquals(
                    java.rig.context().draw().instructionCount(),
                    graph.rig.context().draw().instructionCount(),
                    "frame " + frame);
            RigLocomotor walker = WalkingRig.walkOf(graph.rig).locomotor();
            RigLocomotor javaWalker = WalkingRig.walkOf(java.rig).locomotor();
            assertEquals(javaWalker.footCount(), walker.footCount(), "frame " + frame);
            for (int foot = 0; foot < walker.footCount(); foot++) {
                assertEquals(
                        javaWalker.foot(foot).isInSwingPhase(),
                        walker.foot(foot).isInSwingPhase(),
                        "frame " + frame + ", foot " + foot);
                steps += walker.foot(foot).isInSwingPhase() ? 1 : 0;
            }
        }
        assertEquals(legs, WalkingRig.walkOf(graph.rig).footCount());
        assertEquals(legs, ((WalkingRig) java.rig.logic()).legCount());
        if (legs == config.legs.size()) {
            assertEquals(List.of(), java.rig.context().messages());
            assertEquals(List.of(), graph.rig.context().messages());
        } else {
            // and both say which leg they left out, in the same words
            assertFalse(java.rig.context().messages().isEmpty());
            assertEquals(java.rig.context().messages(), graph.rig.context().messages());
        }
        return steps;
    }

    /** A frame of the rig as a graph allocates nothing, as a frame of it in Java does not. */
    @Test
    void aFrameOfTheGraphWalkingAllocatesNothing() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        Walk w = new Walk(WalkingRig.graphDefinition(config()));
        w.rig.context().draw().setEnabled(false);
        for (int frame = 0; frame < 2000; frame++) {
            w.stand.translation.z -= 1.2f * DT;
            w.frame();
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int frame = 0; frame < 2000; frame++) {
            w.stand.translation.z -= 1.2f * DT;
            w.frame();
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertFalse(w.rig.hasFailed());
        assertTrue(allocated < 8192, "allocated " + allocated + " bytes over 2000 frames");
    }

    /**
     * What the two cost, for the record: the same walk a frame, in Java and as a graph. The graph's instructions are
     * counted, so the time is also a time an instruction.
     */
    @Test
    void whatAFrameOfEachCosts() {
        Walk java = new Walk(WalkingRig.definition(config()));
        Walk graph = new Walk(WalkingRig.graphDefinition(config()));
        java.rig.context().draw().setEnabled(false);
        graph.rig.context().draw().setEnabled(false);
        var logic = (com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic) graph.rig.logic();
        com.lowdragmc.entitystudio.core.rigvm.RigVmDebug debug =
                new com.lowdragmc.entitystudio.core.rigvm.RigVmDebug(logic.program());
        logic.setDebug(debug);
        graph.stand.translation.z -= 1.2f * DT;
        graph.frame();
        logic.setDebug(null);
        long instructions = 0;
        for (long visits : debug.visits) {
            instructions += visits;
        }
        double[] nanos = new double[2];
        Walk[] walks = {java, graph};
        for (int round = 0; round < 6; round++) {
            for (int which = 0; which < 2; which++) {
                Walk w = walks[which];
                long started = System.nanoTime();
                for (int frame = 0; frame < 5000; frame++) {
                    w.stand.translation.z -= 1.2f * DT;
                    w.frame();
                }
                // the last rounds are the ones kept: the first warm both up
                nanos[which] = (System.nanoTime() - started) / 5000.0;
            }
        }
        System.out.printf(
                "[walking rig] a frame of four legs: %.0f ns in Java, %.0f ns as a graph of %d instructions "
                        + "(program of %d)%n",
                nanos[0], nanos[1], instructions, logic.program().instructionCount());
        assertTrue(instructions > 20);
    }
}
