package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * The numbers the character modes share — walking, falling, climbing, gliding, swimming and flying, the set
 * {@code CharacterMovementComponent} builds. Unreal's {@code UCommonLegacyMovementSettings}, field for field where the
 * field means anything here.
 *
 * <p>Shared by one set of modes, not common to all movement: a mover built from other modes need not carry it, and
 * {@link #TYPE} is present only on a mover something declared it for (see {@code SharedSettings}). Unreal's name says
 * the same, "shared between several of the legacy movement modes", legacy meaning the set that reproduces the old
 * character movement component; we have no older set, so the word would say nothing here. A new set of modes brings a
 * new bundle, as ChaosMover's modes bring {@code USharedChaosCharacterMovementSettings}.
 *
 * <p>The rule for where a number goes, for every mode and bundle: <b>a number a modifier may need to change goes in a
 * settings bundle; a mode keeps only what no modifier should touch.</b> A modifier derives the tick's settings and
 * nothing else, so a number on a mode is out of every slow's reach. How many modes read it does not decide it:
 * {@link SwimmingSettings}, {@link FlightSettings}, {@link FallingSettings} and {@link ClimbingSettings} are each one
 * mode's. One feature's numbers are a bundle of their own rather than more fields here, so a mover without the
 * feature carries none of them.
 *
 * <p>Not {@code final}, on purpose: a bundle is found by {@code IsA}, so a project wanting more numbers writes
 * {@code class MySettings extends CharacterMovementSettings}, registers a type for it and declares that type from its
 * own mode. The mover then carries one bundle, of the project's class, and every shipped mode asking for this type is
 * handed it. See {@code MovementSettings.copyFrom} for the one rule a subclass has to follow.
 *
 * <p>Defaults are vanilla Minecraft's, converted from per-tick to per-second, so an entity using this out of the box
 * moves like a Minecraft entity rather than a placeholder.
 *
 * <p>{@code turnBody}, {@code orientToMovement} and {@code maintainLastOrientation} left: a policy for which way to
 * face, which Unreal keeps on the input ({@code FCharacterDefaultInputs::OrientationIntent}) and decides in the
 * producer. The two flags are {@code PlayerInputComponent}'s now; "movement does not turn the body" is a zero intent.
 * {@link #allowTurnDuringRootMotion} stayed: a rule of the mixer that combines layered moves with a mode's own
 * proposal, read for every mode alike, and {@code MovementMixer} reads it from here because an authored number belongs
 * where an author edits it.
 *
 * <p>What Unreal has here that we do not:
 * <ul>
 *   <li>{@code MaxWalkSlopeCosine}, {@code PerchRadiusThreshold}, {@code bUseFlatBaseForFloorChecks},
 *       {@code MaxStepHeight}: inputs to Unreal's own floor query and collision resolution ({@code UFloorQueryUtils}).
 *       We do not own a collider: for an upright body the sweep is {@code Entity.move}, so slope, step height and
 *       ledge perching are vanilla's decisions, and the step height is the entity's own attribute (sampled into
 *       {@code MoveEnv.stepHeight}). Settings nothing reads would look like a feature. ({@link #floorSweepDistance}
 *       is here: a walking body is put back on a floor within it.)
 *   <li>{@code GroundFriction}, {@code BrakingFriction}, {@code BrakingFrictionFactor},
 *       {@code bUseSeparateBrakingFriction}: friction here is a property of the block under the feet (vanilla's
 *       slipperiness, sampled into {@code MoveEnv.groundFriction}); an authored friction would disagree with the ice
 *       you are standing on.
 *   <li>{@code TurningBoost}, which speeds direction changes while turning to reduce sliding: not done only because
 *       nothing has asked for it; it would be a field here and a multiply in
 *       {@code MovementUtils.accelerateHorizontal}.
 * </ul>
 */
@ScriptClass(category = "es.movement.settings.character_movement")
public class CharacterMovementSettings implements MovementSettings {

    public static final MovementSettingsType<CharacterMovementSettings> TYPE = MovementSettingsTypes.register(
            "es:character_movement", CharacterMovementSettings.class, CharacterMovementSettings::new);

    // ---- general ----

    /**
     * Whether the body stays upright.
     *
     * <p>On, the facing a mode turns toward has its pitch and roll zeroed before the turn is worked
     * out: a direction asked for with a pitch in it is levelled, and a body something tipped is turned
     * back upright at the turn rate. Off, a body turns its nose to whatever it is asked to face — a
     * flier following the camera.
     *
     * <p>Upright against the mover's up, not the world's. A turn generator is handed the levelled facing
     * too; a mode that decides its own pitch, as gliding does, is not held by it.
     *
     * @implNote Unreal's {@code bShouldRemainVertical}, default and all. The levelling is
     * {@code UMovementUtils::ApplyGravityToOrientationIntent}'s: the direction asked for is
     * taken into the gravity frame before its pitch and roll are dropped. Only the solver's default turn reads
     * it, as only the modes' own code reads it in Unreal.
     */
    @Configurable(name = "es.movement.should_remain_vertical", tips = "es.movement.should_remain_vertical.tips")
    @ScriptProperty
    public boolean shouldRemainVertical = true;

    // ---- which mode is which ----
    //
    // Unreal's GroundMovementModeName / AirMovementModeName / SwimmingMovementModeName. A mode that decides "I should
    // not be running any more" has to name its successor, and a literal makes it unusable by any mover that spells
    // its walk differently.

    /** The mode to hand over to on landing. */
    @Configurable(name = "es.movement.ground_mode", tips = "es.movement.ground_mode.tips")
    @ScriptProperty(kind = "movement_mode")
    public String groundMovementMode = MovementModes.WALKING;

    /** The mode to hand over to on leaving the ground. */
    @Configurable(name = "es.movement.air_mode", tips = "es.movement.air_mode.tips")
    @ScriptProperty(kind = "movement_mode")
    public String airMovementMode = MovementModes.FALLING;

    /** The mode to hand over to on entering deep enough fluid. */
    @Configurable(name = "es.movement.swimming_mode", tips = "es.movement.swimming_mode.tips")
    @ScriptProperty(kind = "movement_mode")
    public String swimmingMovementMode = MovementModes.SWIMMING;

    // ---- speed ----

    /**
     * Blocks per second on the ground. Vanilla's walk is 4.317. Also what air control steers toward.
     *
     * <p>This is the number a slow or haste modifier (Scaled Speed, Speed Cap) changes. On the ground it is
     * scaled further by the stance multipliers, the block underfoot and speed effects such as Swiftness.
     *
     * @implNote Unreal's {@code FStanceModifier::ApplyMovementSettings} writes exactly this field for exactly
     * that reason. A speed that lives on a mode instead cannot be reached that way, which is what
     * {@link SwimmingSettings} and {@link FlightSettings} exist to fix.
     */
    @Configurable(name = "es.movement.max_walk_speed", tips = "es.movement.max_walk_speed.tips")
    @ConfigNumber(
            range = {0, 40},
            wheel = 0.1)
    @ScriptProperty
    public float maxSpeed = 4.317f;

    /** How hard the mover accelerates toward the intended velocity, blocks/s². */
    @Configurable(name = "es.movement.acceleration", tips = "es.movement.acceleration.tips")
    @ConfigNumber(
            range = {1, 200},
            wheel = 1)
    @ScriptProperty
    public float acceleration = 55f;

    /**
     * Whether a velocity input is accelerated to, or simply taken.
     *
     * <p>Only for input that asks for a velocity rather than a direction — a path follower, a script
     * steering to a point. On, the body reaches it at Acceleration; off, it has it on the next tick.
     * Either way a body already going faster than asked is brought down to it at once.
     *
     * @implNote Unreal's {@code bUseAccelerationForVelocityMove}, default and all.
     * {@code MoveInputType.VELOCITY}; the slow-down is {@code MovementUtils.takesVelocityOutright}.
     */
    @Configurable(
            name = "es.movement.accelerate_to_velocity_input",
            tips = "es.movement.accelerate_to_velocity_input.tips")
    @ScriptProperty
    public boolean useAccelerationForVelocityMove = true;

    /**
     * Deceleration applied when there is no intent, blocks/s².
     *
     * @implNote Unreal's {@code Deceleration}.
     */
    @Configurable(name = "es.movement.braking", tips = "es.movement.braking.tips")
    @ConfigNumber(
            range = {0, 200},
            wheel = 1)
    @ScriptProperty
    public float deceleration = 40f;

    /**
     * Speed below which a body with nothing asked of it is snapped to a stop, blocks/s.
     *
     * <p>It ends a slow leftover drift, which a locomotion blend reads as walking, where braking is weak
     * or off (a low Deceleration, little air control).
     *
     * @implNote Ours; Unreal's Mover has no such threshold ({@code UMovementUtils::ComputeVelocity} brakes
     * the speed down to zero). Our braking is a constant deceleration that reaches zero by itself
     * ({@code MovementUtils.accelerateHorizontal}), so this only matters when the braking per tick is
     * smaller than the threshold.
     */
    @Configurable(name = "es.movement.stop_threshold", tips = "es.movement.stop_threshold.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    @ScriptProperty
    public float stopThreshold = 0.05f;

    /**
     * How far below a walking body its floor is looked for after every move, blocks. A floor within
     * it is where the body is put back, which is what keeps a root motion animation's height from
     * lifting a walking body; none within it, and the body is in the air.
     *
     * @implNote Unreal's {@code FloorSweepDistance} (40 cm), used as {@code UWalkingMode::SimulationTick}
     * does: {@code FindFloor}, then {@code TryMoveToAdjustHeightAboveFloor}.
     */
    @Configurable(name = "es.movement.floor_sweep_distance", tips = "es.movement.floor_sweep_distance.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    @ScriptProperty
    public float floorSweepDistance = 0.4f;

    // ---- jumping ----

    /**
     * Upward velocity a jump imparts, blocks/s. Vanilla's 0.42/tick is 8.4.
     *
     * <p>How many jumps a body gets in the air is the movement component's Air Jumps, not a setting here.
     *
     * @implNote Unreal's {@code JumpUpwardsSpeed}, which the character mover's jump pushes off with. No
     * jump count beside it, as Unreal has none: a jump in the air is {@code MultiJumpMove}'s,
     * and how many of them is that move's.
     */
    @Configurable(name = "es.movement.jump_velocity", tips = "es.movement.jump_velocity.tips")
    @ConfigNumber(
            range = {0, 40},
            wheel = 0.1)
    @ScriptProperty
    public float jumpUpwardsSpeed = 8.4f;

    // ---- turning ----

    /**
     * How fast the body may turn toward the facing it is asked for, degrees per second.
     * A negative rate snaps to it at once.
     *
     * <p>A limit on the whole angular velocity, all three axes together.
     *
     * <p>Only when the mode has no turn generator of its own. A generator replaces this rule
     * outright rather than being bounded by it. A montage's open Turn Window replaces both with its
     * own rate.
     *
     * @implNote Unreal's {@code TurningRate}, sign convention and default (500) included. The clamp is
     * {@code UMovementUtils::ComputeAngularVelocityDegrees}'s; the generator replacing it outright, which is
     * Unreal's arrangement exactly, is {@code UWalkingMode::GenerateMove}.
     */
    @Configurable(name = "es.movement.turn_rate", tips = "es.movement.turn_rate.tips")
    @ConfigNumber(
            range = {-1, 3600},
            wheel = 10)
    @ScriptProperty
    public float turningRate = 500f;

    /**
     * Whether the body may still be turned while a root motion animation is carrying it.
     *
     * <p>On, the two rotations compose: the mode's turn runs and the clip's rotation is
     * applied on top of it. Off, the clip owns the facing outright for as long as it plays, which
     * is what an attack animation with a turn in it normally wants. It reaches only turns that came
     * out of an animation.
     *
     * <p>This is what a montage play uses unless it says otherwise: to make one montage steerable and
     * not another, set Turn During Root Motion on its Play Montage or Play Montage And Wait. Changed from
     * a script, this setting is not sent or rolled back, so change it where both ends run (Begin Play,
     * Tick, a montage's events), or the two simulate different turns from the same keys.
     *
     * @implNote Unreal's {@code UCharacterMovementComponent::bAllowPhysicsRotationDuringAnimRootMotion},
     * default and all (off). Unreal's Mover has no equivalent: its root motion move overrides everything —
     * Mover 2.0's {@code FLayeredMove_AnimRootMotion} runs at {@code EMoveMixMode::OverrideAll} and
     * nothing can opt out. Taken from the older component because the behaviour is wanted and the engine
     * does have it, named after the engine's so the two can be compared. Gated on
     * {@link ProposedMove#angularIsRootMotion}; the per-play answer is {@code RootMotionTurn}.
     */
    @Configurable(
            name = "es.movement.allow_turn_during_root_motion",
            tips = "es.movement.allow_turn_during_root_motion.tips")
    @ScriptProperty
    public boolean allowTurnDuringRootMotion = false;

    /**
     * Whether a platform that turns leaves this body's facing alone. Off by default, so the platform
     * turns the body with it.
     *
     * <p>It suppresses the facing only. A rider on a carousel who has asked not to be
     * turned is still carried around the circle — that is where the platform put them.
     *
     * @implNote Unreal's {@code bIgnoreBaseRotation}, same default. Unreal applies the flag to the component's
     * quaternion and to nothing else
     * ({@code UBasedMovementUtils::ApplyMovementBaseChange}).
     */
    @Configurable(name = "es.movement.ignore_base_rotation", tips = "es.movement.ignore_base_rotation.tips")
    @ScriptProperty
    public boolean ignoreBaseRotation = false;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.character_movement";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        CharacterMovementSettings from = (CharacterMovementSettings) other;
        shouldRemainVertical = from.shouldRemainVertical;
        groundMovementMode = from.groundMovementMode;
        airMovementMode = from.airMovementMode;
        swimmingMovementMode = from.swimmingMovementMode;
        maxSpeed = from.maxSpeed;
        acceleration = from.acceleration;
        useAccelerationForVelocityMove = from.useAccelerationForVelocityMove;
        deceleration = from.deceleration;
        stopThreshold = from.stopThreshold;
        floorSweepDistance = from.floorSweepDistance;
        jumpUpwardsSpeed = from.jumpUpwardsSpeed;
        turningRate = from.turningRate;
        allowTurnDuringRootMotion = from.allowTurnDuringRootMotion;
        ignoreBaseRotation = from.ignoreBaseRotation;
    }
}
