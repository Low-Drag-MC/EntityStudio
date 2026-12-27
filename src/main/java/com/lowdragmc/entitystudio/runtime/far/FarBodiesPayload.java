package com.lowdragmc.entitystudio.runtime.far;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The bodies one player sees from afar: those that came into sight, what changed about those already in it, and those
 * that went ({@link FarBodies}). The state of a body that is in its level goes by {@code ESStatePayload}, as for one
 * nearby, under the {@link Body#entityId} given here.
 *
 * @param clear whether everything told before is to go first: the receiver may still hold what an earlier life was told
 * @param gone  the bodies no longer seen from afar
 */
public record FarBodiesPayload(boolean clear, List<UUID> gone, List<Body> bodies) implements CustomPacketPayload {

    public static final Type<FarBodiesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "far_bodies"));

    /** Under Minecraft's own limit of a payload; {@link FarBodies} starts another past it. */
    static final int FULL_BYTES = 256 * 1024;

    /** Of one part of one body: guards a decoder against a garbled length, as {@code ESStatePayload.MAX_MESSAGE}. */
    private static final int MAX_PART = 512 * 1024;

    /** Whether it may be sent. A receiver throws at a longer one, which closes its connection. */
    static boolean fits(byte[] part) {
        return part.length <= MAX_PART;
    }

    /**
     * One of them; a part that is null did not change.
     *
     * @param entityId its entity's id, which its state comes under; {@link #NOT_LOADED} while it has none
     * @param look     what it is and what it looks like ({@link FarBodyWire#look}); on a body not told of yet, always
     * @param state    all its components' state, of a body that is not loaded; null for one whose state comes by itself
     * @param motion   where it is and how it is turned ({@link FarBodyWire.Motion})
     */
    public record Body(
            UUID id, int entityId, byte @Nullable [] look, byte @Nullable [] state, byte @Nullable [] motion) {

        public static final int NOT_LOADED = -1;

        int bytes() {
            return 24 + length(look) + length(state) + length(motion);
        }

        private static int length(byte @Nullable [] part) {
            return part == null ? 0 : part.length;
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, FarBodiesPayload> STREAM_CODEC =
            StreamCodec.of(FarBodiesPayload::write, FarBodiesPayload::read);

    private static void write(RegistryFriendlyByteBuf out, FarBodiesPayload payload) {
        out.writeBoolean(payload.clear);
        out.writeVarInt(payload.gone.size());
        for (UUID id : payload.gone) {
            out.writeUUID(id);
        }
        out.writeVarInt(payload.bodies.size());
        for (Body body : payload.bodies) {
            out.writeUUID(body.id);
            out.writeVarInt(body.entityId + 1);
            writePart(out, body.look);
            writePart(out, body.state);
            writePart(out, body.motion);
        }
    }

    private static FarBodiesPayload read(RegistryFriendlyByteBuf in) {
        boolean clear = in.readBoolean();
        int gone = in.readVarInt();
        List<UUID> ids = new ArrayList<>(Math.min(gone, 256));
        for (int i = 0; i < gone; i++) {
            ids.add(in.readUUID());
        }
        int count = in.readVarInt();
        List<Body> bodies = new ArrayList<>(Math.min(count, 256));
        for (int i = 0; i < count; i++) {
            bodies.add(new Body(in.readUUID(), in.readVarInt() - 1, readPart(in), readPart(in), readPart(in)));
        }
        return new FarBodiesPayload(clear, ids, bodies);
    }

    /** One longer than it is, 0 for none. */
    private static void writePart(RegistryFriendlyByteBuf out, byte @Nullable [] part) {
        out.writeVarInt(part == null ? 0 : part.length + 1);
        if (part != null) {
            out.writeBytes(part);
        }
    }

    private static byte @Nullable [] readPart(RegistryFriendlyByteBuf in) {
        int length = in.readVarInt() - 1;
        if (length < 0) {
            return null;
        }
        if (length > MAX_PART) {
            throw new IllegalArgumentException("part of a far body of " + length + " bytes");
        }
        byte[] part = new byte[length];
        in.readBytes(part);
        return part;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** What a client does with one; nothing on a dedicated server, which is sent none. */
    private static Consumer<FarBodiesPayload> receiver = payload -> {};

    public static void install(Consumer<FarBodiesPayload> client) {
        receiver = client;
    }

    @EventBusSubscriber(modid = EntityStudio.MODID)
    static final class Network {
        private Network() {}

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToClient(TYPE, STREAM_CODEC, (payload, context) -> receiver.accept(payload));
        }
    }
}
