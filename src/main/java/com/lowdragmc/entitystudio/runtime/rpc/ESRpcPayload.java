package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Remote calls, either direction — the single payload of doc 24 §6.2. The addressing and the arguments are inside each
 * message, written by {@link ESRpc}; this only carries bytes, as the state and movement payloads do, so the wire shape
 * is one codec's business, not two. Usually one call; the calls a client made in one go ({@link ESRpc#batch}) travel
 * together, and are run one after another, in order, in the one task the arrival is.
 */
public record ESRpcPayload(List<byte[]> messages) implements CustomPacketPayload {

    public static final Type<ESRpcPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "rpc"));

    /** A call is a handful of arguments; anything near this is not one. Also what the calls of one payload add up to. */
    public static final int MAX_MESSAGE = 64 * 1024;

    /** How many calls one payload carries at most. */
    public static final int MAX_CALLS = 256;

    public static final StreamCodec<RegistryFriendlyByteBuf, ESRpcPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.messages.size());
                for (byte[] message : payload.messages) {
                    buf.writeVarInt(message.length);
                    buf.writeBytes(message);
                }
            },
            buf -> {
                int calls = buf.readVarInt();
                if (calls < 1 || calls > MAX_CALLS) {
                    throw new IllegalArgumentException("an rpc payload of " + calls + " calls");
                }
                List<byte[]> messages = new ArrayList<>(calls);
                int total = 0;
                for (int i = 0; i < calls; i++) {
                    int length = buf.readVarInt();
                    total += Math.max(0, length);
                    if (length < 0 || length > MAX_MESSAGE || total > MAX_MESSAGE) {
                        throw new IllegalArgumentException("rpc message of " + length
                                + " bytes, which is beyond anything this could legitimately be");
                    }
                    byte[] message = new byte[length];
                    buf.readBytes(message);
                    messages.add(message);
                }
                return new ESRpcPayload(messages);
            });

    public ESRpcPayload {
        messages = List.copyOf(messages);
    }

    /** One call. */
    public ESRpcPayload(byte[] message) {
        this(List.of(message));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
