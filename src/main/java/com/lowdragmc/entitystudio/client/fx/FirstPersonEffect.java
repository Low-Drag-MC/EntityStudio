package com.lowdragmc.entitystudio.client.fx;

/**
 * What an effect does while the player looks out of the body it is on, in first person (doc 67 §6.3): a renderer's
 * {@code FirstPersonRender} without the first-person layer. Photon draws every particle of the level together, in
 * the level, so one effect cannot be drawn where Minecraft draws its hands.
 */
public enum FirstPersonEffect {
    /** Not shown — the default, as the body it is on is not drawn from inside either. */
    HIDE,
    /** Shown where it is in the level. */
    WORLD
}
