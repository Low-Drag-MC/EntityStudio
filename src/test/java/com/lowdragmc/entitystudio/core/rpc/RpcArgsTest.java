package com.lowdragmc.entitystudio.core.rpc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link RpcArgs}: every type survives the wire, and a caller's slip becomes a default, not a throw. */
class RpcArgsTest {

    /** The stand-in add-on type; see {@link #polar()}. */
    private static final String POLAR_ID = "estest:polar";

    /** Registered on first use and reused after — the registry is process-wide and has no undo. */
    private static synchronized RpcArgType polar() {
        RpcArgType existing = RpcArgTypes.byId(POLAR_ID);
        if (existing != null) {
            return existing;
        }
        return RpcArgTypes.register(
                POLAR_ID,
                float[].class,
                new float[] {0f, 0f},
                value -> ((float[]) value).clone(),
                null,
                (out, value) -> {
                    float[] v = (float[]) value;
                    out.f32(v[0]);
                    out.f32(v[1]);
                },
                in -> new float[] {in.f32(), in.f32()});
    }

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
        RpcArgs args = RpcArgs.of(
                RpcArgTypes.BOOL,
                RpcArgTypes.INT,
                RpcArgTypes.LONG,
                RpcArgTypes.FLOAT,
                RpcArgTypes.DOUBLE,
                RpcArgTypes.STRING,
                RpcArgTypes.VEC3,
                RpcArgTypes.NBT);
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

    /**
     * The types are a registry, so an add-on's own crosses the wire like a built-in — the whole
     * point of the change. Registered here rather than mocked: the registry is the thing under test.
     *
     * <p>⚠️ Registered <b>once</b> for the whole JVM. The registry is process-wide and has no
     * unregister — a fixture that added its own on every call threw the second time the class ran
     * in one JVM, and left the count off for anything else that reads {@code all()}.
     */
    @Test
    void aTypeAnAddOnRegisteredCrossesLikeAnyOther() {
        RpcArgType polar = polar();
        assertSame(polar, RpcArgTypes.byId(POLAR_ID));
        Object[] back = roundTrip(RpcArgs.of(polar, RpcArgTypes.INT), new float[] {1.5f, -2.5f}, 7);
        assertArrayEquals(new float[] {1.5f, -2.5f}, (float[]) back[0]);
        assertEquals(7, back[1]);
    }

    /**
     * ⚠️ The digest folds the type's <b>id</b>. Folding a registration index instead would make two
     * sides with different mod sets disagree about a declaration they both hold, and a digest
     * mismatch drops every remote call on the entity.
     */
    @Test
    void theDigestIsTheIdsAndNotTheRegistrationOrder() {
        // what the OTHER side computes from the same declaration, holding none of the same objects
        assertEquals(17 * 31 + "int".hashCode(), RpcArgs.of(RpcArgTypes.INT).digest());
        assertEquals(
                17 * 31 * 31 + "int".hashCode() * 31 + "vec3".hashCode(),
                RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.VEC3).digest());
    }

    /** A missing or mistyped value goes out as the type's fallback; a number of the wrong width is widened. */
    @Test
    void aSlipBecomesADefaultRatherThanAThrow() {
        RpcArgs args =
                RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.FLOAT, RpcArgTypes.STRING, RpcArgTypes.VEC3, RpcArgTypes.NBT);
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
        RpcArgs args = RpcArgs.of(RpcArgTypes.NBT, RpcArgTypes.STRING);
        ESStateBytes out = new ESStateBytes();
        out.bytes(new byte[] {9, 9, 9, 9}, 0, 4); // a length-prefixed blob that is not NBT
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
        assertEquals(
                RpcArgs.of(RpcArgTypes.INT).digest(),
                RpcArgs.of(RpcArgTypes.INT).digest());
        assertTrue(RpcArgs.of(RpcArgTypes.INT).digest()
                != RpcArgs.of(RpcArgTypes.LONG).digest());
        assertTrue(RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.STRING).digest()
                != RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.INT).digest());
    }
}
