package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * Where a playback is laid out from: every position and facing a sequence keys is measured from here, so a finisher
 * authored once plays wherever the fight is.
 *
 * <p>Taken when the playback starts and still from then on: the body it was taken from is usually one the sequence
 * itself moves.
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

    /** Where {@code entity} stands and the way its body faces, now. */
    public static SequenceOrigin of(Entity entity) {
        return at(entity.position(), entity.getYRot());
    }

    /** A point of the sequence, in the level. */
    public Vec3 toLevel(float x, float y, float z) {
        Vector3f turned = rotation.transform(new Vector3f(x, y, z));
        return position.add(turned.x, turned.y, turned.z);
    }

    /** A facing of the sequence, in the level. */
    public Quaternionf toLevel(Quaternionfc local, Quaternionf dest) {
        return rotation.mul(local, dest);
    }
}
