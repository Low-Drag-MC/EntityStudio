package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * <b>What a press does to a combo</b> — doc 57 §11.3, as {@link ComboRules} answers it from the graph, the move playing
 * and where its montage is.
 */
class ComboRulesTest {

    private static final GameplayTag LIGHT = GameplayTag.of("es_test.combo.light");
    private static final GameplayTag HEAVY = GameplayTag.of("es_test.combo.heavy");

    private final ComboGraph graph = new ComboGraph();
    private final ComboMove light1 = graph.addMove(new ComboMove().setName("Light1").setCancelAt(0.6f));
    private final ComboMove light2 = graph.addMove(new ComboMove().setName("Light2").setCancelAt(0.6f).setFinisher(true));
    private final ComboMove heavy = graph.addMove(new ComboMove().setName("Heavy").setCancelAt(0.5f));
    private final ComboMove heavyAlt = graph.addMove(new ComboMove().setName("HeavyAlt"));
    private final ComboLink enterLight = graph.addLink(new ComboLink(null, light1.id()).setInput(LIGHT));
    private final ComboLink nextLight = graph.addLink(new ComboLink(light1.id(), light2.id()).setInput(LIGHT)
            .setWindow("next"));
    private final ComboLink enterHeavyAlt = graph.addLink(new ComboLink(null, heavyAlt.id()).setInput(HEAVY));
    private final ComboLink enterHeavy = graph.addLink(new ComboLink(null, heavy.id()).setInput(HEAVY));
    /** Light1's montage: its "next" window over 0.4…0.9. */
    private final ComboWindows windows = ComboWindows.of(List.of(new ComboWindows.Window("next", 0.4f, 0.9f)));

    private ComboRules.Decision press(ComboMove current, float position, GameplayTag input) {
        return ComboRules.decide(graph, current, position, windows, input, link -> true, 0f);
    }

    @Test
    void nothingPlayingTheEntryStartsAMove() {
        ComboRules.Decision decision = ComboRules.decide(graph, null, 0f, ComboWindows.NONE, LIGHT, link -> true, 0f);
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
        assertEquals(ComboRules.Kind.NONE, press(light1, 0.95f, LIGHT).kind(), "after the window: nothing");
    }

    @Test
    void aServersSlackTakesAPressJustOutsideTheWindow() {
        assertEquals(ComboRules.Kind.NONE, press(light1, 0.3f, LIGHT).kind());
        assertEquals(ComboRules.Kind.AT_CANCEL,
                ComboRules.decide(graph, light1, 0.3f, windows, LIGHT, link -> true, 0.15f).kind());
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
        ComboRules.Decision decision = ComboRules.decide(graph, null, 0f, ComboWindows.NONE, HEAVY,
                link -> link != enterHeavyAlt, 0f);
        assertSame(enterHeavy, decision.link(), "the first one may not be taken: the next");
        assertEquals(ComboRules.Kind.NONE, ComboRules.decide(graph, null, 0f, ComboWindows.NONE, HEAVY,
                link -> false, 0f).kind(), "none may: nothing");
    }

    @Test
    void aMoveWithOwnLinksForTheInputThatMayNotBeTakenDoesNothing() {
        assertEquals(ComboRules.Kind.NONE, ComboRules.decide(graph, light1, 0.7f, windows, LIGHT,
                link -> link != nextLight, 0f).kind(), "its own link says all there is — not the entry's first stage");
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
        assertSame(entry, ComboRules.decide(tree, null, 0f, ComboWindows.NONE, tapLight, link -> true, 0f).link());
        assertSame(own, ComboRules.decide(tree, first, 0f, ComboWindows.NONE, tapLight, link -> true, 0f).link(),
                "the light tap is under the tap: the playing move's own link, before the entry's exact one");
        assertEquals(ComboRules.Kind.NONE,
                ComboRules.decide(tree, null, 0f, ComboWindows.NONE, tap, link -> true, 0f).kind(),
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
}
