package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the blueprint outliner. The tree is tiny and fully derived from the document, so
 * children are recreated on every {@code getChildren()} call (the {@code ESObjectTreeNode}
 * pattern) and value equality on (kind, key) keeps the {@code TreeList}'s per-tick diff stable.
 *
 * <pre>
 * ROOT (flattened away)
 *   MAIN_GRAPH
 *   EVENT_GRAPH
 *   LAYERS
 *     LAYER ...
 *   VARIABLES
 *     VARIABLE ...
 * </pre>
 */
public class AbpTreeNode implements ITreeNode<Object, Void> {

    public enum Kind {
        ROOT,
        BASIC_SETTINGS,
        PREVIEW_VALUES,
        MAIN_GRAPH,
        EVENT_GRAPH,
        LAYERS,
        LAYER,
        VARIABLES,
        VARIABLE
    }

    private final AnimationBlueprint blueprint;

    @Nullable
    private final AbpTreeNode parent;

    private final Kind kind;
    private final Object key;
    private final int dimension;

    public AbpTreeNode(AnimationBlueprint blueprint) {
        this(blueprint, null, Kind.ROOT, Kind.ROOT, 0);
    }

    private AbpTreeNode(
            AnimationBlueprint blueprint, @Nullable AbpTreeNode parent, Kind kind, Object key, int dimension) {
        this.blueprint = blueprint;
        this.parent = parent;
        this.kind = kind;
        this.key = key;
        this.dimension = dimension;
    }

    public Kind kind() {
        return kind;
    }

    /** The variable this row stands for, or null on any other kind. */
    @Nullable
    public com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase variable() {
        return key
                        instanceof
                        com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase variable
                ? variable
                : null;
    }

    /** The animation layer this row stands for, or null on any other kind. */
    @Nullable
    public AbpLayer layer() {
        return key instanceof AbpLayer layer ? layer : null;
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
        return kind != Kind.ROOT && kind != Kind.VARIABLES && kind != Kind.LAYERS;
    }

    @Override
    public @Nullable ITreeNode<Object, Void> getParent() {
        return parent;
    }

    /** The concrete type is the point: the outliner reads {@link #kind()} off every row. */
    @Override
    public List<AbpTreeNode> getChildren() {
        List<AbpTreeNode> children = new ArrayList<>();
        switch (kind) {
            case ROOT -> {
                children.add(new AbpTreeNode(blueprint, this, Kind.BASIC_SETTINGS, Kind.BASIC_SETTINGS, dimension + 1));
                children.add(new AbpTreeNode(blueprint, this, Kind.PREVIEW_VALUES, Kind.PREVIEW_VALUES, dimension + 1));
                children.add(new AbpTreeNode(blueprint, this, Kind.MAIN_GRAPH, Kind.MAIN_GRAPH, dimension + 1));
                children.add(new AbpTreeNode(blueprint, this, Kind.EVENT_GRAPH, Kind.EVENT_GRAPH, dimension + 1));
                children.add(new AbpTreeNode(blueprint, this, Kind.LAYERS, Kind.LAYERS, dimension + 1));
                children.add(new AbpTreeNode(blueprint, this, Kind.VARIABLES, Kind.VARIABLES, dimension + 1));
            }
            case LAYERS -> {
                for (AbpLayer layer : blueprint.layers()) {
                    children.add(new AbpTreeNode(blueprint, this, Kind.LAYER, layer, dimension + 1));
                }
            }
            case VARIABLES -> {
                for (var variable : blueprint.variables()) {
                    children.add(new AbpTreeNode(blueprint, this, Kind.VARIABLE, variable, dimension + 1));
                }
            }
            default -> {}
        }
        return children;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AbpTreeNode node && node.kind == kind && node.key == key;
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, System.identityHashCode(key));
    }
}
