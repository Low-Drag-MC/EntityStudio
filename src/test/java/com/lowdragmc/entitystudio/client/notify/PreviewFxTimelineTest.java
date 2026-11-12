package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Which effects a scrubbed playhead should show, and how far each has run by then.</b>
 *
 * <p>The scene is behind {@link PreviewFxTimeline.Sim}, so what is asserted here is the thing worth
 * asserting: the order the effects are started in and the ticks between them. A replay that started
 * them all at once, or ticked from zero rather than from the earliest one still alive, would draw
 * something plausible and be wrong in exactly the way the switch exists to fix.
 */
class PreviewFxTimelineTest {

    /** Every call the replay made, as text — an order and a set of gaps in one readable line. */
    private static final class Recorder implements PreviewFxTimeline.Sim {
        final List<String> calls = new ArrayList<>();

        @Override
        public void clear() {
            calls.add("clear");
        }

        @Override
        public void tick(int ticks) {
            calls.add("tick " + ticks);
        }

        @Override
        public void spawn(PreviewFxTimeline.Spawn spawn) {
            calls.add("spawn " + spawn.effect().fx() + "@" + spawn.at());
        }

        /** As a whole percentage of the window, which is what makes the schedule readable. */
        @Override
        public void drive(PreviewFxTimeline.Spawn spawn, float progress) {
            calls.add("drive " + spawn.effect().fx() + " " + Math.round(progress * 100f));
        }
    }

    private static MontageDocument document() {
        return MontageDocument.empty("Scrub");
    }

    /** A Play Effect at {@code time} on the montage's own notify track. */
    private static ClipDocument.NotifyItem effectAt(MontageDocument document, String fx, float time) {
        PlayPhotonFxNotify notify = new PlayPhotonFxNotify(fx);
        return document.addNotify(time, 0, notify);
    }

    /** A Timed Effect window at {@code time} lasting {@code duration}. */
    private static ClipDocument.NotifyItem windowAt(MontageDocument document, String fx, float time, float duration) {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify(fx);
        ClipDocument.NotifyItem item = document.addNotify(time, 0, notify);
        document.setNotifyDuration(item, duration);
        return item;
    }

    // ---- what is alive ----

    @Test
    void aWindowIsAliveInsideItAndNotAfterItCloses() {
        MontageDocument document = document();
        windowAt(document, "photon:a", 1f, 0.5f);

        assertEquals(1, PreviewFxTimeline.spawnsAt(document.notifies(), 1.2f).size(), "inside the window");
        assertTrue(PreviewFxTimeline.spawnsAt(document.notifies(), 0.5f).isEmpty(), "before it opens");
        assertTrue(
                PreviewFxTimeline.spawnsAt(document.notifies(), 1.6f).isEmpty(),
                "after it closes — the window stopped its own effect, so replaying it would show one that was told to go");
    }

    /**
     * ⚠️ An instant effect is kept however old it is. How long a Photon FX lives is the FX's own
     * business, and the replay's ticks are what kill a dead one — guessing a lifetime here would
     * hide a trail that legitimately outlives its notify.
     */
    @Test
    void anInstantEffectIsKeptHoweverLongAgoItFired() {
        MontageDocument document = document();
        effectAt(document, "photon:a", 0.2f);

        assertEquals(1, PreviewFxTimeline.spawnsAt(document.notifies(), 5f).size());
        assertTrue(PreviewFxTimeline.spawnsAt(document.notifies(), 0.1f).isEmpty(), "not before it fires");
    }

    @Test
    void aNotifyThatPlaysNoEffectIsNotOne() {
        MontageDocument document = document();
        document.addNotify(0.5f, 0, new NamedNotify("Hit"));
        effectAt(document, "", 0.6f);

        assertTrue(
                PreviewFxTimeline.spawnsAt(document.notifies(), 1f).isEmpty(),
                "a named notify has no effect, and an effect notify with no id has nothing to play");
    }

    @Test
    void theyComeBackEarliestFirstWhateverOrderTheyWereAuthoredIn() {
        MontageDocument document = document();
        effectAt(document, "photon:late", 0.9f);
        effectAt(document, "photon:early", 0.2f);

        List<PreviewFxTimeline.Spawn> spawns = PreviewFxTimeline.spawnsAt(document.notifies(), 1f);

        assertEquals(
                List.of("photon:early", "photon:late"),
                spawns.stream().map(s -> s.effect().fx()).toList());
    }

    // ---- the replay itself ----

    /**
     * <b>One effect costs the ticks since its own notify</b>, not since zero — "integrate from the
     * notify that started it". A window opening at 3.5 s with the playhead at 4.0 s is ten ticks,
     * whatever else the montage did in the three and a half seconds before it.
     */
    @Test
    void oneEffectIsTickedFromItsOwnNotify() {
        MontageDocument document = document();
        windowAt(document, "photon:a", 3.5f, 1f);
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 4f), 4f, sim);

        assertEquals(List.of("clear", "spawn photon:a@3.5", "tick 10"), sim.calls);
    }

    /** Two of them share one scene, so the ticks go between the spawns rather than after both. */
    @Test
    void twoEffectsAreStartedInOrderWithTheSceneTickedBetweenThem() {
        MontageDocument document = document();
        effectAt(document, "photon:first", 1f);
        effectAt(document, "photon:second", 1.5f);
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 2f), 2f, sim);

        assertEquals(
                List.of("clear", "spawn photon:first@1.0", "tick 10", "spawn photon:second@1.5", "tick 10"), sim.calls);
    }

    /** Two at the same moment start together — no zero tick between them. */
    @Test
    void twoAtTheSameTimeStartTogether() {
        MontageDocument document = document();
        effectAt(document, "photon:a", 1f);
        effectAt(document, "photon:b", 1f);
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 1.25f), 1.25f, sim);

        assertEquals(List.of("clear", "spawn photon:a@1.0", "spawn photon:b@1.0", "tick 5"), sim.calls);
    }

    /** Nothing to show is still a clear: whatever the last playhead left on screen does not belong to this one. */
    @Test
    void anEmptyReplayStillClearsTheScene() {
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(List.of(), 2f, sim);

        assertEquals(List.of("clear"), sim.calls);
    }

    /**
     * ⚠️ A replay is bounded. A point notify at zero with the playhead half a minute later would
     * otherwise simulate six hundred ticks of an effect that died in the first two.
     */
    @Test
    void aVeryOldEffectIsReplayedFromTheCapRatherThanFromItsNotify() {
        MontageDocument document = document();
        effectAt(document, "photon:ancient", 0f);
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 120f), 120f, sim);

        assertEquals(
                List.of("clear", "spawn photon:ancient@0.0", "tick " + PreviewFxTimeline.MAX_REPLAY_TICKS), sim.calls);
    }

    // ---- how far through its window each one is ----

    /**
     * <b>What a window's property animations should read at the moment being reconstructed.</b>
     *
     * <p>A scrubbed preview has no elapsed time to push from — the playhead is standing still — so
     * the progress comes from where the playhead sits inside the window. Without it a scrubbed
     * preview shows the FX at its authored value while the same frame in a world shows it driven.
     */
    @Test
    void aWindowsProgressIsWhereThePlayheadSitsInsideIt() {
        MontageDocument document = document();
        windowAt(document, "photon:a", 1f, 2f);

        assertEquals(
                0f,
                PreviewFxTimeline.spawnsAt(document.notifies(), 1f).get(0).progress(),
                1e-5f,
                "on the frame it opens");
        assertEquals(
                0.25f,
                PreviewFxTimeline.spawnsAt(document.notifies(), 1.5f).get(0).progress(),
                1e-5f);
        assertEquals(
                0.95f,
                PreviewFxTimeline.spawnsAt(document.notifies(), 2.9f).get(0).progress(),
                1e-5f);
    }

    /** An instant effect has no window to be part-way through, and nothing that reads one. */
    @Test
    void anInstantEffectHasNoProgress() {
        MontageDocument document = document();
        effectAt(document, "photon:a", 0.2f);

        assertEquals(
                0f, PreviewFxTimeline.spawnsAt(document.notifies(), 5f).get(0).progress(), 1e-5f);
        assertEquals(
                0f,
                PreviewFxTimeline.spawnsAt(document.notifies(), 5f).get(0).progressAt(3f),
                1e-5f,
                "and no progress anywhere in the replay either");
    }

    /**
     * <b>A window that animates something is driven as the replay goes, not once at the end.</b>
     *
     * <p>⚠️ What a particle is emitted with — its start colour, its speed, its size — is read at the
     * tick it is emitted. A replay that pushed only the value the playhead stands for would emit the
     * <i>whole</i> window with it: a black-to-red gradient would come out all red. So the ticks are
     * walked one at a time while a driven window is open, and the schedule below is the feature.
     *
     * <p>The last push is the playhead's own progress rather than the last tick's: the drawn frame is
     * what the slot shows, and a playhead is not tick-aligned.
     */
    @Test
    void aDrivenWindowIsPushedEveryTickOfTheReplay() {
        MontageDocument document = document();
        ClipDocument.NotifyItem window = windowAt(document, "photon:ramp", 1f, 1f);
        ((TimedPhotonFxNotify) window.instance())
                .setDrives(List.of(
                        FxPropertyDrive.seeded("sparks", "config.startSize", new float[] {1f}, Interpolation.LINEAR)));
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 1.15f), 1.15f, sim);

        assertEquals(
                List.of(
                        "clear",
                        "spawn photon:ramp@1.0",
                        "drive photon:ramp 0",
                        "tick 1",
                        "drive photon:ramp 5",
                        "tick 1",
                        "drive photon:ramp 10",
                        "tick 1",
                        "drive photon:ramp 15"),
                sim.calls);
    }

    /** And one that animates nothing has nothing to interleave, so its ticks stay in one call. */
    @Test
    void aWindowThatAnimatesNothingIsTickedInOneBatch() {
        MontageDocument document = document();
        windowAt(document, "photon:plain", 1f, 1f);
        Recorder sim = new Recorder();

        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(document.notifies(), 1.15f), 1.15f, sim);

        assertEquals(List.of("clear", "spawn photon:plain@1.0", "tick 3"), sim.calls);
    }

    // ---- the seed ----

    @Test
    void anUnseededEffectAsksForNoSeedAndAPinnedOneAsksForItsOwn() {
        MontageDocument document = document();
        ClipDocument.NotifyItem item = effectAt(document, "photon:a", 1f);
        PreviewFxTimeline.Spawn spawn =
                PreviewFxTimeline.spawnsAt(document.notifies(), 1.5f).get(0);
        assertEquals(0L, PreviewFxTimeline.seedOf(spawn), "0 means the level's own random, as in a world");

        ((PlayPhotonFxNotify) item.instance()).setEditorSeed(4242);

        assertEquals(
                4242L,
                PreviewFxTimeline.seedOf(
                        PreviewFxTimeline.spawnsAt(document.notifies(), 1.5f).get(0)));
    }

    // ---- what counts as "the scene is out of date" ----

    @Test
    void aSceneThatStandsForThisPlayheadAndThisDocumentIsLeftAlone() {
        assertFalse(PreviewFxTimeline.stale(0.4f, 7, 0.4f, 7));
        assertFalse(
                PreviewFxTimeline.stale(0.4f, 7, 0.40001f, 7),
                "a float wobble on a playhead nobody touched is not a move");
    }

    @Test
    void aMovedPlayheadIsStale() {
        assertTrue(PreviewFxTimeline.stale(0.4f, 7, 0.5f, 7));
        assertTrue(PreviewFxTimeline.stale(0.4f, 7, 0.3f, 7), "backwards counts too — a replay, not a fast-forward");
    }

    /**
     * ⚠️ The one that was missing: an edit moves nothing on the timeline. Dragging an effect notify's
     * gizmo, typing an offset or deleting it leaves the playhead exactly where it was, and the author
     * doing it is looking straight at the effect.
     */
    @Test
    void anEditedDocumentIsStaleAtTheVerySamePlayhead() {
        assertTrue(PreviewFxTimeline.stale(0.4f, 7, 0.4f, 8));
    }

    /** -1 is "nothing has been replayed yet", so the first frame builds even at a playhead of zero. */
    @Test
    void aSceneThatHasNeverBeenReplayedIsStale() {
        assertTrue(PreviewFxTimeline.stale(0f, -1, 0f, 0));
    }
}
