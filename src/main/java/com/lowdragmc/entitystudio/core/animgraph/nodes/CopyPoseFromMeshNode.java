package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CopyablePose;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseCopy;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Copy Pose From Mesh (doc 76 §10.5): another rig's pose this frame, by joint name, as this graph's pose, to run more
 * nodes over (physics, a weapon's own bones). A joint the source does not have keeps its reference pose.
 *
 * <p>The source is the reference the Source pin's variable holds, else, with Use Attached Parent, the rig this one hangs
 * from; the component running the graph says which on the game thread ({@link #preUpdate}). A source posed before this
 * graph runs (a tree this one is attached to) is read as it is; any other is read as it was, copied there.
 *
 * @implNote Unreal's {@code FAnimNode_CopyPoseFromMesh}, without Copy Custom Attributes (there are none here). Unreal's
 *     "a source under a leader pose copies the leader" needs nothing: a Follow Pose holds the pose it follows.
 */
public final class CopyPoseFromMeshNode extends AnimNode {

    private final int sourceLane;
    private final boolean useAttachedParent;
    private final boolean copyCurves;
    private final boolean useMeshPose;
    private final String rootBoneToCopy;

    static final class State {
        @Nullable
        CopyablePose source;

        boolean live;

        @Nullable
        Skeleton sourceSkeleton;

        @Nullable
        ModelPose copy;

        /** For each of this graph's joints, the source's joint of its name, or -1; for {@link #mappedFrom}. */
        int[] map = new int[0];

        @Nullable
        Skeleton mappedFrom;

        /** The source's curves as they were, when it is not read live. */
        String[] curveNames = new String[0];

        float[] curveValues = new float[0];
        int curveCount;

        /** Where each source curve lands in this instance, by the source's index; for {@link #curvesOf}. */
        int[] curveSlots = new int[0];

        @Nullable
        Object curvesOf;

        @Nullable
        ModelPose meshPose;

        final PoseCopy.Scratch scratch = new PoseCopy.Scratch();
    }

    public CopyPoseFromMeshNode(
            int sourceLane,
            boolean useAttachedParent,
            boolean copyCurves,
            boolean useMeshPose,
            String rootBoneToCopy,
            int stateSlot) {
        super(stateSlot);
        this.sourceLane = sourceLane;
        this.useAttachedParent = useAttachedParent;
        this.copyCurves = copyCurves;
        this.useMeshPose = useMeshPose;
        this.rootBoneToCopy = rootBoneToCopy;
    }

    public boolean useAttachedParent() {
        return useAttachedParent;
    }

    /** What the Source pin's variable holds now, if it is something to copy. */
    @Nullable
    public CopyablePose pinnedSource(AnimGraphInstance instance) {
        return sourceLane >= 0 && instance.getRef(sourceLane) instanceof CopyablePose source ? source : null;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    /**
     * Game thread, before the frame's work leaves it: what to copy this frame, and whether it is posed before this
     * graph runs. When it is not, its pose and curves are copied now, as they last were.
     */
    public void preUpdate(AnimGraphInstance instance, @Nullable CopyablePose source, boolean live) {
        State s = state(instance);
        s.source = source;
        s.live = live;
        if (source == null || live) {
            return;
        }
        Skeleton skeleton = source.poseSkeleton();
        ModelPose pose = source.modelPose();
        if (skeleton == null || pose == null || pose.size() != skeleton.jointCount()) {
            s.sourceSkeleton = null;
        } else {
            s.sourceSkeleton = skeleton;
            s.copy = PoseCopy.snapshot(pose, s.copy);
        }
        AnimGraphInstance curves = copyCurves ? source.curveGraph() : null;
        s.curveCount = 0;
        if (curves != null) {
            int count = curves.curveCount();
            if (s.curveNames.length < count) {
                s.curveNames = Arrays.copyOf(s.curveNames, count);
                s.curveValues = Arrays.copyOf(s.curveValues, count);
            }
            for (int i = 0; i < count; i++) {
                s.curveNames[i] = curves.curveName(i);
                s.curveValues[i] = curves.curveValue(i);
            }
            s.curveCount = count;
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        if (!copyCurves) {
            return;
        }
        State s = state(instance);
        CopyablePose source = s.source;
        if (source == null) {
            return;
        }
        if (s.live) {
            AnimGraphInstance curves = source.curveGraph();
            if (curves == null) {
                return;
            }
            int count = curves.curveCount();
            int[] slots = slots(instance, s, curves, count);
            for (int i = 0; i < count; i++) {
                if (slots[i] < 0) {
                    slots[i] = instance.internCurve(curves.curveName(i));
                }
                instance.accumulateCurve(slots[i], weight * curves.curveValue(i));
            }
        } else {
            for (int i = 0; i < s.curveCount; i++) {
                instance.accumulateCurve(instance.internCurve(s.curveNames[i]), weight * s.curveValues[i]);
            }
        }
    }

    /** This instance's slots for the source's curves, by the source's index: kept while the source is the same. */
    private static int[] slots(AnimGraphInstance instance, State s, AnimGraphInstance curves, int count) {
        if (s.curvesOf != curves) {
            s.curvesOf = curves;
            s.curveSlots = new int[count];
            Arrays.fill(s.curveSlots, -1);
        } else if (s.curveSlots.length < count) {
            int had = s.curveSlots.length;
            s.curveSlots = Arrays.copyOf(s.curveSlots, count);
            Arrays.fill(s.curveSlots, had, count, -1);
        }
        return s.curveSlots;
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        Skeleton mine = instance.binding().skeleton();
        mine.copyBindPoseTo(out);
        State s = state(instance);
        CopyablePose source = s.source;
        Skeleton theirs = source == null ? null : s.live ? source.poseSkeleton() : s.sourceSkeleton;
        ModelPose pose = source == null ? null : s.live ? source.modelPose() : s.copy;
        if (theirs == null || pose == null || pose.size() != theirs.jointCount()) {
            return;
        }
        if (s.mappedFrom != theirs || s.map.length != mine.jointCount()) {
            s.map = PoseCopy.byName(mine, theirs, rootBoneToCopy);
            s.mappedFrom = theirs;
        }
        int[] map = s.map;
        if (useMeshPose) {
            ModelPose model = s.meshPose == null || s.meshPose.size() != mine.jointCount()
                    ? new ModelPose(mine.jointCount())
                    : s.meshPose;
            s.meshPose = model;
            for (int i = 0; i < map.length; i++) {
                int parent = mine.joint(i).parent();
                Matrix4f parentModel = parent < 0 ? null : model.matrix(parent);
                if (map[i] >= 0) {
                    model.matrix(i).set(pose.matrix(map[i]));
                    PoseCopy.setLocal(out, i, parentModel, model.matrix(i), s.scratch);
                } else {
                    PoseCopy.compose(out, i, parentModel, model.matrix(i));
                }
            }
            return;
        }
        // each joint as the source holds it under its own parent there; one without a parent here or there, as it
        // stands in the source's rig
        for (int i = 0; i < map.length; i++) {
            int at = map[i];
            if (at < 0) {
                continue;
            }
            int sourceParent = theirs.joint(at).parent();
            boolean parented = sourceParent >= 0 && mine.joint(i).parent() >= 0;
            PoseCopy.setLocal(out, i, parented ? pose.matrix(sourceParent) : null, pose.matrix(at), s.scratch);
        }
    }
}
