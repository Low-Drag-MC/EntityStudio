package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LayeredBlendPerBoneNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * Layered Blend Per Bone's settings from Unreal's {@code FAnimNode_LayeredBoneBlend} (design doc 92 §3.10): blending
 * rotations and scales in mesh or root space, taking root motion by the root bone, the update order, and the LOD
 * threshold. Every expected number is worked out by hand from the rig: {@code skeleton3()} is root → spine → arm, the
 * layer covers the spine and everything under it.
 */
class LayeredBlendOptionsTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float DEG = 0.05f;

    private static Track yaw(String joint, float degrees) {
        Quaternionf q = new Quaternionf().rotationY((float) Math.toRadians(degrees));
        return new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w
        });
    }

    private static Track scale(String joint, float s) {
        return new Track(
                joint, TrackPath.SCALE, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {s, s, s, s, s, s});
    }

    private static Clip clip(String name, Track... tracks) {
        return new Clip(name, 1f, true, tracks, Clip.NO_NOTIFIES, null);
    }

    private static float yawOf(LocalPose pose, int joint) {
        return (float) Math.toDegrees(2 * Math.atan2(pose.ry(joint), pose.rw(joint)));
    }

    /** {@code base / layer → Layered Blend Per Bone (one layer over {@code bone}'s branch) → Output}. */
    private static IRGraph layered(String bone, float weight, Object... settings) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        Map<String, Object> options = new LinkedHashMap<>(opts(
                "layers",
                1,
                "layer0.bones",
                new String[] {bone},
                "layer0.depths",
                new int[] {0},
                "pin.weight0",
                weight));
        options.putAll(opts(settings));
        IRNode node = g.add(NodeTypeIds.LAYERED_BLEND_PER_BONE, options);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base")), "pose", node, "base");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "layer")), "pose", node, "blend0");
        g.wire(node, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance instance(IRGraph ir, Clip... clips) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), resolver(clips))
                .newInstance();
    }

    private static LocalPose pose(IRGraph ir, Clip... clips) {
        AnimGraphInstance inst = instance(ir, clips);
        inst.update(0.1f);
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        return pose;
    }

    // ================================================================== defaults

    @Test
    void aNodeSavedWithoutTheSettingsPlaysAsItAlwaysDid() {
        IRNode[] node = new IRNode[1];
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        node[0] = g.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts("layers", 1, "layer0.bones", new String[] {"spine"}, "layer0.depths", new int[] {0}));
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base")), "pose", node[0], "base");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "layer")), "pose", node[0], "blend0");
        g.wire(node[0], "pose", out, "result");
        CompiledAnimGraph graph = compileOk(g.build());
        LayeredBlendPerBoneNode compiled =
                (LayeredBlendPerBoneNode) graph.debugNodes(node[0].id()).getFirst();
        assertTrue(compiled.settings().isDefault());
        assertFalse(compiled.settings().meshSpaceRotationBlend);
        assertTrue(compiled.settings().updateBasePoseFirst);
        assertFalse(compiled.settings().blendRootMotionBasedOnRootBone);
        assertEquals(-1, compiled.settings().lodThreshold);
    }

    // ================================================================== rotations

    /** The base's hips are turned 90°; the layer turns the spine 30° from straight hips. */
    private static final Clip[] TWISTED = {
        clip("base", yaw("root", 90f), yaw("spine", 0f), yaw("arm", 0f)),
        clip("layer", yaw("root", 0f), yaw("spine", 30f), yaw("arm", 0f))
    };

    @Test
    void inLocalSpaceTheLayersSpineTurnsWithTheBasesHips() {
        LocalPose pose = pose(layered("spine", 1f), TWISTED);
        assertEquals(30f, yawOf(pose, SPINE), DEG);
        assertEquals(90f, yawOf(pose, ROOT), DEG);
    }

    @Test
    void inMeshSpaceTheLayersSpinePointsWhereItDoesInTheLayer() {
        // the spine at 30° in the model means −60° from hips turned 90°; the arm, already there, needs nothing
        LocalPose full = pose(layered("spine", 1f, "meshSpaceRotationBlend", true), TWISTED);
        assertEquals(-60f, yawOf(full, SPINE), DEG);
        assertEquals(0f, yawOf(full, ARM), DEG);
        assertEquals(90f, yawOf(full, ROOT), DEG, "the root is not the layer's");
        // halfway between 90° and 30° in the model is 60°: −30° from the hips
        LocalPose half = pose(layered("spine", 0.5f, "meshSpaceRotationBlend", true), TWISTED);
        assertEquals(-30f, yawOf(half, SPINE), DEG);
    }

    @Test
    void rootSpaceMeasuresFromTheRootBoneSoTheLayerTurnsWithIt() {
        LocalPose pose =
                pose(layered("spine", 1f, "meshSpaceRotationBlend", true, "rootSpaceRotationBlend", true), TWISTED);
        assertEquals(30f, yawOf(pose, SPINE), DEG);
    }

    /**
     * The three spaces apart: the base turns the root 90° and the spine 40°, the layer holds the arm at 30° from a
     * straight spine, and the layer covers the arm only. Local: 30°. Mesh: 30° in the model under 130° is −100°. Root
     * space ignores the root's 90° but not the spine's 40°: −10°.
     */
    @Test
    void theThreeSpacesDisagreeBelowATurnedSpine() {
        Clip[] clips = {
            clip("base", yaw("root", 90f), yaw("spine", 40f), yaw("arm", 0f)),
            clip("layer", yaw("root", 0f), yaw("spine", 0f), yaw("arm", 30f))
        };
        assertEquals(30f, yawOf(pose(layered("arm", 1f), clips), ARM), DEG);
        assertEquals(-100f, yawOf(pose(layered("arm", 1f, "meshSpaceRotationBlend", true), clips), ARM), DEG);
        LocalPose rootSpace =
                pose(layered("arm", 1f, "meshSpaceRotationBlend", true, "rootSpaceRotationBlend", true), clips);
        assertEquals(-10f, yawOf(rootSpace, ARM), DEG);
        assertEquals(40f, yawOf(rootSpace, SPINE), DEG, "the spine is not the layer's");
    }

    @Test
    void rootSpaceAloneDoesNothingAndTheCompilerSaysSo() {
        CompileResult result = AnimGraphCompiler.compile(layered("spine", 1f, "rootSpaceRotationBlend", true));
        assertTrue(result.success());
        assertTrue(
                result.report().messages().stream().anyMatch(m -> m.toString().contains("root space")),
                () -> "" + result.report().messages());
        LocalPose pose = pose(layered("spine", 1f, "rootSpaceRotationBlend", true), TWISTED);
        assertEquals(30f, yawOf(pose, SPINE), DEG, "as in local space");
    }

    @Test
    void meshSpaceScaleKeepsTheLayersSizeUnderAScaledParent() {
        Clip base = clip("base", scale("root", 2f), scale("spine", 1f), scale("arm", 1f));
        Clip layer = clip("layer", scale("root", 1f), scale("spine", 1f), scale("arm", 1f));
        assertEquals(
                1f, pose(layered("spine", 1f), base, layer).sx(SPINE), 1e-5f, "local: twice the size in the model");
        LocalPose pose = pose(layered("spine", 1f, "meshSpaceScaleBlend", true), base, layer);
        assertEquals(0.5f, pose.sx(SPINE), 1e-5f, "1 in the model under a root of 2");
        assertEquals(1f, pose.sx(ARM), 1e-5f);
        assertEquals(2f, pose.sx(ROOT), 1e-5f);
    }

    // ================================================================== root motion

    /** A one-second loop whose root motion walks {@code distance} along +Z. */
    private static Clip walker(String name, float distance) {
        Track inPlace = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 0, 0, distance
        });
        return new Clip(name, 1f, true, new Track[] {inPlace}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /** Half a second of root motion with the base walking 1/s and the layer 3/s. */
    private static float travelled(String bone, float weight, boolean byRootBone) {
        IRGraph ir = layered(bone, weight, "blendRootMotionBasedOnRootBone", byRootBone)
                .withRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
        AnimGraphInstance inst = instance(ir, walker("base", 1f), walker("layer", 3f));
        inst.update(0f);
        inst.consumeRootMotion(new float[4]);
        inst.update(0.5f);
        float[] delta = new float[4];
        inst.consumeRootMotion(delta);
        return delta[2];
    }

    @Test
    void rootMotionIsEveryPartsAtItsWeightByDefault() {
        assertEquals(0.5f + 0.5f * 1.5f, travelled("root", 0.5f, false), 1e-4f);
        assertEquals(0.5f + 0.5f * 1.5f, travelled("spine", 0.5f, false), 1e-4f, "whatever the layer covers");
    }

    @Test
    void byTheRootBoneTheLayerCoveringItGivesItsShareAndTheOthersNone() {
        // the layer is updated at its weight 0.5 and its root motion weighed by the root's 0.5 again, as in Unreal;
        // the base keeps all of its own while the root is not wholly the layer's
        assertEquals(0.5f + 0.5f * 0.5f * 1.5f, travelled("root", 0.5f, true), 1e-4f);
        assertEquals(1.5f, travelled("root", 1f, true), 1e-4f, "the root wholly the layer's: the base gives none");
        assertEquals(0.5f, travelled("spine", 0.5f, true), 1e-4f, "a layer not covering the root gives none");
    }

    // ================================================================== update order

    private static final class Recorder implements EventGraphRunner {
        final List<String> names = new ArrayList<>();

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {}

        @Override
        public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
            names.add(fire.name());
        }
    }

    private static List<String> notifyOrder(boolean baseFirst) {
        AnimGraphInstance inst = instance(
                layered("spine", 1f, "updateBasePoseFirst", baseFirst),
                withNotifies("base", "root", 1f, true, TestNotifies.point(0.25f, "base")),
                withNotifies("layer", "spine", 1f, true, TestNotifies.point(0.25f, "layer")));
        Recorder recorder = new Recorder();
        inst.setEventGraph(recorder);
        inst.update(0.5f);
        inst.dispatchNotifies(0.5f);
        return recorder.names;
    }

    @Test
    void theBasePoseUpdatesFirstUnlessToldOtherwise() {
        assertEquals(List.of("base", "layer"), notifyOrder(true));
        assertEquals(List.of("layer", "base"), notifyOrder(false));
    }

    // ================================================================== LOD

    @Test
    void pastTheLodThresholdTheLayersStandStillAndTheBasePassesThrough() {
        Clip base = clip("base", linearXTrack("spine", -1f, -1f, 1f));
        Clip layer = clip("layer", linearXTrack("spine", 0f, 10f, 1f));
        AnimGraphInstance limited = instance(layered("spine", 1f, "lodThreshold", 0), base, layer);
        AnimGraphInstance always = instance(layered("spine", 1f), base, layer);
        LocalPose pose = new LocalPose(3);

        limited.setLodLevel(1);
        always.setLodLevel(1);
        limited.update(0.3f);
        always.update(0.3f);
        limited.evaluate(pose);
        assertEquals(-1f, pose.tx(SPINE), 0f, "the base, bit for bit");
        always.evaluate(pose);
        assertEquals(3f, pose.tx(SPINE), 1e-4f);

        limited.setLodLevel(0);
        always.setLodLevel(0);
        limited.update(0.3f);
        always.update(0.3f);
        limited.evaluate(pose);
        assertEquals(3f, pose.tx(SPINE), 1e-4f, "the layer did not advance while it was off");
        always.evaluate(pose);
        assertEquals(6f, pose.tx(SPINE), 1e-4f);
    }
}
