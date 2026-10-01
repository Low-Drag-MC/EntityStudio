package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>Starts or stops a body's sprint</b> — vanilla's {@code Entity.setSprinting}, which gameplay calls
 * past the sprint rules: {@code Player.attack} stops a sprint on the hit that spent its knockback.
 *
 * <p>An effect rather than a setter because the sprint is state the simulation holds
 * ({@code CharacterMoveBlock.sprinting}): written from outside, the next tick's rules would never
 * hear of it and a replay would undo it. Queued, it lands on the next frame of the copy it was queued
 * on, as {@link ChangeModeEffect} does.
 *
 * <p>A start is not held against the rules: the next tick asks them as it always does, and a body
 * with nothing pushing it forward stops again — as vanilla's does.
 */
public final class SetSprintingEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<SetSprintingEffect> TYPE =
            InstantMoveEffects.register("es:set_sprinting", SetSprintingEffect::new);

    /** Start the sprint; off stops it. A start is not held against the rules: with nothing pushing forward it stops. */
    @ScriptProperty
    public boolean sprinting;

    public SetSprintingEffect() {
    }

    public static SetSprintingEffect of(boolean sprinting) {
        SetSprintingEffect effect = new SetSprintingEffect();
        effect.sprinting = sprinting;
        return effect;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    /** Nothing for a body without legs, and nothing when it is already so. */
    @Override
    public boolean apply(MoveState state, Context context) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs == null || legs.sprinting == sprinting) {
            return false;
        }
        legs.sprinting = sprinting;
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.bool(sprinting);
    }

    @Override
    public void read(ESStateIn in) {
        sprinting = in.bool();
    }

    @Override
    public InstantMoveEffect copy() {
        return of(sprinting);
    }
}
