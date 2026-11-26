package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.transitions.LeaveGlideTransition;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * Trading height for speed on a wing — the elytra.
 *
 * <p>Nothing here decides that the body is gliding, for the reason {@link FlyingMode} does not decide that it is
 * flying: vanilla owns the flag. Starting a glide is {@code LocalPlayer.aiStep} plus
 * {@code ServerboundPlayerCommandPacket}, keeping it going is {@code LivingEntity.updateFallFlying} (which also spends
 * the elytra's durability), and the flag is shared flag 7, replicated to everybody. None of that lives in
 * {@code travel}, so cancelling {@code travel} took away exactly one thing, the flight model, and this is it.
 *
 * <p>The flight model is {@code LivingEntity.travel}'s {@code isFallFlying()} branch, term for term, with only the
 * units changed: transcribed rather than reinvented because players have thousands of hours of muscle memory in the
 * relationship between look pitch, sink rate and the speed you can pull out of a dive.
 *
 * <ul>
 *   <li>Gravity scaled by how level you are, {@code d0 × (−1 + cos²(pitch) × 0.75)}: level flight sheds only a
 *       quarter of gravity, a vertical dive takes the lot.
 *   <li>Sinking turns into forward speed: while descending, a tenth of the sink rate is redirected along the look
 *       direction, which is what makes a dive accelerate.
 *   <li>Looking up trades speed for height, the vertical share 3.2× the horizontal one — the "pull up out of a dive"
 *       a glide is played for.
 *   <li>The velocity is steered toward where you look, a tenth at a time, without changing its magnitude, which is
 *       why an elytra turns like an aircraft and not like a walker.
 *   <li>Drag of 0.99 horizontally and 0.98 vertically, per tick.
 * </ul>
 *
 * <p>The one thing not vanilla: {@link MoveState#pitch} is written. Vanilla pitches the elytra pose inside the
 * renderer from the look angle, because a {@code LivingEntity} has nowhere to put a body pitch; we have, and this is
 * the one shipped mode that writes it, so the body really is tilted, every watcher is told, and an animation graph
 * can read it ({@code Get Actor Pitch}).
 *
 * <p>WASD does nothing here, correctly: vanilla's branch never looks at {@code travelVector}, and the mouse is the
 * whole control surface. A mode that also took the intent would be a nicer elytra than Minecraft's, which is not what
 * this class is for.
 *
 * <p>Firework rockets reach a driven body as every velocity written from outside between ticks does:
 * {@code MovementComponent.absorbExternalPush} turns it into a one-tick additive layered move, since the body would
 * otherwise overwrite the assigned {@code deltaMovement} from its own velocity on the next tick.
 */
public class GlidingMode implements MovementMode {

    /**
     * Sink rate above which a landing still hurts, blocks/s — vanilla's {@code checkSlowFallDistance},
     * {@code deltaMovement.y > -0.5} per tick. Below it the accumulated fall is pinned to 1 block, under the 3 needed
     * to do damage, so clearing it outright ({@link #clearsFallDistance}) is the same outcome. Above it a glide into
     * the ground hurts, as the elytra is famous for.
     */
    private static final float SAFE_SINK_SPEED = -10f;

    /** Vanilla's per-tick horizontal drag, 0.99, as a per-second rate. */
    @Configurable(name = "es.movement.glide_drag", tips = "es.movement.glide_drag.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.05)
    protected float drag = 0.2f;

    /** Vanilla's per-tick vertical drag, 0.98, as a per-second rate. */
    @Configurable(name = "es.movement.glide_vertical_drag", tips = "es.movement.glide_vertical_drag.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.05)
    protected float verticalDrag = 0.4f;

    /**
     * How much of the sink rate is redirected forward while descending; vanilla's 0.1 per tick. The dive-accelerates
     * term: zero makes a glide a controlled fall and nothing more.
     */
    @Configurable(name = "es.movement.glide_dive_conversion", tips = "es.movement.glide_dive_conversion.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    protected float diveConversion = 0.1f;

    /** How much speed a climb costs. Vanilla's 0.04 per tick, with 3.2× of it going upward. */
    @Configurable(name = "es.movement.glide_climb_conversion", tips = "es.movement.glide_climb_conversion.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.005)
    protected float climbConversion = 0.04f;

    /** How fast the velocity swings toward where the body is looking. Vanilla's 0.1 per tick. */
    @Configurable(name = "es.movement.glide_steering", tips = "es.movement.glide_steering.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    protected float steering = 0.1f;

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** The look it steers by. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    /** Only for the turning rate: a glide's speed comes out of its own lift and drag. */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.GLIDING;
    }

    /** Fall-flying, asked before this mode moves — see {@link LeaveGlideTransition}. */
    @Override
    public List<MoveTransition> transitions() {
        return List.of(new LeaveGlideTransition());
    }

    /**
     * Ours, as the mode is: in the air, on a wing, and, like falling, leaving the height to gravity when root motion
     * would override it ({@link MoverTags#SKIP_VERTICAL_ANIM_ROOT_MOTION}): a glide is a fall held in check.
     */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(
            List.of(MoverTags.IS_IN_AIR, MoverTags.IS_GLIDING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    /** A dive is fast; nothing else in this project reaches these speeds under its own power. */
    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        return 40f;
    }

    @Override
    public boolean clearsFallDistance(MoveState state) {
        return state.velocity.y > SAFE_SINK_SPEED;
    }

    @Override
    public void onEnter(MoveState state, String from, MoveEnv env) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.grounded = false;
        }
    }

    /**
     * Levels the body on the way out. No other shipped mode writes {@link MoveState#pitch}, so without this a body
     * that glided once stays at whatever angle it landed at, walking, swimming and standing: the only writer of a
     * piece of state is the only thing that can put it back. Roll goes too though this class does not bank, so a
     * subclass that banks into its turns inherits the cleanup.
     */
    @Override
    public void onExit(MoveState state, String to, MoveEnv env) {
        state.pitch = 0f;
        state.roll = 0f;
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        // Vanilla's arithmetic is per tick, ours per second: `ticks` converts every increment, and the two drags
        // convert the same way (0.99 retained per tick is 0.2 shed per second).
        float ticks = input.dt * 20f;

        // StrictMath: both ends of a connection run this, and Math's may differ by an ulp between them
        float pitchRad = (float) StrictMath.toRadians(input.controlPitch);
        float yawRad = (float) StrictMath.toRadians(input.controlYaw);
        float cosPitch = (float) StrictMath.cos(pitchRad);
        // Entity.calculateViewVector, term for term: x = −sin(yaw)cos(pitch), y = −sin(pitch),
        // z = cos(yaw)cos(pitch). Positive pitch is nose-down, which is Minecraft's xRot.
        float lookX = -(float) StrictMath.sin(yawRad) * cosPitch;
        float lookZ = (float) StrictMath.cos(yawRad) * cosPitch;
        float lookFlat = (float) Math.sqrt(lookX * lookX + lookZ * lookZ);

        out.velocity.set(state.velocity);
        float speedFlat = (float) Math.sqrt(out.velocity.x * out.velocity.x + out.velocity.z * out.velocity.z);

        // How level the wing is, 0..1. Vanilla's min(1, |look| / 0.4) is 1 for any real look vector, so what is left
        // is cos²(pitch): a quarter of gravity while level, all of it in a dive.
        float level = cosPitch * cosPitch;
        out.velocity.y += env.gravityFor(out.velocity.y) * input.dt * (-1f + level * 0.75f);

        if (out.velocity.y < 0f && lookFlat > 0f) {
            // sinking pays for speed along the look direction
            float converted = out.velocity.y * -diveConversion * level * ticks;
            out.velocity.add(lookX * converted / lookFlat, converted, lookZ * converted / lookFlat);
        }
        if (pitchRad < 0f && lookFlat > 0f) {
            // nose up: speed pays for height, 3.2 of it upward for every 1 taken from the ground run
            float traded = speedFlat * -(float) StrictMath.sin(pitchRad) * climbConversion * ticks;
            out.velocity.add(-lookX * traded / lookFlat, traded * 3.2f, -lookZ * traded / lookFlat);
        }
        if (lookFlat > 0f) {
            // and the velocity swings toward the look without changing length — this is the turn
            out.velocity.x += (lookX / lookFlat * speedFlat - out.velocity.x) * steering * ticks;
            out.velocity.z += (lookZ / lookFlat * speedFlat - out.velocity.z) * steering * ticks;
        }

        out.velocity.mul(
                Math.max(0f, 1f - drag * input.dt),
                Math.max(0f, 1f - verticalDrag * input.dt),
                Math.max(0f, 1f - drag * input.dt));

        // the body is genuinely tilted, which a LivingEntity cannot express and a mover can. Only when something is
        // looking: an unsteered glider has no pitch to adopt, and the solver's default already turns it toward where
        // it is going. Nor under a Turn Window, whose turn the solver has already put here
        CharacterMovementSettings character = settings.characterMovement();
        if (input.hasLook() && character != null && input.peekIntentBlock(TurnOverrideIntentBlock.TYPE) == null) {
            out.angularYaw = MovementUtils.turnToward(state.yaw, input.controlYaw, character.turningRate, input.dt);
            out.angularPitch =
                    MovementUtils.turnToward(state.pitch, input.controlPitch, character.turningRate, input.dt);
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ProposedMove proposed,
            MoveExecutor executor,
            MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        // airborne on a wing: no floor, as falling has none
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        legs.airTicks++;
        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
        } else {
            legs.grounded = false;
            legs.groundNormal.zero();
        }

        // Vanilla clears the flag itself on touchdown (travel's own tail), so this only reacts to it.
        // LeaveGlideTransition asks the same before the move; this is for a body a layered move's preferred mode put
        // here mid-slice, whose transitions wait for the next.
        if (!env.gliding) {
            proposed.requestMode(settings.groundOrAirMode(scratch.onGround), 0f);
        }
    }
}
