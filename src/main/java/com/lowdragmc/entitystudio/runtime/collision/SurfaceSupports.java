package com.lowdragmc.entitystudio.runtime.collision;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * What a server level's buildable surfaces held (doc 83 §3.6): per empty cell whose face a surface held, whose surface
 * it was and which faces, and how (middle, rim). Saved with the level.
 *
 * <p>So what hangs on a surface stays while the surface is away. A model is one entity, its chunk loaded or not
 * independently of the chunks the model reaches over: an item frame on its far end checks what it hangs on every 100
 * ticks, a rail whenever a neighbour changes, and with the entity not loaded (yet) they would find nothing and drop.
 * A face held once is held while its surface is away, until the surface itself changes or goes ({@link #changed}).
 *
 * <p>Then what it held is looked at again — after {@link #GRACE}, so a tree built again (a reload, a prefab put back)
 * takes nothing down — as vanilla looks again when a block goes: the cells' neighbours are told, a torch whose wall is
 * gone drops, and one on a surface still there is written down again. A cell in a chunk not ticking waits for it.
 *
 * <p>An owner coming back is compared with what it held ({@link #returned}): changed while it was away, a face it no
 * longer holds goes the same way.
 */
public final class SurfaceSupports extends SavedData {

    static final String ID = "es_buildable_surfaces";

    /** Ticks a changed surface's cells wait before they are looked at again. */
    public static final long GRACE = 20;

    /** Of each server tick, at most. */
    private static final long BUDGET_NANOS = 1_000_000L;

    /** Cells waiting on a chunk that is not ticking looked at per tick, at most. */
    private static final int WAITING_LOOKS = 64;

    private static final long FRESH = Long.MIN_VALUE;

    static final class Mark {
        UUID owner;
        /** Two bits a face, in {@code Direction} order: its middle held, its rim held. */
        int faces;
        /** The game time its surface changed, or {@link #FRESH}. */
        long staleSince = FRESH;

        Mark(UUID owner) {
            this.owner = owner;
        }

        /**
         * Whether its surface changed and {@link #GRACE} is over. One that changed later than {@code now} is due too: the
         * clock went back (a crash between this record's save and the level's, a backup), and waiting for that time to come
         * again would hold up every cell behind it.
         */
        boolean isDue(long now) {
            return staleSince != FRESH && (now < staleSince || now - staleSince >= GRACE);
        }
    }

    private final Long2ObjectOpenHashMap<Mark> byCell = new Long2ObjectOpenHashMap<>();
    private final Map<UUID, LongOpenHashSet> byOwner = new HashMap<>();
    /** Cells whose surface changed, the earliest first. */
    private final LongLinkedOpenHashSet stale = new LongLinkedOpenHashSet();

    /**
     * Owners back in the level, whose record is compared with their surfaces once those are in place (§5). Not saved: a
     * level loading is every owner coming back.
     */
    private final ObjectLinkedOpenHashSet<UUID> returning = new ObjectLinkedOpenHashSet<>();

    /** The owner being compared, its cells as they were when it began and how far through them. */
    @Nullable
    private UUID comparing;

    private long[] comparingCells = new long[0];
    private int compared;

    /** What a level's surfaces hold now, for a record to be compared with. */
    interface Live {
        /** Whether {@code owner}'s surfaces hold {@code face} of {@code cell} as {@code type} asks. */
        boolean holds(Entity owner, BlockPos cell, Direction face, SupportType type);
    }

    SurfaceSupports() {}

    private static Factory<SurfaceSupports> factory() {
        return new Factory<>(SurfaceSupports::new, SurfaceSupports::load);
    }

    /** The level's record, made empty when it has none. */
    static SurfaceSupports of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(factory(), ID);
    }

    /** The level's record if it has one, read from its save. */
    @Nullable
    static SurfaceSupports existing(ServerLevel level) {
        return level.getDataStorage().get(factory(), ID);
    }

    boolean any() {
        return !byCell.isEmpty();
    }

    /** How many cells are recorded, for the tests. */
    public int size() {
        return byCell.size();
    }

    /** How many are waiting to be looked at again, for the tests. */
    public int staleCount() {
        return stale.size();
    }

    /**
     * How many of {@code owner}'s are waiting to be looked at again, for the tests that share a level: another test's
     * may wait behind a chunk no longer ticking for as long as the level runs.
     */
    public int staleCountOf(UUID owner) {
        LongOpenHashSet cells = byOwner.get(owner);
        if (cells == null) {
            return 0;
        }
        int count = 0;
        for (long cell : cells) {
            Mark mark = byCell.get(cell);
            if (mark != null && mark.staleSince != FRESH) {
                count++;
            }
        }
        return count;
    }

    /** The bits {@code type} needs of {@code face}. */
    static int bits(Direction face, SupportType type) {
        int middle = 1 << (face.get3DDataValue() * 2);
        int rim = middle << 1;
        return switch (type) {
            case FULL -> middle | rim;
            case CENTER -> middle;
            case RIGID -> rim;
        };
    }

    /** {@code owner}'s surface holds {@code face} of {@code cell} as {@code type} asks, now. */
    void hold(long cell, UUID owner, Direction face, SupportType type) {
        int bits = bits(face, type);
        Mark mark = byCell.get(cell);
        if (mark != null && mark.owner.equals(owner) && mark.staleSince == FRESH && (mark.faces & bits) == bits) {
            return; // the common case: asked again, nothing new
        }
        if (mark == null) {
            mark = new Mark(owner);
            byCell.put(cell, mark);
            ownedBy(owner).add(cell);
        } else if (!mark.owner.equals(owner)) {
            // another surface now: only what it holds is its, so the first one changing takes nothing of it down
            disown(mark.owner, cell);
            mark.owner = owner;
            mark.faces = 0;
            ownedBy(owner).add(cell);
        }
        // a cell waiting to be looked at again stays waiting: its other faces may hang on the surface that changed
        mark.faces |= bits;
        setDirty();
    }

    /**
     * Whether a face is held as it was recorded: with its surface away (unloaded, not placed yet) it still is; once the
     * surface changed, only for {@link #GRACE}.
     */
    boolean holds(long cell, Direction face, SupportType type, long now) {
        Mark mark = byCell.get(cell);
        if (mark == null) {
            return false;
        }
        int bits = bits(face, type);
        return (mark.faces & bits) == bits && !mark.isDue(now);
    }

    /** {@code owner}'s surfaces changed or went: every cell they held is looked at again. */
    void changed(UUID owner, long now) {
        changed(
                owner,
                now,
                Integer.MIN_VALUE,
                Integer.MIN_VALUE,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                Integer.MAX_VALUE,
                Integer.MAX_VALUE);
    }

    /**
     * One of {@code owner}'s surfaces changed or went: the cells it held were in the sections from the min to the max
     * corner, and only those are looked at again. Not every cell the owner held: one door that swings would otherwise
     * have the whole of a scene looked at again every tick.
     */
    void changed(UUID owner, long now, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        LongOpenHashSet cells = byOwner.get(owner);
        if (cells == null) {
            return;
        }
        boolean any = false;
        for (long cell : cells) {
            int sx = SectionPos.blockToSectionCoord(BlockPos.getX(cell));
            int sy = SectionPos.blockToSectionCoord(BlockPos.getY(cell));
            int sz = SectionPos.blockToSectionCoord(BlockPos.getZ(cell));
            if (sx < minX || sx > maxX || sy < minY || sy > maxY || sz < minZ || sz > maxZ) {
                continue;
            }
            Mark mark = byCell.get(cell);
            if (mark != null && mark.staleSince == FRESH) {
                mark.staleSince = now;
                stale.add(cell);
                any = true;
            }
        }
        if (any) {
            setDirty();
        }
    }

    /** {@code owner} came into the level: if it held anything, what it holds is compared with that once it has run. */
    void returned(UUID owner) {
        if (byOwner.containsKey(owner)) {
            returning.add(owner);
        }
    }

    /** Whether {@code owner} is waiting to be compared, for the tests. */
    public boolean isReturning(UUID owner) {
        return returning.contains(owner) || owner.equals(comparing);
    }

    /**
     * Within the tick's budget: owners back compared with their record, then the cells whose surface changed more than
     * {@link #GRACE} ago looked at again — the record dropped, and the cell's neighbours told as when a block there goes;
     * each asks again, and what is still held is written down again.
     */
    void tick(ServerLevel level, Live live) {
        if (stale.isEmpty() && returning.isEmpty() && comparing == null) {
            return;
        }
        long now = level.getGameTime();
        long deadline = System.nanoTime() + BUDGET_NANOS;
        compareReturned(level, live, now, deadline);
        dropStale(level, now, deadline);
    }

    /**
     * An owner back may not be what it was when it went: its prefab edited, a wall taken out of it or ticked off. Once it
     * has run {@link #GRACE} ticks — its trees built and its surfaces in place — each face it held is asked of it again,
     * by rays alone; one it no longer holds is due at once (§3.6), one it does is left as it is. Gone again before the
     * end, it is compared from the start when it is next back.
     */
    private void compareReturned(ServerLevel level, Live live, long now, long deadline) {
        while (System.nanoTime() < deadline) {
            if (comparing == null && !nextReturned(level)) {
                return;
            }
            Entity owner = level.getEntity(comparing);
            if (owner == null || owner.isRemoved()) {
                comparing = null;
                continue;
            }
            while (compared < comparingCells.length && System.nanoTime() < deadline) {
                compare(comparingCells[compared++], owner, live, now);
            }
            if (compared < comparingCells.length) {
                return;
            }
            comparing = null;
        }
    }

    /** The first owner back that has run long enough to be compared, made the one compared; false when none has. */
    private boolean nextReturned(ServerLevel level) {
        for (ObjectIterator<UUID> it = returning.iterator(); it.hasNext(); ) {
            UUID owner = it.next();
            Entity back = level.getEntity(owner);
            LongOpenHashSet cells = byOwner.get(owner);
            if (back == null || back.isRemoved() || cells == null) {
                it.remove(); // away again, or nothing of its record left: its next return compares
                continue;
            }
            if (back.tickCount < GRACE) {
                continue;
            }
            it.remove();
            comparing = owner;
            comparingCells = cells.toLongArray();
            compared = 0;
            return true;
        }
        return false;
    }

    private void compare(long cell, Entity owner, Live live, long now) {
        Mark mark = byCell.get(cell);
        if (mark == null || mark.staleSince != FRESH || !mark.owner.equals(owner.getUUID())) {
            return;
        }
        BlockPos pos = BlockPos.of(cell);
        for (Direction face : Direction.values()) {
            int middle = bits(face, SupportType.CENTER);
            int rim = bits(face, SupportType.RIGID);
            if ((mark.faces & middle) != 0 && !live.holds(owner, pos, face, SupportType.CENTER)
                    || (mark.faces & rim) != 0 && !live.holds(owner, pos, face, SupportType.RIGID)) {
                mark.staleSince = now - GRACE;
                stale.addAndMoveToFirst(cell);
                setDirty();
                return;
            }
        }
    }

    private void dropStale(ServerLevel level, long now, long deadline) {
        int waitingLooks = 0;
        int looks = stale.size();
        while (looks-- > 0 && !stale.isEmpty() && System.nanoTime() < deadline) {
            long cell = stale.firstLong();
            Mark mark = byCell.get(cell);
            if (mark == null || mark.staleSince == FRESH) {
                stale.removeFirstLong();
                continue;
            }
            if (!mark.isDue(now)) {
                break; // the earliest first: the rest are younger still
            }
            BlockPos pos = BlockPos.of(cell);
            if (!level.shouldTickBlocksAt(pos)) {
                // its chunk, or a neighbour's, may not be there to be told: later, behind the rest
                stale.removeFirstLong();
                stale.add(cell);
                if (++waitingLooks >= WAITING_LOOKS) {
                    break;
                }
                continue;
            }
            stale.removeFirstLong();
            byCell.remove(cell);
            disown(mark.owner, cell);
            setDirty();
            BlockState here = level.getBlockState(pos);
            if (here.getCollisionShape(level, pos).isEmpty()) {
                // vanilla's own way a block going is heard: shapes first (a torch, a ladder, a sign), then neighbours
                // (a rail, redstone)
                here.updateNeighbourShapes(level, pos, Block.UPDATE_ALL);
                level.updateNeighborsAt(pos, here.getBlock());
                // a fluid's face is written on the fluid's own cell too (stopsFlow): one walled in alone would never
                // hear it
                FluidState fluid = here.getFluidState();
                if (!fluid.isEmpty()) {
                    level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
                }
            }
        }
    }

    private LongOpenHashSet ownedBy(UUID owner) {
        return byOwner.computeIfAbsent(owner, key -> new LongOpenHashSet());
    }

    private void disown(UUID owner, long cell) {
        LongOpenHashSet cells = byOwner.get(owner);
        if (cells != null && cells.remove(cell) && cells.isEmpty()) {
            byOwner.remove(owner);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2ObjectOpenHashMap.Entry<Mark> entry : byCell.long2ObjectEntrySet()) {
            Mark mark = entry.getValue();
            CompoundTag each = new CompoundTag();
            each.putLong("cell", entry.getLongKey());
            each.putUUID("owner", mark.owner);
            each.putInt("faces", mark.faces);
            if (mark.staleSince != FRESH) {
                each.putLong("stale_since", mark.staleSince);
            }
            list.add(each);
        }
        tag.put("cells", list);
        return tag;
    }

    static SurfaceSupports load(CompoundTag tag, @Nullable HolderLookup.Provider registries) {
        SurfaceSupports supports = new SurfaceSupports();
        ListTag list = tag.getList("cells", Tag.TAG_COMPOUND);
        List<long[]> waiting = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            if (!each.hasUUID("owner")) {
                continue;
            }
            long cell = each.getLong("cell");
            Mark mark = new Mark(each.getUUID("owner"));
            mark.faces = each.getInt("faces");
            if (each.contains("stale_since", Tag.TAG_LONG)) {
                mark.staleSince = each.getLong("stale_since");
                waiting.add(new long[] {mark.staleSince, cell});
            }
            supports.byCell.put(cell, mark);
            supports.ownedBy(mark.owner).add(cell);
        }
        waiting.sort(Comparator.comparingLong(pair -> pair[0]));
        for (long[] pair : waiting) {
            supports.stale.add(pair[1]);
        }
        return supports;
    }
}
