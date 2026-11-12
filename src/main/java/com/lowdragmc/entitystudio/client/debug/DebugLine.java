package com.lowdragmc.entitystudio.client.debug;

/**
 * <b>One line a debug surface draws</b> — what a component's debugger says ({@link ComponentDebugger#describe}).
 * Numbers and names in it are written by {@link com.lowdragmc.entitystudio.runtime.debug.DebugText}.
 *
 * <p>⚠️⚠️ <b>Lines, and not widgets, for what both surfaces show.</b> The {@code F3 + E} overlay and the
 * debugger window show the same facts in two places — the overlay sometimes fewer of them
 * ({@link ComponentDebugger#describeBrief}) — and this project has been bitten three times by a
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
    /** A component's name and where it sits, above its block — one step louder than the headings inside it. */
    public static final int COMPONENT = 0xFF7FE0A0;
    /** Something the client would never have been told — the honesty marker. */
    public static final int SERVER_ONLY = 0xFFC792EA;

    public static final int BAD = 0xFFFF7A7A;
}
