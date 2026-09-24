package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** An object's own properties and its components' data by id, for an undo to put back. */
record ObjectState(CompoundTag own, Map<UUID, CompoundTag> components) {

    static ObjectState of(ESObject object) {
        Map<UUID, CompoundTag> components = new HashMap<>();
        for (ESComponent component : object.components()) {
            components.put(component.id(), component.serialize());
        }
        return new ObjectState(object.ownProperties(), components);
    }

    /** This state without the components {@code other} holds the same data for — what a History entry keeps. */
    ObjectState changedFrom(ObjectState other) {
        Map<UUID, CompoundTag> changed = new HashMap<>();
        components.forEach((id, data) -> {
            if (!data.equals(other.components.get(id))) {
                changed.put(id, data);
            }
        });
        return new ObjectState(own, changed);
    }

    void restore(ESObject object) {
        object.applyOwnProperties(own);
        for (ESComponent component : object.components()) {
            CompoundTag data = components.get(component.id());
            if (data != null && !data.equals(component.serialize())) {
                component.deserialize(data);
            }
        }
    }
}
