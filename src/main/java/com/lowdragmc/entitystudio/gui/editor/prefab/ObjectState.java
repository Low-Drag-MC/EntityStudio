package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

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

    /** Whether the two states are the same: an edit that changed nothing, which is not a step of the History. */
    boolean sameAs(ObjectState other) {
        return own.equals(other.own) && components.equals(other.components);
    }

    /**
     * Puts this state back on {@code object}.
     *
     * @return whether a component's data was read back: its rows may be other rows now (a mesh with more slots)
     */
    boolean restore(ESObject object) {
        object.applyOwnProperties(own);
        boolean read = false;
        for (ESComponent component : object.components()) {
            CompoundTag data = components.get(component.id());
            if (data != null && !data.equals(component.serialize())) {
                // the switch through its setter, which tells the component it went on or off: reading the data back
                // only sets the field
                if (data.contains("enabled")) {
                    component.setEnabled(data.getBoolean("enabled"));
                }
                component.deserialize(data);
                read = true;
            }
        }
        return read;
    }
}
