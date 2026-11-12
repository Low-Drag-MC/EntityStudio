package com.lowdragmc.entitystudio.core.clip;

/**
 * One <b>named float curve</b> carried by a {@link Clip} — Unreal's {@code FFloatCurve}, the
 * second of the three things its Animation Sequence editor exists to attach to a finished
 * animation (a footstep-shaped {@code FootIK} ramp, a {@code Turn} weight, a hit window).
 *
 * <p><b>Nothing binds it to anything.</b> Unlike a {@link Track}, which names a joint, a curve
 * names only itself: whoever wants the number asks for it by name. That is Unreal's rule and it is
 * deliberate — the engine has <i>no</i> code that looks a curve name up as a property, and an
 * Animation Blueprint that wants one calls {@code GetCurveValue(FName)} explicitly
 * ({@code AnimInstance.h:1239-1265}). The alternative, "a curve called X quietly writes the
 * variable called X", is the exact shape this project already removed once: a derived value
 * overwriting an author's own variable every frame, with nothing to say so (design doc README §6).
 *
 * <p>Same three interpolation modes and the same CUBIC {@code (in, value, out)} key layout as a
 * {@link Track}, sharing {@link CurveSampling}, so a curve behaves like every other keyframed thing
 * in the editor.
 */
public final class ClipCurve {

    private final String name;
    private final Interpolation interp;
    private final float[] times;
    private final float[] values;

    public ClipCurve(String name, Interpolation interp, float[] times, float[] values) {
        CurveSampling.validate("curve " + name, times, values, interp, 1);
        this.name = name;
        this.interp = interp;
        this.times = times.clone();
        this.values = values.clone();
    }

    public String name() {
        return name;
    }

    public Interpolation interp() {
        return interp;
    }

    public int keyCount() {
        return times.length;
    }

    public float startTime() {
        return times[0];
    }

    public float endTime() {
        return times[times.length - 1];
    }

    public float[] copyTimes() {
        return times.clone();
    }

    public float[] copyValues() {
        return values.clone();
    }

    /**
     * Samples into {@code out[0]}, holding the end keys outside the key range.
     *
     * @param cursorHint the interval index this returned last time, or {@code -1}
     * @return the interval index to hand back next time — the same O(1) sequential trick tracks use
     */
    public int sample(float t, int cursorHint, float[] out) {
        return CurveSampling.sample(times, values, interp, 1, t, cursorHint, out);
    }

    /**
     * The value at {@code t}, allocating a one-float scratch.
     *
     * <p>For the cold paths only — an editor readout, a test. The graph samples through
     * {@link #sample} with a cursor it already owns.
     */
    public float valueAt(float t) {
        float[] out = new float[1];
        sample(t, -1, out);
        return out[0];
    }

    /**
     * By value — the keys, how they are read and the name: a curve is a value, and a definition holding one (an effect's
     * level curve) is the same definition when it is read again from an unchanged file.
     */
    @Override
    public boolean equals(Object o) {
        return this == o
                || o instanceof ClipCurve other
                        && name.equals(other.name)
                        && interp == other.interp
                        && java.util.Arrays.equals(times, other.times)
                        && java.util.Arrays.equals(values, other.values);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * name.hashCode() + interp.hashCode()) + java.util.Arrays.hashCode(times);
    }
}
