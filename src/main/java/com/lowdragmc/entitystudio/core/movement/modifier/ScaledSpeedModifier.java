package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>Scales how fast a body moves</b> — the "changing groups of settings" Unreal names as the
 * first use of a modifier. A slow, a haste, mud, a wounded leg.
 *
 * <h2>⚠️ Why this is not a layered move</h2>
 *
 * <p>A layered move has to <b>propose a velocity</b>, so a slow written as one would have to know
 * what the body was about to do in order to propose a smaller version of it — and it does not, so
 * it ends up fighting the mode rather than scaling it. This changes the number the mode is about
 * to use and then gets out of the way. The body still accelerates, still turns, still stops the
 * way it would have; it simply does all of it slower.
 *
 * <p>⚠️⚠️ Acceleration and braking scale with it by default. Scaling only the top speed gives a
 * body that snaps to its new speed instantly and takes just as long to stop — which reads as the
 * slow being applied to a different thing from the one the player is looking at.
 */
public final class ScaledSpeedModifier extends MovementModifier {

    public static final MovementModifierType<ScaledSpeedModifier> TYPE =
            MovementModifiers.register("es:scaled_speed", ScaledSpeedModifier::new);

    /** Multiplies {@code maxWalkSpeed}. 0.5 is half speed; 2 is double. */
    public float speedScale = 1f;
    /** Multiplies {@code acceleration} and {@code braking} — see the class note. */
    public float accelerationScale = 1f;
    /** Multiplies {@code jumpVelocity}. */
    public float jumpScale = 1f;
    /** What {@code cancelByTag} matches on. Empty to be cancellable only by handle. */
    public String tag = "";

    public ScaledSpeedModifier() {
    }

    /** A slow or a haste: one number scaling speed and how quickly it is reached. */
    public static ScaledSpeedModifier of(float scale, float seconds) {
        ScaledSpeedModifier modifier = new ScaledSpeedModifier();
        modifier.speedScale = scale;
        modifier.accelerationScale = scale;
        modifier.duration = seconds;
        return modifier;
    }

    public ScaledSpeedModifier tagged(String tag) {
        this.tag = tag == null ? "" : tag;
        return this;
    }

    public ScaledSpeedModifier jumping(float jumpScale) {
        this.jumpScale = jumpScale;
        return this;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public void applyTo(MoveSettings settings, MoveState state) {
        settings.maxWalkSpeed *= speedScale;
        settings.acceleration *= accelerationScale;
        settings.braking *= accelerationScale;
        settings.jumpVelocity *= jumpScale;
    }

    /**
     * ⚠️ Narrowed by tag, unlike the default. Two different slows from two different sources are
     * two different modifiers and both should apply; two copies of the <i>same</i> slow should
     * not stack. The tag is what tells them apart, and an untagged one falls back to the base
     * rule of one per kind.
     */
    @Override
    public boolean matches(MovementModifier other) {
        return other instanceof ScaledSpeedModifier scaled && scaled.tag.equals(tag);
    }

    @Override
    public boolean hasTag(String tag) {
        return !this.tag.isEmpty() && this.tag.equals(tag);
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(speedScale);
        out.f32(accelerationScale);
        out.f32(jumpScale);
        out.utf(tag);
    }

    @Override
    public void read(ESStateIn in) {
        speedScale = in.f32();
        accelerationScale = in.f32();
        jumpScale = in.f32();
        tag = in.utf();
    }

    @Override
    public MovementModifier copy() {
        ScaledSpeedModifier copy = new ScaledSpeedModifier();
        copy.speedScale = speedScale;
        copy.accelerationScale = accelerationScale;
        copy.jumpScale = jumpScale;
        copy.tag = tag;
        copy.duration = duration;
        copy.elapsed = elapsed;
        copy.adoptHandleIfUnset(handle());
        return copy;
    }
}
