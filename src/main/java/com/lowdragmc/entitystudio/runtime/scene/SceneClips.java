package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.mixin.StructurePaletteInvoker;
import com.lowdragmc.entitystudio.mixin.StructureTemplateAccessor;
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
import net.minecraft.world.level.EmptyBlockGetter;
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
            CompoundTag scene = SceneFile.read(file.toFile());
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
            tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            throw new Refused(Component.translatable("es.scene.import.unreadable", name));
        }
        if (lower.endsWith(SCHEM)) {
            checkVolume(SchematicFormats.spongeSize(tag).volume());
            return new SceneClip(stem(name, SCHEM), template(server, SchematicFormats.fromSponge(tag)), false);
        }
        if (lower.endsWith(LITEMATIC)) {
            checkVolume(SchematicFormats.litematicaSize(tag).volume());
            return new SceneClip(stem(name, LITEMATIC), template(server, SchematicFormats.fromLitematica(tag)), false);
        }
        ListTag size = tag.getList("size", Tag.TAG_INT);
        checkVolume(size.size() == 3 ? (long) size.getInt(0) * size.getInt(1) * size.getInt(2) : 0);
        // vanilla's own: read, and brought up from the version it was written at, as vanilla reads it
        return new SceneClip(stem(name, NBT), server.getStructureManager().readStructure(tag), false);
    }

    /** One of the game's structures — vanilla's, a data pack's, one saved by a structure block. Server thread. */
    public static SceneClip structure(MinecraftServer server, ResourceLocation id) throws Refused {
        StructureTemplate template = server.getStructureManager().get(id).orElse(null);
        if (template == null) {
            throw new Refused(Component.translatable("es.scene.import.no_structure", id.toString()));
        }
        checkVolume(SceneClip.volume(template.getSize()));
        return new SceneClip(id.getPath(), template, true);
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
        return new SceneClip(name, template, false);
    }

    /** A world's, at most as wide as a scene: every chunk it touches is read, generated if it never was. */
    private static void checkRegion(ServerLevel level, BoundingBox box) throws Refused {
        if (level instanceof SandboxLevel) {
            throw new Refused(Component.translatable("es.scene.import.sandbox"));
        }
        if (!SceneSettings.fitsWidth(box)) {
            throw new Refused(
                    Component.translatable("es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH)));
        }
        checkVolume(SceneClip.volume(new Vec3i(box.getXSpan(), box.getYSpan(), box.getZSpan())));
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
        checkVolume(SceneClip.volume(size));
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

    /** A scene file's blocks and objects inside its bounds, as they are there. */
    private static SceneClip fromScene(MinecraftServer server, String name, CompoundTag scene) throws Refused {
        BoundingBox bounds = SceneFile.settings(scene).bounds();
        var size = new SchematicFormats.Size(bounds.getXSpan(), bounds.getYSpan(), bounds.getZSpan());
        checkVolume(size.volume());
        SceneTerrain terrain = SceneTerrain.read(SceneFile.terrain(scene), server.registryAccess());
        List<CompoundTag> palette = new ArrayList<>();
        Map<BlockState, Integer> entries = new HashMap<>();
        int[] cells = new int[(int) size.volume()];
        Map<Integer, CompoundTag> blockEntities = new HashMap<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                    at.set(x, y, z);
                    int index = size.index(x - bounds.minX(), y - bounds.minY(), z - bounds.minZ());
                    BlockState state = terrain.blockAt(at);
                    cells[index] = state == SceneTerrain.OUTSIDE
                            ? SchematicFormats.Cells.LEAVE
                            : entries.computeIfAbsent(state, key -> {
                                palette.add(NbtUtils.writeBlockState(key));
                                return palette.size() - 1;
                            });
                    CompoundTag entity = terrain.blockEntityAt(at);
                    if (entity != null) {
                        blockEntities.put(index, entity.copy());
                    }
                }
            }
        }
        List<SchematicFormats.Cells.EntityAt> entities = new ArrayList<>();
        ListTag objects = SceneObjects.read(SceneFile.objects(scene)).write(bounds);
        for (int i = 0; i < objects.size(); i++) {
            CompoundTag save = objects.getCompound(i);
            ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() == 3) {
                entities.add(new SchematicFormats.Cells.EntityAt(
                        pos.getDouble(0) - bounds.minX(),
                        pos.getDouble(1) - bounds.minY(),
                        pos.getDouble(2) - bounds.minZ(),
                        save.copy()));
            }
        }
        var read = new SchematicFormats.Cells(size, currentVersion(), palette, cells, blockEntities, entities);
        return new SceneClip(name, template(server, read), false);
    }

    /**
     * {@code read} as a structure template, made directly: its palette, block entities and entities brought up from the
     * version they were written at one entry each — not a tag a cell put through the upgrades whole, which for a large
     * file of an older version takes a great deal of memory and time.
     */
    private static StructureTemplate template(MinecraftServer server, SchematicFormats.Cells read) {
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
        // as vanilla orders a structure's blocks: whole ones, then the rest, then those with a block entity — each
        // after what it rests on
        List<StructureTemplate.StructureBlockInfo> whole = new ArrayList<>();
        List<StructureTemplate.StructureBlockInfo> rest = new ArrayList<>();
        List<StructureTemplate.StructureBlockInfo> withEntity = new ArrayList<>();
        int[] cells = read.cells();
        for (int index = 0; index < cells.length; index++) {
            if (cells[index] == SchematicFormats.Cells.LEAVE) {
                continue;
            }
            BlockState state = states[cells[index]];
            BlockPos pos = new BlockPos(read.xOf(index), read.yOf(index), read.zOf(index));
            CompoundTag entity = read.blockEntities().get(index);
            if (entity != null) {
                withEntity.add(new StructureTemplate.StructureBlockInfo(
                        pos, state, upgrade(fixer, References.BLOCK_ENTITY, entity, from, to)));
            } else if (!state.getBlock().hasDynamicShape()
                    && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                whole.add(new StructureTemplate.StructureBlockInfo(pos, state, null));
            } else {
                rest.add(new StructureTemplate.StructureBlockInfo(pos, state, null));
            }
        }
        Comparator<StructureTemplate.StructureBlockInfo> order =
                Comparator.<StructureTemplate.StructureBlockInfo>comparingInt(
                                info -> info.pos().getY())
                        .thenComparingInt(info -> info.pos().getX())
                        .thenComparingInt(info -> info.pos().getZ());
        whole.sort(order);
        rest.sort(order);
        withEntity.sort(order);
        List<StructureTemplate.StructureBlockInfo> placed =
                new ArrayList<>(whole.size() + rest.size() + withEntity.size());
        placed.addAll(whole);
        placed.addAll(rest);
        placed.addAll(withEntity);

        StructureTemplate template = new StructureTemplate();
        StructureTemplateAccessor fields = (StructureTemplateAccessor) template;
        fields.entitystudio$palettes().add(StructurePaletteInvoker.entitystudio$create(placed));
        for (SchematicFormats.Cells.EntityAt entity : read.entities()) {
            fields.entitystudio$entities()
                    .add(new StructureTemplate.StructureEntityInfo(
                            new Vec3(entity.x(), entity.y(), entity.z()),
                            BlockPos.containing(entity.x(), entity.y(), entity.z()),
                            upgrade(fixer, References.ENTITY_TREE, entity.nbt(), from, to)));
        }
        fields.entitystudio$setSize(
                new Vec3i(read.size().x(), read.size().y(), read.size().z()));
        return template;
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

    private static void checkVolume(long volume) throws Refused {
        if (volume <= 0) {
            throw new Refused(Component.translatable("es.scene.import.empty"));
        }
        if (volume > SceneClip.MAX_VOLUME) {
            throw new Refused(Component.translatable(
                    "es.scene.import.too_big", Long.toString(volume), Long.toString(SceneClip.MAX_VOLUME)));
        }
    }

    private static String stem(String name, String extension) {
        return name.substring(0, name.length() - extension.length());
    }
}
