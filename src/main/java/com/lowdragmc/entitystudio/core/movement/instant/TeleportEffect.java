package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>Puts the body somewhere else, this tick</b> — Unreal's {@code FTeleportEffect}.
 *
 * <p>No sweep, no collision: a teleport that stopped at a wall would be a very fast walk, which is
 * {@code LinearVelocityMove}. The caller asked to be somewhere.
 */
public final class TeleportEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<TeleportEffect> TYPE =
            InstantMoveEffects.register("es:teleport", TeleportEffect::new);

    public double x;
    public double y;
    public double z;

    /** Whether to keep the facing the body already has. Unreal's {@code bUseActorRotation}. */
    public boolean keepFacing = true;
    public float yaw;

    public TeleportEffect() {
    }

    public static TeleportEffect to(double x, double y, double z) {
        TeleportEffect effect = new TeleportEffect();
        effect.x = x;
        effect.y = y;
        effect.z = z;
        return effect;
    }

    public TeleportEffect facing(float yaw) {
        this.keepFacing = false;
        this.yaw = yaw;
        return this;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        // ⚠️ The facing is only written if the body actually moved. A teleport that could not
        // find a spot has not happened, and turning the body on the way to not happening is a
        // half-applied effect — the shape this whole channel exists to avoid.
        if (!context.teleportTo(x, y, z)) {
            return false;
        }
        if (!keepFacing) {
            // ⚠️ The STATE's facing, not only the body's. MoveState.yaw is what the solver reads
            // next tick and what replicates; writing the entity alone would be undone by the first
            // tick that turned the body toward its movement.
            state.yaw = yaw;
        }
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f64(x);
        out.f64(y);
        out.f64(z);
        out.bool(keepFacing);
        out.f32(yaw);
    }

    @Override
    public void read(ESStateIn in) {
        x = in.f64();
        y = in.f64();
        z = in.f64();
        keepFacing = in.bool();
        yaw = in.f32();
    }

    @Override
    public InstantMoveEffect copy() {
        TeleportEffect copy = new TeleportEffect();
        copy.x = x;
        copy.y = y;
        copy.z = z;
        copy.keepFacing = keepFacing;
        copy.yaw = yaw;
        return copy;
    }
}
