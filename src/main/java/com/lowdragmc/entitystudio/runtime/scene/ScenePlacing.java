package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.MountStates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Clearable;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickContainerAccess;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Putting a clip into a level (doc 65 §10.20): a structure or a scene pasted into a scene's edit level, a scene put into
 * a world. At most a slice of each server tick, all placements together, so a large one goes in over several ticks —
 * done as vanilla places a structure ({@code StructureTemplate.placeInWorld}): its chunks loaded first; the containers
 * it covers emptied — into a world each as its own cell is written, so that one stopped part-way leaves what it did not
 * reach as it was; whole blocks, then the rest, then those with a block entity, each a {@code setBlock}; the shapes at
 * its edges joined to what is around it, and its blocks told of their neighbours; its entities last, each with a new
 * UUID.
 *
 * <p>Into an edit level every object goes in as it is — anchors, stand-ins, ones for later — each one of the scene's
 * objects from then on. Into a world it is played: an anchor is no entity but a point of the placement, a stand-in is
 * left out, one for later is kept with the placement, and what came of the rest is noted ({@link ScenePlacement}) —
 * the record kept in the level ({@link ScenePlacements}) unless the placement is asked to keep none.
 *
 * <p>Server thread only.
 */
public final class ScenePlacing {

    /** How much of a server tick placing may take, all placements together. */
    static final long BUDGET_NANOS = 10_000_000L;

    /** Cells gone through between looks at the clock. */
    private static final int CELLS_A_LOOK = 256;

    /**
     * Held by a placement's chunks, and one block round them for its edges, till it is done. Keyed by the placement:
     * vanilla keeps one ticket for a chunk, type and key, so two placements keyed by the chunk alone would share one,
     * and the first done would let the other's chunks go.
     */
    private static final TicketType<Long> PLACING = TicketType.create("es_scene_place", Long::compare);

    private static long lastTicket;

    /** As vanilla's {@code /place} puts a structure: its clients told, its neighbours not — they are, once it is in. */
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private static final List<Job> JOBS = new ArrayList<>();

    /** What a placement put where; its record when it was into a world. */
    public record Placed(BoundingBox box, int blocks, int entities, @Nullable ScenePlacement placement) {}

    /**
     * How a scene goes in over what is in its box, and what is kept of it (doc 65 §10.26–§10.28).
     *
     * @param blocks        which of its blocks go in
     * @param entities      whether its objects come in as entities, now and kept for later; into a world its anchors
     *                      are points of the placement either way, into an edit level entities like the rest
     * @param clearEntities into a world, whether the entities already in its box go first — every one standing in it
     *                      but a player, the one spared, and what carries or rides with either, nothing they hold
     *                      spilled: once before its blocks go in, and once more before its own objects do, for what
     *                      came in meanwhile
     * @param record        into a world, whether its record is kept in the level ({@link ScenePlacements}) — found
     *                      by where it is and by its entities, saved, till released; without, the placement is only
     *                      handed back, and nothing of it is noted
     * @param spared        clearing its box, an entity left standing in it as a player is, with what it rides with:
     *                      the one putting the scene in, which is to hear that it is in — Place Scene's script's own.
     *                      None by default
     */
    public record Options(
            BlockMode blocks, boolean entities, boolean clearEntities, boolean record, @Nullable Entity spared) {

        /** Every block and every object, over what is there, its record kept: the box as the scene has it. */
        public static final Options DEFAULT = new Options(BlockMode.ALL, true, false, true, null);

        public Options {
            Objects.requireNonNull(blocks, "blocks");
        }

        public Options withBlocks(BlockMode blocks) {
            return new Options(blocks, entities, clearEntities, record, spared);
        }

        public Options withEntities(boolean entities) {
            return new Options(blocks, entities, clearEntities, record, spared);
        }

        public Options withClearEntities(boolean clearEntities) {
            return new Options(blocks, entities, clearEntities, record, spared);
        }

        public Options withRecord(boolean record) {
            return new Options(blocks, entities, clearEntities, record, spared);
        }

        public Options withSpared(@Nullable Entity spared) {
            return new Options(blocks, entities, clearEntities, record, spared);
        }
    }

    /** Which of a scene's blocks go in over what is there. A cell the scene leaves empty keeps what is there in each. */
    public enum BlockMode {
        /** Every one, its air too: the box becomes the scene's. */
        ALL,
        /** All but its air: where the scene has air, what is there stays. */
        SKIP_AIR,
        /**
         * Only where there is room — air, water, grass, a thin snow layer: what a block put there by hand would
         * replace. Everything else there stays; the scene's air goes nowhere.
         */
        KEEP_EXISTING;

        /** Its name as the command takes it. */
        public String argument() {
            return name().toLowerCase(Locale.ROOT);
        }

        @Nullable
        public static BlockMode byArgument(String argument) {
            for (BlockMode blocks : values()) {
                if (blocks.argument().equals(argument)) {
                    return blocks;
                }
            }
            return null;
        }
    }

    /** Turned down before anything was put in, with what to tell whoever asked. */
    public static final class Refused extends RuntimeException {

        private final transient Component reason;

        public Refused(Component reason) {
            super(reason.getString());
            this.reason = reason;
        }

        public Component reason() {
            return reason;
        }
    }

    private ScenePlacing() {}

    /** {@link #place(ServerLevel, ResourceLocation, BlockPos, Rotation, Mirror, Options)}, every block and object. */
    public static CompletableFuture<ScenePlacement> place(
            ServerLevel level, ResourceLocation scene, BlockPos at, Rotation rotation, Mirror mirror) {
        return place(level, scene, at, rotation, mirror, Options.DEFAULT);
    }

    /**
     * {@code scene} put into {@code level}, turned and mirrored, the box it fills starting at {@code at}: its blocks over
     * the next ticks, then its objects, as {@code options} have them. Its record is kept in the level till released
     * ({@link ScenePlacement#release}) — or, {@code options} keeping none, only handed back here. Fails with
     * {@link Refused} when the scene cannot be read or its bounds are none a scene can have, the box leaves the level's
     * height or the world border ({@link #refusal}), or {@code level} is a scene's edit level — a scene is pasted into
     * another as the editor pastes.
     */
    public static CompletableFuture<ScenePlacement> place(
            ServerLevel level, ResourceLocation scene, BlockPos at, Rotation rotation, Mirror mirror, Options options) {
        if (SceneEditing.isEditLevel(level)) {
            return CompletableFuture.failedFuture(new Refused(Component.translatable("es.scene.place.edit_level")));
        }
        SceneClip clip = ESAssets.server().get(ESAssetKinds.SCENE, scene.toString());
        if (clip == null) {
            return CompletableFuture.failedFuture(
                    new Refused(Component.translatable("es.scene.import.unreadable", scene.toString())));
        }
        Refused refused = refusal(level, clip, at, rotation, mirror);
        if (refused != null) {
            return CompletableFuture.failedFuture(refused);
        }
        Job job = new Job(level, clip, at, rotation, mirror, options, scene, ScenePlacing::empty);
        JOBS.add(job);
        return job.done.thenApply(Placed::placement);
    }

    /**
     * {@code clip} pasted into a scene's edit level: every object as it is. {@code covering} is told of the block
     * entities about to be built over first, kept by the History and emptied there.
     */
    static CompletableFuture<Placed> paste(
            ServerLevel level,
            SceneClip clip,
            BlockPos at,
            Rotation rotation,
            Mirror mirror,
            boolean air,
            boolean entities,
            Consumer<Collection<BlockPos>> covering) {
        Job job = new Job(
                level,
                clip,
                at,
                rotation,
                mirror,
                Options.DEFAULT
                        .withBlocks(air ? BlockMode.ALL : BlockMode.SKIP_AIR)
                        .withEntities(entities),
                null,
                covering);
        JOBS.add(job);
        return job.done;
    }

    /**
     * Why {@code clip} cannot go into {@code level}, the box it fills starting at {@code at}, or null when it can: a cell
     * each way at least, no wider across than a scene ({@link SceneSettings#MAX_WIDTH}), inside the level's height and
     * its world border. Its size and {@code at} are looked at before its box is worked out: past them — a file's numbers,
     * a script's location of Infinity — the box's corners would wrap round an int.
     */
    @Nullable
    static Refused refusal(ServerLevel level, SceneClip clip, BlockPos at, Rotation rotation, Mirror mirror) {
        Vec3i size = clip.size();
        // a scene's bounds wider than an int can count are a span of none or less here
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) {
            return new Refused(Component.translatable("es.scene.import.empty"));
        }
        if (size.getX() > SceneSettings.MAX_WIDTH || size.getZ() > SceneSettings.MAX_WIDTH) {
            return new Refused(
                    Component.translatable("es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH)));
        }
        if (size.getY() > level.getHeight() || level.isOutsideBuildHeight(at)) {
            return tooHigh(level);
        }
        WorldBorder border = level.getWorldBorder();
        if (!border.isWithinBounds(at)) {
            return pastBorder();
        }
        BoundingBox box = clip.boxAt(at, rotation, mirror);
        Refused high = heightRefusal(level, box);
        if (high != null) {
            return high;
        }
        return border.isWithinBounds(new BlockPos(box.maxX(), box.maxY(), box.maxZ())) ? null : pastBorder();
    }

    /** Why the box cannot go into {@code level}, or null when it fits its height. */
    @Nullable
    static Refused heightRefusal(ServerLevel level, BoundingBox box) {
        return box.minY() < level.getMinBuildHeight() || box.maxY() >= level.getMaxBuildHeight()
                ? tooHigh(level)
                : null;
    }

    private static Refused tooHigh(ServerLevel level) {
        return new Refused(Component.translatable(
                "es.scene.paste.height",
                Integer.toString(level.getMinBuildHeight()),
                Integer.toString(level.getMaxBuildHeight() - 1)));
    }

    private static Refused pastBorder() {
        return new Refused(Component.translatable("es.scene.paste.border"));
    }

    /** Whether a placement into {@code level} is under way. */
    public static boolean busy(ServerLevel level) {
        return JOBS.stream().anyMatch(job -> job.level == level);
    }

    /**
     * Every placement into {@code level} done now, its chunks loaded here and then: what is about to read it needs it
     * whole. Gone through a copy of the list, as everywhere: what is told a placement is done may start another.
     */
    static void finish(ServerLevel level) {
        for (Job job : List.copyOf(JOBS)) {
            if (job.level == level && JOBS.remove(job)) {
                job.runToEnd();
            }
        }
    }

    /** Every placement into {@code level} given up where it is: the level is going. */
    static void cancel(ServerLevel level) {
        for (Job job : List.copyOf(JOBS)) {
            if (job.level == level && JOBS.remove(job)) {
                job.cancel();
            }
        }
    }

    static void clear() {
        List<Job> all = List.copyOf(JOBS);
        JOBS.clear();
        all.forEach(Job::cancel);
    }

    /**
     * Each placement a slice further, oldest first, till this tick's slice is spent; then the ticks the blocks of every
     * one still putting them in schedule put off, whether it had a slice or not ({@link Job#putOffTicks}).
     */
    static void tick(MinecraftServer server) {
        long until = System.nanoTime() + BUDGET_NANOS;
        for (Job job : List.copyOf(JOBS)) {
            if (System.nanoTime() >= until) {
                break;
            }
            if (!JOBS.contains(job)) {
                // finished or given up by what an earlier one's end told
                continue;
            }
            if (server.getLevel(job.level.dimension()) != job.level) {
                JOBS.remove(job);
                job.cancel();
            } else if (job.step(until)) {
                JOBS.remove(job);
                job.complete();
            }
        }
        // after all the slices: one's blocks schedule ticks in another's box too, as its neighbours
        for (Job job : List.copyOf(JOBS)) {
            if (JOBS.contains(job) && server.getLevel(job.level.dimension()) == job.level) {
                job.tickDone();
            }
        }
    }

    /**
     * An object kept for later made for {@code level}: {@code save} is it where the placement put it. With new UUIDs, as
     * everything a placement brings in. Not in the level yet ({@link #bringIn}); null when it could not be made.
     */
    @Nullable
    static Entity makeKept(ServerLevel level, CompoundTag save) {
        Entity made = EntityType.loadEntityRecursive(save.copy(), level, entity -> {
            entity.setUUID(UUID.randomUUID());
            return entity;
        });
        if (made == null) {
            EntityStudio.LOGGER.warn("[es] a scene's object kept for later could not be made: {}", save);
        }
        return made;
    }

    /** What {@link #makeKept} made, into {@code level}: @return whether it went in */
    static boolean bringIn(ServerLevel level, Entity made) {
        if (!level.tryAddFreshEntityWithPassengers(made)) {
            EntityStudio.LOGGER.warn("[es] a scene's object kept for later could not be brought in: {}", made);
            return false;
        }
        played(made);
        return true;
    }

    /** A world's: a mob of a scene stays, as one of a generated structure does; and it faces as it was put. */
    private static void played(Entity entity) {
        for (Entity part : entity.getSelfAndPassengers().toList()) {
            if (part instanceof Mob mob) {
                mob.setPersistenceRequired();
            }
            MountStates.placedFromOutside(part);
        }
    }

    private static void empty(Collection<BlockPos> positions) {}

    /** Its own name, as the Runtime pane and a name tag have it; blank for none. */
    static String nameOf(Entity entity) {
        Component name = entity.getCustomName();
        return name == null ? "" : name.getString();
    }

    private enum Phase {
        LOAD,
        CLEAR,
        BLOCKS,
        SHAPES,
        ENTITIES
    }

    /** One placement under way. */
    private static final class Job {

        final ServerLevel level;
        final SceneClip clip;
        final Rotation rotation;
        final Mirror mirror;
        /** Where the clip's own origin goes. */
        final BlockPos origin;

        final BoundingBox box;
        final Options options;
        /** Into a world, the scene's id; null into an edit level. */
        @Nullable
        final ResourceLocation scene;

        final Consumer<Collection<BlockPos>> covering;
        /** What its chunks' tickets are its own by ({@link #PLACING}). */
        final long ticket = ++lastTicket;

        final List<ChunkPos> chunks;
        /** The columns its box is in. */
        final List<ChunkPos> columns;

        final CompletableFuture<Placed> done = new CompletableFuture<>();

        /** The cells put in, from the box's smallest corner. */
        final DiscreteVoxelShape placed;
        /** Those given a block entity's save, for it to be marked changed once the shapes are done. */
        final List<BlockPos> withEntities = new ArrayList<>();

        final Map<BlockState, Boolean> whole = new IdentityHashMap<>();
        final long volume;

        Phase phase = Phase.LOAD;
        /** Of the blocks: whole ones, then the rest, then those with a block entity. */
        int pass;

        long cursor;
        int blocks;
        int made;

        /** Into a world, its record: kept in the level from before its first object goes in. */
        @Nullable
        ScenePlacement placement;

        Job(
                ServerLevel level,
                SceneClip clip,
                BlockPos at,
                Rotation rotation,
                Mirror mirror,
                Options options,
                @Nullable ResourceLocation scene,
                Consumer<Collection<BlockPos>> covering) {
            this.level = level;
            this.clip = clip;
            this.rotation = rotation;
            this.mirror = mirror;
            this.origin = clip.origin(at, rotation, mirror);
            this.box = clip.boxAt(at, rotation, mirror);
            this.options = options;
            this.scene = scene;
            this.covering = covering;
            this.volume = clip.volume();
            this.placed = new BitSetDiscreteVoxelShape(box.getXSpan(), box.getYSpan(), box.getZSpan());
            this.chunks = SceneClips.columns(box.inflatedBy(1)).toList();
            this.columns = SceneClips.columns(box).toList();
            chunks.forEach(pos -> level.getChunkSource().addRegionTicket(PLACING, pos, 0, ticket));
        }

        void runToEnd() {
            try {
                run(Long.MAX_VALUE, true);
            } catch (RuntimeException e) {
                fail(e);
                return;
            }
            complete();
        }

        /**
         * A slice of it: @return whether it is done. A block or a block entity of another mod's throwing as it is put in
         * gives the placement up, its tickets let go of, its future told why — not the server's tick.
         */
        boolean step(long until) {
            try {
                return run(until, false);
            } catch (RuntimeException e) {
                JOBS.remove(this);
                fail(e);
                return false;
            }
        }

        /** {@link #putOffTicks} at the end of a server tick, given up as a slice is should it throw. */
        void tickDone() {
            try {
                putOffTicks();
            } catch (RuntimeException e) {
                JOBS.remove(this);
                fail(e);
            }
        }

        /** @return whether it is done */
        private boolean run(long until, boolean now) {
            while (System.nanoTime() < until) {
                switch (phase) {
                    case LOAD -> {
                        if (!loaded(now)) {
                            return false;
                        }
                        phase = Phase.CLEAR;
                    }
                    case CLEAR -> {
                        clear();
                        if (clearsEntities()) {
                            clearEntities();
                        }
                        phase = Phase.BLOCKS;
                        cursor = 0;
                    }
                    case BLOCKS -> {
                        if (blocks(until)) {
                            if (++pass < 3) {
                                cursor = 0;
                            } else {
                                // what this slice's blocks put off too: from here on, ticks are what the whole calls
                                // for
                                putOffTicks();
                                phase = Phase.SHAPES;
                                cursor = -1;
                            }
                        }
                    }
                    case SHAPES -> {
                        if (shapes(until)) {
                            phase = Phase.ENTITIES;
                            cursor = 0;
                        }
                    }
                    case ENTITIES -> {
                        if (entities(until)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /**
         * Its chunks there to be written, and the entities they keep read in: an entity put into a chunk whose own are
         * still being read is in no lookup till they are, so what its placement brought in could not be found by it.
         * Waited for — or, {@code now}, the chunks loaded here, their entities left to come in their time.
         */
        private boolean loaded(boolean now) {
            for (ChunkPos pos : chunks) {
                if (now) {
                    level.getChunk(pos.x, pos.z);
                } else if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null
                        || !level.areEntitiesLoaded(pos.toLong())) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Into an edit level, the block entities it builds over told of first, and emptied: the History keeps each whole
         * before anything changes, and one put over spills what it holds. Into a world each is emptied only as its own
         * cell is written ({@link #place}): a placement stopped part-way leaves those it never reached full.
         */
        private void clear() {
            if (scene != null) {
                return;
            }
            List<BlockPos> covered = new ArrayList<>();
            for (ChunkPos column : SceneClips.columns(box).toList()) {
                for (BlockPos pos : level.getChunk(column.x, column.z).getBlockEntitiesPos()) {
                    if (box.isInside(pos) && covers(pos)) {
                        covered.add(pos.immutable());
                    }
                }
            }
            covering.accept(covered);
            covered.forEach(pos -> Clearable.tryClear(level.getBlockEntity(pos)));
        }

        /** Into a world, whether it makes room for its own entities. */
        private boolean clearsEntities() {
            return scene != null && options.clearEntities();
        }

        /**
         * The entities standing in its box removed — every one but a player, the one spared, and what either rides
         * with — as its blocks make room for the scene's: nothing they hold spilled, as nothing a container it builds
         * over holds is, a minecart's chest emptied first, a boat's lead let go of, and the leads they held — a fence
         * post's, a trader's — let go of at the other end too. Only those loaded: what a chunk is still reading in
         * comes when it comes, as vanilla's {@code /kill} finds none of it either.
         */
        private void clearEntities() {
            // a marker, which has no size, on the box's face is in no lookup of the box itself
            List<Entity> standing =
                    level.getEntities((Entity) null, AABB.of(box).inflate(1), this::clears);
            if (standing.isEmpty()) {
                return;
            }
            Set<Entity> gone = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Entity entity : standing) {
                if (entity.isRemoved()) {
                    continue;
                }
                if (entity instanceof Leashable leashable && leashable.isLeashed()) {
                    leashable.dropLeash(true, false);
                }
                if (entity instanceof Villager villager) {
                    // as vanilla does before it discards one (turned into a witch): its bed and work site free for
                    // another, not claimed for ever by one that is gone
                    villager.releasePoi(MemoryModuleType.HOME);
                    villager.releasePoi(MemoryModuleType.JOB_SITE);
                    villager.releasePoi(MemoryModuleType.POTENTIAL_JOB_SITE);
                    villager.releasePoi(MemoryModuleType.MEETING_POINT);
                }
                Clearable.tryClear(entity);
                entity.discard();
                gone.add(entity);
            }
            // tied to one of them, it would drop its lead on its next tick; a lead longer than this has snapped
            AABB reach = AABB.of(box).inflate(Leashable.LEASH_TOO_FAR_DIST + 1);
            for (Entity tied : level.getEntities(
                    (Entity) null,
                    reach,
                    entity -> entity instanceof Leashable leashable && gone.contains(leashable.getLeashHolder()))) {
                ((Leashable) tied).dropLeash(true, false);
            }
        }

        /**
         * Whether {@code entity} stands in the box and goes: not a player nor the one spared, nor what carries or rides
         * with either; not a part of another, which goes with it.
         */
        private boolean clears(Entity entity) {
            Entity spared = options.spared();
            return !(entity instanceof PartEntity<?>)
                    && box.isInside(entity.blockPosition())
                    && entity.getRootVehicle()
                            .getSelfAndPassengers()
                            .noneMatch(rider -> rider instanceof Player || rider == spared);
        }

        /** Whether it puts a block at {@code pos}, inside its box. */
        private boolean covers(BlockPos pos) {
            BlockPos cell = toCell(pos);
            BlockState state = clip.cells().at(cell.getX(), cell.getY(), cell.getZ());
            return state != null && writes(state, pos);
        }

        /** Whether the scene's {@code state} goes in at the level's {@code pos}, as its options have it. */
        private boolean writes(BlockState state, BlockPos pos) {
            return switch (options.blocks()) {
                case ALL -> true;
                case SKIP_AIR -> !state.isAir();
                case KEEP_EXISTING -> !state.isAir() && level.getBlockState(pos).canBeReplaced();
            };
        }

        /** This pass's blocks, from where it was: @return whether the pass is done */
        private boolean blocks(long until) {
            int sizeX = clip.size().getX();
            int sizeZ = clip.size().getZ();
            int layer = sizeX * sizeZ;
            SceneClip.Cells cells = clip.cells();
            while (cursor < volume) {
                if ((cursor & (CELLS_A_LOOK - 1)) == 0 && System.nanoTime() >= until) {
                    return false;
                }
                // vanilla's order within a pass: by height, then x, then z
                int y = (int) (cursor / layer);
                int inLayer = (int) (cursor % layer);
                int x = inLayer / sizeZ;
                int z = inLayer % sizeZ;
                cursor++;
                BlockState state = cells.at(x, y, z);
                if (state == null || options.blocks() != BlockMode.ALL && state.isAir()) {
                    continue;
                }
                CompoundTag entity = state.hasBlockEntity() && clip.hasBlockEntities()
                        ? clip.blockEntityAt(new BlockPos(x, y, z))
                        : null;
                if (passOf(state, entity) != pass) {
                    continue;
                }
                BlockPos pos = toWorld(x, y, z);
                if (writes(state, pos)) {
                    place(pos, state, entity);
                }
            }
            return true;
        }

        private int passOf(BlockState state, @Nullable CompoundTag entity) {
            if (entity != null) {
                return 2;
            }
            return whole.computeIfAbsent(
                            state,
                            key -> !key.getBlock().hasDynamicShape()
                                    && key.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                    ? 0
                    : 1;
        }

        private void place(BlockPos pos, BlockState state, @Nullable CompoundTag entity) {
            BlockState turned = state.mirror(mirror).rotate(rotation);
            if (entity != null || scene != null) {
                // built over, a container spills what it holds; into an edit level the History has emptied it already
                Clearable.tryClear(level.getBlockEntity(pos));
            }
            if (entity != null) {
                // as vanilla does: what is there goes, so the block entity made is a new one
                level.setBlock(
                        pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_INVISIBLE | Block.UPDATE_KNOWN_SHAPE);
            }
            if (!level.setBlock(pos, turned, FLAGS)) {
                return;
            }
            placed.fill(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ());
            blocks++;
            if (entity != null) {
                BlockEntity made = level.getBlockEntity(pos);
                if (made != null) {
                    CompoundTag save = entity.copy();
                    if (made instanceof RandomizableContainer) {
                        save.putLong("LootTableSeed", level.getRandom().nextLong());
                    }
                    made.loadWithComponents(save, level.registryAccess());
                    withEntities.add(pos);
                }
            }
        }

        /**
         * Its edges joined to what is around, then each block put in told of its neighbours, as vanilla does once a
         * structure is in: @return whether it is done
         */
        private boolean shapes(long until) {
            if (cursor < 0) {
                if (blocks > 0) {
                    StructureTemplate.updateShapeAtEdge(level, FLAGS, placed, box.minX(), box.minY(), box.minZ());
                }
                cursor = 0;
            }
            int sizeX = box.getXSpan();
            int sizeZ = box.getZSpan();
            long cells = (long) sizeX * box.getYSpan() * sizeZ;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            while (blocks > 0 && cursor < cells) {
                if ((cursor & (CELLS_A_LOOK - 1)) == 0 && System.nanoTime() >= until) {
                    return false;
                }
                int y = (int) (cursor / ((long) sizeX * sizeZ));
                int inLayer = (int) (cursor % ((long) sizeX * sizeZ));
                int x = inLayer / sizeZ;
                int z = inLayer % sizeZ;
                cursor++;
                if (!placed.isFull(x, y, z)) {
                    continue;
                }
                pos.set(box.minX() + x, box.minY() + y, box.minZ() + z);
                BlockState state = level.getBlockState(pos);
                BlockState joined = Block.updateFromNeighbourShapes(state, level, pos);
                if (state != joined) {
                    level.setBlock(pos, joined, FLAGS & ~Block.UPDATE_NEIGHBORS | Block.UPDATE_KNOWN_SHAPE);
                }
                level.blockUpdated(pos, joined.getBlock());
            }
            for (BlockPos with : withEntities) {
                BlockEntity entity = level.getBlockEntity(with);
                if (entity != null) {
                    entity.setChanged();
                }
            }
            withEntities.clear();
            return true;
        }

        /** Its objects, from where it was: @return whether they are all in */
        private boolean entities(long until) {
            if (scene != null && placement == null) {
                if (clearsEntities()) {
                    // what came into the box while its blocks went in, over several ticks
                    clearEntities();
                }
                // its record first: an object that goes in this slice ticks before the next, and asks for it
                ScenePlacements placements = ScenePlacements.of(level);
                placement = new ScenePlacement(
                        placements,
                        options.record() ? placements.takeId() : 0,
                        scene,
                        box,
                        rotation,
                        mirror,
                        Map.of(),
                        List.of(),
                        List.of());
                if (options.record()) {
                    placements.add(placement);
                }
            }
            List<SceneClip.EntityAt> all = clip.entities();
            // into a world an anchor is a point of the placement, kept without the rest too
            boolean any = options.entities() || scene != null;
            while (any && cursor < all.size()) {
                if (System.nanoTime() >= until) {
                    return false;
                }
                SceneClip.EntityAt at = all.get((int) cursor++);
                try {
                    bring(at);
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.warn("[es] an object of {} could not be put in", clip.name(), e);
                }
            }
            return true;
        }

        private void bring(SceneClip.EntityAt at) {
            CompoundTag save = at.save().copy();
            UUID object = save.hasUUID(Entity.UUID_TAG) ? save.getUUID(Entity.UUID_TAG) : null;
            boolean world = scene != null;
            if (world && SceneObjects.isMarked(save, SceneObjects.EDITOR_ONLY)) {
                return;
            }
            boolean anchor = world && SceneObjects.isAnchor(save);
            if (!anchor && !options.entities()) {
                return;
            }
            boolean kept = world && SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER);
            if (world) {
                SceneObjects.unmarked(save);
            }
            Entity entity = make(save, at.pos());
            if (entity == null) {
                return;
            }
            if (anchor) {
                if (object != null) {
                    placement.addAnchor(new ScenePlacement.Anchor(
                            object,
                            nameOf(entity),
                            List.copyOf(entity.getTags()),
                            entity.position(),
                            entity.getYRot(),
                            entity.getXRot()));
                }
                return;
            }
            if (kept) {
                if (object != null && !placement.released()) {
                    CompoundTag placedSave = new CompoundTag();
                    if (entity.save(placedSave)) {
                        placement.keep(new ScenePlacement.Later(
                                new ScenePlacement.Kept(object, nameOf(entity), List.copyOf(entity.getTags())),
                                placedSave));
                    }
                }
                return;
            }
            // noted before it is in: a mod hearing it join, or its own first tick, finds what brought it in
            boolean noted = world && object != null && !placement.released();
            if (noted) {
                placement.placed(object, entity.getUUID());
            }
            if (!level.tryAddFreshEntityWithPassengers(entity)) {
                if (noted) {
                    placement.unplaced(object, entity.getUUID());
                }
                EntityStudio.LOGGER.warn("[es] an object of {} could not be put in: {}", clip.name(), save);
                return;
            }
            made++;
            if (world) {
                played(entity);
            } else {
                entity.getSelfAndPassengers().forEach(MountStates::placedFromOutside);
            }
        }

        /**
         * The entity of {@code save}, with what rides it, where the placement puts it — turned and mirrored as vanilla
         * turns a structure's — each with a new UUID. Not in the level yet.
         */
        @Nullable
        private Entity make(CompoundTag save, Vec3 cell) {
            Vec3 saved = savedPosition(save);
            return EntityType.loadEntityRecursive(save, level, entity -> {
                // a rider where it was against what it rides
                Vec3 local = cell.add(entity.position().subtract(saved));
                Vec3 to = StructureTemplate.transform(local, mirror, rotation, BlockPos.ZERO)
                        .add(origin.getX(), origin.getY(), origin.getZ());
                float yaw = entity.rotate(rotation);
                yaw += entity.mirror(mirror) - entity.getYRot();
                entity.moveTo(to.x, to.y, to.z, yaw, entity.getXRot());
                entity.setUUID(UUID.randomUUID());
                return entity;
            });
        }

        private static Vec3 savedPosition(CompoundTag save) {
            ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
            return pos.size() == 3 ? new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)) : Vec3.ZERO;
        }

        private BlockPos toWorld(int x, int y, int z) {
            return StructureTemplate.transform(new BlockPos(x, y, z), mirror, rotation, BlockPos.ZERO)
                    .offset(origin);
        }

        /** The clip's cell a level's {@code pos} is, turned and mirrored back. */
        private BlockPos toCell(BlockPos pos) {
            BlockPos unturned =
                    StructureTemplate.transform(pos.subtract(origin), Mirror.NONE, back(rotation), BlockPos.ZERO);
            return StructureTemplate.transform(unturned, mirror, Rotation.NONE, BlockPos.ZERO);
        }

        private static Rotation back(Rotation rotation) {
            return switch (rotation) {
                case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
                case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
                default -> rotation;
            };
        }

        /**
         * In a world, while its blocks go in — over several ticks, unlike vanilla's placement of a structure — the ticks they
         * schedule are put off: sand put in before the slab it rests on would fall, water would run out before its walls.
         * Put off at the end of every server tick, whether it had a slice or not — the level runs its ticks before the next
         * slice, the one a slice's scaffolding asks for the next tick among them, and one starved by older placements has
         * no slice of its own — and once more as its last block goes in. Once all are in, each is told of its neighbours
         * ({@link #shapes}), and what then has to fall or flow schedules its tick as it does after vanilla's. An edit level
         * does not tick: nothing to put off there.
         *
         * <p>Only where it puts a block, or will: a cell it leaves as it is — a gap in the scene, its air left out, a
         * block where there was no room — keeps its ticks, its fire burning down and its button springing back.
         */
        private void putOffTicks() {
            if (scene != null && (phase == Phase.CLEAR || phase == Phase.BLOCKS)) {
                putOff(level.getBlockTicks(), LevelChunk::getBlockTicks);
                putOff(level.getFluidTicks(), LevelChunk::getFluidTicks);
            }
        }

        private <T> void putOff(LevelTicks<T> ticks, Function<LevelChunk, TickContainerAccess<T>> containerOf) {
            List<ScheduledTick<T>> kept = new ArrayList<>();
            for (ChunkPos column : columns) {
                // never loaded for this: a column not loaded has no ticks scheduled
                LevelChunk chunk = level.getChunkSource().getChunkNow(column.x, column.z);
                if (chunk != null && containerOf.apply(chunk) instanceof LevelChunkTicks<T> container) {
                    container
                            .getAll()
                            .filter(tick -> box.isInside(tick.pos()) && keeps(tick.pos()))
                            .forEach(kept::add);
                }
            }
            ticks.clearArea(box);
            kept.forEach(ticks::schedule);
        }

        /** Whether it leaves what is at {@code pos}, inside its box, as it is: not put a block there, and will not. */
        private boolean keeps(BlockPos pos) {
            return !placed.isFull(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ())
                    && !covers(pos);
        }

        void complete() {
            release();
            done.complete(new Placed(box, blocks, made, placement));
        }

        void cancel() {
            release();
            done.completeExceptionally(new CancellationException("the level it was put into went"));
        }

        /** Given up on what it threw: what is in stays, as a vanilla placement that throws leaves it. */
        void fail(Throwable why) {
            release();
            EntityStudio.LOGGER.error(
                    "[es] putting {} into {} failed",
                    clip.name(),
                    level.dimension().location(),
                    why);
            done.completeExceptionally(why);
        }

        private void release() {
            chunks.forEach(pos -> level.getChunkSource().removeRegionTicket(PLACING, pos, 0, ticket));
        }
    }
}
