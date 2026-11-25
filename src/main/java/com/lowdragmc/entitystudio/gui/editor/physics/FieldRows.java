package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One field of every selected object, as one row — UE's multi-object Details: the row shows the last selected object's
 * value and a change writes it to all of them, one undo step a run of changes on the row.
 *
 * <p>Built off the field's own {@code @Configurable} and {@code @ConfigNumber} through LDLib2's accessor for its type, so
 * the row is the one the annotation walk would draw ({@code EsShape.row}'s way) — only the reading and writing are ours.
 */
final class FieldRows {

    /** Makes a change one undo step under {@code name}; changes made through one {@code source} in a row merge. */
    interface Edits {
        void edit(Component name, Object source, Runnable mutation);
    }

    private FieldRows() {}

    static <T> Configurator row(Class<T> type, String fieldName, Supplier<List<T>> targets, Edits edits) {
        return row(type, fieldName, targets, edits, "");
    }

    /**
     * @param idSuffix tells apart rows of the same field that sit in one pane for different objects — a constraint's swing
     *                 limit's spring and its twist limit's; appended to the row's id as {@code _<suffix>}
     */
    static <T> Configurator row(
            Class<T> type, String fieldName, Supplier<List<T>> targets, Edits edits, String idSuffix) {
        Configurable configurable = field(type, fieldName).getAnnotation(Configurable.class);
        return row(type, fieldName, targets, edits, idSuffix, configurable.name(), configurable.tips());
    }

    /**
     * @param nameKey what the row is called where the field means something narrower on this object than its own name
     *                says — a tapered capsule's {@code radius} is its top end's
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static <T> Configurator row(
            Class<T> type,
            String fieldName,
            Supplier<List<T>> targets,
            Edits edits,
            String idSuffix,
            String nameKey,
            String... tipsKey) {
        Field field = field(type, fieldName);
        Configurable configurable = field.getAnnotation(Configurable.class);
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set", Component.translatable(nameKey));
        List<T> now = targets.get();
        Configurator row = accessor.create(
                nameKey,
                () -> read(field, targets.get()),
                value -> edits.edit(name, source, () -> {
                    // what the row showed, read before anything is written: a vector row hands back all three
                    // numbers with one of them changed, and only that one is the author's (UE writes the edited part)
                    Object shown = read(field, targets.get());
                    for (T target : targets.get()) {
                        write(field, target, value, shown);
                    }
                }),
                configurable.forceUpdate(),
                field,
                now.isEmpty() ? null : now.getLast());
        row.setTips(tipsKey);
        row.setId("es_physics_" + type.getSimpleName().toLowerCase(Locale.ROOT) + "_" + fieldName
                + (idSuffix.isEmpty() ? "" : "_" + idSuffix));
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    static Field field(Class<?> type, String name) {
        try {
            return type.getField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("no field " + type.getSimpleName() + "." + name, e);
        }
    }

    /**
     * The last selected object's value — a copy where the value is mutable, so a row cannot change it behind the undo. With
     * nothing selected (the tick before the pane rebuilds after the selection went) the type's empty value, never null:
     * LDLib2's vector rows read a component off it every tick.
     */
    private static Object read(Field field, List<?> targets) {
        if (targets.isEmpty()) {
            return empty(field.getType());
        }
        try {
            Object value = field.get(targets.getLast());
            if (value instanceof Vector3f vector) {
                return new Vector3f(vector);
            }
            if (value instanceof Quaternionf rotation) {
                return new Quaternionf(rotation);
            }
            return value;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    @Nullable
    private static Object empty(Class<?> type) {
        if (type == Vector3f.class) {
            return new Vector3f();
        }
        if (type == Quaternionf.class) {
            return new Quaternionf();
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == String.class) {
            return "";
        }
        return type.isEnum() ? type.getEnumConstants()[0] : null;
    }

    /**
     * Final vectors are set in place (the asset's objects keep their identity), and only in the components that differ from
     * what the row showed — each selected object keeps its own others; everything else is assigned.
     */
    private static void write(Field field, Object target, Object value, @Nullable Object shown) {
        try {
            if (Modifier.isFinal(field.getModifiers())) {
                Object current = field.get(target);
                if (current instanceof Vector3f vector && value instanceof Vector3f given) {
                    for (int i = 0; i < 3; i++) {
                        if (!(shown instanceof Vector3f was) || was.get(i) != given.get(i)) {
                            vector.setComponent(i, given.get(i));
                        }
                    }
                } else if (current instanceof Quaternionf rotation && value instanceof Quaternionf given) {
                    rotation.set(given);
                }
                return;
            }
            field.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }
}
