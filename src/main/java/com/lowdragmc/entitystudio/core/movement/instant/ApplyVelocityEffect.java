package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.joml.Vector3f;

/**
 * <b>An impulse, optionally after forcing the body into a mode</b> — Unreal's
 * {@code FApplyVelocityEffect}, and the answer to "where is {@code AddImpulse}".
 *
 * <p>⭐ There is no {@code AddImpulse} anywhere in Mover — grepping the plugin for it returns
 * nothing. This is what Unreal has instead, and the difference is not cosmetic: an impulse here is
 * queued onto a <b>channel that replays</b>, so the owner predicting it, the server simulating the
 * owner's request and the owner re-running a corrected tick all apply the same impulse on the same
 * tick. A method that reached in and added to a velocity field would be a prediction mismatch by
 * construction.
 *
 * <h2>⚠️ {@link #forceMode} happens first, and that is the point of it</h2>
 *
 * <p>Launching a walking body upward and leaving it in the walking mode gives a mode that thinks
 * it is on the ground one tick and is not the next, and the usual result is the impulse being
 * eaten by ground friction before anything moves. Forcing {@code falling} first is what makes a
 * launch a launch. Blank leaves the mode alone.
 */
public final class ApplyVelocityEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<ApplyVelocityEffect> TYPE =
            InstantMoveEffects.register("es:apply_velocity", ApplyVelocityEffect::new);

    /** Blocks per second, in the level. */
    @ScriptProperty
    public Vector3f velocityToApply = new Vector3f();

    /** Add to the velocity the body has; off replaces it. Unreal's {@code bAdditiveVelocity}. */
    @ScriptProperty(name = "additiveVelocity")
    public boolean additive;

    /**
     * A mode to switch to first; blank leaves the mode alone. What it is for: an impulse on a body still walking is
     * eaten by ground friction the same tick — naming falling makes a launch a launch.
     */
    @ScriptProperty(name = "forceMovementMode", kind = "movement_mode")
    public String forceMode = "";

    public ApplyVelocityEffect() {}

    public static ApplyVelocityEffect of(float x, float y, float z) {
        ApplyVelocityEffect effect = new ApplyVelocityEffect();
        effect.velocityToApply.set(x, y, z);
        return effect;
    }

    public ApplyVelocityEffect additive(boolean additive) {
        this.additive = additive;
        return this;
    }

    public ApplyVelocityEffect forcing(String modeId) {
        this.forceMode = modeId == null ? "" : modeId;
        return this;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        // ⚠️ Only a mode the body has, as JumpImpulseEffect: Unreal's state machine refuses one it
        // does not (MovementModeStateMachine.cpp:841), and written blind it froze the body
        boolean known = context == null || context.hasMode(forceMode);
        if (!forceMode.isEmpty() && !known) {
            WarnOnce.warn(
                    ChangeModeEffect.UNREGISTERED_MODE,
                    "a body was asked into the movement mode '{}', which "
                            + "it does not have — ignored. Only the first such mode is reported.",
                    forceMode);
        }
        if (!forceMode.isEmpty() && known) {
            // ⚠️ Written straight onto the state rather than asked for as a transition: a
            // transition is evaluated by rules that are about to disagree — the body is still
            // standing on the ground this tick — and the impulse would be applied in the mode the
            // rules chose instead of the one the caller named.
            state.modeId = forceMode;
            state.modeRequested = true; // see MoveState.modeRequested
        }
        if (additive) {
            state.velocity.add(velocityToApply);
        } else {
            state.velocity.set(velocityToApply);
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(velocityToApply.x);
        out.f32(velocityToApply.y);
        out.f32(velocityToApply.z);
        out.bool(additive);
        out.utf(forceMode);
    }

    @Override
    public void read(ESStateIn in) {
        velocityToApply.set(in.f32(), in.f32(), in.f32());
        additive = in.bool();
        forceMode = in.utf();
    }

    @Override
    public InstantMoveEffect copy() {
        return of(velocityToApply.x, velocityToApply.y, velocityToApply.z)
                .additive(additive)
                .forcing(forceMode);
    }
}
