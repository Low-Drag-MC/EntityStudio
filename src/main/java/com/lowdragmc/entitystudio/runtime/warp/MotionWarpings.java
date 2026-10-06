package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.AngleToTargetCondition;
import com.lowdragmc.entitystudio.core.warp.CompositeCondition;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.MotionWarpingUtilities;
import com.lowdragmc.entitystudio.core.warp.ScriptCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.core.warp.WarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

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

    /**
     * <b>The montage moves a mover is running</b>, in its order — where a body's warp windows are
     * ({@link com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove#warping}). What
     * {@code /es warp} lists and the debugger reads.
     */
    public static java.util.List<com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove> montageMoves(
            @Nullable com.lowdragmc.entitystudio.runtime.movement.MovementComponent mover) {
        java.util.List<com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove> found =
                new java.util.ArrayList<>(1);
        if (mover == null) {
            return found;
        }
        for (var move : mover.state().layered.moves()) {
            if (move instanceof com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove montage) {
                found.add(montage);
            }
        }
        return found;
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

    // ---- what a montage does: Unreal's UMotionWarpingUtilities ----
    //
    // With execution pins, as Unreal's: all four are BlueprintCallable, not BlueprintPure (MotionWarpingComponent.h:69,
    // 76, 80). A montage rather than Unreal's any UAnimSequenceBase: a clip's windows play inside one — an asset, or one
    // made of the clip (Play Anim And Wait), whose reference these take as well. ⚠️ Unreal's taking the clip itself is not
    // made (doc 33 §37.10).

    /**
     * Where a montage's root motion takes a body between two of its times — Unreal's
     * {@code ExtractRootMotionFromAnimation} ({@code MotionWarpingComponent.h:69-70}), the translation of it: in the
     * animation's own space where Start Time has the root heading (forward −Z, up +Y, right +X), in blocks. "Where would
     * this attack land", asked before a warp target is looked for there. As Unreal's, read whether or not the clips
     * have Enable Root Motion on, and backwards for a range that runs backwards. Zero for a montage that cannot be
     * found or carries no root motion.
     *
     * @param animation the montage
     * @param startTime from, track seconds
     * @param endTime   to, track seconds
     */
    @ScriptCallable(keywords = {"root motion", "travel", "where it lands"})
    public static Vector3f extractRootMotionFromAnimation(ScriptContext context,
                                                          @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID)
                                                          String animation, float startTime, float endTime) {
        Montage montage = montage(context, animation, "Extract Root Motion From Animation");
        return montage == null ? new Vector3f() : MotionWarpingUtilities.extractRootMotionFromAnimation(montage,
                clips(context, montage), startTime, endTime, new Vector3f());
    }

    /**
     * How far a montage's root motion turns a body between two of its times, degrees — the rotation of Unreal's
     * {@code ExtractRootMotionFromAnimation}, about the up axis.
     *
     * @param animation the montage
     * @param startTime from, track seconds
     * @param endTime   to, track seconds
     */
    @ScriptCallable(keywords = {"root motion", "turn"})
    public static float extractRootMotionYawFromAnimation(ScriptContext context,
                                                          @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID)
                                                          String animation, float startTime, float endTime) {
        Montage montage = montage(context, animation, "Extract Root Motion Yaw From Animation");
        return montage == null ? 0f : MotionWarpingUtilities.extractRootMotionYawFromAnimation(montage,
                clips(context, montage), startTime, endTime);
    }

    /**
     * Every Motion Warping window of a montage — Unreal's {@code GetMotionWarpingWindowsFromAnimation}
     * ({@code MotionWarpingComponent.h:76-77}).
     *
     * @param animation the montage
     */
    @ScriptCallable(keywords = {"warp window"})
    public static List<MotionWarpingWindowData> getMotionWarpingWindowsFromAnimation(
            ScriptContext context, @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String animation) {
        Montage montage = montage(context, animation, "Get Motion Warping Windows From Animation");
        return montage == null ? List.of()
                : data(MotionWarpingUtilities.getMotionWarpingWindowsFromAnimation(montage, clips(context, montage)));
    }

    /**
     * The Motion Warping windows of a montage that warp toward one target — Unreal's
     * {@code GetMotionWarpingWindowsForWarpTargetFromAnimation} ({@code MotionWarpingComponent.h:80-81}): the stretch
     * a target set now would bend, and so where to measure "where would it land" to. No name finds none.
     *
     * @param animation      the montage
     * @param warpTargetName the target
     */
    @ScriptCallable(keywords = {"warp window"})
    public static List<MotionWarpingWindowData> getMotionWarpingWindowsForWarpTargetFromAnimation(
            ScriptContext context, @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String animation,
            String warpTargetName) {
        Montage montage = montage(context, animation, "Get Motion Warping Windows For Warp Target From Animation");
        return montage == null ? List.of() : data(MotionWarpingUtilities.getMotionWarpingWindowsForWarpTargetFromAnimation(
                montage, clips(context, montage), warpTargetName));
    }

    /** The montage {@code ref} names in the script's own library, said once when there is none. */
    @Nullable
    private static Montage montage(ScriptContext context, @Nullable String ref, String what) {
        PrefabInstance tree = context == null ? null : context.tree();
        Montage montage = tree == null || ref == null || ref.isEmpty() ? null
                : tree.assets().get(ESAssetKinds.MONTAGE, ref);
        if (montage == null) {
            WarnOnce.warn("warp-utility-montage:" + what + ":" + ref, "[es] {} found no montage at '{}'", what, ref);
        }
        return montage;
    }

    /** A montage's first-track clips, from the same library — the ones its root motion is extracted from. */
    private static MontageRootMotion.SegmentClips clips(ScriptContext context, Montage montage) {
        ESAssets assets = context.tree().assets();
        List<MontageSegment> segments = montage.slotTrackCount() == 0 ? List.of() : montage.slotTrack(0).segments();
        return i -> i < segments.size() ? assets.get(ESAssetKinds.CLIP, segments.get(i).clipName()) : null;
    }

    private static List<MotionWarpingWindowData> data(List<WarpWindow> windows) {
        List<MotionWarpingWindowData> data = new ArrayList<>(windows.size());
        for (WarpWindow window : windows) {
            String name = window.modifier() instanceof WarpModifier warp ? warp.warpTargetName : "";
            data.add(new MotionWarpingWindowData(window.start(), window.end(), name));
        }
        return data;
    }
}
