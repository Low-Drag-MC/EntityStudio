package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavBlockSource;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.NavSectionBuilder;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A section and its neighbourhood, copied on the server thread</b> so a worker can build from it
 * (doc 50 §4.3 ③).
 *
 * <p>The 3 × 3 × 3 sections around the one being built, each as its own
 * {@link PalettedContainer#copy()} — the same move vanilla's client makes before it hands a section to a
 * mesh-compiling worker. A copy is a few kilobytes and a microsecond; a worker reading the live
 * container instead would be reading something the server thread is writing, with nothing ordering the
 * two (doc 50 R1 §6: every multi-threaded pathfinder in the Minecraft world does that).
 *
 * <p>A neighbour that is not loaded is {@link NavBlockInfo#UNKNOWN}; one above the build height or
 * below the floor of the world is {@link NavBlockInfo#OUT_OF_WORLD}. Positions holding a
 * {@link NavBlockInfo#DYNAMIC} state are worked out here, on the server thread, against the live level,
 * and carried along.
 */
final class NavSnapshot implements NavBlockSource {

    private static final byte PRESENT = 0;
    private static final byte UNLOADED = 1;
    private static final byte OUTSIDE = 2;

    final int sx;
    final int sy;
    final int sz;
    final int version;
    final int generation;

    @SuppressWarnings("unchecked")
    private final PalettedContainer<BlockState>[] containers = new PalettedContainer[27];
    private final byte[] status = new byte[27];
    @Nullable
    private Long2LongOpenHashMap dynamic;

    private NavSnapshot(int sx, int sy, int sz, int version, int generation) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.version = version;
        this.generation = generation;
    }

    /**
     * <b>Copies section ({@code sx}, {@code sy}, {@code sz}) and its neighbours</b>, sharing copies through
     * {@code copies} with every other snapshot taken in the same tick — most of a neighbourhood is
     * somebody else's neighbourhood too.
     */
    static NavSnapshot take(ServerLevel level, int sx, int sy, int sz, int version, int generation, Copies copies) {
        NavSnapshot snapshot = new NavSnapshot(sx, sy, sz, version, generation);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int slot = slot(dx, dy, dz);
                    Copy copy = copies.of(level, sx + dx, sy + dy, sz + dz);
                    snapshot.status[slot] = copy.status;
                    snapshot.containers[slot] = copy.states;
                    if (copy.dynamic != null) {
                        if (snapshot.dynamic == null) {
                            snapshot.dynamic = new Long2LongOpenHashMap();
                        }
                        snapshot.dynamic.putAll(copy.dynamic);
                    }
                }
            }
        }
        return snapshot;
    }

    private static int slot(int dx, int dy, int dz) {
        return (dx + 1) + 3 * ((dz + 1) + 3 * (dy + 1));
    }

    @Override
    public long info(int x, int y, int z) {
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
        if ((info & NavBlockInfo.DYNAMIC) != 0 && dynamic != null) {
            long at = BlockPos.asLong((sx << 4) + x, (sy << 4) + y, (sz << 4) + z);
            if (dynamic.containsKey(at)) {
                return dynamic.get(at);
            }
        }
        return info & ~NavBlockInfo.DYNAMIC;
    }

    /**
     * <b>Builds the section</b> — on a worker, from this copy only.
     *
     * <p>The copy is decoded into a flat array first: the builder reads each block several times (its
     * own cell, the cells above it for headroom, its neighbours' danger scans), and an array read is a
     * load where a container read is a palette lookup.
     */
    NavSection build(NavSectionBuilder builder, Window window) {
        if (cannotHoldCells()) {
            return NavSection.empty(sx, sy, sz, version, generation);
        }
        window.fill(this);
        return builder.build(sx, sy, sz, version, generation, window);
    }

    /**
     * <b>Whether the palettes alone say there is nowhere to be here</b> — most of a world: open sky, and
     * stone. Measured (doc 50 §5.1): building an empty section the long way costs half what a section of
     * ground does, all of it decoding blocks that cannot hold a cell.
     *
     * <ul>
     *   <li>All air: the only cells it could hold stand on the section below, so that one's palette has to
     *       hold something with a top to stand on.</li>
     *   <li>Nothing but full blocks no body passes through: no feet fit anywhere.</li>
     * </ul>
     *
     * <p>Conservative both ways: a palette that might hold something else — a global palette always might
     * — is built the long way.
     */
    private boolean cannotHoldCells() {
        int centre = slot(0, 0, 0);
        if (status[centre] != PRESENT) {
            return true;
        }
        PalettedContainer<BlockState> states = containers[centre];
        if (!states.maybeHas(state -> !state.isAir())) {
            int below = slot(0, -1, 0);
            return status[below] != PRESENT || !containers[below].maybeHas(
                    state -> NavBlockInfo.supportTop(((NavStateInfo) state).entitystudio$navInfo()) >= 16);
        }
        return !states.maybeHas(state -> {
            long info = ((NavStateInfo) state).entitystudio$navInfo();
            return (info & NavBlockInfo.DYNAMIC) != 0 || (info & NavBlockInfo.FULL) == 0
                    || NavBlockInfo.isBodyPassable(info);
        });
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
    record Copy(byte status, @Nullable PalettedContainer<BlockState> states, @Nullable Long2LongOpenHashMap dynamic) {
    }

    /**
     * <b>The copies taken in one tick</b>, so a section shared by several neighbourhoods is copied once.
     * Server thread only; thrown away at the end of the tick.
     */
    static final class Copies {
        private static final Copy UNLOADED_COPY = new Copy(UNLOADED, null, null);
        private static final Copy OUTSIDE_COPY = new Copy(OUTSIDE, null, null);
        private final Long2ObjectOpenHashMap<Copy> taken = new Long2ObjectOpenHashMap<>();

        Copy of(ServerLevel level, int sx, int sy, int sz) {
            long key = NavSection.key(sx, sy, sz);
            Copy copy = taken.get(key);
            if (copy == null) {
                copy = take(level, sx, sy, sz);
                taken.put(key, copy);
            }
            return copy;
        }

        int size() {
            return taken.size();
        }

        private static Copy take(ServerLevel level, int sx, int sy, int sz) {
            if (sy < level.getMinSection() || sy >= level.getMaxSection()) {
                return OUTSIDE_COPY;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
            if (chunk == null) {
                return UNLOADED_COPY;
            }
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
            PalettedContainer<BlockState> states = section.getStates();
            Long2LongOpenHashMap dynamic = null;
            if (!section.hasOnlyAir()
                    && states.maybeHas(s -> (NavBlockTable.info(s) & NavBlockInfo.DYNAMIC) != 0)) {
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = states.get(x, y, z);
                            if ((NavBlockTable.info(state) & NavBlockInfo.DYNAMIC) == 0) {
                                continue;
                            }
                            pos.set((sx << 4) + x, (sy << 4) + y, (sz << 4) + z);
                            if (dynamic == null) {
                                dynamic = new Long2LongOpenHashMap();
                            }
                            dynamic.put(pos.asLong(), NavBlockTable.computeAt(level, pos, state));
                        }
                    }
                }
            }
            return new Copy(PRESENT, states.copy(), dynamic);
        }
    }
}
