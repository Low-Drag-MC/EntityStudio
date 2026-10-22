package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * <b>A value of whatever enum</b> — Unreal's {@code FStateTreeAnyEnum} ({@code StateTreeAnyEnum.h}): what an Enum Compare
 * condition holds on each side. Unreal keeps the enum type and the number apart (its enums are numbers); a Java enum
 * constant carries its type, so this is the constant — two are equal when they are the same constant, Unreal's "same value
 * of the same enum". A binding to or from one copies the constant itself: the compiler binds to {@link #value} (Unreal
 * binds to {@code .Value}, {@code StateTreeCompiler.cpp:3042-3057}).
 */
@StateTreeStruct
public final class StateTreeAnyEnum {

    /** The constant, or nothing — Unreal's no enum. */
    @Nullable
    public Enum<?> value;
    /**
     * The enum while {@link #value} is null but the enum is known — a file's constant this build has not got, or an enum
     * without constants: still a value of that enum, as Unreal's is (it keeps the enum beside the number). Not bound:
     * bindings copy {@link #value}, as Unreal's copy the number.
     */
    @Nullable
    private Class<?> typeWithoutValue;
    /**
     * What a file said that this build cannot read (an enum or constant it does not have; {@link #value} is null), written
     * back as it was so a save without the mod that has it keeps the value.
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

    /** A new one with all this one holds, what a file said that could not be read too. */
    public StateTreeAnyEnum copy() {
        StateTreeAnyEnum copy = of(value);
        copy.typeWithoutValue = typeWithoutValue;
        copy.unresolved = unresolved;
        return copy;
    }

    /** Sets the constant — nothing for none — and forgets what a file said that could not be read. */
    public void set(@Nullable Enum<?> value) {
        this.value = value;
        this.typeWithoutValue = null;
        this.unresolved = null;
    }

    /** Unreal's {@code Initialize}: of that enum, its first constant — or nothing for no enum. */
    public void initialize(@Nullable Class<? extends Enum<?>> type) {
        Enum<?>[] constants = type == null ? null : type.getEnumConstants();
        set(constants == null || constants.length == 0 ? null : constants[0]);
        if (value == null) {
            typeWithoutValue = type;
        }
    }

    /** The enum this is a value of, or null. */
    @Nullable
    public Class<?> enumType() {
        return value != null ? value.getDeclaringClass() : typeWithoutValue;
    }

    /** As saved: {@code the.enum.Class#CONSTANT}, or empty for nothing — or what was read and could not be. */
    public String write() {
        if (value != null) {
            return value.getDeclaringClass().getName() + "#" + value.name();
        }
        return unresolved == null ? "" : unresolved;
    }

    /**
     * {@link #write} back; nothing for an enum or a constant this build does not have — kept to be written back, and a
     * constant it does not have of an enum it has still of that enum.
     */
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
                    if (any.value == null) {
                        any.typeWithoutValue = type;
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
