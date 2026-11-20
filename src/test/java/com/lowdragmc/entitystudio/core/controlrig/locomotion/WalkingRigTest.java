package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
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
            bind.setTranslation(3 + i * 3, side * 0.4f, 0.3f, 0f);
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
        final Skeleton skeleton = skeleton();
        final ControlRig rig;
        final RigPoseMapping mapping = new RigPoseMapping();
        final LocalPose bind = new LocalPose(skeleton.jointCount());
        final LocalPose pose = new LocalPose(skeleton.jointCount());
        final ModelPose model = new ModelPose(skeleton.jointCount());
        final Trs stand = new Trs();
        final RigWorld world = RigWorld.flat(64f);

        Walk() {
            this(WalkingRig.definition(config()));
        }

        /** One instance of a definition that others may be instances of too. */
        Walk(com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition definition) {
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
        assertEquals(1, rig.context().messages().size());
        assertTrue(rig.context().messages().get(0).text().contains("hip_9"));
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
}
