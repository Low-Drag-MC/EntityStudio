package com.lowdragmc.entitystudio.runtime.prefab.nesting;

/** Unity's {@code ObjectMatchMode}. The tops always match each other, and so do their components. */
public enum ObjectMatchMode {
    /** Only the tops. */
    NO_MATCHING_PERFORMED,
    /** By name anywhere in the tree; a name carried by more than one object, on either side, matches nothing. */
    BY_NAME,
    /** By name path from the top; siblings sharing a name pair in order and are reported. */
    BY_HIERARCHY
}
