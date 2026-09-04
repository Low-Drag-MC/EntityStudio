package com.lowdragmc.entitystudio.core.rpc;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a component can be told to do from the other side of the wire</b>: its remote calls, by
 * index — Unreal's {@code FieldNetIndex} for RPC functions (doc 24 §6.2).
 *
 * <p>Declared once per class through {@code ESComponent.defineRpcs}, the way {@code defineState}
 * declares replicated fields, or derived from a script's entry nodes by {@code ScriptComponent}.
 * Either way the index of a call is its position here, and a message carries that index rather
 * than a name. Two ends therefore have to hold the same list in the same order, and
 * {@link #digest()} folds every name and parameter list into the number the message also carries,
 * so a mismatch is dropped rather than misdelivered.
 *
 * <p>The handler and the optional validator are Java; a script's entries are wrapped into one
 * handler each by the component that owns the script. Validation failing drops the call with a
 * log line and does <b>not</b> disconnect anybody (§9: kicking is Unreal's answer and too heavy
 * for a mod).
 *
 * @param <T> the component type the handlers take
 */
public final class ESRpcSchema<T> {

    /** A handler: the target component, the decoded arguments, and how the call arrived. */
    @FunctionalInterface
    public interface RpcHandler<T> {
        void call(T target, Object[] args, RpcInvocation invocation);
    }

    /** A validator for a server call: false drops the call before the handler sees it. */
    @FunctionalInterface
    public interface RpcValidator<T> {
        boolean validate(T target, Object[] args, RpcInvocation invocation);
    }

    /** One remote call. */
    public record Definition<T>(String name, RpcKind kind, RpcArgs args, RpcHandler<T> handler,
                                @Nullable RpcValidator<T> validator) {
    }

    private static final ESRpcSchema<Object> EMPTY = new ESRpcSchema<>(List.of());

    private final List<Definition<T>> definitions;
    private final int digest;

    private ESRpcSchema(List<Definition<T>> definitions) {
        this.definitions = List.copyOf(definitions);
        int rolling = 17;
        for (Definition<T> definition : definitions) {
            rolling = rolling * 31 + definition.name().hashCode();
            rolling = rolling * 31 + definition.kind().ordinal();
            rolling = rolling * 31 + definition.args().digest();
        }
        this.digest = rolling;
    }

    @SuppressWarnings("unchecked")
    public static <T> ESRpcSchema<T> empty() {
        return (ESRpcSchema<T>) EMPTY;
    }

    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    public List<Definition<T>> definitions() {
        return definitions;
    }

    public int size() {
        return definitions.size();
    }

    public boolean isEmpty() {
        return definitions.isEmpty();
    }

    public Definition<T> get(int index) {
        return definitions.get(index);
    }

    /** The index of the call with this name, or -1. */
    public int indexOf(String name) {
        for (int i = 0; i < definitions.size(); i++) {
            if (definitions.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public Definition<T> byName(String name) {
        int index = indexOf(name);
        return index < 0 ? null : definitions.get(index);
    }

    /** Every name, kind and parameter list folded into one number — what the message carries. */
    public int digest() {
        return digest;
    }

    /**
     * Declares a component's calls in order. A name may be declared once; declaring it again is a
     * programming error and says so, because the second one would silently never be reachable.
     */
    public static class Builder<T> {

        private final List<Definition<T>> definitions = new ArrayList<>();

        Builder() {
        }

        /**
         * Narrows the target type for the handlers below, so a subclass declares against itself:
         * {@code b.as(AttackComponent.class).server("attack", …, AttackComponent::onAttack)}.
         */
        public <S extends T> Builder<S> as(Class<S> type) {
            return new View<>(this, type);
        }

        public Builder<T> server(String name, RpcArgs args, RpcHandler<T> handler) {
            return server(name, args, handler, null);
        }

        public Builder<T> server(String name, RpcArgs args, RpcHandler<T> handler,
                                 @Nullable RpcValidator<T> validator) {
            return add(new Definition<>(name, RpcKind.SERVER, args, handler, validator));
        }

        public Builder<T> client(String name, RpcArgs args, RpcHandler<T> handler) {
            return add(new Definition<>(name, RpcKind.CLIENT, args, handler, null));
        }

        public Builder<T> multicast(String name, RpcArgs args, RpcHandler<T> handler) {
            return multicast(name, args, handler, null);
        }

        /**
         * A multicast with a validator: asked on the server before the call runs there or goes to
         * anyone — a refused multicast is not broadcast, a handler that threw still is.
         */
        public Builder<T> multicast(String name, RpcArgs args, RpcHandler<T> handler,
                                    @Nullable RpcValidator<T> validator) {
            return add(new Definition<>(name, RpcKind.MULTICAST, args, handler, validator));
        }

        Builder<T> add(Definition<T> definition) {
            for (Definition<T> existing : definitions) {
                if (existing.name().equals(definition.name())) {
                    throw new IllegalArgumentException("rpc '" + definition.name() + "' declared twice");
                }
            }
            definitions.add(definition);
            return this;
        }

        public ESRpcSchema<T> build() {
            return definitions.isEmpty() ? empty() : new ESRpcSchema<>(definitions);
        }
    }

    /**
     * A narrowed builder writing through to the one it came from — {@link Builder#as} — so that a
     * subclass's typed declarations land in the base class's list, in order, and the schema the
     * component builds is the whole hierarchy's.
     */
    private static final class View<T, S extends T> extends Builder<S> {

        private final Builder<T> target;
        private final Class<S> type;

        View(Builder<T> target, Class<S> type) {
            this.target = target;
            this.type = type;
        }

        @Override
        Builder<S> add(Definition<S> definition) {
            RpcHandler<T> handler = (component, args, invocation) ->
                    definition.handler().call(type.cast(component), args, invocation);
            RpcValidator<T> validator = definition.validator() == null ? null
                    : (component, args, invocation) ->
                    definition.validator().validate(type.cast(component), args, invocation);
            target.add(new Definition<>(definition.name(), definition.kind(), definition.args(),
                    handler, validator));
            return this;
        }

        @Override
        public ESRpcSchema<S> build() {
            throw new UnsupportedOperationException("build the schema from the builder you narrowed, not the view");
        }
    }
}
