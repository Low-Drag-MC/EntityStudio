package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * Overrides which way is up for a body, or stops overriding it — Unreal's {@code SetUpDirectionOverride}, as an
 * instant effect for the reason {@link SetGravityEffect} is one.
 *
 * <p>Normalised when it lands; a zero vector has no direction and turns the override off, as Unreal's does.
 */
public final class SetUpDirectionEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<SetUpDirectionEffect> TYPE =
            InstantMoveEffects.register("es:set_up_direction", SetUpDirectionEffect::new);

    /**
     * Override which way is up for the body; off goes back to the up its gravity implies. Only up changes, not gravity:
     * gravity still pulls toward the world's down and the body feels only the part of it along its own down, so up
     * turned sideways with gravity left alone leaves the body floating. To stand on a wall, use Set Gravity Effect;
     * up follows it.
     */
    @ScriptProperty(name = "overrideUpDirection")
    public boolean override;

    /** Which way is up, in the level — any length; a zero has no direction and turns the override off. */
    @ScriptProperty(name = "upDirection")
    public Vector3f up = new Vector3f(0f, 1f, 0f);

    public SetUpDirectionEffect() {}

    public static SetUpDirectionEffect of(float x, float y, float z) {
        SetUpDirectionEffect effect = new SetUpDirectionEffect();
        effect.override = true;
        effect.up.set(x, y, z);
        return effect;
    }

    /** Back to the up gravity implies. */
    public static SetUpDirectionEffect cleared() {
        return new SetUpDirectionEffect();
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    /** Turning the body with its up — see {@link MoveState#turningWithUp}. */
    @Override
    public boolean apply(MoveState state, Context context) {
        return state.turningWithUp(() -> state.gravity.setUp(override, up), was -> fitAfterTurn(context, was));
    }

    @Override
    public void write(ESStateOut out) {
        out.bool(override);
        out.f32(up.x);
        out.f32(up.y);
        out.f32(up.z);
    }

    @Override
    public void read(ESStateIn in) {
        override = in.bool();
        up.set(in.f32(), in.f32(), in.f32());
    }

    @Override
    public InstantMoveEffect copy() {
        SetUpDirectionEffect copy = new SetUpDirectionEffect();
        copy.override = override;
        copy.up.set(up);
        return copy;
    }
}
