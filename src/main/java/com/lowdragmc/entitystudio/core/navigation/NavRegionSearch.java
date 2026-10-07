package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Searches over sections' regions</b> rather than cells (doc 50 §5.12): whether a goal is out of a body's reach for
 * certain, Unreal's hierarchical {@code TestPath}, and a long search's corridor, at the region graph's first level. Pure, like
 * {@link NavPathfinder}; one per thread, keeping its scratch.
 *
 * <p>It reads the regions through the same {@link NavSectionSource} as the search, and a section once read is the one
 * read for the rest of the question. The edges to the sections round one are worked out the first time any search needs
 * them and kept on the section ({@link NavRegions#side}).
 */
public final class NavRegionSearch extends NavRegionGraphSearch<NavSection> {

    /** What {@link #prove} found out. */
    public enum Reach {
        /** Some way through the regions leads there: maybe reachable — the search will say. */
        REACHABLE,
        /** No way does, through ground that is all built: not reachable, whatever the search would spend finding so. */
        UNREACHABLE,
        /** Neither, within the budget, or not without ground nobody has built. */
        UNKNOWN
    }

    /**
     * <b>Whether the region graph covers {@code agent}</b> — a body a block wide whose reach is within the steps
     * {@link NavRegionMoves} looks at: up to two blocks of step, four of rise, sixteen of reach down. A body past them
     * is searched for cell by cell only.
     */
    public static boolean eligible(NavAgent agent) {
        // ⚠️ a step below 0 makes level ground a jump to the search (a rise of 0 over the step), which no label says; a
        // jump or a climb out of water below 0 fails every label, whose least need is 0, where the search still walks
        return agent.footprint() == 1 && agent.step16() >= 0 && agent.jump16() >= 0 && agent.swimExit16() >= 0
                && agent.step16() <= NavRegionMoves.STEP
                && Math.max(16 + agent.step16(), Math.max(agent.jump16(), agent.swimExit16())) <= NavRegionMoves.UP
                && Math.max(agent.drop16(), agent.step16()) <= NavRegionMoves.DOWN;
    }

    private final NavRegionMoves moves = new NavRegionMoves();
    private final NavRegionLinks.Builder linkBuilder = new NavRegionLinks.Builder();
    @Nullable
    private NavSectionSource source;

    /**
     * Begins a question for {@code agent}, whose filter lets it onto {@code allowed} — a bit per area number this
     * search may cross.
     */
    public void begin(NavSectionSource source, NavAgent agent, long allowed) {
        this.source = source;
        beginQuestion(agent, allowed);
    }

    /**
     * Where the body is: cell {@code cell} of {@code section}, and its point. False when the question read another
     * section under its key already — never, for a search that keeps the sections it read, as {@link NavPathfinder} does.
     */
    public boolean from(NavSection section, int cell, double x, double y, double z) {
        return fromRegion(section, section.regions().region(cell), x, y, z);
    }

    /** One cell the search would take as there. False as {@link #from} is. */
    public boolean goal(NavSection section, int cell) {
        return goalRegion(section, section.regions().region(cell));
    }

    @Override
    public boolean sealedIn(NavSection section, int cell) {
        return reachedBackward(section, section.regions().region(cell));
    }

    @Override
    public boolean reachedIn(NavSection section, int cell) {
        return reachedForward(section, section.regions().region(cell));
    }

    @Override
    void release() {
        source = null;
    }

    @Override
    long keyOf(NavSection section) {
        return section.key();
    }

    @Nullable
    @Override
    NavSection neighbour(NavSection section, int d) {
        return source.section(section.x() + NavRegions.dx(d), section.y() + NavRegions.dy(d),
                section.z() + NavRegions.dz(d));
    }

    @Override
    int countOf(NavSection section) {
        return section.regions().count();
    }

    @Override
    NavRegionLinks outOf(NavSection section) {
        return section.regions().out();
    }

    @Override
    NavRegionLinks inOf(NavSection section) {
        return section.regions().in();
    }

    @Override
    int reachOf(NavSection section, int region) {
        return section.regions().reach(region);
    }

    @Override
    boolean nearUnknown(NavSection section, int region, NavSection other) {
        // a section is built whole
        return false;
    }

    @Override
    NavSideLinks linksOf(NavSection section, NavSection neighbour, int d) {
        return NavSideLinks.between(section, neighbour, d, moves, linkBuilder);
    }

    @Override
    double distanceOf(NavSection section, int region, double x, double y, double z) {
        NavRegions regions = section.regions();
        return distance((section.x() << 4) + regions.minX(region), (section.x() << 4) + regions.maxX(region) + 1,
                (section.y() << 4) + regions.minFloor(region) / 16.0, (section.y() << 4) + regions.maxFloor(region) / 16.0,
                (section.z() << 4) + regions.minZ(region), (section.z() << 4) + regions.maxZ(region) + 1, x, y, z);
    }

    @Override
    void portalOf(NavSection section, int region, int portal, double[] into) {
        into[0] = (section.x() << 4) + NavRegionLinks.portalX(portal) + 0.5;
        into[1] = (section.y() << 4) + NavRegionLinks.portalFloor(portal) / 16.0;
        into[2] = (section.z() << 4) + NavRegionLinks.portalZ(portal) + 0.5;
    }
}
