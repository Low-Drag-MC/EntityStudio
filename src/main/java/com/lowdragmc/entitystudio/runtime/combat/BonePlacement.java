package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;

/**
 * Where a window's own Shape hangs — a bone of the pose playing it (doc 41 §7.2). The volume's offset and turn go on
 * top, as they would for a collider an object on that bone carried.
 *
 * <p>An empty bone is the body itself — the same fallback an effect notify uses. A bone the pose does not know is not
 * that: a sword that hits from the pelvis because "Hand_R" was misspelled is worse than one that never hits and says
 * why, so it is said once and the volume stays out of the world.
 */
public final class BonePlacement implements ColliderComponent.Placement {

    private final BoneLocator bones;
    private final PrefabInstance tree;
    private final String bone;
    private final String window;

    public BonePlacement(BoneLocator bones, PrefabInstance tree, String bone, String window) {
        this.bones = bones;
        this.tree = tree;
        this.bone = bone == null ? "" : bone;
        this.window = window == null ? "" : window;
    }

    @Override
    public String bone() {
        return bone;
    }

    @Override
    public boolean place(Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        if (bone.isEmpty()) {
            tree.hostToWorld(dest, partialTicks, originX, originY, originZ);
            return true;
        }
        if (bones.boneWorld(bone, dest, partialTicks, originX, originY, originZ)) {
            return true;
        }
        WarnOnce.warn(
                "attack-no-bone-" + bone + "-" + window,
                "attack window '{}' hangs its shape on bone '{}', which the pose here does not "
                        + "have — a misspelling, or a pose nothing evaluates here (no animation blueprint "
                        + "poses it, or its skeleton could not be read). The window cannot hit until it does.",
                window,
                bone);
        return false;
    }
}
