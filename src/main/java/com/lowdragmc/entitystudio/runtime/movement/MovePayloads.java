package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The movement messages, none of which names an entity a client steers ({@link Relay}, from the server, names the
 * bodies of others). A client drives one of two things: its own player, or the vehicle that player rides and steers
 * (doc 80 §4.1.2). Each message says which of the two with a {@linkplain #SELF subject}, and the receiver resolves it
 * from who the player is and what they ride, so "which entity" still has one answer and a hostile client still cannot
 * name another. Doc 21's "sender identity is authority" is a property of the packet format here, not a check in a
 * handler.
 *
 * <p>Each is a subject and a length-prefixed byte array read back as exactly that many bytes, so a truncated packet
 * cannot walk off the end into what follows. The bytes inside are positional ({@link MoveBatch#write},
 * {@link MoveCorrection#write} say why).
 */
public final class MovePayloads {

    private MovePayloads() {}

    /** About the player's own body. */
    public static final byte SELF = 0;

    /**
     * About the vehicle the player steers. A message naming the wrong one of the two (sent on the tick the player got
     * on or off) is about a body the receiver no longer counts as theirs, and is dropped.
     */
    public static final byte VEHICLE = 1;

    /**
     * A ceiling on one message, far above what the format legitimately produces. It only stops a peer choosing an
     * allocation; a tight bound would be a second place to update whenever a field is added, failing as movement
     * silently stopping.
     */
    public static final int MAX_MESSAGE = 8 * 1024;

    /** Client to server: the last few ticks of input, plus where the client thinks it ended up. */
    public record Input(byte subject, byte[] message) implements CustomPacketPayload {

        public static final Type<Input> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_input"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Input> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.subject, payload.message),
                buf -> new Input(readSubject(buf), readMessage(buf, "movement input")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server to the driving client, and only on disagreement: {@link MoveCorrection}. */
    public record Correction(byte subject, byte[] message) implements CustomPacketPayload {

        public static final Type<Correction> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_correction"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Correction> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.subject, payload.message),
                buf -> new Correction(readSubject(buf), readMessage(buf, "movement correction")));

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
    public record FrameState(byte subject, byte[] message) implements CustomPacketPayload {

        public static final Type<FrameState> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_frame_state"));

        public static final StreamCodec<RegistryFriendlyByteBuf, FrameState> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.subject, payload.message),
                buf -> new FrameState(readSubject(buf), readMessage(buf, "movement frame state")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to the driving client: an instant effect or a layered move scheduled for one of that client's own frames
     * ({@code MovementComponent.scheduleInstantEffect}).
     */
    public record Scheduled(byte subject, byte[] message) implements CustomPacketPayload {

        public static final Type<Scheduled> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_scheduled"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Scheduled> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> writeMessage(buf, payload.subject, payload.message),
                buf -> new Scheduled(readSubject(buf), readMessage(buf, "scheduled movement")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to a client predicting a body in the physics: what the physics movers of others round it ran, each server
     * tick, for that client to run them in its own timeline ({@link MoveRelay}, doc 61 §3.16). About bodies the client
     * does not steer, so no subject: it can ask nothing of them.
     */
    public record Relay(byte[] message) implements CustomPacketPayload {

        public static final Type<Relay> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_relay"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Relay> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.message.length);
                    buf.writeBytes(payload.message);
                },
                buf -> new Relay(readMessage(buf, "movement relay")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void writeMessage(RegistryFriendlyByteBuf buf, byte subject, byte[] message) {
        buf.writeByte(subject);
        buf.writeVarInt(message.length);
        buf.writeBytes(message);
    }

    private static byte readSubject(RegistryFriendlyByteBuf buf) {
        byte subject = buf.readByte();
        if (subject != SELF && subject != VEHICLE) {
            throw new IllegalArgumentException("movement message about subject " + subject + ", which is neither");
        }
        return subject;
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
