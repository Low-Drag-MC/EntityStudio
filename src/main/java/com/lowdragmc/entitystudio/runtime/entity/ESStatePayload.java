package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Component state for <b>every entity one player needs told about this tick</b>.
 *
 * <p>Many entities in one message, not one message per entity, and the reason is measurable rather
 * than aesthetic. A mod payload is dispatched by name: {@code CustomPacketPayload}'s codec writes
 * {@code buffer.writeResourceLocation(type.id())} before a single byte of ours, so every packet
 * carries the twenty-eight characters of {@code entitystudio:component_state}. Once the state itself
 * is a delta of the fields that moved — twenty-odd bytes for a landing — <b>the channel name is more
 * than half the packet</b>. Vanilla does not have this problem and so does not solve it: its own
 * packets are dispatched by a one-byte numeric id.
 *
 * <p>There is a second, larger prize. {@code CompressionEncoder} leaves anything under the threshold
 * ({@code network-compression-threshold}, 256 by default) uncompressed, so a per-entity packet can
 * never be compressed at all. A bundle of a dozen crosses it — and a bundle is exactly the shape
 * deflate is good at, because a hundred entities that all just started walking each carry the same
 * mode id.
 *
 * <p>The message is bytes rather than a decoded structure because decoding needs the entity's tree,
 * which the client has not necessarily built yet — see {@code ESStateReceiver}. The wire inside is
 * {@code varLong frame} — the server level's game time the state is true at — then
 * {@code varint entityCount} then, per entity, {@code varint entityId} followed by
 * {@link ESStateWire}'s layout.
 *
 * <p><b>A payload of our own rather than {@code SynchedEntityData}.</b> That mechanism is fast and
 * compact and would have been the obvious choice but for one thing: its accessors are defined per
 * <i>entity class</i> ({@code defineId(StudioEntity.class, …)}), so everything it carries can only
 * ever belong to entity types we wrote, and every new kind of state is an edit to that class. What
 * replicates here is a <i>component's</i> state, and a component does not know or care what it is
 * riding on.
 */
public record ESStatePayload(byte[] message) implements CustomPacketPayload {

    public static final Type<ESStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "component_state"));

    /**
     * A ceiling on one message, so a decoder cannot be told to allocate arbitrarily.
     *
     * <p>Only a server sends this, so it is not a defence against a hostile peer so much as against
     * a corrupt one — but the allocation happens before anything has looked at the number, which is
     * exactly the shape that turns a garbled packet into an out-of-memory. Sized for a bundle rather
     * than for one entity, which is what it now carries.
     */
    public static final int MAX_MESSAGE = 512 * 1024;

    /**
     * Hand-written rather than composed, for the one thing composition cannot express: the message
     * is length-prefixed and read back as exactly that many bytes, so a malformed or truncated
     * packet cannot walk off the end into whatever follows it.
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
