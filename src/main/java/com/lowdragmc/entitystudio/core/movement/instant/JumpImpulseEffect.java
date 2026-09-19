package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>A kick straight up, once</b> — Unreal's {@code FJumpImpulseEffect}.
 *
 * <p>⚠️ It <b>replaces</b> the vertical component rather than adding to it, which is Unreal's
 * behaviour and the one that makes a jump feel like a jump: a body already falling at 8 blocks a
 * second would otherwise get a jump that barely showed, and the same button would do different
 * things depending on when it was pressed. Horizontal motion is untouched, so a running jump keeps
 * its run.
 *
 * <p>For "add to whatever it is doing", that is {@link ApplyVelocityEffect} with
 * {@code additive = true} — the distinction is Unreal's and worth keeping, because the two read
 * identically at the call site and behave differently on a body that is already moving.
 *
 * <h2>⚠️⚠️⚠️ On its own it does nothing to a body standing on the ground</h2>
 *
 * <p>It sets the vertical speed and <b>does not change the movement mode</b>. A walking mode is
 * entitled to assume it is on the ground and to zero the vertical speed, and it does — on the same
 * tick, before anything moves. Unreal's {@code FJumpImpulseEffect} has exactly this shape and its
 * callers change the mode themselves.
 *
 * <p>So this is the right effect for a body that is <b>already airborne</b> — a double jump, an
 * updraft, a bounce. To launch one off the ground, use {@link ApplyVelocityEffect} with
 * {@code forceMode} naming the falling mode, which is what that field is for. Found by a GameTest
 * that queued this on a standing body and measured nothing at all.
 */
public final class JumpImpulseEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<JumpImpulseEffect> TYPE =
            InstantMoveEffects.register("es:jump_impulse", JumpImpulseEffect::new);

    /** Blocks per second, up. */
    public float upwardsSpeed;

    public JumpImpulseEffect() {
    }

    public static JumpImpulseEffect of(float upwardsSpeed) {
        JumpImpulseEffect effect = new JumpImpulseEffect();
        effect.upwardsSpeed = upwardsSpeed;
        return effect;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        state.velocity.y = upwardsSpeed;
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(upwardsSpeed);
    }

    @Override
    public void read(ESStateIn in) {
        upwardsSpeed = in.f32();
    }

    @Override
    public InstantMoveEffect copy() {
        return of(upwardsSpeed);
    }
}
