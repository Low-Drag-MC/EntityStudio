package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The type of a blueprint variable or an expression wire.
 *
 * <p>Not an enum, deliberately. Every other extension point in this codebase is a registry —
 * components, prefab assets, inspector fields, native functions — and a mod adds to them without
 * touching us. This was the one place that was still a closed list, which meant a quaternion or a
 * colour cost an edit to {@code core} despite costing the machine <b>nothing</b>: the runtime
 * stores a value as {@link #width()} consecutive floats, so any fixed-width bundle of numbers
 * already fits the parameter block, the register machine and the wire protocol as they stand.
 *
 * <p>What still does <b>not</b> fit is anything that is not a number — a string, an entity
 * reference, a variable-length array. Those need a second storage lane next to the float block and
 * are a separate decision (see the roadmap); this class is only about opening the numeric half.
 *
 * <p>The registry lives on this class rather than beside it so that {@code VarType.FLOAT} still
 * reads the way it did when this was an enum — opening the list should not make the common case
 * wordier.
 */
public final class VarType {

    /** Insertion-ordered: it decides the order of the editor's type dropdown. */
    private static final Map<String, VarType> REGISTRY = new LinkedHashMap<>();

    /**
     * How a value is edited and stepped, which is the only thing the runtime cannot infer from a
     * width. Everything is floats underneath — this says how to present and round them.
     */
    public enum Kind {
        /** Free-running numbers: a plain field per component. */
        CONTINUOUS,
        /** Whole numbers; the editor steps by 1 and truncates. Exact up to 2^24. */
        INTEGRAL,
        /** A checkbox; 0 is false and anything above 0.5 is true. */
        BOOLEAN
    }

    public static final VarType FLOAT = register(
            scalar("float", "Float", Kind.CONTINUOUS, 0f, 0xFF8FD14F));
    public static final VarType INT = register(
            scalar("int", "Int", Kind.INTEGRAL, 0f, 0xFF4FD1C5));
    public static final VarType BOOL = register(
            scalar("bool", "Bool", Kind.BOOLEAN, 0f, 0xFFD14F4F));
    /**
     * Three floats — position, velocity, direction, axis.
     *
     * <p>Stored as three <b>consecutive</b> slots rather than as an object, which is why vector
     * arithmetic needs no vector instructions: the compiler emits three scalar ones. No boxing, no
     * allocation, and the instruction set stays the size it is.
     */
    public static final VarType VECTOR = register(new VarType(
            "vector3", "Vector3", Kind.CONTINUOUS,
            new String[]{"X", "Y", "Z"}, new float[]{0f, 0f, 0f}, 0xFFF3C13A));

    private final String id;
    private final String displayName;
    private final Kind kind;
    private final String[] componentNames;
    private final float[] defaults;
    private final int color;

    /**
     * @param id             stable and unique — this is what gets written to disk, so renaming one
     *                       orphans every variable that uses it. Namespace your own
     *                       ({@code "mymod:polar"}); the built-ins are unprefixed.
     * @param componentNames one label per component; its length <b>is</b> the width. A scalar
     *                       passes a single empty name.
     * @param defaults       one value per component, so a default facing can be {@code (0, 0, 1)}
     */
    public VarType(String id, String displayName, Kind kind, String[] componentNames,
                   float[] defaults, int color) {
        if (componentNames.length == 0) {
            throw new IllegalArgumentException(id + ": a type needs at least one component");
        }
        if (componentNames.length != defaults.length) {
            throw new IllegalArgumentException(id + ": " + componentNames.length
                    + " component(s) but " + defaults.length + " default(s)");
        }
        this.id = id;
        this.displayName = displayName;
        this.kind = kind;
        this.componentNames = componentNames.clone();
        this.defaults = defaults.clone();
        this.color = color;
    }

    /** A one-component type — the common case. */
    public static VarType scalar(String id, String displayName, Kind kind, float defaultValue, int color) {
        return new VarType(id, displayName, kind, new String[]{""}, new float[]{defaultValue}, color);
    }

    /** What gets serialised. Never derive this from a display name or an ordinal. */
    public String id() {
        return id;
    }

    /**
     * What the author reads.
     *
     * <p>Spelled out rather than reused from {@link #id()} because a name has to say <i>how
     * wide</i> the type is — "Vector" leaves vec2, vec3 and vec4 equally plausible, and the answer
     * decides whether a graph compiles.
     */
    public String displayName() {
        return displayName;
    }

    public Kind kind() {
        return kind;
    }

    /** How many slots of the parameter block a variable of this type occupies. */
    public int width() {
        return componentNames.length;
    }

    /** Label of one component: {@code "X"}, {@code "R"}, or empty for a scalar. */
    public String componentName(int component) {
        return componentNames[component];
    }

    public float defaultValue(int component) {
        return defaults[component];
    }

    public float[] defaults() {
        return defaults.clone();
    }

    /** Wire and pin colour, ARGB. */
    public int color() {
        return color;
    }

    // ---- registry ----

    /**
     * @return the type, so a caller can register and assign a constant in one expression
     * @throws IllegalArgumentException if the id is taken — silently overwriting would retype
     *                                  every variable already saved under that id
     */
    public static VarType register(VarType type) {
        VarType existing = REGISTRY.putIfAbsent(type.id(), type);
        if (existing != null) {
            throw new IllegalArgumentException("variable type already registered: " + type.id());
        }
        return type;
    }

    /**
     * @return the type with this id, or {@code null} when nothing registered it. A document naming
     * a missing type is a real situation — the mod that added it was removed — so callers must
     * handle null rather than assume.
     */
    public static VarType get(String id) {
        return REGISTRY.get(id);
    }

    /**
     * The type for an id nothing registered — a placeholder standing in for the mod that is gone.
     *
     * <p>Reading such a document must not quietly turn the variable into a Float: the next save
     * would then write {@code "float"} and the id, the width and every extra default would be
     * destroyed for good, so simply reopening a document without a mod installed would corrupt it.
     * A placeholder of the recorded width keeps the file round-tripping and keeps the graph
     * compiling — the values are floats either way — until the mod comes back.
     *
     * <p>Registered like any other type, so a later {@code register} of the real one is refused
     * rather than silently shadowing what documents already hold. That is the right order: the mod
     * should load before its documents do.
     */
    public static VarType placeholder(String id, int width) {
        VarType existing = REGISTRY.get(id);
        if (existing != null) {
            return existing;
        }
        String[] names = new String[Math.max(1, width)];
        for (int c = 0; c < names.length; c++) {
            names[c] = names.length == 1 ? "" : String.valueOf((char) ('X' + c));
        }
        return register(new VarType(id, id, Kind.CONTINUOUS, names, new float[names.length], 0xFF9E9E9E));
    }

    /** In registration order: the built-ins first, then whatever mods added. */
    public static List<VarType> all() {
        return List.copyOf(REGISTRY.values());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof VarType type && id.equals(type.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return id + (width() == 1 ? "" : Arrays.toString(componentNames));
    }
}
