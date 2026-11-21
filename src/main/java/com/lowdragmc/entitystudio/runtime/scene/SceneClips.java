package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Dynamic;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

/**
 * Where a {@link SceneClip} comes from, and where a scene goes out to (doc 65 §6.1, §10.10): structure files —
 * vanilla's {@code .nbt}, Sponge's {@code .schem}, Litematica's {@code .litematic} — the game's own structures, another
 * scene, a world's region; out as {@code .nbt} or {@code .schem}.
 *
 * <p>A file is read off the server's thread, needing nothing of the world; the game's structures, a region and an
 * export on it.
 */
public final class SceneClips {

    public static final String NBT = ".nbt";
    public static final String SCHEM = ".schem";
    public static final String LITEMATIC = ".litematic";

    /** How long a region's chunks are waited for to bring their entities in, ticks: past it, it is read as it is. */
    private static final int LOAD_TICKS = 200;

    /**
     * The most a file read to be pasted may take, by the game's own count of a tag's size: what one of
     * {@link SceneClip#MAX_VOLUME} cells takes written as vanilla writes a structure — a tag a cell, some 250 bytes each —
     * with room for what its block entities and entities hold. A file asking for more, a few bytes that inflate to
     * gigabytes, is turned down as it is read, not once it is.
     */
    static final long MAX_READ_BYTES = 512L << 20;

    /** Held by a region being read till its chunks have their entities; taken off once it is. */
    private static final TicketType<ChunkPos> REGION =
            TicketType.create("es_scene_import", Comparator.comparingLong(ChunkPos::toLong));

    /** Turned down, with what to tell whoever asked. */
    public static final class Refused extends Exception {

        private final transient Component reason;

        public Refused(Component reason) {
            super(reason.getString());
            this.reason = reason;
        }

        public Component reason() {
            return reason;
        }
    }

    /** A region waiting for its chunks' entities. */
    private record Loading(
            ServerLevel level, BoundingBox box, List<ChunkPos> chunks, CompletableFuture<SceneClip> future, int until) {

        void release() {
            chunks.forEach(pos -> level.getChunkSource().removeRegionTicket(REGION, pos, 0, pos));
        }
    }

    private static final List<Loading> LOADING = new ArrayList<>();

    private SceneClips() {}

    /** Whether {@code file} is one a clip can be read from, by its name. */
    public static boolean readable(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(NBT)
                || name.endsWith(SCHEM)
                || name.endsWith(LITEMATIC)
                || name.endsWith(SceneFile.EXTENSION);
    }

    public static SceneClip read(MinecraftServer server, Path file) throws Refused {
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(SceneFile.EXTENSION)) {
            CompoundTag scene = SceneFile.read(file.toFile(), MAX_READ_BYTES);
            if (scene == null) {
                throw new Refused(Component.translatable("es.scene.import.unreadable", name));
            }
            return fromScene(server, stem(name, SceneFile.EXTENSION), scene);
        }
        if (!lower.endsWith(SCHEM) && !lower.endsWith(LITEMATIC) && !lower.endsWith(NBT)) {
            throw new Refused(Component.translatable("es.scene.import.unknown", name));
        }
        CompoundTag tag;
        try {
            tag = readTag(file);
        } catch (IOException | RuntimeException e) {
            throw new Refused(Component.translatable("es.scene.import.unreadable", name));
        }
        if (lower.endsWith(SCHEM)) {
            checkSize(SchematicFormats.spongeSize(tag));
            return clip(server, stem(name, SCHEM), SchematicFormats.fromSponge(tag));
        }
        if (lower.endsWith(LITEMATIC)) {
            checkSize(SchematicFormats.litematicaSize(tag));
            return clip(server, stem(name, LITEMATIC), SchematicFormats.fromLitematica(tag));
        }
        ListTag size = tag.getList("size", Tag.TAG_INT);
        if (size.size() != 3) {
            throw new Refused(Component.translatable("es.scene.import.empty"));
        }
        checkSize(size.getInt(0), size.getInt(1), size.getInt(2));
        // vanilla's own: read, and brought up from the version it was written at, as vanilla reads it
        return SceneClip.of(stem(name, NBT), server.getStructureManager().readStructure(tag), null);
    }

    /** A structure file's tag, read no further than {@link #MAX_READ_BYTES} take it. */
    static CompoundTag readTag(Path file) throws IOException {
        return NbtIo.readCompressed(file, NbtAccounter.create(MAX_READ_BYTES));
    }

    /**
     * Another scene, by its id, to be pasted into the one edited: what its file has inside its bounds. Read off the
     * server's thread, as a file is.
     */
    public static SceneClip scene(MinecraftServer server, ResourceLocation id) throws Refused {
        CompoundTag scene = SceneFile.read(SceneLoader.fileFor(SceneLoader.checkId(id)), MAX_READ_BYTES);
        if (scene == null) {
            throw new Refused(Component.translatable("es.scene.import.unreadable", id.toString()));
        }
        return fromScene(server, id.getPath(), scene);
    }

    /** One of the game's structures — vanilla's, a data pack's, one saved by a structure block. Server thread. */
    public static SceneClip structure(MinecraftServer server, ResourceLocation id) throws Refused {
        StructureTemplate template = server.getStructureManager().get(id).orElse(null);
        if (template == null) {
            throw new Refused(Component.translatable("es.scene.import.no_structure", id.toString()));
        }
        checkSize(template.getSize());
        return SceneClip.of(id.getPath(), template, server.overworld());
    }

    public static List<ResourceLocation> structures(MinecraftServer server) {
        return server.getStructureManager().listTemplates().sorted().toList();
    }

    /**
     * What {@code box} of {@code level} has, read once its chunks have their entities when they are asked for: a world
     * left behind has unloaded them, and an entity unloaded is in no lookup. Its chunks held meanwhile; read as they are
     * after {@link #LOAD_TICKS}. Server thread.
     */
    public static CompletableFuture<SceneClip> regionWhenLoaded(ServerLevel level, BoundingBox box, boolean entities) {
        try {
            checkRegion(level, box);
            if (!entities) {
                return CompletableFuture.completedFuture(region(level, box, false));
            }
        } catch (Refused refused) {
            return CompletableFuture.failedFuture(refused);
        }
        List<ChunkPos> chunks = columns(box).toList();
        chunks.forEach(pos -> level.getChunkSource().addRegionTicket(REGION, pos, 0, pos));
        Loading loading = new Loading(
                level, box, chunks, new CompletableFuture<>(), level.getServer().getTickCount() + LOAD_TICKS);
        LOADING.add(loading);
        return loading.future();
    }

    /** Each region waiting read once its chunks have their entities, or once it has waited long enough. */
    static void tick(MinecraftServer server) {
        for (Iterator<Loading> it = LOADING.iterator(); it.hasNext(); ) {
            Loading loading = it.next();
            boolean loaded =
                    loading.chunks().stream().allMatch(pos -> loading.level().areEntitiesLoaded(pos.toLong()));
            if (!loaded && server.getTickCount() < loading.until()) {
                continue;
            }
            it.remove();
            try {
                loading.future().complete(region(loading.level(), loading.box(), true));
            } catch (Refused | RuntimeException e) {
                loading.future().completeExceptionally(e);
            } finally {
                loading.release();
            }
        }
    }

    static void clear() {
        LOADING.forEach(loading -> loading.future().cancel(false));
        LOADING.clear();
    }

    /** What {@code box} of {@code level} has, as it is loaded now. Server thread. */
    public static SceneClip region(ServerLevel level, BoundingBox box, boolean entities) throws Refused {
        checkRegion(level, box);
        Vec3i size = new Vec3i(box.getXSpan(), box.getYSpan(), box.getZSpan());
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(
                level, new BlockPos(box.minX(), box.minY(), box.minZ()), size, entities, Blocks.STRUCTURE_VOID);
        String name = level.dimension().location().getPath() + " " + box.minX() + " " + box.minY() + " " + box.minZ();
        return SceneClip.of(name, template, null);
    }

    /** A world's, at most as wide as a scene: every chunk it touches is read, generated if it never was. */
    private static void checkRegion(ServerLevel level, BoundingBox box) throws Refused {
        if (level instanceof SandboxLevel) {
            throw new Refused(Component.translatable("es.scene.import.sandbox"));
        }
        checkSize(box);
    }

    /**
     * What {@code bounds} of an edit level has, written out as {@code file}: {@code .nbt} or {@code .schem} by its name,
     * every cell of the bounds, and the objects standing in them. Server thread.
     */
    public static void export(SandboxLevel level, BoundingBox bounds, Path file) throws Refused {
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(NBT) && !lower.endsWith(SCHEM)) {
            throw new Refused(Component.translatable("es.scene.export.unknown", name));
        }
        Vec3i size = new Vec3i(bounds.getXSpan(), bounds.getYSpan(), bounds.getZSpan());
        checkSize(bounds);
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(
                level, new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()), size, true, Blocks.STRUCTURE_VOID);
        CompoundTag structure = template.save(new CompoundTag());
        CompoundTag out = lower.endsWith(NBT) ? structure : SchematicFormats.toSponge(structure, currentVersion());
        Path temporary = file.resolveSibling(name + ".tmp");
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            NbtIo.writeCompressed(out, temporary);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // nothing else to do: what failed is said below
            }
            throw new Refused(Component.translatable("es.scene.export.failed", name));
        }
    }

    /**
     * A scene file's blocks and objects inside its bounds, as they are there: read straight off its sections, not cell by
     * cell into a structure — a scene's file is already this version's, or brought up as a chunk is when it is opened.
     */
    private static SceneClip fromScene(MinecraftServer server, String name, CompoundTag scene) throws Refused {
        BoundingBox bounds = SceneFile.settings(scene).bounds();
        checkSize(bounds);
        return SceneClip.ofScene(
                name,
                SceneTerrain.read(SceneFile.terrain(scene), server.registryAccess()),
                bounds,
                SceneObjects.read(SceneFile.objects(scene)).write(bounds));
    }

    /**
     * {@code read} as a clip: its palette, block entities and entities brought up from the version they were written at
     * one entry each — not a tag a cell put through the upgrades whole, which for a large file of an older version takes a
     * great deal of memory and time.
     */
    private static SceneClip clip(MinecraftServer server, String name, SchematicFormats.Cells read) {
        int from = read.dataVersion();
        int to = currentVersion();
        DataFixer fixer = server.getFixerUpper();
        HolderGetter<Block> blocks = server.registryAccess().lookupOrThrow(Registries.BLOCK);
        BlockState[] states = new BlockState[read.palette().size()];
        for (int i = 0; i < states.length; i++) {
            states[i] = NbtUtils.readBlockState(
                    blocks,
                    upgrade(fixer, References.BLOCK_STATE, read.palette().get(i), from, to));
        }
        Vec3i size = new Vec3i(read.size().x(), read.size().y(), read.size().z());
        int[] cells = new int[read.cells().length];
        Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
        for (int index = 0; index < cells.length; index++) {
            int entry = read.cells()[index];
            int x = read.xOf(index);
            int y = read.yOf(index);
            int z = read.zOf(index);
            // the clip's own order, which the file's need not be
            cells[x + size.getX() * (z + size.getZ() * y)] = entry == SchematicFormats.Cells.LEAVE ? -1 : entry;
            CompoundTag entity = read.blockEntities().get(index);
            if (entity != null && entry != SchematicFormats.Cells.LEAVE) {
                blockEntities.put(new BlockPos(x, y, z), upgrade(fixer, References.BLOCK_ENTITY, entity, from, to));
            }
        }
        List<SceneClip.EntityAt> entities = new ArrayList<>();
        for (SchematicFormats.Cells.EntityAt entity : read.entities()) {
            entities.add(new SceneClip.EntityAt(
                    new Vec3(entity.x(), entity.y(), entity.z()),
                    upgrade(fixer, References.ENTITY_TREE, entity.nbt(), from, to)));
        }
        return SceneClip.of(name, size, states, cells, blockEntities, entities);
    }

    private static CompoundTag upgrade(DataFixer fixer, DSL.TypeReference type, CompoundTag tag, int from, int to) {
        return from >= to
                ? tag
                : (CompoundTag) fixer.update(type, new Dynamic<>(NbtOps.INSTANCE, tag), from, to)
                        .getValue();
    }

    private static int currentVersion() {
        return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
    }

    /** The chunk columns {@code box} reaches into. */
    static Stream<ChunkPos> columns(BoundingBox box) {
        return ChunkPos.rangeClosed(
                new ChunkPos(SectionPos.blockToSectionCoord(box.minX()), SectionPos.blockToSectionCoord(box.minZ())),
                new ChunkPos(SectionPos.blockToSectionCoord(box.maxX()), SectionPos.blockToSectionCoord(box.maxZ())));
    }

    /**
     * Cells a clip can be: at least one each way — a file's two negative numbers make a positive volume — no wider across
     * than a scene, whose every column a paste holds loaded, and no more than a paste takes. In longs: a span, or a
     * product, of a file's numbers can be past an int.
     */
    private static void checkSize(long x, long y, long z) throws Refused {
        if (x <= 0 || y <= 0 || z <= 0) {
            throw new Refused(Component.translatable("es.scene.import.empty"));
        }
        if (x > SceneSettings.MAX_WIDTH || z > SceneSettings.MAX_WIDTH) {
            throw new Refused(
                    Component.translatable("es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH)));
        }
        long volume = x * y * z;
        if (volume > SceneClip.MAX_VOLUME) {
            throw new Refused(Component.translatable(
                    "es.scene.import.too_big", Long.toString(volume), Long.toString(SceneClip.MAX_VOLUME)));
        }
    }

    private static void checkSize(Vec3i size) throws Refused {
        checkSize(size.getX(), size.getY(), size.getZ());
    }

    private static void checkSize(SchematicFormats.Size size) throws Refused {
        checkSize(size.x(), size.y(), size.z());
    }

    private static void checkSize(BoundingBox box) throws Refused {
        checkSize(
                (long) box.maxX() - box.minX() + 1,
                (long) box.maxY() - box.minY() + 1,
                (long) box.maxZ() - box.minZ() + 1);
    }

    private static String stem(String name, String extension) {
        return name.substring(0, name.length() - extension.length());
    }
}
