package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An attack volume the window carries itself: a shape hung on a bone at an offset and a turn —
 * doc 32 §3.2's {@code Shape} mode, for "this one stretch of the montage gets a hit box" without
 * touching the prefab. Composed the way a collider on that bone would be
 * ({@code ColliderComponent.placeInWorld}): the bone's world matrix, then the offset, then the
 * turn, YXZ; the shape at the matrix's uniform scale.
 *
 * <p>⚠️ The bone is asked <b>relative to the host's own position</b>
 * ({@link BoneLocator#boneWorld(String, Matrix4f, float, double, double, double)}), and the
 * host's double position is added back afterwards: a level position in a float is a whole block
 * out where a game test's structures live, and this volume is smaller than a block.
 *
 * <p>An empty bone is the body itself — the same fallback an effect notify uses. A bone the pose
 * does not know is <b>not</b> that: a sword that hits from the pelvis because "Hand_R" was
 * misspelled is worse than one that never hits and says why, so it is said once and the source
 * stays out.
 */
public final class BoneAttackSource implements AttackWindow.Source {

    private final BoneLocator bones;
    private final PrefabInstance tree;
    private final Entity host;
    private final String bone;
    private final EsShape shape;
    private final String window;

    private final Matrix4f local = new Matrix4f();
    private final Matrix4f world = new Matrix4f();
    private final Vector3f translation = new Vector3f();

    public BoneAttackSource(BoneLocator bones, PrefabInstance tree, Entity host, String bone,
                            EsShape shape, Vector3f offset, Vector3f rotationDegrees, String window) {
        this.bones = bones;
        this.tree = tree;
        this.host = host;
        this.bone = bone == null ? "" : bone;
        this.shape = shape;
        this.window = window;
        // YXZ, the order the rest of this project turns things in
        Quaternionf turn = new Quaternionf()
                .rotateY((float) Math.toRadians(rotationDegrees.y))
                .rotateX((float) Math.toRadians(rotationDegrees.x))
                .rotateZ((float) Math.toRadians(rotationDegrees.z));
        local.translationRotateScale(offset.x, offset.y, offset.z, turn.x, turn.y, turn.z, turn.w, 1f, 1f, 1f);
    }

    @Override
    public boolean sample(AttackWindow.Sample dest) {
        double ox = host.getX();
        double oy = host.getY();
        double oz = host.getZ();
        if (bone.isEmpty()) {
            tree.hostToWorld(world, 1f, ox, oy, oz);
        } else if (!bones.boneWorld(bone, world, 1f, ox, oy, oz)) {
            WarnOnce.warn("attack-no-bone-" + bone + "-" + window,
                    "attack window '{}' hangs its shape on bone '{}', which the pose here does not "
                            + "have — a misspelling, or a server whose Server Pose Evaluation is "
                            + "Never. The window cannot hit until it does.", window, bone);
            return false;
        }
        world.mul(local);
        world.getTranslation(translation);
        world.getUnnormalizedRotation(dest.rotation);
        if (dest.rotation.lengthSquared() > 1.0E-12f) {
            dest.rotation.normalize();
        }
        if (!Float.isFinite(translation.x) || !Float.isFinite(translation.y) || !Float.isFinite(translation.z)
                || !Float.isFinite(dest.rotation.w)) {
            return false;   // a degenerate matrix is not a place, the same answer a collider gives
        }
        dest.x = ox + translation.x;
        dest.y = oy + translation.y;
        dest.z = oz + translation.z;
        shape.scaled(ColliderComponent.uniformScale(world), dest.shape);
        return true;
    }

    @Override
    @Nullable
    public ColliderComponent collider() {
        return null;
    }

    @Override
    public String bone() {
        return bone;
    }
}
