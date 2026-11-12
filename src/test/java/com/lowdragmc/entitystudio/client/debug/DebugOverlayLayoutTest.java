package com.lowdragmc.entitystudio.client.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/**
 * {@link DebugOverlayLayout}: where the {@code F3 + E} cards go.
 *
 * <p>The screens are the ones people have: 960×540 is a 1080p window at GUI scale 2, 480×270 the same
 * window at the scale Minecraft picks for it on its own (4). Six pixels a character is the vanilla
 * font's average.
 */
class DebugOverlayLayoutTest {

    private static final ToIntFunction<String> WIDTH = text -> text.length() * 6;

    /** A card: a heading and {@code lines} lines of {@code chars} characters each. */
    private static List<DebugLine> card(String heading, int lines, int chars) {
        List<DebugLine> card = new ArrayList<>();
        card.add(new DebugLine(heading, DebugLine.HEADING));
        for (int i = 1; i < lines; i++) {
            card.add(new DebugLine("  " + "x".repeat(Math.max(0, chars - 2)), DebugLine.WHITE));
        }
        return card;
    }

    private static void assertSane(List<DebugOverlayLayout.Placed> placed, int screenWidth, int screenHeight) {
        for (int i = 0; i < placed.size(); i++) {
            DebugOverlayLayout.Placed card = placed.get(i);
            assertTrue(
                    card.boxLeft() >= 0 && card.boxRight() <= screenWidth,
                    "card " + i + " runs off the side: " + card.boxLeft() + ".." + card.boxRight());
            assertTrue(
                    card.boxTop() >= 0 && card.boxBottom() <= screenHeight,
                    "card " + i + " runs off the top or bottom: " + card.boxTop() + ".." + card.boxBottom());
            for (DebugLine line : card.lines()) {
                assertTrue(
                        WIDTH.applyAsInt(line.text()) <= card.width(), "a line is wider than its card: " + line.text());
            }
            for (int j = i + 1; j < placed.size(); j++) {
                assertFalse(card.overlaps(placed.get(j)), "cards " + i + " and " + j + " overlap");
            }
        }
    }

    @Test
    void onAWideScreenEachSideSitsSideBySideAgainstItsOwnEdge() {
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(
                List.of(card("You: Dev", 12, 30), card("Looking at: Pig", 6, 26)),
                List.of(card("You: Dev", 30, 38), card("Looking at: Pig", 30, 38)),
                960,
                540,
                WIDTH);

        assertEquals(4, placed.size());
        assertSane(placed, 960, 540);
        DebugOverlayLayout.Placed you = placed.get(0);
        DebugOverlayLayout.Placed yourMover = placed.get(2);
        DebugOverlayLayout.Placed itsMover = placed.get(3);
        assertEquals(DebugOverlayLayout.MARGIN, you.x(), "yours starts where the overlay always has");
        assertEquals(
                960 - DebugOverlayLayout.MARGIN,
                yourMover.x() + yourMover.width(),
                "your mover is against the right edge");
        assertEquals(ComponentDebugger.Side.RIGHT, yourMover.side());
        assertEquals(yourMover.y(), itsMover.y(), "the two movers side by side, not stacked");
        assertTrue(itsMover.x() < yourMover.x(), "what you look at goes inward from yours");
    }

    @Test
    void onANarrowScreenCardsStackRatherThanOverlap() {
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(
                List.of(card("You: Dev", 8, 30), card("Looking at: Pig", 4, 26)),
                List.of(card("You: Dev", 12, 38), card("Looking at: Pig", 8, 38)),
                480,
                270,
                WIDTH);

        assertEquals(4, placed.size());
        assertSane(placed, 480, 270);
        assertNotEquals(placed.get(0).y(), placed.get(1).y(), "the ability cards stacked first");
    }

    @Test
    void stackedCardsShareTheHeightSoALongOneCannotPushTheOtherOff() {
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(
                List.of(card("You: Dev", 8, 30), card("Looking at: Pig", 4, 26)),
                List.of(card("You: Dev", 60, 38), card("Looking at: Pig", 10, 38)),
                480,
                270,
                WIDTH);

        assertSane(placed, 480, 270);
        List<DebugOverlayLayout.Placed> right = placed.stream()
                .filter(card -> card.side() == ComponentDebugger.Side.RIGHT)
                .toList();
        assertEquals(2, right.size(), "both movers are there");
        assertEquals(
                "Looking at: Pig",
                right.get(1).lines().getFirst().text(),
                "and the second still starts with whose it is");
        assertEquals(10, right.get(1).lines().size(), "the short one got all it needed");
        assertTrue(
                right.get(0).lines().getLast().text().startsWith("  … "),
                "the long one says it was cut: "
                        + right.get(0).lines().getLast().text());
    }

    @Test
    void aCardTallerThanTheScreenSaysHowMuchIsMissing() {
        List<DebugOverlayLayout.Placed> placed =
                DebugOverlayLayout.layout(List.of(), List.of(card("You: Dev", 50, 30)), 960, 208, WIDTH);

        assertSane(placed, 960, 208);
        List<DebugLine> lines = placed.getFirst().lines();
        int room = (208 - 2 * DebugOverlayLayout.MARGIN) / DebugOverlayLayout.LINE;
        assertEquals(room, lines.size());
        assertEquals("  … " + (50 - (room - 1)) + " more lines", lines.getLast().text());
    }

    @Test
    void withNoRoomForEitherSideTheLinesWrapToHalfTheScreenEach() {
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(
                List.of(card("You: Dev", 5, 60)), List.of(card("You: Dev", 5, 60)), 320, 240, WIDTH);

        assertEquals(2, placed.size());
        assertSane(placed, 320, 240);
    }

    @Test
    void aLongLineWrapsUnderItsOwnIndent() {
        DebugLine line =
                new DebugLine("  modes: es:walking, es:falling, es:swimming, es:flying, es:gliding", DebugLine.DIM);
        List<DebugLine> wrapped = DebugOverlayLayout.wrap(line, 150, WIDTH);

        assertTrue(wrapped.size() > 1);
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < wrapped.size(); i++) {
            String text = wrapped.get(i).text();
            assertTrue(WIDTH.applyAsInt(text) <= 150, "too wide: " + text);
            assertTrue(text.startsWith(i == 0 ? "  m" : "      "), "wrong indent: '" + text + "'");
            assertEquals(DebugLine.DIM, wrapped.get(i).colour());
            words.append(' ').append(text.strip());
        }
        assertEquals(line.text().strip(), words.toString().strip(), "no word lost or split");
    }

    @Test
    void aWordLongerThanAnyLineIsCutWhereItStopsFitting() {
        DebugLine line = new DebugLine("  " + "a".repeat(80), DebugLine.WHITE);
        List<DebugLine> wrapped = DebugOverlayLayout.wrap(line, 120, WIDTH);

        int letters = 0;
        for (DebugLine piece : wrapped) {
            assertTrue(WIDTH.applyAsInt(piece.text()) <= 120, "too wide: " + piece.text());
            letters += piece.text().strip().length();
        }
        assertEquals(80, letters, "every letter is still there");
    }
}
