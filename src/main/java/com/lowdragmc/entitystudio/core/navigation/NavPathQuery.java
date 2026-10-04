package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>What a path is asked for</b> — Unreal's {@code FPathFindingQuery} (doc 50 §4.7). Immutable; the
 * {@code with…} methods make changed copies.
 *
 * <p>Defaults as Unreal's ({@code NavigationSystemTypes.h}): partial paths allowed, the end required to be
 * navigable, no cost limit.
 *
 * @param agent                     the body
 * @param filter                    what it pays and what it will not cross
 * @param startX                    where it stands: the centre of its footprint, at its feet
 * @param goalX                     where it is going: a point on or just above a floor
 * @param acceptRadius              how near the goal is near enough, across, in blocks — the search stops at
 *                                  the first place within it (and within a block up or down). Ours: Unreal's
 *                                  search goes to the end location and leaves acceptance to path following
 * @param allowPartialPaths         {@code bAllowPartialPaths}: when the goal cannot be reached, a path to the
 *                                  closest place found rather than none
 * @param requireNavigableEndLocation {@code bRequireNavigableEndLocation}: when the goal is on no cell, fail
 *                                  rather than head for the closest place
 * @param costLimit                 {@code CostLimit}: nothing costing more than this is expanded, in ticks
 * @param recordExplored            keep what the search went through, for a debug view
 *                                  ({@link NavPathfinder.Result#explored}) — doc 50 §5.6
 */
public record NavPathQuery(NavAgent agent, NavQueryFilter filter, double startX, double startY, double startZ,
                           double goalX, double goalY, double goalZ, double acceptRadius, boolean allowPartialPaths,
                           boolean requireNavigableEndLocation, float costLimit, boolean recordExplored) {

    /** From where {@code agent} stands to the goal, with the default filter and Unreal's defaults. */
    public static NavPathQuery of(NavAgent agent, double startX, double startY, double startZ, double goalX,
                                  double goalY, double goalZ) {
        return new NavPathQuery(agent, NavQueryFilter.defaults(), startX, startY, startZ, goalX, goalY, goalZ, 0.5,
                true, true, Float.MAX_VALUE, false);
    }

    public NavPathQuery withFilter(NavQueryFilter filter) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius,
                allowPartialPaths, requireNavigableEndLocation, costLimit, recordExplored);
    }

    public NavPathQuery withAgent(NavAgent agent) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius,
                allowPartialPaths, requireNavigableEndLocation, costLimit, recordExplored);
    }

    public NavPathQuery withAcceptRadius(double acceptRadius) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ,
                Math.max(0, acceptRadius), allowPartialPaths, requireNavigableEndLocation, costLimit, recordExplored);
    }

    public NavPathQuery withAllowPartialPaths(boolean allow) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius, allow,
                requireNavigableEndLocation, costLimit, recordExplored);
    }

    public NavPathQuery withRequireNavigableEndLocation(boolean require) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius,
                allowPartialPaths, require, costLimit, recordExplored);
    }

    public NavPathQuery withCostLimit(float costLimit) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius,
                allowPartialPaths, requireNavigableEndLocation, costLimit, recordExplored);
    }

    /** The same question, keeping (or not) what the search goes through — for a debug view. */
    public NavPathQuery withRecordExplored(boolean record) {
        return new NavPathQuery(agent, filter, startX, startY, startZ, goalX, goalY, goalZ, acceptRadius,
                allowPartialPaths, requireNavigableEndLocation, costLimit, record);
    }
}
