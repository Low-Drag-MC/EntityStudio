package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * An additive clip samples a <b>delta</b>, measured from one of four base poses — design doc 30
 * §3.2, Unreal's {@code GetBonePose_Additive} / {@code GetAdditiveBasePose}
 * ({@code AnimSequence.cpp:1899-1972}).
 */
class AdditiveClipTest {

    private static final float EPS = 1e-5f;

    /** Root → Child, with the child a unit above the root in the bind pose. */
    private static Skeleton rig() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 0f, 1f, 0f);
        return new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Child", 0)}, bind);
    }

    /** A clip that moves Child's x from {@code from} to {@code to} over two seconds, three keys. */
    private static Clip clip(String name, float from, float mid, float to) {
        Track track =
                new Track("Child", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f, 2f}, new float[] {
                    from, 1, 0, mid, 1, 0, to, 1, 0
                });
        return new Clip(name, 2f, false, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    private static LocalPose deltaAt(Clip clip, Skeleton rig, Clip base, float time) {
        ClipBinding binding = ClipBinding.bind(clip, rig);
        AdditiveSampler sampler = AdditiveSampler.of(clip, binding, rig, base);
        assertNotNull(sampler, "the fixture clip is supposed to be additive");
        LocalPose dest = new LocalPose(rig.jointCount());
        sampler.sample(time, dest, new SampleCursors(clip));
        return dest;
    }

    // ============================================================ not additive at all

    @Test
    void anOrdinaryClipHasNoSamplerAtAllSoTheOldPathIsUntouched() {
        Skeleton rig = rig();
        Clip plain = clip("walk", 0f, 1f, 2f);

        assertSame(AdditiveSettings.NONE, plain.additive());
        assertNull(
                AdditiveSampler.of(plain, ClipBinding.bind(plain, rig), rig, null),
                "a non-additive clip must not get a sampler — that is how the ordinary path stays the ordinary path");
    }

    @Test
    void withAdditiveReturnsTheSameInstanceWhenNothingChanges() {
        Clip plain = clip("walk", 0f, 1f, 2f);
        assertSame(plain, plain.withAdditive(AdditiveSettings.NONE));
        assertSame(plain, plain.withAdditive(null));
        Clip additive = plain.withAdditive(AdditiveSettings.againstRefPose());
        assertNotSame(plain, additive);
        assertSame(additive, additive.withAdditive(AdditiveSettings.againstRefPose()));
    }

    // ============================================================ REF_POSE

    @Test
    void againstTheRefPoseTheDeltaIsTheClipMinusTheBindPose() {
        Skeleton rig = rig();
        Clip additive = clip("lean", 0f, 3f, 6f).withAdditive(AdditiveSettings.againstRefPose());

        LocalPose delta = deltaAt(additive, rig, null, 1f);

        assertEquals(3f, delta.tx(1), EPS, "the clip says x=3, the bind pose says x=0");
        assertEquals(0f, delta.ty(1), EPS, "and y matches the bind pose, so its delta is zero");
    }

    /** ⚠️ The joints a clip does not animate have to come out neutral, not at the bind pose. */
    @Test
    void aJointTheClipNeverTouchesComesOutAtTheAdditiveIdentity() {
        Skeleton rig = rig();
        Clip additive = clip("lean", 0f, 3f, 6f).withAdditive(AdditiveSettings.againstRefPose());

        LocalPose delta = deltaAt(additive, rig, null, 1f);

        assertEquals(0f, delta.tx(0), EPS);
        assertEquals(0f, delta.ty(0), EPS);
        assertEquals(0f, delta.sx(0), EPS, "a neutral scale delta is zero, not one");
        assertEquals(1f, delta.rw(0), EPS);
    }

    /** Accumulating the delta back onto the base has to reproduce the clip exactly. */
    @Test
    void theDeltaAccumulatedOntoTheBindPoseIsTheClipAgain() {
        Skeleton rig = rig();
        Clip plain = clip("lean", 0f, 3f, 6f);
        Clip additive = plain.withAdditive(AdditiveSettings.againstRefPose());

        LocalPose sampled = new LocalPose(2);
        rig.copyBindPoseTo(sampled);
        plain.sample(1f, ClipBinding.bind(plain, rig), sampled, new SampleCursors(plain));

        LocalPose rebuilt = new LocalPose(2);
        rig.copyBindPoseTo(rebuilt);
        rebuilt.accumulateAdditive(deltaAt(additive, rig, null, 1f), 1f);

        assertEquals(sampled.tx(1), rebuilt.tx(1), EPS);
        assertEquals(sampled.ty(1), rebuilt.ty(1), EPS);
    }

    // ============================================================ LOCAL_ANIM_FRAME

    @Test
    void againstItsOwnFrameTheDeltaIsRelativeToThatFrame() {
        Skeleton rig = rig();
        // three keys over 2s: Unreal's frame→time is length × frame / keyCount, so frame 0 is t=0
        Clip additive = clip("lean", 5f, 7f, 9f)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.LOCAL_ANIM_FRAME, "", 0));

        LocalPose atStart = deltaAt(additive, rig, null, 0f);
        LocalPose atEnd = deltaAt(additive, rig, null, 2f);

        assertEquals(0f, atStart.tx(1), EPS, "the frame it is measured from is itself, so zero there");
        assertEquals(4f, atEnd.tx(1), EPS, "9 - 5");
    }

    @Test
    void aFrameIndexPastTheEndIsClampedRatherThanThrown() {
        Skeleton rig = rig();
        Clip additive = clip("lean", 5f, 7f, 9f)
                .withAdditive(
                        new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.LOCAL_ANIM_FRAME, "", 9999));

        LocalPose delta = deltaAt(additive, rig, null, 2f);

        assertEquals(0f, delta.tx(1), EPS, "clamped to the last frame, which at t=2 is the same pose");
    }

    // ============================================================ ANIM_FRAME / ANIM_SCALED

    @Test
    void againstAnotherClipsFrameTheBaseIsThatOtherClip() {
        Skeleton rig = rig();
        Clip base = clip("idle", 1f, 1f, 1f);
        Clip additive = clip("lean", 5f, 7f, 9f)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_FRAME, "idle", 0));

        LocalPose delta = deltaAt(additive, rig, base, 1f);

        assertEquals(6f, delta.tx(1), EPS, "7 - 1");
    }

    /**
     * ⚠️ {@code ANIM_SCALED} samples the base at the same <b>normalized</b> time, not the same
     * seconds — the whole point is "this animation, but leaning", with the base moving under it.
     */
    @Test
    void aScaledBaseIsSampledAtTheSameFractionOfItsOwnLength() {
        Skeleton rig = rig();
        // the base is half as long, and its x sweeps 0 → 10 over its own length
        Track baseTrack =
                new Track("Child", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 1, 0, 10, 1, 0
                });
        Clip base = new Clip("sweep", 1f, false, new Track[] {baseTrack}, Clip.NO_NOTIFIES, null);
        Clip additive = clip("lean", 0f, 100f, 200f)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_SCALED, "sweep", 0));

        // halfway through the additive clip (t=1 of 2) the base is halfway through itself (t=0.5 of 1)
        LocalPose delta = deltaAt(additive, rig, base, 1f);

        assertEquals(95f, delta.tx(1), EPS, "100 - 5, not 100 - 10");
    }

    @Test
    void aScaledBaseKeepsWorkingAcrossSuccessiveSamplesWithOneCursorSet() {
        Skeleton rig = rig();
        Track baseTrack =
                new Track("Child", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 1, 0, 10, 1, 0
                });
        Clip base = new Clip("sweep", 1f, false, new Track[] {baseTrack}, Clip.NO_NOTIFIES, null);
        Clip additive = clip("lean", 0f, 100f, 200f)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_SCALED, "sweep", 0));
        ClipBinding binding = ClipBinding.bind(additive, rig);
        AdditiveSampler sampler = AdditiveSampler.of(additive, binding, rig, base);
        SampleCursors cursors = new SampleCursors(additive);
        LocalPose dest = new LocalPose(2);

        sampler.sample(0f, dest, cursors);
        assertEquals(0f, dest.tx(1), EPS);
        sampler.sample(1f, dest, cursors);
        assertEquals(95f, dest.tx(1), EPS);
        sampler.sample(2f, dest, cursors);
        assertEquals(190f, dest.tx(1), EPS, "200 - 10");
    }

    @Test
    void aBasePoseModeWhoseClipIsMissingFallsBackToTheBindPoseAndSaysSo() {
        Skeleton rig = rig();
        Clip additive = clip("lean", 0f, 3f, 6f)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_FRAME, "gone", 0));

        ClipBinding binding = ClipBinding.bind(additive, rig);
        AdditiveSampler sampler = AdditiveSampler.of(additive, binding, rig, null);
        assertNotNull(sampler);
        assertTrue(sampler.issue().contains("gone"), "the diagnostic must name what was missing: " + sampler.issue());

        LocalPose dest = new LocalPose(2);
        sampler.sample(1f, dest, new SampleCursors(additive));
        assertEquals(3f, dest.tx(1), EPS, "measured from the bind pose instead");
    }

    @Test
    void settingsThatNameNoBaseClipForAModeThatNeedsOneKnowIt() {
        assertTrue(
                new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_FRAME, "", 0).missingBaseClip());
        assertFalse(AdditiveSettings.againstRefPose().missingBaseClip());
        assertFalse(AdditiveSettings.NONE.missingBaseClip());
    }

    // ============================================================ mesh-space rotation

    /**
     * A rotation-offset additive's deltas are mesh-space: the delta for the child is measured
     * against the child's rotation <b>in the rig's frame</b>, so a parent rotation the base pose
     * does not have shows up in the child's delta.
     */
    @Test
    void aRotationOffsetAdditiveMeasuresItsDeltaInMeshSpace() {
        Skeleton rig = rig();
        Quaternionf thirty = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 30f);
        Track rootTurn = new Track("Root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 2f}, new float[] {
            thirty.x, thirty.y, thirty.z, thirty.w, thirty.x, thirty.y, thirty.z, thirty.w
        });
        Clip additive = new Clip("aim", 2f, false, new Track[] {rootTurn}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.rotationOffsetAgainstRefPose());

        ClipBinding binding = ClipBinding.bind(additive, rig);
        AdditiveSampler sampler = AdditiveSampler.of(additive, binding, rig, null);
        assertTrue(sampler.meshSpaceRotation(), "the consumer has to know which accumulate to use");

        LocalPose delta = new LocalPose(2);
        sampler.sample(1f, delta, new SampleCursors(additive));

        Quaternionf root = delta.getRotation(0, new Quaternionf());
        assertEquals(30f, Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(root.w)))), 1e-2f);
        Quaternionf child = delta.getRotation(1, new Quaternionf());
        assertEquals(
                30f,
                Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(child.w)))),
                1e-2f,
                "the child inherits the root's turn in mesh space even though no track touches it");
    }

    /** The same clip read as a local-space additive leaves the untouched child alone — the contrast. */
    @Test
    void theSameClipAsALocalSpaceAdditiveLeavesTheUntouchedChildNeutral() {
        Skeleton rig = rig();
        Quaternionf thirty = new Quaternionf().fromAxisAngleDeg(0, 1, 0, 30f);
        Track rootTurn = new Track("Root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 2f}, new float[] {
            thirty.x, thirty.y, thirty.z, thirty.w, thirty.x, thirty.y, thirty.z, thirty.w
        });
        Clip additive = new Clip("aim", 2f, false, new Track[] {rootTurn}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.againstRefPose());

        LocalPose delta = deltaAt(additive, rig, null, 1f);

        assertEquals(1f, Math.abs(delta.rw(1)), 1e-4f, "the child's delta is identity in local space");
    }

    // ============================================================ frame → time

    @Test
    void theFrameToTimeMappingIsUnrealsLengthTimesFrameOverKeyCount() {
        Clip three = clip("c", 0f, 0f, 0f); // three keys, 2 seconds
        assertEquals(0f, AdditiveSampler.frameTime(three, 0), EPS);
        assertEquals(2f / 3f, AdditiveSampler.frameTime(three, 1), EPS);
        assertEquals(2f, AdditiveSampler.frameTime(three, 5), EPS, "clamped at the end");
        Clip noTracks = new Clip("empty", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        assertEquals(0f, AdditiveSampler.frameTime(noTracks, 3), EPS, "no keys, no frames");
    }
}
