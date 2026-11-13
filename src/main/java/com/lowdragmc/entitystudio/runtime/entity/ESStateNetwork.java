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
 * Wires the two component-state payloads to the side that handles each: the downstream one to
 * {@code ESStateReceiver}, the upstream resync request to the server, here. Both named in one place, because a network
 * id whose handler lives somewhere unrelated is one rename away from silence.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESStateNetwork {

    private ESStateNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(ESStatePayload.TYPE, ESStatePayload.STREAM_CODEC, ESStateReceiver::receive);
        registrar.playToServer(ESStateResyncPayload.TYPE, ESStateResyncPayload.STREAM_CODEC, ESStateNetwork::resync);
    }

    /**
     * Answers "send me that entity's whole state again", only for an entity the asker is already sent updates about,
     * so asking about something unseen teaches nothing. The asking side rate limits itself.
     */
    private static void resync(ESStateResyncPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer asker) || !(asker.level() instanceof ServerLevel level)) {
            return;
        }
        Entity target = level.getEntity(payload.entityId());
        // "would this have been volunteered anyway": yes for a player asking about themselves, though nobody tracks
        // themselves
        if (target == null || !ESStateSync.isTold(level, target, asker)) {
            return;
        }
        ESStateSync.sendFull(asker, target);
    }
}
