package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * A connector: a slot a rig module is plugged into another rig by. It has no transform; what it resolves to does.
 *
 * @implNote Unreal's {@code FRigConnectorElement}. Resolving one belongs to modular rigs, which are a later part of
 *     this work (design doc 70); the element type exists so a hierarchy can already hold and save one.
 */
public final class RigConnectorElement extends RigElement {

    /** What the connector is for, shown where it is resolved. */
    String description = "";
    /** A secondary connector is resolved after the module's primary one; a module has exactly one primary. */
    boolean primary = true;
    /** Whether the module still runs with this left unresolved. */
    boolean optional;
    /** Whether it resolves to several elements rather than one. */
    boolean array;

    RigConnectorElement(RigElementKey key) {
        super(key);
    }

    public String description() {
        return description;
    }

    public boolean isPrimary() {
        return primary;
    }

    public boolean isOptional() {
        return optional;
    }

    public boolean isArray() {
        return array;
    }
}
