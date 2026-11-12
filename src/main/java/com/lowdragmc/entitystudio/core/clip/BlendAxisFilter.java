package com.lowdragmc.entitystudio.core.clip;

import java.util.Arrays;

/**
 * The smoothing on one axis of a playing blend space — Unreal's {@code FFIRFilterTimeBased}
 * ({@code AnimInterpFilter.cpp}), one per axis as its {@code FBlendFilter} holds them, and driven
 * the way {@code UBlendSpace::FilterInput} drives them ({@code BlendSpace.cpp:2307-2343}): fold the
 * state round a wrapping axis toward the new input, then update.
 *
 * <p>Per player rather than per asset: it is the memory of where this player's input has been. A
 * fresh or {@linkplain #reset reset} filter takes its first input as it is — the snap a state
 * re-entry needs, where easing in from a stale value would walk the blend across the whole space.
 *
 * <p>⚠️⚠️⚠️ <b>A wrapping axis is why this is more than an exponential.</b> Before every update the
 * state is moved by whole turns of the axis to within half a turn of the new input (Unreal's
 * {@code WrapToValue}, {@code AnimInterpFilter.cpp:143-180}), so an input that crosses the seam —
 * a Direction going from 179 to −179 — is chased 2° round instead of 358° back across the axis.
 * Without it, a character holding S while the view turned flickered through its forward and
 * sideways walks: straight back is +180 or −180 on a rounding error, the value flipped every few
 * ticks, and the smoothing walked the long way between them every time. Measured on withered: 28
 * flips in 360 frames, the smoothed Direction anywhere in [−145, 180], the forward walk at up to
 * 0.98 of the pose. The report was "按住 S 后退，鼠标一动就一卡一卡".
 *
 * <p>Two places where this answers differently from Unreal:
 * <ul>
 *   <li>⚠️ <b>A frame of no length takes the input as it is</b> — the first update or any other.
 *       Unreal never sees one: its paused preview keeps ticking real time at a play rate of 0
 *       ({@code FAnimNode_SingleNode::Update_AnyThread}), so its filter still follows the preview
 *       point. Ours pauses by evaluating at dt = 0, and under Unreal's rule ({@link #MIN_DELTA_TIME}
 *       and less leaves the output alone) a paused preview would stop answering its parameters —
 *       the blend space editor's own scenario caught exactly that. Taking the input is the nearest
 *       thing, and it is what this did before smoothing had types. A frame that is merely short
 *       keeps Unreal's rule: taking the input there would switch smoothing off at 10 000 fps.</li>
 *   <li>A window in which nothing has any weight answers its <b>newest input</b>, where Unreal's
 *       {@code CalculateFilteredOutput} answers 0. Ease In/Out gives its newest input no weight, so
 *       Unreal's reads 0 on the first frame after a reset and after any frame longer than the
 *       window.</li>
 * </ul>
 * And the arithmetic is exact: Unreal steps its exponential and spring through a cheap cubic
 * approximation of exp ({@code InvExpApprox}, accurate to 0.1% while a frame is under half the
 * smoothing time); these are the closed forms it approximates.
 */
public final class BlendAxisFilter {

    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}: a frame this short leaves the output where it was. */
    static final float MIN_DELTA_TIME = 1e-4f;
    /** Below this an Exponential's time constant is none at all, and it simply follows — Unreal's threshold. */
    private static final float MIN_TIME_CONSTANT = 1e-4f;
    /** Unreal's {@code UE_SMALL_NUMBER}, its threshold for no spring time and for no damping. */
    private static final double SMALL = 1e-8;
    /** How many inputs a windowed filter starts with room for, and how many more it adds when full. */
    private static final int FIRST_WINDOW = 10;

    private static final int GROW_BY = 5;
    private static final float E = (float) Math.E;

    private boolean primed;
    /** What the state was started under, so a change in either starts it again, as Unreal's does. */
    private BlendSpace.SmoothingType primedType;

    private float primedTime;
    /** Unreal's {@code LastOutput}. */
    private float output;

    // ---- Exponential and Spring Damper: FilterData[0] and FilterData[1]
    private float value;
    private float rate;

    // ---- the windowed types: FilterData as a ring of (input, when it was taken). The clock is a
    // double where Unreal's is a float: a player that has been on screen for a day has a float clock
    // whose last digit is 8 ms, and every age in the window would be rounded to it.
    private double clock;
    private float[] inputs = new float[0];
    private double[] stamps = new double[0];
    private int cursor;

    /** Forgets everything, so the next input is taken as it is. */
    public void reset() {
        primed = false;
        output = 0f;
        value = 0f;
        rate = 0f;
        clock = 0.0;
        cursor = 0;
        Arrays.fill(stamps, Double.NEGATIVE_INFINITY);
    }

    /** What the last update answered — where the space is being sampled, before it is wrapped or clamped. */
    public float output() {
        return output;
    }

    /**
     * Feeds one input through the axis's smoothing.
     *
     * @param dt seconds since the last update
     * @return the smoothed value. It can lie outside the axis — a wrapped one chasing its input
     *         across the seam, or an input that was itself outside — so it is used through
     *         {@link BlendSpace.Axis#clampOrWrap}.
     */
    public float update(float input, BlendSpace.Axis axis, float dt) {
        BlendSpace.Smoothing smoothing = axis.smoothing();
        if (!smoothing.isEnabled()) {
            // Unreal's early return, for every type: no window, no memory
            primed = false;
            output = input;
            return input;
        }
        if (primed && (smoothing.type() != primedType || smoothing.time() != primedTime)) {
            // Unreal starts the filter again when either changes (NeedsUpdate, BlendSpace.cpp:2317-2326)
            primed = false;
        }
        if (!primed || dt <= 0f) {
            prime(input, smoothing);
            return output;
        }
        if (axis.wrapInput()) {
            wrapTowards(input, axis.range(), smoothing.type());
        }
        if (dt <= MIN_DELTA_TIME) {
            return output;
        }
        switch (smoothing.type()) {
            case EXPONENTIAL -> exponential(input, smoothing, dt);
            case SPRING_DAMPER -> spring(input, smoothing, axis, dt);
            default -> windowed(input, smoothing, dt);
        }
        return output;
    }

    private void prime(float input, BlendSpace.Smoothing smoothing) {
        primed = true;
        primedType = smoothing.type();
        primedTime = smoothing.time();
        value = input;
        rate = 0f;
        output = input;
        clock = 0.0;
        cursor = 0;
        Arrays.fill(stamps, Double.NEGATIVE_INFINITY);
        if (!smoothing.type().isStateful()) {
            record(input, smoothing.time());
        }
    }

    /**
     * Moves the state by whole turns to within half a turn of {@code input} — Unreal's
     * {@code WrapToValue}. A stateful type moves its value (its rate is the same whichever turn it is
     * on); a windowed one moves its last answer and every input it remembers by the same amount, so
     * the window stays one continuous stretch of the circle.
     */
    private void wrapTowards(float input, float range, BlendSpace.SmoothingType type) {
        float half = range / 2f;
        if (type.isStateful()) {
            value = BlendSpace.wrap(value, input - half, input + half);
            return;
        }
        float moved = BlendSpace.wrap(output, input - half, input + half);
        float delta = moved - output;
        if (delta != 0f) {
            output = moved;
            for (int i = 0; i < inputs.length; i++) {
                inputs[i] += delta;
            }
        }
    }

    // ---- Exponential

    /** Unreal's {@code ExponentialSmoothingApprox} at a time constant of the Smoothing Time over e. */
    private void exponential(float input, BlendSpace.Smoothing smoothing, float dt) {
        float from = value;
        float timeConstant = smoothing.time() / E;
        value = timeConstant <= MIN_TIME_CONSTANT
                ? input
                : input + (value - input) * (float) Math.exp(-dt / timeConstant);
        if (smoothing.maxSpeed() > 0f) {
            float step = smoothing.maxSpeed() * dt;
            value = Math.max(from - step, Math.min(from + step, value));
        }
        output = value;
    }

    // ---- Spring Damper

    /**
     * Unreal's {@code SpringDamperSmoothing} at a time constant of the Smoothing Time over e, then
     * its speed limit, then — on an axis that does not wrap — its clamp: a spring overshoots, and
     * past an end of the axis there is nothing to blend, so the value stops at the end and loses any
     * speed it had outwards ({@code AnimInterpFilter.cpp:237-267}).
     */
    private void spring(float input, BlendSpace.Smoothing smoothing, BlendSpace.Axis axis, float dt) {
        float from = value;
        springDamper(input, smoothing.time() / E, smoothing.dampingRatio(), dt);
        float maxSpeed = smoothing.maxSpeed();
        if (maxSpeed > 0f) {
            float step = maxSpeed * dt;
            value = Math.max(from - step, Math.min(from + step, value));
            rate = Math.max(-maxSpeed, Math.min(maxSpeed, rate));
        }
        if (!axis.wrapInput()) {
            if (value > axis.max()) {
                value = axis.max();
                rate = Math.min(rate, 0f);
            }
            if (value < axis.min()) {
                value = axis.min();
                rate = Math.max(rate, 0f);
            }
        }
        output = value;
    }

    /**
     * One step of a damped spring pulling {@link #value} toward a still {@code target}, in closed
     * form — Unreal's {@code FMath::SpringDamper} ({@code UnrealMathUtility.h:1670-1752}) with a
     * target rate of 0, which is what a blend space passes. The undamped angular frequency is
     * {@code 2 / timeConstant}, so at a damping ratio of 1 the value lags a steadily moving input
     * by exactly the time constant.
     */
    private void springDamper(float target, float timeConstant, float dampingRatio, float dt) {
        if (timeConstant < SMALL) {
            rate = (target - value) / dt;
            value = target;
            return;
        }
        double w = 2.0 / timeConstant;
        double zeta = dampingRatio;
        double error = value - target;
        double speed = rate;
        double nextError;
        double nextSpeed;
        if (zeta < SMALL) {
            // undamped: it swings for ever
            double b = speed / w;
            double s = Math.sin(w * dt);
            double c = Math.cos(w * dt);
            nextError = error * c + b * s;
            nextSpeed = speed * c - error * w * s;
        } else if (zeta > 1.0) {
            // overdamped: two decaying exponentials
            double wd = w * Math.sqrt(zeta * zeta - 1.0);
            double c2 = -(speed + (w * zeta - wd) * error) / (2.0 * wd);
            double c1 = error - c2;
            double a1 = wd - zeta * w;
            double a2 = -(wd + zeta * w);
            double e1 = Math.exp(a1 * dt);
            double e2 = Math.exp(a2 * dt);
            nextError = e1 * c1 + e2 * c2;
            nextSpeed = e1 * c1 * a1 + e2 * c2 * a2;
        } else if (zeta < 1.0) {
            // underdamped: a decaying swing
            double wd = w * Math.sqrt(1.0 - zeta * zeta);
            double b = (speed + error * zeta * w) / wd;
            double s = Math.sin(wd * dt);
            double c = Math.cos(wd * dt);
            double decay = Math.exp(-zeta * w * dt);
            nextError = decay * (error * c + b * s);
            nextSpeed = -nextError * zeta * w + decay * (b * wd * c - error * wd * s);
        } else {
            // critically damped: as fast as it can close without passing the target
            double c2 = speed + error * w;
            double decay = Math.exp(-w * dt);
            nextError = (error + c2 * dt) * decay;
            nextSpeed = (c2 - error * w - c2 * w * dt) * decay;
        }
        value = (float) (target + nextError);
        rate = (float) nextSpeed;
    }

    // ---- the windowed types

    /**
     * Unreal's array filter: the input goes into the ring stamped with the time, and the answer is
     * the average of everything no older than the window, each weighted by how old it is.
     */
    private void windowed(float input, BlendSpace.Smoothing smoothing, float dt) {
        clock += dt;
        record(input, smoothing.time());
        output = weightedAverage(smoothing, input);
    }

    private void record(float input, float window) {
        int slot = freeSlot(window);
        inputs[slot] = input;
        stamps[slot] = clock;
        cursor = (slot + 1) % inputs.length;
    }

    /**
     * The slot under the cursor if it has fallen out of the window, else the next one forward that
     * has, else a new one — Unreal's {@code GetSafeCurrentStackIndex}, growing the way it does.
     */
    private int freeSlot(float window) {
        int size = inputs.length;
        for (int i = 0; i < size; i++) {
            int slot = (cursor + i) % size;
            if (clock - stamps[slot] > window) {
                return slot;
            }
        }
        int grown = size == 0 ? FIRST_WINDOW : size + GROW_BY;
        inputs = Arrays.copyOf(inputs, grown);
        stamps = Arrays.copyOf(stamps, grown);
        Arrays.fill(stamps, size, grown, Double.NEGATIVE_INFINITY);
        return size;
    }

    private float weightedAverage(BlendSpace.Smoothing smoothing, float newest) {
        float window = smoothing.time();
        double weights = 0.0;
        double sum = 0.0;
        for (int i = 0; i < inputs.length; i++) {
            double age = clock - stamps[i];
            if (age > window) {
                continue;
            }
            float weight = weight(smoothing.type(), (float) (age / window));
            if (weight > 0f) {
                weights += weight;
                sum += weight * inputs[i];
            }
        }
        return weights > 0.0 ? (float) (sum / weights) : newest;
    }

    /** An input's weight at {@code age} as a fraction of the window — Unreal's {@code GetInterpolationCoefficient}. */
    private static float weight(BlendSpace.SmoothingType type, float age) {
        return switch (type) {
            case AVERAGED -> 1f;
            case LINEAR -> 1f - age;
            case CUBIC -> 1f - age * age * age;
            case EASE_IN_OUT -> 1f - 4f * (age - 0.5f) * (age - 0.5f);
            default -> 0f;
        };
    }
}
