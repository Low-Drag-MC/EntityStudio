package com.lowdragmc.entitystudio.core.animdynamics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * What a simulated chain costs per frame, asserted as allocation rather than time. A timing assertion on a shared
 * machine is a flake generator; allocation is decided by the code, the same on every run, and for this feature the
 * thing that actually goes wrong: one vector per body per substep is invisible in a profiler at one character and a
 * garbage collection every few seconds in a fight with thirty. So a thousand frames must allocate essentially
 * nothing, and the timing is printed, not checked.
 */
class AnimDynamicsCostTest {

    private static final int BONES = 6;
    private static final float BONE = 0.2f;

    /**
     * A frame of simulation allocates nothing: everything the step needs is a field (the bodies, the constraint pool,
     * the solver's {@code Scratch}), and the only allocation is the one-off {@code build}.
     */
    @Test
    void steppingAChainAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");

        Rig rig = new Rig();
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(rig.skeleton, rig.pose, "b0", "", true, settings, bodies()));
        AnimDynamicsColliders colliders = new AnimDynamicsColliders();
        Vector3f gravity = new Vector3f(0f, -9.8f, 0f);
        Vector3f spin = new Vector3f(0.4f, 1.2f, 0.1f);

        // warm up: the collider pool grows on first use, and HotSpot has to see the loop once
        for (int i = 0; i < 500; i++) {
            step(rig, chain, settings, colliders, gravity, spin);
        }

        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            step(rig, chain, settings, colliders, gravity, spin);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;

        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            step(rig, chain, settings, colliders, gravity, spin);
        }
        long each = (System.nanoTime() - start) / 1000;
        System.out.printf(
                "[anim dynamics] %d bones, 3 sphere limits: %d ns/frame, %d bytes/1000 frames%n",
                BONES, each, allocated);

        // Not zero: a few hundred bytes over a thousand frames is measurement noise; a few hundred thousand is a
        // vector in the substep loop.
        assertTrue(
                allocated < 64_000,
                "a thousand frames allocated " + allocated + " bytes, which is a vector in the loop");
    }

    /**
     * The whole frame the node runs, not just the solver, allocates nothing: the animated pose composed fresh, the
     * game-thread reading, a motion sample, the limit shapes placed on their bones, the step and the local write-back.
     * The solver test above is the arithmetic; this is the bill.
     */
    @Test
    void aWholeNodeFrameAllocatesNothing() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        wholeFrame(settings, "in the rig's own space");
    }

    /**
     * And in another simulation space, which transforms the whole pose every frame. The copy of the pose into the space
     * is a scratch allocated once and kept; built per frame it would cost a pose's worth of matrices every frame on
     * every chain that rides a bone. The linear spring is on here too.
     */
    @Test
    void aWholeNodeFrameInABonesSpaceAllocatesNothing() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.BoneRelative;
        settings.relativeSpaceBone = BoneName.of("root");
        settings.linearSpringConstant = 20f;
        wholeFrame(settings, "in a bone's space");
    }

    /**
     * And blown by the level's wind (Unreal's {@code bEnableWind}): every body asked about the wind where it hangs, the
     * push turned into the chain's space, a random gusting drawn per body — each frame, nothing allocated.
     */
    @Test
    void aWholeNodeFrameInTheWindAllocatesNothing() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        wind = (x, y, z, out) -> {
            out.begin();
            out.addDirectional(0f, 0f, 1f, 0.1f, 4f, 0.1f, 0.2f);
            out.addPoint(x - 1, y, z, 0.1f, 4f, 0.1f, 0.2f, 3f);
            out.finish();
        };
        wholeFrame(settings, "in the wind");
    }

    /**
     * And in World space on a rig walking three blocks a second thirteen million blocks out, measured from a whole block
     * near it as the blueprint hands it in, which keeps the chain's coordinates near it as it goes and every so often
     * moves their zero along: nothing allocated either.
     */
    @Test
    void aWholeNodeFrameInWorldSpaceOnAWalkingRigAllocatesNothing() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        walked = 13_372_983.5;
        walk = 0.05;
        wholeFrame(settings, "in World space, walking far out");
    }

    @Nullable
    private WindQuery wind;

    /** Where along x the rig is, and how far it goes each frame. */
    private double walked;

    private double walk;
    private final Vector3d anchor = new Vector3d();

    private void wholeFrame(AnimDynamicsSettings settings, String where) {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");

        Rig rig = new Rig();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        List<AnimPhysBodyDefinition> bodies = bodies();
        List<AnimPhysSphericalLimit> spheres = List.of(
                new AnimPhysSphericalLimit("root", 0.1f, -0.2f, 0f, 0.3f, false),
                new AnimPhysSphericalLimit("root", 0.3f, -0.4f, 0.05f, 0.2f, false),
                new AnimPhysSphericalLimit("root", -0.1f, -0.6f, 0f, 0.25f, false));
        List<AnimPhysPlanarLimit> planes = List.of(new AnimPhysPlanarLimit("root", 0f, -0.8f, 0f, 0f, 1f, 0f));
        Matrix4f rigToWorld = new Matrix4f();
        Matrix4f modelToActor = new Matrix4f();

        for (int i = 0; i < 500; i++) {
            frame(rig, sim, settings, bodies, spheres, planes, rigToWorld, modelToActor);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            frame(rig, sim, settings, bodies, spheres, planes, rigToWorld, modelToActor);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            frame(rig, sim, settings, bodies, spheres, planes, rigToWorld, modelToActor);
        }
        long each = (System.nanoTime() - start) / 1000;
        System.out.printf(
                "[anim dynamics] whole node frame %s, %d bones, 3 spheres, 1 plane: %d ns/frame, %d bytes/1000 frames%n",
                where, BONES, each, allocated);
        // under the smallest object a frame (16 bytes), above the few hundred bytes of noise
        assertTrue(
                allocated < 8_000, "a thousand frames allocated " + allocated + " bytes, which is an object a frame");
    }

    private void frame(
            Rig rig,
            AnimDynamicsSim sim,
            AnimDynamicsSettings settings,
            List<AnimPhysBodyDefinition> bodies,
            List<AnimPhysSphericalLimit> spheres,
            List<AnimPhysPlanarLimit> planes,
            Matrix4f rigToWorld,
            Matrix4f modelToActor) {
        // the animation, composed fresh every frame exactly as the node receives it
        rig.skeleton.copyBindPoseTo(rig.local);
        rig.pose.computeFrom(rig.skeleton, rig.local);
        walked += walk;
        anchor.set(Math.floor(walked), 0.0, 0.0);
        rigToWorld.m30((float) (walked - anchor.x));
        sim.measure(anchor, rigToWorld, modelToActor, 9.8f, settings, wind);
        // every frame here, which is the worst case
        sim.sampleMotion(anchor, rigToWorld, modelToActor, 1f / 20f, settings);
        sim.apply(1f / 60f, rig.skeleton, rig.pose, rig.local, "b0", "", settings, bodies, spheres, planes);
    }

    private void step(
            Rig rig,
            AnimDynamicsChain chain,
            AnimDynamicsSettings settings,
            AnimDynamicsColliders colliders,
            Vector3f gravity,
            Vector3f spin) {
        colliders.clear();
        colliders.addSphere(rig.sphereA, 0.3f, false);
        colliders.addSphere(rig.sphereB, 0.2f, false);
        colliders.addSphere(rig.sphereC, 0.25f, false);
        chain.step(1f / 60f, rig.pose, settings, gravity, rig.none, spin, rig.none, colliders);
        chain.writeInto(rig.skeleton, rig.pose, rig.local);
    }

    /**
     * Two rows: a prototype for the chain, and one body on an {@code Angular} range (its swing-twist split is the most
     * arithmetic any single constraint does) with a sliding axis. The two costliest constraint paths, both on the bill.
     */
    private static List<AnimPhysBodyDefinition> bodies() {
        AnimPhysBodyDefinition prototype = new AnimPhysBodyDefinition();
        prototype.boundBone = BoneName.of("b0");
        AnimPhysBodyDefinition ranged = new AnimPhysBodyDefinition();
        ranged.boundBone = BoneName.of("b2");
        ranged.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        ranged.angularLimitsMin.set(0f, -20f, -20f);
        ranged.angularLimitsMax.set(0f, 20f, 20f);
        ranged.linearYLimitType = AnimPhysLinearConstraintType.Free;
        return List.of(prototype, ranged);
    }

    /** A six-bone chain hanging off a root, which is a braid or a tail at the size people author. */
    private static final class Rig {
        final Skeleton skeleton;
        final LocalPose local;
        final ModelPose pose;
        final Vector3f none = new Vector3f();
        final Vector3f sphereA = new Vector3f(0.1f, -0.2f, 0f);
        final Vector3f sphereB = new Vector3f(0.3f, -0.4f, 0.05f);
        final Vector3f sphereC = new Vector3f(-0.1f, -0.6f, 0f);

        Rig() {
            Joint[] joints = new Joint[BONES + 1];
            joints[0] = new Joint("root", -1);
            for (int i = 0; i < BONES; i++) {
                joints[i + 1] = new Joint("b" + i, i);
            }
            LocalPose bind = new LocalPose(joints.length);
            bind.identity();
            for (int i = 2; i < joints.length; i++) {
                bind.setTranslation(i, BONE, 0f, 0f);
            }
            skeleton = new Skeleton(joints, bind);
            local = new LocalPose(joints.length);
            skeleton.copyBindPoseTo(local);
            pose = new ModelPose(joints.length);
            pose.computeFrom(skeleton, local);
        }
    }

    private static ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof ThreadMXBean sun ? sun : null;
    }
}
