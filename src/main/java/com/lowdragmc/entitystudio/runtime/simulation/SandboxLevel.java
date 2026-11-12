package com.lowdragmc.entitystudio.runtime.simulation;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A dimension that exists for one simulation and is thrown away after it (doc 63 §5.1) — Unreal's
 * {@code CreatePIEWorldByDuplication}. A real level on the real server, so everything in it runs, syncs and debugs as
 * anywhere else.
 */
public final class SandboxLevel extends ServerLevel {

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

    public SimulationStage stage() {
        return setup().stage();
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
