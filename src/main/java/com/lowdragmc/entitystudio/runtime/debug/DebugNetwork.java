package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>The server half of the debugger</b>: who is watching which components, and the slow tick that
 * answers them — a {@link DebugReadings} of each watched component, every {@link ComponentReading}
 * that applies to it in it.
 *
 * <h2>⚠️⚠️ Gated, because a reading is information</h2>
 *
 * <p>This channel hands a player the <b>authority's</b> view of another body — its cooldowns, what it
 * is about to do, every tag it is carrying, what its mover was asked. That is a diagnostic in a
 * single-player editor and an advantage on a server, so the subscription is refused unless the asker
 * could have cheated their way to the same information anyway: a singleplayer host, or an operator.
 * Unreal gates its Gameplay Debugger the same way and for the same reason.
 *
 * <h2>Why a tick and not a request per frame</h2>
 *
 * <p>A reading walks every attribute, every aggregator term, every effect, both tag layers and a
 * mover's whole state. At frame rate that is real work on the server thread for a window no one can
 * read that fast. {@value #PERIOD_TICKS} ticks is five readings a second, which is faster than an eye
 * and cheap enough to forget about — and only of the components somebody has open.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DebugNetwork {

    /** Four ticks — five readings a second, which is faster than anybody reads a number. */
    public static final int PERIOD_TICKS = 4;

    /** Who is watching what. Empty almost always; this costs nothing when nobody is debugging. */
    private static final Map<UUID, List<ComponentAddress>> WATCHERS = new LinkedHashMap<>();
    /** Who has been told in chat that they may not debug here, so they are told once. */
    private static final java.util.Set<UUID> TOLD = new java.util.HashSet<>();

    private DebugNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(DebugPayloads.Watch.TYPE,
                DebugPayloads.Watch.STREAM_CODEC, DebugNetwork::watch);
        registrar.playToClient(DebugPayloads.Readings.TYPE,
                DebugPayloads.Readings.STREAM_CODEC, DebugReceiver::receive);
    }

    private static void watch(DebugPayloads.Watch payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer asker)) {
            return;
        }
        if (payload.components().isEmpty()) {
            WATCHERS.remove(asker.getUUID());
            return;
        }
        if (!mayDebug(asker)) {
            // ⚠️ Said to them, not swallowed: somebody who opened the debugger and got an empty
            // window deserves to know it was refused rather than broken. The panels are told every time
            // (they would otherwise wait for ever); the chat once a session — the subscription changes
            // whenever F3+E's crosshair moves, and a line per change is spam.
            if (TOLD.add(asker.getUUID())) {
                asker.sendSystemMessage(Component.literal(
                        "[es] the debugger needs a singleplayer world or operator permission"));
            }
            ESPackets.sendTo(asker, DebugPayloads.Readings.refusal());
            WATCHERS.remove(asker.getUUID());
            return;
        }
        WATCHERS.put(asker.getUUID(), List.copyOf(payload.components()));
    }

    /**
     * Whether this player may be told the authority's view of other bodies.
     *
     * <p>Singleplayer — including a world opened to LAN by its own host — or an operator. The same bar
     * the game already uses for commands that would reveal as much.
     */
    private static boolean mayDebug(ServerPlayer player) {
        var server = player.getServer();
        if (server == null) {
            return false;
        }
        return server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (WATCHERS.isEmpty() || event.getServer().getTickCount() % PERIOD_TICKS != 0) {
            return;
        }
        List<UUID> gone = null;
        for (Map.Entry<UUID, List<ComponentAddress>> entry : WATCHERS.entrySet()) {
            ServerPlayer asker = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (asker == null || !mayDebug(asker)) {
                (gone == null ? gone = new ArrayList<>() : gone).add(entry.getKey());
                continue;
            }
            ESPackets.sendTo(asker, new DebugPayloads.Readings(read(asker.level(), entry.getValue()), false));
        }
        if (gone != null) {
            gone.forEach(WATCHERS::remove);
        }
    }

    /**
     * Reads every component one player watches, in the level given — which the tick makes the
     * asker's <b>own</b>. An entity id is a number a client can make up, and "read me entity 412 in
     * the nether" is not a question this answers — it answers "not found".
     */
    public static List<DebugReadings> read(Level level, List<ComponentAddress> watched) {
        List<DebugReadings> readings = new ArrayList<>(watched.size());
        for (ComponentAddress address : watched) {
            ESComponent component = address.resolve(level);
            readings.add(component == null
                    ? DebugReadings.notFound(address)
                    : ComponentReadings.collect(address, component));
        }
        return readings;
    }

    /** ⚠️ A player who logs out stops being a watcher, or the map grows for the server's lifetime. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity().getUUID());
    }

    public static void forget(UUID player) {
        WATCHERS.remove(player);
        TOLD.remove(player);
    }

    /** For a test: how many players are subscribed right now. */
    public static int watcherCount() {
        return WATCHERS.size();
    }

    /** For a test: what one player is subscribed to. */
    public static List<ComponentAddress> watchedBy(UUID player) {
        return WATCHERS.getOrDefault(player, List.of());
    }

    /** For a test, and for a server shutting a world down. */
    public static void clearForTests() {
        WATCHERS.clear();
        TOLD.clear();
    }
}
