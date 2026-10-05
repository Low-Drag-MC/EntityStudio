package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * <b>Blocks written by hand, sections built from them by the real builder</b> — the world the search's and
 * the smoother's tests stand in. Sections are built lazily; outside the known range nobody knows.
 */
final class NavTestWorld implements NavSectionSource {

    static final long STONE = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL;
    static final long FENCE = NavBlockInfo.of(NavBlockInfo.FENCE, 24, 0) | NavBlockInfo.COLLIDES;
    static final long LADDER = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 16, 0) | NavBlockInfo.COLLIDES;
    static final long LAVA = NavBlockInfo.withDanger(NavBlockInfo.withFluid(
            NavBlockInfo.of(NavBlockInfo.BURNING, 0, 0), NavBlockInfo.FLUID_LAVA, 14), NavBlockInfo.DANGER_FIRE);
    static final long WATER = NavBlockInfo.withDanger(NavBlockInfo.withFluid(
            NavBlockInfo.of(NavBlockInfo.PLANT, 0, 0), NavBlockInfo.FLUID_WATER, 14), NavBlockInfo.DANGER_WATER);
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
    NavEntryProfiles profiles = NavEntryProfiles.flatOnly();
    /** Moved on by every change, as the level's clock is: what was worked out against a section knows it changed. */
    long version;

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
        if (sx < minSx || sx > maxSx || sz < minSz || sz > maxSz || sy < -2 || sy > 3) {
            return null;
        }
        long key = NavSection.key(sx, sy, sz);
        NavSection section = built.get(key);
        if (section == null) {
            section = builder.build(sx, sy, sz, version, 0, profiles,
                    (x, y, z) -> info((sx << 4) + x, (sy << 4) + y, (sz << 4) + z));
            built.put(key, section);
        }
        return section;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }
}
