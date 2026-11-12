package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * {@code UAnimMontage::ExtractRootMotionFromTrackRange} ({@code AnimMontage.cpp:953-965}): the
 * travel between two track positions, from the <b>first slot track only</b>, from the segments
 * whose clip offers its root motion.
 *
 * <p>One implementation for the two readers — the player, which accumulates it as the montage
 * advances on the game thread, and {@code MontageRootMotionMove}, which re-derives it inside the
 * movement solver from a position it computes itself. They must agree to the float, or the body
 * a mover carries and the mesh the graph draws drift apart over a montage.
 */
public final class MontageRootMotion {

    /**
     * The turn between a model's own space and its host's, in degrees. Minecraft's models face
     * −Z, so a body facing yaw is drawn at 180 − yaw, and a prefab authored facing the camera is
     * turned to match.
     *
     * <p>⚠️ <b>One number, three readers.</b> {@code PrefabInstance.MODEL_HALF_TURN} (a point in
     * host space), {@code ESMountRenderer.drawMounts} (the pose a mount is drawn at) and
     * {@code MontageRootMotionMove} (which way a clip's travel points in the world) all apply it;
     * if any one applied a different turn, a montage would carry the body one way while the mesh
     * lunged another — a defect no test of either half alone can see.
     */
    public static final float MODEL_HALF_TURN = 180f;

    /** The resolved clip of a segment on the first slot track, or null where it could not be. */
    public interface SegmentClips {
        @Nullable
        Clip clip(int segmentIndex);
    }

    private MontageRootMotion() {}

    /**
     * Adds the travel between {@code previousTrackPos} and {@code currentTrackPos} into
     * {@code out}: {@code [dx, dy, dz, dyaw]}, yaw in radians, the displacement in the root's heading
     * where {@code out} began — Unreal's extraction ({@link RootMotionTrack#localDeltaBetween}), each
     * piece turned by what the pieces before it in {@code out} turned, as
     * {@code FRootMotionMovementParams::Accumulate} composes them
     * ({@code InTransform * RootMotionTransform}, {@code AnimationAsset.h:744}). So a body moved by
     * it in its facing, and turned by it, retraces the root's path however much the clip turns.
     *
     * @return whether the first slot track has any segment that offers root motion at all — not
     *         whether this particular step crossed one
     */
    public static boolean accumulate(
            Montage montage,
            SegmentClips clips,
            float previousTrackPos,
            float currentTrackPos,
            float[] out,
            Vector3f scratch) {
        return accumulate(montage, clips, previousTrackPos, currentTrackPos, out, scratch, false);
    }

    /**
     * {@link #accumulate(Montage, SegmentClips, float, float, float[], Vector3f)}, optionally reading clips whose
     * <i>Enable Root Motion</i> is off as well — Unreal's {@code UMotionWarpingUtilities::ExtractRootMotionFromAnimation},
     * "identical to ExtractRootMotionFromTrackRange but ignoring bEnableRootMotion" ({@code MotionWarpingComponent.cpp:70-71}).
     *
     * <p>A range that runs backwards visits the segments last to first, as Unreal's
     * ({@code AnimCompositeBase.cpp:293-311}: "must extract root motion in right order sequentially").
     */
    public static boolean accumulate(
            Montage montage,
            SegmentClips clips,
            float previousTrackPos,
            float currentTrackPos,
            float[] out,
            Vector3f scratch,
            boolean ignoreEnableRootMotion) {
        if (montage.slotTrackCount() == 0) {
            return false;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        boolean backwards = previousTrackPos > currentTrackPos;
        boolean any = false;
        for (int n = 0; n < segments.size(); n++) {
            int i = backwards ? segments.size() - 1 - n : n;
            Clip clip = clips.clip(i);
            if (clip == null || !(ignoreEnableRootMotion || clip.enableRootMotion())) {
                continue;
            }
            // ⚠️ Offered with nothing to give still counts: the montage is a root-motion one, and its
            // travel over this piece is none — see MontageInstance, which decides it the same way
            any = true;
            RootMotionTrack track = clip.rootMotion();
            if (track == null) {
                continue;
            }
            MontagePlayer.forEachAnimPiece(segments.get(i), previousTrackPos, currentTrackPos, (from, to) -> {
                track.localDeltaBetween(from, to, false, scratch).rotateY(out[3]);
                out[0] += scratch.x;
                out[1] += scratch.y;
                out[2] += scratch.z;
                out[3] += track.deltaYawBetween(from, to, false);
            });
        }
        return any;
    }
}
