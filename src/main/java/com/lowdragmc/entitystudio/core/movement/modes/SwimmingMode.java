package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.transitions.LeaveFluidTransition;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

import java.util.List;

/**
 * In a fluid, under its own power, with a full three axes of control.
 *
 * <p><b>Nothing here decides that the mover is in water.</b> Getting in is
 * {@link com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition}, a rule placed
 * on the modes that should hear it ({@code MovementModes.character}) — which is why walking and
 * falling contain no mention of water. Getting <i>out</i> is this mode's own rule,
 * {@link LeaveFluidTransition}, which it brings and which is asked before every move.
 *
 * <p>Its numbers are its own. Nothing else reads a swim speed, and the shared block
 * ({@link SharedSettings}) would collect one per mode until it looked like the eighty-property struct
 * this design exists to avoid.
 *
 * <p>Vertical control is deliberate rather than derived from buoyancy: the intent already carries
 * jump and sneak, players expect them to mean up and down in water, and simulating displacement
 * would need a volume this layer does not have. Left alone the mover sinks slowly, which is what an
 * armoured creature does and close enough to what vanilla does to an idle swimmer.
 */
public class SwimmingMode implements MovementMode {

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** The push, and Jump / Descend for up and down. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    /**
     * ⭐ Its own speeds are <b>settings</b> now, which is what makes a slow effect apply in water —
     * see {@link SwimmingSettings}. They were fields here, and the debuff silently stopped working
     * the moment a body stepped into a pond.
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, SwimmingSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.SWIMMING;
    }

    /** Being in fluid, asked before this mode moves — see {@link LeaveFluidTransition}. */
    @Override
    public List<MoveTransition> transitions() {
        return List.of(new LeaveFluidTransition());
    }

    /** Unreal's swimming carries {@code Mover.IsSwimming} ({@code SwimmingMode.cpp:21}). */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(List.of(MoverTags.IS_SWIMMING));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        return water == null ? 0f : water.swimSpeed;
    }

    /**
     * Entering a fluid ends the time in the air: water is a landing of a sort.
     */
    @Override
    public void onEnter(MoveState state, String from, MoveEnv env) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.airTicks = 0;
        }
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove out) {
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        if (water == null) {
            return;   // declared and not there: nothing says how this body moves in fluid
        }
        float thickness = env.inLava ? water.lavaFactor : 1f;
        // swimSpeedFactor is horizontal only, which is where vanilla puts it: the drag chain it
        // stands in for is `multiply(f4, 0.8, f4)` — dolphin's grace and the water-efficiency
        // attribute change f4 and leave the vertical 0.8 alone, so a blessed swimmer is fast across
        // the ocean and no faster at surfacing.
        float speed = water.swimSpeed * thickness * env.blockSpeedFactor
                * Math.max(0f, env.swimSpeedFactor);

        // out.delta is scratch until the last line — see WalkingMode.generateMove
        float vertical = water.verticalSwimSpeed * thickness;
        float targetY = -water.sinkSpeed * thickness;
        if (input.moveInputType == MoveInputType.VELOCITY) {
            // the velocity's own vertical, and over the swim speed or the swim rate slowed whole, never bent off its
            // line — see FlyingMode
            float along = (float) Math.sqrt(input.intent.x * input.intent.x + input.intent.z * input.intent.z);
            float fit = 1f;
            if (along > speed) {
                fit = speed / along;
            }
            if (Math.abs(input.intent.y) * fit > vertical) {
                fit = vertical / Math.abs(input.intent.y);
            }
            float scale = speed > 0f ? fit / speed : 0f;
            out.delta.set(input.intent.x * scale, 0f, input.intent.z * scale);
            targetY = input.intent.y * fit;
        } else {
            MovementUtils.clampIntent(input.intent, out.delta);
            // DESCEND, not SNEAK. They come off the same key on a keyboard and they are still two
            // different requests: one asks the body to crouch, the other asks it to sink. Since
            // CharacterMoveBlock turned SNEAK into a crouching STANCE, reading it here would leave a
            // character crouching underwater — a pose it never adopts and one an animation graph
            // would then blend. A controller that binds them separately gets the behaviour for free.
            if (input.has(MoveFlags.JUMP)) {
                targetY = vertical;
            } else if (input.has(MoveFlags.DESCEND)) {
                targetY = -vertical;
            }
        }
        // the body's decision, for the replicated state — Unreal's swimming proposes one (WaterMovementUtils.cpp:12-13).
        // ⚠️ Up and down only as far as they were ASKED: sinking is the water's, not something the body is trying to do.
        boolean askedUpOrDown = input.moveInputType == MoveInputType.VELOCITY
                || input.has(MoveFlags.JUMP) || input.has(MoveFlags.DESCEND);
        MovementUtils.proposeIntent(out.directionIntent.set(out.delta.x,
                askedUpOrDown && vertical > 0f ? targetY / vertical : 0f, out.delta.z), out);
        float targetX = out.delta.x * speed;
        float targetZ = out.delta.z * speed;

        out.velocity.set(state.velocity);
        CharacterMovementSettings character = settings.characterMovement();
        boolean accelerate = character == null || character.useAccelerationForVelocityMove;
        if (MovementUtils.takesVelocityOutright(input, state.velocity.length(),
                (float) Math.sqrt(targetX * targetX + targetY * targetY + targetZ * targetZ),
                accelerate)) {
            // ⚠️ "accelerate to it" is the water's drag here, as it is flight's — see FlyingMode.
            // But not over a climb out of water: going up faster than swimming ever does is the bank's (climbOut), and
            // vanilla's carries on up the bank's face whatever is asked — taken outright, a velocity request (a path
            // follower's) would throw it away every tick and leave the body under the lip (G3a review M2). The water
            // still drags it.
            float upY = targetY;
            if (state.velocity.y > vertical) {
                upY = Math.max(targetY, state.velocity.y * Math.max(0f, 1f - water.waterDrag * thickness * input.dt));
            }
            out.velocity.set(targetX, upY, targetZ);
        } else {
            // One model, all three axes: shed a fraction of whatever speed there is, and add a
            // fraction of what was asked for. Steady state is exactly the target, and the faster the
            // mover is going the harder the water pulls it back — which is what makes entering fast
            // different from entering slowly, and is the whole difference between water and a
            // slower kind of air.
            float pull = water.waterDrag * thickness * input.dt;
            float shed = Math.max(0f, 1f - pull);
            out.velocity.x = out.velocity.x * shed + targetX * pull;
            out.velocity.z = out.velocity.z * shed + targetZ * pull;
            out.velocity.y = out.velocity.y * shed + targetY * pull;
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        // a swimming body is not standing on anything, as a falling or flying one is not
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
            climbOut(state, input, settings.get(SwimmingSettings.TYPE), executor, scratch);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        if (scratch.onGround) {
            // standing on the bottom and still swimming — a shallow pool is both, and reporting
            // ground contact is what stops the animation graph playing a swim cycle on a creature
            // whose feet are planted
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
        } else {
            legs.grounded = false;
        }

        // the fluid ended. LeaveFluidTransition, which this mode brings, asks before the move; asked
        // again here for a body a layered move's preferred mode put here mid-slice, whose rules wait
        // for the next slice
        if (!env.inFluid()) {
            proposed.requestMode(settings.airMode(), 0f);
        }
    }

    /** How much higher there must be room for the body, out of the water, for it to climb out — vanilla's. */
    private static final float CLIMB_OUT_ROOM = 0.6f;

    /**
     * <b>Up and out onto a bank</b> — vanilla's swimmer ({@code LivingEntity.travel}): stopped by something
     * across its way, with room for it {@link #CLIMB_OUT_ROOM} higher where its velocity would take it next and no
     * water there, it is given {@link SwimmingSettings#outOfWaterSpeed} up. Asked every tick it is still stopped,
     * so it rises up the bank's face until it is over it (doc 50 §4.10 ②). The probe is vanilla's too: this tick's
     * velocity, plus the room, less what the move already rose.
     *
     * <p>A local probe, not a field: one mode object can serve many movers, on the server's thread and a client's at
     * once in a single-player world — and this runs only on the ticks a swimmer is stopped by something.
     *
     * <p>⚠️ The probe is out of the water only once the body is within 0.6 of the water's top: a body that keeps its
     * depth under the bank's lip never climbs out, here as in vanilla — a path follower swims on at the bank and up.
     * And the climb comes out a little lower than vanilla's (its probe uses the velocity after drag, its drag comes
     * after the move, and leaving the water the falling mode takes gravity off first) — a bank level with the water,
     * and a layer of snow on it, as measured; not a block higher.
     */
    private static void climbOut(MoveState state, MoveInput input, SwimmingSettings water, MoveExecutor executor,
                                 MoveExecutor.SweepResult moved) {
        if (water == null || water.outOfWaterSpeed <= 0f) {
            return;
        }
        org.joml.Vector3f probe = new org.joml.Vector3f(state.velocity).mul(input.dt);
        probe.y += CLIMB_OUT_ROOM - moved.moved.y;
        if (executor.isFree(probe)) {
            state.velocity.y = water.outOfWaterSpeed;
        }
    }
}
