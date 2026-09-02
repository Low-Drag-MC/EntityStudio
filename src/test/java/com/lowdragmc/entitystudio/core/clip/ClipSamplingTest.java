package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Clip-level sampling: binding by joint name, loop normalization, untouched channels keep bind pose. */
class ClipSamplingTest {
    private static final float EPS = 1e-5f;

    private static Skeleton twoJointSkeleton() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 0f, 1f, 0f);   // child sits 1 above root in bind pose
        return new Skeleton(new Joint[]{new Joint("Root", -1), new Joint("Child", 0)}, bind);
    }

    private static Track linearX(String joint, float from, float to) {
        return new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 2f}, new float[]{from, 0, 0, to, 0, 0});
    }

    @Test
    void samplesBoundTracksAndSkipsUnresolved() {
        Skeleton skeleton = twoJointSkeleton();
        Clip clip = new Clip("walk", 2f, false,
                new Track[]{linearX("Root", 0f, 2f), linearX("Ghost", 5f, 5f)},
                Clip.NO_NOTIFIES, null);
        ClipBinding binding = ClipBinding.bind(clip, skeleton);
        assertEquals(0, binding.jointOf(0));
        assertEquals(-1, binding.jointOf(1));
        assertEquals(List.of("Ghost"), binding.unresolvedJoints());

        LocalPose pose = new LocalPose(2);
        skeleton.copyBindPoseTo(pose);
        clip.sample(1f, binding, pose, new SampleCursors(clip));

        Vector3f v = new Vector3f();
        pose.getTranslation(0, v);
        assertEquals(1f, v.x, EPS);                       // sampled
        pose.getTranslation(1, v);
        assertEquals(1f, v.y, EPS);                       // untouched channel keeps bind pose
    }

    @Test
    void loopWrapsAndClampSaturates() {
        Skeleton skeleton = twoJointSkeleton();
        Track track = linearX("Root", 0f, 2f);

        Clip looping = new Clip("loop", 2f, true, new Track[]{track}, Clip.NO_NOTIFIES, null);
        LocalPose pose = new LocalPose(2);
        looping.sample(5f, ClipBinding.bind(looping, skeleton), pose, new SampleCursors(looping));
        Vector3f v = new Vector3f();
        pose.getTranslation(0, v);
        assertEquals(1f, v.x, EPS);                       // 5 mod 2 = 1 -> x = 1

        Clip clamped = new Clip("clamp", 2f, false, new Track[]{track}, Clip.NO_NOTIFIES, null);
        clamped.sample(5f, ClipBinding.bind(clamped, skeleton), pose, new SampleCursors(clamped));
        pose.getTranslation(0, v);
        assertEquals(2f, v.x, EPS);                       // saturates at duration -> x = 2

        looping.sample(-0.5f, ClipBinding.bind(looping, skeleton), pose, new SampleCursors(looping));
        pose.getTranslation(0, v);
        assertEquals(1.5f, v.x, EPS);                     // -0.5 wraps to 1.5 -> lerp alpha 0.75 -> x = 1.5
    }

    @Test
    void rootMotionDeltaHasNoSpikeAcrossLoopWrap() {
        // position moves linearly (0,0,0) -> (2,0,0) over 2s; rate = 1 unit/s everywhere
        Track pos = linearX("Root", 0f, 2f);
        RootMotionTrack rootMotion = new RootMotionTrack(pos, 2f);
        Vector3f delta = new Vector3f();
        rootMotion.deltaBetween(1.5f, 2.5f, true, delta);
        assertEquals(1f, delta.x, EPS);                   // continuous through the wrap
        assertEquals(0f, delta.y, EPS);

        rootMotion.deltaBetween(0f, 6f, true, delta);
        assertEquals(6f, delta.x, EPS);                   // three laps accumulate
    }
}
