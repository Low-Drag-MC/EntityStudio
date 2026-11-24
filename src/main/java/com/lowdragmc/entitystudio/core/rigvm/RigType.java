package com.lowdragmc.entitystudio.core.rigvm;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A type of value a rig graph carries: what a pin, a variable or a register is of.
 *
 * <p>A type says which lane of an instance's memory its values live in. Numbers live unboxed in a {@code float[]} or
 * an {@code int[]}. Everything else is an object the memory owns one of per register, made once by {@link #create}
 * and written into from then on by {@link #copy}: a value is never handed from one register to another by
 * reference, which is what keeps a graph's values from aliasing and a frame from allocating.
 *
 * <p>A registry rather than an enum, so another mod's node can carry its own type: {@link #object} or
 * {@link #immutable} one before any graph that uses it is compiled. An enum is a type as soon as it is asked for
 * ({@link #enumOf}), and so is an array of any type ({@link #arrayOf}).
 *
 * <p>A type that can be written as text ({@link #parse}, {@link #format}) can be typed on a pin and saved in a
 * graph; one that cannot is only ever wired. An array can be when its elements can.
 *
 * @param <T> the Java class of a value; the boxed class for the number lanes
 * @implNote Unreal's RigVM keys its registers by a type index out of {@code FRigVMRegistry} and copies them by
 *     reflection; here the type carries the copy.
 */
public final class RigType<T> {

    /** Which array of an instance's memory a value is in. */
    public enum Lane {
        FLOAT,
        /** Integers, and what is stored as one: booleans (0 or 1) and enum constants (their ordinal). */
        INT,
        OBJECT
    }

    private static final Map<String, RigType<?>> BY_ID = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<Class<?>, RigType<?>> BY_CLASS = new ConcurrentHashMap<>();

    public static final RigType<Float> FLOAT =
            number("float", Float.class, Lane.FLOAT, text -> Float.parseFloat(text.trim()), RigType::formatFloat, 0f);
    public static final RigType<Integer> INT =
            number("int", Integer.class, Lane.INT, text -> Integer.parseInt(text.trim()), String::valueOf, 0);
    public static final RigType<Boolean> BOOL =
            number("bool", Boolean.class, Lane.INT, text -> Boolean.parseBoolean(text.trim()), String::valueOf, false);
    public static final RigType<Vector2f> VECTOR2 = object(
                    "vector2",
                    Vector2f.class,
                    Vector2f::new,
                    Vector2f::set,
                    text -> {
                        float[] v = floats(text, 2);
                        return new Vector2f(v[0], v[1]);
                    },
                    v -> formatFloat(v.x) + ", " + formatFloat(v.y))
            .comparedBy((a, b) -> a.x == b.x && a.y == b.y);
    public static final RigType<Vector3f> VECTOR3 = object(
                    "vector3",
                    Vector3f.class,
                    Vector3f::new,
                    Vector3f::set,
                    text -> {
                        float[] v = floats(text, 3);
                        return new Vector3f(v[0], v[1], v[2]);
                    },
                    v -> formatFloat(v.x) + ", " + formatFloat(v.y) + ", " + formatFloat(v.z))
            .comparedBy(RigType::sameVector);
    public static final RigType<Quaternionf> QUAT = object(
                    "quat",
                    Quaternionf.class,
                    Quaternionf::new,
                    Quaternionf::set,
                    text -> {
                        float[] v = floats(text, 4);
                        return new Quaternionf(v[0], v[1], v[2], v[3]);
                    },
                    q -> formatFloat(q.x) + ", " + formatFloat(q.y) + ", " + formatFloat(q.z) + ", " + formatFloat(q.w))
            .comparedBy(RigType::sameQuat);
    /** Written as ten numbers: the translation, the rotation's x y z w, the scale. */
    public static final RigType<Trs> TRANSFORM = object(
                    "transform",
                    Trs.class,
                    Trs::new,
                    Trs::set,
                    text -> {
                        float[] v = floats(text, 10);
                        Trs t = new Trs();
                        t.translation.set(v[0], v[1], v[2]);
                        t.rotation.set(v[3], v[4], v[5], v[6]);
                        t.scale.set(v[7], v[8], v[9]);
                        return t;
                    },
                    t -> formatFloat(t.translation.x) + ", " + formatFloat(t.translation.y) + ", "
                            + formatFloat(t.translation.z) + ", " + formatFloat(t.rotation.x) + ", "
                            + formatFloat(t.rotation.y) + ", " + formatFloat(t.rotation.z) + ", "
                            + formatFloat(t.rotation.w) + ", " + formatFloat(t.scale.x) + ", "
                            + formatFloat(t.scale.y) + ", " + formatFloat(t.scale.z))
            .comparedBy((a, b) -> sameVector(a.translation, b.translation)
                    && sameQuat(a.rotation, b.rotation)
                    && sameVector(a.scale, b.scale));
    /** Written as sixteen numbers, a column at a time: what each axis is turned and sized to, then the place. */
    public static final RigType<Matrix4f> MATRIX = object(
                    "matrix",
                    Matrix4f.class,
                    Matrix4f::new,
                    Matrix4f::set,
                    text -> new Matrix4f().set(floats(text, 16)),
                    m -> {
                        float[] v = m.get(new float[16]);
                        StringBuilder out = new StringBuilder();
                        for (int i = 0; i < 16; i++) {
                            out.append(i == 0 ? "" : ", ").append(formatFloat(v[i]));
                        }
                        return out.toString();
                    })
            .comparedBy(RigType::sameMatrix);
    /** Written as four numbers: red, green, blue, and how opaque. */
    public static final RigType<RigColor> COLOR = object(
                    "color",
                    RigColor.class,
                    RigColor::new,
                    RigColor::set,
                    text -> {
                        float[] v = floats(text, 4);
                        return new RigColor(v[0], v[1], v[2], v[3]);
                    },
                    c -> formatFloat(c.r) + ", " + formatFloat(c.g) + ", " + formatFloat(c.b) + ", " + formatFloat(c.a))
            .comparedBy((a, b) -> a.r == b.r && a.g == b.g && a.b == b.b && a.a == b.a);
    /** Written as six numbers, its least corner and its most; as nothing at all for the box that holds nothing. */
    public static final RigType<RigBox> BOX = object(
                    "box",
                    RigBox.class,
                    RigBox::new,
                    RigBox::set,
                    text -> {
                        RigBox box = new RigBox();
                        if (!text.isBlank()) {
                            float[] v = floats(text, 6);
                            box.min.set(v[0], v[1], v[2]);
                            box.max.set(v[3], v[4], v[5]);
                            box.valid = true;
                        }
                        return box;
                    },
                    b -> b.valid
                            ? formatFloat(b.min.x) + ", " + formatFloat(b.min.y) + ", " + formatFloat(b.min.z) + ", "
                                    + formatFloat(b.max.x) + ", " + formatFloat(b.max.y) + ", " + formatFloat(b.max.z)
                            : "")
            .comparedBy((a, b) -> a.valid == b.valid && sameVector(a.min, b.min) && sameVector(a.max, b.max));
    /** Written as six numbers: where it starts, and the direction it goes in. */
    public static final RigType<RigRay> RAY = object(
                    "ray",
                    RigRay.class,
                    RigRay::new,
                    RigRay::set,
                    text -> {
                        float[] v = floats(text, 6);
                        RigRay ray = new RigRay();
                        ray.origin.set(v[0], v[1], v[2]);
                        ray.direction.set(v[3], v[4], v[5]);
                        return ray;
                    },
                    r -> formatFloat(r.origin.x) + ", " + formatFloat(r.origin.y) + ", " + formatFloat(r.origin.z)
                            + ", "
                            + formatFloat(r.direction.x) + ", " + formatFloat(r.direction.y) + ", "
                            + formatFloat(r.direction.z))
            .comparedBy((a, b) -> sameVector(a.origin, b.origin) && sameVector(a.direction, b.direction));
    /** Text. Immutable, so a register holds the string itself and a copy is an assignment. */
    public static final RigType<String> STRING = immutable("string", String.class, "", text -> text, text -> text);

    static {
        // a node may ask for the read-only face of a vector; it is the same type
        BY_CLASS.put(Vector2fc.class, VECTOR2);
        BY_CLASS.put(Vector3fc.class, VECTOR3);
        BY_CLASS.put(Quaternionfc.class, QUAT);
        BY_CLASS.put(Matrix4fc.class, MATRIX);
        BY_CLASS.put(float.class, FLOAT);
        BY_CLASS.put(int.class, INT);
        BY_CLASS.put(boolean.class, BOOL);
    }

    private final String id;
    private final Class<T> valueClass;
    private final Lane lane;

    @Nullable
    private final Supplier<T> factory;

    @Nullable
    private final BiConsumer<T, T> copier;

    @Nullable
    private final T immutableDefault;

    @Nullable
    private final Function<String, T> parser;

    @Nullable
    private final Function<T, String> formatter;

    /** For an array: what it is an array of. */
    @Nullable
    private final RigType<?> elementType;

    /** For an enum: its constants, by ordinal. */
    @Nullable
    private final T[] constants;

    /** How two values are told to be the same value, where the class's own {@code equals} is not it. */
    @Nullable
    private BiPredicate<T, T> sameness;

    private RigType(
            String id,
            Class<T> valueClass,
            Lane lane,
            @Nullable Supplier<T> factory,
            @Nullable BiConsumer<T, T> copier,
            @Nullable T immutableDefault,
            @Nullable Function<String, T> parser,
            @Nullable Function<T, String> formatter,
            @Nullable RigType<?> elementType,
            @Nullable T[] constants) {
        this.id = id;
        this.valueClass = valueClass;
        this.lane = lane;
        this.factory = factory;
        this.copier = copier;
        this.immutableDefault = immutableDefault;
        this.parser = parser;
        this.formatter = formatter;
        this.elementType = elementType;
        this.constants = constants;
    }

    private static <T> RigType<T> number(
            String id, Class<T> boxed, Lane lane, Function<String, T> parser, Function<T, String> formatter, T zero) {
        return register(new RigType<>(id, boxed, lane, null, null, zero, parser, formatter, null, null), true);
    }

    /**
     * A type of mutable object: each register owns one, {@code factory} makes it and {@code copier} writes another's
     * value into it ({@code copier.accept(destination, source)}). With no way to write it as text: it is wired and
     * never typed.
     */
    public static <T> RigType<T> object(String id, Class<T> valueClass, Supplier<T> factory, BiConsumer<T, T> copier) {
        return object(id, valueClass, factory, copier, null, null);
    }

    /** The same, written as text by {@code formatter} and read back by {@code parser}. */
    public static <T> RigType<T> object(
            String id,
            Class<T> valueClass,
            Supplier<T> factory,
            BiConsumer<T, T> copier,
            @Nullable Function<String, T> parser,
            @Nullable Function<T, String> formatter) {
        return register(
                new RigType<>(id, valueClass, Lane.OBJECT, factory, copier, null, parser, formatter, null, null), true);
    }

    /** A type whose values never change once made, so registers share them: a string, a key. */
    public static <T> RigType<T> immutable(String id, Class<T> valueClass, T defaultValue) {
        return immutable(id, valueClass, defaultValue, null, null);
    }

    /** The same, written as text by {@code formatter} and read back by {@code parser}. */
    public static <T> RigType<T> immutable(
            String id,
            Class<T> valueClass,
            T defaultValue,
            @Nullable Function<String, T> parser,
            @Nullable Function<T, String> formatter) {
        return register(
                new RigType<>(id, valueClass, Lane.OBJECT, null, null, defaultValue, parser, formatter, null, null),
                true);
    }

    /**
     * The type of an enum's constants: kept in the whole-number lane as the constant's ordinal, written as its name.
     * Made the first time it is asked for.
     */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E>> RigType<E> enumOf(Class<E> enumClass) {
        RigType<?> known = BY_CLASS.get(enumClass);
        if (known != null) {
            return (RigType<E>) known;
        }
        synchronized (BY_ID) {
            known = BY_CLASS.get(enumClass);
            if (known != null) {
                return (RigType<E>) known;
            }
            E[] constants = enumClass.getEnumConstants();
            return register(
                    new RigType<>(
                            "enum:" + enumClass.getName(),
                            enumClass,
                            Lane.INT,
                            null,
                            null,
                            constants.length == 0 ? null : constants[0],
                            text -> Enum.valueOf(enumClass, text.trim()),
                            Enum::name,
                            null,
                            constants),
                    true);
        }
    }

    /**
     * The type of an array of {@code element}s: a {@link RigArray}, which a register owns like any other object and
     * which is copied whole when it is handed on. Made the first time it is asked for.
     *
     * <p>Written as text when its elements are, as {@code [a; b; c]} ({@link RigValueText}).
     */
    @SuppressWarnings("unchecked")
    public static RigType<RigArray> arrayOf(RigType<?> element) {
        String id = "array:" + element.id;
        synchronized (BY_ID) {
            RigType<?> known = BY_ID.get(id);
            if (known != null) {
                return (RigType<RigArray>) known;
            }
            boolean text = element.hasText();
            return register(
                    new RigType<>(
                            id,
                            RigArray.class,
                            Lane.OBJECT,
                            () -> new RigArray(element),
                            RigArray::set,
                            null,
                            text ? t -> RigValueText.parseArray(element, t) : null,
                            text ? RigValueText::formatArray : null,
                            element,
                            null),
                    false);
        }
    }

    private static <T> RigType<T> register(RigType<T> type, boolean byClass) {
        RigType<?> before = BY_ID.putIfAbsent(type.id, type);
        if (before != null) {
            throw new IllegalStateException("a rig type called " + type.id + " is already registered");
        }
        if (byClass) {
            BY_CLASS.putIfAbsent(type.valueClass, type);
        }
        return type;
    }

    /** The type of that id, or null. An array's or an enum's is made if its element or class is known. */
    @Nullable
    public static RigType<?> byId(String id) {
        RigType<?> type = BY_ID.get(id);
        if (type != null) {
            return type;
        }
        if (id.startsWith("array:")) {
            RigType<?> element = byId(id.substring("array:".length()));
            return element == null ? null : arrayOf(element);
        }
        if (id.startsWith("enum:")) {
            // The name comes out of a saved graph and may be any class's. It is looked at without being run, and
            // only an enum goes any further.
            try {
                Class<?> named = Class.forName(id.substring("enum:".length()), false, RigType.class.getClassLoader());
                return named.isEnum() ? forClass(named) : null;
            } catch (ClassNotFoundException | LinkageError e) {
                return null;
            }
        }
        return null;
    }

    /**
     * The type whose values are of that Java class, or null: what a node's parameter of that class is a pin of. An
     * array has no class of its own to be found by ({@link #arrayOf}).
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static RigType<?> forClass(Class<?> valueClass) {
        RigType<?> type = BY_CLASS.get(valueClass);
        if (type != null) {
            return type;
        }
        if (valueClass.isEnum()) {
            return enumOf((Class) valueClass);
        }
        // A class may declare its own type in a static field (an element's key does). Naming the class does not
        // run that; this does.
        try {
            Class.forName(valueClass.getName(), true, valueClass.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
        return BY_CLASS.get(valueClass);
    }

    public static Collection<RigType<?>> all() {
        synchronized (BY_ID) {
            return java.util.List.copyOf(BY_ID.values());
        }
    }

    /** What a saved graph names it by. */
    public String id() {
        return id;
    }

    public Class<T> valueClass() {
        return valueClass;
    }

    public Lane lane() {
        return lane;
    }

    /** Whether registers of this type share values rather than each owning one. */
    public boolean isImmutable() {
        return lane == Lane.OBJECT && factory == null;
    }

    public boolean isArray() {
        return elementType != null;
    }

    /** What an array is an array of; null for any other type. */
    @Nullable
    public RigType<?> elementType() {
        return elementType;
    }

    public boolean isEnum() {
        return constants != null;
    }

    /** An enum's constants by ordinal; null for any other type. */
    @Nullable
    public T[] constants() {
        return constants;
    }

    /** A fresh value for a register to own; for an immutable type, its default. Not for the number lanes. */
    public T create() {
        if (lane != Lane.OBJECT) {
            throw new IllegalStateException(id + " lives in a number lane and has no object");
        }
        return factory == null ? immutableDefault : factory.get();
    }

    /** Writes {@code source}'s value into {@code destination}. Only for a mutable object type. */
    public void copy(T destination, T source) {
        if (copier == null) {
            throw new IllegalStateException(id + " is not a mutable object type");
        }
        copier.accept(destination, source);
    }

    /**
     * Says how two values of this type are told to be the same value, for a class whose {@code equals} is not that:
     * JOML's vectors, whose {@code equals} tells nothing from minus nothing, and a transform, which has none. Said
     * once, where the type is declared.
     *
     * @return this type
     */
    public RigType<T> comparedBy(BiPredicate<T, T> sameness) {
        if (this.sameness != null) {
            throw new IllegalStateException(id + " already has a way of telling two values the same");
        }
        this.sameness = sameness;
        return this;
    }

    /**
     * Whether two values of this type are the same value: what an array's "find" and its like go by. Two arrays are
     * when they have the same elements in the same order; two of a type that says how it is compared
     * ({@link #comparedBy}), by that: the built-in vectors, rotations, transforms, matrices, colours, boxes and
     * rays when every number in them is the same number, nothing and minus nothing being one number; anything else
     * when its class says so with {@code equals}, which for a class that says nothing is only itself.
     */
    public boolean same(T a, T b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (sameness != null) {
            return sameness.test(a, b);
        }
        if (a instanceof RigArray x && b instanceof RigArray y) {
            return x.elementType() == y.elementType() && x.sameAs(y);
        }
        return a.equals(b);
    }

    private static boolean sameVector(Vector3f a, Vector3f b) {
        return a.x == b.x && a.y == b.y && a.z == b.z;
    }

    private static boolean sameQuat(Quaternionf a, Quaternionf b) {
        return a.x == b.x && a.y == b.y && a.z == b.z && a.w == b.w;
    }

    private static boolean sameMatrix(Matrix4f a, Matrix4f b) {
        return a.m00() == b.m00()
                && a.m01() == b.m01()
                && a.m02() == b.m02()
                && a.m03() == b.m03()
                && a.m10() == b.m10()
                && a.m11() == b.m11()
                && a.m12() == b.m12()
                && a.m13() == b.m13()
                && a.m20() == b.m20()
                && a.m21() == b.m21()
                && a.m22() == b.m22()
                && a.m23() == b.m23()
                && a.m30() == b.m30()
                && a.m31() == b.m31()
                && a.m32() == b.m32()
                && a.m33() == b.m33();
    }

    /**
     * The value nothing has been given to yet: zero, false, an enum's first constant, a fresh object, an immutable
     * type's default.
     */
    public T defaultValue() {
        return lane == Lane.OBJECT ? create() : immutableDefault;
    }

    /** Whether a value of this type can be typed and saved as text. */
    public boolean hasText() {
        return parser != null && formatter != null;
    }

    /**
     * Reads a value written by {@link #format}.
     *
     * @throws IllegalArgumentException when the text is not a value of this type, or the type has no text
     */
    public T parse(String text) {
        if (parser == null) {
            throw new IllegalArgumentException("a " + id + " cannot be written as text");
        }
        try {
            return parser.apply(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("'" + text + "' is not a " + id, e);
        }
    }

    /** A value as text {@link #parse} reads back. */
    @SuppressWarnings("unchecked")
    public String format(Object value) {
        if (formatter == null) {
            throw new IllegalArgumentException("a " + id + " cannot be written as text");
        }
        return formatter.apply((T) value);
    }

    private static float[] floats(String text, int count) {
        String[] parts = text.split(",");
        if (parts.length != count) {
            throw new IllegalArgumentException("expected " + count + " numbers");
        }
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            values[i] = Float.parseFloat(parts[i].trim());
        }
        return values;
    }

    private static String formatFloat(float value) {
        // the shortest text that reads back as the same float, without a trailing ".0"
        String text = Float.toString(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    @Override
    public String toString() {
        return id;
    }
}
