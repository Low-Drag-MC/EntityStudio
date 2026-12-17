package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Sends a player its own saturation as it changes, for the hunger bar to draw. Minecraft sends it only along with a
 * change of the food level or as it runs out, its own HUD not showing it, so a player's client would otherwise draw
 * what it was at the last meal until it is all gone.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SaturationSync {

    /**
     * Let go of with the player. Entities are equal by id, so a respawned player may find the one before's entry: vanilla
     * sends the saturation of a respawned player itself.
     */
    private static final Map<ServerPlayer, Float> SENT = new WeakHashMap<>();

    private SaturationSync() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !player.connection.hasChannel(Payload.TYPE)) {
            return;
        }
        float saturation = player.getFoodData().getSaturationLevel();
        Float sent = SENT.get(player);
        if (sent == null || sent != saturation) {
            SENT.put(player, saturation);
            PacketDistributor.sendToPlayer(player, new Payload(saturation));
        }
    }

    public record Payload(float saturation) implements CustomPacketPayload {

        public static final Type<Payload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "saturation"));

        public static final StreamCodec<FriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> buffer.writeFloat(payload.saturation), buffer -> new Payload(buffer.readFloat()));

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (payload, context) -> context.player()
                .getFoodData()
                .setSaturation(payload.saturation()));
    }
}
