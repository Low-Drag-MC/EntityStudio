package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The movement messages, and the reason none of them names an entity.
 *
 * <p>Upstream carries what a client asked for; downstream carries "you were wrong, here is where you
 * actually were". Both are about <b>the sender's own player</b> and nothing else, because that is
 * now the only thing a client is allowed to drive: possession was deleted, so "which entity is this
 * about" has exactly one possible answer and putting it on the wire would be putting a question
 * there for a hostile client to answer. Doc 21's phrasing — <i>sender identity is authority</i> —
 * is a property of the packet format here rather than a check somewhere in a handler.
 *
 * <p>Both are byte arrays rather than decoded structures, and both are length-prefixed and read back
 * as exactly that many bytes, so a truncated packet cannot walk off the end into whatever follows.
 * The bytes inside are {@link MoveBatch#write} and {@link MoveCorrection#write} — positional, not
 * named; see those for why.
 */
public final class MovePayloads {

    private MovePayloads() {
    }

    /**
     * A ceiling on one message.
     *
     * <p>{@link MoveBatch} holds at most sixteen moves of twenty-five bytes plus a position, so this
     * is roughly a thousand times what the format can legitimately produce. That is deliberate: the
     * number exists to stop an allocation being chosen by a peer, and a tight bound would be a second
     * place to update every time a field is added — with the failure mode being "movement silently
     * stops working" rather than anything that names itself.
     */
    public static final int MAX_MESSAGE = 8 * 1024;

    /** Client to server: the last few ticks of input, plus where the client thinks it ended up. */
    public record Input(byte[] message) implements CustomPacketPayload {

        public static final Type<Input> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_input"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Input> STREAM_CODEC =
                StreamCodec.of((buf, payload) -> writeMessage(buf, payload.message),
                        buf -> new Input(readMessage(buf, "movement input")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server to the driving client, and only on disagreement: {@link MoveCorrection}. */
    public record Correction(byte[] message) implements CustomPacketPayload {

        public static final Type<Correction> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_correction"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Correction> STREAM_CODEC =
                StreamCodec.of((buf, payload) -> writeMessage(buf, payload.message),
                        buf -> new Correction(readMessage(buf, "movement correction")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to the driving client of a physics character, every frame of its the server runs: the state it ended that
     * frame in, as a {@link MoveCorrection} is written — Unreal's replicated physics state, which a client runs again from
     * wherever it runs its frames again (doc 61 §3.9.4). Not a correction: it asks for nothing.
     */
    public record FrameState(byte[] message) implements CustomPacketPayload {

        public static final Type<FrameState> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_frame_state"));

        public static final StreamCodec<RegistryFriendlyByteBuf, FrameState> STREAM_CODEC =
                StreamCodec.of((buf, payload) -> writeMessage(buf, payload.message),
                        buf -> new FrameState(readMessage(buf, "movement frame state")));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Server to the driving client: an instant effect or a layered move scheduled for one of that
     * client's own frames — see {@code MovementComponent.scheduleInstantEffect}. Like the other two,
     * about the receiver's own body and nothing else.
     */
    public record Scheduled(byte[] message) implements CustomPacketPayload {

        public static final Type<Scheduled> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_scheduled"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Scheduled> STREAM_CODEC =
                StreamCodec.of((buf, payload) -> writeMessage(buf, payload.message),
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
            throw new IllegalArgumentException(what + " message of " + length
                    + " bytes, which is beyond anything this could legitimately be");
        }
        byte[] message = new byte[length];
        buf.readBytes(message);
        return message;
    }
}
