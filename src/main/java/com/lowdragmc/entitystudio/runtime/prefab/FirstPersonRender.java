package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * What a renderer does while the player looks out of the body it belongs to, in first person (doc 67 §6.3).
 * {@link #HIDE} by default, Minecraft's own rule for the body you are in.
 *
 * <p>Three common set-ups: leave everything hidden (first person shows Minecraft's hands); set the body's mesh to
 * {@link #LAYER} and hide its head bones, so the same body and animation are seen from inside; or add a first-person
 * model with its own animation, its renderers set to {@link #LAYER} and hidden in third person
 * ({@link ThirdPersonRender#HIDE}).
 *
 * @implNote Unreal's {@code EFirstPersonPrimitiveType}, per primitive component, keyed to whether the viewer owns the
 *           actor; Unreal has no perspective a player switches, so here it is keyed to first person.
 */
public enum FirstPersonRender {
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
    LAYER
}
