package com.lowdragmc.entitystudio.core.skeleton;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A named attachment point on a joint, with a local offset. Reserved for Phase 2+
 * (bone-attached colliders, equipment, VFX anchors); Phase 1 only defines the data
 * structure and its slot in the asset format — nothing consumes it yet.
 */
public record Socket(String name, int joint, Vector3f offsetTranslation, Quaternionf offsetRotation) {
}
