package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.mixin.StructureTemplateAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What {@link ScenePlacing} puts into a level (doc 65 §10.10, §10.20): a structure — a file, one of the game's, a world's
 * region — or a scene, as its cells from its smallest corner, the block entities among them and the entities standing
 * in them. Read on the server's thread or a worker and not changed after: the editor draws it from its own, and a
 * scene's is shared by every placement of it.
 */
public final class SceneClip {

    /**
     * Cells a structure is read with, and a paste into a scene takes: a structure's are one record each while read, and
     * a paste's History step keeps each changed cell as it was.
     */
    public static final long MAX_VOLUME = 2_000_000;

    /** The clip's cells. */
    public interface Cells {

        /** The clip's block at a cell, from its smallest corner; null for a cell that is not its — what is there stays. */
        @Nullable
        BlockState at(int x, int y, int z);
    }

    /**
     * One of its entities: where it stands from the clip's smallest corner, and its save — whose own position, and its
     * riders', are where it stood wherever it was read from.
     */
    public record EntityAt(Vec3 pos, CompoundTag save) {}

    private final String name;
    private final Vec3i size;
    private final Cells cells;
    private final Map<BlockPos, CompoundTag> blockEntities;
    private final List<EntityAt> entities;
    private final boolean scene;

    private SceneClip(
            String name,
            Vec3i size,
            Cells cells,
            Map<BlockPos, CompoundTag> blockEntities,
            List<EntityAt> entities,
            boolean scene) {
        this.name = name;
        this.size = size;
        this.cells = cells;
        this.blockEntities = blockEntities;
        this.entities = List.copyOf(entities);
        this.scene = scene;
    }

    /**
     * A structure template's: its first palette, its entities. A structure of the game's own joins its pieces by jigsaw
     * blocks, each placed as the block it stands for, as generation does — when {@code jigsawsIn} is given.
     */
    public static SceneClip of(String name, StructureTemplate template, @Nullable ServerLevel jigsawsIn) {
        Vec3i size = template.getSize();
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).entitystudio$palettes();
        List<StructureTemplate.StructureBlockInfo> blocks =
                palettes.isEmpty() ? List.of() : palettes.getFirst().blocks();
        Palette palette = new Palette(size);
        Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
        StructurePlaceSettings settings = new StructurePlaceSettings();
        for (StructureTemplate.StructureBlockInfo info : blocks) {
            StructureTemplate.StructureBlockInfo placed = jigsawsIn == null
                    ? info
                    : JigsawReplacementProcessor.INSTANCE.processBlock(
                            jigsawsIn, BlockPos.ZERO, BlockPos.ZERO, info, info, settings);
            if (placed == null || !inside(placed.pos(), size)) {
                continue;
            }
            palette.put(placed.pos().getX(), placed.pos().getY(), placed.pos().getZ(), placed.state());
            if (placed.nbt() != null) {
                blockEntities.put(placed.pos().immutable(), placed.nbt().copy());
            }
        }
        List<EntityAt> entities = new ArrayList<>();
        for (StructureTemplate.StructureEntityInfo info :
                ((StructureTemplateAccessor) template).entitystudio$entities()) {
            entities.add(new EntityAt(info.pos, info.nbt.copy()));
        }
        return new SceneClip(name, size, palette.cells(), blockEntities, entities, false);
    }

    /**
     * Read cells — a palette and each cell's entry, {@code -1} for one not the clip's — with the block entities and
     * entities among them, as a file has them, brought up to this version already.
     */
    public static SceneClip of(
            String name,
            Vec3i size,
            BlockState[] palette,
            int[] cells,
            Map<BlockPos, CompoundTag> blockEntities,
            List<EntityAt> entities) {
        return new SceneClip(name, size, new ArrayCells(size, palette, cells), blockEntities, entities, false);
    }

    /**
     * A scene's: what its terrain has inside {@code bounds}, and its objects — which stand inside them, as a scene file
     * keeps them. Its anchors and its flagged objects are among them, as they are.
     */
    public static SceneClip ofScene(String name, SceneTerrain terrain, BoundingBox bounds, ListTag objects) {
        Vec3i size = new Vec3i(bounds.getXSpan(), bounds.getYSpan(), bounds.getZSpan());
        BlockPos min = new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ());
        Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
        terrain.forEachBlockEntity((pos, tag) -> {
            if (bounds.isInside(pos)) {
                blockEntities.put(pos.subtract(min), tag);
            }
        });
        List<EntityAt> entities = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            CompoundTag save = objects.getCompound(i);
            ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() == 3) {
                entities.add(new EntityAt(
                        new Vec3(
                                pos.getDouble(0) - min.getX(),
                                pos.getDouble(1) - min.getY(),
                                pos.getDouble(2) - min.getZ()),
                        save));
            }
        }
        Cells cells = (x, y, z) -> {
            BlockState state = terrain.blockAt(min.getX() + x, min.getY() + y, min.getZ() + z);
            return state == SceneTerrain.OUTSIDE ? null : state;
        };
        return new SceneClip(name, size, cells, blockEntities, entities, true);
    }

    private static boolean inside(BlockPos pos, Vec3i size) {
        return pos.getX() >= 0
                && pos.getY() >= 0
                && pos.getZ() >= 0
                && pos.getX() < size.getX()
                && pos.getY() < size.getY()
                && pos.getZ() < size.getZ();
    }

    public String name() {
        return name;
    }

    public Vec3i size() {
        return size;
    }

    public long volume() {
        return volume(size);
    }

    public static long volume(Vec3i size) {
        return (long) size.getX() * size.getY() * size.getZ();
    }

    public Cells cells() {
        return cells;
    }

    /** The save of the block entity at a cell, or null. Not a copy: read it only. */
    @Nullable
    public CompoundTag blockEntityAt(BlockPos cell) {
        return blockEntities.get(cell);
    }

    public boolean hasBlockEntities() {
        return !blockEntities.isEmpty();
    }

    public List<EntityAt> entities() {
        return entities;
    }

    public int entityCount() {
        return entities.size();
    }

    /** A scene's, its objects as the scene has them — anchors, flagged ones — rather than a structure's entities. */
    public boolean isScene() {
        return scene;
    }

    /** The box it fills turned and mirrored, its smallest corner at {@code anchor}. */
    public BoundingBox boxAt(BlockPos anchor, Rotation rotation, Mirror mirror) {
        BoundingBox atZero = atZero(rotation, mirror);
        return atZero.moved(
                anchor.getX() - atZero.minX(), anchor.getY() - atZero.minY(), anchor.getZ() - atZero.minZ());
    }

    /** Where a cell at the clip's origin goes, for its box to start at {@code anchor}. */
    public BlockPos origin(BlockPos anchor, Rotation rotation, Mirror mirror) {
        BoundingBox atZero = atZero(rotation, mirror);
        return anchor.offset(-atZero.minX(), -atZero.minY(), -atZero.minZ());
    }

    /** As vanilla works a template's out: its far corner turned and mirrored about its near one. */
    public BoundingBox atZero(Rotation rotation, Mirror mirror) {
        BlockPos near = StructureTemplate.transform(BlockPos.ZERO, mirror, rotation, BlockPos.ZERO);
        BlockPos far = StructureTemplate.transform(
                new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1), mirror, rotation, BlockPos.ZERO);
        return BoundingBox.fromCorners(near, far);
    }

    /** Each of its blocks that draws, air and void left out, from its smallest corner; till {@code visit} says stop. */
    public void forEachBlock(BlockVisitor visit) {
        for (int y = 0; y < size.getY(); y++) {
            for (int x = 0; x < size.getX(); x++) {
                for (int z = 0; z < size.getZ(); z++) {
                    BlockState state = cells.at(x, y, z);
                    if (state != null
                            && !state.isAir()
                            && !state.is(Blocks.STRUCTURE_VOID)
                            && !visit.visit(x, y, z, state)) {
                        return;
                    }
                }
            }
        }
    }

    @FunctionalInterface
    public interface BlockVisitor {

        /** @return whether to go on */
        boolean visit(int x, int y, int z, BlockState state);
    }

    /** A palette and an entry a cell. */
    private record ArrayCells(Vec3i size, BlockState[] palette, int[] cells) implements Cells {

        @Nullable
        @Override
        public BlockState at(int x, int y, int z) {
            int entry = cells[x + size.getX() * (z + size.getZ() * y)];
            return entry < 0 ? null : palette[entry];
        }
    }

    /** Cells filled one at a time from a structure's blocks: the rest are not the clip's. */
    private static final class Palette {

        private final Vec3i size;
        private final int[] cells;
        private final List<BlockState> entries = new ArrayList<>();
        private final Map<BlockState, Integer> index = new IdentityHashMap<>();

        Palette(Vec3i size) {
            this.size = size;
            this.cells = new int[(int) volume(size)];
            Arrays.fill(cells, -1);
        }

        void put(int x, int y, int z, BlockState state) {
            cells[x + size.getX() * (z + size.getZ() * y)] = index.computeIfAbsent(state, key -> {
                entries.add(key);
                return entries.size() - 1;
            });
        }

        Cells cells() {
            return new ArrayCells(size, entries.toArray(BlockState[]::new), cells);
        }
    }
}
