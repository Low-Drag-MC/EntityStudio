package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.mixin.StructureTemplateAccessor;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * What is pasted into a scene (doc 65 §10.10): a structure, from a file, the game's own structures, another scene or a
 * world's region, as vanilla's structure template — vanilla places it, turned and mirrored. Read on the server's thread
 * and not changed after: the editor draws it from its own.
 *
 * @param jigsaws a structure of the game's own: its jigsaw blocks are what the pieces join by, and placed as the block
 *     each stands for, as generation does
 */
public record SceneClip(String name, StructureTemplate template, boolean jigsaws) {

    /** Cells a paste or an export takes: each is a block, air too, kept as one until the paste is done. */
    public static final long MAX_VOLUME = 2_000_000;

    public Vec3i size() {
        return template.getSize();
    }

    public static long volume(Vec3i size) {
        return (long) size.getX() * size.getY() * size.getZ();
    }

    /** Its blocks, as they are in it, unturned. */
    public List<StructureTemplate.StructureBlockInfo> blocks() {
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).entitystudio$palettes();
        return palettes.isEmpty() ? List.of() : palettes.getFirst().blocks();
    }

    public int entityCount() {
        return ((StructureTemplateAccessor) template).entitystudio$entities().size();
    }

    /** The box it fills turned and mirrored, its smallest corner at {@code anchor}. */
    public BoundingBox boxAt(BlockPos anchor, Rotation rotation, Mirror mirror) {
        BoundingBox atZero = template.getBoundingBox(settings(rotation, mirror), BlockPos.ZERO);
        return atZero.moved(
                anchor.getX() - atZero.minX(), anchor.getY() - atZero.minY(), anchor.getZ() - atZero.minZ());
    }

    /** Where vanilla's placement takes it from, for its box to start at {@code anchor}. */
    BlockPos origin(BlockPos anchor, Rotation rotation, Mirror mirror) {
        BoundingBox atZero = template.getBoundingBox(settings(rotation, mirror), BlockPos.ZERO);
        return anchor.offset(-atZero.minX(), -atZero.minY(), -atZero.minZ());
    }

    static StructurePlaceSettings settings(Rotation rotation, Mirror mirror) {
        return new StructurePlaceSettings().setRotation(rotation).setMirror(mirror);
    }
}
