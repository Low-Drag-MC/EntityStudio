package com.lowdragmc.entitystudio.runtime.simulation;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Where a sandbox's ground comes from (doc 63 §5.4). */
public enum SimulationStage implements StringRepresentable {

    /** Superflat grass on plains without structures or decoration, at noon. */
    FLAT {
        @Override
        ChunkGenerator generator(MinecraftServer server) {
            var plains = server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
            var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct(List.of())), plains, List.of());
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
            settings.getLayersInfo().add(new FlatLayerInfo(2, Blocks.DIRT));
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
            settings.updateLayers();
            return new FlatLevelSource(settings);
        }

        @Override
        boolean flat() {
            return true;
        }

        @Override
        Vec3 start() {
            // the overworld type's floor is -64, and four layers stand on it
            return new Vec3(0.5, -60, 0.5);
        }

        @Override
        long dayTime(MinecraftServer server) {
            return 6000;
        }
    };

    public static final Codec<SimulationStage> CODEC = StringRepresentable.fromEnum(SimulationStage::values);
    public static final StreamCodec<ByteBuf, SimulationStage> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    abstract ChunkGenerator generator(MinecraftServer server);

    /** A superflat sky: its horizon is the world's floor, so a stage at y -60 does not look like a cave. */
    abstract boolean flat();

    abstract Vec3 start();

    float startYaw() {
        return 0f;
    }

    abstract long dayTime(MinecraftServer server);
}
