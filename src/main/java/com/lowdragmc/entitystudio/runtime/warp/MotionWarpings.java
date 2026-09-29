package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.AngleToTargetCondition;
import com.lowdragmc.entitystudio.core.warp.CompositeCondition;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.ScriptCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the motion warping component a thing belongs to — the same three "looking out" rules
 * {@code AbilitySystems.of} follows (README §3.0): up this object's tree, across the entity's
 * mounts, then anywhere below the root. Unreal reaches it with
 * {@code GetComponentByClass<UMotionWarpingComponent>()} on the actor; a prefab tree needs the
 * walk.
 *
 * <p>And the switch-off conditions a script makes — Unreal's static {@code CreateSwitchOff…Condition} functions,
 * here because the conditions themselves ({@code core.warp}) know nothing of an entity.
 */
@ScriptClass(category = "es_motion_warping")
public final class MotionWarpings {

    private MotionWarpings() {
    }

    @Nullable
    public static MotionWarpingComponent of(@Nullable Object host) {
        if (host instanceof ESTarget target) {
            host = target.targetObject();
        }
        if (host instanceof Entity entity) {
            return of(entity);
        }
        if (!(host instanceof ESObject object)) {
            return null;
        }
        MotionWarpingComponent found = object.getComponentInParent(MotionWarpingComponent.class);
        if (found != null) {
            return found;
        }
        PrefabInstance tree = object.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        if (entity != null) {
            found = entity.find(MotionWarpingComponent.class);
            if (found != null) {
                return found;
            }
        }
        return object.root().getComponentInChildren(MotionWarpingComponent.class);
    }

    @Nullable
    public static MotionWarpingComponent of(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        return runtime == null ? null : runtime.find(MotionWarpingComponent.class);
    }

    // ---- switch-off conditions: Unreal's CreateSwitchOff…Condition ----

    /**
     * A condition that holds when the body is nearer or farther than a distance from the location — Unreal's
     * {@code CreateSwitchOffDistanceCondition}. Add it to a warp target with Add Switch Off Condition.
     *
     * @param effect        what holding does to the target: stop following, stop warping, pause the warp, or pause the
     *                      root motion
     * @param operator      nearer or farther
     * @param axes          every axis, only the horizontal ones, or only the vertical
     * @param distance      how far, in blocks
     * @param useWarpTarget measure against the warp target it sits on; off, against the entity
     * @param entity        what to measure against when Use Warp Target is off
     */
    @ScriptCallable(name = "createSwitchOffDistanceCondition", pure = true)
    public static SwitchOffCondition distanceCondition(SwitchOffEffect effect, DistanceCondition.Op operator,
                                                       DistanceCondition.Axes axes, float distance,
                                                       @ScriptPin(defaultValue = "true") boolean useWarpTarget,
                                                       @Nullable Entity entity) {
        return new DistanceCondition(effect, operator, axes, distance, useWarpTarget, idOf(entity));
    }

    /**
     * A condition that holds when the location is more or less than an angle off where the body faces — Unreal's
     * {@code CreateSwitchOffAngleToTargetCondition}.
     *
     * @param effect         what holding does to the target
     * @param operator       less or more than the angle
     * @param angle          degrees
     * @param ignoreVertical measure horizontally only
     * @param useWarpTarget  measure against the warp target it sits on; off, against the entity
     * @param entity         what to measure against when Use Warp Target is off
     */
    @ScriptCallable(name = "createSwitchOffAngleToTargetCondition", pure = true)
    public static SwitchOffCondition angleCondition(SwitchOffEffect effect, AngleToTargetCondition.Op operator,
                                                    float angle, boolean ignoreVertical,
                                                    @ScriptPin(defaultValue = "true") boolean useWarpTarget,
                                                    @Nullable Entity entity) {
        return new AngleToTargetCondition(effect, operator, angle, ignoreVertical, useWarpTarget, idOf(entity));
    }

    /**
     * Two conditions joined by or, or by and, judged against the same location — Unreal's
     * {@code CreateSwitchOffCompositeCondition}; this one's effect is what applies.
     *
     * @param effect        what holding does to the target
     * @param a             one condition
     * @param logic         or, or and
     * @param b             the other
     * @param useWarpTarget measure against the warp target it sits on; off, against the entity
     * @param entity        what to measure against when Use Warp Target is off
     * @return the condition; nothing when either side is missing
     */
    @Nullable
    @ScriptCallable(name = "createSwitchOffCompositeCondition", pure = true)
    public static SwitchOffCondition compositeCondition(SwitchOffEffect effect, @Nullable SwitchOffCondition a,
                                                        CompositeCondition.LogicOp logic,
                                                        @Nullable SwitchOffCondition b,
                                                        @ScriptPin(defaultValue = "true") boolean useWarpTarget,
                                                        @Nullable Entity entity, ScriptContext run) {
        if (a == null || b == null) {
            // said once per script that does it, not once for all of them
            String where = ScriptTargets.ownerName(run);
            WarnOnce.warn("warp-composite-missing-side:" + where, "Create Switch Off Composite Condition on '{}' needs "
                    + "both sides; it made no condition", where);
            return null;
        }
        return new CompositeCondition(effect, a, logic, b, useWarpTarget, idOf(entity));
    }

    /**
     * A condition the script decides — Unreal's {@code CreateSwitchOffBlueprintableCondition}: an On Warp Condition
     * entry of this event runs and answers with Set Warp Condition. Nothing answering means it does not hold.
     *
     * @param effect        what holding does to the target
     * @param event         the On Warp Condition entry's event
     * @param useWarpTarget measure against the warp target it sits on; off, against the entity
     * @param entity        what to measure against when Use Warp Target is off
     */
    @ScriptCallable(name = "createSwitchOffScriptCondition", pure = true)
    public static SwitchOffCondition scriptCondition(SwitchOffEffect effect, String event,
                                                     @ScriptPin(defaultValue = "true") boolean useWarpTarget,
                                                     @Nullable Entity entity) {
        return new ScriptCondition(effect, event, useWarpTarget, idOf(entity));
    }

    private static int idOf(@Nullable Entity entity) {
        return entity == null ? 0 : entity.getId();
    }
}
