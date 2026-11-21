package com.lowdragmc.entitystudio.runtime.scene;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/**
 * Other tools' structure files read into vanilla's structure NBT, and written back out as Sponge's: built by hand here
 * as their specifications lay them out, every cell where the specification says.
 */
class SchematicFormatsTest {

    @Test
    void varIntsReadBackWhatWasWritten() {
        int[] values = {0, 1, 127, 128, 300, 16383, 16384, 70000, Integer.MAX_VALUE};
        assertArrayEquals(values, SchematicFormats.readVarInts(SchematicFormats.writeVarInts(values), values.length));
        assertArrayEquals(
                new int[] {5, 0, 0}, SchematicFormats.readVarInts(new byte[] {5}, 3), "what is missing is air");
    }

    @Test
    void aStateStringIsNameAndProperties() {
        CompoundTag stairs = SchematicFormats.stateTag("minecraft:oak_stairs[facing=east,half=bottom]");
        assertEquals("minecraft:oak_stairs", stairs.getString("Name"));
        assertEquals("east", stairs.getCompound("Properties").getString("facing"));
        assertEquals("bottom", stairs.getCompound("Properties").getString("half"));
        CompoundTag stone = SchematicFormats.stateTag("minecraft:stone");
        assertFalse(stone.contains("Properties"), "none for a block that has none");
        assertEquals(stairs, SchematicFormats.stateTag(SchematicFormats.stateString(stairs)));
    }

    /** Two by one by two: stone, a chest with an item, air, and a void that leaves the place as it is. */
    private static CompoundTag spongePalette() {
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:air", 0);
        palette.putInt("minecraft:stone", 1);
        palette.putInt("minecraft:chest[facing=north]", 2);
        palette.putInt("minecraft:structure_void", 3);
        return palette;
    }

    /** x + z × width + y × width × length: stone at (0, 0, 0), the chest at (1, 0, 0), air, then the void. */
    private static byte[] spongeCells() {
        return SchematicFormats.writeVarInts(new int[] {1, 2, 0, 3});
    }

    private static CompoundTag item() {
        CompoundTag item = new CompoundTag();
        item.putString("id", "minecraft:diamond");
        item.putInt("count", 2);
        return item;
    }

    private static ListTag doubles(double x, double y, double z) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(x));
        list.add(DoubleTag.valueOf(y));
        list.add(DoubleTag.valueOf(z));
        return list;
    }

    private static void sizeTwoOneTwo(CompoundTag body) {
        body.putShort("Width", (short) 2);
        body.putShort("Height", (short) 1);
        body.putShort("Length", (short) 2);
    }

    private static CompoundTag spongeV2() {
        CompoundTag file = new CompoundTag();
        file.putInt("Version", 2);
        file.putInt("DataVersion", 3465);
        sizeTwoOneTwo(file);
        file.put("Palette", spongePalette());
        file.putByteArray("BlockData", spongeCells());
        CompoundTag chest = new CompoundTag();
        chest.putIntArray("Pos", new int[] {1, 0, 0});
        chest.putString("Id", "minecraft:chest");
        ListTag items = new ListTag();
        items.add(item());
        chest.put("Items", items);
        ListTag blockEntities = new ListTag();
        blockEntities.add(chest);
        file.put("BlockEntities", blockEntities);
        CompoundTag pig = new CompoundTag();
        pig.put("Pos", doubles(0.5, 0, 1.5));
        pig.putString("Id", "minecraft:pig");
        pig.putFloat("Health", 7f);
        ListTag entities = new ListTag();
        entities.add(pig);
        file.put("Entities", entities);
        return file;
    }

    private static CompoundTag spongeV3() {
        CompoundTag body = new CompoundTag();
        body.putInt("Version", 3);
        body.putInt("DataVersion", 3465);
        sizeTwoOneTwo(body);
        CompoundTag blocks = new CompoundTag();
        blocks.put("Palette", spongePalette());
        blocks.putByteArray("Data", spongeCells());
        CompoundTag chest = new CompoundTag();
        chest.putIntArray("Pos", new int[] {1, 0, 0});
        chest.putString("Id", "minecraft:chest");
        CompoundTag chestData = new CompoundTag();
        ListTag items = new ListTag();
        items.add(item());
        chestData.put("Items", items);
        chest.put("Data", chestData);
        ListTag blockEntities = new ListTag();
        blockEntities.add(chest);
        blocks.put("BlockEntities", blockEntities);
        body.put("Blocks", blocks);
        CompoundTag pig = new CompoundTag();
        pig.put("Pos", doubles(0.5, 0, 1.5));
        pig.putString("Id", "minecraft:pig");
        CompoundTag pigData = new CompoundTag();
        pigData.putFloat("Health", 7f);
        pig.put("Data", pigData);
        ListTag entities = new ListTag();
        entities.add(pig);
        body.put("Entities", entities);
        CompoundTag file = new CompoundTag();
        file.put("Schematic", body);
        return file;
    }

    /** Each block of a structure by where it is: its state and its block entity. */
    private static Map<String, String> blocksOf(CompoundTag structure) {
        ListTag palette = structure.getList("palette", Tag.TAG_COMPOUND);
        ListTag blocks = structure.getList("blocks", Tag.TAG_COMPOUND);
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            String at = pos.getInt(0) + "," + pos.getInt(1) + "," + pos.getInt(2);
            String state = SchematicFormats.stateString(palette.getCompound(block.getInt("state")));
            out.put(at, state + (block.contains("nbt") ? " " + block.getCompound("nbt") : ""));
        }
        return out;
    }

    private static void assertTheTwoByTwo(CompoundTag structure) {
        assertEquals(3465, structure.getInt("DataVersion"), "upgraded from the version it was written at");
        ListTag size = structure.getList("size", Tag.TAG_INT);
        assertEquals(2, size.getInt(0));
        assertEquals(1, size.getInt(1));
        assertEquals(2, size.getInt(2));
        Map<String, String> blocks = blocksOf(structure);
        assertEquals(3, blocks.size(), "the void cell left out, the air in");
        assertEquals("minecraft:stone", blocks.get("0,0,0"));
        assertEquals("minecraft:air", blocks.get("0,0,1"));
        assertTrue(blocks.get("1,0,0").startsWith("minecraft:chest[facing=north] "), blocks.get("1,0,0"));
        CompoundTag chest = blockAt(structure, 1, 0, 0).getCompound("nbt");
        assertEquals("minecraft:chest", chest.getString("id"));
        assertEquals(item(), chest.getList("Items", Tag.TAG_COMPOUND).getCompound(0));
        assertFalse(chest.contains("Pos"), "where it is is the block's");
        ListTag entities = structure.getList("entities", Tag.TAG_COMPOUND);
        assertEquals(1, entities.size());
        CompoundTag pig = entities.getCompound(0);
        assertEquals(doubles(0.5, 0, 1.5), pig.getList("pos", Tag.TAG_DOUBLE));
        assertEquals("minecraft:pig", pig.getCompound("nbt").getString("id"));
        assertEquals(7f, pig.getCompound("nbt").getFloat("Health"));
    }

    private static CompoundTag blockAt(CompoundTag structure, int x, int y, int z) {
        ListTag blocks = structure.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            ListTag pos = blocks.getCompound(i).getList("pos", Tag.TAG_INT);
            if (pos.getInt(0) == x && pos.getInt(1) == y && pos.getInt(2) == z) {
                return blocks.getCompound(i);
            }
        }
        throw new AssertionError("no block at " + x + "," + y + "," + z);
    }

    @Test
    void spongeVersionTwoIsRead() {
        assertTheTwoByTwo(SchematicFormats.fromSponge(spongeV2()).toStructure());
    }

    @Test
    void spongeVersionThreeIsRead() {
        assertTheTwoByTwo(SchematicFormats.fromSponge(spongeV3()).toStructure());
    }

    /**
     * WorldEdit's version 2 writes its entities where they stood in the world, and where its blocks start there as
     * Offset — its own metadata says it wrote it. Another's version 2 has them from the blocks' corner already.
     */
    @Test
    void worldEditsVersionTwoEntitiesComeBackToTheBlocks() {
        CompoundTag file = spongeV2();
        file.putIntArray("Offset", new int[] {100, 64, -200});
        CompoundTag pig = file.getList("Entities", Tag.TAG_COMPOUND).getCompound(0);
        pig.put("Pos", doubles(100.5, 64, -198.5));
        CompoundTag metadata = new CompoundTag();
        metadata.putInt("WEOffsetX", -3);
        file.put("Metadata", metadata);
        SchematicFormats.Cells read = SchematicFormats.fromSponge(file);
        assertEquals(0.5, read.entities().getFirst().x());
        assertEquals(0, read.entities().getFirst().y());
        assertEquals(1.5, read.entities().getFirst().z());
        file.remove("Metadata");
        assertEquals(
                100.5, SchematicFormats.fromSponge(file).entities().getFirst().x(), "not WorldEdit's: as written");
    }

    @Test
    void aStructureWrittenAsSpongeReadsBackTheSame() {
        CompoundTag structure = SchematicFormats.fromSponge(spongeV3()).toStructure();
        CompoundTag written = SchematicFormats.toSponge(structure, 3465);
        assertEquals(3, written.getCompound("Schematic").getInt("Version"));
        CompoundTag again = SchematicFormats.fromSponge(written).toStructure();
        Map<String, String> blocks = blocksOf(structure);
        // a cell the structure leaves out is air in a Sponge file: the void cell comes back as air
        blocks.put("1,0,1", "minecraft:air");
        assertEquals(blocks, blocksOf(again));
        assertEquals(
                structure.getList("entities", Tag.TAG_COMPOUND).getCompound(0).getList("pos", Tag.TAG_DOUBLE),
                again.getList("entities", Tag.TAG_COMPOUND).getCompound(0).getList("pos", Tag.TAG_DOUBLE));
    }

    /** Packs {@code values} as Litematica does: end to end, an entry free to span two longs. */
    private static long[] pack(int[] values, int bits) {
        long[] longs = new long[(int) (((long) values.length * bits + 63) / 64)];
        for (int i = 0; i < values.length; i++) {
            long start = (long) i * bits;
            int first = (int) (start >> 6);
            int offset = (int) (start & 63);
            longs[first] |= (long) values[i] << offset;
            if (offset + bits > 64) {
                longs[first + 1] |= (long) values[i] >>> (64 - offset);
            }
        }
        return longs;
    }

    @Test
    void litematicaEntriesSpanTheirLongs() {
        int bits = 5;
        int[] values = new int[40];
        for (int i = 0; i < values.length; i++) {
            values[i] = (i * 7 + 3) % 32;
        }
        long[] longs = pack(values, bits);
        for (int i = 0; i < values.length; i++) {
            assertEquals(values[i], SchematicFormats.litematicaEntry(longs, bits, i), "entry " + i);
        }
        assertEquals(-1, SchematicFormats.litematicaEntry(longs, bits, 1000), "past the end: none");
    }

    /**
     * One region selected towards the smaller z: its blocks from its smallest corner, its entities from where it starts.
     * Stone at (0, 0, 0), a chest at (1, 0, 1) of the region.
     */
    @Test
    void litematicaIsRead() {
        ListTag palette = new ListTag();
        palette.add(SchematicFormats.stateTag("minecraft:air"));
        palette.add(SchematicFormats.stateTag("minecraft:stone"));
        palette.add(SchematicFormats.stateTag("minecraft:chest[facing=north]"));
        CompoundTag region = new CompoundTag();
        region.put("Position", xyz(0, 0, 0));
        region.put("Size", xyz(2, 1, -2));
        region.put("BlockStatePalette", palette);
        // (y × length + z) × width + x
        region.putLongArray("BlockStates", pack(new int[] {1, 0, 0, 2}, 2));
        CompoundTag chest = new CompoundTag();
        chest.putInt("x", 1);
        chest.putInt("y", 0);
        chest.putInt("z", 1);
        chest.putString("id", "minecraft:chest");
        ListTag tileEntities = new ListTag();
        tileEntities.add(chest);
        region.put("TileEntities", tileEntities);
        CompoundTag pig = new CompoundTag();
        pig.put("Pos", doubles(0.5, 0, -0.5));
        pig.putString("id", "minecraft:pig");
        ListTag entities = new ListTag();
        entities.add(pig);
        region.put("Entities", entities);
        CompoundTag regions = new CompoundTag();
        regions.put("main", region);
        CompoundTag file = new CompoundTag();
        file.putInt("MinecraftDataVersion", 3700);
        file.put("Regions", regions);

        CompoundTag structure = SchematicFormats.fromLitematica(file).toStructure();
        assertEquals(3700, structure.getInt("DataVersion"));
        Map<String, String> blocks = blocksOf(structure);
        assertEquals("minecraft:stone", blocks.get("0,0,0"));
        assertEquals("minecraft:air", blocks.get("1,0,0"));
        assertEquals("minecraft:chest[facing=north] {id:\"minecraft:chest\"}", blocks.get("1,0,1"));
        CompoundTag placed = structure.getList("entities", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(doubles(0.5, 0, 0.5), placed.getList("pos", Tag.TAG_DOUBLE), "from the region's origin corner");
    }

    private static CompoundTag xyz(int x, int y, int z) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", x);
        tag.putInt("y", y);
        tag.putInt("z", z);
        return tag;
    }

    private static CompoundTag litematica(CompoundTag regions) {
        CompoundTag file = new CompoundTag();
        file.put("Regions", regions);
        return file;
    }

    private static CompoundTag region(CompoundTag position, CompoundTag size) {
        CompoundTag region = new CompoundTag();
        region.put("Position", position);
        region.put("Size", size);
        return region;
    }

    /**
     * Two regions of a cell each, from the least an int has to near the most along x and z: their box is past an int
     * each way, and comes back as the most an int has — not wrapped round to nine across and nine deep, each the other
     * way, whose volume is a positive 81. A region selected {@code Integer.MIN_VALUE} long, made positive, is past an
     * int too. Near ones are as they were.
     */
    @Test
    void aLitematicaBoxPastAnIntIsNotWrappedRound() {
        CompoundTag apart = new CompoundTag();
        apart.put("near", region(xyz(Integer.MIN_VALUE, 0, Integer.MIN_VALUE), xyz(1, 1, 1)));
        apart.put("far", region(xyz(Integer.MAX_VALUE - 9, 0, Integer.MAX_VALUE - 9), xyz(1, 1, 1)));
        SchematicFormats.Size size = SchematicFormats.litematicaSize(litematica(apart));
        assertEquals(Integer.MAX_VALUE, size.x());
        assertEquals(1, size.y());
        assertEquals(Integer.MAX_VALUE, size.z());

        CompoundTag longest = new CompoundTag();
        longest.put("main", region(xyz(0, 0, 0), xyz(Integer.MIN_VALUE, 1, 1)));
        assertEquals(
                Integer.MAX_VALUE,
                SchematicFormats.litematicaSize(litematica(longest)).x());

        CompoundTag near = new CompoundTag();
        near.put("a", region(xyz(-5, 0, 0), xyz(2, 1, 1)));
        near.put("b", region(xyz(4, 2, 0), xyz(-3, 1, 1)));
        SchematicFormats.Size together = SchematicFormats.litematicaSize(litematica(near));
        assertEquals(new SchematicFormats.Size(10, 3, 1), together, "-5 to 4 across, 0 to 2 up");
    }
}
