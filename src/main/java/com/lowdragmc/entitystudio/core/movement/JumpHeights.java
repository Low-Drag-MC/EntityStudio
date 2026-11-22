package com.lowdragmc.entitystudio.core.movement;

/**
 * A jump's height as a multiple of another's, turned into the multiple of its take-off speed that rises that high —
 * what {@code es:jump_height_scale} is asked for in and what a mover and Minecraft are given.
 *
 * <p>Stepped a tick at a time as both fall: moved by the speed, then gravity off it and drag on it (Minecraft's
 * {@code LivingEntity.travel}, drag 0.98; the mover's falling, none). Not the square root a smooth fall gives: in
 * ticks the first one rises by the whole take-off speed, which puts a double height 5 to 7 % short.
 */
public final class JumpHeights {

    /** More ticks than any jump rises for, so a nonsense number cannot hang the search. */
    private static final int MAX_TICKS = 100_000;

    private JumpHeights() {}

    /**
     * How high a jump leaving at {@code speed} rises, all three a tick's worth: blocks a tick, blocks a tick each tick,
     * the share of the speed left after a tick.
     */
    public static float apex(float speed, float gravity, float drag) {
        float height = 0f;
        float velocity = speed;
        for (int i = 0; velocity > 0f && i < MAX_TICKS; i++) {
            height += velocity;
            velocity = (velocity - gravity) * drag;
        }
        return height;
    }

    /**
     * The multiple of {@code speed} that rises {@code heightScale} times as high as {@code speed} does: 1 for 1, 0 for
     * 0, and with no gravity to turn a jump round the smooth answer, the square root.
     */
    public static float speedScaleFor(float heightScale, float speed, float gravity, float drag) {
        return speedScaleFor(heightScale, speed, 0f, gravity, drag);
    }

    /**
     * The same for a take-off of {@code speed} scaled plus {@code added} not — Minecraft's jump strength and Jump
     * Boost on top of it: the multiple of {@code speed} that, with {@code added} beside it, rises {@code heightScale}
     * times as high as the two unscaled. Never below 0: what {@code added} lifts alone is not taken back.
     */
    public static float speedScaleFor(float heightScale, float speed, float added, float gravity, float drag) {
        if (heightScale == 1f) {
            return 1f;
        }
        if (!(heightScale > 0f)) {
            return 0f;
        }
        if (!(speed > 0f) || !(gravity > 0f)) {
            return (float) Math.sqrt(heightScale);
        }
        float target = heightScale * apex(speed + added, gravity, drag);
        float low = 0f;
        float high = Math.max(1f, (float) Math.sqrt(heightScale)) * 2f;
        while (apex(high * speed + added, gravity, drag) < target && high < 1e6f) {
            high *= 2f;
        }
        for (int i = 0; i < 40; i++) {
            float mid = (low + high) * 0.5f;
            if (apex(mid * speed + added, gravity, drag) < target) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return high;
    }
}
