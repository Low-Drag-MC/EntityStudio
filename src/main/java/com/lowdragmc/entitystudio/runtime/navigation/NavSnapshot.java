package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavBlockSource;
import com.lowdragmc.entitystudio.core.navigation.NavEntryProfiles;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.NavSectionBuilder;
import com.lowdragmc.entitystudio.core.navigation.NavVolume;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

/**
 * A section and its neighbourhood, copied on the server thread so a worker can build from it (doc 50 §4.3 ③).
 *
 * <p>The 3 × 3 × 3 sections around the one being built, each as its own {@link PalettedContainer#copy()} — the same
 * move vanilla's client makes before it hands a section to a mesh-compiling worker. A copy is a few kilobytes and a
 * microsecond; a worker reading the live container instead would be reading something the server thread is writing,
 * with nothing ordering the two (doc 50 R1 §6: every multi-threaded pathfinder in the Minecraft world does that).
 *
 * <p>A neighbour that is not loaded is {@link NavBlockInfo#UNKNOWN}; one above the build height or below the floor of
 * the world is {@link NavBlockInfo#OUT_OF_WORLD}. Positions holding a {@link NavBlockInfo#DYNAMIC} state are worked
 * out here, on the server thread, through a {@link LoadedLevelReader}, and carried along. The section itself is always
 * loaded: one that is not is never copied ({@code NavigationSystem} tracks only sections of accessible chunks, and
 * checks again before it copies).
 */
final class NavSnapshot implements NavBlockSource {

    private static final byte PRESENT = 0;
    private static final byte UNLOADED = 1;
    private static final byte OUTSIDE = 2;
    /** What a dynamic map answers for a position it has not got — never a real info: 1 bit past {@code UNKNOWN}. */
    private static final long MISSING = Long.MIN_VALUE | 1;

    final int sx;
    final int sy;
    final int sz;
    final long version;
    final int generation;
    private final NavEntryProfiles profiles;

    @SuppressWarnings("unchecked")
    private final PalettedContainer<BlockState>[] containers = new PalettedContainer[27];

    private final byte[] status = new byte[27];
    /** Per neighbour, its dynamic positions worked out (by index within it), or null when it has none. */
    private final Int2LongOpenHashMap[] dynamic = new Int2LongOpenHashMap[27];

    /** The modifiers touching the section, in {@link NavModifier#ORDER} — immutable, so carried as they are. */
    private final NavModifier[] modifiers;

    /**
     * The cells buildable surfaces make solid where the build reads, by {@link #surfaceKey}, worked out on the server
     * thread (doc 83 §17); null where there are none. A position whose block collides is the block's.
     */
    @Nullable
    private final Int2LongOpenHashMap surfaces;

    private NavSnapshot(
            int sx,
            int sy,
            int sz,
            long version,
            int generation,
            NavEntryProfiles profiles,
            NavModifier[] modifiers,
            @Nullable Int2LongOpenHashMap surfaces) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.version = version;
        this.generation = generation;
        this.profiles = profiles;
        this.modifiers = modifiers;
        this.surfaces = surfaces;
    }

    /** The key of the position ({@code x}, {@code y}, {@code z}) of the neighbourhood, from the section's corner. */
    static int surfaceKey(int x, int y, int z) {
        return (y + 16) << 12 | (z + 16) << 6 | (x + 16);
    }

    /** A new map of positions to infos, answering {@link #MISSING} for one it has not got. */
    static Int2LongOpenHashMap surfaceMap() {
        Int2LongOpenHashMap map = new Int2LongOpenHashMap();
        map.defaultReturnValue(MISSING);
        return map;
    }

    /**
     * A cell a surface makes solid, its top {@code top} blocks over its bottom: a solid with that top — inside the cell
     * under half a block, a floor in it as a slab's; over a block, a floor in the cell above as a fence's.
     */
    static long surfaceInfo(float top) {
        int top16 = Mth.clamp(Math.round(top * 16f), 8, 24);
        return NavBlockInfo.of(NavBlockInfo.SOLID, top16, 0)
                | NavBlockInfo.COLLIDES
                | (top16 == 16 ? NavBlockInfo.FULL : 0L);
    }

    /**
     * Copies section ({@code sx}, {@code sy}, {@code sz}) and its neighbours, sharing copies through {@code copies}
     * with every other snapshot taken in the same tick: most of a neighbourhood is somebody else's neighbourhood too.
     * {@code generation} and {@code profiles} are the block table's whose infos the copies read; {@code modifiers} the
     * ones touching the section, in {@link NavModifier#ORDER}; {@code surfaces} the cells buildable surfaces make solid
     * there, or null.
     */
    static NavSnapshot take(
            int sx,
            int sy,
            int sz,
            long version,
            int generation,
            NavEntryProfiles profiles,
            NavModifier[] modifiers,
            @Nullable Int2LongOpenHashMap surfaces,
            Copies copies) {
        NavSnapshot snapshot = new NavSnapshot(sx, sy, sz, version, generation, profiles, modifiers, surfaces);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int slot = slot(dx, dy, dz);
                    Copy copy = copies.of(sx + dx, sy + dy, sz + dz);
                    snapshot.status[slot] = copy.status;
                    snapshot.containers[slot] = copy.states;
                    snapshot.dynamic[slot] = copy.dynamic;
                }
            }
        }
        return snapshot;
    }

    private static int slot(int dx, int dy, int dz) {
        return (dx + 1) + 3 * ((dz + 1) + 3 * (dy + 1));
    }

    private static int index(int x, int y, int z) {
        return y << 8 | z << 4 | x;
    }

    @Override
    public long info(int x, int y, int z) {
        long info = blockInfo(x, y, z);
        if (surfaces == null || (info & (NavBlockInfo.COLLIDES | NavBlockInfo.UNKNOWN)) != 0) {
            return info;
        }
        long solid = surfaces.get(surfaceKey(x, y, z));
        return solid == MISSING ? info : solid;
    }

    /** What the block at ({@code x}, {@code y}, {@code z}) of the neighbourhood is, from the section's corner. */
    private long blockInfo(int x, int y, int z) {
        int dx = x < 0 ? -1 : x > 15 ? 1 : 0;
        int dy = y < 0 ? -1 : y > 15 ? 1 : 0;
        int dz = z < 0 ? -1 : z > 15 ? 1 : 0;
        int slot = slot(dx, dy, dz);
        byte state = status[slot];
        if (state == UNLOADED) {
            return NavBlockInfo.UNKNOWN;
        }
        if (state == OUTSIDE) {
            return NavBlockInfo.OUT_OF_WORLD;
        }
        BlockState block = containers[slot].get(x & 15, y & 15, z & 15);
        long info = ((NavStateInfo) block).entitystudio$navInfo();
        if ((info & NavBlockInfo.DYNAMIC) == 0) {
            return info;
        }
        Int2LongOpenHashMap worked = dynamic[slot];
        if (worked != null) {
            long at = worked.get(index(x & 15, y & 15, z & 15));
            if (at != MISSING) {
                return at;
            }
        }
        return info & ~NavBlockInfo.DYNAMIC;
    }

    /**
     * Builds the section, on a worker, from this copy only.
     *
     * <p>The copy is decoded into a flat array first: the builder reads each block several times (its own cell, the
     * cells above it for headroom, its neighbours' danger scans), and an array read is a load where a container read is
     * a palette lookup.
     */
    NavSection build(NavSectionBuilder builder, Window window) {
        int centre = slot(0, 0, 0);
        int below = slot(0, -1, 0);
        if (status[centre] != PRESENT) {
            return NavSection.empty(sx, sy, sz, version, generation);
        }
        if (surfaces == null
                && cannotHoldCells(containers[centre], status[below] == PRESENT ? containers[below] : null)) {
            return NavSection.empty(
                    sx,
                    sy,
                    sz,
                    version,
                    generation,
                    emptyVolume(containers[centre]).closedBy(modifiers, sx << 4, sy << 4, sz << 4));
        }
        window.fill(this);
        return builder.build(sx, sy, sz, version, generation, profiles, window, modifiers);
    }

    /**
     * Whether the palettes alone say there is nowhere to be in a section — most of a world: open sky, and stone.
     * {@code below} is the section under it, or null when there is none to stand on (the bottom of the world). Measured
     * (doc 50 §5.1): building an empty section the long way costs half what a section of ground does, all of it
     * decoding blocks that cannot hold a cell; asked on the server thread before copying, it saves the copy too.
     *
     * <ul>
     *   <li>All air: the only cells it could hold stand on the section below, so that one's palette has to hold
     *       something with a top to stand on — or something worked out where it is, which might.</li>
     *   <li>Nothing but full blocks no body passes through, none worked out where it is: no feet fit anywhere.</li>
     * </ul>
     *
     * <p>Conservative both ways: a palette that might hold something else (a global palette always might) is built
     * the long way.
     */
    static boolean cannotHoldCells(
            PalettedContainer<BlockState> states, @Nullable PalettedContainer<BlockState> below) {
        if (!states.maybeHas(state -> !state.isAir())) {
            return below == null
                    || !below.maybeHas(state -> {
                        long info = ((NavStateInfo) state).entitystudio$navInfo();
                        return (info & NavBlockInfo.DYNAMIC) != 0 || NavBlockInfo.supportTop(info) >= 16;
                    });
        }
        return !states.maybeHas(state -> {
            long info = ((NavStateInfo) state).entitystudio$navInfo();
            return (info & NavBlockInfo.DYNAMIC) != 0
                    || (info & NavBlockInfo.FULL) == 0
                    || NavBlockInfo.isBodyPassable(info);
        });
    }

    /** {@link #cannotHoldCells} for a live section of a loaded chunk. Server thread. */
    static boolean cannotHoldCells(LevelChunk chunk, int sy) {
        int index = chunk.getSectionIndexFromSectionY(sy);
        LevelChunkSection section = chunk.getSection(index);
        return cannotHoldCells(
                section.getStates(), index > 0 ? chunk.getSection(index - 1).getStates() : null);
    }

    /**
     * The volume of a section {@link #cannotHoldCells} said holds no cells: all air, or nothing but full blocks no body
     * passes through (doc 59 §5.1).
     */
    static NavVolume emptyVolume(PalettedContainer<BlockState> states) {
        return states.maybeHas(state -> !state.isAir()) ? NavVolume.SOLID : NavVolume.AIR;
    }

    /** {@link #emptyVolume} of a live section of a loaded chunk. Server thread. */
    static NavVolume emptyVolume(LevelChunk chunk, int sy) {
        return emptyVolume(
                chunk.getSection(chunk.getSectionIndexFromSectionY(sy)).getStates());
    }

    /** The decoded neighbourhood one worker builds against; reused from section to section. */
    static final class Window implements NavBlockSource {
        private static final int SPAN_XZ = 18;
        private static final int SPAN_Y = 17 + NavSectionBuilder.HEADROOM_REACH;
        private final long[] infos = new long[SPAN_XZ * SPAN_XZ * SPAN_Y];

        void fill(NavSnapshot snapshot) {
            int i = 0;
            for (int y = -1; y < SPAN_Y - 1; y++) {
                for (int z = -1; z < SPAN_XZ - 1; z++) {
                    for (int x = -1; x < SPAN_XZ - 1; x++) {
                        infos[i++] = snapshot.info(x, y, z);
                    }
                }
            }
        }

        @Override
        public long info(int x, int y, int z) {
            if (x < -1 || x > 16 || z < -1 || z > 16 || y < -1 || y >= SPAN_Y - 1) {
                return NavBlockInfo.UNKNOWN;
            }
            return infos[(x + 1) + SPAN_XZ * ((z + 1) + SPAN_XZ * (y + 1))];
        }
    }

    /** One section's copy, or why there is none. */
    record Copy(byte status, @Nullable PalettedContainer<BlockState> states, @Nullable Int2LongOpenHashMap dynamic) {}

    /**
     * The copies taken in one tick, so a section shared by several neighbourhoods is copied once. Server thread only;
     * thrown away at the end of the tick.
     */
    static final class Copies {
        private static final Copy UNLOADED_COPY = new Copy(UNLOADED, null, null);
        private static final Copy OUTSIDE_COPY = new Copy(OUTSIDE, null, null);
        private final ServerLevel level;
        private final LoadedLevelReader reader;
        private final LongOpenHashSet dynamicSections;
        private final Long2ObjectOpenHashMap<Copy> taken = new Long2ObjectOpenHashMap<>();
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        /**
         * {@code dynamicSections} is told, as each section is copied, whether it holds a block worked out
         * where it is — what a change next to one, which alters no info of its own, asks.
         */
        Copies(ServerLevel level, LoadedLevelReader reader, LongOpenHashSet dynamicSections) {
            this.level = level;
            this.reader = reader;
            this.dynamicSections = dynamicSections;
        }

        Copy of(int sx, int sy, int sz) {
            long key = NavSection.key(sx, sy, sz);
            Copy copy = taken.get(key);
            if (copy == null) {
                copy = take(sx, sy, sz, key);
                taken.put(key, copy);
            }
            return copy;
        }

        int size() {
            return taken.size();
        }

        private Copy take(int sx, int sy, int sz, long key) {
            if (sy < level.getMinSection() || sy >= level.getMaxSection()) {
                return OUTSIDE_COPY;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
            if (chunk == null) {
                return UNLOADED_COPY;
            }
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
            PalettedContainer<BlockState> states = section.getStates();
            Int2LongOpenHashMap worked = null;
            if (!section.hasOnlyAir() && states.maybeHas(s -> (NavBlockTable.info(s) & NavBlockInfo.DYNAMIC) != 0)) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = states.get(x, y, z);
                            if ((NavBlockTable.info(state) & NavBlockInfo.DYNAMIC) == 0) {
                                continue;
                            }
                            if (worked == null) {
                                worked = new Int2LongOpenHashMap();
                                worked.defaultReturnValue(MISSING);
                            }
                            pos.set((sx << 4) + x, (sy << 4) + y, (sz << 4) + z);
                            worked.put(index(x, y, z), NavBlockTable.computeAt(reader, pos, state));
                        }
                    }
                }
            }
            if (worked != null) {
                dynamicSections.add(key);
            } else {
                dynamicSections.remove(key);
            }
            return new Copy(PRESENT, states.copy(), worked);
        }
    }
}
