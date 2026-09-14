package com.lowdragmc.entitystudio.core.warp;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The switch-off conditions a body has, by the warp target they sit on — Unreal's
 * {@code SwitchOffConditions} array on {@code UMotionWarpingComponent}
 * ({@code MotionWarpingComponent.h:278-279}) and its {@code UpdateSwitchOffConditions}
 * ({@code .cpp:359-424}), which is {@link #evaluate}.
 *
 * <p>Local to the side that runs the solver: the conditions are read each tick against that
 * side's world, and what they change is the targets, which are what travels.
 */
public final class SwitchOffConditions {

    private final Map<String, List<SwitchOffCondition>> byTarget = new LinkedHashMap<>();

    /** Attaches a condition to the target of that name — {@code AddSwitchOffCondition}. */
    public void add(String targetName, SwitchOffCondition condition) {
        if (targetName == null || targetName.isEmpty() || condition == null) {
            return;
        }
        byTarget.computeIfAbsent(targetName, k -> new ArrayList<>(1)).add(condition);
    }

    /** Drops every condition of that target — {@code RemoveSwitchOffConditions}. */
    public boolean remove(String targetName) {
        return byTarget.remove(targetName) != null;
    }

    public List<SwitchOffCondition> of(String targetName) {
        List<SwitchOffCondition> found = byTarget.get(targetName);
        return found == null ? List.of() : Collections.unmodifiableList(found);
    }

    public boolean isEmpty() {
        return byTarget.isEmpty();
    }

    public void clear() {
        byTarget.clear();
    }

    public Iterable<String> targetNames() {
        return Collections.unmodifiableSet(byTarget.keySet());
    }

    /**
     * Judges every condition and applies its effect to its target, in place:
     * <ul>
     *   <li>{@code CANCEL_FOLLOW}: the target stops following, where it is now;</li>
     *   <li>{@code CANCEL_WARPING}: the target and its conditions are removed;</li>
     *   <li>the two pauses: set on the target while the condition holds, cleared when it does
     *       not — Unreal rewrites both bits every update ({@code :420-421}).</li>
     * </ul>
     *
     * @param owner   the warped body's feet, world; the "owner actor" every condition measures from
     * @param locator answers a condition measured against another entity; {@link EntityLocator#NONE} skips those
     * @param scripts answers {@link ScriptCondition}s; null skips those
     */
    public void evaluate(WarpTargetSet targets, Vector3d owner, float ownerYaw, EntityLocator locator,
                         @Nullable ConditionEvaluator scripts) {
        if (byTarget.isEmpty() || targets.isEmpty()) {
            return;
        }
        double[] other = new double[4];
        targets.replaceAll(target -> {
            List<SwitchOffCondition> conditions = byTarget.get(target.name());
            if (conditions == null || conditions.isEmpty()) {
                return target;
            }
            boolean cancel = false;
            boolean pauseWarping = false;
            boolean pauseRootMotion = false;
            WarpTarget result = target;
            for (int i = 0; i < conditions.size(); i++) {
                SwitchOffCondition condition = conditions.get(i);
                if (!condition.isValid()) {
                    continue;
                }
                ConditionContext ctx = contextFor(condition, target, owner, ownerYaw, locator, scripts, other);
                if (ctx == null || !condition.check(ctx)) {
                    continue;
                }
                switch (condition.effect) {
                    case CANCEL_FOLLOW -> {
                        if (result.isFollowing()) {
                            result = result.withFollow(false);
                        }
                    }
                    case CANCEL_WARPING -> cancel = true;
                    case PAUSE_WARPING -> pauseWarping = true;
                    case PAUSE_ROOT_MOTION -> pauseRootMotion = true;
                }
            }
            if (cancel) {
                byTarget.remove(target.name());
                return null;
            }
            return result.withPaused(pauseWarping, pauseRootMotion);
        });
    }

    @Nullable
    private static ConditionContext contextFor(SwitchOffCondition condition, WarpTarget target, Vector3d owner,
                                               float ownerYaw, EntityLocator locator,
                                               @Nullable ConditionEvaluator scripts, double[] scratch) {
        if (condition.useWarpTargetAsLocation) {
            return new ConditionContext(owner, ownerYaw, new Vector3d(target.x(), target.y(), target.z()),
                    target.yaw(), scripts);
        }
        if (locator == null || !locator.locate(condition.targetEntityId, "", scratch)) {
            return null;
        }
        return new ConditionContext(owner, ownerYaw, new Vector3d(scratch[0], scratch[1], scratch[2]),
                (float) scratch[3], scripts);
    }

    @Override
    public String toString() {
        return byTarget.toString();
    }
}
