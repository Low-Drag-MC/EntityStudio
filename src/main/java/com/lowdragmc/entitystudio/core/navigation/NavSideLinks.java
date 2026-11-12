package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>The edges between the regions of one unit and those of one unit round it</b>, both ways (doc 50 §5.12) — two
 * sections ({@link #between(NavSection, NavSection, int, NavRegionMoves, NavRegionLinks.Builder)}), or two cells of a
 * coarser level ({@link NavRegionHierarchy}). Worked out when a search first needs them and kept on the first unit with
 * what the neighbour was then — a section's version, block table and size; a cell's serial, level and group count — which
 * says whether it is still the same one.
 */
final class NavSideLinks {

    /** Between units at least one of which has no regions. */
    static final NavSideLinks NONE = new NavSideLinks(-1L, -1, -1, NavRegionLinks.NONE, NavRegionLinks.NONE);

    private final long stamp;
    private final int kind;
    private final int size;
    /** From this unit's regions into the neighbour's, by this unit's region. */
    final NavRegionLinks out;
    /** From the neighbour's regions into this unit's, by this unit's region. */
    final NavRegionLinks in;

    NavSideLinks(long stamp, int kind, int size, NavRegionLinks out, NavRegionLinks in) {
        this.stamp = stamp;
        this.kind = kind;
        this.size = size;
        this.out = out;
        this.in = in;
    }

    /** Whether these were worked out against {@code neighbour} as it is. */
    boolean matches(NavSection neighbour) {
        return matches(neighbour.version(), neighbour.generation(), neighbour.size());
    }

    /** Whether these were worked out against a neighbour of this stamp, kind and size. */
    boolean matches(long stamp, int kind, int size) {
        return this.stamp == stamp && this.kind == kind && this.size == size;
    }

    /**
     * <b>The edges between {@code section} and {@code neighbour}</b>, in direction {@code d} from it — kept on the
     * section, or worked out again when they were worked out against another neighbour.
     */
    static NavSideLinks between(
            NavSection section, NavSection neighbour, int d, NavRegionMoves moves, NavRegionLinks.Builder builder) {
        if (neighbour.isEmpty() || section.isEmpty()) {
            return NONE;
        }
        NavRegions regions = section.regions();
        NavSideLinks kept = regions.side(d);
        if (kept != null && kept.matches(neighbour)) {
            return kept;
        }
        NavSideLinks made = of(section, neighbour, moves, builder);
        regions.side(d, made);
        return made;
    }

    /** <b>Works out the edges between {@code section} and {@code neighbour}</b>, both with cells. */
    static NavSideLinks of(
            NavSection section, NavSection neighbour, NavRegionMoves moves, NavRegionLinks.Builder builder) {
        NavRegions own = section.regions();
        NavRegions theirs = neighbour.regions();
        builder.clear();
        moves.enumerate(
                section,
                neighbour,
                (from, to, need, all, any) -> builder.add(
                        own.region(from),
                        theirs.region(to),
                        need,
                        all,
                        any,
                        NavRegionLinks.leaving(section.cell(from))));
        NavRegionLinks out = builder.build(own.count(), true);
        builder.clear();
        moves.enumerate(
                neighbour,
                section,
                (from, to, need, all, any) -> builder.add(
                        theirs.region(from),
                        own.region(to),
                        need,
                        all,
                        any,
                        NavRegionLinks.leaving(neighbour.cell(from))));
        NavRegionLinks in = builder.build(own.count(), false);
        return new NavSideLinks(neighbour.version(), neighbour.generation(), neighbour.size(), out, in);
    }

    long memoryBytes() {
        return 32 + out.memoryBytes() + in.memoryBytes();
    }
}
