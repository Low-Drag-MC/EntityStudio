package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.attach;
import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.frame;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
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
 * <b>A montage blending in under a per-bone table</b>, through the slot node (doc 24 §4.15) —
 * Unreal's {@code SlotEvaluatePoseWithBlendProfiles}.
 *
 * <p>Three joints, root → spine → arm. The montage's clip puts <b>both</b> the spine and the arm at
 * x = 2 and the graph underneath holds both at 0, so each joint's x <i>is</i> how far that joint has
 * blended — which is the only way to see a per-bone blend at all.
 */
class MontageBlendProfileSlotTest {

    private static final float EPS = 1e-3f;
    private static final String SLOT = "DefaultSlot";

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output}, bound to {@code rig}. */
    private static AnimGraphInstance instance(Skeleton rig, Clip idle) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode slot = g.add(NodeTypeIds.SLOT, opts("slotName", SLOT));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", slot, "source");
        g.wire(slot, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), rig, resolver(idle)).newInstance();
    }

    private static Skeleton rig(BlendProfile... profiles) {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(
                joints,
                new LocalPose(3),
                Arrays.stream(profiles).collect(Collectors.toMap(BlendProfile::name, p -> p)));
    }

    /** A clip holding both the spine and the arm at {@code x} for a second. */
    private static Clip spineAndArm(String name, float x) {
        return new Clip(name, 1f, false, new Track[] {held("spine", x), held("arm", x)}, Clip.NO_NOTIFIES, null);
    }

    private static Track held(String joint, float x) {
        return new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            x, 0f, 0f, x, 0f, 0f
        });
    }

    private static Montage profiled(Clip clip, float blendIn, String profile) {
        return grouped(clip, Montage.DEFAULT_GROUP, profile, blendIn);
    }

    private static Montage grouped(Clip clip, String group, String profile) {
        return grouped(clip, group, profile, 1f);
    }

    private static Montage grouped(Clip clip, String group, String profile, float blendIn) {
        return new Montage(
                clip.name() + "_m",
                group,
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

    /** A montage that names the same table on the way in and on the way out — see the reversal test. */
    private static Montage profiledBothWays(Clip clip, float blend, String profile) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(blend, AlphaBlendOption.LINEAR, profile),
                new MontageBlend(blend, AlphaBlendOption.LINEAR, profile),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    private static float x(AnimGraphInstance instance, int joint) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(joint);
    }

    /**
     * A Time Factor of 0.5 on the spine: it runs the whole blend in half the time, so a quarter of
     * the way through a one-second blend it is half way there while the arm is a quarter.
     */
    @Test
    void theProfiledBonesAreFurtherThroughTheBlendThanTheRest() {
        Clip swing = spineAndArm("swing", 2f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 1f, "UpperBody"));
        frame(player, instance, 0.25f);

        assertEquals(0.5f, x(instance, 2), EPS, "the arm blends with the montage");
        assertEquals(1f, x(instance, 1), EPS, "the spine is twice as far along");
    }

    /**
     * ⚠️ <b>The snapshot has to carry which easing the blend uses</b>, because the bone's own alpha
     * is the blend's divided and then eased <i>again</i>.
     *
     * <p>Every other fixture here lands the profiled bone on a divided alpha of 0.5, where LINEAR and
     * the {@code HERMITE_CUBIC} default agree exactly — which is how a snapshot that forgot to copy
     * the option would pass all of them. A sixth of the way in puts the bone at 0.3, where they do
     * not: LINEAR says 0.3 and the default says 0.216.
     */
    @Test
    void theSnapshotCarriesWhichEasingTheBlendUses() {
        Clip swing = spineAndArm("swing", 2f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 1f, "UpperBody"));
        frame(player, instance, 0.15f);

        assertEquals(2f * 0.3f, x(instance, 1), EPS, "the bone's own alpha, eased the blend's way");
        assertEquals(2f * 0.15f, x(instance, 2), EPS, "and the montage's own weight everywhere else");
    }

    /**
     * ⚠️ <b>A blend that reverses mid-flight does not jump.</b> Stopping a montage restarts its
     * blend's alpha at 0, so a Time Factor bone would read "nothing has happened yet" and snap back
     * to the pose underneath — unless the alpha the blend turned around from came with it
     * ({@code MontageInstance.blendStartAlpha}). Every other test here plays from a standstill,
     * where that number is 0 and cannot be told from a missing one.
     *
     * <p>⚠️⚠️ The montage names the table on <b>both</b> of its blends, and that is not incidental:
     * a blend out that names none turns the per-bone path off on the frame it starts, and every bone
     * the table had run ahead drops to the montage's scalar weight in one frame. Unreal does exactly
     * the same ({@code ActiveBlendProfile = InBlendOutSettings.BlendProfile}, null when the asset has
     * no {@code BlendProfileOut}) — so "set both, or accept the pop" is an authoring rule, not a bug.
     */
    @Test
    void aBoneDoesNotJumpWhenTheBlendReversesMidFlight() {
        Clip swing = spineAndArm("swing", 2f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.4f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);
        Montage montage = profiledBothWays(swing, 1f, "UpperBody");

        player.play(montage);
        frame(player, instance, 0.5f);
        assertEquals(2f, x(instance, 1), EPS, "the spine is there already, half way through the blend");

        // and now it is asked to leave, over its own second: the spine must stay where it was
        player.stop(1f, montage);
        frame(player, instance, 0f);

        assertEquals(2f, x(instance, 1), 0.01f, "no snap back on the frame the blend turned around");
    }

    /**
     * ⚠️ <b>Whose profile a blend-out runs under.</b> A montage pushed out by another of its own
     * group blends out under the <b>new</b> montage's blend in — that is the blend the two share —
     * and nothing else in this file plays two montages of one group.
     */
    @Test
    void aMontagePushedOutOfItsGroupBlendsOutUnderTheNewMontagesProfile() {
        Clip first = spineAndArm("first", 2f);
        Clip second = spineAndArm("second", 5f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, first, second);

        int pushed = player.play(profiled(first, 0f, ""));
        frame(player, instance, 0.1f);
        assertEquals("", player.instance(pushed).activeBlendProfile(), "it named none of its own");

        player.play(profiled(second, 0.5f, "UpperBody"));

        assertEquals(
                "UpperBody",
                player.instance(pushed).activeBlendProfile(),
                "and blends out under the one that pushed it");
    }

    /** And once the blend is over every bone is at the montage, profile or no profile. */
    @Test
    void theProfileIsGoneOnceTheBlendIsDone() {
        Clip swing = spineAndArm("swing", 2f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 0.5f, "UpperBody"));
        frame(player, instance, 0.6f);

        assertEquals(2f, x(instance, 1), EPS);
        assertEquals(2f, x(instance, 2), EPS);
        assertEquals(
                "",
                player.instances().get(0).activeBlendProfile(),
                "and the instance has dropped it, so nothing pays for it any more");
    }

    /** A Weight Factor scales the weight itself rather than the time — twice as far in, no sooner. */
    @Test
    void aWeightFactorScalesHowFarTheBoneComesRatherThanWhen() {
        Clip swing = spineAndArm("swing", 2f);
        Skeleton rig = rig(new BlendProfile(
                "Harder", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("spine", 2f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 1f, "Harder"));
        frame(player, instance, 0.25f);

        assertEquals(0.5f, x(instance, 2), EPS);
        assertEquals(1f, x(instance, 1), EPS, "0.25 × 2 of the way there");
    }

    /**
     * ⚠️ A montage that names <b>no</b> profile blends every bone alike — the case every montage
     * there has ever been is, and the one that must not change.
     */
    @Test
    void withoutAProfileEveryBoneBlendsAlike() {
        Clip swing = spineAndArm("swing", 2f);
        AnimGraphInstance instance = instance(rig(), spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 1f, ""));
        frame(player, instance, 0.25f);

        assertEquals(0.5f, x(instance, 1), EPS);
        assertEquals(0.5f, x(instance, 2), EPS);
    }

    /**
     * <b>A profiled montage and a plain one on the same slot</b> — the case the per-bone table has to
     * hold <i>both</i> of them for.
     *
     * <p>⚠️ Unreal fills a profileless montage's whole row with its scalar weight
     * ({@code AnimInstanceProxy.cpp:1668-1674}) rather than leaving it out, and this is why: the two
     * are normalised against each other <b>bone by bone</b>. Leave the plain one out and it stops
     * contributing to the joints the other one scales — the profile would silently mute it.
     */
    @Test
    void aPlainMontageIsNormalisedAgainstAProfiledOneBoneByBone() {
        Clip near = spineAndArm("near", 2f);
        Clip far = spineAndArm("far", 10f);
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        AnimGraphInstance instance = instance(rig, spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, near, far);

        // separate groups, or the second play would stop the first
        player.play(grouped(near, "GroupA", "UpperBody"));
        player.play(grouped(far, "GroupB", ""));
        frame(player, instance, 0.25f);

        // the arm: both at 0.25, so the graph keeps 0.5 — 0.25×2 + 0.25×10
        assertEquals(3f, x(instance, 2), EPS);
        // the spine: the profiled one is at 0.5 there, so the graph keeps only 0.25 — and the plain
        // montage still gets its own 0.25 of the joint
        assertEquals(3.5f, x(instance, 1), EPS);
    }

    /**
     * ⚠️ A name the rig has never heard of blends as if there were no profile, rather than freezing
     * the bones it cannot resolve: a montage authored against one rig and played on another is an
     * ordinary thing to have done.
     */
    @Test
    void aProfileTheRigDoesNotHaveIsNotAProfile() {
        Clip swing = spineAndArm("swing", 2f);
        AnimGraphInstance instance = instance(rig(), spineAndArm("idle", 0f));
        MontagePlayer player = attach(instance, swing);

        player.play(profiled(swing, 1f, "NotHere"));
        frame(player, instance, 0.25f);

        assertEquals(0.5f, x(instance, 1), EPS);
        assertEquals(0.5f, x(instance, 2), EPS);
    }
}
