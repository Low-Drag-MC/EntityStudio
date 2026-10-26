package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Hands every client which teams let their members hurt each other ({@link Teams#setFriendlyFire}) — as it changes, and
 * as a player joins — so that a client's own sweep, its sparks, strikes the teammates the server strikes, and a graph
 * asking on the client answers as the server does (doc 52 §4.19.20). A team's members travel with the bodies
 * ({@code ESAttachments.TEAM}, the AI controller's replicated Team ID); this is the one table beside them.
 *
 * <p>⚠️ What a server said lasts only while the client plays there ({@link #forgetServer}), as the ability cheats'; a
 * world this process hosts is not told — its server's table is this very one.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TeamsNetwork {

    /** Whether the table here is what a server this client plays on said — so it goes as the client leaves. */
    private static volatile boolean toldByServer;

    private TeamsNetwork() {
    }

    /** The friendly-fire table, a bit a team. */
    public record FriendlyFirePayload(long[] words) implements CustomPacketPayload {

        public static final Type<FriendlyFirePayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "team_friendly_fire"));

        public static final StreamCodec<RegistryFriendlyByteBuf, FriendlyFirePayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeLongArray(payload.words),
                buf -> new FriendlyFirePayload(buf.readLongArray()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(FriendlyFirePayload.TYPE, FriendlyFirePayload.STREAM_CODEC,
                TeamsNetwork::receive);
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ESPackets.sendTo(player, new FriendlyFirePayload(Teams.friendlyFireWords()));
        }
    }

    /** Tells every player on the running server the table as it now stands; nothing without one. */
    static void tellEveryone() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        FriendlyFirePayload payload = new FriendlyFirePayload(Teams.friendlyFireWords());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ESPackets.sendTo(player, payload);
        }
    }

    private static void receive(FriendlyFirePayload payload, IPayloadContext context) {
        // a world this process hosts: its server's table is this one
        if (context.connection().isMemoryConnection()) {
            return;
        }
        Teams.applyFriendlyFire(payload.words());
        toldByServer = true;
    }

    /** As this client leaves a server: the table it was told goes — no team lets its members hurt each other. */
    public static void forgetServer() {
        if (!toldByServer) {
            return;
        }
        toldByServer = false;
        Teams.resetFriendlyFire();
    }
}
