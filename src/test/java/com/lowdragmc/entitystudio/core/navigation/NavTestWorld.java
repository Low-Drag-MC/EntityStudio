package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Blocks written by hand, sections built from them by the real builder</b> — the world the search's and
 * the smoother's tests stand in. Sections are built lazily; outside the known range nobody knows.
 */
final class NavTestWorld implements NavSectionSource {

    static final long STONE = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL;
    static final long FENCE = NavBlockInfo.of(NavBlockInfo.FENCE, 24, 0) | NavBlockInfo.COLLIDES;
    static final long LADDER = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 16, 0) | NavBlockInfo.COLLIDES;
    static final long LAVA = NavBlockInfo.withDanger(
            NavBlockInfo.withFluid(NavBlockInfo.of(NavBlockInfo.BURNING, 0, 0), NavBlockInfo.FLUID_LAVA, 14),
            NavBlockInfo.DANGER_FIRE);
    static final long WATER = NavBlockInfo.withDanger(
            NavBlockInfo.withFluid(NavBlockInfo.of(NavBlockInfo.PLANT, 0, 0), NavBlockInfo.FLUID_WATER, 14),
            NavBlockInfo.DANGER_WATER);
    static final long CACTUS = NavBlockInfo.withDanger(
            NavBlockInfo.of(NavBlockInfo.DAMAGING, 15, 0) | NavBlockInfo.COLLIDES, NavBlockInfo.DANGER_OTHER);
    static final long BOTTOM_SLAB = NavBlockInfo.of(NavBlockInfo.SOLID, 8, 0) | NavBlockInfo.COLLIDES;

    final Long2LongOpenHashMap blocks = new Long2LongOpenHashMap();
    final Long2ObjectOpenHashMap<NavSection> built = new Long2ObjectOpenHashMap<>();
    final NavSectionBuilder builder = new NavSectionBuilder();
    int minSx = -2;
    int maxSx = 3;
    int minSz = -2;
    int maxSz = 3;
    /**
     * The world's floor and top, as section heights: below and above them a section is outside the world — empty, and
     * known to be, as a level's are. Unset, nobody knows what is below −2 or above 3.
     */
    int worldMinSy = Integer.MIN_VALUE;

    int worldMaxSy = Integer.MAX_VALUE;
    NavEntryProfiles profiles = NavEntryProfiles.flatOnly();
    /** Moved on by every change, as the level's clock is: what was worked out against a section knows it changed. */
    long version;
    /** The coarser levels of the region graph over these sections, when a test keeps some ({@link #remakeHierarchy}). */
    NavRegionHierarchy hierarchy;
    /** The section height every chunk's sky starts at ({@link #sky}); unset, no chunk's is known. */
    int skyFromSy = Integer.MAX_VALUE;

    long skyVersion = 1;
    /** The modifiers laid over the sections built ({@link #modify}). */
    final List<NavModifier> modifiers = new ArrayList<>();
    /** The links, numbered by their place here from 1 ({@link #link}). */
    final List<NavLink> links = new ArrayList<>();

    NavLinkSet linkSet = NavLinkSet.EMPTY;

    @Override
    public NavLinkSet links() {
        return linkSet;
    }

    /** {@code link} put in, numbered by its place from 1 — nothing built again: a link changes no cell. */
    NavTestWorld link(NavLink link) {
        links.add(link);
        NavLinkSet.Builder builder = new NavLinkSet.Builder();
        for (int i = 0; i < links.size(); i++) {
            builder.add(i + 1, links.get(i));
        }
        linkSet = builder.build(links.size());
        return this;
    }

    @Override
    public NavRegionHierarchy hierarchy() {
        return hierarchy;
    }

    @Override
    public int minSectionY() {
        return worldMinSy;
    }

    @Override
    public int maxSectionY() {
        return worldMaxSy;
    }

    @Override
    public long sky(int sx, int sy, int sz) {
        return sy >= skyFromSy ? skyVersion : -1L;
    }

    /** Every known section, as the level's navigation tells the hierarchy each it publishes. */
    void tellHierarchyAll() {
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sz = minSz; sz <= maxSz; sz++) {
                for (int sy = -2; sy <= 3; sy++) {
                    hierarchy.changed(sx, sy, sz);
                }
            }
        }
    }

    /**
     * <b>One block changed, and only the sections whose cells it can touch built again</b> — those the level's
     * navigation builds again ({@code NavigationSystem.changedAt}): its own, the one under it within headroom's reach, the
     * one over it from its top layer, those beside it from a border — the rest kept, as a level keeps them. The hierarchy,
     * if any, is told of each built again; nothing is made again until a test says so.
     */
    NavTestWorld change(int x, int y, int z, long info) {
        blocks.put(pack(x, y, z), info);
        version++;
        int sx = x >> 4;
        int sy = y >> 4;
        int sz = z >> 4;
        int lx = x & 15;
        int ly = y & 15;
        int lz = z & 15;
        rebuilt(sx, sy, sz);
        if (ly < NavSectionBuilder.HEADROOM_REACH) {
            rebuilt(sx, sy - 1, sz);
        }
        if (ly == 15) {
            rebuilt(sx, sy + 1, sz);
        }
        int dxLo = lx == 0 ? -1 : 0;
        int dxHi = lx == 15 ? 1 : 0;
        int dzLo = lz == 0 ? -1 : 0;
        int dzHi = lz == 15 ? 1 : 0;
        for (int dx = dxLo; dx <= dxHi; dx++) {
            for (int dz = dzLo; dz <= dzHi; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = ly == 0 ? -1 : 0; dy <= (ly == 15 ? 1 : 0); dy++) {
                    rebuilt(sx + dx, sy + dy, sz + dz);
                }
            }
        }
        return this;
    }

    private void rebuilt(int sx, int sy, int sz) {
        built.remove(NavSection.key(sx, sy, sz));
        if (hierarchy != null) {
            hierarchy.changed(sx, sy, sz);
        }
    }

    /**
     * Makes the coarser levels over every known section anew, as the level's navigation does after sections are
     * published — a fresh hierarchy, so nothing of an earlier one is kept.
     */
    NavTestWorld remakeHierarchy() {
        hierarchy = new NavRegionHierarchy();
        tellHierarchyAll();
        // made where searches ask, in the game: here all of it, as the tests' questions expect
        hierarchy.wantAll();
        hierarchy.rebuild(this, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        return this;
    }

    /** {@code modifier} laid over every section built from now on — all of them built again. */
    NavTestWorld modify(NavModifier modifier) {
        modifiers.add(modifier);
        built.clear();
        version++;
        return this;
    }

    NavTestWorld set(int x, int y, int z, long info) {
        blocks.put(pack(x, y, z), info);
        built.clear();
        version++;
        return this;
    }

    NavTestWorld fill(int x0, int y0, int z0, int x1, int y1, int z1, long info) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    blocks.put(pack(x, y, z), info);
                }
            }
        }
        built.clear();
        version++;
        return this;
    }

    /** A floor of stone at y = 0 over x, z in [−8, 40]: a body stands at 1. */
    NavTestWorld ground() {
        return fill(-8, 0, -8, 40, 0, 40, STONE);
    }

    long info(int x, int y, int z) {
        return blocks.getOrDefault(pack(x, y, z), 0L);
    }

    @Override
    public NavSection section(int sx, int sy, int sz) {
        if (sy < worldMinSy || sy > worldMaxSy) {
            return NavSection.empty(sx, sy, sz, 0, 0, sy < worldMinSy ? NavVolume.SOLID : NavVolume.AIR);
        }
        if (sx < minSx || sx > maxSx || sz < minSz || sz > maxSz || sy < -2 || sy > 3) {
            return null;
        }
        long key = NavSection.key(sx, sy, sz);
        NavSection section = built.get(key);
        if (section == null) {
            List<NavModifier> touching = new ArrayList<>();
            for (NavModifier modifier : modifiers) {
                if (modifier.touches(sx, sy, sz)) {
                    touching.add(modifier);
                }
            }
            section = builder.build(
                    sx,
                    sy,
                    sz,
                    version,
                    0,
                    profiles,
                    (x, y, z) -> info((sx << 4) + x, (sy << 4) + y, (sz << 4) + z),
                    NavModifier.sorted(touching));
            built.put(key, section);
        }
        return section;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }
}
