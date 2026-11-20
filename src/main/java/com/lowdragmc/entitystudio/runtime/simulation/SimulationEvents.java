package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Keeps a simulation inside its sandbox and the sandboxes inside the server's life (doc 63 §5.1–§5.2). */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SimulationEvents {

    private SimulationEvents() {}

    @SubscribeEvent
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        SimulationSnapshot snapshot = Simulations.snapshot(player);
        if (snapshot != null
                && player.server.getLevel(snapshot.sandbox()) instanceof SandboxLevel sandbox
                && !sandbox.isClosing()) {
            event.setDimensionTransition(new DimensionTransition(
                    sandbox,
                    Simulations.respawnPoint(sandbox),
                    Vec3.ZERO,
                    sandbox.startYaw(),
                    0f,
                    DimensionTransition.DO_NOTHING));
        }
    }

    /** {@code /execute in … tp}, pearls. Portals are stopped earlier ({@code EntityPortalMixin}). */
    @SubscribeEvent
    public static void onTravel(EntityTravelToDimensionEvent event) {
        Entity entity = event.getEntity();
        if (PlayerTrips.isMoving(entity)) {
            return;
        }
        var server = entity.getServer();
        boolean into = server != null && server.getLevel(event.getDimension()) instanceof SandboxLevel;
        if (into || entity.level() instanceof SandboxLevel) {
            event.setCanceled(true);
        }
    }

    /** Fired before the player's save is written ({@code PlayerList.remove}), so what is saved is them put back. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Simulations.leave(player);
        }
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Simulations.recover(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        Sandboxes.tick(event.getServer());
        pairWithSentChunks();
    }

    /** Players sent chunks of a sandbox this tick: what stands in them goes to them by its end. */
    private static final Set<ServerPlayer> SENT_CHUNKS = new HashSet<>();

    /**
     * A chunk of a sandbox sent to a player (doc 65 §10.21). 1.21.1 sends a player an entity as it is added, as it crosses
     * a section, or as the player's client says where it is — never as its chunk reaches the client — and a client
     * standing still says so once a second. So, come into a sandbox and standing there, the editor's camera doing the
     * looking, what is around turned up as much as a second after the ground under it. Paired at the end of the tick its
     * chunk went, as each move the client sends pairs it ({@code ChunkMap.move}). A world of the game's own left as
     * vanilla has it, where a player is moving most of the time.
     */
    @SubscribeEvent
    public static void onChunkSent(ChunkWatchEvent.Sent event) {
        if (event.getLevel() instanceof SandboxLevel) {
            SENT_CHUNKS.add(event.getPlayer());
        }
    }

    private static void pairWithSentChunks() {
        for (ServerPlayer player : SENT_CHUNKS) {
            if (player.serverLevel() instanceof SandboxLevel level) {
                level.getChunkSource().move(player);
            }
        }
        SENT_CHUNKS.clear();
    }

    /** What a crash left: nothing loads those folders again, they only take room. */
    @SubscribeEvent
    public static void onAboutToStart(ServerAboutToStartEvent event) {
        Sandboxes.deleteFolders(event.getServer());
    }

    /** The server closed the sandboxes with its other levels. */
    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        SENT_CHUNKS.clear();
        Sandboxes.deleteFolders(event.getServer());
    }
}
