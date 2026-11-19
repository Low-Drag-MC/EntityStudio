package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack.Shot;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack.View;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Which camera a viewer looks through at a moment of a sequence, and how far through a blend: {@code viewAt} is all a
 * client has to go on, so what it says at the seams — the first moment of a blend, the last, a shot that follows
 * another — is what is seen there.
 */
class CameraCutTrackTest {

    private static Shot shot(CameraCutTrack track, String camera) {
        for (Shot shot : track.shots()) {
            if (shot.camera().equals(SequenceBinding.idOf(camera))) {
                return shot;
            }
        }
        throw new AssertionError("no shot of " + camera);
    }

    @Test
    void aShotWithNoBlendsIsACut() {
        CameraCutTrack track = new CameraCutTrack.Builder().shot("a", 1f, 2f).build();
        assertTrue(track.viewAt(0.99f).isGame());
        View during = track.viewAt(1f);
        assertNull(during.from());
        assertSame(shot(track, "a"), during.to());
        assertEquals(1f, during.weight());
        assertTrue(track.viewAt(2f).isGame(), "a shot ends at its end, not after it");
    }

    @Test
    void aFirstShotBlendsInFromTheGamesCamera() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .shot("a", 0f, 4f)
                .blendIn(1f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        View start = track.viewAt(0f);
        assertNull(start.from(), "nothing had the view before it: the game's camera");
        assertSame(shot(track, "a"), start.to());
        assertEquals(0f, start.weight(), 1e-6f);
        assertTrue(start.isGame(), "none of the shot yet is the game's camera still");
        assertEquals(0.25f, track.viewAt(0.25f).weight(), 1e-6f);
        assertEquals(1f, track.viewAt(1f).weight(), 1e-6f);
        assertNull(track.viewAt(1f).from());
    }

    @Test
    void aShotThatFollowsAnotherBlendsInFromIt() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .shot("a", 0f, 2f)
                .shot("b", 2f, 4f)
                .blendIn(1f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        View mid = track.viewAt(2.5f);
        assertSame(shot(track, "a"), mid.from(), "the shot showing as this one began, though it has ended since");
        assertSame(shot(track, "b"), mid.to());
        assertEquals(0.5f, mid.weight(), 1e-6f);
    }

    @Test
    void aLastShotBlendsOutToTheGamesCameraAndOneThatIsFollowedDoesNot() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .shot("a", 0f, 2f)
                .blendOut(1f)
                .blend(AlphaBlendOption.LINEAR)
                .shot("b", 2f, 4f)
                .blendOut(1f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        View followed = track.viewAt(1.5f);
        assertNull(followed.from(), "another shot takes over at its end: it is held to the cut");
        assertEquals(1f, followed.weight());
        View leaving = track.viewAt(3.5f);
        assertSame(shot(track, "b"), leaving.from());
        assertNull(leaving.to(), "to the game's camera");
        assertEquals(0.5f, leaving.weight(), 1e-6f);
        assertTrue(track.viewAt(4f).isGame());
    }

    @Test
    void blendsLongerThanTheirShotAreShortenedSoTheViewNeverJumps() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .shot("a", 0f, 1f)
                .blendIn(0.6f)
                .blendOut(0.9f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        // 1.5 s of blends in a second: 0.4 in, 0.6 out
        View in = track.viewAt(0.39f);
        View out = track.viewAt(0.41f);
        assertNull(in.from());
        assertNull(out.to());
        assertEquals(0.975f, in.weight(), 1e-3f);
        // how much of the shot is left is one less the weight towards the game's camera
        assertEquals(
                0.983f, 1f - out.weight(), 1e-3f, "the same view either side of where one blend hands to the other");
    }

    @Test
    void anAdditiveShotNeverHasTheViewAndIsWeightedOverItsBlends() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .additive("move", 1f, 3f)
                .blendIn(0.5f)
                .blendOut(1f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        assertTrue(track.viewAt(2f).isGame(), "it is laid over the view, not looked through");
        assertNull(track.shotAt(2f));
        assertTrue(track.hasAdditive());
        Shot move = shot(track, "move");
        assertEquals(0f, CameraCutTrack.weightAt(move, 0.9f));
        assertEquals(0.5f, CameraCutTrack.weightAt(move, 1.25f), 1e-6f);
        assertEquals(1f, CameraCutTrack.weightAt(move, 1.75f), 1e-6f);
        assertEquals(0.5f, CameraCutTrack.weightAt(move, 2.5f), 1e-6f);
        assertEquals(0f, CameraCutTrack.weightAt(move, 3f), 1e-6f);
        assertEquals(0f, CameraCutTrack.weightAt(move, 3.1f));
    }

    /**
     * What is a camera's own — a shake under it — is seen by as much as the view is that camera's: none of it before
     * its shot or through another camera, its part of a blend, all of it through its shot.
     */
    @Test
    void aCamerasShareOfTheViewIsItsPartOfWhateverIsLookedThrough() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .shot("a", 1f, 3f)
                .blendIn(1f)
                .blend(AlphaBlendOption.LINEAR)
                .shot("b", 3f, 5f)
                .blendIn(1f)
                .blendOut(1f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        var a = SequenceBinding.idOf("a");
        var b = SequenceBinding.idOf("b");
        assertEquals(0f, track.shareOf(a, 0.5f), "before any shot the view is the game's");
        assertEquals(0.25f, track.shareOf(a, 1.25f), 1e-6f, "a quarter of the way in from the game's camera");
        assertEquals(1f, track.shareOf(a, 2f), 1e-6f);
        assertEquals(0f, track.shareOf(b, 2f), "another camera's shot is none of this one's");
        assertEquals(0.75f, track.shareOf(a, 3.25f), 1e-6f, "blending on to the next shot, it still has the rest");
        assertEquals(0.25f, track.shareOf(b, 3.25f), 1e-6f);
        assertEquals(0.5f, track.shareOf(b, 4.5f), 1e-6f, "half way back out to the game's camera");
        assertEquals(0f, track.shareOf(b, 5f), 1e-6f);
        assertEquals(0f, track.shareOf(SequenceBinding.idOf("nobody"), 2f));
    }

    @Test
    void aCameraLaidOverTheViewHasTheShareItsShotIsLaidBy() {
        CameraCutTrack track = new CameraCutTrack.Builder()
                .additive("move", 1f, 3f)
                .blendIn(0.5f)
                .blend(AlphaBlendOption.LINEAR)
                .build();
        var move = SequenceBinding.idOf("move");
        assertEquals(0f, track.shareOf(move, 0.5f));
        assertEquals(0.5f, track.shareOf(move, 1.25f), 1e-6f);
        assertEquals(1f, track.shareOf(move, 2f), 1e-6f);
    }

    /** Two tracks each saying whose the view is would take it from each other frame by frame. */
    @Test
    void aSequenceHasOneCameraCutTrackAndKeepsTheFirstItIsGiven() {
        CameraCutTrack first = new CameraCutTrack.Builder().shot("a", 0f, 1f).build();
        CameraCutTrack second = new CameraCutTrack.Builder().shot("b", 0f, 1f).build();
        Sequence sequence = new Sequence(1f, 30f, List.of(), List.of(first, second));
        assertEquals(List.of(first), sequence.tracks());
        assertSame(first, sequence.cameraCut());
        assertThrows(IllegalStateException.class, () -> Sequence.builder()
                .cameraCut(shots -> shots.shot("a", 0f, 1f))
                .cameraCut(shots -> shots.shot("b", 0f, 1f)));
        assertNull(Sequence.builder().duration(1f).build().cameraCut());
    }

    @Test
    void theDefaultBlendEasesAndStillStartsAtNothingAndEndsAtAll() {
        CameraCutTrack track =
                new CameraCutTrack.Builder().shot("a", 0f, 4f).blendIn(2f).build();
        assertNotNull(track.viewAt(0f));
        assertEquals(0f, track.viewAt(0f).weight(), 1e-6f);
        assertEquals(0.5f, track.viewAt(1f).weight(), 1e-6f);
        assertTrue(track.viewAt(0.5f).weight() < 0.25f, "eased: slower than straight at the start");
        assertEquals(1f, track.viewAt(2f).weight(), 1e-6f);
    }
}
