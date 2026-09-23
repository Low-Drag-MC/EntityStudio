package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * <b>Overrides which way is up for a body, or stops overriding it</b> — Unreal's
 * {@code SetUpDirectionOverride} ({@code MoverComponent.h:438-441}), as an instant effect, for the
 * reason {@link SetGravityEffect} is one.
 *
 * <p>Normalised when it lands; a zero vector has no direction and turns the override off, as
 * Unreal's does.
 */
public final class SetUpDirectionEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<SetUpDirectionEffect> TYPE =
            InstantMoveEffects.register("es:set_up_direction", SetUpDirectionEffect::new);

    /** False goes back to the up gravity implies. */
    public boolean override;

    /** Any length; normalised when it lands. */
    public final Vector3f up = new Vector3f(0f, 1f, 0f);

    public SetUpDirectionEffect() {
    }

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

    /** Keeping the body facing where it faced — see {@link MoveState#keepingFacing}. */
    @Override
    public boolean apply(MoveState state, Context context) {
        return state.keepingFacing(() -> state.gravity.setUp(override, up));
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
