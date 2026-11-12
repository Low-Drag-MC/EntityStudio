package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the States tree: a state, by id. Value-equal over (parent chain, id), so the tree's selection and its open rows
 * survive an undo — which rebuilds every state object from a snapshot but keeps their ids.
 * The root is the tree itself ({@link #ROOT}), its children the top states.
 */
final class StateTreeStateNode implements ITreeNode<UUID, StateTreeEditorState> {

    /** The root row's key: the tree, not a state. */
    static final UUID ROOT = new UUID(0L, 0L);

    @Nullable
    private final StateTreeStateNode parent;

    private final int dimension;
    private final UUID key;
    private final Supplier<StateTreeEditorData> data;
    /** The states shown — a search's — or a null set for all (the Outliner's filter; the States view has none). */
    private final Supplier<Set<UUID>> shown;

    StateTreeStateNode(Supplier<StateTreeEditorData> data) {
        this(null, ROOT, data, () -> null);
    }

    /** A root whose rows are only the states {@code shown} names, all of them while it gives null. */
    StateTreeStateNode(Supplier<StateTreeEditorData> data, Supplier<@Nullable Set<UUID>> shown) {
        this(null, ROOT, data, shown);
    }

    private StateTreeStateNode(
            @Nullable StateTreeStateNode parent,
            UUID key,
            Supplier<StateTreeEditorData> data,
            Supplier<Set<UUID>> shown) {
        this.parent = parent;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
        this.key = key;
        this.data = data;
        this.shown = shown;
    }

    private boolean isShown(UUID id) {
        Set<UUID> only = shown.get();
        return only == null || only.contains(id);
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Nonnull
    @Override
    public UUID getKey() {
        return key;
    }

    /** The state now — looked up, so a row always shows the document's current object. */
    @Nullable
    @Override
    public StateTreeEditorState getContent() {
        return key.equals(ROOT) ? null : data.get().findState(key);
    }

    @Nullable
    @Override
    public StateTreeStateNode getParent() {
        return parent;
    }

    @Nonnull
    @Override
    public List<StateTreeStateNode> getChildren() {
        List<StateTreeStateNode> out = new ArrayList<>();
        if (key.equals(ROOT)) {
            for (StateTreeEditorState state : data.get().subTrees) {
                if (state != null && isShown(state.id)) {
                    out.add(new StateTreeStateNode(this, state.id, data, shown));
                }
            }
            return out;
        }
        StateTreeEditorState state = getContent();
        if (state != null) {
            for (StateTreeEditorState child : state.children) {
                if (child != null && isShown(child.id)) {
                    out.add(new StateTreeStateNode(this, child.id, data, shown));
                }
            }
        }
        return out;
    }

    /** The row for {@code state}, its parent chain made from the state's own. */
    static StateTreeStateNode of(StateTreeStateNode root, StateTreeEditorState state) {
        List<StateTreeEditorState> chain = new ArrayList<>();
        for (StateTreeEditorState s = state; s != null; s = s.parent()) {
            chain.addFirst(s);
        }
        StateTreeStateNode node = root;
        for (StateTreeEditorState s : chain) {
            node = new StateTreeStateNode(node, s.id, root.data, root.shown);
        }
        return node;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeStateNode other
                && dimension == other.dimension
                && key.equals(other.key)
                && Objects.equals(parent, other.parent);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parent, dimension, key);
    }

    @Override
    public String toString() {
        return key.toString();
    }
}
