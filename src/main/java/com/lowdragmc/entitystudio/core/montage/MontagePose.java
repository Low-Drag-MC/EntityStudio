package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RootMotionSupport;
import com.lowdragmc.entitystudio.core.clip.AdditiveSampler;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The pose a player's montages make over the bind pose — no graph, no slot node.
 *
 * <p>What a server evaluates when its component wants bones while a montage plays
 * ({@code ServerPoseEvaluation.WHILE_MONTAGE_PLAYING}, doc 24 §4.6): Unreal's
 * {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}. A graph would also blend in whatever
 * the character was doing underneath; without one the montage is laid straight over the bind pose.
 * That differs from the client's picture exactly where the slot weight is below one — the blend in
 * and the blend out — and matches it in between, which is where the hit windows are.
 *
 * <p>Every slot track of every playing montage contributes, in play order, each montage weighted by
 * its own blend weight ({@link MontageEvalState#weight()}) the way the slot node weights it — or
 * bone by bone, when a montage's blend names a per-bone table ({@link MontageBoneBlend}, doc
 * 24 §4.15); that path is taken only while such a blend is running, and for the same reason the bind
 * pose stands in for the graph's at all: this is the pose a hit is judged against. A montage with
 * two slot tracks lays the second track's clip over the first's on the same scratch pose: slots are
 * disjoint sets of bones in practice, and without a graph there is no mask to say otherwise. The
 * segment under the playhead and the clip time inside it are found the way the slot node finds them,
 * through the same {@link #sampleTime}.
 */
public final class MontagePose {

    private MontagePose() {}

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
        /** Made on the first blend that names a table; the slot node keeps the same thing. */
        @Nullable
        private MontageBoneBlend.Scratch perJoint;

        Bound bind(Clip clip, Skeleton skeleton, @Nullable Clip baseClip) {
            Bound b = bound.get(clip);
            if (b == null) {
                if (bound.size() >= MAX_BOUND_CLIPS) {
                    bound.clear();
                }
                ClipBinding clipBinding = ClipBinding.bind(clip, skeleton);
                AdditiveSampler additive = AdditiveSampler.of(clip, clipBinding, skeleton, baseClip);
                if (additive != null && !additive.issue().isEmpty()) {
                    WarnOnce.warn("montage-additive:" + clip.name(), "{}", additive.issue());
                }
                b = new Bound(clipBinding, new SampleCursors(clip), additive);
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
            perJoint = null;
        }

        private MontageBoneBlend.Scratch perJoint(int joints) {
            perJoint = MontageBoneBlend.scratchFor(perJoint, joints);
            return perJoint;
        }
    }

    /** @param additive null unless the clip is additive — then this is how it becomes a delta */
    private record Bound(ClipBinding binding, SampleCursors cursors, @Nullable AdditiveSampler additive) {}

    /**
     * Lays the player's montages over the bind pose.
     *
     * @param mode which root motion is being taken as movement rather than left in the pose: a
     *             first-track clip whose travel the owner is moved by must not show that travel in
     *             the pose as well, or a bone would be twice as far from the body as it is drawn
     * @return whether any montage contributed; false leaves {@code out} at the bind pose
     */
    public static boolean evaluate(
            MontagePlayer montages, Skeleton skeleton, RootMotionMode mode, LocalPose out, Cache cache) {
        // UpdateMontageEvaluationData: with no graph there is nobody else to take the snapshot the
        // eval states are read from
        montages.snapshotForEvaluation();
        return evaluateSnapshot(montages, skeleton, mode, out, cache);
    }

    /**
     * The same, from the snapshot the player's owner already took this frame: for a second reader of someone else's
     * montages (a follower taking the tracks its leader's montage has for its own bones), which may run on a worker
     * and must not move what the owner's graph reads.
     */
    public static boolean evaluateSnapshot(
            MontagePlayer montages, Skeleton skeleton, RootMotionMode mode, LocalPose out, Cache cache) {
        skeleton.copyBindPoseTo(out);
        // The bind pose stands in for the graph's pose, with the weight the slot node gives its
        // source: one minus the montages' total. So a montage blending in moves the bones from
        // the bind pose towards its own, the way the client's move from the graph's — rather than
        // snapping to the montage's full reach on the first tick of its blend-in.
        float total = 0f;
        float nonAdditive = 0f;
        boolean perBone = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            total += state.weight();
            // additive montages do not take weight away from the pose underneath — the slot
            // node's NonAdditiveTotalWeight, and the same reason (doc 30 §3.4)
            if (!MontageAdditive.kindOfAnyTrack(state).isAdditive()) {
                nonAdditive += state.weight();
            }
            perBone |= state.weight() > AnimNode.RELEVANCY_EPS
                    && cache.profiles.profile(skeleton, state.blendProfile()) != null;
        }
        if (perBone) {
            return evaluatePerBone(montages, skeleton, mode, out, cache);
        }
        LocalPose sample = cache.scratch(skeleton.jointCount());
        // over a total of 1 every weight is divided by it, additives included — the slot node's
        // scalar path, spelled out there
        float scale = 1f / Math.max(1f, total);
        float accumulated = 1f - nonAdditive * scale;
        boolean any = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            float w = state.weight() * scale;
            if (w <= AnimNode.RELEVANCY_EPS
                    || MontageAdditive.kindOfAnyTrack(state).isAdditive()
                    || !samplePose(state, skeleton, mode, sample, cache)) {
                continue;
            }
            out.blendWith(sample, w / (accumulated + w));
            accumulated += w;
            any = true;
        }
        return accumulateAdditives(montages, skeleton, mode, out, sample, cache, null, scale) || any;
    }

    /**
     * The additive montages, added on top of whatever the blend above produced — the server's copy
     * of the slot node's second pass (doc 30 §3.4).
     *
     * @param perJoint per-joint weights when a blend profile is running, else null for the scalar one
     * @return whether any additive contributed
     */
    private static boolean accumulateAdditives(
            MontagePlayer montages,
            Skeleton skeleton,
            RootMotionMode mode,
            LocalPose out,
            LocalPose sample,
            Cache cache,
            @Nullable MontageBoneBlend.Scratch perJoint,
            float scale) {
        boolean any = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            AdditiveType kind = MontageAdditive.kindOfAnyTrack(state);
            if (state.weight() <= AnimNode.RELEVANCY_EPS
                    || !kind.isAdditive()
                    || !samplePose(state, skeleton, mode, sample, cache)) {
                continue;
            }
            if (kind.isMeshSpaceRotation()) {
                out.toMeshRotation(skeleton);
            }
            if (perJoint != null) {
                MontageBoneBlend.fill(perJoint.weights, cache.profiles.profile(skeleton, state.blendProfile()), state);
                out.accumulateAdditivePerJoint(sample, perJoint.weights);
            } else {
                out.accumulateAdditive(sample, state.weight() * scale);
            }
            if (kind.isMeshSpaceRotation()) {
                out.meshRotationToLocal(skeleton);
            }
            any = true;
        }
        return any;
    }

    /**
     * The same, with a montage's blend scaled per bone by the profile it named — the server's copy of
     * what {@code SlotNode} does (doc 24 §4.15).
     *
     * <p>Here as well as there, for the same reason the bind pose stands in for the graph's pose at
     * all: this is the pose a hit is judged against. A profile that brings the sword arm in twice as
     * fast changes where the blade is during the blend, and a server that blended the montage in
     * evenly would judge the hit off a pose the client never drew.
     */
    private static boolean evaluatePerBone(
            MontagePlayer montages, Skeleton skeleton, RootMotionMode mode, LocalPose out, Cache cache) {
        int joints = skeleton.jointCount();
        MontageBoneBlend.Scratch bone = cache.perJoint(joints);
        LocalPose sample = cache.scratch(joints);
        bone.reset();
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.weight() <= AnimNode.RELEVANCY_EPS
                    || MontageAdditive.kindOfAnyTrack(state).isAdditive()) {
                continue;
            }
            MontageBoneBlend.fill(bone.weights, cache.profiles.profile(skeleton, state.blendProfile()), state);
            MontageBoneBlend.accumulate(bone.totals, bone.weights);
        }
        // the bind pose keeps what the montages leave it, joint by joint — the same complement the
        // scalar path above takes from one minus the total
        MontageBoneBlend.seed(bone.accumulated, bone.totals, true);
        boolean any = false;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.weight() <= AnimNode.RELEVANCY_EPS
                    || MontageAdditive.kindOfAnyTrack(state).isAdditive()
                    || !samplePose(state, skeleton, mode, sample, cache)) {
                continue;
            }
            MontageBoneBlend.fill(bone.weights, cache.profiles.profile(skeleton, state.blendProfile()), state);
            MontageBoneBlend.step(bone.alphas, bone.accumulated, bone.weights);
            out.blendPerJoint(sample, bone.alphas);
            any = true;
        }
        return accumulateAdditives(montages, skeleton, mode, out, sample, cache, bone, 1f) || any;
    }

    /** One montage's pose at its playhead: every slot track's clip, over the bind pose. */
    private static boolean samplePose(
            MontageEvalState state, Skeleton skeleton, RootMotionMode mode, LocalPose dest, Cache cache) {
        return sampleAt(state.instance(), state.position(), skeleton, mode, dest, cache);
    }

    /**
     * One montage's pose at any position, not just the one it is playing at — the arithmetic of
     * {@link #samplePose}, with the caller saying when.
     *
     * <p>Public because an editor needs to ask "what did the body look like at that moment" about a
     * moment that has passed: an effect notify that is not attached to anything is placed once, from
     * the pose at the instant it fired, and a scrub replays it long after the playhead has moved on.
     * Asking the live pose there puts the effect wherever the playhead happens to be, so dragging the
     * timeline drags the effect with it.
     *
     * <p>Reads {@code instance} and writes nothing to it: the playhead, the blend, the section links
     * and the notify state are left as they were. That is why this exists rather than "move the
     * montage, look, move it back" — which, for anything watching, is indistinguishable from playing.
     */
    public static boolean sampleAt(
            MontageInstance instance, float at, Skeleton skeleton, RootMotionMode mode, LocalPose dest, Cache cache) {
        skeleton.copyBindPoseTo(dest);
        Montage montage = instance.montage();
        boolean any = false;
        for (int slotIndex = 0; slotIndex < montage.slotTrackCount(); slotIndex++) {
            MontageSlotTrack track = montage.slotTrack(slotIndex);
            float position = Math.max(0f, Math.min(at, track.length()));
            int segmentIndex = track.segmentIndexAt(position);
            if (segmentIndex < 0) {
                continue;
            }
            Clip clip = instance.clip(slotIndex, segmentIndex);
            if (clip == null) {
                continue;
            }
            MontageSegment segment = track.segments().get(segmentIndex);
            float time = sampleTime(clip, segment.animPositionAt(position));
            Bound bound = cache.bind(clip, skeleton, instance.baseClip(slotIndex, segmentIndex));
            // the same rule as the slot node's: travel stays in the pose unless the first track is
            // actually moving the owner with it
            RootMotionTrack motion = clip.rootMotion();
            boolean taken =
                    slotIndex == 0 && clip.enableRootMotion() && mode != RootMotionMode.NO_ROOT_MOTION_EXTRACTION;
            if (bound.additive() != null) {
                // an additive segment contributes a delta, its travel by the same rule
                bound.additive().sample(time, dest, bound.cursors(), !taken);
                any = true;
                continue;
            }
            clip.sample(time, bound.binding(), dest, bound.cursors());
            if (motion != null && clip.forceRootLock()) {
                bound.binding().lockRoot(dest, motion);
            } else if (motion != null && !taken) {
                RootMotionSupport.applyToPose(
                        bound.binding(),
                        dest,
                        RootMotionSupport.travelInPose(motion, time, cache.travel),
                        motion.turnAt(time));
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
