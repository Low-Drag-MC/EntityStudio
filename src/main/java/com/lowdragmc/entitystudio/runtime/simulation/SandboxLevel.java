package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.mixin.ServerLevelEntitiesAccessor;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A dimension that exists for one simulation and is thrown away after it (doc 63 §5.1) — Unreal's
 * {@code CreatePIEWorldByDuplication}. A real level on the real server, so everything in it runs, syncs and debugs as
 * anywhere else. Or a scene's edit or preview level (doc 65 §10.3, §10.25), where nothing runs
 * ({@link SandboxPurpose#frozen}).
 */
public final class SandboxLevel extends ServerLevel {

    /** Hears a block about to change: the state there before, and its block entity's save, or null for none. */
    @FunctionalInterface
    public interface BlockChanges {
        void changing(BlockPos pos, BlockState before, @Nullable CompoundTag beforeEntity);
    }

    private static final ChunkProgressListener QUIET = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos center) {}

        @Override
        public void onStatusChange(ChunkPos chunkPos, @Nullable ChunkStatus chunkStatus) {}

        @Override
        public void start() {}

        @Override
        public void stop() {}
    };

    private final UUID owner;
    /** {@code Util.getMillis} when it was asked to close; -1 while in use. */
    private long closingSince = -1;
    /**
     * A frozen level's own: the game asks a thing's level whether it runs, so this freezes this level alone, where the
     * server's ({@code /tick freeze}) freezes all. Made on first use, which may be during construction.
     */
    @Nullable
    private TickRateManager ownTicks;

    @Nullable
    private BlockChanges blockChanges;

    private boolean finishingGeneration;

    private boolean storageClosing;

    SandboxLevel(
            MinecraftServer server,
            Executor executor,
            LevelStorageSource.LevelStorageAccess storage,
            SandboxLevelData data,
            ResourceKey<Level> key,
            UUID owner) {
        // no custom spawners — phantoms, patrols, cats, sieges, traders (doc 63 §5.1); time ticked on its own data
        super(
                server,
                executor,
                storage,
                data,
                key,
                new LevelStem(data.setup().type(), data.setup().generator()),
                QUIET,
                false,
                BiomeManager.obfuscateSeed(
                        server.getWorldData().worldGenOptions().seed()),
                List.of(),
                true,
                server.overworld().getRandomSequences());
        this.owner = owner;
    }

    private SandboxSetup setup() {
        return ((SandboxLevelData) getLevelData()).setup();
    }

    public SandboxPurpose purpose() {
        return setup().purpose();
    }

    @Override
    public TickRateManager tickRateManager() {
        if (!(getLevelData() instanceof SandboxLevelData data)
                || !data.setup().purpose().frozen()) {
            return super.tickRateManager();
        }
        if (ownTicks == null) {
            ownTicks = new TickRateManager();
            ownTicks.setFrozen(true);
            // runsNormally is worked out by tick() and nothing ticks this one; frozen with nothing to step, one will do
            ownTicks.tick();
        }
        return ownTicks;
    }

    /** Null to stop. */
    public void listenToBlockChanges(@Nullable BlockChanges listener) {
        this.blockChanges = listener;
    }

    /**
     * Called from {@code LevelChunk.setBlockState}, which every change to a loaded chunk's blocks goes through,
     * including a building mod's that skips {@code Level.setBlock}. Not while the chunk finishes its generation: that
     * is the level being made, not edited.
     */
    public void blockChanging(LevelChunk chunk, BlockPos pos, BlockState state) {
        BlockChanges listener = blockChanges;
        if (listener == null || finishingGeneration) {
            return;
        }
        BlockState before = chunk.getBlockState(pos);
        if (before != state) {
            BlockEntity entity = chunk.getBlockEntity(pos);
            listener.changing(pos.immutable(), before, entity == null ? null : entity.saveWithId(registryAccess()));
        }
    }

    /** Set around {@code LevelChunk.postProcessGeneration}: the shapes and fluids generation left to settle. */
    public void finishingGeneration(boolean finishing) {
        this.finishingGeneration = finishing;
    }

    /** The level it is a copy of, or null. */
    @Nullable
    public ServerLevel source() {
        return setup().source();
    }

    public Vec3 start() {
        return setup().start();
    }

    public float startYaw() {
        return setup().startYaw();
    }

    public float startPitch() {
        return setup().startPitch();
    }

    public UUID owner() {
        return owner;
    }

    public boolean isClosing() {
        return closingSince >= 0;
    }

    long closingSince() {
        return closingSince;
    }

    void markClosing(long millis) {
        if (closingSince < 0) {
            closingSince = millis;
        }
    }

    /** Whether its chunks' storage is closed, or about to be: none of its tasks may run any more. */
    public boolean isStorageClosing() {
        return storageClosing;
    }

    /**
     * The game closes the chunks' storage, then waits for the entity chunks still loading. Those may need this level's
     * tasks to finish ({@code EntityStorageSandboxMixin}), and a chunk task among them the storage: so they are waited
     * for first.
     */
    @Override
    public void close() throws IOException {
        ((ServerLevelEntitiesAccessor) (ServerLevel) this)
                .entitystudio$entityManager()
                .saveAll();
        storageClosing = true;
        super.close();
    }

    @Override
    public boolean isFlat() {
        return setup().flat();
    }

    /** What moves while a frozen level runs for a sequence previewed in it; null while it is frozen. */
    @Nullable
    private Predicate<Entity> runsOnly;

    /**
     * Runs a frozen level for a sequence previewed in it (doc 69 §31) — its clocks, its effects — with all but what
     * {@code which} picks held still ({@link HeldStill}), and its blocks and sky left alone (the overrides below and
     * {@code ServerLevelPreviewMixin}). Null freezes it again. Its players are told at once, as on arrival.
     */
    public void runOnly(@Nullable Predicate<Entity> which) {
        if (!purpose().frozen()) {
            return;
        }
        boolean changed = (runsOnly != null) != (which != null);
        runsOnly = which;
        if (changed) {
            TickRateManager ticks = tickRateManager();
            ticks.setFrozen(which == null);
            // runsNormally is worked out by tick(), which nothing else calls on this one
            ticks.tick();
            players().forEach(player -> Sandboxes.sendTicks(player, this));
            if (purpose() == SandboxPurpose.SCENE_EDIT) {
                // its bodies are only the author's data while it stands
                if (which == null) {
                    ESLevelRuntime.dropTrees(this);
                } else {
                    ESLevelRuntime.allArrived(this);
                }
            }
        }
    }

    public boolean runsForPreview() {
        return runsOnly != null;
    }

    /** Whether {@code entity}, of this level, is held still while it runs for a preview. */
    boolean holdsStill(Entity entity) {
        Predicate<Entity> only = runsOnly;
        return only != null && !only.test(entity);
    }

    @Override
    protected void tickBlockEntities() {
        if (runsOnly == null) {
            super.tickBlockEntities();
        }
    }

    /** No mobs spawn while it runs for a preview: they would walk through the shot, and be no object of its scene. */
    @Override
    public boolean isNaturalSpawningAllowed(ChunkPos chunk) {
        return runsOnly == null && super.isNaturalSpawningAllowed(chunk);
    }

    /** Random ticks, lightning, snow and ice: none while it runs for a preview. */
    @Override
    public void tickChunk(LevelChunk chunk, int randomTickSpeed) {
        if (runsOnly == null) {
            super.tickChunk(chunk, randomTickSpeed);
        }
    }

    @Override
    protected void tickTime() {
        if (runsOnly == null) {
            super.tickTime();
            return;
        }
        // the game's clock goes on (what is moved counts by it); the sky stands
        SandboxLevelData data = (SandboxLevelData) getLevelData();
        data.setGameTime(data.getGameTime() + 1);
    }
}
