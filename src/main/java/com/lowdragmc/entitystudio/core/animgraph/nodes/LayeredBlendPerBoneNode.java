package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Per-bone layered blend (Unreal Layered Blend Per Bone): each layer overrides the base pose
 * on the joints selected by its branch filter, scaled by the layer's weight pin. Branch
 * filters are resolved to per-joint weight tables at bind time.
 *
 * <p>Curves are summed while the graph updates, not carried on the pose, so the {@link CurveBlendOption} works on what
 * the base and each layer add while this node updates them: it takes each one's sum apart and writes back the
 * combination. A branch that adds its curves at another time is outside that: a Use Cached Pose (the cache added its
 * curves once, before the tree walked) and a Linked Anim Layer (its graph hands its curves up when its frame ends).
 */
public final class LayeredBlendPerBoneNode extends AnimNode {
    private final AnimNode base;
    private final AnimNode[] layers;
    private final ValuePin[] weights;
    private final int[] maskIndices;
    private final CurveBlendOption curveBlend;

    public LayeredBlendPerBoneNode(
            AnimNode base, AnimNode[] layers, ValuePin[] weights, int[] maskIndices, int stateSlot) {
        this(base, layers, weights, maskIndices, CurveBlendOption.DEFAULT, stateSlot);
    }

    public LayeredBlendPerBoneNode(
            AnimNode base,
            AnimNode[] layers,
            ValuePin[] weights,
            int[] maskIndices,
            CurveBlendOption curveBlend,
            int stateSlot) {
        super(stateSlot);
        if (layers.length != weights.length || layers.length != maskIndices.length) {
            throw new IllegalArgumentException("layers/weights/maskIndices must have equal length");
        }
        this.base = base;
        this.layers = layers;
        this.weights = weights;
        this.maskIndices = maskIndices;
        this.curveBlend = curveBlend == null ? CurveBlendOption.DEFAULT : curveBlend;
    }

    public CurveBlendOption curveBlend() {
        return curveBlend;
    }

    static final class State {
        float[] layerWeights;
        float[] scaled; // per-joint scratch: mask × layer weight
        /** Each layer's largest per-joint mask weight: Unreal weighs a layer's curves by its largest bone weight. */
        float[] maskMax;

        // curve capture, grown to the graph's curve count on demand. Part 0 is the base, part i + 1 layer i
        float[] before;
        int[] beforeShares;
        int beforeCount;
        float[] mark;
        int[] markShares;
        float[][] partSums;
        int[][] partShares;
        /** How many curves the table had when each part was captured; 0 for a layer not updated this time. */
        int[] partCount;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        s.layerWeights = new float[layers.length];
        s.scaled = new float[binding.skeleton().jointCount()];
        s.maskMax = new float[layers.length];
        for (int i = 0; i < layers.length; i++) {
            float max = 0f;
            for (float w : binding.profileWeights(maskIndices[i])) {
                max = Math.max(max, w);
            }
            s.maskMax[i] = max;
        }
        s.partSums = new float[layers.length + 1][];
        s.partShares = new int[layers.length + 1][];
        s.partCount = new int[layers.length + 1];
        grow(s, 0);
        return s;
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        Arrays.fill(state(instance).layerWeights, 0f);
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(base);
        for (AnimNode layer : layers) {
            visitor.accept(layer);
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        int seen = instance.curveCount();
        grow(s, seen);
        for (int i = 0; i < seen; i++) {
            s.before[i] = s.mark[i] = instance.curveValue(i);
            s.beforeShares[i] = s.markShares[i] = instance.curveShares(i);
        }
        s.beforeCount = seen;

        base.update(instance, weight, dt);
        seen = capture(instance, s, 0, seen);
        for (int i = 0; i < layers.length; i++) {
            float w = clamp01(weights[i].eval(instance));
            s.layerWeights[i] = w;
            if (relevant(weight * w)) {
                layers[i].update(instance, weight * w, dt);
                seen = capture(instance, s, i + 1, seen);
            } else {
                s.partCount[i + 1] = 0;
            }
        }
        combineCurves(instance, s, seen);
    }

    /** What one part added since the last capture, per curve; returns the table's size now. */
    private static int capture(AnimGraphInstance instance, State s, int part, int seen) {
        int count = instance.curveCount();
        grow(s, count);
        float[] sums = s.partSums[part];
        int[] shares = s.partShares[part];
        for (int i = 0; i < count; i++) {
            float now = instance.curveValue(i);
            int nowShares = instance.curveShares(i);
            sums[i] = now - (i < seen ? s.mark[i] : 0f);
            shares[i] = nowShares - (i < seen ? s.markShares[i] : 0);
            s.mark[i] = now;
            s.markShares[i] = nowShares;
        }
        s.partCount[part] = count;
        return count;
    }

    /**
     * Writes back what the base and the layers added, combined by {@link #curveBlend}. A part's sum is its own value
     * times the weight it was updated with ({@code weight} for the base, {@code weight × w} for a layer), so a layer's
     * own value, at this node's weight, is its sum over {@code w}.
     */
    private void combineCurves(AnimGraphInstance instance, State s, int count) {
        if (count == 0) {
            return;
        }
        float normalizer = 1f;
        if (curveBlend == CurveBlendOption.NORMALIZE_BY_WEIGHT) {
            for (int i = 0; i < layers.length; i++) {
                normalizer += s.layerWeights[i] * s.maskMax[i];
            }
        }
        for (int c = 0; c < count; c++) {
            int shares = partShares(s, 0, c);
            boolean valid = shares > 0;
            float value = partSum(s, 0, c);
            for (int i = 0; i < layers.length; i++) {
                int layerShares = partShares(s, i + 1, c);
                if (layerShares <= 0 || curveBlend == CurveBlendOption.USE_BASE_POSE) {
                    continue;
                }
                float sum = partSum(s, i + 1, c);
                float own = sum / s.layerWeights[i];
                value = switch (curveBlend) {
                    case BLEND_BY_WEIGHT, NORMALIZE_BY_WEIGHT -> value + sum * s.maskMax[i];
                    case DO_NOT_OVERRIDE -> valid ? value : own;
                    case USE_MAX_VALUE -> valid ? Math.max(value, own) : own;
                    case USE_MIN_VALUE -> valid ? Math.min(value, own) : own;
                    case OVERRIDE, USE_BASE_POSE -> own;
                };
                shares += layerShares;
                valid = true;
            }
            if (curveBlend == CurveBlendOption.NORMALIZE_BY_WEIGHT) {
                value /= normalizer;
            }
            float before = c < s.beforeCount ? s.before[c] : 0f;
            int beforeShares = c < s.beforeCount ? s.beforeShares[c] : 0;
            instance.replaceCurve(c, before + (valid ? value : 0f), beforeShares + (valid ? shares : 0));
        }
    }

    private static float partSum(State s, int part, int curve) {
        return curve < s.partCount[part] ? s.partSums[part][curve] : 0f;
    }

    private static int partShares(State s, int part, int curve) {
        return curve < s.partCount[part] ? s.partShares[part][curve] : 0;
    }

    private static void grow(State s, int count) {
        if (s.before != null && s.before.length >= count) {
            return;
        }
        // grown in the middle of an update too (a branch interning a curve), so what is already captured is kept
        int size = Math.max(4, Math.max(count, s.before == null ? 0 : s.before.length * 2));
        s.before = s.before == null ? new float[size] : Arrays.copyOf(s.before, size);
        s.beforeShares = s.beforeShares == null ? new int[size] : Arrays.copyOf(s.beforeShares, size);
        s.mark = s.mark == null ? new float[size] : Arrays.copyOf(s.mark, size);
        s.markShares = s.markShares == null ? new int[size] : Arrays.copyOf(s.markShares, size);
        for (int p = 0; p < s.partSums.length; p++) {
            s.partSums[p] = s.partSums[p] == null ? new float[size] : Arrays.copyOf(s.partSums[p], size);
            s.partShares[p] = s.partShares[p] == null ? new int[size] : Arrays.copyOf(s.partShares[p], size);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        base.evaluate(instance, out);
        State s = state(instance);
        for (int i = 0; i < layers.length; i++) {
            float w = s.layerWeights[i];
            if (w < RELEVANCY_EPS) {
                continue;
            }
            float[] mask = instance.binding().profileWeights(maskIndices[i]);
            for (int j = 0; j < s.scaled.length; j++) {
                s.scaled[j] = mask[j] * w;
            }
            LocalPose tmp = instance.pool().borrow();
            layers[i].evaluate(instance, tmp);
            out.blendPerJoint(tmp, s.scaled);
            instance.pool().release(tmp);
        }
    }
}
