package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.mixin.MinecraftServerAccessor;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Sandbox dimensions made and unmade at runtime (doc 63 §5.1), through NeoForge's {@code forgeGetWorldMap} /
 * {@code markWorldsDirty}. They are not in the world's settings, so nothing loads one again.
 *
 * <p>⚠️ Server thread only, and never from inside the server's loop over its levels.
 */
@SuppressWarnings("deprecation")
public final class Sandboxes {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FOLDER = "sim";
    /**
     * A closing sandbox whose chunk system is still busy after this long is closed anyway. Real time: the work runs on
     * worker threads by the clock, and a server ticking faster than 20 a second (a GameTest server) would otherwise
     * close it mid-generation.
     */
    private static final long CLOSE_TIMEOUT_MS = 10_000;

    private Sandboxes() {
    }

    public static SandboxLevel create(MinecraftServer server, SimulationStage stage, ServerPlayer owner) {
        var accessor = (MinecraftServerAccessor) server;
        var dimensionType = server.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
        var data = new SandboxLevelData(server.getWorldData(), server.getWorldData().overworldData(), stage,
                stage.dayTime(server));
        var level = new SandboxLevel(server, accessor.entitystudio$executor(), accessor.entitystudio$storageSource(),
                data, freeKey(server, owner), new LevelStem(dimensionType, stage.generator(server)), owner.getUUID());
        server.forgeGetWorldMap().put(level.dimension(), level);
        server.markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
        return level;
    }

    /**
     * The owner's lowest free number. ⚠️ Reused rather than counted up: NeoForge keeps a tick-time entry per dimension
     * key for the server's life. A folder still on disk — a close that failed to delete it — is skipped, so a sandbox
     * never opens on an old one's chunks.
     */
    private static ResourceKey<Level> freeKey(MinecraftServer server, ServerPlayer owner) {
        String who = owner.getStringUUID().substring(0, 8);
        for (int n = 0; ; n++) {
            var key = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, FOLDER + "/" + who + "_" + n));
            if (server.getLevel(key) == null && !Files.exists(folder(server, key))) {
                return key;
            }
        }
    }

    /** Closing ones included. */
    public static List<SandboxLevel> all(MinecraftServer server) {
        var out = new ArrayList<SandboxLevel>();
        for (ServerLevel level : server.getAllLevels()) {
            if (level instanceof SandboxLevel sandbox) {
                out.add(sandbox);
            }
        }
        return out;
    }

    /**
     * Unloaded by {@link #tick} once nobody is in it and its chunk system is idle, drained the way {@code stopServer}
     * drains a level before closing it.
     */
    public static void close(SandboxLevel level) {
        level.markClosing(Util.getMillis());
    }

    static void tick(MinecraftServer server) {
        for (SandboxLevel sandbox : all(server)) {
            if (!sandbox.isClosing()) {
                continue;
            }
            if (!sandbox.players().isEmpty()) {
                Simulations.evict(sandbox);
                continue;
            }
            sandbox.getChunkSource().removeTicketsOnClosing();
            // ⚠️ as stopServer does: the level's own tick leaves stale tickets while the world is frozen (/tick freeze,
            // a state tree breakpoint), and the sandbox would wait out the timeout
            sandbox.getChunkSource().tick(() -> true, false);
            boolean idle = !sandbox.getChunkSource().chunkMap.hasWork();
            if (idle || Util.getMillis() - sandbox.closingSince() > CLOSE_TIMEOUT_MS) {
                finish(server, sandbox);
            }
        }
    }

    private static void finish(MinecraftServer server, SandboxLevel sandbox) {
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(sandbox));
        server.forgeGetWorldMap().remove(sandbox.dimension());
        server.markWorldsDirty();
        try {
            sandbox.close();
        } catch (IOException e) {
            LOGGER.error("Closing simulation sandbox {} failed", sandbox.dimension().location(), e);
        }
        delete(folder(server, sandbox.dimension()));
    }

    static void deleteFolders(MinecraftServer server) {
        delete(folder(server, ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, FOLDER))));
    }

    static Path folder(MinecraftServer server, ResourceKey<Level> key) {
        return ((MinecraftServerAccessor) server).entitystudio$storageSource().getDimensionPath(key);
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) {
            return;
        }
        try {
            FileUtils.deleteDirectory(folder.toFile());
        } catch (IOException e) {
            LOGGER.warn("Could not delete simulation sandbox folder {}", folder, e);
        }
    }
}
