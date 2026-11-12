package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What gameplay decides and the graph reads by name (design doc 16 §2). */
class AnimContextTest {

    /**
     * A reference type, made rather than registered — there is no registry for one to go in any
     * more (design doc 39 §4.1), and none was ever needed: a reference type <i>is</i> its value
     * class.
     */
    private static final VarType LIVE = VarType.reference("test:live_thing", "Live", Object.class, 0xFF0000FF);

    /** Records what a graph instance would have been told, without compiling a graph. */
    private static final class RecordingSink implements AnimContext.ParameterSink {
        private final Map<String, Integer> indices = new LinkedHashMap<>();
        private final Map<String, Integer> refIndices = new LinkedHashMap<>();
        final Map<String, Object> written = new LinkedHashMap<>();

        RecordingSink(String... params) {
            for (int i = 0; i < params.length; i++) {
                indices.put(params[i], i);
            }
        }

        /** Declares reference-lane names; the float lane is what the constructor takes. */
        RecordingSink refs(String... names) {
            for (int i = 0; i < names.length; i++) {
                refIndices.put(names[i], i);
            }
            return this;
        }

        private String nameOf(int index) {
            return indices.entrySet().stream()
                    .filter(e -> e.getValue() == index)
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow();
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

        @Override
        public int refIndex(String name) {
            return refIndices.getOrDefault(name, -1);
        }

        @Override
        public void setRef(int index, Object value) {
            written.put(
                    refIndices.entrySet().stream()
                            .filter(e -> e.getValue() == index)
                            .map(Map.Entry::getKey)
                            .findFirst()
                            .orElseThrow(),
                    value);
        }
    }

    @Test
    void valuesReachMatchingParameters() {
        AnimContext context = new AnimContext();
        context.setFloat("Charge", 4.5f).setBool("IsRolling", true).setInt("WeaponIndex", 2);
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

    /**
     * <b>Only what the author ticked goes on the wire</b> (design doc 39 §7).
     *
     * <p>This is what takes the type constraint off every other variable: a value that never
     * crosses does not have to be encodable, so an untickable type is a perfectly good ABP
     * variable — it simply stays on the side that set it.
     */
    @Test
    void onlyTickedVariablesAreSent() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Armed", 1f).setFloat("Scratch", 9f);
        sent.setReplicated(java.util.Set.of("Armed"));

        AnimContext got = roundTrip(sent);
        assertEquals(1f, got.getFloat("Armed", -1f), "the ticked one arrived");
        assertEquals(-1f, got.getFloat("Scratch", -1f), "and the other one never left");
    }

    /**
     * ⚠️⚠️⚠️ <b>Nothing goes until an author ticks it — including a number, including a context
     * nobody has told anything.</b>
     *
     * <p>This used to be the opposite: untold meant "send every number", so that a blueprint written
     * before the tick existed kept replicating what it used to. That fallback is gone on purpose. It
     * made the default depend on <b>when the asset was last saved</b> — a blueprint the examples
     * regenerate replicated nothing and one loaded from an older file replicated everything, side by
     * side in one editor, with nothing on screen to say why. One rule now, and it is Unreal's.
     */
    @Test
    void nothingIsSentUntilSomebodyTicksIt() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 2f);

        assertEquals(
                -1f,
                roundTrip(sent).getFloat("Charge", -1f),
                "untold means untold: a number is not on the wire by being a number");

        sent.setReplicated(java.util.Set.of());
        assertEquals(-1f, roundTrip(sent).getFloat("Charge", -1f), "told 'nothing' is the same answer");

        sent.setReplicated(java.util.Set.of("Charge"));
        assertEquals(2f, roundTrip(sent).getFloat("Charge", -1f), "and it goes as soon as it is asked for");
    }

    /**
     * <b>A vector keeps every component</b> (design doc 39 §7, wire tag 3).
     *
     * <p>⚠️ The component that matters is the <b>last</b> one. The three scalar tags carry
     * {@code numbers[0]} and nothing else, so a vector written through one of those arrives with
     * its X intact and its Y and Z as zero — which looks like a working value right up until the
     * character faces the wrong way.
     */
    @Test
    void aVectorKeepsEveryComponentAcrossTheWire() {
        AnimContext sent = new AnimContext();
        sent.set("Facing", new AnimContext.Value(VarType.VECTOR, new float[] {0.25f, -2f, 1f}, null));
        sent.setReplicated(java.util.Set.of("Facing"));

        AnimContext.Value got = roundTrip(sent).get("Facing");
        assertNotNull(got, "the vector arrived");
        assertEquals(VarType.VECTOR, got.type(), "as a vector, not as a float");
        assertEquals(0.25f, got.numbers()[0]);
        assertEquals(-2f, got.numbers()[1]);
        assertEquals(1f, got.numbers()[2], "and the last component is the one a scalar tag loses");
    }

    /**
     * A reader whose graph is not up yet consumes a <b>vector</b> exactly, too.
     *
     * <p>Its length is on the wire rather than taken from the type, so a reader that has never
     * heard of the type still steps over precisely as many floats as were written — getting this
     * wrong does not lose one value, it reads every value after it out of the middle of this one.
     */
    @Test
    void aValueAfterAVectorIsStillReadCorrectly() {
        AnimContext sent = new AnimContext();
        sent.set("Facing", new AnimContext.Value(VarType.VECTOR, new float[] {1f, 2f, 3f}, null));
        sent.setFloat("zAfter", 7.5f); // sorts after "Facing", so it really does follow it
        sent.setReplicated(java.util.Set.of("Facing", "zAfter"));

        assertEquals(
                7.5f,
                roundTrip(sent).getFloat("zAfter", -1f),
                "the reader consumed exactly the vector's components and no more");
    }

    private static AnimContext roundTrip(AnimContext sent) {
        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));
        return got;
    }

    @Test
    void theTableRoundTrips() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 3.5f).setBool("IsRolling", true).setInt("Combo", 2);
        // ⚠️ Asked for by name, because nothing is on the wire by default any more. This test is
        // about the encoding — that a float, a bool and an int survive the trip — so it ticks all
        // three rather than measuring the gate, which nothingIsSentUntilSomebodyTicksIt does.
        sent.setReplicated(java.util.Set.of("Charge", "IsRolling", "Combo"));

        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));

        assertEquals(3.5f, got.getFloat("Charge", -1f));
        assertEquals(true, got.getBool("IsRolling", false));
        assertEquals(2, got.getInt("Combo", -1));
    }

    /**
     * ⚠️ <b>An object-valued variable is not written at all</b> — this table is the <i>runtime</i>
     * value and an object id would name nothing on the other side (doc 39 §4.4).
     *
     * <p>This is not the same question as "can this variable be authored on a component and
     * saved": that is the override layer, which is {@code ScriptVariableKinds} over the
     * declaration's own codec, and it does not travel through here.
     */
    @Test
    void anObjectValueIsNeverWritten() {
        AnimContext sent = new AnimContext();
        sent.set("Target", AnimContext.Value.ofObject(LIVE, new Object()));
        sent.setFloat("Speed", 1f);
        // ⚠️ BOTH ticked, which is the whole point: the author asked for the object as loudly as for
        // the float, and it still does not go — nothing in this process has a form to send. A test
        // that ticked only Speed would pass whether or not the guard existed.
        sent.setReplicated(java.util.Set.of("Target", "Speed"));

        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));

        assertNull(got.get("Target"), "an object of this process has no form to send");
        assertEquals(1f, got.getFloat("Speed", -1f), "and it did not derail the rest of the block");
    }

    /** An object value reaches the instance's reference lane, not the float block. */
    @Test
    void anObjectValueIsAppliedThroughTheReferenceLane() {
        Object live = new Object();
        AnimContext context = new AnimContext();
        context.set("Walk", AnimContext.Value.ofObject(LIVE, live));

        RecordingSink sink = new RecordingSink("Speed").refs("Walk");
        assertEquals(1, context.applyTo(sink));
        assertEquals(live, sink.written.get("Walk"));
    }

    /**
     * ⚠️ A variable whose object nothing has supplied yet writes <b>nothing</b> rather than
     * clearing what the graph already had — "the library has not answered" and "there is
     * deliberately nothing here" arrive the same way, and only one of them is an instruction.
     */
    @Test
    void anAbsentObjectWritesNothing() {
        AnimContext context = new AnimContext();
        context.set("Walk", AnimContext.Value.ofObject(LIVE, null));

        RecordingSink sink = new RecordingSink("Speed").refs("Walk");
        assertEquals(0, context.applyTo(sink));
        assertEquals(Map.of(), sink.written);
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
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                first.toByteArray(), second.toByteArray(), "written in a different order, encoded the same");
    }
}
