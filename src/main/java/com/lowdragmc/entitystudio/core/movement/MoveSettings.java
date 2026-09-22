package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * The tunables <b>more than one mode reads</b> — Unreal's {@code UCommonLegacyMovementSettings}.
 *
 * <p>Authored data, and <b>never mutated by the simulation nor by gameplay while it runs</b>: it is
 * an input to {@link MoveSolver#step}, alongside the state and the input, and a solver that wrote to
 * it would be a solver with hidden state.
 *
 * <p>The second half of that is the one worth spelling out, because it looks harmless. A speed
 * potion that reached in and changed {@link #maxWalkSpeed} would break replay in a way no rollback
 * can fix: replaying past ticks against the current number is wrong, and snapshotting the number so
 * the rollback restores it is also wrong — that would forget the potion. Unreal's answer is
 * {@code FMoverAuxStateContext}, state the simulation itself produces each tick, and we already have
 * that mechanism: it is {@link MoveStateBlock}, which is snapshotted, restored and replayed. Varying
 * numbers belong in one of those, or in {@link MoveInput}. This struct is what an author set.
 *
 * <p><b>Shared numbers only.</b> How fast this creature walks is read by walking (to reach it) and
 * by falling (to know what air control is steering toward), so it lives here; how much air control
 * there is belongs to falling alone and lives on {@link com.lowdragmc.entitystudio.core.movement.modes.FallingMode}.
 * That split is Mover's, and the reason for it is the one thing this class must not become: Unreal's
 * old {@code UCharacterMovementComponent} put every mode's numbers in one struct and ended up with
 * eighty of them, most meaningless for any given mode, all of them shipped to every mover.
 *
 * <p>The fields are annotated <b>here</b>, in {@code core}, rather than mirrored by an annotated
 * copy one layer up. The mirror is what this class had, and it silently disagreed: a profile that
 * set {@code maxWalkSpeed} was overwritten by a component field the profile never saw. One
 * declaration, one number.
 *
 * <p>Defaults are vanilla's own, converted from per-tick to per-second, so an entity using this out
 * of the box moves like a Minecraft entity rather than like a placeholder.
 */
public final class MoveSettings {

    /** Blocks per second on the ground. Vanilla's walk is 4.317. Also what air control steers toward. */
    @Configurable(name = "es.movement.max_walk_speed", tips = "es.movement.max_walk_speed.tips")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float maxWalkSpeed = 4.317f;

    /** How hard the mover accelerates toward the intended velocity, blocks/s². */
    @Configurable(name = "es.movement.acceleration", tips = "es.movement.acceleration.tips")
    @ConfigNumber(range = {1, 200}, wheel = 1)
    public float acceleration = 55f;

    /** Deceleration applied when there is no intent, blocks/s². */
    @Configurable(name = "es.movement.braking", tips = "es.movement.braking.tips")
    @ConfigNumber(range = {0, 200}, wheel = 1)
    public float braking = 40f;

    /** Upward velocity a jump imparts, blocks/s. Vanilla's 0.42/tick is 8.4. */
    @Configurable(name = "es.movement.jump_velocity", tips = "es.movement.jump_velocity.tips")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float jumpVelocity = 8.4f;

    /**
     * How many jumps before touching the ground again. 1 is vanilla; 2 is a double jump.
     *
     * <p>Shared rather than walking's, because the budget is spent across modes: the first jump
     * leaves the ground and every one after it is taken while falling.
     */
    @Configurable(name = "es.movement.max_jumps", tips = "es.movement.max_jumps.tips")
    @ConfigNumber(range = {0, 5}, type = ConfigNumber.Type.INTEGER)
    public int maxJumps = 1;

    /**
     * Speed below which the mover is snapped to a stop, blocks/s.
     *
     * <p>Without it exponential braking approaches zero and never arrives, so a "stopped" character
     * keeps a millimetre of drift forever — which locomotion blends read as walking.
     */
    @Configurable(name = "es.movement.stop_threshold", tips = "es.movement.stop_threshold.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.01)
    public float stopThreshold = 0.05f;

    /**
     * Whether movement turns the body at all. Off means something else owns the facing — a turret,
     * a command, a cutscene.
     *
     * <p>A boolean rather than a third value of {@link #orientToMovement}, because "never turn" is
     * not a third answer to "face which of these two things": both of those are rules about
     * <i>where</i> to face, and this is the absence of the rule.
     */
    @Configurable(name = "es.movement.turn_body", tips = "es.movement.turn_body.tips")
    public boolean turnBody = true;

    /**
     * <b>Whether the body faces where it is going, or where the controller is looking.</b> Unreal's
     * {@code bOrientRotationToMovement} ({@code MoverExamplesCharacter.h:95}), default and all.
     *
     * <ul>
     *   <li><b>true</b> — face the direction of travel. Dragons, bosses, third-person action.</li>
     *   <li><b>false</b> — face the control rotation, which is Unreal's other branch and what
     *       {@code bUseControllerRotationYaw} does. The angle between facing and travel becomes the
     *       full strafe axis, which is what a 2D locomotion blend space is driven by: shooters,
     *       locked-on melee, anything with strafe animations.</li>
     * </ul>
     *
     * <p><b>It degrades on its own.</b> Nothing without a controller has a look direction to face
     * ({@link MoveFlags#LOOK} is clear), so an AI walker faces where it walks whatever this says.
     * That is what lets one prefab be worn by a player and spawned as an NPC without being
     * re-authored.
     *
     * <h2>⚠️⚠️⚠️ This replaced a leash, and the middle of that leash is gone</h2>
     *
     * <p>It used to be {@code bodyLookLeash}, a 0–180 angle: "the body aims where it is going, and
     * this is how far it may lag the camera". 0 and 180 were the two branches above; <b>50 was
     * vanilla Minecraft exactly</b> ({@code LivingEntity.tickHeadTurn} clamps {@code yBodyRot} to
     * within {@code getMaxHeadRotationRelativeToBody()} of {@code getYRot()}), and it was the
     * default, on the argument that a mover nobody has touched should move like a Minecraft entity.
     *
     * <p><b>Unreal has no such concept</b>, and one knob that silently decided three behaviours is
     * not how Unreal lets a project express turning. There, <i>where to face</i> is the producer's
     * ({@link OrientationPolicy}) and <i>how to get there</i> is a replaceable
     * {@link com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator} on the mode — two seams a
     * project can reach, instead of one number it cannot extend.
     *
     * <p>⚠️ So vanilla's 50° middle ground is <b>not</b> expressible by this flag alone. It was
     * never used by anything: every prefab and every scenario in this repository passed 0 or 180,
     * the two endpoints. If it is wanted back, it belongs in a {@code TurnGenerator} — a rule about
     * how a body's facing relates to where it is looking is exactly what that slot is for.
     */
    @Configurable(name = "es.movement.orient_to_movement",
            tips = "es.movement.orient_to_movement.tip")
    public boolean orientToMovement = true;

    /**
     * Whether releasing the stick mid-turn lets the body finish turning. Unreal's
     * {@code bMaintainLastInputOrientation}.
     *
     * <p>Default on, because off is a bug that presents as an animation fault: turn to run the other
     * way, let go before the turn completes, and the body stops at whatever angle it had reached.
     * Nothing about that looks like an input decision when you are looking at it.
     */
    @Configurable(name = "es.movement.maintain_last_orientation",
            tips = "es.movement.maintain_last_orientation.tips")
    public boolean maintainLastOrientation = true;

    /**
     * How fast it may turn to get there, degrees per second. <b>Negative snaps.</b>
     *
     * <p>The sign convention is Unreal's ({@code ULinearTurnGenerator::HeadingRate}) and it is worth
     * keeping rather than inventing a second boolean: "instant" is the limiting case of a rate, so
     * expressing it as one keeps every consumer on one code path. 500 is Unreal's default, and lands
     * a 180° turn in a little over a third of a second.
     *
     * <p><b>Only when the mode has no turn generator of its own.</b> A generator replaces this rule
     * outright rather than being bounded by it — Unreal's arrangement exactly, where the shared
     * helper fills in a turn from {@code TurningRate} and {@code TurnGenerator}, if there is one,
     * overwrites it ({@code WalkingMode.cpp:116-119}). See
     * {@link com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator}.
     *
     * <p>⚠️ There used to be a second, sharper rule behind this one — the body/look leash, a
     * constraint applied <i>after</i> the rate so that a spun camera could not be outrun. It is no
     * longer a setting every prefab carries; it is one of the generators, and a mode that wants it
     * picks it ({@code LeashedTurnGenerator}). See {@link #orientToMovement}.
     */
    @Configurable(name = "es.movement.turn_rate", tips = "es.movement.turn_rate.tips")
    @ConfigNumber(range = {-1, 3600}, wheel = 10)
    public float turnRate = 500f;

    /**
     * <b>Whether the body may still be turned while a root motion animation is carrying it.</b>
     * Unreal's {@code bAllowPhysicsRotationDuringAnimRootMotion}, default and all
     * ({@code CharacterMovementComponent.cpp:785}: <i>"Old default behavior"</i>).
     *
     * <h2>What "both" means</h2>
     *
     * <p>On, the two rotations <b>compose</b>: the mode's turn — whatever its
     * {@link com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator} or {@link #turnRate} asked
     * for, which is how the camera and the movement direction reach the body — runs, and the clip's
     * own rotation is applied on top of it. Unreal's is the same two statements in the same order:
     *
     * <pre>{@code
     * if (bAllowPhysicsRotationDuringAnimRootMotion || !HasAnimRootMotion()) { PhysicsRotation(dt); }
     * if (HasAnimRootMotion()) { ...apply RootMotionRotationQuat... }      // cpp:3044-3056
     * }</pre>
     *
     * <p>Off, the clip owns the facing outright for as long as it plays. That is what an attack
     * animation with a turn in it normally wants: the author decided where the body ends up
     * pointing, and a player holding a direction must not be able to steer out of it.
     *
     * <h2>⚠️ Where Unreal keeps it, and where it does not</h2>
     *
     * <p>This is {@code UCharacterMovementComponent}'s flag. <b>Mover 2.0 has no equivalent</b> —
     * its {@code FLayeredMove_AnimRootMotion} runs at {@code EMoveMixMode::OverrideAll}, the mixer's
     * override branch is a whole-struct assignment ({@code OutCumulativeMove = MoveStep}), and a
     * cvar even skips asking the mode at all
     * ({@code mover.perf.SkipGenerateMoveIfOverridden}). So a root motion montage there takes the
     * turning and nothing can opt out. Taken from the older component because the behaviour is
     * wanted and the engine does have it, named after the engine's so the two can be compared.
     *
     * <p>⚠️ It reaches only turns that came out of an <i>animation</i>
     * ({@link ProposedMove#angularIsRootMotion}). A graph-authored move that proposes a turn under
     * an override still overrides, because that is what its author asked for by choosing the mix
     * mode.
     */
    @Configurable(name = "es.movement.allow_turn_during_root_motion",
            tips = "es.movement.allow_turn_during_root_motion.tips")
    public boolean allowTurnDuringRootMotion = false;

    /**
     * <b>Whether this body's movement is locked to a plane</b> — Unreal's {@code bConstrainToPlane}
     * on {@code UMovementComponent}, and what a 2.5D game is made of: a side-scrolling corridor, a
     * boss that circles on one ring, a rail a minecart-like thing runs along.
     *
     * <p>⚠️ It is <b>two</b> rules and they are both in {@code MoveSolver.constrainToPlane}:
     * <ul>
     *   <li><i>Direction</i> — the proposed velocity and step have their off-plane part taken out,
     *       so the body never builds up speed it is not allowed to have. Unreal's
     *       {@code ConstrainDirectionToPlane}.</li>
     *   <li><i>Location</i> — a body that has drifted off is pulled back toward the plane. Unreal's
     *       {@code SnapUpdatedComponentToPlane}. ⚠️ Without it the constraint is a slow leak —
     *       nothing in the direction rule stops a shove, a boat or vanilla's own block collision
     *       from moving the body sideways.</li>
     * </ul>
     *
     * <p>They were in two files, because the second needs to know where the body is and
     * {@code MoveState} had no location. It has one now.
     *
     * <p>⭐ A script turns it on for a while through {@code PlaneConstraintModifier}, not by writing
     * here: this struct is what an author set, and the class note above says why a running game may
     * not change it.
     */
    @Configurable(name = "es.movement.planar_constraint", tips = "es.movement.planar_constraint.tips")
    public boolean planarConstraint = false;

    /**
     * Which way is "off the plane". Need not be unit length; a zero names no plane and leaves the
     * body free, which is what makes an unconfigured constraint inert rather than a body frozen.
     *
     * <p>Defaults to Z, so the body runs along the X axis — the side-scroller a flat constraint is
     * usually wanted for.
     */
    @Configurable(name = "es.movement.planar_constraint_normal",
            tips = "es.movement.planar_constraint_normal.tips")
    public Vector3f planarConstraintNormal = new Vector3f(0f, 0f, 1f);

    /**
     * <b>Where the plane sits along its normal</b>: the plane is every point whose dot product with
     * {@link #planarConstraintNormal} is this. With the default Z normal it is simply the world Z
     * the body is held at.
     *
     * <h2>⚠️⚠️⚠️ A double, and that is not fussiness</h2>
     *
     * <p>Unreal names a plane with an origin <i>point</i> ({@code PlaneConstraintOrigin}), and the
     * obvious port of that is a {@code Vector3f}. It does not work here: a Minecraft coordinate
     * runs to 30,000,000 and a float has 24 bits of mantissa, so one float step is <b>1 block at
     * ten million and 2 at the border</b> — the plane could not even be named out there, let alone
     * held to. Written as a float origin first; the game tests caught it because GameTest places
     * its structures at coordinates like 10,875,603 and every assertion failed by half a block.
     *
     * <p>A single distance rather than a point because that is all the correction needs, and
     * because it is the only part that has to be precise — the normal is a <i>direction</i>, and a
     * direction is small numbers whatever the world coordinates are. (Unreal's {@code FVector} is
     * doubles since 5.0, so an origin point is double-precision there too; ours has to be a number
     * LDLib2 can draw, and it has a row for {@code double} and none for a double vector.)
     *
     * <p>⚠️ Still world space: a prefab authored with one is locked to one place in one world.
     * That is the honest reading of "a plane", and it is why the runtime way in is a modifier a
     * script queues with the number it worked out.
     */
    @Configurable(name = "es.movement.planar_constraint_offset",
            tips = "es.movement.planar_constraint_offset.tips")
    public double planarConstraintOffset = 0;

    /**
     * <b>Whether a rotating platform turns this body with it</b> — Unreal's
     * {@code bIgnoreBaseRotation}, and the same default (off, so it does turn).
     *
     * <p>⚠️ It suppresses the <b>facing</b> only. A rider on a carousel who has asked not to be
     * turned is still carried around the circle — that is where the platform put them, and
     * "ignore base rotation" has never meant "ignore where the platform moved me to". Unreal
     * applies the flag to the component's quaternion and to nothing else, in
     * {@code ApplyMovementBaseChange}.
     *
     * <p>On is for a body whose facing has a different owner — a boss that always looks at the
     * player, a turret, a cutscene rig — which is the same case {@link #turnBody} covers from the
     * other direction.
     */
    @Configurable(name = "es.movement.ignore_base_rotation",
            tips = "es.movement.ignore_base_rotation.tips")
    public boolean ignoreBaseRotation = false;

    public static MoveSettings defaults() {
        return new MoveSettings();
    }

    /**
     * ⚠️⚠️⚠️ The vectors are <b>copied into</b>, never assigned.
     *
     * <p>This is how a tick's settings are derived: {@code into.copyFrom(authored)} and then every
     * modifier changes {@code into}. Assigning would leave the two sharing one vector, so the first
     * modifier that set a plane would write it into the <b>author's</b> settings — permanently, and
     * invisibly, because everything would still read the value it expected until the modifier
     * expired and the plane stayed. {@code MoveSettingsTest} holds this down.
     */
    public void copyFrom(MoveSettings other) {
        planarConstraint = other.planarConstraint;
        planarConstraintNormal.set(other.planarConstraintNormal);
        planarConstraintOffset = other.planarConstraintOffset;
        ignoreBaseRotation = other.ignoreBaseRotation;
        maxWalkSpeed = other.maxWalkSpeed;
        acceleration = other.acceleration;
        braking = other.braking;
        jumpVelocity = other.jumpVelocity;
        maxJumps = other.maxJumps;
        stopThreshold = other.stopThreshold;
        turnBody = other.turnBody;
        orientToMovement = other.orientToMovement;
        maintainLastOrientation = other.maintainLastOrientation;
        turnRate = other.turnRate;
        allowTurnDuringRootMotion = other.allowTurnDuringRootMotion;
    }
}
