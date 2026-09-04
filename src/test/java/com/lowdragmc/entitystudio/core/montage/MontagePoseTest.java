package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The server's pose: a montage over the bind pose, with no graph anywhere (doc 24 §4.6).
 *
 * <p>Three joints, root → spine → arm, identity bind pose. The clip under test moves the spine to
 * x = 2 for its whole second, so where the spine is <i>is</i> the montage's weight.
 */
class MontagePoseTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;

    private static Skeleton skeleton() {
        return new Skeleton(new Joint[]{new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)},
                new LocalPose(3));
    }

    /** A 1 s clip holding the spine at x = 2. */
    private static Clip spineAt2(String name) {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{2f, 0f, 0f, 2f, 0f, 0f});
        return new Clip(name, 1f, false, new Track[]{track}, Clip.NO_NOTIFIES, null);
    }

    /** A 1 s montage over one clip, blending in over {@code blendIn} seconds, linear. */
    private static Montage over(Clip clip, float blendIn) {
        return new Montage(clip.name() + "_m", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                List.of(new MontageSection("A", 0f)),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, new NotifyEvent[0]);
    }

    private static float spineX(LocalPose pose) {
        return pose.getTranslation(SPINE, new Vector3f()).x;
    }

    @Test
    void nothingPlayingLeavesTheBindPose() {
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library(), new MontagePlayerTest.Recorder());
        LocalPose out = new LocalPose(3);
        out.setTranslation(SPINE, 9f, 9f, 9f);   // stale, from whatever was there before
        assertFalse(MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache()));
        assertEquals(0f, spineX(out), 1e-6f, "the bind pose, not what was left in the buffer");
    }

    @Test
    void aPlayingMontageLaysItsClipOverTheBindPose() {
        Clip clip = spineAt2("swing");
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(over(clip, 0f), 1f, 0f, true);
        player.advance(0.1f);
        LocalPose out = new LocalPose(3);
        assertTrue(MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache()));
        assertEquals(2f, spineX(out), 1e-5f, "the clip's spine, at full weight");
        assertEquals(0f, out.getTranslation(ROOT, new Vector3f()).x, 1e-6f, "a joint the clip does not animate stays bound");
    }

    /** The blend-in weights the montage exactly as the slot node would: halfway in, halfway there. */
    @Test
    void theBlendInWeightsTheMontage() {
        Clip clip = spineAt2("swing");
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(over(clip, 0.5f), 1f, 0f, true);
        player.advance(0.25f);
        LocalPose out = new LocalPose(3);
        MontagePose.Cache cache = new MontagePose.Cache();
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(1f, spineX(out), 0.02f, "half the blend-in: half the way from the bind pose");
        player.advance(0.5f);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(2f, spineX(out), 1e-4f, "and all the way once the blend-in is over");
    }

    /**
     * A first-track clip whose travel moves the owner must not show that travel in the pose as
     * well — the same rule the slot node applies — or a bone would be twice as far from the body
     * as it is drawn. Only when nothing extracts it does the travel belong in the pose.
     */
    @Test
    void aClipsTravelStaysOutOfThePoseWhileTheOwnerIsMovedByIt() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 4f, 0f, 0f});
        Clip lunge = new Clip("lunge", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(lunge), new MontagePlayerTest.Recorder());
        player.play(over(lunge, 0f), 1f, 0f, true);
        player.advance(0.5f);
        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache());
        assertEquals(0f, out.getTranslation(ROOT, new Vector3f()).x, 1e-6f,
                "taken as movement: the pose stays in place");
        MontagePose.evaluate(player, skeleton(), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, out, new MontagePose.Cache());
        assertEquals(2f, out.getTranslation(ROOT, new Vector3f()).x, 1e-4f,
                "nothing extracting it: half a second of the travel is in the pose");
    }
}
