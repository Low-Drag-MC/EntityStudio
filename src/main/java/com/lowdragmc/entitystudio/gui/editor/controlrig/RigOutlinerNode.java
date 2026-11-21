package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the rig editor's left pane. The tree is small and made from the document each time it is asked for, so
 * a row is told from another by what it is a row of and not by being the same object: that is what keeps a row
 * selected and a group open across the remaking.
 *
 * <pre>
 * ROOT (not shown)
 *   SETTINGS
 *   MAIN_GRAPH
 *   FUNCTIONS
 *     FUNCTION ...
 *   VARIABLES
 *     VARIABLE ...
 * </pre>
 */
final class RigOutlinerNode implements ITreeNode<Object, Void> {

    enum Kind {
        ROOT,
        SETTINGS,
        MAIN_GRAPH,
        FUNCTIONS,
        FUNCTION,
        VARIABLES,
        VARIABLE
    }

    private final ControlRigDocument document;

    @Nullable
    private final RigOutlinerNode parent;

    private final Kind kind;
    /** A function's document for a FUNCTION, a variable's place in the list for a VARIABLE, the kind otherwise. */
    private final Object key;

    private final int dimension;

    RigOutlinerNode(ControlRigDocument document) {
        this(document, null, Kind.ROOT, Kind.ROOT, 0);
    }

    private RigOutlinerNode(
            ControlRigDocument document, @Nullable RigOutlinerNode parent, Kind kind, Object key, int dimension) {
        this.document = document;
        this.parent = parent;
        this.kind = kind;
        this.key = key;
        this.dimension = dimension;
    }

    Kind kind() {
        return kind;
    }

    @Nullable
    ControlRigDocument.FunctionDocument function() {
        return key instanceof ControlRigDocument.FunctionDocument function ? function : null;
    }

    /** Which variable this row is, or -1 for any other row. */
    int variable() {
        return kind == Kind.VARIABLE ? (Integer) key : -1;
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Override
    public Object getKey() {
        return key;
    }

    @Override
    public Void getContent() {
        return null;
    }

    @Override
    public boolean isLeaf() {
        return kind != Kind.ROOT && kind != Kind.FUNCTIONS && kind != Kind.VARIABLES;
    }

    @Override
    @Nullable
    public ITreeNode<Object, Void> getParent() {
        return parent;
    }

    @Override
    public List<RigOutlinerNode> getChildren() {
        List<RigOutlinerNode> children = new ArrayList<>();
        switch (kind) {
            case ROOT -> {
                for (Kind each : List.of(Kind.SETTINGS, Kind.MAIN_GRAPH, Kind.FUNCTIONS, Kind.VARIABLES)) {
                    children.add(new RigOutlinerNode(document, this, each, each, dimension + 1));
                }
            }
            case FUNCTIONS -> {
                for (ControlRigDocument.FunctionDocument function : document.functionDocuments()) {
                    children.add(new RigOutlinerNode(document, this, Kind.FUNCTION, function, dimension + 1));
                }
            }
            case VARIABLES -> {
                for (int i = 0; i < document.variables().size(); i++) {
                    children.add(new RigOutlinerNode(document, this, Kind.VARIABLE, i, dimension + 1));
                }
            }
            default -> {}
        }
        return children;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RigOutlinerNode node && node.kind == kind && node.key.equals(key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, key);
    }
}
