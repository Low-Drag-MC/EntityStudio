package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CopyPoseFromMeshNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Copy Pose From Mesh (doc 76 §10.5). The source is {@code root → spine → arm} with the spine at x = 2 and the arm one
 * up from it, turned 90° about z: the arm stands at (2, 1, 0) in the source's rig.
 */
class CopyPoseFromMeshNodeTest {

    private static final float EPS = 1e-4f;
    private static final Quaternionf TURNED = new Quaternionf().rotationZ((float) Math.toRadians(90));
    private static final VarType POSE_SOURCE = VarType.reference("test:pose_source", "Pose Source", Object.class, 0);

    /** Another rig, as a component hands one to the node. */
    private record Source(Skeleton poseSkeleton, ModelPose modelPose, @Nullable AnimGraphInstance curveGraph)
            implements CopyablePose {}

    private static Source source(@Nullable AnimGraphInstance curves) {
        Skeleton skeleton = skeleton3();
        LocalPose local = new LocalPose(3);
        local.setTranslation(1, 2f, 0f, 0f);
        local.setTranslation(2, 0f, 1f, 0f);
        local.setRotation(2, TURNED.x, TURNED.y, TURNED.z, TURNED.w);
        ModelPose model = new ModelPose(3);
        model.computeFrom(skeleton, local);
        return new Source(skeleton, model, curves);
    }

    /** The body's three joints and a tip one along x from the arm. */
    private static Skeleton blade() {
        LocalPose bind = new LocalPose(4);
        bind.setTranslation(3, 1f, 0f, 0f);
        return new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1), new Joint("tip", 2)},
                bind);
    }

    /** The arm straight under the root: a hierarchy the source's does not match. */
    private static Skeleton flat() {
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("arm", 0)}, new LocalPose(2));
    }

    /** {@code CopyPoseFromMesh → Output}. */
    private static AnimGraphInstance copying(Skeleton skeleton, Map<String, Object> options) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode copy = g.add(NodeTypeIds.COPY_POSE_FROM_MESH, options);
        g.wire(copy, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton, resolver()).newInstance();
    }

    private static CopyPoseFromMeshNode node(AnimGraphInstance instance) {
        return instance.nodesOf(CopyPoseFromMeshNode.class).get(0);
    }

    private static LocalPose run(AnimGraphInstance instance, @Nullable CopyablePose source, boolean live) {
        node(instance).preUpdate(instance, source, live);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(instance.binding().skeleton().jointCount());
        instance.evaluate(pose);
        return pose;
    }

    private static Vector3f modelOf(Skeleton skeleton, LocalPose pose, int joint) {
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, pose);
        return model.matrix(joint).getTranslation(new Vector3f());
    }

    private static void assertNear(Vector3f expected, Vector3f actual, String what) {
        assertEquals(0f, expected.distance(actual), EPS, what + ": expected " + expected + ", was " + actual);
    }

    @Test
    void eachBoneOfTheSameNameIsCopiedAndTheRestKeepTheirReferencePose() {
        Skeleton blade = blade();
        LocalPose pose = run(copying(blade, Map.of()), source(null), true);

        assertNear(new Vector3f(2f, 0f, 0f), modelOf(blade, pose, 1), "the spine");
        assertNear(new Vector3f(2f, 1f, 0f), modelOf(blade, pose, 2), "the arm");
        assertNear(new Vector3f(2f, 2f, 0f), modelOf(blade, pose, 3), "the tip, at rest under the turned arm");
    }

    @Test
    void withNoSourceItIsTheReferencePose() {
        Skeleton blade = blade();
        LocalPose pose = run(copying(blade, Map.of()), null, true);

        assertNear(new Vector3f(), modelOf(blade, pose, 2), "the arm");
        assertNear(new Vector3f(1f, 0f, 0f), modelOf(blade, pose, 3), "the tip");
    }

    @Test
    void aRootBoneToCopyLimitsItToThatBoneAndBelow() {
        Skeleton blade = blade();
        LocalPose pose = run(copying(blade, opts("rootBoneToCopy", "arm")), source(null), true);

        assertNear(new Vector3f(), modelOf(blade, pose, 1), "the spine is not copied");
        assertNear(new Vector3f(0f, 1f, 0f), modelOf(blade, pose, 2), "the arm, under its parent as in the source");
        assertNear(new Vector3f(0f, 2f, 0f), modelOf(blade, pose, 3), "the tip under it");
    }

    /** UE's two modes: under its parent there, by default; where it stands there, with Use Mesh Pose. */
    @Test
    void useMeshPosePutsABoneWhereItStandsInTheSourceRig() {
        Skeleton flat = flat();
        LocalPose local = run(copying(flat, Map.of()), source(null), true);
        assertNear(new Vector3f(0f, 1f, 0f), modelOf(flat, local, 1), "under its parent, as it is under the spine");

        LocalPose mesh = run(copying(flat, opts("useMeshPose", true)), source(null), true);
        assertNear(new Vector3f(2f, 1f, 0f), modelOf(flat, mesh, 1), "where it stands in the source");
    }

    /** A source not posed before this graph runs is read as the game thread copied it, not as it is now. */
    @Test
    void aSourceNotReadLiveIsReadAsItWasCopied() {
        Skeleton blade = blade();
        AnimGraphInstance instance = copying(blade, Map.of());
        Source source = source(null);
        node(instance).preUpdate(instance, source, false);
        source.modelPose().matrix(1).translation(9f, 0f, 0f);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(4);
        instance.evaluate(pose);

        assertNear(new Vector3f(2f, 0f, 0f), modelOf(blade, pose, 1), "the spine as copied");
    }

    @Test
    void copyCurvesTakesTheSourcesCurves() {
        Clip curved = new Clip(
                "curved",
                1f,
                true,
                new Track[0],
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve("Smile", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0.75f, 0.75f})
                },
                null);
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "curved"));
        g.wire(seq, "pose", out, "result");
        AnimGraphInstance body = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(curved))
                .newInstance();
        body.update(0.1f);

        AnimGraphInstance live = copying(blade(), opts("copyCurves", true));
        run(live, source(body), true);
        assertEquals(0.75f, live.curveValue("Smile"), EPS, "read off the source");

        AnimGraphInstance copied = copying(blade(), opts("copyCurves", true));
        run(copied, source(body), false);
        assertEquals(0.75f, copied.curveValue("Smile"), EPS, "from the copy");

        AnimGraphInstance not = copying(blade(), Map.of());
        run(not, source(body), true);
        assertEquals(0f, not.curveValue("Smile"), EPS, "not asked for");
    }

    /** The Source pin reads a reference variable: what it holds when that is a rig, nothing otherwise. */
    @Test
    void theSourcePinReadsItsVariable() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode copy = g.add(NodeTypeIds.COPY_POSE_FROM_MESH);
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "Body"));
        g.wire(get, "out", copy, "source");
        g.wire(copy, "pose", out, "result");
        g.varRef("Body", POSE_SOURCE);
        AnimGraphInstance instance =
                AnimGraphBinding.bind(compileOk(g.build()), blade(), resolver()).newInstance();
        CopyPoseFromMeshNode node = node(instance);

        assertNull(node.pinnedSource(instance), "nothing held");
        Source source = source(null);
        instance.setRef(instance.refIndex("Body"), source);
        assertSame(source, node.pinnedSource(instance));
        instance.setRef(instance.refIndex("Body"), "not a rig");
        assertNull(node.pinnedSource(instance));
    }
}
