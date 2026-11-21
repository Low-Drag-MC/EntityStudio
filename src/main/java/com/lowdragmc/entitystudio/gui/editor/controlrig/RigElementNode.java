package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the rig's hierarchy: an element, under the element it hangs from. Made from the hierarchy each time
 * the tree asks, and told from another by the element's key, so a row stays selected and open while the hierarchy
 * under it is edited, and while the hierarchy itself is another object than it was (a rig that runs in the viewport
 * is made anew whenever the rig is compiled).
 *
 * <p>With a filter, only the elements whose name has the text in it are listed, each with everything above it.
 */
final class RigElementNode implements ITreeNode<Object, Void> {

    private static final Object ROOT = new Object();

    private final Supplier<RigHierarchy> hierarchy;

    @Nullable
    private final RigElementNode parent;

    /** Null for the root, which is not shown. */
    @Nullable
    private final RigElementKey key;

    private final int dimension;
    private final String filter;

    RigElementNode(Supplier<RigHierarchy> hierarchy, String filter) {
        this(hierarchy, null, null, 0, filter.strip().toLowerCase(Locale.ROOT));
    }

    private RigElementNode(
            Supplier<RigHierarchy> hierarchy,
            @Nullable RigElementNode parent,
            @Nullable RigElementKey key,
            int dimension,
            String filter) {
        this.hierarchy = hierarchy;
        this.parent = parent;
        this.key = key;
        this.dimension = dimension;
        this.filter = filter;
    }

    /** The element's key; null for the root. */
    @Nullable
    RigElementKey element() {
        return key;
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Override
    public Object getKey() {
        return key == null ? ROOT : key;
    }

    @Override
    public Void getContent() {
        return null;
    }

    @Override
    public boolean isLeaf() {
        return key != null && getChildren().isEmpty();
    }

    @Override
    @Nullable
    public ITreeNode<Object, Void> getParent() {
        return parent;
    }

    @Override
    public List<RigElementNode> getChildren() {
        RigHierarchy h = hierarchy.get();
        List<RigElement> under;
        if (key == null) {
            under = RigElements.roots(h);
        } else {
            RigElement element = h.find(key);
            under = element == null ? List.of() : RigElements.children(element);
        }
        List<RigElementNode> children = new ArrayList<>(under.size());
        for (RigElement child : under) {
            if (filter.isEmpty() || shows(child)) {
                children.add(new RigElementNode(hierarchy, this, child.key(), dimension + 1, filter));
            }
        }
        return children;
    }

    /** Whether an element or anything under it has the filter's text in its name. */
    private boolean shows(RigElement element) {
        if (element.name().toLowerCase(Locale.ROOT).contains(filter)) {
            return true;
        }
        for (RigElement child : RigElements.children(element)) {
            if (shows(child)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RigElementNode node && Objects.equals(node.key, key);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(key);
    }
}
