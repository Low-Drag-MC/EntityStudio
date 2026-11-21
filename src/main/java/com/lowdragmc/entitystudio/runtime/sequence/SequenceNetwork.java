package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** A server's playbacks told to its clients ({@link SequencePayloads}); nothing comes back. */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SequenceNetwork {

    private SequenceNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(
                SequencePayloads.Start.TYPE,
                SequencePayloads.Start.STREAM_CODEC,
                (start, context) -> Sequences.receive(context.player().level(), start));
        registrar.playToClient(
                SequencePayloads.State.TYPE,
                SequencePayloads.State.STREAM_CODEC,
                (state, context) -> Sequences.receive(context.player().level(), state));
        registrar.playToClient(
                SequencePayloads.Rebind.TYPE,
                SequencePayloads.Rebind.STREAM_CODEC,
                (rebind, context) -> Sequences.receive(context.player().level(), rebind));
        registrar.playToClient(
                SequencePayloads.Stop.TYPE,
                SequencePayloads.Stop.STREAM_CODEC,
                (stop, context) -> Sequences.receive(context.player().level(), stop));
    }
}
