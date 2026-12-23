package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's background with the scene on it (doc 65 §10.3): the background generator makes each chunk as it would,
 * and the scene's blocks, biomes and objects are written over it as the chunk is made. Lighting and heightmaps come
 * after, in the game's own steps, so a scene of any size opens at the speed its chunks generate.
 */
public final class SceneChunkGenerator extends ChunkGenerator {

    /** The scene is not saved with it: a level made from this is an edit level, thrown away after. */
    public static final MapCodec<SceneChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    ChunkGenerator.CODEC.fieldOf("background").forGetter(generator -> generator.background))
            .apply(
                    instance,
                    background ->
                            new SceneChunkGenerator(background, SceneTerrain.EMPTY, SceneObjects.Generation.NONE)));

    private final ChunkGenerator background;
    private final SceneTerrain terrain;
    private final SceneObjects.Generation objects;

    public SceneChunkGenerator(ChunkGenerator background, SceneTerrain terrain, SceneObjects.Generation objects) {
        super(background.getBiomeSource());
        this.background = background;
        this.terrain = terrain;
        this.objects = objects;
    }

    /** The chunks the scene's objects come in with, as {@code ChunkPos#toLong}. */
    public LongSet objectChunks() {
        return objects.byColumn().keySet();
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public void refreshFeaturesPerStep() {
        background.refreshFeaturesPerStep();
    }

    @Override
    public void validate() {
        background.validate();
    }

    @Override
    public ChunkGeneratorStructureState createState(
            HolderLookup<StructureSet> structureSetLookup, RandomState randomState, long seed) {
        return background.createState(structureSetLookup, randomState, seed);
    }

    @Override
    public Optional<ResourceKey<MapCodec<? extends ChunkGenerator>>> getTypeNameForDataFixer() {
        return background.getTypeNameForDataFixer();
    }

    @Override
    public CompletableFuture<ChunkAccess> createBiomes(
            RandomState randomState, Blender blender, StructureManager structureManager, ChunkAccess chunk) {
        CompletableFuture<ChunkAccess> made = background.createBiomes(randomState, blender, structureManager, chunk);
        if (!terrain.touches(chunk.getPos(), chunk.getMinSection(), chunk.getMaxSection())) {
            return made;
        }
        return made.thenApply(done -> {
            // the background's biomes read back from the section itself while it is refilled (its new cells replace the
            // old only once all are made), not through the chunk, which refuses until its status says it has biomes
            done.fillBiomesFromNoise(
                    (x, y, z, sampler) -> {
                        Holder<Biome> scene = terrain.biomeAt(x, y, z);
                        if (scene != null) {
                            return scene;
                        }
                        LevelChunkSection section =
                                done.getSection(done.getSectionIndexFromSectionY(QuartPos.toSection(y)));
                        return section.getNoiseBiome(x & 3, y & 3, z & 3);
                    },
                    randomState.sampler());
            return done;
        });
    }

    @Override
    public void applyCarvers(
            WorldGenRegion level,
            long seed,
            RandomState random,
            BiomeManager biomeManager,
            StructureManager structureManager,
            ChunkAccess chunk,
            GenerationStep.Carving step) {
        background.applyCarvers(level, seed, random, biomeManager, structureManager, chunk, step);
    }

    @Nullable
    @Override
    public Pair<BlockPos, Holder<Structure>> findNearestMapStructure(
            ServerLevel level, HolderSet<Structure> structure, BlockPos pos, int searchRadius, boolean skipKnown) {
        return background.findNearestMapStructure(level, structure, pos, searchRadius, skipKnown);
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {
        background.applyBiomeDecoration(level, chunk, structureManager);
        terrain.overlay(chunk);
        objects.place(chunk);
    }

    @Override
    public void buildSurface(
            WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {
        background.buildSurface(level, structureManager, random, chunk);
    }

    /** None: the background's animals would stand in the scene as if they were its own. */
    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}

    @Override
    public int getSpawnHeight(LevelHeightAccessor level) {
        return background.getSpawnHeight(level);
    }

    @Override
    public int getGenDepth() {
        return background.getGenDepth();
    }

    @Override
    public WeightedRandomList<MobSpawnSettings.SpawnerData> getMobsAt(
            Holder<Biome> biome, StructureManager structureManager, MobCategory category, BlockPos pos) {
        return background.getMobsAt(biome, structureManager, category, pos);
    }

    @Override
    public void createStructures(
            RegistryAccess registryAccess,
            ChunkGeneratorStructureState structureState,
            StructureManager structureManager,
            ChunkAccess chunk,
            StructureTemplateManager structureTemplateManager) {
        background.createStructures(registryAccess, structureState, structureManager, chunk, structureTemplateManager);
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structureManager, ChunkAccess chunk) {
        background.createReferences(level, structureManager, chunk);
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender, RandomState randomState, StructureManager structureManager, ChunkAccess chunk) {
        return background.fillFromNoise(blender, randomState, structureManager, chunk);
    }

    @Override
    public int getSeaLevel() {
        return background.getSeaLevel();
    }

    @Override
    public int getMinY() {
        return background.getMinY();
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return background.getBaseHeight(x, z, type, level, random);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        return background.getBaseColumn(x, z, height, random);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        background.addDebugScreenInfo(info, random, pos);
    }

    @Override
    public BiomeGenerationSettings getBiomeGenerationSettings(Holder<Biome> biome) {
        return background.getBiomeGenerationSettings(biome);
    }
}
