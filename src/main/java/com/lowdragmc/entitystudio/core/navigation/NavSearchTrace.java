package com.lowdragmc.entitystudio.core.navigation;

import java.util.BitSet;

/**
 * <b>What a search went through</b>, for a debug view (doc 50 §5.6): every node it closed — expanded — and every one
 * still waiting in its open list when it stopped, with where a body stands there and what reaching it cost. Unreal's
 * {@code ANavigationTestingActor} gathers the same ("Gather Detailed Info").
 *
 * <p>Only a query that asks ({@link NavPathQuery#recordExplored}) gets one: the search is not slowed for it — the
 * nodes are copied out of its own arrays once it has finished. Past {@link #MAX_NODES} the expanded ones are kept
 * first, the open ones after.
 *
 * @param x         each node's column, across — the corner one of the {@code footprint} square a body stands over
 * @param z         each node's column, along
 * @param stand16   where a body stands at it, in sixteenths of a block
 * @param cost      what reaching it cost, in ticks by the filter the search used
 * @param closed    which were expanded; the others were still open. ⚠️ Not to be changed: it is handed on as it is
 * @param count     how many are kept, index for index in the arrays
 * @param footprint the side of the square of columns the body stood over, so the node's middle is
 *                  {@code x + footprint / 2}
 * @param reached   how many the search reached in all, kept or not
 * @param expanded  how many of those it expanded
 */
public record NavSearchTrace(
        int[] x,
        int[] z,
        int[] stand16,
        float[] cost,
        BitSet closed,
        int count,
        int footprint,
        int reached,
        int expanded) {

    /** The most nodes kept: a debug view's worth, a few hundred kilobytes on the wire at the very most. */
    public static final int MAX_NODES = 16384;

    /** A search that went through nothing: it never started (its start or its end on no cell), or failed. */
    public static NavSearchTrace empty(int footprint) {
        return new NavSearchTrace(new int[0], new int[0], new int[0], new float[0], new BitSet(), 0, footprint, 0, 0);
    }

    /** Whether it went through more than {@link #MAX_NODES}, and only those are here. */
    public boolean truncated() {
        return reached > count;
    }

    /** The most any kept node cost, for a colour scale; 0 with none. */
    public float maxCost() {
        float max = 0f;
        for (int i = 0; i < count; i++) {
            max = Math.max(max, cost[i]);
        }
        return max;
    }
}
