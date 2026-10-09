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
    /**
     * What a file said that this build cannot read — an enum, or a constant of one, it does not have: nothing here, and
     * written back as it was, so a save in a build without the mod that has it does not lose the value.
     */
    @Nullable
    private String unresolved;

    public StateTreeAnyEnum() {
    }

    public static StateTreeAnyEnum of(@Nullable Enum<?> value) {
        StateTreeAnyEnum any = new StateTreeAnyEnum();
        any.value = value;
        return any;
    }

    /** Sets the constant — nothing for none — and forgets what a file said that could not be read. */
    public void set(@Nullable Enum<?> value) {
        this.value = value;
        this.unresolved = null;
    }

    /** Unreal's {@code Initialize}: the enum's first constant, or nothing for no enum. */
    public void initialize(@Nullable Class<? extends Enum<?>> type) {
        Enum<?>[] constants = type == null ? null : type.getEnumConstants();
        set(constants == null || constants.length == 0 ? null : constants[0]);
    }

    /** The enum this is a value of, or null. */
    @Nullable
    public Class<?> enumType() {
        return value == null ? null : value.getDeclaringClass();
    }

    /** As saved: {@code the.enum.Class#CONSTANT}, or empty for nothing — or what was read and could not be. */
    public String write() {
        if (value != null) {
            return value.getDeclaringClass().getName() + "#" + value.name();
        }
        return unresolved == null ? "" : unresolved;
    }

    /** {@link #write} back; nothing for an enum or a constant this build does not have — kept to be written back. */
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
        if (any.value == null && text != null && !text.isEmpty()) {
            any.unresolved = text;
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
