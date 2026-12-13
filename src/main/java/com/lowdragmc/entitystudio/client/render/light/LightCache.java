package com.lowdragmc.entitystudio.client.render.light;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.Arrays;
import java.util.function.IntConsumer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import org.jetbrains.annotations.Nullable;

/**
 * Which sections' light {@link LevelLightVolume} keeps, in which brick, and when each is read, read again and let go:
 * all of it but the GL.
 *
 * <p>A change is seen without listening for one: the light engine never writes a layer it has handed out (it copies
 * first, {@code LayerLightSectionStorage}), so a section whose layer is another object than the one read may have
 * changed, and one whose layer is the same has not. A section whose sky light is borrowed from one above is watched
 * through that one.
 */
final class LightCache {

    private static final long NONE = Long.MIN_VALUE;

    final LightWindow window = new LightWindow();
    /** The window cells whose page changed since {@link #clean}; empty while the low corner is past the high. */
    int dirtyX0, dirtyY0, dirtyZ0, dirtyX1 = -1, dirtyY1 = -1, dirtyZ1 = -1;

    private final int firstPerSide;
    private final int maxPerSide;
    private final int loadBudget;
    private final int checkBudget;

    private final Long2IntOpenHashMap kept = new Long2IntOpenHashMap();
    private final IntArrayList pending = new IntArrayList();
    private final IntArrayList free = new IntArrayList();
    private final IntArrayList evictable = new IntArrayList();
    private int evictableFrame = Integer.MIN_VALUE;

    private int frame = Integer.MIN_VALUE;
    private int[] asked = new int[0];
    private int loads, reloads, loadsLastFrame, reloadsLastFrame;
    /** Kept sections checked this frame, at its start and as they are asked for again. */
    private int checks;

    private int checkCursor;

    private int perSide;
    /** Bricks handed out so far; those let go since are on {@link #free}. */
    private int slots;

    private long[] section = new long[0];
    private int[] usedFrame = new int[0];
    private long[] usedAt = new long[0];
    private Object[] blockRead = new Object[0];
    private Object[] skyRead = new Object[0];
    private int[] skyFrom = new int[0];
    private boolean[] queued = new boolean[0];

    /**
     * @param firstPerSide bricks a side of the pool once anything is kept
     * @param maxPerSide   bricks a side it grows to at most
     * @param loadBudget   sections read for the first time in a frame
     * @param checkBudget  kept sections checked for a change in a frame
     */
    LightCache(int firstPerSide, int maxPerSide, int loadBudget, int checkBudget) {
        this.firstPerSide = firstPerSide;
        this.maxPerSide = maxPerSide;
        this.loadBudget = loadBudget;
        this.checkBudget = checkBudget;
        kept.defaultReturnValue(-1);
    }

    /** Once a frame, before the first {@link #require}: what was asked for in the frame before is checked for a change. */
    void beginFrame(int now, LightBricks.Source source) {
        if (now == frame) {
            return;
        }
        int previous = frame;
        boolean next = previous == now - 1;
        loadsLastFrame = next ? loads : 0;
        reloadsLastFrame = next ? reloads : 0;
        loads = 0;
        reloads = 0;
        checks = 0;
        frame = now;
        if (next) {
            check(previous, source);
        }
    }

    /** Moves the window to start at section ({@code x}, {@code y}, {@code z}); the sections it leaves are let go. */
    void place(int x, int y, int z, int sizeXZ, int sizeY) {
        if (x == window.originX
                && y == window.originY
                && z == window.originZ
                && sizeXZ == window.sizeXZ
                && sizeY == window.sizeY) {
            return;
        }
        window.place(x, y, z, sizeXZ, sizeY);
        if (asked.length != window.pages.length) {
            asked = new int[window.pages.length];
        }
        Arrays.fill(asked, Integer.MIN_VALUE);
        for (ObjectIterator<Long2IntMap.Entry> it = kept.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            Long2IntMap.Entry entry = it.next();
            long key = entry.getLongKey();
            int brick = entry.getIntValue();
            int page = window.page(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
            if (page >= 0) {
                window.pages[page] = (short) (brick + 1);
            } else {
                it.remove();
                vacate(brick);
                free.add(brick);
            }
        }
        // only this window's cells: a box left from a larger one would reach past it
        clean();
        dirtyAll();
    }

    /**
     * Asks for the light of the blocks in a box of world positions this frame, a block and a half out on every side: the
     * half-block step along a normal, then the blocks around that point. A section not kept is read if the frame's
     * budget allows, and otherwise in a frame to come.
     */
    void require(
            LightBricks.Source source,
            long now,
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ) {
        int x0 = Math.max(SectionPos.blockToSectionCoord(minX - 1.5), window.originX);
        int y0 = Math.max(SectionPos.blockToSectionCoord(minY - 1.5), window.originY);
        int z0 = Math.max(SectionPos.blockToSectionCoord(minZ - 1.5), window.originZ);
        int x1 = Math.min(SectionPos.blockToSectionCoord(maxX + 1.5), window.originX + window.sizeXZ - 1);
        int y1 = Math.min(SectionPos.blockToSectionCoord(maxY + 1.5), window.originY + window.sizeY - 1);
        int z1 = Math.min(SectionPos.blockToSectionCoord(maxZ + 1.5), window.originZ + window.sizeXZ - 1);
        for (int sy = y0; sy <= y1; sy++) {
            for (int sz = z0; sz <= z1; sz++) {
                for (int sx = x0; sx <= x1; sx++) {
                    int page = window.page(sx, sy, sz);
                    if (asked[page] == frame) {
                        continue;
                    }
                    asked[page] = frame;
                    long key = SectionPos.asLong(sx, sy, sz);
                    int brick = kept.get(key);
                    if (brick < 0) {
                        if (loads >= loadBudget || (brick = allocate()) < 0) {
                            continue;
                        }
                        loads++;
                        section[brick] = key;
                        read(brick, source, sx, sy, sz);
                        kept.put(key, brick);
                        window.pages[page] = (short) (brick + 1);
                        dirty(sx - window.originX, sy - window.originY, sz - window.originZ);
                    } else if (usedFrame[brick] < frame - 1 && checks < checkBudget) {
                        // not asked for last frame, so not among those checked at this one's start; past the budget it
                        // is among the next frame's
                        checks++;
                        checkOne(brick, source);
                    }
                    usedFrame[brick] = frame;
                    usedAt[brick] = now;
                }
            }
        }
    }

    /** Lets go of a chunk column's sections: the client unloaded it. */
    void releaseColumn(int sx, int sz) {
        for (int sy = window.originY, top = sy + window.sizeY; sy < top; sy++) {
            int brick = kept.get(SectionPos.asLong(sx, sy, sz));
            if (brick >= 0) {
                forget(brick);
                free.add(brick);
            }
        }
    }

    /**
     * Lets go of the sections not asked for in {@code idleMs}, then moves what is left into a smaller pool once it would
     * fill no more than a quarter of it; all of it when nothing is left.
     */
    void maintain(long now, long idleMs) {
        for (int brick = 0; brick < slots; brick++) {
            if (section[brick] != NONE && now - usedAt[brick] >= idleMs) {
                forget(brick);
                free.add(brick);
            }
        }
        if (kept.isEmpty()) {
            reset();
            return;
        }
        int side = perSide;
        while (side > firstPerSide && kept.size() * 4 <= cube(side / 2)) {
            side /= 2;
        }
        if (side != perSide) {
            compact(side);
        }
    }

    void reset() {
        kept.clear();
        pending.clear();
        free.clear();
        evictable.clear();
        evictableFrame = Integer.MIN_VALUE;
        window.place(0, 0, 0, 0, 0);
        window.bricks = new byte[0];
        asked = new int[0];
        frame = Integer.MIN_VALUE;
        loads = reloads = loadsLastFrame = reloadsLastFrame = checks = 0;
        checkCursor = 0;
        perSide = 0;
        slots = 0;
        section = new long[0];
        usedFrame = new int[0];
        usedAt = new long[0];
        blockRead = new Object[0];
        skyRead = new Object[0];
        skyFrom = new int[0];
        queued = new boolean[0];
        clean();
    }

    // ---- what the GL side reads

    int frame() {
        return frame;
    }

    int perSide() {
        return perSide;
    }

    int capacity() {
        return cube(perSide);
    }

    int kept() {
        return kept.size();
    }

    int loadsLastFrame() {
        return loadsLastFrame;
    }

    int reloadsLastFrame() {
        return reloadsLastFrame;
    }

    boolean hasPending() {
        return !pending.isEmpty();
    }

    /** Hands each brick read since the last call to {@code send}, once. */
    void drainPending(IntConsumer send) {
        for (int i = 0; i < pending.size(); i++) {
            int brick = pending.getInt(i);
            queued[brick] = false;
            if (section[brick] != NONE) {
                send.accept(brick);
            }
        }
        pending.clear();
    }

    /** Every kept brick is to be sent again: the texture was made again. */
    void queueAll() {
        pending.clear();
        for (int brick = 0; brick < slots; brick++) {
            queued[brick] = section[brick] != NONE;
            if (queued[brick]) {
                pending.add(brick);
            }
        }
    }

    boolean pagesDirty() {
        return dirtyX0 <= dirtyX1;
    }

    void clean() {
        dirtyX0 = dirtyY0 = dirtyZ0 = 0;
        dirtyX1 = dirtyY1 = dirtyZ1 = -1;
    }

    // ---- reading

    /** Up to the budget of the sections asked for in frame {@code asked}, in turn: read again those that changed. */
    private void check(int asked, LightBricks.Source source) {
        int count = slots;
        if (count == 0) {
            return;
        }
        if (checkCursor >= count) {
            checkCursor = 0;
        }
        for (int n = count; n > 0 && checks < checkBudget; n--) {
            int brick = checkCursor;
            checkCursor = checkCursor + 1 >= count ? 0 : checkCursor + 1;
            if (section[brick] != NONE && usedFrame[brick] == asked) {
                checks++;
                checkOne(brick, source);
            }
        }
    }

    private void checkOne(int brick, LightBricks.Source source) {
        long key = section[brick];
        int sx = SectionPos.x(key);
        int sy = SectionPos.y(key);
        int sz = SectionPos.z(key);
        DataLayer block = source.layer(LightLayer.BLOCK, sx, sy, sz);
        int from = LightBricks.skyFrom(source, sx, sy, sz);
        DataLayer sky = skyLayer(source, sx, from, sz);
        if (block != blockRead[brick] || sky != skyRead[brick] || from != skyFrom[brick]) {
            store(brick, sy, block, sky, from);
            reloads++;
        }
    }

    private void read(int brick, LightBricks.Source source, int sx, int sy, int sz) {
        int from = LightBricks.skyFrom(source, sx, sy, sz);
        store(brick, sy, source.layer(LightLayer.BLOCK, sx, sy, sz), skyLayer(source, sx, from, sz), from);
    }

    @Nullable
    private static DataLayer skyLayer(LightBricks.Source source, int sx, int from, int sz) {
        return from == LightBricks.SKY_NONE || from == LightBricks.SKY_FROM_TOP
                ? null
                : source.layer(LightLayer.SKY, sx, from, sz);
    }

    private void store(int brick, int sy, @Nullable DataLayer block, @Nullable DataLayer sky, int from) {
        LightBricks.pack(window.bricks, brick * LightBricks.BYTES, sy, block, sky, from);
        blockRead[brick] = block;
        skyRead[brick] = sky;
        skyFrom[brick] = from;
        if (!queued[brick]) {
            queued[brick] = true;
            pending.add(brick);
        }
    }

    // ---- bricks

    private int allocate() {
        if (!free.isEmpty()) {
            return free.popInt();
        }
        if (slots < capacity()) {
            return slots++;
        }
        if (perSide < maxPerSide) {
            grow(perSide == 0 ? firstPerSide : perSide * 2);
            return slots++;
        }
        return evict();
    }

    /**
     * The brick longest not asked for, let go. Never one asked for this frame or the last: what does not fit then is
     * taken at the mesh's one place, rather than read again every frame in turn.
     */
    private int evict() {
        if (evictableFrame != frame) {
            evictableFrame = frame;
            evictable.clear();
            for (int brick = 0; brick < slots; brick++) {
                if (section[brick] != NONE && usedFrame[brick] < frame - 1) {
                    evictable.add(brick);
                }
            }
            // the oldest last, where they are taken from
            int[] used = usedFrame;
            IntArrays.quickSort(evictable.elements(), 0, evictable.size(), (a, b) -> Integer.compare(used[b], used[a]));
        }
        while (!evictable.isEmpty()) {
            int brick = evictable.popInt();
            if (section[brick] != NONE && usedFrame[brick] < frame - 1) {
                forget(brick);
                return brick;
            }
        }
        return -1;
    }

    /** Takes a brick's section out of the cache and the window; the brick is the caller's. */
    private void forget(int brick) {
        long key = section[brick];
        kept.remove(key);
        int sx = SectionPos.x(key);
        int sy = SectionPos.y(key);
        int sz = SectionPos.z(key);
        int page = window.page(sx, sy, sz);
        if (page >= 0) {
            window.pages[page] = 0;
            dirty(sx - window.originX, sy - window.originY, sz - window.originZ);
        }
        vacate(brick);
    }

    /** Drops what a brick held, so the layers it was read from can be collected. */
    private void vacate(int brick) {
        section[brick] = NONE;
        blockRead[brick] = null;
        skyRead[brick] = null;
    }

    private void grow(int side) {
        int capacity = cube(side);
        int was = section.length;
        section = Arrays.copyOf(section, capacity);
        Arrays.fill(section, was, capacity, NONE);
        usedFrame = Arrays.copyOf(usedFrame, capacity);
        usedAt = Arrays.copyOf(usedAt, capacity);
        blockRead = Arrays.copyOf(blockRead, capacity);
        skyRead = Arrays.copyOf(skyRead, capacity);
        skyFrom = Arrays.copyOf(skyFrom, capacity);
        queued = Arrays.copyOf(queued, capacity);
        window.bricks = Arrays.copyOf(window.bricks, capacity * LightBricks.BYTES);
        perSide = side;
    }

    /** Moves the kept bricks to the front of a pool {@code side} bricks a side. */
    private void compact(int side) {
        int capacity = cube(side);
        long[] toSection = new long[capacity];
        Arrays.fill(toSection, NONE);
        int[] toUsedFrame = new int[capacity];
        long[] toUsedAt = new long[capacity];
        Object[] toBlock = new Object[capacity];
        Object[] toSky = new Object[capacity];
        int[] toSkyFrom = new int[capacity];
        byte[] toBricks = new byte[capacity * LightBricks.BYTES];
        int n = 0;
        for (ObjectIterator<Long2IntMap.Entry> it = kept.long2IntEntrySet().fastIterator(); it.hasNext(); n++) {
            Long2IntMap.Entry entry = it.next();
            int from = entry.getIntValue();
            toSection[n] = section[from];
            toUsedFrame[n] = usedFrame[from];
            toUsedAt[n] = usedAt[from];
            toBlock[n] = blockRead[from];
            toSky[n] = skyRead[from];
            toSkyFrom[n] = skyFrom[from];
            System.arraycopy(
                    window.bricks, from * LightBricks.BYTES, toBricks, n * LightBricks.BYTES, LightBricks.BYTES);
            entry.setValue(n);
        }
        section = toSection;
        usedFrame = toUsedFrame;
        usedAt = toUsedAt;
        blockRead = toBlock;
        skyRead = toSky;
        skyFrom = toSkyFrom;
        queued = new boolean[capacity];
        window.bricks = toBricks;
        slots = n;
        perSide = side;
        free.clear();
        evictableFrame = Integer.MIN_VALUE;
        checkCursor = 0;
        // a texture of this size may still hold what was there before it grew: each is sent again where it is now
        queueAll();
        Arrays.fill(window.pages, (short) 0);
        for (ObjectIterator<Long2IntMap.Entry> it = kept.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            Long2IntMap.Entry entry = it.next();
            long key = entry.getLongKey();
            window.pages[window.page(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key))] =
                    (short) (entry.getIntValue() + 1);
        }
        dirtyAll();
    }

    private void dirty(int x, int y, int z) {
        if (dirtyX0 > dirtyX1) {
            dirtyX0 = dirtyX1 = x;
            dirtyY0 = dirtyY1 = y;
            dirtyZ0 = dirtyZ1 = z;
            return;
        }
        dirtyX0 = Math.min(dirtyX0, x);
        dirtyY0 = Math.min(dirtyY0, y);
        dirtyZ0 = Math.min(dirtyZ0, z);
        dirtyX1 = Math.max(dirtyX1, x);
        dirtyY1 = Math.max(dirtyY1, y);
        dirtyZ1 = Math.max(dirtyZ1, z);
    }

    private void dirtyAll() {
        if (window.sizeXZ > 0 && window.sizeY > 0) {
            dirty(0, 0, 0);
            dirty(window.sizeXZ - 1, window.sizeY - 1, window.sizeXZ - 1);
        }
    }

    private static int cube(int side) {
        return side * side * side;
    }
}
