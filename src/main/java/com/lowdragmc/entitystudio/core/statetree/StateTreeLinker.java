package com.lowdragmc.entitystudio.core.statetree;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Where a node asks for the external data it reads</b> — Unreal's {@code FStateTreeLinker} /
 * {@code TStateTreeExternalDataHandle}: a component of the owner, a log, anything the running context can hand out by
 * class. This is what doc 52 §2.2 calls a component ref: the tree's context is only its owner, and everything else a node
 * needs it declares here and the host finds by type when the tree runs.
 */
public final class StateTreeLinker {

    private final List<ExternalDataDesc> descs;
    private boolean ok = true;

    StateTreeLinker(List<ExternalDataDesc> descs) {
        this.descs = descs;
    }

    /** A required item of class {@code type} — the tree does not run without it. */
    public <T> Handle<T> linkExternalData(Class<T> type) {
        return link(type, true);
    }

    /** An item of class {@code type} the node can do without — null when the host has none. */
    public <T> Handle<T> linkOptionalExternalData(Class<T> type) {
        return link(type, false);
    }

    private <T> Handle<T> link(Class<T> type, boolean required) {
        for (int i = 0; i < descs.size(); i++) {
            ExternalDataDesc desc = descs.get(i);
            if (desc.type() == type) {
                if (required && !desc.required()) {
                    descs.set(i, new ExternalDataDesc(type, true));
                }
                return new Handle<>(type, i);
            }
        }
        descs.add(new ExternalDataDesc(type, required));
        return new Handle<>(type, descs.size() - 1);
    }

    /** Marks the link failed — a node that cannot run in this tree. */
    public void fail() {
        ok = false;
    }

    boolean ok() {
        return ok;
    }

    /** One item of external data a tree needs. */
    public record ExternalDataDesc(Class<?> type, boolean required) {
    }

    /** Unreal's {@code TStateTreeExternalDataHandle}: which item, of which class. */
    public record Handle<T>(Class<T> type, int index) {
    }
}
