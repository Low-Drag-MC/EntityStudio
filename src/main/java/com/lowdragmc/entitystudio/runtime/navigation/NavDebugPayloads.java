package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The two messages {@code /es nav show} is made of</b>: "here are these sections' cells" and
 * "forget these".
 *
 * <p>A section travels as its key and its packed cells ({@link com.lowdragmc.entitystudio.core.navigation.NavCell}),
 * which carry their own positions — the column index is rebuilt by nobody, because nobody on the client
 * looks a cell up; it only draws them all.
 */
public final class NavDebugPayloads {

    /** Cells of one section, at most — a long section of cave is a few thousand. */
    private static final int MAX_CELLS = 4096;
    private static final int MAX_SECTIONS = 256;

    private NavDebugPayloads() {
    }

    public record SectionCells(long key, long[] cells) {
    }

    /** <b>"Here are these sections."</b> Each replaces what the client had for it. */
    public record Sections(List<SectionCells> sections) implements CustomPacketPayload {

        public static final Type<Sections> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_sections"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Sections> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.sections.size());
                    for (SectionCells section : payload.sections) {
                        buf.writeLong(section.key);
                        buf.writeLongArray(section.cells);
                    }
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_SECTIONS) {
                        // ⚠️ not clamped: reading fewer than were written leaves the rest unread, and the
                        // connection drops on a message it cannot make sense of anyway
                        throw new DecoderException("navigation debug: " + count + " sections in one message");
                    }
                    List<SectionCells> sections = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        long key = buf.readLong();
                        sections.add(new SectionCells(key, buf.readLongArray(null, MAX_CELLS)));
                    }
                    return new Sections(sections);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** <b>"Forget these"</b> — or everything, when {@code all}: hidden, or moved to another level. */
    public record Forget(long[] keys, boolean all) implements CustomPacketPayload {

        public static final Type<Forget> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_forget"));

        public static final StreamCodec<FriendlyByteBuf, Forget> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBoolean(payload.all);
                    buf.writeLongArray(payload.keys);
                },
                buf -> {
                    boolean all = buf.readBoolean();
                    return new Forget(buf.readLongArray(null, MAX_SECTIONS * 64), all);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
