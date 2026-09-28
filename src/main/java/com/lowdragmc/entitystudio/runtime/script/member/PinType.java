package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * <b>How one Java type rides on a pin</b>: the pin's type, and the two conversions between what a pin
 * carries and what the Java member takes or gives. A tag is a {@code String} on a wire and a
 * {@code GameplayTag} in Java; a colour is a 0..1 vector on a wire and packed ARGB in a field.
 *
 * @param handle the pin's type
 * @param javaType what the member declares — a primitive stays primitive, so a missing argument is its zero
 * @param toJava a pin's value, already non-null, to what the member takes; null when it cannot be read as one
 * @param toPin what the member gave, already non-null, to what the pin carries
 */
public record PinType(TypeHandle handle, Class<?> javaType,
                      Function<Object, Object> toJava, Function<Object, Object> toPin) {

    /** A pin's value — anything a wire brought, or null — as the member's type; null when there is none. */
    @Nullable
    public Object java(@Nullable Object pinValue) {
        return pinValue == null ? null : toJava.apply(pinValue);
    }

    /** What the member gave, for a pin. */
    @Nullable
    public Object pin(@Nullable Object javaValue) {
        return javaValue == null ? null : toPin.apply(javaValue);
    }
}
