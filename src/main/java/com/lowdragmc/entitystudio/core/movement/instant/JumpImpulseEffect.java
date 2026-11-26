package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * A kick straight up, once — Unreal's {@code FJumpImpulseEffect}.
 *
 * <p>It replaces the vertical component rather than adding to it, as Unreal's does, which is what makes a jump feel
 * like a jump: a body already falling at 8 blocks a second would otherwise get a jump that barely showed, and the same
 * button would do different things depending on when it was pressed. Horizontal motion is untouched, so a running
 * jump keeps its run. "Add to whatever it is doing" is {@link ApplyVelocityEffect} with {@code additive = true}; the
 * distinction is Unreal's and worth keeping, because the two read alike at the call site and behave differently on a
 * body already moving.
 *
 * <p>It puts the body into the air mode, and that is not optional. A walking mode may assume it is on the ground and
 * zero the vertical speed, and does, on the same tick before anything moves, so an impulse that left the mode alone
 * would do nothing to a standing body. Unreal's {@code FJumpImpulseEffect::ApplyMovementEffect} likewise writes
 * {@code OutputState.MovementMode = CommonSettings->AirMovementModeName;} before the velocity.
 */
public final class JumpImpulseEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<JumpImpulseEffect> TYPE =
            InstantMoveEffects.register("es:jump_impulse", JumpImpulseEffect::new);

    /**
     * Blocks per second along the body's up. It replaces the speed the body had that way rather than adding to it, so
     * a body already falling gets the same jump as one standing still; for "add to what it is doing", Apply Velocity
     * with Additive Velocity.
     *
     * @implNote Starts at vanilla's jump; Unreal's starts at 0, a jump that does nothing.
     */
    @ScriptProperty
    public float upwardsSpeed = 8.4f;

    /**
     * Which mode the jumping body goes into; blank, the mover's own air mode — so a mover whose air mode is not the
     * stock one (a glider, a swimmer surfacing) jumps into its own. Named only to send one body somewhere else.
     *
     * @implNote Unreal's has no such setting: it reads {@code AirMovementModeName} off the shared settings, which is
     * what blank does.
     */
    @ScriptProperty(kind = "movement_mode")
    public String airMode = "";

    public JumpImpulseEffect() {}

    public static JumpImpulseEffect of(float upwardsSpeed) {
        JumpImpulseEffect effect = new JumpImpulseEffect();
        effect.upwardsSpeed = upwardsSpeed;
        return effect;
    }

    /** Sends it into a mode other than the mover's own air mode. Blank is the mover's own. */
    public JumpImpulseEffect into(String airMode) {
        this.airMode = airMode == null ? "" : airMode;
        return this;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        // the mode first, as Unreal writes it first: a walking mode zeroes the velocity below on the same tick,
        // before anything moves
        String mode = !airMode.isEmpty()
                ? airMode
                : context != null ? context.settings().airMode() : MovementModes.FALLING;
        // Only a mode the body has, as Unreal's state machine checks before it takes one. Written blind, a body
        // without it was in no mode and the solver skipped every tick: a jump that froze the body where it stood.
        if (context == null || context.hasMode(mode)) {
            state.modeId = mode;
            state.modeRequested = true; // see MoveState.modeRequested
        }
        // Up is the body's (doc 43): Unreal's `v - v.ProjectOnToNormal(Up) + Up * UpwardsSpeed`. With the world's
        // up, that is setting y.
        Vector3f up = state.up(new Vector3f());
        if (MovementUtils.isWorldUp(up)) {
            state.velocity.y = upwardsSpeed;
        } else {
            float along = state.velocity.dot(up);
            state.velocity.fma(upwardsSpeed - along, up);
        }
        // ...and the platform it leaves, whose velocity it keeps, as Unreal's does
        if (context != null) {
            state.velocity.add(context.env().baseVelocity);
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(upwardsSpeed);
        out.utf(airMode);
    }

    @Override
    public void read(ESStateIn in) {
        upwardsSpeed = in.f32();
        airMode = in.utf();
    }

    @Override
    public InstantMoveEffect copy() {
        return of(upwardsSpeed).into(airMode);
    }
}
