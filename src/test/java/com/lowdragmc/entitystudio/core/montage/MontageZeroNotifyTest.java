package com.lowdragmc.entitystudio.core.montage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A notify sitting at the very start of a montage — the first frame, and every lap after it.
 *
 * <p>The crossing window is half-open ({@code (prev, cur]}, {@code Clip.collectNotifies}), so a point exactly at the
 * position a play begins at is not inside it unless somebody nudges the first window's lower bound below the playhead.
 * The clip players both do ({@code AnimationComponent.playheadJustSet}, {@code SequencePlayerNode.justReset}); this is
 * the montage's own copy of that rule, for a play, a scrub and a section that links back to itself.
 *
 * <p>A window at 0 was never affected and is asserted anyway: its rule is {@code start <= cur && end > prev}, true
 * from the first step whatever prev is. Without both kinds in one test, "the notify at 0 fires" reads as covered while
 * only half of it is.
 */
class MontageZeroNotifyTest {

    private static final float STEP = 0.125f;

    /** One section that links back to itself: the montage loops inside one instance. */
    private static Montage looping(Clip clip) {
        return MontagePlayerTest.montage(
                "loop_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                List.of(new MontageSection("A", 0f, "A")),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.point(0f, "PointAtZero"),
                TestNotifies.state(0f, 0.5f, "WindowAtZero"),
                TestNotifies.point(0.5f, "Midway"));
    }

    @Test
    void aPointAtZeroFiresOnTheFirstStepAndOnEveryLap() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = looping(clip);
        MontagePlayerTest.Recorder recorder = new MontagePlayerTest.Recorder();
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), recorder);
        player.play(montage);

        MontagePlayerTest.advance(player, 1);
        List<String> first = queued(player);
        assertTrue(first.contains("PointAtZero"), "the first step of a fresh play crosses the start: " + first);
        assertTrue(first.contains("WindowAtZero"), "and a window there is reported with it: " + first);

        // round the lap: the section links to itself, so the playhead wraps inside this instance
        int laps = 0;
        List<String> trace = new ArrayList<>();
        for (int step = 0; step < 16 && laps == 0; step++) {
            MontagePlayerTest.advance(player, 1);
            List<String> said = queued(player);
            trace.add(said.toString());
            if (said.contains("PointAtZero")) {
                laps++;
            }
        }
        assertEquals(1, laps, "the point at 0 fires again on the next lap: " + trace);
    }

    /**
     * A placement that moves nothing crosses nothing. A paused editor re-sends the playhead it already stands on, and
     * a script may call {@code Set Position} with the position the montage is at. If that counted as a placement, the
     * next step would cross the notify the previous step just crossed — the same double delivery the seam guard
     * prevents.
     */
    @Test
    void placingThePlayheadWhereItAlreadyIsDoesNotCrossAnythingAgain() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = MontagePlayerTest.montage(
                "again_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.point(0.5f, "Midway"));
        MontagePlayerTest.Recorder recorder = new MontagePlayerTest.Recorder();
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), recorder);
        player.play(montage);

        // four steps of an eighth land the playhead exactly on it, so it is crossed as the step's end
        MontagePlayerTest.advance(player, 4);
        assertTrue(queued(player).contains("Midway"), "crossed on the way there");
        assertEquals(0.5f, player.instances().get(0).position(), 1e-4f);

        player.setPosition(0.5f, montage); // the position it is already at
        MontagePlayerTest.advance(player, 1);
        assertTrue(!queued(player).contains("Midway"), "and not a second time for standing still");
    }

    /**
     * A window stays open while its montage is held at a rate of zero or paused — a hit-stop on an attack. A window
     * left out of a step's queue is closed by the dispatcher, and opened again from its start when the montage moves:
     * a sword trail cut and restarted on every hit.
     */
    @Test
    void aWindowStaysOpenWhileItsMontageIsHeldAtRateZeroOrPaused() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = MontagePlayerTest.montage(
                "held_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.state(0.25f, 0.5f, "Trail"));
        MontagePlayerTest.Recorder recorder = new MontagePlayerTest.Recorder();
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), recorder);
        player.play(montage);
        MontagePlayerTest.advance(player, 3);
        assertTrue(queued(player).contains("Trail"), "inside the window, moving");

        player.setPlayRate(0f, montage);
        MontagePlayerTest.advance(player, 1);
        assertTrue(queued(player).contains("Trail"), "held at a rate of zero, still open");

        player.setPlayRate(1f, montage);
        player.setPaused(true, montage);
        MontagePlayerTest.advance(player, 1);
        assertTrue(queued(player).contains("Trail"), "paused, still open");
    }

    /** What this step put in the queue, by label — and empties it, so each step is read alone. */
    private static List<String> queued(MontagePlayer player) {
        List<String> said = new ArrayList<>();
        for (var ref : player.notifyQueue().refs()) {
            said.add(ref.event().label());
        }
        player.notifyQueue().reset();
        return said;
    }

    /**
     * And exactly once where two sections meet. Adjacent sections share a boundary —
     * {@code sectionStart(B) == sectionEnd(A)} — so a notify sitting on it is crossed as the end of A, and the link
     * into B moves the playhead nowhere. Nudging there as well would report it twice: a double footstep, a doubled hit
     * window, two copies of an FX.
     */
    @Test
    void aNotifyOnTheBoundaryTwoSectionsShareFiresOnceAndNotTwice() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = MontagePlayerTest.montage(
                "chain_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                // A [0, 0.5) → B [0.5, 1); the notify sits exactly on the hand-over
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.point(0.5f, "OnTheSeam"));
        MontagePlayerTest.Recorder recorder = new MontagePlayerTest.Recorder();
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), recorder);
        player.play(montage);

        int seen = 0;
        for (int step = 0; step < 8; step++) {
            MontagePlayerTest.advance(player, 1);
            for (String said : queued(player)) {
                if (said.equals("OnTheSeam")) {
                    seen++;
                }
            }
        }
        assertEquals(1, seen, "the notify on the seam is crossed once, by the end of the first section");
    }

    /**
     * A jump into a section does not open the window that closes where it begins. Two sections back to back with a
     * window over each — two parries: started in the second, the first one's window was once begun and ended for one
     * step, because the crossing reached a hair below the placed playhead for windows as well as points. A hit window,
     * an FX, a tag.
     */
    @Test
    void aJumpIntoASectionDoesNotOpenTheWindowThatClosesWhereItBegins() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = MontagePlayerTest.montage(
                "sides_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                List.of(new MontageSection("L", 0f), new MontageSection("R", 0.5f)),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.state(0f, 0.5f, "LeftWindow"),
                TestNotifies.state(0.5f, 0.5f, "RightWindow"),
                TestNotifies.point(0.5f, "RightStart"));
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(montage);
        player.jumpToSection("R", montage);

        MontagePlayerTest.advance(player, 1);
        List<String> first = queued(player);
        assertTrue(first.contains("RightWindow"), "its own window opens: " + first);
        assertTrue(first.contains("RightStart"), "and the point where it was put fires: " + first);
        assertFalse(first.contains("LeftWindow"), "the window before it stays shut: " + first);
    }

    /**
     * The same in the segments' own clips: the one the playhead was put in crosses its start — where Unreal fires a
     * clip's notify at 0 too, having moved it just after 0 ({@code CalculateOffsetForNotify}) — and the one before it
     * is not visited at all.
     */
    @Test
    void aJumpIntoASectionCrossesTheStartOfItsClipAndNotTheEndOfTheOneBefore() {
        Clip left = MontagePlayerTest.clip(
                "left",
                0.5f,
                TestNotifies.state(0.25f, 0.25f, "LeftClipWindow"),
                TestNotifies.point(0.5f, "LeftClipEnd"));
        Clip right = MontagePlayerTest.clip("right", 0.5f, TestNotifies.point(0f, "RightClipStart"));
        Montage montage = MontagePlayerTest.montage(
                "clips_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", left, right)),
                List.of(new MontageSection("L", 0f), new MontageSection("R", 0.5f)),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false);
        MontagePlayer player = MontagePlayerTest.player(
                new MontagePlayerTest.Library().with(left, right), new MontagePlayerTest.Recorder());
        player.play(montage);
        player.jumpToSection("R", montage);

        MontagePlayerTest.advance(player, 1);
        List<String> first = queued(player);
        assertEquals(List.of("RightClipStart"), first);
    }

    /** A scrub is a fresh start too: {@code SetPosition} then playing on must cross what is there. */
    @Test
    void aPointAtThePositionAScrubLandsOnFiresWhenPlayResumes() {
        Clip clip = MontagePlayerTest.clip("swing", 1f);
        Montage montage = MontagePlayerTest.montage(
                "scrub_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.point(0.5f, "Midway"));
        MontagePlayerTest.Recorder recorder = new MontagePlayerTest.Recorder();
        MontagePlayer player = MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), recorder);
        player.play(montage);
        MontagePlayerTest.advance(player, 1);
        queued(player);

        // land exactly on it, as a timeline drag does, then play on
        player.setPosition(0.5f, montage);
        MontagePlayerTest.advance(player, 1);
        assertTrue(
                queued(player).contains("Midway"),
                "the notify the scrub landed on is crossed by the step that follows it");
    }
}
