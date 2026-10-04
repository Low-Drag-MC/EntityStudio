package com.lowdragmc.entitystudio.runtime.debug;

import java.util.Locale;

/**
 * <b>One line a debug surface draws</b> — what a component's debugger says ({@code ComponentDebugger.describe}).
 *
 * <p>⚠️⚠️ <b>Lines, and not widgets, for what both surfaces show.</b> The {@code F3 + E} overlay and the
 * debugger window show the same thing in two places, and this project has been bitten three times by a
 * picture drawn twice: {@code ColliderGizmo} against {@code ColliderOutlines} came to disagree about
 * how many segments a circle has, and {@code FootPlacementOutline} carries a note saying the editor
 * and the world version "have to draw the <i>same</i> picture or the debug view is lying". A debugger
 * says what it has to say once, as text; where the text goes is the surface's business, and two
 * surfaces cannot disagree about a number neither of them formatted. (A debugger whose answer is not
 * text — a graph — builds a window section of its own, and still says its text for the overlay.)
 *
 * <p>Indentation is in the text, because every surface draws it the same way.
 */
public record DebugLine(String text, int colour) {

    public static final int WHITE = 0xFFFFFFFF;
    public static final int DIM = 0xFF9A9A9A;
    /** A number that is not its base — the one glance that says "something is acting on this". */
    public static final int MODIFIED = 0xFF6FD3FF;
    public static final int HEADING = 0xFFFFD75F;
    /** A category's name, above what it says — one step louder than the headings inside it. */
    public static final int CATEGORY = 0xFF7FE0A0;
    /** Something the client would never have been told — the honesty marker. */
    public static final int SERVER_ONLY = 0xFFC792EA;
    public static final int BAD = 0xFFFF7A7A;

    /**
     * An asset reference, short enough to read.
     *
     * <p>⚠️ Shortened <b>here</b> and not in the reading. A library reference can be a whole file
     * path — {@code file(./ldlib2/assets/…/debugdemoswing.es_ability.nbt)} — which is 70 characters
     * of panel for a name of eleven, and the first screenshot of this overlay was mostly that. But
     * the full reference is what an author would paste into a field, so a reading keeps it and only
     * the drawing is abbreviated.
     */
    public static String shortId(String id) {
        String text = id;
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        if (open >= 0 && close > open) {
            text = text.substring(open + 1, close);
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        if (slash >= 0) {
            text = text.substring(slash + 1);
        }
        int dot = text.indexOf('.');
        return dot > 0 ? text.substring(0, dot) : text;
    }

    /** Short, and without a trailing {@code .0} on a number that has not got one. */
    public static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** Two decimals, always — for the columns of a vector, which should line up from line to line. */
    public static String fixed(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
