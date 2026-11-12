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
 * <b>The numbers the character modes share</b> — walking, falling, climbing, gliding, swimming and
 * flying, the set {@code CharacterMovementComponent} builds. Unreal's
 * {@code UCommonLegacyMovementSettings}, field for field where the field means anything here.
 *
 * <h2>⭐ Shared by one set of modes, not common to all movement</h2>
 *
 * <p>This is not "the settings every mover has". It is what <i>these</i> modes read in common, and
 * a mover built from other modes need not carry it at all — {@link #TYPE} is only present on a mover
 * something declared it for (see {@code SharedSettings}). Unreal's name says the same thing in its
 * own terms: <i>"shared between several of the <b>legacy</b> movement modes"</i>, legacy meaning the
 * set that reproduces the old character movement component. We have no older set to tell apart
 * from a newer one, so the word would say nothing here; the set's own name says what the word did.
 *
 * <p>Unreal's two newer examples show what does not belong: ChaosMover's modes bring a bundle of
 * their own ({@code USharedChaosCharacterMovementSettings}) rather than adding to this one, and
 * {@code USmoothWalkingMode} takes only the speed from here and keeps its own acceleration and
 * turning on the mode. A number only one mode reads belongs on that mode; a new set of modes brings
 * a new bundle.
 *
 * <h2>⭐ Extended by subclassing</h2>
 *
 * <p>Not {@code final}, on purpose. A bundle is found by {@code IsA}, so a project that wants more
 * numbers beside these writes {@code class MySettings extends CharacterMovementSettings}, registers
 * a type for it, and declares that type from its own mode: the mover then carries <b>one</b> bundle,
 * of the project's class, and every shipped mode that asks for this type is handed it. See
 * {@code MovementSettings.copyFrom} for the one rule a subclass has to follow.
 *
 * <p>Defaults are vanilla Minecraft's own, converted from per-tick to per-second, so an entity using
 * this out of the box moves like a Minecraft entity rather than like a placeholder.
 *
 * <h2>⚠️ Fields that left, and one that stayed</h2>
 *
 * <ul>
 *   <li><b>{@code turnBody}, {@code orientToMovement}, {@code maintainLastOrientation} — gone.</b>
 *       A policy for which way to face, which Unreal keeps on the <b>input</b>
 *       ({@code FCharacterDefaultInputs::OrientationIntent}) and decides in the producer. The two
 *       flags are {@code PlayerInputComponent}'s now; "movement does not turn the body" is a zero
 *       intent, which is what a producer that does not ask for a facing sends.</li>
 *   <li>{@link #allowTurnDuringRootMotion} stayed — a rule of the mixer that combines layered
 *       moves with a mode's own proposal, read for every mode alike. {@code MovementMixer} reads it
 *       from here, since an authored number belongs where an author edits it.</li>
 * </ul>
 *
 * <h2>⚠️ What Unreal has here that we do not, and why</h2>
 *
 * <ul>
 *   <li><b>{@code MaxWalkSlopeCosine}, {@code FloorSweepDistance}, {@code PerchRadiusThreshold},
 *       {@code bUseFlatBaseForFloorChecks}, {@code MaxStepHeight}</b> — all inputs to Unreal's own
 *       floor query and collision resolution ({@code UFloorQueryUtils}). We do not own a collider:
 *       the sweep is {@code Entity.move}, so slope, step height and ledge perching are vanilla's
 *       decisions, and the step height a body has is the entity's own attribute (sampled into
 *       {@code MoveEnv.stepHeight}). Adding settings nothing reads would read like a feature.</li>
 *   <li><b>{@code GroundFriction}, {@code BrakingFriction}, {@code BrakingFrictionFactor},
 *       {@code bUseSeparateBrakingFriction}</b> — friction here is a property of the <i>block</i>
 *       under the feet, not of the body: vanilla's slipperiness, sampled into
 *       {@code MoveEnv.groundFriction}. An authored friction would be a second answer that disagreed
 *       with the ice you are standing on.</li>
 *   <li><b>{@code TurningBoost}</b> — Unreal speeds direction changes while turning to reduce
 *       sliding. Not done, and honestly because nothing has asked for it; it would be a field on
 *       this class and a multiply in {@code MovementUtils.accelerateHorizontal}.</li>
 * </ul>
 */
@ScriptClass(category = "es.movement.settings.character_movement")
public class CharacterMovementSettings implements MovementSettings {

    public static final MovementSettingsType<CharacterMovementSettings> TYPE = MovementSettingsTypes.register(
            "es:character_movement", CharacterMovementSettings.class, CharacterMovementSettings::new);

    // ---- general ----

    /**
     * <b>Whether the body stays upright</b> — Unreal's {@code bShouldRemainVertical}, default and all
     * ({@code CommonLegacyMovementSettings.h:24}).
     *
     * <p>On, the facing a mode turns toward has its pitch and roll zeroed before the turn is worked
     * out ({@code UMovementUtils::ApplyGravityToOrientationIntent}, {@code MovementUtils.cpp:214}):
     * a direction asked for with a pitch in it is levelled, and a body something tipped is turned
     * back upright at the turn rate. Off, a body turns its nose to whatever it is asked to face — a
     * flier following the camera.
     *
     * <p>Against the mover's up, not world up: the direction asked for is taken into the gravity
     * frame before its pitch and roll are dropped. Only the solver's default turn reads it, as only the modes' own code reads it there; a turn generator
     * is handed the levelled target and a mode that decides its own pitch — gliding does — is its
     * own business.
     */
    @Configurable(name = "es.movement.should_remain_vertical", tips = "es.movement.should_remain_vertical.tips")
    @ScriptProperty
    public boolean shouldRemainVertical = true;

    // ---- which mode is which ----
    //
    // ⭐ Unreal's GroundMovementModeName / AirMovementModeName / SwimmingMovementModeName. A mode
    // that decides "I should not be running any more" has to name its successor, and naming it with
    // a literal is what makes a mode unusable by any mover that spells its walk differently. Ours
    // were literals.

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
     * <p>⭐ <b>This is the number a slow or haste effect changes</b>, through a modifier that derives
     * the tick's settings — Unreal's {@code FStanceModifier} writes exactly this field for exactly
     * that reason ({@code StanceModifier.cpp:247}). A speed that lives on a mode instead cannot be
     * reached that way, which is what {@link SwimmingSettings} and {@link FlightSettings} exist to
     * fix.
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
     * <b>Whether a velocity input is accelerated to, or simply taken</b> — Unreal's
     * {@code bUseAccelerationForVelocityMove}, default and all ({@code CommonLegacyMovementSettings.h:66-71}).
     *
     * <p>Only for a producer that asks for a velocity ({@code MoveInputType.VELOCITY}) rather than a
     * direction. On, the body reaches it at {@link #acceleration}; off, it has it on the next tick.
     * Either way a body already going faster than asked is brought down to it at once — see
     * {@code MovementUtils.takesVelocityOutright}.
     */
    @Configurable(
            name = "es.movement.accelerate_to_velocity_input",
            tips = "es.movement.accelerate_to_velocity_input.tips")
    @ScriptProperty
    public boolean useAccelerationForVelocityMove = true;

    /** Deceleration applied when there is no intent, blocks/s² — Unreal's {@code Deceleration}. */
    @Configurable(name = "es.movement.braking", tips = "es.movement.braking.tips")
    @ConfigNumber(
            range = {0, 200},
            wheel = 1)
    @ScriptProperty
    public float deceleration = 40f;

    /**
     * Speed below which the mover is snapped to a stop, blocks/s.
     *
     * <p>Without it exponential braking approaches zero and never arrives, so a "stopped" character
     * keeps a millimetre of drift forever — which locomotion blends read as walking. Ours: Unreal
     * stops at an absolute {@code BrakingSubStepTime} boundary instead.
     */
    @Configurable(name = "es.movement.stop_threshold", tips = "es.movement.stop_threshold.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    @ScriptProperty
    public float stopThreshold = 0.05f;

    /**
     * How far below a walking body its floor is looked for after every move, blocks — Unreal's
     * {@code FloorSweepDistance} (40 cm, {@code CommonLegacyMovementSettings.h:44}). A floor within it
     * is where the body is put back ({@code WalkingMode.cpp:268-272}), which is what keeps a root
     * motion animation's height from lifting a walking body; none within it, and the body is in the
     * air.
     */
    @Configurable(name = "es.movement.floor_sweep_distance", tips = "es.movement.floor_sweep_distance.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    @ScriptProperty
    public float floorSweepDistance = 0.4f;

    // ---- jumping ----

    /**
     * Upward velocity a jump imparts, blocks/s — Unreal's {@code JumpUpwardsSpeed}, which the
     * character mover's jump pushes off with. Vanilla's 0.42/tick is 8.4.
     *
     * <p>No jump count beside it, as Unreal has none: a jump in the air is {@code MultiJumpMove}'s,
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
     * <b>Negative snaps</b> — Unreal's {@code TurningRate}, sign convention and default (500)
     * included.
     *
     * <p>A limit on the <b>whole</b> angular velocity, all three axes together, as
     * {@code UMovementUtils::ComputeAngularVelocityDegrees} clamps it ({@code MovementUtils.cpp:619}).
     *
     * <p><b>Only when the mode has no turn generator of its own.</b> A generator replaces this rule
     * outright rather than being bounded by it, which is Unreal's arrangement exactly
     * ({@code WalkingMode.cpp:116-119}).
     */
    @Configurable(name = "es.movement.turn_rate", tips = "es.movement.turn_rate.tips")
    @ConfigNumber(
            range = {-1, 3600},
            wheel = 10)
    @ScriptProperty
    public float turningRate = 500f;

    /**
     * <b>Whether the body may still be turned while a root motion animation is carrying it.</b>
     * {@code UCharacterMovementComponent::bAllowPhysicsRotationDuringAnimRootMotion}, default and
     * all ({@code CharacterMovementComponent.cpp:785}: <i>"Old default behavior"</i>).
     *
     * <p>On, the two rotations <b>compose</b>: the mode's turn runs and the clip's rotation is
     * applied on top of it. Off, the clip owns the facing outright for as long as it plays, which
     * is what an attack animation with a turn in it normally wants.
     *
     * <p>To make one montage steerable and not another, wrap the play — there is no per-montage switch, in Unreal
     * either: set it on before Play Montage and off again <b>on the montage's end event</b>, which fires however the
     * montage ends; the line below Play runs at once. Set it where both ends run — a montage's events, Begin Play,
     * Tick — as every authored number: it is not sent or rolled back, so a change one end makes alone has the two
     * simulate different turns from the same keys.
     *
     * <p>⚠️ <b>Mover 2.0 has no equivalent</b> — its {@code FLayeredMove_AnimRootMotion} runs at
     * {@code EMoveMixMode::OverrideAll} and nothing can opt out. Taken from the older component
     * because the behaviour is wanted and the engine does have it, named after the engine's so the
     * two can be compared. It reaches only turns that came out of an <i>animation</i>
     * ({@link ProposedMove#angularIsRootMotion}).
     */
    @Configurable(
            name = "es.movement.allow_turn_during_root_motion",
            tips = "es.movement.allow_turn_during_root_motion.tips")
    @ScriptProperty
    public boolean allowTurnDuringRootMotion = false;

    /**
     * <b>Whether a rotating platform turns this body with it</b> — Unreal's
     * {@code bIgnoreBaseRotation}, and the same default (off, so it does turn).
     *
     * <p>⚠️ It suppresses the <b>facing</b> only. A rider on a carousel who has asked not to be
     * turned is still carried around the circle — that is where the platform put them. Unreal
     * applies the flag to the component's quaternion and to nothing else
     * ({@code BasedMovementUtils.cpp:331}).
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
