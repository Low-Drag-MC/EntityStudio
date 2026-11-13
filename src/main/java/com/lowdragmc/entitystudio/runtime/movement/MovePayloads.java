package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The movement messages, none of which names an entity. Every one is about the client's own player, the only thing a
 * client may drive (possession was deleted), so "which entity" has one answer, and putting it on the wire would let a
 * hostile client answer it. Doc 21's "sender identity is authority" is a property of the packet format here, not a
 * check in a handler.
 *
 * <p>Each is a length-prefixed byte array read back as exactly that many bytes, so a truncated packet cannot walk off
 * the end into what follows. The bytes inside are positional ({@link MoveBatch#write}, {@link MoveCorrection#write}
 * say why).
 */
public final class MovePayloads {

    private MovePayloads() {}

    /**
     * A ceiling on one message, far above what the format legitimately produces. It only stops a peer choosing an
     * allocation; a tight bound would be a second place to update whenever a field is added, failing as movement
     * silently stopping.
     */
    public static final int MAX_MESSAGE = 8 * 1024;

    /** Client to server: the last few ticks of input, plus where the client thinks it ended up. */
    public record Input(byte[] message) implements CustomPacketPayload {

        public static final Type<Input> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_input"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Input> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.message),
                buf -> new Input(readMessage(buf, "movement input")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server to the driving client, and only on disagreement: {@link MoveCorrection}. */
    public record Correction(byte[] message) implements CustomPacketPayload {

        public static final Type<Correction> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_correction"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Correction> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.message),
                buf -> new Correction(readMessage(buf, "movement correction")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to the driving client of a physics character, for every one of its frames the server runs: the state it
     * ended that frame in, written as a {@link MoveCorrection} is. Unreal's replicated physics state, which a client
     * runs again from when it re-runs its frames (doc 61 §3.9.4). Not a correction: it asks for nothing.
     */
    public record FrameState(byte[] message) implements CustomPacketPayload {

        public static final Type<FrameState> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_frame_state"));

        public static final StreamCodec<RegistryFriendlyByteBuf, FrameState> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.message),
                buf -> new FrameState(readMessage(buf, "movement frame state")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to the driving client: an instant effect or a layered move scheduled for one of that client's own frames
     * ({@code MovementComponent.scheduleInstantEffect}).
     */
    public record Scheduled(byte[] message) implements CustomPacketPayload {

        public static final Type<Scheduled> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_scheduled"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Scheduled> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.message),
                buf -> new Scheduled(readMessage(buf, "scheduled movement")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void writeMessage(RegistryFriendlyByteBuf buf, byte[] message) {
        buf.writeVarInt(message.length);
        buf.writeBytes(message);
    }

    private static byte[] readMessage(RegistryFriendlyByteBuf buf, String what) {
        int length = buf.readVarInt();
        if (length < 0 || length > MAX_MESSAGE) {
            throw new IllegalArgumentException(
                    what + " message of " + length + " bytes, which is beyond anything this could legitimately be");
        }
        byte[] message = new byte[length];
        buf.readBytes(message);
        return message;
    }
}
