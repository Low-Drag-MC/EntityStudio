package com.lowdragmc.entitystudio.core.rpc;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link RpcArgs}: every type survives the wire, and a caller's slip becomes a default, not a throw. */
class RpcArgsTest {

    private static Object[] roundTrip(RpcArgs args, Object... values) {
        ESStateBytes out = new ESStateBytes();
        args.write(out, values);
        return args.read(ESStateBytes.reading(out.toByteArray()));
    }

    @Test
    void everyTypeRoundTrips() {
        CompoundTag tag = new CompoundTag();
        tag.putString("part", "left");
        tag.putInt("n", 3);
        RpcArgs args = RpcArgs.of(RpcArgType.BOOL, RpcArgType.INT, RpcArgType.LONG, RpcArgType.FLOAT,
                RpcArgType.DOUBLE, RpcArgType.STRING, RpcArgType.VEC3, RpcArgType.NBT);
        Object[] back = roundTrip(args, true, -12345, 1L << 40, 1.5f, 2.25d, "héllo", new Vector3f(1, 2, 3), tag);
        assertEquals(true, back[0]);
        assertEquals(-12345, back[1]);
        assertEquals(1L << 40, back[2]);
        assertEquals(1.5f, back[3]);
        assertEquals(2.25d, back[4]);
        assertEquals("héllo", back[5]);
        assertEquals(new Vector3f(1, 2, 3), back[6]);
        assertEquals(tag, back[7]);
        assertNotSame(tag, back[7], "a copy, as it would be on the other end");
    }

    /** A missing or mistyped value goes out as the type's fallback; a number of the wrong width is widened. */
    @Test
    void aSlipBecomesADefaultRatherThanAThrow() {
        RpcArgs args = RpcArgs.of(RpcArgType.INT, RpcArgType.FLOAT, RpcArgType.STRING, RpcArgType.VEC3, RpcArgType.NBT);
        Object[] back = roundTrip(args, 2.0f, 3, null);
        assertEquals(2, back[0], "a float where an int was declared is truncated, not refused");
        assertEquals(3f, back[1], "an int where a float was declared is widened");
        assertEquals("", back[2], "nothing where a string was declared is the empty string");
        assertEquals(new Vector3f(), back[3]);
        assertTrue(back[4] instanceof CompoundTag t && t.isEmpty());
    }

    /**
     * ⚠️ A compound that does not decode reads as an empty one rather than throwing — this runs
     * inside the packet handler, where every other refusal on the path is a log line and a dropped
     * call, not an exception on the network thread. Nothing else reaches that arm: the "slip" test
     * above exercises the <b>write</b>-side fallback, where the bad value never gets as far as NBT.
     */
    @Test
    void aCompoundThatDoesNotDecodeReadsAsEmptyAndDoesNotEatTheRestOfTheFrame() {
        RpcArgs args = RpcArgs.of(RpcArgType.NBT, RpcArgType.STRING);
        ESStateBytes out = new ESStateBytes();
        out.bytes(new byte[]{9, 9, 9, 9}, 0, 4);   // a length-prefixed blob that is not NBT
        out.utf("after");

        Object[] back = args.read(ESStateBytes.reading(out.toByteArray()));

        assertTrue(back[0] instanceof CompoundTag t && t.isEmpty());
        assertEquals("after", back[1], "and the argument behind it still decoded: the frame is intact");
    }

    @Test
    void noArgumentsWriteNothing() {
        ESStateBytes out = new ESStateBytes();
        RpcArgs.NONE.write(out, new Object[0]);
        assertEquals(0, out.size());
        assertEquals(0, RpcArgs.NONE.read(ESStateBytes.reading(out.toByteArray())).length);
        assertTrue(RpcArgs.of().isEmpty());
    }

    /** Two lists that differ in a type differ in their digest, so a mismatch cannot be misread. */
    @Test
    void theDigestTellsListsApart() {
        assertEquals(RpcArgs.of(RpcArgType.INT).digest(), RpcArgs.of(RpcArgType.INT).digest());
        assertTrue(RpcArgs.of(RpcArgType.INT).digest() != RpcArgs.of(RpcArgType.LONG).digest());
        assertTrue(RpcArgs.of(RpcArgType.INT, RpcArgType.STRING).digest()
                != RpcArgs.of(RpcArgType.STRING, RpcArgType.INT).digest());
    }
}
