package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.linearXTrack;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import org.junit.jupiter.api.Test;

/**
 * The arithmetic behind marker sync, both directions — Unreal's
 * {@code GetMarkerSyncPositionFromMarkerIndicies} and {@code GetCurrentTimeFromMarkers} with the pair search
 * from {@code GetMarkerIndicesForPosition}.
 *
 * <p>Every fixture here is built so a walk and a run put their feet at different fractions of
 * their own cycles. That is the only thing that separates marker sync from the phase sync it
 * sits on top of: if both clips stepped at the same fraction, the two would agree everywhere and a
 * completely broken implementation would pass.
 */
class MarkerSyncTest {

    private static final float EPS = 1e-4f;

    /** Walk: 1 second, LeftFoot at 0.1 (10%), RightFoot at 0.6 (60%). */
    private static Clip walk() {
        return clip("walk", 1f, true, new SyncMarker(0.1f, "LeftFoot"), new SyncMarker(0.6f, "RightFoot"));
    }

    /** Run: half a second, LeftFoot at 0.15 (30%), RightFoot at 0.4 (80%) — a different rhythm. */
    private static Clip run() {
        return clip("run", 0.5f, true, new SyncMarker(0.15f, "LeftFoot"), new SyncMarker(0.4f, "RightFoot"));
    }

    private static Clip clip(String name, float duration, boolean loop, SyncMarker... markers) {
        return new Clip(
                name,
                duration,
                loop,
                new Track[] {linearXTrack("spine", 0f, 1f, duration)},
                Clip.NO_NOTIFIES,
                new ClipCurve[0],
                markers,
                null);
    }

    // ---- leader: time -> position

    @Test
    void aTimeBetweenTwoMarkersIsReportedAsTheFractionBetweenThem() {
        // 0.35 is exactly half way from LeftFoot(0.1) to RightFoot(0.6)
        MarkerSync.Position position = MarkerSync.positionAt(walk(), 0.35f);

        assertEquals("LeftFoot", position.previousName());
        assertEquals("RightFoot", position.nextName());
        assertEquals(0.5f, position.alpha(), EPS);
    }

    /**
     * Past the last marker of a looping clip, the next marker is the first one of the next
     * lap — not the end of the clip.
     *
     * <p>Falling back to the clip boundary here would leave the stretch across the loop point as the
     * one place two clips are not locked together: the seam nobody looks at, in the mode whose whole
     * purpose is looping locomotion.
     */
    @Test
    void pastTheLastMarkerOfALoopingClipTheNextOneIsTheFirstOfTheNextLap() {
        // 0.8 is past RightFoot(0.6); the pair is RightFoot -> LeftFoot, wrapping 0.6 -> 1.1
        MarkerSync.Position position = MarkerSync.positionAt(walk(), 0.8f);

        assertEquals("RightFoot", position.previousName());
        assertEquals("LeftFoot", position.nextName(), "wrapped round to the next lap's LeftFoot");
        assertEquals(0.4f, position.alpha(), EPS, "0.2 of the way through a 0.5-long gap");
    }

    /** And before the first marker, the previous one is the last of the previous lap. */
    @Test
    void beforeTheFirstMarkerOfALoopingClipThePreviousOneIsTheLastOfTheLastLap() {
        MarkerSync.Position position = MarkerSync.positionAt(walk(), 0.05f);

        assertEquals("RightFoot", position.previousName());
        assertEquals("LeftFoot", position.nextName());
        // from 0.6 (last lap, i.e. -0.4) to 0.1 is 0.5 long; 0.05 is 0.45 along it
        assertEquals(0.9f, position.alpha(), EPS);
    }

    @Test
    void aClipWithNoMarkersReportsNothingToSyncAgainst() {
        Clip plain = clip("plain", 1f, true);

        assertTrue(MarkerSync.positionAt(plain, 0.5f).isEmpty());
    }

    // ---- follower: position -> time

    /**
     * The whole feature, in one assertion. The leader is half way from LeftFoot to RightFoot;
     * the follower must be half way between its own two, which is a completely different
     * fraction of its own cycle.
     */
    @Test
    void aFollowerLandsHalfWayBetweenItsOwnMarkersNotAtTheLeadersFraction() {
        MarkerSync.Position leader = MarkerSync.positionAt(walk(), 0.35f); // 35% through the walk

        float runTime = MarkerSync.timeFor(run(), leader, 0.2f);

        // 0.15 + 0.5 x (0.4 - 0.15) = 0.275, which is 55% through the run — NOT 35%
        assertEquals(0.275f, runTime, EPS);
        assertNotEquals(
                0.35f * 0.5f,
                runTime,
                0.01f,
                "phase sync would have put it at 35% of 0.5s = 0.175, with the feet nowhere near");
    }

    /** Both feet land together at the markers themselves, which is what an author is aiming at. */
    @Test
    void atAMarkerTheFollowerIsAtItsOwnMarkerOfThatName() {
        MarkerSync.Position atLeftFoot = MarkerSync.positionAt(walk(), 0.1f);

        assertEquals(0f, atLeftFoot.alpha(), EPS, "the leader is exactly on LeftFoot");
        assertEquals(
                0.15f,
                MarkerSync.timeFor(run(), atLeftFoot, 0.1f),
                EPS,
                "so the follower is exactly on its own LeftFoot");
    }

    /**
     * A clip that does not carry one of the names has no opinion, and says so.
     *
     * <p>Returning a guess — the phase, zero, the first marker — would look synced and be wrong,
     * which is worse than the honest weaker guarantee the caller falls back to.
     */
    @Test
    void aClipMissingOneOfTheNamesRefusesRatherThanGuessing() {
        Clip oneFooted = clip("hop", 0.5f, true, new SyncMarker(0.2f, "LeftFoot"));
        MarkerSync.Position leader = MarkerSync.positionAt(walk(), 0.35f);

        assertEquals(-1f, MarkerSync.timeFor(oneFooted, leader, 0.2f), "no RightFoot to head towards, so no answer");
        assertEquals(
                -1f,
                MarkerSync.timeFor(clip("bare", 1f, true), leader, 0.2f),
                "and a clip with no markers at all likewise");
    }

    /**
     * A looping clip with one marker: the pair is that marker and the same one a lap later, and the follower travels
     * the whole lap with the leader. It used to read the pair as zero long and stand on the marker every frame.
     */
    @Test
    void aFollowerWithOneMarkerTravelsTheWholeLapRatherThanStandingOnIt() {
        Clip leaderClip = clip("hop", 1f, true, new SyncMarker(0.2f, "LeftFoot"));
        Clip follower = clip("skip", 0.5f, true, new SyncMarker(0.1f, "LeftFoot"));
        // 0.7 is half way from LeftFoot (0.2) to the next lap's LeftFoot (1.2)
        MarkerSync.Position leader = MarkerSync.positionAt(leaderClip, 0.7f);
        assertEquals(0.5f, leader.alpha(), EPS);

        // half a lap past its own LeftFoot: 0.1 + 0.5 x 0.5 = 0.35
        assertEquals(0.35f, MarkerSync.timeFor(follower, leader, 0.3f), EPS);
    }

    /** The same for a two-marker follower when the leader has only one of its names: from that marker round to it. */
    @Test
    void aOneMarkerLeaderDrivesATwoMarkerFollowerRoundTheLap() {
        Clip leaderClip = clip("hop", 1f, true, new SyncMarker(0.2f, "LeftFoot"));
        MarkerSync.Position leader = MarkerSync.positionAt(leaderClip, 0.45f); // a quarter of the lap past LeftFoot

        // run: LeftFoot at 0.15, a lap of 0.5, so a quarter past it is 0.275
        assertEquals(0.275f, MarkerSync.timeFor(run(), leader, 0.2f), EPS);
    }

    /**
     * With several markers of the same name, the pair chosen is the one landing nearest the
     * follower's current playhead — Unreal's own tie-break.
     */
    @Test
    void withRepeatedNamesTheNearestCandidatePairWins() {
        // two full steps in one clip: L R L R
        Clip twoSteps = clip(
                "twoSteps",
                2f,
                true,
                new SyncMarker(0.1f, "LeftFoot"),
                new SyncMarker(0.6f, "RightFoot"),
                new SyncMarker(1.1f, "LeftFoot"),
                new SyncMarker(1.6f, "RightFoot"));
        MarkerSync.Position leader = MarkerSync.positionAt(walk(), 0.35f); // half way L -> R

        assertEquals(
                0.35f,
                MarkerSync.timeFor(twoSteps, leader, 0.3f),
                EPS,
                "near the first step, the first L->R pair wins");
        assertEquals(
                1.35f,
                MarkerSync.timeFor(twoSteps, leader, 1.3f),
                EPS,
                "near the second, the second does — same position, different answer");
    }

    /**
     * The tie-break measures distance the short way round a looping clip.
     *
     * <p>With a plain subtraction, a candidate at 0.05 and a playhead at 1.95 are 1.9 apart on a
     * 2-second loop rather than 0.1, so the pair on the far side of the clip wins and the follower
     * jumps most of a cycle backwards exactly as it crosses the loop point — a hitch that appears
     * once per lap and nowhere else.
     */
    @Test
    void theNearestPairIsMeasuredAcrossTheLoopSeamToo() {
        Clip twoSteps = clip(
                "twoSteps",
                2f,
                true,
                new SyncMarker(0.1f, "LeftFoot"),
                new SyncMarker(0.6f, "RightFoot"),
                new SyncMarker(1.1f, "LeftFoot"),
                new SyncMarker(1.6f, "RightFoot"));
        // leader nearly all the way from RightFoot to the next lap's LeftFoot
        MarkerSync.Position leader = MarkerSync.positionAt(walk(), 0.05f);
        assertEquals(0.9f, leader.alpha(), EPS);

        // The follower's two candidate pairs land at 1.05 and — wrapping past its own end — 0.05.
        // Its playhead is at 1.95, a tenth of a second before its wrap. 0.05 is 0.1 away going
        // forwards and 1.9 away by subtraction; 1.05 is 0.9 away either way. So a plain |a - b|
        // picks 1.05 and drops the follower most of a cycle backwards, once per lap, at the seam.
        float time = MarkerSync.timeFor(twoSteps, leader, 1.95f);

        assertEquals(0.05f, time, EPS, "the pair just across the seam, which is the near one");
        assertNotEquals(1.05f, time, 0.01f, "and not the one a non-cyclic distance would choose");
    }

    @Test
    void twoClipsSharingNoNamesCannotBeMarkerSynced() {
        assertTrue(MarkerSync.shareAnyMarker(walk(), run()));
        assertFalse(MarkerSync.shareAnyMarker(walk(), clip("swim", 1f, true, new SyncMarker(0.5f, "Stroke"))));
        assertFalse(MarkerSync.shareAnyMarker(walk(), null));
        assertFalse(MarkerSync.shareAnyMarker(walk(), clip("bare", 1f, true)));
    }
}
