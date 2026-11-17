package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What is around a scene where it is edited (doc 65 §5.2): nothing, or a superflat floor. Never part of the scene:
 * placed into a world, only what is inside its bounds goes.
 */
public record SceneBackground(Kind kind) {

    public enum Kind implements StringRepresentable {
        VOID,
        FLAT;

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final SceneBackground FLAT = new SceneBackground(Kind.FLAT);

    public static final Codec<SceneBackground> CODEC = RecordCodecBuilder.create(
            instance -> instance.group(Kind.CODEC.fieldOf("kind").forGetter(SceneBackground::kind))
                    .apply(instance, SceneBackground::new));

    /** The top of the superflat floor, the grass: four layers on the overworld type's floor of -64. */
    public static final int FLAT_SURFACE_Y = -61;

    /** Superflat without structures or decoration: the floor, or none at all over the void. */
    public ChunkGenerator generator(RegistryAccess registries) {
        boolean floor = kind == Kind.FLAT;
        var biomes = registries.registryOrThrow(Registries.BIOME);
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

    /** An edit level's, whatever its background: the overworld's height. */
    public static Holder<DimensionType> type(RegistryAccess registries) {
        return registries.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
    }

    /** Whether {@code bounds} are inside an edit level's build height: what is outside it, no level can hold. */
    public static boolean fitsHeight(RegistryAccess registries, BoundingBox bounds) {
        DimensionType type = type(registries).value();
        return bounds.minY() >= type.minY() && bounds.maxY() < type.minY() + type.height();
    }

    /** The build height as a range of Y, for saying why bounds do not fit. */
    public static String heightRange(RegistryAccess registries) {
        DimensionType type = type(registries).value();
        return type.minY() + " .. " + (type.minY() + type.height() - 1);
    }
}
