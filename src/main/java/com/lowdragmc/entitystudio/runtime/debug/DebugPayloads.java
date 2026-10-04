package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * The two messages the debugger is made of: <b>"show me these components"</b> and <b>"here they
 * are"</b>.
 *
 * <p>A subscription rather than a poll: the client says which components its debug surfaces have open
 * and stops saying it when they close, and the server pushes readings of them on a slow tick. A request
 * per frame would put a round trip in front of every number and make a panel lag the world it
 * describes.
 *
 * <p>Neither message knows what is in a reading: that is each {@link ComponentReading}'s, carried in a
 * {@link ComponentReport}.
 */
public final class DebugPayloads {

    /**
     * ⚠️ A cap on the subscription, enforced when it is <b>decoded</b>.
     *
     * <p>The list arrives from a client, and a client is not a friend: without this, one message asking
     * for a million components is a million readings taken inside one server tick. Capping in the codec
     * means the oversized message never becomes objects at all. Sixty-four is a window of tabs and both
     * of {@code F3 + E}'s bodies with room to spare.
     */
    public static final int MAX_WATCHED = 64;

    private DebugPayloads() {
    }

    /**
     * <b>"Send me readings of these, until I say otherwise."</b>
     *
     * <p>⚠️ The whole set every time, not a diff. A subscription that arrived as add/remove pairs would
     * drift the moment one went missing, and the set is never more than what a person has open.
     *
     * <p>An empty list is how a client unsubscribes, which is also what it sends when the last debug
     * surface closes.
     */
    public record Watch(List<ComponentAddress> components) implements CustomPacketPayload {

        public static final Type<Watch> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_watch"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Watch> STREAM_CODEC =
                StreamCodec.composite(
                        ComponentAddress.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCHED)), Watch::components,
                        Watch::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * <b>"Here they are"</b> — every component a client watches, read in the same tick — or <b>"no"</b>:
     * {@code refused} is the server declining the subscription (see {@code DebugNetwork}), so a surface can
     * say so instead of waiting for readings that will never come.
     */
    public record Readings(List<ComponentReport> readings, boolean refused) implements CustomPacketPayload {

        public static final Type<Readings> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_readings"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Readings> STREAM_CODEC =
                StreamCodec.composite(
                        ComponentReport.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCHED)), Readings::readings,
                        ByteBufCodecs.BOOL, Readings::refused,
                        Readings::new);

        public static Readings refusal() {
            return new Readings(List.of(), true);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
