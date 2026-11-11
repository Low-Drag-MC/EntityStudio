package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * One property of a live object, by the field names that lead to it, set as the Inspector sets it: through the field's
 * {@code @ConfigSetter} when it has one, else into the field — as Unreal sets one property on a play session's object
 * (doc 63 §11.15). ⚠️ Never by deserializing the live object instead: load hooks would run against running state, and a
 * setter that returns early when the field already holds the value would do nothing.
 */
public final class PropertyPath {

    private PropertyPath() {
    }

    /**
     * Null when a name is not there. ⚠️ Only what the Inspector has rows for — {@code @Configurable} fields, through
     * sub-configurable ones — or a client could write any field: a component's owner, say, and crash the server.
     */
    @Nullable
    public static List<Field> resolve(Object root, List<String> names) {
        List<Field> path = new ArrayList<>();
        Object at = root;
        for (int i = 0; i < names.size(); i++) {
            if (at == null || !step(at, names.get(i), path)) {
                return null;
            }
            Field last = path.getLast();
            if (i < names.size() - 1 && !last.getAnnotation(Configurable.class).subConfigurable()) {
                return null;
            }
            at = get(at, last);
        }
        return path.isEmpty() ? null : path;
    }

    private static boolean step(Object at, String name, List<Field> path) {
        Field own = field(at.getClass(), name);
        if (own != null) {
            path.add(own);
            return true;
        }
        for (Class<?> type = at.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field holder : type.getDeclaredFields()) {
                Configurable configurable = holder.getAnnotation(Configurable.class);
                if (Modifier.isStatic(holder.getModifiers()) || configurable == null || !configurable.subConfigurable()
                        || !configurable.subFlattenConfigurable()) {
                    continue;
                }
                holder.setAccessible(true);
                Object inner = get(at, holder);
                if (inner != null && field(inner.getClass(), name) != null) {
                    path.add(holder);
                    path.add(field(inner.getClass(), name));
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static Field field(Class<?> type, String name) {
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            try {
                Field field = at.getDeclaredField(name);
                if (!Modifier.isStatic(field.getModifiers()) && field.isAnnotationPresent(Configurable.class)) {
                    field.setAccessible(true);
                    return field;
                }
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    @Nullable
    public static Object get(Object root, List<Field> path) {
        Object at = root;
        for (Field field : path) {
            if (at == null) {
                return null;
            }
            at = get(at, field);
        }
        return at;
    }

    @Nullable
    private static Object get(Object owner, Field field) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    /** @return whether it was set */
    public static boolean set(Object root, List<Field> path, @Nullable Object value) {
        Object owner = get(root, path.subList(0, path.size() - 1));
        Field leaf = path.getLast();
        if (owner == null) {
            return false;
        }
        try {
            Method setter = setter(owner.getClass(), leaf.getName());
            if (setter != null) {
                setter.invoke(owner, value);
            } else {
                leaf.set(owner, value);
            }
            return true;
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            return false;
        }
    }

    /** Nearest class first, as the Inspector's rows find it. */
    @Nullable
    private static Method setter(Class<?> type, String field) {
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Method method : at.getDeclaredMethods()) {
                ConfigSetter configSetter = method.getAnnotation(ConfigSetter.class);
                if (configSetter != null && configSetter.field().equals(field)) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        return null;
    }
}
