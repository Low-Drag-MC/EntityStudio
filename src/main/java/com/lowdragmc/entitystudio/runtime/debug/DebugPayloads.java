package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The messages the debugger is made of: "show me these components", "here they are", and a command for one of them.
 *
 * <p>A subscription rather than a poll: the client says which components its debug surfaces have open and stops saying
 * it when they close, and the server pushes readings of them on a slow tick. A request per frame would put a round
 * trip in front of every number and make a panel lag the world it describes.
 *
 * <p>Neither the subscription nor the answer knows what is in a reading: that is each {@link ComponentReading}'s,
 * carried in a {@link ComponentReport}.
 */
public final class DebugPayloads {

    /**
     * A cap on the subscription, enforced when it is decoded. The list arrives from a client: without this, one message
     * asking for a million components is a million readings taken inside one server tick. Capping in the codec means
     * the oversized message never becomes objects at all. Sixty-four is a window of tabs and both of {@code F3 + E}'s
     * bodies with room to spare.
     */
    public static final int MAX_WATCHED = 64;

    private DebugPayloads() {}

    /**
     * "Send me readings of these, until I say otherwise."
     *
     * <p>The whole set every time, not a diff: a subscription that arrived as add/remove pairs would drift the moment
     * one went missing, and the set is never more than what a person has open. An empty list unsubscribes, which is
     * also what a client sends when the last debug surface closes.
     */
    public record Watch(List<ComponentAddress> components) implements CustomPacketPayload {

        public static final Type<Watch> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_watch"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Watch> STREAM_CODEC = StreamCodec.composite(
                ComponentAddress.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCHED)), Watch::components, Watch::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * "Here they are" — every component a client watches, read in the same tick — or "no": {@code refused} is the
     * server declining the subscription (see {@code DebugNetwork}), so a surface can say so instead of waiting for
     * readings that will never come.
     */
    public record Readings(List<ComponentReport> readings, boolean refused) implements CustomPacketPayload {

        public static final Type<Readings> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_readings"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Readings> STREAM_CODEC = StreamCodec.composite(
                ComponentReport.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCHED)),
                Readings::readings,
                ByteBufCodecs.BOOL,
                Readings::refused,
                Readings::new);

        public static Readings refusal() {
            return new Readings(List.of(), true);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * "Do this with that component" — a {@link ComponentCommand} and what it is given (doc 55: a state tree's
     * breakpoints, Resume, Step).
     *
     * <p>What it is given is length-prefixed, as a reading is ({@link ComponentReport}): a command the server has not
     * registered — another mod's, absent here — is skipped rather than the connection dropped. {@code args} is null
     * then.
     */
    public record Command(ComponentAddress address, String command, @Nullable Object args)
            implements CustomPacketPayload {

        public static final Type<Command> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "debug_command"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Command> STREAM_CODEC =
                StreamCodec.of(Command::write, Command::read);

        private static void write(RegistryFriendlyByteBuf buffer, Command value) {
            ComponentAddress.STREAM_CODEC.encode(buffer, value.address);
            buffer.writeUtf(value.command);
            ComponentCommand<?, ?> command = ComponentCommands.byId(value.command);
            RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(Unpooled.buffer(), buffer.registryAccess());
            try {
                if (command != null && value.args != null) {
                    try {
                        encode(command, body, value.args);
                    } catch (Exception | LinkageError e) {
                        // as a reading that fails to encode: the command goes empty — the server drops it — not the
                        // connection with it
                        WarnOnce.warn(
                                "debug-command-encode-" + value.command,
                                "could not encode the debugger's '{}' command: {}",
                                value.command,
                                e);
                        body.clear();
                    }
                }
                buffer.writeVarInt(body.readableBytes());
                buffer.writeBytes(body);
            } finally {
                body.release();
            }
        }

        @SuppressWarnings("unchecked")
        private static <A> void encode(ComponentCommand<?, A> command, RegistryFriendlyByteBuf into, Object args) {
            command.codec().encode(into, (A) args);
        }

        private static Command read(RegistryFriendlyByteBuf buffer) {
            ComponentAddress address = ComponentAddress.STREAM_CODEC.decode(buffer);
            String id = buffer.readUtf(256);
            ByteBuf bytes = buffer.readSlice(buffer.readVarInt());
            ComponentCommand<?, ?> command = ComponentCommands.byId(id);
            Object args = null;
            if (command != null) {
                try {
                    // an empty body is a command too — Resume's, Step's — and one whose encoding failed throws here
                    args = command.codec().decode(new RegistryFriendlyByteBuf(bytes, buffer.registryAccess()));
                } catch (Exception | LinkageError e) {
                    // a client's mistake costs its command, not its connection
                    WarnOnce.warn(
                            "debug-command-decode-" + id, "could not decode the debugger's '{}' command: {}", id, e);
                    command = null;
                }
            }
            return new Command(address, command == null ? "" : id, args);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
