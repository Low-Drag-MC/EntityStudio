package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>The type of a bindable property</b> — what Unreal reads off an {@code FProperty}: a class, and for a container the class
 * of its elements and what kind of container it is ({@link Container}).
 *
 * @param type        the value class (a primitive class for primitive fields); for a container, the container class
 * @param elementType for a container, the element class; else null
 * @param container   none, a dynamic list, a fixed-size list (Unreal's {@code EditFixedSize}), or a Java array (a C array)
 */
public record StateTreePropertyType(Class<?> type, @Nullable Class<?> elementType, Container container) {

    public enum Container {
        NONE,
        /** Unreal's {@code TArray}: a copy resizes the target. */
        LIST,
        /** Unreal's {@code EditFixedSize} {@code TArray}: a copy fills the target's length, never resizes it. */
        FIXED_LIST,
        /**
         * A Java array, where Unreal has a C array: a copy fills the shorter length (Unreal's C array of structs copies only
         * its first element — not reproduced, doc 52 §3.2).
         */
        ARRAY
    }

    public static StateTreePropertyType of(Class<?> type) {
        if (type.isArray()) {
            return new StateTreePropertyType(type, type.getComponentType(), Container.ARRAY);
        }
        return new StateTreePropertyType(type, null, Container.NONE);
    }

    public static StateTreePropertyType listOf(Class<?> element) {
        return new StateTreePropertyType(List.class, element, Container.LIST);
    }

    /** The type of a field, its list element read off the generic signature. */
    public static StateTreePropertyType ofField(Field field) {
        Class<?> type = field.getType();
        if (type.isArray()) {
            return new StateTreePropertyType(type, type.getComponentType(), Container.ARRAY);
        }
        if (List.class.isAssignableFrom(type)) {
            Class<?> element = Object.class;
            Type generic = field.getGenericType();
            if (generic instanceof ParameterizedType parameterized
                    && parameterized.getActualTypeArguments()[0] instanceof Class<?> argument) {
                element = argument;
            }
            StateTreeProperty meta = field.getAnnotation(StateTreeProperty.class);
            boolean fixed = meta != null && meta.fixedSize();
            return new StateTreePropertyType(type, element, fixed ? Container.FIXED_LIST : Container.LIST);
        }
        return new StateTreePropertyType(type, null, Container.NONE);
    }

    public boolean isContainer() {
        return container != Container.NONE;
    }

    /** The type of one element, as its own property type. */
    public StateTreePropertyType element() {
        return elementType == null ? this : of(elementType);
    }

    /** A new value of this type — Unreal's default-constructed property. */
    @Nullable
    public Object defaultValue() {
        if (container == Container.LIST || container == Container.FIXED_LIST) {
            return new ArrayList<>();
        }
        if (container == Container.ARRAY) {
            return Array.newInstance(elementType, 0);
        }
        return StateTreeStructs.defaultValue(type);
    }
}
