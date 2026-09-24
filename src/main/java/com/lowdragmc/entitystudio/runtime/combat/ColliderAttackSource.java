package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.joml.Vector3d;

/**
 * An attack volume that is a {@link ColliderComponent} on the attacker's prefab — the default
 * source (doc 32 §3.8): placed once, visible as a gizmo, swapped with the prefab branch that
 * carries the weapon.
 *
 * <p>⚠️ {@link ColliderComponent#syncNow()} before every read, for the reason written on it: a
 * collider ticks after the animation, and this is asked from inside the animation's own update.
 * Without it every sweep would be against last tick's volume.
 */
public final class ColliderAttackSource implements AttackWindow.Source {

    private final ColliderComponent collider;
    private final String window;
    private final String bone;
    private final Vector3d position = new Vector3d();

    public ColliderAttackSource(ColliderComponent collider, String window) {
        this(collider, window, "");
    }

    /** A window's own Shape: {@code bone} is where it hangs, which is what a hit reports as its source bone. */
    public ColliderAttackSource(ColliderComponent collider, String window, String bone) {
        this.collider = collider;
        this.window = window;
        this.bone = bone == null ? "" : bone;
    }

    @Override
    public boolean sample(AttackWindow.Sample dest) {
        collider.syncNow();
        if (!collider.isInWorld()) {
            explainAbsence();
            return false;
        }
        collider.worldPositionAbsolute(position);
        dest.x = position.x;
        dest.y = position.y;
        dest.z = position.z;
        dest.rotation.set(collider.worldRotation());
        collider.worldShape(dest.shape);
        return true;
    }

    /**
     * The one absence an author can fix and would never guess: a volume on a joint that nothing is
     * posing here. On a server that is {@code ServerPoseEvaluation.NEVER}, the default — and the
     * symptom is a window that never hits anything, with nothing else to say why.
     */
    private void explainAbsence() {
        ESObject owner = collider.owner();
        if (owner == null || !owner.transform().isBoundToJoint() || owner.transform().isDrivenByPose()) {
            return;
        }
        WarnOnce.warn("attack-unposed-" + owner.name() + "-" + window,
                "attack window '{}' swings the collider on '{}', a joint nothing is posing here, "
                        + "so it is out of the world and cannot hit. On a server this means the "
                        + "animation blueprint's Server Pose Evaluation is Never; it needs to be "
                        + "While Montage Playing.", window, owner.name());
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
