package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.attach;
import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.frame;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Additive montages on a slot — design doc 30 §3.4, Unreal's two passes in
 * {@code FAnimInstanceProxy::SlotEvaluatePose} and {@code SlotEvaluatePoseWithBlendProfiles}.
 *
 * <p>Three joints, root → spine → arm, and the rig's bind pose puts the spine at x = 0.5 so that a
 * delta is not the same number as the clip's own value — see {@code AdditiveGraphTest} for why that
 * matters.
 */
class AdditiveSlotTest {

    private static final float EPS = 1e-3f;
    private static final String SLOT = MontageSlotTrack.DEFAULT_SLOT;

    private static Skeleton rig(BlendProfile... profiles) {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(1, 0.5f, 0f, 0f);
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(
                joints, bind, Arrays.stream(profiles).collect(Collectors.toMap(BlendProfile::name, p -> p)));
    }

    private static Track held(String joint, float x) {
        return new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            x, 0f, 0f, x, 0f, 0f
        });
    }

    private static Clip spineAt(String name, float x) {
        return new Clip(name, 1f, false, new Track[] {held("spine", x)}, Clip.NO_NOTIFIES, null);
    }

    private static Clip additiveSpine(String name, float x) {
        return spineAt(name, x).withAdditive(AdditiveSettings.againstRefPose());
    }

    /** One montage, one clip on the default slot, instant blend in. */
    private static Montage montage(Clip clip) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    private static Montage profiled(Clip clip, float blendIn, String profile) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, profile),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    private static AnimGraphInstance instance(Skeleton rig, Clip idle) {
        return instance(rig, idle, SLOT);
    }

    private static AnimGraphInstance instance(Skeleton rig, Clip idle, String slotName) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode slot = g.add(NodeTypeIds.SLOT, opts("slotName", slotName));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", slot, "source");
        g.wire(slot, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), rig, resolver(idle)).newInstance();
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    // ============================================================ the graph's pose survives

    /**
     * The whole point of an additive slot: the graph's pose is still there underneath.
     * A non-additive montage at full weight replaces the graph's 3 with its own 2; an additive one
     * adds its delta (2 − 0.5) to it, giving 4.5. A build that treated additive montages like
     * ordinary ones would answer 2 to both.
     */
    @Test
    void anAdditiveMontageAddsToTheGraphsPoseInsteadOfReplacingIt() {
        Skeleton rig = rig();
        Clip idle = spineAt("idle", 3f);
        AnimGraphInstance instance = instance(rig, idle);
        Clip punch = additiveSpine("punch", 2f);
        MontagePlayer player = attach(instance, punch);

        player.play(montage(punch));
        frame(player, instance, 0.1f);

        assertEquals(4.5f, spineX(instance), EPS, "3 + (2 - 0.5)");
    }

    @Test
    void thatSameMontageUnmarkedReplacesTheGraphsPose() {
        Skeleton rig = rig();
        AnimGraphInstance instance = instance(rig, spineAt("idle", 3f));
        Clip punch = spineAt("punch", 2f);
        MontagePlayer player = attach(instance, punch);

        player.play(montage(punch));
        frame(player, instance, 0.1f);

        assertEquals(2f, spineX(instance), EPS, "an ordinary montage at full weight is the pose");
    }

    /** An additive at half weight contributes half its delta and still leaves the graph whole. */
    @Test
    void anAdditiveBlendingInContributesAShareOfItsDeltaOnly() {
        Skeleton rig = rig();
        AnimGraphInstance instance = instance(rig, spineAt("idle", 3f));
        Clip punch = additiveSpine("punch", 2.5f);
        MontagePlayer player = attach(instance, punch);

        player.play(new Montage(
                "punch_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment("punch", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(1f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        frame(player, instance, 0.5f);

        assertEquals(4f, spineX(instance), EPS, "3 + (2.5 - 0.5) * 0.5 — the graph is not faded at all");
    }

    /**
     * Two additives stack — but at a slot total of 2 each is halved, like everything else
     * in Unreal's scalar path ({@code FAnimInstanceProxy::SlotEvaluatePose}). "Both in full" is what one
     * would expect of deltas and is not what Unreal does; the per-bone path is where additives
     * really do go un-normalised, and it says so itself.
     */
    @Test
    void twoAdditivesShareTheSlotsTotalWeight() {
        Skeleton rig = rig();
        AnimGraphInstance instance = instance(rig, spineAt("idle", 0f));
        Clip a = additiveSpine("a", 1.5f);
        Clip b = additiveSpine("b", 2.5f);
        MontagePlayer player = attach(instance, a, b);

        player.play(new Montage(
                "a_m",
                "groupA",
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment("a", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        player.play(new Montage(
                "b_m",
                "groupB",
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment("b", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        frame(player, instance, 0.1f);

        assertEquals(
                1.5f,
                spineX(instance),
                EPS,
                "deltas 1 and 2 on top of the graph's 0, each at half because the slot's total is 2");
    }

    /**
     * A non-additive and an additive together — and Unreal's arithmetic is surprising here:
     * the slot's total weight counts the additive too, so at a total of 2 every pose's weight is
     * halved ({@code FAnimInstanceProxy::SlotEvaluatePose}). The swing therefore only gets half the blend
     * against a source that kept half, and the delta lands at half strength on top.
     *
     * <p>Written down as the number it actually is rather than the number that reads nicer, because
     * this is exactly the kind of place where "fixing" it would silently diverge from Unreal.
     */
    @Test
    void anAdditiveLandsOnTopOfWhateverTheOrdinaryMontagesBlendedTo() {
        Skeleton rig = rig();
        AnimGraphInstance instance = instance(rig, spineAt("idle", 0f));
        Clip swing = spineAt("swing", 4f);
        Clip punch = additiveSpine("punch", 1.5f);
        MontagePlayer player = attach(instance, swing, punch);

        player.play(new Montage(
                "swing_m",
                "groupA",
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment("swing", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        player.play(new Montage(
                "punch_m",
                "groupB",
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment("punch", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        frame(player, instance, 0.1f);

        assertEquals(
                2.5f,
                spineX(instance),
                EPS,
                "total 2 halves everything: source 0.5 and swing 0.5 blend to 2, plus the delta of 1 at 0.5");
    }

    // ============================================================ with a blend profile

    /**
     * An additive under a per-bone table lands per bone: the spine's Time Factor of 0.5 puts
     * it twice as far through its blend as the arm, so it gets twice as much of the delta.
     */
    @Test
    void anAdditiveUnderAPerBoneTableLandsBoneByBone() {
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        Clip idle =
                new Clip("idle", 1f, false, new Track[] {held("spine", 0f), held("arm", 0f)}, Clip.NO_NOTIFIES, null);
        AnimGraphInstance instance = instance(rig, idle);
        Clip punch = new Clip(
                        "punch", 1f, false, new Track[] {held("spine", 4.5f), held("arm", 4f)}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.againstRefPose());
        MontagePlayer player = attach(instance, punch);

        player.play(profiled(punch, 1f, "UpperBody"));
        frame(player, instance, 0.25f);

        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        // spine delta 4.5 - 0.5 = 4 at weight 0.5; arm delta 4 - 0 = 4 at weight 0.25
        assertEquals(2f, pose.tx(1), EPS, "the profiled bone takes half the delta a quarter of the way in");
        assertEquals(1f, pose.tx(2), EPS, "the unprofiled one takes a quarter");
    }

    /**
     * A montage with two slot tracks of different kinds: the first track's clip is
     * ordinary and the second's is additive, and a Slot node on the second must read its own
     * track. Every other test here has one track, where "this slot's track" and "the montage's first
     * track" are the same thing — which is exactly how a mutation that read track 0 survived them.
     */
    @Test
    void aSlotReadsItsOwnTracksKindNotTheMontagesFirst() {
        Skeleton rig = rig();
        Clip ordinary = spineAt("swing", 4f);
        Clip additive = additiveSpine("punch", 2f);
        AnimGraphInstance instance = instance(rig, spineAt("idle", 3f), "Upper");
        MontagePlayer player = attach(instance, ordinary, additive);

        player.play(new Montage(
                "two_track",
                Montage.DEFAULT_GROUP,
                List.of(
                        new MontageSlotTrack(SLOT, List.of(new MontageSegment("swing", 0f, 1f))),
                        new MontageSlotTrack("Upper", List.of(new MontageSegment("punch", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES));
        frame(player, instance, 0.1f);

        assertEquals(
                4.5f,
                spineX(instance),
                EPS,
                "the Upper slot's own track is additive: the graph's 3 plus a delta of 2 - 0.5");
    }

    // ============================================================ root travel

    /** A punch whose root lunges two blocks a second along +Z, travel lifted into its track as the importer does. */
    private static Clip lungingPunch(boolean offered) {
        Track inPlace =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0f, 0f
                });
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0f, 2f
                });
        return new Clip(
                        "punch",
                        1f,
                        false,
                        new Track[] {inPlace, held("spine", 2f)},
                        Clip.NO_NOTIFIES,
                        new RootMotionTrack(travel, 1f))
                .withAdditive(AdditiveSettings.againstRefPose())
                .withRootMotionEnabled(offered);
    }

    /**
     * An additive montage's travel follows an ordinary montage clip's rule: it stays in the delta unless the first
     * track takes it as movement. Not offered, the lunge moves the graph's root in the pose; it used to be lifted out
     * whatever the flag.
     */
    @Test
    void anAdditiveMontagesTravelStaysInItsDeltaUnlessTheMontageTakesIt() {
        for (boolean offered : new boolean[] {false, true}) {
            Skeleton rig = rig();
            AnimGraphInstance instance = instance(rig, spineAt("idle", 3f));
            Clip punch = lungingPunch(offered);
            MontagePlayer player = attach(instance, punch);
            player.play(montage(punch));
            frame(player, instance, 0.5f);

            LocalPose pose = new LocalPose(3);
            instance.evaluate(pose);
            assertEquals(4.5f, pose.tx(1), EPS, "offered " + offered + ": the punch plays");
            assertEquals(offered ? 0f : 1f, pose.tz(0), EPS, "offered " + offered + ": the lunge in the pose");
        }
    }

    // ============================================================ the server's graph-less path

    /** The same additive, laid over the bind pose with no graph — {@link MontagePose}. */
    @Test
    void theServersGraphlessPoseAddsTheDeltaToTheBindPose() {
        Skeleton rig = rig();
        Clip punch = additiveSpine("punch", 2f);
        MontagePlayer player = new MontagePlayer(resolver(punch));
        player.play(montage(punch));
        player.advance(0.1f);

        LocalPose out = new LocalPose(3);
        MontagePose.Cache cache = new MontagePose.Cache();
        boolean any = MontagePose.evaluate(player, rig, RootMotionMode.IGNORE_ROOT_MOTION, out, cache);

        assertTrue(any, "an additive montage is still a contribution");
        assertEquals(2f, out.tx(1), EPS, "the bind pose's 0.5 plus the delta of 2 - 0.5");
    }

    @Test
    void theServersPoseKeepsTheBindPoseWhereAnAdditiveSaysNothing() {
        Skeleton rig = rig();
        Clip punch = additiveSpine("punch", 2f);
        MontagePlayer player = new MontagePlayer(resolver(punch));
        player.play(montage(punch));
        player.advance(0.1f);

        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, rig, RootMotionMode.IGNORE_ROOT_MOTION, out, new MontagePose.Cache());

        assertEquals(0f, out.tx(0), EPS, "the root is not in the clip and not in the bind pose either");
    }

    // ============================================================ curves

    /**
     * An additive segment's curves are deltas, as its pose is and as a Sequence Player's are: a curve reading 0.2 on
     * the base frame and 0.6 now contributes 0.4. Sampled as plain values it said 0.6.
     */
    @Test
    void anAdditiveMontagesCurvesAreDeltasAgainstItsBase() {
        Skeleton rig = rig();
        AnimGraphInstance instance = instance(rig, spineAt("idle", 3f));
        Clip punch = new Clip(
                        "punch",
                        1f,
                        false,
                        new Track[] {held("spine", 2f)},
                        Clip.NO_NOTIFIES,
                        new ClipCurve[] {
                            new ClipCurve("Recoil", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0.2f, 1f})
                        },
                        null)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.LOCAL_ANIM_FRAME, "", 0));
        MontagePlayer player = attach(instance, punch);

        player.play(montage(punch));
        frame(player, instance, 0.5f);

        assertEquals(0.4f, instance.curveValue("Recoil"), EPS, "0.6 now − 0.2 on the base frame");
    }

    /**
     * Two Slot nodes for one slot, each in a branch of a blend, say a montage's own curve once between them: each
     * contributes its branch's share. Chained one into the other with an additive montage, the curve does come out
     * twice, and the additive pose is applied twice as well: the compiler warns about that graph (below), as Unreal
     * does.
     */
    @Test
    void twoSlotNodesInTheBranchesOfABlendSayAMontagesCurveOnce() {
        Skeleton rig = rig();
        for (boolean additive : new boolean[] {false, true}) {
            Clip idle = spineAt("idle", 3f);
            GB g = new GB(IRGraph.ANIMGRAPH);
            IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
            IRNode a = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
            IRNode b = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
            IRNode blend = g.add(NodeTypeIds.BLEND, opts("pin.alpha", 0.5f));
            g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name())), "pose", a, "source");
            g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name())), "pose", b, "source");
            g.wire(a, "pose", blend, "a");
            g.wire(b, "pose", blend, "b");
            g.wire(blend, "pose", out, "result");
            AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(g.build()), rig, resolver(idle))
                    .newInstance();
            Clip punch = additive ? additiveSpine("punch", 2f) : spineAt("punch", 2f);
            MontagePlayer player = attach(instance, punch);
            player.play(hitMontage(punch));
            frame(player, instance, 0.1f);
            assertEquals(1f, instance.curveValue("Hit"), EPS, "additive " + additive + ": once, not once per slot");
        }
    }

    /**
     * The base and the layer of a Layered Blend Per Bone, each a Slot node for the same slot: the layer's Override (the
     * node's default curve blend, Unreal's) sets the montage's curve rather than adding it to the base's. It used to
     * sum to 2.
     */
    @Test
    void twoSlotNodesUnderALayeredBlendSayAMontagesCurveOnce() {
        Skeleton rig = rig();
        Clip idle = spineAt("idle", 3f);
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode a = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
        IRNode b = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
        IRNode layered = g.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts("layers", 1, "layer0.bones", new String[] {"spine"}, "layer0.depths", new int[] {0}));
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name())), "pose", a, "source");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name())), "pose", b, "source");
        g.wire(a, "pose", layered, "base");
        g.wire(b, "pose", layered, "blend0");
        g.wire(layered, "pose", out, "result");
        AnimGraphInstance instance =
                AnimGraphBinding.bind(compileOk(g.build()), rig, resolver(idle)).newInstance();
        Clip punch = spineAt("punch", 2f);
        MontagePlayer player = attach(instance, punch);
        player.play(hitMontage(punch));
        frame(player, instance, 0.1f);

        assertEquals(2f, spineX(instance), EPS, "the montage plays");
        assertEquals(1f, instance.curveValue("Hit"), EPS, "once, not once per slot");
    }

    /** Unreal's "SLOTNODE … already exists. Remove duplicates": on the second Slot node, and only for one name. */
    @Test
    void aSecondSlotNodeForTheSameSlotIsWarnedAbout() {
        for (String second : new String[] {SLOT, "UpperBody"}) {
            GB g = new GB(IRGraph.ANIMGRAPH);
            IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
            IRNode a = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
            IRNode b = g.add(NodeTypeIds.SLOT, opts("slotName", second));
            g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle")), "pose", a, "source");
            g.wire(a, "pose", b, "source");
            g.wire(b, "pose", out, "result");
            CompileResult result = AnimGraphCompiler.compile(g.build());

            assertTrue(result.success(), "a warning, not an error");
            List<CompileMessage> warned = result.report().messages().stream()
                    .filter(m -> m.text().contains("already plays slot"))
                    .toList();
            if (SLOT.equals(second)) {
                assertEquals(
                        1, warned.size(), () -> "messages = " + result.report().messages());
                assertEquals(CompileMessage.Severity.WARNING, warned.getFirst().severity());
                assertTrue(warned.getFirst().text().contains("'" + SLOT + "'"));
            } else {
                assertTrue(
                        warned.isEmpty(),
                        () -> "two names, no warning: " + result.report().messages());
            }
        }
    }

    private static Montage hitMontage(Clip clip) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment(clip.name(), 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES,
                new NotifyTrack[0],
                new ClipCurve[] {new ClipCurve("Hit", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {1f, 1f})
                });
    }
}
