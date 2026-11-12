package com.lowdragmc.entitystudio.core.montage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The server's pose: a montage over the bind pose, with no graph anywhere (doc 24 §4.6).
 *
 * <p>Three joints, root → spine → arm, identity bind pose. The clip under test moves the spine to
 * x = 2 for its whole second, so where the spine is <i>is</i> the montage's weight.
 */
class MontagePoseTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;
    private static final int ARM = 2;

    private static Skeleton skeleton() {
        return new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)}, new LocalPose(3));
    }

    /** A 1 s clip holding the spine at x = 2. */
    private static Clip spineAt2(String name) {
        return spineHeldAt(name, 2f, 1f);
    }

    /** A clip of {@code duration} holding the spine at {@code x}. */
    private static Clip spineHeldAt(String name, float x, float duration) {
        Track track = new Track(
                "spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, duration}, new float[] {
                    x, 0f, 0f, x, 0f, 0f
                });
        return new Clip(name, duration, false, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    /** A 1 s clip whose spine x is ten times the clip second — so where the spine is says when it is. */
    private static Clip spineClock(String name) {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 10f, 0f, 0f
                });
        return new Clip(name, 1f, false, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    /** One montage of its own name and group over one clip, blending in linearly, no auto blend-out. */
    private static Montage named(String name, String group, Clip clip, float blendIn) {
        return new Montage(
                name,
                group,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
    }

    /** A 1 s montage over one clip, blending in over {@code blendIn} seconds, linear. */
    private static Montage over(Clip clip, float blendIn) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                List.of(new MontageSection("A", 0f)),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    private static float spineX(LocalPose pose) {
        return pose.getTranslation(SPINE, new Vector3f()).x;
    }

    private static float armX(LocalPose pose) {
        return pose.getTranslation(ARM, new Vector3f()).x;
    }

    /** The same rig with one per-bone table on it, by name — how a montage's blend profile resolves. */
    private static Skeleton riggedWith(BlendProfile profile) {
        return new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)},
                new LocalPose(3),
                Map.of(profile.name(), profile));
    }

    /** A 1 s clip holding <b>both</b> the spine and the arm at x = 2, so the two can be compared. */
    private static Clip spineAndArmAt2(String name) {
        Track spine =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    2f, 0f, 0f, 2f, 0f, 0f
                });
        Track arm = new Track("arm", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            2f, 0f, 0f, 2f, 0f, 0f
        });
        return new Clip(name, 1f, false, new Track[] {spine, arm}, Clip.NO_NOTIFIES, null);
    }

    /** A montage blending in over {@code blendIn} seconds under a named per-bone table. */
    private static Montage profiled(Clip clip, float blendIn, String profile) {
        return new Montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, profile),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
    }

    @Test
    void nothingPlayingLeavesTheBindPose() {
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library(), new MontagePlayerTest.Recorder());
        LocalPose out = new LocalPose(3);
        out.setTranslation(SPINE, 9f, 9f, 9f); // stale, from whatever was there before
        assertFalse(MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache()));
        assertEquals(0f, spineX(out), 1e-6f, "the bind pose, not what was left in the buffer");
    }

    @Test
    void aPlayingMontageLaysItsClipOverTheBindPose() {
        Clip clip = spineAt2("swing");
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(over(clip, 0f), 1f, 0f, true);
        player.advance(0.1f);
        LocalPose out = new LocalPose(3);
        assertTrue(MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache()));
        assertEquals(2f, spineX(out), 1e-5f, "the clip's spine, at full weight");
        assertEquals(
                0f, out.getTranslation(ROOT, new Vector3f()).x, 1e-6f, "a joint the clip does not animate stays bound");
    }

    /** The blend-in weights the montage exactly as the slot node would: halfway in, halfway there. */
    @Test
    void theBlendInWeightsTheMontage() {
        Clip clip = spineAt2("swing");
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(over(clip, 0.5f), 1f, 0f, true);
        player.advance(0.25f);
        LocalPose out = new LocalPose(3);
        MontagePose.Cache cache = new MontagePose.Cache();
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(1f, spineX(out), 0.02f, "half the blend-in: half the way from the bind pose");
        player.advance(0.5f);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(2f, spineX(out), 1e-4f, "and all the way once the blend-in is over");
    }

    /**
     * ⚠️ The segment under the playhead is sampled at the <b>clip's</b> time, not the montage's.
     * Every other fixture here is one segment starting at 0 with {@code animStart 0}, rate 1 and
     * one lap, where {@code animPositionAt} is the identity — so handing the raw track position to
     * {@code Clip.sample} would pass all of them. Here the second segment opens its clip at 0.25
     * and runs it at double speed: 4.5 if the conversion happens, 6 if it does not.
     */
    @Test
    void theSegmentUnderThePlayheadIsSampledInItsOwnClipTime() {
        Clip early = spineHeldAt("early", -3f, 0.5f);
        Clip late = spineClock("late");
        MontagePlayer player = MontagePlayerTest.player(
                new MontagePlayerTest.Library().with(early, late), new MontagePlayerTest.Recorder());
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT,
                        List.of(
                                new MontageSegment("early", 0f, 0.5f),
                                new MontageSegment("late", 0.5f, 0.25f, 0.75f, 2f, 1)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
        player.play(montage, 1f, 0f, true);
        LocalPose out = new LocalPose(3);
        MontagePose.Cache cache = new MontagePose.Cache();

        player.advance(0.25f); // track 0.25: inside the first segment
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(-3f, spineX(out), 1e-4f);

        player.advance(0.35f); // track 0.6: 0.1 into a segment played at ×2
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, cache);
        assertEquals(4.5f, spineX(out), 1e-4f, "clip time 0.25 + 0.1 × 2, not the track's 0.6");
    }

    /**
     * <b>A blend profile brings its own bones in sooner — on the server too</b> (doc 24 §4.15).
     *
     * <p>⚠️ Here as well as in the graph, and for the same reason the bind pose stands in for the
     * graph's pose at all: this is the pose a <b>hit</b> is judged against. A profile that brings the
     * sword arm in twice as fast changes where the blade is during the blend, and a server that
     * blended the montage in evenly would judge the hit off a pose the client never drew.
     */
    @Test
    void aBlendProfileBringsItsOwnBonesInSooner() {
        Clip clip = spineAndArmAt2("swing");
        Skeleton rig = riggedWith(new BlendProfile(
                "UpperBody", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 0.5f, false))));
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(profiled(clip, 1f, "UpperBody"), 1f, 0f, true);

        player.advance(0.25f);

        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, rig, RootMotionMode.DEFAULT, out, new MontagePose.Cache());
        // a quarter into a one-second blend: the arm is a quarter of the way there, and the spine —
        // which takes half the time — is half of the way
        assertEquals(0.5f, armX(out), 0.02f, "the arm blends with the montage");
        assertEquals(1f, spineX(out), 0.02f, "and the spine is twice as far along");
    }

    /** And a montage that named no profile blends every bone alike, which is every montage there was. */
    @Test
    void aMontageWithoutAProfileBlendsEveryBoneTheSame() {
        Clip clip = spineAndArmAt2("swing");
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(profiled(clip, 1f, ""), 1f, 0f, true);

        player.advance(0.25f);

        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache());
        assertEquals(0.5f, spineX(out), 0.02f);
        assertEquals(0.5f, armX(out), 0.02f);
    }

    // ⚠️ There was a third test here — "a blend mask named by a montage is ignored rather than
    // applied" — and it could not fail. A mask's per-bone number is never read on this path
    // (MontageBoneBlend.boneWeight answers with the montage's own weight for any mode that is not a
    // factor), so applying one and refusing one produce the same pose to the last bit. What the
    // refusal is actually worth is asserted where it can be: MontageBoneBlendTest's `assertNull` on
    // the resolution.

    /**
     * ⚠️ Two montages at once, which no other test here has. Each is folded in at its share of
     * what has accumulated so far ({@code w / (accumulated + w)}) rather than laid over the last
     * at its own weight — with one montage those are the same number, so the whole
     * renormalisation is invisible until there are two.
     */
    @Test
    void twoMontagesBlendByTheirShareOfWhatHasAccumulated() {
        Clip near = spineAt2("near");
        Clip far = spineHeldAt("far", 10f, 1f);
        MontagePlayer player = MontagePlayerTest.player(
                new MontagePlayerTest.Library().with(near, far), new MontagePlayerTest.Recorder());
        // separate groups, or the second play would stop the first
        player.play(named("near_m", "GroupA", near, 1f), 1f, 0f, true);
        player.play(named("far_m", "GroupB", far, 1f), 1f, 0f, true);
        player.advance(0.25f); // a quarter of a one-second blend each

        LocalPose out = new LocalPose(3);
        assertTrue(MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache()));
        // the bind pose stands in for the graph at 1 − 0.5; then 0.25/(0.5+0.25) and 0.25/(0.75+0.25)
        assertEquals(0.25f * 2f + 0.25f * 10f, spineX(out), 1e-4f);
    }

    /** And when they want more than the whole pose between them, they share it in proportion. */
    @Test
    void twoMontagesWantingMoreThanTheWholePoseShareItInProportion() {
        Clip near = spineAt2("near");
        Clip far = spineHeldAt("far", 10f, 1f);
        MontagePlayer player = MontagePlayerTest.player(
                new MontagePlayerTest.Library().with(near, far), new MontagePlayerTest.Recorder());
        // 0.25 s into a 0.3125 s linear blend is a weight of 0.8 — 1.6 between them
        player.play(named("near_m", "GroupA", near, 0.3125f), 1f, 0f, true);
        player.play(named("far_m", "GroupB", far, 0.3125f), 1f, 0f, true);
        player.advance(0.25f);

        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache());
        assertEquals(
                0.5f * 2f + 0.5f * 10f,
                spineX(out),
                1e-4f,
                "the bind pose is gone entirely, and the two split what is left evenly");
    }

    /**
     * A first-track clip whose travel moves the owner must not show that travel in the pose as
     * well — the same rule the slot node applies — or a bone would be twice as far from the body
     * as it is drawn. Only when nothing extracts it does the travel belong in the pose.
     */
    @Test
    void aClipsTravelStaysOutOfThePoseWhileTheOwnerIsMovedByIt() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Clip lunge = new Clip("lunge", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(lunge), new MontagePlayerTest.Recorder());
        player.play(over(lunge, 0f), 1f, 0f, true);
        player.advance(0.5f);
        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(player, skeleton(), RootMotionMode.DEFAULT, out, new MontagePose.Cache());
        assertEquals(
                0f, out.getTranslation(ROOT, new Vector3f()).x, 1e-6f, "taken as movement: the pose stays in place");
        MontagePose.evaluate(
                player, skeleton(), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, out, new MontagePose.Cache());
        assertEquals(
                2f,
                out.getTranslation(ROOT, new Vector3f()).x,
                1e-4f,
                "nothing extracting it: half a second of the travel is in the pose");
    }

    /**
     * A Force Root Lock clip's root is held at its first frame even where nothing takes its travel —
     * Unreal's condition, "extracting, or {@code bForceRootLock}" ({@code AnimationDecompression.cpp:274}) —
     * and its height with it: the climb an import that keeps the height leaves in the pose.
     */
    @Test
    void aForceLockedClipHoldsItsRootWhereNothingTakesItsTravel() {
        Track climb = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 0f, 2f, 0f
        });
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Clip leap = new Clip("leap", 1f, false, new Track[] {climb}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
        MontagePlayer player = MontagePlayerTest.player(
                new MontagePlayerTest.Library().with(leap.withForceRootLock(true)), new MontagePlayerTest.Recorder());
        player.play(over(leap, 0f), 1f, 0f, true);
        player.advance(0.5f);
        LocalPose out = new LocalPose(3);
        MontagePose.evaluate(
                player, skeleton(), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, out, new MontagePose.Cache());
        assertEquals(0f, out.getTranslation(ROOT, new Vector3f()).x, 1e-6f, "the travel held");
        assertEquals(0f, out.getTranslation(ROOT, new Vector3f()).y, 1e-6f, "and the climb");

        MontagePlayer free =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(leap), new MontagePlayerTest.Recorder());
        free.play(over(leap, 0f), 1f, 0f, true);
        free.advance(0.5f);
        MontagePose.evaluate(free, skeleton(), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, out, new MontagePose.Cache());
        assertEquals(1f, out.getTranslation(ROOT, new Vector3f()).y, 1e-4f, "the control: unlocked, half the climb");
    }

    /**
     * <b>A montage can be sampled at a time it is not playing at, without moving it.</b>
     *
     * <p>⚠️⚠️⚠️ What the editor's effect scrub needs. An effect notify that is not attached to
     * anything is placed <b>once</b>, from the pose at the instant it fired — but a scrub replays it
     * long after the playhead has moved on, and asking the live pose there placed it wherever the
     * playhead happened to be. Dragging the timeline dragged the effect along the bone with it,
     * which is nothing the montage does when it is played.
     *
     * <p>{@code spineClock} makes the assertion readable: the spine's x <i>is</i> the clip second
     * times ten, so a pose sampled at 0.3 s that reads 3 was sampled at 0.3 s.
     *
     * <p>⚠️ And the instance is <b>untouched</b> — the second half of this test. Sampling by driving
     * the montage there and back would fire notifies, accumulate root motion and disturb the blend,
     * once per replayed effect per frame of a drag.
     */
    @Test
    void aMontageCanBePosedAtATimeItIsNotPlayingAtAndIsLeftWhereItWas() {
        Clip clip = spineClock("clock");
        MontagePlayer player =
                MontagePlayerTest.player(new MontagePlayerTest.Library().with(clip), new MontagePlayerTest.Recorder());
        player.play(over(clip, 0f), 1f, 0f, true);
        player.advance(0.8f);
        MontageInstance instance = player.instances().get(0);
        float playhead = instance.position();
        assertEquals(0.8f, playhead, 1e-3f, "the fixture is where the rest of this assumes");
        // ⚠️ Remembered rather than asserted to a value: by 0.8 s of a 1 s montage this fixture is
        // already auto-blending out, which has nothing to do with sampling. What has to hold is
        // that sampling changes NOTHING, whatever state it found.
        boolean wasStopped = instance.isStopped();
        int wasSection = instance.currentSectionIndex();

        LocalPose out = new LocalPose(3);
        MontagePose.Cache cache = new MontagePose.Cache();
        assertTrue(MontagePose.sampleAt(instance, 0.3f, skeleton(), RootMotionMode.DEFAULT, out, cache));
        assertEquals(3f, spineX(out), 1e-4f, "sampled at 0.3 s, not at the playhead");

        // a different time gives a different pose — without which the first assertion would pass on
        // a sampler that ignored its argument and happened to be right once
        assertTrue(MontagePose.sampleAt(instance, 0.6f, skeleton(), RootMotionMode.DEFAULT, out, cache));
        assertEquals(6f, spineX(out), 1e-4f, "and the argument is what decides");

        // ⚠️ and the montage never moved
        assertEquals(playhead, instance.position(), 1e-6f, "sampling moved the playhead");
        assertEquals(wasStopped, instance.isStopped(), "sampling changed whether it was stopping");
        assertEquals(wasSection, instance.currentSectionIndex(), "sampling moved it to another section");
        assertTrue(instance.isValid(), "sampling terminated the instance");
    }
}
