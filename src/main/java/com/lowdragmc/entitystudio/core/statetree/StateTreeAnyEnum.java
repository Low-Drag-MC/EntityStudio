package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * <b>A value of whatever enum</b> — Unreal's {@code FStateTreeAnyEnum} ({@code StateTreeAnyEnum.h}): what an Enum Compare
 * condition holds on each side, so one condition compares any enum. Unreal keeps the enum type and the number apart (its
 * enums are numbers); a Java enum constant carries its type, so this is the constant — two are equal when they are the
 * same constant, which is Unreal's "same value of the same enum". A binding to or from one copies the constant itself:
 * the compiler binds to {@link #value} (Unreal binds to {@code .Value}, {@code StateTreeCompiler.cpp:3042-3057}).
 */
@StateTreeStruct
public final class StateTreeAnyEnum {

    /** The constant, or nothing — Unreal's no enum. */
    @Nullable
    public Enum<?> value;

    public StateTreeAnyEnum() {
    }

    public static StateTreeAnyEnum of(@Nullable Enum<?> value) {
        StateTreeAnyEnum any = new StateTreeAnyEnum();
        any.value = value;
        return any;
    }

    /** Unreal's {@code Initialize}: the enum's first constant, or nothing for no enum. */
    public void initialize(@Nullable Class<? extends Enum<?>> type) {
        Enum<?>[] constants = type == null ? null : type.getEnumConstants();
        value = constants == null || constants.length == 0 ? null : constants[0];
    }

    /** The enum this is a value of, or null. */
    @Nullable
    public Class<?> enumType() {
        return value == null ? null : value.getDeclaringClass();
    }

    /** As saved: {@code the.enum.Class#CONSTANT}, or empty for nothing. */
    public String write() {
        return value == null ? "" : value.getDeclaringClass().getName() + "#" + value.name();
    }

    /** {@link #write} back; nothing for an enum or a constant this build does not have. */
    public static StateTreeAnyEnum parse(@Nullable String text) {
        StateTreeAnyEnum any = new StateTreeAnyEnum();
        int hash = text == null ? -1 : text.indexOf('#');
        if (hash > 0) {
            try {
                Class<?> type = Class.forName(text.substring(0, hash), false, StateTreeAnyEnum.class.getClassLoader());
                if (type.isEnum()) {
                    for (Object constant : type.getEnumConstants()) {
                        if (((Enum<?>) constant).name().equals(text.substring(hash + 1))) {
                            any.value = (Enum<?>) constant;
                        }
                    }
                }
            } catch (ClassNotFoundException | LinkageError ignored) {
                // an enum this build does not have: nothing
            }
        }
        return any;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeAnyEnum other && Objects.equals(value, other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(value);
    }

    @Override
    public String toString() {
        return value == null ? "None" : value.name();
    }
}
