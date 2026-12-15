package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.List;
import javax.annotation.Nonnull;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

/**
 * A lightweight, value-equal view of an {@link ESObject} for the Hierarchy {@link
 * com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList} (the Photon FXObjectTreeNode pattern).
 * Nodes are recreated on every {@link #getChildren()} call; equality over (parent chain,
 * dimension, key) is what lets TreeList's live child sync / expansion / selection sets keep
 * working across recreations.
 */
@EqualsAndHashCode
public class ESObjectTreeNode implements ITreeNode<ESObject, Void> {
    @Nullable
    @Getter
    public final ESObjectTreeNode parent;

    @Getter
    public final int dimension;

    @Getter
    public final ESObject key;

    public ESObjectTreeNode(ESObject root) {
        this(null, root);
    }

    private ESObjectTreeNode(@Nullable ESObjectTreeNode parent, ESObject node) {
        this.parent = parent;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
        this.key = node;
    }

    @Override
    public @Nullable Void getContent() {
        return null;
    }

    /** Asked for every row's arrow each frame: the default would build a node for each child to count them. */
    @Override
    public boolean isLeaf() {
        return key.childObjects().isEmpty();
    }

    @Override
    @Nonnull
    public List<ESObjectTreeNode> getChildren() {
        return key.childObjects().stream()
                .map(child -> new ESObjectTreeNode(this, child))
                .toList();
    }
}
