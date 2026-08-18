package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacket;
import com.lowdragmc.lowdraglib2.syncdata.rpc.RPCSender;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Where possession meets the server's clock and the network.
 *
 * <p>Separate from {@link ESPossession} so that class stays a table with rules and can be driven
 * straight from a test, with no server, no player and no packet — which is the only way the rules
 * get tested at all, since a {@code GameTestServer} has no players in it.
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
    public static void onPossessionInput(RPCSender sender, int entityId, float forward, float strafe,
                                         float yaw, float pitch, int flags) {
        ServerPlayer driver = sender.asPlayer();
        if (driver == null) {
            return;   // a server-sent copy of a client-to-server message; nothing to do with it
        }
        ESPossession.request(driver, entityId,
                new PossessionIntent(forward, strafe, yaw, pitch, flags));
    }

    /**
     * Pushes the driver's latest request in before the entity simulates.
     *
     * <p><b>Pre</b>, not Post: {@code StudioEntity.tick} consumes the intent it has in the same
     * method that runs the solver, so anything delivered afterwards would sit for a tick and arrive
     * one behind — a constant 50 ms of input lag with nothing to point at.
     */
    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Pre event) {
        if (ESPossession.idle()) {
            return;   // nobody is driving anything; this fires for every entity in the world
        }
        if (!event.getEntity().level().isClientSide) {
            ESPossession.driveBeforeTick(event.getEntity());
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
