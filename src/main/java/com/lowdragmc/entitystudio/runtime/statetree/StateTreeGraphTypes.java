package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.kilagraph.graph.type.Vectors;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.lang.reflect.Type;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

/**
 * A graph variable's type as a state tree property's, and its value across — what a state tree node graph's variable is to
 * the tree's bindings (doc 52 research, {@code our-graph-nodes.md} §5.3): a number or a bool as the tree's own primitive, a gameplay tag, a set of them or a query — each
 * text in the graph — as {@link GameplayTag}, {@link GameplayTagContainer} and {@link GameplayTagQuery}, a double
 * three-vector as {@link Vec3} (what every position in a tree is), any other class as itself.
 */
public final class StateTreeGraphTypes {

    private StateTreeGraphTypes() {}

    /** The property type of a variable of {@code handle}; {@code Object} for one that names no class. */
    public static StateTreePropertyType propertyType(TypeHandle handle) {
        if (EsTagTypeHandles.TAG.equals(handle)) {
            return StateTreePropertyType.of(GameplayTag.class);
        }
        if (EsTagTypeHandles.TAG_CONTAINER.equals(handle)) {
            return StateTreePropertyType.of(GameplayTagContainer.class);
        }
        if (EsTagTypeHandles.TAG_QUERY.equals(handle)) {
            return StateTreePropertyType.of(GameplayTagQuery.class);
        }
        if (KGTypeHandles.VEC3D.equals(handle)) {
            return StateTreePropertyType.of(Vec3.class);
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
        String text = graphValue instanceof String string ? string : "";
        if (EsTagTypeHandles.TAG.equals(handle)) {
            GameplayTag tag = text.isEmpty() ? null : GameplayTag.tryOf(text);
            return tag == null ? GameplayTag.NONE : tag;
        }
        if (EsTagTypeHandles.TAG_CONTAINER.equals(handle)) {
            return GameplayTagContainer.parse(text);
        }
        if (EsTagTypeHandles.TAG_QUERY.equals(handle)) {
            GameplayTagQuery query = GameplayTagQuery.tryParse(text);
            return query == null ? GameplayTagQuery.EMPTY : query;
        }
        if (KGTypeHandles.VEC3D.equals(handle)) {
            return switch (graphValue) {
                case Vector3dc v -> new Vec3(v.x(), v.y(), v.z());
                case Vector3fc v -> new Vec3(v.x(), v.y(), v.z());
                case null, default -> Vec3.ZERO;
            };
        }
        // a float vector variable a graph set from doubles: the tree property is the declared precision
        if (handle.resolve() instanceof Class<?> declared) {
            Object converted = Vectors.convert(graphValue, declared);
            if (converted != null) {
                return converted;
            }
        }
        return graphValue;
    }

    /** A tree value as the graph's variable keeps it. */
    @Nullable
    public static Object toGraph(@Nullable Object treeValue, TypeHandle handle) {
        if (EsTagTypeHandles.TAG.equals(handle)) {
            return treeValue instanceof GameplayTag tag && tag != GameplayTag.NONE ? tag.name() : "";
        }
        if (EsTagTypeHandles.TAG_CONTAINER.equals(handle)) {
            return treeValue instanceof GameplayTagContainer tags ? tags.write() : "";
        }
        if (EsTagTypeHandles.TAG_QUERY.equals(handle)) {
            return treeValue instanceof GameplayTagQuery query ? query.write() : "";
        }
        if (KGTypeHandles.VEC3D.equals(handle)) {
            return treeValue instanceof Vec3 v ? new Vector3d(v.x, v.y, v.z) : new Vector3d();
        }
        return treeValue;
    }
}
