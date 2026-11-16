package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Whether an object is drawn in third person: the player's own body seen from behind or in front (F5), and every body
 * as anybody else sees it (doc 67 §6.3). Saved on the object and passed down the tree: one left at {@link #INHERIT}
 * draws as its parent does, and at the root that is {@link #DRAW}.
 *
 * <p>Off for what exists only to be seen from inside the body, such as a pair of first-person arms.
 */
public enum ThirdPersonRender {
    /** As the parent object does; at the root, {@link #DRAW}. */
    INHERIT,
    DRAW,
    HIDE;

    /** This object's answer, given its parent's resolved one. */
    public ThirdPersonRender resolve(ThirdPersonRender parent) {
        return this == INHERIT ? parent : this;
    }

    /** What the root's {@link #INHERIT} means. */
    public static final ThirdPersonRender ROOT = DRAW;
}
