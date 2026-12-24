package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Registers the one rpc payload and hands each call an arrival carries to {@link ESRpc} on the side it arrived on, in
 * order.
 *
 * <p>Bidirectional on purpose: a server call goes up, a client or multicast call comes down, and the message says
 * which; two payload types would be two codecs for one format. Handled on each side's main thread, NeoForge's
 * default — a handler that touches an entity has to be there anyway.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESRpcNetwork {

    private ESRpcNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        // 2: a call names its component by key, not by the body's shape and a slot
        event.registrar("2").playBidirectional(ESRpcPayload.TYPE, ESRpcPayload.STREAM_CODEC, ESRpcNetwork::receive);
    }

    /**
     * A payload whose framing breaks its own limits ({@link ESRpcPayload#STREAM_CODEC}) never gets here: it fails to
     * decode, and Minecraft drops the connection, as for any packet that does not decode. What does is run call by call
     * ({@link ESRpc#receiveAll}).
     */
    private static void receive(ESRpcPayload payload, IPayloadContext context) {
        ESRpc.receiveAll(payload.messages(), context.player());
    }
}
