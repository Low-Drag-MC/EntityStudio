package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.count;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot.Other;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>What the collider debugger says</b> — the window's lines and {@code F3 + E}'s one, from readings built by
 * hand: the server's, and this client's beside it. What a reading carries off a live volume is
 * {@code ColliderDebugGameTest}'s.
 */
class ColliderDebuggerTest {

    private static final String NO_POSE = "its bone has no pose this tick";

    /** A hurt box on its profile, on, in the world, reporting overlaps, holding {@code overlaps}. */
    private static ColliderDebugSnapshot hurtBox(String outOfWorld, List<Other> overlaps) {
        return new ColliderDebugSnapshot(
                "es:hurt_box",
                "es:hurt",
                "hand_r",
                "sphere, radius 0.50",
                true,
                0,
                false,
                outOfWorld,
                true,
                outOfWorld.isEmpty(),
                overlaps.size(),
                overlaps,
                0,
                List.of(),
                3);
    }

    /**
     * What {@code ColliderReading.brief} takes of a hurt box — the counts and none of the lists, names or shape:
     * this client's copy as {@code F3 + E} reads it.
     */
    private static ColliderDebugSnapshot hurtBoxBrief(String outOfWorld, int overlapCount) {
        return new ColliderDebugSnapshot(
                "es:hurt_box",
                "es:hurt",
                "hand_r",
                "",
                true,
                0,
                false,
                outOfWorld,
                true,
                outOfWorld.isEmpty(),
                overlapCount,
                List.of(),
                0,
                List.of(),
                -1);
    }

    /** A blade on the attack-volume profile: switch off, {@code leases} windows borrowing it. */
    private static ColliderDebugSnapshot blade(int leases, boolean overridden) {
        boolean on = leases > 0 && !overridden;
        return new ColliderDebugSnapshot(
                "es:attack_volume",
                "es:attack",
                "",
                "capsule, radius 0.10, half height 0.60",
                false,
                leases,
                overridden,
                on ? "" : "switched off",
                true,
                on,
                0,
                List.of(),
                0,
                List.of(),
                -1);
    }

    private static List<Other> pigs(int count) {
        List<Other> pigs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            pigs.add(new Other(100 + i, "Pig", ""));
        }
        return pigs;
    }

    // ---- the window ---------------------------------------------------------------------------------

    @Test
    void aColliderSaysItsProfileThatItIsOnAndWhatItOverlaps() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(
                hurtBox("", List.of(new Other(12, "Zombie", ""), new Other(40, "rex", "blade"))), null, lines);
        String text = text(lines);
        assertEquals(
                "Profile  es:hurt_box  type es:hurt  bone hand_r",
                lines.getFirst().text(),
                text);
        assertEquals(DebugLine.HEADING, lines.getFirst().colour());
        assertEquals("  sphere, radius 0.50", lines.get(1).text(), "its size, under its profile:\n" + text);
        assertTrue(text.contains("  collision on\n"), text);
        assertTrue(text.contains("  in world\n"), text);
        assertTrue(text.contains("  overlapping 2\n    Zombie #12\n    rex #40 › blade\n"), text);
        assertTrue(text.contains("last overlap began 3 ticks ago"), text);
        assertTrue(!text.contains("server") && !text.contains("≠"), "one copy, nothing to compare:\n" + text);
    }

    /** ⭐ The blade an attack window lit: on, and saying it is on only because it is borrowed. */
    @Test
    void aBorrowedBladeSaysItIsBorrowed() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(blade(1, false), null, lines);
        DebugLine collision = line(lines, "collision");
        assertEquals("  collision on — borrowed ×1 (switch off)", collision.text());
        assertEquals(DebugLine.MODIFIED, collision.colour());

        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(blade(1, false), null, brief);
        assertEquals(
                List.of(new DebugLine("  es:attack_volume · borrowed ×1 · 0 overlaps", DebugLine.MODIFIED)), brief);
    }

    /** ⚠️ Off although borrowed — a write during the window wins over it — is said, not left to be guessed. */
    @Test
    void aWriteThatOverrulesTheBorrowIsSaid() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(blade(2, true), null, lines);
        DebugLine collision = line(lines, "collision");
        assertTrue(collision.text().startsWith("  collision off — borrowed ×2, overruled"), collision.text());
        assertEquals(DebugLine.MODIFIED, collision.colour());
        // off is why it is out of the world: expected, so quiet
        assertEquals(DebugLine.DIM, line(lines, "out of world").colour());

        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(blade(2, true), null, brief);
        assertEquals(
                "  es:attack_volume · off (borrowed ×2, overruled)",
                brief.getFirst().text());
    }

    /** On and out of the world is the bad one, with its reason; off and out is just off. */
    @Test
    void onAndOutOfTheWorldIsBad() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(hurtBox(NO_POSE, List.of()), null, lines);
        DebugLine world = line(lines, "out of world");
        assertEquals("  out of world: " + NO_POSE, world.text());
        assertEquals(DebugLine.BAD, world.colour());
        assertTrue(text(lines).contains("overlap events on, noticing nothing: it is out of the world"), text(lines));

        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(hurtBox(NO_POSE, List.of()), null, brief);
        assertEquals(List.of(new DebugLine("  es:hurt_box · on, out of world: " + NO_POSE, DebugLine.BAD)), brief);

        brief.clear();
        ColliderDebugger.brief(blade(0, false), null, brief);
        assertEquals(List.of(new DebugLine("  es:attack_volume · off", DebugLine.DIM)), brief);
    }

    // ---- two copies -----------------------------------------------------------------------------------

    /**
     * ⭐⭐ <b>Where the two copies disagree, both are said</b> — the server's as it would be said alone, this client's
     * under it as {@code ≠ this client: …} — and where they agree, once. The case: a dedicated server poses no
     * joint, so its copy of a bone's volume is out of the world while this client's, posed, is in it.
     */
    @Test
    void whereTheTwoCopiesDisagreeBothAreSaidTheServersFirst() {
        List<Other> inside = List.of(new Other(12, "Zombie", ""));
        ColliderDebugSnapshot server = hurtBox(NO_POSE, List.of());
        ColliderDebugSnapshot client = hurtBox("", inside);
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(server, client, lines);
        String text = text(lines);

        DebugLine servers = line(lines, "out of world");
        assertEquals("  out of world: " + NO_POSE, servers.text(), "the server's, as it is said alone");
        assertEquals(DebugLine.BAD, servers.colour(), "in the colour it has alone");
        DebugLine clients = lines.get(lines.indexOf(servers) + 1);
        assertEquals(
                new DebugLine("    ≠ this client: in world", DebugLine.MODIFIED),
                clients,
                "this client's right under it, a step in:\n" + text);

        // a fact of several lines: this client's all a step in
        assertTrue(
                text.contains("  overlap events on, noticing nothing: it is out of the world\n"
                        + "    ≠ this client: overlapping 1\n      Zombie #12\n"),
                text);
        assertEquals(DebugLine.MODIFIED, line(lines, "      Zombie #12").colour());
        // and what both say is said once, unmarked
        assertEquals(1, count(lines, "collision on"), text);
        assertEquals(1, count(lines, "Profile"), text);
        assertTrue(!text.contains("server:"), "the server's is not labelled — it is the one said first:\n" + text);

        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(server, hurtBoxBrief("", 1), brief);
        assertEquals(1, brief.size(), "one line, whatever differs");
        assertEquals(
                new DebugLine(
                        "  es:hurt_box · on, out of world: " + NO_POSE + "  ≠ this client: on · 1 overlap",
                        DebugLine.BAD),
                brief.getFirst(),
                "bad stays bad when the copies disagree as well");
    }

    /** A disagreement on a line that is otherwise fine is worth the colour every disagreement has. */
    @Test
    void onTheOverlayADisagreementIsMarked() {
        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(hurtBox("", List.of()), hurtBoxBrief("", 1), brief);
        assertEquals(
                List.of(new DebugLine(
                        "  es:hurt_box · on · 0 overlaps  ≠ this client: on · 1 overlap", DebugLine.MODIFIED)),
                brief);
    }

    /**
     * ⚠️ {@code F3 + E} reads this client's copy with {@code ColliderReading.brief}, which has no lists, names or
     * shape: set beside the server's full reading it must agree wherever the counts do.
     */
    @Test
    void aBriefCopyAgreesWithTheServersFullReadingOnTheCounts() {
        ColliderDebugSnapshot server = hurtBox("", List.of(new Other(7, "Pig", ""), new Other(9, "rex", "blade")));
        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(server, hurtBoxBrief("", 2), brief);
        assertEquals(List.of(new DebugLine("  es:hurt_box · on · 2 overlaps", DebugLine.WHITE)), brief);
    }

    /** A fact one copy says nothing of — ignoring nothing — is set against the other's as "nothing". */
    @Test
    void aFactOnlyOneCopyHasIsSetAgainstNothing() {
        ColliderDebugSnapshot server = hurtBox("", List.of());
        ColliderDebugSnapshot client = new ColliderDebugSnapshot(
                "es:hurt_box",
                "es:hurt",
                "hand_r",
                "sphere, radius 0.50",
                true,
                0,
                false,
                "",
                true,
                true,
                0,
                List.of(),
                1,
                pigs(1),
                3);
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(server, client, lines);
        assertTrue(text(lines).contains("  ignoring nothing\n    ≠ this client: ignoring Pig #100\n"), text(lines));
        assertEquals(DebugLine.DIM, line(lines, "  ignoring nothing").colour());
        assertEquals(DebugLine.MODIFIED, line(lines, "≠ this client: ignoring").colour());

        lines.clear();
        ColliderDebugger.lines(client, server, lines);
        assertTrue(text(lines).contains("  ignoring Pig #100\n    ≠ this client: ignoring nothing\n"), text(lines));
    }

    /**
     * ⚠️ Overlaps are compared by <b>what</b> was met, not by its name: a dedicated server names a vanilla mob in
     * its own language, and a list that differed only in that would be marked on every server that is not ours.
     */
    @Test
    void overlapsAreComparedByWhatWasMetNotByName() {
        ColliderDebugSnapshot server = hurtBox("", List.of(new Other(7, "Pig", ""), new Other(9, "rex", "blade")));
        ColliderDebugSnapshot client = hurtBox("", List.of(new Other(7, "猪", ""), new Other(9, "rex", "blade")));
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(server, client, lines);
        String text = text(lines);
        assertTrue(!text.contains("≠"), "the same two things, named in two languages, agree:\n" + text);
        assertTrue(text.contains("    Pig #7\n"), "and the server's names are the ones shown:\n" + text);

        List<DebugLine> brief = new ArrayList<>();
        ColliderDebugger.brief(server, client, brief);
        assertEquals("  es:hurt_box · on · 2 overlaps", brief.getFirst().text());
    }

    /** No server reading yet: this client's copy alone, unmarked — the surface says the server is pending. */
    @Test
    void withoutAServerReadingThisClientsCopyIsShownAlone() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(null, hurtBox("", List.of()), lines);
        String text = text(lines);
        assertTrue(text.contains("  collision on\n") && text.contains("  overlapping nothing\n"), text);
        assertTrue(!text.contains("server") && !text.contains("≠"), text);
    }

    @Test
    void noReadingIsNoLines() {
        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(null, null, lines);
        ColliderDebugger.brief(null, null, lines);
        assertEquals(List.of(), lines);
    }

    // ---- caps -------------------------------------------------------------------------------------------

    /**
     * ⚠️ A trigger in a crowd: the reading carries sixteen and the count, the window names eight and counts the
     * rest — and the count is the volume's, not the list's.
     */
    @Test
    void longListsAreCappedAndCounted() {
        List<Other> crowd = pigs(20);
        ColliderDebugSnapshot snapshot = new ColliderDebugSnapshot(
                "es:trigger",
                "es:trigger",
                "",
                "sphere, radius 1.50",
                true,
                0,
                false,
                "",
                true,
                true,
                crowd.size(),
                crowd,
                crowd.size(),
                crowd,
                -1);
        assertEquals(ColliderDebugSnapshot.LISTED, snapshot.overlaps().size(), "the reading keeps sixteen");
        assertEquals(ColliderDebugSnapshot.LISTED, snapshot.ignored().size());
        assertEquals(20, snapshot.overlapCount(), "and the whole count");

        List<DebugLine> lines = new ArrayList<>();
        ColliderDebugger.lines(snapshot, null, lines);
        String text = text(lines);
        assertTrue(text.contains("  overlapping 20\n"), text);
        assertEquals(ColliderDebugger.NAMED, count(lines, "    Pig #"), text);
        assertTrue(text.contains("    … 12 more\n"), text);
        DebugLine ignoring = line(lines, "ignoring");
        assertTrue(ignoring.text().startsWith("  ignoring Pig #100, Pig #101,"), ignoring.text());
        assertTrue(ignoring.text().endsWith("Pig #107 … 12 more"), ignoring.text());
        assertTrue(!text.contains("last overlap began"), "never began, never said:\n" + text);
    }

    @Test
    void aVolumeOnNoEntityIsNamedByItsPart() {
        assertEquals("Shield", ColliderDebugger.name(new Other(-1, "", "Shield")));
        assertEquals("rex #4", ColliderDebugger.name(new Other(4, "rex", "")));
        assertEquals("rex #4 › Shield", ColliderDebugger.name(new Other(4, "rex", "Shield")));
    }
}
