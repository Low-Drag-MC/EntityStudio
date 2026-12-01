package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The edit-time form of a {@link BlendSpace}: mutable, so samples can be dragged around, while the
 * asset the runtime binds is immutable. Same split as the Animation Blueprint's document
 * ({@code AnimationBlueprint}) versus the {@code ir} segment it saves.
 */
public class BlendSpaceDocument {

    /** A sample while it is being edited: the clip reference plus where it sits, in axis units. */
    public static final class Sample {
        public String clipRef;
        public float x;
        public float y;

        public Sample(String clipRef, float x, float y) {
            this.clipRef = clipRef;
            this.x = x;
            this.y = y;
        }
    }

    /**
     * One axis while it is being edited: the mutable twin of {@link BlendSpace.Axis}, and what Unreal's details panel
     * groups as Horizontal or Vertical Axis, its {@code FBlendParameter} and its {@code FInterpolationParameter}
     * together ({@code FBlendSpaceDetails::CustomizeDetails}).
     *
     * <p>The setters hold the asset's own floors (Unreal's {@code ClampMin}s), so what the panel shows
     * is what will be saved.
     */
    public static final class Axis {
        private String name;
        private float min;
        private float max;
        private int divisions = 4;
        private boolean snap = true;
        private boolean wrapInput;
        private float smoothingTime;
        private BlendSpace.SmoothingType smoothingType = BlendSpace.Smoothing.NONE.type();
        private float dampingRatio = BlendSpace.Smoothing.NONE.dampingRatio();
        private float maxSpeed;

        Axis(String name, float min, float max) {
            this.name = name;
            this.min = min;
            this.max = max;
        }

        void copyFrom(BlendSpace.Axis axis) {
            name = axis.name();
            min = axis.min();
            max = axis.max();
            divisions = axis.gridDivisions();
            snap = axis.snapToGrid();
            wrapInput = axis.wrapInput();
            smoothingTime = axis.smoothing().time();
            smoothingType = axis.smoothing().type();
            dampingRatio = axis.smoothing().dampingRatio();
            maxSpeed = axis.smoothing().maxSpeed();
        }

        void copyFrom(Axis axis) {
            name = axis.name;
            min = axis.min;
            max = axis.max;
            divisions = axis.divisions;
            snap = axis.snap;
            wrapInput = axis.wrapInput;
            smoothingTime = axis.smoothingTime;
            smoothingType = axis.smoothingType;
            dampingRatio = axis.dampingRatio;
            maxSpeed = axis.maxSpeed;
        }

        boolean sameAs(Axis axis) {
            return Objects.equals(name, axis.name)
                    && min == axis.min
                    && max == axis.max
                    && divisions == axis.divisions
                    && snap == axis.snap
                    && wrapInput == axis.wrapInput
                    && smoothingTime == axis.smoothingTime
                    && smoothingType == axis.smoothingType
                    && dampingRatio == axis.dampingRatio
                    && maxSpeed == axis.maxSpeed;
        }

        /** The asset form. The range is repaired here so a half-typed axis cannot throw. */
        BlendSpace.Axis toAsset() {
            return new BlendSpace.Axis(name, min, Math.max(max, min + 1e-3f), divisions, snap, wrapInput, smoothing());
        }

        /** The four smoothing numbers as the asset holds them — what the edit conditions ask. */
        public BlendSpace.Smoothing smoothing() {
            return new BlendSpace.Smoothing(smoothingTime, smoothingType, dampingRatio, maxSpeed);
        }

        public String name() {
            return name;
        }

        public void setName(String value) {
            this.name = value;
        }

        public float min() {
            return min;
        }

        public void setMin(float value) {
            this.min = value;
        }

        public float max() {
            return max;
        }

        public void setMax(float value) {
            this.max = value;
        }

        // ---- grid (authoring only: what samples snap to and what the canvas rules)

        public int divisions() {
            return divisions;
        }

        public void setDivisions(int value) {
            this.divisions = Math.max(1, value);
        }

        public boolean snap() {
            return snap;
        }

        public void setSnap(boolean value) {
            this.snap = value;
        }

        public boolean wrapInput() {
            return wrapInput;
        }

        public void setWrapInput(boolean value) {
            this.wrapInput = value;
        }

        // ---- smoothing

        public float smoothingTime() {
            return smoothingTime;
        }

        public void setSmoothingTime(float value) {
            this.smoothingTime = Math.max(0f, value);
        }

        public BlendSpace.SmoothingType smoothingType() {
            return smoothingType;
        }

        public void setSmoothingType(BlendSpace.SmoothingType value) {
            this.smoothingType = value == null ? BlendSpace.Smoothing.NONE.type() : value;
        }

        public float dampingRatio() {
            return dampingRatio;
        }

        public void setDampingRatio(float value) {
            this.dampingRatio = Math.max(0f, value);
        }

        public float maxSpeed() {
            return maxSpeed;
        }

        public void setMaxSpeed(float value) {
            this.maxSpeed = Math.max(0f, value);
        }

        /** {@code value} clamped to the range, then onto the nearest grid line if this axis snaps. */
        float snapped(float value) {
            float clamped = clamp(value);
            if (!snap || max - min < 1e-6f) {
                return clamped;
            }
            float step = (max - min) / Math.max(1, divisions);
            return clamp(min + Math.round((clamped - min) / step) * step);
        }

        float clamp(float value) {
            return value < min ? min : Math.min(value, max);
        }
    }

    private String name;
    /**
     * What the editor previews this space on. Not part of the asset: a view setting the library's editor sidecar
     * keeps ({@code EditorMeta}), filled on open and written through on change, so choosing it does not dirty the
     * document.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;

    private boolean twoDimensional;
    private final Axis axisX = new Axis("X", 0f, 1f);
    private final Axis axisY = new Axis("Y", -1f, 1f);
    private final List<Sample> samples = new ArrayList<>();

    public BlendSpaceDocument(String name) {
        this.name = name;
    }

    public static BlendSpaceDocument fromAsset(BlendSpace space) {
        BlendSpaceDocument document = new BlendSpaceDocument(space.name());
        document.twoDimensional = space.isTwoDimensional();
        document.axisX.copyFrom(space.axisX());
        if (space.axisY() != null) {
            document.axisY.copyFrom(space.axisY());
        }
        for (int i = 0; i < space.sampleCount(); i++) {
            BlendSpace.Sample sample = space.sample(i);
            document.samples.add(new Sample(sample.clipName(), sample.x(), sample.y()));
        }
        return document;
    }

    /**
     * Everything the editor edits, for its undo. Not {@link #toAsset}: that drops a 1D space's vertical axis, which is
     * kept so switching back to 2D restores it. The preview subject is a view setting and stays out.
     */
    public BlendSpaceDocument copy() {
        BlendSpaceDocument copy = new BlendSpaceDocument(name);
        copy.restore(this);
        return copy;
    }

    /** Takes on what {@link #copy} kept. The samples are new objects. */
    public void restore(BlendSpaceDocument from) {
        name = from.name;
        twoDimensional = from.twoDimensional;
        axisX.copyFrom(from.axisX);
        axisY.copyFrom(from.axisY);
        samples.clear();
        for (Sample sample : from.samples) {
            samples.add(new Sample(sample.clipRef, sample.x, sample.y));
        }
    }

    public boolean sameAs(BlendSpaceDocument other) {
        if (!Objects.equals(name, other.name)
                || twoDimensional != other.twoDimensional
                || !axisX.sameAs(other.axisX)
                || !axisY.sameAs(other.axisY)
                || samples.size() != other.samples.size()) {
            return false;
        }
        for (int i = 0; i < samples.size(); i++) {
            Sample a = samples.get(i), b = other.samples.get(i);
            if (!Objects.equals(a.clipRef, b.clipRef) || a.x != b.x || a.y != b.y) {
                return false;
            }
        }
        return true;
    }

    /** Snapshot for binding/saving. Ranges are repaired here so a half-typed axis cannot throw. */
    public BlendSpace toAsset() {
        List<BlendSpace.Sample> assetSamples = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            assetSamples.add(new BlendSpace.Sample(sample.clipRef, sample.x, sample.y));
        }
        return new BlendSpace(name, axisX.toAsset(), twoDimensional ? axisY.toAsset() : null, assetSamples);
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    public void setPreviewSubject(PreviewSubject subject) {
        this.previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    /** Every sample's clip reference, in order — what the preview subject is inferred from. */
    public List<String> clipRefs() {
        List<String> refs = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            refs.add(sample.clipRef);
        }
        return refs;
    }

    public boolean isTwoDimensional() {
        return twoDimensional;
    }

    public void setTwoDimensional(boolean twoDimensional) {
        this.twoDimensional = twoDimensional;
    }

    public List<Sample> samples() {
        return samples;
    }

    public Sample addSample(String clipRef, float x, float y) {
        Sample sample = new Sample(clipRef, axisX.clamp(x), axisY.clamp(y));
        samples.add(sample);
        return sample;
    }

    public void removeSample(Sample sample) {
        samples.remove(sample);
    }

    // ---- axes

    /** The horizontal axis — Unreal's "Horizontal Axis" group. */
    public Axis axisX() {
        return axisX;
    }

    /** The vertical axis. Kept while the space is 1D, so switching back restores what it was. */
    public Axis axisY() {
        return axisY;
    }

    /** Snaps a point to the grid, per axis, honouring each axis's own snap flag. */
    public float snapX(float value) {
        return axisX.snapped(value);
    }

    public float snapY(float value) {
        return twoDimensional ? axisY.snapped(value) : 0f;
    }
}
