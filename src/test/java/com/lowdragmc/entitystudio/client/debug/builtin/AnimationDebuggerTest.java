package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.builtin.AnimationDebugger.OpenState;
import com.lowdragmc.entitystudio.client.debug.builtin.AnimationDebugger.Playback;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** <b>What the Animation section says</b> of a single clip player — from plain data built by hand. */
class AnimationDebuggerTest {

    private static final String CLIP = "file(./ldlib2/assets/estest/walk.es_clip.nbt)";
    private static final String RIG = "file(./ldlib2/assets/estest/mc_man.es_skeleton.nbt)";

    private static Playback playing(float time, float rate, boolean loop, int bound, List<OpenState> open) {
        return new Playback(CLIP, RIG, true, true, true, true, time, 2f, rate, loop, 45, bound, open);
    }

    private static List<DebugLine> lines(Playback playback) {
        List<DebugLine> lines = new ArrayList<>();
        AnimationDebugger.lines(playback, lines);
        return lines;
    }

    private static List<DebugLine> brief(Playback playback) {
        List<DebugLine> lines = new ArrayList<>();
        AnimationDebugger.brief(playback, lines);
        return lines;
    }

    /** Unreal's sequence player line — and the length, rate and loop that decide where the playhead goes next. */
    @Test
    void aPlayingClipSaysWhereItsPlayheadIs() {
        List<DebugLine> lines = lines(playing(1.234f, 1f, true, 45, List.of()));
        assertEquals("Clip  walk", lines.getFirst().text());
        assertEquals(DebugLine.HEADING, lines.getFirst().colour());
        DebugLine playhead = line(lines, "playing");
        assertEquals("  playing  1.23 / 2.00s  ×1  loop", playhead.text());
        assertEquals(DebugLine.WHITE, playhead.colour());
        DebugLine tracks = line(lines, "tracks bound");
        assertEquals("  45 of 45 tracks bound to mc_man's joints", tracks.text());
        assertEquals(DebugLine.DIM, tracks.colour());
        assertFalse(text(lines).contains("Notify states"), text(lines));
    }

    @Test
    void aRateThatIsNotOneAndATrackWithNoJointAreWorthAColour() {
        List<DebugLine> lines = lines(playing(0.5f, 2f, true, 40, List.of()));
        assertEquals(DebugLine.MODIFIED, line(lines, "×2").colour());
        assertEquals(DebugLine.MODIFIED, line(lines, "40 of 45 tracks").colour());
    }

    /** A clip that does not loop stops itself at its end: finished, not paused. */
    @Test
    void aClipThatRanOutIsFinishedAndOneHeldIsPaused() {
        Playback ended = new Playback(CLIP, RIG, true, true, true, false, 2f, 2f, 1f, false, 45, 45, List.of());
        assertEquals(
                "  finished  2.00 / 2.00s  ×1", line(lines(ended), "finished").text());
        Playback held = new Playback(CLIP, RIG, true, true, true, false, 0.5f, 2f, 1f, true, 45, 45, List.of());
        DebugLine paused = line(lines(held), "paused");
        assertEquals(DebugLine.DIM, paused.colour());
    }

    /** Unreal writes {@code NULL}; this says which reference did not resolve, and that it is looked for again. */
    @Test
    void aClipOrARigThatDidNotResolveSaysWhich() {
        List<DebugLine> missing =
                lines(new Playback(CLIP, RIG, true, false, true, false, 0f, 0f, 1f, false, 0, 0, List.of()));
        assertEquals("Clip  walk  missing (retrying)", missing.getFirst().text());
        assertEquals(DebugLine.BAD, missing.getFirst().colour());
        assertFalse(
                text(missing).contains("playing") || text(missing).contains("paused"),
                "no playhead for a clip that is not there:\n" + text(missing));

        List<DebugLine> noRig =
                lines(new Playback(CLIP, "", true, true, false, true, 0f, 2f, 1f, true, 45, 0, List.of()));
        assertEquals(DebugLine.BAD, line(noRig, "no skeleton stated").colour());

        List<DebugLine> rigMissing =
                lines(new Playback(CLIP, RIG, true, true, false, true, 0f, 2f, 1f, true, 45, 0, List.of()));
        assertEquals(
                "  skeleton mc_man missing (retrying)",
                line(rigMissing, "skeleton").text());
    }

    @Test
    void aClipNotLookedUpYetIsNotCalledMissing() {
        List<DebugLine> lines =
                lines(new Playback(CLIP, RIG, false, false, false, true, 0f, 0f, 1f, false, 0, 0, List.of()));
        assertEquals(DebugLine.HEADING, lines.getFirst().colour());
        assertTrue(text(lines).contains("not looked up yet"), text(lines));
        assertFalse(text(lines).contains("missing"), text(lines));
    }

    @Test
    void nothingAssignedIsSaid() {
        List<DebugLine> lines =
                lines(new Playback("", RIG, true, false, true, true, 0f, 0f, 1f, false, 0, 0, List.of()));
        assertEquals("Clip  (none)", lines.getFirst().text());
        assertTrue(text(lines).contains("nothing assigned"), text(lines));
    }

    /** Unreal's {@code Active Notify States: N}, each by name, type and duration. */
    @Test
    void openNotifyStatesAreListed() {
        List<DebugLine> lines = lines(playing(
                0.4f,
                1f,
                true,
                45,
                List.of(
                        new OpenState("footstep_window", "es:trail", 0.3f),
                        new OpenState("es:sound", "es:sound", 0.5f))));
        assertEquals(DebugLine.HEADING, line(lines, "Notify states open: 2").colour());
        assertEquals(
                "  footstep_window  es:trail  0.30s",
                line(lines, "footstep_window").text());
        assertEquals(
                "  es:sound  0.50s",
                line(lines, "es:sound").text(),
                "a notify with no label of its own is named once, by its type");
    }

    // ---- F3 + E -------------------------------------------------------------------------------------------

    /** ⭐ One line on {@code F3 + E}: the clip and the window's playhead, in the window's colours. */
    @Test
    void theOverlayGetsOneLine() {
        assertEquals(
                List.of(new DebugLine("  walk  playing  1.23 / 2.00s  ×1  loop", DebugLine.WHITE)),
                brief(playing(1.234f, 1f, true, 45, List.of(new OpenState("footstep_window", "es:trail", 0.3f)))),
                "one line, open notify states and all");
        assertEquals(
                List.of(new DebugLine("  walk  playing  0.50 / 2.00s  ×2  loop", DebugLine.MODIFIED)),
                brief(playing(0.5f, 2f, true, 40, List.of())));
        assertEquals(
                DebugLine.DIM,
                brief(new Playback(CLIP, RIG, true, true, true, false, 0.5f, 2f, 1f, true, 45, 45, List.of()))
                        .getFirst()
                        .colour(),
                "paused is quiet");
    }

    /** And the reason for a bind pose, in a line too. */
    @Test
    void theOverlaySaysWhichReferenceDidNotResolve() {
        assertEquals(
                List.of(new DebugLine("  walk  missing (retrying)", DebugLine.BAD)),
                brief(new Playback(CLIP, RIG, true, false, true, false, 0f, 0f, 1f, false, 0, 0, List.of())));
        assertEquals(
                List.of(new DebugLine("  walk  skeleton mc_man missing (retrying)", DebugLine.BAD)),
                brief(new Playback(CLIP, RIG, true, true, false, true, 0f, 2f, 1f, true, 45, 0, List.of())));
        assertEquals(
                List.of(new DebugLine("  walk  no skeleton stated", DebugLine.BAD)),
                brief(new Playback(CLIP, "", true, true, false, true, 0f, 2f, 1f, true, 45, 0, List.of())));
        assertEquals(
                List.of(new DebugLine("  walk  not looked up yet", DebugLine.DIM)),
                brief(new Playback(CLIP, RIG, false, false, false, true, 0f, 0f, 1f, false, 0, 0, List.of())));
        assertEquals(
                List.of(new DebugLine("  no clip — the body holds its bind pose", DebugLine.DIM)),
                brief(new Playback("", RIG, true, false, true, true, 0f, 0f, 1f, false, 0, 0, List.of())));
    }
}
