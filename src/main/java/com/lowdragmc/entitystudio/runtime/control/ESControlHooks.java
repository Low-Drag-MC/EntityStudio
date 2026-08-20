package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacket;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import com.lowdragmc.lowdraglib2.syncdata.rpc.RPCSender;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Where possession meets the server's clock and the network.
 *
 * <p>Separate from {@link ESPossession} so that class stays a table with rules and can be driven
 * straight from a test, with no server, no player and no packet — which is the only way the rules
 * get tested at all, since a {@code GameTestServer} has no players in it.
 *
 * <p>Note what is <i>not</i> here: there is no {@code EntityTickEvent.Pre} hook feeding the driver's
 * requests in. A driven entity's mover is run by {@link ESPossession#driveTick} from the entity's own
 * tick, because how many times it runs is part of the answer and only the entity knows when its
 * ordinary tick would have been.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESControlHooks {

    /**
     * The one message possession sends, client to server, once per tick while driving.
     *
     * <p>An LDLib2 {@code @RPCPacket} rather than a {@code CustomPacketPayload} of our own: this mod
     * has shipped zero packets so far and the alternative is a payload class, a stream codec, a
     * registrar listener and a network version string, for five floats. The id is namespaced because
     * LDLib2's RPC registry is one flat map shared by every mod that uses it, and a collision throws
     * at startup.
     *
     * <p>Everything here arrived over the network from a client that may be lying. The entity id is
     * checked against what the server believes that player is driving, and the numbers are clamped
     * — both inside {@link ESPossession}, so there is exactly one place that trusts nothing.
     */
    @RPCPacket("entitystudio:possession_input")
    public static void onPossessionInput(RPCSender sender, int entityId, CompoundTag payload) {
        ServerPlayer driver = sender.asPlayer();
        if (driver == null) {
            return;   // a server-sent copy of a client-to-server message; nothing to do with it
        }
        ESPossession.request(driver, entityId, MoveBatch.read(payload));
    }

    /** The channel a correction goes back on. Spelled once; the client installs the handler below. */
    public static final String CORRECTION_CHANNEL = "entitystudio:possession_correction";

    /**
     * Where a correction lands on the client.
     *
     * <p>An installed handler rather than a method on the client class, because LDLib2 finds
     * {@code @RPCPacket} methods by scanning for static methods and that scan runs on a dedicated
     * server too — a client-only class holding one would be loaded where its imports do not exist.
     * So the endpoint lives here, in common code, and the client hands it somewhere to go.
     */
    @Nullable
    private static volatile java.util.function.Consumer<CompoundTag> correctionHandler;

    public static void onCorrectionReceived(
            @Nullable java.util.function.Consumer<CompoundTag> handler) {
        correctionHandler = handler;
    }

    /**
     * "At the end of move N you were here" — server to the one client driving.
     *
     * <p><b>Downstream only, and it has to say so.</b> The reasoning this guard replaces was that
     * {@code correctionHandler} is only installed on a client, so a client sending the message
     * upstream would be talking to a null. That is true on a dedicated server and false on every
     * integrated one: a single-player world opened to LAN runs the host's client and the server in
     * one JVM, so the field a joined client's upstream message reaches is the <i>host's own</i>
     * handler. The payload is applied before anything checks whether the move it names is real
     * ({@code MoveCorrection.into} sets the position first), so a forged one teleports the host's
     * camera and injects an arbitrary mode and velocity into its prediction — unauthenticated,
     * repeatable, and silent.
     *
     * <p>{@code sender.asPlayer()} is non-null exactly when the message came <i>from</i> a client,
     * which is the case that must never be honoured. It is the same check
     * {@link #onPossessionInput} already makes in the mirror direction.
     */
    @RPCPacket("entitystudio:possession_correction")
    public static void onPossessionCorrection(RPCSender sender, CompoundTag payload) {
        if (sender.asPlayer() != null) {
            return;   // a client sent this upstream; only a server may correct anybody
        }
        var handler = correctionHandler;
        if (handler != null) {
            handler.accept(payload);
        }
    }

    /**
     * Compares the two ends after the entity has moved, and corrects the client if they disagree.
     *
     * <p><b>Post</b>, and it has to be: the comparison is between where the server ended up and where
     * the client said it would, and the first of those does not exist until the entity has simulated.
     */
    @SubscribeEvent
    public static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (ESPossession.idle() || entity.level().isClientSide) {
            return;
        }
        ServerPlayer driver = ESPossession.driverOf(entity);
        if (driver == null) {
            return;
        }
        MoveCorrection correction = ESPossession.checkForCorrection(driver, entity);
        if (correction != null) {
            RPCPacketDistributor.rpcToPlayer(driver, CORRECTION_CHANNEL, correction.write());
        }
    }

    /** Something that left the world cannot be driven, whatever the reason it left. */
    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!ESPossession.idle() && !event.getLevel().isClientSide) {
            ESPossession.onDrivenGone(event.getEntity());
        }
    }

    /** A driver who logged out has released whatever they were driving. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer driver) {
            ESPossession.onDriverGone(driver);
        }
    }

    /**
     * Death ends a possession, and it is not covered by anything else.
     *
     * <p>Respawning is not a logout: {@code PlayerList.respawn} does not fire
     * {@code PlayerLoggedOutEvent}, and the entity that leaves the level is the <i>player</i>, which
     * {@code onDrivenGone} correctly ignores. Meanwhile the client half does end — the attachment is
     * not copied on death and the new {@code LocalPlayer} takes its camera back — so without this
     * the server would be left driving an entity from a frozen intent that nothing will ever
     * update. The table is keyed by UUID, which survives, so it would never even look stale.
     */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer previous) {
            ESPossession.onDriverGone(previous);
        }
    }

    /**
     * A driver who changed dimension can no longer reach what they were driving.
     *
     * <p>Every lookup here goes through the driver's level, so a cross-dimension possession cannot
     * be resolved, released, or stopped — {@code /es release} would report success and leave the
     * body exactly as it was.
     */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer driver) {
            ESPossession.onDriverGone(driver);
        }
    }

    /**
     * The table is static, and a single JVM runs many servers over its life — an integrated server
     * per world load, and every test. Left standing, one world's possessions would be visible in the
     * next.
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ESPossession.clear();
    }

    private ESControlHooks() {
    }
}
