package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.Arrays;
import java.util.LinkedHashMap;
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
 * <p><b>Things that are not numbers live here too, at {@link #width()} zero</b> (design doc 14
 * §7.4). A reference type occupies no float slots at all and carries a {@link #valueClass()}
 * instead; its value lives in the instance's reference lane. This was very nearly done as a second
 * {@code Object[]} lane running alongside the float block — two parallel index spaces that have to
 * agree — and the reason it is not is that disagreement between them is silent: a graph compiles,
 * runs, and reads the float belonging to whatever variable happened to be declared next.
 *
 * <p>Doing it by width instead means the one question everything downstream needs to ask has one
 * mechanical answer. <b>{@code width() > 0} is exactly "may be read by a pose-graph expression or a
 * transition rule"</b>, because those run on {@code ExprProgram}, which is a register machine over
 * floats and always will be. Nothing has to enumerate which kinds are references; a type registered
 * by a mod years from now inherits the rule by arithmetic.
 *
 * <p>The registry lives on this class rather than beside it so that {@code VarType.FLOAT} still
 * reads the way it did when this was an enum — opening the list should not make the common case
 * wordier.
 */
public final class VarType {

    /** Insertion-ordered: it decides the order of the editor's type dropdown. */
    private static final Map<String, VarType> REGISTRY = new LinkedHashMap<>();

    /**
     * <b>Which control an editor draws for a value of this type</b> — data, not a widget:
     * {@code core} may not name one (design doc 01 §3), so it says <i>what kind of thing</i> the
     * value is and {@code VarTypeRows} decides what that looks like.
     *
     * <p>⚠️ This used to be {@code Kind} with the three numeric cases only, which forced
     * {@link #reference} to answer {@code CONTINUOUS} — its own javadoc said so: "Kind is
     * CONTINUOUS and means nothing here". A type that has to lie about itself is a type nothing can
     * dispatch on, and it is why a reference variable has no inspector row at all today.
     */
    public enum Widget {
        /** Free-running numbers: a plain field per component. */
        CONTINUOUS,
        /** Whole numbers; the editor steps by 1 and truncates. Exact up to 2^24. */
        INTEGRAL,
        /** A checkbox; 0 is false and anything above 0.5 is true. */
        BOOLEAN,
        /** No control here: whether a value of this type can be edited is LDLib2's question. */
        OPAQUE
    }

    public static final VarType FLOAT = register(scalar("float", "Float", Widget.CONTINUOUS, 0f, 0xFF8FD14F));
    public static final VarType INT = register(scalar("int", "Int", Widget.INTEGRAL, 0f, 0xFF4FD1C5));
    public static final VarType BOOL = register(scalar("bool", "Bool", Widget.BOOLEAN, 0f, 0xFFD14F4F));
    /**
     * Three floats — position, velocity, direction, axis.
     *
     * <p>Stored as three <b>consecutive</b> slots rather than as an object, which is why vector
     * arithmetic needs no vector instructions: the compiler emits three scalar ones. No boxing, no
     * allocation, and the instruction set stays the size it is.
     */
    public static final VarType VECTOR = register(new VarType(
            "vector3",
            "Vector3",
            Widget.CONTINUOUS,
            new String[] {"X", "Y", "Z"},
            new float[] {0f, 0f, 0f},
            0xFFF3C13A));

    private final String id;
    private final String displayName;
    private final Widget widget;
    private final String[] componentNames;
    private final float[] defaults;
    private final int color;

    @org.jetbrains.annotations.Nullable
    private final Class<?> valueClass;

    /**
     * @param id             stable and unique — this is what gets written to disk, so renaming one
     *                       orphans every variable that uses it. Namespace your own
     *                       ({@code "mymod:polar"}); the built-ins are unprefixed.
     * @param componentNames one label per component; its length <b>is</b> the width. A scalar
     *                       passes a single empty name.
     * @param defaults       one value per component, so a default facing can be {@code (0, 0, 1)}
     */
    public VarType(String id, String displayName, Widget widget, String[] componentNames, float[] defaults, int color) {
        this(id, displayName, widget, componentNames, defaults, color, null);
        if (componentNames.length == 0) {
            throw new IllegalArgumentException(id + ": a numeric type needs at least one component;"
                    + " use VarType.reference(...) for something that is not a number");
        }
    }

    private VarType(
            String id,
            String displayName,
            Widget widget,
            String[] componentNames,
            float[] defaults,
            int color,
            @org.jetbrains.annotations.Nullable Class<?> valueClass) {
        if (componentNames.length != defaults.length) {
            throw new IllegalArgumentException(
                    id + ": " + componentNames.length + " component(s) but " + defaults.length + " default(s)");
        }
        this.id = id;
        this.displayName = displayName;
        this.widget = widget;
        this.componentNames = componentNames.clone();
        this.defaults = defaults.clone();
        this.color = color;
        this.valueClass = valueClass;
    }

    /** A one-component type — the common case. */
    public static VarType scalar(String id, String displayName, Widget widget, float defaultValue, int color) {
        return new VarType(id, displayName, widget, new String[] {""}, new float[] {defaultValue}, color);
    }

    /**
     * A type whose value is an object rather than a number: width zero, and a {@code valueClass}
     * saying what the object is.
     *
     * <p>The one that motivated this is "which movement component is this graph about". The value
     * has no authored form at all: it is put into the instance's reference lane at runtime, and it
     * is never serialized and never crosses the network.
     *
     * @param valueClass what a reader casts to. A node's pin type is minted from this, so two
     *                   reference types with different classes cannot be wired together.
     */
    public static VarType reference(String id, String displayName, Class<?> valueClass, int color) {
        return new VarType(
                id,
                displayName,
                Widget.OPAQUE,
                new String[0],
                new float[0],
                color,
                java.util.Objects.requireNonNull(valueClass, "valueClass"));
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

    public Widget widget() {
        return widget;
    }

    /**
     * How many slots of the parameter block a variable of this type occupies.
     *
     * <p><b>Zero means it is not in the parameter block at all</b> — see {@link #isReference()}.
     * Callers that index the float block off this must therefore treat zero as "skip", not as
     * "one": a width-zero variable shares its offset with whatever is declared after it.
     */
    public int width() {
        return componentNames.length;
    }

    /**
     * Whether values of this type live in the reference lane rather than the float block.
     *
     * <p>Spelled as a predicate rather than left to callers writing {@code width() == 0} so that the
     * <i>reason</i> travels with the check. It is the same test either way.
     */
    public boolean isReference() {
        return valueClass != null;
    }

    /**
     * What a value of this type is, or {@code null} for a numeric type.
     *
     * <p>{@code Class<?>} and not a type id because the only two things anyone does with it are
     * minting an editor pin and casting a resolved value, and both want the class. {@code core} may
     * not name what the class is (design doc 01 §3) — it only holds it.
     */
    @org.jetbrains.annotations.Nullable
    public Class<?> valueClass() {
        return valueClass;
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

    // ---- the four built-ins, by id ----

    /**
     * ⚠️ <b>Private, and this is no longer an extension point.</b> It was one: a mod registered a
     * type and the animation system learned about it. That inverted (design doc 39 §4.1) — a type is
     * a {@code TypeHandle} now and its lane is derived from the Java class, so a mod's type works
     * without telling anybody. What remains is a table of the four this class itself defines, which
     * is exactly what {@link #get} needs to answer.
     */
    private static VarType register(VarType type) {
        REGISTRY.put(type.id(), type);
        return type;
    }

    /**
     * The built-in type with this id, or {@code null}.
     *
     * <p>The one caller is the move-graph reader, whose documents record a type id and whose
     * variables are always one of the four. ⚠️ <b>Not the way an animation blueprint resolves a
     * type</b> — that is {@code EsVarTypes.recorded}, which derives from the handle and falls back
     * to the width the document wrote down, so a type this build does not have keeps its layout
     * instead of vanishing.
     */
    public static VarType get(String id) {
        return REGISTRY.get(id);
    }

    /**
     * By id <b>and width</b>.
     *
     * <p>⚠️ It used to be id alone, which was safe only while every type came from the registry —
     * one id could name one instance. Types are derived now ({@code EsVarTypes.of}) and a document
     * naming a type nothing can resolve is rebuilt at its recorded width, so two instances of one id
     * at different widths can exist in a session. Calling those equal would let a graph compiled
     * against a four-wide layout be treated as matching a one-wide one, and every variable after it
     * would read its neighbour's slot.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof VarType type && id.equals(type.id) && width() == type.width();
    }

    @Override
    public int hashCode() {
        return 31 * Objects.hashCode(id) + width();
    }

    @Override
    public String toString() {
        if (valueClass != null) {
            return id + "<" + valueClass.getSimpleName() + ">";
        }
        return id + (width() == 1 ? "" : Arrays.toString(componentNames));
    }
}
