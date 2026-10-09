package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>A transition's delay</b> — Unreal's {@code FStateTreeRandomTimeDuration} ({@code StateTreeTypes.h:532-594}): a duration and a
 * random variance, each kept as hundredths of a second in 16 bits (so at most 655.35 s, rounded as Unreal rounds).
 */
public final class StateTreeRandomTimeDuration {

    public static final StateTreeRandomTimeDuration EMPTY = new StateTreeRandomTimeDuration(0, 0);

    private final int duration;
    private final int randomVariance;

    private StateTreeRandomTimeDuration(int duration, int randomVariance) {
        this.duration = duration;
        this.randomVariance = randomVariance;
    }

    /** Unreal's {@code Set}: each quantized to hundredths, clamped to 0..65535. */
    public static StateTreeRandomTimeDuration of(float duration, float randomVariance) {
        return new StateTreeRandomTimeDuration(quantize(duration), quantize(randomVariance));
    }

    private static int quantize(float value) {
        return Math.clamp(Math.round(value * 100.0f), 0, 65535);
    }

    /** Unreal's {@code IsEmpty}: no duration and no variance. */
    public boolean isEmpty() {
        return duration == 0 && randomVariance == 0;
    }

    /** Unreal's {@code GetRandomDuration}: {@code RandRange(max(0, D − V), D + V) / 100} — one draw, even with no variance. */
    public float randomDuration(StateTreeRandomStream stream) {
        int min = Math.max(0, duration - randomVariance);
        int max = duration + randomVariance;
        return stream.randRange(min, max) / 100.0f;
    }

    public float duration() {
        return duration / 100.0f;
    }

    public float randomVariance() {
        return randomVariance / 100.0f;
    }
}
