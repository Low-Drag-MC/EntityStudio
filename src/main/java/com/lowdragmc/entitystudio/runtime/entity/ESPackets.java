package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * <b>Sending one of our payloads to one player</b>, and the one check that has to go with it.
 *
 * <h2>⚠️ Not every player's connection can carry our channels</h2>
 *
 * <p>{@code PacketDistributor.sendToPlayer} throws — {@code UnsupportedOperationException: Payload
 * entitystudio:… may not be sent to the client} — when the receiving connection never negotiated the
 * channel ({@code NetworkRegistry.checkPacket}). That is not a hypothetical: a
 * {@code GameTestHelper.makeMockServerPlayerInLevel} player has a connection that negotiated
 * <b>nothing</b>, and it is thrown <i>on the server thread inside a world tick</i>, so it does not
 * fail one send — it takes the server down.
 *
 * <p>It went unnoticed for as long as no mock player happened to start tracking a body with a prefab
 * on it. Three test files carry a note saying "a mock player cannot carry a prefab"; what they were
 * describing is this. The moment doc 32's tests left a few more animated pigs standing in a shared
 * level, a later batch's mock player tracked one and the whole run crashed.
 *
 * <p>So every send to a named player goes through here. A connection that cannot take the payload is
 * <b>skipped and said once</b> rather than silently dropped: for a fake player that is the right
 * answer, and for a real client that somehow lacks the channel it is a line in the log instead of a
 * mystery.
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
