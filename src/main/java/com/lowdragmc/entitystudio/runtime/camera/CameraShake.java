package com.lowdragmc.entitystudio.runtime.camera;

import net.minecraft.nbt.CompoundTag;

/**
 * A camera shake: amplitudes along and about each of the view's own axes, frequency, length and blends. Plain data,
 * played on a player's view by {@link CameraShakes} or keyed in a sequence.
 *
 * <p>Its frequency and amplitudes are each a number or a function of how far through its length the shake is
 * ({@link ShakeValue}): a rumble that tightens as it dies, a jolt drawn as a curve. One with no length of its own (a
 * {@code duration} of 0) is never any way through it, and has each as it starts.
 *
 * <p>The offset at a moment depends on that moment alone ({@link #sample}), so a sequence held or dragged back to it
 * shows the same frame again.
 *
 * @param duration  seconds; 0 or less lasts as long as whoever plays it holds it (a section of a sequence)
 * @param blendIn   seconds to come up to strength
 * @param blendOut  seconds to die away, at its end
 * @param frequency cycles per second
 * @param right     blocks, to the view's right and left
 * @param up        blocks, up and down the view
 * @param forward   blocks, along the way it looks
 * @param pitch     degrees, nodding
 * @param yaw       degrees, turning
 * @param roll      degrees, leaning
 * @param fov       degrees, the field of view opening and closing
 * @implNote Unreal's {@code UCameraShakeBase} with a Perlin noise or a wave oscillator pattern
 *     ({@code UPerlinNoiseCameraShakePattern}, {@code UWaveOscillatorCameraShakePattern}): one frequency for every
 *     axis where those take one each. Those are plain numbers; Unreal draws a shake over time as a camera animation
 *     ({@code USequenceCameraShakePattern}), where here each number may be a curve.
 */
public record CameraShake(
        float duration,
        float blendIn,
        float blendOut,
        ShakeValue frequency,
        Pattern pattern,
        ShakeValue right,
        ShakeValue up,
        ShakeValue forward,
        ShakeValue pitch,
        ShakeValue yaw,
        ShakeValue roll,
        ShakeValue fov) {

    public enum Pattern {
        /** Smooth and never the same twice: a rumble, an explosion. */
        NOISE,
        /** Even swings: an engine, a heartbeat. */
        WAVE
    }

    public static final CameraShake IMPACT = builder()
            .duration(0.45f)
            .blend(0.02f, 0.3f)
            .frequency(22f)
            .position(0.04f, 0.05f, 0f)
            .rotation(1.6f, 1.2f, 1.4f)
            .build();

    /** 0..1 at {@code time} seconds in, ramped over the blends. */
    public float envelope(float time) {
        if (time < 0f || duration > 0f && time > duration) {
            return 0f;
        }
        float in = blendIn > 0f ? Math.min(1f, time / blendIn) : 1f;
        float out = duration > 0f && blendOut > 0f ? Math.min(1f, (duration - time) / blendOut) : 1f;
        return in * out;
    }

    /** The same for the playing that seed 0 tells apart: for a shake with no random range, which no seed changes. */
    public void sample(float time, float scale, ViewOffset dest) {
        sample(time, scale, 0, dest);
    }

    /**
     * Adds the shake's offset at {@code time} seconds in to {@code dest}.
     *
     * @param scale multiplies its amplitudes; 1 as authored
     * @param seed  tells one playing from another: what its random ranges are picked by, the same at every moment of
     *              one playing
     */
    public void sample(float time, float scale, int seed, ViewOffset dest) {
        float strength = envelope(time) * scale;
        if (strength == 0f) {
            return;
        }
        float progress = duration > 0f ? Math.max(0f, Math.min(1f, time / duration)) : 0f;
        float at = cycles(time, progress, seed);
        dest.move(
                at(right, progress, seed, 0) * strength * wave(at, 0),
                at(up, progress, seed, 1) * strength * wave(at, 1),
                at(forward, progress, seed, 2) * strength * wave(at, 2));
        dest.turn(
                at(yaw, progress, seed, 4) * strength * wave(at, 4),
                at(pitch, progress, seed, 3) * strength * wave(at, 3),
                at(roll, progress, seed, 5) * strength * wave(at, 5));
        dest.fov += at(fov, progress, seed, 6) * strength * wave(at, 6);
    }

    /** The frequency's place among the values a seed picks for. */
    private static final int FREQUENCY = 7;

    /** Steps a changing frequency is summed in over the whole length. */
    private static final int STEPS = 64;

    private static float at(ShakeValue value, float progress, int seed, int which) {
        return value.isConstant() ? value.constant() : value.at(progress, chance(seed, which));
    }

    /**
     * 0..1 for value number {@code which} of the playing {@code seed} tells apart; each of a shake's values, and a
     * section's own scale, picks by its own.
     */
    public static float chance(int seed, int which) {
        int h = seed * 374761393 + which * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFF) / 65536f;
    }

    /**
     * Cycles gone by at {@code time}: the frequency summed over the time so far. For one that changes that is not the
     * time times what it is now, which would run the waves backwards as it slows. Summed in fixed steps of the length,
     * so a moment is the same sum whenever it is asked.
     */
    private float cycles(float time, float progress, int seed) {
        if (frequency.isConstant() || duration <= 0f) {
            return time * at(frequency, 0f, seed, FREQUENCY);
        }
        float chance = chance(seed, FREQUENCY);
        float sum = 0f;
        float before = frequency.at(0f, chance);
        int whole = (int) (progress * STEPS);
        for (int i = 1; i <= whole; i++) {
            float here = frequency.at(i / (float) STEPS, chance);
            sum += (before + here) * 0.5f / STEPS;
            before = here;
        }
        float rest = progress - whole / (float) STEPS;
        if (rest > 0f) {
            sum += (before + frequency.at(progress, chance)) * 0.5f * rest;
        }
        return sum * duration;
    }

    /** −1..1 for one axis at {@code at} cycles in; each axis out of step with the others. */
    private float wave(float at, int axis) {
        if (pattern == Pattern.WAVE) {
            return (float) Math.sin((at + axis * 0.173f) * Math.PI * 2.0);
        }
        // value noise: a random value every half cycle, smoothstepped between
        float x = at * 2f;
        int cell = (int) Math.floor(x);
        float t = x - cell;
        float eased = t * t * (3f - 2f * t);
        return lattice(cell, axis) * (1f - eased) + lattice(cell + 1, axis) * eased;
    }

    private static float lattice(int cell, int axis) {
        int h = cell * 374761393 + axis * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFF) / 32767.5f - 1f;
    }

    /** The same shake over another length: a section of a sequence gives it the section's. */
    public CameraShake lasting(float seconds) {
        return seconds == duration
                ? this
                : new CameraShake(
                        seconds, blendIn, blendOut, frequency, pattern, right, up, forward, pitch, yaw, roll, fov);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("duration", duration);
        tag.putFloat("blendIn", blendIn);
        tag.putFloat("blendOut", blendOut);
        frequency.write(tag, "frequency");
        tag.putString("pattern", pattern.name());
        right.write(tag, "right");
        up.write(tag, "up");
        forward.write(tag, "forward");
        pitch.write(tag, "pitch");
        yaw.write(tag, "yaw");
        roll.write(tag, "roll");
        fov.write(tag, "fov");
        return tag;
    }

    public static CameraShake read(CompoundTag tag) {
        return new CameraShake(
                tag.getFloat("duration"),
                tag.getFloat("blendIn"),
                tag.getFloat("blendOut"),
                ShakeValue.read(tag, "frequency"),
                "WAVE".equals(tag.getString("pattern")) ? Pattern.WAVE : Pattern.NOISE,
                ShakeValue.read(tag, "right"),
                ShakeValue.read(tag, "up"),
                ShakeValue.read(tag, "forward"),
                ShakeValue.read(tag, "pitch"),
                ShakeValue.read(tag, "yaw"),
                ShakeValue.read(tag, "roll"),
                ShakeValue.read(tag, "fov"));
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private float duration = 0.5f;
        private float blendIn = 0.05f;
        private float blendOut = 0.2f;
        private ShakeValue frequency = ShakeValue.of(20f);
        private Pattern pattern = Pattern.NOISE;
        private ShakeValue right = ShakeValue.ZERO;
        private ShakeValue up = ShakeValue.ZERO;
        private ShakeValue forward = ShakeValue.ZERO;
        private ShakeValue pitch = ShakeValue.ZERO;
        private ShakeValue yaw = ShakeValue.ZERO;
        private ShakeValue roll = ShakeValue.ZERO;
        private ShakeValue fov = ShakeValue.ZERO;

        private Builder() {}

        public Builder duration(float seconds) {
            this.duration = seconds;
            return this;
        }

        public Builder blend(float in, float out) {
            this.blendIn = in;
            this.blendOut = out;
            return this;
        }

        public Builder frequency(float perSecond) {
            return frequency(ShakeValue.of(perSecond));
        }

        public Builder frequency(ShakeValue perSecond) {
            this.frequency = perSecond;
            return this;
        }

        public Builder pattern(Pattern pattern) {
            this.pattern = pattern;
            return this;
        }

        /** Blocks. */
        public Builder position(float right, float up, float forward) {
            return position(ShakeValue.of(right), ShakeValue.of(up), ShakeValue.of(forward));
        }

        /** Blocks, each over the shake's length. */
        public Builder position(ShakeValue right, ShakeValue up, ShakeValue forward) {
            this.right = right;
            this.up = up;
            this.forward = forward;
            return this;
        }

        /** Degrees. */
        public Builder rotation(float pitch, float yaw, float roll) {
            return rotation(ShakeValue.of(pitch), ShakeValue.of(yaw), ShakeValue.of(roll));
        }

        /** Degrees, each over the shake's length. */
        public Builder rotation(ShakeValue pitch, ShakeValue yaw, ShakeValue roll) {
            this.pitch = pitch;
            this.yaw = yaw;
            this.roll = roll;
            return this;
        }

        public Builder fov(float degrees) {
            return fov(ShakeValue.of(degrees));
        }

        public Builder fov(ShakeValue degrees) {
            this.fov = degrees;
            return this;
        }

        public CameraShake build() {
            return new CameraShake(
                    duration, blendIn, blendOut, frequency, pattern, right, up, forward, pitch, yaw, roll, fov);
        }
    }
}
