package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a Look At node is told besides the bone on its body and its location pin — Unreal's
 * {@code FAnimNode_LookAt} ({@code AnimNode_LookAt.h:39-102}) under Unreal's names.
 *
 * <p>The target is a <b>bone</b> or nothing: Unreal's {@code FBoneSocketTarget} also takes a
 * socket, and this rig has no sockets. With a bone the location pin is an offset in that bone's
 * space; without, it is a point in the world.
 *
 * <p>Unreal's {@code LookAtClamp}, {@code InterpolationTime} and {@code InterpolationTriggerThreashold}
 * are pins hidden by default there; here they are settings. Lengths in model units — the
 * threshold; Unreal's {@code LookAtLocation} default of a metre forward is the pin's.
 */
public final class LookAtSettings {

    // ---- Target ----

    /** Unreal's {@code LookAtTarget}: the bone to look at, the location pin an offset in its space. Blank looks at the pin in the world. */
    @Configurable(name = "es.look_at.look_at_target", tips = "es.look_at.look_at_target.tips")
    public BoneName lookAtTarget = BoneName.EMPTY;

    // ---- Skeletal Control ----

    /** Unreal's {@code LookAt_Axis}: the bone's axis that is pointed at the target — +Y on a glTF rig, as Unreal's default. */
    @Configurable(name = "es.look_at.look_at_axis", tips = "es.look_at.look_at_axis.tips")
    public AnimAxis lookAtAxis = new AnimAxis(0f, 1f, 0f);

    /** Unreal's {@code bUseLookUpAxis}: keep the look in the plane perpendicular to the look-up axis. */
    @Configurable(name = "es.look_at.use_look_up_axis", tips = "es.look_at.use_look_up_axis.tips")
    public boolean useLookUpAxis = false;

    /** Unreal's {@code LookUp_Axis}. */
    @Configurable(name = "es.look_at.look_up_axis", tips = "es.look_at.look_up_axis.tips")
    public AnimAxis lookUpAxis = new AnimAxis(1f, 0f, 0f);

    /** Unreal's {@code InterpolationType}. */
    @Configurable(name = "es.look_at.interpolation_type", tips = "es.look_at.interpolation_type.tips")
    public InterpolationBlend interpolationType = InterpolationBlend.Linear;

    /** Unreal's {@code LookAtClamp}: the most the axis may turn from where the animation has it, in degrees. 0 is no limit. */
    @Configurable(name = "es.look_at.look_at_clamp", tips = "es.look_at.look_at_clamp.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    @PinHiddenByDefault
    public float lookAtClamp = 0f;

    /** Unreal's {@code InterpolationTime}: seconds the look takes to swing to a new target. 0 snaps. */
    @Configurable(name = "es.look_at.interpolation_time", tips = "es.look_at.interpolation_time.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @PinHiddenByDefault
    public float interpolationTime = 0f;

    /** Unreal's {@code InterpolationTriggerThreashold}: how far the target must move to count as a new one. */
    @Configurable(
            name = "es.look_at.interpolation_trigger_threshold",
            tips = "es.look_at.interpolation_trigger_threshold.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.01)
    @PinHiddenByDefault
    public float interpolationTriggerThreshold = 0f;
}
