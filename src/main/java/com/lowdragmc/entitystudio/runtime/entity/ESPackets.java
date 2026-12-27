package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Sends one of our payloads to one player, with the check that has to go with it: not every connection can carry our
 * channels.
 *
 * <p>{@code PacketDistributor.sendToPlayer} throws ({@code UnsupportedOperationException: Payload es:… may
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
        if (carries(player, payload)) {
            PacketDistributor.sendToPlayer(player, payload);
            return true;
        }
        return false;
    }

    /**
     * {@code first}, when there is one, and {@code payloads} as one packet: the client takes all of it in between two
     * frames. Null for nothing to send.
     */
    @Nullable
    public static Packet<?> together(
            ServerPlayer player, @Nullable Packet<?> first, List<? extends CustomPacketPayload> payloads) {
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        for (CustomPacketPayload payload : payloads) {
            if (carries(player, payload)) {
                packets.add(new ClientboundCustomPayloadPacket(payload));
            }
        }
        if (packets.isEmpty()) {
            return first;
        }
        if (first != null) {
            @SuppressWarnings("unchecked") // what a server sends one who plays
            Packet<? super ClientGamePacketListener> sent = (Packet<? super ClientGamePacketListener>) first;
            packets.addFirst(sent);
        }
        return packets.size() == 1 ? packets.getFirst() : new ClientboundBundlePacket(packets);
    }

    private static boolean carries(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection.hasChannel(payload.type())) {
            return true;
        }
        WarnOnce.warn(
                "no-channel-" + payload.type().id(),
                "{} cannot take '{}' — its connection negotiated no such channel, so nothing "
                        + "was sent. A test's mock player is the ordinary reason; a real client is not.",
                player.getName().getString(),
                payload.type().id());
        return false;
    }
}
