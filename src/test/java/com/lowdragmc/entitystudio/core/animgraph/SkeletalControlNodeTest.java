package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ObserveBoneNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The base every skeletal control shares — {@code SkeletalControlNode} (doc 36 §3.3) — and the
 * first node on it, Observe Bone.
 *
 * <p>Two harnesses. The alpha recipes, the LOD gate and the bone check are driven through the
 * <b>compiler</b> with an Observe Bone, so the option ids, {@code SettingsOptions} and the shared
 * pins are exercised as an authored graph would be. The write-back is driven through a hand-built
 * graph with a node that <i>moves</i> bones ({@link Nudge}) — Observe Bone writes nothing, and the
 * point of those tests is what happens to the pose after a write.
 */
class SkeletalControlNodeTest {

    private static final float EPS = 1e-4f;

    // ------------------------------------------------------------------ the alpha, through the compiler

    /** A Float alpha: the pin through the clamp table, then through scale/bias, then clamped to 0..1. */
    @Test
    void aFloatAlphaGoesThroughTheClampTableThenScaleBias() {
        // pin 0.5 → map [0,1] onto [0,2] = 1.0 → × 0.5 = 0.5 → clamp01 = 0.5
        AnimGraphInstance instance = observing(opts(
                "bone",
                "spine",
                "pin.alpha",
                0.5f,
                "alphaScaleBiasClamp/mapRange",
                true,
                "alphaScaleBiasClamp/outRangeMax",
                2f,
                "alphaScaleBias/scale",
                0.5f));
        instance.update(0.1f);
        assertEquals(0.5f, control(instance).actualAlpha(instance), EPS);
    }

    /** …and the final clamp is Unreal's: scale/bias can push past 1 and the alpha still tops out. */
    @Test
    void aFloatAlphaNeverLeavesZeroToOne() {
        AnimGraphInstance instance = observing(opts("bone", "spine", "pin.alpha", 0.8f, "alphaScaleBias/scale", 4f));
        instance.update(0.1f);
        assertEquals(1f, control(instance).actualAlpha(instance), EPS);
        AnimGraphInstance below = observing(opts("bone", "spine", "pin.alpha", 0.8f, "alphaScaleBias/bias", -2f));
        below.update(0.1f);
        assertEquals(0f, control(below).actualAlpha(below), EPS);
    }

    /**
     * Interp Result eases the value, at one speed rising and another falling — and the first
     * frame takes the value as-is rather than easing it up from nothing.
     */
    @Test
    void interpResultEasesUpAndDownAtItsOwnSpeeds() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("A", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode observe = g.add(
                NodeTypeIds.OBSERVE_BONE,
                opts(
                        "bone",
                        "spine",
                        "alphaScaleBiasClamp/interpResult",
                        true,
                        "alphaScaleBiasClamp/interpSpeedIncreasing",
                        4f,
                        "alphaScaleBiasClamp/interpSpeedDecreasing",
                        2f));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "A"));
        g.wire(player, "pose", observe, "source");
        g.wire(alpha, "out", observe, "alpha");
        g.wire(observe, "pose", out, "result");
        AnimGraphInstance instance = instance(g.build());

        instance.update(0.1f);
        // ⚠️ as-is, not eased up from 0 at the rising speed (which would read 0.4)
        assertEquals(1f, control(instance).actualAlpha(instance), EPS, "the first frame is taken as-is");
        instance.setFloat(instance.paramIndex("A"), 0f);
        instance.update(0.1f);
        // FInterpTo: move dt × speed of the gap — 0.1 × 2 = 20% of the way down
        assertEquals(0.8f, control(instance).actualAlpha(instance), EPS, "falling at the decreasing speed");
        instance.setFloat(instance.paramIndex("A"), 1f);
        instance.update(0.1f);
        // rising: 0.8 + (1 − 0.8) × (0.1 × 4) = 0.88
        assertEquals(0.88f, control(instance).actualAlpha(instance), EPS, "rising at the increasing speed");
    }

    /** A Bool alpha snaps on its first frame, then fades in over one time and out over another. */
    @Test
    void aBoolAlphaSnapsFirstThenFadesInAndOutOverItsOwnTimes() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("On", VarType.BOOL, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode observe = g.add(
                NodeTypeIds.OBSERVE_BONE,
                opts(
                        "bone",
                        "spine",
                        "alphaInputType",
                        "Bool",
                        "alphaBoolBlend/blendInTime",
                        1f,
                        "alphaBoolBlend/blendOutTime",
                        0.5f,
                        "alphaBoolBlend/blendOption",
                        AlphaBlendOption.LINEAR.name()));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode on = g.add(NodeTypeIds.VAR_GET, opts("var", "On"));
        g.wire(player, "pose", observe, "source");
        g.wire(on, "out", observe, "enabled");
        g.wire(observe, "pose", out, "result");
        AnimGraphInstance instance = instance(g.build());

        instance.update(0.1f);
        assertEquals(
                1f,
                control(instance).actualAlpha(instance),
                EPS,
                "a control that starts enabled starts at full strength, whatever its blend-in time");
        instance.setBool(instance.paramIndex("On"), false);
        instance.update(0.25f);
        assertEquals(0.5f, control(instance).actualAlpha(instance), EPS, "half of the 0.5 s blend out");
        instance.update(0.25f);
        assertEquals(0f, control(instance).actualAlpha(instance), EPS);
        instance.setBool(instance.paramIndex("On"), true);
        instance.update(0.25f);
        assertEquals(0.25f, control(instance).actualAlpha(instance), EPS, "a quarter of the 1 s blend in");
    }

    /** A Curve alpha reads the named curve off the pose flowing in, through the clamp table only. */
    @Test
    void aCurveAlphaReadsTheNamedCurveOffThePose() {
        AnimGraphInstance instance = observing(
                opts("bone", "spine", "alphaInputType", "Curve", "alphaCurveName", "FootIK"),
                clipWithCurve("a", "FootIK", 0.7f));
        instance.update(0.1f);
        assertEquals(0.7f, control(instance).actualAlpha(instance), EPS, "the curve's value, same frame");

        AnimGraphInstance clamped = observing(
                opts(
                        "bone",
                        "spine",
                        "alphaInputType",
                        "Curve",
                        "alphaCurveName",
                        "FootIK",
                        "alphaScaleBiasClamp/clampResult",
                        true,
                        "alphaScaleBiasClamp/clampMax",
                        0.5f,
                        // ⚠️ the outer scale/bias is NOT on the curve path (Update_AnyThread :94): a bias here must do
                        // nothing
                        "alphaScaleBias/bias",
                        0.2f),
                clipWithCurve("a", "FootIK", 0.7f));
        clamped.update(0.1f);
        assertEquals(0.5f, control(clamped).actualAlpha(clamped), EPS, "clamped, and the outer bias ignored");

        AnimGraphInstance unknown = observing(
                opts("bone", "spine", "alphaInputType", "Curve", "alphaCurveName", "NoSuchCurve"),
                clipWithCurve("a", "FootIK", 0.7f));
        unknown.update(0.1f);
        assertEquals(0f, control(unknown).actualAlpha(unknown), EPS, "a curve nothing produces reads 0");

        // ⚠️ The curve path has no clamp of its own unless asked (Float's outer scale/bias clamps, this
        // does not), so the final clamp01 is the only thing between an animator's 1.5 and a weight of 1.5
        AnimGraphInstance over = observing(
                opts("bone", "spine", "alphaInputType", "Curve", "alphaCurveName", "FootIK"),
                clipWithCurve("a", "FootIK", 1.5f));
        over.update(0.1f);
        assertEquals(1f, control(over).actualAlpha(over), EPS, "a curve past 1 is a weight of 1");
    }

    /**
     * The recipe the sword example hands the legs over with: the alpha is a curve a full-body
     * montage carries, scaled by −1 and biased by 1.
     *
     * <p>⚠️ The inversion is what makes the <b>default</b> right. A curve nothing produces reads 0,
     * so taking it straight would leave every character's foot IK off until it attacked and on only
     * while it did — exactly backwards, and green in any test that only ever looks at an attacking
     * character.
     */
    @Test
    void aCurveInvertedByTheScaleBiasTurnsTheControlOffOnlyWhileTheCurveIsUp() {
        AnimGraphInstance quiet = observing(handOver(), clipWithCurve("a", "SomethingElse", 1f));
        quiet.update(0.1f);
        assertEquals(1f, control(quiet).actualAlpha(quiet), EPS, "nothing carrying the curve: the control is on");

        AnimGraphInstance attacking = observing(handOver(), clipWithCurve("a", "DisableFootIK", 1f));
        attacking.update(0.1f);
        assertEquals(0f, control(attacking).actualAlpha(attacking), EPS, "the montage has the legs");

        // the slot weights a playing clip's curves by its own blend, so the hand-over is a ramp
        AnimGraphInstance blending = observing(handOver(), clipWithCurve("a", "DisableFootIK", 0.25f));
        blending.update(0.1f);
        assertEquals(0.75f, control(blending).actualAlpha(blending), EPS, "and it ramps with the montage");
    }

    private static Map<String, Object> handOver() {
        return opts(
                "bone",
                "spine",
                "alphaInputType",
                "Curve",
                "alphaCurveName",
                "DisableFootIK",
                "alphaScaleBiasClamp/scale",
                -1f,
                "alphaScaleBiasClamp/bias",
                1f,
                "alphaScaleBiasClamp/clampResult",
                true,
                "alphaScaleBiasClamp/clampMin",
                0f,
                "alphaScaleBiasClamp/clampMax",
                1f);
    }

    /** The LOD threshold gates the control by the instance's size tier; −1 is every tier. */
    @Test
    void theLodThresholdGatesTheControlByTheInstancesTier() {
        AnimGraphInstance instance = observing(opts("bone", "spine", "lodThreshold", 1));
        instance.setLodLevel(0);
        instance.update(0.1f);
        assertEquals(1f, control(instance).actualAlpha(instance), EPS, "tier 0 runs");
        instance.setLodLevel(1);
        instance.update(0.1f);
        assertEquals(1f, control(instance).actualAlpha(instance), EPS, "the threshold tier itself runs");
        instance.setLodLevel(2);
        instance.update(0.1f);
        assertEquals(0f, control(instance).actualAlpha(instance), EPS, "past it, the control is off");

        AnimGraphInstance always = observing(opts("bone", "spine"));
        always.setLodLevel(7);
        always.update(0.1f);
        assertEquals(1f, control(always).actualAlpha(always), EPS, "−1 is every tier");
    }

    /** A bone the rig lacks makes the node a pass-through — not a crash, not a message every frame. */
    @Test
    void aBoneTheRigLacksMakesTheNodeAPassThrough() {
        AnimGraphInstance instance = observing(opts("bone", "nope"));
        instance.update(0.1f);
        LocalPose out = new LocalPose(3);
        instance.evaluate(out);
        assertFalse(control(instance).observed(instance).hasObserved(), "nothing was read");
        assertEquals(1f, out.tx(1), EPS, "and the animation came through untouched");
    }

    // ------------------------------------------------------------------ Observe Bone's spaces

    /** Each display space reads the same bone in the frame it names. */
    @Test
    void observeBoneReadsTheBoneInEachSpace() {
        Vector3f v = new Vector3f();
        // component space: root (0,1,0) then spine's local (0,0.5,0) → (0,1.5,0)
        assertVector(
                0f, 1.5f, 0f, observe(BoneControlSpace.ComponentSpace, false).translation(v));
        // parent bone space: the local transform the animation authored
        assertVector(
                0f, 0.5f, 0f, observe(BoneControlSpace.ParentBoneSpace, false).translation(v));
        // bone space: the bone relative to itself
        assertVector(0f, 0f, 0f, observe(BoneControlSpace.BoneSpace, false).translation(v));
        // world space: through the rig's world matrix
        Harness world = new Harness(rig(), animated(rig()), observing(BoneControlSpace.WorldSpace, false));
        world.instance.setRigToWorld(new Matrix4f().translation(10f, 0f, 0f));
        world.frame();
        assertVector(10f, 1.5f, 0f, world.observed().translation(v));
        // the spine is turned 90° about Z in the animation: component space sees it
        Quaternionf q = observe(BoneControlSpace.ComponentSpace, false).rotation(new Quaternionf());
        assertEquals(90f, Math.toDegrees(q.angle()), 1e-2f);
    }

    /** Relative to Ref Pose divides out the bone's local bind transform — Unreal's, oddity included. */
    @Test
    void relativeToRefPoseDividesOutTheLocalBindTransform() {
        // parent bone space is where it reads cleanly: the animation moved nothing on the spine but its rotation
        var observed = observe(BoneControlSpace.ParentBoneSpace, true);
        assertVector(0f, 0f, 0f, observed.translation(new Vector3f()));
        assertEquals(90f, Math.toDegrees(observed.rotation(new Quaternionf()).angle()), 1e-2f);
    }

    // ------------------------------------------------------------------ the write-back

    /** A moved bone's children move with it: their locals are untouched, their model matrices follow. */
    @Test
    void aWrittenBonesChildrenFollowIt() {
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        Harness h = new Harness(rig, animated, nudging(1f, new Write(1, 1f, 1.5f, 0f)));
        LocalPose out = h.frame();
        assertEquals(1f, out.tx(1), EPS, "spine's local moved by the write (root is at bind, unrotated)");
        assertEquals(animated.tx(2), out.tx(2), EPS, "arm's local is untouched");
        ModelPose model = new ModelPose(rig.jointCount());
        model.computeFrom(rig, out);
        assertVector(1f, 1.5f, 0f, model.matrix(1).getTranslation(new Vector3f()));
        // the arm hangs off a spine turned 90° about Z: its local +Y is component −X, so it sits at spine − (0.3, 0, 0)
        assertVector(0.7f, 1.5f, 0f, model.matrix(2).getTranslation(new Vector3f()));
    }

    /**
     * ⚠️ The case the re-walk exists for: the spine and the hand are written, the arm between them
     * is not. The hand's local has to be derived against the arm's <b>moved</b> matrix (it followed
     * the spine), or the hand lands a spine's shift away from where it was written.
     */
    @Test
    void anUnwrittenBoneBetweenTwoWrittenOnesIsRecomposedFirst() {
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        Write spine = new Write(1, 1f, 1.5f, 0f);
        Write hand = new Write(3, 0.2f, 1.5f, 0f);
        LocalPose out = new Harness(rig, animated, nudging(1f, spine, hand)).frame();
        ModelPose model = new ModelPose(rig.jointCount());
        model.computeFrom(rig, out);
        assertVector(0.7f, 1.5f, 0f, model.matrix(2).getTranslation(new Vector3f()), "the arm followed the spine");
        assertVector(
                0.2f, 1.5f, 0f, model.matrix(3).getTranslation(new Vector3f()), "the hand is where it was written");
    }

    /**
     * ⚠️ The deliberate difference from Unreal: a child written before its parent lands where it was
     * written, not where the parent's OLD matrix would have put it. Unreal {@code check}s the order;
     * the re-walk here makes it irrelevant ({@code BoneTransforms}).
     */
    @Test
    void childBeforeParentIsTheSameAsParentBeforeChild() {
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        Write spine = new Write(1, 1f, 1.5f, 0f);
        Write arm = new Write(2, 2f, 1.8f, 0f);
        LocalPose parentFirst = new Harness(rig, animated, nudging(1f, spine, arm)).frame();
        LocalPose childFirst = new Harness(rig, animated, nudging(1f, arm, spine)).frame();
        for (int joint = 0; joint < rig.jointCount(); joint++) {
            assertEquals(parentFirst.tx(joint), childFirst.tx(joint), EPS, "joint " + joint + " x");
            assertEquals(parentFirst.ty(joint), childFirst.ty(joint), EPS, "joint " + joint + " y");
            assertEquals(parentFirst.rz(joint), childFirst.rz(joint), EPS, "joint " + joint + " rz");
        }
        ModelPose model = new ModelPose(rig.jointCount());
        model.computeFrom(rig, childFirst);
        assertVector(2f, 1.8f, 0f, model.matrix(2).getTranslation(new Vector3f()));
    }

    /** At a partial alpha the written bones are walked back towards the animation in LOCAL space. */
    @Test
    void aPartialAlphaBlendsTheWrittenBonesBackInLocalSpace() {
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        // the write also un-turns the spine: at half alpha its rotation is the 45° halfway point
        LocalPose out = new Harness(rig, animated, nudging(0.5f, new Write(1, 1f, 1.5f, 0f).unrotated())).frame();
        assertEquals(0.5f, out.tx(1), EPS, "half of the translation");
        Quaternionf q = new Quaternionf(out.rx(1), out.ry(1), out.rz(1), out.rw(1));
        assertEquals(45f, Math.toDegrees(q.angle()), 1e-2f, "half of the rotation, nlerp on one axis");
        assertEquals(animated.tx(2), out.tx(2), EPS, "the unwritten child is not blended at all");
        // ⚠️ 0.5 cannot tell the two directions apart: a quarter says which way the lerp runs
        LocalPose quarter = new Harness(rig, animated, nudging(0.25f, new Write(1, 1f, 1.5f, 0f))).frame();
        assertEquals(0.25f, quarter.tx(1), EPS, "alpha of the solve, 1 − alpha of the animation");
    }

    /** Below the relevancy threshold nothing runs — no solve, no write, no blend; the pose is the animation's. */
    @Test
    void anAlphaOfZeroTouchesNothing() {
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        Harness h = new Harness(rig, animated, nudging(0f, new Write(1, 1f, 1.5f, 0f)));
        LocalPose out = h.frame();
        assertEquals(0, h.nudge().solves, "the solver was never asked");
        for (int joint = 0; joint < rig.jointCount(); joint++) {
            assertEquals(animated.tx(joint), out.tx(joint), 0f);
            assertEquals(animated.rz(joint), out.rz(joint), 0f);
        }
    }

    /** The source keeps updating while the control is gated off — a gated control must not freeze the animation below it. */
    @Test
    void theSourceStillUpdatesWhenTheControlIsGatedOff() {
        Skeleton rig = rig();
        Harness h = new Harness(rig, animated(rig), nudging(1f, new Write(1, 1f, 1.5f, 0f)));
        h.nudge().alpha().lodThreshold = 0;
        h.instance.setLodLevel(9);
        h.frame();
        h.frame();
        assertEquals(2, h.source.updates, "the source was updated every frame");
        assertEquals(0, h.nudge().solves, "while the control never ran");
    }

    /** {@link BoneTransforms} grows past its first four slots without losing a write. */
    @Test
    void boneTransformsGrowWithoutLosingWrites() {
        BoneTransforms writes = new BoneTransforms(8);
        for (int joint = 0; joint < 6; joint++) {
            writes.add(joint).translation(joint, 0f, 0f);
        }
        assertEquals(6, writes.count());
        for (int slot = 0; slot < 6; slot++) {
            assertEquals(slot, writes.joint(slot));
            assertEquals(slot, writes.transform(slot).m30(), 0f);
            assertEquals(slot, writes.slot(slot));
        }
        assertSame(writes.add(3), writes.transform(3), "writing a joint twice hands back the same slot");
        assertEquals(6, writes.count());
        writes.clear();
        assertEquals(0, writes.count());
        assertEquals(-1, writes.slot(3));
    }

    /**
     * ⭐⭐ <b>A frame with two controls in it allocates nothing.</b> Measured as the difference
     * against the same graph without them, so the instance's own per-frame cost is not charged to
     * the controls.
     */
    @Test
    void aFrameOfControlsAllocatesNothing() {
        com.sun.management.ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Skeleton rig = rig();
        LocalPose animated = animated(rig);
        Harness with = new Harness(
                rig,
                animated,
                nudging(0.5f, new Write(1, 1f, 1.5f, 0f), new Write(2, 2f, 1.8f, 0f)),
                observing(BoneControlSpace.WorldSpace, true));
        Harness without = new Harness(rig, animated);
        long id = Thread.currentThread().threadId();
        long baseline = measure(threads, id, without);
        long controls = measure(threads, id, with);
        long extra = controls - baseline;
        System.out.printf(
                "[skeletal control] two controls: %d bytes/1000 frames over a baseline of %d%n", extra, baseline);
        // ⚠️ Tighter than AnimDynamicsCostTest's 64 kB, because the baseline is subtracted here: what is
        // left is the controls alone, and a single boxed float or iterator per frame is 16–32 kB
        assertTrue(extra < 8_000, "a thousand frames allocated " + extra + " bytes over the baseline");
    }

    private static long measure(com.sun.management.ThreadMXBean threads, long thread, Harness h) {
        for (int i = 0; i < 500; i++) {
            h.frame();
        }
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1000; i++) {
            h.frame();
        }
        return threads.getThreadAllocatedBytes(thread) - before;
    }

    private static com.sun.management.ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof com.sun.management.ThreadMXBean sun ? sun : null;
    }

    // ------------------------------------------------------------------ fixtures: through the compiler

    private static AnimGraphInstance observing(Map<String, Object> observeOptions) {
        return observing(observeOptions, constX("a", "spine", 1f, 1f, true));
    }

    /** {@code Sequence Player(a) → Observe Bone(options) → Output}. */
    private static AnimGraphInstance observing(Map<String, Object> observeOptions, Clip clip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode observe = g.add(NodeTypeIds.OBSERVE_BONE, observeOptions);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", observe, "source");
        g.wire(observe, "pose", out, "result");
        return instance(g.build(), clip);
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return instance(ir, constX("a", "spine", 1f, 1f, true));
    }

    private static AnimGraphInstance instance(IRGraph ir, Clip clip) {
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        return AnimGraphBinding.bind(result.graph(), skeleton3(), resolver(clip))
                .newInstance();
    }

    private static ObserveBoneNode control(AnimGraphInstance instance) {
        List<ObserveBoneNode> nodes = instance.nodesOf(ObserveBoneNode.class);
        assertEquals(1, nodes.size());
        return nodes.getFirst();
    }

    private static Clip clipWithCurve(String name, String curveName, float value) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {
                    new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        1, 0, 0, 1, 0, 0
                    })
                },
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve(curveName, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value})
                },
                null);
    }

    // ------------------------------------------------------------------ fixtures: by hand

    /** root (0,1,0) → spine (+0.5 y) → arm (+0.3 y) → hand (+0.2 y), unrotated. */
    private static Skeleton rig() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1), new Joint("hand", 2)};
        LocalPose bind = new LocalPose(4);
        bind.setTranslation(0, 0f, 1f, 0f);
        bind.setTranslation(1, 0f, 0.5f, 0f);
        bind.setTranslation(2, 0f, 0.3f, 0f);
        bind.setTranslation(3, 0f, 0.2f, 0f);
        return new Skeleton(joints, bind);
    }

    /** The bind pose with the spine turned 90° about Z — so the arm below it points along −X. */
    private static LocalPose animated(Skeleton rig) {
        LocalPose pose = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(pose);
        Quaternionf turn = new Quaternionf().rotateZ((float) Math.toRadians(90));
        pose.setRotation(1, turn.x, turn.y, turn.z, turn.w);
        return pose;
    }

    private static ObserveBoneNode.Observed observe(BoneControlSpace space, boolean relative) {
        Skeleton rig = rig();
        Harness h = new Harness(rig, animated(rig), observing(space, relative));
        h.frame();
        return h.observed();
    }

    private static void assertVector(float x, float y, float z, Vector3f actual) {
        assertVector(x, y, z, actual, "");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }

    /** Builds one control over its source, at its state slot — the harness closes the chain. */
    private interface Maker {
        SkeletalControlNode<?> make(AnimNode source, int slot);
    }

    private static Maker observing(BoneControlSpace space, boolean relative) {
        return (source, slot) -> {
            ObserveBoneSettings settings = new ObserveBoneSettings();
            settings.displaySpace = space;
            settings.relativeToRefPose = relative;
            return new ObserveBoneNode(
                    new SkeletalControlNode.Links(
                            source, new SkeletalControlAlpha(), ValuePin.constant(1f), ValuePin.constant(1f)),
                    "spine",
                    settings,
                    slot);
        };
    }

    private static Maker nudging(float alpha, Write... writes) {
        return (source, slot) -> new Nudge(source, alpha, List.of(writes), slot);
    }

    /** A source that hands out one fixed pose and counts how often it is updated. */
    private static final class FixedPose extends AnimNode {
        final LocalPose pose;
        int updates;

        FixedPose(LocalPose pose) {
            super(-1);
            this.pose = pose;
        }

        @Override
        protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
            updates++;
        }

        @Override
        public void evaluate(AnimGraphInstance instance, LocalPose out) {
            out.copyFrom(pose);
        }
    }

    /** One bone put at a component-space position; {@link #unrotated} also clears its rotation. */
    private record Write(int joint, float x, float y, float z, boolean unrotate) {
        Write(int joint, float x, float y, float z) {
            this(joint, x, y, z, false);
        }

        Write unrotated() {
            return new Write(joint, x, y, z, true);
        }
    }

    /**
     * A control that puts bones where it is told, in component space — the smallest thing that
     * exercises the base's write-back.
     */
    private static final class Nudge extends SkeletalControlNode<SkeletalControlNode.State> {
        private final List<Write> writes;
        int solves;

        Nudge(AnimNode source, float alpha, List<Write> writes, int slot) {
            super(new Links(source, new SkeletalControlAlpha(), ValuePin.constant(alpha), ValuePin.constant(1f)), slot);
            this.writes = writes;
        }

        @Override
        protected void initializeBoneReferences(Skeleton skeleton, State state) {}

        @Override
        protected boolean isValidToEvaluate(Skeleton skeleton, State state) {
            return true;
        }

        @Override
        protected void evaluateSkeletalControl(
                AnimGraphInstance instance,
                Skeleton skeleton,
                State state,
                ModelPose model,
                LocalPose local,
                BoneTransforms out) {
            solves++;
            // by index: a List.of iterator is an allocation, and this node is what the zero-allocation test measures
            for (int i = 0; i < writes.size(); i++) {
                Write write = writes.get(i);
                Matrix4f target = out.add(write.joint());
                if (write.unrotate()) {
                    target.translation(write.x(), write.y(), write.z());
                } else {
                    target.set(model.matrix(write.joint())).setTranslation(write.x(), write.y(), write.z());
                }
            }
        }
    }

    /**
     * A graph built without the compiler: {@code FixedPose → control(s) → Output}, with the state
     * slots handed out by hand. The controls are chained in the order given, the first nearest
     * the source.
     */
    private static final class Harness {
        final FixedPose source;
        final List<SkeletalControlNode<?>> controls = new ArrayList<>();
        final AnimGraphInstance instance;
        private final LocalPose out;

        Harness(Skeleton rig, LocalPose animated, Maker... makers) {
            source = new FixedPose(animated);
            AnimNode chain = source;
            for (Maker maker : makers) {
                SkeletalControlNode<?> control = maker.make(chain, controls.size());
                controls.add(control);
                chain = control;
            }
            CompiledAnimGraph graph = new CompiledAnimGraph(
                    Map.of(CompiledAnimGraph.MAIN_ROOT, new OutputPoseNode(chain, -1)),
                    Map.of(),
                    new String[0],
                    new ParameterTable(new String[0], new VarType[0], new float[0]),
                    new String[0],
                    new BlendProfileSlot[0],
                    new CachedPoseDef[0],
                    makers.length,
                    0,
                    CompiledAnimGraph.DebugInfo.NONE,
                    RootMotionMode.DEFAULT);
            instance = AnimGraphBinding.bind(graph, rig, name -> null).newInstance();
            out = new LocalPose(rig.jointCount());
        }

        LocalPose frame() {
            instance.update(1f / 60f);
            instance.evaluate(out);
            return out;
        }

        Nudge nudge() {
            for (SkeletalControlNode<?> control : controls) {
                if (control instanceof Nudge nudge) {
                    return nudge;
                }
            }
            throw new AssertionError("no Nudge in this harness");
        }

        ObserveBoneNode.Observed observed() {
            for (SkeletalControlNode<?> control : controls) {
                if (control instanceof ObserveBoneNode observe) {
                    return observe.observed(instance);
                }
            }
            throw new AssertionError("no Observe Bone in this harness");
        }
    }
}
