package com.lowdragmc.entitystudio.runtime.animation;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What gameplay decides and the graph reads by name (design doc 16 §2). */
class AnimContextTest {

    /** Records what a graph instance would have been told, without compiling a graph. */
    private static final class RecordingSink implements AnimContext.ParameterSink {
        private final Map<String, Integer> indices = new LinkedHashMap<>();
        final Map<String, Object> written = new LinkedHashMap<>();

        RecordingSink(String... params) {
            for (int i = 0; i < params.length; i++) {
                indices.put(params[i], i);
            }
        }

        private String nameOf(int index) {
            return indices.entrySet().stream().filter(e -> e.getValue() == index)
                    .map(Map.Entry::getKey).findFirst().orElseThrow();
        }

        @Override
        public int paramIndex(String name) {
            return indices.getOrDefault(name, -1);
        }

        @Override
        public void setFloat(int index, float value) {
            written.put(nameOf(index), value);
        }

        @Override
        public void setBool(int index, boolean value) {
            written.put(nameOf(index), value);
        }

        @Override
        public void setInt(int index, int value) {
            written.put(nameOf(index), value);
        }
    }

    @Test
    void valuesReachMatchingParameters() {
        AnimContext context = new AnimContext();
        context.setFloat("Charge", 4.5f)
                .setBool("IsRolling", true)
                .setInt("WeaponIndex", 2);
        RecordingSink sink = new RecordingSink("Charge", "IsRolling", "WeaponIndex");

        assertEquals(3, context.applyTo(sink));
        assertEquals(4.5f, sink.written.get("Charge"));
        assertEquals(true, sink.written.get("IsRolling"));
        assertEquals(2, sink.written.get("WeaponIndex"));
    }

    /**
     * One context serves every blueprint watching an entity, and a blueprint is entitled to care
     * about only some of what gameplay offers — an unmatched name is not an error.
     */
    @Test
    void unmatchedNamesAreIgnoredNotReported() {
        AnimContext context = new AnimContext();
        context.setFloat("Charge", 1f).setFloat("SomethingElse", 9f);
        RecordingSink sink = new RecordingSink("Charge");

        assertEquals(1, context.applyTo(sink));
        assertEquals(1f, sink.written.get("Charge"));
        assertFalse(sink.written.containsKey("SomethingElse"));
    }

    /** Replication merges authored values in; derived ones are recomputed locally each frame. */
    @Test
    void mergeAuthoredBringsValuesAcross() {
        AnimContext local = new AnimContext().setFloat("Charge", 3f);
        AnimContext fromServer = new AnimContext().setBool("IsRolling", true);

        local.mergeAuthored(fromServer);
        RecordingSink sink = new RecordingSink("Charge", "IsRolling", "Hit");
        local.applyTo(sink);

        assertEquals(3f, sink.written.get("Charge"));
        assertEquals(true, sink.written.get("IsRolling"));
    }

    @Test
    void latestWriteWins() {
        AnimContext context = new AnimContext();
        context.setFloat("Charge", 1f).setFloat("Charge", 7f);
        RecordingSink sink = new RecordingSink("Charge");

        context.applyTo(sink);
        assertEquals(7f, sink.written.get("Charge"));
    }

    @Test
    void theTableRoundTrips() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 3.5f).setBool("IsRolling", true).setInt("Combo", 2);

        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));

        assertEquals(3.5f, got.getFloat("Charge", -1f));
        assertEquals(true, got.getBool("IsRolling", false));
        assertEquals(2, got.getInt("Combo", -1));
    }

    /**
     * <b>The same table has to write the same bytes.</b>
     *
     * <p>The variable table travels as one opaque field, so "did it change" is answered by encoding
     * it and comparing — which means a write that varied would report a change every tick, send a
     * message every tick, and look completely correct while doing it.
     *
     * <p>What this pins is that the encoding does not depend on the order the values were set in.
     * It does <b>not</b> pin the sort in {@code writeSorted}: the tables are {@code HashMap}s, so
     * iteration order is a function of the key set alone and removing the sort changes nothing here
     * — verified by mutation. The sort is insurance against a table type or a key history that would
     * make that untrue, and the reason it is worth keeping is that the failure it prevents is a
     * message per entity per tick that looks entirely correct.
     */
    @Test
    void theSameTableWritesTheSameBytes() {
        AnimContext one = new AnimContext();
        one.setFloat("zzz", 1f).setFloat("aaa", 2f).setBool("mmm", true);
        AnimContext two = new AnimContext();
        two.setBool("mmm", true).setFloat("aaa", 2f).setFloat("zzz", 1f);

        var first = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        var second = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        one.write(first);
        two.write(second);
        org.junit.jupiter.api.Assertions.assertArrayEquals(first.toByteArray(),
                second.toByteArray(), "written in a different order, encoded the same");
    }

    /** A reader whose graph is not up yet consumes exactly the block and no more. */
    @Test
    void skippingConsumesExactlyTheBlock() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 3.5f).setInt("Combo", 2);

        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        wire.utf("after");

        var in = com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray());
        AnimContext.skip(in);
        assertEquals("after", in.utf(), "whatever follows the table is still framed correctly");
    }
}
