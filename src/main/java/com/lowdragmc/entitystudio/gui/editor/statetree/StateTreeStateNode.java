package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One row of the States tree: a state, by id. Value-equal over (parent chain, id), so the tree's per-tick re-diff, its
 * selection and its open rows all survive an undo — which rebuilds every state object from a snapshot but keeps their ids.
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

    StateTreeStateNode(Supplier<StateTreeEditorData> data) {
        this(null, ROOT, data);
    }

    private StateTreeStateNode(@Nullable StateTreeStateNode parent, UUID key, Supplier<StateTreeEditorData> data) {
        this.parent = parent;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
        this.key = key;
        this.data = data;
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
                if (state != null) {
                    out.add(new StateTreeStateNode(this, state.id, data));
                }
            }
            return out;
        }
        StateTreeEditorState state = getContent();
        if (state != null) {
            for (StateTreeEditorState child : state.children) {
                if (child != null) {
                    out.add(new StateTreeStateNode(this, child.id, data));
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
            node = new StateTreeStateNode(node, s.id, root.data);
        }
        return node;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeStateNode other && dimension == other.dimension && key.equals(other.key)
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
