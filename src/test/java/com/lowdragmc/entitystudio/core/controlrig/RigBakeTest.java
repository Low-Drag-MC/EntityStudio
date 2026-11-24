package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** A clip read into a rig's controls by its backwards solve (doc 70 §13.14), and the check that the rig gives it back. */
public class RigBakeTest {

    private static final int ARM = 1;
    private static final int HAND = 2;

    /** root → arm (turned a quarter about Z at rest) → hand half a block along it. */
    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(ARM, 0f, 1f, 0f);
        Quaternionf quarter = new Quaternionf().rotationZ((float) Math.toRadians(90));
        bind.setRotation(ARM, quarter.x, quarter.y, quarter.z, quarter.w);
        bind.setTranslation(HAND, 0f, 0.5f, 0f);
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("arm", 0), new Joint("hand", 1)}, bind);
    }

    /** The arm turned about Z from its rest by {@code bends} degrees, evenly over a second. */
    private static Clip bending(float... bends) {
        float[] times = new float[bends.length];
        float[] values = new float[bends.length * 4];
        for (int i = 0; i < bends.length; i++) {
            times[i] = i / (float) (bends.length - 1);
            Quaternionf turn = new Quaternionf().rotationZ((float) Math.toRadians(90 + bends[i]));
            values[i * 4] = turn.x;
            values[i * 4 + 1] = turn.y;
            values[i * 4 + 2] = turn.z;
            values[i * 4 + 3] = turn.w;
        }
        Track arm = new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, times, values);
        return new Clip("bend", 1f, false, new Track[] {arm}, Clip.NO_NOTIFIES, null);
    }

    /**
     * A rig with one number, Bend, that turns the arm about Z from its rest by that many degrees, and leaves every
     * other bone as the pose has it. Read back when {@code backwards}; otherwise its backwards solve does nothing,
     * which it does not say (a rig in Java says it has every event).
     */
    public static ControlRigDefinition bender(Skeleton skeleton, boolean backwards) {
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        int arm = skeleton.indexOf("arm");
        Quaternionf rest = new Quaternionf(bind.rx(arm), bind.ry(arm), bind.rz(arm), bind.rw(arm));
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "Bend", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(() -> new Bender(rest, backwards))
                .build();
    }

    private static final class Bender implements RigLogic {
        private final Quaternionf rest;
        private final boolean backwards;
        private final Trs local = new Trs();
        private final RigControlValue value = new RigControlValue();

        Bender(Quaternionf rest, boolean backwards) {
            this.rest = rest;
            this.backwards = backwards;
        }

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            RigBoneElement arm = hierarchy.findBone("arm");
            float bend = hierarchy
                    .getControlValue(hierarchy.findControl("Bend"), RigControlValueType.CURRENT, value)
                    .getFloat();
            hierarchy.getLocalTransform(arm, local);
            local.rotation.set(rest).rotateZ((float) Math.toRadians(bend));
            hierarchy.setLocalTransform(arm, local, true);
        }

        @Override
        public void backwardsSolve(RigContext context) {
            if (!backwards) {
                return;
            }
            RigHierarchy hierarchy = context.hierarchy();
            hierarchy.getLocalTransform(hierarchy.findBone("arm"), local);
            Quaternionf bent = new Quaternionf(rest).conjugate().mul(local.rotation);
            RigControlElement control = hierarchy.findControl("Bend");
            hierarchy.setControlValue(
                    control,
                    value.setFloat((float) Math.toDegrees(2.0 * Math.atan2(bent.z, bent.w))),
                    RigControlValueType.CURRENT);
        }
    }

    /** A rig that says it cannot read a pose back. */
    public static ControlRigDefinition oneWay() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "Bend", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(() -> new RigLogic() {
                    @Override
                    public boolean supports(String event) {
                        return !RigEvents.BACKWARDS_SOLVE.equals(event);
                    }
                })
                .build();
    }

    @Test
    void aRigThatSolvesBackwardsIsKeyedFromTheClipFrameByFrameAndGivesItBack() {
        Skeleton skeleton = skeleton();
        RigBake.Baked baked = RigBake.bake(bender(skeleton, true), bending(0f, 40f, 80f), skeleton, 4f);
        assertEquals(4f, baked.frameRate());
        assertEquals(1f, baked.duration());
        assertEquals(5, baked.times().length, "a frame each quarter second, the end one included");
        List<RigBake.Control> controls = baked.controls();
        assertEquals(1, controls.size());
        assertEquals("Bend", controls.getFirst().name());
        assertEquals(RigControlType.FLOAT, controls.getFirst().type());
        float[][] frames = controls.getFirst().frames();
        assertEquals(0f, frames[0][0], 1e-3f);
        assertEquals(20f, frames[1][0], 1e-3f);
        assertEquals(80f, frames[4][0], 1e-3f);
        assertTrue(
                baked.check().maxDegrees() < 1e-2f,
                "solved forwards, the clip again: " + baked.check().maxDegrees());
        assertTrue(baked.check().maxDistance() < 1e-5f);
    }

    @Test
    void aRigThatCannotSolveBackwardsIsRefused() {
        Skeleton skeleton = skeleton();
        assertFalse(RigBake.canBake(oneWay()));
        assertTrue(RigBake.canBake(bender(skeleton, true)));
        assertThrows(IllegalArgumentException.class, () -> RigBake.bake(oneWay(), bending(0f, 90f), skeleton, 30f));
    }

    /** One that says it can and does nothing keys the controls where the rig starts them: the check says how far off. */
    @Test
    void aRigThatSaysItSolvesBackwardsButDoesNotIsCaughtByTheCheck() {
        Skeleton skeleton = skeleton();
        RigBake.Baked baked = RigBake.bake(bender(skeleton, false), bending(0f, 80f, 160f), skeleton, 30f);
        assertEquals(0f, baked.controls().getFirst().frames()[30][0], "never read back");
        RigBake.Check check = baked.check();
        assertEquals(160f, check.degrees()[ARM], 0.05f, "the arm a whole bend off at the end");
        assertEquals(2 * 0.5f * (float) Math.sin(Math.toRadians(80)), check.distance()[HAND], 1e-3f);
        assertEquals(0f, check.distance()[ARM], 1e-5f, "turned, not moved");
        assertEquals(0f, check.degrees()[0], 1e-3f, "the root, which the rig does not drive, where the clip has it");
        assertEquals(HAND, check.worstJoint());
        assertEquals("hand", check.joints()[check.worstJoint()]);
    }

    /** Read through the FK rig, a clip's keys are the ones the FK rig reads it into itself, a turn past 180° wound on. */
    @Test
    void throughTheFkRigTheKeysAreTheFkRigsOwnReading() {
        Skeleton skeleton = skeleton();
        Clip clip = bending(0f, 70f, 140f, 210f, 280f);
        RigBake.Baked baked = RigBake.bake(FkRig.definition(skeleton), clip, skeleton, 8f);
        List<float[]> fk = FkRig.framesOf(clip, skeleton, 8f, true);
        assertEquals(fk.size(), baked.times().length);
        RigBake.Control arm = baked.controls().stream()
                .filter(control -> control.name().equals(FkRig.controlName(skeleton, ARM)))
                .findFirst()
                .orElseThrow();
        for (int frame = 0; frame < fk.size(); frame++) {
            for (int channel = 0; channel < RigControlChannels.MAX; channel++) {
                assertEquals(
                        fk.get(frame)[ARM * RigControlChannels.MAX + channel],
                        arm.frames()[frame][channel],
                        1e-3f,
                        "frame " + frame + " channel " + channel);
            }
        }
        assertEquals(90f + 280f, arm.frames()[fk.size() - 1][5], 0.05f, "wound on, not back to -10°");
    }

    /** Counts its backwards solves into its one control: the first frame is solved twice. */
    @Test
    void theFirstFrameIsSolvedTwice() {
        Skeleton skeleton = skeleton();
        ControlRigDefinition counting = ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "Count", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(() -> new RigLogic() {
                    private int solves;

                    @Override
                    public void backwardsSolve(RigContext context) {
                        RigHierarchy hierarchy = context.hierarchy();
                        hierarchy.setControlValue(
                                hierarchy.findControl("Count"),
                                new RigControlValue().setFloat(++solves),
                                RigControlValueType.CURRENT);
                    }
                })
                .build();
        float[][] frames = RigBake.bake(counting, bending(0f, 10f), skeleton, 2f)
                .controls()
                .getFirst()
                .frames();
        assertEquals(2f, frames[0][0]);
        assertEquals(3f, frames[1][0]);
    }
}
