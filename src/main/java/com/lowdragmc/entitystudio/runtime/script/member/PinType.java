package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How one Java type rides on a pin</b>: the pin's type, and the two conversions between what a pin
 * carries and what the Java member takes or gives. A tag is a {@code String} on a wire and a
 * {@code GameplayTag} in Java; a colour is a 0..1 vector on a wire and packed ARGB in a field.
 *
 * @param handle the pin's type
 * @param toJava a pin's value, already non-null, to what the member takes; null when it cannot be read as one
 * @param toPin what the member gave, already non-null, to what the pin carries
 * @param unboxed a primitive that is on the pin exactly as the member has it — read and written through the
 *                graph's unboxed number lanes, never through the two conversions
 * @param editor how a constant on the pin is typed in, where its type's own editor is not the way — a colour's
 *               picker over its 0..1 vector; null for the type's own
 */
public record PinType(
        TypeHandle handle,
        Function<Object, Object> toJava,
        Function<Object, Object> toPin,
        boolean unboxed,
        @Nullable ITypeConfigurable editor) {

    /** A pin typed in with its type's own editor. */
    public PinType(
            TypeHandle handle, Function<Object, Object> toJava, Function<Object, Object> toPin, boolean unboxed) {
        this(handle, toJava, toPin, unboxed, null);
    }

    /** A pin with conversions to go through — what every type but a plain primitive is. */
    public PinType(TypeHandle handle, Function<Object, Object> toJava, Function<Object, Object> toPin) {
        this(handle, toJava, toPin, false, null);
    }

    /** The same pin, its constant typed in with {@code editor}. */
    public PinType withEditor(ITypeConfigurable editor) {
        return new PinType(handle, toJava, toPin, unboxed, editor);
    }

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
