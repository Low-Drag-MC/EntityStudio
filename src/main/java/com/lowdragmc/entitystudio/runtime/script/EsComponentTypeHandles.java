package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>A variable type for each kind of component</b> — what a variable of one kind of component is, as Unreal's object
 * reference variable is of one class: a state tree node graph's Context variable of a kind is found on its tree's owner
 * (doc 52 §4.1.1, ruling 1), where one of any component has to be bound. Named as the Add Component menu names the kind;
 * made once, from the kinds registered by then.
 */
public final class EsComponentTypeHandles {

    @Nullable
    private static volatile List<TypeHandle> all;

    private EsComponentTypeHandles() {
    }

    /** One per registered kind's class, in the order the kinds were registered. */
    public static List<TypeHandle> all() {
        List<TypeHandle> found = all;
        if (found == null) {
            List<TypeHandle> handles = new ArrayList<>();
            Set<Class<?>> seen = new HashSet<>();
            for (ESComponentType type : ESComponents.all()) {
                // a kind says its class only by making one
                ESComponent made = ESComponents.create(type.id());
                if (made != null && made.getClass() != ESComponent.class && seen.add(made.getClass())) {
                    handles.add(TypeHandleHelpers.fromType(made.getClass(), type.displayName()));
                }
            }
            found = List.copyOf(handles);
            all = found;
        }
        return found;
    }
}
