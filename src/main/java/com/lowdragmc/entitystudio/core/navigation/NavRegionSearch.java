package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;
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
        return agent.footprint() == 1
                && agent.step16() >= 0
                && agent.jump16() >= 0
                && agent.swimExit16() >= 0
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
        begin(source, agent, allowed, source.links());
    }

    /**
     * {@link #begin(NavSectionSource, NavAgent, long)} over {@code links} — the set the asking search began with, not
     * one made since (review M2): a link it crosses the graph must have.
     */
    public void begin(NavSectionSource source, NavAgent agent, long allowed, NavLinkSet links) {
        this.source = source;
        beginQuestion(agent, allowed);
        this.links = links;
        ends.begin(links);
    }

    /** Where the ends of the question's links land, worked out once a question. */
    private final Ends ends = new Ends();

    private final NavLinkSet.Sections landOn = (sx, sy, sz) -> {
        // the section the question read there already, if it did: what its edges name
        NavSection read = read(NavSection.key(sx, sy, sz));
        return read != null ? read : source.section(sx, sy, sz);
    };

    @Override
    void farOf(NavSection section, int region, boolean forwards) {
        int[] steps = forwards ? links.from(section.key()) : links.to(section.key());
        for (int e : steps) {
            int here = ends.land(links, e, forwards, landOn);
            if (here == Ends.UNKNOWN) {
                farUnknown = true;
                continue;
            }
            NavSection landed = ends.section(e, forwards);
            if (here >= 0 && landed != section && landed.key() == section.key()) {
                // landed on a section built again since — its cells numbered otherwise than the one read here
                farPending = true;
                continue;
            }
            if (here < 0 || landed != section || section.regions().region(here) != region) {
                continue;
            }
            int there = ends.land(links, e, !forwards, landOn);
            if (there == Ends.UNKNOWN) {
                farUnknown = true;
            } else if (there >= 0) {
                NavSection other = ends.section(e, !forwards);
                farOut(other, other.regions().region(there), e);
            }
        }
    }

    /** The cells link ends land on, by step and end, for one question at a time. */
    static final class Ends {
        static final int UNRESOLVED = -3;
        static final int UNKNOWN = -2;
        static final int NONE = -1;
        private final NavLinkSet.Landing landing = new NavLinkSet.Landing();
        private NavSection[] sections = new NavSection[0];
        private int[] cells = new int[0];

        void begin(NavLinkSet links) {
            int size = links.size() * 2;
            if (cells.length < size) {
                cells = new int[size];
                sections = new NavSection[size];
            } else {
                Arrays.fill(sections, 0, size, null);
            }
            Arrays.fill(cells, 0, size, UNRESOLVED);
        }

        /** Lets go of the sections. */
        void clear() {
            Arrays.fill(sections, null);
        }

        /** The cell the end of step {@code e} it leaves from ({@code from}) or comes to lands on, its index; or why none. */
        int land(NavLinkSet links, int e, boolean from, NavLinkSet.Sections on) {
            int at = e * 2 + (from ? 0 : 1);
            if (cells[at] == UNRESOLVED) {
                if (from) {
                    links.landFrom(e, on, landing);
                } else {
                    links.landTo(e, on, landing);
                }
                cells[at] = landing.unknown ? UNKNOWN : landing.section == null ? NONE : landing.index;
                sections[at] = landing.section;
            }
            return cells[at];
        }

        NavSection section(int e, boolean from) {
            return sections[e * 2 + (from ? 0 : 1)];
        }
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
        links = NavLinkSet.EMPTY;
        ends.clear();
    }

    @Override
    long keyOf(NavSection section) {
        return section.key();
    }

    @Nullable
    @Override
    NavSection neighbour(NavSection section, int d) {
        return source.section(
                section.x() + NavRegions.dx(d), section.y() + NavRegions.dy(d), section.z() + NavRegions.dz(d));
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
        return distance(
                (section.x() << 4) + regions.minX(region),
                (section.x() << 4) + regions.maxX(region) + 1,
                (section.y() << 4) + regions.minFloor(region) / 16.0,
                (section.y() << 4) + regions.maxFloor(region) / 16.0,
                (section.z() << 4) + regions.minZ(region),
                (section.z() << 4) + regions.maxZ(region) + 1,
                x,
                y,
                z);
    }

    @Override
    void portalOf(NavSection section, int region, int portal, double[] into) {
        into[0] = (section.x() << 4) + NavRegionLinks.portalX(portal) + 0.5;
        into[1] = (section.y() << 4) + NavRegionLinks.portalFloor(portal) / 16.0;
        into[2] = (section.z() << 4) + NavRegionLinks.portalZ(portal) + 0.5;
    }
}
