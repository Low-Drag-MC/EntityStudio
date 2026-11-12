package com.lowdragmc.entitystudio.runtime.navigation;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A server level that answers only from the chunks already loaded</b> — what a block's hooks are
 * asked through when navigation works a {@code DYNAMIC} block out at its position
 * ({@link NavBlockTable#computeAt}).
 *
 * <p>⚠️ The level itself would load: {@code ServerLevel.getBlockState} on a chunk that is not loaded
 * loads it, on the server thread, and a mod's hook that looks at a neighbour across a chunk border
 * would have navigation loading chunks. Here a block in a chunk that is not loaded is air and asking
 * for the chunk itself fails — the hook's own answer then counts as unknown and the block as solid.
 *
 * <p>A {@link LevelReader} and not just a block getter, because the ladder hook ({@code isLadder}) takes
 * one. Everything that is not a block, a fluid or a chunk is the level's own answer.
 */
final class LoadedLevelReader implements LevelReader {

    private final ServerLevel level;

    LoadedLevelReader(ServerLevel level) {
        this.level = level;
    }

    @Nullable
    private LevelChunk chunkAt(BlockPos pos) {
        return level.getChunkSource()
                .getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return Blocks.VOID_AIR.defaultBlockState();
        }
        LevelChunk chunk = chunkAt(pos);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return Fluids.EMPTY.defaultFluidState();
        }
        LevelChunk chunk = chunkAt(pos);
        return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        LevelChunk chunk = level.isOutsideBuildHeight(pos) ? null : chunkAt(pos);
        // CHECK, not the level's IMMEDIATE: asking must not make one
        return chunk == null ? null : chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
    }

    @Nullable
    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean requireChunk) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null && requireChunk) {
            throw new IllegalStateException("navigation does not load chunks (" + x + ", " + z + ")");
        }
        return chunk;
    }

    @Override
    @Deprecated
    public boolean hasChunk(int x, int z) {
        return level.getChunkSource().getChunkNow(x, z) != null;
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        return level.getHeight(type, x, z);
    }

    @Override
    public int getSkyDarken() {
        return level.getSkyDarken();
    }

    @Override
    public BiomeManager getBiomeManager() {
        return level.getBiomeManager();
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
        return level.getUncachedNoiseBiome(x, y, z);
    }

    @Override
    public boolean isClientSide() {
        return false;
    }

    @Override
    @Deprecated
    public int getSeaLevel() {
        return level.getSeaLevel();
    }

    @Override
    public DimensionType dimensionType() {
        return level.dimensionType();
    }

    @Override
    public RegistryAccess registryAccess() {
        return level.registryAccess();
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return level.enabledFeatures();
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return level.getShade(direction, shade);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return level.getLightEngine();
    }

    @Override
    public WorldBorder getWorldBorder() {
        return level.getWorldBorder();
    }

    @Override
    public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB box) {
        return List.of();
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinBuildHeight() {
        return level.getMinBuildHeight();
    }
}
