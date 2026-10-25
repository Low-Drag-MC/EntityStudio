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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>The server half of the debugger</b>: who is watching which components, and the slow tick that
 * answers them — a {@link ComponentReport} of each watched component, every {@link ComponentReading}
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

    /**
     * Who is watching what. Empty almost always; this costs nothing when nobody is debugging. Concurrent so a
     * test on the client thread of a singleplayer world may ask it while the server thread ticks.
     */
    private static final Map<UUID, List<ComponentAddress>> WATCHERS = new ConcurrentHashMap<>();
    /** Who has been told in chat that they may not debug here, so they are told once. */
    private static final Set<UUID> TOLD = new HashSet<>();

    private DebugNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(DebugPayloads.Watch.TYPE,
                DebugPayloads.Watch.STREAM_CODEC, DebugNetwork::watch);
        registrar.playToClient(DebugPayloads.Readings.TYPE,
                DebugPayloads.Readings.STREAM_CODEC, DebugReceiver::receive);
        registrar.playToServer(DebugPayloads.Command.TYPE,
                DebugPayloads.Command.STREAM_CODEC, DebugNetwork::command);
    }

    /**
     * A debugger's command, run on the server thread for a player who may debug — refused, as a subscription is, for one
     * who may not ({@link ComponentCommand}).
     */
    private static void command(DebugPayloads.Command payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer asker)) {
                return;
            }
            if (!mayDebug(asker)) {
                ESPackets.sendTo(asker, refuse(asker));
                return;
            }
            ComponentCommand<?, ?> command = ComponentCommands.byId(payload.command());
            if (command == null) {
                return;
            }
            if (!mayRun(asker, command)) {
                asker.sendSystemMessage(Component.literal("[es] this debugger control needs operator level "
                        + command.permission() + " — the level of the game's own command that does as much"));
                return;
            }
            ComponentCommands.run(asker, payload.address(), command, payload.args());
        });
    }

    /** ⚠️ Past the debugger's own bar, the level the vanilla command doing as much needs — a breakpoint freezes the world. */
    private static boolean mayRun(ServerPlayer asker, ComponentCommand<?, ?> command) {
        var server = asker.getServer();
        return server != null && (server.isSingleplayerOwner(asker.getGameProfile())
                || asker.hasPermissions(command.permission()));
    }

    private static void watch(DebugPayloads.Watch payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer asker) {
            DebugPayloads.Readings refusal = subscribe(asker, payload.components());
            if (refusal != null) {
                ESPackets.sendTo(asker, refusal);
            }
        }
    }

    /**
     * Takes a player's subscription — the whole of it, replacing the last; empty ends it.
     *
     * @return the refusal to send them, or null when it was taken
     */
    @Nullable
    public static DebugPayloads.Readings subscribe(ServerPlayer asker, List<ComponentAddress> components) {
        if (components.isEmpty()) {
            WATCHERS.remove(asker.getUUID());
            return null;
        }
        if (!mayDebug(asker)) {
            WATCHERS.remove(asker.getUUID());
            return refuse(asker);
        }
        WATCHERS.put(asker.getUUID(), List.copyOf(components));
        return null;
    }

    /**
     * ⚠️ Said to them, not swallowed: somebody who opened the debugger and got an empty window deserves to
     * know it was refused rather than broken. The panels are told every time (they would otherwise wait for
     * ever — or, refused mid-session, go on showing the last numbers as live); the chat once a session — the
     * subscription changes whenever F3+E's crosshair moves, and a line per change is spam.
     */
    private static DebugPayloads.Readings refuse(ServerPlayer asker) {
        if (TOLD.add(asker.getUUID())) {
            asker.sendSystemMessage(Component.literal(
                    "[es] the debugger needs a singleplayer world or operator permission"));
        }
        return DebugPayloads.Readings.refusal();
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
            DebugPayloads.Readings answer = asker == null ? null : answer(asker, entry.getValue());
            if (answer == null || answer.refused()) {
                (gone == null ? gone = new ArrayList<>() : gone).add(entry.getKey());
            }
            if (answer != null) {
                ESPackets.sendTo(asker, answer);
            }
        }
        if (gone != null) {
            gone.forEach(WATCHERS::remove);
        }
    }

    /**
     * What one watcher is sent this round: what they watch, read — or, when they may no longer debug (an
     * operator {@code /deop}ed mid-session), a refusal, which also ends the subscription.
     */
    public static DebugPayloads.Readings answer(ServerPlayer asker, List<ComponentAddress> watched) {
        return mayDebug(asker) ? new DebugPayloads.Readings(read(asker.level(), watched), false) : refuse(asker);
    }

    /**
     * Reads every component one player watches, in the level given — which the tick makes the
     * asker's <b>own</b>. An entity id is a number a client can make up, and "read me entity 412 in
     * the nether" is not a question this answers — it answers "not found".
     */
    public static List<ComponentReport> read(Level level, List<ComponentAddress> watched) {
        List<ComponentReport> readings = new ArrayList<>(watched.size());
        for (ComponentAddress address : watched) {
            ESComponent component = address.resolve(level);
            readings.add(component == null
                    ? ComponentReport.notFound(address)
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

    /** For a test: how many players are subscribed right now. Server thread. */
    public static int watcherCount() {
        return WATCHERS.size();
    }

    /** For a test: what one player is subscribed to. Server thread. */
    public static List<ComponentAddress> watchedBy(UUID player) {
        return WATCHERS.getOrDefault(player, List.of());
    }
}
