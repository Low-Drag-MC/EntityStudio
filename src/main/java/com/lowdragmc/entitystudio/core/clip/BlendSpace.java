package com.lowdragmc.entitystudio.core.clip;

import java.util.List;

/**
 * A blend space asset: clips laid out on one or two axes, blended by where an input lands
 * (design doc 06 §5.7). The classic use is locomotion — Speed on X gives walk↔run, Direction on Y
 * gives the eight-way set — and the point of the layout is that ONE parameter drives a continuous
 * blend instead of a state machine full of hard cuts.
 *
 * <p>Pure data: no triangulation, no clips resolved. Both happen at bind time
 * ({@link BlendSpaceBinding}), because a blend space is a shared asset — several blueprints (and,
 * later, several weapon layers) reference the same one, and editing it must reach all of them
 * without re-saving each.
 */
public final class BlendSpace {

    /** One clip pinned at a point in the space. {@code y} is ignored on a 1D blend space. */
    public record Sample(String clipName, float x, float y) {}

    /**
     * How an axis's input is eased toward where it is asked to be — Unreal's
     * {@code EFilterInterpolationType} ({@code EngineTypes.h:1356}), in Unreal's order.
     *
     * <p>The first four are <b>windowed averages</b>: every input of the last Smoothing Time seconds,
     * weighted by how old it is. The last two keep <b>state</b> — a value, and a spring's rate too —
     * and chase the input. {@link BlendAxisFilter} runs all six.
     */
    public enum SmoothingType {
        /** Every input in the window counts the same. */
        AVERAGED("es.blendspace.smoothing.averaged"),
        /** An input's weight falls in a straight line from 1, new, to 0 at the end of the window. */
        LINEAR("es.blendspace.smoothing.linear"),
        /** Falls as 1 − (age/window)³: recent inputs count almost fully, old ones drop late. */
        CUBIC("es.blendspace.smoothing.cubic"),
        /** 0 for the newest input, 1 half a window back, 0 at the end: a quadratic hump. */
        EASE_IN_OUT("es.blendspace.smoothing.ease_in_out"),
        /** Closes the gap exponentially, with a time constant of the Smoothing Time over e. */
        EXPONENTIAL("es.blendspace.smoothing.exponential"),
        /** A spring toward the input, damped by the Damping Ratio. Unreal's default. */
        SPRING_DAMPER("es.blendspace.smoothing.spring_damper");

        private final String langKey;

        SmoothingType(String langKey) {
            this.langKey = langKey;
        }

        /** The translation key of the name the Smoothing Type dropdown shows. */
        public String langKey() {
            return langKey;
        }

        /** Whether this type chases the input from a value it keeps, rather than averaging a window. */
        public boolean isStateful() {
            return this == EXPONENTIAL || this == SPRING_DAMPER;
        }

        /** The type a saved name spells, or {@code fallback} for a name this build does not know. */
        public static SmoothingType parse(String name, SmoothingType fallback) {
            for (SmoothingType type : values()) {
                if (type.name().equals(name)) {
                    return type;
                }
            }
            return fallback;
        }
    }

    /**
     * How one axis's input is smoothed before it picks a point in the space — Unreal's
     * {@code FInterpolationParameter} ({@code BlendSpace.h:79-111}), field for field and with its
     * defaults. A parameter that jumps (a speed that snaps from 0 to 6) pops the blend without it.
     *
     * @param time         Smoothing Time, seconds. 0 turns smoothing off, whatever the type.
     *                     ⚠️ Not a time constant: Exponential and Spring Damper divide it by e
     *                     ({@code AnimInterpFilter.cpp:218, 239}), so an Exponential reaches 93% of a
     *                     step in {@code time}; the four windowed types average exactly that long.
     * @param type         how the input is chased — see {@link SmoothingType}
     * @param dampingRatio Spring Damper only. 1 is critical: as fast as it can go without passing the
     *                     input. Below 1 overshoots, 0 never stops swinging; above 1 is sluggish.
     * @param maxSpeed     the fastest the smoothed value may move, in axis units per second — 90 on a
     *                     Direction axis turns at most 90° a second. 0 = no limit. Exponential and
     *                     Spring Damper only.
     */
    public record Smoothing(float time, SmoothingType type, float dampingRatio, float maxSpeed) {

        /** Unreal's defaults: no smoothing, and a critically damped spring once there is some. */
        public static final Smoothing NONE = new Smoothing(0f, SmoothingType.SPRING_DAMPER, 1f, 0f);

        public Smoothing {
            // Unreal's ClampMin = 0 on all three numbers (BlendSpace.h:90, 97, 105); written as
            // "greater than zero or zero" so a NaN out of a hand-edited file lands on 0 too
            time = time > 0f ? time : 0f;
            dampingRatio = dampingRatio > 0f ? dampingRatio : 0f;
            maxSpeed = maxSpeed > 0f ? maxSpeed : 0f;
            if (type == null) {
                type = SmoothingType.SPRING_DAMPER;
            }
        }

        /** {@code time} seconds of {@code type}, with the damping ratio and speed limit at their defaults. */
        public static Smoothing of(float time, SmoothingType type) {
            return new Smoothing(time, type, 1f, 0f);
        }

        /** Whether the input is smoothed at all — Unreal's {@code IsValid}: a window longer than 0. */
        public boolean isEnabled() {
            return time > 0f;
        }

        /** Whether Damping Ratio means anything — its edit condition ({@code BlendSpace.h:97}). */
        public boolean usesDampingRatio() {
            return isEnabled() && type == SmoothingType.SPRING_DAMPER;
        }

        /** Whether Max Speed means anything — the details panel's condition ({@code BlendSpaceDetails.cpp:236-251}). */
        public boolean usesMaxSpeed() {
            return isEnabled() && type.isStateful();
        }
    }

    /**
     * One input axis — Unreal's {@code FBlendParameter} ({@code BlendSpace.h:113-150}), with the
     * smoothing its {@code InterpolationParam} holds for the same axis.
     *
     * @param gridDivisions how many cells the editor rules this axis into. Authoring-only — the
     *                      solver never sees it — but it lives on the asset because the grid is
     *                      what samples snap to, so it has to survive reopening the asset
     *                      (Unreal stores it on the blend space too).
     * @param snapToGrid    whether dragging a sample lands it on a grid line.
     * @param wrapInput     <b>the axis is a circle, not a segment</b>: an input past one end comes
     *                      back in at the other, and smoothing takes the short way round. What a
     *                      Direction axis needs — −180 and +180 are the same way, and a body walking
     *                      straight back reports one or the other on a rounding error. The samples
     *                      at the two ends still have to be the same clip, as in Unreal: this changes
     *                      how an input moves, not how the space is triangulated. Unreal's
     *                      {@code bWrapInput}.
     * @param smoothing     how the input is eased before it is used — see {@link Smoothing}.
     */
    public record Axis(
            String name,
            float min,
            float max,
            int gridDivisions,
            boolean snapToGrid,
            boolean wrapInput,
            Smoothing smoothing) {
        public Axis {
            if (max <= min) {
                throw new IllegalArgumentException("axis '" + name + "' has empty range: " + min + ".." + max);
            }
            gridDivisions = Math.max(1, gridDivisions);
            if (smoothing == null) {
                smoothing = Smoothing.NONE;
            }
        }

        /** Four grid divisions, snapping on, no wrap and no smoothing — what a new axis starts as. */
        public Axis(String name, float min, float max) {
            this(name, min, max, 4, true, false, Smoothing.NONE);
        }

        /** {@link #Axis(String, float, float)} smoothed by {@code smoothing}. */
        public Axis(String name, float min, float max, Smoothing smoothing) {
            this(name, min, max, 4, true, false, smoothing);
        }

        /** This axis with Wrap Input set to {@code wrap}. */
        public Axis withWrapInput(boolean wrap) {
            return new Axis(name, min, max, gridDivisions, snapToGrid, wrap, smoothing);
        }

        /** How far it is from one end to the other, in axis units. */
        public float range() {
            return max - min;
        }

        /** The axis value of grid line {@code i}, {@code i} in {@code [0, gridDivisions]}. */
        public float gridValue(int i) {
            return min + (max - min) * i / gridDivisions;
        }

        /** Nearest grid line's value, or {@code value} unchanged when snapping is off. */
        public float snap(float value) {
            if (!snapToGrid) {
                return clamp(value);
            }
            float step = (max - min) / gridDivisions;
            return clamp(min + Math.round((value - min) / step) * step);
        }

        /** Clamps an input to the axis range. */
        public float clamp(float value) {
            return value < min ? min : Math.min(value, max);
        }

        /** Folds an input onto the axis by whole turns of it — see {@link BlendSpace#wrap}. */
        public float wrap(float value) {
            return BlendSpace.wrap(value, min, max);
        }

        /**
         * Where an input lands on this axis: folded round it if the axis wraps, clamped to it if not
         * — Unreal's {@code GetClampedAndWrappedBlendInput} for one axis ({@code BlendSpace.cpp:2110-2125}),
         * which is what it samples the space at and what its editor draws.
         */
        public float clampOrWrap(float value) {
            return wrapInput ? wrap(value) : clamp(value);
        }
    }

    /**
     * {@code value} moved by whole multiples of {@code max - min} into {@code [min, max]} — Unreal's
     * {@code FMath::Wrap} ({@code UnrealMathUtility.h:610-632}), inclusive at both ends: a value
     * already in range is returned as it is, so a sample sitting at +180 on a −180..180 axis stays at
     * +180, and one that is a whole number of turns out lands on the end it came from.
     */
    static float wrap(float value, float min, float max) {
        float size = max - min;
        if (size == 0f) {
            return max;
        }
        if (value < min) {
            float mod = (min - value) % size;
            return mod != 0f ? max - mod : min;
        }
        if (value > max) {
            float mod = (value - max) % size;
            return mod != 0f ? min + mod : max;
        }
        return value;
    }

    private final String name;
    private final boolean twoDimensional;
    private final Axis axisX;
    private final Axis axisY; // null on a 1D space
    private final Sample[] samples;

    // What the editor previews this space on is NOT here. It used to be — a Source Model reference
    // the runtime never read — and it now lives in the library's editor sidecar (EditorMeta), where
    // a prefab can be the subject too. The asset carries nothing it does not read.
    public BlendSpace(String name, Axis axisX, Axis axisY, List<Sample> samples) {
        this.name = name;
        this.axisX = axisX;
        this.axisY = axisY;
        this.twoDimensional = axisY != null;
        this.samples = samples.toArray(new Sample[0]);
    }

    public String name() {
        return name;
    }

    public boolean isTwoDimensional() {
        return twoDimensional;
    }

    public Axis axisX() {
        return axisX;
    }

    /** @return the Y axis, or null on a 1D blend space. */
    public Axis axisY() {
        return axisY;
    }

    public int sampleCount() {
        return samples.length;
    }

    public Sample sample(int index) {
        return samples[index];
    }

    /** A 1-unit X axis with no Y — the shape a freshly created asset starts in. */
    public static BlendSpace empty(String name) {
        return new BlendSpace(name, new Axis("X", 0f, 1f), null, List.of());
    }
}
