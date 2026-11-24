package com.lowdragmc.entitystudio.runtime.controlrig;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * What a rig laid over a pose costs a frame (doc 70 §13.13), on a skeleton the size of the player model's: asserted as
 * allocation, the timing printed for the doc, as {@code AnimDynamicsCostTest} does and for its reason.
 */
class ControlRigLayerCostTest {

    private static final float NAN = Float.NaN;

    /** A body of {@code joints}: a spine of five and limbs of four hung off it, every bone a quarter block. */
    private static Skeleton body(int joints) {
        Joint[] made = new Joint[joints];
        LocalPose bind = new LocalPose(joints);
        for (int i = 0; i < joints; i++) {
            int parent = i == 0 ? -1 : i < 5 ? i - 1 : (i - 5) % 4 == 0 ? 3 : i - 1;
            made[i] = new Joint("bone" + i, parent);
            bind.setTranslation(i, 0f, i == 0 ? 0f : 0.25f, 0f);
        }
        return new Skeleton(made, bind);
    }

    private static ThreadMXBean threads() {
        return ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
    }

    private record Cost(long nanos, long bytes) {}

    private static Cost measure(Skeleton skeleton, ControlRigLayer layer, int keyed) {
        LocalPose animated = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(animated);
        LocalPose pose = new LocalPose(skeleton.jointCount());
        Trs toWorld = new Trs();
        float[] key = {NAN, NAN, NAN, 0f, 0f, 20f, NAN, NAN, NAN};
        Runnable frame = () -> {
            pose.copyFrom(animated);
            layer.frame(toWorld, RigWorld.NONE, 1f / 60f, 1f);
            for (int i = 0; i < keyed; i++) {
                layer.key(skeleton.joint(i).name(), key);
            }
            layer.apply(skeleton, pose);
        };
        for (int i = 0; i < 2000; i++) {
            frame.run();
        }
        ThreadMXBean threads = threads();
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            frame.run();
        }
        long bytes = threads.getThreadAllocatedBytes(id) - before;
        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) {
            frame.run();
        }
        return new Cost((System.nanoTime() - start) / 2000, bytes);
    }

    @Test
    void aRigLaidOverAPoseAllocatesNothingAFrame() {
        ThreadMXBean threads = threads();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Skeleton skeleton = body(25);
        Cost override = measure(
                skeleton,
                new ControlRigLayer(FkRig.definition(skeleton), skeleton, ControlRigLayer.Blend.OVERRIDE, 0),
                2);
        Cost additive = measure(
                skeleton,
                new ControlRigLayer(FkRig.definition(skeleton), skeleton, ControlRigLayer.Blend.ADDITIVE, 0),
                1);
        Cost absolute = measure(
                skeleton,
                new ControlRigLayer(FkRig.definition(skeleton), skeleton, ControlRigLayer.Blend.ABSOLUTE, 0),
                25);
        Skeleton big = body(53);
        Cost overrideBig =
                measure(big, new ControlRigLayer(FkRig.definition(big), big, ControlRigLayer.Blend.OVERRIDE, 0), 2);
        System.out.printf(
                "[control rig layer] FK over 25 bones: override (2 keyed) %d ns, additive (1 keyed) %d ns, absolute"
                        + " (25 keyed) %d ns; 53 bones override %d ns; bytes / 1000 frames: %d %d %d %d%n",
                override.nanos(),
                additive.nanos(),
                absolute.nanos(),
                overrideBig.nanos(),
                override.bytes(),
                additive.bytes(),
                absolute.bytes(),
                overrideBig.bytes());
        // a few hundred bytes over a thousand frames is measurement noise; an object a frame is tens of thousands
        for (Cost each : new Cost[] {override, additive, absolute, overrideBig}) {
            assertTrue(each.bytes() < 16_384, "a frame allocates: " + each.bytes() + " bytes over 1000 frames");
        }
    }
}
