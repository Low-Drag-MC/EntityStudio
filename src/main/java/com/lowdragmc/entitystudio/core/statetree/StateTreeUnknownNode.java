package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A node whose type this build does not have</b> — a file naming a node id nobody registered (the mod adding it is not
 * loaded). It keeps the id and what the file said about it, so the file saves back as it was; the compiler refuses a tree
 * holding one, as Unreal refuses to run an asset with a missing node struct ({@code StateTree.cpp:817}).
 */
public final class StateTreeUnknownNode extends StateTreeNodeBase {

    // not final: a copy is made field by field (StateTreeStructs.copy)
    private String typeId;
    /** What the file said about the node, kept as it was read. */
    @Nullable
    private Object saved;

    /** Node classes need a no-argument constructor (they are copied); this one is never registered. */
    public StateTreeUnknownNode() {
        this("", null);
    }

    public StateTreeUnknownNode(String typeId, @Nullable Object saved) {
        this.typeId = typeId;
        this.saved = saved;
    }

    /** The id the file named. */
    public String typeId() {
        return typeId;
    }

    /** What the file said, as read. */
    @Nullable
    public Object saved() {
        return saved;
    }
}
