package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Property;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A node's data written out for the trace</b> — Unreal's {@code SerializeDebugDataToArchive} ({@code StateTreeTrace.cpp
 * :584-634}): every field, the ones the node keeps to itself too (Unreal exports transient properties as well), as it is at
 * the event. Rows rather than Unreal's {@code ExportText} string: a struct's fields one level deeper, a list's items under it.
 *
 * <p>Bounded, as a reading crosses the wire every few ticks: {@value #MAX_DEPTH} levels, {@value #MAX_ROWS} rows, values cut
 * at {@value #MAX_VALUE} characters.
 */
public final class StateTreeTraceText {

    static final int MAX_DEPTH = 3;
    static final int MAX_ROWS = 48;
    static final int MAX_VALUE = 96;
    private static final int MAX_ITEMS = 8;

    /** How values of a class this core does not know are written — an entity by its name, say ({@link #registerFormatter}). */
    private static final List<Map.Entry<Class<?>, Function<Object, String>>> FORMATTERS = new CopyOnWriteArrayList<>();

    private StateTreeTraceText() {}

    /** Writes values of {@code type} — and its subtypes — as {@code formatter} says, instead of their {@code toString}. */
    @SuppressWarnings("unchecked")
    public static <T> void registerFormatter(Class<T> type, Function<? super T, String> formatter) {
        FORMATTERS.add(Map.entry(type, value -> ((Function<Object, String>) formatter).apply(value)));
    }

    /** The rows of {@code data}, or null for none. */
    @Nullable
    public static List<Property> export(@Nullable Object data) {
        if (data == null) {
            return null;
        }
        List<Property> rows = new ArrayList<>();
        children(data, 0, rows);
        return rows.isEmpty() ? null : List.copyOf(rows);
    }

    private static void children(Object value, int depth, List<Property> rows) {
        if (value instanceof StateTreePropertyBag bag) {
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                row(entry.name(), entry.value(), depth, rows);
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            int i = 0;
            for (Object item : collection) {
                if (i == MAX_ITEMS) {
                    break;
                }
                row("[" + i++ + "]", item, depth, rows);
            }
            return;
        }
        if (value.getClass().isArray()) {
            int length = Math.min(Array.getLength(value), MAX_ITEMS);
            for (int i = 0; i < length; i++) {
                row("[" + i + "]", Array.get(value, i), depth, rows);
            }
            return;
        }
        for (Field field : StateTreeStructs.fields(value.getClass())) {
            Object fieldValue;
            try {
                fieldValue = field.get(value);
            } catch (IllegalAccessException | RuntimeException e) {
                continue;
            }
            row(field.getName(), fieldValue, depth, rows);
        }
    }

    private static void row(String name, @Nullable Object value, int depth, List<Property> rows) {
        if (rows.size() >= MAX_ROWS) {
            return;
        }
        boolean nested = value != null && depth + 1 < MAX_DEPTH && opens(value);
        rows.add(new Property(depth, name, nested ? summary(value) : format(value)));
        if (nested) {
            children(value, depth + 1, rows);
        }
    }

    /** Whether a value is shown by its parts: a struct, a property bag, a list. */
    private static boolean opens(Object value) {
        Class<?> type = value.getClass();
        if (StateTreeStructs.isJoml(type)) {
            return false;
        }
        return value instanceof StateTreePropertyBag
                || value instanceof Collection<?>
                || type.isArray()
                || type.isAnnotationPresent(StateTreeStruct.class);
    }

    /** What a value shown by its parts says on its own row. */
    private static String summary(Object value) {
        if (value instanceof Collection<?> collection) {
            return "[" + collection.size() + "]";
        }
        if (value.getClass().isArray()) {
            return "[" + Array.getLength(value) + "]";
        }
        return "";
    }

    /** A value as one row's text — Unreal's export words where it has them: None, True / False. */
    public static String format(@Nullable Object value) {
        if (value == null) {
            return "None";
        }
        String text =
                switch (value) {
                    case Boolean b -> b ? "True" : "False";
                    case Float f -> number(f);
                    case Double d -> number(d);
                    case Number n -> n.toString();
                    case Enum<?> e -> e.name();
                    case GameplayTag tag -> tag.isValid() ? tag.name() : "None";
                    case Map<?, ?> map -> "{" + map.size() + "}";
                    case Collection<?> collection -> "[" + collection.size() + "]";
                    case Class<?> type -> type.getSimpleName();
                    default -> formatted(value);
                };
        return text.length() > MAX_VALUE ? text.substring(0, MAX_VALUE - 1) + "…" : text;
    }

    /**
     * An event as Unreal's trace writes one — "(Tag: 'X', Payload: 'Y')", its double space before Payload left out — or empty
     * with neither: a transition's required event, the events a pass is triggered with ({@code StateTreeTraceTypes.cpp
     * :142-162}, EC:5433-5478).
     */
    static String event(@Nullable GameplayTag tag, @Nullable Class<?> payload) {
        boolean hasTag = tag != null && tag.isValid();
        if (!hasTag && payload == null) {
            return "";
        }
        StringBuilder out = new StringBuilder("(");
        if (hasTag) {
            out.append("Tag: '").append(tag.name()).append('\'');
        }
        if (hasTag && payload != null) {
            out.append(", ");
        }
        if (payload != null) {
            out.append("Payload: '").append(payload.getSimpleName()).append('\'');
        }
        return out.append(')').toString();
    }

    private static String formatted(Object value) {
        for (Map.Entry<Class<?>, Function<Object, String>> formatter : FORMATTERS) {
            if (formatter.getKey().isInstance(value)) {
                try {
                    return formatter.getValue().apply(value);
                } catch (RuntimeException e) {
                    break;
                }
            }
        }
        if (value.getClass().isArray()) {
            return "[" + Array.getLength(value) + "]";
        }
        return String.valueOf(value);
    }

    /** A number with no more digits than it needs, three after the point at most. */
    static String number(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return Double.toString(value);
        }
        String text = String.format(Locale.ROOT, "%.3f", value);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && text.charAt(end - 1) == '.') {
            end--;
        }
        text = text.substring(0, end);
        return text.equals("-0") ? "0" : text;
    }
}
