package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.LayeredBlendSettings;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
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
 *
 * <p>The layers are laid on one after another, each over what the ones before it left; Unreal gives each bone to one
 * layer. The two agree whenever the layers' bones do not overlap. The mesh-space options ({@link LayeredBlendSettings})
 * work layer by layer the same way, Unreal's {@code BlendPosesPerBoneFilter} with that one layer as the target.
 *
 * <p>{@link LayeredBlendSettings#blendRootMotionBasedOnRootBone} weighs what each part adds to the root motion after it
 * has updated, as Unreal's {@code FractionalWeightAndRootMotion} does before: the layer holding the root bone by that
 * bone's weight, the others by nothing, the base by 1 unless the root is wholly the layer's. A Linked Anim Layer under
 * a layer is outside it, as for the curves: its graph hands its root motion up when its frame ends.
 */
public final class LayeredBlendPerBoneNode extends AnimNode {
    private final AnimNode base;
    private final AnimNode[] layers;
    private final ValuePin[] weights;
    private final int[] maskIndices;
    private final CurveBlendOption curveBlend;
    private final LayeredBlendSettings settings;
    private final boolean meshSpaceRotation;
    private final boolean rootSpaceRotation;
    private final boolean meshSpaceScale;
    /** Every setting at a value that plays as the node did before they existed: the old update and evaluate run. */
    private final boolean asBefore;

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
        this(base, layers, weights, maskIndices, curveBlend, new LayeredBlendSettings(), stateSlot);
    }

    public LayeredBlendPerBoneNode(
            AnimNode base,
            AnimNode[] layers,
            ValuePin[] weights,
            int[] maskIndices,
            CurveBlendOption curveBlend,
            LayeredBlendSettings settings,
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
        this.settings = settings == null ? new LayeredBlendSettings() : settings;
        this.meshSpaceRotation = this.settings.meshSpaceRotationBlend;
        // Unreal's EditCondition and its flags both: root space is a kind of mesh-space rotation blend
        this.rootSpaceRotation = meshSpaceRotation && this.settings.rootSpaceRotationBlend;
        this.meshSpaceScale = this.settings.meshSpaceScaleBlend;
        // root space ticked alone does nothing, so it keeps the old path too
        this.asBefore = !meshSpaceRotation
                && !meshSpaceScale
                && !this.settings.blendRootMotionBasedOnRootBone
                && this.settings.updateBasePoseFirst
                && this.settings.lodThreshold < 0;
    }

    public CurveBlendOption curveBlend() {
        return curveBlend;
    }

    public LayeredBlendSettings settings() {
        return settings;
    }

    static final class State {
        /** The layer whose mask weighs the root bone most, the one its root motion follows; −1 for none. */
        int rootLayer = -1;

        int[] parents;
        // mesh-space scratch, per joint: source, target and blended rotations (x, y, z, w) and scales
        float[] srcR;
        float[] tgtR;
        float[] blendR;
        float[] srcS;
        float[] tgtS;
        float[] blendS;
        final float[] q = new float[4];
        // root motion marks, both halves (AnimGraphInstance#markRootMotion)
        final float[] rootMark = new float[8];
        float[] layerRootModifier;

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
        s.layerRootModifier = new float[layers.length];
        // Unreal's CreateMaskWeights gives each bone to one layer, the one weighing it most (the first on a tie)
        float rootMask = 0f;
        for (int i = 0; i < layers.length; i++) {
            float[] mask = binding.profileWeights(maskIndices[i]);
            if (mask.length > 0 && mask[0] > rootMask) {
                rootMask = mask[0];
                s.rootLayer = i;
            }
        }
        if (meshSpaceRotation || meshSpaceScale) {
            Skeleton skeleton = binding.skeleton();
            int n = skeleton.jointCount();
            s.parents = new int[n];
            for (int j = 0; j < n; j++) {
                s.parents[j] = skeleton.joint(j).parent();
            }
            if (meshSpaceRotation) {
                s.srcR = new float[n * 4];
                s.tgtR = new float[n * 4];
                s.blendR = new float[n * 4];
            }
            if (meshSpaceScale) {
                s.srcS = new float[n * 3];
                s.tgtS = new float[n * 3];
                s.blendS = new float[n * 3];
            }
        }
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

        if (asBefore) {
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
            return;
        }

        // Unreal's IsLODEnabled: past the threshold the weights are not read and no layer runs
        boolean lodEnabled = settings.lodThreshold < 0 || instance.lodLevel() <= settings.lodThreshold;
        for (int i = 0; i < layers.length; i++) {
            s.layerWeights[i] = lodEnabled ? clamp01(weights[i].eval(instance)) : 0f;
        }
        float baseRootModifier = 1f;
        boolean byRoot = settings.blendRootMotionBasedOnRootBone;
        if (byRoot) {
            float rootWeight = 0f;
            int rootLayer = s.rootLayer;
            if (rootLayer >= 0 && relevant(s.layerWeights[rootLayer])) {
                float w = s.layerWeights[rootLayer] * instance.binding().profileWeights(maskIndices[rootLayer])[0];
                if (w > ZERO_ANIMWEIGHT_THRESH) {
                    rootWeight = w;
                }
            }
            for (int i = 0; i < layers.length; i++) {
                s.layerRootModifier[i] = i == rootLayer && rootWeight > 0f ? rootWeight : 0f;
            }
            // Unreal's: the base keeps all of its root motion unless the root is wholly the layer's
            float baseWeight = 1f - rootWeight;
            baseRootModifier = baseWeight < ZERO_ANIMWEIGHT_THRESH ? baseWeight : 1f;
        }

        if (settings.updateBasePoseFirst) {
            seen = updateBase(instance, s, weight, dt, seen, byRoot, baseRootModifier);
        }
        for (int i = 0; i < layers.length; i++) {
            float w = s.layerWeights[i];
            if (relevant(weight * w)) {
                if (byRoot) {
                    instance.markRootMotion(s.rootMark);
                }
                layers[i].update(instance, weight * w, dt);
                if (byRoot) {
                    instance.weighRootMotionSince(s.rootMark, s.layerRootModifier[i]);
                }
                seen = capture(instance, s, i + 1, seen);
            } else {
                s.partCount[i + 1] = 0;
            }
        }
        if (!settings.updateBasePoseFirst) {
            seen = updateBase(instance, s, weight, dt, seen, byRoot, baseRootModifier);
        }
        combineCurves(instance, s, seen);
    }

    private int updateBase(
            AnimGraphInstance instance, State s, float weight, float dt, int seen, boolean byRoot, float rootModifier) {
        if (byRoot) {
            instance.markRootMotion(s.rootMark);
        }
        base.update(instance, weight, dt);
        if (byRoot) {
            instance.weighRootMotionSince(s.rootMark, rootModifier);
        }
        return capture(instance, s, 0, seen);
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
            if (meshSpaceRotation || meshSpaceScale) {
                blendInMeshSpace(s, out, tmp, s.scaled);
            } else {
                out.blendPerJoint(tmp, s.scaled);
            }
            instance.pool().release(tmp);
        }
    }

    /** Unreal's {@code FAnimWeight::IsRelevant} / {@code IsFullWeight}, as {@code BlendPosesPerBoneFilter} reads them. */
    private static final float WEIGHT_THRESH = ZERO_ANIMWEIGHT_THRESH;

    /**
     * One layer over {@code out}: Unreal's {@code BlendPosesPerBoneFilter} ({@code AnimationRuntime.cpp:1870–2330})
     * with the mesh-space flags, the layer the only target. Each joint is blended as in local space, then its rotation
     * (and scale) replaced by the blend of where base and layer point it in the model, taken back into its parent's
     * blended frame. Root space starts both chains from the root bone instead of the model, so a turned root does not
     * turn what the layer holds.
     */
    private void blendInMeshSpace(State s, LocalPose out, LocalPose layer, float[] weights) {
        int[] parents = s.parents;
        float[] q = s.q;
        for (int j = 0, n = out.size(); j < n; j++) {
            int p = parents[j];
            int j4 = j * 4;
            int j3 = j * 3;
            if (meshSpaceRotation) {
                if (p >= 0) {
                    mulInto(s.srcR, p * 4, out.rx(j), out.ry(j), out.rz(j), out.rw(j), s.srcR, j4);
                    mulInto(s.tgtR, p * 4, layer.rx(j), layer.ry(j), layer.rz(j), layer.rw(j), s.tgtR, j4);
                } else if (rootSpaceRotation) {
                    setQuat(s.srcR, j4, 0f, 0f, 0f, 1f);
                    setQuat(s.tgtR, j4, 0f, 0f, 0f, 1f);
                } else {
                    setQuat(s.srcR, j4, out.rx(j), out.ry(j), out.rz(j), out.rw(j));
                    setQuat(s.tgtR, j4, layer.rx(j), layer.ry(j), layer.rz(j), layer.rw(j));
                }
            }
            if (meshSpaceScale) {
                float psx = p >= 0 ? s.srcS[p * 3] : 1f;
                float psy = p >= 0 ? s.srcS[p * 3 + 1] : 1f;
                float psz = p >= 0 ? s.srcS[p * 3 + 2] : 1f;
                float ptx = p >= 0 ? s.tgtS[p * 3] : 1f;
                float pty = p >= 0 ? s.tgtS[p * 3 + 1] : 1f;
                float ptz = p >= 0 ? s.tgtS[p * 3 + 2] : 1f;
                s.srcS[j3] = psx * out.sx(j);
                s.srcS[j3 + 1] = psy * out.sy(j);
                s.srcS[j3 + 2] = psz * out.sz(j);
                s.tgtS[j3] = ptx * layer.sx(j);
                s.tgtS[j3 + 1] = pty * layer.sy(j);
                s.tgtS[j3 + 2] = ptz * layer.sz(j);
            }

            float w = clampAlpha(weights[j]);
            if (w <= WEIGHT_THRESH) {
                if (meshSpaceRotation) {
                    System.arraycopy(s.srcR, j4, s.blendR, j4, 4);
                }
                if (meshSpaceScale) {
                    System.arraycopy(s.srcS, j3, s.blendS, j3, 3);
                }
            } else if (w >= 1f - WEIGHT_THRESH) {
                out.copyJoint(j, layer);
                if (meshSpaceRotation) {
                    System.arraycopy(s.tgtR, j4, s.blendR, j4, 4);
                }
                if (meshSpaceScale) {
                    System.arraycopy(s.tgtS, j3, s.blendS, j3, 3);
                }
            } else {
                out.blendJoint(j, layer, w);
                if (meshSpaceRotation) {
                    fastLerpNormalized(s.srcR, s.tgtR, j4, w, s.blendR);
                }
                if (meshSpaceScale) {
                    for (int k = 0; k < 3; k++) {
                        s.blendS[j3 + k] = s.srcS[j3 + k] + (s.tgtS[j3 + k] - s.srcS[j3 + k]) * w;
                    }
                }
            }

            if (p < 0) {
                continue;
            }
            if (meshSpaceRotation) {
                // parent⁻¹ × own, normalized: local → mesh → local drifts over a long chain
                int p4 = p * 4;
                q[0] = -s.blendR[p4];
                q[1] = -s.blendR[p4 + 1];
                q[2] = -s.blendR[p4 + 2];
                q[3] = s.blendR[p4 + 3];
                mulInto(q, 0, s.blendR[j4], s.blendR[j4 + 1], s.blendR[j4 + 2], s.blendR[j4 + 3], q, 0);
                float len = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
                if (len > 1e-8f) {
                    out.setRotation(j, q[0] / len, q[1] / len, q[2] / len, q[3] / len);
                } else {
                    out.setRotation(j, 0f, 0f, 0f, 1f);
                }
            }
            if (meshSpaceScale) {
                int p3 = p * 3;
                out.setScale(
                        j,
                        safeReciprocal(s.blendS[p3]) * s.blendS[j3],
                        safeReciprocal(s.blendS[p3 + 1]) * s.blendS[j3 + 1],
                        safeReciprocal(s.blendS[p3 + 2]) * s.blendS[j3 + 2]);
            }
        }
    }

    /** {@code out[o..o+3] = a[a0..a0+3] × (bx, by, bz, bw)}; {@code out} may be {@code a}. */
    private static void mulInto(float[] a, int a0, float bx, float by, float bz, float bw, float[] out, int o) {
        float ax = a[a0], ay = a[a0 + 1], az = a[a0 + 2], aw = a[a0 + 3];
        out[o] = aw * bx + ax * bw + ay * bz - az * by;
        out[o + 1] = aw * by - ax * bz + ay * bw + az * bx;
        out[o + 2] = aw * bz + ax * by - ay * bx + az * bw;
        out[o + 3] = aw * bw - ax * bx - ay * by - az * bz;
    }

    private static void setQuat(float[] q, int at, float x, float y, float z, float w) {
        q[at] = x;
        q[at + 1] = y;
        q[at + 2] = z;
        q[at + 3] = w;
    }

    /** Unreal's {@code FQuat::FastLerp} then {@code Normalize}: the source flipped, not the target, for the short way. */
    private static void fastLerpNormalized(float[] a, float[] b, int at, float alpha, float[] out) {
        float dot = a[at] * b[at] + a[at + 1] * b[at + 1] + a[at + 2] * b[at + 2] + a[at + 3] * b[at + 3];
        float bias = dot >= 0f ? 1f : -1f;
        float x = b[at] * alpha + a[at] * bias * (1f - alpha);
        float y = b[at + 1] * alpha + a[at + 1] * bias * (1f - alpha);
        float z = b[at + 2] * alpha + a[at + 2] * bias * (1f - alpha);
        float w = b[at + 3] * alpha + a[at + 3] * bias * (1f - alpha);
        float len2 = x * x + y * y + z * z + w * w;
        // FQuat::Normalize: the identity when the length is about 0
        if (len2 >= 1e-8f) {
            float inv = 1f / (float) Math.sqrt(len2);
            setQuat(out, at, x * inv, y * inv, z * inv, w * inv);
        } else {
            setQuat(out, at, 0f, 0f, 0f, 1f);
        }
    }

    /** Unreal's {@code FTransform::GetSafeScaleReciprocal} per component, at {@code UE_SMALL_NUMBER}. */
    private static float safeReciprocal(float v) {
        return Math.abs(v) <= 1e-8f ? 0f : 1f / v;
    }
}
