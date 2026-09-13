package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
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
 * <h2>⚠️ A type's pin is not always its carrier</h2>
 *
 * <p>{@code entity}, {@code object_ref} and {@code component_ref} travel as an id, a uuid and a slot
 * — and no author has one of those in hand. What they have is an {@code Entity}, an {@code ESObject}
 * and an {@code ESComponent}, which is what these pins are; the carrier is produced on the way out
 * (the type's own {@code coerce}, {@code EsRpcArgTypes}) and resolved on the way in
 * ({@code EsScriptNodes.publishRpc}), so a graph sees the live thing at both ends and the wire still
 * carries an address rather than one side's object.
 *
 * <p>So the pin is asked for here rather than taken from {@code boxed()}, and {@link #typeOf} reads
 * the same table backwards — one mapping, not two lists.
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
        // the three that travel as an address: the pin is the live thing the address names
        if (boxed == EsRpcArgTypes.EntityRef.class) {
            return KGTypeHandles.ENTITY;
        }
        if (boxed == com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef.class) {
            return EsScriptTypeHandles.OBJECT;
        }
        if (boxed == com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef.class) {
            return EsScriptTypeHandles.COMPONENT;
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
