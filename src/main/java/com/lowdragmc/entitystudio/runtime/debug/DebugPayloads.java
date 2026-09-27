package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * The two messages the debugger is made of: <b>"show me these"</b> and <b>"here they are"</b>.
 *
 * <p>A subscription rather than a poll: the client says which entities its windows are looking at
 * and stops saying it when they close, and the server pushes a reading of each on a slow tick. The
 * alternative — a request per frame — would put a round trip in front of every number and make the
 * panel lag behind the world it is describing.
 *
 * <p>Neither message knows what is in a reading: that is each {@link DebugCategory}'s, carried in a
 * {@link DebugReading}.
 */
public final class DebugPayloads {

    private DebugPayloads() {
    }

    /**
     * <b>"Send me readings of these, until I say otherwise."</b>
     *
     * <p>⚠️ The whole set every time, not a diff. A subscription that arrived as add/remove pairs
     * would drift the moment one went missing, and the set is never more than a handful — it is the
     * entities a person has on screen in a debug window.
     *
     * <p>An empty list is how a client unsubscribes, which is also what it sends when the last
     * debug surface closes.
     */
    public record Watch(List<Integer> entityIds) implements CustomPacketPayload {

        public static final Type<Watch> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_watch"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Watch> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_WATCHED)), Watch::entityIds,
                        Watch::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** <b>"Here is a reading."</b> One entity per message — they arrive as they are taken. */
    public record Reading(DebugReading reading) implements CustomPacketPayload {

        public static final Type<Reading> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_reading"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Reading> STREAM_CODEC =
                StreamCodec.composite(
                        DebugReading.STREAM_CODEC, Reading::reading,
                        Reading::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * ⚠️ A cap on the subscription, enforced when it is <b>decoded</b>.
     *
     * <p>The list arrives from a client, and a client is not a friend: without this, one message
     * asking for a million entity ids is a million readings taken inside one server tick. Capping in
     * the codec means the oversized message never becomes objects at all.
     */
    public static final int MAX_WATCHED = 16;
}
