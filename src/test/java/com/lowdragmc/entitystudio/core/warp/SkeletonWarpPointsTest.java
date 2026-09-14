package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link SkeletonWarpPoints}: the root from the travel curve, a bone from the pose, and the one relative to the other. */
class SkeletonWarpPointsTest {

    private static final float EPS = 1e-4f;

    /** root at the origin; a hand one unit along +x in the bind pose. */
    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 1f, 0f, 0f);
        return new Skeleton(new Joint[]{new Joint("root", -1), new Joint("hand", 0)}, bind);
    }

    /** The root travels 4 along +x and turns +90° over the second; the hand swings out to +x 2. */
    private static Clip clip() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 4f, 0f, 0f});
        float half = (float) Math.toRadians(45);
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)});
        Track hand = new Track("hand", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{1f, 0f, 0f, 2f, 0f, 0f});
        return new Clip("reach", 1f, false, new Track[]{hand}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, turn, 1f))
                .withRootMotionEnabled(true);
    }

    @Test
    void theRootComesFromTheTravelCurve() {
        Clip clip = clip();
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        SkeletonWarpPoints points = new SkeletonWarpPoints(montage, WarpFixtures.clipsOf(clip), skeleton());
        float[] out = new float[4];
        assertTrue(points.rootAt(0.5f, out));
        assertEquals(2f, out[0], EPS);
        assertEquals(0f, out[2], EPS);
        assertEquals(Math.toRadians(45), out[3], EPS, "half the turn");
        assertTrue(points.rootAt(1f, out), "the window's end sits on the segment's end");
        assertEquals(4f, out[0], EPS);
        assertFalse(points.rootAt(5f, out), "past the montage");
    }

    @Test
    void theRootRelativeToABoneComesFromThePose() {
        Clip clip = clip();
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        SkeletonWarpPoints points = new SkeletonWarpPoints(montage, WarpFixtures.clipsOf(clip), skeleton());
        float[] out = new float[4];
        // at the start the hand is at +x 1 and nothing has turned: the root is one unit behind it
        assertTrue(points.rootRelativeToBone("hand", 0f, out));
        assertEquals(-1f, out[0], EPS);
        assertEquals(0f, out[2], EPS);
        assertEquals(0f, out[3], EPS);
        // at the end the hand is at +x 2 in the root's frame, and the root has turned 90° — the
        // clip's root rotation is in the pose, so the hand turned with it: it is at (0, 0, −2) in
        // model space, facing the same way as the root
        assertTrue(points.rootRelativeToBone("hand", 1f, out));
        assertEquals(2f, Math.abs(out[0]) + Math.abs(out[2]), EPS, "two units away");
        assertEquals(0f, out[3], EPS, "the hand faces the way the root does");
        assertFalse(points.rootRelativeToBone("foot", 0.5f, out), "no such bone");
        assertFalse(points.rootRelativeToBone("", 0.5f, out));
    }
}
