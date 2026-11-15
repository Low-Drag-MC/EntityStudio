package com.lowdragmc.entitystudio.core.navigation;

/**
 * The navigation data of one 16³ chunk section — layer L1 of doc 50 §4.2. Immutable.
 *
 * <p>Built on a worker from a copy of the section's blocks ({@link NavSectionBuilder}) and published whole, so a
 * search on another worker reads a section that is either entirely the old one or entirely the new one, never half of
 * each. A section that changes is replaced, not edited.
 *
 * <p>Layout: cells are stored densely, column by column ({@code z} then {@code x}) and bottom to top within a column.
 * {@link #columnStart}/{@link #columnEnd} give a column's range; most columns hold one cell or none, a cave column a
 * few. Memory is the cells themselves plus 514 bytes of column index — a few kilobytes for a section of ground, next to
 * nothing for one of air or stone, which share empty arrays.
 *
 * <p>Version: {@link #version()} is the level's change clock when the copy was taken — every change anywhere in the
 * level moves it on, so a version is never reused, not even by a section dropped and tracked again — and
 * {@link #generation()} which block table the infos came from. A result that depends on a section remembers both and is
 * stale the moment either moves on.
 *
 * <p>It carries the entry profile table it was built against ({@link #profiles()}): a cell's profile is an index into
 * that table, and a section built before a {@code /reload} stays published until it is rebuilt — read against the new
 * table, a stair would be read as some other shape, or past the table's end.
 */
public final class NavSection {

    private static final long[] NO_CELLS = new long[0];
    private static final char[] NO_COLUMNS = new char[257];

    private final int x;
    private final int y;
    private final int z;
    private final long version;
    private final int generation;
    private final NavEntryProfiles profiles;
    private final long[] cells;
    private final char[] columns;
    /**
     * Per cell, where its hazards ({@link NavCell#hazard}, lowest first) start in {@link #hazardList}, and one more for
     * the end of the last; null when no cell has one, which is nearly always.
     */
    private final int[] hazardStarts;

    private final int[] hazardList;
    /**
     * One per cell: the area of opening the door or gate there, by number + 1, or 0 for the built-in one of its kind;
     * null when no cell has an add-on's ({@link #opening}), which is nearly always.
     */
    private final byte[] openings;
    /** Its cells grouped, for the region graph (doc 50 §5.12). */
    private final NavRegions regions;
    /** Its space for bodies that fly or swim (doc 59). */
    private final NavVolume volume;
    /** {@link #volumeRegions}, once a search has asked: in the air, and in water. */
    private volatile NavVolumeRegions airRegions;

    private volatile NavVolumeRegions waterRegions;

    NavSection(
            int x,
            int y,
            int z,
            long version,
            int generation,
            NavEntryProfiles profiles,
            long[] cells,
            char[] columns,
            int[] hazardStarts,
            int[] hazardList,
            byte[] openings,
            NavRegions regions,
            NavVolume volume) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.version = version;
        this.generation = generation;
        this.profiles = profiles;
        this.cells = cells;
        this.columns = columns;
        this.hazardStarts = hazardStarts;
        this.hazardList = hazardList;
        this.openings = openings;
        this.regions = regions;
        this.volume = volume;
    }

    /** A section nothing can stand in, and nothing be in either — stone in stone, or what nobody knows. */
    public static NavSection empty(int x, int y, int z, long version, int generation) {
        return empty(x, y, z, version, generation, NavVolume.SOLID);
    }

    /** A section nothing can stand in — air over air, stone in stone, or past the world's height — of {@code volume}. */
    public static NavSection empty(int x, int y, int z, long version, int generation, NavVolume volume) {
        return new NavSection(
                x,
                y,
                z,
                version,
                generation,
                NavEntryProfiles.flatOnly(),
                NO_CELLS,
                NO_COLUMNS,
                null,
                null,
                null,
                NavRegions.EMPTY,
                volume);
    }

    /** The same section, its cells grouped into {@code regions}. */
    NavSection withRegions(NavRegions regions) {
        return new NavSection(
                x,
                y,
                z,
                version,
                generation,
                profiles,
                cells,
                columns,
                hazardStarts,
                hazardList,
                openings,
                regions,
                volume);
    }

    public NavVolume volume() {
        return volume;
    }

    /**
     * Its space of medium {@code inWater} in pieces (doc 59 §10.2) — worked out the first time a search asks, on whatever
     * thread asks; two asking at once work out the same twice, and either is kept.
     */
    public NavVolumeRegions volumeRegions(boolean inWater) {
        NavVolumeRegions regions = inWater ? waterRegions : airRegions;
        if (regions == null) {
            regions = NavVolumeRegions.of(volume, inWater);
            if (inWater) {
                waterRegions = regions;
            } else {
                airRegions = regions;
            }
        }
        return regions;
    }

    /** Its cells grouped into regions — the first level of the region graph (doc 50 §5.12). */
    public NavRegions regions() {
        return regions;
    }

    /** The entry profile table its cells' profiles index ({@link NavCell#profile}). */
    public NavEntryProfiles profiles() {
        return profiles;
    }

    /** The lowest thing over cell {@code i}'s floor that hurts or holds a body back ({@link NavCell#hazard}), or 0. */
    public int hazard(int i) {
        return hazardCount(i) == 0 ? 0 : hazardList[hazardStarts[i]];
    }

    /** How many things over cell {@code i}'s floor hurt or hold a body back. */
    public int hazardCount(int i) {
        return hazardStarts == null ? 0 : hazardStarts[i + 1] - hazardStarts[i];
    }

    /** The {@code k}-th thing over cell {@code i}'s floor that hurts or holds a body back, lowest first. */
    public int hazard(int i, int k) {
        return hazardList[hazardStarts[i] + k];
    }

    /**
     * The area of opening the door or gate in cell {@code i} (doc 50 §5.10), by number — or −1 for the built-in one
     * of its kind ({@link NavAreas#DOOR}, {@link NavAreas#GATE}).
     */
    public int opening(int i) {
        return openings == null ? -1 : openings[i] - 1;
    }

    /** Section coordinate, in sections. */
    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** Minecraft's {@code SectionPos.asLong} of this section. */
    public long key() {
        return key(x, y, z);
    }

    public long version() {
        return version;
    }

    public int generation() {
        return generation;
    }

    public int size() {
        return cells.length;
    }

    public boolean isEmpty() {
        return cells.length == 0;
    }

    public long cell(int i) {
        return cells[i];
    }

    /** Where column ({@code lx}, {@code lz})'s cells begin. */
    public int columnStart(int lx, int lz) {
        return columns[lz << 4 | lx];
    }

    /** Where they end, exclusive. */
    public int columnEnd(int lx, int lz) {
        return columns[(lz << 4 | lx) + 1];
    }

    /** The cell whose feet are in block ({@code lx}, {@code ly}, {@code lz}) of this section, or −1. */
    public int find(int lx, int ly, int lz) {
        int end = columnEnd(lx, lz);
        for (int i = columnStart(lx, lz); i < end; i++) {
            int y = NavCell.y(cells[i]);
            if (y == ly) {
                return i;
            }
            if (y > ly) {
                return -1;
            }
        }
        return -1;
    }

    /** What this section holds on the heap, roughly: its arrays and the object around them. */
    public long memoryBytes() {
        long bytes = 64;
        if (cells != NO_CELLS) {
            bytes += 16 + 8L * cells.length + 16 + 2L * columns.length;
        }
        if (hazardStarts != null) {
            bytes += 16 + 4L * hazardStarts.length + 16 + 4L * hazardList.length;
        }
        if (openings != null) {
            bytes += 16 + openings.length;
        }
        return bytes + regions.memoryBytes() + volume.heapBytes() + volumeRegionBytes();
    }

    private long volumeRegionBytes() {
        NavVolumeRegions air = airRegions;
        NavVolumeRegions water = waterRegions;
        return (air == null ? 0 : air.heapBytes()) + (water == null ? 0 : water.heapBytes());
    }

    /**
     * Adds what it takes on the heap — [0] itself and its cells, [1]–[3] its regions ({@link NavRegions#addHeap}) — to
     * {@code bytes}, and its regions' counts to {@code counts}.
     */
    public void addHeap(long[] bytes, long[] counts) {
        bytes[0] += 56
                + (cells == NO_CELLS ? 0 : arrayBytes(cells.length, 8) + arrayBytes(columns.length, 2))
                + (hazardStarts == null ? 0 : arrayBytes(hazardStarts.length, 4) + arrayBytes(hazardList.length, 4))
                + (openings == null ? 0 : arrayBytes(openings.length, 1))
                + volume.heapBytes()
                + volumeRegionBytes();
        regions.addHeap(bytes, counts);
    }

    /** An array of {@code length} elements of {@code size} bytes on the heap: its header, aligned to eight. */
    static long arrayBytes(int length, int size) {
        return (16L + (long) length * size + 7) & ~7L;
    }

    /**
     * The y a chunk's sky goes by among a path's sections (doc 59 §5.6): {@link #skyKey} is the air over the chunk's
     * highest block, at the version that sky last rose — no section is ever there.
     */
    public static final int SKY_Y = 0x7FFFF;

    public static long skyKey(int cx, int cz) {
        return key(cx, SKY_Y, cz);
    }

    /** Minecraft's {@code SectionPos.asLong}. */
    public static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFL) << 42 | ((long) y & 0xFFFFFL) | ((long) z & 0x3FFFFFL) << 20;
    }

    public static int keyX(long key) {
        return (int) (key << 0 >> 42);
    }

    public static int keyY(long key) {
        return (int) (key << 44 >> 44);
    }

    public static int keyZ(long key) {
        return (int) (key << 22 >> 42);
    }
}
