package com.lowdragmc.entitystudio.core.warp;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a {@link SwitchOffCondition} is judged against: the body being warped, and the location the
 * condition is about — the warp target's, or another entity's when the condition said so
 * ({@code bUseWarpTargetAsTargetLocation}, {@code MotionWarpingSwitchOffCondition.h:65-67}).
 *
 * @param owner       the warped body's feet, world
 * @param ownerYaw    its facing, body yaw degrees
 * @param location    what the condition measures against, world
 * @param locationYaw its facing
 * @param scripts     what answers a {@link ScriptCondition}; null where no script runs
 */
public record ConditionContext(Vector3f owner, float ownerYaw, Vector3f location, float locationYaw,
                               @Nullable ConditionEvaluator scripts) {

    public ConditionContext {
        owner = new Vector3f(owner);
        location = new Vector3f(location);
    }

    public float dx() {
        return location.x - owner.x;
    }

    public float dy() {
        return location.y - owner.y;
    }

    public float dz() {
        return location.z - owner.z;
    }
}
