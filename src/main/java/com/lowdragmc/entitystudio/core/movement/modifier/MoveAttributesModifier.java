package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * What a body's own attributes make of its mover — {@code es:move_speed} and {@code es:jump_height_scale}, kept queued
 * by its ability system while either is not 1.
 *
 * <p>A speed scale as {@link ScaledSpeedModifier}'s, under a kind of its own: a slow a script queues is that kind, often
 * untagged, and would otherwise be taken for this one and dropped ({@link MovementModifier#matches}) — or this one for
 * it. Not a subclass, so looking a script's slow up by its class never finds this. Internal
 * ({@link MovementModifiers#registerInternal}), so no script queues one.
 */
public final class MoveAttributesModifier extends MovementModifier {

    public static final MovementModifierType<MoveAttributesModifier> TYPE =
            MovementModifiers.registerInternal("es:move_attributes", MoveAttributesModifier::new);

    /** On the top speeds and on how quickly they are reached. */
    public float speedScale = 1f;

    /** On the speed a jump leaves the ground with. */
    public float jumpScale = 1f;

    public MoveAttributesModifier() {}

    /** Until cancelled, at {@code speed} and {@code jumpSpeed}. */
    public static MoveAttributesModifier of(float speed, float jumpSpeed) {
        MoveAttributesModifier modifier = new MoveAttributesModifier();
        modifier.speedScale = speed;
        modifier.jumpScale = jumpSpeed;
        modifier.duration = -1f;
        return modifier;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public void applyTo(SharedSettings settings, MoveState state) {
        ScaledSpeedModifier.scale(settings, speedScale, speedScale, jumpScale);
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(speedScale);
        out.f32(jumpScale);
    }

    @Override
    public void read(ESStateIn in) {
        speedScale = in.f32();
        jumpScale = in.f32();
    }

    @Override
    public MovementModifier copy() {
        MoveAttributesModifier copy = copyBaseTo(new MoveAttributesModifier());
        copy.speedScale = speedScale;
        copy.jumpScale = jumpScale;
        return copy;
    }
}
