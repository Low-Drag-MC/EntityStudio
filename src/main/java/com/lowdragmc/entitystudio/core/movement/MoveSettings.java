package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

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
    @Configurable(name = "es.movement.max_walk_speed")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float maxWalkSpeed = 4.317f;

    /** How hard the mover accelerates toward the intended velocity, blocks/s². */
    @Configurable(name = "es.movement.acceleration")
    @ConfigNumber(range = {1, 200}, wheel = 1)
    public float acceleration = 55f;

    /** Deceleration applied when there is no intent, blocks/s². */
    @Configurable(name = "es.movement.braking")
    @ConfigNumber(range = {0, 200}, wheel = 1)
    public float braking = 40f;

    /** Upward velocity a jump imparts, blocks/s. Vanilla's 0.42/tick is 8.4. */
    @Configurable(name = "es.movement.jump_velocity")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    public float jumpVelocity = 8.4f;

    /**
     * How many jumps before touching the ground again. 1 is vanilla; 2 is a double jump.
     *
     * <p>Shared rather than walking's, because the budget is spent across modes: the first jump
     * leaves the ground and every one after it is taken while falling.
     */
    @Configurable(name = "es.movement.max_jumps")
    @ConfigNumber(range = {0, 5}, type = ConfigNumber.Type.INTEGER)
    public int maxJumps = 1;

    /**
     * Speed below which the mover is snapped to a stop, blocks/s.
     *
     * <p>Without it exponential braking approaches zero and never arrives, so a "stopped" character
     * keeps a millimetre of drift forever — which locomotion blends read as walking.
     */
    @Configurable(name = "es.movement.stop_threshold")
    @ConfigNumber(range = {0, 1}, wheel = 0.01)
    public float stopThreshold = 0.05f;

    /**
     * Whether movement turns the body at all. Off means something else owns the facing — a turret,
     * a command, a cutscene.
     *
     * <p>A boolean rather than a third value of {@link #bodyLookLeash}, because "never turn" is not
     * a point on that axis: every angle on it is a rule about <i>where</i> to face, and this is the
     * absence of the rule.
     */
    @Configurable(name = "es.movement.turn_body")
    public boolean turnBody = true;

    /**
     * <b>How far the body may lag behind where the controller is looking, in degrees.</b> The one
     * knob that decides third-person feel.
     *
     * <p>The body always <i>aims</i> at the direction it is moving. This is the leash that stops it
     * getting too far from the look direction, and it is the whole of the difference between the
     * three behaviours engines usually make you choose between up front:
     *
     * <table>
     *   <tr><th>value</th><th>behaves as</th><th>for</th></tr>
     *   <tr><td><b>0</b></td><td>body locked to the camera — Unreal's
     *       {@code bUseControllerRotationYaw}. The angle between facing and travel becomes the full
     *       strafe axis, which is what a 2D locomotion blend space is driven by</td>
     *       <td>shooters, locked-on melee, anything with strafe animations</td></tr>
     *   <tr><td><b>50</b></td><td><b>vanilla Minecraft</b>, exactly: {@code LivingEntity.tickHeadTurn}
     *       turns {@code yBodyRot} toward the direction of travel and then clamps it to within
     *       {@code getMaxHeadRotationRelativeToBody()} of {@code getYRot()}, which is 50 for almost
     *       everything</td><td>the default, and what a player's muscle memory expects</td></tr>
     *   <tr><td><b>180</b></td><td>body free to face wherever it is going — Unreal's
     *       {@code bOrientRotationToMovement}</td><td>dragons, bosses, third-person action</td></tr>
     * </table>
     *
     * <p><b>It degrades on its own.</b> Nothing without a controller has a look direction to be
     * leashed to ({@link MoveFlags#LOOK} is clear), so an AI walker faces where it walks whatever
     * this says. That is what lets one prefab be worn by a player and spawned as an NPC without
     * being re-authored: the same numbers mean vanilla feel on the player and orient-to-movement on
     * the mob.
     *
     * <p>Vanilla's 50 is the default for the same reason vanilla's speeds are: a mover with nobody
     * touching its settings should move like a Minecraft entity.
     */
    @Configurable(name = "es.movement.body_look_leash")
    @ConfigNumber(range = {0, 180}, wheel = 5)
    public float bodyLookLeash = 50f;

    /**
     * Whether releasing the stick mid-turn lets the body finish turning. Unreal's
     * {@code bMaintainLastInputOrientation}.
     *
     * <p>Default on, because off is a bug that presents as an animation fault: turn to run the other
     * way, let go before the turn completes, and the body stops at whatever angle it had reached.
     * Nothing about that looks like an input decision when you are looking at it.
     */
    @Configurable(name = "es.movement.maintain_last_orientation")
    public boolean maintainLastOrientation = true;

    /**
     * How fast it may turn to get there, degrees per second. <b>Negative snaps.</b>
     *
     * <p>The sign convention is Unreal's ({@code ULinearTurnGenerator::HeadingRate}) and it is worth
     * keeping rather than inventing a second boolean: "instant" is the limiting case of a rate, so
     * expressing it as one keeps every consumer on one code path. 500 is Unreal's default, and lands
     * a 180° turn in a little over a third of a second.
     *
     * <p><b>{@link #bodyLookLeash} outranks it.</b> A rate governs the <i>approach</i> to a target;
     * the leash is a constraint on where the body may be at all, so it is applied afterwards and
     * snaps. That is vanilla's arrangement too — {@code tickHeadTurn} eases toward the travel
     * direction at 0.3 and then clamps hard — and it is what makes a leash of 0 mean "welded to the
     * camera" rather than "eventually catches up with the camera".
     */
    @Configurable(name = "es.movement.turn_rate")
    @ConfigNumber(range = {-1, 3600}, wheel = 10)
    public float turnRate = 500f;

    public static MoveSettings defaults() {
        return new MoveSettings();
    }

    public void copyFrom(MoveSettings other) {
        maxWalkSpeed = other.maxWalkSpeed;
        acceleration = other.acceleration;
        braking = other.braking;
        jumpVelocity = other.jumpVelocity;
        maxJumps = other.maxJumps;
        stopThreshold = other.stopThreshold;
        turnBody = other.turnBody;
        bodyLookLeash = other.bodyLookLeash;
        maintainLastOrientation = other.maintainLastOrientation;
        turnRate = other.turnRate;
    }
}
