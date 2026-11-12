package com.lowdragmc.entitystudio.core.rpc;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A type a remote call's arguments may have.</b> Each one knows how to put a value of itself on
 * the wire and take it off again, what Java type it is, and what to send in place of a value that
 * is missing or of the wrong kind.
 *
 * <p>Each writes and reads itself on {@link ESStateBytes}, so an argument list is a fixed sequence
 * of these and nothing on the wire says what type comes next: both ends hold the same declaration,
 * which is what the schema digest in the message guarantees.
 *
 * <h2>⚠️ It was an enum, and that was the whole of the limitation</h2>
 *
 * <p>"Which types can cross the wire" is not a question this file gets to answer for everyone. A mod
 * that brings its own value — a stat block, a targeting mode — had no way in, and even the built-in
 * list was unreachable from a blueprint, which sent one compound and let the author take it apart
 * with the {@code mc/nbt} nodes. A registry is what every other extension point here already is
 * ({@code VarType}, {@code NotifyType}, {@code ESComponents}, {@code ScriptVariableKinds}), and this
 * was the last closed list of the set.
 *
 * <p>Register with {@link RpcArgTypes#register}; the id is what identifies the type and what the
 * schema digest folds in, so it must be stable and namespaced for anything not built in.
 */
public final class RpcArgType {

    /** Puts a value of this type on the wire. Never called with null — {@link #coerce} ran first. */
    public interface Writer {
        void write(ESStateBytes out, Object value);
    }

    /** Takes one back off. */
    public interface Reader {
        Object read(ESStateBytes in);
    }

    private final String id;
    private final Class<?> boxed;
    private final Object fallback;
    private final UnaryOperator<Object> copy;
    private final UnaryOperator<Object> coerce;
    private final Writer writer;
    private final Reader reader;

    RpcArgType(
            String id,
            Class<?> boxed,
            Object fallback,
            @Nullable UnaryOperator<Object> copy,
            @Nullable UnaryOperator<Object> coerce,
            Writer writer,
            Reader reader) {
        this.id = id;
        this.boxed = boxed;
        this.fallback = fallback;
        this.copy = copy == null ? UnaryOperator.identity() : copy;
        this.coerce = coerce == null ? UnaryOperator.identity() : coerce;
        this.writer = writer;
        this.reader = reader;
    }

    /**
     * The stable id: {@code int}, {@code vec3}, an add-on's {@code mymod:polar}. Written into no
     * file today — the declaration is — but folded into the schema digest, which is why it and not
     * a registration order decides identity.
     */
    public String id() {
        return id;
    }

    /** The Java type a value of this argument has, boxed. */
    public Class<?> boxed() {
        return boxed;
    }

    /** What a missing or mistyped value is written as, so a caller's slip is a default, not a throw. */
    public Object fallback() {
        return copy.apply(fallback);
    }

    /** {@code value} if it is of this type, else the {@link #fallback()}. */
    public Object coerce(@Nullable Object value) {
        if (boxed.isInstance(value)) {
            return value;
        }
        Object coerced = value == null ? null : coerce.apply(value);
        return boxed.isInstance(coerced) ? coerced : fallback();
    }

    public void write(ESStateBytes out, Object value) {
        writer.write(out, value);
    }

    public Object read(ESStateBytes in) {
        return reader.read(in);
    }

    @Override
    public String toString() {
        return id;
    }

    /**
     * ⚠️ Identity is the <b>id</b>, not the instance: a type registered twice under one id is one
     * type, and the digest folds the id so two sides agree without holding the same object.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof RpcArgType type && id.equals(type.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
