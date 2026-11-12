package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Finding, reading and copying a property along a path</b> — the Java side of Unreal's
 * {@code FPropertyBindingBindingCollection} property access ({@code PropertyBindingBindingCollection.cpp}): a
 * {@link PropertyBindingPath} resolved once against a struct's layout (fields by reflection, or a property bag's names), then
 * read and written on live objects; and a binding's copy rules ({@link CopyType}, doc 52 §3.1). A Java array copies up to the
 * shorter length, as Unreal's C array of numbers does; Unreal's C array of structs copies only its first element
 * ({@code CopyScriptStruct}'s {@code ArrayDim} of 1), which we do not reproduce (doc 52 §3.2).
 */
public final class StateTreePropertyAccess {

    private StateTreePropertyAccess() {}

    // ---- layouts ----

    /** What a path resolves against: a class's fields, a property bag's names, or an event's parts. */
    public sealed interface Layout permits ClassLayout, BagLayout, EventLayout {
        @Nullable
        StateTreePropertyType property(String name);

        @Nullable
        Field field(String name);
    }

    public record ClassLayout(Class<?> type) implements Layout {
        @Override
        public StateTreePropertyType property(String name) {
            Field field = StateTreeStructs.field(type, name);
            return field == null ? null : StateTreePropertyType.ofField(field);
        }

        @Override
        public Field field(String name) {
            return StateTreeStructs.field(type, name);
        }
    }

    public record BagLayout(StateTreePropertyBag template) implements Layout {
        @Override
        public StateTreePropertyType property(String name) {
            return template.typeOf(name);
        }

        @Override
        public Field field(String name) {
            return null;
        }
    }

    /**
     * An event a state was entered with or a transition is tested with — Unreal's {@code FStateTreeEvent} as a binding source:
     * {@code tag}, {@code payload} (of the class the event desc requires, so {@code payload.a} resolves, as Unreal's
     * {@code UpdateSegmentsFromValue} records the instanced struct's type) and {@code origin}.
     */
    public record EventLayout(@Nullable Class<?> payloadType) implements Layout {
        @Override
        public StateTreePropertyType property(String name) {
            return switch (name) {
                case "tag" -> StateTreePropertyType.of(GameplayTag.class);
                case "payload" -> StateTreePropertyType.of(payloadType != null ? payloadType : Object.class);
                case "origin" -> StateTreePropertyType.of(String.class);
                default -> null;
            };
        }

        @Override
        public Field field(String name) {
            return StateTreeStructs.field(StateTreeEvent.class, name);
        }
    }

    // ---- resolving ----

    /** One resolved step: the property (a field, or a bag name when {@code field} is null), and an index into it. */
    public record Step(String name, @Nullable Field field, int arrayIndex, StateTreePropertyType propertyType) {}

    /** A path resolved against a layout — {@link #leafType} the type at its end. */
    public record ResolvedPath(
            List<Step> steps, @Nullable StateTreePropertyType leafType, @Nullable Layout rootLayout) {

        public boolean isWhole() {
            return steps.isEmpty();
        }

        /** The index of the step's property in its struct, for sorting copies by target layout. */
        int order(int step) {
            Step s = steps.get(step);
            if (s.field() != null) {
                return StateTreeStructs.fields(s.field().getDeclaringClass()).indexOf(s.field());
            }
            if (step == 0 && rootLayout instanceof BagLayout(StateTreePropertyBag template)) {
                List<StateTreePropertyBag.Entry> entries = template.entries();
                for (int i = 0; i < entries.size(); i++) {
                    if (entries.get(i).name().equals(s.name())) {
                        return i;
                    }
                }
            }
            return 0;
        }
    }

    /** The type of a whole struct of this layout — what a path with no segments reads. */
    public static StateTreePropertyType wholeType(Layout layout) {
        if (layout instanceof ClassLayout(Class<?> type)) {
            return StateTreePropertyType.of(type);
        }
        if (layout instanceof EventLayout) {
            return StateTreePropertyType.of(StateTreeEvent.class);
        }
        return StateTreePropertyType.of(StateTreePropertyBag.class);
    }

    /**
     * Resolves {@code path} against {@code layout} from types alone — Unreal's {@code ResolveIndirections}: through a
     * reference, the class a segment remembers ({@link PropertyBindingPath.Segment#instanceType}) or else the declared one; in
     * a bag, the property its segment names ({@link StateTreePropertyBag#entryFor}). Null when it does not resolve; the error
     * says why.
     */
    @Nullable
    public static ResolvedPath resolve(Layout layout, PropertyBindingPath path, StringBuilder error) {
        return resolve(layout, null, path, error, null);
    }

    /**
     * Resolves {@code path} against a value of {@code layout} — Unreal's {@code ResolveIndirectionsWithValue}
     * ({@code PropertyBindingPath.cpp:284-715}): through a reference, the class of the object it holds; an index past the end
     * of a list or an array fails.
     */
    @Nullable
    public static ResolvedPath resolveWithValue(
            Layout layout, Object value, PropertyBindingPath path, StringBuilder error) {
        return resolve(layout, value, path, error, null);
    }

    /**
     * Unreal's {@code UpdateSegmentsFromValue} ({@code PropertyBindingPath.cpp:95-140}): the path resolved against a value,
     * each segment given the class of the object it went through by reference, or none where it went through a struct held
     * by value or ends — and, as {@link #refresh}, a bag's property's name and id now. Null when it does not resolve.
     */
    @Nullable
    public static PropertyBindingPath updateSegmentsFromValue(
            Layout layout, Object value, PropertyBindingPath path, StringBuilder error) {
        PropertyBindingPath.Segment[] updated =
                new PropertyBindingPath.Segment[path.segments().size()];
        if (resolve(layout, value, path, error, updated) == null) {
            return null;
        }
        return path.withSegments(List.of(updated));
    }

    /**
     * The path with each segment through a bag naming its property as it is called now and holding its id — Unreal's
     * {@code UpdateSegmentsFromIndirections} after a resolve that handles redirects ({@code PropertyBindingPath.cpp:335-432}):
     * how a binding follows a renamed property. Null when it does not resolve; the path itself when nothing changed.
     */
    @Nullable
    public static PropertyBindingPath refresh(Layout layout, PropertyBindingPath path) {
        PropertyBindingPath.Segment[] updated =
                new PropertyBindingPath.Segment[path.segments().size()];
        if (resolve(layout, null, path, new StringBuilder(), updated) == null) {
            return null;
        }
        boolean changed = false;
        List<PropertyBindingPath.Segment> segments = new ArrayList<>();
        for (int i = 0; i < updated.length; i++) {
            PropertyBindingPath.Segment old = path.segments().get(i);
            // types only: the class a segment remembers stays as it was made
            PropertyBindingPath.Segment segment = updated[i].withInstanceType(old.instanceType());
            changed |= !segment.name().equals(old.name()) || !Objects.equals(segment.id(), old.id());
            segments.add(segment);
        }
        return changed ? path.withSegments(segments) : path;
    }

    @Nullable
    private static ResolvedPath resolve(
            Layout layout,
            @Nullable Object root,
            PropertyBindingPath path,
            StringBuilder error,
            @Nullable PropertyBindingPath.Segment[] segmentsOut) {
        List<Step> steps = new ArrayList<>();
        Layout current = layout;
        // the value the segment is read from; null from where there is none (Unreal's null address: types only)
        Object value = root;
        StateTreePropertyType type = wholeType(layout);
        List<PropertyBindingPath.Segment> segments = path.segments();
        for (int i = 0; i < segments.size(); i++) {
            PropertyBindingPath.Segment segment = segments.get(i);
            if (current == null) {
                error.append("Malformed path '")
                        .append(path)
                        .append("', property '")
                        .append(segment.name())
                        .append("' is not in a struct.");
                return null;
            }
            String name = segment.name();
            UUID id = null;
            if (current instanceof BagLayout(StateTreePropertyBag bag)) {
                StateTreePropertyBag.Entry entry = bag.entryFor(name, segment.id());
                if (entry != null) {
                    name = entry.name();
                    id = entry.id();
                }
            }
            StateTreePropertyType property = current.property(name);
            if (property == null) {
                error.append("Malformed path '")
                        .append(path)
                        .append("', could not find property '")
                        .append(segment.name())
                        .append("'.");
                return null;
            }
            if (segment.arrayIndex() >= 0 && !property.isContainer()) {
                error.append("Malformed path '")
                        .append(path)
                        .append("', property '")
                        .append(name)
                        .append("' is not an array.");
                return null;
            }
            Step step = new Step(name, current.field(name), segment.arrayIndex(), property);
            steps.add(step);
            if (segmentsOut != null) {
                segmentsOut[i] = segment.withNameAndId(name, id).withInstanceType(null);
            }
            type = segment.arrayIndex() >= 0 ? property.element() : property;
            boolean withValue = value != null;
            Object next = null;
            if (withValue) {
                Object whole = read(value, new Step(step.name(), step.field(), -1, property));
                if (segment.arrayIndex() >= 0) {
                    int size = length(whole);
                    if (segment.arrayIndex() >= size) {
                        error.append("Index ")
                                .append(segment.arrayIndex())
                                .append(" out of range (num elements ")
                                .append(size)
                                .append(") trying to access dynamic array '")
                                .append(path)
                                .append("'.");
                        return null;
                    }
                    next = element(whole, segment.arrayIndex());
                } else {
                    next = whole == MISSING ? null : whole;
                }
            }
            if (i == segments.size() - 1) {
                break;
            }
            // what the next segment is looked up in — PropertyBindingPath.cpp:536-711: a struct held by value is its
            // own
            // type; through a reference, the object's class when there is a value, else the class the segment remembers
            Class<?> instanceType = null;
            if (next instanceof StateTreePropertyBag bag) {
                current = new BagLayout(bag);
            } else if (type.isContainer() || StateTreeStructs.isStruct(type.type())) {
                current = nestedLayout(type);
            } else if (withValue) {
                if (next != null) {
                    instanceType = next.getClass();
                    current = nestedLayout(StateTreePropertyType.of(instanceType));
                } else {
                    current = nestedLayout(type);
                }
            } else if (segment.instanceType() != null) {
                instanceType = segment.instanceType();
                current = new ClassLayout(instanceType);
            } else {
                current = nestedLayout(type);
            }
            if (segmentsOut != null) {
                segmentsOut[i] = segmentsOut[i].withInstanceType(instanceType);
            }
            value = next;
        }
        return new ResolvedPath(List.copyOf(steps), type, layout);
    }

    private static int length(@Nullable Object container) {
        if (container instanceof List<?> list) {
            return list.size();
        }
        if (container != null && container.getClass().isArray()) {
            return Array.getLength(container);
        }
        return 0;
    }

    @Nullable
    private static Layout nestedLayout(StateTreePropertyType type) {
        if (type.isContainer()) {
            return null;
        }
        Class<?> raw = type.type();
        if (raw.isPrimitive()
                || raw == String.class
                || Enum.class.isAssignableFrom(raw)
                || Number.class.isAssignableFrom(raw)
                || raw == Boolean.class) {
            return null;
        }
        return new ClassLayout(raw);
    }

    // ---- reading and writing ----

    /** The value at the end of the path, or {@link #MISSING} when something on the way is missing or out of range. */
    public static Object get(Object root, ResolvedPath path) {
        Object value = root;
        for (Step step : path.steps()) {
            value = read(value, step);
            if (value == MISSING) {
                return MISSING;
            }
        }
        return value;
    }

    /** Marks a path that could not be read. */
    public static final Object MISSING = new Object() {
        @Override
        public String toString() {
            return "<missing>";
        }
    };

    private static Object read(@Nullable Object holder, Step step) {
        if (holder == null) {
            return MISSING;
        }
        Object value;
        if (holder instanceof StateTreePropertyBag bag) {
            if (!bag.has(step.name())) {
                return MISSING;
            }
            value = bag.get(step.name());
        } else if (step.field() != null) {
            // an object of another class than the path was made for: Unreal's GetAddress fails the indirection
            // (PropertyBindingBindingCollection.cpp:957-970) — no field of the same name looked up instead
            if (!step.field().getDeclaringClass().isInstance(holder)) {
                return MISSING;
            }
            try {
                value = step.field().get(holder);
            } catch (IllegalAccessException e) {
                return MISSING;
            }
        } else {
            Field field = StateTreeStructs.field(holder.getClass(), step.name());
            if (field == null) {
                return MISSING;
            }
            try {
                value = field.get(holder);
            } catch (IllegalAccessException e) {
                return MISSING;
            }
        }
        if (step.arrayIndex() < 0) {
            return value;
        }
        return element(value, step.arrayIndex());
    }

    private static Object element(@Nullable Object container, int index) {
        if (container instanceof List<?> list) {
            return index < list.size() ? list.get(index) : MISSING;
        }
        if (container != null && container.getClass().isArray()) {
            return index < Array.getLength(container) ? Array.get(container, index) : MISSING;
        }
        return MISSING;
    }

    /** Writes the value at the end of the path; false when the way there is missing. */
    public static boolean set(Object root, ResolvedPath path, @Nullable Object value) {
        if (path.isWhole()) {
            return false;
        }
        Object holder = root;
        List<Step> steps = path.steps();
        for (int i = 0; i < steps.size() - 1; i++) {
            holder = read(holder, steps.get(i));
            if (holder == MISSING || holder == null) {
                return false;
            }
        }
        return write(holder, steps.get(steps.size() - 1), value);
    }

    @SuppressWarnings("unchecked")
    private static boolean write(Object holder, Step step, @Nullable Object value) {
        if (step.arrayIndex() >= 0) {
            Object container = read(holder, new Step(step.name(), step.field(), -1, step.propertyType()));
            try {
                if (container instanceof List<?> list) {
                    if (step.arrayIndex() >= list.size()) {
                        return false;
                    }
                    ((List<Object>) list).set(step.arrayIndex(), value);
                    return true;
                }
                if (container != null && container.getClass().isArray()) {
                    if (step.arrayIndex() >= Array.getLength(container)) {
                        return false;
                    }
                    Array.set(container, step.arrayIndex(), value);
                    return true;
                }
            } catch (UnsupportedOperationException | IllegalArgumentException e) {
                return false;
            }
            return false;
        }
        if (holder instanceof StateTreePropertyBag bag) {
            return bag.set(step.name(), value);
        }
        Field field;
        if (step.field() != null) {
            if (!step.field().getDeclaringClass().isInstance(holder)) {
                return false;
            }
            field = step.field();
        } else {
            field = StateTreeStructs.field(holder.getClass(), step.name());
        }
        if (field == null) {
            return false;
        }
        try {
            if (value == null && field.getType().isPrimitive()) {
                return false;
            }
            field.set(holder, value);
            return true;
        } catch (IllegalAccessException | IllegalArgumentException e) {
            return false;
        }
    }

    // ---- copy rules ----

    /** How a binding copies — the Java counterpart of Unreal's {@code EPropertyCopyType}. */
    public enum CopyType {
        /** The same value or reference. */
        ASSIGN,
        /** A struct copied field by field into the target. */
        STRUCT,
        /** A dynamic list: the target resized to the source's length, elements copied. */
        LIST,
        /** A fixed-size list: the shorter length copied, never resized. */
        FIXED_LIST,
        /** An array: the shorter length copied. */
        ARRAY,
        /** A number (or a bool) converted. */
        PROMOTE,
        /** A list of numbers converted element by element; the target resized (a fixed-size one must already fit). */
        PROMOTE_LIST
    }

    /** The copy from a source of one type to a target of another, or null when they do not fit (Unreal's compatibility). */
    @Nullable
    public static CopyType copyType(StateTreePropertyType source, StateTreePropertyType target) {
        if (source.isContainer() || target.isContainer()) {
            if (!source.isContainer() || !target.isContainer()) {
                return null;
            }
            Class<?> s = StateTreeStructs.box(source.elementType());
            Class<?> t = StateTreeStructs.box(target.elementType());
            if (s == t || t.isAssignableFrom(s)) {
                return switch (target.container()) {
                    case LIST ->
                        source.container() == StateTreePropertyType.Container.LIST
                                        || source.container() == StateTreePropertyType.Container.FIXED_LIST
                                        || source.container() == StateTreePropertyType.Container.ARRAY
                                ? CopyType.LIST
                                : null;
                    case FIXED_LIST -> CopyType.FIXED_LIST;
                    case ARRAY -> CopyType.ARRAY;
                    case NONE -> null;
                };
            }
            return canPromote(s, t) ? CopyType.PROMOTE_LIST : null;
        }
        Class<?> s = StateTreeStructs.box(source.type());
        Class<?> t = StateTreeStructs.box(target.type());
        if (s == t) {
            return StateTreeStructs.isStruct(s) ? CopyType.STRUCT : CopyType.ASSIGN;
        }
        if (!target.type().isPrimitive() && t.isAssignableFrom(s)) {
            return CopyType.ASSIGN;
        }
        return canPromote(s, t) ? CopyType.PROMOTE : null;
    }

    /**
     * Unreal's promotion table ({@code PropertyBindingTypes.cpp:57-130}): bool to every number; byte to int, long, float,
     * double; int to long, float, double; float to int, long, double; double to int, long, float; and an enum, as the number
     * it stands for, to every number (Unreal reads an enum's underlying byte — a Java enum's number is its ordinal). Nothing
     * becomes an enum but the same enum. ⚠️ A Java {@code byte} is signed where Unreal's is not: 200 is -56.
     */
    public static boolean canPromote(Class<?> source, Class<?> target) {
        if (Enum.class.isAssignableFrom(source)) {
            return target == Byte.class
                    || target == Integer.class
                    || target == Long.class
                    || target == Float.class
                    || target == Double.class;
        }
        if (source == Boolean.class) {
            return target == Byte.class
                    || target == Integer.class
                    || target == Long.class
                    || target == Float.class
                    || target == Double.class;
        }
        if (source == Byte.class) {
            return target == Integer.class || target == Long.class || target == Float.class || target == Double.class;
        }
        if (source == Integer.class) {
            return target == Long.class || target == Float.class || target == Double.class;
        }
        if (source == Float.class) {
            return target == Integer.class || target == Long.class || target == Double.class;
        }
        if (source == Double.class) {
            return target == Integer.class || target == Long.class || target == Float.class;
        }
        return false;
    }

    /** A number converted to the target class, as a C++ {@code static_cast} would; a bool is 0 / 1, an enum its ordinal. */
    public static Object promote(Object value, Class<?> target) {
        Class<?> t = StateTreeStructs.box(target);
        Number n = value instanceof Boolean b
                ? (Integer) (b ? 1 : 0)
                : value instanceof Enum<?> e ? (Integer) e.ordinal() : (Number) value;
        if (t == Integer.class) {
            return n.intValue();
        }
        if (t == Long.class) {
            return n.longValue();
        }
        if (t == Float.class) {
            return n.floatValue();
        }
        if (t == Double.class) {
            return n.doubleValue();
        }
        if (t == Byte.class) {
            return n.byteValue();
        }
        return value;
    }

    /**
     * <b>Copies one bound value</b> — Unreal's {@code CopyProperty}: {@code sourceValue} (read at the source's path) into the
     * target's path, by value ({@link StateTreeStructs#copyValue}: a struct or container is not shared). A missing source
     * (a null object or an index past the end on its path) writes null into an object reference and succeeds, as Unreal's
     * {@code CopyObject} does ({@code PropertyBindingBindingCollection.cpp:1062-1068, 1096-1101}); otherwise it fails. False
     * too when the target path is missing or a fixed-size target does not fit a promoted list.
     */
    @SuppressWarnings("unchecked")
    public static boolean copy(@Nullable Object sourceValue, Object targetRoot, ResolvedPath target, CopyType type) {
        StateTreePropertyType leaf = target.leafType();
        if (sourceValue == MISSING) {
            if (type == CopyType.ASSIGN
                    && leaf != null
                    && !leaf.isContainer()
                    && StateTreeStructs.isObjectReference(leaf.type())) {
                return set(targetRoot, target, null);
            }
            return false;
        }
        switch (type) {
            case ASSIGN -> {
                return set(targetRoot, target, StateTreeStructs.copyValue(sourceValue));
            }
            case STRUCT -> {
                Object current = get(targetRoot, target);
                if (current == MISSING) {
                    return false;
                }
                if (current != null
                        && sourceValue != null
                        && current.getClass() == sourceValue.getClass()
                        && !(current instanceof StateTreePropertyBag)
                        && !StateTreeStructs.isJoml(current.getClass())) {
                    copyFieldsInto(sourceValue, current);
                    return true;
                }
                return set(targetRoot, target, StateTreeStructs.copyValue(sourceValue));
            }
            case PROMOTE -> {
                if (sourceValue == null || leaf == null) {
                    return false;
                }
                return set(targetRoot, target, promote(sourceValue, leaf.type()));
            }
            case LIST, PROMOTE_LIST, FIXED_LIST, ARRAY -> {
                Object current = get(targetRoot, target);
                if (current == MISSING) {
                    return false;
                }
                List<Object> source = asList(sourceValue);
                if (source == null) {
                    return false;
                }
                Class<?> element = leaf == null ? Object.class : leaf.elementType();
                boolean promoteEach = type == CopyType.PROMOTE_LIST;
                if (current instanceof List<?> list) {
                    List<Object> into = (List<Object>) list;
                    boolean fixed = leaf != null && leaf.container() == StateTreePropertyType.Container.FIXED_LIST;
                    if (fixed && promoteEach && into.size() != source.size()) {
                        return false;
                    }
                    // the source converted first: it may be the very list being filled
                    List<Object> converted = new ArrayList<>(source.size());
                    for (Object value : source) {
                        converted.add(convert(value, element, promoteEach));
                    }
                    try {
                        if (fixed) {
                            // Unreal's CopyFixedArray: element by element, in place, the length kept
                            for (int i = 0; i < Math.min(into.size(), converted.size()); i++) {
                                into.set(i, converted.get(i));
                            }
                        } else {
                            into.clear();
                            into.addAll(converted);
                        }
                        return true;
                    } catch (UnsupportedOperationException e) {
                        // an unmodifiable list (List.of) is replaced by a modifiable one holding what it should
                        List<Object> result = fixed ? new ArrayList<>(into) : converted;
                        for (int i = 0; fixed && i < Math.min(into.size(), converted.size()); i++) {
                            result.set(i, converted.get(i));
                        }
                        return set(targetRoot, target, modifiableLike(into, result));
                    }
                }
                if (current != null && current.getClass().isArray()) {
                    int length = Array.getLength(current);
                    if (promoteEach && length != source.size()) {
                        return false;
                    }
                    int n = Math.min(length, source.size());
                    for (int i = 0; i < n; i++) {
                        Array.set(current, i, convert(source.get(i), element, promoteEach));
                    }
                    return true;
                }
                List<Object> fresh = new ArrayList<>();
                for (Object value : source) {
                    fresh.add(convert(value, element, promoteEach));
                }
                return set(targetRoot, target, fresh);
            }
        }
        return false;
    }

    /** A modifiable list like {@code like} (its class if that one can be filled, else an {@code ArrayList}) holding these. */
    @SuppressWarnings("unchecked")
    private static List<Object> modifiableLike(List<?> like, List<Object> elements) {
        try {
            List<Object> fresh = (List<Object>) (List<?>) StateTreeStructs.emptyCollectionLike(like);
            fresh.addAll(elements);
            return fresh;
        } catch (UnsupportedOperationException e) {
            return new ArrayList<>(elements);
        }
    }

    @Nullable
    private static List<Object> asList(@Nullable Object value) {
        if (value instanceof List<?> list) {
            @SuppressWarnings("unchecked")
            List<Object> l = (List<Object>) list;
            return l;
        }
        if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> list = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                list.add(Array.get(value, i));
            }
            return list;
        }
        return null;
    }

    @Nullable
    private static Object convert(@Nullable Object value, Class<?> element, boolean promote) {
        if (value == null) {
            return null;
        }
        return promote ? promote(value, element) : StateTreeStructs.copyValue(value);
    }

    private static void copyFieldsInto(Object source, Object target) {
        for (Field field : StateTreeStructs.fields(source.getClass())) {
            try {
                field.set(target, StateTreeStructs.copyValue(field.get(source)));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * <b>Clears a bound value</b> — Unreal's {@code ResetObjects} / {@code PerformResetObjects}
     * ({@code PropertyBindingBindingCollection.cpp:1288-1381}), by how the binding copies: an object reference to null
     * ({@code CopyObject}); a struct back to its defaults ({@code CopyStruct}); a list, map, set or string emptied
     * ({@code CopyComplex}); a fixed-size list's elements cleared, its length kept ({@code CopyFixedArray}); an array's
     * elements cleared unless they are plain values ({@link #isPlain}) — Unreal's C array of structs or objects only gets
     * its first element cleared, we clear them all; numbers, bools, enums and promoted copies untouched. False only when the
     * target path no longer resolves, which the caller skips.
     */
    @SuppressWarnings("unchecked")
    public static boolean reset(Object targetRoot, ResolvedPath target, CopyType type) {
        Object current = get(targetRoot, target);
        if (current == MISSING) {
            return false;
        }
        StateTreePropertyType leaf = target.leafType();
        if (leaf == null || type == CopyType.PROMOTE || type == CopyType.PROMOTE_LIST) {
            return true;
        }
        if (current instanceof List<?> list && (type == CopyType.LIST || type == CopyType.FIXED_LIST)) {
            List<Object> into = (List<Object>) list;
            try {
                if (type == CopyType.FIXED_LIST) {
                    for (int i = 0; i < into.size(); i++) {
                        into.set(i, StateTreeStructs.defaultValue(leaf.elementType()));
                    }
                } else {
                    into.clear();
                }
                return true;
            } catch (UnsupportedOperationException e) {
                List<Object> result = new ArrayList<>();
                for (int i = 0; type == CopyType.FIXED_LIST && i < into.size(); i++) {
                    result.add(StateTreeStructs.defaultValue(leaf.elementType()));
                }
                return set(targetRoot, target, modifiableLike(into, result));
            }
        }
        if (current != null && current.getClass().isArray()) {
            Class<?> element = current.getClass().getComponentType();
            if (!isPlain(element)) {
                for (int i = 0; i < Array.getLength(current); i++) {
                    Array.set(current, i, StateTreeStructs.defaultValue(element));
                }
            }
            return true;
        }
        if (type == CopyType.STRUCT) {
            if (current == null || current instanceof StateTreePropertyBag) {
                return true;
            }
            if (StateTreeStructs.isJoml(current.getClass())) {
                return set(targetRoot, target, StateTreeStructs.instantiate(current.getClass()));
            }
            copyFieldsInto(StateTreeStructs.instantiate(current.getClass()), current);
            return true;
        }
        // ASSIGN
        Class<?> declared = leaf.type();
        if (StateTreeStructs.isObjectReference(declared)) {
            return set(targetRoot, target, null);
        }
        if (declared == String.class || declared == GameplayTag.class) {
            return set(targetRoot, target, StateTreeStructs.defaultValue(declared));
        }
        if (current instanceof Collection<?> collection) {
            try {
                collection.clear();
                return true;
            } catch (UnsupportedOperationException e) {
                return set(targetRoot, target, StateTreeStructs.emptyCollectionLike(collection));
            }
        }
        if (current instanceof Map<?, ?> map) {
            try {
                map.clear();
                return true;
            } catch (UnsupportedOperationException e) {
                return set(targetRoot, target, StateTreeStructs.emptyMapLike(map));
            }
        }
        return true;
    }

    /**
     * A number, a bool, a character, a string or an enum — what an array's {@link #reset} leaves alone, and what a Context
     * property cannot be.
     */
    static boolean isPlain(Class<?> type) {
        return type.isPrimitive()
                || Number.class.isAssignableFrom(type)
                || type == Boolean.class
                || type == Character.class
                || type == String.class
                || Enum.class.isAssignableFrom(type);
    }
}
