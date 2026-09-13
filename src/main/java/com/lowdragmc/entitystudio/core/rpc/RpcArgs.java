package com.lowdragmc.entitystudio.core.rpc;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;

import java.util.List;

/**
 * A remote call's parameter list: the types, in order. Unreal's {@code FRepLayout} for an RPC
 * sends one bit per parameter and then the parameter; this sends the parameters and nothing
 * else, because both ends hold the same list (doc 24 §6.2).
 */
public final class RpcArgs {

    public static final RpcArgs NONE = new RpcArgs(List.of());

    private final List<RpcArgType> types;

    private RpcArgs(List<RpcArgType> types) {
        this.types = List.copyOf(types);
    }

    public static RpcArgs of(RpcArgType... types) {
        return types.length == 0 ? NONE : new RpcArgs(List.of(types));
    }

    public List<RpcArgType> types() {
        return types;
    }

    public int size() {
        return types.size();
    }

    public boolean isEmpty() {
        return types.isEmpty();
    }

    /**
     * Writes {@code values} in declared order. A missing or mistyped value goes out as the type's
     * fallback rather than failing the call: an author's slip in a script should show as a zero on
     * the other end, not as a component that stopped talking.
     */
    public void write(ESStateBytes out, Object[] values) {
        for (int i = 0; i < types.size(); i++) {
            Object value = values != null && i < values.length ? values[i] : null;
            types.get(i).write(out, types.get(i).coerce(value));
        }
    }

    /** Reads one value per declared type, in order. */
    public Object[] read(ESStateBytes in) {
        Object[] values = new Object[types.size()];
        for (int i = 0; i < types.size(); i++) {
            values[i] = types.get(i).read(in);
        }
        return values;
    }

    /**
     * Part of the schema digest: two ends declaring different parameter lists must not talk.
     *
     * <p>⚠️ Folds the type's <b>id</b>, not its position in a registry. Registration order depends
     * on which mods are installed, so two sides with different mod sets would compute different
     * digests for the same declaration and drop every call on the entity with one warning — the
     * shape {@code LayeredMoves} paid for once. {@code ESStateSchema} folds names for the same
     * reason; this was the one place still folding an ordinal.
     */
    int digest() {
        int rolling = 17;
        for (RpcArgType type : types) {
            rolling = rolling * 31 + type.id().hashCode();
        }
        return rolling;
    }

    @Override
    public String toString() {
        return types.toString();
    }
}
