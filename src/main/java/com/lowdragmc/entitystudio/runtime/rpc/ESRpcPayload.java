package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * One remote call, either direction — the single payload of doc 24 §6.2. The addressing and the
 * arguments are inside {@code message}, written by {@link ESRpc}; this only carries bytes, the way
 * the state and movement payloads do, so the wire shape is one codec's business and not two.
 */
public record ESRpcPayload(byte[] message) implements CustomPacketPayload {

    public static final Type<ESRpcPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "rpc"));

    /** A call is a handful of arguments; anything near this is not one. */
    public static final int MAX_MESSAGE = 64 * 1024;

    public static final StreamCodec<RegistryFriendlyByteBuf, ESRpcPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.message.length);
                buf.writeBytes(payload.message);
            },
            buf -> {
                int length = buf.readVarInt();
                if (length < 0 || length > MAX_MESSAGE) {
                    throw new IllegalArgumentException(
                            "rpc message of " + length + " bytes, which is beyond anything this could legitimately be");
                }
                byte[] message = new byte[length];
                buf.readBytes(message);
                return new ESRpcPayload(message);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
