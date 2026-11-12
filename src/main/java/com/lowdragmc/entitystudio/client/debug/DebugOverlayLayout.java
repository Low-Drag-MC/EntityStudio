package com.lowdragmc.entitystudio.client.debug;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * <b>Where the {@code F3 + E} overlay's cards go</b> — one card per body per side: the left-hand
 * components (an ability system) down the left edge, the right-hand ones (a mover) down the right, the
 * way vanilla's own F3 screen splits game from system.
 *
 * <p>⚠️⚠️ <b>Measured, never assumed.</b> The first overlay put its second column at a fixed 210
 * pixels, which a long attribute line ran straight through — and a mover card is taller and wider
 * than any ability card, so a second side made assuming worse. Every width here is the text's own,
 * and the arrangement is the first of these that fits the screen, most spread out first:
 *
 * <ol>
 *   <li>each side's cards side by side;</li>
 *   <li>the left side's stacked, the right side's still side by side — ability cards are the short
 *       ones, so they are the cheaper to stack;</li>
 *   <li>the other way round;</li>
 *   <li>both stacked;</li>
 *   <li>and when not even that fits, both stacked with the lines wrapped to half the screen each.</li>
 * </ol>
 *
 * <p>A card taller than the room it was given ends in "… N more lines" rather than off the bottom
 * of the screen, and stacked cards share the height fairly — a long first card cannot push the one
 * under it off the screen entirely, which is what naive stacking does to "Looking at".
 *
 * <p>Pure arithmetic over a width function, so it is tested without a font or a window
 * ({@code DebugOverlayLayoutTest}).
 */
public final class DebugOverlayLayout {

    /** From the screen's edge to a card's text — where the first overlay drew, and vanilla's F3. */
    public static final int MARGIN = 4;
    /** A card's background beyond its text, on the sides and the top. */
    public static final int PAD = 2;
    /** Between two cards' backgrounds. */
    public static final int GAP = 6;
    /** One line of text. */
    public static final int LINE = 10;
    /**
     * The widest a line runs before it wraps, when the screen has room. A mover card's vectors and
     * field lists want about this much; a screen without it gets the narrower wrap of the last
     * arrangement instead.
     */
    public static final int WRAP = 320;
    /** The narrowest a line is wrapped to however little room there is. */
    public static final int MIN_WRAP = 90;

    private DebugOverlayLayout() {}

    /**
     * One card where it will be drawn.
     *
     * @param x     where its text starts
     * @param y     where its first line is
     * @param width how wide its text is
     * @param lines what it says, wrapped and clipped — exactly what is drawn
     */
    public record Placed(int x, int y, int width, List<DebugLine> lines, ComponentDebugger.Side side) {

        public int boxLeft() {
            return x - PAD;
        }

        public int boxRight() {
            return x + width + PAD;
        }

        public int boxTop() {
            return y - PAD;
        }

        public int boxBottom() {
            return y + lines.size() * LINE;
        }

        /** Whether two cards' backgrounds share a pixel. */
        public boolean overlaps(Placed other) {
            return boxLeft() < other.boxRight()
                    && other.boxLeft() < boxRight()
                    && boxTop() < other.boxBottom()
                    && other.boxTop() < boxBottom();
        }
    }

    private enum Stack {
        COLUMNS,
        STACKED
    }

    private record Arrangement(Stack left, Stack right) {}

    private static final List<Arrangement> PREFERRED = List.of(
            new Arrangement(Stack.COLUMNS, Stack.COLUMNS),
            new Arrangement(Stack.STACKED, Stack.COLUMNS),
            new Arrangement(Stack.COLUMNS, Stack.STACKED),
            new Arrangement(Stack.STACKED, Stack.STACKED));

    /**
     * Places every card.
     *
     * @param left  the left side's cards, the edge-most first — yourself, then what you look at
     * @param right the right side's, in the same order; the first goes against the right edge
     * @param width how wide a string is drawn, in the same units as the screen
     */
    public static List<Placed> layout(
            List<List<DebugLine>> left,
            List<List<DebugLine>> right,
            int screenWidth,
            int screenHeight,
            ToIntFunction<String> width) {
        int usable = Math.max(1, screenWidth - 2 * MARGIN);
        int wrap = Math.max(1, Math.min(WRAP, usable));
        List<List<DebugLine>> leftCards = wrapAll(left, wrap, width);
        List<List<DebugLine>> rightCards = wrapAll(right, wrap, width);

        Arrangement chosen = null;
        for (Arrangement candidate : PREFERRED) {
            if (span(leftCards, candidate.left(), width)
                            + between(leftCards, rightCards)
                            + span(rightCards, candidate.right(), width)
                    <= usable) {
                chosen = candidate;
                break;
            }
        }
        if (chosen == null) {
            // no room for both at their own width: half the screen each, and the lines wrap to it
            chosen = new Arrangement(Stack.STACKED, Stack.STACKED);
            int share = leftCards.isEmpty() || rightCards.isEmpty()
                    ? usable
                    : (usable - between(leftCards, rightCards)) / 2;
            int squeezed = Math.max(MIN_WRAP, share);
            leftCards = wrapAll(left, squeezed, width);
            rightCards = wrapAll(right, squeezed, width);
        }

        int maxLines = Math.max(1, (screenHeight - 2 * MARGIN) / LINE);
        List<Placed> placed = new ArrayList<>();
        place(
                leftCards,
                chosen.left(),
                ComponentDebugger.Side.LEFT,
                screenWidth,
                screenHeight,
                maxLines,
                width,
                placed);
        place(
                rightCards,
                chosen.right(),
                ComponentDebugger.Side.RIGHT,
                screenWidth,
                screenHeight,
                maxLines,
                width,
                placed);
        return placed;
    }

    /** How much text-space a side takes across the screen. */
    private static int span(List<List<DebugLine>> cards, Stack stack, ToIntFunction<String> width) {
        int span = 0;
        for (int i = 0; i < cards.size(); i++) {
            int cardWidth = widthOf(cards.get(i), width);
            span = stack == Stack.STACKED ? Math.max(span, cardWidth) : span + cardWidth + (i == 0 ? 0 : 2 * PAD + GAP);
        }
        return span;
    }

    /** What separates the two sides' text, when there are two sides. */
    private static int between(List<List<DebugLine>> left, List<List<DebugLine>> right) {
        return left.isEmpty() || right.isEmpty() ? 0 : 2 * PAD + GAP;
    }

    private static void place(
            List<List<DebugLine>> cards,
            Stack stack,
            ComponentDebugger.Side side,
            int screenWidth,
            int screenHeight,
            int maxLines,
            ToIntFunction<String> width,
            List<Placed> into) {
        if (cards.isEmpty()) {
            return;
        }
        boolean right = side == ComponentDebugger.Side.RIGHT;
        if (stack == Stack.COLUMNS || cards.size() == 1) {
            // the first card against the edge, the next one inward from it
            int edge = right ? screenWidth - MARGIN : MARGIN;
            for (List<DebugLine> card : cards) {
                List<DebugLine> lines = clip(card, maxLines);
                int cardWidth = widthOf(lines, width);
                int x = right ? edge - cardWidth : edge;
                into.add(new Placed(x, MARGIN, cardWidth, lines, side));
                edge = right ? x - 2 * PAD - GAP : x + cardWidth + 2 * PAD + GAP;
            }
            return;
        }
        // stacked: one column, the height shared out fairly between the cards
        int spacing = PAD + GAP;
        int available = screenHeight - 2 * MARGIN - (cards.size() - 1) * spacing;
        int[] shares = share(cards, Math.max(cards.size(), available / LINE));
        int y = MARGIN;
        for (int i = 0; i < cards.size(); i++) {
            List<DebugLine> lines = clip(cards.get(i), shares[i]);
            if (lines.isEmpty()) {
                continue;
            }
            int cardWidth = widthOf(lines, width);
            int x = right ? screenWidth - MARGIN - cardWidth : MARGIN;
            into.add(new Placed(x, y, cardWidth, lines, side));
            y += lines.size() * LINE + spacing;
        }
    }

    /**
     * Shares {@code budget} lines out between the cards: each gets what it needs, or an even share of
     * what is left when it needs more — smallest first, so what a short card does not use goes to the
     * long ones.
     */
    private static int[] share(List<List<DebugLine>> cards, int budget) {
        int[] shares = new int[cards.size()];
        Integer[] order = new Integer[cards.size()];
        Arrays.setAll(order, i -> i);
        Arrays.sort(order, Comparator.comparingInt(i -> cards.get(i).size()));
        int left = budget;
        for (int k = 0; k < order.length; k++) {
            int i = order[k];
            int even = left / (order.length - k);
            shares[i] = Math.min(cards.get(i).size(), even);
            left -= shares[i];
        }
        return shares;
    }

    /**
     * The card cut to {@code max} lines, its last saying how many more there were — or, with room
     * for one line only, just its first, which says whose card it is.
     */
    static List<DebugLine> clip(List<DebugLine> lines, int max) {
        if (lines.size() <= max) {
            return lines;
        }
        if (max <= 0) {
            return List.of();
        }
        if (max == 1) {
            return List.of(lines.getFirst());
        }
        List<DebugLine> kept = new ArrayList<>(lines.subList(0, max - 1));
        int more = lines.size() - (max - 1);
        kept.add(new DebugLine("  … " + more + (more == 1 ? " more line" : " more lines"), DebugLine.DIM));
        return kept;
    }

    private static int widthOf(List<DebugLine> lines, ToIntFunction<String> width) {
        int widest = 0;
        for (DebugLine line : lines) {
            widest = Math.max(widest, width.applyAsInt(line.text()));
        }
        return widest;
    }

    private static List<List<DebugLine>> wrapAll(List<List<DebugLine>> cards, int max, ToIntFunction<String> width) {
        List<List<DebugLine>> wrapped = new ArrayList<>(cards.size());
        for (List<DebugLine> card : cards) {
            List<DebugLine> lines = new ArrayList<>(card.size());
            for (DebugLine line : card) {
                lines.addAll(wrap(line, max, width));
            }
            wrapped.add(lines);
        }
        return wrapped;
    }

    /**
     * One line cut at spaces to fit {@code max}, the continuation indented a step past the line's own
     * indentation so it still reads as the same entry. A word too long for any line is cut where it
     * stops fitting.
     */
    static List<DebugLine> wrap(DebugLine line, int max, ToIntFunction<String> width) {
        String text = line.text();
        if (width.applyAsInt(text) <= max) {
            return List.of(line);
        }
        int indent = 0;
        while (indent < text.length() && text.charAt(indent) == ' ') {
            indent++;
        }
        String lead = text.substring(0, indent);
        String hang = lead + "    ";
        List<DebugLine> out = new ArrayList<>();
        String current = lead;
        boolean empty = true;
        for (String word : text.substring(indent).split(" ", -1)) {
            String candidate = empty ? current + word : current + " " + word;
            if (width.applyAsInt(candidate) <= max) {
                current = candidate;
                empty = empty && word.isEmpty();
                continue;
            }
            if (!empty) {
                out.add(new DebugLine(current.stripTrailing(), line.colour()));
                current = hang;
            }
            String piece = word;
            while (piece.length() > 1 && width.applyAsInt(current + piece) > max) {
                int fit = 1;
                while (fit < piece.length() && width.applyAsInt(current + piece.substring(0, fit + 1)) <= max) {
                    fit++;
                }
                out.add(new DebugLine(current + piece.substring(0, fit), line.colour()));
                piece = piece.substring(fit);
                current = hang;
            }
            current = current + piece;
            empty = piece.isEmpty();
        }
        if (!empty) {
            out.add(new DebugLine(current.stripTrailing(), line.colour()));
        }
        return out;
    }
}
