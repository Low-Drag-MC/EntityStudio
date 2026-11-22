package com.lowdragmc.entitystudio.core.combo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What a press does to a combo — doc 57 §11.3, as {@link ComboRules} answers it from the graph, the move playing
 * and where its montage is.
 */
class ComboRulesTest {

    private static final GameplayTag LIGHT = GameplayTag.of("es_test.combo.light");
    private static final GameplayTag HEAVY = GameplayTag.of("es_test.combo.heavy");

    private final ComboGraph graph = new ComboGraph();
    private final ComboMove light1 = graph.addMove(new ComboMove().setName("Light1"));
    private final ComboMove light2 =
            graph.addMove(new ComboMove().setName("Light2").setFinisher(true));
    private final ComboMove heavy = graph.addMove(new ComboMove().setName("Heavy"));
    private final ComboMove heavyAlt = graph.addMove(new ComboMove().setName("HeavyAlt"));
    private final ComboLink enterLight = graph.addLink(new ComboLink(null, light1.id()).setInput(LIGHT));
    private final ComboLink nextLight = graph.addLink(
            new ComboLink(light1.id(), light2.id()).setInput(LIGHT).setWindow("next"));
    private final ComboLink enterHeavyAlt = graph.addLink(new ComboLink(null, heavyAlt.id()).setInput(HEAVY));
    private final ComboLink enterHeavy = graph.addLink(new ComboLink(null, heavy.id()).setInput(HEAVY));
    /** Light1's montage: its "next" window over 0.4…0.9, its cancel point at 0.6. */
    private final ComboWindows windows = ComboWindows.of(List.of(new ComboWindows.Window("next", 0.4f, 0.9f)), 0.6f);

    private ComboRules.Decision press(ComboMove current, float position, GameplayTag input) {
        return ComboRules.decide(graph, current, position, windows, p(input), link -> true, 0f);
    }

    private static ComboPress p(GameplayTag input) {
        return ComboPress.press(input);
    }

    @Test
    void nothingPlayingTheEntryStartsAMove() {
        ComboRules.Decision decision =
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, p(LIGHT), link -> true, 0f);
        assertEquals(ComboRules.Kind.NOW, decision.kind());
        assertSame(enterLight, decision.link());
    }

    @Test
    void aMovesOwnLinkGoesOnOnlyInsideItsWindowAndNotBeforeTheCancelPoint() {
        assertEquals(ComboRules.Kind.NONE, press(light1, 0.2f, LIGHT).kind(), "before the window: nothing");
        ComboRules.Decision early = press(light1, 0.5f, LIGHT);
        assertEquals(ComboRules.Kind.AT_CANCEL, early.kind(), "in the window, before the cancel point: waits");
        assertSame(nextLight, early.link());
        assertEquals(ComboRules.Kind.NOW, press(light1, 0.7f, LIGHT).kind(), "past the cancel point: at once");
        assertEquals(
                ComboRules.Kind.NONE,
                press(light1, 0.95f, LIGHT).kind(),
                "after the window, by default: nothing — the move plays out");
    }

    @Test
    void itsOwnKeyPastItsWindowsDoesWhatTheMoveSays() {
        light1.setLatePress(ComboLatePress.ENTRY);
        ComboRules.Decision over = press(light1, 0.95f, LIGHT);
        assertSame(enterLight, over.link(), "back to the entry: the chain over");
        assertEquals(ComboRules.Kind.NOW, over.kind());

        light1.setLatePress(ComboLatePress.SELF);
        ComboRules.Decision again = press(light1, 0.95f, LIGHT);
        assertSame(graph.selfLink(light1.id()), again.link(), "itself: the move over again");
        assertEquals(light1.id(), again.link().to());
        assertSame(again.link(), graph.link(again.link().id()), "named by an id every side finds");
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(
                                graph,
                                light1,
                                0.95f,
                                windows,
                                p(LIGHT),
                                link -> link != graph.selfLink(light1.id()),
                                0f)
                        .kind(),
                "and not when it may not be taken (cooldown)");
    }

    @Test
    void theKeyThatStartsAMoveFromTheEntryIsOneOfItsOwn() {
        // the heavy has no way of its own; the entry starts it with the heavy press
        assertEquals(ComboRules.Kind.NONE, press(heavy, 0.2f, HEAVY).kind(), "in its swing: nothing, not queued");
        assertEquals(
                ComboRules.Kind.NONE, press(heavy, 0.7f, HEAVY).kind(), "past its cancel point, by default: nothing");
        heavy.setLatePress(ComboLatePress.SELF);
        assertEquals(ComboRules.Kind.NONE, press(heavy, 0.2f, HEAVY).kind(), "itself, in its swing: still nothing");
        assertSame(graph.selfLink(heavy.id()), press(heavy, 0.7f, HEAVY).link(), "itself, past its cancel point");
        assertEquals(
                ComboRules.Kind.AT_CANCEL,
                press(heavy, 0.2f, LIGHT).kind(),
                "another key is another string's, waiting for the cancel point as ever");
    }

    @Test
    void aFinisherGoesBackToTheEntryForNothingButMayStartItselfOver() {
        heavy.setFinisher(true).setLatePress(ComboLatePress.ENTRY);
        assertEquals(ComboRules.Kind.NONE, press(heavy, 0.7f, HEAVY).kind(), "nothing new from the entry");
        heavy.setLatePress(ComboLatePress.SELF);
        assertSame(graph.selfLink(heavy.id()), press(heavy, 0.7f, HEAVY).link(), "its own way over");
    }

    @Test
    void aPressBetweenTwoWindowsDoesNothingAndAfterBothWhatTheMoveSays() {
        light1.setLatePress(ComboLatePress.ENTRY);
        ComboWindows twice = ComboWindows.of(
                List.of(new ComboWindows.Window("next", 0.2f, 0.3f), new ComboWindows.Window("next", 0.6f, 0.7f)),
                0.5f);
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, light1, 0.45f, twice, p(LIGHT), link -> true, 0f)
                        .kind(),
                "between them: not the chain over yet");
        assertSame(
                nextLight,
                ComboRules.decide(graph, light1, 0.65f, twice, p(LIGHT), link -> true, 0f)
                        .link());
        ComboRules.Decision late = ComboRules.decide(graph, light1, 0.75f, twice, p(LIGHT), link -> true, 0f);
        assertSame(enterLight, late.link(), "after both: the entry's");
        assertEquals(ComboRules.Kind.NOW, late.kind());
    }

    @Test
    void aLinkWhoseWindowTheMontageHasNotGotTakesNothingAndDoesNotRestart() {
        light1.setLatePress(ComboLatePress.ENTRY);
        ComboWindows renamed = ComboWindows.of(List.of(new ComboWindows.Window("chain", 0.4f, 0.9f)), 0.6f);
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, light1, 0.95f, renamed, p(LIGHT), link -> true, 0f)
                        .kind(),
                "its window never opens nor closes: not the chain over");
        assertEquals(
                ComboRules.Kind.AT_CANCEL,
                ComboRules.decide(graph, light1, 0.2f, renamed, p(HEAVY), link -> true, 0f)
                        .kind(),
                "another press still goes on from the entry");
    }

    @Test
    void aPressPastItsWindowsIsNothingUntilItsCancelPoint() {
        light1.setLatePress(ComboLatePress.ENTRY);
        ComboWindows early = ComboWindows.of(List.of(new ComboWindows.Window("next", 0.1f, 0.2f)), 0.6f);
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, light1, 0.4f, early, p(LIGHT), link -> true, 0f)
                        .kind(),
                "the window gone, the cancel point still to come");
        assertSame(
                enterLight,
                ComboRules.decide(graph, light1, 0.65f, early, p(LIGHT), link -> true, 0f)
                        .link());
    }

    @Test
    void aServersSlackTakesAPressJustOutsideTheWindow() {
        assertEquals(ComboRules.Kind.NONE, press(light1, 0.3f, LIGHT).kind());
        assertEquals(
                ComboRules.Kind.AT_CANCEL,
                ComboRules.decide(graph, light1, 0.3f, windows, p(LIGHT), link -> true, 0.15f)
                        .kind());
    }

    @Test
    void anotherStringTakesTheEntryAtTheCancelPointButNotFromAFinisher() {
        ComboRules.Decision heavyFromLight = press(light1, 0.2f, HEAVY);
        assertEquals(ComboRules.Kind.AT_CANCEL, heavyFromLight.kind());
        assertSame(enterHeavyAlt, heavyFromLight.link(), "the entry's first link for the input");
        assertEquals(ComboRules.Kind.NONE, press(light2, 0.9f, HEAVY).kind(), "a finisher takes nothing new");
        assertEquals(ComboRules.Kind.NONE, press(light2, 0.9f, LIGHT).kind());
    }

    @Test
    void theFirstLinkThatMayBeTakenIsTaken() {
        ComboRules.Decision decision =
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, p(HEAVY), link -> link != enterHeavyAlt, 0f);
        assertSame(enterHeavy, decision.link(), "the first one may not be taken: the next");
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, p(HEAVY), link -> false, 0f)
                        .kind(),
                "none may: nothing");
    }

    @Test
    void anOwnLinkOverTheWholeMoveHasNoWindowToBePast() {
        // the snow sword's heavies: "R → the slash, while R is the slash" over the whole stage, the next stage in a
        // window
        ComboLink whole = graph.addLink(new ComboLink(light1.id(), heavyAlt.id()).setInput(LIGHT));
        light1.setLatePress(ComboLatePress.ENTRY);
        assertSame(
                enterLight,
                ComboRules.decide(graph, light1, 0.95f, windows, p(LIGHT), link -> link != whole, 0f)
                        .link(),
                "past the next window, the whole-move way it may not take holding nothing back");
        assertSame(
                whole,
                ComboRules.decide(graph, light1, 0.95f, windows, p(LIGHT), link -> true, 0f)
                        .link(),
                "and taken whenever it may be");
    }

    @Test
    void anOwnLinkTheBodyMayNotTakeStillHoldsItsWindow() {
        light1.setLatePress(ComboLatePress.ENTRY);
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, light1, 0.7f, windows, p(LIGHT), link -> link != nextLight, 0f)
                        .kind(),
                "inside its window: nothing — not the entry's first stage");
        assertSame(
                enterLight,
                ComboRules.decide(graph, light1, 0.95f, windows, p(LIGHT), link -> link != nextLight, 0f)
                        .link(),
                "past it: what the move says");
    }

    @Test
    void aMovePicksItsCancelPointByNameOnAMontageThatMarksSeveral() {
        ComboWindows two = ComboWindows.of(
                List.of(new ComboWindows.Window("next", 0.2f, 0.9f)),
                List.of(new ComboWindows.CancelPoint("late", 0.7f), new ComboWindows.CancelPoint("early", 0.3f)),
                1.0f);
        assertEquals(0.3f, two.cancelPoint(""), "none picked: the earliest, whatever its name");
        assertEquals(0.7f, two.cancelPoint("late"));
        assertEquals(1.0f, two.cancelPoint("missing"), "a name the montage has not got: it plays out");
        assertEquals(false, two.marksCancelPoint("missing"));
        assertEquals(List.of("late", "early"), two.cancelPointNames());

        light1.setCancelPointName("late");
        try {
            assertEquals(
                    ComboRules.Kind.AT_CANCEL,
                    ComboRules.decide(graph, light1, 0.5f, two, p(LIGHT), link -> true, 0f)
                            .kind(),
                    "before its own point");
        } finally {
            light1.setCancelPointName("");
        }
        assertEquals(
                ComboRules.Kind.NOW,
                ComboRules.decide(graph, light1, 0.5f, two, p(LIGHT), link -> true, 0f)
                        .kind(),
                "past the earliest, which a move picking none goes on at");
    }

    @Test
    void aMontageThatMarksNoCancelPointPlaysOut() {
        assertEquals(false, ComboWindows.NONE.marksCancelPoint());
        assertEquals(true, windows.marksCancelPoint());
        assertEquals(0.6f, windows.cancelPoint());
    }

    @Test
    void aLinkTakesAPressOfATagUnderItsOwnAndAMovesOwnLinksComeFirst() {
        GameplayTag tap = GameplayTag.of("es_test.combo.tap");
        GameplayTag tapLight = GameplayTag.of("es_test.combo.tap.light");
        ComboGraph tree = new ComboGraph();
        ComboMove first = tree.addMove(new ComboMove().setName("First"));
        ComboMove second = tree.addMove(new ComboMove().setName("Second"));
        ComboLink entry = tree.addLink(new ComboLink(null, first.id()).setInput(tapLight));
        ComboLink own = tree.addLink(new ComboLink(first.id(), second.id()).setInput(tap));
        assertSame(
                entry,
                ComboRules.decide(tree, null, 0f, ComboWindows.NONE, p(tapLight), link -> true, 0f)
                        .link());
        assertSame(
                own,
                ComboRules.decide(tree, first, 0f, ComboWindows.NONE, p(tapLight), link -> true, 0f)
                        .link(),
                "the light tap is under the tap: the playing move's own link, before the entry's exact one");
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(tree, null, 0f, ComboWindows.NONE, p(tap), link -> true, 0f)
                        .kind(),
                "a tag above a link's does not reach it");
    }

    @Test
    void anImmediateLinkGoesOnAtOnceBeforeTheCancelPoint() {
        nextLight.setImmediate(true);
        try {
            ComboRules.Decision decision = press(light1, 0.5f, LIGHT);
            assertEquals(ComboRules.Kind.NOW, decision.kind(), "in the window, before the cancel point: at once");
            assertSame(nextLight, decision.link());
            assertEquals(ComboRules.Kind.NONE, press(light1, 0.2f, LIGHT).kind(), "still not outside its window");
        } finally {
            nextLight.setImmediate(false);
        }
    }

    @Test
    void anEmptyWindowNameIsTheWholeMove() {
        assertEquals(true, windows.isOpen("", 0f, 0f));
        assertEquals(false, windows.isOpen("missing", 0.5f, 0f));
    }

    /**
     * A charge's release links, tried in the graph's order: held long enough for the big one, the big one; between the
     * two, the small one; shorter than either, nothing — and a press of the key never takes a release link.
     */
    @Test
    void aReleaseTakesTheFirstReleaseLinkItWasHeldLongEnoughFor() {
        ComboMove charge = graph.addMove(new ComboMove().setName("Charge"));
        ComboMove big = graph.addMove(new ComboMove().setName("Big"));
        ComboMove small = graph.addMove(new ComboMove().setName("Small"));
        ComboLink bigLink = graph.addLink(new ComboLink(charge.id(), big.id())
                .setInput(HEAVY)
                .setTiming(ComboTiming.RELEASE)
                .setMinHeldSeconds(1.5f));
        ComboLink smallLink = graph.addLink(new ComboLink(charge.id(), small.id())
                .setInput(HEAVY)
                .setTiming(ComboTiming.RELEASE)
                .setMinHeldSeconds(0.5f));
        ComboWindows none = ComboWindows.of(List.of(), 0f);
        assertSame(bigLink, release(charge, none, 2f).link(), "held past both: the first in order");
        assertSame(smallLink, release(charge, none, 1f).link(), "held past the small one's only");
        assertEquals(ComboRules.Kind.NONE, release(charge, none, 0.2f).kind(), "let go too soon");
        ComboRules.Decision pressed = ComboRules.decide(graph, charge, 0f, none, p(HEAVY), link -> true, 0f);
        assertTrue(
                pressed.link() != bigLink && pressed.link() != smallLink,
                "a press takes no release link (here it is another string's press, the entry's)");
    }

    /** From nothing, a release link of the entry's starts its move; a hold never starts anything. */
    @Test
    void aReleaseStartsFromTheEntryAndAHoldDoesNot() {
        GameplayTag charged = GameplayTag.of("es_test.combo.charged");
        ComboMove slash = graph.addMove(new ComboMove().setName("Slash"));
        ComboLink fromNothing = graph.addLink(new ComboLink(null, slash.id())
                .setInput(charged)
                .setTiming(ComboTiming.RELEASE)
                .setMinHeldSeconds(1f));
        graph.addLink(new ComboLink(null, slash.id()).setInput(charged).setTiming(ComboTiming.HOLD));
        assertSame(
                fromNothing,
                ComboRules.decide(
                                graph, null, 0f, ComboWindows.NONE, ComboPress.release(charged, 1.2f), link -> true, 0f)
                        .link());
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, ComboPress.held(charged), link -> true, 0f)
                        .kind());
    }

    /** A hold link goes on while its window is open — at the cancel point before it, at once after — and not outside. */
    @Test
    void aHeldInputGoesOnInsideTheWindowOfAHoldLink() {
        ComboLink onHold = graph.addLink(new ComboLink(light1.id(), heavy.id())
                .setInput(LIGHT)
                .setTiming(ComboTiming.HOLD)
                .setWindow("next"));
        ComboPress held = ComboPress.held(LIGHT);
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, light1, 0.2f, windows, held, link -> true, 0f)
                        .kind(),
                "before its window");
        ComboRules.Decision early = ComboRules.decide(graph, light1, 0.5f, windows, held, link -> true, 0f);
        assertEquals(ComboRules.Kind.AT_CANCEL, early.kind());
        assertSame(onHold, early.link());
        assertEquals(
                ComboRules.Kind.NOW,
                ComboRules.decide(graph, light1, 0.7f, windows, held, link -> true, 0f)
                        .kind());
        assertSame(nextLight, press(light1, 0.7f, LIGHT).link(), "a press of the key still takes the press link");
    }

    /**
     * An input tag is its own key: {@code light.heavy} pressed as an input does not take a way of {@code light}'s, as it
     * does sent as a gameplay event.
     */
    @Test
    void anInputTagIsTakenOnlyByALinkOfThatVeryTag() {
        GameplayTag under = GameplayTag.of("es_test.combo.light.heavy");
        assertSame(
                enterLight,
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, p(under), link -> true, 0f)
                        .link(),
                "a gameplay event under the link's tag takes it");
        assertEquals(
                ComboRules.Kind.NONE,
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, ComboPress.inputPressed(under), link -> true, 0f)
                        .kind(),
                "an input tag under it does not");
        assertSame(
                enterLight,
                ComboRules.decide(graph, null, 0f, ComboWindows.NONE, ComboPress.inputPressed(LIGHT), link -> true, 0f)
                        .link());
    }

    private ComboRules.Decision release(ComboMove current, ComboWindows at, float heldSeconds) {
        return ComboRules.decide(graph, current, 0f, at, ComboPress.release(HEAVY, heldSeconds), link -> true, 0f);
    }
}
