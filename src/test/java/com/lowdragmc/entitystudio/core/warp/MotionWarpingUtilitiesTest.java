package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link MotionWarpingUtilities}: what a montage does, read off the asset — Unreal's {@code UMotionWarpingUtilities}. */
class MotionWarpingUtilitiesTest {

    private static final float EPS = 1e-3f;

    /**
     * Where the montage takes the body between two times — the stretch the attack's warp window would bend, read before
     * a target is looked for there. The solver's own extraction: four blocks a second, a quarter of a second of it.
     */
    @Test
    void theTravelBetweenTwoTimesIsWhatTheMontageWouldCarry() {
        Clip clip = WarpFixtures.travel("c", 1f, 0f, 0f, -4f);
        Montage montage = WarpFixtures.montage(Clip.NO_NOTIFIES, clip);
        var clips = WarpFixtures.clipsOf(clip);

        Vector3f all = MotionWarpingUtilities.extractRootMotionFromAnimation(montage, clips, 0f, 1f, new Vector3f());
        assertEquals(-4f, all.z, EPS, "the whole of it");
        Vector3f middle =
                MotionWarpingUtilities.extractRootMotionFromAnimation(montage, clips, 0.25f, 0.5f, new Vector3f());
        assertEquals(-1f, middle.z, EPS, "a quarter of a second of it");
        Vector3f backwards =
                MotionWarpingUtilities.extractRootMotionFromAnimation(montage, clips, 0.5f, 0.25f, new Vector3f());
        assertEquals(1f, backwards.z, EPS, "a range that runs backwards reads the travel backwards, as Unreal's");
    }

    /**
     * Unreal's reads a clip's travel whether or not it has Enable Root Motion on ("ignoring bEnableRootMotion",
     * {@code UMotionWarpingUtilities::ExtractRootMotionFromAnimation}): where a montage would carry a body if it were
     * played as root motion.
     */
    @Test
    void aClipWithRootMotionOffStillHasItsTravelRead() {
        Clip clip = WarpFixtures.travel("c", 1f, 0f, 0f, -4f).withRootMotionEnabled(false);
        Montage montage = WarpFixtures.montage(Clip.NO_NOTIFIES, clip);
        assertEquals(
                -4f,
                MotionWarpingUtilities.extractRootMotionFromAnimation(
                                montage, WarpFixtures.clipsOf(clip), 0f, 1f, new Vector3f())
                        .z,
                EPS);
    }

    /** Two segments read backwards: the later one first, as Unreal's steps are ordered. */
    @Test
    void aRangeBackwardsOverTwoSegmentsTurnsInTheRightOrder() {
        Clip turn = WarpFixtures.turning("t", 1f, 0f, (float) Math.PI / 2f);
        Clip walk = WarpFixtures.travel("w", 1f, 0f, 0f, -4f);
        Montage montage = WarpFixtures.montage(Clip.NO_NOTIFIES, turn, walk);
        var clips = WarpFixtures.clipsOf(turn, walk);
        Vector3f forward =
                MotionWarpingUtilities.extractRootMotionFromAnimation(montage, clips, 0f, 2f, new Vector3f());
        float forwardYaw = MotionWarpingUtilities.extractRootMotionYawFromAnimation(montage, clips, 0f, 2f);
        Vector3f backward =
                MotionWarpingUtilities.extractRootMotionFromAnimation(montage, clips, 2f, 0f, new Vector3f());
        float backwardYaw = MotionWarpingUtilities.extractRootMotionYawFromAnimation(montage, clips, 2f, 0f);
        assertEquals(-forwardYaw, backwardYaw, 0.5f, "the turn undone");
        // the inverse transform: the travel back, in the heading at the end — four blocks back along the walk
        assertEquals(4f, backward.length(), 0.05f, "as far back as forward: " + backward + " vs " + forward);
        assertEquals(forward.length(), backward.length(), 0.05f);
        assertEquals(4f, backward.z, 0.05f, "straight back along where the walk went, in its own heading");
    }

    /** The rotation half: how far the clip turns the body over the range, degrees. */
    @Test
    void theTurnBetweenTwoTimesIsInDegrees() {
        Clip clip = WarpFixtures.turning("t", 1f, 0f, (float) Math.PI / 2f);
        Montage montage = WarpFixtures.montage(Clip.NO_NOTIFIES, clip);
        var clips = WarpFixtures.clipsOf(clip);
        assertEquals(90f, MotionWarpingUtilities.extractRootMotionYawFromAnimation(montage, clips, 0f, 1f), 0.5f);
        assertEquals(
                0f,
                MotionWarpingUtilities.extractRootMotionYawFromAnimation(
                        WarpFixtures.montage(Clip.NO_NOTIFIES, WarpFixtures.travel("s", 1f, 0f, 0f, -4f)),
                        WarpFixtures.clipsOf(WarpFixtures.travel("s", 1f, 0f, 0f, -4f)),
                        0f,
                        1f),
                EPS,
                "a clip that never turns turns nothing");
    }

    /**
     * The windows toward one target, out of all of them: the ones a target set by that name would bend — and not a
     * root motion scale, which takes no target.
     */
    @Test
    void theWindowsForATargetAreTheOnesThatWarpTowardIt() {
        NotifyEvent[] windows = {
            WarpFixtures.window(
                    0,
                    0.1f,
                    0.3f,
                    SkewWarpModifier.builder().warpTargetName("Target").build()),
            WarpFixtures.window(
                    1,
                    0.5f,
                    0.2f,
                    SkewWarpModifier.builder().warpTargetName("Other").build()),
            WarpFixtures.window(2, 0.6f, 0.2f, new ScaleModifier(1f, 1f, 2f)),
            WarpFixtures.window(3, 0.7f, 0.2f, SkewWarpModifier.builder().build())
        };
        Clip clip = WarpFixtures.travel("c", 1f, 0f, 0f, -4f);
        Montage montage = WarpFixtures.montage(windows, clip);
        var clips = WarpFixtures.clipsOf(clip);

        assertEquals(
                4,
                MotionWarpingUtilities.getMotionWarpingWindowsFromAnimation(montage, clips)
                        .size(),
                "every window, the scale and the unnamed one included");
        assertEquals(
                0,
                MotionWarpingUtilities.getMotionWarpingWindowsForWarpTargetFromAnimation(montage, clips, "")
                        .size(),
                "no name asks for none, as Unreal's NAME_None — not for the window left unnamed");
        List<WarpWindow> toTarget =
                MotionWarpingUtilities.getMotionWarpingWindowsForWarpTargetFromAnimation(montage, clips, "Target");
        assertEquals(1, toTarget.size());
        assertEquals(0.1f, toTarget.getFirst().start(), EPS);
        assertEquals(0.4f, toTarget.getFirst().end(), EPS);
        assertEquals(
                0,
                MotionWarpingUtilities.getMotionWarpingWindowsForWarpTargetFromAnimation(montage, clips, "Nobody")
                        .size(),
                "a name no window warps toward has none");
    }
}
