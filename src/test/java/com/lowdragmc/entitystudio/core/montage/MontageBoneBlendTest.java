package com.lowdragmc.entitystudio.core.montage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What a montage's blend profile does to one bone (doc 24 §4.15) — Unreal's
 * {@code UBlendProfile::CalculateBoneWeight} and the per-bone normalisation around it.
 *
 * <p>The numbers are pinned with {@link AlphaBlendOption#LINEAR} on purpose: the easing is then the
 * identity, so every expectation below is arithmetic anyone can check by hand, and the one test
 * that cares about easing says so.
 */
class MontageBoneBlendTest {

    private static final float EPS = 1e-5f;

    /** Blending in: {@code desired} 1, and a blend that started from a linear alpha of 0. */
    private static float in(BlendProfileMode mode, float factor, float alpha, float weight) {
        return MontageBoneBlend.boneWeight(mode, factor, AlphaBlendOption.LINEAR, alpha, 1f, 0f, weight);
    }

    /** A Time Factor bone runs a Custom blend's drawn shape too, at its own divided alpha — not the straight line. */
    @Test
    void aTimeFactorBoneFollowsACustomBlendsDrawnCurve() {
        var curve = drawn();
        // the montage a quarter of the way in: a bone taking half the time is halfway along the curve
        float bone = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.CUSTOM, curve, 0.25f, 1f, 0f, 0.4f);
        assertEquals(0.8f, bone, EPS);
    }

    /** Linear keys from 0 to 1, at 0.8 halfway. */
    private static com.lowdragmc.entitystudio.core.curve.RichCurve drawn() {
        var curve = new com.lowdragmc.entitystudio.core.curve.RichCurve();
        curve.addKey(0f, 0f);
        curve.addKey(0.5f, 0.8f);
        curve.addKey(1f, 1f);
        return curve;
    }

    @Test
    void aWeightFactorScalesTheMontagesOwnWeight() {
        assertEquals(0.6f, in(BlendProfileMode.WEIGHT_FACTOR, 2f, 0.3f, 0.3f), EPS, "twice as hard");
        assertEquals(0.15f, in(BlendProfileMode.WEIGHT_FACTOR, 0.5f, 0.3f, 0.3f), EPS, "half as hard");
        assertEquals(0.3f, in(BlendProfileMode.WEIGHT_FACTOR, 1f, 0.3f, 0.3f), EPS, "a bone at 1 is untouched");
    }

    /** ⚠️ Never 0: the per-bone weights are what the normalisation divides by. */
    @Test
    void aBoneScaledToNothingStillWeighsTheFloor() {
        assertEquals(MontageBoneBlend.MIN_WEIGHT, in(BlendProfileMode.WEIGHT_FACTOR, 0f, 0.5f, 0.5f), 0f);
    }

    /**
     * A Time Factor bone runs the <b>whole</b> blend in its own fraction of the time, so it is ahead
     * of the montage and then sits at the target while the rest catches up.
     */
    @Test
    void aTimeFactorBoneArrivesEarlyAndWaits() {
        // the montage is a quarter of the way in; a bone taking half the time is half way
        assertEquals(0.5f, in(BlendProfileMode.TIME_FACTOR, 0.5f, 0.25f, 0.25f), EPS);
        // and it is fully in at the half way point, where the montage itself is only at 0.5
        assertEquals(1f, in(BlendProfileMode.TIME_FACTOR, 0.5f, 0.5f, 0.5f), EPS);
        assertEquals(1f, in(BlendProfileMode.TIME_FACTOR, 0.5f, 0.9f, 0.9f), EPS, "and stays there");
        assertEquals(1f, in(BlendProfileMode.TIME_FACTOR, 0f, 0f, 0f), EPS, "a bone at 0 is there at once");
    }

    /**
     * ⚠️ A Time Factor above 1 is <b>ignored</b>, not honoured: Unreal returns the montage's own
     * weight for any factor at or above 1 ({@code BlendProfile.cpp:424-427}), so a bone can only be
     * early. The same number does stretch the duration on the inertialisation path, which is why an
     * author may reasonably expect otherwise.
     */
    @Test
    void aTimeFactorAboveOneCannotMakeABoneLate() {
        assertEquals(0.25f, in(BlendProfileMode.TIME_FACTOR, 1f, 0.25f, 0.25f), EPS);
        assertEquals(0.25f, in(BlendProfileMode.TIME_FACTOR, 2f, 0.25f, 0.25f), EPS);
        // ⚠️ And it is the montage's own weight that comes back, not the blend recomputed from its
        // alpha. The two are the same number for a blend that started from nothing, so this asserts
        // it on one that did not: a montage replayed mid-blend-out blends in from where it was, and
        // recomputing would drop the bone back to the alpha's own value.
        assertEquals(
                0.625f,
                MontageBoneBlend.boneWeight(
                        BlendProfileMode.TIME_FACTOR, 1f, AlphaBlendOption.LINEAR, 0.25f, 1f, 0f, 0.625f),
                EPS,
                "a blend that began at 0.5");
        assertEquals(
                0.625f,
                MontageBoneBlend.boneWeight(
                        BlendProfileMode.TIME_FACTOR, 2f, AlphaBlendOption.LINEAR, 0.25f, 1f, 0f, 0.625f),
                EPS);
    }

    /**
     * Blending out is the same arithmetic with the target at 0 — the bone leaves early.
     *
     * <p>⚠️ And this is where {@code blendStartAlpha} earns its keep: a montage that has finished
     * blending in stops from a <b>linear alpha of 1</b>, and the blend-out's own alpha then runs 0→1
     * again. Passing 0 here — as if the blend had started from nothing — makes every bone of every
     * blend-out read as gone at once, which is a silent floor rather than a crash.
     */
    @Test
    void aTimeFactorBoneAlsoLeavesEarly() {
        float half = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.LINEAR, 0.5f, 0f, 1f, 0.5f);
        assertEquals(MontageBoneBlend.MIN_WEIGHT, half, 0f, "gone while the body is still at half");
        float quarter = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.LINEAR, 0.25f, 0f, 1f, 0.75f);
        assertEquals(0.5f, quarter, EPS, "half way out when the montage is a quarter out");
        float ignoringStart = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.LINEAR, 0.25f, 0f, 0f, 0.75f);
        assertEquals(MontageBoneBlend.MIN_WEIGHT, ignoringStart, 0f, "what forgetting it looks like");
    }

    /**
     * ⚠️ The easing is applied to the <b>divided</b> alpha, not to the montage's weight. A per-bone
     * weight computed from the eased weight would be wrong by exactly the curvature, which looks
     * like a slightly different ease rather than like a bug — so it is asserted against a curve.
     */
    @Test
    void theEasingRunsAgainAtTheBonesOwnAlpha() {
        float bone = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR,
                0.5f,
                AlphaBlendOption.CUBIC,
                0.25f,
                1f,
                0f,
                AlphaBlendOption.CUBIC.apply(0.25f));
        assertEquals(AlphaBlendOption.CUBIC.apply(0.5f), bone, EPS);
        assertNotEquals(AlphaBlendOption.CUBIC.apply(0.25f) * 2f, bone, "not the eased weight, doubled");
    }

    /**
     * ⚠️ Where the blend turned around matters. A blend reversed half way through starts from the
     * alpha it had, and a bone that ignored it would jump — see {@code MontageInstance#blendStartAlpha}.
     */
    @Test
    void theAlphaTheBlendStartedFromIsPartOfTheAnswer() {
        float fresh = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.LINEAR, 0.2f, 1f, 0f, 0.2f);
        float reversed = MontageBoneBlend.boneWeight(
                BlendProfileMode.TIME_FACTOR, 0.5f, AlphaBlendOption.LINEAR, 0.2f, 1f, 0.3f, 0.2f);
        assertEquals(0.4f, fresh, EPS);
        assertEquals(0.6f + 0.4f * 0.4f, reversed, EPS, "it starts from 0.3/0.5 rather than from 0");
    }

    // ---- the per-joint normalisation ----

    @Test
    void whatTheMontagesLeaveIsWhatThePoseUnderneathKeeps() {
        float[] totals = {0.25f, 0.75f};
        float[] accumulated = new float[2];

        MontageBoneBlend.seed(accumulated, totals, true);

        assertArrayEquals(new float[] {0.75f, 0.25f}, accumulated, EPS);
    }

    /** ⚠️ Nothing underneath: the montages own the joint however little they weigh — Unreal's rule. */
    @Test
    void withNoPoseUnderneathTheFirstMontageTakesTheJointOutright() {
        float[] accumulated = new float[1];
        MontageBoneBlend.seed(accumulated, new float[] {0.3f}, false);
        float[] alphas = new float[1];

        MontageBoneBlend.step(alphas, accumulated, new float[] {0.3f});

        assertEquals(1f, alphas[0], EPS);
    }

    /**
     * Two montages over one joint, adding up to more than the joint has to give: each enters at its
     * share of what has accumulated, which is the normalisation — 0.8 and 0.8 end up half and half.
     */
    @Test
    void twoMontagesOverOneJointNormaliseThemselves() {
        float[] totals = new float[1];
        MontageBoneBlend.accumulate(totals, new float[] {0.8f});
        MontageBoneBlend.accumulate(totals, new float[] {0.8f});
        assertEquals(1.6f, totals[0], EPS);
        float[] accumulated = new float[1];
        MontageBoneBlend.seed(accumulated, totals, true);
        float[] alphas = new float[1];

        MontageBoneBlend.step(alphas, accumulated, new float[] {0.8f});
        assertEquals(1f, alphas[0], EPS, "the first one has nothing to share with");
        MontageBoneBlend.step(alphas, accumulated, new float[] {0.8f});

        assertEquals(0.5f, alphas[0], EPS, "and the second takes half of the result");
    }

    /** A montage with no profile takes part with its own weight on every joint. */
    @Test
    void aMontageWithoutAProfileFillsEveryJointWithItsWeight() {
        float[] weights = new float[3];

        MontageBoneBlend.fill(weights, null, stateAt(0.4f));

        assertArrayEquals(new float[] {0.4f, 0.4f, 0.4f}, weights, EPS);
    }

    /**
     * The drawn curve reaches the per-bone blend through the snapshot the worker reads, not only through the montage's
     * own weight: a quarter of the way into a Custom blend in, the montage weighs the curve at 0.25 and a bone taking
     * half the time weighs it at 0.5. Without the curve in the snapshot the bone would run Custom as a straight line.
     */
    @Test
    void aCustomBlendsCurveReachesTheBonesThroughTheSnapshot() {
        var curve = drawn();
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, true))));
        Clip clip = new Clip("long", 10f, false, new Track[0], Clip.NO_NOTIFIES, null);
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(1f, AlphaBlendOption.CUSTOM, curve, "UpperBody"),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(montage, 1f, 0f, true);
        player.advance(0.25f);
        player.snapshotForEvaluation();
        MontageEvalState state = player.evalState(0);
        float[] weights = new float[3];

        MontageBoneBlend.fill(weights, new MontageBoneBlend.Cache().profile(rig, state.blendProfile(), null), state);

        assertEquals(0.4f, weights[0], EPS, "the root, at the montage's own weight: the curve at 0.25");
        assertEquals(0.8f, weights[1], EPS, "the spine, twice as fast: the curve at 0.5");
        assertEquals(0.8f, weights[2], EPS, "and the arm under it");
    }

    // ---- resolving the name against the skeleton ----

    @Test
    void aProfileIsExpandedOncePerName() {
        Skeleton rig = rig(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, true))));
        MontageBoneBlend.Cache cache = new MontageBoneBlend.Cache();

        MontageBoneBlend.Profile first = cache.profile(rig, "UpperBody", null);
        MontageBoneBlend.Profile again = cache.profile(rig, "UpperBody", null);

        assertTrue(first == again, "the same expansion, not a second one");
        assertEquals(BlendProfileMode.TIME_FACTOR, first.mode());
        // root untouched at 1, spine and its child at 0.5 — the subtree rule
        assertArrayEquals(new float[] {1f, 0.5f, 0.5f}, first.scales(), EPS);
    }

    @Test
    void anEmptyNameAndAnUnknownNameAreBothNoProfile() {
        Skeleton rig = rig(new BlendProfile("UpperBody", BlendProfileMode.TIME_FACTOR, List.of()));
        MontageBoneBlend.Cache cache = new MontageBoneBlend.Cache();

        assertNull(cache.profile(rig, "", null));
        List<String> said = new ArrayList<>();
        assertNull(cache.profile(rig, "Nope", said::add));
        assertEquals(1, said.size(), "and it says so, once");
    }

    /**
     * ⚠️ A <b>blend mask</b> is refused. Unreal asserts on one here ({@code BlendProfile.cpp:468-472})
     * because a mask's unmentioned bones are worth 0: a montage scaling its blend by that would drop
     * every bone the author did not list. Blending without it is the one answer that cannot.
     */
    @Test
    void aBlendMaskIsNotAMontageBlendProfile() {
        Skeleton rig = rig(new BlendProfile(
                "Mask", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm", 1f, false))));
        List<String> said = new ArrayList<>();

        assertNull(new MontageBoneBlend.Cache().profile(rig, "Mask", said::add));

        assertEquals(1, said.size());
        assertTrue(said.get(0).contains("blend mask"), said.get(0));
    }

    private static Skeleton rig(BlendProfile profile) {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), Map.of(profile.name(), profile));
    }

    /**
     * A real snapshot standing at {@code weight} — a montage blending in linearly over a second, so
     * the seconds advanced <i>are</i> the weight. Taken through the player rather than fabricated:
     * what {@link MontageBoneBlend#fill} reads is what the player copies into the snapshot.
     */
    private static MontageEvalState stateAt(float weight) {
        Clip clip = new Clip("long", 10f, false, new Track[0], Clip.NO_NOTIFIES, null);
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(1f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(montage, 1f, 0f, true);
        player.advance(weight);
        player.snapshotForEvaluation();
        assertEquals(weight, player.evalState(0).weight(), 1e-3f, "the fixture stands where it says");
        return player.evalState(0);
    }
}
