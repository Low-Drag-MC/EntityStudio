package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.lang.ref.WeakReference;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The rig made from a skeleton (doc 70 §13.13): its controls, both its solves, and a clip read into its values. */
class FkRigTest {

    private static final float EPS = 1e-4f;

    /** root → spine → arm, the spine a block over the root and the arm a block over it, turned a quarter about Y. */
    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(1, 0f, 1f, 0f);
        bind.setTranslation(2, 0f, 1f, 0f);
        bind.setRotation(2, 0f, (float) Math.sin(Math.PI / 4), 0f, (float) Math.cos(Math.PI / 4));
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)}, bind);
    }

    private static ControlRig rig(Skeleton skeleton) {
        ControlRig rig = new ControlRig(FkRig.definition(skeleton));
        rig.bind(skeleton);
        rig.constructIfRequired();
        return rig;
    }

    @Test
    void oneRigIsMadeForEachSkeleton() {
        Skeleton skeleton = skeleton();
        assertSame(FkRig.definition(skeleton), FkRig.definition(skeleton));
    }

    /** The rig keeps its skeleton: a cache keeping the rig would keep every skeleton an FK rig was made for. */
    @Test
    void aSkeletonNothingUsesIsLetGoOfWithItsRig() throws InterruptedException {
        WeakReference<Skeleton> gone = madeAndDropped();
        for (int i = 0; i < 50 && gone.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(gone.get(), "the skeleton is still held");
    }

    private static WeakReference<Skeleton> madeAndDropped() {
        Skeleton skeleton = skeleton();
        assertNotNull(FkRig.definition(skeleton));
        return new WeakReference<>(skeleton);
    }

    @Test
    void eachBoneHasAControlNamedAfterItHungAsTheBonesAre() {
        RigHierarchy hierarchy = rig(skeleton()).hierarchy();
        RigControlElement spine = hierarchy.findControl("spine");
        assertNotNull(spine);
        assertEquals(RigControlType.EULER_TRANSFORM, spine.settings().controlType);
        assertSame(hierarchy.findControl("root"), hierarchy.activeParent(spine));
        assertSame(spine, hierarchy.activeParent(hierarchy.findControl("arm")));
        assertNull(hierarchy.activeParent(hierarchy.findControl("root")));
        RigControlValue arm = hierarchy.getControlValue(
                hierarchy.findControl("arm"), RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(1f, arm.values[1], EPS, "the bone's own place from its parent");
        assertEquals(90f, arm.values[4], 1e-2f, "and its turn, in degrees");
        assertEquals(1f, arm.values[6], EPS, "and its scale");
    }

    @Test
    void forwardsTheBonesAreTheControlsAndBackwardsTheControlsAreTheBones() {
        Skeleton skeleton = skeleton();
        ControlRig rig = rig(skeleton);
        RigPoseMapping mapping = new RigPoseMapping();
        mapping.rebuild(rig.hierarchy(), skeleton);

        LocalPose in = new LocalPose(3);
        skeleton.copyBindPoseTo(in);
        in.setTranslation(1, 0.25f, 1.5f, -0.5f);
        in.setRotation(1, (float) Math.sin(0.2), 0f, 0f, (float) Math.cos(0.2));
        in.setScale(2, 2f, 1f, 0.5f);
        mapping.input(in, true);
        rig.execute(RigEvents.BACKWARDS_SOLVE);
        RigControlValue spine = rig.hierarchy()
                .getControlValue(
                        rig.hierarchy().findControl("spine"), RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(0.25f, spine.values[0], EPS);
        assertEquals(1.5f, spine.values[1], EPS);
        assertEquals((float) Math.toDegrees(0.4), spine.values[3], 1e-2f);

        rig.evaluate();
        LocalPose out = new LocalPose(3);
        mapping.output(out);
        for (int joint = 0; joint < 3; joint++) {
            assertEquals(in.tx(joint), out.tx(joint), EPS);
            assertEquals(in.ty(joint), out.ty(joint), EPS);
            assertEquals(in.tz(joint), out.tz(joint), EPS);
            assertEquals(Math.abs(in.rw(joint)), Math.abs(out.rw(joint)), EPS);
            assertEquals(in.sx(joint), out.sx(joint), EPS);
            assertEquals(in.sz(joint), out.sz(joint), EPS);
        }
    }

    @Test
    void aClipIsReadFrameByFrameToItsEnd() {
        Skeleton skeleton = skeleton();
        Track lift = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 1f, 0f, 0f, 3f, 0f
        });
        Clip clip = new Clip("lift", 1f, false, new Track[] {lift}, Clip.NO_NOTIFIES, null);
        List<float[]> frames = FkRig.framesOf(clip, skeleton, 4f);
        assertEquals(5, frames.size(), "a frame each quarter second, the end one included");
        int spine = RigControlChannels.MAX;
        assertEquals(1f, frames.getFirst()[spine + 1], EPS);
        assertEquals(2f, frames.get(2)[spine + 1], EPS);
        assertEquals(3f, frames.getLast()[spine + 1], EPS);
        int arm = 2 * RigControlChannels.MAX;
        assertEquals(1f, frames.get(3)[arm + 1], EPS, "a bone the clip has no track for is in its bind pose");
        assertEquals(90f, frames.get(3)[arm + 4], 1e-2f);
    }

    /** Review M5: a clip whose root's height the import lifted has it put back, as a body playing it has. */
    @Test
    void theHeightTheImportLiftedOffTheRootIsReadBackIn() {
        Skeleton skeleton = skeleton();
        Track lifted =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0.5f, 0f
                });
        Clip clip = new Clip("hop", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(lifted, 1f));
        List<float[]> frames = FkRig.framesOf(clip, skeleton, 2f);
        assertEquals(0f, frames.getFirst()[1], EPS);
        assertEquals(0.25f, frames.get(1)[1], EPS, "halfway up");
        assertEquals(0.5f, frames.getLast()[1], EPS, "the root's rise, not where the import left it");
    }

    /**
     * Read as authored, for keys to be baked back: the rise put back though the clip is locked, and a looping clip's
     * end its own last keys rather than its start.
     */
    @Test
    void readAsAuthoredALockedClipRisesAndALoopEndsWhereItEnds() {
        Skeleton skeleton = skeleton();
        Track lifted =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0.5f, 0f
                });
        Track lift = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 1f, 0f, 0f, 3f, 0f
        });
        Clip clip = new Clip("hop", 1f, true, new Track[] {lift}, Clip.NO_NOTIFIES, new RootMotionTrack(lifted, 1f))
                .withForceRootLock(true);
        List<float[]> played = FkRig.framesOf(clip, skeleton, 2f);
        List<float[]> authored = FkRig.framesOf(clip, skeleton, 2f, true);
        assertEquals(0f, played.get(1)[1], EPS, "played, held at the first frame");
        assertEquals(0.25f, authored.get(1)[1], EPS, "as authored, risen");
        int spineY = RigControlChannels.MAX + 1;
        assertEquals(1f, played.getLast()[spineY], EPS, "played looping, the end is the start again");
        assertEquals(3f, authored.getLast()[spineY], EPS, "as authored, the end is the end");
    }

    /** A bone whose name a rig will not take as a control's: its control is named otherwise and still drives it. */
    @Test
    void aBoneWithANameARigCleansIsStillItsControls() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 0f, 1f, 0f);
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("root", -1), new Joint("arm:left (L)", 0)}, bind);
        String control = FkRig.controlName(skeleton, 1);
        assertNotEquals("arm:left (L)", control, "the rig cleaned it");
        ControlRig rig = rig(skeleton);
        RigControlValue value = rig.hierarchy()
                .getControlValue(
                        rig.hierarchy().findControl(control), RigControlValueType.CURRENT, new RigControlValue());
        value.values[0] = 2f;
        rig.setControlValue(rig.hierarchy().findControl(control), value, null);
        RigPoseMapping mapping = new RigPoseMapping();
        mapping.rebuild(rig.hierarchy(), skeleton);
        rig.evaluate();
        LocalPose out = new LocalPose(2);
        mapping.output(out);
        assertEquals(2f, out.tx(1), EPS, "the bone follows the control named otherwise");
    }

    @Test
    void aRateThatIsNoRateIsReadAsAnOrdinaryOne() {
        assertEquals(30f, FkRig.framesPerSecond(Float.NaN));
        assertEquals(30f, FkRig.framesPerSecond(0f));
        assertEquals(30f, FkRig.framesPerSecond(-12f));
        assertEquals(30f, FkRig.framesPerSecond(Float.POSITIVE_INFINITY));
        assertEquals(240f, FkRig.framesPerSecond(1e9f), "not a frame for every nanosecond");
        assertEquals(1f, FkRig.framesPerSecond(0.25f));
        Clip clip = new Clip("still", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        assertEquals(31, FkRig.framesOf(clip, skeleton(), Float.NaN).size());
    }

    @Test
    void aTurnPastHalfATurnGoesOnTurning() {
        Skeleton skeleton = skeleton();
        float[] times = {0f, 0.25f, 0.5f, 0.75f, 1f};
        float[] values = new float[times.length * 4];
        for (int i = 0; i < times.length; i++) {
            double half = Math.toRadians(70 * i) / 2;
            values[i * 4 + 2] = (float) Math.sin(half);
            values[i * 4 + 3] = (float) Math.cos(half);
        }
        Track turn = new Track("spine", TrackPath.ROTATION, Interpolation.LINEAR, times, values);
        Clip clip = new Clip("turn", 1f, false, new Track[] {turn}, Clip.NO_NOTIFIES, null);
        List<float[]> frames = FkRig.framesOf(clip, skeleton, 4f);
        int spineZ = RigControlChannels.MAX + 5;
        assertEquals(210f, frames.get(3)[spineZ], 0.05f);
        assertEquals(280f, frames.getLast()[spineZ], 0.05f, "not -80: wound on from the frame before");
    }
}
