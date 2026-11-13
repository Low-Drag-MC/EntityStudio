package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * The type of a blueprint variable or an expression wire.
 *
 * <p>Not an enum, so that a mod's type needs no edit to {@code core} (types are derived from a {@code TypeHandle},
 * {@code EsVarTypes.of}). It costs the machine nothing: the runtime stores a value as {@link #width()} consecutive
 * floats, so any fixed-width bundle of numbers (a quaternion, a colour) already fits the parameter block, the register
 * machine and the wire protocol as they stand.
 *
 * <p>Things that are not numbers live here too, at {@link #width()} zero (design doc 14 §7.4): a reference type
 * occupies no float slots and carries a {@link #valueClass()} instead; its value lives in the instance's reference
 * lane, indexed from the same variable table ({@code ParameterTable}). Not a second, separately declared
 * {@code Object[]} lane beside the float block: two tables that have to agree disagree silently — a graph compiles,
 * runs, and reads the float belonging to whatever variable was declared next.
 *
 * <p>So the one question everything downstream asks has one mechanical answer: {@code width() > 0} is exactly "may be
 * read by a pose-graph expression or a transition rule", because those run on {@code ExprProgram}, a register machine
 * over floats. Nothing has to enumerate which kinds are references; a mod's new type inherits the rule by arithmetic.
 */
public final class VarType {

    /** The built-ins by id, for {@link #get}. */
    private static final Map<String, VarType> REGISTRY = new LinkedHashMap<>();

    /**
     * Which control an editor draws for a value of this type — data, not a widget: {@code core} may not name one
     * (design doc 01 §3), so it says what kind of thing the value is and {@code VarTypeRows} decides what that looks
     * like. {@code OPAQUE} exists so a reference type need not claim to be a number: a type that lies about itself is
     * one nothing can dispatch on.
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
     * <p>Stored as three consecutive slots rather than as an object, so vector arithmetic needs no vector
     * instructions: the compiler emits three scalar ones. No boxing, no allocation, and the instruction set stays the
     * size it is.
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

    @Nullable
    private final Class<?> valueClass;

    /**
     * @param id             stable and unique — this is what gets written to disk, so renaming one orphans every
     *                       variable that uses it. Namespace your own ({@code "mymod:polar"}); the built-ins are
     *                       unprefixed.
     * @param componentNames one label per component; its length is the width. A scalar passes a single empty name.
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
            @Nullable Class<?> valueClass) {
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
     * A type whose value is an object rather than a number: width zero, and a {@code valueClass} saying what the
     * object is.
     *
     * <p>The one that motivated this is "which movement component is this graph about", a value with no authored
     * form: it is put into the instance's reference lane at runtime, never serialized and never sent over the network.
     * An asset reference is the exception, with an authored default ({@link IRVariable}).
     *
     * @param valueClass what a reader casts to. A node's pin type is minted from this, so two reference types with
     *                   different classes cannot be wired together.
     */
    public static VarType reference(String id, String displayName, Class<?> valueClass, int color) {
        return new VarType(
                id,
                displayName,
                Widget.OPAQUE,
                new String[0],
                new float[0],
                color,
                Objects.requireNonNull(valueClass, "valueClass"));
    }

    /** What gets serialised. Never derive this from a display name or an ordinal. */
    public String id() {
        return id;
    }

    /**
     * What the author reads. Spelled out rather than reused from {@link #id()} because a name has to say how wide the
     * type is — "Vector" leaves vec2, vec3 and vec4 equally plausible, and the answer decides whether a graph compiles.
     */
    public String displayName() {
        return displayName;
    }

    public Widget widget() {
        return widget;
    }

    /**
     * How many slots of the parameter block a variable of this type occupies. Zero means it is not in the parameter
     * block at all ({@link #isReference()}), so callers that index the float block off this must treat zero as "skip",
     * not as "one": a width-zero variable shares its offset with whatever is declared after it.
     */
    public int width() {
        return componentNames.length;
    }

    /**
     * Whether values of this type live in the reference lane rather than the float block. A predicate rather than
     * callers writing {@code width() == 0}, so the reason travels with the check; it is the same test either way.
     */
    public boolean isReference() {
        return valueClass != null;
    }

    /**
     * What a value of this type is, or {@code null} for a numeric type. {@code Class<?>} and not a type id because the
     * only two things anyone does with it are minting an editor pin and casting a resolved value, and both want the
     * class. {@code core} may not name what the class is (design doc 01 §3); it only holds it.
     */
    @Nullable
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
     * Private: not an extension point. A type is a {@code TypeHandle} and its lane is derived from the Java class
     * (design doc 39 §4.1), so a mod's type works without telling anybody. What remains is a table of the four this
     * class defines, which is what {@link #get} needs.
     */
    private static VarType register(VarType type) {
        REGISTRY.put(type.id(), type);
        return type;
    }

    /**
     * The built-in type with this id, or {@code null}.
     *
     * <p>The one caller is the move-graph reader, whose documents record a type id and whose variables are always one
     * of the four. Not the way an animation blueprint resolves a type: that is {@code EsVarTypes.recorded}, which
     * derives from the handle and falls back to the width the document wrote down, so a type this build does not have
     * keeps its layout instead of vanishing.
     */
    public static VarType get(String id) {
        return REGISTRY.get(id);
    }

    /**
     * By id and width. Types are derived ({@code EsVarTypes.of}), and a document naming a type nothing can resolve is
     * rebuilt at its recorded width, so two instances of one id at different widths can exist in a session. Calling
     * those equal would let a graph compiled against a four-wide layout match a one-wide one, and every variable after
     * it would read its neighbour's slot.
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
