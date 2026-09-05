package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The lifted copy: the source's fault it works around is a root joint exported below the floor,
 * and the copy has to move exactly that joint's height and nothing else.
 */
class SwordCharacterExampleTest {

    private static final float[] TIMES = {0f, 0.5f, 1f};

    private static Clip walkFiveBlocksUnder() {
        Track root = new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR, TIMES.clone(),
                new float[]{0f, -4.24f, 0f, 0.1f, -4.21f, 0.2f, 0f, -4.24f, 0f});
        Track rootSpin = new Track("Root", TrackPath.ROTATION, Interpolation.LINEAR, TIMES.clone(),
                new float[]{0, 0, 0, 1, 0, 0.1f, 0, 0.995f, 0, 0, 0, 1});
        Track thigh = new Track("Thigh_L", TrackPath.TRANSLATION, Interpolation.LINEAR, TIMES.clone(),
                new float[]{0f, -0.4f, 0f, 0f, -0.4f, 0f, 0f, -0.4f, 0f});
        Track travel = new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR, TIMES.clone(),
                new float[]{0f, -4.24f, 0f, 0f, -4.24f, 0f, 0f, -4.24f, 0f});
        return new Clip("walk", 1f, true, new Track[]{root, rootSpin, thigh}, Clip.NO_NOTIFIES,
                new RootMotionTrack(travel, 1f));
    }

    @Test
    void liftsTheRootJointsHeightAndNothingElse() {
        Clip clip = walkFiveBlocksUnder();
        Clip raised = SwordCharacterExample.raised(clip, 5f);

        assertEquals(clip.duration(), raised.duration());
        assertEquals(clip.loop(), raised.loop());
        assertEquals(3, raised.trackCount());
        // the root's Y, every key, by exactly the lift
        assertArrayEquals(new float[]{0f, 0.76f, 0f, 0.1f, 0.79f, 0.2f, 0f, 0.76f, 0f},
                raised.track(0).copyValues(), 1e-5f);
        // its rotation, and every other joint, untouched
        assertArrayEquals(clip.track(1).copyValues(), raised.track(1).copyValues(), 0f);
        assertArrayEquals(clip.track(2).copyValues(), raised.track(2).copyValues(), 0f);
        // ⚠️ the travel track is the mover's, horizontal and pinned: lifting it would not move the
        // body (a constant offset has no delta) and would misreport where the pose was lifted from
        assertSame(clip.rootMotion(), raised.rootMotion());
    }

    @Test
    void aClipWithNothingToLiftComesBackAsItself() {
        Track thigh = new Track("Thigh_L", TrackPath.TRANSLATION, Interpolation.LINEAR, TIMES.clone(),
                new float[]{0f, -0.4f, 0f, 0f, -0.4f, 0f, 0f, -0.4f, 0f});
        Clip noRootMotion = new Clip("pose", 1f, true, new Track[]{thigh}, Clip.NO_NOTIFIES, null);
        assertSame(noRootMotion, SwordCharacterExample.raised(noRootMotion, 5f));

        Clip clip = walkFiveBlocksUnder();
        assertSame(clip, SwordCharacterExample.raised(clip, 0f));
    }

    @Test
    void theSetItShipsWithIsSelfConsistent() {
        SwordSet set = SwordSet.HF_MAN;
        // the loops the exporter left underground are the three the set lifts — and by the same amount
        assertEquals(3, set.rootLift().size());
        set.rootLift().values().forEach(lift -> assertEquals(5f, lift));
        assertEquals(true, set.hasJump());
        assertEquals(true, set.hasFinisher());
    }
}
