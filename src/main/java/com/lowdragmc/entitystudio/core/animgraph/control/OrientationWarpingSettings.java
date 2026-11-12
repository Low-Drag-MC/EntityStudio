package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FAnimNode_OrientationWarping} ({@code AnimNode_OrientationWarping.h:33-254})
 * minus its pins and its debug draw: how far the lower body is turned off the animation's own
 * direction, and what is turned against what to keep the upper body where it was looking.
 *
 * <p><b>What the node is for.</b> A character has one forward run. Strafe right and the animation
 * still runs forward while the body travels sideways — the feet point one way and the body goes
 * another. The usual patch is a blend space with eight directions, which is eight clips to author
 * and eight to keep in step. Orientation warping instead <b>turns the lower body</b> onto the
 * direction of travel and <b>counter-turns the spine</b> by the same amount, so one forward run
 * strafes in every direction with the chest still facing where the character looks.
 *
 * <p>Unreal's own summary, which is the whole node in one line: <i>"Maintains a look at direction
 * for the upper body (orientation), while rotating the lower body to match capsule velocity
 * direction. Does nothing if the root motion velocity direction matches the desired / current
 * capsule velocity direction."</i>
 *
 * <h2>The three turns</h2>
 *
 * <ol>
 *   <li>the <b>root</b> bone turns by {@code angle × }{@link #distributedBoneOrientationAlpha} —
 *       one rotation that carries the whole pose, which is why Unreal does it first and calls it
 *       cheap;</li>
 *   <li>each <b>spine</b> bone turns back by {@code −angle × alpha × weight}, the weights sharing
 *       one whole turn along the chain, so the chest ends where it started;</li>
 *   <li>the <b>IK foot root</b> turns by {@code angle × (1 − alpha)} and each <b>IK foot</b> turns
 *       back by the same, so the feet are carried around by their parent without their own
 *       orientation changing.</li>
 * </ol>
 *
 * <p>{@link #distributedBoneOrientationAlpha} is the split between the two halves: at 1 the whole
 * turn is the body's and the IK feet do not move, at 0 the whole turn is the IK chain's.
 *
 * <h2>⚠️ Deviations from Unreal, all deliberate</h2>
 *
 * <ul>
 *   <li><b>{@link #rotationAxis} defaults to Y, not Z.</b> Unreal's up is Z and this project's is
 *       Y. The same axis, a different name.</li>
 *   <li><b>{@code WarpingSpace.RootBoneTransform} is not offered.</b> It reads the root transform
 *       published by Unreal's {@code OffsetRootBone} node, which this project does not have; a
 *       setting whose only value degrades to the component transform is a setting that lies.</li>
 *   <li><b>Speeds are blocks per second</b>, Unreal's centimetres divided by a hundred — so its
 *       {@code 10} is {@link #minRootMotionSpeedThreshold}'s {@code 0.1}, as in Stride Warping.</li>
 * </ul>
 */
public final class OrientationWarpingSettings {

    /**
     * Unreal's {@code Mode}: {@code Graph} derives the angle from the animation's own root motion,
     * {@code Manual} takes {@code orientationAngle} from its pin.
     *
     * <p>⚠️ Graph mode needs root motion to have a direction to warp <i>away from</i>. A clip
     * authored in place has none, and the node holds at zero — the same trap Stride Warping has, and
     * the reason both default to Manual.
     */
    @Configurable(name = "es.orientation_warping.mode", tips = "es.orientation_warping.mode.tips")
    public WarpingEvaluationMode mode = WarpingEvaluationMode.Manual;

    /**
     * Which axis the body turns about — Unreal's {@code RotationAxis}, its {@code EAxis::Z}.
     *
     * <p>⚠️ Y here, because up is Y in this project. Turning about anything else is a character
     * lying down, which is a legal thing to ask for and not what this defaults to.
     */
    @Configurable(name = "es.orientation_warping.rotation_axis", tips = "es.orientation_warping.rotation_axis.tips")
    public BoneAxis rotationAxis = BoneAxis.Y;

    /**
     * The spine bones counter-turned to keep the upper body facing where it was — Unreal's
     * {@code SpineBones}.
     *
     * <p>⚠️ <b>Without at least one the node does nothing at all</b> (Unreal's
     * {@code IsValidToEvaluate} returns false on an empty array). That is the honest behaviour: a
     * turn with nothing to turn back is just spinning the character, which the mover already does.
     */
    @Configurable(name = "es.orientation_warping.spine_bones", tips = "es.orientation_warping.spine_bones.tips")
    public String spineBones = "";

    /**
     * The bone the whole turn is applied to first — the one that carries the body.
     *
     * <p>⚠️⚠️⚠️ <b>Unreal has no such setting and cannot need one.</b> It turns compact pose index 0,
     * which in Unreal is always <i>the</i> root bone, because a USkeleton has exactly one. This
     * project's skeletons come out of glTF and routinely have <b>several</b> top-level bones: on
     * {@code hf_man} the bone at index 0 is {@code bei_L}, a helper, and the bone called {@code Root}
     * is near the end of the list. Copying Unreal's {@code 0} there turns a helper nobody is skinned
     * to and leaves the body where it was — a warp that does nothing, with no error anywhere.
     *
     * <p>Empty keeps Unreal's behaviour (joint 0), which is right for a rig with one root and is
     * what the tests use.
     */
    @Configurable(name = "es.orientation_warping.root_bone", tips = "es.orientation_warping.root_bone.tips")
    public BoneName rootBone = BoneName.EMPTY;

    /** The bone every IK foot hangs from — Unreal's {@code IKFootRootBone}. */
    @Configurable(
            name = "es.orientation_warping.ik_foot_root_bone",
            tips = "es.orientation_warping.ik_foot_root_bone.tips")
    public BoneName ikFootRootBone = BoneName.EMPTY;

    /** The IK foot bones carried around by the foot root — Unreal's {@code IKFootBones}. */
    @Configurable(name = "es.orientation_warping.ik_foot_bones", tips = "es.orientation_warping.ik_foot_bones.tips")
    public String ikFootBones = "";

    /**
     * How the turn is split between the body and the IK chain — Unreal's
     * {@code DistributedBoneOrientationAlpha}.
     *
     * <p>1 turns the body and leaves the IK feet alone; 0 turns only the IK chain. Unreal's default
     * of 0.5 halves it, which is what makes both the hips and the feet look like they took part.
     */
    @Configurable(
            name = "es.orientation_warping.distributed_alpha",
            tips = "es.orientation_warping.distributed_alpha.tips")
    @ConfigNumber(
            range = {0f, 1f},
            wheel = 0.05f)
    @PinHiddenByDefault
    public float distributedBoneOrientationAlpha = 0.5f;

    /**
     * Root motion slower than this (blocks per second) warps by nothing — Unreal's
     * {@code MinRootMotionSpeedThreshold}, its 10 cm/s.
     *
     * <p>⚠️ It is what stops a start, a stop or an idle — the parts of a clip with no travel in them
     * — from being re-oriented by whatever noise the root track has there. Unreal's note: with this
     * above zero, interpolation is recommended, or the angle snaps to zero the moment the character
     * slows down.
     */
    @Configurable(
            name = "es.orientation_warping.min_root_motion_speed",
            tips = "es.orientation_warping.min_root_motion_speed.tips")
    @ConfigNumber(
            range = {0f, 100f},
            wheel = 0.05f)
    @PinHiddenByDefault
    public float minRootMotionSpeedThreshold = 0.1f;

    /**
     * Past this many degrees the locomotion direction is inverted instead — Unreal's
     * {@code LocomotionAngleDeltaThreshold}, 0 disables it.
     *
     * <p>⚠️ Unreal's own example is the whole reason it exists: a forward run played while the body
     * travels backwards asks for a 180° warp, which folds the character in half. Inverting the
     * locomotion direction turns that into a 0° warp and a character running backwards, which is
     * wrong in a way an animator can see and fix rather than wrong in a way that breaks the pose.
     */
    @Configurable(
            name = "es.orientation_warping.angle_delta_threshold",
            tips = "es.orientation_warping.angle_delta_threshold.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @PinHiddenByDefault
    public float locomotionAngleDeltaThreshold = 90f;

    /**
     * Degrees of alpha per second toward the target angle — Unreal's {@code RotationInterpSpeed}.
     * 0 snaps.
     *
     * <p>⚠️ The first update after the node becomes relevant always snaps, whatever this says:
     * interpolating from an angle the node never had is a correction the character did not ask for,
     * and Unreal says so in the same words.
     */
    @Configurable(
            name = "es.orientation_warping.rotation_interp_speed",
            tips = "es.orientation_warping.rotation_interp_speed.tips")
    @ConfigNumber(
            range = {0f, 100f},
            wheel = 1f)
    public float rotationInterpSpeed = 10f;

    /**
     * The most the interpolator may correct in one second — Unreal's {@code MaxCorrectionDegrees}.
     *
     * <p>Also the absolute clamp on the resulting angle, which is Unreal's doing: the same number
     * limits the step and the total.
     */
    @Configurable(name = "es.orientation_warping.max_correction", tips = "es.orientation_warping.max_correction.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    public float maxCorrectionDegrees = 180f;

    /**
     * Whether the interpolation is countered by the animation's own turning — Unreal's
     * {@code bCounterCompenstateInterpolationByRootMotion} (its spelling).
     *
     * <p>⚠️ <b>What it is for:</b> a clip that turns as it plays is already rotating the root motion
     * direction, so an interpolator chasing the target angle spends the whole clip fighting it and
     * the character drifts. Countering by the frame's root motion delta angle keeps the animation's
     * own turn and interpolates only the rest. Unreal's note: turn it off if the root motion is
     * jittery and you would rather have this smooth it out.
     */
    @Configurable(
            name = "es.orientation_warping.counter_compensate",
            tips = "es.orientation_warping.counter_compensate.tips")
    public boolean counterCompensateInterpolationByRootMotion = true;

    /** Smoothing on the counter-compensation itself — Unreal's {@code CounterCompensateInterpSpeed}. */
    @Configurable(
            name = "es.orientation_warping.counter_compensate_speed",
            tips = "es.orientation_warping.counter_compensate_speed.tips")
    @ConfigNumber(
            range = {0f, 200f},
            wheel = 5f)
    public float counterCompensateInterpSpeed = 45f;

    /**
     * A root motion turn bigger than this in one frame is not compensated — Unreal's
     * {@code MaxRootMotionDeltaToCompensateDegrees}.
     *
     * <p>Unreal's reasoning, kept: a sudden jump in root motion direction is a pivot or a bad blend,
     * not the animation turning, and compensating for it hands the pop straight through.
     */
    @Configurable(
            name = "es.orientation_warping.max_compensate_delta",
            tips = "es.orientation_warping.max_compensate_delta.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    public float maxRootMotionDeltaToCompensateDegrees = 45f;

    /**
     * How far ahead the animation's root motion is read to decide the angle — Unreal's
     * {@code TargetTime}, seconds. 0 reads only this frame.
     *
     * <p>⚠️ Unreal marks this Experimental and its comment says why it exists: root motion can have
     * several directions inside one clip, so a frame where the animation happens to travel sideways
     * asks for a warp that the next frame asks to undo. Looking {@code TargetTime} ahead and taking
     * whichever direction needs the smaller warp keeps that flicker out.
     */
    @Configurable(name = "es.orientation_warping.target_time", tips = "es.orientation_warping.target_time.tips")
    @ConfigNumber(
            range = {0f, 10f},
            wheel = 0.1f)
    @PinShownByDefault
    public float targetTime = 0.8f;

    /**
     * Whether the final angle is scaled by the node's own blend weight — Unreal's
     * {@code bScaleByGlobalBlendWeight}, Experimental.
     *
     * <p>Different from the alpha, which this project's base class already applies: the alpha is the
     * node's own setting, this is how much of the graph's output the node's branch is contributing.
     * A warp blending out through a state transition fades with the pose rather than staying at full
     * strength until the branch is dropped.
     */
    @Configurable(
            name = "es.orientation_warping.scale_by_blend_weight",
            tips = "es.orientation_warping.scale_by_blend_weight.tips")
    @PinHiddenByDefault
    public boolean scaleByGlobalBlendWeight = false;

    /**
     * Whether the root motion velocity is taken from {@code manualRootMotionVelocity} rather than
     * the graph — Unreal's {@code bUseManualRootMotionVelocity}, Experimental.
     *
     * <p>⚠️ Unreal's own {@code @todo} above it reads "Graph mode using a manual value makes no
     * sense. Restructure logic to address this in the future." Kept because it is there and because
     * it is the only way to warp a pose whose root motion this graph cannot see.
     */
    @Configurable(
            name = "es.orientation_warping.use_manual_velocity",
            tips = "es.orientation_warping.use_manual_velocity.tips")
    @PinHiddenByDefault
    public boolean useManualRootMotionVelocity = false;
}
