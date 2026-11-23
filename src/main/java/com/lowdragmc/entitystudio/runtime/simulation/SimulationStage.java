package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneStage;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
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
        Ground setUp(ServerPlayer player, SimulationMode mode, Options options) {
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
            return new Ground(new SandboxSetup(
                    SandboxPurpose.SIMULATION,
                    overworldType,
                    new FlatLevelSource(settings),
                    null,
                    true,
                    new Vec3(0.5, -60, 0.5),
                    0f,
                    0f,
                    6000));
        }
    },

    /**
     * The dimension the player is in, copied as it is needed (doc 63 §6): a chunk or its entities read from the world's
     * save until the sandbox has its own, written to its own folder. Entered where the player stands.
     */
    WORLD {
        @Override
        Ground setUp(ServerPlayer player, SimulationMode mode, Options options) {
            ServerLevel source = player.serverLevel();
            if (source instanceof SandboxLevel) {
                throw new IllegalStateException("a copy of the world is made from outside the sandboxes");
            }
            return new Ground(new SandboxSetup(
                    SandboxPurpose.SIMULATION,
                    source.dimensionTypeRegistration(),
                    source.getChunkSource().getGenerator(),
                    source,
                    source.isFlat(),
                    player.position(),
                    player.getYRot(),
                    player.getXRot(),
                    source.getDayTime()));
        }
    },

    /**
     * The scene being edited, copied from its edit level as needed, as {@link #WORLD} copies the world (doc 65 §8.1):
     * the simulation changes the copy, and stopping goes back into the edit level as it was. Entered at
     * {@link Options#from} when given (the camera's spot, doc 65 §10.23); else, played, at the scene's spawn anchor if
     * it has one (§10.20); else, and watched, where the player stands, as Unreal's Play From Here.
     */
    SCENE {
        @Override
        Ground setUp(ServerPlayer player, SimulationMode mode, Options options) {
            SandboxLevel source = SceneEditing.editLevel(player);
            if (source == null) {
                throw new IllegalStateException("a scene is simulated from its edit level");
            }
            SceneEditing.Spot spawn =
                    options.from().orElseGet(() -> mode == SimulationMode.PLAY ? SceneEditing.spawnOf(player) : null);
            return new Ground(
                    new SandboxSetup(
                            SandboxPurpose.SIMULATION,
                            source.dimensionTypeRegistration(),
                            source.getChunkSource().getGenerator(),
                            source,
                            true,
                            spawn != null ? spawn.pos() : player.position(),
                            spawn != null ? spawn.yaw() : player.getYRot(),
                            spawn != null ? spawn.pitch() : player.getXRot(),
                            source.getDayTime()),
                    // played as a world the scene is placed into: scripts find its objects and anchors by its placement
                    sandbox -> SceneEditing.played(player, sandbox));
        }
    },

    /**
     * A scene from its file (doc 65 §10.22): a level built as its edit level is, played as a world the scene is placed
     * into. Entered at {@link Options#from} (the camera's spot in its preview, §10.25), else at the scene's spawn
     * anchor, else on the middle of its bounds.
     */
    SCENE_FILE {
        @Override
        Ground setUp(ServerPlayer player, SimulationMode mode, Options options) {
            return SceneStage.setUp(
                    player.server,
                    options.scene().orElseThrow(() -> new IllegalArgumentException("a scene stage is given its scene")),
                    options.from());
        }
    };

    public static final Codec<SimulationStage> CODEC = StringRepresentable.fromEnum(SimulationStage::values);
    public static final StreamCodec<ByteBuf, SimulationStage> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);

    /**
     * What a start asks of its stage besides which it is.
     *
     * @param scene the scene {@link #SCENE_FILE} is made of
     * @param from  where the player starts in {@link #SCENE} or {@link #SCENE_FILE}, ahead of its spawn anchor: the
     *              camera's spot, as Unreal's Spawn Player At Current Camera Location
     * @param wornAs how Play as Player wears the prefab this time ({@code ESMountFlags}), or
     *               {@code ESObject.WORN_AS_AUTO} for as the prefab itself says
     */
    public record Options(Optional<ResourceLocation> scene, Optional<SceneEditing.Spot> from, int wornAs) {

        public static final Options NONE = new Options(Optional.empty(), Optional.empty());

        public static final StreamCodec<ByteBuf, Options> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                Options::scene,
                ByteBufCodecs.optional(SceneEditing.Spot.STREAM_CODEC),
                Options::from,
                ByteBufCodecs.VAR_INT.map(i -> i - 1, i -> i + 1),
                Options::wornAs,
                Options::new);

        public Options(Optional<ResourceLocation> scene, Optional<SceneEditing.Spot> from) {
            this(scene, from, ESObject.WORN_AS_AUTO);
        }

        public Options withWornAs(int wornAs) {
            return new Options(scene, from, wornAs);
        }

        public static Options scene(ResourceLocation scene) {
            return new Options(Optional.of(scene), Optional.empty());
        }

        public static Options from(SceneEditing.Spot spot) {
            return new Options(Optional.empty(), Optional.of(spot));
        }
    }

    /** A stage's sandbox: what it is made of, and what is done to it once it is, before anyone is in it. */
    public record Ground(SandboxSetup setup, Consumer<SandboxLevel> made) {

        public Ground(SandboxSetup setup) {
            this(setup, sandbox -> {});
        }
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "es.simulation.stage." + getSerializedName();
    }

    /** @throws IllegalArgumentException when the scene {@link #SCENE_FILE} is made of cannot be read */
    abstract Ground setUp(ServerPlayer player, SimulationMode mode, Options options);
}
