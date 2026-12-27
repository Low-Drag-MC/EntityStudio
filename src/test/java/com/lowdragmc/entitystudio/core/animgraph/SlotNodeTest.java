package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.constX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.linearX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.linearXTrack;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Slot node reading a {@link MontagePlayer}'s snapshot (doc 24 §4.3, §4.9.2). */
class SlotNodeTest {

    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");

    /** {@code SequencePlayer(idle) → Slot(slot) → Output}. */
    static AnimGraphInstance instance(String slot, Clip idle) {
        return instance(slot, idle, false);
    }

    private static AnimGraphInstance instance(String slot, Clip idle, boolean alwaysUpdateSource) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode slotNode = g.add(NodeTypeIds.SLOT, opts("slotName", slot, "alwaysUpdateSourcePose", alwaysUpdateSource));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", slotNode, "source");
        g.wire(slotNode, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(idle))
                .newInstance();
    }

    /** {@code SequencePlayer(idle) → Slot(UpperBody) → Slot(DefaultSlot) → Output}: two slots in a chain. */
    static AnimGraphInstance chained(Clip idle) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode lower = g.add(NodeTypeIds.SLOT, opts("slotName", "DefaultSlot"));
        IRNode upper = g.add(NodeTypeIds.SLOT, opts("slotName", "UpperBody"));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", upper, "source");
        g.wire(upper, "pose", lower, "source");
        g.wire(lower, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(idle))
                .newInstance();
    }

    static Montage montage(String slot, Clip clip, MontageBlend in, MontageBlend out, NotifyEvent... notifies) {
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                in,
                out,
                -1f,
                true,
                "",
                0,
                notifies);
    }

    /** One montage of its own name and group, one clip on {@code slot}, blending in over {@code blendIn}. */
    static Montage named(String name, String group, String slot, Clip clip, float blendIn) {
        return new Montage(
                name,
                group,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                INSTANT,
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    /** A clip holding the spine at {@code x} for a second, carrying one flat named curve. */
    static Clip spineAndCurve(String name, float x, String curve, float value) {
        return new Clip(
                name,
                1f,
                false,
                new Track[] {linearXTrack("spine", x, x, 1f)},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {
                    new ClipCurve(curve, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value})
                },
                null);
    }

    static MontagePlayer attach(AnimGraphInstance instance, Clip... montageClips) {
        MontagePlayer player = new MontagePlayer(resolver(montageClips));
        instance.setMontagePlayer(player);
        player.setNotifySink(instance.notifyDispatcher());
        return player;
    }

    static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    static void frame(MontagePlayer player, AnimGraphInstance instance, float dt) {
        player.advance(dt);
        player.snapshotForEvaluation();
        instance.update(dt);
    }

    @Test
    void withoutAPlayerOrAMontageTheSlotIsTheSourcePose() {
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        instance.update(0.1f);
        assertEquals(1f, spineX(instance), EPS);

        MontagePlayer player = attach(instance);
        frame(player, instance, 0.1f);
        assertEquals(1f, spineX(instance), EPS);
    }

    @Test
    void aMontageOnTheSlotBlendsOverTheSourceByItsWeightAndThenOwnsThePose() {
        Clip swing = linearX("swing", "spine", 0f, 10f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        Montage montage = montage("DefaultSlot", swing, new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""), INSTANT);

        player.play(montage);
        frame(player, instance, 0.25f); // weight 0.5, position 0.25 → clip x 2.5
        assertEquals(0.5f * 1f + 0.5f * 2.5f, spineX(instance), EPS);

        frame(player, instance, 0.25f); // weight 1, position 0.5 → x 5
        assertEquals(5f, spineX(instance), EPS);
    }

    /**
     * The node samples the segment's clip at the clip's time, not the montage at
     * the montage's. Every other montage fixture in this file is one segment starting at 0 with
     * {@code animStart 0}, rate 1 and one lap — where {@code animPositionAt} is the identity and
     * handing the raw track position to {@code Clip.sample} is indistinguishable from doing it
     * right. Here the second segment starts at 0.5 of the track, opens the clip at 0.25 and runs
     * it at double speed, so the two answers are 4.5 and 6.
     */
    @Test
    void theSegmentUnderThePlayheadIsSampledInItsOwnClipTime() {
        Clip early = constX("early", "spine", -3f, 0.5f, false);
        Clip late = linearX("late", "spine", 0f, 10f, 1f, false); // x == 10 × clip seconds
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, early, late);
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot",
                        List.of(
                                new MontageSegment("early", 0f, 0.5f),
                                new MontageSegment("late", 0.5f, 0.25f, 0.75f, 2f, 1)))),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);

        player.play(montage);
        frame(player, instance, 0.25f); // track 0.25: the first segment
        assertEquals(-3f, spineX(instance), EPS);

        frame(player, instance, 0.35f); // track 0.6: 0.1 into a segment played at ×2
        assertEquals(4.5f, spineX(instance), EPS, "clip time 0.25 + 0.1 × 2, not the track's 0.6");
    }

    /**
     * Two montages on one slot. Each is folded in at its share of what has been
     * accumulated so far ({@code w / (accumulated + w)}), which is the only way an N-way blend
     * arrives at each pose's own weight; blending each one over the last at its own weight gives
     * the first ones too little. With one montage the two are identical, which is what every other
     * test here has.
     */
    @Test
    void twoMontagesOnOneSlotBlendByTheirShareOfWhatHasAccumulated() {
        Clip first = constX("first", "spine", 10f, 1f, false);
        Clip second = constX("second", "spine", -2f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, first, second);
        // separate groups, or the second play would stop the first — but the same SLOT
        player.play(named("first_m", "GroupA", "DefaultSlot", first, 1f));
        player.play(named("second_m", "GroupB", "DefaultSlot", second, 1f));
        assertEquals(2, player.instances().size());

        frame(player, instance, 0.25f); // a quarter of a one-second blend each

        // source keeps 1 − 0.5; then 0.25/(0.5+0.25) and 0.25/(0.75+0.25)
        assertEquals(0.5f * 1f + 0.25f * 10f + 0.25f * -2f, spineX(instance), EPS);
    }

    /**
     * And when the two together want more than the whole pose, the slot renormalises instead of
     * overshooting: the poses divide the slot between them in proportion, and the curve
     * contributions are scaled by {@code 1/total} so a curve does not come out at 1.6× its value.
     */
    @Test
    void twoMontagesWantingMoreThanTheWholePoseShareItInProportion() {
        Clip first = spineAndCurve("first", 10f, "Speed", 2f);
        Clip second = spineAndCurve("second", -2f, "Speed", 6f);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, first, second);
        // 0.25 s into a 0.3125 s linear blend is a weight of 0.8 — 1.6 between them
        player.play(named("first_m", "GroupA", "DefaultSlot", first, 0.3125f));
        player.play(named("second_m", "GroupB", "DefaultSlot", second, 0.3125f));

        frame(player, instance, 0.25f);

        assertEquals(
                0.5f * 10f + 0.5f * -2f,
                spineX(instance),
                EPS,
                "the idle is gone entirely, and the two split what is left evenly");
        assertEquals(
                0.5f * 2f + 0.5f * 6f,
                instance.curveValue("Speed"),
                EPS,
                "and the curves are scaled by 1/total rather than summed at 0.8 each");
    }

    @Test
    void aMontageOnAnotherSlotLeavesThisOneAlone() {
        Clip swing = linearX("swing", "spine", 0f, 10f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(montage("UpperBody", swing, INSTANT, INSTANT));
        frame(player, instance, 0.25f);
        assertEquals(1f, spineX(instance), EPS);
        // Relevance is the SLOT's weight, which is Unreal's SlotNodeWeight — so the node on
        // DefaultSlot reports "not relevant" while nothing is playing on its slot, and UpperBody
        // reports nothing at all because no node reads it.
        assertFalse(player.isSlotRelevant("DefaultSlot"));
        assertFalse(player.isSlotRelevant("UpperBody"));

        // and it becomes relevant as soon as something is playing on it
        player.play(montage("DefaultSlot", swing, INSTANT, INSTANT));
        frame(player, instance, 0.25f);
        assertTrue(player.isSlotRelevant("DefaultSlot"));
    }

    @Test
    void twoSlotNodesEachReadTheirOwnSlotAndBlendInTurn() {
        Clip upperSwing = constX("upper", "spine", 7f, 1f, false);
        Clip lowerSwing = constX("lower", "spine", 3f, 1f, false);
        AnimGraphInstance instance = chained(constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, upperSwing, lowerSwing);
        // two groups, or the second play would stop the first
        Montage upper = new Montage(
                "upper_m",
                "Upper",
                List.of(new MontageSlotTrack("UpperBody", List.of(new MontageSegment("upper", 0f, 1f)))),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        Montage lower = new Montage(
                "lower_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("lower", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""),
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        player.play(upper);
        player.play(lower);
        assertEquals(2, player.instances().size());

        frame(player, instance, 0.25f);
        // UpperBody owns its slot outright; DefaultSlot is half-way in, so it blends over what the
        // upper slot handed down — not over the idle, which that slot has already replaced
        assertEquals(0.5f * 7f + 0.5f * 3f, spineX(instance), EPS);
        assertTrue(player.isSlotRelevant("UpperBody"));
        assertTrue(player.isSlotRelevant("DefaultSlot"));

        frame(player, instance, 0.25f);
        assertEquals(3f, spineX(instance), EPS);

        // and stopping the lower one hands the pose back to the upper slot's montage, not the idle
        player.stop(0f, lower);
        frame(player, instance, 0.25f);
        assertEquals(7f, spineX(instance), EPS);
        assertEquals(1, player.instances().size());
    }

    @Test
    void theSourceStandsStillWhileTheMontageOwnsThePose() {
        Clip swing = constX("swing", "spine", 7f, 1f, false);
        // the source is a clock: x == seconds played
        AnimGraphInstance instance = instance("DefaultSlot", linearX("idle", "spine", 0f, 10f, 10f, true));
        MontagePlayer player = attach(instance, swing);
        instance.update(0.25f);
        assertEquals(0.25f, spineX(instance), EPS);

        player.play(montage("DefaultSlot", swing, INSTANT, INSTANT));
        frame(player, instance, 0.25f);
        frame(player, instance, 0.25f);
        assertEquals(7f, spineX(instance), EPS); // the montage, fully

        player.terminateAll();
        frame(player, instance, 0.25f);
        assertEquals(0.5f, spineX(instance), EPS); // the source only advanced when it had weight
    }

    /** Unreal's {@code bAlwaysUpdateSourcePose}: covered it shows nothing, and is where it would be without a montage. */
    @Test
    void aSourceAlwaysUpdatedGoesOnUnderTheMontage() {
        Clip swing = constX("swing", "spine", 7f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", linearX("idle", "spine", 0f, 10f, 10f, true), true);
        MontagePlayer player = attach(instance, swing);
        instance.update(0.25f);

        player.play(montage("DefaultSlot", swing, INSTANT, INSTANT));
        frame(player, instance, 0.25f);
        frame(player, instance, 0.25f);
        assertEquals(7f, spineX(instance), EPS); // the montage alone is seen

        player.terminateAll();
        frame(player, instance, 0.25f);
        assertEquals(1f, spineX(instance), EPS); // four frames of a quarter of a second
    }

    @Test
    void queuedNotifiesJoinTheGraphsDispatchAndBranchingPointsArriveDuringTheAdvance() {
        Clip swing = constX("swing", "spine", 7f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        List<String> seen = new ArrayList<>();
        instance.addNotifyListener(fire ->
                seen.add(fire.phase() + ":" + fire.name() + "#" + fire.ref().montageInstanceId()));
        Montage montage = montage(
                "DefaultSlot",
                swing,
                INSTANT,
                INSTANT,
                TestNotifies.point(0.1f, "Queued"),
                TestNotifies.point(0.2f, "Branch").withTickType(NotifyTickType.BRANCHING_POINT));

        int id = player.play(montage);
        player.advance(0.25f);
        assertEquals(List.of("POINT:Branch#" + id), seen); // synchronous, before any dispatch
        assertEquals(1, player.notifyQueue().size());

        player.snapshotForEvaluation();
        instance.update(0.25f);
        instance.dispatchNotifies(0.25f);
        assertEquals(List.of("POINT:Branch#" + id, "POINT:Queued#" + id), seen);
        assertTrue(player.notifyQueue().isEmpty());
        assertTrue(instance.notifyQueue().isEmpty());
    }

    /** A montage of one clip on {@code slot}, carrying curves of its own. */
    static Montage withCurves(String slot, Clip clip, ClipCurve... curves) {
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES,
                new NotifyTrack[0],
                curves);
    }

    /** A flat curve of {@code value} for a second. */
    static ClipCurve flat(String name, float value) {
        return new ClipCurve(name, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {value, value});
    }

    /**
     * The montage's own curves reach the graph, sampled in MONTAGE time — a {@code UAnimMontage}
     * carries {@code RawCurveData} like any sequence, authored against its own timeline.
     */
    @Test
    void aMontagesOwnCurvesFlowIntoTheGraphsCurveTable() {
        Clip swing = new Clip("swing", 1f, false, new Track[0], Clip.NO_NOTIFIES, new ClipCurve[0], null);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        ClipCurve ramp = new ClipCurve("Hit", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0f, 4f});
        player.play(withCurves("DefaultSlot", swing, ramp));

        frame(player, instance, 0.25f);
        assertEquals(1f, instance.curveValue("Hit"), EPS);
        frame(player, instance, 0.5f);
        assertEquals(3f, instance.curveValue("Hit"), EPS);
    }

    /**
     * Unreal's {@code Combine}, not an addition: for a curve of the same name the montage's value
     * REPLACES the clip's ({@code UAnimMontage::EvaluateCurveData} → {@code FBlendedCurve::Combine}).
     * Added together these two would read 6, and an author would have no way to override anything.
     */
    @Test
    void aMontageCurveOverridesItsClipsCurveOfTheSameName() {
        Clip swing = spineAndCurve("swing", 0f, "Speed", 2f);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(withCurves("DefaultSlot", swing, flat("Speed", 4f)));

        frame(player, instance, 0.25f);

        assertEquals(4f, instance.curveValue("Speed"), EPS);
    }

    /**
     * A gap between two segments is a hole in the ANIMATION, not in the montage's curve. Unreal's
     * {@code Combine} sits outside the pose extraction and runs for any valid slot
     * ({@code FAnimInstanceProxy::SlotEvaluatePoseWithBlendProfiles}, and {@code SlotEvaluatePose} alike); nesting
     * it inside the segment lookup made a curve go
     * silent for the length of the gap — and a curve is most often exactly the thing an author uses
     * to bridge one.
     */
    @Test
    void aMontagesOwnCurveKeepsGoingInAGapBetweenSegments() {
        Clip swing = new Clip("swing", 0.5f, false, new Track[0], Clip.NO_NOTIFIES, new ClipCurve[0], null);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        // 0 .. 0.5 animated, 0.5 .. 1.0 nothing, 1.0 .. 1.5 animated; the curve runs the whole way
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot",
                        List.of(new MontageSegment("swing", 0f, 0.5f), new MontageSegment("swing", 1f, 0.5f)))),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES,
                new NotifyTrack[0],
                new ClipCurve[] {flat("Hit", 3f)});
        player.play(montage);

        frame(player, instance, 0.75f); // in the gap: no segment, and the curve still speaks

        assertEquals(3f, instance.curveValue("Hit"), EPS);
    }

    /**
     * The montage's own curve is blended in by the montage's WEIGHT, like everything else it
     * contributes — a montage half blended in says half of what its curve says, and one blending out
     * fades rather than cutting.
     */
    @Test
    void aMontagesOwnCurveIsScaledByItsWeight() {
        Clip swing = new Clip("swing", 1f, false, new Track[0], Clip.NO_NOTIFIES, new ClipCurve[0], null);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("swing", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""),
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES,
                new NotifyTrack[0],
                new ClipCurve[] {flat("Hit", 2f)});
        player.play(montage);

        frame(player, instance, 0.25f); // half blended in
        assertEquals(1f, instance.curveValue("Hit"), EPS);
        frame(player, instance, 0.25f); // all the way in
        assertEquals(2f, instance.curveValue("Hit"), EPS);
    }

    /** And a curve the montage does not carry still comes through from the clip playing under it. */
    @Test
    void aClipCurveTheMontageDoesNotCarryIsUntouched() {
        Clip swing = spineAndCurve("swing", 0f, "Speed", 2f);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(withCurves("DefaultSlot", swing, flat("Hit", 1f)));

        frame(player, instance, 0.25f);

        assertEquals(2f, instance.curveValue("Speed"), EPS);
        assertEquals(1f, instance.curveValue("Hit"), EPS);
    }

    @Test
    void aMontageClipsCurvesFlowIntoTheGraphsCurveTableByWeight() {
        ClipCurve speed = new ClipCurve("Speed", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {2f, 2f});
        Clip swing = new Clip("swing", 1f, false, new Track[0], Clip.NO_NOTIFIES, new ClipCurve[] {speed}, null);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(montage("DefaultSlot", swing, new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""), INSTANT));
        frame(player, instance, 0.25f); // weight 0.5
        assertEquals(1f, instance.curveValue("Speed"), EPS);
        frame(player, instance, 0.25f); // weight 1
        assertEquals(2f, instance.curveValue("Speed"), EPS);
    }

    /**
     * Only the FIRST slot track's travel is taken as movement ({@code ExtractRootMotionFromTrackRange}),
     * so only that slot may strip it from the pose. Stripping it everywhere lost a second slot's
     * travel completely: not in the pose, and not on the owner either.
     */
    @Test
    void aRootMotionClipOnASecondSlotKeepsItsTravelInThePose() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Clip offered = new Clip("offered", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        AnimGraphInstance instance = instance("UpperBody", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, offered);
        // the montage's first slot is something else; the clip with root motion is on the second
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(
                        new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("idle", 0f, 1f))),
                        new MontageSlotTrack("UpperBody", List.of(new MontageSegment("offered", 0f, 1f)))),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        player.play(montage);
        frame(player, instance, 0.5f);

        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        assertEquals(2f, pose.tx(0), EPS);
        float[] delta = new float[4];
        assertFalse(player.consumeRootMotion(delta), "only slot 0 is extracted from");
    }

    @Test
    void aClipThatOffersItsRootMotionIsSampledInPlaceAndOneThatDoesNotKeepsTravelling() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Clip offered = new Clip("offered", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        Clip kept = new Clip("kept", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
        float[] delta = new float[4];

        AnimGraphInstance moving = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(moving, offered);
        player.play(montage("DefaultSlot", offered, INSTANT, INSTANT));
        frame(player, moving, 0.5f);
        LocalPose pose = new LocalPose(3);
        moving.evaluate(pose);
        assertEquals(0f, pose.tx(0), EPS); // stripped from the pose …
        assertTrue(player.consumeRootMotion(delta));
        assertEquals(2f, delta[0], EPS); // … and handed to the owner

        AnimGraphInstance still = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer keeper = attach(still, kept);
        keeper.play(montage("DefaultSlot", kept, INSTANT, INSTANT));
        frame(keeper, still, 0.5f);
        still.evaluate(pose);
        assertEquals(2f, pose.tx(0), EPS); // travels inside the pose
        assertFalse(keeper.consumeRootMotion(delta));
    }

    /**
     * The same clip, not offering its root motion but Force Root Lock: held at its first frame although
     * nothing takes its travel — Unreal's "extracting, or {@code bForceRootLock}". Its height with it.
     */
    @Test
    void aForceLockedClipThatDoesNotOfferItsRootMotionIsStillSampledInPlace() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Track climb = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 0f, 2f, 0f
        });
        Clip locked = new Clip(
                        "locked", 1f, false, new Track[] {climb}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withForceRootLock(true);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, locked);
        player.play(montage("DefaultSlot", locked, INSTANT, INSTANT));
        frame(player, instance, 0.5f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        assertEquals(0f, pose.tx(0), EPS, "the travel held");
        assertEquals(0f, pose.ty(0), EPS, "and the climb");
        assertFalse(player.consumeRootMotion(new float[4]), "and nothing moves the owner: it offers nothing");
    }

    /**
     * Offering its root motion and locked: the travel goes to the owner as ever, and the climb the pose kept —
     * which taking the travel does not touch — is held too.
     */
    @Test
    void aForceLockedClipThatOffersItsRootMotionHoldsItsClimbAsWell() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Track climb = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 0f, 2f, 0f
        });
        Clip offered = new Clip(
                        "offered", 1f, false, new Track[] {climb}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        LocalPose pose = new LocalPose(3);
        float[] delta = new float[4];

        AnimGraphInstance free = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer freePlayer = attach(free, offered);
        freePlayer.play(montage("DefaultSlot", offered, INSTANT, INSTANT));
        frame(freePlayer, free, 0.5f);
        free.evaluate(pose);
        assertEquals(1f, pose.ty(0), EPS, "the control: taken, unlocked, the pose still climbs");

        Clip locked = offered.withForceRootLock(true);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, locked);
        player.play(montage("DefaultSlot", locked, INSTANT, INSTANT));
        frame(player, instance, 0.5f);
        instance.evaluate(pose);
        assertEquals(0f, pose.ty(0), EPS, "the climb held");
        assertTrue(player.consumeRootMotion(delta));
        assertEquals(2f, delta[0], EPS, "the travel still the owner's");
    }
}
