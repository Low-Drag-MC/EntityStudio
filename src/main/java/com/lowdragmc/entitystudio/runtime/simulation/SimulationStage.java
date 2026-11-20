package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.phys.Vec3;

/** Where a sandbox's ground comes from (doc 63 §5.4). */
public enum SimulationStage implements StringRepresentable {

    /** Superflat grass on plains without structures or decoration, at noon. */
    FLAT {
        @Override
        SandboxSetup setUp(ServerPlayer player, SimulationMode mode) {
            MinecraftServer server = player.server;
            var plains =
                    server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
            var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct(List.of())), plains, List.of());
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
            settings.getLayersInfo().add(new FlatLayerInfo(2, Blocks.DIRT));
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
            settings.updateLayers();
            var overworldType = server.registryAccess()
                    .registryOrThrow(Registries.DIMENSION_TYPE)
                    .getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
            // the overworld type's floor is -64, and four layers stand on it
            return new SandboxSetup(
                    SandboxPurpose.SIMULATION,
                    overworldType,
                    new FlatLevelSource(settings),
                    null,
                    true,
                    new Vec3(0.5, -60, 0.5),
                    0f,
                    0f,
                    6000);
        }
    },

    /**
     * The dimension the player is in, copied as it is needed (doc 63 §6): a chunk or its entities read from the world's
     * save until the sandbox has its own, written to its own folder. Entered where the player stands.
     */
    WORLD {
        @Override
        SandboxSetup setUp(ServerPlayer player, SimulationMode mode) {
            ServerLevel source = player.serverLevel();
            if (source instanceof SandboxLevel) {
                throw new IllegalStateException("a copy of the world is made from outside the sandboxes");
            }
            return new SandboxSetup(
                    SandboxPurpose.SIMULATION,
                    source.dimensionTypeRegistration(),
                    source.getChunkSource().getGenerator(),
                    source,
                    source.isFlat(),
                    player.position(),
                    player.getYRot(),
                    player.getXRot(),
                    source.getDayTime());
        }
    },

    /**
     * The scene being edited, copied as it is needed (doc 65 §8.1): its edit level is the source, as the world is for
     * {@link #WORLD} — what is simulated changes the copy, and stopping goes back into the edit level as it was. Played,
     * entered at the scene's spawn anchor when it has one (doc 65 §10.20); else, and watched, where the player stands in
     * it, as Unreal's Play From Here.
     */
    SCENE {
        @Override
        SandboxSetup setUp(ServerPlayer player, SimulationMode mode) {
            SandboxLevel source = SceneEditing.editLevel(player);
            if (source == null) {
                throw new IllegalStateException("a scene is simulated from its edit level");
            }
            SceneEditing.Spot spawn = mode == SimulationMode.PLAY ? SceneEditing.spawnOf(player) : null;
            return new SandboxSetup(
                    SandboxPurpose.SIMULATION,
                    source.dimensionTypeRegistration(),
                    source.getChunkSource().getGenerator(),
                    source,
                    true,
                    spawn != null ? spawn.pos() : player.position(),
                    spawn != null ? spawn.yaw() : player.getYRot(),
                    spawn != null ? spawn.pitch() : player.getXRot(),
                    source.getDayTime());
        }
    };

    public static final Codec<SimulationStage> CODEC = StringRepresentable.fromEnum(SimulationStage::values);
    public static final StreamCodec<ByteBuf, SimulationStage> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "es.simulation.stage." + getSerializedName();
    }

    abstract SandboxSetup setUp(ServerPlayer player, SimulationMode mode);
}
