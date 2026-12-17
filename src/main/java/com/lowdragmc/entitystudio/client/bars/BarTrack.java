package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.runtime.combat.StatBar;

/**
 * One bar as drawn: the fill eases to the value, and what a loss took off stays behind it as a lighter trail for a
 * moment before it drains away — the "delayed damage" of most action games. A gain has no trail.
 */
public final class BarTrack {

    /** Seconds the trail of a loss holds before it drains. */
    static final float TRAIL_HOLD = 0.6f;
    /** How fast the trail drains, in whole bars a second. */
    static final float TRAIL_DRAIN = 0.8f;
    /** How quickly the fill reaches the value, the rate of an exponential approach a second. */
    static final float FILL_RATE = 14f;
    /** The longest step one update eases by: a frame after a pause does not jump the whole way. */
    static final float MAX_STEP = 0.25f;

    private final StatBar bar;
    private boolean started;
    private float value;
    private float max;
    private float shown;
    private float trail;
    private float extra;
    private double holdUntil;
    private double lastTime;

    public BarTrack(StatBar bar) {
        this.bar = bar;
    }

    public StatBar bar() {
        return bar;
    }

    public void update(float value, float max, double now) {
        update(value, max, 0f, now);
    }

    /**
     * @param extra what is on top of the value ({@link com.lowdragmc.entitystudio.runtime.combat.StatBar.Reader}),
     *              shown as it is
     * @param now   seconds, on any clock that only goes forward
     */
    public void update(float value, float max, float extra, double now) {
        this.extra = Float.isFinite(extra) ? Math.max(0f, extra) : 0f;
        value = Float.isFinite(value) ? value : 0f;
        max = Float.isFinite(max) && max > 0f ? max : 0f;
        if (!started) {
            started = true;
            this.value = shown = trail = value;
            this.max = max;
            lastTime = now;
            return;
        }
        float step = (float) Math.max(0.0, Math.min(MAX_STEP, now - lastTime));
        lastTime = now;
        if (value < this.value) {
            trail = Math.max(trail, shown);
            holdUntil = now + TRAIL_HOLD;
        }
        this.value = value;
        this.max = max;
        shown += (value - shown) * (1f - (float) Math.exp(-FILL_RATE * step));
        if (Math.abs(value - shown) <= Math.max(max, 1f) * 1.0E-3f) {
            shown = value;
        }
        if (now >= holdUntil) {
            trail -= TRAIL_DRAIN * max * step;
        }
        trail = Math.max(trail, shown);
    }

    /** Whether a loss just now went down: the value is below what it was a moment ago. */
    public boolean dropped(float value) {
        return started && value < this.value;
    }

    public float value() {
        return value;
    }

    public float max() {
        return max;
    }

    /** How full it is drawn, {@code 0..1}. */
    public float fill() {
        return ratio(shown);
    }

    /** Where the trail ends, {@code 0..1}: at {@link #fill} when there is none. */
    public float trail() {
        return ratio(trail);
    }

    /** How much of the bar the extra covers, {@code 0..1}. */
    public float extra() {
        return ratio(extra);
    }

    public boolean full() {
        return max <= 0f || value >= max;
    }

    private float ratio(float of) {
        return max > 0f ? Math.max(0f, Math.min(1f, of / max)) : 0f;
    }
}
