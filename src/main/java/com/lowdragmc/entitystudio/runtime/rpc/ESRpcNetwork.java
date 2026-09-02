package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Registers the one rpc payload and hands each arrival to {@link ESRpc} on the side it arrived on.
 *
 * <p>Bidirectional on purpose: a server call goes up, a client or multicast call comes down, and
 * the message says which; two payload types would be two codecs for one format. Handled on the
 * main thread of each side, which NeoForge does by default — a handler that touches an entity has
 * to be there anyway.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESRpcNetwork {

    private ESRpcNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(ESRpcPayload.TYPE, ESRpcPayload.STREAM_CODEC,
                ESRpcNetwork::receive);
    }

    private static void receive(ESRpcPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer sender) {
            ESRpc.receiveOnServer(payload.message(), sender);
        } else {
            ESRpc.receiveOnClient(payload.message(), context.player().level());
        }
    }
}
