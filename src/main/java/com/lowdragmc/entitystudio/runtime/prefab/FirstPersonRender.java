package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * What an object does while the player looks out of the body it belongs to, in first person (doc 67 §6.3). Saved on
 * the object and passed down the tree: one left at {@link #INHERIT} does as its parent does, and at the root that is
 * {@link #HIDE}, Minecraft's own rule for the body you are in.
 *
 * <p>Three common set-ups: leave everything hidden (first person shows Minecraft's hands); set the body's root to
 * {@link #LAYER} and hide its head bones, so the same body and animation are seen from inside; or add a subtree of
 * its own, a first-person model with its own animation, set to {@link #LAYER} and hidden in third person
 * ({@link ThirdPersonRender#HIDE}).
 *
 * @implNote Unreal's {@code EFirstPersonPrimitiveType} is the same idea, per primitive component, keyed to whether
 *           the viewer owns the actor; Unreal has no perspective a player switches, so here it is keyed to first
 *           person, and set on objects for their subtree.
 */
public enum FirstPersonRender {
    /** As the parent object does; at the root, {@link #HIDE}. */
    INHERIT,
    /** Not drawn. */
    HIDE,
    /**
     * Drawn where it is in the level, sharing the level's depth: feet seen looking down, and hidden behind a wall like
     * anything else.
     */
    WORLD,
    /**
     * Drawn where Minecraft draws its hands: after the level, over a cleared depth buffer, at the first-person camera's
     * own field of view. Always in front, never through a wall.
     */
    LAYER;

    /** This object's answer, given its parent's resolved one. */
    public FirstPersonRender resolve(FirstPersonRender parent) {
        return this == INHERIT ? parent : this;
    }

    /** What the root's {@link #INHERIT} means. */
    public static final FirstPersonRender ROOT = HIDE;
}
