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
 * What {@link ScenePlacing} puts into a level (doc 65 §10.10, §10.20): a structure (a file, one of the game's, a
 * world's region) or a scene, as cells from its smallest corner with the block entities and entities in them. Read on
 * the server's thread or a worker and never changed after: the editor draws it from its own thread, and a scene's is
 * shared by every placement of it.
 */
public final class SceneClip {

    /**
     * Most cells a structure is read with or a paste into a scene takes: a structure holds one record a cell while
     * read, and a paste's History step keeps each changed cell as it was.
     */
    public static final long MAX_VOLUME = 2_000_000;

    public interface Cells {

        /** The block at a cell from the smallest corner; null for a cell not the clip's, where what is there stays. */
        @Nullable
        BlockState at(int x, int y, int z);
    }

    /**
     * An entity, {@code pos} from the clip's smallest corner. The positions inside {@code save} (its own, its riders')
     * are still where it stood wherever it was read from.
     */
    public record EntityAt(Vec3 pos, CompoundTag save) {}

    private final String name;
    private final Vec3i size;
    private final Cells cells;
    private final Map<BlockPos, CompoundTag> blockEntities;
    private final List<EntityAt> entities;
    private final boolean scene;

    /** For a scene, its smallest corner in its own numbers; the clip's cells and entities are measured from it. */
    private final BlockPos sceneMin;

    private SceneClip(
            String name,
            Vec3i size,
            Cells cells,
            Map<BlockPos, CompoundTag> blockEntities,
            List<EntityAt> entities,
            boolean scene,
            BlockPos sceneMin) {
        this.name = name;
        this.size = size;
        this.cells = cells;
        this.blockEntities = blockEntities;
        this.entities = List.copyOf(entities);
        this.scene = scene;
        this.sceneMin = sceneMin;
    }

    /**
     * Where a point in the scene's own numbers (what its editor shows) is, from the clip's smallest corner; the same
     * point for a clip that is no scene's.
     */
    public Vec3 fromScene(Vec3 point) {
        return point.subtract(sceneMin.getX(), sceneMin.getY(), sceneMin.getZ());
    }

    /**
     * A structure template's first palette and its entities. Given {@code jigsawsIn}, each jigsaw block is placed as
     * the block it stands for, as generation does, for the game's own structures.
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
        return new SceneClip(name, size, palette.cells(), blockEntities, entities, false, BlockPos.ZERO);
    }

    /**
     * Cells read from a file: a palette and each cell's entry in it, {@code -1} for one not the clip's. Everything
     * already brought up to this data version.
     */
    public static SceneClip of(
            String name,
            Vec3i size,
            BlockState[] palette,
            int[] cells,
            Map<BlockPos, CompoundTag> blockEntities,
            List<EntityAt> entities) {
        return new SceneClip(
                name, size, new ArrayCells(size, palette, cells), blockEntities, entities, false, BlockPos.ZERO);
    }

    /**
     * A scene's terrain inside {@code bounds}, and its objects, anchors and marked ones included: {@code objects} are
     * those inside already, as a scene file keeps them, not filtered here.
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
        return new SceneClip(name, size, cells, blockEntities, entities, true, min);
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

    /** A scene's: its entities are scene objects (anchors, marked ones), not a structure's entities. */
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

    /** As vanilla works out a template's: its far corner turned and mirrored about its near one. */
    public BoundingBox atZero(Rotation rotation, Mirror mirror) {
        BlockPos near = StructureTemplate.transform(BlockPos.ZERO, mirror, rotation, BlockPos.ZERO);
        BlockPos far = StructureTemplate.transform(
                new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1), mirror, rotation, BlockPos.ZERO);
        return BoundingBox.fromCorners(near, far);
    }

    /** Each block that draws (no air, no structure void), from its smallest corner, till {@code visit} says stop. */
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
