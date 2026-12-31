package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.*;
import org.jetbrains.annotations.Nullable;

/**
 * What gameplay decides and the graph cannot work out for itself, by name.
 *
 * <p>"Is rolling", "which weapon", "how charged" — decisions the server owns, that no amount of
 * looking at an entity would reveal, replicated to whoever draws it. A blueprint variable is fed by
 * whichever name matches; the graph cannot tell where a value came from, which is what keeps this
 * from becoming a second way to author a variable.
 *
 * <p>Only that: nothing derived from the entity. {@code Speed}, {@code Grounded}, {@code Direction}
 * and friends used to be computed here per frame, and were removed on purpose — a graph asks for
 * movement through the {@code es_movement} nodes, against a mover it names. The derived half chose
 * for everybody which questions a blueprint could ask, computed all of them for every entity whether
 * or not any graph read them, and overwrote every frame a variable an author had called
 * {@code Speed}, with nothing to say so.
 *
 * <p>Data plus its own wire form, and nothing else — no side, no graph, no entity. The codec is
 * here rather than beside it because the sort order in {@link #write} is what makes change
 * detection work, and a codec that lived elsewhere could be given a different one.
 *
 * <p>One table keyed by name, not one per Java primitive (doc 39 §4.2): a value carries the type it
 * was written as, so a new kind of value is a {@link Value} and not another map, and a name has one
 * type. With a map per primitive, {@code setFloat("x")} then {@code setBool("x")} left {@code x} in
 * two maps and {@link #applyTo} wrote both, the last by iteration order winning.
 */
public final class AnimContext {

    /**
     * One runtime value — the value a graph reads this frame, and nothing else.
     *
     * <p>Deliberately does not know what an author typed or what a save would write down (doc 39
     * §4.4). Those belong to the variable's declaration and to the component's override of it, which
     * are LDLib2's {@code VariableDeclarationModelBase} and {@code ScriptVariableKinds} respectively —
     * both already open to any type LDLib2 knows. Teaching this record about authored forms produced
     * a private enum classifying types by how they save, a third answer to a question that already
     * had one.
     *
     * <p>Which field is meaningful follows from the type's width: {@code numbers} holds one entry
     * per component, and a {@link VarType#isReference() width-zero} type carries {@code object}
     * instead.
     */
    public record Value(VarType type, float[] numbers, @Nullable Object object) {

        public static Value of(VarType type, float value) {
            return new Value(type, new float[] {value}, null);
        }

        /** A value that is an object rather than a bundle of numbers. */
        public static Value ofObject(VarType type, @Nullable Object object) {
            return new Value(type, NO_NUMBERS, object);
        }

        public float number() {
            return numbers.length == 0 ? 0f : numbers[0];
        }
    }

    private static final float[] NO_NUMBERS = new float[0];

    private final Map<String, Value> values = new LinkedHashMap<>();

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
        return set(name, Value.of(VarType.FLOAT, value));
    }

    public AnimContext setBool(String name, boolean value) {
        return set(name, Value.of(VarType.BOOL, value ? 1f : 0f));
    }

    public AnimContext setInt(String name, int value) {
        return set(name, Value.of(VarType.INT, value));
    }

    /** The general form: a value of any type, replacing whatever that name held. */
    public AnimContext set(String name, Value value) {
        values.put(name, value);
        version++;
        return this;
    }

    // ---- reading

    /**
     * The typed getters answer only for the type that was written: a name set as a bool read back
     * as a float is the fallback, not {@code 1.0}. A silent coercion here would be the map-per-type
     * mistake in the other direction.
     */
    public float getFloat(String name, float fallback) {
        return numberOf(name, VarType.FLOAT, fallback);
    }

    public boolean getBool(String name, boolean fallback) {
        return numberOf(name, VarType.BOOL, fallback ? 1f : 0f) > 0.5f;
    }

    public int getInt(String name, int fallback) {
        return (int) numberOf(name, VarType.INT, fallback);
    }

    private float numberOf(String name, VarType type, float fallback) {
        Value value = values.get(name);
        return value == null || !value.type().equals(type) ? fallback : value.number();
    }

    @Nullable
    public Value get(String name) {
        return values.get(name);
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public void clear() {
        version++;
        values.clear();
    }

    /** Copies every value out of {@code other} into this context. */
    public void mergeAuthored(AnimContext other) {
        version++;
        values.putAll(other.values);
    }

    // ---- the wire ----

    /**
     * The names the blueprint's author ticked "replicate" (design doc 39 §7).
     *
     * <p>Empty is the default and it means nothing goes. There used to be a fallback, null meaning
     * "every number goes" for blueprints written before the tick; it was removed because it made the
     * default depend on when the asset was last saved, so two blueprints in one editor disagreed
     * about a variable of the same type with nothing on screen to explain it. A variable reaches the
     * other client because an author said so — see {@code ExposedVariables#replicatedNames}.
     */
    private Set<String> replicated = Set.of();

    /** Told by whoever resolved the blueprint. */
    public void setReplicated(@Nullable Set<String> names) {
        this.replicated = names == null ? Set.of() : names;
    }

    /** Whether {@code name} is set and goes to the other copies: ticked Replicate, and of a type that can be sent. */
    public boolean replicates(String name) {
        Value value = values.get(name);
        if (value == null) {
            return false;
        }
        // An object only goes if something can encode it. The editor already refuses the tick for a
        // type that cannot be (EsVarTypes.canReplicate); this is the half that holds when a graph was
        // assembled in Java, and what keeps a live mover off the wire whatever anybody ticked.
        if (value.type().isReference() && !EsVariableCodec.canEncode(value.type())) {
            return false;
        }
        return replicated.contains(name);
    }

    /** Type tags. Values are the contract; do not renumber. */
    private static final byte FLOAT = 0;

    private static final byte BOOL = 1;
    private static final byte INT = 2;
    /**
     * A multi-component number: the type id, a component count, then that many floats.
     *
     * <p>The three scalar tags above carry no type id — a name and four bytes — because they are
     * what movement and gameplay write every tick and most of a block. This one costs a string,
     * and a vector variable is set a few times a fight, not sixty times a second.
     */
    private static final byte NUMBERS = 3;
    /**
     * A value that is not a number at all: the type id, then whatever LDLib2's accessor for it
     * encoded. What lets an asset reference — "which clip does this play" — be replicated.
     */
    private static final byte OPAQUE = 4;

    /**
     * Writes every replicated value, sorted by name.
     *
     * <p>The sort is load-bearing: the bytes are compared against what was last sent to decide
     * whether anything changed, so an unstable order would look like a change every tick and
     * replicate a character's whole animation state twenty times a second for ever.
     *
     * <p>A width-zero value goes as whatever LDLib2's accessor for its type encodes, and only when
     * there is one ({@code replicates}): an object id on the wire would name nothing on the other side.
     */
    public void write(ESStateOut buf) {
        List<String> names = new ArrayList<>(values.keySet());
        names.removeIf(name -> !replicates(name));
        Collections.sort(names);
        buf.varInt(names.size());
        for (String name : names) {
            Value value = values.get(name);
            buf.utf(name);
            if (value.type().isReference()) {
                buf.i8(OPAQUE);
                buf.utf(value.type().id());
                byte[] encoded = EsVariableCodec.encode(value.type(), value.object());
                buf.bytes(encoded, 0, encoded.length);
            } else if (value.type().width() > 1) {
                buf.i8(NUMBERS);
                buf.utf(value.type().id());
                buf.i8(value.numbers().length);
                for (float component : value.numbers()) {
                    buf.f32(component);
                }
            } else if (value.type().equals(VarType.BOOL)) {
                buf.i8(BOOL);
                buf.bool(value.number() > 0.5f);
            } else if (value.type().equals(VarType.INT)) {
                buf.i8(INT);
                buf.varInt((int) value.number());
            } else {
                buf.i8(FLOAT);
                buf.f32(value.number());
            }
        }
    }

    /** Merges what arrived. Additive: a name the sender did not mention keeps whatever it had. */
    public void read(ESStateIn buf) {
        int count = buf.varInt();
        for (int i = 0; i < count; i++) {
            String name = buf.utf();
            switch ((byte) buf.i8()) {
                case FLOAT -> setFloat(name, buf.f32());
                case BOOL -> setBool(name, buf.bool());
                case INT -> setInt(name, buf.varInt());
                case NUMBERS -> {
                    VarType type = EsVarTypes.recorded(buf.utf(), 0);
                    float[] components = new float[buf.i8()];
                    for (int c = 0; c < components.length; c++) {
                        components[c] = buf.f32();
                    }
                    // The width comes from the wire, not from the type: a reader whose copy of the
                    // mod defines it differently must still consume exactly what was written, or
                    // every value after this one is read out of the middle of this one.
                    set(
                            name,
                            new Value(
                                    type.width() == components.length
                                            ? type
                                            : EsVarTypes.recorded(type.id(), components.length),
                                    components,
                                    null));
                }
                case OPAQUE -> {
                    VarType type = EsVarTypes.recorded(buf.utf(), 0);
                    Object decoded = EsVariableCodec.decode(type, buf.bytes());
                    // A type this side cannot decode drops the value rather than guessing; the
                    // bytes are consumed above either way, so the rest of the block still parses.
                    if (decoded != null) {
                        set(name, Value.ofObject(type, decoded));
                    }
                }
                default -> {
                    return; // an unknown tag means the rest of this slot cannot be parsed
                }
            }
        }
    }

    // No skip(ESStateIn) for a reader whose graph is not up yet: the block travels as one
    // length-prefixed bytes() field (AnimationBlueprintComponent#readVariables), so a reader that
    // does not want it steps over it by the length, without knowing a single tag.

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
        for (var entry : values.entrySet()) {
            Value value = entry.getValue();
            if (value.type().isReference()) {
                // A null object writes nothing rather than clearing what the graph already had:
                // "the library has not answered yet" and "there is deliberately nothing here" reach
                // this the same way, and only one of them is an instruction.
                int refIndex = instance.refIndex(entry.getKey());
                if (refIndex >= 0 && value.object() != null) {
                    instance.setRef(refIndex, value.object());
                    written++;
                }
                continue;
            }
            int index = instance.paramIndex(entry.getKey());
            if (index < 0) {
                continue;
            }
            if (value.type().equals(VarType.BOOL)) {
                instance.setBool(index, value.number() > 0.5f);
            } else if (value.type().equals(VarType.INT)) {
                instance.setInt(index, (int) value.number());
            } else {
                instance.setFloat(index, value.number());
                int components = value.numbers().length;
                if (components > 1) {
                    // no further than the variable's own: the slot after it is the next variable's
                    components = Math.min(components, instance.paramWidth(entry.getKey()));
                    for (int i = 1; i < components; i++) {
                        instance.setFloat(index + i, value.numbers()[i]);
                    }
                }
            }
            written++;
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
        /** The first slot of the named variable, or {@code -1}. */
        int paramIndex(String name);

        /** How many slots the named variable has: three for a vector. Asked only of one {@link #paramIndex} found. */
        default int paramWidth(String name) {
            return 1;
        }

        void setFloat(int index, float value);

        void setBool(int index, boolean value);

        void setInt(int index, int value);

        /** Index into the reference lane, or {@code -1} — the width-zero half of the table. */
        int refIndex(String name);

        void setRef(int index, @Nullable Object value);
    }
}
