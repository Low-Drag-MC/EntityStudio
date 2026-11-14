package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.joml.Vector3f;

/**
 * An impulse, optionally after forcing the body into a mode — Unreal's {@code FApplyVelocityEffect}, and the answer to
 * "where is {@code AddImpulse}": Mover has none. An impulse here is queued onto a channel that replays, so the owner
 * predicting it, the server simulating the owner's request and the owner re-running a corrected tick all apply the
 * same impulse on the same tick; a method adding to a velocity field would be a prediction mismatch by construction.
 *
 * <p>{@link #forceMode} happens first, which is its point. A walking body launched upward but left walking has a mode
 * that thinks it is on the ground, and the impulse is usually eaten by ground friction before anything moves; forcing
 * {@code falling} first makes a launch a launch. Blank leaves the mode alone.
 */
public final class ApplyVelocityEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<ApplyVelocityEffect> TYPE =
            InstantMoveEffects.register("es:apply_velocity", ApplyVelocityEffect::new);

    /** Blocks per second, in the level. */
    @ScriptProperty
    public Vector3f velocityToApply = new Vector3f();

    /**
     * Add to the velocity the body has; off replaces it.
     *
     * @implNote Unreal's {@code bAdditiveVelocity}.
     */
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
        // only a mode the body has, as JumpImpulseEffect: Unreal's state machine refuses one it does not, and
        // written blind it froze the body
        boolean known = context == null || context.hasMode(forceMode);
        if (!forceMode.isEmpty() && !known) {
            WarnOnce.warn(
                    ChangeModeEffect.UNREGISTERED_MODE,
                    "a body was asked into the movement mode '{}', which "
                            + "it does not have — ignored. Only the first such mode is reported.",
                    forceMode);
        }
        if (!forceMode.isEmpty() && known) {
            // Written straight onto the state, not asked for as a transition: the rules are about to disagree (the
            // body still stands on the ground this tick), and the impulse would land in the mode they chose rather
            // than the one the caller named.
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
