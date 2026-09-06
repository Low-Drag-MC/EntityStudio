package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;

import java.util.ArrayList;
import java.util.List;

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

    private String name;
    /**
     * What the editor previews this space on. <b>Not part of the asset</b>: a view setting the
     * library's editor sidecar keeps ({@code EditorMeta}), filled on open and written through on
     * change — so choosing it does not dirty the document.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    private boolean twoDimensional;
    private String axisXName = "X", axisYName = "Y";
    private float xMin, xMax = 1f, xSmoothing;
    private float yMin = -1f, yMax = 1f, ySmoothing;
    private int xDivisions = 4, yDivisions = 4;
    private boolean xSnap = true, ySnap = true;
    private final List<Sample> samples = new ArrayList<>();

    public BlendSpaceDocument(String name) {
        this.name = name;
    }

    public static BlendSpaceDocument fromAsset(BlendSpace space) {
        BlendSpaceDocument document = new BlendSpaceDocument(space.name());
        document.twoDimensional = space.isTwoDimensional();
        document.axisXName = space.axisX().name();
        document.xMin = space.axisX().min();
        document.xMax = space.axisX().max();
        document.xSmoothing = space.axisX().smoothing();
        document.xDivisions = space.axisX().gridDivisions();
        document.xSnap = space.axisX().snapToGrid();
        if (space.axisY() != null) {
            document.axisYName = space.axisY().name();
            document.yMin = space.axisY().min();
            document.yMax = space.axisY().max();
            document.ySmoothing = space.axisY().smoothing();
            document.yDivisions = space.axisY().gridDivisions();
            document.ySnap = space.axisY().snapToGrid();
        }
        for (int i = 0; i < space.sampleCount(); i++) {
            BlendSpace.Sample sample = space.sample(i);
            document.samples.add(new Sample(sample.clipName(), sample.x(), sample.y()));
        }
        return document;
    }

    /** Snapshot for binding/saving. Ranges are repaired here so a half-typed axis cannot throw. */
    public BlendSpace toAsset() {
        List<BlendSpace.Sample> assetSamples = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            assetSamples.add(new BlendSpace.Sample(sample.clipRef, sample.x, sample.y));
        }
        BlendSpace.Axis x = new BlendSpace.Axis(axisXName, xMin, Math.max(xMax, xMin + 1e-3f),
                xSmoothing, xDivisions, xSnap);
        BlendSpace.Axis y = twoDimensional
                ? new BlendSpace.Axis(axisYName, yMin, Math.max(yMax, yMin + 1e-3f),
                        ySmoothing, yDivisions, ySnap) : null;
        return new BlendSpace(name, x, y, assetSamples);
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
        Sample sample = new Sample(clipRef, clamp(x, xMin, xMax), clamp(y, yMin, yMax));
        samples.add(sample);
        return sample;
    }

    public void removeSample(Sample sample) {
        samples.remove(sample);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    // ---- axes

    public String axisXName() {
        return axisXName;
    }

    public void setAxisXName(String value) {
        this.axisXName = value;
    }

    public String axisYName() {
        return axisYName;
    }

    public void setAxisYName(String value) {
        this.axisYName = value;
    }

    public float xMin() {
        return xMin;
    }

    public void setXMin(float value) {
        this.xMin = value;
    }

    public float xMax() {
        return xMax;
    }

    public void setXMax(float value) {
        this.xMax = value;
    }

    public float xSmoothing() {
        return xSmoothing;
    }

    public void setXSmoothing(float value) {
        this.xSmoothing = Math.max(0f, value);
    }

    public float yMin() {
        return yMin;
    }

    public void setYMin(float value) {
        this.yMin = value;
    }

    public float yMax() {
        return yMax;
    }

    public void setYMax(float value) {
        this.yMax = value;
    }

    public float ySmoothing() {
        return ySmoothing;
    }

    public void setYSmoothing(float value) {
        this.ySmoothing = Math.max(0f, value);
    }

    // ---- grid (authoring only: what samples snap to and what the canvas rules)

    public int xDivisions() {
        return xDivisions;
    }

    public void setXDivisions(int value) {
        this.xDivisions = Math.max(1, value);
    }

    public int yDivisions() {
        return yDivisions;
    }

    public void setYDivisions(int value) {
        this.yDivisions = Math.max(1, value);
    }

    public boolean xSnap() {
        return xSnap;
    }

    public void setXSnap(boolean value) {
        this.xSnap = value;
    }

    public boolean ySnap() {
        return ySnap;
    }

    public void setYSnap(boolean value) {
        this.ySnap = value;
    }

    /** Snaps a point to the grid, per axis, honouring each axis's own snap flag. */
    public float snapX(float value) {
        return snap(value, xMin, xMax, xDivisions, xSnap);
    }

    public float snapY(float value) {
        return twoDimensional ? snap(value, yMin, yMax, yDivisions, ySnap) : 0f;
    }

    private static float snap(float value, float min, float max, int divisions, boolean enabled) {
        float clamped = clamp(value, min, max);
        if (!enabled || max - min < 1e-6f) {
            return clamped;
        }
        float step = (max - min) / Math.max(1, divisions);
        return clamp(min + Math.round((clamped - min) / step) * step, min, max);
    }
}
