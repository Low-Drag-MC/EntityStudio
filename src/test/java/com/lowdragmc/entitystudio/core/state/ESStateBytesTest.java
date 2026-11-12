package com.lowdragmc.entitystudio.core.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The one sink and source everything encodes through.
 *
 * <p>Pure Java, which is the reason it exists as its own type rather than as {@code FriendlyByteBuf}
 * — a {@code core} value declares its own wire format, and the exact bytes are assertable without a
 * game running.
 */
class ESStateBytesTest {

    @Test
    void everyKindRoundTrips() {
        ESStateBytes buffer = new ESStateBytes(8);
        buffer.bool(true);
        buffer.i8(-3);
        buffer.i16(-31000);
        buffer.i32(Integer.MIN_VALUE);
        buffer.varInt(300);
        buffer.varLong(1L << 40);
        buffer.f32(-1.25f);
        buffer.f64(Math.PI);
        buffer.utf("es:walking");
        buffer.bytes(new byte[] {1, 2, 3}, 0, 3);

        ESStateBytes in = ESStateBytes.reading(buffer.toByteArray());
        assertTrue(in.bool());
        assertEquals(-3, in.i8());
        assertEquals(-31000, (short) in.i16());
        assertEquals(Integer.MIN_VALUE, in.i32());
        assertEquals(300, in.varInt());
        assertEquals(1L << 40, in.varLong());
        assertEquals(-1.25f, in.f32());
        assertEquals(Math.PI, in.f64());
        assertEquals("es:walking", in.utf());
        assertEquals(3, in.bytes().length);
        assertEquals(0, in.remaining(), "and nothing was left over");
    }

    /** A count or an index below 128 has to be one byte, or the mask scheme buys nothing. */
    @Test
    void smallValuesAreOneByte() {
        ESStateBytes buffer = new ESStateBytes(8);
        buffer.varInt(127);
        assertEquals(1, buffer.size());
        buffer.clear();
        buffer.varInt(128);
        assertEquals(2, buffer.size());
    }

    /**
     * <b>A read may not leave its frame.</b>
     *
     * <p>The frame is a slot's length prefix, and it is what stops one component that decodes badly
     * from consuming the next one's bytes — the failure that has no exception and no log, only a
     * component several slots later holding somebody else's values.
     */
    @Test
    void aReadCannotLeaveItsFrame() {
        ESStateBytes buffer = new ESStateBytes(8);
        buffer.i32(0x01020304);
        buffer.i32(0x05060708);

        ESStateBytes in = ESStateBytes.reading(buffer.toByteArray());
        int frame = in.pushLimit(4);
        assertEquals(0x01020304, in.i32());
        assertEquals(0, in.remaining());
        assertEquals(0, in.i32(), "past the end of the frame reads as nothing, not as the next one");
        in.popLimit(frame);
        in.readerIndex(4);
        assertEquals(0x05060708, in.i32(), "and the next frame is intact");
    }

    @Test
    void contentEqualsComparesWhatWasWritten() {
        ESStateBytes buffer = new ESStateBytes(8);
        buffer.utf("a");
        byte[] snapshot = buffer.toByteArray();
        assertTrue(buffer.contentEquals(snapshot));

        buffer.clear();
        buffer.utf("b");
        assertFalse(buffer.contentEquals(snapshot));
        assertFalse(buffer.contentEquals(null), "never published is never equal");
    }
}
