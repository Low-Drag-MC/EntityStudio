package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;

/**
 * What is around a scene where it is edited (doc 65 §5.2): nothing, a superflat floor, or a dimension's own terrain.
 * Never part of the scene: placed into a world, only what is inside its bounds goes.
 *
 * @param dimension whose terrain, for {@link Kind#TERRAIN}; the overworld otherwise
 */
public record SceneBackground(Kind kind, ResourceKey<Level> dimension) {

    public enum Kind implements StringRepresentable {
        VOID,
        FLAT,
        TERRAIN;

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final SceneBackground FLAT = new SceneBackground(Kind.FLAT, Level.OVERWORLD);

    public static final Codec<SceneBackground> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Kind.CODEC.fieldOf("kind").forGetter(SceneBackground::kind),
                    Level.RESOURCE_KEY_CODEC
                            .optionalFieldOf("dimension", Level.OVERWORLD)
                            .forGetter(SceneBackground::dimension))
            .apply(instance, SceneBackground::new));

    /** The top of the superflat floor, the grass: four layers on the overworld type's floor of -64. */
    public static final int FLAT_SURFACE_Y = -61;

    public ChunkGenerator generator(MinecraftServer server) {
        return switch (kind) {
            case VOID -> layers(server, false);
            case FLAT -> layers(server, true);
            case TERRAIN -> terrainLevel(server).getChunkSource().getGenerator();
        };
    }

    public Holder<DimensionType> type(MinecraftServer server) {
        if (kind == Kind.TERRAIN) {
            return terrainLevel(server).dimensionTypeRegistration();
        }
        return server.registryAccess()
                .registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
    }

    /** A sky whose horizon is the world's floor, as a superflat world's: a floor near the bottom then is no cave. */
    public boolean flatSky() {
        return kind != Kind.TERRAIN;
    }

    /** The overworld for one that is gone, or a sandbox — an edit level made of an edit level. */
    private ServerLevel terrainLevel(MinecraftServer server) {
        ServerLevel level = server.getLevel(dimension);
        return level != null && !(level instanceof SandboxLevel) ? level : server.overworld();
    }

    /** Superflat without structures or decoration: the floor, or none at all over the void. */
    private static ChunkGenerator layers(MinecraftServer server, boolean floor) {
        var biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        var biome = biomes.getHolderOrThrow(floor ? Biomes.PLAINS : Biomes.THE_VOID);
        var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct(List.of())), biome, List.of());
        if (floor) {
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
            settings.getLayersInfo().add(new FlatLayerInfo(2, Blocks.DIRT));
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
        }
        settings.updateLayers();
        return new FlatLevelSource(settings);
    }
}
