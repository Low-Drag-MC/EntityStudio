package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigBakeTest;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A clip edited in a sequence and baked back (doc 70 §13.14): linked and baked back unedited it is the clip again,
 * whatever it carries; an edit changes what was edited; the layers bake as they play.
 */
class SequenceClipBakeTest {

    private static final float RATE = 30f;
    private static final UUID BODY = SequenceBinding.idOf(LinkedClipSequence.ROLE);
    private static final int HIPS = 1;
    private static final int SPINE = 2;
    private static final int ARM = 3;
    private static final int HAND = 4;

    /**
     * Unedited, a frame comes back within float rounding: a bone's turn goes through the FK control's three angles and
     * back, and the root through its height and heading put on and taken off. Measured: places 2.3e-7 of themselves
     * apart (a few float steps, the hips' only), turns 2e-4° (the arm, a turn of 250°), scales the same to the bit.
     */
    private static final float SAME_PLACE = 2e-6f;

    private static final float SAME_TURN = 1e-3f;
    private static final float SAME_SCALE = 1e-6f;

    /**
     * Shaped as an imported Mixamo rig is: an armature turned Z-up and scaled to centimetres, the hips a metre up in it,
     * an arm turned a quarter about Z at rest.
     */
    static Skeleton skeleton() {
        LocalPose bind = new LocalPose(5);
        Quaternionf zUp = new Quaternionf().rotationX((float) Math.toRadians(-90));
        bind.setRotation(0, zUp.x, zUp.y, zUp.z, zUp.w);
        bind.setScale(0, 0.01f, 0.01f, 0.01f);
        bind.setTranslation(HIPS, 0f, 0f, 100f);
        bind.setTranslation(SPINE, 0f, 0f, 50f);
        bind.setTranslation(ARM, 30f, 0f, 40f);
        Quaternionf quarter = new Quaternionf().rotationZ((float) Math.toRadians(90));
        bind.setRotation(ARM, quarter.x, quarter.y, quarter.z, quarter.w);
        bind.setTranslation(HAND, 0f, 50f, 0f);
        Quaternionf twist = new Quaternionf().rotationX((float) Math.toRadians(20));
        bind.setRotation(HAND, twist.x, twist.y, twist.z, twist.w);
        return new Skeleton(
                new Joint[] {
                    new Joint("root", -1),
                    new Joint("hips", 0),
                    new Joint("spine", 1),
                    new Joint("arm", 2),
                    new Joint("hand", 3)
                },
                bind);
    }

    private static float[] quaternions(Quaternionf... turns) {
        float[] out = new float[turns.length * 4];
        for (int i = 0; i < turns.length; i++) {
            out[i * 4] = turns[i].x;
            out[i * 4 + 1] = turns[i].y;
            out[i * 4 + 2] = turns[i].z;
            out[i * 4 + 3] = turns[i].w;
        }
        return out;
    }

    private static Quaternionf aboutX(float degrees) {
        return new Quaternionf().rotationX((float) Math.toRadians(degrees));
    }

    private static Quaternionf aboutY(float degrees) {
        return new Quaternionf().rotationY((float) Math.toRadians(degrees));
    }

    private static Quaternionf aboutZ(float degrees) {
        return new Quaternionf().rotationZ((float) Math.toRadians(degrees));
    }

    /** The arm's own turn about Z, from its rest a quarter turn, as a clip keys it: it alone a rig can drive. */
    private static Track armTurning(float... bends) {
        float[] times = new float[bends.length];
        Quaternionf[] turns = new Quaternionf[bends.length];
        for (int i = 0; i < bends.length; i++) {
            times[i] = i / (float) (bends.length - 1);
            turns[i] = aboutZ(90f + bends[i]);
        }
        return new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, times, quaternions(turns));
    }

    /**
     * A second of walking that carries everything a clip can: travel, a rise and a turn lifted off its hips, tracks of
     * each interpolation, a joint the skeleton has not got, notifies on a named track, a curve and sync markers.
     */
    static Clip walk(boolean loop, boolean rises, boolean turns) {
        Track hipsPlace =
                new Track("hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.5f, 1f}, new float[] {
                    0f, 0f, 100f, 3f, -2f, 104f, 1f, 1f, 101f
                });
        Track hipsTurn = new Track(
                "hips",
                TrackPath.ROTATION,
                Interpolation.LINEAR,
                new float[] {0f, 0.5f, 1f},
                quaternions(aboutX(0f), aboutX(30f), aboutX(10f)));
        Quaternionf leaned = aboutY(40f);
        Track spineTurn =
                new Track("spine", TrackPath.ROTATION, Interpolation.CUBIC, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0.3f, 0f, 0f, //
                    0f, 0.1f, 0f, 0f, leaned.x, leaned.y, leaned.z, leaned.w, 0f, 0f, 0f, 0f
                });
        Track handScale =
                new Track("hand", TrackPath.SCALE, Interpolation.STEP, new float[] {0f, 0.37f, 0.81f}, new float[] {
                    1f, 1f, 1f, 1.2f, 1.2f, 1.2f, 0.9f, 1f, 1.1f
                });
        Track tail =
                new Track("tail", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.6f}, new float[] {
                    0f, 0f, 0f, 0f, 2f, 0f
                });
        Track travel =
                new Track("hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.5f, 1f}, new float[] {
                    0f, 1f, 0f, 1f, rises ? 1.3f : 1f, 0.2f, 2f, rises ? 1.1f : 1f, 0.5f
                });
        Track heading = new Track(
                "hips",
                TrackPath.ROTATION,
                Interpolation.LINEAR,
                new float[] {0f, 0.5f, 1f},
                quaternions(aboutY(0f), aboutY(30f), aboutY(60f)));
        RootMotionTrack motion = new RootMotionTrack(travel, turns ? heading : null, 1f);
        NotifyEvent[] notifies = {TestNotifies.point(0.25f, "step"), TestNotifies.state(0.5f, 0.4f, "swing")};
        return new Clip(
                        "walk",
                        1f,
                        loop,
                        new Track[] {
                            hipsPlace, hipsTurn, spineTurn, armTurning(0f, 40f, 80f, 120f, 160f), handScale, tail
                        },
                        notifies,
                        new NotifyTrack[] {new NotifyTrack("Feet")},
                        new ClipCurve[] {
                            new ClipCurve("foot_ik", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0f, 1f})
                        },
                        new SyncMarker[] {new SyncMarker(0.2f, "L"), new SyncMarker(0.7f, "R")},
                        motion)
                .withRootMotionEnabled(true);
    }

    private static Clip roundTrip(Clip clip, Skeleton skeleton) {
        Sequence linked = LinkedClipSequence.fk(clip, skeleton, "", RATE);
        return SequenceClipBake.bake(linked, BODY, skeleton, clip, ESAssets.NONE, RATE);
    }

    /** The furthest two clips' poses are apart, as stored, frame by frame over {@code duration}. */
    record Apart(float place, float degrees, float scale) {}

    static Apart apart(Clip a, Clip b, Skeleton skeleton, float duration) {
        return apart(a, b, skeleton, duration, RATE);
    }

    static Apart apart(Clip a, Clip b, Skeleton skeleton, float duration, float rate) {
        float[] times = new float[ClipFrames.count(duration, rate)];
        for (int frame = 0; frame < times.length; frame++) {
            times[frame] = ClipFrames.time(frame, duration, rate);
        }
        return apartAt(a, b, skeleton, times);
    }

    /** The same halfway between each two frames: where a track baked a key a frame and the clip's differ. */
    static Apart apartBetweenFrames(Clip a, Clip b, Skeleton skeleton, float duration, float rate) {
        float[] times = new float[ClipFrames.count(duration, rate) - 1];
        for (int frame = 0; frame < times.length; frame++) {
            times[frame] = (ClipFrames.time(frame, duration, rate) + ClipFrames.time(frame + 1, duration, rate)) / 2f;
        }
        return apartAt(a, b, skeleton, times);
    }

    private static Apart apartAt(Clip a, Clip b, Skeleton skeleton, float[] times) {
        ClipBinding boundA = ClipBinding.bind(a, skeleton);
        ClipBinding boundB = ClipBinding.bind(b, skeleton);
        SampleCursors cursorsA = new SampleCursors(a);
        SampleCursors cursorsB = new SampleCursors(b);
        LocalPose poseA = new LocalPose(skeleton.jointCount());
        LocalPose poseB = new LocalPose(skeleton.jointCount());
        float place = 0f;
        float degrees = 0f;
        float scale = 0f;
        for (float time : times) {
            skeleton.copyBindPoseTo(poseA);
            skeleton.copyBindPoseTo(poseB);
            a.sampleWithin(time, boundA, poseA, cursorsA);
            b.sampleWithin(time, boundB, poseB, cursorsB);
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                place = Math.max(place, relative(poseA.tx(joint), poseB.tx(joint)));
                place = Math.max(place, relative(poseA.ty(joint), poseB.ty(joint)));
                place = Math.max(place, relative(poseA.tz(joint), poseB.tz(joint)));
                degrees = Math.max(degrees, degreesBetween(poseA, poseB, joint));
                scale = Math.max(scale, Math.abs(poseA.sx(joint) - poseB.sx(joint)));
                scale = Math.max(scale, Math.abs(poseA.sy(joint) - poseB.sy(joint)));
                scale = Math.max(scale, Math.abs(poseA.sz(joint) - poseB.sz(joint)));
            }
        }
        return new Apart(place, degrees, scale);
    }

    private static float relative(float a, float b) {
        return Math.abs(a - b) / Math.max(1f, Math.max(Math.abs(a), Math.abs(b)));
    }

    /** By the chord between the two, in double: an arc cosine of a float dot product cannot see under 0.04°. */
    static float degreesBetween(LocalPose a, LocalPose b, int joint) {
        double[] p = unit(a.rx(joint), a.ry(joint), a.rz(joint), a.rw(joint));
        double[] q = unit(b.rx(joint), b.ry(joint), b.rz(joint), b.rw(joint));
        double sign = p[0] * q[0] + p[1] * q[1] + p[2] * q[2] + p[3] * q[3] < 0 ? -1 : 1;
        double chord = 0;
        for (int c = 0; c < 4; c++) {
            chord += (p[c] - sign * q[c]) * (p[c] - sign * q[c]);
        }
        return (float) Math.toDegrees(4.0 * Math.asin(Math.min(1.0, Math.sqrt(chord) / 2.0)));
    }

    private static double[] unit(float x, float y, float z, float w) {
        double length = Math.sqrt((double) x * x + (double) y * y + (double) z * z + (double) w * w);
        return new double[] {x / length, y / length, z / length, w / length};
    }

    private static void assertTheSame(Clip original, Clip back, Skeleton skeleton, String what) {
        assertTheSame(original, back, skeleton, RATE, what);
    }

    private static void assertTheSame(Clip original, Clip back, Skeleton skeleton, float rate, String what) {
        Apart apart = apart(original, back, skeleton, original.duration(), rate);
        assertTrue(apart.place() <= SAME_PLACE, what + ": places " + apart.place() + " apart");
        assertTrue(apart.degrees() <= SAME_TURN, what + ": turns " + apart.degrees() + "° apart");
        assertTrue(apart.scale() <= SAME_SCALE, what + ": scales " + apart.scale() + " apart");
    }

    @Test
    void aClipLinkedAndBakedBackUneditedIsTheClipAgain() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        assertTheSame(walk, roundTrip(walk, skeleton), skeleton, "rising and turning");
        Clip flat = walk(false, false, false);
        assertTheSame(flat, roundTrip(flat, skeleton), skeleton, "the height left in the pose, never turning");
        Clip locked = walk(false, true, true).withForceRootLock(true);
        assertTheSame(locked, roundTrip(locked, skeleton), skeleton, "locked");
        Clip additive = walk(false, true, true).withAdditive(AdditiveSettings.againstRefPose());
        assertTheSame(additive, roundTrip(additive, skeleton), skeleton, "additive: its poses are stored whole");
        Clip looping = walk(true, true, true);
        assertTheSame(looping, roundTrip(looping, skeleton), skeleton, "looping");
        Clip still = new Clip("still", 0.5f, false, new Track[0], Clip.NO_NOTIFIES, null);
        Clip stillBack = roundTrip(still, skeleton);
        assertEquals(0, stillBack.trackCount(), "a clip that keys nothing keys nothing again");
    }

    /**
     * Review B2: linked and baked back with nothing edited, a bone's track is the clip's own, its interpolation and its
     * keys, so the clip is as it was between frames too: a step stays a step, a curve keeps its bends. A bone edited is
     * baked, and the others are still the clip's.
     */
    @Test
    void aTrackNothingEditedIsKeptAsItWasBetweenFramesToo() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Clip back = roundTrip(walk, skeleton);
        Track step = trackOf(back, "hand", TrackPath.SCALE);
        assertEquals(Interpolation.STEP, step.interp(), "a step");
        assertEquals(trackOf(walk, "hand", TrackPath.SCALE).keyCount(), step.keyCount());
        Track curve = trackOf(back, "spine", TrackPath.ROTATION);
        assertEquals(Interpolation.CUBIC, curve.interp(), "a curve");
        assertEquals(trackOf(walk, "spine", TrackPath.ROTATION).keyCount(), curve.keyCount());
        Apart between = apartBetweenFrames(walk, back, skeleton, walk.duration(), RATE);
        assertTrue(between.place() <= SAME_PLACE, "between frames, places " + between.place() + " apart");
        assertTrue(between.degrees() <= SAME_TURN, "between frames, turns " + between.degrees() + "° apart");
        assertTrue(between.scale() <= SAME_SCALE, "between frames, scales " + between.scale() + " apart");

        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        Clip edited = SequenceClipBake.bake(withArmTurned(linked, 25f), BODY, skeleton, walk, ESAssets.NONE, RATE);
        Track arm = trackOf(edited, "arm", TrackPath.ROTATION);
        assertEquals(Interpolation.LINEAR, arm.interp(), "the bone edited is baked");
        float[] at = new float[4];
        arm.sample(0.5f, -1, at);
        assertEquals(1f, Math.abs(new Quaternionf(at[0], at[1], at[2], at[3]).dot(aboutZ(90f + 80f + 25f))), 1e-5f);
        assertSame(trackOf(walk, "hand", TrackPath.SCALE), trackOf(edited, "hand", TrackPath.SCALE), "the rest kept");
        assertSame(trackOf(walk, "spine", TrackPath.ROTATION), trackOf(edited, "spine", TrackPath.ROTATION));
    }

    /** A rate whose frames do not fall on the clip's keys, nor its end on a frame. */
    @Test
    void anyRateComesBackAsTheClipAtItsFrames() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", 24f);
        Clip back = SequenceClipBake.bake(linked, BODY, skeleton, walk, ESAssets.NONE, 24f);
        assertTheSame(walk, back, skeleton, 24f, "at 24 frames a second");
        assertEquals(1f, back.track(0).endTime(), 1e-6f, "the last frame is the end");
    }

    @Test
    void whatTheClipKeepsIsKeptAsItWas() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(true, true, true)
                .withForceRootLock(true)
                .withAdditive(AdditiveSettings.rotationOffsetAgainstRefPose());
        Clip back = roundTrip(walk, skeleton);
        assertEquals("walk", back.name());
        assertEquals(walk.duration(), back.duration());
        assertTrue(back.loop());
        assertTrue(back.enableRootMotion());
        assertTrue(back.forceRootLock());
        assertEquals(walk.additive(), back.additive());
        assertSame(walk.rootMotion(), back.rootMotion(), "the root motion is the clip's, untouched");
        assertEquals(walk.notifyCount(), back.notifyCount());
        for (int i = 0; i < walk.notifyCount(); i++) {
            assertSame(walk.notify(i), back.notify(i));
        }
        assertArrayEquals(walk.notifyTracks(), back.notifyTracks());
        assertSame(walk.curve(0), back.curve(0));
        assertEquals(walk.syncMarker(1), back.syncMarker(1));
        Track tail = trackOf(back, "tail", TrackPath.TRANSLATION);
        assertSame(trackOf(walk, "tail", TrackPath.TRANSLATION), tail, "a joint the skeleton has not got: as it was");
        assertEquals(walk.trackCount(), back.trackCount(), "each track again, and no other");
        for (int i = 0; i < walk.trackCount(); i++) {
            assertEquals(walk.track(i).jointName(), back.track(i).jointName(), "in the clip's order");
            assertEquals(walk.track(i).path(), back.track(i).path());
            assertEquals(walk.track(i).interp(), back.track(i).interp(), "nothing edited: as the clip had it");
        }
        assertNull(trackOf(back, "root", TrackPath.ROTATION), "a joint at rest that had no track has none");
    }

    /** A looping clip's last frame is its own last keys, not its first frame again. */
    @Test
    void aLoopingClipsLastFrameIsItsOwn() {
        Skeleton skeleton = skeleton();
        Clip looping = walk(true, false, false);
        Clip back = roundTrip(looping, skeleton);
        Track arm = trackOf(back, "arm", TrackPath.ROTATION);
        float[] last = new float[4];
        arm.sample(1f, -1, last);
        Quaternionf authored = aboutZ(90f + 160f);
        assertEquals(1f, Math.abs(new Quaternionf(last[0], last[1], last[2], last[3]).dot(authored)), 1e-5f);
    }

    /** A sequence's FK track with one bone's turn about Z keys moved by {@code degrees}. */
    private static Sequence withArmTurned(Sequence linked, float degrees) {
        return withTracks(linked, tracks -> {
            ControlRigTrack fk = (ControlRigTrack) tracks.getFirst();
            List<ControlRigTrack.Control> controls = new ArrayList<>();
            for (ControlRigTrack.Control control : fk.controls()) {
                if (!control.name().equals("arm")) {
                    controls.add(control);
                    continue;
                }
                List<RichCurve> channels = new ArrayList<>(control.channels());
                RichCurve turned = channels.get(5).copy();
                List<RichCurveKey> keys = new ArrayList<>();
                for (RichCurveKey key : turned.keys()) {
                    RichCurveKey moved = key.copy();
                    moved.value += degrees;
                    keys.add(moved);
                }
                turned.loadKeys(keys);
                channels.set(5, turned);
                controls.add(new ControlRigTrack.Control(control.name(), control.type(), channels));
            }
            tracks.set(
                    0,
                    new ControlRigTrack(
                            fk.rig(),
                            fk.fk(),
                            fk.component(),
                            fk.blend(),
                            fk.order(),
                            fk.weight(),
                            controls,
                            fk.whenFinished()));
            return tracks;
        });
    }

    static Sequence withTracks(Sequence sequence, UnaryOperator<List<SequenceTrack>> change) {
        SequenceBinding body = sequence.bindings().getFirst();
        List<SequenceTrack> tracks = change.apply(new ArrayList<>(body.tracks()));
        SequenceBinding changed = new SequenceBinding(
                body.id(),
                body.name(),
                body.kind(),
                body.prefab(),
                body.clientOnly(),
                body.keep(),
                body.disabled(),
                body.settings(),
                tracks);
        return new Sequence(
                sequence.duration(), sequence.frameRate(), List.of(changed), sequence.tracks(), sequence.director());
    }

    @Test
    void oneControlChangedChangesThatBoneAlone() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        Clip unedited = SequenceClipBake.bake(linked, BODY, skeleton, walk, ESAssets.NONE, RATE);
        Clip edited = SequenceClipBake.bake(withArmTurned(linked, 25f), BODY, skeleton, walk, ESAssets.NONE, RATE);
        for (int i = 0; i < unedited.trackCount(); i++) {
            Track before = unedited.track(i);
            Track after = edited.track(i);
            if (before.jointName().equals("arm") && before.path() == TrackPath.ROTATION) {
                continue;
            }
            assertArrayEquals(before.copyTimes(), after.copyTimes(), before.jointName() + " " + before.path());
            assertArrayEquals(before.copyValues(), after.copyValues(), before.jointName() + " " + before.path());
        }
        Track arm = trackOf(edited, "arm", TrackPath.ROTATION);
        float[] at = new float[4];
        arm.sample(0.5f, -1, at);
        Quaternionf wanted = aboutZ(90f + 80f + 25f);
        assertEquals(1f, Math.abs(new Quaternionf(at[0], at[1], at[2], at[3]).dot(wanted)), 1e-5f, "turned 25° more");
    }

    /** An FK track laid over the linked one, keying one channel of one bone. */
    private static ControlRigTrack fkKey(
            ControlRigLayer.Blend blend, int order, String bone, int channel, float value, float... weight) {
        ControlRigTrack.Builder builder = ControlRigTrack.builder()
                .fk()
                .blend(blend)
                .order(order)
                .key(bone, RigControlType.EULER_TRANSFORM, channel, 0f, value);
        for (int i = 0; i + 1 < weight.length; i += 2) {
            builder.weight(weight[i], weight[i + 1]);
        }
        return builder.build();
    }

    private static float spineX(Clip clip, float time, Skeleton skeleton) {
        LocalPose pose = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(pose);
        clip.sampleWithin(time, ClipBinding.bind(clip, skeleton), pose, new SampleCursors(clip));
        return pose.tx(SPINE);
    }

    @Test
    void anAddedLayerItsWeightAndTheOrderAreBakedAsTheyPlay() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, false, false);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        Sequence added = withTracks(linked, tracks -> {
            tracks.add(fkKey(ControlRigLayer.Blend.ADDITIVE, 0, "spine", 0, 4f, 0f, 0f, 1f, 1f));
            return tracks;
        });
        Clip back = SequenceClipBake.bake(added, BODY, skeleton, walk, ESAssets.NONE, RATE);
        assertEquals(0f, spineX(back, 0f, skeleton), 1e-4f, "weighed out at the start");
        assertEquals(2f, spineX(back, 0.5f, skeleton), 1e-4f, "half of 4 added halfway");
        assertEquals(4f, spineX(back, 1f, skeleton), 1e-4f, "all of it at the end");

        Sequence overridden = withTracks(linked, tracks -> {
            tracks.add(fkKey(ControlRigLayer.Blend.OVERRIDE, 1, "spine", 0, 3f));
            tracks.add(fkKey(ControlRigLayer.Blend.OVERRIDE, 0, "spine", 0, 2f));
            return tracks;
        });
        assertEquals(
                3f,
                spineX(SequenceClipBake.bake(overridden, BODY, skeleton, walk, ESAssets.NONE, RATE), 0.5f, skeleton),
                1e-4f,
                "the higher order last, whichever track is first");

        Sequence absoluteLast = withTracks(linked, tracks -> {
            tracks.add(fkKey(ControlRigLayer.Blend.ADDITIVE, -100, "spine", 0, 1f));
            tracks.add(fkKey(ControlRigLayer.Blend.ABSOLUTE, 100, "spine", 0, 5f));
            return tracks;
        });
        assertEquals(
                6f,
                spineX(SequenceClipBake.bake(absoluteLast, BODY, skeleton, walk, ESAssets.NONE, RATE), 0.5f, skeleton),
                1e-4f,
                "every absolute layer before any other, whatever their orders");
    }

    @Test
    void aJointAtRestWithNoTrackGetsNoneUntilItMoves() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        assertNull(trackOf(walk, "hand", TrackPath.TRANSLATION));
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        assertNull(trackOf(roundTrip(walk, skeleton), "hand", TrackPath.TRANSLATION));
        Sequence moved = withTracks(linked, tracks -> {
            tracks.add(fkKey(ControlRigLayer.Blend.OVERRIDE, 0, "hand", 1, 60f));
            return tracks;
        });
        Clip back = SequenceClipBake.bake(moved, BODY, skeleton, walk, ESAssets.NONE, RATE);
        Track hand = trackOf(back, "hand", TrackPath.TRANSLATION);
        assertNotNull(hand, "moved off its rest: a track");
        assertEquals(1, hand.keyCount(), "held still there: one key");
        assertEquals(60f, hand.copyValues()[1], 1e-4f);
        assertNull(trackOf(back, "root", TrackPath.TRANSLATION), "and none for the root, still at rest");
    }

    /** A track baked that never moves is one key: the spine's lean held at one angle over a clip that changed it. */
    @Test
    void aStillTrackIsOneKey() {
        Skeleton skeleton = skeleton();
        float[] leaning = quaternions(aboutY(0f), aboutY(15f), aboutY(30f));
        Track lean = new Track("spine", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 0.5f, 1f}, leaning);
        Clip clip = new Clip("lean", 1f, false, new Track[] {lean}, Clip.NO_NOTIFIES, null);
        Sequence held = withTracks(LinkedClipSequence.fk(clip, skeleton, "", RATE), tracks -> {
            tracks.add(fkKey(ControlRigLayer.Blend.OVERRIDE, 0, "spine", 4, 15f));
            return tracks;
        });
        Track back = SequenceClipBake.bake(held, BODY, skeleton, clip, ESAssets.NONE, RATE)
                .track(0);
        assertEquals(1, back.keyCount());
        assertEquals(0f, back.startTime());
    }

    /** Keys a frame of the arm's turn about Z, the angles wrapping past half a turn from one frame to the next. */
    @Test
    void aTurnsKeysStayOnOneSideOfTheSphere() {
        Skeleton skeleton = skeleton();
        Clip clip = new Clip("none", 0.2f, false, new Track[0], Clip.NO_NOTIFIES, null);
        float[] wrapping = {150f, 165f, 180f, -165f, -150f, -135f, -120f};
        ControlRigTrack.Builder keys = ControlRigTrack.builder().fk().blend(ControlRigLayer.Blend.ABSOLUTE);
        for (int frame = 0; frame < wrapping.length; frame++) {
            keys.key("arm", RigControlType.EULER_TRANSFORM, 5, ClipFrames.time(frame, 0.2f, RATE), wrapping[frame]);
        }
        Sequence sequence = Sequence.builder()
                .duration(0.2f)
                .frameRate(RATE)
                .role(LinkedClipSequence.ROLE, body -> body.track(keys.build()))
                .build();
        Track arm = trackOf(
                SequenceClipBake.bake(sequence, BODY, skeleton, clip, ESAssets.NONE, RATE), "arm", TrackPath.ROTATION);
        float[] values = arm.copyValues();
        assertEquals(wrapping.length, arm.keyCount());
        for (int key = 1; key < arm.keyCount(); key++) {
            float dot = 0f;
            for (int c = 0; c < 4; c++) {
                dot += values[(key - 1) * 4 + c] * values[key * 4 + c];
            }
            assertTrue(dot > 0f, "key " + key + " on the side of the one before: " + dot);
            Quaternionf keyed =
                    new Quaternionf(values[key * 4], values[key * 4 + 1], values[key * 4 + 2], values[key * 4 + 3]);
            assertEquals(1f, Math.abs(keyed.dot(aboutZ(wrapping[key]))), 1e-5f, "and the turn keyed");
        }
    }

    @Test
    void theClipIsAsLongAsTheSequenceButNeverShorterThanWhatItKeeps() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        Sequence shorter = new Sequence(0.5f, RATE, linked.bindings(), linked.tracks());
        Clip cut = SequenceClipBake.bake(shorter, BODY, skeleton, walk, ESAssets.NONE, RATE);
        assertEquals(1f, cut.duration(), "its notifies and curve still run to 1s");
        assertSame(walk.rootMotion(), cut.rootMotion(), "and its root motion is its own over that second");
        assertEquals(0.5f, trackOf(cut, "arm", TrackPath.ROTATION).endTime(), 1e-6f, "its bones to the sequence's end");
        Apart held = apart(walk, cut, skeleton, 0.5f);
        assertTrue(held.degrees() <= SAME_TURN, "as they were up to there");

        // a clip that travels and keeps nothing else: its root motion does not hold it at its old length
        Clip noMore =
                new Clip("arm", 1f, false, new Track[] {armTurning(0f, 90f)}, Clip.NO_NOTIFIES, travelling(1f, false));
        Sequence linkedArm = LinkedClipSequence.fk(noMore, skeleton, "", RATE);
        Clip trimmed = SequenceClipBake.bake(
                new Sequence(0.4f, RATE, linkedArm.bindings(), linkedArm.tracks()),
                BODY,
                skeleton,
                noMore,
                ESAssets.NONE,
                RATE);
        assertEquals(0.4f, trimmed.duration(), 1e-6f, "nothing kept past it: as long as the sequence");
        assertEquals(0.4f, trimmed.rootMotion().duration(), 1e-6f, "its root motion too");
        Clip longer = SequenceClipBake.bake(
                new Sequence(1.5f, RATE, linkedArm.bindings(), linkedArm.tracks()),
                BODY,
                skeleton,
                noMore,
                ESAssets.NONE,
                RATE);
        assertEquals(1.5f, longer.duration(), 1e-6f);
        assertEquals(1.5f, longer.rootMotion().duration(), 1e-6f);
    }

    /**
     * Root motion that travels {@code 2 * length} along z over {@code length} seconds, rising half a block at the
     * middle, turning a quarter turn if asked.
     */
    private static RootMotionTrack travelling(float length, boolean turns) {
        Track travel = new Track(
                "hips",
                TrackPath.TRANSLATION,
                Interpolation.LINEAR,
                new float[] {0f, length / 2f, length},
                new float[] {0f, 1f, 0f, 0f, 1.5f, length, 0f, 1f, 2f * length});
        Track heading = new Track(
                "hips",
                TrackPath.ROTATION,
                Interpolation.LINEAR,
                new float[] {0f, length},
                quaternions(aboutY(0f), aboutY(90f)));
        return new RootMotionTrack(travel, turns ? heading : null, length);
    }

    /**
     * Shown on the spot and not keyed in the sequence, root motion covers exactly the clip's new length: cut where the
     * clip is made shorter (a two-second attack trimmed to one and a half stops travelling there, rather than going on
     * for half a second with its bones frozen), held still over what is added where it is made longer, and wrapping at
     * the new length.
     */
    @Test
    void rootMotionCoversTheClipsNewLength() {
        Skeleton skeleton = skeleton();
        RootMotionTrack motion = travelling(2f, true);
        Clip attack = new Clip("attack", 2f, true, new Track[] {armTurning(0f, 90f)}, Clip.NO_NOTIFIES, motion);
        Sequence linked = LinkedClipSequence.fk(attack, skeleton, "", RATE);

        Clip trimmed = SequenceClipBake.bake(
                new Sequence(1.5f, RATE, linked.bindings(), linked.tracks()),
                BODY,
                skeleton,
                attack,
                ESAssets.NONE,
                RATE);
        RootMotionTrack cut = trimmed.rootMotion();
        assertEquals(1.5f, trimmed.duration(), 1e-6f, "as long as the sequence");
        assertEquals(1.5f, cut.duration(), 1e-6f);
        assertEquals(1.5f, cut.position().endTime(), 1e-6f, "its travel ends where the clip does");
        assertEquals(
                motion.samplePosition(1.5f, new Vector3f()), cut.samplePosition(1.5f, new Vector3f()), "where it was");
        assertEquals(motion.sampleYaw(1.5f), cut.sampleYaw(1.5f), 1e-6f, "turned as it was");
        assertEquals(motion.samplePosition(0.7f, new Vector3f()), cut.samplePosition(0.7f, new Vector3f()));
        // a loop wraps at the clip's own end: a frame across it travels the lap that is there, not the old one
        Vector3f across = cut.deltaBetween(1.4f, 1.6f, true, new Vector3f());
        Vector3f expected = new Vector3f(motion.samplePosition(1.5f, new Vector3f()))
                .sub(motion.samplePosition(1.4f, new Vector3f()))
                .add(motion.samplePosition(0.1f, new Vector3f()))
                .sub(motion.samplePosition(0f, new Vector3f()));
        assertTrue(across.distance(expected) < 1e-5f, "wrapped at 1.5s: " + across + " against " + expected);
        assertSame(
                attack.track(0),
                trackOf(trimmed, "arm", TrackPath.ROTATION),
                "the arm's keys all before the cut, unedited: kept as they were");

        Clip longer = SequenceClipBake.bake(
                new Sequence(2.5f, RATE, linked.bindings(), linked.tracks()),
                BODY,
                skeleton,
                attack,
                ESAssets.NONE,
                RATE);
        RootMotionTrack held = longer.rootMotion();
        assertEquals(2.5f, held.duration(), 1e-6f);
        assertEquals(
                motion.samplePosition(2f, new Vector3f()),
                held.samplePosition(2.4f, new Vector3f()),
                "held at its last place over what is added");
        assertEquals(motion.sampleYaw(2f), held.sampleYaw(2.4f), 1e-6f, "and its last heading");
        assertEquals(0f, held.deltaBetween(2.1f, 2.4f, false, new Vector3f()).length(), 1e-6f, "no travel there");
        assertEquals(
                motion.samplePosition(1.2f, new Vector3f()),
                held.samplePosition(1.2f, new Vector3f()),
                "and as it was before");

        // and the bones over the length baked are the clip as authored, its rise and turn taken off by the motion kept
        assertTheSame(attack, roundTrip(attack, skeleton), skeleton, "the same length: as it was");
    }

    /**
     * A clip made at 24 or 60 frames a second, with a bone thrown out for one frame and back, and that bone turned a
     * degree further in the sequence so that it is baked: linked at the rate its own keys are on, it is the clip turned
     * a degree at each of its keys, the one-frame throw included. At the editor's 30 frames a second the throw falls
     * between two frames and comes back as a fraction of itself. Not edited, it comes back as it was at any rate.
     */
    @Test
    void aClipLinkedAtTheRateItsKeysAreOnComesBackAtEveryKey() {
        Skeleton skeleton = skeleton();
        for (int made : new int[] {24, 60}) {
            Clip thrown = thrownOnce(made);
            int rate = ClipFrames.keyRate(thrown, SHOWN_RATE);
            assertEquals(made, rate, "the rate its keys are on");
            Sequence linked = LinkedClipSequence.fk(thrown, skeleton, "", rate);
            Clip back = SequenceClipBake.bake(withArmTurned(linked, 1f), BODY, skeleton, thrown, ESAssets.NONE, rate);
            float off = worstAtKeys(thrown, back, skeleton);
            assertEquals(1f, off, SAME_TURN, "at " + made + " frames a second, " + off + "° off at a key");

            Sequence at30 = LinkedClipSequence.fk(thrown, skeleton, "", SHOWN_RATE);
            Clip lost =
                    SequenceClipBake.bake(withArmTurned(at30, 1f), BODY, skeleton, thrown, ESAssets.NONE, SHOWN_RATE);
            assertTrue(
                    worstAtKeys(thrown, lost, skeleton) > 5f,
                    "read at 30 the throw of a clip made at " + made + " is lost: what the rate is for");
            Clip kept = SequenceClipBake.bake(at30, BODY, skeleton, thrown, ESAssets.NONE, SHOWN_RATE);
            assertSame(thrown.track(0), kept.track(0), "not edited, kept as it was");
        }
        Clip offFrames = new Clip(
                "odd",
                1f,
                false,
                new Track[] {
                    new Track(
                            "arm",
                            TrackPath.ROTATION,
                            Interpolation.LINEAR,
                            new float[] {0f, 0.013f, 1f},
                            quaternions(aboutZ(90f), aboutZ(100f), aboutZ(120f)))
                },
                Clip.NO_NOTIFIES,
                null);
        assertEquals(-1, ClipFrames.keyRate(offFrames, SHOWN_RATE), "keys on no common rate's frames");
        Clip twoKeys = new Clip("two", 1f, false, new Track[] {armTurning(0f, 90f)}, Clip.NO_NOTIFIES, null);
        assertEquals(30, ClipFrames.keyRate(twoKeys, 30), "keys on the rate shown: that rate");
    }

    /** The rate the clip editor shows a clip at, which a link used to take for every clip. */
    private static final int SHOWN_RATE = 30;

    /**
     * A second keyed every frame at {@code rate}, the arm turned 70° further for the second frame alone: a frame no
     * frame of 30 a second falls on, for 24 and for 60.
     */
    private static Clip thrownOnce(int rate) {
        float[] times = new float[rate + 1];
        Quaternionf[] turns = new Quaternionf[rate + 1];
        for (int i = 0; i <= rate; i++) {
            times[i] = i / (float) rate;
            turns[i] = aboutZ(90f + (i == 1 ? 70f : 0f));
        }
        return new Clip(
                "thrown",
                1f,
                false,
                new Track[] {new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, times, quaternions(turns))},
                Clip.NO_NOTIFIES,
                null);
    }

    /** The most the arm of two clips is apart at the first clip's own key times, not the bake's frames. */
    private static float worstAtKeys(Clip original, Clip back, Skeleton skeleton) {
        ClipBinding boundA = ClipBinding.bind(original, skeleton);
        ClipBinding boundB = ClipBinding.bind(back, skeleton);
        SampleCursors cursorsA = new SampleCursors(original);
        SampleCursors cursorsB = new SampleCursors(back);
        LocalPose poseA = new LocalPose(skeleton.jointCount());
        LocalPose poseB = new LocalPose(skeleton.jointCount());
        float worst = 0f;
        for (float time : trackOf(original, "arm", TrackPath.ROTATION).copyTimes()) {
            skeleton.copyBindPoseTo(poseA);
            skeleton.copyBindPoseTo(poseB);
            original.sampleWithin(time, boundA, poseA, cursorsA);
            back.sampleWithin(time, boundB, poseB, cursorsB);
            worst = Math.max(worst, degreesBetween(poseA, poseB, ARM));
        }
        return worst;
    }

    @Test
    void keysAreLeftOutWithinTheToleranceAskedFor() {
        Skeleton skeleton = skeleton();
        Track straight =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 50f, 2f, 0f, 50f
                });
        Clip clip = new Clip("slide", 1f, false, new Track[] {straight, armTurning(0f, 90f)}, Clip.NO_NOTIFIES, null);
        Sequence linked = LinkedClipSequence.fk(clip, skeleton, "", RATE);
        // baked into a clip with no tracks, so that each is baked rather than kept as the clip had it
        Clip none = new Clip("slide", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        Clip every = SequenceClipBake.bake(linked, BODY, skeleton, none, ESAssets.NONE, RATE);
        assertEquals(31, trackOf(every, "spine", TrackPath.TRANSLATION).keyCount(), "a key a frame by default");
        Clip reduced = SequenceClipBake.bake(linked, BODY, skeleton, none, ESAssets.NONE, RATE, 1e-3f);
        assertEquals(2, trackOf(reduced, "spine", TrackPath.TRANSLATION).keyCount(), "a line is its two ends");
        Track arm = trackOf(reduced, "arm", TrackPath.ROTATION);
        assertTrue(arm.keyCount() < 31, "a turn a little fewer: " + arm.keyCount());
        Apart apart = apart(clip, reduced, skeleton, 1f);
        assertTrue(apart.degrees() < 0.25f, "and within the tolerance at every frame: " + apart.degrees());
    }

    @Test
    void onlyARigLaidOverThePoseIsBaked() {
        ControlRigTrack laid = ControlRigTrack.builder().fk().build();
        ControlRigTrack component = ControlRigTrack.builder()
                .component(ComponentPath.of("es:control_rig"))
                .build();
        assertTrue(SequenceClipBake.bakes(laid));
        assertFalse(SequenceClipBake.bakes(component), "a Control Rig component's rig");
        assertFalse(SequenceClipBake.bakes(new TransformTrack.Builder().build()), "nor a transform");

        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "", RATE);
        Sequence withOthers = withTracks(linked, tracks -> {
            tracks.add(component);
            tracks.add(new TransformTrack.Builder().at(0f, 5f, 5f, 5f).build());
            return tracks;
        });
        assertTheSame(
                walk,
                SequenceClipBake.bake(withOthers, BODY, skeleton, walk, ESAssets.NONE, RATE),
                skeleton,
                "left out");
    }

    @Test
    void aRigThatIsNotHereIsRefusedRatherThanLeftOut() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = withTracks(LinkedClipSequence.fk(walk, skeleton, "", RATE), tracks -> {
            tracks.add(ControlRigTrack.builder().rig("es:nowhere").build());
            return tracks;
        });
        assertThrows(
                IllegalStateException.class,
                () -> SequenceClipBake.bake(linked, BODY, skeleton, walk, ESAssets.NONE, RATE));
        assertThrows(
                IllegalArgumentException.class,
                () -> SequenceClipBake.bake(linked, UUID.randomUUID(), skeleton, walk, ESAssets.NONE, RATE));
    }

    // ------------------------------------------------------------------------------------------ a rig asset

    private static ESAssets holding(String ref, ControlRigDefinition rig) {
        return ESAssets.of(AssetSource.of(ESAssetKinds.CONTROL_RIG, asked -> asked.equals(ref) ? rig : null));
    }

    /** The walk's arm turns about Z alone, which is what the bending rig drives; its other bones the rig leaves alone. */
    @Test
    void aClipEditedThroughARigComesBackAsItWasAndTheBonesItLeavesAloneKeepTheClip() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        ESAssets assets = holding("es:bender", RigBakeTest.bender(skeleton, true));
        LinkedClipSequence.Linked linked = LinkedClipSequence.rig(walk, skeleton, "", RATE, "es:bender", assets, 0f);
        List<SequenceTrack> tracks = linked.sequence().binding(BODY).tracks();
        assertEquals(2, tracks.size());
        ControlRigTrack under = (ControlRigTrack) tracks.get(0);
        ControlRigTrack over = (ControlRigTrack) tracks.get(1);
        assertTrue(under.fk());
        assertEquals(ControlRigLayer.Blend.ABSOLUTE, under.blend());
        assertEquals("es:bender", over.rig());
        assertEquals(ControlRigLayer.Blend.OVERRIDE, over.blend());
        assertEquals(1, over.controls().size(), "its one control keyed");
        assertTrue(
                linked.check().maxDegrees() < 1e-2f,
                "the rig gives the clip back: " + linked.check().maxDegrees());

        Clip back = SequenceClipBake.bake(linked.sequence(), BODY, skeleton, walk, assets, RATE);
        assertTheSame(walk, back, skeleton, "through the rig");

        // the rig's control bent 20° further: the arm moves, the rest is the clip under it
        Sequence bent = withTracks(linked.sequence(), list -> {
            ControlRigTrack rig = (ControlRigTrack) list.get(1);
            ControlRigTrack.Control bend = rig.controls().getFirst();
            RichCurve moved = bend.channels().getFirst().copy();
            List<RichCurveKey> keys = new ArrayList<>();
            for (RichCurveKey key : moved.keys()) {
                RichCurveKey copy = key.copy();
                copy.value += 20f;
                keys.add(copy);
            }
            moved.loadKeys(keys);
            list.set(
                    1,
                    new ControlRigTrack(
                            rig.rig(),
                            false,
                            null,
                            rig.blend(),
                            rig.order(),
                            rig.weight(),
                            List.of(new ControlRigTrack.Control(bend.name(), bend.type(), List.of(moved))),
                            rig.whenFinished()));
            return list;
        });
        Clip bentBack = SequenceClipBake.bake(bent, BODY, skeleton, walk, assets, RATE);
        for (int i = 0; i < back.trackCount(); i++) {
            if (back.track(i).jointName().equals("arm") && back.track(i).path() == TrackPath.ROTATION) {
                continue;
            }
            assertArrayEquals(
                    back.track(i).copyValues(),
                    bentBack.track(i).copyValues(),
                    back.track(i).jointName());
        }
        float[] at = new float[4];
        trackOf(bentBack, "arm", TrackPath.ROTATION).sample(0.5f, -1, at);
        assertEquals(1f, Math.abs(new Quaternionf(at[0], at[1], at[2], at[3]).dot(aboutZ(90f + 80f + 20f))), 1e-5f);
    }

    @Test
    void aRigThatCannotSolveBackwardsIsRefused() {
        Skeleton skeleton = skeleton();
        ESAssets assets = holding("es:one_way", RigBakeTest.oneWay());
        assertThrows(
                IllegalArgumentException.class,
                () -> LinkedClipSequence.rig(walk(false, true, true), skeleton, "", RATE, "es:one_way", assets, 0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> LinkedClipSequence.rig(walk(false, true, true), skeleton, "", RATE, "es:nowhere", assets, 0f));
    }

    @Test
    void aLinkedClipIsOneRoleAsLongAsTheClipAtTheRateAsked() {
        Skeleton skeleton = skeleton();
        Clip walk = walk(false, true, true);
        Sequence linked = LinkedClipSequence.fk(walk, skeleton, "es:stand_in", 24f);
        assertEquals(1f, linked.duration());
        assertEquals(24f, linked.frameRate());
        assertEquals(1, linked.bindings().size());
        SequenceBinding body = linked.bindings().getFirst();
        assertEquals(LinkedClipSequence.ROLE, body.name());
        assertEquals(SequenceBinding.Kind.ROLE, body.kind());
        assertEquals("es:stand_in", body.prefab());
        ControlRigTrack fk = (ControlRigTrack) body.tracks().getFirst();
        assertTrue(fk.fk());
        assertEquals(ControlRigLayer.Blend.ABSOLUTE, fk.blend());
        assertEquals(skeleton.jointCount(), fk.controls().size(), "every bone's control");
        assertEquals(FkRig.controlName(skeleton, HIPS), fk.controls().get(HIPS).name());
    }

    @Nullable
    private static Track trackOf(Clip clip, String joint, TrackPath path) {
        for (int i = 0; i < clip.trackCount(); i++) {
            if (clip.track(i).jointName().equals(joint) && clip.track(i).path() == path) {
                return clip.track(i);
            }
        }
        return null;
    }
}
