package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Type;

/**
 * <b>A graph variable's type as a state tree property's, and its value across</b> — what a state tree node graph's variable
 * is to the tree's bindings ({@code our-graph-nodes.md} §5.3): a number or a bool as the tree's own primitive, a gameplay
 * tag — a string in the graph — as a {@link GameplayTag}, any other class as itself. A value goes into the graph's variable
 * before each of the node's callbacks and comes back after ({@code StateTreeGraphNodeRun}).
 */
public final class StateTreeGraphTypes {

    private StateTreeGraphTypes() {
    }

    /** The property type of a variable of {@code handle}; {@code Object} for one that names no class. */
    public static StateTreePropertyType propertyType(TypeHandle handle) {
        if (EsTagTypeHandles.TAG.equals(handle)) {
            return StateTreePropertyType.of(GameplayTag.class);
        }
        Type type = handle.resolve();
        if (!(type instanceof Class<?> raw)) {
            return StateTreePropertyType.of(Object.class);
        }
        return StateTreePropertyType.of(StateTreeStructs.unbox(raw));
    }

    /** A graph variable's value as the tree keeps it. */
    @Nullable
    public static Object toTree(@Nullable Object graphValue, TypeHandle handle) {
        if (EsTagTypeHandles.TAG.equals(handle)) {
            GameplayTag tag = graphValue instanceof String text && !text.isEmpty() ? GameplayTag.tryOf(text) : null;
            return tag == null ? GameplayTag.NONE : tag;
        }
        return graphValue;
    }

    /** A tree value as the graph's variable keeps it. */
    @Nullable
    public static Object toGraph(@Nullable Object treeValue, TypeHandle handle) {
        if (EsTagTypeHandles.TAG.equals(handle)) {
            return treeValue instanceof GameplayTag tag && tag != GameplayTag.NONE ? tag.name() : "";
        }
        return treeValue;
    }
}
