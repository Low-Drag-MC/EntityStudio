package com.lowdragmc.entitystudio.core.movement.modifier;

/**
 * What a body's own attributes make of its mover — {@code es:move_speed} and {@code es:jump_height_scale}, kept queued
 * by its ability system while either is not 1.
 *
 * <p>A {@link ScaledSpeedModifier} under a kind of its own: a slow a script queues is that kind, often untagged, and
 * would otherwise be taken for this one and dropped ({@link MovementModifier#matches}) — or this one for it. Internal
 * ({@link MovementModifiers#registerInternal}), so no script queues one.
 */
public final class MoveAttributesModifier extends ScaledSpeedModifier {

    public static final MovementModifierType<MoveAttributesModifier> TYPE =
            MovementModifiers.registerInternal("es:move_attributes", MoveAttributesModifier::new);

    public MoveAttributesModifier() {}

    /**
     * Until cancelled: {@code speed} on the top speeds and on how quickly they are reached, {@code jumpSpeed} on the
     * speed a jump leaves the ground with.
     */
    public static MoveAttributesModifier of(float speed, float jumpSpeed) {
        MoveAttributesModifier modifier = new MoveAttributesModifier();
        modifier.speedScale = speed;
        modifier.accelerationScale = speed;
        modifier.jumpScale = jumpSpeed;
        modifier.duration = -1f;
        return modifier;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public MovementModifier copy() {
        return copyScalesTo(new MoveAttributesModifier());
    }
}
