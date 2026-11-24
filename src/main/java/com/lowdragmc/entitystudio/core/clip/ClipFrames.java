package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

/**
 * A clip read a frame at a time: the rate it is read at, each frame's time, and its pose there as authored. Shared by
 * what reads a clip into a timeline's keys and what bakes a timeline back into a clip, so that a frame of the one falls
 * on a frame of the other to the bit.
 */
public final class ClipFrames {

    private ClipFrames() {}

    /** 1 to 240 frames a second; 30 for one that is no rate. */
    public static float rate(float frameRate) {
        return Float.isFinite(frameRate) && frameRate > 0f ? Math.max(1f, Math.min(240f, frameRate)) : 30f;
    }

    /** How many frames {@code duration} seconds is read as: one every step from the start, the end always one. */
    public static int count(float duration, float frameRate) {
        float step = 1f / rate(frameRate);
        return Math.max(1, (int) Math.ceil(duration / step - 1e-4f)) + 1;
    }

    /** When frame {@code frame} of {@code duration} seconds is: a step a frame, the last one at the end. */
    public static float time(int frame, float duration, float frameRate) {
        float step = 1f / rate(frameRate);
        return Math.min(frame * step, duration);
    }

    /**
     * The clip's pose at {@code time} as authored, over the skeleton's rest pose: sampled within the clip (a looping
     * clip's end is its own last keys), the height and heading the import lifted off its root put back, whatever
     * {@link Clip#forceRootLock() lock} it has ignored. Not its travel: a clip played on the spot does not go anywhere.
     *
     * @implNote Unreal reads a sequence into a Control Rig section with its root lock ignored: the pose is taken with
     *     {@code FAnimPoseEvaluationOptions::bIncorporateRootMotionIntoPose} (default on), which sets the extract
     *     context's {@code bIgnoreRootLock} (AnimPose.cpp:669).
     */
    public static void authoredPose(
            Clip clip, ClipBinding binding, SampleCursors cursors, Skeleton skeleton, float time, LocalPose dest) {
        skeleton.copyBindPoseTo(dest);
        clip.sampleWithin(time, binding, dest, cursors);
        RootMotionTrack motion = clip.rootMotion();
        if (motion != null) {
            binding.addRootMotion(dest, motion, time);
        }
    }
}
