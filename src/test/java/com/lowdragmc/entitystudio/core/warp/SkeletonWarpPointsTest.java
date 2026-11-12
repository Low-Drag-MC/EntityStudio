package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

/** {@link SkeletonWarpPoints}: the root from the travel curve, a bone from the pose, and the one relative to the other. */
class SkeletonWarpPointsTest {

    private static final float EPS = 1e-4f;

    /** root at the origin; a hand one unit along +x in the bind pose. */
    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 1f, 0f, 0f);
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("hand", 0)}, bind);
    }

    /**
     * The root travels 4 along +x and turns +90° over the second — on the root motion track, so
     * neither is in the pose; the hand swings out to +x 2 and turns +90° about +y of its own.
     */
    private static Clip clip() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        float half = (float) Math.toRadians(45);
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)
        });
        Track hand = new Track("hand", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            1f, 0f, 0f, 2f, 0f, 0f
        });
        Track handTurn = new Track("hand", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)
        });
        return new Clip(
                        "reach",
                        1f,
                        false,
                        new Track[] {hand, handTurn},
                        Clip.NO_NOTIFIES,
                        new RootMotionTrack(travel, turn, 1f))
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
        // at the end the hand is at +x 2 and has turned +90° about +y of its own; the root's turn
        // is root motion, not pose, so the root still faces −z. ⚠️ In the HAND's frame: the root is
        // two units off to the hand's side — (0, 0, −2), not the (−2, 0, 0) that is the same
        // difference left in model space, and what "two units away" was equally true of
        assertTrue(points.rootRelativeToBone("hand", 1f, out));
        assertEquals(0f, out[0], EPS, "in the hand's own frame");
        assertEquals(-2f, out[2], EPS);
        assertEquals(-Math.PI / 2, out[3], EPS, "the root faces a quarter turn from the hand");
        assertFalse(points.rootRelativeToBone("foot", 0.5f, out), "no such bone");
        assertFalse(points.rootRelativeToBone("", 0.5f, out));
    }
}
