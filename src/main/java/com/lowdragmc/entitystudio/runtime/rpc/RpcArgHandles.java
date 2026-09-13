package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Which of the registered argument types a blueprint can name</b>, and the pin each one is.
 *
 * <p>A custom event's parameters may be any type the blackboard supports, because calling one is a
 * method call in this process — {@code Entity}, {@code Level} and the rest of KilaGraph's wire-only
 * handles included. A remote call is not: its arguments are bytes. So the list an RPC's parameter
 * rows offer is <b>the registered types that have a wire form</b>, which is a mechanically checkable
 * rule rather than a second list to keep in step — the same shape as the pose graph's
 * "{@code width() > 0} may enter an expression".
 *
 * <p>⚠️ Not every registered type is offered here. {@code entity}, {@code object_ref} and
 * {@code component_ref} cross the wire perfectly well and a Java {@code defineRpcs} declares them
 * today; what they do not have <i>yet</i> is a pin an author can wire — an author holds an
 * {@code ESObject}, not an {@code ESObjectRef}, and turning one into the other belongs to the node
 * rather than to the codec. They are absent from the picker and present in the registry, which is
 * the honest state of it.
 */
public final class RpcArgHandles {

    private RpcArgHandles() {
    }

    /** The pin an argument of this type is, or null for one with no authorable pin. */
    @Nullable
    public static TypeHandle handleOf(@Nullable RpcArgType type) {
        if (type == null) {
            return null;
        }
        Class<?> boxed = type.boxed();
        // The reference types travel as their own carrier, which is not what an author has in hand.
        if (boxed == EsRpcArgTypes.EntityRef.class
                || boxed == com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef.class
                || boxed == com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef.class) {
            return null;
        }
        // ⚠️ KilaGraph's lookup, not fromType: a vector's handle is an OVERRIDE it registered
        // (KGTypeHandles.registerOverride), so fromType(Vector3f.class) is a different handle from
        // the one a Vector3f pin has — and a declaration would never match the type carrying it.
        return KGTypeHandles.handleFor(boxed);
    }

    /** The type a pin's handle names, or null when nothing registered carries that shape. */
    @Nullable
    public static RpcArgType typeOf(@Nullable TypeHandle handle) {
        if (handle == null) {
            return null;
        }
        for (RpcArgType candidate : RpcArgTypes.all()) {
            TypeHandle mine = handleOf(candidate);
            if (mine != null && mine.equals(handle)) {
                return candidate;
            }
        }
        return null;
    }

    /** What a parameter row offers: every registered type an author can wire a pin of. */
    public static List<TypeHandle> pickable() {
        List<TypeHandle> handles = new ArrayList<>();
        for (RpcArgType candidate : RpcArgTypes.all()) {
            TypeHandle handle = handleOf(candidate);
            if (handle != null && !handles.contains(handle)) {
                handles.add(handle);
            }
        }
        return handles;
    }
}
