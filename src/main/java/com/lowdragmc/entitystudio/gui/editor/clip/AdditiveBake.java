package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Folds an {@linkplain ClipDocument.AdditiveChannel additive layer} into a clip's own tracks —
 * Unreal's <b>Additive Layer Tracks</b>, the third row of its Animation Sequence editor.
 *
 * <h2>Why this exists at all</h2>
 *
 * <p>A correction layer is <b>editor data</b>. Unreal marks its {@code FTransformCurve}s
 * {@code WITH_EDITORONLY_DATA} ({@code AnimCurveTypes.h:1068-1077}) and folds them into the data
 * the game actually plays; nothing at runtime ever sees a transform curve. Doing the same means
 * this whole feature costs the sampling hot path <b>nothing</b>: {@code Clip.sample} does not know
 * it exists.
 *
 * <h2>⚠️ The composition is not addition</h2>
 *
 * <p>Copied line for line from {@code AnimDataModel.cpp:647-666}, because every part of it is
 * something a reasonable person would get wrong:
 *
 * <pre>
 *   rotation    = base.rotation * layer.rotation            // bone-local, layer applied AFTER
 *   translation = base.transformPosition(layer.translation)  // NOT base.translation + layer
 *   scale       = base.scale * layer.scale                   // component-wise
 * </pre>
 *
 * <p>{@code transformPosition} is the full base transform applied to the offset, so a correction of
 * "5 along X" means five along the <i>bone's</i> X after the base rotation and scale — which is
 * what an author dragging a gizmo on a posed bone means, and is why plain addition looks correct
 * for an unrotated rig and drifts on every other one.
 *
 * <p>And {@code rotation * layer} is not {@code layer * rotation}: quaternion multiplication does
 * not commute, so the wrong order applies the correction in the parent's frame instead of the
 * bone's. The two agree exactly when either is identity, which is to say in every trivial test.
 *
 * <h2>⚠️ Per key, then interpolate</h2>
 *
 * <p>Unreal composes at each keyframe and interpolates the <i>results</i> — {@code KeyIndex1} and
 * {@code KeyIndex2} are each corrected before the pose lerp between them
 * ({@code AnimDataModel.cpp:647-666}). Interpolating first and correcting after would agree on the
 * keys and disagree in between, which is invisible on a slow move and wrong on a fast turn.
 * Producing keys at the union of both sides' key times is what makes that true here.
 *
 * <h2>What is deliberately not copied</h2>
 *
 * <p>Unreal resamples <b>every frame of the whole skeleton</b> ({@code AnimCompressionTypes.cpp
 * :681-709}) because a compressor runs afterwards and does not care. We have no compressor, so
 * doing that would turn a sparse hand-authored clip into a dense one on the first correction.
 * Only corrected joints are rebuilt, and only at the times where either side has a key.
 */
public final class AdditiveBake {

    private AdditiveBake() {}

    public static Clip bake(Clip base, List<ClipDocument.AdditiveChannel> layer, @Nullable Skeleton skeleton) {
        return bake(base, layer, Map.of(), skeleton);
    }

    /**
     * @param layer    the keyed corrections; empty, with no {@code posed}, returns {@code base}
     *                 unchanged and untouched
     * @param posed    bones the author has moved but not yet keyed, composed on top of the layer at
     *                 <b>every</b> time — see {@link BonePose}. Unreal's modify-bone nodes run the
     *                 same way: they have no notion of the current frame, they just run
     *                 ({@code AnimPreviewInstance.cpp:203}), which is what makes a dragged bone stay
     *                 put while you scrub to the frame you want to key it on.
     * @param skeleton the rig to take a base transform from for a joint the clip does not animate,
     *                 or null — see {@link ClipDocument#setBakeSkeleton}
     */
    public static Clip bake(
            Clip base,
            List<ClipDocument.AdditiveChannel> layer,
            Map<String, BonePose> posed,
            @Nullable Skeleton skeleton) {
        if (layer.isEmpty() && posed.isEmpty()) {
            return base;
        }
        List<String> joints = new ArrayList<>();
        for (ClipDocument.AdditiveChannel channel : layer) {
            if (!channel.keys().isEmpty() && !joints.contains(channel.jointName())) {
                joints.add(channel.jointName());
            }
        }
        for (var entry : posed.entrySet()) {
            if (!entry.getValue().isIdentity() && !joints.contains(entry.getKey())) {
                joints.add(entry.getKey());
            }
        }
        if (joints.isEmpty()) {
            return base;
        }
        LocalPose bind = bindPose(skeleton);
        List<Track> tracks = new ArrayList<>(base.trackCount() + joints.size() * 3);
        for (int i = 0; i < base.trackCount(); i++) {
            Track track = base.track(i);
            if (!joints.contains(track.jointName())) {
                tracks.add(track);
            }
        }
        for (String joint : joints) {
            bakeJoint(base, layer, posed.get(joint), joint, skeleton, bind, tracks);
        }
        // ⚠️ Everything the bake does not touch has to be carried across BY NAME. This rebuilds the
        // clip from its tracks, so anything the constructor is not handed is simply gone — and gone
        // silently, because the result is a perfectly valid clip that just lacks it. Sync markers
        // were dropped here for exactly as long as it took the authoring scenario to look in the
        // saved file for one it had just placed — and so were the notify tracks' names, Force Root
        // Lock and the additive settings, until a review read this line.
        return new Clip(
                        base.name(),
                        base.duration(),
                        base.loop(),
                        tracks.toArray(new Track[0]),
                        copyNotifies(base),
                        base.notifyTracks(),
                        copyCurves(base),
                        copyMarkers(base),
                        base.rootMotion())
                .withRootMotionEnabled(base.enableRootMotion())
                .withForceRootLock(base.forceRootLock())
                .withAdditive(base.additive());
    }

    /** One joint: compose base∘layer at every time either side has a key, and rebuild its tracks. */
    private static void bakeJoint(
            Clip base,
            List<ClipDocument.AdditiveChannel> layer,
            @Nullable BonePose posed,
            String joint,
            @Nullable Skeleton skeleton,
            @Nullable LocalPose bind,
            List<Track> out) {
        Track baseT = trackOf(base, joint, TrackPath.TRANSLATION);
        Track baseR = trackOf(base, joint, TrackPath.ROTATION);
        Track baseS = trackOf(base, joint, TrackPath.SCALE);
        ClipDocument.AdditiveChannel layT = channelOf(layer, joint, ClipDocument.AdditivePath.TRANSLATION);
        ClipDocument.AdditiveChannel layR = channelOf(layer, joint, ClipDocument.AdditivePath.ROTATION);
        ClipDocument.AdditiveChannel layS = channelOf(layer, joint, ClipDocument.AdditivePath.SCALE);

        float[] times = sampleTimes(baseT, baseR, baseS, layT, layR, layS);
        int jointIndex = skeleton == null ? -1 : skeleton.indexOf(joint);

        // Only the paths the layer actually corrects are rebuilt. The other two are already right:
        // a translation whose layer offset is zero composes back to the base translation, so
        // rewriting it would only trade a sparse track for a dense one saying the same thing.
        // an un-keyed pose is a correction too, so its paths have to be rebuilt as well
        boolean hasPose = posed != null && !posed.isIdentity();
        boolean wantT = layT != null || hasPose;
        boolean wantR = layR != null || hasPose;
        boolean wantS = layS != null || hasPose;
        float[] valueT = wantT ? new float[times.length * 3] : null;
        float[] valueR = wantR ? new float[times.length * 4] : null;
        float[] valueS = wantS ? new float[times.length * 3] : null;

        Vector3f bt = new Vector3f();
        Quaternionf br = new Quaternionf();
        Vector3f bs = new Vector3f(1f, 1f, 1f);
        float[] scratch = new float[4];
        float[] correction = new float[3];
        float[] keyedRotation = new float[3];

        for (int k = 0; k < times.length; k++) {
            float t = times[k];
            readBase(baseT, baseR, baseS, t, bind, jointIndex, scratch, bt, br, bs);

            sampleChannel(layR, ClipDocument.AdditivePath.ROTATION, t, keyedRotation);
            if (wantT) {
                sampleChannel(layT, ClipDocument.AdditivePath.TRANSLATION, t, correction);
                composeCorrection(correction, posed, ClipDocument.AdditivePath.TRANSLATION, keyedRotation);
                // base.transformPosition(offset) = base.rotation * (base.scale * offset) + base.translation
                Vector3f moved = new Vector3f(correction[0] * bs.x, correction[1] * bs.y, correction[2] * bs.z);
                br.transform(moved).add(bt);
                valueT[k * 3] = moved.x;
                valueT[k * 3 + 1] = moved.y;
                valueT[k * 3 + 2] = moved.z;
            }
            if (wantR) {
                sampleChannel(layR, ClipDocument.AdditivePath.ROTATION, t, correction);
                composeCorrection(correction, posed, ClipDocument.AdditivePath.ROTATION, keyedRotation);
                Quaternionf composed = new Quaternionf(br).mul(eulerToQuaternion(correction));
                valueR[k * 4] = composed.x;
                valueR[k * 4 + 1] = composed.y;
                valueR[k * 4 + 2] = composed.z;
                valueR[k * 4 + 3] = composed.w;
            }
            if (wantS) {
                sampleChannel(layS, ClipDocument.AdditivePath.SCALE, t, correction);
                composeCorrection(correction, posed, ClipDocument.AdditivePath.SCALE, keyedRotation);
                valueS[k * 3] = bs.x * correction[0];
                valueS[k * 3 + 1] = bs.y * correction[1];
                valueS[k * 3 + 2] = bs.z * correction[2];
            }
        }

        if (wantT) {
            out.add(new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR, times, valueT));
        } else if (baseT != null) {
            out.add(baseT);
        }
        if (wantR) {
            out.add(new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, times, hemisphere(valueR)));
        } else if (baseR != null) {
            out.add(baseR);
        }
        if (wantS) {
            out.add(new Track(joint, TrackPath.SCALE, Interpolation.LINEAR, times, valueS));
        } else if (baseS != null) {
            out.add(baseS);
        }
    }

    /**
     * Composes an un-keyed {@link BonePose} onto the keyed correction, <b>in correction space</b>.
     *
     * <p>⚠️ In correction space, and that is not a shortcut. Transform composition is associative,
     * so {@code base ⊗ keyed ⊗ posed} equals {@code base ⊗ (keyed ⊗ posed)} — which means the two
     * can be folded together without the base being involved at all, and the same fold is what
     * {@link ClipRecorder#foldPoseIntoKeys} calls when the author presses Key — the same method,
     * not merely the same arithmetic, so the preview cannot disagree with what gets keyed.
     *
     * <p>The rotation the offset is turned by is the <b>keyed correction's</b> rotation, not the
     * base's: within correction space that is what plays the role of the parent transform.
     */
    static void composeCorrection(
            float[] correction, @Nullable BonePose posed, ClipDocument.AdditivePath path, float[] keyedRotation) {
        if (posed == null || posed.isIdentity()) {
            return;
        }
        float[] delta = posed.valuesFor(path);
        switch (path) {
            case TRANSLATION -> {
                // keyed.transformPosition(delta) — but the keyed correction's own scale is in the
                // SCALE channel, which is sampled separately, so only its rotation applies here
                Vector3f turned = new Vector3f(delta[0], delta[1], delta[2]);
                eulerToQuaternion(keyedRotation).transform(turned);
                correction[0] += turned.x;
                correction[1] += turned.y;
                correction[2] += turned.z;
            }
            case ROTATION -> {
                Quaternionf composed = eulerToQuaternion(correction)
                        .mul(eulerToQuaternion(delta))
                        .normalize();
                float[] euler = quaternionToEuler(composed);
                correction[0] = euler[0];
                correction[1] = euler[1];
                correction[2] = euler[2];
            }
            case SCALE -> {
                correction[0] *= delta[0];
                correction[1] *= delta[1];
                correction[2] *= delta[2];
            }
        }
    }

    /**
     * The joint's base local transform at {@code t}, read out of an <b>un-baked</b> clip.
     *
     * <p>The recorder needs it: what the gizmo hands back is the <i>posed</i> transform, correction
     * and all, and a correction is only meaningful relative to what it corrects. Public so the
     * inverse of the composition is computed against the same base the composition used, rather than
     * against a second, nearly-identical reading of it.
     */
    public static void baseTransform(
            Clip source,
            @Nullable Skeleton skeleton,
            String joint,
            float t,
            Vector3f translation,
            Quaternionf rotation,
            Vector3f scale) {
        readBase(
                trackOf(source, joint, TrackPath.TRANSLATION),
                trackOf(source, joint, TrackPath.ROTATION),
                trackOf(source, joint, TrackPath.SCALE),
                t,
                bindPose(skeleton),
                skeleton == null ? -1 : skeleton.indexOf(joint),
                new float[4],
                translation,
                rotation,
                scale);
    }

    /**
     * The correction that turns the base transform into the posed one — the inverse of the three
     * lines this class exists for, and therefore written directly under them:
     *
     * <pre>
     *   layer.rotation    = base.rotation⁻¹ * posed.rotation
     *   layer.translation = (base.rotation⁻¹ * (posed.translation - base.translation)) / base.scale
     *   layer.scale       = posed.scale / base.scale
     * </pre>
     *
     * <p>A zero base scale component would divide by nothing; it is treated as 1, because a joint
     * scaled flat has no meaningful correction axis and refusing to record would be worse than
     * recording no correction on that axis.
     */
    public static void inverseCompose(
            Vector3f baseT,
            Quaternionf baseR,
            Vector3f baseS,
            Vector3f posedT,
            Quaternionf posedR,
            Vector3f posedS,
            Vector3f outT,
            Quaternionf outR,
            Vector3f outS) {
        Quaternionf inverse = new Quaternionf(baseR).conjugate();
        outR.set(inverse).mul(posedR).normalize();
        Vector3f offset = new Vector3f(posedT).sub(baseT);
        inverse.transform(offset);
        outT.set(offset.x / safe(baseS.x), offset.y / safe(baseS.y), offset.z / safe(baseS.z));
        outS.set(posedS.x / safe(baseS.x), posedS.y / safe(baseS.y), posedS.z / safe(baseS.z));
    }

    private static float safe(float scale) {
        return Math.abs(scale) < 1e-6f ? 1f : scale;
    }

    /**
     * A quaternion as the euler degrees an {@link ClipDocument.AdditivePath#ROTATION} channel stores.
     *
     * <p>The exact inverse of {@link #eulerToQuaternion}, and it has to be: the recorder writes with
     * this and the bake reads with that, so a mismatched convention would make a correction come
     * back subtly rotated the moment it was written.
     */
    public static float[] quaternionToEuler(Quaternionf rotation) {
        Vector3f radians = rotation.getEulerAnglesXYZ(new Vector3f());
        return new float[] {
            (float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y), (float) Math.toDegrees(radians.z)
        };
    }

    /**
     * The joint's base local transform at {@code t}.
     *
     * <p>A channel the clip does not animate falls back to the bind pose, which is exactly what
     * Unreal does — its bake evaluates into a pose that started at the reference pose. With no rig
     * to ask, the fallback is identity: wrong for a joint whose bind pose is not identity, but the
     * only thing available, and the editor always has a rig by the time anything can be posed.
     */
    private static void readBase(
            @Nullable Track baseT,
            @Nullable Track baseR,
            @Nullable Track baseS,
            float t,
            @Nullable LocalPose bind,
            int jointIndex,
            float[] scratch,
            Vector3f translation,
            Quaternionf rotation,
            Vector3f scale) {
        if (baseT != null) {
            baseT.sample(t, -1, scratch);
            translation.set(scratch[0], scratch[1], scratch[2]);
        } else if (bind != null && jointIndex >= 0) {
            translation.set(bind.tx(jointIndex), bind.ty(jointIndex), bind.tz(jointIndex));
        } else {
            translation.set(0f, 0f, 0f);
        }
        if (baseR != null) {
            baseR.sample(t, -1, scratch);
            rotation.set(scratch[0], scratch[1], scratch[2], scratch[3]);
        } else if (bind != null && jointIndex >= 0) {
            rotation.set(bind.rx(jointIndex), bind.ry(jointIndex), bind.rz(jointIndex), bind.rw(jointIndex));
        } else {
            rotation.identity();
        }
        if (baseS != null) {
            baseS.sample(t, -1, scratch);
            scale.set(scratch[0], scratch[1], scratch[2]);
        } else if (bind != null && jointIndex >= 0) {
            scale.set(bind.sx(jointIndex), bind.sy(jointIndex), bind.sz(jointIndex));
        } else {
            scale.set(1f, 1f, 1f);
        }
    }

    /**
     * A correction's value at {@code t}, or the path's identity when there is nothing to sample.
     *
     * <p>Public because {@link ClipDocument#sampleAdditive} and the timeline's readouts want the
     * same answer the bake uses, and two implementations of "what is the correction here" is one
     * more than there should be.
     */
    public static void sampleChannel(
            @Nullable ClipDocument.KeyChannel channel, ClipDocument.AdditivePath path, float t, float[] out) {
        float identity = path.identity();
        out[0] = identity;
        out[1] = identity;
        out[2] = identity;
        if (channel == null || channel.keys().isEmpty()) {
            return;
        }
        // A three-component channel is sampled as three one-component curves rather than by hand,
        // so a correction obeys the same STEP/LINEAR/CUBIC rules as every other keyed thing here.
        float[][] packed = ClipDocument.packKeys(channel, false);
        for (int c = 0; c < 3; c++) {
            out[c] = new ClipCurve(
                            "c", channel.interp(), packed[0], KeyedDocument.componentValues(packed[1], channel, c))
                    .valueAt(t);
        }
    }

    /**
     * Euler degrees (XYZ) to a quaternion.
     *
     * <p>Unreal's rotation curve is a {@code FRotator} in degrees ({@code AnimCurveTypes.cpp
     * :281-284}); the <i>axis convention</i> is the engine's, not Unreal's, so this uses the same
     * XYZ order LDLib2 shows for every quaternion in the Inspector. A correction typed as "-8 on X"
     * therefore reads the same here as anywhere else in the editor.
     */
    public static Quaternionf eulerToQuaternion(float[] degrees) {
        return new Quaternionf()
                .rotateXYZ((float) Math.toRadians(degrees[0]), (float) Math.toRadians(degrees[1]), (float)
                        Math.toRadians(degrees[2]));
    }

    /**
     * Flips adjacent quaternion keys onto one hemisphere.
     *
     * <p>{@link Track}'s contract is that adjacent rotation keys are already hemisphere-corrected
     * and sampling does <b>not</b> re-check. Composition can produce {@code q} for one key and
     * {@code -q} for the next — same rotation, opposite sign — and interpolating across that takes
     * the long way round: the bone spins nearly all the way around between two keys that look
     * identical in the details pane.
     */
    private static float[] hemisphere(float[] quaternions) {
        for (int k = 1; k * 4 < quaternions.length; k++) {
            int previous = (k - 1) * 4;
            int current = k * 4;
            float dot = quaternions[previous] * quaternions[current]
                    + quaternions[previous + 1] * quaternions[current + 1]
                    + quaternions[previous + 2] * quaternions[current + 2]
                    + quaternions[previous + 3] * quaternions[current + 3];
            if (dot < 0f) {
                for (int c = 0; c < 4; c++) {
                    quaternions[current + c] = -quaternions[current + c];
                }
            }
        }
        return quaternions;
    }

    /**
     * Every time either side has a key, deduplicated.
     *
     * <p>The union, not the base's times: a correction keyed between two pose keys has to survive,
     * and a base track sampled only where the correction has keys would flatten the animation
     * between them.
     */
    private static float[] sampleTimes(
            @Nullable Track baseT,
            @Nullable Track baseR,
            @Nullable Track baseS,
            @Nullable ClipDocument.KeyChannel layT,
            @Nullable ClipDocument.KeyChannel layR,
            @Nullable ClipDocument.KeyChannel layS) {
        TreeSet<Float> times = new TreeSet<>();
        addTimes(times, baseT);
        addTimes(times, baseR);
        addTimes(times, baseS);
        addTimes(times, layT);
        addTimes(times, layR);
        addTimes(times, layS);
        if (times.isEmpty()) {
            times.add(0f);
        }
        // Strictly ascending is Track's invariant, and TreeSet<Float> only dedupes exact equality —
        // two keys a ten-thousandth apart are "the same key" everywhere else in this editor, and a
        // pair that close would make the interpolation between them a division by nearly nothing.
        List<Float> kept = new ArrayList<>(times.size());
        for (float t : times) {
            if (kept.isEmpty() || t - kept.get(kept.size() - 1) > ClipDocument.TIME_EPSILON) {
                kept.add(t);
            }
        }
        float[] out = new float[kept.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = kept.get(i);
        }
        return out;
    }

    private static void addTimes(TreeSet<Float> times, @Nullable Track track) {
        if (track != null) {
            for (float t : track.copyTimes()) {
                times.add(t);
            }
        }
    }

    private static void addTimes(TreeSet<Float> times, @Nullable ClipDocument.KeyChannel channel) {
        if (channel != null) {
            for (ClipDocument.Key key : channel.keys()) {
                times.add(key.time());
            }
        }
    }

    @Nullable
    private static Track trackOf(Clip clip, String joint, TrackPath path) {
        for (int i = 0; i < clip.trackCount(); i++) {
            Track track = clip.track(i);
            if (track.path() == path && track.jointName().equals(joint)) {
                return track;
            }
        }
        return null;
    }

    @Nullable
    private static ClipDocument.AdditiveChannel channelOf(
            List<ClipDocument.AdditiveChannel> layer, String joint, ClipDocument.AdditivePath path) {
        for (ClipDocument.AdditiveChannel channel : layer) {
            if (channel.path() == path
                    && channel.jointName().equals(joint)
                    && !channel.keys().isEmpty()) {
                return channel;
            }
        }
        return null;
    }

    @Nullable
    private static LocalPose bindPose(@Nullable Skeleton skeleton) {
        if (skeleton == null) {
            return null;
        }
        LocalPose pose = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(pose);
        return pose;
    }

    private static com.lowdragmc.entitystudio.core.notify.NotifyEvent[] copyNotifies(Clip clip) {
        var notifies = new com.lowdragmc.entitystudio.core.notify.NotifyEvent[clip.notifyCount()];
        for (int i = 0; i < notifies.length; i++) {
            notifies[i] = clip.notify(i);
        }
        return notifies;
    }

    private static com.lowdragmc.entitystudio.core.clip.SyncMarker[] copyMarkers(Clip clip) {
        var markers = new com.lowdragmc.entitystudio.core.clip.SyncMarker[clip.syncMarkerCount()];
        for (int i = 0; i < markers.length; i++) {
            markers[i] = clip.syncMarker(i);
        }
        return markers;
    }

    private static ClipCurve[] copyCurves(Clip clip) {
        ClipCurve[] curves = new ClipCurve[clip.curveCount()];
        for (int i = 0; i < curves.length; i++) {
            curves[i] = clip.curve(i);
        }
        return curves;
    }
}
