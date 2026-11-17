package com.lowdragmc.entitystudio.runtime.simulation;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.TickRateManager;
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
 * anywhere else. Or a scene's edit level (doc 65 §10.3), where nothing runs ({@link SandboxPurpose#frozen}).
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
     * A frozen level's own: the game asks the level a thing is in whether it runs, so this freezes this level and no
     * other — the server's ({@code /tick freeze}) is everyone's. Made on first use, which may be during construction.
     */
    @Nullable
    private TickRateManager ownTicks;

    @Nullable
    private BlockChanges blockChanges;

    private boolean finishingGeneration;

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
            // what runsNormally reads is worked out by a tick, and nothing ticks this one: frozen with no tick to step,
            // one is all it ever needs
            ownTicks.tick();
        }
        return ownTicks;
    }

    /** {@code listener} told of every block about to change from now on; null to stop. */
    public void listenToBlockChanges(@Nullable BlockChanges listener) {
        this.blockChanges = listener;
    }

    /**
     * A block of {@code chunk} about to become {@code state}, from {@code LevelChunk.setBlockState} — where every change
     * to a loaded chunk's blocks goes, a building mod's that skips {@code Level.setBlock} included. Not while the chunk
     * finishes its generation: that is the level being made, not edited.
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

    @Override
    public boolean isFlat() {
        return setup().flat();
    }
}
