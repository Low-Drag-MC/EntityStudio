package com.lowdragmc.entitystudio.runtime.camera;

/**
 * Where a camera with no spring arm is placed (doc 67 §6.2).
 */
public enum CameraAnchor {
    /**
     * At Minecraft's eyes, moved by where this object sits in the body: left where it was made, the camera is
     * Minecraft's own, and the eye height is the body shape's. The default.
     */
    EYES,
    /**
     * Exactly where this object is in the body: on a head bone, wherever the animation puts the head, so the view
     * moves with the walk. What a first-person camera on a head wants.
     */
    OBJECT
}
