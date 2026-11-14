package com.lowdragmc.entitystudio.gui.editor.clip;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.TestGraphs;
import com.lowdragmc.entitystudio.core.clip.*;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The additive layer: Unreal's Additive Layer Tracks, and the three lines of composition maths copied out of
 * {@code ExtractPose} in {@code AnimDataModel.cpp}.
 *
 * <p>Every case is built so that the wrong version of the maths gives a different answer: {@code base * layer} and
 * {@code layer * base} agree whenever either is identity, and {@code base.transformPosition(offset)} and
 * {@code base.translation + offset} agree whenever the base rotation is identity and its scale one — in every test
 * anyone would write first.
 */
class AdditiveLayerTest {

    private static final float EPS = 1e-4f;

    // ---- fixtures

    private static Skeleton rig() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(0, 0f, 0f, 0f);
        // a bind pose that is emphatically not identity, so "fell back to identity" is visible
        bind.setTranslation(1, 3f, 0f, 0f);
        bind.setRotation(1, 0f, 0.7071068f, 0f, 0.7071068f); // 90 degrees about Y
        bind.setScale(1, 2f, 2f, 2f);
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("bone", 0)}, bind);
    }

    private static Track track(String joint, TrackPath path, float[] times, float[] values) {
        return new Track(joint, path, Interpolation.LINEAR, times, values);
    }

    private static Clip clip(Track... tracks) {
        return new Clip("c", 1f, false, tracks, Clip.NO_NOTIFIES, null);
    }

    /** A correction channel built outside a document, so the maths can be tested on its own. */
    private static ClipDocument document(Track... tracks) {
        return ClipDocument.fromAsset(clip(tracks));
    }

    private static void key(ClipDocument doc, ClipDocument.KeyChannel channel, float time, float... value) {
        doc.insertKey(channel, time, value);
    }

    private static Vector3f translationAt(Clip baked, String joint, float t) {
        Track found = trackOf(baked, joint, TrackPath.TRANSLATION);
        assertNotNull(found, "no translation track for " + joint);
        float[] out = new float[4];
        found.sample(t, -1, out);
        return new Vector3f(out[0], out[1], out[2]);
    }

    private static Quaternionf rotationAt(Clip baked, String joint, float t) {
        Track found = trackOf(baked, joint, TrackPath.ROTATION);
        assertNotNull(found, "no rotation track for " + joint);
        float[] out = new float[4];
        found.sample(t, -1, out);
        return new Quaternionf(out[0], out[1], out[2], out[3]);
    }

    private static Vector3f scaleAt(Clip baked, String joint, float t) {
        Track found = trackOf(baked, joint, TrackPath.SCALE);
        assertNotNull(found, "no scale track for " + joint);
        float[] out = new float[4];
        found.sample(t, -1, out);
        return new Vector3f(out[0], out[1], out[2]);
    }

    @Nullable
    private static Track trackOf(Clip clip, String joint, TrackPath path) {
        for (int i = 0; i < clip.trackCount(); i++) {
            if (clip.track(i).path() == path && clip.track(i).jointName().equals(joint)) {
                return clip.track(i);
            }
        }
        return null;
    }

    private static void assertSameRotation(Quaternionf expected, Quaternionf actual, String what) {
        float dot = Math.abs(expected.dot(actual));
        assertEquals(1f, dot, 1e-3f, what + ": expected " + expected + " got " + actual);
    }

    // ---- the three lines

    /**
     * {@code rotation = base * layer}, not {@code layer * base}. The base turns 90° about Y and the correction 30°
     * about X: in the bone's own frame (base first) the result differs from the correction applied in the parent's
     * frame, and the two are only equal if one of them is identity.
     */
    @Test
    void rotationComposesAsBaseTimesLayerNotTheOtherWayRound() {
        Quaternionf base = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(track("bone", TrackPath.ROTATION, new float[] {0f, 1f}, new float[] {
            base.x, base.y, base.z, base.w, base.x, base.y, base.z, base.w
        }));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.ROTATION);
        key(doc, channel, 0f, 30f, 0f, 0f);
        key(doc, channel, 1f, 30f, 0f, 0f);

        Quaternionf actual = rotationAt(doc.toAsset(), "bone", 0f);
        Quaternionf right = new Quaternionf(base).mul(new Quaternionf().rotateX((float) Math.toRadians(30)));
        Quaternionf wrong =
                new Quaternionf().rotateX((float) Math.toRadians(30)).mul(base);

        assertSameRotation(right, actual, "base * layer");
        assertNotEquals(
                1f,
                Math.abs(wrong.dot(actual)),
                1e-3f,
                "the two orders must be distinguishable, or this test proves nothing");
    }

    /**
     * {@code translation = base.transformPosition(offset)}, not {@code base.translation + offset}. Base: 90° about Y,
     * scale 2, at (10, 0, 0); a correction of (1, 0, 0) in the bone's frame scales to (2, 0, 0), rotates to
     * (0, 0, -2) and lands at (10, 0, -2). Plain addition would land at (11, 0, 0).
     */
    @Test
    void translationIsTransformedByTheBaseNotAddedToIt() {
        Quaternionf base = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(
                track("bone", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {10f, 0f, 0f, 10f, 0f, 0f}),
                track("bone", TrackPath.ROTATION, new float[] {0f, 1f}, new float[] {
                    base.x, base.y, base.z, base.w, base.x, base.y, base.z, base.w
                }),
                track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION);
        key(doc, channel, 0f, 1f, 0f, 0f);
        key(doc, channel, 1f, 1f, 0f, 0f);

        Vector3f actual = translationAt(doc.toAsset(), "bone", 0f);
        Vector3f expected = new Vector3f(1f, 0f, 0f).mul(2f).rotate(base).add(10f, 0f, 0f);
        assertEquals(expected.x, actual.x, EPS);
        assertEquals(expected.y, actual.y, EPS);
        assertEquals(expected.z, actual.z, EPS);
        assertEquals(0f, actual.y, EPS);
        assertEquals(-2f, actual.z, EPS, "rotated onto -Z; plain addition would have left z at 0");
        assertEquals(10f, actual.x, EPS, "and x unchanged; plain addition would have made it 11");
    }

    /** Scale is component-wise multiplication, so 2 corrected by 1.5 is 3, not 3.5. */
    @Test
    void scaleMultipliesComponentWise() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 4f, 8f, 2f, 4f, 8f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 1.5f, 0.5f, 1f);
        key(doc, channel, 1f, 1.5f, 0.5f, 1f);

        Vector3f actual = scaleAt(doc.toAsset(), "bone", 0f);
        assertEquals(3f, actual.x, EPS);
        assertEquals(2f, actual.y, EPS);
        assertEquals(8f, actual.z, EPS);
    }

    /**
     * Compose at every key, then interpolate — not the reverse.
     *
     * <p>Rotation alone cannot separate the two: with the base spinning 180° about Y over a second and a constant 90°
     * correction, both orders give 180° at the midpoint. Translation can: the base swings the offset through a quarter
     * turn, and the midpoint of two rotated offsets is not the offset rotated by the midpoint.
     */
    @Test
    void compositionHappensPerKeyAndIsInterpolatedAfterwards() {
        Quaternionf start = new Quaternionf();
        Quaternionf end = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(
                track("bone", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {0f, 0f, 0f, 0f, 0f, 0f}),
                track("bone", TrackPath.ROTATION, new float[] {0f, 1f}, new float[] {
                    start.x, start.y, start.z, start.w, end.x, end.y, end.z, end.w
                }));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION);
        key(doc, channel, 0f, 1f, 0f, 0f);
        key(doc, channel, 1f, 1f, 0f, 0f);

        Vector3f mid = translationAt(doc.toAsset(), "bone", 0.5f);

        // per key: (1,0,0) at t=0, (0,0,-1) at t=1, linearly interpolated → (0.5, 0, -0.5)
        assertEquals(0.5f, mid.x, EPS);
        assertEquals(-0.5f, mid.z, EPS);

        // interpolate-then-compose would rotate (1,0,0) by the halfway rotation, which is a unit
        // vector at 45 degrees — a different length, which is the whole tell
        float perKeyLength = mid.length();
        assertEquals(0.7071f, perKeyLength, 1e-3f);
        assertNotEquals(1f, perKeyLength, "if this were 1 the composition happened after the lerp");
    }

    // ---- track creation and coverage

    /**
     * A correction on a joint the clip does not animate creates a track for it, composed against the bind pose — as
     * Unreal's {@code FCompressibleAnimData::ResampleAnimationTrackData} adds a track for a curve whose bone has none,
     * over a pose that started at the reference pose.
     */
    @Test
    void aJointWithNoTrackGetsOneComposedAgainstTheBindPose() {
        ClipDocument doc = document(
                track("root", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {0f, 0f, 0f, 0f, 0f, 0f}));
        doc.setBakeSkeleton(rig());
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION);
        key(doc, channel, 0f, 1f, 0f, 0f);

        Clip baked = doc.toAsset();
        assertNotNull(trackOf(baked, "bone", TrackPath.TRANSLATION), "a track was created for it");

        // bind: at (3,0,0), rotated 90 about Y, scaled 2. (1,0,0) -> x2 -> rotate -> (0,0,-2) -> +(3,0,0)
        Vector3f actual = translationAt(baked, "bone", 0f);
        assertEquals(3f, actual.x, EPS);
        assertEquals(-2f, actual.z, EPS);
    }

    /** Without a rig there is nothing to compose against, so it degrades rather than throwing. */
    @Test
    void withoutARigTheFallbackIsIdentityAndItStillProducesAClip() {
        ClipDocument doc = document(
                track("root", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {0f, 0f, 0f, 0f, 0f, 0f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION);
        key(doc, channel, 0f, 1f, 2f, 3f);

        Vector3f actual = translationAt(doc.toAsset(), "bone", 0f);
        assertEquals(1f, actual.x, EPS);
        assertEquals(2f, actual.y, EPS);
        assertEquals(3f, actual.z, EPS);
    }

    /**
     * Only the corrected paths are rebuilt. Unreal resamples every channel of every frame because a
     * compressor follows it; doing that here would turn a sparse clip dense on the first correction.
     */
    @Test
    void onlyTheCorrectedPathIsRebuiltAndTheRestIsCarriedThrough() {
        Track translation = track(
                "bone", TrackPath.TRANSLATION, new float[] {0f, 0.5f, 1f}, new float[] {0, 0, 0, 1, 0, 0, 2, 0, 0});
        ClipDocument doc = document(
                translation,
                track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {1f, 1f, 1f, 1f, 1f, 1f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 2f, 2f, 2f);

        Clip baked = doc.toAsset();
        Track bakedTranslation = trackOf(baked, "bone", TrackPath.TRANSLATION);
        assertNotNull(bakedTranslation);
        assertEquals(3, bakedTranslation.keyCount(), "the untouched track kept its own sparse keys");
        assertEquals(2f, scaleAt(baked, "bone", 0f).x, EPS);
    }

    /** Keys land at the union of both sides' times, so a correction between pose keys survives. */
    @Test
    void theBakedTrackIsKeyedAtTheUnionOfBothSidesTimes() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {1f, 1f, 1f, 1f, 1f, 1f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0.25f, 2f, 2f, 2f);
        key(doc, channel, 0.75f, 1f, 1f, 1f);

        Track baked = trackOf(doc.toAsset(), "bone", TrackPath.SCALE);
        assertNotNull(baked);
        assertArrayEquals(new float[] {0f, 0.25f, 0.75f, 1f}, baked.copyTimes(), EPS);
    }

    /** An empty layer must not rebuild anything at all — the clip comes back as it went in. */
    @Test
    void anEmptyLayerLeavesTheClipUntouched() {
        Clip source =
                clip(track("bone", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {0f, 0f, 0f, 1f, 0f, 0f}));
        assertSame(source, AdditiveBake.bake(source, List.of(), null));
    }

    /** A channel that exists but has no keys is not a correction. */
    @Test
    void anEmptyChannelIsNotACorrection() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {4f, 4f, 4f, 4f, 4f, 4f}));
        doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        assertEquals(4f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);
    }

    // ---- idempotence and the source round trip

    /**
     * Baking twice must not apply the correction twice. The bake runs on every {@code toAsset()} (every preview frame
     * the document changed on), so a bake reading its own output would compound the correction until the character
     * folded up. Safe because the document's own channels are never written: the source is rebuilt each time from
     * what the author authored.
     */
    @Test
    void bakingIsIdempotent() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);
        // force a rebuild without changing anything the correction depends on
        doc.setName("renamed");
        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS, "not 18");
    }

    /**
     * A correction keeps everything about the clip that is not a track: the bake rebuilds it, and a setting the
     * rebuild is not handed is dropped without a word — the row still ticked in the editor (it reads the document),
     * the preview and the saved file without it. Force Root Lock, the additive settings and the notify tracks' names
     * all once were.
     */
    @Test
    void aCorrectionKeepsTheClipsOwnSettings() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        doc.setForceRootLock(true);
        doc.setEnableRootMotion(true);
        doc.setAdditiveType(AdditiveType.LOCAL_SPACE);
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        for (Clip baked :
                List.of(doc.toAsset(), ClipDocument.fromFileTag(doc.toFileTag()).toAsset())) {
            assertEquals(6f, scaleAt(baked, "bone", 0f).x, EPS, "the correction is in");
            assertTrue(baked.forceRootLock(), "Force Root Lock");
            assertTrue(baked.enableRootMotion(), "Enable Root Motion");
            assertEquals(AdditiveType.LOCAL_SPACE, baked.additive().type(), "the additive settings");
        }
    }

    /** The notify tracks' names are the clip's too, and a correction does not rename them. */
    @Test
    void aCorrectionKeepsTheNotifyTracksNames() {
        Clip named = new Clip(
                "c",
                1f,
                false,
                new Track[] {track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f})
                },
                Clip.NO_NOTIFIES,
                new NotifyTrack[] {new NotifyTrack("Steps")},
                new ClipCurve[0],
                new SyncMarker[0],
                null);
        ClipDocument doc = ClipDocument.fromAsset(named);
        assertEquals("Steps", doc.toAsset().notifyTrack(0).name(), "the control: uncorrected, the name is there");
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);
        assertEquals("Steps", doc.toAsset().notifyTrack(0).name());
    }

    /**
     * The file carries the baked clip and the source, so re-opening it and saving again is a
     * fixed point rather than a slow drift.
     */
    @Test
    void aFileRoundTripReproducesTheSameBakedClip() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        ClipDocument reopened = ClipDocument.fromFileTag(doc.toFileTag());
        assertEquals(1, reopened.additiveChannels().size(), "the layer came back");
        assertEquals(6f, scaleAt(reopened.toAsset(), "bone", 0f).x, EPS, "and not 18");
        assertEquals(
                2f,
                scaleAt(reopened.sourceAsset(), "bone", 0f).x,
                EPS,
                "the un-baked source came back too, so the correction is still removable");

        // and again, because a fixed point that only holds for one hop is not a fixed point
        ClipDocument twice = ClipDocument.fromFileTag(reopened.toFileTag());
        assertEquals(6f, scaleAt(twice.toAsset(), "bone", 0f).x, EPS);
    }

    /**
     * The correction reaches a posed skeleton, through the file, the binding and a graph — not just a track looked up
     * by the same name that wrote it.
     *
     * <p>Every other assertion here reads the baked track directly ({@code scaleAt} → {@code trackOf} →
     * {@code Track.sample}), finding it by joint name without asking a skeleton whether that name is one of its
     * joints. The bake creates tracks for joints that had none
     * ({@link #aJointWithNoTrackGetsOneComposedAgainstTheBindPose}), so a name the skeleton cannot resolve would drop
     * the whole correction at {@code ClipBinding} while every other test passed.
     *
     * <p>And the editor previews the live document while the game plays the bake: a discrepancy between the two shows
     * nowhere in the editor, so a player finds it.
     */
    @Test
    void theBakedCorrectionSurvivesTheFileAndReachesAPoseAGraphProduces() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        // through the file, exactly as saving and reopening does
        Clip baked = ClipDocument.fromFileTag(doc.toFileTag()).toAsset();
        Skeleton skeleton = rig();

        var graph = TestGraphs.compileOk(TestGraphs.clipBody(baked.name()));
        var instance = AnimGraphBinding.bind(graph, skeleton, TestGraphs.resolver(baked))
                .newInstance();
        assertTrue(
                instance.binding().diagnostics().isEmpty(),
                "the baked clip bound to the rig without a single dropped track: "
                        + instance.binding().diagnostics());

        LocalPose pose = new LocalPose(skeleton.jointCount());
        instance.update(0f);
        instance.evaluate(pose);

        Vector3f scale = pose.getScale(1, new Vector3f());
        // 2 (base) * 3 (correction) — not 2, which is what a dropped correction gives, and not 3,
        // which is what a correction that replaced the base instead of composing onto it gives
        assertEquals(6f, scale.x, EPS, "the posed bone carries base x correction");
        assertEquals(6f, scale.y, EPS);
        assertEquals(6f, scale.z, EPS);
    }

    /**
     * The bake rebuilds the clip from its tracks, so everything it does not touch has to be carried across by name,
     * and anything left out is gone silently: what comes out is a valid clip that merely lacks it. Sync markers were
     * once dropped with every test green (they all read the baked tracks): an author placed a marker, saved, and got
     * a file without it.
     */
    @Test
    void theBakeCarriesAcrossEverythingItDoesNotTouch() {
        Clip base = new Clip(
                "c",
                1f,
                true,
                new Track[] {track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f})
                },
                new NotifyEvent[] {TestNotifies.point(0.4f, "footstep")},
                new ClipCurve[0],
                new SyncMarker[] {new SyncMarker(0.2f, "LeftFoot")},
                null);
        ClipDocument doc = ClipDocument.fromAsset(base);
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        Clip baked = doc.toAsset();

        assertEquals(6f, scaleAt(baked, "bone", 0f).x, EPS, "the correction still baked");
        assertEquals(1, baked.notifyCount(), "and the notify survived");
        assertEquals(1, baked.syncMarkerCount(), "and so did the sync marker");
        assertEquals("LeftFoot", baked.syncMarker(0).name());
        assertEquals(0.2f, baked.syncMarker(0).time(), EPS);
    }

    /**
     * An undo snapshot records the source and the layer, so undoing does not fold the correction
     * into the base — the same double-application hazard, one level up.
     */
    @Test
    void anUndoSnapshotRoundTripsWithoutDoublingTheCorrection() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        var snapshot = doc.snapshot();
        doc.removeAdditiveChannel(channel);
        assertEquals(2f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);

        doc.restore(snapshot);
        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS, "restored, not doubled");
        assertEquals(1, doc.additiveChannels().size());
    }

    /**
     * The editor segment says which part of the transform a correction is and how it interpolates by name, so
     * reordering either enum cannot move a saved correction onto another part. An entry naming no part is dropped, not
     * guessed: a correction on the wrong part would be baked into the clip on the next save.
     */
    @Test
    void theEditorSegmentNamesWhatEachCorrectionIs() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.ROTATION);
        key(doc, channel, 0f, 0f, 10f, 0f);

        CompoundTag entry =
                doc.editorSegment().getList("additive", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals("ROTATION", entry.getString("path"));
        assertEquals("LINEAR", entry.getString("interp"));

        CompoundTag unnamed = doc.editorSegment();
        unnamed.getList("additive", Tag.TAG_COMPOUND).getCompound(0).putString("path", "");
        doc.applyEditorSegment(unnamed);
        assertTrue(doc.additiveChannels().isEmpty(), "dropped, not put on a guessed part of the transform");
    }

    /** Removing the correction has to give the original animation back, exactly. */
    @Test
    void removingACorrectionRestoresTheOriginalAnimation() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2f, 2f, 2f, 5f, 5f, 5f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0.5f, 3f, 3f, 3f);
        assertNotEquals(2f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);

        doc.removeAdditiveChannel(channel);
        Clip back = doc.toAsset();
        assertEquals(2f, scaleAt(back, "bone", 0f).x, EPS);
        assertEquals(5f, scaleAt(back, "bone", 1f).x, EPS);
        assertEquals(
                2,
                trackOf(back, "bone", TrackPath.SCALE).keyCount(),
                "and the extra sample time the bake introduced is gone with it");
    }

    /** Corrections extend the clip, or the bake would produce a track the Clip constructor refuses. */
    @Test
    void aCorrectionPastTheLastPoseKeyExtendsTheDuration() {
        ClipDocument doc =
                document(track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {1f, 1f, 1f, 1f, 1f, 1f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 2.5f, 2f, 2f, 2f);
        assertEquals(2.5f, doc.duration(), EPS);
        assertDoesNotThrow(doc::toAsset);
    }
    // ---- the un-keyed pose, and the invariant that it must key to itself

    /**
     * The preview and the Key button must produce the same clip — the invariant the posing model rests on.
     *
     * <p>A dragged bone is shown by composing a {@link BonePose} onto the keyed correction inside the bake; Key
     * composes the same two the same way and writes a keyframe. If they disagree the character twitches at the
     * instant of keying: the pose the author got right jumps elsewhere the moment it is committed. Before this test,
     * dropping the rotation from one side's offset composition survived every scenario, because the UI scenario only
     * rotates a bone and never takes the translation branch with a non-zero offset.
     */
    @Test
    void anUnKeyedPoseBakesTheSameAsKeyingIt() {
        ClipDocument doc = document(
                track("bone", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {1, 2, 3, 1, 2, 3}),
                track("bone", TrackPath.ROTATION, new float[] {0f, 1f}, new float[] {
                    0, 0.7071068f, 0, 0.7071068f, 0, 0.7071068f, 0, 0.7071068f
                }),
                track("bone", TrackPath.SCALE, new float[] {0f, 1f}, new float[] {2, 2, 2, 2, 2, 2}));
        doc.setBakeSkeleton(rig());
        // An existing correction that already turns the bone, so the offset below has something to be turned by;
        // with an identity keyed rotation the question is invisible.
        key(doc, doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION), 0.5f, 0.25f, -0.5f, 0.75f);
        key(doc, doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.ROTATION), 0.5f, 0f, 40f, 0f);
        key(doc, doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE), 0.5f, 1.5f, 1.5f, 1.5f);

        // now move the bone: an offset AND a turn AND a resize, none of them identity
        BonePose posed = doc.posedBone("bone");
        posed.translation().set(0.4f, -0.2f, 0.9f);
        posed.rotation().set(0f, 0f, 25f);
        posed.scale().set(1.25f, 1.25f, 1.25f);
        doc.posesChanged();

        Vector3f previewT = new Vector3f(translationAt(doc.toAsset(), "bone", 0.5f));
        Quaternionf previewR = new Quaternionf(rotationAt(doc.toAsset(), "bone", 0.5f));
        Vector3f previewS = new Vector3f(scaleAt(doc.toAsset(), "bone", 0.5f));

        // key it exactly as the Key button does, then bake with no pose left
        ClipRecorder.foldPoseIntoKeys(doc, "bone", posed, 0.5f);
        doc.clearPosed();

        Vector3f keyedT = translationAt(doc.toAsset(), "bone", 0.5f);
        assertEquals(previewT.x, keyedT.x, EPS, "the offset moved when the pose was keyed");
        assertEquals(previewT.y, keyedT.y, EPS, "the offset moved when the pose was keyed");
        assertEquals(previewT.z, keyedT.z, EPS, "the offset moved when the pose was keyed");
        assertSameRotation(
                previewR, rotationAt(doc.toAsset(), "bone", 0.5f), "the rotation moved when the pose was keyed");
        assertEquals(
                previewS.x, scaleAt(doc.toAsset(), "bone", 0.5f).x, EPS, "the scale moved when the pose was keyed");
    }

    /** An un-keyed pose is not an edit: it cannot be saved, so it must not mark the document dirty. */
    @Test
    void movingABoneIsNotAnEditButKeyingItIs() {
        ClipDocument doc =
                document(track("bone", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {1, 2, 3, 1, 2, 3}));
        doc.setBakeSkeleton(rig());
        int version = doc.version();

        BonePose posed = doc.posedBone("bone");
        posed.translation().set(0.4f, 0f, 0f);
        doc.posesChanged();
        assertEquals(version, doc.version(), "moving a bone is not an edit to the clip");
        assertTrue(doc.hasPosedBones(), "but it is something waiting to be keyed");

        // And it shows, composed the way a correction composes, not added on. The bind pose turns this bone 90 degrees
        // about Y and scales it by 2, so an offset of 0.4 along the bone's own X lands 0.8 along the world's -Z.
        // Asserting `x == 1.4` would pass for an implementation that simply added the offset.
        Vector3f shown = translationAt(doc.toAsset(), "bone", 0.5f);
        assertEquals(1f, shown.x, EPS, "the offset is not added along the parent's axes");
        assertEquals(
                3f - 0.8f, shown.z, EPS, "a moved bone has to be visible before it is keyed, turned by its own base");

        ClipRecorder.foldPoseIntoKeys(doc, "bone", posed, 0.5f);
        assertTrue(doc.version() != version, "keying it IS an edit");
    }

    /**
     * Which rig the editor previews with changes the bake, and is still not an edit to the file. Both halves matter:
     * bumping the version here made the tab say "Unsaved changes" from the moment it opened; not invalidating the bake
     * would make a correction on an unanimated joint compose against identity for the rest of the session.
     */
    @Test
    void theRigTheBakeUsesIsNotAnEdit() {
        ClipDocument doc =
                document(track("other", TrackPath.TRANSLATION, new float[] {0f, 1f}, new float[] {0, 0, 0, 0, 0, 0}));
        key(doc, doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.TRANSLATION), 0.5f, 1f, 0f, 0f);
        Clip beforeRig = doc.toAsset();
        int version = doc.version();

        doc.setBakeSkeleton(rig());
        assertEquals(version, doc.version(), "the preview's rig is not a document edit");
        assertNotSame(beforeRig, doc.toAsset(), "but the bake has to notice the rig arrived");
        // bind pose: translation (3,0,0), rotation 90 deg about Y, scale 2 -> offset (1,0,0)
        // becomes base.transformPosition(offset) = 3 + rot*(2*1) on X -> 3 + (0,0,-2) ... on Z
        assertEquals(
                3f,
                translationAt(doc.toAsset(), "bone", 0.5f).x,
                EPS,
                "the correction has to compose against the rig's bind pose");
        assertEquals(
                -2f, translationAt(doc.toAsset(), "bone", 0.5f).z, EPS, "and the bind rotation has to turn the offset");
    }
    /**
     * The shared composition turns the offset by the keyed rotation.
     *
     * <p>Exists because {@link #anUnKeyedPoseBakesTheSameAsKeyingIt} cannot catch a wrong formula: the bake and the
     * Key button call the same method, so they agree by construction (deleting the {@code transform(turned)} line
     * left every test green). An invariant pins "these two agree"; only a value pins "and what they agree on is
     * right".
     *
     * <p>The value: a correction that already turns the bone 90° about Y means a further offset along the bone's own
     * +X has to come out along -Z. Adding it would leave it on +X.
     */
    @Test
    void aPosedOffsetIsTurnedByTheCorrectionItComposesOnto() {
        float[] correction = {0f, 0f, 0f};
        BonePose posed = new BonePose();
        posed.translation().set(1f, 0f, 0f);

        AdditiveBake.composeCorrection(
                correction, posed, ClipDocument.AdditivePath.TRANSLATION, new float[] {0f, 90f, 0f});

        assertEquals(0f, correction[0], EPS, "the offset was added along the wrong axes");
        assertEquals(0f, correction[1], EPS, "the offset was added along the wrong axes");
        assertEquals(-1f, correction[2], EPS, "a +X offset under a 90 deg Y correction has to come out along -Z");
    }

    /** The same, for the two paths that are not a rotation of anything. */
    @Test
    void aPosedTurnAndResizeComposeOntoTheirKeyedValues() {
        BonePose posed = new BonePose();
        posed.rotation().set(0f, 30f, 0f);
        posed.scale().set(2f, 2f, 2f);

        float[] rotation = {0f, 40f, 0f};
        AdditiveBake.composeCorrection(rotation, posed, ClipDocument.AdditivePath.ROTATION, new float[] {0f, 40f, 0f});
        assertEquals(70f, rotation[1], 1e-2f, "two turns about the same axis add up");

        float[] scale = {1.5f, 1.5f, 1.5f};
        AdditiveBake.composeCorrection(scale, posed, ClipDocument.AdditivePath.SCALE, new float[] {0f, 0f, 0f});
        assertEquals(3f, scale[0], EPS, "scales multiply, they do not add");
    }
}
