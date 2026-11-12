package com.lowdragmc.entitystudio.core.skeleton;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link BlendProfile}: what an unlisted bone is worth, what a subtree means, and what order does. */
class BlendProfileTest {

    /**
     * A humanoid-shaped rig, deep enough that "the whole arm" and "the arm without the hand" are
     * different answers — which is the whole reason entry order exists.
     *
     * <pre>
     * root ─ pelvis ─ spine ─ chest ─┬─ neck ─ head
     *                                ├─ arm_l ─ forearm_l ─ hand_l
     *                                └─ arm_r ─ forearm_r ─ hand_r
     * </pre>
     */
    private static Joint[] humanoidJoints() {
        String[] names = {
            "root",
            "pelvis",
            "spine",
            "chest",
            "neck",
            "head",
            "arm_l",
            "forearm_l",
            "hand_l",
            "arm_r",
            "forearm_r",
            "hand_r"
        };
        int[] parents = {-1, 0, 1, 2, 3, 4, 3, 6, 7, 3, 9, 10};
        Joint[] joints = new Joint[names.length];
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], parents[i]);
        }
        return joints;
    }

    private static Skeleton humanoid() {
        Joint[] joints = humanoidJoints();
        return new Skeleton(joints, new LocalPose(joints.length));
    }

    private static float weightOf(Skeleton skeleton, float[] weights, String bone) {
        int index = skeleton.indexOf(bone);
        assertTrue(index >= 0, bone + " should be on the test rig");
        return weights[index];
    }

    private static BlendProfile profile(BlendProfileMode mode, BlendProfile.Entry... entries) {
        return new BlendProfile("test", mode, List.of(entries));
    }

    // ------------------------------------------------------------------ defaults

    @Test
    void aMaskLeavesEveryUnlistedBoneAtZero() {
        Skeleton skeleton = humanoid();
        float[] weights = profile(BlendProfileMode.BLEND_MASK, new BlendProfile.Entry("chest", 1f, false))
                .expand(skeleton, null);
        assertEquals(1f, weightOf(skeleton, weights, "chest"));
        // the point: a mask names what is IN, so everything else has to be out
        assertEquals(0f, weightOf(skeleton, weights, "root"));
        assertEquals(0f, weightOf(skeleton, weights, "hand_l"));
    }

    @Test
    void aTransitionProfileLeavesEveryUnlistedBoneAtOne() {
        Skeleton skeleton = humanoid();
        for (BlendProfileMode mode : List.of(BlendProfileMode.TIME_FACTOR, BlendProfileMode.WEIGHT_FACTOR)) {
            float[] weights =
                    profile(mode, new BlendProfile.Entry("chest", 0.5f, false)).expand(skeleton, null);
            assertEquals(0.5f, weightOf(skeleton, weights, "chest"), mode + " honours its entry");
            // ⚠️ The opposite default from a mask, and the reason: a bone nobody mentioned should
            // cross-fade exactly as it would with no profile at all.
            assertEquals(1f, weightOf(skeleton, weights, "root"), mode + " leaves the rest alone");
            assertEquals(1f, weightOf(skeleton, weights, "hand_l"), mode + " leaves the rest alone");
        }
    }

    // ------------------------------------------------------------------ subtrees

    @Test
    void includeChildrenReachesEveryDescendantAndNothingElse() {
        Skeleton skeleton = humanoid();
        float[] weights = profile(BlendProfileMode.BLEND_MASK, new BlendProfile.Entry("arm_l", 1f, true))
                .expand(skeleton, null);
        assertEquals(1f, weightOf(skeleton, weights, "arm_l"));
        assertEquals(1f, weightOf(skeleton, weights, "forearm_l"));
        assertEquals(1f, weightOf(skeleton, weights, "hand_l"));
        // the OTHER arm hangs off the same parent, so a sloppy "everything after this index" walk
        // would take it too
        assertEquals(0f, weightOf(skeleton, weights, "arm_r"));
        assertEquals(0f, weightOf(skeleton, weights, "forearm_r"));
        assertEquals(0f, weightOf(skeleton, weights, "chest"));
    }

    @Test
    void withoutIncludeChildrenOnlyTheBoneItselfMoves() {
        Skeleton skeleton = humanoid();
        float[] weights = profile(BlendProfileMode.BLEND_MASK, new BlendProfile.Entry("arm_l", 1f, false))
                .expand(skeleton, null);
        assertEquals(1f, weightOf(skeleton, weights, "arm_l"));
        assertEquals(0f, weightOf(skeleton, weights, "forearm_l"));
    }

    // ------------------------------------------------------------------ order

    @Test
    void aLaterEntryWinsWhereItOverlapsAnEarlierOne() {
        Skeleton skeleton = humanoid();
        // "the whole left arm, but not the hand" — the shape order exists for
        float[] weights = profile(
                        BlendProfileMode.BLEND_MASK,
                        new BlendProfile.Entry("arm_l", 1f, true),
                        new BlendProfile.Entry("hand_l", 0f, true))
                .expand(skeleton, null);
        assertEquals(1f, weightOf(skeleton, weights, "arm_l"));
        assertEquals(1f, weightOf(skeleton, weights, "forearm_l"));
        assertEquals(0f, weightOf(skeleton, weights, "hand_l"));
    }

    @Test
    void reversingTheEntriesReversesTheAnswer() {
        Skeleton skeleton = humanoid();
        // ⚠️ The same two entries the other way round: the arm now overwrites the exclusion. If this
        // ever stops differing, order has stopped being honoured and every "except the hand" mask in
        // the library silently gained a hand.
        float[] weights = profile(
                        BlendProfileMode.BLEND_MASK,
                        new BlendProfile.Entry("hand_l", 0f, true),
                        new BlendProfile.Entry("arm_l", 1f, true))
                .expand(skeleton, null);
        assertEquals(1f, weightOf(skeleton, weights, "hand_l"));
    }

    // ------------------------------------------------------------------ unresolved bones

    @Test
    void aBoneTheRigDoesNotHaveIsReportedAndSkipped() {
        Skeleton skeleton = humanoid();
        List<String> diagnostics = new ArrayList<>();
        float[] weights = profile(
                        BlendProfileMode.BLEND_MASK,
                        new BlendProfile.Entry("tail_01", 1f, true),
                        new BlendProfile.Entry("arm_l", 1f, true))
                .expand(skeleton, diagnostics::add);
        assertEquals(1, diagnostics.size(), () -> "diagnostics = " + diagnostics);
        assertTrue(diagnostics.get(0).contains("tail_01"), () -> diagnostics.get(0));
        // and the entries it COULD resolve still worked — a profile authored for a longer rig is a
        // partially-correct answer, not a broken one
        assertEquals(1f, weightOf(skeleton, weights, "arm_l"));
    }

    @Test
    void anEmptyProfileIsTheModesDefaultEverywhere() {
        Skeleton skeleton = humanoid();
        float[] mask = BlendProfile.empty("m", BlendProfileMode.BLEND_MASK).expand(skeleton, null);
        float[] time = BlendProfile.empty("t", BlendProfileMode.TIME_FACTOR).expand(skeleton, null);
        assertEquals(skeleton.jointCount(), mask.length);
        for (int i = 0; i < mask.length; i++) {
            assertEquals(0f, mask[i]);
            assertEquals(1f, time[i]);
        }
    }

    // ------------------------------------------------------------------ codec
    //
    // The tables ride inside the skeleton, so the round trip is the skeleton's — which is also the
    // only way they can be written, and therefore the only round trip worth asserting.

    private static Skeleton roundTrip(Skeleton skeleton) {
        return SkeletonCodec.read(SkeletonCodec.write(skeleton));
    }

    private static Skeleton carrying(BlendProfile... all) {
        Map<String, BlendProfile> byName = new LinkedHashMap<>();
        for (BlendProfile profile : all) {
            byName.put(profile.name(), profile);
        }
        return new Skeleton(humanoidJoints(), new LocalPose(humanoidJoints().length), byName);
    }

    @Test
    void theCodecRoundTripsEverythingIncludingOrder() {
        BlendProfile before = new BlendProfile(
                "Upper Body",
                BlendProfileMode.WEIGHT_FACTOR,
                List.of(
                        new BlendProfile.Entry("arm_l", 2f, true),
                        new BlendProfile.Entry("hand_l", 0.25f, false),
                        new BlendProfile.Entry("arm_l", 0.5f, false)));
        Skeleton after = roundTrip(carrying(before));
        BlendProfile read = after.profile("Upper Body");
        assertTrue(read != null, "the table came back");
        assertEquals(before.mode(), read.mode());
        // ⚠️ Asserted as a LIST, duplicate bone name and all. A map-shaped codec would round-trip
        // every value here and still be wrong: the third entry has to stay third, and has to stay.
        assertEquals(before.entries(), read.entries());
    }

    @Test
    void severalTablesRoundTripInTheOrderTheyWereAuthored() {
        Skeleton after = roundTrip(carrying(
                BlendProfile.empty("First", BlendProfileMode.BLEND_MASK),
                BlendProfile.empty("Second", BlendProfileMode.TIME_FACTOR),
                BlendProfile.empty("Third", BlendProfileMode.WEIGHT_FACTOR)));
        // the editor lists them and an author navigates by that list, so the order is part of the file
        assertEquals(
                List.of("First", "Second", "Third"),
                List.copyOf(after.profiles().keySet()));
        assertEquals(BlendProfileMode.TIME_FACTOR, after.profile("Second").mode());
    }

    @Test
    void aRigWithNoTablesRoundTripsWithNone() {
        Skeleton bare = new Skeleton(humanoidJoints(), new LocalPose(humanoidJoints().length));
        Skeleton after = roundTrip(bare);
        assertTrue(after.profiles().isEmpty());
        assertEquals(bare.jointCount(), after.jointCount());
    }

    /**
     * The preview model left the rig for the editor's sidecar. The codec writes no trace of it, and
     * a file from before — which carries one — still opens with its tables; the editor reads that
     * key once for migration ({@code PreviewSubjects.legacySourceOf}), not this codec.
     */
    @Test
    void thePreviewModelIsNoLongerPartOfTheRigAndAnOldFileStillOpens() {
        Skeleton rig = carrying(BlendProfile.empty("Mask", BlendProfileMode.BLEND_MASK));
        var written = SkeletonCodec.write(rig);
        assertTrue(!written.contains("previewSource"), "nothing editor-only is written");

        written.putString("previewSource", "file(./model.glb)");
        Skeleton after = SkeletonCodec.read(written);
        assertEquals(rig.jointCount(), after.jointCount());
        assertTrue(after.profile("Mask") != null, "the tables beside the old key still read");
        assertTrue(!SkeletonCodec.write(after).contains("previewSource"), "and it is not carried forward");
    }

    @Test
    void theCodecDropsAnUnnamedEntryRatherThanCarryingOneThatCanNeverResolve() {
        Skeleton after = roundTrip(carrying(new BlendProfile(
                "p",
                BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("", 1f, false), new BlendProfile.Entry("arm_l", 1f, false)))));
        BlendProfile read = after.profile("p");
        assertEquals(1, read.entries().size());
        assertEquals("arm_l", read.entries().get(0).bone());
    }

    @Test
    void anUnknownModeReadsAsTheOneThatChangesNothing() {
        var tag = SkeletonCodec.write(carrying(BlendProfile.empty("p", BlendProfileMode.TIME_FACTOR)));
        tag.getList("profiles", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0)
                .putString("mode", "SOME_MODE_FROM_A_LATER_BUILD");
        // BLEND_MASK's default is 0, i.e. "this table affects no bone" — the only honest answer for
        // one nobody can interpret
        assertEquals(
                BlendProfileMode.BLEND_MASK,
                SkeletonCodec.read(tag).profile("p").mode());
    }

    // ------------------------------------------------------------------ scaleOf

    @Test
    void scaleOfReportsTheLastEntryForABoneAndTheDefaultForTheRest() {
        BlendProfile p = profile(
                BlendProfileMode.BLEND_MASK,
                new BlendProfile.Entry("arm_l", 1f, false),
                new BlendProfile.Entry("arm_l", 0.3f, false));
        assertEquals(0.3f, p.scaleOf("arm_l"));
        assertEquals(0f, p.scaleOf("head"));
        assertFalse(p.entries().isEmpty());
    }

    @Test
    void expandingIsIndependentOfTheJointCountOfTheRigItIsGiven() {
        // the same profile against two rigs, one of which simply has more bones after the ones it
        // names — the case a shared mask exists for
        Skeleton small = new Skeleton(new Joint[] {new Joint("root", -1), new Joint("arm_l", 0)}, new LocalPose(2));
        float[] weights = profile(BlendProfileMode.BLEND_MASK, new BlendProfile.Entry("arm_l", 1f, true))
                .expand(small, null);
        assertArrayEquals(new float[] {0f, 1f}, weights);
    }
}
