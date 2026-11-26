package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.builtin.ControllerDebugger.Steering;
import com.lowdragmc.entitystudio.client.debug.builtin.InputContextDebugger.BindingRow;
import com.lowdragmc.entitystudio.client.debug.builtin.InputContextDebugger.Header;
import com.lowdragmc.entitystudio.client.debug.builtin.InputContextDebugger.Standing;
import com.lowdragmc.entitystudio.client.debug.builtin.PlayerInputDebugger.ActionRow;
import com.lowdragmc.entitystudio.client.debug.builtin.PlayerInputDebugger.ContextRow;
import com.lowdragmc.entitystudio.client.debug.builtin.PlayerInputDebugger.Stack;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime.BindingStatus;
import com.lowdragmc.entitystudio.core.debug.ControllerDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What the input and controller debuggers say, from plain data built by hand — the lines {@code F3 + E} and
 * the window draw. What the input runtime records for them is {@code ESInputRuntimeDebugTest}'s; what the server
 * reads off a controller is {@code ControllerDebugGameTest}'s.
 */
class InputDebuggersTest {

    /** Another player's input, as all three sections word it. */
    private static final DebugLine ALEX_S = new DebugLine("  input is made on Alex's client", DebugLine.DIM);
    /** A mob's. */
    private static final DebugLine SERVER_S =
            new DebugLine("  input is made on the server, where no key is read", DebugLine.DIM);

    // ------------------------------------------------------------------------------------------- player input

    private static final PlayerInputDebugger.Steering LISTENING =
            new PlayerInputDebugger.Steering(2, 2, 1234, false, true, true, false);

    /** The player input section speaks the player's language: read here in the English the game carries. */
    @BeforeAll
    static void english() {
        EsEnglish.speak();
    }

    @AfterAll
    static void languageBack() {
        EsEnglish.restore();
    }

    private static Stack stack() {
        return new Stack(
                ViewPerspective.THIRD_PERSON_BACK,
                true,
                EnumSet.of(VanillaInteraction.BREAK_BLOCK),
                List.of(
                        new ContextRow("aim", 10, 1, 0, 1, PerspectiveFilter.THIRD_PERSON, true),
                        new ContextRow("es_default_controls", 0, 3, 1, 1, PerspectiveFilter.ANY, true),
                        new ContextRow("scope", 5, 1, 1, 0, PerspectiveFilter.FIRST_PERSON, false)),
                List.of(
                        new ActionRow("es_jump", TriggerEvent.TRIGGERED, 0.25f, "true", "Hold:0.10/0.40"),
                        new ActionRow("es_move", TriggerEvent.NONE, 0f, "X=0.000 Y=0.000", "")));
    }

    private static List<DebugLine> playerInput(InputMadeOn madeOn, PlayerInputDebugger.Steering steering) {
        List<DebugLine> lines = new ArrayList<>();
        PlayerInputDebugger.lines(madeOn, "Alex", steering, stack(), lines);
        return lines;
    }

    private static List<DebugLine> playerInputBrief(InputMadeOn madeOn, PlayerInputDebugger.Steering steering) {
        List<DebugLine> lines = new ArrayList<>();
        PlayerInputDebugger.brief(madeOn, steering, stack().actions(), lines);
        return lines;
    }

    @Test
    void aSteeredPlayerInputSaysWhoListensTheStackAndEveryAction() {
        List<DebugLine> lines = playerInput(InputMadeOn.THIS_CLIENT, LISTENING);
        String text = text(lines);
        assertTrue(text.contains("steered from this client · 2 Input Action entries listen"), text);
        assertTrue(text.contains("last request #1234"), text);
        assertTrue(text.contains("This Client's Input"), "headed in our own words:\n" + text);
        assertTrue(text.contains("Third Person (Back) · mouse taken"), text);
        assertTrue(text.contains("vanilla off: Break Block (left click a block)"), text);
        // Unreal's "Context: <name> | Priority: <n> | … Registration Count: <n>", with where the pushes came from
        assertTrue(text.contains("aim  p=10  ×1  graph"), text);
        assertTrue(
                text.contains("Default Controls  p=0  ×3  component, graph, code ×1"),
                "a built-in by its name:\n" + text);
        assertEquals(DebugLine.DIM, line(lines, "scope").colour(), "a context off in this perspective is quiet");
        assertTrue(line(lines, "scope").text().contains("off in this perspective (First Person only)"), text);
        // Unreal's "Action: <name> - <event> - <seconds> (<value>)  Triggers: …"
        DebugLine jump = line(lines, "Jump  ");
        assertEquals("  Jump  Triggered  0.250s  (true)  Triggers: Hold:0.10/0.40", jump.text());
        assertEquals(PlayerInputDebugger.colour(TriggerEvent.TRIGGERED), jump.colour(), "Unreal's green");
        assertEquals(DebugLine.DIM, line(lines, "Move  ").colour(), "an action doing nothing is quiet");
    }

    /** The silent failure: steered, and nothing listening — so nothing is asked of the mover. */
    @Test
    void aPlayerInputNothingListensToSaysNoRequestIsMade() {
        List<DebugLine> lines = playerInput(
                InputMadeOn.THIS_CLIENT,
                new PlayerInputDebugger.Steering(0, 0, Integer.MIN_VALUE, false, true, true, true));
        DebugLine silent = line(lines, "no Input Action entry listens");
        assertEquals(DebugLine.BAD, silent.colour());
        assertTrue(text(lines).contains("no request made yet"), text(lines));
    }

    @Test
    void anInterruptedSteeringSaysSo() {
        List<DebugLine> lines = playerInput(
                InputMadeOn.THIS_CLIENT, new PlayerInputDebugger.Steering(1, 1, 50, true, true, true, true));
        assertEquals(
                DebugLine.MODIFIED,
                line(lines, "steering interrupted after #50").colour());
    }

    /**
     * The count is of entries, not of what listens: one script with eight Input Action entries is one listener, and
     * once read "1 Input Action entry listens". Something listening that is not a script's entry is said as that.
     */
    @Test
    void theListenerCountIsOfEntriesNotScripts() {
        List<DebugLine> eight = playerInput(
                InputMadeOn.THIS_CLIENT, new PlayerInputDebugger.Steering(1, 8, 9, false, true, true, true));
        assertTrue(text(eight).contains("steered from this client · 8 Input Action entries listen"), text(eight));
        List<DebugLine> one = playerInput(
                InputMadeOn.THIS_CLIENT, new PlayerInputDebugger.Steering(1, 1, 9, false, true, true, true));
        assertTrue(text(one).contains("· 1 Input Action entry listens"), text(one));
        List<DebugLine> code = playerInput(
                InputMadeOn.THIS_CLIENT, new PlayerInputDebugger.Steering(2, 0, 9, false, true, true, true));
        DebugLine byCode = line(code, "none of them a script's Input Action entry");
        assertEquals(DebugLine.WHITE, byCode.colour(), "listened to, so a request is made: not a fault");
    }

    /**
     * {@code F3 + E}: one line of steering and what is firing, indented as every fact is — the overlay names the
     * component above it. The stack and the quiet actions are the window's.
     */
    @Test
    void theOverlayGetsTheSteeringAndTheActionsDoingSomething() {
        assertEquals(
                List.of(
                        new DebugLine("  2 listening · last request #1234", DebugLine.WHITE),
                        new DebugLine(
                                "  Jump  Triggered  0.250s  (true)  Triggers: Hold:0.10/0.40",
                                PlayerInputDebugger.colour(TriggerEvent.TRIGGERED))),
                playerInputBrief(InputMadeOn.THIS_CLIENT, LISTENING));

        assertEquals(
                new DebugLine("  no Input Action entry listens — no request is made", DebugLine.BAD),
                playerInputBrief(
                                InputMadeOn.THIS_CLIENT,
                                new PlayerInputDebugger.Steering(0, 0, 7, false, true, true, false))
                        .getFirst(),
                "the silent failure is on the overlay too");
    }

    /**
     * One keyboard, one set of actions: a second player input on the body is handed none, and says its steering
     * alone — the same actions twice on one card would read as two keyboards.
     */
    @Test
    void theActionsAreSaidUnderOnePlayerInputOnly() {
        List<DebugLine> lines = new ArrayList<>();
        PlayerInputDebugger.brief(InputMadeOn.THIS_CLIENT, LISTENING, List.of(), lines);
        assertEquals(List.of(new DebugLine("  2 listening · last request #1234", DebugLine.WHITE)), lines);
    }

    /**
     * On a body this client does not make the input for: one dim line in the window and nothing after it — none of
     * this machine's keys, though they were handed in — and nothing at all on {@code F3 + E}.
     */
    @Test
    void aPlayerInputMadeElsewhereSaysWhereAndStops() {
        assertEquals(List.of(ALEX_S), playerInput(InputMadeOn.THEIR_CLIENT, LISTENING));
        assertEquals(List.of(SERVER_S), playerInput(InputMadeOn.SERVER, LISTENING));
        assertEquals(List.of(), playerInputBrief(InputMadeOn.THEIR_CLIENT, LISTENING));
        assertEquals(List.of(), playerInputBrief(InputMadeOn.SERVER, LISTENING));
    }

    /** This client's own body with nothing steering it here is a fault — said on both surfaces, and only it. */
    @Test
    void thisClientsOwnBodyNotSteeredFromHereIsAFault() {
        List<DebugLine> lines = playerInput(InputMadeOn.NOT_STEERED, LISTENING);
        assertEquals(1, lines.size(), text(lines));
        assertEquals(DebugLine.BAD, lines.getFirst().colour());
        assertTrue(
                lines.getFirst().text().startsWith("  not steered from this client"),
                lines.getFirst().text());
        assertEquals(lines, playerInputBrief(InputMadeOn.NOT_STEERED, LISTENING));
    }

    @Test
    void onlyInputMadeElsewhereHasAnElsewhereLine() {
        assertEquals(ALEX_S, InputMadeOn.THEIR_CLIENT.elsewhere("Alex"));
        assertThrows(IllegalStateException.class, () -> InputMadeOn.THIS_CLIENT.elsewhere("me"));
        assertTrue(InputMadeOn.NOT_STEERED.onThisClient() && InputMadeOn.THIS_CLIENT.onThisClient());
        assertFalse(InputMadeOn.THEIR_CLIENT.onThisClient() || InputMadeOn.SERVER.onThisClient());
    }

    /** {@code FInputActionValue::ToString}, by value type. */
    @Test
    void aValueIsWrittenAsUnrealWritesIt() {
        assertEquals("true", PlayerInputDebugger.value(InputValue.of(true)));
        assertEquals("false", PlayerInputDebugger.value(InputValue.of(false)));
        assertEquals("0.500", PlayerInputDebugger.value(new InputValue(0.5f, 0f, 0f, InputValueType.AXIS1)));
        assertEquals("X=0.000 Y=1.000", PlayerInputDebugger.value(new InputValue(0f, 1f, 0f, InputValueType.AXIS2)));
        assertEquals(
                "X=1.000 Y=-1.000 Z=0.250",
                PlayerInputDebugger.value(new InputValue(1f, -1f, 0.25f, InputValueType.AXIS3)));
    }

    // ----------------------------------------------------------------------------------------- input context

    private static Header header(
            Standing standing, boolean resolved, int pushed, int components, int graphs, boolean live) {
        return new Header(
                "es_default_controls",
                standing,
                resolved,
                "Alex",
                pushed,
                components,
                graphs,
                0,
                PerspectiveFilter.ANY,
                live);
    }

    private static List<BindingRow> rows() {
        return List.of(
                new BindingRow("Jump", "es_jump", BindingStatus.LIVE, "", "", false, "Hold:0.10/0.40"),
                new BindingRow("Attack/Destroy", "attack", BindingStatus.LIVE, "", "", true, ""),
                new BindingRow("Sneak", "es_sneak", BindingStatus.MASKED, "mounted", "dismount", false, ""),
                new BindingRow("C", "prone", BindingStatus.UNRESOLVED_ACTION, "", "", false, ""));
    }

    private static List<BindingStatus> statuses() {
        return rows().stream().map(BindingRow::status).toList();
    }

    private static List<DebugLine> context(Header header, List<BindingRow> rows) {
        List<DebugLine> lines = new ArrayList<>();
        InputContextDebugger.lines(header, rows, lines);
        return lines;
    }

    private static List<DebugLine> contextBrief(Header header, List<BindingStatus> statuses) {
        List<DebugLine> lines = new ArrayList<>();
        InputContextDebugger.brief(header, statuses, lines);
        return lines;
    }

    @Test
    void aPushedContextSaysWhatEachOfItsBindingsDoes() {
        List<DebugLine> lines = context(header(Standing.PUSHED, true, 2, 1, 1, true), rows());
        String text = text(lines);
        DebugLine pushed = line(lines, "pushed ×2");
        assertEquals("  pushed ×2 — by this component, a graph", pushed.text());
        assertEquals(DebugLine.MODIFIED, pushed.colour(), "a context claimed twice is worth a colour");
        assertTrue(text.contains("priority 0 · any perspective"), text);
        assertEquals(
                "  Jump → es_jump  live  Triggers: Hold:0.10/0.40",
                line(lines, "Jump →").text());
        DebugLine heldOver = line(lines, "Attack/Destroy");
        assertTrue(heldOver.text().contains("held over — deaf until the key is let go"), heldOver.text());
        assertEquals(DebugLine.MODIFIED, heldOver.colour());
        // Unreal's "OVERRIDDEN BY ctx:action"
        DebugLine masked = line(lines, "Sneak");
        assertTrue(masked.text().contains("masked by mounted:dismount"), masked.text());
        assertEquals(DebugLine.DIM, masked.colour());
        DebugLine unresolved = line(lines, "C → prone");
        assertTrue(unresolved.text().contains("the key is still taken from every context below"), unresolved.text());
        assertEquals(DebugLine.BAD, unresolved.colour());
    }

    /** A key bound to no action on purpose is a swallowed key, not a fault: dim, and said as what it does. */
    @Test
    void aBindingToNoActionSaysItSwallowsItsKey() {
        List<DebugLine> lines = context(
                header(Standing.PUSHED, true, 1, 1, 0, true),
                List.of(new BindingRow("Jump", "", BindingStatus.NO_ACTION, "", "", false, "")));
        DebugLine swallowed = line(lines, "Jump →");
        assertEquals(
                "  Jump → (no action)  swallowed — taken from every context below, and does nothing", swallowed.text());
        assertEquals(DebugLine.DIM, swallowed.colour());
    }

    @Test
    void aContextOffInThisPerspectiveSaysItMasksNothing() {
        List<DebugLine> lines = context(
                header(Standing.PUSHED, true, 1, 1, 0, false),
                List.of(new BindingRow("Jump", "es_jump", BindingStatus.CONTEXT_OFF, "", "", false, "")));
        assertEquals(
                DebugLine.MODIFIED,
                line(lines, "off in this perspective — binds nothing, masks nothing")
                        .colour());
        assertEquals(DebugLine.WHITE, line(lines, "pushed ×1").colour(), "claimed once is the normal case");
    }

    /** The ways one does nothing at all, each said. */
    @Test
    void aContextThatDoesNothingSaysWhy() {
        List<DebugLine> lines = context(header(Standing.NOT_PUSHED, false, 0, 0, 0, false), List.of());
        assertEquals(
                DebugLine.BAD,
                line(lines, "missing — this client cannot find it").colour());
        assertFalse(text(lines).contains("not pushed —"), "missing says why it is not pushed:\n" + text(lines));

        lines = context(header(Standing.NOT_PUSHED, true, 0, 0, 0, true), rows());
        assertEquals(
                DebugLine.MODIFIED,
                line(lines, "not pushed — one missing when it was asked for").colour());
        assertTrue(
                text(lines).contains("Bindings  (not pushed)"), "what it would bind is still listed:\n" + text(lines));

        lines = context(header(Standing.SWITCHED_OFF, true, 0, 0, 0, true), rows());
        assertEquals(DebugLine.DIM, line(lines, "switched off — not pushed").colour());

        assertEquals(
                List.of(new DebugLine("  names no context — pushes nothing", DebugLine.BAD)),
                context(
                        new Header("", Standing.NAMES_NOTHING, false, "Alex", 0, 0, 0, 0, PerspectiveFilter.ANY, false),
                        List.of()));
    }

    /**
     * Switched off is not "not pushed" when another claim pushes the same context: its bindings are live, and the
     * section says so rather than that it is gone.
     */
    @Test
    void aSwitchedOffContextOthersPushSaysSoAndWhatItsBindingsDo() {
        Header header = header(Standing.SWITCHED_OFF, true, 2, 0, 0, true);
        List<DebugLine> lines = context(header, rows());
        String text = text(lines);
        assertEquals(
                new DebugLine("  switched off — pushed ×2 by others", DebugLine.MODIFIED), line(lines, "switched off"));
        assertFalse(text.contains("not pushed"), text);
        assertTrue(text.contains("Bindings\n"), "in the stack, so its bindings as the runtime made them:\n" + text);
        assertEquals(
                "  Jump → es_jump  live  Triggers: Hold:0.10/0.40",
                line(lines, "Jump →").text());

        assertEquals(
                List.of(new DebugLine("  es_default_controls  switched off — pushed ×2 by others", DebugLine.MODIFIED)),
                contextBrief(header, List.of()));
        assertEquals(
                List.of(new DebugLine("  es_default_controls  switched off", DebugLine.DIM)),
                contextBrief(header(Standing.SWITCHED_OFF, false, 0, 0, 0, false), List.of()),
                "and alone, off — its asset not looked up for the overlay, so not called missing");
    }

    /**
     * A context on a body whose input is made elsewhere: the player input section's line, in its words — dim, on a
     * mob as on another player, since neither is wrong — nothing after it, and nothing on {@code F3 + E}.
     */
    @Test
    void aContextOnABodyWhoseInputIsMadeElsewhereSaysWhereInThePlayerInputsWords() {
        assertEquals(List.of(ALEX_S), context(header(Standing.THEIR_CLIENT, false, 0, 0, 0, false), rows()));
        assertEquals(List.of(SERVER_S), context(header(Standing.INERT, true, 0, 0, 0, true), rows()));
        assertEquals(
                playerInput(InputMadeOn.SERVER, LISTENING),
                context(header(Standing.INERT, true, 0, 0, 0, true), rows()),
                "one wording for a mob");
        assertEquals(List.of(), contextBrief(header(Standing.THEIR_CLIENT, false, 0, 0, 0, false), statuses()));
        assertEquals(List.of(), contextBrief(header(Standing.INERT, true, 0, 0, 0, true), statuses()));
    }

    /** {@code F3 + E}: one line each, since a body can carry several — indented as every fact is. */
    @Test
    void theOverlayGetsOneLineAContext() {
        assertEquals(
                List.of(new DebugLine(
                        "  es_default_controls  p=0  2/4 bindings live  (an action is missing)", DebugLine.BAD)),
                contextBrief(header(Standing.PUSHED, true, 1, 1, 0, true), statuses()));
        assertEquals(
                List.of(new DebugLine("  es_default_controls  missing", DebugLine.BAD)),
                contextBrief(header(Standing.NOT_PUSHED, false, 0, 0, 0, true), List.of()));
        assertEquals(
                List.of(new DebugLine("  es_default_controls  not pushed yet", DebugLine.MODIFIED)),
                contextBrief(header(Standing.NOT_PUSHED, true, 0, 0, 0, true), List.of()));
        assertEquals(
                "  es_default_controls  p=0  off in this perspective",
                contextBrief(header(Standing.PUSHED, true, 1, 1, 0, false), statuses())
                        .getFirst()
                        .text());
        assertEquals(
                List.of(new DebugLine("  names no context", DebugLine.BAD)),
                contextBrief(
                        new Header("", Standing.NAMES_NOTHING, false, "Alex", 0, 0, 0, 0, PerspectiveFilter.ANY, false),
                        List.of()));
    }

    // -------------------------------------------------------------------------------------------- controller

    /**
     * The mistake the controller section is for: a lock taken on the server's copy of a player's controller —
     * the counter is up, the player walks on.
     */
    @Test
    void onAPlayerALockOnTheServerIsAFault() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(
                InputMadeOn.THIS_CLIENT,
                "Steve",
                Steering.THIS_ONE,
                90f,
                -12.5f,
                2,
                0,
                new ControllerDebugSnapshot(1, 0),
                lines);
        String text = text(lines);
        assertTrue(text.contains("yaw 90.0  pitch -12.5"), text);
        assertTrue(text.contains("steers this body"), text);
        assertEquals(DebugLine.MODIFIED, line(lines, "move locked ×2").colour());
        assertEquals(DebugLine.DIM, line(lines, "look free").colour());
        assertTrue(text.contains("/es lock reset frees them all"), text);
        DebugLine fault = line(lines, "the server's copy holds move ×1, look ×0");
        assertEquals(DebugLine.BAD, fault.colour());
        assertTrue(fault.text().contains("Client Ignore Move / Look Input"), fault.text());
    }

    @Test
    void onAPlayerWithNoServerLockThereIsNoFault() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(
                InputMadeOn.THIS_CLIENT,
                "Steve",
                Steering.THIS_ONE,
                0f,
                0f,
                0,
                0,
                new ControllerDebugSnapshot(0, 0),
                lines);
        assertTrue(lines.stream().noneMatch(line -> line.colour() == DebugLine.BAD), text(lines));
        assertFalse(text(lines).contains("/es lock reset"), "nothing to reset:\n" + text(lines));
    }

    /** This client's own player with no mover predicting it still holds its locks here — its view lock counts. */
    @Test
    void onThisClientsPlayerNotSteeredTheLocksAreStillThisClients() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(InputMadeOn.NOT_STEERED, "Steve", Steering.THIS_ONE, 0f, 0f, 0, 1, null, lines);
        assertTrue(text(lines).contains("Locks  (made on this client)"), text(lines));
        assertEquals(DebugLine.MODIFIED, line(lines, "look locked ×1").colour());
    }

    /** Any other body's input is made on the server: its locks are the server's, and one here stops nothing. */
    @Test
    void onAnyOtherBodyTheServersLocksCountAndOneHereIsAFault() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(
                InputMadeOn.SERVER, "Pig", Steering.ANOTHER, 0f, 0f, 1, 0, new ControllerDebugSnapshot(0, 1), lines);
        assertEquals(DebugLine.SERVER_ONLY, line(lines, "look locked ×1").colour());
        assertEquals(DebugLine.DIM, line(lines, "move free").colour(), "the server's move count is the one shown");
        assertEquals(
                DebugLine.BAD,
                line(lines, "this client's copy holds move ×1, look ×0").colour());
        assertEquals(
                DebugLine.MODIFIED,
                line(lines, "another mount's controller steers this body").colour());
    }

    /** Another player's locks are on their client: the input sections' line, and nothing of this client's counts. */
    @Test
    void onAnotherPlayerTheLocksAreTheirs() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(InputMadeOn.THEIR_CLIENT, "Alex", Steering.THIS_ONE, 0f, 0f, 3, 0, null, lines);
        assertTrue(lines.contains(ALEX_S), text(lines));
        assertTrue(lines.stream().noneMatch(line -> line.text().contains("locked")), text(lines));

        List<DebugLine> brief = new ArrayList<>();
        ControllerDebugger.brief(InputMadeOn.THEIR_CLIENT, Steering.THIS_ONE, 0f, 0f, 3, 0, null, brief);
        assertEquals(
                List.of(new DebugLine("  aim 0.0, 0.0", DebugLine.WHITE)),
                brief,
                "the aim — the body's rotation, which every client has — and none of this client's locks");
    }

    /** {@code F3 + E}: the aim and the locks that count in one line, and the faults the window gives. */
    @Test
    void theOverlayGetsOneControllerLineAndItsFaults() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.brief(
                InputMadeOn.THIS_CLIENT, Steering.THIS_ONE, 90f, 0f, 2, 0, new ControllerDebugSnapshot(0, 1), lines);
        assertEquals(new DebugLine("  aim 90.0, 0.0 · move locked ×2", DebugLine.MODIFIED), lines.getFirst());
        assertEquals(2, lines.size(), text(lines));
        assertEquals(DebugLine.BAD, lines.get(1).colour(), "the server's lock on a player is still said");

        lines.clear();
        ControllerDebugger.brief(
                InputMadeOn.SERVER, Steering.ANOTHER, 0f, 0f, 0, 0, new ControllerDebugSnapshot(0, 1), lines);
        assertEquals(
                List.of(new DebugLine("  aim 0.0, 0.0 · look locked ×1 · not steering", DebugLine.MODIFIED)),
                lines,
                "a mob's locks are the server's");
    }

    /** Waiting for the server: nothing about the server, and no fault guessed. */
    @Test
    void noServerReadingSaysNothingOfTheServer() {
        List<DebugLine> lines = new ArrayList<>();
        ControllerDebugger.lines(InputMadeOn.SERVER, "Pig", Steering.NONE, 0f, 0f, 0, 0, null, lines);
        String text = text(lines);
        assertTrue(text.contains("nothing steers this body"), text);
        assertFalse(text.contains("free") || text.contains("locked"), text);
        assertTrue(lines.stream().noneMatch(line -> line.colour() == DebugLine.BAD), text);
    }
}
