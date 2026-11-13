package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Component state for every entity one player needs told about this tick.
 *
 * <p>Many entities per message, not one each. A mod payload is dispatched by name: {@code CustomPacketPayload}'s codec
 * writes the twenty-eight characters of {@code entitystudio:component_state} before a byte of ours, and with the state
 * a delta of the fields that moved (twenty-odd bytes for a landing) the channel name would be over half the packet.
 * Vanilla's own packets use a one-byte id and so never meet this. And {@code CompressionEncoder} leaves anything under
 * {@code network-compression-threshold} (256 by default) uncompressed, which a per-entity packet always is; a bundle
 * crosses it, and deflates well (a hundred entities that just started walking carry the same mode id).
 *
 * <p>Bytes rather than a decoded structure, because decoding needs the entity's tree, which the client may not have
 * built yet ({@code ESStateReceiver}). Inside: {@code varLong frame} (the server level's game time the state is true
 * at), {@code varint entityCount}, then per entity {@code varint entityId}, an {@code int16} shape hash and
 * {@link ESStateWire}'s layout.
 *
 * <p>Our own payload, not {@code SynchedEntityData}: its accessors are defined per entity class, so what it carries can
 * only belong to entity types we wrote. What replicates here is a component's state, whatever entity it rides on.
 */
public record ESStatePayload(byte[] message) implements CustomPacketPayload {

    public static final Type<ESStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "component_state"));

    /**
     * A ceiling on one message, so a decoder cannot be told to allocate arbitrarily. Only a server sends this, so it
     * guards against a corrupt peer more than a hostile one: the allocation happens before anything has looked at the
     * number, which turns a garbled packet into an out-of-memory. Sized for a bundle.
     */
    public static final int MAX_MESSAGE = 512 * 1024;

    /**
     * Hand-written rather than composed: the message is length-prefixed and read back as exactly that many bytes, so a
     * malformed or truncated packet cannot walk off the end.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ESStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.message.length);
                buf.writeBytes(payload.message);
            },
            buf -> {
                int length = buf.readVarInt();
                if (length < 0 || length > MAX_MESSAGE) {
                    throw new IllegalArgumentException("component state message of " + length
                            + " bytes, which is beyond anything this could legitimately be");
                }
                byte[] message = new byte[length];
                buf.readBytes(message);
                return new ESStatePayload(message);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
