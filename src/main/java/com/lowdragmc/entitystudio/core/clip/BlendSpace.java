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
    public record Sample(String clipName, float x, float y) {
    }

    /**
     * One input axis.
     *
     * @param smoothing     seconds to catch up to a changed input, 0 = instant. A raw parameter
     *                      that jumps (a speed that snaps from 0 to 6) makes the blend pop;
     *                      Unreal's blend spaces smooth per axis for exactly this reason.
     * @param gridDivisions how many cells the editor rules this axis into. Authoring-only — the
     *                      solver never sees it — but it lives on the asset because the grid is
     *                      what samples snap to, so it has to survive reopening the asset
     *                      (Unreal stores it on the blend space too).
     * @param snapToGrid    whether dragging a sample lands it on a grid line.
     */
    public record Axis(String name, float min, float max, float smoothing,
                       int gridDivisions, boolean snapToGrid) {
        public Axis {
            if (max <= min) {
                throw new IllegalArgumentException("axis '" + name + "' has empty range: " + min + ".." + max);
            }
            gridDivisions = Math.max(1, gridDivisions);
        }

        public Axis(String name, float min, float max, float smoothing) {
            this(name, min, max, smoothing, 4, true);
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
    }

    private final String name;
    private final boolean twoDimensional;
    private final Axis axisX;
    private final Axis axisY;      // null on a 1D space
    private final Sample[] samples;
    private final String previewSource;

    public BlendSpace(String name, Axis axisX, Axis axisY, List<Sample> samples) {
        this(name, axisX, axisY, samples, "");
    }

    public BlendSpace(String name, Axis axisX, Axis axisY, List<Sample> samples, String previewSource) {
        this.name = name;
        this.axisX = axisX;
        this.axisY = axisY;
        this.twoDimensional = axisY != null;
        this.samples = samples.toArray(new Sample[0]);
        this.previewSource = previewSource == null ? "" : previewSource;
    }

    public String name() {
        return name;
    }

    /**
     * The Source Model the editor previews this blend space on, as a serialized resource path.
     * Authoring metadata carried on the asset — the runtime never reads it — for the same reason
     * Unreal's blend spaces carry a preview mesh: the editor must not depend on what else happens
     * to be open.
     */
    public String previewSource() {
        return previewSource;
    }

    /** Same space with a different preview subject (the asset is otherwise immutable). */
    public BlendSpace withPreviewSource(String source) {
        return new BlendSpace(name, axisX, axisY, List.of(samples), source);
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
        return new BlendSpace(name, new Axis("X", 0f, 1f, 0f), null, List.of());
    }
}
