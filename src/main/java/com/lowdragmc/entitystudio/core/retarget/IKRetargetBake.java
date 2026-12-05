package com.lowdragmc.entitystudio.core.retarget;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;

/**
 * Offline animation retargeting baker (Unreal's IK Retargeter "Export Selected Animations"): samples a source
 * {@link Clip}, runs {@link IKRetargetSolver} at each frame, and produces a standalone {@link Clip} authored for the
 * target {@link Skeleton} with zero runtime retargeting cost.
 */
public final class IKRetargetBake {

    public static final float DEFAULT_SAMPLE_RATE = 30f;

    private IKRetargetBake() {}

    /**
     * Bakes {@code sourceClip} through {@code solver} at {@link #DEFAULT_SAMPLE_RATE} fps.
     */
    public static Clip bake(Clip sourceClip, IKRetargetSolver solver, String targetSkeletonRef) {
        return bake(sourceClip, solver, targetSkeletonRef, DEFAULT_SAMPLE_RATE);
    }

    /**
     * Bakes {@code sourceClip} through {@code solver} at {@code sampleRate} fps, preserving notifies, curves, sync
     * markers, loop/root-motion flags, and scaling any {@link RootMotionTrack} by {@link IKRetargetSolver#rootScale()}.
     */
    public static Clip bake(Clip sourceClip, IKRetargetSolver solver, String targetSkeletonRef, float sampleRate) {
        float fps = sampleRate > 1f ? sampleRate : DEFAULT_SAMPLE_RATE;
        float duration = sourceClip.duration();
        int frameCount = Math.max(2, (int) Math.ceil(duration * fps) + 1);
        float[] times = new float[frameCount];
        for (int f = 0; f < frameCount; f++) {
            times[f] = f == frameCount - 1 ? duration : (duration * f / (frameCount - 1));
        }

        Skeleton srcSkel = solver.sourceSkeleton();
        Skeleton tgtSkel = solver.targetSkeleton();
        ClipBinding srcBinding = ClipBinding.bind(sourceClip, srcSkel);
        SampleCursors cursors = new SampleCursors(sourceClip);
        LocalPose srcPose = new LocalPose(srcSkel.jointCount());
        LocalPose tgtPose = new LocalPose(tgtSkel.jointCount());

        int jointCount = tgtSkel.jointCount();
        float[][] transValues = new float[jointCount][frameCount * 3];
        float[][] rotValues = new float[jointCount][frameCount * 4];

        for (int f = 0; f < frameCount; f++) {
            srcSkel.copyBindPoseTo(srcPose);
            sourceClip.sampleWithin(times[f], srcBinding, srcPose, cursors);
            solver.retarget(srcPose, tgtPose);
            for (int j = 0; j < jointCount; j++) {
                transValues[j][f * 3] = tgtPose.tx(j);
                transValues[j][f * 3 + 1] = tgtPose.ty(j);
                transValues[j][f * 3 + 2] = tgtPose.tz(j);
                float[] rot = rotValues[j];
                int at = f * 4;
                rot[at] = tgtPose.rx(j);
                rot[at + 1] = tgtPose.ry(j);
                rot[at + 2] = tgtPose.rz(j);
                rot[at + 3] = tgtPose.rw(j);
                // onto the previous key's hemisphere, as Track requires: each frame is solved on its own and may
                // come out as -q, and a blend between q and -q passes through nothing
                if (f > 0
                        && rot[at] * rot[at - 4]
                                        + rot[at + 1] * rot[at - 3]
                                        + rot[at + 2] * rot[at - 2]
                                        + rot[at + 3] * rot[at - 1]
                                < 0f) {
                    for (int c = 0; c < 4; c++) {
                        rot[at + c] = -rot[at + c];
                    }
                }
            }
        }

        List<Track> tracks = new ArrayList<>(jointCount * 2);
        for (int j = 0; j < jointCount; j++) {
            String jointName = tgtSkel.joint(j).name();
            tracks.add(new Track(jointName, TrackPath.TRANSLATION, Interpolation.LINEAR, times, transValues[j]));
            tracks.add(new Track(jointName, TrackPath.ROTATION, Interpolation.LINEAR, times, rotValues[j]));
        }

        NotifyEvent[] notifies = new NotifyEvent[sourceClip.notifyCount()];
        for (int i = 0; i < notifies.length; i++) {
            notifies[i] = sourceClip.notify(i);
        }
        ClipCurve[] curves = new ClipCurve[sourceClip.curveCount()];
        for (int i = 0; i < curves.length; i++) {
            curves[i] = sourceClip.curve(i);
        }
        SyncMarker[] markers = new SyncMarker[sourceClip.syncMarkerCount()];
        for (int i = 0; i < markers.length; i++) {
            markers[i] = sourceClip.syncMarker(i);
        }

        RootMotionTrack scaledRoot = scaleRootMotion(sourceClip.rootMotion(), tgtSkel, solver.rootScale(), duration);
        return new Clip(
                        sourceClip.name(),
                        duration,
                        sourceClip.loop(),
                        tracks.toArray(Track[]::new),
                        notifies,
                        sourceClip.notifyTracks(),
                        curves,
                        markers,
                        scaledRoot)
                .withRootMotionEnabled(sourceClip.enableRootMotion())
                .withForceRootLock(sourceClip.forceRootLock())
                .withAdditive(sourceClip.additive())
                .withSkeletonRef(targetSkeletonRef);
    }

    private static RootMotionTrack scaleRootMotion(
            RootMotionTrack original, Skeleton targetSkeleton, float scale, float duration) {
        if (original == null) {
            return null;
        }
        String targetRootName =
                targetSkeleton.jointCount() > 0 ? targetSkeleton.joint(0).name() : original.jointName();
        Track pos = original.position();
        float[] posTimes = pos.copyTimes();
        float[] posVals = pos.copyValues();
        for (int i = 0; i < posVals.length; i++) {
            posVals[i] *= scale;
        }
        Track scaledPos = new Track(targetRootName, TrackPath.TRANSLATION, pos.interp(), posTimes, posVals);
        Track rot = original.rotation();
        Track copiedRot = rot == null
                ? null
                : new Track(targetRootName, TrackPath.ROTATION, rot.interp(), rot.copyTimes(), rot.copyValues());
        return new RootMotionTrack(scaledPos, copiedRot, duration);
    }
}
