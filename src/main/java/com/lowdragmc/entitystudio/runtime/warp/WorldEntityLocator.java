package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.warp.EntityLocator;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * {@link EntityLocator} over a level: an entity by id, its feet and its body yaw, or one of its
 * bones off its last evaluated pose — what a following {@code WarpTarget} reads every tick, and
 * what Unreal's {@code FMotionWarpingTarget::GetTargetTransformFromComponent} reads from a scene
 * component and a socket ({@code RootMotionModifier.cpp:65-82}).
 *
 * <p>The body yaw is the mover's when the entity has one (the simulated facing, which is what a
 * watcher is shown), a living entity's {@code yBodyRot} otherwise, and the look yaw for anything
 * else — the same order {@code MovementComponent.applyOrientation} writes them in.
 *
 * <p>A bone that cannot be answered — no blueprint on the entity, or a server that evaluates no
 * pose — falls back to the entity's own position and says so once, as Unreal's warns and returns
 * the component transform ({@code :73-79}).
 */
public final class WorldEntityLocator implements EntityLocator {

    private final Level level;
    private final Matrix4f scratch = new Matrix4f();
    private final Vector3f position = new Vector3f();

    public WorldEntityLocator(Level level) {
        this.level = level;
    }

    @Override
    public boolean locate(int entityId, String bone, double[] out) {
        Entity entity = entityId > 0 ? level.getEntity(entityId) : null;
        if (entity == null || !entity.isAlive()) {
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
