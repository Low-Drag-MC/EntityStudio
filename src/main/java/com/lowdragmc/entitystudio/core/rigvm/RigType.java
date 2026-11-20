package com.lowdragmc.entitystudio.core.rigvm;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A type of value a rig graph carries: what a pin, a variable or a register is of.
 *
 * <p>A type says which lane of an instance's memory its values live in. Numbers live unboxed in a {@code float[]} or
 * an {@code int[]}. Everything else is an object the memory owns one of per register, made once by {@link #create}
 * and written into from then on by {@link #copy}: a value is never handed from one register to another by
 * reference, which is what keeps a graph's values from aliasing and a frame from allocating.
 *
 * <p>A registry rather than an enum, so another mod's node can carry its own type: {@link #register} one before any
 * graph that uses it is compiled.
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

    public static final RigType<Float> FLOAT = number("float", Float.class, Lane.FLOAT);
    public static final RigType<Integer> INT = number("int", Integer.class, Lane.INT);
    public static final RigType<Boolean> BOOL = number("bool", Boolean.class, Lane.INT);
    public static final RigType<Vector2f> VECTOR2 = object("vector2", Vector2f.class, Vector2f::new, Vector2f::set);
    public static final RigType<Vector3f> VECTOR3 = object("vector3", Vector3f.class, Vector3f::new, Vector3f::set);
    public static final RigType<Quaternionf> QUAT =
            object("quat", Quaternionf.class, Quaternionf::new, Quaternionf::set);
    public static final RigType<Trs> TRANSFORM = object("transform", Trs.class, Trs::new, Trs::set);
    /** Text. Immutable, so a register holds the string itself and a copy is an assignment. */
    public static final RigType<String> STRING = immutable("string", String.class, "");

    private final String id;
    private final Class<T> valueClass;
    private final Lane lane;

    @Nullable
    private final Supplier<T> factory;

    @Nullable
    private final BiConsumer<T, T> copier;

    @Nullable
    private final T immutableDefault;

    private RigType(
            String id,
            Class<T> valueClass,
            Lane lane,
            @Nullable Supplier<T> factory,
            @Nullable BiConsumer<T, T> copier,
            @Nullable T immutableDefault) {
        this.id = id;
        this.valueClass = valueClass;
        this.lane = lane;
        this.factory = factory;
        this.copier = copier;
        this.immutableDefault = immutableDefault;
    }

    private static <T> RigType<T> number(String id, Class<T> boxed, Lane lane) {
        return register(new RigType<>(id, boxed, lane, null, null, null));
    }

    /**
     * A type of mutable object: each register owns one, {@code factory} makes it and {@code copier} writes another's
     * value into it ({@code copier.accept(destination, source)}).
     */
    public static <T> RigType<T> object(String id, Class<T> valueClass, Supplier<T> factory, BiConsumer<T, T> copier) {
        return register(new RigType<>(id, valueClass, Lane.OBJECT, factory, copier, null));
    }

    /** A type whose values never change once made, so registers share them: a string, a key, an enum constant. */
    public static <T> RigType<T> immutable(String id, Class<T> valueClass, T defaultValue) {
        return register(new RigType<>(id, valueClass, Lane.OBJECT, null, null, defaultValue));
    }

    private static <T> RigType<T> register(RigType<T> type) {
        RigType<?> before = BY_ID.putIfAbsent(type.id, type);
        if (before != null) {
            throw new IllegalStateException("a rig type called " + type.id + " is already registered");
        }
        return type;
    }

    /** The type of that id, or null. */
    @Nullable
    public static RigType<?> byId(String id) {
        return BY_ID.get(id);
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

    @Override
    public String toString() {
        return id;
    }
}
