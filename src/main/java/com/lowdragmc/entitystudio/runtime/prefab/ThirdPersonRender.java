package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Whether a renderer draws in third person: the player's own body seen from behind or in front (F5), and every body
 * as anybody else sees it (doc 67 §6.3).
 *
 * <p>Off for what exists only to be seen from inside the body, such as a pair of first-person arms.
 */
public enum ThirdPersonRender {
    DRAW,
    HIDE
}
