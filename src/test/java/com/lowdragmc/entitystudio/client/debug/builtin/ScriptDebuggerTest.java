package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.count;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.texts;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Status;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Variable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * <b>What the Script section says</b> — from two copies' readings built by hand. What a reading carries off a
 * running script is {@code ScriptDebugGameTest}'s: building a graph needs the node registry.
 */
class ScriptDebuggerTest {

    private static final String REF = "file(./ldlib2/assets/estest/sword_combo.es_script.nbt)";
    private static final Function<String, String> TITLES =
            Map.of("a", "Delay", "b", "Delay", "c", "Retriggerable Delay")::get;

    private static ScriptDebugSnapshot copy(Status status, List<Variable> variables, List<String> latent) {
        return new ScriptDebugSnapshot(REF, status, true, variables, variables.size(), latent, 0, 0);
    }

    /** The window's lines. */
    private static List<DebugLine> lines(ScriptDebugSnapshot local, ScriptDebugSnapshot server) {
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.lines(local, server, TITLES, List.of(), lines);
        return lines;
    }

    /** {@code F3 + E}'s. */
    private static List<DebugLine> brief(ScriptDebugSnapshot local, ScriptDebugSnapshot server) {
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.brief(local, server, lines);
        return lines;
    }

    @Test
    void aScriptSaysItsStateAndEveryVariableMarkingTheExposedOnes() {
        List<Variable> variables = List.of(new Variable("speed", true, "5"), new Variable("hidden", false, "1"));
        List<DebugLine> lines =
                lines(copy(Status.BEGUN, variables, List.of()), copy(Status.BEGUN, variables, List.of()));
        String text = text(lines);
        assertEquals("Script  sword_combo  begun", lines.getFirst().text(), text);
        assertEquals(DebugLine.HEADING, lines.getFirst().colour());
        assertTrue(text.contains("Variables  (* exposed)"), text);
        assertEquals(DebugLine.WHITE, line(lines, "  speed* = 5").colour());
        assertEquals(DebugLine.WHITE, line(lines, "  hidden = 1").colour());
        assertFalse(text.contains("server") || text.contains("≠"), "two copies that agree say it once:\n" + text);
    }

    /**
     * ⭐ The bug class: a value one copy holds and the other does not — the server's first, it is the authority, and
     * this client's after it, the way every debugger sets two copies side by side.
     */
    @Test
    void aValueTheServerDoesNotShareIsSaidServerFirst() {
        List<DebugLine> lines = lines(
                copy(Status.BEGUN, List.of(new Variable("hp", false, "3")), List.of()),
                copy(Status.BEGUN, List.of(new Variable("hp", false, "7")), List.of()));
        assertEquals(new DebugLine("  hp = 7  ≠ this client: 3", DebugLine.MODIFIED), line(lines, "  hp = "));
    }

    /**
     * {@code F3 + E}: a body may carry several scripts, so the state as a line under the component's name — not a
     * heading of its own — and what differs.
     */
    @Test
    void theOverlaySaysTheStateAndWhatDiffers() {
        List<Variable> mine = List.of(new Variable("speed", true, "5"), new Variable("hp", false, "3"));
        List<Variable> theirs = List.of(new Variable("speed", true, "5"), new Variable("hp", false, "7"));
        List<DebugLine> lines = brief(copy(Status.BEGUN, mine, List.of("a")), copy(Status.BEGUN, theirs, List.of()));
        assertEquals(List.of("  sword_combo  begun", "  hp = 7  ≠ this client: 3"), texts(lines));
        assertEquals(DebugLine.WHITE, lines.getFirst().colour(), "a fact, not another heading");

        List<DebugLine> agreeing = brief(copy(Status.BEGUN, mine, List.of()), copy(Status.BEGUN, mine, List.of()));
        assertEquals(1, agreeing.size(), "nothing differs, the state alone:\n" + text(agreeing));
    }

    /** ⚠️ The overlay names a few differences and counts the rest: a script with a dozen counters would bury it. */
    @Test
    void theOverlayNamesAFewDifferencesAndCountsTheRest() {
        List<Variable> mine = new ArrayList<>();
        List<Variable> theirs = new ArrayList<>();
        for (int i = 0; i < ScriptDebugger.BRIEF_DIFFERENCES + 2; i++) {
            mine.add(new Variable("v" + i, false, "1"));
            theirs.add(new Variable("v" + i, false, "2"));
        }
        mine.add(new Variable("same", false, "0"));
        theirs.add(new Variable("same", false, "0"));
        List<DebugLine> lines = brief(copy(Status.BEGUN, mine, List.of()), copy(Status.BEGUN, theirs, List.of()));
        assertEquals(1 + ScriptDebugger.BRIEF_DIFFERENCES + 1, lines.size(), text(lines));
        assertEquals(ScriptDebugger.BRIEF_DIFFERENCES, count(lines, "≠ this client: 1"), text(lines));
        assertEquals(new DebugLine("  … 2 more differ", DebugLine.DIM), lines.getLast());
    }

    @Test
    void aScriptThatFailedOrDidNotResolveSaysSo() {
        List<DebugLine> failed = lines(copy(Status.FAILED, List.of(), List.of()), null);
        assertEquals("Script  sword_combo  FAILED", failed.getFirst().text());
        assertEquals(DebugLine.BAD, failed.getFirst().colour());
        assertEquals(DebugLine.BAD, line(failed, "a node threw on this client").colour());

        List<DebugLine> unresolved = lines(copy(Status.UNRESOLVED, List.of(), List.of()), null);
        assertEquals("Script  sword_combo  unresolved", unresolved.getFirst().text());
        assertEquals(DebugLine.BAD, unresolved.getFirst().colour());
        assertTrue(text(unresolved).contains("this client has no such script"), text(unresolved));
    }

    /** Begun here and not there: a Begin Play one side has not run — the server's state first. */
    @Test
    void aCopyThatStandsElsewhereOnTheServerSaysWhere() {
        ScriptDebugSnapshot local = copy(Status.BEGUN, List.of(), List.of());
        ScriptDebugSnapshot server = copy(Status.NOT_BEGUN, List.of(), List.of());
        assertEquals(
                List.of(new DebugLine("  sword_combo  not begun  ≠ this client: begun", DebugLine.MODIFIED)),
                brief(local, server));

        List<DebugLine> lines = lines(local, server);
        assertEquals("Script  sword_combo  not begun", lines.getFirst().text(), text(lines));
        assertEquals(new DebugLine("  ≠ this client: begun", DebugLine.MODIFIED), lines.get(1));
    }

    /** Unreal's latent actions, by the node each waits under — the server's, then this client's when they differ. */
    @Test
    void waitsAreNamedByTheirNodeAndThisClientsAreSaidWhenTheyDiffer() {
        List<DebugLine> lines = lines(
                copy(Status.BEGUN, List.of(), List.of("a", "b")), copy(Status.BEGUN, List.of(), List.of("a", "c")));
        DebugLine servers = line(lines, "latent:");
        assertEquals(new DebugLine("  latent: Delay, Retriggerable Delay", DebugLine.WHITE), servers);
        assertEquals(
                new DebugLine("    ≠ this client: Delay ×2", DebugLine.MODIFIED),
                lines.get(lines.indexOf(servers) + 1));

        List<DebugLine> agreeing = lines(
                copy(Status.BEGUN, List.of(), List.of("a", "b")), copy(Status.BEGUN, List.of(), List.of("a", "b")));
        assertEquals(0, count(agreeing, "≠"), text(agreeing));
    }

    /**
     * ⚠️⚠️ A reading names at most {@value ScriptDebugSnapshot#LATENT_CAP} waits, the first in uid order on either
     * side: past the server's cut there is nothing to compare with, and a wait there is not this client's alone.
     */
    @Test
    void waitsPastTheServersCapAreNotThisClientsAlone() {
        List<String> waits = new ArrayList<>();
        for (int i = 0; i < ScriptDebugSnapshot.LATENT_CAP + 4; i++) {
            waits.add(String.format("w%02d", i));
        }
        ScriptDebugSnapshot local = copy(Status.BEGUN, List.of(), waits);
        ScriptDebugSnapshot server = copy(Status.BEGUN, List.of(), waits.subList(0, ScriptDebugSnapshot.LATENT_CAP));
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.lines(local, server, uid -> "Delay", List.of(), lines);
        assertEquals(0, count(lines, "≠"), "the same waits, cut in the same place:\n" + text(lines));
        assertEquals(
                "  latent: Delay ×" + ScriptDebugSnapshot.LATENT_CAP,
                line(lines, "latent:").text());
    }

    /**
     * ⚠️ A server's list is cut at {@value ScriptDebugSnapshot#VARIABLE_CAP}: past its end there is nothing to compare
     * with, which is not the same as the server's graph not declaring the variable.
     */
    @Test
    void aVariablePastTheServersCutIsNotComparedButOneItDoesNotDeclareIs() {
        List<Variable> mine = List.of(new Variable("early", false, "1"), new Variable("late", false, "2"));
        ScriptDebugSnapshot cut = new ScriptDebugSnapshot(
                REF, Status.BEGUN, true, List.of(new Variable("early", false, "1")), 40, List.of(), 0, 0);
        List<DebugLine> lines = lines(copy(Status.BEGUN, mine, List.of()), cut);
        assertEquals(new DebugLine("  late = 2", DebugLine.WHITE), line(lines, "late"));

        ScriptDebugSnapshot whole = copy(Status.BEGUN, List.of(new Variable("early", false, "1")), List.of());
        List<DebugLine> other = lines(copy(Status.BEGUN, mine, List.of()), whole);
        assertEquals(
                "  late = (not declared)  ≠ this client: 2", line(other, "late").text());
    }

    /** A server that has no graph has no variables to differ in — the state line says why, once. */
    @Test
    void aServerWithoutTheScriptIsNotComparedVariableByVariable() {
        List<DebugLine> lines = lines(
                copy(Status.BEGUN, List.of(new Variable("hp", false, "3")), List.of("a")),
                copy(Status.UNRESOLVED, List.of(), List.of()));
        String text = text(lines);
        assertEquals(new DebugLine("Script  sword_combo  unresolved", DebugLine.BAD), lines.getFirst());
        assertEquals(new DebugLine("  ≠ this client: begun", DebugLine.MODIFIED), lines.get(1));
        assertEquals(DebugLine.BAD, line(lines, "the server has no such script").colour());
        assertEquals(DebugLine.WHITE, line(lines, "  hp = 3").colour());
        assertEquals(1, count(lines, "≠"), "the state is the one difference said:\n" + text);
        assertTrue(text.contains("  latent: Delay\n"), "this client's waits, uncompared:\n" + text);

        assertEquals(
                1,
                brief(
                                copy(Status.BEGUN, List.of(new Variable("hp", false, "3")), List.of()),
                                copy(Status.UNRESOLVED, List.of(), List.of()))
                        .size(),
                "and the overlay compares no variable");
    }

    @Test
    void tasksAndBoundEventsGiveTheServersCountFirst() {
        ScriptDebugSnapshot mine = new ScriptDebugSnapshot(REF, Status.BEGUN, true, List.of(), 0, List.of(), 1, 2);
        ScriptDebugSnapshot theirs = new ScriptDebugSnapshot(REF, Status.BEGUN, true, List.of(), 0, List.of(), 0, 2);
        DebugLine running = line(lines(mine, theirs), "tasks");
        assertEquals(new DebugLine("  tasks 0  ≠ this client: 1  ·  bound events 2", DebugLine.MODIFIED), running);
    }

    @Test
    void aSwitchedOffCopyIsSaidSoAndComparedAsPartOfItsState() {
        ScriptDebugSnapshot on = copy(Status.BEGUN, List.of(), List.of());
        ScriptDebugSnapshot off = new ScriptDebugSnapshot(REF, Status.NOT_BEGUN, false, List.of(), 0, List.of(), 0, 0);
        assertEquals(List.of(new DebugLine("  sword_combo  not begun, switched off", DebugLine.DIM)), brief(off, off));
        assertEquals(
                "  sword_combo  not begun, switched off  ≠ this client: begun",
                brief(on, off).getFirst().text());
    }

    @Test
    void customEventsAreListedInTheWindow() {
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.lines(copy(Status.BEGUN, List.of(), List.of()), null, TITLES, List.of("hit", "ping"), lines);
        assertEquals("  custom events: hit, ping", line(lines, "custom events").text());
    }

    @Test
    void withNeitherCopyThereIsNothingToSay() {
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.lines(null, null, TITLES, List.of(), lines);
        ScriptDebugger.brief(null, null, lines);
        assertTrue(lines.isEmpty());
    }

    /** This client's copy gone, the server's still read: shown, and said whose it is. */
    @Test
    void onlyTheServersCopyIsShownAsTheServers() {
        List<DebugLine> lines = new ArrayList<>();
        ScriptDebugger.lines(
                null, copy(Status.BEGUN, List.of(new Variable("hp", false, "7")), List.of()), TITLES, List.of(), lines);
        assertEquals("Script  sword_combo  begun", lines.getFirst().text());
        assertTrue(text(lines).contains("this client's copy is gone — the server's is shown"), text(lines));
        assertEquals("  hp = 7", line(lines, "hp").text());
    }
}
