package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * Turns the body to face another way, this tick, where it stands — {@code Set Actor Rotation} on a body a mover drives
 * ({@code BodyFacing.setActorYaw}), as an instant effect so it is predicted and replicated with the body's moves.
 *
 * <p>The turn about the body's up only: its pitch and roll are its movement's, as {@link TeleportEffect}'s facing
 * leaves them.
 *
 * @implNote Unreal's Mover has no such effect: a rotation set from outside its simulation is overwritten by the next
 *     tick ({@code UKinematicActorSimulation::CheckForExternalChanges} looks only at the location), and its own way to
 *     turn a body is {@code FTeleportEffect} with {@code TargetRotation}, which also moves it. This is that turn on its
 *     own.
 */
public final class SetFacingEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<SetFacingEffect> TYPE =
            InstantMoveEffects.register("es:set_facing", SetFacingEffect::new);

    /**
     * Which way to face, as a rotation in degrees: x pitch, y yaw, z roll, where 0 faces north and a positive yaw turns
     * toward west. Only where its front points along the ground is taken: the body keeps its pitch and roll.
     */
    @ScriptProperty
    public Vector3f rotation = new Vector3f();

    public SetFacingEffect() {}

    /** Facing a body yaw, Minecraft's: 0 south, 90 west. */
    public static SetFacingEffect toBodyYaw(float yaw) {
        SetFacingEffect effect = new SetFacingEffect();
        effect.rotation.set(0f, Orientation.rotationYawOf(yaw), 0f);
        return effect;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        if (!Float.isFinite(rotation.y)) {
            return false;
        }
        // the state's facing, as TeleportEffect's: what the solver reads next tick and what replicates
        state.yaw = Orientation.bodyYawOf(rotation.y);
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(rotation.x);
        out.f32(rotation.y);
        out.f32(rotation.z);
    }

    @Override
    public void read(ESStateIn in) {
        rotation.set(in.f32(), in.f32(), in.f32());
    }

    @Override
    public InstantMoveEffect copy() {
        SetFacingEffect copy = new SetFacingEffect();
        copy.rotation.set(rotation);
        return copy;
    }
}
