package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.mixin.ChunkMapAccessor;
import com.lowdragmc.entitystudio.mixin.MinecraftServerAccessor;
import com.lowdragmc.entitystudio.mixin.ServerLevelEntitiesAccessor;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStepPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;

/**
 * Sandbox dimensions made and unmade at runtime (doc 63 §5.1), through NeoForge's {@code forgeGetWorldMap} /
 * {@code markWorldsDirty}. They are not in the world's settings, so nothing loads one again.
 *
 * <p>Server thread only, and never from inside the server's loop over its levels.
 */
@SuppressWarnings("deprecation")
public final class Sandboxes {

    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * A closing sandbox whose chunk system is still busy after this long is closed anyway. Real time: the work runs on
     * worker threads by the clock, and a server ticking faster than 20 a second (a GameTest server) would otherwise
     * close it mid-generation.
     */
    private static final long CLOSE_TIMEOUT_MS = 10_000;

    /**
     * How long per tick a closing sandbox's chunk system drains. Bounded, unlike {@code stopServer}'s drain: unloading
     * a chunk a generation task still holds puts itself straight back on the queue, and the task needs this very
     * thread to finish, so an unbounded drain spins for good and the game with it.
     */
    private static final long DRAIN_NANOS = 5_000_000L;

    private Sandboxes() {}

    public static SandboxLevel create(
            MinecraftServer server, SimulationStage stage, SimulationMode mode, ServerPlayer owner) {
        return create(server, stage, mode, SimulationStage.Options.NONE, owner);
    }

    /**
     * @throws IllegalArgumentException when the scene a {@link SimulationStage#SCENE_FILE} stage is made of cannot be
     *                                  read; nothing is made then
     */
    public static SandboxLevel create(
            MinecraftServer server,
            SimulationStage stage,
            SimulationMode mode,
            SimulationStage.Options options,
            ServerPlayer owner) {
        SimulationStage.Ground ground = stage.setUp(owner, mode, options);
        SandboxLevel level = create(server, ground.setup(), owner);
        ground.made().accept(level);
        return level;
    }

    public static SandboxLevel create(MinecraftServer server, SandboxSetup setup, ServerPlayer owner) {
        var accessor = (MinecraftServerAccessor) server;
        ServerLevel source = setup.source();
        if (source != null) {
            saveForCopy(source);
        }
        var data = new SandboxLevelData(
                server.getWorldData(), server.getWorldData().overworldData(), setup);
        var level = new SandboxLevel(
                server,
                accessor.entitystudio$executor(),
                accessor.entitystudio$storageSource(),
                data,
                freeKey(server, setup.purpose(), owner),
                owner.getUUID());
        if (source != null) {
            level.getWorldBorder().applySettings(source.getWorldBorder().createSettings());
        }
        if (setup.purpose() == SandboxPurpose.SIMULATION) {
            SimulationPause.opening(server);
        }
        server.forgeGetWorldMap().put(level.dimension(), level);
        server.markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
        return level;
    }

    /**
     * What is loaded of {@code source} written to its storage's queue, which a copy's reads see before it reaches the
     * disk: a copy reads the save, and what the player just saw is newer. Not {@code ServerLevel.save}: without a flush
     * a chunk is saved at most every ten seconds, and with one the server waits for the disk. Not at all while saving
     * is off ({@code /save-off}, a backup running): the copy then shows the level as it was last saved.
     */
    private static void saveForCopy(ServerLevel source) {
        if (source.noSave) {
            LOGGER.warn(
                    "Saving is off for {}: its simulation copy shows it as it was last saved",
                    source.dimension().location());
            return;
        }
        var chunks = (ChunkMapAccessor) source.getChunkSource().chunkMap;
        for (ChunkHolder holder : chunks.entitystudio$chunks()) {
            saveForCopy(chunks, holder);
        }
        // out of the map, waiting to be unloaded — and saved only then, which a busy server puts off
        for (ChunkHolder holder :
                List.copyOf(chunks.entitystudio$pendingUnloads().values())) {
            saveForCopy(chunks, holder);
        }
        ((ServerLevelEntitiesAccessor) source).entitystudio$entityManager().autoSave();
    }

    /**
     * A full chunk whatever is generating around it: generation holds every chunk near it (eleven chunks round a full
     * one) for as long as it runs, and only ever reads a full one through a wrapper that drops its writes — so
     * {@code isReadyForSaving}, which waits for that, would leave out most of what is near a player on the move. A
     * chunk still generating is written only when nothing is working on it, as its unload writes it.
     */
    private static void saveForCopy(ChunkMapAccessor chunks, ChunkHolder holder) {
        ChunkAccess chunk = holder.getLatestChunk();
        if (chunk instanceof ImposterProtoChunk imposter) {
            chunk = imposter.getWrapped();
        }
        if (chunk instanceof LevelChunk || (chunk instanceof ProtoChunk && holder.isReadyForSaving())) {
            chunks.entitystudio$save(chunk);
        }
    }

    /**
     * The owner's lowest free number. Reused rather than counted up: NeoForge keeps a tick-time entry per dimension key
     * for the server's life. A folder still on disk — a close that failed to delete it — is skipped, so a sandbox
     * never opens on an old one's chunks.
     */
    private static ResourceKey<Level> freeKey(MinecraftServer server, SandboxPurpose purpose, ServerPlayer owner) {
        String who = owner.getStringUUID().substring(0, 8);
        for (int n = 0; ; n++) {
            var key = ResourceKey.create(
                    Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, purpose.folder() + "/" + who + "_" + n));
            if (server.getLevel(key) == null && !Files.exists(folder(server, key))) {
                return key;
            }
        }
    }

    /** By its key — what a client, which has no {@link SandboxLevel}, knows a sandbox by. Of any purpose. */
    public static boolean isSandbox(ResourceKey<Level> key) {
        for (SandboxPurpose purpose : SandboxPurpose.values()) {
            if (is(key, purpose)) {
                return true;
            }
        }
        return false;
    }

    /** By its key, of one purpose. */
    public static boolean is(ResourceKey<Level> key, SandboxPurpose purpose) {
        return key.location().getNamespace().equals(EntityStudio.MODID)
                && key.location().getPath().startsWith(purpose.folder() + "/");
    }

    /**
     * Tells {@code player}'s client {@code level}'s tick state, as vanilla's {@code updateJoiningPlayer} tells it the
     * server's: a frozen sandbox has its own ({@link SandboxLevel#tickRateManager}), and the client goes by what it was
     * told last.
     */
    public static void sendTicks(ServerPlayer player, SandboxLevel level) {
        TickRateManager ticks = level.tickRateManager();
        player.connection.send(ClientboundTickingStatePacket.from(ticks));
        player.connection.send(ClientboundTickingStepPacket.from(ticks));
    }

    /**
     * After the server told every player its own tick state ({@code ServerTickRateManagerMixin}), anyone in a frozen
     * sandbox is told its level's again. Otherwise their client runs a level that stands still: after the Resume as a
     * simulation stops back into a scene's edit level, a Frame Skip, or anyone's {@code /tick}.
     */
    public static void resendFrozenTicks(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() instanceof SandboxLevel sandbox
                    && sandbox.purpose().frozen()) {
                sendTicks(player, sandbox);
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
        if (level.purpose() == SandboxPurpose.SIMULATION
                && all(level.getServer()).stream()
                        .filter(sandbox -> sandbox.purpose() == SandboxPurpose.SIMULATION)
                        .allMatch(SandboxLevel::isClosing)) {
            SimulationPause.over(level.getServer());
        }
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
            // as stopServer does: the level's own tick leaves stale tickets while the world is frozen (/tick freeze, a
            // state tree breakpoint), and the sandbox would wait out the timeout
            long until = Util.getNanos() + DRAIN_NANOS;
            sandbox.getChunkSource().tick(() -> Util.getNanos() < until, false);
            boolean idle = !sandbox.getChunkSource().chunkMap.hasWork();
            if ((idle || Util.getMillis() - sandbox.closingSince() > CLOSE_TIMEOUT_MS)
                    && !readThrough(server, sandbox)) {
                finish(server, sandbox);
            }
        }
    }

    /**
     * Whether another open sandbox is a copy of this one (a scene's simulation, of its edit level). Its chunks read
     * through to this one's save, even as they unload ({@code isExistingChunkFull}), and a read from a closed save
     * never returns, joining the server thread on it for good. So this one closes after it.
     */
    private static boolean readThrough(MinecraftServer server, SandboxLevel sandbox) {
        for (SandboxLevel other : all(server)) {
            if (other != sandbox && other.source() == sandbox) {
                return true;
            }
        }
        return false;
    }

    private static void finish(MinecraftServer server, SandboxLevel sandbox) {
        // before the unload is told, as stopServer does: it loads the entity chunks still to come, and what is in them
        // enters the level
        try {
            ((ServerLevelEntitiesAccessor) (ServerLevel) sandbox)
                    .entitystudio$entityManager()
                    .saveAll();
        } catch (RuntimeException e) {
            closingFailed(sandbox, e);
        }
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(sandbox));
        server.forgeGetWorldMap().remove(sandbox.dimension());
        server.markWorldsDirty();
        try {
            sandbox.close();
        } catch (IOException | RuntimeException e) {
            closingFailed(sandbox, e);
        }
        // one closed on its timeout runs chunk tasks as it closes: an entity they load makes it a runtime again
        ESLevelRuntime.unload(sandbox);
        delete(folder(server, sandbox.dimension()));
    }

    private static void closingFailed(SandboxLevel sandbox, Exception e) {
        LOGGER.error("Closing simulation sandbox {} failed", sandbox.dimension().location(), e);
    }

    static void deleteFolders(MinecraftServer server) {
        for (SandboxPurpose purpose : SandboxPurpose.values()) {
            delete(folder(
                    server,
                    ResourceKey.create(
                            Registries.DIMENSION,
                            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, purpose.folder()))));
        }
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
