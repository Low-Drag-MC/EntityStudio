package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Wires the two component-state payloads to the side that handles each.
 *
 * <p>Registration is common — the event is — while the handlers are not: the downstream one belongs
 * to {@code ESStateReceiver} and the upstream one to the server, which is why it is here rather than
 * next to the client's. A network id whose handler lives somewhere unrelated is one rename away from
 * silence, so both ends are named in one place.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESStateNetwork {

    private ESStateNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(ESStatePayload.TYPE, ESStatePayload.STREAM_CODEC,
                ESStateReceiver::receive);
        registrar.playToServer(ESStateResyncPayload.TYPE, ESStateResyncPayload.STREAM_CODEC,
                ESStateNetwork::resync);
    }

    /**
     * Answers "send me that entity's whole state again".
     *
     * <p>Answered only for entities the asker is already being sent updates about, so a client that
     * asks about something it cannot see learns nothing it did not already know. The asking side
     * rate limits itself; this side simply does not answer questions it would not have volunteered
     * the answer to.
     */
    private static void resync(ESStateResyncPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer asker)
                || !(asker.level() instanceof ServerLevel level)) {
            return;
        }
        Entity target = level.getEntity(payload.entityId());
        // "would this have been volunteered to them anyway" — which for a player asking about
        // themselves is yes, even though nobody tracks themselves
        if (target == null || !ESStateSync.isTold(level, target, asker)) {
            return;
        }
        ESStateSync.sendFull(asker, target);
    }
}
