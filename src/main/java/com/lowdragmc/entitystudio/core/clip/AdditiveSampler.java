package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;

/**
 * Produces an additive clip's delta pose — Unreal's {@code UAnimSequence::GetBonePose_Additive} /
 * {@code GetBonePose_AdditiveMeshRotationOnly}: sample the clip, sample its base pose, subtract.
 * Design doc 30 §3.2.
 *
 * <p>Built once per {@link ClipBinding} and immutable, so one instance is shared by every entity
 * playing the clip; the mutable scratch a sample needs comes from the caller's {@link SampleCursors},
 * which is per playing instance. That is what keeps this usable from the parallel evaluator.
 *
 * <p>{@link #sample} owns {@code dest} — it fills every joint, unlike
 * {@link Clip#sample(float, ClipBinding, LocalPose, SampleCursors)} whose untracked channels keep
 * whatever the caller pre-filled. Deliberate, and Unreal's shape too (an additive branch evaluates
 * into its own pose context in {@code FAnimNode_ApplyAdditive::Evaluate_AnyThread}): a delta measured
 * against whatever the previous layer left behind would not be a delta at all. Untracked joints come
 * out at the additive identity for free — there the sampled pose and the base pose are the same bind
 * pose.
 */
public final class AdditiveSampler {

    private final Clip clip;
    private final ClipBinding binding;
    private final Skeleton rig;
    private final AdditiveSettings settings;
    /** The base pose, already in the space the subtraction happens in; null only for ANIM_SCALED. */
    private final @Nullable LocalPose constantBase;
    /** The same with the frame's root travel left in, for a delta that keeps its travel; often the same pose. */
    private final @Nullable LocalPose constantBaseTravelled;

    private final @Nullable Clip baseClip;
    private final @Nullable ClipBinding baseBinding;
    private final String issue;
    /**
     * Per curve of {@code clip}: the base value to subtract for a constant base pose, or the base
     * clip's index of the same-named curve for {@link AdditiveBasePose#ANIM_SCALED}. Unreal
     * subtracts curves alongside the pose ({@code OutCurve.ConvertToAdditive(BaseCurve)}) — without
     * it a {@code FootIK} curve on an additive clip would carry its base's value as well as its own.
     */
    private final float[] constantCurveBase;

    private final int[] scaledCurveIndex;

    private AdditiveSampler(
            Clip clip,
            ClipBinding binding,
            Skeleton rig,
            AdditiveSettings settings,
            @Nullable LocalPose constantBase,
            @Nullable LocalPose constantBaseTravelled,
            @Nullable Clip baseClip,
            @Nullable ClipBinding baseBinding,
            String issue,
            float[] constantCurveBase,
            int[] scaledCurveIndex) {
        this.clip = clip;
        this.binding = binding;
        this.rig = rig;
        this.settings = settings;
        this.constantBase = constantBase;
        this.constantBaseTravelled = constantBaseTravelled;
        this.baseClip = baseClip;
        this.baseBinding = baseBinding;
        this.issue = issue;
        this.constantCurveBase = constantCurveBase;
        this.scaledCurveIndex = scaledCurveIndex;
    }

    /**
     * The sampler for {@code clip} on {@code rig}, or {@code null} when the clip is not additive —
     * a null return is the ordinary case and the signal to take the ordinary sampling path.
     *
     * <p>{@code baseClip} is only read by the two modes that name one
     * ({@link AdditiveBasePose#needsBaseClip()}). A mode that needs one and did not get it falls back
     * to the bind pose and says so in {@link #issue()}: an author who mistyped a reference gets a clip
     * that plays as a plain offset from the rest pose plus a diagnostic, not a character that vanishes.
     */
    @Nullable
    public static AdditiveSampler of(Clip clip, ClipBinding binding, Skeleton rig, @Nullable Clip baseClip) {
        AdditiveSettings settings = clip.additive();
        if (!settings.isAdditive()) {
            return null;
        }
        String issue = "";
        AdditiveBasePose mode = settings.basePose();
        if (mode.needsBaseClip() && baseClip == null) {
            issue = "additive clip '" + clip.name() + "' wanted base pose " + mode + " from '" + settings.baseClipRef()
                    + "', which is not here — measuring from the bind pose instead";
            mode = AdditiveBasePose.REF_POSE;
        }
        ClipBinding baseBinding = mode.needsBaseClip() ? ClipBinding.bind(baseClip, rig) : null;
        LocalPose constant = null;
        LocalPose constantTravelled = null;
        if (!mode.variesOverTime()) {
            constant = constantBase(clip, binding, baseClip, baseBinding, rig, settings, mode, false);
            // the frame's travel differs from the pinned root only when the frame clip carries any
            Clip from = mode.needsBaseClip() ? baseClip : clip;
            constantTravelled = mode.needsFrame() && from.rootMotion() != null && !from.forceRootLock()
                    ? constantBase(clip, binding, baseClip, baseBinding, rig, settings, mode, true)
                    : constant;
        }
        Clip curveSource = mode.needsBaseClip() ? baseClip : clip;
        float[] constantCurveBase = new float[clip.curveCount()];
        int[] scaledCurveIndex = new int[clip.curveCount()];
        for (int i = 0; i < clip.curveCount(); i++) {
            String name = clip.curve(i).name();
            int inBase = mode == AdditiveBasePose.REF_POSE ? -1 : curveSource.curveIndexOf(name);
            scaledCurveIndex[i] = inBase;
            if (inBase >= 0 && !mode.variesOverTime()) {
                // the base pose is one instant, so its curve value is one number
                constantCurveBase[i] =
                        sampleCurveOnce(curveSource, inBase, frameTime(curveSource, settings.baseFrame()));
            }
        }
        return new AdditiveSampler(
                clip,
                binding,
                rig,
                settings,
                constant,
                constantTravelled,
                mode.needsBaseClip() ? baseClip : null,
                baseBinding,
                issue,
                constantCurveBase,
                scaledCurveIndex);
    }

    /** A base pose that holds still: the bind pose, or one frame, in the space the subtraction happens in. */
    private static LocalPose constantBase(
            Clip clip,
            ClipBinding binding,
            @Nullable Clip baseClip,
            @Nullable ClipBinding baseBinding,
            Skeleton rig,
            AdditiveSettings settings,
            AdditiveBasePose mode,
            boolean travelInPose) {
        LocalPose constant = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(constant);
        if (mode.needsFrame()) {
            Clip from = mode.needsBaseClip() ? baseClip : clip;
            ClipBinding with = mode.needsBaseClip() ? baseBinding : binding;
            float at = frameTime(from, settings.baseFrame());
            from.sample(at, with, constant, new SampleCursors(from));
            withRootAsAuthored(from, with, constant, at, travelInPose);
        }
        if (settings.type().isMeshSpaceRotation()) {
            constant.toMeshRotation(rig);
        }
        return constant;
    }

    private static float sampleCurveOnce(Clip clip, int curveIndex, float time) {
        float[] scratch = new float[4];
        clip.curve(curveIndex).sample(time, -1, scratch);
        return scratch[0];
    }

    /**
     * Where a frame index lands in seconds. Unreal's {@code GetSequencePose} is
     * {@code playLength × clamp(frame / numSampledKeys)}; our clips have no single key count, so the
     * densest track's stands in for it — an imported clip is sampled uniformly, which is the
     * assumption Unreal's own number rests on too.
     *
     * <p>Dividing by the key count rather than by {@code count - 1} is Unreal's definition, kept on
     * purpose: frame {@code n - 1} of {@code n} keys lands a little short of the end, and changing that
     * would move every existing author's base frame.
     */
    static float frameTime(Clip clip, int frame) {
        int keys = 0;
        for (int i = 0; i < clip.trackCount(); i++) {
            keys = Math.max(keys, clip.track(i).keyCount());
        }
        if (keys <= 0) {
            return 0f;
        }
        float fraction = Math.min(1f, Math.max(0f, (float) frame / keys));
        return clip.duration() * fraction;
    }

    /** Whether the deltas this produces are mesh-space rotations, i.e. how they must be applied. */
    public boolean meshSpaceRotation() {
        return settings.type().isMeshSpaceRotation();
    }

    /** The base whose travel comes off this clip's root motion, or null — see {@link AdditiveRootMotion}. */
    @Nullable
    public RootMotionTrack movingBaseMotion() {
        return AdditiveRootMotion.movingBase(clip, baseClip);
    }

    /** What went wrong at bind time, or {@code ""} — reported once by the binding's owner. */
    public String issue() {
        return issue;
    }

    /** {@link #sample(float, LocalPose, SampleCursors, boolean)} with the travel taken out of the delta. */
    public void sample(float time, LocalPose dest, SampleCursors cursors) {
        sample(time, dest, cursors, false);
    }

    /**
     * Fills {@code dest} with the clip's delta at {@code time}. For a mesh-space rotation additive
     * the rotations come out in mesh space, which is the space {@code LocalPose.toMeshRotation} puts
     * a base pose in before accumulating.
     *
     * @param travelInPose whether the root's travel stays in the delta — the ordinary clip's rule: true unless the
     *                     player takes it out (its mode extracts and the clip enables root motion). Then both sides
     *                     of the subtraction have the root where the clip as authored has it, travel included, and
     *                     the delta moves the base's root by the difference.
     * @implNote Unreal bakes an additive from its source with the root as authored on both sides, and resets the
     *     delta's root only when it extracts root motion from the sequence ({@code bExtractRootMotion &&
     *     bEnableRootMotion}) or for {@code bForceRootLock} ({@code AnimSequence.cpp:1862},
     *     {@code AnimationDecompression.cpp:274}, {@code bTreatAnimAsAdditive}). Taken out, ours keeps the height and
     *     heading as authored rather than resetting the whole root: what it has always done.
     */
    public void sample(float time, LocalPose dest, SampleCursors cursors, boolean travelInPose) {
        rig.copyBindPoseTo(dest);
        clip.sample(time, binding, dest, cursors);
        withRootAsAuthored(clip, binding, dest, clip.normalizeTime(time), travelInPose);
        if (settings.type().isMeshSpaceRotation()) {
            dest.toMeshRotation(rig);
        }
        dest.convertToAdditive(baseAt(time, cursors, travelInPose));
    }

    /**
     * One of the clip's named curves as a delta: its value minus the base pose's value for the
     * same name. A name the base does not carry subtracts nothing, which is also what a base of
     * the rig's bind pose does — a rig has no curves.
     */
    public float curveDelta(int curveIndex, float time, SampleCursors cursors) {
        float own = cursors.sampleCurve(clip, curveIndex, clip.normalizeTime(time));
        int inBase = scaledCurveIndex[curveIndex];
        if (inBase < 0) {
            return own;
        }
        if (!settings.basePose().variesOverTime()) {
            return own - constantCurveBase[curveIndex];
        }
        float fraction =
                clip.duration() > 0f ? Math.min(1f, Math.max(0f, clip.normalizeTime(time) / clip.duration())) : 0f;
        return own
                - cursors.additiveBaseCursors(baseClip).sampleCurve(baseClip, inBase, baseClip.duration() * fraction);
    }

    private LocalPose baseAt(float time, SampleCursors cursors, boolean travelInPose) {
        if (constantBase != null) {
            return travelInPose ? constantBaseTravelled : constantBase;
        }
        // ANIM_SCALED: the base clip at the same normalized time (UAnimSequence::GetAdditiveBasePose)
        LocalPose base = cursors.additiveBase(rig.jointCount());
        rig.copyBindPoseTo(base);
        float fraction =
                clip.duration() > 0f ? Math.min(1f, Math.max(0f, clip.normalizeTime(time) / clip.duration())) : 0f;
        baseClip.sample(baseClip.duration() * fraction, baseBinding, base, cursors.additiveBaseCursors(baseClip));
        withRootAsAuthored(baseClip, baseBinding, base, baseClip.duration() * fraction, travelInPose);
        if (settings.type().isMeshSpaceRotation()) {
            base.toMeshRotation(rig);
        }
        return base;
    }

    /**
     * The root's height and heading as authored, on both sides of the subtraction: the import pins
     * the root at its first key's, so a hit reaction's dip of the hips — or their twist — would
     * otherwise come out of the delta as nothing at all. The travel too when it stays in the delta
     * ({@code travelInPose}); taken out, it stays lifted, as an ordinary clip's taken travel leaves its pose.
     */
    private static void withRootAsAuthored(
            Clip from, @Nullable ClipBinding with, LocalPose pose, float time, boolean travelInPose) {
        if (with != null && from.rootMotion() != null && from.forceRootLock()) {
            // a locked clip's root is its first frame's on that side of the subtraction
            with.lockRoot(pose, from.rootMotion());
        } else if (with != null && from.rootMotion() != null) {
            if (travelInPose) {
                with.addRootTravel(pose, from.rootMotion(), time);
            }
            with.addRootRise(pose, from.rootMotion().riseAt(time));
            with.addRootTurn(pose, from.rootMotion().turnAt(time));
        }
    }
}
