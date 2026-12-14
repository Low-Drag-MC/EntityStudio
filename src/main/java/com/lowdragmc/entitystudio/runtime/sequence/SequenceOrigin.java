package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * Where a playback is laid out from: every position and facing a sequence keys is relative to it, so a finisher
 * authored once plays wherever the fight is.
 *
 * <p>Fixed when the playback starts: the body it was taken from is usually one the sequence itself moves.
 *
 * <p>Its rotation is turned as a body is, front +Z, which is what the keys are measured in; a tree put down at it is
 * turned by {@link #treeRotation} (doc 84).
 *
 * @implNote Unreal's {@code UDefaultLevelSequenceInstanceData::TransformOrigin}.
 */
public record SequenceOrigin(Vec3 position, Quaternionfc rotation) {

    /** The level's own zero, unturned: a sequence keyed in level coordinates. */
    public static final SequenceOrigin LEVEL = new SequenceOrigin(Vec3.ZERO, new Quaternionf());

    /** At {@code position}, facing {@code yaw} (degrees, as an entity's). */
    public static SequenceOrigin at(Vec3 position, float yaw) {
        return new SequenceOrigin(position, Orientation.toQuaternion(yaw, 0f, 0f, new Quaternionf()));
    }

    /** Where {@code entity} stands, facing as its body faces: a mover's facing, not its controller's look. */
    public static SequenceOrigin of(Entity entity) {
        return at(entity.position(), Simulations.yawOf(entity));
    }

    /** Where a tree stands in the level, facing as it is turned: {@code rotation} is its root's. */
    public static SequenceOrigin ofTree(Vec3 position, Quaternionfc rotation) {
        return new SequenceOrigin(position, Orientation.asBody(rotation, new Quaternionf()));
    }

    /** How a tree put down here is turned: the rotation its root gets. */
    public Quaternionf treeRotation() {
        return Orientation.asRotation(rotation, new Quaternionf());
    }

    public Vec3 toLevel(float x, float y, float z) {
        Vector3f turned = rotation.transform(new Vector3f(x, y, z));
        return position.add(turned.x, turned.y, turned.z);
    }

    /** The inverse of {@link #toLevel(float, float, float)}. */
    public Vector3f fromLevel(Vec3 point) {
        Vec3 from = point.subtract(position);
        return new Quaternionf(rotation).conjugate().transform(new Vector3f((float) from.x, (float) from.y, (float)
                from.z));
    }

    /** Degrees, as an entity's yaw: what the sequence's yaws are measured from. */
    public float yaw() {
        return Orientation.yawPitchRollOf(new Quaternionf(rotation), new Vector3f()).x;
    }

    public Quaternionf toLevel(Quaternionfc local, Quaternionf dest) {
        return rotation.mul(local, dest);
    }

    /** The inverse of {@link #toLevel(Quaternionfc, Quaternionf)}. */
    public Quaternionf fromLevel(Quaternionfc level, Quaternionf dest) {
        return new Quaternionf(rotation).conjugate().mul(level, dest);
    }
}
