package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The level's blocks as a query sees them</b>: what is loaded, and air where nothing is — so asking a
 * question never loads a chunk.
 *
 * <p>⚠️ {@code Level.getBlockState} on a server loads the chunk it names, and generates it if it was never
 * made: a Line Trace aimed a few thousand blocks out would stall the server on generation and leave every
 * chunk it crossed in the save. Vanilla's own collision takes the same way round
 * ({@code Level.getChunkForCollisions}, which answers null for a chunk that is not loaded).
 */
public final class LoadedBlocks implements BlockGetter {

    /**
     * How far along a trace blocks are looked for, in blocks — about Unreal's {@code WORLD_MAX} (21 km).
     * A ray walks every block it crosses, and one thirty million blocks long held the thread for minutes.
     */
    public static final double MAX_REACH = 16384;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private final Level level;
    private long lastChunk = Long.MIN_VALUE;
    @Nullable
    private BlockGetter lastGetter;

    public LoadedBlocks(Level level) {
        this.level = level;
    }

    /** A block column's coordinate, held inside the world border so a far bound cannot overflow a loop. */
    static int column(double coordinate) {
        return Mth.floor(Mth.clamp(coordinate, -Level.MAX_LEVEL_SIZE, Level.MAX_LEVEL_SIZE));
    }

    @Nullable
    private BlockGetter chunk(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return null;
        }
        int x = SectionPos.blockToSectionCoord(pos.getX());
        int z = SectionPos.blockToSectionCoord(pos.getZ());
        long key = ChunkPos.asLong(x, z);
        if (key != lastChunk) {
            lastChunk = key;
            lastGetter = level.getChunkForCollisions(x, z);
        }
        return lastGetter;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        BlockGetter chunk = chunk(pos);
        return chunk == null ? AIR : chunk.getBlockState(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        BlockGetter chunk = chunk(pos);
        return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        BlockGetter chunk = chunk(pos);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinBuildHeight() {
        return level.getMinBuildHeight();
    }

    /**
     * The first block {@code from → to} crosses the collision shape of — {@code Level.clip} as a query
     * asks it: blocks not loaded are air, and nothing past {@link #MAX_REACH} is looked at.
     */
    public BlockHitResult clip(Vec3 from, Vec3 to) {
        Vec3 end = to;
        double length = from.distanceTo(to);
        if (length > MAX_REACH) {
            WarnOnce.warn("collision-reach", "[es] a trace {} blocks long looks for blocks along its first {} only",
                    (long) length, (long) MAX_REACH);
            end = from.add(to.subtract(from).scale(MAX_REACH / length));
        }
        return clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
    }

    /** Whether {@code point} is inside a loaded block's collision shape. */
    public boolean inside(Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        BlockState state = getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        for (AABB part : state.getCollisionShape(this, pos).toAabbs()) {
            if (part.move(pos).contains(point)) {
                return true;
            }
        }
        return false;
    }
}
