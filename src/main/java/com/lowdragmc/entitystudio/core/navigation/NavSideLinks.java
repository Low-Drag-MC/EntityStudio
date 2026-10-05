package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>The edges between a section's regions and those of one section round it</b>, both ways (doc 50 §5.12) — worked out
 * when a search first needs them and kept on the section ({@link NavRegions#side}) with the neighbour they were worked
 * out against: its version and block table, which say whether it is still the same one.
 */
final class NavSideLinks {

    /** Between sections at least one of which has no cells. */
    static final NavSideLinks NONE = new NavSideLinks(-1L, -1, -1, NavRegionLinks.NONE, NavRegionLinks.NONE);

    private final long version;
    private final int generation;
    private final int size;
    /** From this section's regions into the neighbour's, by this section's region. */
    final NavRegionLinks out;
    /** From the neighbour's regions into this section's, by this section's region. */
    final NavRegionLinks in;

    private NavSideLinks(long version, int generation, int size, NavRegionLinks out, NavRegionLinks in) {
        this.version = version;
        this.generation = generation;
        this.size = size;
        this.out = out;
        this.in = in;
    }

    /** Whether these were worked out against {@code neighbour} as it is. */
    boolean matches(NavSection neighbour) {
        return neighbour.version() == version && neighbour.generation() == generation && neighbour.size() == size;
    }

    /** <b>Works out the edges between {@code section} and {@code neighbour}</b>, both with cells. */
    static NavSideLinks of(NavSection section, NavSection neighbour, NavRegionMoves moves,
                           NavRegionLinks.Builder builder) {
        NavRegions own = section.regions();
        NavRegions theirs = neighbour.regions();
        builder.clear();
        moves.enumerate(section, neighbour, (from, to, need, all, any) ->
                builder.add(own.region(from), theirs.region(to), need, all, any));
        NavRegionLinks out = builder.build(own.count(), true);
        builder.clear();
        moves.enumerate(neighbour, section, (from, to, need, all, any) ->
                builder.add(theirs.region(from), own.region(to), need, all, any));
        NavRegionLinks in = builder.build(own.count(), false);
        return new NavSideLinks(neighbour.version(), neighbour.generation(), neighbour.size(), out, in);
    }

    long memoryBytes() {
        return 32 + out.memoryBytes() + in.memoryBytes();
    }
}
