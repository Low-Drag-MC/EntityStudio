package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantEffectQueue;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * <b>The instant effects one tick's request carries</b> — how a predicted impulse reaches the
 * server as the same impulse, on the same tick.
 *
 * <h2>⚠️⚠️⚠️ Why this is on the INPUT and not a method on the mover</h2>
 *
 * <p>The obvious design is {@code mover.applyImpulse(v)}. It is wrong here, and the reason is the
 * one {@code MontageMoveIntentBlock} was created for: a predicting owner runs a tick, the server
 * runs <i>the same tick</i> from the request the owner sent, and the owner may run it a third time
 * when a correction arrives. A method that reached in and changed a velocity would happen once, on
 * whichever copy called it, and the other two would simulate a tick where it never happened — a
 * correction every time anybody jumped.
 *
 * <p>Put on the request instead, it is part of what the tick <b>is</b>. All three runs see it,
 * apply it at the same point, and agree. {@code MovementComponent.applyInstantEffects} is the one
 * place they converge.
 *
 * <p>⭐ This is also the honest answer to "where is {@code AddImpulse}" — see
 * {@code ApplyVelocityEffect}. Unreal has no such method either, for this reason.
 */
public final class InstantEffectIntentBlock implements MoveIntentBlock {

    /**
     * <b>All of it travels.</b> A request has one channel and the server has to reproduce a
     * simulation the client already ran, so anything the client used has to be in it.
     */
    public static final ESStateSchema<InstantEffectIntentBlock> SCHEMA =
            ESStateSchema.<InstantEffectIntentBlock>builder()
                    .custom("effects", ESStateField.NET,
                            (block, out) -> block.effects.write(out),
                            (block, in) -> block.effects.read(in))
                    .build();

    public static final MoveIntentBlockType<InstantEffectIntentBlock> TYPE =
            MoveIntentBlocks.register("es:instant_effects", InstantEffectIntentBlock::new, SCHEMA);

    public final InstantEffectQueue effects = new InstantEffectQueue();

    public boolean add(InstantMoveEffect effect) {
        return effects.add(effect);
    }

    public boolean isEmpty() {
        return effects.isEmpty();
    }

    @Override
    public void copyFrom(MoveIntentBlock other) {
        if (other instanceof InstantEffectIntentBlock block) {
            effects.copyFrom(block.effects);
        }
    }

    /**
     * ⚠️ By <b>count</b>, not by contents.
     *
     * <p>This decides whether a resend is redundant, and an effect is never redundant: two ticks
     * that each queue the same teleport are two teleports, and folding them together would drop
     * one. Answering false whenever either side has anything queued is the conservative direction —
     * it costs a request that could have been folded, and folding one would lose an action.
     */
    @Override
    public boolean matches(MoveIntentBlock other) {
        return other instanceof InstantEffectIntentBlock block
                && effects.isEmpty() && block.effects.isEmpty();
    }

    @Override
    public void reset() {
        effects.clear();
    }
}
