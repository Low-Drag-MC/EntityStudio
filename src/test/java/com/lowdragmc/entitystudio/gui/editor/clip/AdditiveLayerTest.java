package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The additive layer: Unreal's Additive Layer Tracks, and the three lines of composition maths
 * copied out of {@code AnimDataModel.cpp:647-666}.
 *
 * <p>Every case here is built so that the <b>wrong</b> version of the maths gives a different
 * answer. That is not a stylistic preference: {@code base * layer} and {@code layer * base} agree
 * whenever either is identity, and {@code base.transformPosition(offset)} and
 * {@code base.translation + offset} agree whenever the base rotation is identity and its scale is
 * one — which is to say, in every test anyone would write first.
 */
class AdditiveLayerTest {

    private static final float EPS = 1e-4f;

    // ---- fixtures

    private static Skeleton rig() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(0, 0f, 0f, 0f);
        // a bind pose that is emphatically not identity, so "fell back to identity" is visible
        bind.setTranslation(1, 3f, 0f, 0f);
        bind.setRotation(1, 0f, 0.7071068f, 0f, 0.7071068f);   // 90 degrees about Y
        bind.setScale(1, 2f, 2f, 2f);
        return new Skeleton(new Joint[]{new Joint("root", -1), new Joint("bone", 0)}, bind);
    }

    private static Track track(String joint, TrackPath path, float[] times, float[] values) {
        return new Track(joint, path, Interpolation.LINEAR, times, values);
    }

    private static Clip clip(Track... tracks) {
        return new Clip("c", 1f, false, tracks, new ClipEvent[0], null);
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
     * ⚠️ {@code rotation = base * layer}, not {@code layer * base}.
     *
     * <p>The base turns 90° about Y and the correction turns 30° about X. In the bone's own frame
     * (base first) the result differs from applying the correction in the parent's frame, and the
     * two are only equal if one of them is identity.
     */
    @Test
    void rotationComposesAsBaseTimesLayerNotTheOtherWayRound() {
        Quaternionf base = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(track("bone", TrackPath.ROTATION,
                new float[]{0f, 1f},
                new float[]{base.x, base.y, base.z, base.w, base.x, base.y, base.z, base.w}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.ROTATION);
        key(doc, channel, 0f, 30f, 0f, 0f);
        key(doc, channel, 1f, 30f, 0f, 0f);

        Quaternionf actual = rotationAt(doc.toAsset(), "bone", 0f);
        Quaternionf right = new Quaternionf(base).mul(new Quaternionf().rotateX((float) Math.toRadians(30)));
        Quaternionf wrong = new Quaternionf().rotateX((float) Math.toRadians(30)).mul(base);

        assertSameRotation(right, actual, "base * layer");
        assertNotEquals(1f, Math.abs(wrong.dot(actual)), 1e-3f,
                "the two orders must be distinguishable, or this test proves nothing");
    }

    /**
     * ⚠️ {@code translation = base.transformPosition(offset)}, not {@code base.translation + offset}.
     *
     * <p>Base: 90° about Y, scale 2, sitting at (10, 0, 0). A correction of (1, 0, 0) in the bone's
     * own frame is scaled to (2, 0, 0) and then rotated to (0, 0, -2), landing at (10, 0, -2).
     * Plain addition would land at (11, 0, 0) — a different axis entirely.
     */
    @Test
    void translationIsTransformedByTheBaseNotAddedToIt() {
        Quaternionf base = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(
                track("bone", TrackPath.TRANSLATION, new float[]{0f, 1f},
                        new float[]{10f, 0f, 0f, 10f, 0f, 0f}),
                track("bone", TrackPath.ROTATION, new float[]{0f, 1f},
                        new float[]{base.x, base.y, base.z, base.w, base.x, base.y, base.z, base.w}),
                track("bone", TrackPath.SCALE, new float[]{0f, 1f},
                        new float[]{2f, 2f, 2f, 2f, 2f, 2f}));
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
        ClipDocument doc = document(track("bone", TrackPath.SCALE, new float[]{0f, 1f},
                new float[]{2f, 4f, 8f, 2f, 4f, 8f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 1.5f, 0.5f, 1f);
        key(doc, channel, 1f, 1.5f, 0.5f, 1f);

        Vector3f actual = scaleAt(doc.toAsset(), "bone", 0f);
        assertEquals(3f, actual.x, EPS);
        assertEquals(2f, actual.y, EPS);
        assertEquals(8f, actual.z, EPS);
    }

    /**
     * ⚠️ Compose at every key, then interpolate — not the reverse.
     *
     * <p>The base spins 180° about Y over one second and the correction is a constant 90° about Y.
     * Composing per key gives keys at 90° and 270°, and halfway between them is 180°. Interpolating
     * the base first (nlerp from 0° to 180° at t=0.5 is 90°) and correcting after gives 180° too —
     * so rotation alone cannot separate the two. Translation can: the base swings the offset
     * through a quarter turn, and the midpoint of two rotated offsets is not the offset rotated by
     * the midpoint.
     */
    @Test
    void compositionHappensPerKeyAndIsInterpolatedAfterwards() {
        Quaternionf start = new Quaternionf();
        Quaternionf end = new Quaternionf().rotateY((float) Math.toRadians(90));
        ClipDocument doc = document(
                track("bone", TrackPath.TRANSLATION, new float[]{0f, 1f},
                        new float[]{0f, 0f, 0f, 0f, 0f, 0f}),
                track("bone", TrackPath.ROTATION, new float[]{0f, 1f},
                        new float[]{start.x, start.y, start.z, start.w, end.x, end.y, end.z, end.w}));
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
     * A correction on a joint the clip does not animate creates a track for it, composed against the
     * <b>bind pose</b> — which is what Unreal does ({@code AnimCompressionTypes.cpp:665-679} adds a
     * track for a curve whose bone has none, over a pose that started at the reference pose).
     */
    @Test
    void aJointWithNoTrackGetsOneComposedAgainstTheBindPose() {
        ClipDocument doc = document(track("root", TrackPath.TRANSLATION,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 0f, 0f, 0f}));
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
        ClipDocument doc = document(track("root", TrackPath.TRANSLATION,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 0f, 0f, 0f}));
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
        Track translation = track("bone", TrackPath.TRANSLATION,
                new float[]{0f, 0.5f, 1f}, new float[]{0, 0, 0, 1, 0, 0, 2, 0, 0});
        ClipDocument doc = document(translation, track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{1f, 1f, 1f, 1f, 1f, 1f}));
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
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{1f, 1f, 1f, 1f, 1f, 1f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0.25f, 2f, 2f, 2f);
        key(doc, channel, 0.75f, 1f, 1f, 1f);

        Track baked = trackOf(doc.toAsset(), "bone", TrackPath.SCALE);
        assertNotNull(baked);
        assertArrayEquals(new float[]{0f, 0.25f, 0.75f, 1f}, baked.copyTimes(), EPS);
    }

    /** An empty layer must not rebuild anything at all — the clip comes back as it went in. */
    @Test
    void anEmptyLayerLeavesTheClipUntouched() {
        Clip source = clip(track("bone", TrackPath.TRANSLATION,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 1f, 0f, 0f}));
        assertSame(source, AdditiveBake.bake(source, List.of(), null));
    }

    /** A channel that exists but has no keys is not a correction. */
    @Test
    void anEmptyChannelIsNotACorrection() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{4f, 4f, 4f, 4f, 4f, 4f}));
        doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        assertEquals(4f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);
    }

    // ---- idempotence and the source round trip

    /**
     * ⚠️ Baking twice must not apply the correction twice.
     *
     * <p>The bake runs on every {@code toAsset()} — every preview frame the document changed on —
     * so a bake that read its own output would compound the correction until the character folded
     * up. What makes it safe is that the document's own channels are never written: the source is
     * rebuilt each time from what the author authored.
     */
    @Test
    void bakingIsIdempotent() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);
        // force a rebuild without changing anything the correction depends on
        doc.setName("renamed");
        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS, "not 18");
    }

    /**
     * The file carries the baked clip <b>and</b> the source, so re-opening it and saving again is a
     * fixed point rather than a slow drift.
     */
    @Test
    void aFileRoundTripReproducesTheSameBakedClip() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        ClipDocument reopened = ClipDocument.fromFileTag(doc.toFileTag());
        assertEquals(1, reopened.additiveChannels().size(), "the layer came back");
        assertEquals(6f, scaleAt(reopened.toAsset(), "bone", 0f).x, EPS, "and not 18");
        assertEquals(2f, scaleAt(reopened.sourceAsset(), "bone", 0f).x, EPS,
                "the un-baked source came back too, so the correction is still removable");

        // and again, because a fixed point that only holds for one hop is not a fixed point
        ClipDocument twice = ClipDocument.fromFileTag(reopened.toFileTag());
        assertEquals(6f, scaleAt(twice.toAsset(), "bone", 0f).x, EPS);
    }

    /**
     * An undo snapshot records the source and the layer, so undoing does not fold the correction
     * into the base — the same double-application hazard, one level up.
     */
    @Test
    void anUndoSnapshotRoundTripsWithoutDoublingTheCorrection() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{2f, 2f, 2f, 2f, 2f, 2f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0f, 3f, 3f, 3f);

        var snapshot = doc.snapshot();
        doc.removeAdditiveChannel(channel);
        assertEquals(2f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);

        doc.restore(snapshot);
        assertEquals(6f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS, "restored, not doubled");
        assertEquals(1, doc.additiveChannels().size());
    }

    /** Removing the correction has to give the original animation back, exactly. */
    @Test
    void removingACorrectionRestoresTheOriginalAnimation() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{2f, 2f, 2f, 5f, 5f, 5f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 0.5f, 3f, 3f, 3f);
        assertNotEquals(2f, scaleAt(doc.toAsset(), "bone", 0f).x, EPS);

        doc.removeAdditiveChannel(channel);
        Clip back = doc.toAsset();
        assertEquals(2f, scaleAt(back, "bone", 0f).x, EPS);
        assertEquals(5f, scaleAt(back, "bone", 1f).x, EPS);
        assertEquals(2, trackOf(back, "bone", TrackPath.SCALE).keyCount(),
                "and the extra sample time the bake introduced is gone with it");
    }

    /** Corrections extend the clip, or the bake would produce a track the Clip constructor refuses. */
    @Test
    void aCorrectionPastTheLastPoseKeyExtendsTheDuration() {
        ClipDocument doc = document(track("bone", TrackPath.SCALE,
                new float[]{0f, 1f}, new float[]{1f, 1f, 1f, 1f, 1f, 1f}));
        var channel = doc.ensureAdditiveChannel("bone", ClipDocument.AdditivePath.SCALE);
        key(doc, channel, 2.5f, 2f, 2f, 2f);
        assertEquals(2.5f, doc.duration(), EPS);
        assertDoesNotThrow(doc::toAsset);
    }
}
