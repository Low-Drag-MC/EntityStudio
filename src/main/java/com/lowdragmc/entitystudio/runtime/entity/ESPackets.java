package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Sends one of our payloads to one player, with the check that has to go with it: not every connection can carry our
 * channels.
 *
 * <p>{@code PacketDistributor.sendToPlayer} throws ({@code UnsupportedOperationException: Payload entitystudio:… may
 * not be sent to the client}) when the connection never negotiated the channel. A
 * {@code GameTestHelper.makeMockServerPlayerInLevel} player negotiated nothing, and the throw happens on the server
 * thread inside a world tick, taking the server down rather than failing one send (a mock player tracking an animated
 * body left in a shared test level once crashed a whole run).
 *
 * <p>So every send to a named player goes through here, and a connection that cannot take the payload is skipped and
 * warned about once: right for a fake player, and a log line rather than a mystery for a real client.
 */
public final class ESPackets {

    private ESPackets() {}

    /** @return whether it was sent */
    public static boolean sendTo(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection.hasChannel(payload.type())) {
            PacketDistributor.sendToPlayer(player, payload);
            return true;
        }
        WarnOnce.warn(
                "no-channel-" + payload.type().id(),
                "[es] {} cannot take '{}' — its connection negotiated no such channel, so nothing "
                        + "was sent. A test's mock player is the ordinary reason; a real client is not.",
                player.getName().getString(),
                payload.type().id());
        return false;
    }
}
