package com.lowdragmc.entitystudio.runtime.prefab.nesting;

/**
 * <b>How the objects of a tree are found in a prefab</b> when the tree becomes an occurrence of it
 * (doc 42 §8) — Unity's {@code ObjectMatchMode}, value for value. The two tops are each other in
 * every mode, and so are their components.
 */
public enum ObjectMatchMode {
    /** Only the tops are each other; nothing below them is looked for. */
    NO_MATCHING_PERFORMED,
    /**
     * By name alone, wherever the object is: where it hangs is not asked. A name more than one object
     * carries, on either side, finds nothing — Unity: "the match cannot be performed".
     */
    BY_NAME,
    /**
     * By the whole name path from the top. Unity asks for siblings with names of their own; siblings
     * sharing one are paired in order here, which is right unless those very siblings were reordered,
     * and every such name is said in the report.
     */
    BY_HIERARCHY
}
