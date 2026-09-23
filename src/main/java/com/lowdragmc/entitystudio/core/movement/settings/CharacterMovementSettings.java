package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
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
 * <h2>⚠️ Fields here that are leaving</h2>
 *
 * <ul>
 *   <li>{@link #turnBody}, {@link #orientToMovement}, {@link #maintainLastOrientation} — a policy
 *       for which way to face, which Unreal keeps on the <b>input</b>
 *       ({@code FCharacterDefaultInputs::OrientationIntent}), not in any settings. R3.</li>
 *   <li>{@link #allowTurnDuringRootMotion} — a rule of the mixer that combines layered moves with a
 *       mode's own proposal, read for every mode alike. It goes with the mixer when the mixer
 *       becomes an object of its own. R7.</li>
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
 *   <li><b>{@code bShouldRemainVertical}</b> — keeps an actor upright against gravity. Our bodies
 *       have no capsule to tilt and nothing writes a body pitch, so it would decide nothing.</li>
 *   <li><b>{@code bUseAccelerationForVelocityMove}</b> — belongs with the velocity-style input it
 *       names, which is R4's {@code MoveInputType}. It arrives with that.</li>
 * </ul>
 */
public class CharacterMovementSettings implements MovementSettings {

    public static final MovementSettingsType<CharacterMovementSettings> TYPE =
            MovementSettingsTypes.register("es:character_movement",
                    CharacterMovementSettings.class, CharacterMovementSettings::new);

    // ---- which mode is which ----
    //
    // ⭐ Unreal's GroundMovementModeName / AirMovementModeName / SwimmingMovementModeName. A mode
    // that decides "I should not be running any more" has to name its successor, and naming it with
    // a literal is what makes a mode unusable by any mover that spells its walk differently. Ours
    // were literals.

    /** The mode to hand over to on landing. */
    @Configurable(name = "es.movement.ground_mode", tips = "es.movement.ground_mode.tips")
    public String groundMovementMode = MovementModes.WALKING;

    /** The mode to hand over to on leaving the ground. */
    @Configurable(name = "es.movement.air_mode", tips = "es.movement.air_mode.tips")
    public String airMovementMode = MovementModes.FALLING;

    /** The mode to hand over to on entering deep enough fluid. */
    @Configurable(name = "es.movement.swimming_mode", tips = "es.movement.swimming_mode.tips")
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
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float maxSpeed = 4.317f;

    /** How hard the mover accelerates toward the intended velocity, blocks/s². */
    @Configurable(name = "es.movement.acceleration", tips = "es.movement.acceleration.tips")
    @ConfigNumber(range = {1, 200}, wheel = 1)
    public float acceleration = 55f;

    /** Deceleration applied when there is no intent, blocks/s² — Unreal's {@code Deceleration}. */
    @Configurable(name = "es.movement.braking", tips = "es.movement.braking.tips")
    @ConfigNumber(range = {0, 200}, wheel = 1)
    public float deceleration = 40f;

    /**
     * Speed below which the mover is snapped to a stop, blocks/s.
     *
     * <p>Without it exponential braking approaches zero and never arrives, so a "stopped" character
     * keeps a millimetre of drift forever — which locomotion blends read as walking. Ours: Unreal
     * stops at an absolute {@code BrakingSubStepTime} boundary instead.
     */
    @Configurable(name = "es.movement.stop_threshold", tips = "es.movement.stop_threshold.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.01)
    public float stopThreshold = 0.05f;

    // ---- jumping ----

    /** Upward velocity a jump imparts, blocks/s. Vanilla's 0.42/tick is 8.4. */
    @Configurable(name = "es.movement.jump_velocity", tips = "es.movement.jump_velocity.tips")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float jumpUpwardsSpeed = 8.4f;

    /**
     * How many jumps before touching the ground again. 1 is vanilla; 2 is a double jump.
     *
     * <p>Ours, and shared rather than walking's, because the budget is spent across modes: the first
     * jump leaves the ground and every one after it is taken while falling.
     */
    @Configurable(name = "es.movement.max_jumps", tips = "es.movement.max_jumps.tips")
    @ConfigNumber(range = {0, 5}, type = ConfigNumber.Type.INTEGER)
    public int maxJumps = 1;

    // ---- turning ----

    /**
     * Whether movement turns the body at all. Off means something else owns the facing — a turret,
     * a command, a cutscene.
     *
     * <p>Ours. ⏳ It goes away when the orientation moves back to the input side, where Unreal keeps
     * it: a zero {@code OrientationIntent} means "no intent to change facing", which is this flag
     * expressed by the producer that actually knows.
     */
    @Configurable(name = "es.movement.turn_body", tips = "es.movement.turn_body.tips")
    public boolean turnBody = true;

    /**
     * <b>Whether the body faces where it is going, or where the controller is looking.</b>
     *
     * <p>⚠️⚠️⚠️ Ours, and <b>lifted from an example</b>: {@code bOrientRotationToMovement} appears
     * exactly once in the whole Mover plugin, as a local {@code const bool} in
     * {@code MoverPoseSearchTrajectoryPredictor.cpp:136}. The field we named it after is on
     * {@code MoverExamplesCharacter}, a sample actor. In Unreal proper this is not a setting at all
     * — facing is an <b>input</b> ({@code FCharacterDefaultInputs::OrientationIntent}), decided by
     * whatever is producing input, zero meaning "do not change it".
     *
     * <p>⏳ So this goes away with {@link #turnBody} and {@link #maintainLastOrientation} when the
     * orientation moves back to the input side. Kept for now because deleting all three at once
     * would mix two changes in one step.
     */
    @Configurable(name = "es.movement.orient_to_movement",
            tips = "es.movement.orient_to_movement.tip")
    public boolean orientToMovement = true;

    /**
     * Whether releasing the stick mid-turn lets the body finish turning. Unreal's
     * {@code bMaintainLastInputOrientation} — which is a field on the same example character.
     *
     * <p>Default on, because off is a bug that presents as an animation fault: turn to run the other
     * way, let go before the turn completes, and the body stops at whatever angle it had reached.
     */
    @Configurable(name = "es.movement.maintain_last_orientation",
            tips = "es.movement.maintain_last_orientation.tips")
    public boolean maintainLastOrientation = true;

    /**
     * How fast it may turn to get there, degrees per second. <b>Negative snaps</b> — Unreal's
     * {@code TurningRate}, sign convention and default (500) included.
     *
     * <p><b>Only when the mode has no turn generator of its own.</b> A generator replaces this rule
     * outright rather than being bounded by it, which is Unreal's arrangement exactly
     * ({@code WalkingMode.cpp:116-119}).
     */
    @Configurable(name = "es.movement.turn_rate", tips = "es.movement.turn_rate.tips")
    @ConfigNumber(range = {-1, 3600}, wheel = 10)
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
     * <p>⚠️ <b>Mover 2.0 has no equivalent</b> — its {@code FLayeredMove_AnimRootMotion} runs at
     * {@code EMoveMixMode::OverrideAll} and nothing can opt out. Taken from the older component
     * because the behaviour is wanted and the engine does have it, named after the engine's so the
     * two can be compared. It reaches only turns that came out of an <i>animation</i>
     * ({@link ProposedMove#angularIsRootMotion}).
     */
    @Configurable(name = "es.movement.allow_turn_during_root_motion",
            tips = "es.movement.allow_turn_during_root_motion.tips")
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
    @Configurable(name = "es.movement.ignore_base_rotation",
            tips = "es.movement.ignore_base_rotation.tips")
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
        groundMovementMode = from.groundMovementMode;
        airMovementMode = from.airMovementMode;
        swimmingMovementMode = from.swimmingMovementMode;
        maxSpeed = from.maxSpeed;
        acceleration = from.acceleration;
        deceleration = from.deceleration;
        stopThreshold = from.stopThreshold;
        jumpUpwardsSpeed = from.jumpUpwardsSpeed;
        maxJumps = from.maxJumps;
        turnBody = from.turnBody;
        orientToMovement = from.orientToMovement;
        maintainLastOrientation = from.maintainLastOrientation;
        turningRate = from.turningRate;
        allowTurnDuringRootMotion = from.allowTurnDuringRootMotion;
        ignoreBaseRotation = from.ignoreBaseRotation;
    }
}
