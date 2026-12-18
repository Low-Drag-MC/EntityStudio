package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * What {@link InertializationNode} and {@link DeadBlendingNode} share: the queue of requests, the two-pose history
 * every evaluation records, the time accumulated between evaluations, and the filters. Unreal keeps the same pieces on
 * each of its two nodes separately ({@code FInertializationSparsePose}, {@code RequestQueue}, {@code DeltaTime}).
 *
 * <p>Curves are the instance's whole table, read and written while the pose is evaluated
 * ({@link AnimGraphInstance#workCurve}): curves here are summed per instance while the graph updates rather than
 * carried on the pose, and a linked layer's arrive only when its frame closes, so evaluation is the one time the node
 * sees all of them (design doc 92 §3.11).
 *
 * <p>A node that missed an update of its graph (it was not relevant for a while) drops its history and the requests
 * that came while it was away: blending from a pose of seconds ago is worse than a cut. Unreal's own
 * {@code bResetOnBecomingRelevant} goes further and also stops a blend in progress.
 */
abstract class InertialBlendNode extends AnimNode implements InertializationRequester {

    static final int INACTIVE = 0;
    static final int ACTIVE = 2;

    protected final AnimNode source;
    /** The profile used when a request carries none, a slot of the graph; −1 for none. */
    protected final int defaultProfileSlot;

    private final String[] filteredBones;
    private final String[] filteredCurves;
    protected final boolean resetOnBecomingRelevant;

    protected InertialBlendNode(
            AnimNode source,
            int defaultProfileSlot,
            List<String> filteredBones,
            List<String> filteredCurves,
            boolean resetOnBecomingRelevant,
            int stateSlot) {
        super(stateSlot);
        this.source = source;
        this.defaultProfileSlot = defaultProfileSlot;
        this.filteredBones = filteredBones.toArray(new String[0]);
        this.filteredCurves = filteredCurves.toArray(new String[0]);
        this.resetOnBecomingRelevant = resetOnBecomingRelevant;
    }

    /** Per instance: the history, the queue, and whatever the subclass keeps about the blend in progress. */
    abstract static class History {
        LocalPose prev;
        LocalPose curr;
        float[] prevCurves = new float[0];
        float[] currCurves = new float[0];
        /** Whether anything played the curve in that evaluation, so a 0 that is a value tells from one that is not. */
        boolean[] prevCurvePlayed = new boolean[0];

        boolean[] currCurvePlayed = new boolean[0];
        int prevCurveCount;
        int currCurveCount;
        boolean hasPrev;
        boolean hasCurr;
        /** Unreal's snapshot {@code DeltaTime}: the time between the evaluation that recorded it and the one before. */
        float currDt;

        float deltaTime;
        boolean everUpdated;
        int lastUpdateFrame;

        final List<InertializationRequest> queue = new ArrayList<>(4);
        int[] arrivals = new int[4];

        int phase = INACTIVE;
        float[] durationPerBone;
        final boolean[] boneFiltered;
        int[] filteredCurveIndices = new int[0];
        int filteredCurvesFor = -1;

        History(int joints, boolean[] boneFiltered) {
            prev = new LocalPose(joints);
            curr = new LocalPose(joints);
            durationPerBone = new float[joints];
            this.boneFiltered = boneFiltered;
        }

        void clearHistory() {
            hasPrev = false;
            hasCurr = false;
            prevCurveCount = 0;
            currCurveCount = 0;
        }
    }

    abstract History newHistory(int joints, boolean[] boneFiltered);

    /** Unreal's {@code Deactivate}. */
    abstract void deactivate(History s);

    @Override
    protected final Object createState(AnimGraphBinding binding) {
        Skeleton skeleton = binding.skeleton();
        boolean[] filtered = new boolean[skeleton.jointCount()];
        for (String bone : filteredBones) {
            int index = skeleton.indexOf(bone);
            if (index >= 0) {
                filtered[index] = true;
            }
        }
        return newHistory(skeleton.jointCount(), filtered);
    }

    final History history(AnimGraphInstance instance) {
        return (History) instance.nodeState(stateSlot);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    /** Unreal's {@code Initialize_AnyThread}: no history, no queue, no blend. */
    @Override
    protected void reset(AnimGraphInstance instance) {
        History s = history(instance);
        s.clearHistory();
        s.queue.clear();
        s.deltaTime = 0f;
        deactivate(s);
    }

    /** Unreal's {@code RequestInertialization}: a negative duration is ignored, a repeat counted once. */
    @Override
    public void requestInertialization(AnimGraphInstance instance, InertializationRequest request) {
        if (request.duration() < 0f || stateSlot < 0 || !(instance.nodeState(stateSlot) instanceof History s)) {
            return;
        }
        for (InertializationRequest queued : s.queue) {
            if (queued.sameAs(request)) {
                return;
            }
        }
        int n = s.queue.size();
        if (n == s.arrivals.length) {
            s.arrivals = Arrays.copyOf(s.arrivals, n * 2);
        }
        s.arrivals[n] = instance.frame();
        s.queue.add(request);
    }

    /** How many requests wait for the next evaluation — for the tests and the debugger. */
    public int pendingRequests(AnimGraphInstance instance) {
        return history(instance).queue.size();
    }

    /** Whether a blend is under way. */
    public boolean isBlending(AnimGraphInstance instance) {
        return history(instance).phase != INACTIVE;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        History s = history(instance);
        int frame = instance.frame();
        if (s.everUpdated && s.lastUpdateFrame != frame - 1) {
            // it missed at least one update: what it remembers is from before, and so is what was asked of it then
            dropRequestsBefore(s, frame);
            s.clearHistory();
            s.deltaTime = 0f;
            if (resetOnBecomingRelevant) {
                deactivate(s);
            }
        }
        s.everUpdated = true;
        s.lastUpdateFrame = frame;
        source.update(instance, weight, dt);
        // Unreal's DeltaTime: everything since the last evaluation, so several updates per evaluation add up
        s.deltaTime += dt;
    }

    private static void dropRequestsBefore(History s, int frame) {
        int kept = 0;
        for (int i = 0; i < s.queue.size(); i++) {
            if (s.arrivals[i] >= frame) {
                s.queue.set(kept, s.queue.get(i));
                s.arrivals[kept++] = s.arrivals[i];
            }
        }
        while (s.queue.size() > kept) {
            s.queue.removeLast();
        }
    }

    /**
     * One request's durations per joint at {@code duration}: its own profile, else this node's default, else the same
     * for every joint — Unreal's {@code FillSkeletonBoneDurationsArray} lambda.
     */
    final void fillDurations(AnimGraphInstance instance, InertializationRequest request, float duration, float[] out) {
        if (request.hasProfile()) {
            request.fillDurations(duration, out);
        } else {
            fillDefaultDurations(instance, duration, out);
        }
    }

    final void fillDefaultDurations(AnimGraphInstance instance, float duration, float[] out) {
        if (defaultProfileSlot >= 0) {
            InertializationRequest.fillDurations(
                    duration,
                    instance.binding().profileWeights(defaultProfileSlot),
                    instance.binding().profileMode(defaultProfileSlot),
                    out);
        } else {
            Arrays.fill(out, duration);
        }
    }

    static float max(float[] values) {
        float max = Float.NEGATIVE_INFINITY;
        for (float v : values) {
            max = Math.max(max, v);
        }
        return max;
    }

    /** Whether curve {@code index} of the instance's table is one of the filtered ones; resolved per table size. */
    final boolean curveFiltered(AnimGraphInstance instance, History s, int index) {
        if (filteredCurves.length == 0) {
            return false;
        }
        if (s.filteredCurvesFor != instance.curveCount()) {
            s.filteredCurvesFor = instance.curveCount();
            s.filteredCurveIndices = new int[filteredCurves.length];
            for (int i = 0; i < filteredCurves.length; i++) {
                s.filteredCurveIndices[i] = instance.curveIndex(filteredCurves[i]);
            }
        }
        for (int filtered : s.filteredCurveIndices) {
            if (filtered == index) {
                return true;
            }
        }
        return false;
    }

    /**
     * Unreal's snapshot at the end of {@code Evaluate_AnyThread}: the older one is dropped, this output becomes the
     * newer, with the time that passed since the last.
     */
    final void record(AnimGraphInstance instance, History s, LocalPose out) {
        if (s.hasCurr) {
            LocalPose pose = s.prev;
            s.prev = s.curr;
            s.curr = pose;
            float[] curves = s.prevCurves;
            s.prevCurves = s.currCurves;
            s.currCurves = curves;
            boolean[] played = s.prevCurvePlayed;
            s.prevCurvePlayed = s.currCurvePlayed;
            s.currCurvePlayed = played;
            s.prevCurveCount = s.currCurveCount;
            s.hasPrev = true;
        }
        s.curr.copyFrom(out);
        int count = instance.curveCount();
        if (s.currCurves.length < count) {
            int size = Math.max(count, s.currCurves.length * 2);
            s.currCurves = new float[size];
            s.currCurvePlayed = new boolean[size];
        }
        for (int i = 0; i < count; i++) {
            s.currCurves[i] = instance.curveValue(i);
            s.currCurvePlayed[i] = instance.curveShares(i) > 0;
        }
        s.currCurveCount = count;
        s.hasCurr = true;
        s.currDt = s.deltaTime;
        s.deltaTime = 0f;
    }

    static float curveOf(float[] curves, int count, int index) {
        return index < count ? curves[index] : 0f;
    }
}
