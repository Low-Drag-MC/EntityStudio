package com.lowdragmc.entitystudio.gui.editor.clip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * The clip editor's document layer. {@link Clip} throws on invalid data and a throw in a UI
 * callback takes the editor down, so most of what is pinned here is "an edit that used to be
 * impossible to express is now merely refused".
 */
class ClipDocumentTest {

    private static final float EPS = 1e-5f;

    // ------------------------------------------------------------------ fixtures

    /** A CUBIC translation track: two keys, each {@code (inTangent, value, outTangent)}. */
    private static Track cubicTranslation() {
        return new Track("Root", TrackPath.TRANSLATION, Interpolation.CUBIC, new float[] {0f, 2f}, new float[] {
            // key 0: in (0,0,0)  value (1,0,0)  out (3,0,0)
            0,
            0,
            0,
            1,
            0,
            0,
            3,
            0,
            0,
            // key 1: in (5,0,0)  value (0.5,0,0)  out (0,0,0)
            5,
            0,
            0,
            0.5f,
            0,
            0,
            0,
            0,
            0
        });
    }

    private static Track linearRotation() {
        return new Track("Head", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0, 0, 0, 1, 0, 0, 0.7071068f, 0.7071068f
        });
    }

    private static Clip walk() {
        RootMotionTrack rootMotion = new RootMotionTrack(
                new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 2f}, new float[] {
                    0, 0, 0, 2, 0, 0
                }),
                2f);
        return new Clip(
                "walk",
                2f,
                true,
                new Track[] {cubicTranslation(), linearRotation()},
                new NotifyEvent[] {TestNotifies.point(0.5f, "footstep")},
                rootMotion);
    }

    private static Skeleton twoJoints() {
        return new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Head", 0)}, new LocalPose(2));
    }

    private static void assertSamplesEqual(Clip expected, Clip actual, Skeleton skeleton) {
        LocalPose a = new LocalPose(skeleton.jointCount());
        LocalPose b = new LocalPose(skeleton.jointCount());
        ClipBinding bindA = ClipBinding.bind(expected, skeleton);
        ClipBinding bindB = ClipBinding.bind(actual, skeleton);
        SampleCursors cursorsA = new SampleCursors(expected);
        SampleCursors cursorsB = new SampleCursors(actual);
        for (float t = 0f; t <= expected.duration(); t += 0.05f) {
            skeleton.copyBindPoseTo(a);
            skeleton.copyBindPoseTo(b);
            expected.sample(t, bindA, a, cursorsA);
            actual.sample(t, bindB, b, cursorsB);
            for (int j = 0; j < skeleton.jointCount(); j++) {
                String where = " at joint " + j + ", t=" + t;
                assertEquals(a.tx(j), b.tx(j), EPS, "tx" + where);
                assertEquals(a.ty(j), b.ty(j), EPS, "ty" + where);
                assertEquals(a.tz(j), b.tz(j), EPS, "tz" + where);
                assertEquals(a.rx(j), b.rx(j), EPS, "rx" + where);
                assertEquals(a.ry(j), b.ry(j), EPS, "ry" + where);
                assertEquals(a.rz(j), b.rz(j), EPS, "rz" + where);
                assertEquals(a.rw(j), b.rw(j), EPS, "rw" + where);
                assertEquals(a.sx(j), b.sx(j), EPS, "sx" + where);
                assertEquals(a.sy(j), b.sy(j), EPS, "sy" + where);
                assertEquals(a.sz(j), b.sz(j), EPS, "sz" + where);
            }
        }
    }

    // ------------------------------------------------------------------ round trip

    @Test
    void aDocumentRoundTripsAClipUnchanged() {
        Clip original = walk();

        Clip back = ClipDocument.fromAsset(original).toAsset();

        assertEquals("walk", back.name());
        assertEquals(2f, back.duration(), EPS);
        assertTrue(back.loop());
        assertEquals(2, back.trackCount());
        assertEquals(1, back.notifyCount());
        assertEquals("footstep", back.notify(0).label());
        assertEquals(original.notify(0).id(), back.notify(0).id(), "the notify's id is carried through");
        assertNotNull(back.rootMotion(), "root motion is carried through verbatim, not re-extracted");
        assertSamplesEqual(original, back, twoJoints());
    }

    /**
     * The one that a naive "a key is a value" model breaks silently: glTF CUBICSPLINE stores three
     * vectors per key, and losing two of them still produces a clip that loads and plays.
     */
    @Test
    void cubicTangentsSurviveTheDocument() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);
        assertNotNull(channel);
        assertEquals(Interpolation.CUBIC, channel.interp());
        assertEquals(3f, channel.key(0).outTangent()[0], EPS);
        assertEquals(5f, channel.key(1).inTangent()[0], EPS);
        assertEquals(1f, channel.key(0).value()[0], EPS);
        assertEquals(0.5f, channel.key(1).value()[0], EPS);

        Track rebuilt = doc.toAsset().track(0);
        assertEquals(Interpolation.CUBIC, rebuilt.interp());
        // (in, value, out) per key, three components each
        assertEquals(3f, rebuilt.copyValues()[6], EPS);
        assertEquals(5f, rebuilt.copyValues()[9], EPS);
    }

    @Test
    void theAssetIsCachedUntilSomethingChanges() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        Clip first = doc.toAsset();
        assertSame(first, doc.toAsset(), "a preview detects change by identity; equal versions must be one instance");

        doc.setLoop(false);
        assertNotSame(first, doc.toAsset());
    }

    // ------------------------------------------------------------------ keys

    @Test
    void insertingAKeyWhereOneAlreadyIsOverwritesIt() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);

        doc.insertKey(channel, 2f, new float[] {9f, 9f, 9f});

        assertEquals(
                2, channel.keyCount(), "Track needs strictly ascending times; two keys at one instant cannot exist");
        assertEquals(9f, channel.key(1).value()[0], EPS);
    }

    @Test
    void movingAKeyOntoAnotherIsRefusedRatherThanMerging() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);

        assertFalse(doc.moveKey(channel, channel.key(0), 2f), "the drag is refused, not silently destructive");
        assertEquals(2, channel.keyCount());
        assertEquals(0f, channel.key(0).time(), EPS);
    }

    @Test
    void movingAKeyPastItsNeighbourReordersTheChannel() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);
        ClipDocument.Key first = channel.key(0);

        assertTrue(doc.moveKey(channel, first, 3f));

        assertEquals(1, channel.indexOf(first), "keys stay sorted so buildTrack cannot produce descending times");
        // and the asset it builds is still legal
        assertEquals(3f, doc.toAsset().track(0).endTime(), EPS);
    }

    @Test
    void aChannelWithNoKeysIsNotATrack() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.ensureChannel("Head", TrackPath.SCALE, Interpolation.LINEAR);

        assertEquals(3, doc.channels().size(), "the empty row stays in the editor");
        assertEquals(2, doc.toAsset().trackCount(), "but a track with no keyframes is not written");

        doc.insertKey(channel, 0.5f, new float[] {1f, 1f, 1f});
        assertEquals(3, doc.toAsset().trackCount());
    }

    /**
     * ⚠️ This test used to assert the <b>opposite</b>, and it was wrong.
     *
     * <p>It pinned "switching to CUBIC reproduces the same curve", which the one-sided neighbour
     * slopes it was written against genuinely did — each Hermite segment collapsed back onto its own
     * chord. So the setting changed nine numbers per key and changed nothing anyone could see, which
     * is exactly what was reported: <i>"cubic 和 linear 感觉渲染没区别"</i>. The test name promised
     * the behaviour was intended; it was a bug with a green test standing over it.
     *
     * <p>Unreal's automatic tangent is the central difference through the two neighbours
     * ({@code RichCurve.cpp:680-755}), which is a real curve.
     */
    @Test
    void switchingALinearChannelToCubicActuallyCurvesIt() {
        Track linear =
                new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f, 2f}, new float[] {
                    0, 0, 0, 4, 1, 0, 6, 5, 0
                });
        Clip original = new Clip("ramp", 2f, false, new Track[] {linear}, Clip.NO_NOTIFIES, null);
        ClipDocument doc = ClipDocument.fromAsset(original);
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);

        doc.setInterpolation(channel, Interpolation.CUBIC);

        assertEquals(Interpolation.CUBIC, doc.toAsset().track(0).interp());
        // (next - previous) / (nextTime - previousTime) = (6 - 0) / (2 - 0), the same arriving and
        // leaving, and flat at both ends so the curve does not shoot past its first and last key
        assertEquals(3f, channel.key(1).inTangent()[0], EPS);
        assertEquals(3f, channel.key(1).outTangent()[0], EPS);
        assertEquals(0f, channel.key(0).outTangent()[0], EPS);
        assertEquals(0f, channel.key(2).inTangent()[0], EPS);

        // the keys themselves are untouched — a smoothing that moved them would be a different clip
        assertEquals(0f, doc.sampleComponent(channel, 0, 0f), EPS);
        assertEquals(4f, doc.sampleComponent(channel, 0, 1f), EPS);
        assertEquals(6f, doc.sampleComponent(channel, 0, 2f), EPS);
        // and BETWEEN them it is no longer the straight line. Hermite with p0=0, m0=0, p1=4, m1=3
        // over one second: 0.5·4 − 0.125·3 = 1.625, against LINEAR's 2.
        assertEquals(1.625f, doc.sampleComponent(channel, 0, 0.5f), EPS);
    }

    /** The same rule for a key added later, so one channel does not mix two tangent conventions. */
    @Test
    void aKeyAddedToACubicChannelGetsTheSameAutomaticTangent() {
        Track cubic = new Track("Root", TrackPath.TRANSLATION, Interpolation.CUBIC, new float[] {0f, 2f}, new float[] {
            0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 6, 0, 0, 0, 0, 0
        });
        ClipDocument doc =
                ClipDocument.fromAsset(new Clip("ramp", 2f, false, new Track[] {cubic}, Clip.NO_NOTIFIES, null));
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);

        ClipDocument.Key added = doc.insertKey(channel, 1f, new float[] {4f, 0f, 0f});

        assertEquals(3f, added.inTangent()[0], EPS, "(6 - 0) / (2 - 0)");
        assertEquals(3f, added.outTangent()[0], EPS, "arrive and leave are the same in auto mode");
        // its neighbours are left exactly as the author had them — inserting is not a reset
        assertEquals(0f, channel.key(0).outTangent()[0], EPS);
        assertEquals(0f, channel.key(2).inTangent()[0], EPS);
    }

    /**
     * The Skeleton Tree greys out a joint this clip does not animate. A joint the base animation
     * ignores but the author has corrected <b>is</b> animated by the clip anyone plays, because the
     * correction is baked into the tracks on the way out — so it must stop being greyed the moment
     * it is keyed, or the tree goes on calling a bone unused after it has been posed.
     */
    @Test
    void aJointWithOnlyACorrectionCountsAsAnimated() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        assertFalse(doc.animatedJoints().contains("Tail"));

        ClipDocument.AdditiveChannel channel = doc.ensureAdditiveChannel("Tail", ClipDocument.AdditivePath.ROTATION);
        assertFalse(
                doc.animatedJoints().contains("Tail"),
                "an empty correction row is not a correction — sourceAsset drops it");

        doc.insertKey(channel, 0.5f, new float[] {0f, 12f, 0f});
        assertTrue(doc.animatedJoints().contains("Tail"));
    }

    // ------------------------------------------------------------------ the preview rig

    /**
     * What the editor previews this clip on — a Source Model or a Prefab, and the skeleton when that
     * is not the subject's own — is saved <b>with the clip</b>, in the editor-only segment the
     * runtime never reads. It lived on the view before, which meant picking one, saving, and
     * reopening put you back where you started.
     */
    @Test
    void thePreviewSubjectSurvivesBeingSavedAndReopened() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.setPreviewSubject(PreviewSubject.source("file:source/amy.es_source"));
        doc.setPreviewSkeletonRef("file:skeleton/amy.es_skeleton");

        ClipDocument reopened = ClipDocument.fromFileTag(doc.toFileTag());

        assertEquals(PreviewSubject.source("file:source/amy.es_source"), reopened.previewSubject());
        assertEquals("file:skeleton/amy.es_skeleton", reopened.previewSkeletonRef());

        doc.setPreviewSubject(PreviewSubject.prefab("entitystudio:hfman"));
        assertEquals(
                PreviewSubject.prefab("entitystudio:hfman"),
                ClipDocument.fromFileTag(doc.toFileTag()).previewSubject(),
                "a prefab subject too");
    }

    /** A clip that never recorded one reads back empty rather than inventing something. */
    @Test
    void aClipWithNoPreviewRecordedComesBackWithNone() {
        ClipDocument reopened =
                ClipDocument.fromFileTag(ClipDocument.fromAsset(walk()).toFileTag());

        assertEquals(PreviewSubject.NONE, reopened.previewSubject());
        assertEquals("", reopened.previewSkeletonRef());
    }

    /**
     * A clip saved before the subject existed recorded a bare mesh. The document keeps that as what
     * it is — a legacy reference for whoever opens the tab to trace back to the source it was
     * imported from, which takes the library — invents no subject from it, keeps the skeleton
     * beside it, and does not carry the old key forward.
     */
    @Test
    void aClipThatRecordedABareMeshKeepsItForMigrationAndDropsTheKey() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        CompoundTag file = doc.toFileTag();
        CompoundTag editor = file.getCompound("esEditor");
        editor.putString("previewMesh", "file:mesh/amy.es_mesh");
        editor.putString("previewSkeleton", "file:skeleton/amy.es_skeleton");
        file.put("esEditor", editor);

        ClipDocument reopened = ClipDocument.fromFileTag(file);

        assertEquals(PreviewSubject.NONE, reopened.previewSubject());
        assertEquals("file:mesh/amy.es_mesh", reopened.legacyPreviewMeshRef());
        assertEquals("file:skeleton/amy.es_skeleton", reopened.previewSkeletonRef());
        assertFalse(
                reopened.toFileTag().getCompound("esEditor").contains("previewMesh"),
                "the old key is not carried forward once the file is written again");
        assertEquals("", ClipDocument.fromFileTag(reopened.toFileTag()).legacyPreviewMeshRef());
    }

    /**
     * ⚠️ Choosing a preview subject is an edit; the inference that fills one in when a tab opens is not.
     *
     * <p>This editor has had the "unsaved from the moment it opened" bug twice, and both times the
     * cause was the same shape: something that runs by itself on arrival moved the version, so Save
     * cleared a flag that came straight back. Inference is a guess offered on arrival.
     */
    @Test
    void inferringAPreviewIsNotAnEditButChoosingOneIs() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        int opened = doc.version();

        doc.setPreviewIfUnset(PreviewSubject.source("file:source/amy.es_source"), "file:skeleton/amy.es_skeleton");

        assertEquals(opened, doc.version(), "inference must not dirty a clip nobody has touched");
        assertEquals(PreviewSubject.source("file:source/amy.es_source"), doc.previewSubject());
        assertEquals("file:skeleton/amy.es_skeleton", doc.previewSkeletonRef());

        doc.setPreviewSubject(PreviewSubject.source("file:source/other.es_source"));
        assertNotEquals(opened, doc.version(), "picking one by hand is an edit and has to be saved");
    }

    /** And it only fills what is missing — a clip that recorded one keeps it. */
    @Test
    void inferenceDoesNotOverwriteAPreviewTheClipAlreadyCarries() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.setPreviewSubject(PreviewSubject.prefab("entitystudio:chosen"));

        doc.setPreviewIfUnset(
                PreviewSubject.source("file:source/guessed.es_source"), "file:skeleton/guessed.es_skeleton");

        assertEquals(PreviewSubject.prefab("entitystudio:chosen"), doc.previewSubject());
        assertEquals(
                "file:skeleton/guessed.es_skeleton",
                doc.previewSkeletonRef(),
                "the half that was missing is still filled in");
    }

    @Test
    void tangentsAreKeptWhenLeavingCubicSoComingBackIsNotAFreshGuess() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);

        doc.setInterpolation(channel, Interpolation.LINEAR);
        doc.setInterpolation(channel, Interpolation.CUBIC);

        assertEquals(3f, channel.key(0).outTangent()[0], EPS);
        assertEquals(5f, channel.key(1).inTangent()[0], EPS);
    }

    /**
     * {@link Track}'s contract says adjacent rotation keys are hemisphere-corrected and sampling
     * does not re-check. Import guarantees it; an author typing a quaternion does not.
     */
    @Test
    void aHandTypedRotationKeyIsHemisphereCorrectedOnTheWayOut() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel head = doc.channel("Head", TrackPath.ROTATION);
        // the same rotation as the imported second key, written the other way round
        doc.setKeyValue(head, head.key(1), 2, -0.7071068f);
        doc.setKeyValue(head, head.key(1), 3, -0.7071068f);

        float[] values = doc.toAsset().track(1).copyValues();
        float dot = values[0] * values[4] + values[1] * values[5] + values[2] * values[6] + values[3] * values[7];

        assertTrue(dot >= 0f, "adjacent rotation keys must not take the long way round; dot was " + dot);
        assertEquals(0.7071068f, values[6], EPS);
        assertEquals(0.7071068f, values[7], EPS);
    }

    @Test
    void samplingAChannelIsWhatKeyingAnUntouchedJointStartsFrom() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.Channel channel = doc.channel("Head", TrackPath.ROTATION);
        float[] out = new float[4];

        assertTrue(doc.sample(channel, 0f, out));
        assertEquals(1f, out[3], EPS);

        assertFalse(
                doc.sample(doc.ensureChannel("Head", TrackPath.SCALE, Interpolation.LINEAR), 0f, out),
                "an empty channel has nothing to sample and must say so rather than return garbage");
    }

    // ------------------------------------------------------------------ duration

    @Test
    void durationNeverFallsBelowTheContent() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        doc.setAuthoredDuration(0.1f);

        assertEquals(2f, doc.duration(), EPS, "shortening below the keys is what Clip's constructor throws on");
        assertEquals(2f, doc.toAsset().duration(), EPS);
    }

    @Test
    void durationCanBePaddedPastTheContent() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        doc.setAuthoredDuration(5f);

        assertEquals(5f, doc.duration(), EPS);
        assertEquals(5f, doc.toAsset().duration(), EPS);
    }

    @Test
    void anEmptyDocumentStillProducesALegalClip() {
        Clip asset = ClipDocument.empty("blank").toAsset();

        assertEquals("blank", asset.name());
        assertEquals(ClipDocument.MIN_DURATION, asset.duration(), EPS);
        assertEquals(0, asset.trackCount());
    }

    // ------------------------------------------------------------------ notifies

    /** Persona's "Add Notify Track": a named row of the timeline, kept by the asset even while empty. */
    @Test
    void anAddedTrackIsNamedAndSurvivesTheFileEvenWhileEmpty() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        assertEquals(1, doc.notifyTrackCount(), "one track, holding the clip's one notify");
        assertEquals(1, doc.addNotifyTrack(), "the new track's index");
        assertEquals(2, doc.notifyTrackCount());
        assertEquals("2", doc.notifyTrackNames().get(1), "Persona's default name is the one-based index");
        doc.renameNotifyTrack(1, "Hands");
        assertEquals(1, doc.toAsset().notifyCount(), "a track carries no notify: the list does not change");
        assertEquals(2, doc.toAsset().notifyTrackCount(), "but the asset knows the track");
        ClipDocument reopened = ClipDocument.fromFileTag(doc.toFileTag());
        assertEquals(List.of("1", "Hands"), reopened.notifyTrackNames(), "an empty, renamed track comes back");
    }

    /** A name alone is worth writing: the only track, renamed, comes back renamed. */
    @Test
    void renamingTheOnlyTrackIsWrittenEvenWithNoSpareRow() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.renameNotifyTrack(0, "Feet");
        assertTrue(doc.toFileTag().contains("notifyTracks"), "a name is not implied by the notifies");
        assertEquals(List.of("Feet"), ClipDocument.fromFileTag(doc.toFileTag()).notifyTrackNames());
    }

    /** A track a notify stands on exists whether or not the file named it. */
    @Test
    void tracksInUseAreCoveredEvenWhenTheFileNamesFewer() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.addNotifyTrack();
        doc.renameNotifyTrack(0, "Feet"); // a name, so the file lists the tracks at all
        doc.addNotify(0.3f, 1, new TestNotifies.Named("swing"));
        CompoundTag file = doc.toFileTag();
        assertEquals(
                2,
                file.getList("notifyTracks", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
        file.getList("notifyTracks", net.minecraft.nbt.Tag.TAG_COMPOUND).remove(1); // a hand-edited file
        ClipDocument reopened = ClipDocument.fromFileTag(file);
        assertEquals(List.of("Feet", "2"), reopened.notifyTrackNames(), "grown to cover the notify's track");
        assertEquals(1, notifyNamed(reopened, "swing").track(), "and the notify is still on it");
        // and tracks that say nothing the notifies do not are not written at all
        ClipDocument plain = ClipDocument.fromAsset(walk());
        assertFalse(plain.toFileTag().contains("notifyTracks"), "one track, default name: implied");
    }

    /** Insert shifts what is below it; remove closes the gap; the last track and an occupied one are protected. */
    @Test
    void insertingAndRemovingTracksMovesTheNotifiesWithThem() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.addNotifyTrack();
        doc.addNotifyTrack();
        ClipDocument.NotifyItem swing = doc.addNotify(0.3f, 2, new TestNotifies.Named("swing"));
        assertEquals(3, doc.notifyTrackCount());
        // ⚠️ Through the list, not the document: the document's Remove Track always takes the
        // notifies with it (the lane's menu says how many first), so the refusal for an occupied
        // track is only reachable here — and it is the whole of what withNotifies=false means.
        assertFalse(doc.notifyLanes().removeTrack(2, false), "track 2 carries a notify");
        assertFalse(doc.notifyLanes().removeTrack(0, false), "so does track 0 (the clip's footstep)");
        assertTrue(doc.removeNotifyTrack(1), "track 1 is empty");
        assertEquals(2, doc.notifyTrackCount());
        assertEquals(1, swing.track(), "the notify below the gap moved up one");
        assertEquals(1, assetNotifyNamed(doc, "swing").track(), "and the asset agrees");
        assertFalse(doc.removeNotifyTrack(3), "no such track");
        assertEquals(0, doc.insertNotifyTrack(0), "Insert Track Above the first");
        assertEquals(2, swing.track(), "everything moved down one");
        assertEquals(1, notifyNamed(doc, "footstep").track());
        assertTrue(doc.removeNotifyTrack(2), "an occupied track goes, and takes its notifies");
        assertEquals(1, doc.notifies().size());
        ClipDocument single = ClipDocument.empty("bare");
        assertEquals(1, single.notifyTrackCount());
        assertFalse(single.removeNotifyTrack(0), "the last track standing");
    }

    /** Ids are the document's: unique, kept across a round trip, and fresh for every add. */
    @Test
    void notifyIdsAreUniqueAndKept() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.NotifyItem a = doc.addNotify(0.3f, 0, new TestNotifies.Named("a"));
        ClipDocument.NotifyItem b = doc.addNotify(0.4f, 0, new TestNotifies.Named("b"));
        assertTrue(a.id() != b.id() && a.id() != notifyNamed(doc, "footstep").id());
        ClipDocument reopened = ClipDocument.fromFileTag(doc.toFileTag());
        assertEquals(a.id(), notifyNamed(reopened, "a").id());
        assertSame(notifyNamed(reopened, "b"), reopened.notifyById(b.id()));
        doc.removeNotify(b);
        assertTrue(doc.addNotify(0.5f, 0, new TestNotifies.Named("c")).id() > b.id(), "an id is never reused");
    }

    /** "Replace with Notify State...": the same place, another type, the width following the kind. */
    @Test
    void replacingTheNotifyFollowsTheNewKind() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        ClipDocument.NotifyItem item = notifyNamed(doc, "footstep");
        assertFalse(item.isState());
        doc.replaceNotify(item, new TestNotifies.NamedState("footstep"));
        assertTrue(item.isState());
        assertEquals(NotifyEvent.MIN_STATE_DURATION, item.duration(), 1e-6f);
        doc.setNotifyDuration(item, 0.4f);
        doc.replaceNotify(item, new TestNotifies.Named("footstep"));
        assertFalse(item.isState());
        assertEquals(0f, item.duration(), 0f, "an instant has no width");
    }

    // notifies sort by time, so "the one I added" is found by name, not by where it landed
    private static ClipDocument.NotifyItem notifyNamed(ClipDocument doc, String name) {
        return doc.notifies().stream()
                .filter(n -> n.label().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static NotifyEvent assetNotifyNamed(ClipDocument doc, String name) {
        Clip clip = doc.toAsset();
        for (int i = 0; i < clip.notifyCount(); i++) {
            if (clip.notify(i).label().equals(name)) {
                return clip.notify(i);
            }
        }
        throw new AssertionError("no notify named " + name);
    }

    /** Undo restores the tracks with the notifies: a snapshot is the list AND its rows. */
    @Test
    void replacingNotifiesRestoresTheTracksToo() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        doc.addNotifyTrack();
        var before = doc.notifies().stream().map(ClipDocument.NotifyItem::copy).toList();
        var tracksBefore = List.copyOf(doc.notifyTrackNames());
        doc.addNotifyTrack();
        doc.addNotify(0.3f, 2, new TestNotifies.Named("swing"));
        doc.replaceNotifies(before, tracksBefore);
        assertEquals(2, doc.notifyTrackCount());
        assertEquals(1, doc.notifies().size());
    }

    @Test
    void notifiesStaySortedAndInsideTheClip() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        ClipDocument.NotifyItem late = doc.addNotify(1.5f, 0, new TestNotifies.Named("land"));
        doc.addNotify(0.2f, 0, new TestNotifies.Named("anticipate"));
        doc.moveNotify(late, -3f);

        assertEquals(0f, late.time(), EPS, "a negative event time is outside [0, duration] and would throw");
        assertEquals(3, doc.toAsset().notifyCount());
        for (int i = 1; i < doc.toAsset().notifyCount(); i++) {
            assertTrue(doc.toAsset().notify(i - 1).time()
                    <= doc.toAsset().notify(i).time());
        }
    }

    @Test
    void aNotifyPastTheLastKeyStretchesTheClipRatherThanBeingClipped() {
        ClipDocument doc = ClipDocument.fromAsset(walk());

        doc.addNotify(4f, 0, new TestNotifies.Named("late"));

        assertEquals(4f, doc.duration(), EPS);
        assertEquals(4f, doc.toAsset().notify(1).time(), EPS);
    }

    // ------------------------------------------------------------------ undo

    @Test
    void snapshotAndRestoreReturnsTheDocumentToWhereItWas() {
        ClipDocument doc = ClipDocument.fromAsset(walk());
        var before = doc.snapshot();

        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);
        doc.moveKey(channel, channel.key(0), 0.75f);
        doc.addNotify(1f, 0, new TestNotifies.Named("extra"));
        doc.setLoop(false);

        doc.restore(before);

        assertTrue(doc.loop());
        assertEquals(1, doc.toAsset().notifyCount());
        assertSamplesEqual(walk(), doc.toAsset(), twoJoints());
    }

    // ------------------------------------------------------------------ wire format

    /**
     * {@link com.lowdragmc.entitystudio.runtime.asset.ClipCodec} writes these as bytes. Reordering
     * either enum silently reinterprets every clip already on disk.
     */
    /**
     * ⚠️ A write that changes nothing the file records is not an edit.
     *
     * <p>This is the "always dirty" bug, and it is worth the whole comment. The Basic Settings row
     * <b>reads</b> {@code duration()} — the effective duration, {@code max(authored, contentEnd)} —
     * and <b>writes</b> {@code setAuthoredDuration}, the floor. A clip imported at 50/3 seconds
     * displays as {@code 16.6667}, and the value that comes back out of the widget is that rounded
     * number, not the one that went in. It differs from {@code authoredDuration} in the seventh
     * decimal, so the setter took it, bumped the version, and the document was dirty.
     *
     * <p>Then it happened again on the next rebuild. Save cleared the flag and the very next commit
     * set it back, with <b>no history entry to show for it</b> — the snapshot comparison in
     * {@code commitEdit} found the two tags identical and pushed nothing, but the version had
     * already moved. An author sees "Unsaved changes" forever and can neither find nor undo it.
     *
     * <p>The fix is not to round the display. It is that {@code authoredDuration} below the content
     * <b>is not written to the file at all</b> ({@code sourceAsset} uses {@code duration()}), so a
     * change to it that leaves {@code duration()} where it was has changed nothing that could ever
     * be saved.
     */
    @Test
    void aDurationWriteThatChangesNothingObservableIsNotAnEdit() {
        Clip clip = new Clip(
                "run",
                50f / 3f,
                true,
                new Track[] {
                    new Track(
                            "Root",
                            TrackPath.TRANSLATION,
                            Interpolation.LINEAR,
                            new float[] {0f, 50f / 3f},
                            new float[] {0, 0, 0, 1, 0, 0})
                },
                Clip.NO_NOTIFIES,
                null);
        ClipDocument document = ClipDocument.fromAsset(clip);
        int version = document.version();

        // what the widget shows, parsed back — six significant digits, as in the screenshot
        document.setAuthoredDuration(16.6667f);

        assertEquals(
                version,
                document.version(),
                "a rounded round-trip of the displayed duration must not dirty the document");
        assertEquals(50f / 3f, document.duration(), EPS, "and it must not shorten the clip below its own keys either");
    }

    @Test
    void aDurationWriteThatDoesChangeTheClipIsStillAnEdit() {
        ClipDocument document = ClipDocument.fromAsset(walk());
        int version = document.version();
        document.setAuthoredDuration(9f); // past the content: this one really does pad the clip
        assertTrue(document.version() != version, "padding past the content is a real edit");
        assertEquals(9f, document.duration(), EPS);
    }

    @Test
    void trackPathAndInterpolationOrdinalsAreTheWireFormat() {
        assertEquals(0, TrackPath.TRANSLATION.ordinal());
        assertEquals(1, TrackPath.ROTATION.ordinal());
        assertEquals(2, TrackPath.SCALE.ordinal());
        assertEquals(0, Interpolation.STEP.ordinal());
        assertEquals(1, Interpolation.LINEAR.ordinal());
        assertEquals(2, Interpolation.CUBIC.ordinal());
    }

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

    @Test
    void theRootMotionSwitchIsPartOfTheDocumentItsAssetAndItsSnapshot() {
        ClipDocument doc = ClipDocument.empty("c");
        assertFalse(doc.enableRootMotion());
        int before = doc.version();
        doc.setEnableRootMotion(true);
        assertNotEquals(before, doc.version());
        assertTrue(doc.toAsset().enableRootMotion());
        assertTrue(ClipDocument.fromAsset(doc.toAsset()).enableRootMotion());

        CompoundTag snapshot = doc.snapshot();
        doc.setEnableRootMotion(false);
        assertFalse(doc.toAsset().enableRootMotion());
        doc.restore(snapshot);
        assertTrue(doc.enableRootMotion());
        assertTrue(doc.toAsset().enableRootMotion());
    }

    /** The same for Force Root Lock — ⚠️ {@code restore} copies field by field, so the undo stack needs it named there. */
    @Test
    void theForceRootLockIsPartOfTheDocumentItsAssetAndItsSnapshot() {
        ClipDocument doc = ClipDocument.empty("c");
        assertFalse(doc.forceRootLock());
        int before = doc.version();
        doc.setForceRootLock(true);
        assertNotEquals(before, doc.version());
        assertTrue(doc.toAsset().forceRootLock());
        assertTrue(ClipDocument.fromAsset(doc.toAsset()).forceRootLock());

        CompoundTag snapshot = doc.snapshot();
        doc.setForceRootLock(false);
        assertFalse(doc.toAsset().forceRootLock());
        doc.restore(snapshot);
        assertTrue(doc.forceRootLock());
        assertTrue(doc.toAsset().forceRootLock());
    }

    /**
     * The additive settings are the clip's, so they go through the asset, the file and the undo
     * stack — doc 30 §3.2. ⚠️ {@code restore} copies field by field, so a field left out of it is
     * one the undo stack silently drops.
     */
    @Test
    void theAdditiveSettingsArePartOfTheDocumentItsAssetAndItsSnapshot() {
        ClipDocument doc = ClipDocument.empty("c");
        assertFalse(doc.additive().isAdditive());

        int before = doc.version();
        doc.setAdditiveType(AdditiveType.ROTATION_OFFSET_MESH_SPACE);
        doc.setAdditiveBasePose(AdditiveBasePose.ANIM_FRAME);
        doc.setAdditiveBaseClip("entitystudio:idle");
        doc.setAdditiveBaseFrame(4);
        assertNotEquals(before, doc.version(), "each of those is an edit");

        AdditiveSettings asset = doc.toAsset().additive();
        assertEquals(AdditiveType.ROTATION_OFFSET_MESH_SPACE, asset.type());
        assertEquals(AdditiveBasePose.ANIM_FRAME, asset.basePose());
        assertEquals("entitystudio:idle", asset.baseClipRef());
        assertEquals(4, asset.baseFrame());
        assertEquals(asset, ClipDocument.fromAsset(doc.toAsset()).additive(), "and it survives a reload");

        CompoundTag snapshot = doc.snapshot();
        doc.setAdditiveType(AdditiveType.NONE);
        assertFalse(doc.toAsset().additive().isAdditive());
        doc.restore(snapshot);
        assertEquals(AdditiveType.ROTATION_OFFSET_MESH_SPACE, doc.additive().type(), "undo brings it back");
        assertEquals(4, doc.additive().baseFrame());
    }

    @Test
    void aNegativeAdditiveBaseFrameIsClampedRatherThanStored() {
        ClipDocument doc = ClipDocument.empty("c");
        doc.setAdditiveType(AdditiveType.LOCAL_SPACE);
        doc.setAdditiveBaseFrame(-5);
        assertEquals(0, doc.additive().baseFrame());
    }
}
