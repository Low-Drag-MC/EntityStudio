package com.lowdragmc.entitystudio.runtime.scene;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Other tools' structure files read (doc 65 §6.1, §10.10): Sponge's {@code .schem} (WorldEdit, versions 1–3) and
 * Litematica's {@code .litematic}, as their {@link Cells} — a palette of block states and every cell's entry in it, with
 * the data version they were written at, to be brought up to this version entry by entry rather than cell by cell. A
 * structure written back out as a Sponge version 3 {@code .schem}.
 *
 * <p>Every cell a file has is a block, air too, as vanilla's own files are; a {@code structure_void} cell is
 * {@link Cells#LEAVE} — it leaves the place as it is.
 */
public final class SchematicFormats {

    /** Sponge version 1 predates data versions: what 1.13.2 wrote. */
    static final int SPONGE_V1_DATA_VERSION = 1631;

    private static final String STRUCTURE_VOID = "minecraft:structure_void";

    private SchematicFormats() {}

    /** The file's cells, before any is made: what the caller holds a file too big to read to. */
    public record Size(int x, int y, int z) {

        public long volume() {
            return (long) x * y * z;
        }

        int index(int cx, int cy, int cz) {
            return cx + cz * x + cy * x * z;
        }
    }

    /**
     * A file's contents: its palette of block states as vanilla writes them ({@code {Name, Properties}}), each cell's
     * entry by {@code x + z × width + y × width × length}, the block entities by cell and the entities by where they
     * stand, all of the data version they were written at.
     */
    public record Cells(
            Size size,
            int dataVersion,
            List<CompoundTag> palette,
            int[] cells,
            Map<Integer, CompoundTag> blockEntities,
            List<EntityAt> entities) {

        /** A cell that leaves its place as it is. */
        public static final int LEAVE = -1;

        public record EntityAt(double x, double y, double z, CompoundTag nbt) {}

        /** As vanilla's structure NBT: a block for every cell but those left as they are. */
        public CompoundTag toStructure() {
            CompoundTag out = new CompoundTag();
            out.putInt("DataVersion", dataVersion);
            out.put("size", ints(size.x(), size.y(), size.z()));
            ListTag paletteOut = new ListTag();
            paletteOut.addAll(palette);
            out.put("palette", paletteOut);
            ListTag blocks = new ListTag();
            for (int index = 0; index < cells.length; index++) {
                if (cells[index] == LEAVE) {
                    continue;
                }
                CompoundTag block = new CompoundTag();
                block.put("pos", ints(xOf(index), yOf(index), zOf(index)));
                block.putInt("state", cells[index]);
                CompoundTag entity = blockEntities.get(index);
                if (entity != null) {
                    block.put("nbt", entity);
                }
                blocks.add(block);
            }
            out.put("blocks", blocks);
            ListTag entityList = new ListTag();
            for (EntityAt entity : entities) {
                CompoundTag entry = new CompoundTag();
                entry.put("pos", doubles(entity.x(), entity.y(), entity.z()));
                entry.put("blockPos", ints((int) Math.floor(entity.x()), (int) Math.floor(entity.y()), (int)
                        Math.floor(entity.z())));
                entry.put("nbt", entity.nbt());
                entityList.add(entry);
            }
            out.put("entities", entityList);
            return out;
        }

        public int xOf(int index) {
            return index % size.x();
        }

        public int yOf(int index) {
            return index / (size.x() * size.z());
        }

        public int zOf(int index) {
            return (index / size.x()) % size.z();
        }
    }

    // ---- Sponge (.schem)

    /** A Sponge file's own: version 3 keeps everything under {@code Schematic}, earlier versions at the top. */
    private static CompoundTag spongeBody(CompoundTag file) {
        return file.contains("Schematic", Tag.TAG_COMPOUND) ? file.getCompound("Schematic") : file;
    }

    public static Size spongeSize(CompoundTag file) {
        CompoundTag body = spongeBody(file);
        return new Size(
                body.getShort("Width") & 0xFFFF, body.getShort("Height") & 0xFFFF, body.getShort("Length") & 0xFFFF);
    }

    public static Cells fromSponge(CompoundTag file) {
        CompoundTag body = spongeBody(file);
        int version = body.getInt("Version");
        Size size = spongeSize(file);
        CompoundTag blocks = version >= 3 ? body.getCompound("Blocks") : body;
        CompoundTag paletteTag = blocks.getCompound("Palette");
        byte[] data = blocks.getByteArray(version >= 3 ? "Data" : "BlockData");
        String blockEntitiesKey = version >= 3 || blocks.contains("BlockEntities") ? "BlockEntities" : "TileEntities";

        // the file's ids to the palette's entries: a void cell is no entry, but left as it is
        int[] entryOf = new int[paletteTag.size()];
        Arrays.fill(entryOf, Cells.LEAVE);
        List<CompoundTag> palette = new ArrayList<>();
        for (String state : paletteTag.getAllKeys()) {
            int id = paletteTag.getInt(state);
            if (id >= 0 && id < entryOf.length && !state.startsWith(STRUCTURE_VOID)) {
                entryOf[id] = palette.size();
                palette.add(stateTag(state));
            }
        }
        int[] cells = readVarInts(data, (int) size.volume());
        for (int index = 0; index < cells.length; index++) {
            int id = cells[index];
            cells[index] = id >= 0 && id < entryOf.length ? entryOf[id] : Cells.LEAVE;
        }

        Map<Integer, CompoundTag> blockEntities = new HashMap<>();
        ListTag spongeBlockEntities = blocks.getList(blockEntitiesKey, Tag.TAG_COMPOUND);
        for (int i = 0; i < spongeBlockEntities.size(); i++) {
            CompoundTag entry = spongeBlockEntities.getCompound(i);
            int[] pos = entry.getIntArray("Pos");
            if (pos.length == 3 && inside(size, pos[0], pos[1], pos[2])) {
                blockEntities.put(size.index(pos[0], pos[1], pos[2]), spongeData(entry, version, "Pos"));
            }
        }

        // WorldEdit's version 2 stands its entities where they were in the world, its blocks from Offset there
        int[] offset = body.getIntArray("Offset");
        boolean worldPositions = version <= 2
                && offset.length == 3
                && body.getCompound("Metadata").contains("WEOffsetX");
        List<Cells.EntityAt> entities = new ArrayList<>();
        ListTag spongeEntities = body.getList("Entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < spongeEntities.size(); i++) {
            CompoundTag entry = spongeEntities.getCompound(i);
            ListTag pos = entry.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() == 3) {
                entities.add(new Cells.EntityAt(
                        pos.getDouble(0) - (worldPositions ? offset[0] : 0),
                        pos.getDouble(1) - (worldPositions ? offset[1] : 0),
                        pos.getDouble(2) - (worldPositions ? offset[2] : 0),
                        spongeData(entry, version, "Pos")));
            }
        }
        return new Cells(
                size,
                version >= 2 ? body.getInt("DataVersion") : SPONGE_V1_DATA_VERSION,
                palette,
                cells,
                blockEntities,
                entities);
    }

    /**
     * A block entity's or an entity's own data, with its id as vanilla keeps it: version 3 under {@code Data}, earlier
     * versions alongside the position and the id.
     */
    private static CompoundTag spongeData(CompoundTag entry, int version, String positionKey) {
        CompoundTag data;
        if (version >= 3) {
            data = entry.getCompound("Data").copy();
        } else {
            data = entry.copy();
            data.remove(positionKey);
            data.remove("Id");
        }
        String id = entry.contains("Id", Tag.TAG_STRING) ? entry.getString("Id") : entry.getString("id");
        if (!id.isEmpty()) {
            data.putString("id", id);
        }
        return data;
    }

    /** A structure, as vanilla's structure NBT, as a Sponge version 3 file; a cell it does not have is air. */
    public static CompoundTag toSponge(CompoundTag structure, int dataVersion) {
        ListTag sizeTag = structure.getList("size", Tag.TAG_INT);
        int width = sizeTag.getInt(0);
        int height = sizeTag.getInt(1);
        int length = sizeTag.getInt(2);
        ListTag palette = structure.getList("palette", Tag.TAG_COMPOUND);
        Map<String, Integer> spongePalette = new LinkedHashMap<>();
        spongePalette.put("minecraft:air", 0);
        int[] fromStructure = new int[palette.size()];
        for (int i = 0; i < palette.size(); i++) {
            fromStructure[i] =
                    spongePalette.computeIfAbsent(stateString(palette.getCompound(i)), state -> spongePalette.size());
        }
        int[] cells = new int[width * height * length];
        ListTag blockEntities = new ListTag();
        ListTag blocks = structure.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            int x = pos.getInt(0);
            int y = pos.getInt(1);
            int z = pos.getInt(2);
            int state = block.getInt("state");
            cells[x + z * width + y * width * length] =
                    state >= 0 && state < fromStructure.length ? fromStructure[state] : 0;
            if (block.contains("nbt", Tag.TAG_COMPOUND)) {
                CompoundTag data = block.getCompound("nbt").copy();
                String id = data.getString("id");
                data.remove("id");
                data.remove("x");
                data.remove("y");
                data.remove("z");
                CompoundTag entry = new CompoundTag();
                entry.putIntArray("Pos", new int[] {x, y, z});
                entry.putString("Id", id);
                entry.put("Data", data);
                blockEntities.add(entry);
            }
        }
        ListTag entities = new ListTag();
        ListTag structureEntities = structure.getList("entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < structureEntities.size(); i++) {
            CompoundTag entity = structureEntities.getCompound(i);
            CompoundTag data = entity.getCompound("nbt").copy();
            String id = data.getString("id");
            if (id.isEmpty()) {
                continue;
            }
            data.remove("id");
            data.remove("Pos");
            data.remove("UUID");
            CompoundTag entry = new CompoundTag();
            entry.put("Pos", entity.getList("pos", Tag.TAG_DOUBLE).copy());
            entry.putString("Id", id);
            entry.put("Data", data);
            entities.add(entry);
        }

        CompoundTag paletteOut = new CompoundTag();
        spongePalette.forEach(paletteOut::putInt);
        CompoundTag blocksOut = new CompoundTag();
        blocksOut.put("Palette", paletteOut);
        blocksOut.putByteArray("Data", writeVarInts(cells));
        blocksOut.put("BlockEntities", blockEntities);
        CompoundTag body = new CompoundTag();
        body.putInt("Version", 3);
        body.putInt("DataVersion", dataVersion);
        body.putShort("Width", (short) width);
        body.putShort("Height", (short) height);
        body.putShort("Length", (short) length);
        body.putIntArray("Offset", new int[] {0, 0, 0});
        body.put("Blocks", blocksOut);
        body.put("Entities", entities);
        CompoundTag file = new CompoundTag();
        file.put("Schematic", body);
        return file;
    }

    // ---- Litematica (.litematic)

    /**
     * A sub-region: where it starts, and how far — negative when it was selected towards the smaller corner. In longs: a
     * file's position and size summed, or {@code Integer.MIN_VALUE} made positive, are past an int.
     */
    private record Region(String name, CompoundTag tag, int[] origin, long[] min, long[] size) {}

    private static List<Region> regions(CompoundTag file) {
        CompoundTag regionsTag = file.getCompound("Regions");
        List<Region> regions = new ArrayList<>();
        for (String name : regionsTag.getAllKeys()) {
            CompoundTag region = regionsTag.getCompound(name);
            int[] origin = xyz(region.getCompound("Position"));
            int[] signed = xyz(region.getCompound("Size"));
            long[] min = new long[3];
            long[] size = new long[3];
            for (int axis = 0; axis < 3; axis++) {
                min[axis] = (long) origin[axis] + (signed[axis] < 0 ? signed[axis] + 1L : 0L);
                size[axis] = Math.abs((long) signed[axis]);
            }
            regions.add(new Region(name, region, origin, min, size));
        }
        return regions;
    }

    /** Every region's cells, together: the box they share. */
    private static long[][] enclosing(List<Region> regions) {
        long[] min = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE};
        long[] max = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        for (Region region : regions) {
            for (int axis = 0; axis < 3; axis++) {
                min[axis] = Math.min(min[axis], region.min()[axis]);
                max[axis] = Math.max(max[axis], region.min()[axis] + region.size()[axis] - 1);
            }
        }
        return new long[][] {min, max};
    }

    /**
     * The box every region shares. A way past an int's range is {@code Integer.MAX_VALUE} cells, and one of none is 0:
     * what the caller turns down, the file's cells never made.
     */
    public static Size litematicaSize(CompoundTag file) {
        List<Region> regions = regions(file);
        if (regions.isEmpty()) {
            return new Size(0, 0, 0);
        }
        long[][] box = enclosing(regions);
        return new Size(span(box, 0), span(box, 1), span(box, 2));
    }

    private static int span(long[][] box, int axis) {
        return (int) Math.max(0, Math.min(box[1][axis] - box[0][axis] + 1, Integer.MAX_VALUE));
    }

    /** Its cells, once the caller has held its {@link #litematicaSize} to what it can read. */
    public static Cells fromLitematica(CompoundTag file) {
        List<Region> regions = regions(file);
        Size size = litematicaSize(file);
        int[] cells = new int[(int) size.volume()];
        // where no region reaches is no part of it
        Arrays.fill(cells, Cells.LEAVE);
        Map<CompoundTag, Integer> palette = new LinkedHashMap<>();
        Map<Integer, CompoundTag> blockEntities = new HashMap<>();
        List<Cells.EntityAt> entities = new ArrayList<>();
        long[] min = regions.isEmpty() ? new long[3] : enclosing(regions)[0];
        for (Region region : regions) {
            CompoundTag tag = region.tag();
            // within the box taken: each fits an int
            int ox = (int) (region.min()[0] - min[0]);
            int oy = (int) (region.min()[1] - min[1]);
            int oz = (int) (region.min()[2] - min[2]);
            int sx = (int) region.size()[0];
            int sy = (int) region.size()[1];
            int sz = (int) region.size()[2];

            ListTag regionPalette = tag.getList("BlockStatePalette", Tag.TAG_COMPOUND);
            int[] entryOf = new int[regionPalette.size()];
            for (int i = 0; i < entryOf.length; i++) {
                CompoundTag state = regionPalette.getCompound(i);
                entryOf[i] = state.getString("Name").equals(STRUCTURE_VOID)
                        ? Cells.LEAVE
                        : palette.computeIfAbsent(state.copy(), key -> palette.size());
            }
            long[] states = tag.getLongArray("BlockStates");
            int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(1, regionPalette.size() - 1)));
            int count = sx * sy * sz;
            for (int index = 0; index < count; index++) {
                int id = litematicaEntry(states, bits, index);
                if (id < 0 || id >= entryOf.length) {
                    continue;
                }
                int x = index % sx;
                int z = (index / sx) % sz;
                int y = index / (sx * sz);
                cells[size.index(ox + x, oy + y, oz + z)] = entryOf[id];
            }

            ListTag tileEntities = tag.getList("TileEntities", Tag.TAG_COMPOUND);
            for (int i = 0; i < tileEntities.size(); i++) {
                CompoundTag entry = tileEntities.getCompound(i).copy();
                int x = entry.getInt("x");
                int y = entry.getInt("y");
                int z = entry.getInt("z");
                entry.remove("x");
                entry.remove("y");
                entry.remove("z");
                if (x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz) {
                    blockEntities.put(size.index(ox + x, oy + y, oz + z), entry);
                }
            }

            // an entity's position is from the region's origin corner, its blocks' from its smallest
            ListTag regionEntities = tag.getList("Entities", Tag.TAG_COMPOUND);
            for (int i = 0; i < regionEntities.size(); i++) {
                CompoundTag entity = regionEntities.getCompound(i).copy();
                ListTag pos = entity.getList("Pos", Tag.TAG_DOUBLE);
                if (pos.size() == 3) {
                    entities.add(new Cells.EntityAt(
                            region.origin()[0] - min[0] + pos.getDouble(0),
                            region.origin()[1] - min[1] + pos.getDouble(1),
                            region.origin()[2] - min[2] + pos.getDouble(2),
                            entity));
                }
            }
        }
        return new Cells(
                size,
                file.getInt("MinecraftDataVersion"),
                new ArrayList<>(palette.keySet()),
                cells,
                blockEntities,
                entities);
    }

    /** Litematica packs its entries end to end across the longs, an entry free to span two. */
    static int litematicaEntry(long[] longs, int bits, int index) {
        long start = (long) index * bits;
        int first = (int) (start >> 6);
        int last = (int) (((long) (index + 1) * bits - 1) >> 6);
        if (last >= longs.length) {
            return -1;
        }
        int offset = (int) (start & 0x3F);
        long mask = (1L << bits) - 1;
        if (first == last) {
            return (int) ((longs[first] >>> offset) & mask);
        }
        return (int) (((longs[first] >>> offset) | (longs[last] << (64 - offset))) & mask);
    }

    // ---- shared

    /** {@code minecraft:oak_stairs[facing=east,half=bottom]} as vanilla's {@code {Name, Properties}}. */
    static CompoundTag stateTag(String state) {
        CompoundTag tag = new CompoundTag();
        int open = state.indexOf('[');
        if (open < 0) {
            tag.putString("Name", state.strip());
            return tag;
        }
        tag.putString("Name", state.substring(0, open).strip());
        int close = state.lastIndexOf(']');
        String body = state.substring(open + 1, close > open ? close : state.length());
        CompoundTag properties = new CompoundTag();
        for (String pair : body.split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                properties.putString(
                        pair.substring(0, equals).strip(),
                        pair.substring(equals + 1).strip());
            }
        }
        if (!properties.isEmpty()) {
            tag.put("Properties", properties);
        }
        return tag;
    }

    static String stateString(CompoundTag tag) {
        String name = tag.getString("Name");
        CompoundTag properties = tag.getCompound("Properties");
        if (properties.isEmpty()) {
            return name;
        }
        StringBuilder out = new StringBuilder(name).append('[');
        boolean first = true;
        for (String key : properties.getAllKeys()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(key).append('=').append(properties.getString(key));
        }
        return out.append(']').toString();
    }

    /** {@code count} varints; the rest air (0) when the data runs out early. */
    static int[] readVarInts(byte[] data, int count) {
        int[] out = new int[count];
        int at = 0;
        for (int i = 0; i < count && at < data.length; i++) {
            int value = 0;
            int shift = 0;
            byte b;
            do {
                b = data[at++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && at < data.length && shift < 35);
            out[i] = value;
        }
        return out;
    }

    static byte[] writeVarInts(int[] values) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(values.length);
        for (int value : values) {
            while ((value & ~0x7F) != 0) {
                out.write((value & 0x7F) | 0x80);
                value >>>= 7;
            }
            out.write(value);
        }
        return out.toByteArray();
    }

    private static boolean inside(Size size, int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < size.x() && y < size.y() && z < size.z();
    }

    private static int[] xyz(CompoundTag tag) {
        return new int[] {tag.getInt("x"), tag.getInt("y"), tag.getInt("z")};
    }

    private static ListTag ints(int x, int y, int z) {
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(x));
        list.add(IntTag.valueOf(y));
        list.add(IntTag.valueOf(z));
        return list;
    }

    private static ListTag doubles(double x, double y, double z) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(x));
        list.add(DoubleTag.valueOf(y));
        list.add(DoubleTag.valueOf(z));
        return list;
    }
}
