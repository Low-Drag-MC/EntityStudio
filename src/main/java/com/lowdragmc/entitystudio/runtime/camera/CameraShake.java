package com.lowdragmc.entitystudio.runtime.camera;

import net.minecraft.nbt.CompoundTag;

/**
 * A camera shake: how hard the view is thrown about along and about each of its own axes, how fast, for how long, and
 * how it comes in and dies away. Plain data — played on a player's view by {@link CameraShakes}, or keyed in a sequence.
 *
 * <p>Where the view is at a moment of the shake depends on that moment alone ({@link #sample}), so a sequence held or
 * dragged back to it shows the same frame again.
 *
 * @param duration  seconds; 0 or less goes on for as long as whoever plays it holds it (a section of a sequence)
 * @param blendIn   seconds it takes to come up to strength
 * @param blendOut  seconds it takes to die away, at its end
 * @param frequency how many times a second it goes back and forth
 * @param pattern   the shape of the going back and forth
 * @param right     blocks, to the view's right and left
 * @param up        blocks, up and down the view
 * @param forward   blocks, along the way it looks
 * @param pitch     degrees, nodding
 * @param yaw       degrees, turning
 * @param roll      degrees, leaning
 * @param fov       degrees, the field of view opening and closing
 * @implNote Unreal's {@code UCameraShakeBase} with a Perlin noise or a wave oscillator pattern
 *     ({@code UPerlinNoiseCameraShakePattern}, {@code UWaveOscillatorCameraShakePattern}): one frequency for every
 *     axis where those take one each.
 */
public record CameraShake(
        float duration,
        float blendIn,
        float blendOut,
        float frequency,
        Pattern pattern,
        float right,
        float up,
        float forward,
        float pitch,
        float yaw,
        float roll,
        float fov) {

    public enum Pattern {
        /** Smooth and never the same twice: a rumble, an explosion. */
        NOISE,
        /** Even swings: an engine, a heartbeat. */
        WAVE
    }

    /** A blow landing: short, sharp, mostly turning. */
    public static final CameraShake IMPACT = builder()
            .duration(0.45f)
            .blend(0.02f, 0.3f)
            .frequency(22f)
            .position(0.04f, 0.05f, 0f)
            .rotation(1.6f, 1.2f, 1.4f)
            .build();

    /** The amplitudes all at once: how hard it shakes at its hardest. */
    public float strength() {
        return Math.abs(right)
                + Math.abs(up)
                + Math.abs(forward)
                + Math.abs(pitch)
                + Math.abs(yaw)
                + Math.abs(roll)
                + Math.abs(fov);
    }

    /** How much of its strength it has at {@code time} seconds in: up over the blend in, down over the blend out. */
    public float envelope(float time) {
        if (time < 0f || duration > 0f && time > duration) {
            return 0f;
        }
        float in = blendIn > 0f ? Math.min(1f, time / blendIn) : 1f;
        float out = duration > 0f && blendOut > 0f ? Math.min(1f, (duration - time) / blendOut) : 1f;
        return in * out;
    }

    /**
     * Adds where the shake has the view at {@code time} seconds in to {@code dest}.
     *
     * @param scale how hard, on top of its own amplitudes: 1 as authored
     */
    public void sample(float time, float scale, ViewOffset dest) {
        float strength = envelope(time) * scale;
        if (strength == 0f) {
            return;
        }
        float at = time * frequency;
        dest.move(right * strength * wave(at, 0), up * strength * wave(at, 1), forward * strength * wave(at, 2));
        dest.turn(yaw * strength * wave(at, 4), pitch * strength * wave(at, 3), roll * strength * wave(at, 5));
        dest.fov += fov * strength * wave(at, 6);
    }

    /** −1..1 for one axis at {@code at} cycles in; each axis out of step with the others. */
    private float wave(float at, int axis) {
        if (pattern == Pattern.WAVE) {
            return (float) Math.sin((at + axis * 0.173f) * Math.PI * 2.0);
        }
        // value noise: a number of its own at every half cycle, eased between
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

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("duration", duration);
        tag.putFloat("blendIn", blendIn);
        tag.putFloat("blendOut", blendOut);
        tag.putFloat("frequency", frequency);
        tag.putString("pattern", pattern.name());
        tag.putFloat("right", right);
        tag.putFloat("up", up);
        tag.putFloat("forward", forward);
        tag.putFloat("pitch", pitch);
        tag.putFloat("yaw", yaw);
        tag.putFloat("roll", roll);
        tag.putFloat("fov", fov);
        return tag;
    }

    public static CameraShake read(CompoundTag tag) {
        return new CameraShake(
                tag.getFloat("duration"),
                tag.getFloat("blendIn"),
                tag.getFloat("blendOut"),
                tag.getFloat("frequency"),
                "WAVE".equals(tag.getString("pattern")) ? Pattern.WAVE : Pattern.NOISE,
                tag.getFloat("right"),
                tag.getFloat("up"),
                tag.getFloat("forward"),
                tag.getFloat("pitch"),
                tag.getFloat("yaw"),
                tag.getFloat("roll"),
                tag.getFloat("fov"));
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private float duration = 0.5f;
        private float blendIn = 0.05f;
        private float blendOut = 0.2f;
        private float frequency = 20f;
        private Pattern pattern = Pattern.NOISE;
        private float right;
        private float up;
        private float forward;
        private float pitch;
        private float yaw;
        private float roll;
        private float fov;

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
            this.frequency = perSecond;
            return this;
        }

        public Builder pattern(Pattern pattern) {
            this.pattern = pattern;
            return this;
        }

        /** Blocks. */
        public Builder position(float right, float up, float forward) {
            this.right = right;
            this.up = up;
            this.forward = forward;
            return this;
        }

        /** Degrees. */
        public Builder rotation(float pitch, float yaw, float roll) {
            this.pitch = pitch;
            this.yaw = yaw;
            this.roll = roll;
            return this;
        }

        /** Degrees. */
        public Builder fov(float degrees) {
            this.fov = degrees;
            return this;
        }

        public CameraShake build() {
            return new CameraShake(
                    duration, blendIn, blendOut, frequency, pattern, right, up, forward, pitch, yaw, roll, fov);
        }
    }
}
