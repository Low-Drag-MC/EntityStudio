package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RootMotionSupport;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * The pose a player's montages make over the bind pose — <b>no graph, no slot node</b>.
 *
 * <p>What a server evaluates when its component wants bones while a montage plays
 * ({@code ServerPoseEvaluation.WHILE_MONTAGE_PLAYING}, doc 24 §4.6): Unreal's
 * {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}. A graph would also blend in whatever
 * the character was doing underneath; without one the montage is laid straight over the bind pose.
 * That differs from the client's picture exactly where the slot weight is below one — the blend in
 * and the blend out — and matches it in between, which is where the hit windows are.
 *
 * <p>Every slot track of every playing montage contributes, in play order, each montage weighted by
 * its own blend weight ({@link MontageEvalState#weight()}) the way the slot node weights it. A
 * montage with two slot tracks lays the second track's clip over the first's on the same scratch
 * pose: slots are disjoint sets of bones in practice, and without a graph there is no mask to say
 * otherwise. The segment under the playhead and the clip time inside it are found the way the slot
 * node finds them, through the same {@link #sampleTime}.
 */
public final class MontagePose {

    private MontagePose() {
    }

    /**
     * Bindings and cursors per clip, kept by the caller for as long as the skeleton they were bound
     * to is — the slot node keeps the same per instance.
     */
    public static final class Cache {
        /**
         * The same cap, and the same clear-wholesale rule, as a Slot node's own binding map — see
         * {@code SlotNode.MAX_BOUND_CLIPS}, where why it exists is written out. Kept as a second
         * copy rather than shared because the two caches hold different things (a slot node also
         * interns curve slots) and nothing but the number is common.
         */
        private static final int MAX_BOUND_CLIPS = 16;
        private final Map<Clip, Bound> bound = new HashMap<>();
        @Nullable
        private LocalPose scratch;
        private final Vector3f travel = new Vector3f();
        /** The per-bone tables the playing montages' blends name — see {@link MontageBoneBlend}. */
        private final MontageBoneBlend.Cache profiles = new MontageBoneBlend.Cache();
        @Nullable
        private float[] weights;
        @Nullable
        private float[] totals;
        @Nullable
        private float[] accumulated;
        @Nullable
        private float[] alphas;

        Bound bind(Clip clip, Skeleton skeleton) {
            Bound b = bound.get(clip);
            if (b == null) {
                if (bound.size() >= MAX_BOUND_CLIPS) {
                    bound.clear();
                }
                b = new Bound(ClipBinding.bind(clip, skeleton), new SampleCursors(clip));
                bound.put(clip, b);
            }
            return b;
        }

        LocalPose scratch(int joints) {
            if (scratch == null || scratch.size() != joints) {
                scratch = new LocalPose(joints);
            }
            return scratch;
        }

        public void clear() {
            bound.clear();
            scratch = null;
            profiles.clear();
            weights = null;
            totals = null;
            accumulated = null;
            alphas = null;
        }

        /** The four per-joint arrays a per-bone blend needs, made on the first blend that wants them. */
        private void perJoint(int joints) {
            if (weights == null || weights.length != joints) {
                weights = new float[joints];
                totals = new float[joints];
                accumulated = new float[joints];
                alphas = new float[joints];
            }
        }
    }

    private record Bound(ClipBinding binding, SampleCursors cursors) {
    }

    /**
     * Lays the player's montages over the bind pose.
     *
     * @param mode which root motion is being taken as movement rather than left in the pose: a
     *             first-track clip whose travel the owner is moved by must not show that travel in
     *             the pose as well, or a bone would be twice as far from the body as it is drawn
     * @return whether any montage contributed; false leaves {@code out} at the bind pose
     */
    public static boolean evaluate(MontagePlayer montages, Skeleton skeleton, RootMotionMode mode,
                                   LocalPose out, Cache cache) {
        // UpdateMontageEvaluationData: with no graph there is nobody else to take the snapshot the
        // eval states are read from
        montages.snapshotForEvaluation();
        skeleton.copyBindPoseTo(out);
        LocalPose sample = cache.scratch(skeleton.jointCount());
        // The bind pose stands in for the graph's pose, with the weight the slot node gives its
        // source: one minus the montages' total. So a montage blending in moves the bones from
        // the bind pose towards its own, the way the client's move from the graph's — rather than
        // snapping to the montage's full reach on the first tick of its blend-in.
        float total = 0f;
        boolean perBone = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            total += state.weight();
            perBone |= state.weight() > AnimNode.RELEVANCY_EPS
                    && cache.profiles.profile(skeleton, state.blendProfile()) != null;
        }
        if (perBone) {
            return evaluatePerBone(montages, skeleton, mode, out, cache);
        }
        float accumulated = 1f - Math.min(1f, total);
        boolean any = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            float w = state.weight();
            if (w <= AnimNode.RELEVANCY_EPS || !samplePose(state, skeleton, mode, sample, cache)) {
                continue;
            }
            out.blendWith(sample, w / (accumulated + w));
            accumulated += w;
            any = true;
        }
        return any;
    }

    /**
     * The same, with a montage's blend scaled <b>per bone</b> by the profile it named — the server's
     * copy of what {@code SlotNode} does (doc 24 §4.15).
     *
     * <p>⚠️ Here as well as there, and for the same reason the bind pose stands in for the graph's
     * pose at all: this is the pose a <b>hit</b> is judged against. A profile that brings the sword
     * arm in twice as fast changes where the blade is during the blend, and a server that blended
     * the montage in evenly would judge the hit off a pose the client never drew.
     */
    private static boolean evaluatePerBone(MontagePlayer montages, Skeleton skeleton, RootMotionMode mode,
                                           LocalPose out, Cache cache) {
        int joints = skeleton.jointCount();
        cache.perJoint(joints);
        LocalPose sample = cache.scratch(joints);
        java.util.Arrays.fill(cache.totals, 0f);
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.weight() <= AnimNode.RELEVANCY_EPS) {
                continue;
            }
            MontageBoneBlend.fill(cache.weights, cache.profiles.profile(skeleton, state.blendProfile()), state);
            MontageBoneBlend.accumulate(cache.totals, cache.weights);
        }
        // the bind pose keeps what the montages leave it, joint by joint — the same complement the
        // scalar path above takes from one minus the total
        MontageBoneBlend.seed(cache.accumulated, cache.totals, true);
        boolean any = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.weight() <= AnimNode.RELEVANCY_EPS
                    || !samplePose(state, skeleton, mode, sample, cache)) {
                continue;
            }
            MontageBoneBlend.fill(cache.weights, cache.profiles.profile(skeleton, state.blendProfile()), state);
            MontageBoneBlend.step(cache.alphas, cache.accumulated, cache.weights);
            out.blendPerJoint(sample, cache.alphas);
            any = true;
        }
        return any;
    }

    /** One montage's pose at its playhead: every slot track's clip, over the bind pose. */
    private static boolean samplePose(MontageEvalState state, Skeleton skeleton, RootMotionMode mode,
                                      LocalPose dest, Cache cache) {
        skeleton.copyBindPoseTo(dest);
        Montage montage = state.montage();
        boolean any = false;
        for (int slotIndex = 0; slotIndex < montage.slotTrackCount(); slotIndex++) {
            MontageSlotTrack track = montage.slotTrack(slotIndex);
            float position = Math.max(0f, Math.min(state.position(), track.length()));
            int segmentIndex = track.segmentIndexAt(position);
            if (segmentIndex < 0) {
                continue;
            }
            Clip clip = state.instance().clip(slotIndex, segmentIndex);
            if (clip == null) {
                continue;
            }
            MontageSegment segment = track.segments().get(segmentIndex);
            float time = sampleTime(clip, segment.animPositionAt(position));
            Bound bound = cache.bind(clip, skeleton);
            clip.sample(time, bound.binding(), dest, bound.cursors());
            // the same rule as the slot node's: travel stays in the pose unless the first track is
            // actually moving the owner with it
            RootMotionTrack motion = clip.rootMotion();
            boolean taken = slotIndex == 0 && clip.enableRootMotion()
                    && mode != RootMotionMode.NO_ROOT_MOTION_EXTRACTION;
            if (motion != null && !taken) {
                RootMotionSupport.applyTravelToPose(bound.binding(), dest, motion.samplePosition(time, cache.travel));
            }
            any = true;
        }
        return any;
    }

    /**
     * A clip time safe to hand to {@link Clip#sample}: inside the clip, and for a looping clip
     * nudged below the end so its own wrap cannot fold the last frame back to the first.
     */
    public static float sampleTime(Clip clip, float animPosition) {
        float d = clip.duration();
        float t = Math.max(0f, Math.min(animPosition, d));
        if (clip.loop() && t >= d) {
            t = d - Math.min(1e-5f, d * 0.5f);
        }
        return t;
    }
}
