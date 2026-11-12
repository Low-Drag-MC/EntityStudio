package com.lowdragmc.entitystudio.runtime.simulation;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What a stage makes a sandbox of.
 *
 * @param source the level a copy reads its chunks and entities from, or null for a stage of its own
 * @param flat   a superflat sky: its horizon is the world's floor, so a stage near the bottom does not look like a cave
 */
record SandboxSetup(
        SimulationStage stage,
        Holder<DimensionType> type,
        ChunkGenerator generator,
        @Nullable ServerLevel source,
        boolean flat,
        Vec3 start,
        float startYaw,
        float startPitch,
        long dayTime) {}
