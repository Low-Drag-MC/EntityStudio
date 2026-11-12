package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.count;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Condition;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Play;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Target;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Use;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Window;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SwitchOffConditions.Verdict;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>What the Motion Warping section says</b>, from a reading built by hand — the server's targets with this
 * client's where it holds them differently, the conditions with their verdicts, and the windows with their
 * phases. What the reading carries is {@code MotionWarpingDebugGameTest}'s.
 */
class MotionWarpingDebuggerTest {

    private static Target target(WarpTarget target) {
        return new Target(target.name(), WarpListing.target(target), WarpListing.agreement(target));
    }

    private static MotionWarpingDebugSnapshot reading(
            Use use, List<Target> targets, List<Condition> conditions, List<Play> plays) {
        return new MotionWarpingDebugSnapshot(use, use == Use.ANOTHER_WINS ? "weapon" : "", targets, conditions, plays);
    }

    /** A swing with one window warping toward {@code lunge} now, and one the playhead is not in. */
    private static List<Play> swinging() {
        return List.of(new Play(
                "file(./ldlib2/assets/x/montages/swing.es_montage.nbt)",
                0.42f,
                List.of(
                        new Window(
                                "#0 skew warp [0.10, 0.60)",
                                "lunge",
                                RootMotionModifier.Phase.ACTIVE,
                                "ACTIVE since 0.100"),
                        new Window("#1 scale [0.70, 0.90)", "", null, ""))));
    }

    @Test
    void theServersTargetsWindowsAndConditionsAreListed() {
        WarpTarget lunge = WarpTarget.at("lunge", 1, 2, 3);
        MotionWarpingDebugSnapshot server = reading(
                Use.READ,
                List.of(target(lunge)),
                List.of(
                        new Condition("lunge", "distance < 1.5 -> CANCEL_WARPING", Verdict.FALSE),
                        new Condition("lunge", "distance > 12.0 -> CANCEL_WARPING", Verdict.TRUE),
                        new Condition("ledge", "distance < 1.0 -> PAUSE_WARPING", Verdict.NOT_JUDGED)),
                swinging());
        List<DebugLine> lines = new ArrayList<>();
        MotionWarpingDebugger.lines(server, List.of(lunge), lines);
        String text = text(lines);

        assertTrue(text.contains("  " + WarpListing.target(lunge)), text);
        assertFalse(text.contains("this client"), "the two copies agree, so only one is said:\n" + text);
        assertEquals(DebugLine.WHITE, line(lines, "distance < 1.5").colour());
        assertTrue(text.contains("lunge: distance < 1.5 -> CANCEL_WARPING  → false"), text);
        // holding is the condition acting on its target now — the colour Unreal gives TRUE
        assertEquals(DebugLine.MODIFIED, line(lines, "→ true").colour());
        assertTrue(
                text.contains("ledge: distance < 1.0 -> PAUSE_WARPING  → not judged — no target of that name"), text);
        assertEquals(DebugLine.DIM, line(lines, "not judged").colour());

        assertTrue(text.contains("Windows  swing at 0.42s"), "the montage by its short name:\n" + text);
        DebugLine active = line(lines, "#0 skew warp");
        assertEquals("  #0 skew warp [0.10, 0.60) → lunge  ACTIVE since 0.100", active.text());
        assertEquals(DebugLine.MODIFIED, active.colour());
        DebugLine outside = line(lines, "#1 scale");
        assertEquals("  #1 scale [0.70, 0.90)", outside.text(), "a window the playhead is not in has no state");
        assertEquals(DebugLine.DIM, outside.colour());
        assertFalse(text.contains("never read"), "a read component says nothing about it:\n" + text);
    }

    /**
     * ⭐ A client holding a target differently is said under the server's — the server's first, this client's as
     * {@code ≠ this client: …}, the way every debugger sets two copies side by side — and a following target is
     * compared on what it follows, not on where each side last read it.
     */
    @Test
    void aTargetThisClientHoldsDifferentlyIsSaidUnderTheServers() {
        WarpTarget serverFixed = WarpTarget.at("fixed", 1, 2, 3);
        WarpTarget serverFollow = WarpTarget.following("follow", 7, "", true, OffsetDirection.WORLD, null, 0f)
                .withTransform(5, 0, 5, 0f);
        WarpTarget onlyServer = WarpTarget.at("late", 0, 0, 0);
        MotionWarpingDebugSnapshot server = reading(
                Use.READ, List.of(target(serverFixed), target(serverFollow), target(onlyServer)), List.of(), List.of());
        WarpTarget clientFixed = WarpTarget.at("fixed", 1, 2, 9);
        WarpTarget clientFollow = serverFollow.withTransform(6, 0, 5, 0f); // the entity moved on since
        WarpTarget onlyClient = WarpTarget.at("guess", 4, 4, 4);
        List<DebugLine> lines = new ArrayList<>();
        MotionWarpingDebugger.lines(server, List.of(clientFixed, clientFollow, onlyClient), lines);
        String text = text(lines);

        DebugLine servers = line(lines, WarpListing.target(serverFixed));
        assertEquals(DebugLine.WHITE, servers.colour());
        assertEquals(
                new DebugLine("    ≠ this client: " + WarpListing.target(clientFixed), DebugLine.MODIFIED),
                lines.get(lines.indexOf(servers) + 1),
                text);
        assertEquals(
                0,
                count(lines, WarpListing.target(clientFollow)),
                "the following target agrees, wherever each side last read it:\n" + text);
        DebugLine late = line(lines, WarpListing.target(onlyServer));
        assertEquals(
                new DebugLine("    ≠ this client: none of that name yet", DebugLine.MODIFIED),
                lines.get(lines.indexOf(late) + 1),
                text);
        assertTrue(
                text.contains(
                        "  guess: none on the server\n    ≠ this client: " + WarpListing.target(onlyClient) + "\n"),
                text);
    }

    @Test
    void aComponentNothingReadsSaysSo() {
        List<DebugLine> lines = new ArrayList<>();
        MotionWarpingDebugger.lines(reading(Use.ANOTHER_WINS, List.of(), List.of(), List.of()), List.of(), lines);
        DebugLine first = lines.getFirst();
        assertTrue(first.text().contains("never read") && first.text().contains("'weapon'"), first.text());
        assertEquals(DebugLine.BAD, first.colour());
        assertTrue(text(lines).contains("  none"), "and that it has no targets:\n" + text(lines));

        lines.clear();
        MotionWarpingDebugger.lines(reading(Use.NO_MOVER, List.of(), List.of(), List.of()), null, lines);
        assertTrue(lines.getFirst().text().contains("no mover drives this body"), text(lines));
    }

    /** A window with nothing to warp to is Unreal's Disabled, and the reason is the target the body lacks. */
    @Test
    void aWindowWithNoTargetOfItsNameSaysSo() {
        MotionWarpingDebugSnapshot server = reading(
                Use.READ,
                List.of(),
                List.of(),
                List.of(new Play(
                        "m",
                        Float.NaN,
                        List.of(new Window(
                                "#0 skew warp [0.00, 1.00)",
                                "missing",
                                RootMotionModifier.Phase.DISABLED,
                                "DISABLED")))));
        List<DebugLine> lines = new ArrayList<>();
        MotionWarpingDebugger.lines(server, List.of(), lines);
        DebugLine window = line(lines, "#0 skew warp");
        assertTrue(window.text().endsWith("the body has no target of that name"), window.text());
        assertEquals(DebugLine.BAD, window.colour());
        assertTrue(text(lines).contains("Windows  m\n"), "no position before a tick:\n" + text(lines));

        List<DebugLine> brief = new ArrayList<>();
        MotionWarpingDebugger.brief(server, List.of(), brief);
        assertEquals(
                List.of(new DebugLine(
                        "  no targets · #0 skew warp [0.00, 1.00) → missing — the body has no " + "target of that name",
                        DebugLine.BAD)),
                brief);
    }

    /** Nothing from the server yet: this client's own targets, said to be its own. */
    @Test
    void withoutAReadingTheClientsOwnTargetsAreShown() {
        List<DebugLine> lines = new ArrayList<>();
        MotionWarpingDebugger.lines(null, List.of(WarpTarget.at("mine", 1, 1, 1)), lines);
        assertEquals("Targets  (this client's)", lines.getFirst().text());
        assertTrue(text(lines).contains(WarpListing.target(WarpTarget.at("mine", 1, 1, 1))), text(lines));

        List<DebugLine> brief = new ArrayList<>();
        MotionWarpingDebugger.brief(null, List.of(WarpTarget.at("mine", 1, 1, 1)), brief);
        assertEquals(List.of(new DebugLine("  1 target  (this client's)", DebugLine.WHITE)), brief);

        lines.clear();
        MotionWarpingDebugger.lines(null, null, lines);
        MotionWarpingDebugger.brief(null, null, lines);
        assertEquals(List.of(), lines, "and nothing at all to say is nothing");
    }

    // ---- F3 + E -------------------------------------------------------------------------------------------

    /** ⭐ One line: whether it is read, how many targets, and the window warping now. */
    @Test
    void theOverlayGetsOneLine() {
        WarpTarget lunge = WarpTarget.at("lunge", 1, 2, 3);
        MotionWarpingDebugSnapshot server = reading(
                Use.READ,
                List.of(target(lunge)),
                List.of(new Condition("lunge", "distance < 1.5 -> CANCEL_WARPING", Verdict.FALSE)),
                swinging());
        List<DebugLine> brief = new ArrayList<>();
        MotionWarpingDebugger.brief(server, List.of(lunge), brief);
        assertEquals(
                List.of(new DebugLine("  1 target · warping #0 skew warp [0.10, 0.60) → lunge", DebugLine.MODIFIED)),
                brief);

        brief.clear();
        MotionWarpingDebugger.brief(
                reading(Use.READ, List.of(target(lunge)), List.of(), List.of()), List.of(lunge), brief);
        assertEquals(List.of(new DebugLine("  1 target", DebugLine.WHITE)), brief, "nothing warping: the count");

        brief.clear();
        MotionWarpingDebugger.brief(
                reading(Use.ANOTHER_WINS, List.of(target(lunge)), List.of(), List.of()), null, brief);
        assertEquals(1, brief.size());
        assertTrue(
                brief.getFirst().text().startsWith("  never read — the body reads 'weapon' · 1 target"),
                brief.getFirst().text());
        assertEquals(DebugLine.BAD, brief.getFirst().colour());

        brief.clear();
        MotionWarpingDebugger.brief(reading(Use.SWITCHED_OFF, List.of(), List.of(), List.of()), List.of(), brief);
        assertEquals(List.of(new DebugLine("  switched off · no targets", DebugLine.DIM)), brief);
    }

    /** The same disagreement as the window's, on the one line: the server's first, this client's after it. */
    @Test
    void theOverlaySaysWhenThisClientHoldsItsTargetsDifferently() {
        WarpTarget lunge = WarpTarget.at("lunge", 1, 2, 3);
        MotionWarpingDebugSnapshot server = reading(Use.READ, List.of(target(lunge)), List.of(), List.of());
        List<DebugLine> brief = new ArrayList<>();
        MotionWarpingDebugger.brief(server, List.of(WarpTarget.at("lunge", 1, 2, 9)), brief);
        assertEquals(
                List.of(new DebugLine("  1 target  ≠ this client: 1 target, held differently", DebugLine.MODIFIED)),
                brief);

        brief.clear();
        MotionWarpingDebugger.brief(server, List.of(lunge, WarpTarget.at("guess", 0, 0, 0)), brief);
        assertEquals("  1 target  ≠ this client: 2 targets", brief.getFirst().text());
    }
}
