package com.lowdragmc.entitystudio.runtime.camera;

/**
 * What Minecraft still draws of its own hands while a body is looked through in first person (doc 67 §6.2). A body
 * that draws its own arms in first person turns them off, or keeps only the held items, which then move as Minecraft
 * moves them when eating, drawing a bow or blocking.
 */
public enum VanillaHands {
    /** Minecraft's arm and whatever is held, as with no prefab. */
    HANDS_AND_ITEMS,
    /** The held items as Minecraft draws them, without its arm. */
    ITEMS_ONLY,
    /** Nothing: the body draws what is seen of its hands. */
    NONE
}
