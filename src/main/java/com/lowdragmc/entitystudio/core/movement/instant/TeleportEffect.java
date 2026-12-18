package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3d;

/**
 * Puts the body somewhere else, this tick — Unreal's {@code FTeleportEffect}.
 *
 * <p>No sweep, no collision: a teleport that stopped at a wall would be a very fast walk, which is
 * {@code LinearVelocityMove}. The caller asked to be somewhere.
 */
public final class TeleportEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<TeleportEffect> TYPE =
            InstantMoveEffects.register("es:teleport", TeleportEffect::new);

    /**
     * Where to, in the level. Nothing traces the way, so it passes through a wall to get there — but it does not end
     * inside one: a solid spot is lifted clear, or the teleport refused.
     */
    @ScriptProperty
    public Vector3d targetLocation = new Vector3d();

    /**
     * Keep the facing the body has; off turns it to Target Yaw.
     *
     * @implNote Unreal's {@code bUseActorRotation}.
     */
    @ScriptProperty
    public boolean useActorRotation = true;

    /**
     * Which way to face afterwards when Use Actor Rotation is off, as an entity's yaw in degrees: 0 south, 90 west. A
     * yaw only: the body turns about its up and keeps its pitch and roll.
     *
     * @implNote Unreal's {@code TargetRotation} is a whole rotator.
     */
    @ScriptProperty
    public float targetYaw;

    public TeleportEffect() {}

    public static TeleportEffect to(double x, double y, double z) {
        TeleportEffect effect = new TeleportEffect();
        effect.targetLocation.set(x, y, z);
        return effect;
    }

    public TeleportEffect facing(float yaw) {
        this.useActorRotation = false;
        this.targetYaw = yaw;
        return this;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        Vector3d from = new Vector3d(state.locationX(), state.locationY(), state.locationZ());
        float fromYaw = state.yaw;
        float toYaw = useActorRotation ? fromYaw : targetYaw;
        // The facing is written only if the body moved: a teleport that found no spot has not happened, and turning
        // the body anyway would be a half-applied effect, the shape this channel exists to avoid.
        if (!context.teleportTo(targetLocation.x, targetLocation.y, targetLocation.z)) {
            context.teleported(false, from, fromYaw, targetLocation, toYaw);
            return false;
        }
        if (!useActorRotation) {
            // the state's facing, not only the body's: MoveState.yaw is what the solver reads next tick and what
            // replicates; the entity's alone would be undone by the first tick that turned the body toward its movement
            state.yaw = targetYaw;
        }
        context.teleported(true, from, fromYaw, targetLocation, toYaw);
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f64(targetLocation.x);
        out.f64(targetLocation.y);
        out.f64(targetLocation.z);
        out.bool(useActorRotation);
        out.f32(targetYaw);
    }

    @Override
    public void read(ESStateIn in) {
        targetLocation.set(in.f64(), in.f64(), in.f64());
        useActorRotation = in.bool();
        targetYaw = in.f32();
    }

    @Override
    public InstantMoveEffect copy() {
        TeleportEffect copy = to(targetLocation.x, targetLocation.y, targetLocation.z);
        copy.useActorRotation = useActorRotation;
        copy.targetYaw = targetYaw;
        return copy;
    }
}
