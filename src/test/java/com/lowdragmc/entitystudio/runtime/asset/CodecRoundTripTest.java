package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * NBT round-trip tests. Uses net.minecraft NBT classes directly — they are self-contained
 * and need no game bootstrap, so this runs as plain JUnit (13's registry-dependent cases
 * go to GameTests instead).
 */
class CodecRoundTripTest {
    private static final float EPS = 1e-6f;

    @Test
    void skeletonRoundTrip() {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(1, 0f, 1.5f, 0f);
        bind.setRotation(2, 0f, 0.7071068f, 0f, 0.7071068f);
        bind.setScale(2, 2f, 2f, 2f);
        Skeleton skeleton = new Skeleton(new Joint[]{
                new Joint("Root", -1), new Joint("Spine", 0), new Joint("Head", 1)}, bind);

        CompoundTag tag = SkeletonCodec.write(skeleton);
        Skeleton back = SkeletonCodec.read(tag);

        assertEquals(3, back.jointCount());
        assertEquals(1, back.indexOf("Spine"));
        assertEquals(0, back.joint(1).parent());
        LocalPose bindBack = new LocalPose(3);
        back.copyBindPoseTo(bindBack);
        Vector3f v = new Vector3f();
        bindBack.getTranslation(1, v);
        assertEquals(1.5f, v.y, EPS);
        Quaternionf q = new Quaternionf();
        bindBack.getRotation(2, q);
        assertEquals(0.7071068f, q.y, EPS);
        bindBack.getScale(2, v);
        assertEquals(2f, v.x, EPS);
    }

    @Test
    void clipRoundTripPreservesSampling() {
        Track cubic = new Track("Root", TrackPath.TRANSLATION, Interpolation.CUBIC,
                new float[]{0f, 2f},
                new float[]{0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0.5f, 0, 0, 0, 0, 0});
        Track rot = new Track("Head", TrackPath.ROTATION, Interpolation.LINEAR,
                new float[]{0f, 1f},
                new float[]{0, 0, 0, 1, 0, 0, 0.7071068f, 0.7071068f});
        RootMotionTrack rootMotion = new RootMotionTrack(
                new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 2f}, new float[]{0, 0, 0, 2, 0, 0}), 2f);
        Clip clip = new Clip("walk", 2f, true,
                new Track[]{cubic, rot},
                new NotifyEvent[]{NotifyEvent.point(0.5f, "footstep").withArgs(args("foot", "left"))},
                rootMotion);

        Clip back = ClipCodec.read(ClipCodec.write(clip));

        assertEquals("walk", back.name());
        assertEquals(2f, back.duration(), EPS);
        assertEquals(true, back.loop());
        assertEquals(1, back.notifyCount());
        assertEquals("footstep", back.notify(0).name());
        assertEquals("left", back.notify(0).args().getString("foot"));
        assertNotNull(back.rootMotion());

        // sampling equivalence beats field-by-field comparison
        Skeleton skeleton = new Skeleton(new Joint[]{new Joint("Root", -1), new Joint("Head", 0)},
                new LocalPose(2));
        LocalPose expected = new LocalPose(2);
        LocalPose actual = new LocalPose(2);
        for (float t = 0f; t <= 2f; t += 0.1f) {
            clip.sample(t, ClipBinding.bind(clip, skeleton), expected, new SampleCursors(clip));
            back.sample(t, ClipBinding.bind(back, skeleton), actual, new SampleCursors(back));
            Vector3f ve = new Vector3f(), va = new Vector3f();
            expected.getTranslation(0, ve);
            actual.getTranslation(0, va);
            assertEquals(ve.x, va.x, EPS, "diverged at t=" + t);
            Quaternionf qe = new Quaternionf(), qa = new Quaternionf();
            expected.getRotation(1, qe);
            actual.getRotation(1, qa);
            assertEquals(qe.z, qa.z, EPS, "rotation diverged at t=" + t);
        }

        Vector3f delta = new Vector3f();
        back.rootMotion().deltaBetween(1.5f, 2.5f, true, delta);
        assertEquals(1f, delta.x, 1e-5f);
    }

    /** And a compound written the new way is not mistaken for one. */
    @Test
    void aNotifyArgumentCompoundRoundTripsWhole() {
        CompoundTag args = new CompoundTag();
        args.putString("surface", "stone");
        args.putFloat("volume", 0.8f);
        Clip clip = new Clip("modern", 1f, false,
                new Track[]{new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{0, 0, 0, 1, 0, 0})},
                new NotifyEvent[]{NotifyEvent.point(0.5f, "footstep").withArgs(args)}, null);

        Clip back = ClipCodec.read(ClipCodec.write(clip));

        assertEquals("stone", back.notify(0).args().getString("surface"));
        assertEquals(0.8f, back.notify(0).args().getFloat("volume"), 1e-6f);
    }

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

    @Test
    void theRootMotionSwitchSurvivesTheFileAndIsAbsentWhenOff() {
        Clip off = new Clip("c", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        assertFalse(ClipCodec.write(off).contains("enableRootMotion"));
        assertFalse(ClipCodec.read(ClipCodec.write(off)).enableRootMotion());
        Clip on = off.withRootMotionEnabled(true);
        assertTrue(ClipCodec.read(ClipCodec.write(on)).enableRootMotion());
    }
}
