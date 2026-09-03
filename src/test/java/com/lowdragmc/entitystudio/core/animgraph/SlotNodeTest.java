package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.constX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.linearX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Slot node reading a {@link MontagePlayer}'s snapshot (doc 24 §4.3, §4.9.2). */
class SlotNodeTest {

    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");

    /** {@code SequencePlayer(idle) → Slot(slot) → Output}. */
    static AnimGraphInstance instance(String slot, Clip idle) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode slotNode = g.add(NodeTypeIds.SLOT, opts("slotName", slot));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", slotNode, "source");
        g.wire(slotNode, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(idle)).newInstance();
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
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(idle)).newInstance();
    }

    static Montage montage(String slot, Clip clip, MontageBlend in, MontageBlend out, NotifyEvent... notifies) {
        return new Montage("m", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(), in, out, -1f, true, "", 0, notifies);
    }

    static MontagePlayer attach(AnimGraphInstance instance, Clip... montageClips) {
        MontagePlayer player = new MontagePlayer(resolver(montageClips));
        instance.setMontagePlayer(player);
        player.setNotifySink(instance::deliverNotify);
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
        frame(player, instance, 0.25f);                     // weight 0.5, position 0.25 → clip x 2.5
        assertEquals(0.5f * 1f + 0.5f * 2.5f, spineX(instance), EPS);

        frame(player, instance, 0.25f);                     // weight 1, position 0.5 → x 5
        assertEquals(5f, spineX(instance), EPS);
    }

    @Test
    void aMontageOnAnotherSlotLeavesThisOneAlone() {
        Clip swing = linearX("swing", "spine", 0f, 10f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(montage("UpperBody", swing, INSTANT, INSTANT));
        frame(player, instance, 0.25f);
        assertEquals(1f, spineX(instance), EPS);
        // ⚠️ Relevance is the SLOT's weight, which is Unreal's SlotNodeWeight — so the node on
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
        Montage upper = new Montage("upper_m", "Upper",
                List.of(new MontageSlotTrack("UpperBody", List.of(new MontageSegment("upper", 0f, 1f)))),
                Montage.defaultSections(), INSTANT, INSTANT, -1f, true, "", 0, Clip.NO_NOTIFIES);
        Montage lower = new Montage("lower_m", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("lower", 0f, 1f)))),
                Montage.defaultSections(), new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""), INSTANT,
                -1f, true, "", 0, Clip.NO_NOTIFIES);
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
        assertEquals(7f, spineX(instance), EPS);            // the montage, fully

        player.terminateAll();
        frame(player, instance, 0.25f);
        assertEquals(0.5f, spineX(instance), EPS);          // the source only advanced when it had weight
    }

    @Test
    void queuedNotifiesJoinTheGraphsDispatchAndBranchingPointsArriveDuringTheAdvance() {
        Clip swing = constX("swing", "spine", 7f, 1f, false);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        List<String> seen = new ArrayList<>();
        instance.addNotifyListener(fire -> seen.add(fire.phase() + ":" + fire.name() + "#" + fire.ref().montageInstanceId()));
        Montage montage = montage("DefaultSlot", swing, INSTANT, INSTANT,
                NotifyEvent.point(0.1f, "Queued"),
                NotifyEvent.point(0.2f, "Branch").withTickType(NotifyTickType.BRANCHING_POINT));

        int id = player.play(montage);
        player.advance(0.25f);
        assertEquals(List.of("POINT:Branch#" + id), seen);  // synchronous, before any dispatch
        assertEquals(1, player.notifyQueue().size());

        player.snapshotForEvaluation();
        instance.update(0.25f);
        instance.dispatchNotifies(0.25f);
        assertEquals(List.of("POINT:Branch#" + id, "POINT:Queued#" + id), seen);
        assertTrue(player.notifyQueue().isEmpty());
        assertTrue(instance.notifyQueue().isEmpty());
    }

    @Test
    void aMontageClipsCurvesFlowIntoTheGraphsCurveTableByWeight() {
        ClipCurve speed = new ClipCurve("Speed", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{2f, 2f});
        Clip swing = new Clip("swing", 1f, false, new Track[0], Clip.NO_NOTIFIES, new ClipCurve[]{speed}, null);
        AnimGraphInstance instance = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, swing);
        player.play(montage("DefaultSlot", swing, new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""), INSTANT));
        frame(player, instance, 0.25f);                     // weight 0.5
        assertEquals(1f, instance.curveValue("Speed"), EPS);
        frame(player, instance, 0.25f);                     // weight 1
        assertEquals(2f, instance.curveValue("Speed"), EPS);
    }

    /**
     * ⚠️ Only the FIRST slot track's travel is taken as movement ({@code ExtractRootMotionFromTrackRange}),
     * so only that slot may strip it from the pose. Stripping it everywhere lost a second slot's
     * travel completely: not in the pose, and not on the owner either.
     */
    @Test
    void aRootMotionClipOnASecondSlotKeepsItsTravelInThePose() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 4f, 0f, 0f});
        Clip offered = new Clip("offered", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        AnimGraphInstance instance = instance("UpperBody", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer player = attach(instance, offered);
        // the montage's first slot is something else; the clip with root motion is on the second
        Montage montage = new Montage("m", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("idle", 0f, 1f))),
                        new MontageSlotTrack("UpperBody", List.of(new MontageSegment("offered", 0f, 1f)))),
                Montage.defaultSections(), INSTANT, INSTANT, -1f, true, "", 0, Clip.NO_NOTIFIES);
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
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 4f, 0f, 0f});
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
        assertEquals(0f, pose.tx(0), EPS);                  // stripped from the pose …
        assertTrue(player.consumeRootMotion(delta));
        assertEquals(2f, delta[0], EPS);                    // … and handed to the owner

        AnimGraphInstance still = instance("DefaultSlot", constX("idle", "spine", 1f, 1f, true));
        MontagePlayer keeper = attach(still, kept);
        keeper.play(montage("DefaultSlot", kept, INSTANT, INSTANT));
        frame(keeper, still, 0.5f);
        still.evaluate(pose);
        assertEquals(2f, pose.tx(0), EPS);                  // travels inside the pose
        assertFalse(keeper.consumeRootMotion(delta));
    }
}
