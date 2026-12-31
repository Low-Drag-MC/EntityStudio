package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** What gameplay decides and the graph reads by name (design doc 16 §2). */
class AnimContextTest {

    /** A reference type, made rather than registered: there is no registry for one (design doc 39 §4.1). */
    private static final VarType LIVE = VarType.reference("test:live_thing", "Live", Object.class, 0xFF0000FF);

    /** Records what a graph instance would have been told, without compiling a graph. */
    private static final class RecordingSink implements AnimContext.ParameterSink {
        private final Map<String, Integer> indices = new LinkedHashMap<>();
        private final Map<String, Integer> refIndices = new LinkedHashMap<>();
        private final Map<String, Integer> widths = new LinkedHashMap<>();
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

        /** Makes {@code name}, the last declared, a variable of {@code width} slots: its second is {@code name[1]}. */
        RecordingSink wide(String name, int width, String... after) {
            widths.put(name, width);
            int next = indices.get(name) + 1;
            for (int i = 1; i < width; i++) {
                indices.put(name + "[" + i + "]", next++);
            }
            for (String each : after) {
                indices.put(each, next++);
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
        public int paramWidth(String name) {
            return widths.getOrDefault(name, 1);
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

    private static AnimContext.Value vector(float x, float y, float z) {
        return new AnimContext.Value(VarType.VECTOR, new float[] {x, y, z}, null);
    }

    @Test
    void aVectorReachesEveryComponentOfAVector() {
        AnimContext context = new AnimContext().set("Aim", vector(1f, 2f, 3f));
        RecordingSink sink = new RecordingSink("Aim").wide("Aim", 3, "Speed");

        assertEquals(1, context.applyTo(sink));
        assertEquals(Map.of("Aim", 1f, "Aim[1]", 2f, "Aim[2]", 3f), sink.written);
    }

    /** A blueprint may declare the name narrower or wider than gameplay sends it. */
    @Test
    void aVectorNeverRunsIntoTheNextVariable() {
        RecordingSink narrow = new RecordingSink("Aim", "Speed");
        assertEquals(1, new AnimContext().set("Aim", vector(1f, 2f, 3f)).applyTo(narrow));
        assertEquals(Map.of("Aim", 1f), narrow.written);

        RecordingSink wide = new RecordingSink("Aim").wide("Aim", 3, "Speed");
        assertEquals(1, new AnimContext().setFloat("Aim", 4f).applyTo(wide));
        assertEquals(Map.of("Aim", 4f), wide.written);
    }

    /**
     * One context serves every blueprint watching an entity, and a blueprint may care about only some of what
     * gameplay offers: an unmatched name is not an error.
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
     * Only what the author ticked goes on the wire (design doc 39 §7). That takes the type constraint off every other
     * variable: a value that never crosses need not be encodable, so an untickable type is a fine ABP variable that
     * stays on the side that set it.
     */
    @Test
    void onlyTickedVariablesAreSent() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Armed", 1f).setFloat("Scratch", 9f);
        sent.setReplicated(Set.of("Armed"));

        AnimContext got = roundTrip(sent);
        assertEquals(1f, got.getFloat("Armed", -1f), "the ticked one arrived");
        assertEquals(-1f, got.getFloat("Scratch", -1f), "and the other one never left");
    }

    /**
     * Nothing goes until an author ticks it, including a number, including a context nobody has told anything.
     *
     * <p>Untold used to mean "send every number", for blueprints written before the tick existed. That fallback was
     * removed on purpose: it made the default depend on when the asset was last saved, so two blueprints side by side
     * in one editor disagreed with nothing on screen to say why. One rule now, and it is Unreal's.
     */
    @Test
    void nothingIsSentUntilSomebodyTicksIt() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 2f);

        assertEquals(
                -1f,
                roundTrip(sent).getFloat("Charge", -1f),
                "untold means untold: a number is not on the wire by being a number");

        sent.setReplicated(Set.of());
        assertEquals(-1f, roundTrip(sent).getFloat("Charge", -1f), "told 'nothing' is the same answer");

        sent.setReplicated(Set.of("Charge"));
        assertEquals(2f, roundTrip(sent).getFloat("Charge", -1f), "and it goes as soon as it is asked for");
    }

    /**
     * A vector keeps every component (design doc 39 §7, wire tag 3). The component that matters is the last one: the
     * three scalar tags carry {@code numbers[0]} only, so a vector written through one arrives with X intact and Y, Z
     * zero, which looks like a working value until the character faces the wrong way.
     */
    @Test
    void aVectorKeepsEveryComponentAcrossTheWire() {
        AnimContext sent = new AnimContext();
        sent.set("Facing", new AnimContext.Value(VarType.VECTOR, new float[] {0.25f, -2f, 1f}, null));
        sent.setReplicated(Set.of("Facing"));

        AnimContext.Value got = roundTrip(sent).get("Facing");
        assertNotNull(got, "the vector arrived");
        assertEquals(VarType.VECTOR, got.type(), "as a vector, not as a float");
        assertEquals(0.25f, got.numbers()[0]);
        assertEquals(-2f, got.numbers()[1]);
        assertEquals(1f, got.numbers()[2], "and the last component is the one a scalar tag loses");
    }

    /**
     * A reader whose graph is not up yet consumes a vector exactly, too. Its length is on the wire rather than taken
     * from the type, so a reader that has never heard of the type steps over exactly the floats written; getting it
     * wrong reads every value after it out of the middle of this one.
     */
    @Test
    void aValueAfterAVectorIsStillReadCorrectly() {
        AnimContext sent = new AnimContext();
        sent.set("Facing", new AnimContext.Value(VarType.VECTOR, new float[] {1f, 2f, 3f}, null));
        sent.setFloat("zAfter", 7.5f); // sorts after "Facing", so it really does follow it
        sent.setReplicated(Set.of("Facing", "zAfter"));

        assertEquals(
                7.5f,
                roundTrip(sent).getFloat("zAfter", -1f),
                "the reader consumed exactly the vector's components and no more");
    }

    private static AnimContext roundTrip(AnimContext sent) {
        var wire = new ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(ESStateBytes.reading(wire.toByteArray()));
        return got;
    }

    @Test
    void theTableRoundTrips() {
        AnimContext sent = new AnimContext();
        sent.setFloat("Charge", 3.5f).setBool("IsRolling", true).setInt("Combo", 2);
        // Ticked by name, since nothing is on the wire by default; this test is about the encoding, the gate is
        // nothingIsSentUntilSomebodyTicksIt's.
        sent.setReplicated(Set.of("Charge", "IsRolling", "Combo"));

        var wire = new ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(ESStateBytes.reading(wire.toByteArray()));

        assertEquals(3.5f, got.getFloat("Charge", -1f));
        assertEquals(true, got.getBool("IsRolling", false));
        assertEquals(2, got.getInt("Combo", -1));
    }

    /**
     * An object-valued variable is not written at all: this table is the runtime value, and an object id would name
     * nothing on the other side (doc 39 §4.4). Not the same question as "can it be authored on a component and
     * saved": that is the override layer ({@code ScriptVariableKinds} over the declaration's own codec), which does
     * not travel through here.
     */
    @Test
    void anObjectValueIsNeverWritten() {
        AnimContext sent = new AnimContext();
        sent.set("Target", AnimContext.Value.ofObject(LIVE, new Object()));
        sent.setFloat("Speed", 1f);
        // Both ticked: the object still does not go. Ticking only Speed would pass whether or not the guard existed.
        sent.setReplicated(Set.of("Target", "Speed"));

        var wire = new ESStateBytes();
        sent.write(wire);
        AnimContext got = new AnimContext();
        got.read(ESStateBytes.reading(wire.toByteArray()));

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
     * A variable whose object nothing has supplied yet writes nothing rather than clearing what the graph already
     * had: "the library has not answered" and "deliberately nothing here" arrive the same way, and only one of them
     * is an instruction.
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
     * The same table has to write the same bytes, whatever order the values were set in. "Did it change" is answered
     * by encoding and comparing, so a write that varied would send a message every tick and look entirely correct.
     * The values are kept in insertion order, so the sort in {@link AnimContext#write} is what makes this hold.
     */
    @Test
    void theSameTableWritesTheSameBytes() {
        // replicated, or both write an empty block and match whatever the order
        Set<String> all = Set.of("zzz", "aaa", "mmm");
        AnimContext one = new AnimContext();
        one.setReplicated(all);
        one.setFloat("zzz", 1f).setFloat("aaa", 2f).setBool("mmm", true);
        AnimContext two = new AnimContext();
        two.setReplicated(all);
        two.setBool("mmm", true).setFloat("aaa", 2f).setFloat("zzz", 1f);

        var first = new ESStateBytes();
        var second = new ESStateBytes();
        one.write(first);
        two.write(second);
        Assertions.assertArrayEquals(
                first.toByteArray(), second.toByteArray(), "written in a different order, encoded the same");

        AnimContext back = new AnimContext();
        back.read(ESStateBytes.reading(first.toByteArray()));
        assertEquals(1f, back.getFloat("zzz", 0f), "and the block holds the values, not nothing");
        assertEquals(2f, back.getFloat("aaa", 0f));
        assertEquals(true, back.getBool("mmm", false));
    }
}
