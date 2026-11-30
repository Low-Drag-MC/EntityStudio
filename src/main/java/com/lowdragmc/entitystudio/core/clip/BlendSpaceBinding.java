package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * A {@link BlendSpace} resolved against a concrete skeleton: every sample's clip looked up and
 * bound, plus the triangulation. Built once at bind time — the blend space is a shared asset, so it
 * is resolved by name like a clip rather than baked into the compiled graph, and editing the asset
 * reaches every blueprint that references it without re-saving them.
 *
 * <p>Samples whose clip is missing keep a null slot: they take part in the layout (so the remaining
 * samples still blend across the right ranges) but contribute no pose, and the miss is reported as
 * a diagnostic instead of throwing.
 */
public final class BlendSpaceBinding {
    private final BlendSpace space;
    private final BlendSpaceTriangulation triangulation;
    private final Clip[] clips;
    private final ClipBinding[] bindings;
    /** Per sample: how an additive clip is measured into a delta, or null for an ordinary clip. */
    private final AdditiveSampler[] additives;

    private final List<String> diagnostics;

    private BlendSpaceBinding(
            BlendSpace space,
            BlendSpaceTriangulation triangulation,
            Clip[] clips,
            ClipBinding[] bindings,
            AdditiveSampler[] additives,
            List<String> diagnostics) {
        this.space = space;
        this.triangulation = triangulation;
        this.clips = clips;
        this.bindings = bindings;
        this.additives = additives;
        this.diagnostics = List.copyOf(diagnostics);
    }

    /**
     * @param clipLookup asset name → clip. A plain function rather than {@code ClipResolver},
     *                   which lives in {@code core.animgraph} — the clip layer must not depend on
     *                   the graph layer that sits above it.
     */
    public static BlendSpaceBinding bind(BlendSpace space, Skeleton skeleton, Function<String, Clip> clipLookup) {
        return bind(space, skeleton, clipLookup, SkeletonResolver.NONE);
    }

    public static BlendSpaceBinding bind(
            BlendSpace space,
            Skeleton skeleton,
            Function<String, Clip> clipLookup,
            @Nullable SkeletonResolver skeletons) {
        int n = space.sampleCount();
        Clip[] clips = new Clip[n];
        ClipBinding[] bindings = new ClipBinding[n];
        AdditiveSampler[] additives = new AdditiveSampler[n];
        List<String> diagnostics = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String clipName = space.sample(i).clipName();
            Clip clip = clipName == null || clipName.isEmpty() ? null : clipLookup.apply(clipName);
            if (clip == null) {
                diagnostics.add("blend space '" + space.name() + "': clip not found: " + clipName);
                continue;
            }
            clips[i] = clip;
            bindings[i] = ClipBinding.bind(clip, skeleton, skeletons);
            for (String joint : bindings[i].unresolvedJoints()) {
                diagnostics.add(
                        "blend space '" + space.name() + "' clip " + clipName + ": joint not in skeleton: " + joint);
            }
            // an additive sample is played as its delta from its base pose, as a sequence player plays one; sampled as
            // it is, an aim offset added the whole pose on top of the base and bent the body twice over
            if (clip.additive().isAdditive()) {
                String baseRef = clip.additive().baseClipRef();
                Clip base = baseRef.isEmpty() ? null : clipLookup.apply(baseRef);
                additives[i] = AdditiveSampler.of(clip, bindings[i], skeleton, base);
                if (additives[i] != null && !additives[i].issue().isEmpty()) {
                    diagnostics.add("blend space '" + space.name() + "': " + additives[i].issue());
                }
            }
        }
        return new BlendSpaceBinding(space, BlendSpaceTriangulation.of(space), clips, bindings, additives, diagnostics);
    }

    public BlendSpace space() {
        return space;
    }

    public int sampleCount() {
        return clips.length;
    }

    /** @return the sample's clip, or null when it did not resolve. */
    public Clip clip(int sample) {
        return clips[sample];
    }

    public ClipBinding clipBinding(int sample) {
        return bindings[sample];
    }

    /** @return how the sample's additive clip is turned into a delta, or null when the clip is not additive. */
    @Nullable
    public AdditiveSampler additive(int sample) {
        return additives[sample];
    }

    public List<String> diagnostics() {
        return diagnostics;
    }

    /** Weights for an input point, in axis units, written into {@code out}. */
    public void solve(float x, float y, float[] out) {
        triangulation.solve(x, y, out);
    }

    /**
     * The blended duration at the given weights — {@code Σ(sample duration × weight)}.
     *
     * <p>What stops a walk↔run blend from sliding: every sample plays at the same normalized phase,
     * and the phase advances at a rate set by the blended duration, so the two cycles stay
     * foot-locked to each other instead of each running at its own speed (design doc 06 §5.7).
     *
     * @return the duration, or 0 when nothing resolved (caller freezes rather than dividing by it)
     */
    public float blendedDuration(float[] weights) {
        float duration = 0f;
        float total = 0f;
        for (int i = 0; i < clips.length; i++) {
            if (clips[i] != null && weights[i] > 0f) {
                duration += clips[i].duration() * weights[i];
                total += weights[i];
            }
        }
        // renormalize over the samples that actually resolved, or a missing clip would drag the
        // blended duration towards zero and speed everything up
        return total > 1e-6f ? duration / total : 0f;
    }
}
