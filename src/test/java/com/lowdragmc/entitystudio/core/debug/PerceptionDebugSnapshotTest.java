package com.lowdragmc.entitystudio.core.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import org.junit.jupiter.api.Test;

/**
 * The perception reading's wire format: its counts are capped on both ends, the reader refusing one past its cap
 * rather than allocating for it, and a sense's line is cut without splitting a character.
 */
class PerceptionDebugSnapshotTest {

    private static PerceptionDebugSnapshot snapshot(
            List<PerceptionDebugSnapshot.Sense> senses,
            List<PerceptionDebugSnapshot.Known> known,
            List<String> levelSenses) {
        return new PerceptionDebugSnapshot(1, 2, 3, 0f, 0f, 1f, senses, known, 4, 5L, levelSenses);
    }

    private static PerceptionDebugSnapshot roundTrip(PerceptionDebugSnapshot sent) {
        ByteBuf buf = Unpooled.buffer();
        PerceptionDebugSnapshot.STREAM_CODEC.encode(buf, sent);
        PerceptionDebugSnapshot read = PerceptionDebugSnapshot.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes(), "every byte read");
        return read;
    }

    /** The eyes and direction, as the reader expects them before the first count. */
    private static ByteBuf header() {
        ByteBuf buf = Unpooled.buffer();
        buf.writeDouble(0).writeDouble(0).writeDouble(0);
        buf.writeFloat(0f).writeFloat(0f).writeFloat(1f);
        return buf;
    }

    @Test
    void moreThanTheCapIsSentAsTheCap() {
        List<PerceptionDebugSnapshot.Sense> senses = new ArrayList<>();
        List<PerceptionDebugSnapshot.Stimulus> stimuli = new ArrayList<>();
        for (int i = 0; i < PerceptionDebugSnapshot.MAX_SENSES + 4; i++) {
            senses.add(new PerceptionDebugSnapshot.Sense("sense" + i, true, 8f, 10f, 45f, 0xFF00FF00));
            stimuli.add(new PerceptionDebugSnapshot.Stimulus("sense" + i, true, false, 0f, 1f, 0, 0, 0, 0xFF00FF00));
        }
        List<PerceptionDebugSnapshot.Known> known = new ArrayList<>();
        for (int i = 0; i < PerceptionDebugSnapshot.MAX_KNOWN + 4; i++) {
            known.add(new PerceptionDebugSnapshot.Known(i, "body" + i, true, false, stimuli));
        }

        PerceptionDebugSnapshot read = roundTrip(snapshot(senses, known, List.of()));

        assertEquals(PerceptionDebugSnapshot.MAX_SENSES, read.senses().size());
        assertEquals("sense0", read.senses().getFirst().id(), "the first ones kept, in order");
        assertEquals(PerceptionDebugSnapshot.MAX_KNOWN, read.known().size());
        assertEquals(
                PerceptionDebugSnapshot.MAX_SENSES,
                read.known().getFirst().stimuli().size());
    }

    @Test
    void aCountPastTheCapIsRefused() {
        ByteBuf senses = header();
        ByteBufCodecs.VAR_INT.encode(senses, PerceptionDebugSnapshot.MAX_SENSES + 1);
        assertThrows(DecoderException.class, () -> PerceptionDebugSnapshot.STREAM_CODEC.decode(senses));

        ByteBuf known = header();
        ByteBufCodecs.VAR_INT.encode(known, 0);
        ByteBufCodecs.VAR_INT.encode(known, PerceptionDebugSnapshot.MAX_KNOWN + 1);
        assertThrows(DecoderException.class, () -> PerceptionDebugSnapshot.STREAM_CODEC.decode(known));

        ByteBuf stimuli = header();
        ByteBufCodecs.VAR_INT.encode(stimuli, 0);
        ByteBufCodecs.VAR_INT.encode(stimuli, 1);
        ByteBufCodecs.VAR_INT.encode(stimuli, 7);
        ByteBufCodecs.STRING_UTF8.encode(stimuli, "body");
        stimuli.writeBoolean(true).writeBoolean(false);
        ByteBufCodecs.VAR_INT.encode(stimuli, PerceptionDebugSnapshot.MAX_SENSES + 1);
        assertThrows(DecoderException.class, () -> PerceptionDebugSnapshot.STREAM_CODEC.decode(stimuli));

        // refused too, not read short: reading fewer than were written leaves the rest of the bytes unread
        ByteBuf lines = header();
        ByteBufCodecs.VAR_INT.encode(lines, 0);
        ByteBufCodecs.VAR_INT.encode(lines, 0);
        ByteBufCodecs.VAR_INT.encode(lines, 0);
        ByteBufCodecs.VAR_LONG.encode(lines, 0L);
        ByteBufCodecs.VAR_INT.encode(lines, PerceptionDebugSnapshot.MAX_LEVEL_SENSES + 1);
        assertThrows(DecoderException.class, () -> PerceptionDebugSnapshot.STREAM_CODEC.decode(lines));
    }

    @Test
    void aLineCutAtTheCapKeepsASurrogatePairWhole() {
        String before = "a".repeat(PerceptionDebugSnapshot.MAX_LINE - 1);
        // the pair straddles the cap: its high half is the last char a plain cut would keep
        String line = before + Character.toString(0x1F600) + "tail";

        PerceptionDebugSnapshot read = roundTrip(snapshot(List.of(), List.of(), List.of(line)));

        assertEquals(before, read.levelSenses().getFirst(), "cut before the pair, not through it");

        String plain = "b".repeat(PerceptionDebugSnapshot.MAX_LINE + 10);
        assertEquals(
                "b".repeat(PerceptionDebugSnapshot.MAX_LINE),
                roundTrip(snapshot(List.of(), List.of(), List.of(plain)))
                        .levelSenses()
                        .getFirst(),
                "and anything else cut at the cap");
    }
}
