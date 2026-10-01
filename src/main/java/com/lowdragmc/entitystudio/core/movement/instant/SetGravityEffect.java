package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>Overrides a body's gravity, or stops overriding it</b> — Unreal's {@code SetGravityOverride}
 * ({@code MoverComponent.h:432-435}), as an instant effect.
 *
 * <p>An effect rather than a setter so it lands where the frame is: queued, it happens on the next
 * frame of the copy it was queued on; scheduled by the server as the authority
 * ({@code scheduleInstantEffectAsAuthority}), on the same frame on the server and on the client
 * predicting it — which is the way to flip a player's gravity without correcting them. Unreal's is a
 * setter because its gravity is not simulation state; ours is (see {@code GravityOverrides}).
 *
 * <p>Gravity alone also turns the body's up, unless an up override says otherwise — Unreal's rule:
 * up is away from gravity.
 */
public final class SetGravityEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<SetGravityEffect> TYPE =
            InstantMoveEffects.register("es:set_gravity", SetGravityEffect::new);

    /** Override the body's gravity; off goes back to the world's. */
    @ScriptProperty(name = "overrideGravity")
    public boolean override;

    /**
     * Blocks per second squared, in the level, the way the body falls. Zero with the override on is no gravity. Up
     * turns away from it, unless an up override says otherwise.
     */
    @ScriptProperty(name = "gravityAcceleration")
    public Vector3f gravity = new Vector3f();

    public SetGravityEffect() {
    }

    /** Pulls toward {@code x, y, z}, blocks per second squared. */
    public static SetGravityEffect of(float x, float y, float z) {
        SetGravityEffect effect = new SetGravityEffect();
        effect.override = true;
        effect.gravity.set(x, y, z);
        return effect;
    }

    /** Back to the world's gravity. */
    public static SetGravityEffect cleared() {
        return new SetGravityEffect();
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    /** Turning the body with its up — see {@link MoveState#turningWithUp}. */
    @Override
    public boolean apply(MoveState state, Context context) {
        return state.turningWithUp(() -> state.gravity.setGravity(override, gravity));
    }

    @Override
    public void write(ESStateOut out) {
        out.bool(override);
        out.f32(gravity.x);
        out.f32(gravity.y);
        out.f32(gravity.z);
    }

    @Override
    public void read(ESStateIn in) {
        override = in.bool();
        gravity.set(in.f32(), in.f32(), in.f32());
    }

    @Override
    public InstantMoveEffect copy() {
        SetGravityEffect copy = new SetGravityEffect();
        copy.override = override;
        copy.gravity.set(gravity);
        return copy;
    }
}
