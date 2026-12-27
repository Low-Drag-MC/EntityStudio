package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.warp.EntityLocator;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * {@link EntityLocator} over a level: an entity by id, its feet and its body yaw, one of its
 * bones off its last evaluated pose, or an object of one of its mounts — what a following
 * {@code WarpTarget} reads every tick, and what Unreal's
 * {@code FMotionWarpingTarget::GetTargetTransformFromComponent} reads from a scene component and a socket.
 *
 * <p>The body yaw is the mover's when the entity has one (the simulated facing, which is what a
 * watcher is shown), a living entity's {@code yBodyRot} otherwise, and the look yaw for anything
 * else — the same order {@code MovementComponent.applyOrientation} writes them in.
 *
 * <p>A body that has died is read until it is removed: whoever finishes it off is bent toward it as it falls.
 *
 * <p>A bone that cannot be answered — no blueprint on the entity, or a server that evaluates no
 * pose — falls back to the entity's own position and says so once, as Unreal's warns and returns
 * the component transform for a socket that does not exist.
 */
public final class WorldEntityLocator implements EntityLocator {

    private final Level level;
    private final Matrix4f scratch = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private final Quaternionf turn = new Quaternionf();

    public WorldEntityLocator(Level level) {
        this.level = level;
    }

    @Override
    public boolean locate(int entityId, String bone, double[] out) {
        Entity entity = entityId > 0 ? ESLevelRuntime.bodyOf(level, entityId) : null;
        if (entity == null || entity.isRemoved()) {
            return false;
        }
        float yaw = bodyYaw(entity);
        if (bone != null && !bone.isEmpty()) {
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(entity, AnimationBlueprintComponent.class);
            // measured from the entity's own position, so the float matrix holds the bone to the
            // millimetre wherever in the level the entity is — BoneLocator's origin-relative form
            if (blueprint != null
                    && blueprint
                            .boneLocator()
                            .boneWorld(bone, scratch, 1f, entity.getX(), entity.getY(), entity.getZ())) {
                scratch.getTranslation(position);
                out[0] = entity.getX() + position.x;
                out[1] = entity.getY() + position.y;
                out[2] = entity.getZ() + position.z;
                out[3] = yaw;
                return true;
            }
            ESRpc.warnOnce(
                    "warp-target-bone:" + entity.getType() + ":" + bone,
                    "a warp target follows bone '{}' of {} and this side has no pose to read it from; "
                            + "the entity's own position is used",
                    bone,
                    entity.getType());
        }
        out[0] = entity.getX();
        out[1] = entity.getY();
        out[2] = entity.getZ();
        out[3] = yaw;
        return true;
    }

    /**
     * An object of one of the entity's mounts: its place in the level and the way it faces. One this side cannot find
     * (no such mount here, a tree without it) answers nothing and says so once.
     *
     * @implNote Unreal's target goes back to where it was added once its component is gone; this one stays where it was
     *     last read, which is where the body was being carried to.
     */
    @Override
    public boolean locate(int entityId, String bone, String mount, @Nullable UUID object, double[] out) {
        if (object == null) {
            return locate(entityId, bone, out);
        }
        Entity entity = entityId > 0 ? ESLevelRuntime.bodyOf(level, entityId) : null;
        if (entity == null || entity.isRemoved()) {
            return false;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.instance(mount);
        ESObject found =
                tree == null || tree.root() == null ? null : tree.root().findByUuid(object);
        if (found == null) {
            ESRpc.warnOnce(
                    "warp-target-object:" + entity.getType() + ":" + mount + ":" + object,
                    "a warp target follows object {} on mount '{}' of {} and this side has no such object; "
                            + "it stays where it was last read, or where the entity was if it never was",
                    object,
                    mount,
                    entity.getType());
            return false;
        }
        Vec3 origin = tree.levelOrigin(1f);
        found.levelMatrix(scratch, 1f, origin.x, origin.y, origin.z).getTranslation(position);
        out[0] = origin.x + position.x;
        out[1] = origin.y + position.y;
        out[2] = origin.z + position.z;
        out[3] = yawOf(Rotations.of(scratch, turn).normalize());
        return true;
    }

    /** The way an object faces, as the yaw of a body standing in its place. */
    public static float objectYaw(ESObject object) {
        return yawOf(object.levelRotation());
    }

    /**
     * What a turn in the level does to a body's forward, with the prefab's half turn taken off as the renderer puts it
     * on ({@link PrefabInstance#MODEL_HALF_TURN}): the root object of a prefab worn by an entity faces as its body does.
     */
    private static float yawOf(Quaternionf levelRotation) {
        levelRotation.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
        return Orientation.yawPitchRollOf(levelRotation, new Vector3f()).x;
    }

    /** Which way an entity's body faces, in the order the mover writes it. */
    public static float bodyYaw(Entity entity) {
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover != null) {
            return mover.state().yaw;
        }
        if (entity instanceof LivingEntity living) {
            return living.yBodyRot;
        }
        return entity.getYRot();
    }
}
