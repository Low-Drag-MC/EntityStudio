package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>The server half of the debugger</b>: who is watching what, and the slow tick that answers them
 * — a {@link DebugReading} of each watched body, every registered {@link DebugCategory} in it.
 *
 * <h2>⚠️⚠️ Gated, because a reading is information</h2>
 *
 * <p>This channel hands a player the <b>authority's</b> view of another body — its cooldowns, what
 * it is about to do, every tag it is carrying, what its mover was asked. That is a diagnostic in a
 * single-player editor and an advantage on a server, so the subscription is refused unless the asker
 * could have cheated their way to the same information anyway: a singleplayer host, or an operator.
 * Unreal gates its Gameplay Debugger the same way and for the same reason.
 *
 * <h2>Why a tick and not a request per frame</h2>
 *
 * <p>A reading walks every attribute, every aggregator term, every effect, both tag layers and a
 * mover's whole state. At frame rate, against a handful of watched entities, that is real work on the
 * server thread for a window that no one can read that fast. {@value #PERIOD_TICKS} ticks is five
 * readings a second, which is faster than an eye and cheap enough to forget about.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DebugNetwork {

    /** Four ticks — five readings a second, which is faster than anybody reads a number. */
    public static final int PERIOD_TICKS = 4;

    /** Who is watching what. Empty almost always; this costs nothing when nobody is debugging. */
    private static final Map<UUID, List<Integer>> WATCHERS = new LinkedHashMap<>();

    private DebugNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(DebugPayloads.Watch.TYPE,
                DebugPayloads.Watch.STREAM_CODEC, DebugNetwork::watch);
        registrar.playToClient(DebugPayloads.Reading.TYPE,
                DebugPayloads.Reading.STREAM_CODEC, DebugReceiver::receive);
    }

    private static void watch(DebugPayloads.Watch payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer asker)) {
            return;
        }
        if (payload.entityIds().isEmpty()) {
            WATCHERS.remove(asker.getUUID());
            return;
        }
        if (!mayDebug(asker)) {
            // ⚠️ Said to them, not swallowed: somebody who opened the debugger and got an empty
            // window deserves to know it was refused rather than broken.
            asker.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "[es] the debugger needs a singleplayer world or operator permission"));
            WATCHERS.remove(asker.getUUID());
            return;
        }
        WATCHERS.put(asker.getUUID(), List.copyOf(payload.entityIds()));
    }

    /**
     * Whether this player may be told the authority's view of other bodies.
     *
     * <p>Singleplayer — including a world opened to LAN by its own host — or an operator. The same
     * bar the game already uses for commands that would reveal as much.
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
        for (Map.Entry<UUID, List<Integer>> entry : WATCHERS.entrySet()) {
            ServerPlayer asker = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (asker == null || !mayDebug(asker)) {
                (gone == null ? gone = new ArrayList<>() : gone).add(entry.getKey());
                continue;
            }
            for (int id : entry.getValue()) {
                send(asker, id);
            }
        }
        if (gone != null) {
            gone.forEach(WATCHERS::remove);
        }
    }

    /**
     * ⚠️ A reading is only taken of something in the asker's <b>own level</b>. An entity id is a
     * number a client can make up, and "read me entity 412 in the nether" is not a question this
     * answers.
     */
    private static void send(ServerPlayer asker, int entityId) {
        if (!(asker.level() instanceof ServerLevel level)) {
            return;
        }
        Entity target = level.getEntity(entityId);
        if (target == null) {
            return;
        }
        ESPackets.sendTo(asker, new DebugPayloads.Reading(DebugCategories.collect(target)));
    }

    /** ⚠️ A player who logs out stops being a watcher, or the map grows for the server's lifetime. */
    @SubscribeEvent
    public static void onLoggedOut(
            net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity().getUUID());
    }

    public static void forget(UUID player) {
        WATCHERS.remove(player);
    }

    /** For a test: how many players are subscribed right now. */
    public static int watcherCount() {
        return WATCHERS.size();
    }

    /** For a test, and for a server shutting a world down. */
    public static void clearForTests() {
        WATCHERS.clear();
    }
}
