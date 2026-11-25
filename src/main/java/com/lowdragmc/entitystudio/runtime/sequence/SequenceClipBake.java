package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.KeyReduction;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent.RigLayer;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * A binding's pose as a sequence lays rigs over it, baked frame by frame into a clip: how a clip edited in a sequence
 * is written back (doc 70 §13.14).
 *
 * <p>Worked out, not recorded: from the skeleton's rest pose, each frame, the binding's Control Rig tracks laid over the
 * pose ({@link #bakes}) are keyed and applied by the same code a playback lays them on a body with
 * ({@link ControlRigTrack#rigFor}, {@link ControlRigTrack#layerFor}, {@link ControlRigTrack#keyAt},
 * {@link PoseSourceComponent#layOver}), in the same order, so the clip is what the sequence showed. No other kind of
 * track is in it: what an animation track plays, what an attach or a look-at does, a Control Rig component's rig.
 *
 * <p>A clip is linked with the height and heading its import lifted off the root put back ({@link ClipFrames#authoredPose});
 * they are taken off again here by the clip's own root motion, which is kept as it is: a clip linked and baked back
 * unedited comes back as it was.
 *
 * <p>Written: a frame of the given rate a key, linear, each joint's local transform. A joint's track is written where the
 * clip had one, or where the joint leaves its rest pose; one that never moves gets one key; a turn's keys are kept on one
 * side of the sphere. A track of the clip's that the bake gives back unchanged at every frame is kept as it was, its
 * interpolation and keys with it: saving a linked sequence with nothing edited leaves the clip as it was between frames
 * too. Kept as they were: the tracks of joints the skeleton has not got, notifies and their tracks, curves,
 * sync markers, the loop, the root motion settings, additive settings. The clip is as long as the sequence, or as long as
 * what it keeps if that is longer, its bones holding their last frame after the sequence's end. Its root motion is its
 * own over that length: cut where the clip is made shorter, held still over what is added ({@link #fitted}).
 *
 * <p>A frame at the very end is read at the end, where a playback reads a hair before it ({@link Sequence#within}): what
 * is keyed there is baked as keyed.
 *
 * @implNote Unreal's write-back of a linked sequence, {@code MovieSceneToolHelpers::ExportToAnimSequence}
 *     (MovieSceneToolHelpers.cpp:4421-4535) through {@code FAnimationRecorder}: the mesh recorded as it plays, a key a
 *     frame for every bone, linear, after every bone track is taken off (AnimationRecorder.cpp:270). Ours keeps the
 *     tracks of joints the skeleton has not got and the tracks the sequence did not change, writes none for a joint at
 *     rest that had none, and bakes only the rigs laid over the pose.
 */
public final class SequenceClipBake {

    /** A joint is at rest, and a track still, within this much of each number (relative to the number past one). */
    private static final float SAME = 1e-5f;

    private SequenceClipBake() {}

    /** Whether a bake takes this track in: a Control Rig track laid over its body's pose. */
    public static boolean bakes(SequenceTrack track) {
        return track instanceof ControlRigTrack rig && rig.component() == null;
    }

    /** {@link #bake(Sequence, UUID, Skeleton, Clip, ESAssets, float, float)} with every frame keyed. */
    public static Clip bake(
            Sequence sequence, UUID binding, Skeleton skeleton, Clip original, ESAssets assets, float frameRate) {
        return bake(sequence, binding, skeleton, original, assets, frameRate, 0f);
    }

    /**
     * {@code original} with its bone tracks baked from what {@code sequence} lays over {@code binding}.
     *
     * @param assets    where the rig assets the tracks name are found, as a playback on this side finds them
     * @param frameRate a key a frame of this rate ({@link ClipFrames#rate})
     * @param tolerance how far off a frame may be where a key is left out ({@link KeyReduction}): degrees of a turn, the
     *                  clip's units of a place, each number of a scale; none for zero
     * @throws IllegalArgumentException for a binding the sequence has not got, or a sequence of no length
     * @throws IllegalStateException    when a rig a track names is not found, or breaks
     */
    public static Clip bake(
            Sequence sequence,
            UUID binding,
            Skeleton skeleton,
            Clip original,
            ESAssets assets,
            float frameRate,
            float tolerance) {
        List<LocalPose> poses = poses(sequence, binding, skeleton, assets, frameRate);
        float[] times = new float[poses.size()];
        float duration = Math.max(sequence.duration(), keptUntil(original, skeleton));
        ClipBinding bound = ClipBinding.bind(original, skeleton);
        RootMotionTrack motion = original.rootMotion() == null ? null : fitted(original.rootMotion(), duration);
        for (int frame = 0; frame < times.length; frame++) {
            times[frame] = ClipFrames.time(frame, sequence.duration(), frameRate);
            if (motion != null) {
                bound.removeRootMotion(poses.get(frame), motion, times[frame]);
            }
        }
        Track[] tracks = tracks(original, skeleton, poses, times, tolerance);
        return original.withTracks(tracks, duration, motion);
    }

    /**
     * {@code motion} over exactly {@code duration}: cut there when the clip is made shorter; held at its last place and
     * heading over what is added when it is made longer, since nothing in the sequence keys travel there (it is shown
     * on the spot); wrapping at the new length. The same object when the length is its own.
     */
    static RootMotionTrack fitted(RootMotionTrack motion, float duration) {
        if (Math.abs(motion.duration() - duration) <= 1e-6f) {
            return motion;
        }
        Track rotation = motion.rotation();
        return new RootMotionTrack(
                cut(motion.position(), duration), rotation == null ? null : cut(rotation, duration), duration);
    }

    /**
     * A track's keys before {@code end} and a key at {@code end} with what it plays there, its last key held past its
     * end. Linear for a cubic track: the keys are where the curve was, the bends between them are not kept.
     */
    private static Track cut(Track track, float end) {
        float[] times = track.copyTimes();
        int components = track.path().components();
        Interpolation interp = track.interp() == Interpolation.STEP ? Interpolation.STEP : Interpolation.LINEAR;
        int kept = 0;
        while (kept < times.length && times[kept] < end - 1e-6f) {
            kept++;
        }
        float[] keptTimes = new float[kept + 1];
        float[] values = new float[(kept + 1) * components];
        float[] one = new float[4];
        int cursor = -1;
        for (int k = 0; k <= kept; k++) {
            keptTimes[k] = k < kept ? times[k] : end;
            cursor = track.sample(keptTimes[k], cursor, one);
            System.arraycopy(one, 0, values, k * components, components);
        }
        return new Track(track.jointName(), track.path(), interp, keptTimes, values);
    }

    /**
     * {@code binding}'s pose a frame at a time over the whole sequence, {@code frameRate} frames a second: the rest pose
     * with the binding's Control Rig tracks laid over it, as a playback lays them. The root as the sequence shows it.
     *
     * @throws IllegalArgumentException for a binding the sequence has not got, or a sequence of no length
     * @throws IllegalStateException    when a rig a track names is not found, or breaks
     */
    public static List<LocalPose> poses(
            Sequence sequence, UUID binding, Skeleton skeleton, ESAssets assets, float frameRate) {
        SequenceBinding found = sequence.binding(binding);
        if (found == null) {
            throw new IllegalArgumentException("the sequence has no binding " + binding);
        }
        if (!(sequence.duration() > 0f)) {
            throw new IllegalArgumentException("a sequence of no length has nothing to bake");
        }
        List<ControlRigTrack> tracks = new ArrayList<>();
        List<ControlRigLayer> layers = new ArrayList<>();
        List<SequenceTrack> all = found.tracks();
        for (int serial = 0; serial < all.size(); serial++) {
            if (!bakes(all.get(serial))) {
                continue;
            }
            ControlRigTrack track = (ControlRigTrack) all.get(serial);
            ControlRigDefinition definition = track.rigFor(skeleton, assets);
            if (definition == null) {
                throw new IllegalStateException("control rig '" + track.rig() + "' of a Control Rig track is not here");
            }
            tracks.add(track);
            // a playback's serials count its tracks in the binding's order, which is all that is asked of them
            layers.add(track.layerFor(definition, skeleton, serial));
        }
        RigLayer[] ordered = layers.toArray(RigLayer[]::new);
        Arrays.sort(ordered, RigLayer.ORDER);
        int frames = ClipFrames.count(sequence.duration(), frameRate);
        List<LocalPose> poses = new ArrayList<>(frames);
        Trs standing = new Trs();
        float previous = -1f;
        for (int frame = 0; frame < frames; frame++) {
            float time = ClipFrames.time(frame, sequence.duration(), frameRate);
            float step = ControlRigTrack.stepOf(time, previous);
            for (int i = 0; i < tracks.size(); i++) {
                tracks.get(i).keyAt(layers.get(i), time, standing, step);
            }
            LocalPose pose = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(pose);
            boolean laid = PoseSourceComponent.layOver(ordered, skeleton, pose);
            for (int i = 0; i < layers.size() && laid; i++) {
                laid = !layers.get(i).hasFailed();
            }
            if (!laid) {
                throw new IllegalStateException("a rig of a Control Rig track broke at " + time + "s");
            }
            poses.add(pose);
            previous = time;
        }
        return poses;
    }

    /** The clip's tracks with those of the skeleton's joints baked, in the clip's order, the new ones after. */
    private static Track[] tracks(
            Clip original, Skeleton skeleton, List<LocalPose> poses, float[] times, float tolerance) {
        int joints = skeleton.jointCount();
        TrackPath[] paths = TrackPath.values();
        boolean[][] written = new boolean[joints][paths.length];
        List<Track> out = new ArrayList<>(original.trackCount());
        for (int i = 0; i < original.trackCount(); i++) {
            Track track = original.track(i);
            int joint = skeleton.indexOf(track.jointName());
            if (joint < 0) {
                out.add(track);
            } else if (!written[joint][track.path().ordinal()]) {
                written[joint][track.path().ordinal()] = true;
                out.add(
                        unchanged(track, joint, poses, times)
                                ? track
                                : baked(skeleton.joint(joint).name(), joint, track.path(), poses, times, tolerance));
            }
        }
        LocalPose rest = new LocalPose(joints);
        skeleton.copyBindPoseTo(rest);
        for (int joint = 0; joint < joints; joint++) {
            for (TrackPath path : paths) {
                if (!written[joint][path.ordinal()] && leavesRest(joint, path, poses, rest)) {
                    out.add(baked(skeleton.joint(joint).name(), joint, path, poses, times, tolerance));
                }
            }
        }
        return out.toArray(Track[]::new);
    }

    /** One joint's channel a key a frame (one key if it never moves), its turns kept on one side of the sphere. */
    private static Track baked(
            String name, int joint, TrackPath path, List<LocalPose> poses, float[] times, float tolerance) {
        int components = path.components();
        float[] values = new float[poses.size() * components];
        float[] one = new float[4];
        boolean still = true;
        for (int frame = 0; frame < poses.size(); frame++) {
            read(poses.get(frame), joint, path, one);
            int at = frame * components;
            if (path == TrackPath.ROTATION && frame > 0) {
                float dot = values[at - 4] * one[0]
                        + values[at - 3] * one[1]
                        + values[at - 2] * one[2]
                        + values[at - 1] * one[3];
                if (dot < 0f) {
                    for (int c = 0; c < 4; c++) {
                        one[c] = -one[c];
                    }
                }
            }
            System.arraycopy(one, 0, values, at, components);
            for (int c = 0; c < components && still; c++) {
                still = same(values[c], one[c]);
            }
        }
        if (still) {
            return new Track(name, path, Interpolation.LINEAR, new float[] {0f}, Arrays.copyOf(values, components));
        }
        boolean[] kept = KeyReduction.keep(times, values, path, tolerance);
        int count = 0;
        for (boolean each : kept) {
            count += each ? 1 : 0;
        }
        float[] keptTimes = new float[count];
        float[] keptValues = new float[count * components];
        int to = 0;
        for (int frame = 0; frame < kept.length; frame++) {
            if (kept[frame]) {
                keptTimes[to] = times[frame];
                System.arraycopy(values, frame * components, keptValues, to * components, components);
                to++;
            }
        }
        return new Track(name, path, Interpolation.LINEAR, keptTimes, keptValues);
    }

    /**
     * Whether the bake gives {@code track} back as it was: the same at every frame, and no key past the last frame,
     * where a baked track holds. Kept, it keeps what frames do not show: a step between two frames, a curve's bends,
     * keys that are few.
     */
    private static boolean unchanged(Track track, int joint, List<LocalPose> poses, float[] times) {
        if (track.endTime() > times[times.length - 1] + 1e-6f) {
            return false;
        }
        TrackPath path = track.path();
        float[] baked = new float[4];
        float[] kept = new float[4];
        int cursor = -1;
        for (int frame = 0; frame < poses.size(); frame++) {
            read(poses.get(frame), joint, path, baked);
            cursor = track.sample(times[frame], cursor, kept);
            boolean flipped = path == TrackPath.ROTATION
                    && baked[0] * kept[0] + baked[1] * kept[1] + baked[2] * kept[2] + baked[3] * kept[3] < 0f;
            for (int c = 0; c < path.components(); c++) {
                if (!same(kept[c], flipped ? -baked[c] : baked[c])) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean leavesRest(int joint, TrackPath path, List<LocalPose> poses, LocalPose rest) {
        float[] still = new float[4];
        float[] now = new float[4];
        read(rest, joint, path, still);
        for (LocalPose pose : poses) {
            read(pose, joint, path, now);
            boolean flipped = path == TrackPath.ROTATION
                    && still[0] * now[0] + still[1] * now[1] + still[2] * now[2] + still[3] * now[3] < 0f;
            for (int c = 0; c < path.components(); c++) {
                if (!same(still[c], flipped ? -now[c] : now[c])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean same(float a, float b) {
        return Math.abs(a - b) <= SAME * Math.max(1f, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static void read(LocalPose pose, int joint, TrackPath path, float[] dest) {
        switch (path) {
            case TRANSLATION -> {
                dest[0] = pose.tx(joint);
                dest[1] = pose.ty(joint);
                dest[2] = pose.tz(joint);
            }
            case ROTATION -> {
                dest[0] = pose.rx(joint);
                dest[1] = pose.ry(joint);
                dest[2] = pose.rz(joint);
                dest[3] = pose.rw(joint);
            }
            case SCALE -> {
                dest[0] = pose.sx(joint);
                dest[1] = pose.sy(joint);
                dest[2] = pose.sz(joint);
            }
        }
    }

    /**
     * Where what the clip keeps unbaked ends: its notifies, curves and sync markers, and the tracks of joints the skeleton
     * has not got. The clip is never made shorter than this. Not its root motion, which follows the clip's length
     * ({@link #fitted}).
     */
    private static float keptUntil(Clip clip, Skeleton skeleton) {
        float end = 0f;
        for (int i = 0; i < clip.notifyCount(); i++) {
            end = Math.max(end, Math.max(clip.notify(i).time(), clip.notify(i).endTime()));
        }
        for (int i = 0; i < clip.curveCount(); i++) {
            end = Math.max(end, clip.curve(i).endTime());
        }
        for (int i = 0; i < clip.syncMarkerCount(); i++) {
            end = Math.max(end, clip.syncMarker(i).time());
        }
        for (int i = 0; i < clip.trackCount(); i++) {
            if (skeleton.indexOf(clip.track(i).jointName()) < 0) {
                end = Math.max(end, clip.track(i).endTime());
            }
        }
        return end;
    }
}
