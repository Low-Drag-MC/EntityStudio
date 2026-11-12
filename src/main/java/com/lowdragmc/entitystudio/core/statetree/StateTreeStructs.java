package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Copying node data by value</b> — what Unreal's struct copy constructors do for instance data, parameters and bindings
 * (doc 52 §3.1): a {@link StateTreeStruct} (and whatever is handed to {@link #copy}: a node, its data) is copied field by
 * field into a new object, a property bag or a JOML vector / quaternion / matrix by its own copy; a list, set, map or queue
 * into a new one of copied elements (keys of a map kept), as Unreal's {@code TArray} / {@code TSet} / {@code TMap} are; an
 * array into a new array; a class with a {@linkplain #registerCopier registered copier} with it; anything else — numbers,
 * strings, enums, records, tags, entities — is the same value or the same reference.
 */
public final class StateTreeStructs {

    private static final Map<Class<?>, List<Field>> FIELDS = new ConcurrentHashMap<>();
    /** {@link #registerCopier}'s copiers, tried before any other rule; the latest registered that fits wins. */
    private static final List<Map.Entry<Class<?>, UnaryOperator<Object>>> COPIERS = new CopyOnWriteArrayList<>();

    private static final Map<Class<?>, Optional<UnaryOperator<Object>>> COPIER_CACHE = new ConcurrentHashMap<>();
    /** {@link #registerIdentical}'s tests, tried before {@code equals}; the latest registered that fits wins. */
    private static final List<Map.Entry<Class<?>, BiPredicate<Object, Object>>> IDENTICAL =
            new CopyOnWriteArrayList<>();
    /** Classes a binding copies as references to objects — Unreal's object pointers ({@link #registerObjectType}). */
    private static final Set<Class<?>> OBJECT_TYPES = ConcurrentHashMap.newKeySet();
    /** JOML's copy constructors, by class. */
    private static final Map<Class<?>, Optional<Constructor<?>>> JOML_COPY = new ConcurrentHashMap<>();

    static {
        OBJECT_TYPES.add(Class.class);
        // a tag container is edited in place: each run its own, as Unreal's FGameplayTagContainer is a struct
        registerCopier(GameplayTagContainer.class, GameplayTagContainer::copy);
    }

    private StateTreeStructs() {}

    /**
     * <b>Teaches the copy a value class</b> — a class (or interface) whose objects a state tree must copy rather than share,
     * and that is not a {@link StateTreeStruct} (a game's item stack, a mutable position, a list class without a no-argument
     * constructor…). Applies to its subclasses and implementations; register before trees using it compile.
     */
    @SuppressWarnings("unchecked")
    public static <T> void registerCopier(Class<T> type, UnaryOperator<T> copier) {
        COPIERS.add(Map.entry(type, value -> copier.apply((T) value)));
        COPIER_CACHE.clear();
    }

    /**
     * <b>Teaches {@link #valueEquals} a value class</b> whose {@code equals} does not say two of its values are the same —
     * one {@linkplain #registerCopier copied} into a new object (a game's item stack) — Unreal's struct {@code Identical}.
     * Applies to its subclasses and implementations.
     */
    @SuppressWarnings("unchecked")
    public static <T> void registerIdentical(Class<T> type, BiPredicate<? super T, ? super T> identical) {
        IDENTICAL.add(Map.entry(type, (a, b) -> ((BiPredicate<Object, Object>) identical).test(a, b)));
    }

    @Nullable
    private static UnaryOperator<Object> copierFor(Class<?> type) {
        return COPIER_CACHE
                .computeIfAbsent(type, t -> {
                    for (int i = COPIERS.size() - 1; i >= 0; i--) {
                        if (COPIERS.get(i).getKey().isAssignableFrom(t)) {
                            return Optional.of(COPIERS.get(i).getValue());
                        }
                    }
                    return Optional.empty();
                })
                .orElse(null);
    }

    /**
     * <b>Teaches the bindings an object type</b> — a class (or interface) whose values are references to objects that live on
     * their own, as Unreal's {@code UObject} pointers (an entity, a level, a component): a binding whose way to such a value is
     * gone (a null object or an index past the end on the source path) writes null into it, Unreal's {@code CopyObject}; any
     * other value is left as it was. {@code Object} and {@code Class} are object types already.
     */
    public static void registerObjectType(Class<?> type) {
        OBJECT_TYPES.add(type);
    }

    /**
     * Whether a value declared as {@code type} is a reference to an object — {@code Object} itself, or a registered object type
     * or one of its subtypes. Everything else is a value, as everything but an object pointer is in Unreal.
     */
    public static boolean isObjectReference(Class<?> type) {
        if (type == Object.class) {
            return true;
        }
        for (Class<?> objectType : OBJECT_TYPES) {
            if (objectType.isAssignableFrom(type)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code type} is a struct: a {@link StateTreeStruct}, a property bag or a JOML value. */
    public static boolean isStruct(@Nullable Class<?> type) {
        if (type == null) {
            return false;
        }
        return type.isAnnotationPresent(StateTreeStruct.class)
                || type == StateTreePropertyBag.class
                || jomlCopyConstructor(type) != null;
    }

    /** Whether {@code type} is a JOML value class — copied with its copy constructor, never field by field. */
    static boolean isJoml(Class<?> type) {
        return jomlCopyConstructor(type) != null;
    }

    /** A JOML class's copy constructor — the one taking its own read-only interface — or null for any other class. */
    @Nullable
    private static Constructor<?> jomlCopyConstructor(Class<?> type) {
        if (type.isInterface() || !type.getPackageName().equals("org.joml")) {
            return null;
        }
        return JOML_COPY
                .computeIfAbsent(type, t -> {
                    for (Constructor<?> constructor : t.getConstructors()) {
                        Class<?>[] parameters = constructor.getParameterTypes();
                        if (parameters.length == 1
                                && !parameters[0].isPrimitive()
                                && parameters[0].isAssignableFrom(t)) {
                            return Optional.of(constructor);
                        }
                    }
                    return Optional.empty();
                })
                .orElse(null);
    }

    /** A new default object of an instance-data or struct class. */
    public static Object instantiate(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "a state tree data class needs a no-argument constructor: " + type.getName(), e);
        }
    }

    /** A copy of an instance-data or struct object: a new object, struct or not, each field by {@link #copyValue}. */
    public static <T> T copy(T source) {
        if (source == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        T copy = (T) copyValue(source, true);
        return copy;
    }

    /** A copy of a value as a property copy makes it, by the class comment's rules: a non-struct object stays the same. */
    @Nullable
    public static Object copyValue(@Nullable Object value) {
        return copyValue(value, false);
    }

    /**
     * Whether two values are the same value — Unreal's {@code Identical} for a property: lists and arrays element by element,
     * a {@link StateTreeStruct} field by field, a class {@linkplain #registerIdentical registered} with its test, anything
     * else by its {@code equals}.
     */
    public static boolean valueEquals(@Nullable Object a, @Nullable Object b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a instanceof List<?> listA && b instanceof List<?> listB) {
            if (listA.size() != listB.size()) {
                return false;
            }
            for (int i = 0; i < listA.size(); i++) {
                if (!valueEquals(listA.get(i), listB.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (a.getClass().isArray() && b.getClass().isArray()) {
            int length = Array.getLength(a);
            if (length != Array.getLength(b)) {
                return false;
            }
            for (int i = 0; i < length; i++) {
                if (!valueEquals(Array.get(a, i), Array.get(b, i))) {
                    return false;
                }
            }
            return true;
        }
        if (a.getClass() == b.getClass() && a.getClass().isAnnotationPresent(StateTreeStruct.class)) {
            for (Field field : fields(a.getClass())) {
                try {
                    if (!valueEquals(field.get(a), field.get(b))) {
                        return false;
                    }
                } catch (IllegalAccessException e) {
                    return false;
                }
            }
            return true;
        }
        for (int i = IDENTICAL.size() - 1; i >= 0; i--) {
            Class<?> type = IDENTICAL.get(i).getKey();
            if (type.isInstance(a) && type.isInstance(b)) {
                return IDENTICAL.get(i).getValue().test(a, b);
            }
        }
        return a.equals(b);
    }

    @Nullable
    private static Object copyValue(@Nullable Object value, boolean forceStruct) {
        if (value == null) {
            return null;
        }
        Class<?> type = value.getClass();
        UnaryOperator<Object> copier = copierFor(type);
        if (copier != null) {
            return copier.apply(value);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = emptyMapLike(map);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                copy.put(entry.getKey(), copyValue(entry.getValue()));
            }
            return copy;
        }
        if (value instanceof EnumSet<?> set) {
            return EnumSet.copyOf(set);
        }
        if (value instanceof Collection<?> collection) {
            Collection<Object> copy = emptyCollectionLike(collection);
            for (Object element : collection) {
                copy.add(copyValue(element));
            }
            return copy;
        }
        if (type.isArray()) {
            int length = Array.getLength(value);
            Object copy = Array.newInstance(type.getComponentType(), length);
            for (int i = 0; i < length; i++) {
                Array.set(copy, i, copyValue(Array.get(value, i)));
            }
            return copy;
        }
        if (value instanceof StateTreePropertyBag bag) {
            return bag.copy();
        }
        Constructor<?> joml = jomlCopyConstructor(type);
        if (joml != null) {
            try {
                return joml.newInstance(value);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        if (!forceStruct && !isStruct(type)) {
            return value;
        }
        Object copy = instantiate(type);
        for (Field field : fields(type)) {
            Object fieldCopy;
            try {
                fieldCopy = copyValue(field.get(value));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            try {
                field.set(copy, fieldCopy);
            } catch (IllegalAccessException | IllegalArgumentException e) {
                throw new IllegalStateException(
                        "a state tree cannot copy field '" + field.getName() + "' of "
                                + type.getName() + ": its " + field.getType().getName() + " came out as "
                                + (fieldCopy == null
                                        ? "null"
                                        : "a " + fieldCopy.getClass().getName())
                                + " — register a copier (StateTreeStructs.registerCopier)",
                        e);
            }
        }
        return copy;
    }

    /** An empty map like {@code map}: its own class (a sorted one with its comparator), else a {@code LinkedHashMap}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Map<Object, Object> emptyMapLike(Map<?, ?> map) {
        if (map instanceof ConcurrentNavigableMap<?, ?> sorted) {
            return new ConcurrentSkipListMap<>((Comparator<Object>) sorted.comparator());
        }
        if (map instanceof SortedMap<?, ?> sorted) {
            return new TreeMap<>((Comparator<Object>) sorted.comparator());
        }
        if (map instanceof EnumMap<?, ?> enumMap) {
            EnumMap copy = new EnumMap(enumMap);
            copy.clear();
            return copy;
        }
        return newLike(map, LinkedHashMap::new);
    }

    /**
     * An empty collection like {@code collection}: its own class (a sorted set or priority queue with its comparator), else
     * an {@code ArrayList}, a {@code LinkedHashSet} or (any other collection — a queue, a map's values) a {@code LinkedList},
     * all of which take nulls: what an unmodifiable list or set becomes.
     */
    @SuppressWarnings("unchecked")
    static Collection<Object> emptyCollectionLike(Collection<?> collection) {
        if (collection instanceof ConcurrentSkipListSet<?> sorted) {
            return new ConcurrentSkipListSet<>((Comparator<Object>) sorted.comparator());
        }
        if (collection instanceof SortedSet<?> sorted) {
            return new TreeSet<>((Comparator<Object>) sorted.comparator());
        }
        if (collection instanceof PriorityBlockingQueue<?> queue) {
            return new PriorityBlockingQueue<>(11, (Comparator<Object>) queue.comparator());
        }
        if (collection instanceof PriorityQueue<?> queue) {
            return new PriorityQueue<>((Comparator<Object>) queue.comparator());
        }
        Supplier<Collection<Object>> fallback = collection instanceof List<?>
                ? ArrayList::new
                : collection instanceof Set<?> ? LinkedHashSet::new : LinkedList::new;
        return newLike(collection, fallback);
    }

    /**
     * A new object of the same class through its no-argument constructor, emptied (a constructor may fill it), else the
     * fallback.
     */
    @SuppressWarnings("unchecked")
    private static <C> C newLike(Object container, Supplier<?> fallback) {
        try {
            Constructor<?> constructor = container.getClass().getDeclaredConstructor();
            constructor.setAccessible(true);
            Object made = constructor.newInstance();
            if (made instanceof Collection<?> collection) {
                collection.clear();
            } else if (made instanceof Map<?, ?> map) {
                map.clear();
            }
            return (C) made;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return (C) fallback.get();
        }
    }

    /** The fields a copy and a binding see: every non-static field, declaration order, base class first. */
    public static List<Field> fields(Class<?> type) {
        return FIELDS.computeIfAbsent(type, t -> {
            List<Field> result = new ArrayList<>();
            collect(t, result);
            return List.copyOf(result);
        });
    }

    private static void collect(Class<?> type, List<Field> into) {
        if (type == null || type == Object.class) {
            return;
        }
        collect(type.getSuperclass(), into);
        for (Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            // a JDK class's private fields cannot be opened: such a class has no fields to bind or copy
            if (Modifier.isStatic(modifiers) || field.isSynthetic() || !field.trySetAccessible()) {
                continue;
            }
            into.add(field);
        }
    }

    /** The field called {@code name}, or null. */
    @Nullable
    public static Field field(Class<?> type, String name) {
        for (Field field : fields(type)) {
            if (field.getName().equals(name)) {
                return field;
            }
        }
        return null;
    }

    /**
     * A class's default value, as an Unreal property's: 0 / false for numbers and bools (boxed too), an empty string, an
     * enum's first constant, no tag, an empty container of the declared kind, a new object for a struct, Minecraft's
     * zero or none for its values ({@link #minecraftDefault}); null for anything else — an object reference, or a container
     * it cannot make, such as an {@code EnumSet} without its enum.
     */
    @Nullable
    public static Object defaultValue(Class<?> type) {
        if (type == GameplayTag.class) {
            return GameplayTag.NONE;
        }
        Object minecraft = minecraftDefault(type);
        if (minecraft != null) {
            return minecraft;
        }
        Class<?> boxed = box(type);
        if (boxed == Boolean.class) {
            return false;
        }
        if (boxed == Integer.class) {
            return 0;
        }
        if (boxed == Long.class) {
            return 0L;
        }
        if (boxed == Float.class) {
            return 0.0f;
        }
        if (boxed == Double.class) {
            return 0.0;
        }
        if (boxed == Byte.class) {
            return (byte) 0;
        }
        if (boxed == Short.class) {
            return (short) 0;
        }
        if (boxed == Character.class) {
            return (char) 0;
        }
        if (type == String.class) {
            return "";
        }
        if (type.isEnum()) {
            Object[] constants = type.getEnumConstants();
            return constants.length > 0 ? constants[0] : null;
        }
        if (Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type)) {
            if (!type.isInterface() && !Modifier.isAbstract(type.getModifiers())) {
                try {
                    return instantiate(type);
                } catch (IllegalStateException e) {
                    return null;
                }
            }
            return emptyOfInterface(type);
        }
        if (isStruct(type)) {
            return instantiate(type);
        }
        return null;
    }

    /**
     * A Minecraft value's default, as an Unreal struct's is its default-constructed one (a vector zero, an empty text): a
     * position at the origin, no item, no fluid, an empty text or compound, air for a block, an item or a block state —
     * what Minecraft itself has for "nothing" — or null where it has none (an entity type, a resource location: left
     * unset, as Unreal's object reference is None). ⚠️ Without it a parameter retyped to a position held null, and the
     * Details row's editor read its x off it (2026-10-29, a crash).
     */
    @Nullable
    private static Object minecraftDefault(Class<?> type) {
        if (type == BlockPos.class) {
            return BlockPos.ZERO;
        }
        if (type == Vec3i.class) {
            return Vec3i.ZERO;
        }
        if (type == Vec3.class) {
            return Vec3.ZERO;
        }
        if (type == ChunkPos.class) {
            return ChunkPos.ZERO;
        }
        if (type == AABB.class) {
            return new AABB(0, 0, 0, 0, 0, 0);
        }
        if (type == ItemStack.class) {
            return ItemStack.EMPTY;
        }
        if (type == FluidStack.class) {
            return FluidStack.EMPTY;
        }
        if (type == net.minecraft.network.chat.Component.class) {
            return net.minecraft.network.chat.Component.empty();
        }
        if (type == CompoundTag.class) {
            return new CompoundTag();
        }
        if (type == Block.class) {
            return Blocks.AIR;
        }
        if (type == BlockState.class) {
            return Blocks.AIR.defaultBlockState();
        }
        if (type == Item.class) {
            return Items.AIR;
        }
        if (type == Fluid.class) {
            return Fluids.EMPTY;
        }
        return null;
    }

    /** An empty container for a container interface; null for an abstract class or an interface not listed. */
    @Nullable
    private static Object emptyOfInterface(Class<?> type) {
        if (type == ConcurrentNavigableMap.class) {
            return new ConcurrentSkipListMap<>();
        }
        if (type == ConcurrentMap.class) {
            return new ConcurrentHashMap<>();
        }
        if (type == SortedMap.class || type == NavigableMap.class) {
            return new TreeMap<>();
        }
        if (type == Map.class) {
            return new LinkedHashMap<>();
        }
        if (type == SortedSet.class || type == NavigableSet.class) {
            return new TreeSet<>();
        }
        if (type == Set.class) {
            return new LinkedHashSet<>();
        }
        if (type == List.class || type == Collection.class) {
            return new ArrayList<>();
        }
        if (type == BlockingQueue.class || type == BlockingDeque.class) {
            return new LinkedBlockingDeque<>();
        }
        if (type == Queue.class || type == Deque.class) {
            return new LinkedList<>();
        }
        return null;
    }

    /** The boxed class of a primitive class, else the class. */
    public static Class<?> box(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        return Character.class;
    }

    /** Unreal's {@code IsNumericType}: a bool or a number. */
    public static boolean isNumber(Class<?> type) {
        Class<?> boxed = box(type);
        return boxed == Boolean.class
                || boxed == Byte.class
                || boxed == Short.class
                || boxed == Integer.class
                || boxed == Long.class
                || boxed == Float.class
                || boxed == Double.class;
    }

    /**
     * {@code value}, a bool or a number, as a {@code target} (boxed) — Unreal's {@code CopyMatchingValues} between numbers
     * ({@code PropertyBag.cpp:1158-1240}), a bool counted as one: to a float through a double, else through a 64-bit
     * integer, a float cut towards zero and a bool true for anything but 0.
     */
    public static Object convertNumber(Object value, Class<?> target) {
        if (target == Float.class || target == Double.class) {
            double d = value instanceof Boolean b ? (b ? 1 : 0) : ((Number) value).doubleValue();
            return target == Float.class ? (Object) (float) d : (Object) d;
        }
        long l = value instanceof Boolean b
                ? (b ? 1 : 0)
                : value instanceof Float || value instanceof Double
                        ? (long) ((Number) value).doubleValue()
                        : ((Number) value).longValue();
        if (target == Boolean.class) {
            return l != 0;
        }
        if (target == Byte.class) {
            return (byte) l;
        }
        if (target == Short.class) {
            return (short) l;
        }
        return target == Integer.class ? (Object) (int) l : (Object) l;
    }

    /** The primitive class of a boxed number, bool or character, else the class — {@link #box} back. */
    public static Class<?> unbox(Class<?> type) {
        if (type == Boolean.class) {
            return boolean.class;
        }
        if (type == Integer.class) {
            return int.class;
        }
        if (type == Long.class) {
            return long.class;
        }
        if (type == Float.class) {
            return float.class;
        }
        if (type == Double.class) {
            return double.class;
        }
        if (type == Short.class) {
            return short.class;
        }
        if (type == Byte.class) {
            return byte.class;
        }
        if (type == Character.class) {
            return char.class;
        }
        return type;
    }
}
