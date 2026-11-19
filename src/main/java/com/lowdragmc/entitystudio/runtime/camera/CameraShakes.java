package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Shakes a player's view from the server: a blow landing, something heavy falling nearby. The view is the client's,
 * so the server only sends which shake and how hard; the client lays it over whatever it is looking through.
 *
 * @implNote Unreal's {@code APlayerController::ClientStartCameraShake} and
 *     {@code UGameplayStatics::PlayWorldCameraShake}.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class CameraShakes {

    private CameraShakes() {}

    /** The client side's handler, installed by its setup. */
    @FunctionalInterface
    public interface Client {
        void shake(CameraShake shake, float scale);
    }

    @Nullable
    private static volatile Client client;

    public static void installClient(@Nullable Client installed) {
        client = installed;
    }

    public static void play(ServerPlayer player, CameraShake shake, float scale) {
        if (scale > 0f) {
            ESPackets.sendTo(player, new Payload(shake.write(), scale));
        }
    }

    /**
     * Shakes every player near {@code at}: full within {@code innerRadius} blocks, fading linearly to nothing at
     * {@code outerRadius}, measured from where each player stands.
     */
    public static void playAt(
            ServerLevel level, Vec3 at, CameraShake shake, float innerRadius, float outerRadius, float scale) {
        for (ServerPlayer player : level.players()) {
            play(player, shake, scale * falloff((float) player.position().distanceTo(at), innerRadius, outerRadius));
        }
    }

    public static float falloff(float distance, float inner, float outer) {
        if (distance <= inner) {
            return 1f;
        }
        return distance >= outer ? 0f : 1f - (distance - inner) / (outer - inner);
    }

    /** @param shake as {@link CameraShake#write} */
    public record Payload(CompoundTag shake, float scale) implements CustomPacketPayload {

        public static final Type<Payload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "camera_shake"));

        public static final StreamCodec<FriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeNbt(payload.shake);
                    buffer.writeFloat(payload.scale);
                },
                buffer -> {
                    CompoundTag shake = buffer.readNbt();
                    return new Payload(shake == null ? new CompoundTag() : shake, buffer.readFloat());
                });

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (payload, context) -> {
            Client installed = client;
            if (installed != null) {
                installed.shake(CameraShake.read(payload.shake()), payload.scale());
            }
        });
    }
}
