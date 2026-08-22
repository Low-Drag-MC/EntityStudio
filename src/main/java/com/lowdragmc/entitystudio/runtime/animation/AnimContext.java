package com.lowdragmc.entitystudio.runtime.animation;

import java.util.HashMap;
import java.util.Map;

/**
 * <b>What gameplay decides and the graph cannot work out for itself</b>, by name.
 *
 * <p>"Is rolling", "which weapon", "how charged" — decisions the server owns, that no amount of
 * looking at an entity would reveal, replicated to whoever draws it. A blueprint variable is fed by
 * whichever name matches; the graph cannot tell where a value came from, which is what keeps this
 * from becoming a second way to author a variable.
 *
 * <p><b>Only that.</b> This used to carry a second kind alongside — {@code Speed},
 * {@code Grounded}, {@code Direction} and friends, derived per frame from the entity by an
 * {@code EntityAnimHost}. They are gone, and the deletion is the point rather than a tidy-up: a
 * graph now asks for movement through the {@code es_movement} nodes, against a mover it names. What
 * the derived half cost was that <i>we</i> chose, once, for everybody, which questions a blueprint
 * was allowed to ask and what the answers were called — and it computed all of them for every
 * entity whether or not any graph read them. It also quietly outranked the graph: a variable an
 * author called {@code Speed} was overwritten every frame by our derivation, so the author's own
 * wiring did nothing and nothing said so.
 *
 * <p>Data plus its own wire form, and nothing else — no side, no graph, no entity. The codec is
 * here rather than beside it because the sort order in {@link #write} is what makes change
 * detection work, and a codec that lived elsewhere could be given a different one.
 */
public final class AnimContext {

    private final Map<String, Float> floats = new HashMap<>();
    private final Map<String, Boolean> bools = new HashMap<>();
    private final Map<String, Integer> ints = new HashMap<>();

    /**
     * Bumped by every write, so a holder can tell whether anything changed without comparing maps.
     *
     * <p>A counter rather than a dirty flag because the reader is not the writer: the component that
     * replicates this compares the number against what it last published, so it cannot be left
     * standing by somebody who forgot to clear it.
     */
    private int version;

    public int version() {
        return version;
    }

    // ---- writing

    public AnimContext setFloat(String name, float value) {
        floats.put(name, value);
        version++;
        return this;
    }

    public AnimContext setBool(String name, boolean value) {
        bools.put(name, value);
        version++;
        return this;
    }

    public AnimContext setInt(String name, int value) {
        ints.put(name, value);
        version++;
        return this;
    }

    // ---- reading (hosts derive from these, tests assert on them)

    public float getFloat(String name, float fallback) {
        Float value = floats.get(name);
        return value == null ? fallback : value;
    }

    public boolean getBool(String name, boolean fallback) {
        Boolean value = bools.get(name);
        return value == null ? fallback : value;
    }

    public int getInt(String name, int fallback) {
        Integer value = ints.get(name);
        return value == null ? fallback : value;
    }

    public boolean isEmpty() {
        return floats.isEmpty() && bools.isEmpty() && ints.isEmpty();
    }

    public void clear() {
        version++;
        floats.clear();
        bools.clear();
        ints.clear();
    }

    /** Copies every value out of {@code other} into this context. */
    public void mergeAuthored(AnimContext other) {
        version++;
        floats.putAll(other.floats);
        bools.putAll(other.bools);
        ints.putAll(other.ints);
    }

    // ---- the wire ----

    /** Type tags, so one buffer can carry all three kinds. Values are the contract; do not renumber. */
    private static final byte FLOAT = 0;
    private static final byte BOOL = 1;
    private static final byte INT = 2;

    /**
     * Writes every value, sorted by name.
     *
     * <p><b>Sorted, and that is load-bearing.</b> The bytes are compared against what was last sent
     * to decide whether anything changed, so an unstable order would look like a change every tick
     * and replicate a character's whole animation state twenty times a second for ever.
     */
    public void write(com.lowdragmc.entitystudio.core.state.ESStateOut buf) {
        buf.varInt(floats.size() + bools.size() + ints.size());
        writeSorted(buf, floats, FLOAT, (b, v) -> b.f32((Float) v));
        writeSorted(buf, bools, BOOL, (b, v) -> b.bool((Boolean) v));
        writeSorted(buf, ints, INT, (b, v) -> b.varInt((Integer) v));
    }

    private static void writeSorted(com.lowdragmc.entitystudio.core.state.ESStateOut buf,
                                    Map<String, ?> values, byte tag,
                                    java.util.function.BiConsumer<com.lowdragmc.entitystudio.core.state.ESStateOut, Object> write) {
        if (values.isEmpty()) {
            return;
        }
        java.util.List<String> names = new java.util.ArrayList<>(values.keySet());
        java.util.Collections.sort(names);
        for (String name : names) {
            buf.utf(name);
            buf.i8(tag);
            write.accept(buf, values.get(name));
        }
    }

    /** Merges what arrived. Additive: a name the sender did not mention keeps whatever it had. */
    public void read(com.lowdragmc.entitystudio.core.state.ESStateIn buf) {
        int count = buf.varInt();
        for (int i = 0; i < count; i++) {
            String name = buf.utf();
            switch ((byte) buf.i8()) {
                case FLOAT -> setFloat(name, buf.f32());
                case BOOL -> setBool(name, buf.bool());
                case INT -> setInt(name, buf.varInt());
                default -> {
                    return;   // an unknown tag means the rest of this slot cannot be parsed
                }
            }
        }
    }

    /** Consumes a written block without applying it — for a reader whose graph is not up yet. */
    public static void skip(com.lowdragmc.entitystudio.core.state.ESStateIn buf) {
        int count = buf.varInt();
        for (int i = 0; i < count; i++) {
            buf.utf();
            switch ((byte) buf.i8()) {
                case FLOAT -> buf.f32();
                case BOOL -> buf.bool();
                case INT -> buf.varInt();
                default -> {
                    return;
                }
            }
        }
    }

    // ---- applying

    /**
     * Writes every value whose name matches a parameter of {@code instance}.
     *
     * <p>Names that no parameter answers to are ignored rather than reported: a context is shared
     * by every blueprint watching an entity, and a blueprint is entitled to care about only some
     * of what the host offers.
     *
     * @return how many parameters were written
     */
    public int applyTo(ParameterSink instance) {
        int written = 0;
        for (var entry : floats.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setFloat(index, entry.getValue());
                written++;
            }
        }
        for (var entry : bools.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setBool(index, entry.getValue());
                written++;
            }
        }
        for (var entry : ints.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setInt(index, entry.getValue());
                written++;
            }
        }
        return written;
    }

    /**
     * What {@link #applyTo} needs of a graph instance.
     *
     * <p>An interface rather than {@code AnimGraphInstance} directly so this class stays free of
     * the animation graph — and so tests can assert on writes without compiling a graph.
     */
    public interface ParameterSink {
        int paramIndex(String name);

        void setFloat(int index, float value);

        void setBool(int index, boolean value);

        void setInt(int index, int value);
    }
}
