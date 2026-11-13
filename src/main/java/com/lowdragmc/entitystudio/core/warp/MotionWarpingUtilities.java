package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * What a montage does, read off the asset — Unreal's {@code UMotionWarpingUtilities}: where its root motion takes a
 * body over a stretch of its time, and where its warp windows are. What gameplay code asks before it sets a warp
 * target: "where would this attack land", so the target can be looked for there.
 *
 * <p>The travel is the solver's own extraction ({@link MontageRootMotion#accumulate}), so the answer is where the
 * montage's move would take the body, piece by piece, as it plays.
 *
 * <p>The windows are the ones the solver applies, which is more than Unreal's utilities list: Unreal's
 * {@code GetMotionWarpingWindowsFromAnimation} reads the montage's own notifies only, and its solver reads the clips'
 * too only with {@code bSearchForWindowsInAnimsWithinMontages}; ours always reads both (doc 34 §4), so these do as well
 * — a window a script is told about is a window that will bend the travel.
 */
public final class MotionWarpingUtilities {

    private MotionWarpingUtilities() {}

    /**
     * The travel between two times of a montage — the translation of Unreal's {@code ExtractRootMotionFromAnimation}:
     * in the animation's own space where {@code startTime} has the root heading (forward −Z, up +Y, right +X), in
     * blocks as imported, the prefab's own scale not applied. Zero where the montage carries no root motion.
     *
     * <p>As Unreal's, a clip's Enable Root Motion is not asked: the travel is the clip's, whether or not this montage
     * plays it as root motion. A range that runs backwards reads the travel backwards, as
     * {@code FAnimTrack::GetRootMotionExtractionStepsForTrackRange} does.
     *
     * @param startTime from, track seconds
     * @param endTime   to, track seconds
     */
    public static Vector3f extractRootMotionFromAnimation(
            Montage montage, MontageRootMotion.SegmentClips clips, float startTime, float endTime, Vector3f dest) {
        float[] out = extract(montage, clips, startTime, endTime);
        return dest.set(out[0], out[1], out[2]);
    }

    /**
     * The turn between two times of a montage, degrees — the rotation of Unreal's {@code ExtractRootMotionFromAnimation},
     * about the up axis, the only axis a body here turns about: a turn about +Y, in the clip's own sense
     * ({@code RootMotionTrack.deltaYawBetween}).
     */
    public static float extractRootMotionYawFromAnimation(
            Montage montage, MontageRootMotion.SegmentClips clips, float startTime, float endTime) {
        return (float) Math.toDegrees(extract(montage, clips, startTime, endTime)[3]);
    }

    private static float[] extract(
            Montage montage, MontageRootMotion.SegmentClips clips, float startTime, float endTime) {
        float[] out = new float[4];
        if (endTime != startTime) {
            MontageRootMotion.accumulate(montage, clips, startTime, endTime, out, new Vector3f(), true);
        }
        return out;
    }

    /**
     * Every Motion Warping window on a montage — Unreal's {@code GetMotionWarpingWindowsFromAnimation}: the montage's
     * own and its first slot track's clips' (see the class javadoc), in track time, in the order the solver finds them
     * ({@link MotionWarping#scan}).
     */
    public static List<WarpWindow> getMotionWarpingWindowsFromAnimation(
            Montage montage, MontageRootMotion.SegmentClips clips) {
        return MotionWarping.scan(montage, clips);
    }

    /**
     * The windows that warp toward one target — Unreal's {@code GetMotionWarpingWindowsForWarpTargetFromAnimation}. A
     * window whose modifier takes no target (a root motion scale) is none of them, and no name asks for none, as
     * Unreal's {@code NAME_None} does — not for every window left unnamed.
     */
    public static List<WarpWindow> getMotionWarpingWindowsForWarpTargetFromAnimation(
            Montage montage, MontageRootMotion.SegmentClips clips, String warpTargetName) {
        List<WarpWindow> found = new ArrayList<>();
        if (warpTargetName == null || warpTargetName.isEmpty()) {
            return found;
        }
        for (WarpWindow window : MotionWarping.scan(montage, clips)) {
            if (window.modifier() instanceof WarpModifier warp && warp.warpTargetName.equals(warpTargetName)) {
                found.add(window);
            }
        }
        return found;
    }
}
