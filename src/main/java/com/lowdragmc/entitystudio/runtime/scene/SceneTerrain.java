package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortList;
import it.unimi.dsi.fastutil.shorts.ShortPredicate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's blocks (doc 65 §10.4): by 16³ section, each a palette as a chunk's own save keeps it, with the biomes of its
 * 4³ cells, and the block entities among them as their own saves. In edit space, the coordinates the scene is authored
 * in; a cell outside the scene's bounds is {@link #OUTSIDE}.
 *
 * <p>Not a structure template: that keeps one record a block, air included, and places one {@code setBlock} at a time.
 * A palette keeps a section of one block in a few bytes, is placed a section at a time, and is turned by turning its
 * palette. The palette's entries, the block entities and the biomes are the game's own saves, so a game update upgrades
 * them as it upgrades a chunk.
 *
 * <p>Read only once built: generation overlays it from several worker threads at once.
 */
public final class SceneTerrain {

    /** A cell that is not the scene's: what is already there stays, as a structure template's void leaves it. */
    public static final BlockState OUTSIDE = Blocks.STRUCTURE_VOID.defaultBlockState();

    public static final SceneTerrain EMPTY = new SceneTerrain();

    /** {@code ChunkSerializer}'s own, which it keeps private. */
    private static final Codec<PalettedContainer<BlockState>> BLOCK_STATES = PalettedContainer.codecRW(
            Block.BLOCK_STATE_REGISTRY,
            BlockState.CODEC,
            PalettedContainer.Strategy.SECTION_STATES,
            Blocks.AIR.defaultBlockState());

    /** One section: its blocks, and the biomes of its 4³ cells. */
    public record Section(PalettedContainer<BlockState> states, PalettedContainer<Holder<Biome>> biomes) {}

    private final Long2ObjectMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
    /** The block entities by chunk column, for a chunk's overlay. */
    private final Long2ObjectMap<List<BlockPos>> blockEntitiesByColumn = new Long2ObjectOpenHashMap<>();

    private SceneTerrain() {}

    /**
     * What {@code level} has within {@code bounds}: every section the bounds touch, the cells outside them made
     * {@link #OUTSIDE}, and the block entities inside them. Loads the chunks it reads.
     */
    public static SceneTerrain capture(ServerLevel level, BoundingBox bounds) {
        SceneTerrain terrain = new SceneTerrain();
        int minSectionY = Math.max(SectionPos.blockToSectionCoord(bounds.minY()), level.getMinSection());
        int maxSectionY = Math.min(SectionPos.blockToSectionCoord(bounds.maxY()), level.getMaxSection() - 1);
        for (int sx = SectionPos.blockToSectionCoord(bounds.minX());
                sx <= SectionPos.blockToSectionCoord(bounds.maxX());
                sx++) {
            for (int sz = SectionPos.blockToSectionCoord(bounds.minZ());
                    sz <= SectionPos.blockToSectionCoord(bounds.maxZ());
                    sz++) {
                LevelChunk chunk = level.getChunk(sx, sz);
                for (int sy = minSectionY; sy <= maxSectionY; sy++) {
                    LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
                    terrain.sections.put(
                            SectionPos.asLong(sx, sy, sz),
                            new Section(
                                    masked(section.getStates(), SectionPos.of(sx, sy, sz), bounds),
                                    copyBiomes(section.getBiomes())));
                }
                // the positions of those still waiting as saves too — a chunk not yet ticking has not built them — each
                // built by asking for it
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    BlockEntity blockEntity = bounds.isInside(pos) ? chunk.getBlockEntity(pos) : null;
                    if (blockEntity != null) {
                        terrain.putBlockEntity(pos.immutable(), blockEntity.saveWithId(level.registryAccess()));
                    }
                }
            }
        }
        return terrain;
    }

    /**
     * The section's blocks inside {@code bounds}, the rest {@link #OUTSIDE}, in a container of their own, filled cell by
     * cell. Not {@code PalettedContainer.copy()}: in 1.21.1 a copy's palette still grows through the container it was
     * copied from, so a block the copy's palette lacks grows the level's section instead and the write throws.
     */
    private static PalettedContainer<BlockState> masked(
            PalettedContainer<BlockState> from, SectionPos section, BoundingBox bounds) {
        PalettedContainer<BlockState> out = from.recreate();
        int originX = section.minBlockX();
        int originY = section.minBlockY();
        int originZ = section.minBlockZ();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    out.getAndSetUnchecked(
                            x,
                            y,
                            z,
                            bounds.isInside(originX + x, originY + y, originZ + z) ? from.get(x, y, z) : OUTSIDE);
                }
            }
        }
        return out;
    }

    /** The section's 4³ biome cells, in a container of their own (see {@link #masked}). */
    private static PalettedContainer<Holder<Biome>> copyBiomes(PalettedContainerRO<Holder<Biome>> biomes) {
        PalettedContainer<Holder<Biome>> copy = biomes.recreate();
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++) {
                    copy.getAndSetUnchecked(x, y, z, biomes.get(x, y, z));
                }
            }
        }
        return copy;
    }

    private void putBlockEntity(BlockPos pos, CompoundTag tag) {
        blockEntities.put(pos, tag);
        blockEntitiesByColumn
                .computeIfAbsent(ChunkPos.asLong(pos), column -> new ArrayList<>())
                .add(pos);
    }

    public boolean isEmpty() {
        return sections.isEmpty();
    }

    public int sectionCount() {
        return sections.size();
    }

    /** The scene's block at {@code pos}; {@link #OUTSIDE} where it has none. */
    public BlockState blockAt(BlockPos pos) {
        Section section = sections.get(SectionPos.asLong(
                SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getY()),
                SectionPos.blockToSectionCoord(pos.getZ())));
        return section == null
                ? OUTSIDE
                : section.states()
                        .get(
                                SectionPos.sectionRelative(pos.getX()),
                                SectionPos.sectionRelative(pos.getY()),
                                SectionPos.sectionRelative(pos.getZ()));
    }

    /** The save of the block entity at {@code pos}, or null. Not a copy: read it only. */
    @Nullable
    public CompoundTag blockEntityAt(BlockPos pos) {
        return blockEntities.get(pos);
    }

    /**
     * The scene's biome of the 4³ cell at those quart coordinates, or null where the scene has none — a cell whose
     * middle is outside the bounds keeps the biome it has.
     */
    @Nullable
    public Holder<Biome> biomeAt(int quartX, int quartY, int quartZ) {
        Section section = sections.get(
                SectionPos.asLong(QuartPos.toSection(quartX), QuartPos.toSection(quartY), QuartPos.toSection(quartZ)));
        if (section == null) {
            return null;
        }
        int cellX = (quartX & 3) * 4 + 2;
        int cellY = (quartY & 3) * 4 + 2;
        int cellZ = (quartZ & 3) * 4 + 2;
        if (section.states().get(cellX, cellY, cellZ) == OUTSIDE) {
            return null;
        }
        return section.biomes().get(quartX & 3, quartY & 3, quartZ & 3);
    }

    /** Whether any of the scene is in the chunk column at {@code pos}. */
    public boolean touches(ChunkPos pos, int minSection, int maxSection) {
        for (int sy = minSection; sy < maxSection; sy++) {
            if (sections.containsKey(SectionPos.asLong(pos.x, sy, pos.z))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Writes the scene's cells in {@code chunk}'s column over what generation made there, and leaves its block entities
     * to be built with the chunk. For a chunk still being generated, as it is made.
     */
    public void overlay(ChunkAccess chunk) {
        ChunkPos column = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int sy = chunk.getMinSection(); sy < chunk.getMaxSection(); sy++) {
            Section section = sections.get(SectionPos.asLong(column.x, sy, column.z));
            if (section == null) {
                continue;
            }
            int originX = column.getMinBlockX();
            int originY = SectionPos.sectionToBlockCoord(sy);
            int originZ = column.getMinBlockZ();
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.states().get(x, y, z);
                        if (state != OUTSIDE) {
                            chunk.setBlockState(pos.set(originX + x, originY + y, originZ + z), state, false);
                        }
                    }
                }
            }
            // what the background's generation marked to settle when the chunk starts ticking — its fluids flowing,
            // its shapes joining up — is not done to the scene's own cells: they are as the scene was saved
            ShortList marked = chunk.getPostProcessing()[chunk.getSectionIndexFromSectionY(sy)];
            if (marked != null) {
                // packed as ProtoChunk.packOffsetCoordinates: x, then y, then z, four bits each
                marked.removeIf((ShortPredicate) packed ->
                        section.states().get(packed & 15, (packed >>> 4) & 15, (packed >>> 8) & 15) != OUTSIDE);
            }
        }
        List<BlockPos> inColumn = blockEntitiesByColumn.get(column.toLong());
        if (inColumn != null) {
            for (BlockPos at : inColumn) {
                CompoundTag tag = blockEntities.get(at).copy();
                tag.putInt("x", at.getX());
                tag.putInt("y", at.getY());
                tag.putInt("z", at.getZ());
                chunk.setBlockEntityNbt(tag);
            }
        }
    }

    public CompoundTag write(RegistryAccess registries) {
        Codec<PalettedContainer<Holder<Biome>>> biomes = biomeCodec(registries);
        CompoundTag tag = new CompoundTag();
        tag.putInt(
                "data_version",
                SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        ListTag sectionList = new ListTag();
        for (Long2ObjectMap.Entry<Section> entry : sections.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            CompoundTag section = new CompoundTag();
            section.put("pos", new IntArrayTag(new int[] {SectionPos.x(key), SectionPos.y(key), SectionPos.z(key)}));
            section.put(
                    "block_states",
                    BLOCK_STATES
                            .encodeStart(NbtOps.INSTANCE, entry.getValue().states())
                            .getOrThrow());
            section.put(
                    "biomes",
                    biomes.encodeStart(NbtOps.INSTANCE, entry.getValue().biomes())
                            .getOrThrow());
            sectionList.add(section);
        }
        tag.put("sections", sectionList);
        ListTag entities = new ListTag();
        for (Map.Entry<BlockPos, CompoundTag> entry : blockEntities.entrySet()) {
            CompoundTag blockEntity = new CompoundTag();
            BlockPos pos = entry.getKey();
            blockEntity.put("pos", new IntArrayTag(new int[] {pos.getX(), pos.getY(), pos.getZ()}));
            blockEntity.put("data", entry.getValue().copy());
            entities.add(blockEntity);
        }
        tag.put("block_entities", entities);
        return tag;
    }

    /** What {@link #write} wrote. A section or block entity that cannot be read is left out, and said so. */
    public static SceneTerrain read(CompoundTag tag, RegistryAccess registries) {
        Codec<PalettedContainer<Holder<Biome>>> biomes = biomeCodec(registries);
        SceneTerrain terrain = new SceneTerrain();
        ListTag sectionList = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < sectionList.size(); i++) {
            CompoundTag section = sectionList.getCompound(i);
            int[] pos = section.getIntArray("pos");
            if (pos.length != 3) {
                continue;
            }
            var states = BLOCK_STATES
                    .parse(NbtOps.INSTANCE, section.getCompound("block_states"))
                    .resultOrPartial(error -> EntityStudio.LOGGER.error("[es] a scene section's blocks: {}", error));
            var cells = biomes.parse(NbtOps.INSTANCE, section.getCompound("biomes"))
                    .resultOrPartial(error -> EntityStudio.LOGGER.error("[es] a scene section's biomes: {}", error));
            if (states.isPresent() && cells.isPresent()) {
                terrain.sections.put(SectionPos.asLong(pos[0], pos[1], pos[2]), new Section(states.get(), cells.get()));
            }
        }
        ListTag entities = tag.getList("block_entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag blockEntity = entities.getCompound(i);
            int[] pos = blockEntity.getIntArray("pos");
            if (pos.length == 3) {
                terrain.putBlockEntity(new BlockPos(pos[0], pos[1], pos[2]), blockEntity.getCompound("data"));
            }
        }
        return terrain;
    }

    /** {@code ChunkSerializer.makeBiomeCodec}, writable. */
    private static Codec<PalettedContainer<Holder<Biome>>> biomeCodec(RegistryAccess registries) {
        Registry<Biome> registry = registries.registryOrThrow(Registries.BIOME);
        return PalettedContainer.codecRW(
                registry.asHolderIdMap(),
                registry.holderByNameCodec(),
                PalettedContainer.Strategy.SECTION_BIOMES,
                registry.getHolderOrThrow(Biomes.PLAINS));
    }
}
