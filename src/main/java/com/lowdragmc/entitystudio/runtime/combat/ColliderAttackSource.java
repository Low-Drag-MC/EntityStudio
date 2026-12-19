package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * An attack volume that is a {@link ColliderComponent} on the attacker's prefab — the default source (doc 32 §3.8):
 * placed once, visible as a gizmo, swapped with the prefab branch that carries the weapon.
 *
 * <p>{@link ColliderComponent#syncNow()} before every read: a collider ticks after the animation, and this is asked
 * from inside the animation's own update. Without it every sweep would be against last tick's volume.
 *
 * <p>A volume a pose carries — on a joint's object, or a window's Shape on a bone — is also captured every sample
 * against that pose ({@link PoseFollow}), so the sweep can ask where it was between two samples
 * ({@link #sampleBetween}).
 */
public final class ColliderAttackSource implements AttackWindow.Source {

    private final ColliderComponent collider;
    private final String window;
    private final String bone;
    /** The pose a Shape's bone is of; null for a collider on an object, which finds its joint itself. */
    @Nullable
    private final IPoseSource bonePose;

    private final Vector3d position = new Vector3d();
    private final PoseFollow follow = new PoseFollow();
    private final Matrix4f rig = new Matrix4f();
    private final Matrix4f volume = new Matrix4f();
    private final double[] between = new double[3];
    /** Whether the window it swings for follows a pose — off, no sample is captured against one. */
    private boolean following = true;

    public ColliderAttackSource(ColliderComponent collider, String window) {
        this(collider, window, "", null);
    }

    /** A window's own Shape: {@code bone} is where it hangs, which is what a hit reports as its source bone. */
    public ColliderAttackSource(ColliderComponent collider, String window, String bone) {
        this(collider, window, bone, null);
    }

    /** The same, with the pose the bone is of — so its sweep can follow that pose. */
    public ColliderAttackSource(
            ColliderComponent collider, String window, String bone, @Nullable IPoseSource bonePose) {
        this.collider = collider;
        this.window = window;
        this.bone = bone == null ? "" : bone;
        this.bonePose = bonePose;
    }

    @Override
    public boolean sample(AttackWindow.Sample dest) {
        collider.syncNow();
        if (!collider.isInWorld()) {
            explainAbsence();
            follow.reset();
            return false;
        }
        collider.worldPositionAbsolute(position);
        dest.x = position.x;
        dest.y = position.y;
        dest.z = position.z;
        dest.rotation.set(collider.worldRotation());
        collider.worldShape(dest.shape);
        if (following) {
            capture();
        }
        return true;
    }

    @Override
    public void followPose(boolean on) {
        following = on;
        if (!on) {
            follow.reset();
        }
    }

    /**
     * This sample against the pose that carries the volume, if one does: the rig and the volume measured from the
     * origin the volume itself was placed from ({@link ColliderComponent#placedOrigin()}).
     *
     * <p>Asking the rig where it is in the level allocates a little ({@code PrefabInstance.hostToWorld} reads the
     * host's position and turn into new objects), exactly as the volume's own placement does each tick.
     */
    private void capture() {
        IPoseSource pose = bonePose;
        int joint = -1;
        if (pose != null) {
            Skeleton skeleton = pose.poseSkeleton();
            joint = skeleton == null ? -1 : skeleton.indexOf(bone);
        } else {
            ESObject carrier = collider.jointObject();
            if (carrier != null) {
                pose = carrier.transform().jointSource();
                joint = carrier.transform().jointIndex();
            }
        }
        ESObject rigObject = pose == null ? null : pose.poseRoot();
        if (rigObject == null || joint < 0) {
            follow.capture(null, null, -1, rig, volume, 0, 0, 0);
            return;
        }
        Vector3f relative = collider.worldPosition();
        double originX = collider.placedOrigin().x();
        double originY = collider.placedOrigin().y();
        double originZ = collider.placedOrigin().z();
        rigObject.levelMatrix(rig, 1f, originX, originY, originZ);
        volume.translation(relative).rotate(collider.worldRotation());
        follow.capture(pose.poseSkeleton(), pose.modelPose(), joint, rig, volume, originX, originY, originZ);
    }

    @Override
    public boolean sampleBetween(float alpha, AttackWindow.Sample dest) {
        if (!follow.at(alpha, between, dest.rotation)) {
            return false;
        }
        dest.x = between[0];
        dest.y = between[1];
        dest.z = between[2];
        return true;
    }

    /**
     * The one absence an author can fix and would never guess: a volume on a joint that nothing is posing here — the
     * symptom is a window that never hits anything, with nothing else to say why. The window holds the server posing
     * what moves it, so on a server this is a pose no animation blueprint drives (a single clip, a Follow Pose rig with
     * no blueprint to follow) or a skeleton the server cannot read.
     */
    private void explainAbsence() {
        ESObject owner = collider.owner();
        if (owner == null
                || !owner.transform().isBoundToJoint()
                || owner.transform().isDrivenByPose()) {
            return;
        }
        WarnOnce.warn(
                "attack-unposed-" + owner.name() + "-" + window,
                "attack window '{}' swings the collider on '{}', a joint nothing is posing here, "
                        + "so it is out of the world and cannot hit. On a server this means no animation "
                        + "blueprint poses that rig (a single clip, or a Follow Pose rig with no blueprint to "
                        + "follow), or its skeleton could not be read.",
                window,
                owner.name());
    }

    /**
     * A Shape's pose, or the one whatever carries the collider is posed by — across to another mount's bones too. None
     * for a Shape on no bone: it hangs on the body itself, which no pose moves, and holding the body posing for it would
     * pay for a pose nothing reads.
     */
    @Nullable
    @Override
    public IPoseSource pose() {
        if (bonePose != null) {
            return bone.isEmpty() ? null : bonePose;
        }
        return PoseSourceComponent.poseCarrying(collider.owner());
    }

    @Override
    public ColliderComponent collider() {
        return collider;
    }

    @Override
    public String bone() {
        return bone;
    }
}
