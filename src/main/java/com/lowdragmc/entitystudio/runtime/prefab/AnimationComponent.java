package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a single animation clip — the Unity legacy Animation component analog, and what a freshly
 * imported model gets so that "import a model, see it move" works before anyone authors a graph.
 *
 * <p>Like {@link AnimationBlueprintComponent} it is a {@link IPoseSource}: it samples the clip's
 * tracks into a {@link LocalPose} indexed by the skeleton, and hands out the resulting
 * {@link ModelPose} — the same thing a blueprint produces, which is what lets a renderer not care
 * which of the two is driving it.
 *
 * <p>Tracks bind to joints BY NAME (Unity generic late binding); a track naming a joint this
 * skeleton does not have is skipped rather than failing the clip.
 */
public class AnimationComponent extends PoseSourceComponent implements ITransportTarget {

    @Configurable(name = "entitystudio.animation.clip")
    @ESAssetRef(InspectorFields.AssetKind.CLIP)
    private AssetRef clip = AssetRef.EMPTY;
    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(InspectorFields.AssetKind.SKELETON)
    private AssetRef skeleton = AssetRef.EMPTY;
    @Configurable(name = "speed")
    private float speed = 1f;

    // playback state (runtime-only, not serialized)
    /**
     * Plays on its own, Unity's {@code Animation.playAutomatically} default.
     *
     * <p>In the editor the transport and {@code ESPlayback} still gate it. In the world there is no
     * transport to press play on, so a clip that waited to be started would leave every imported
     * prefab standing in bind pose.
     */
    private boolean playing = true;
    private float time;

    @Nullable
    private Clip resolvedClip;
    @Nullable
    private Skeleton resolvedSkeleton;
    @Nullable
    private LocalPose pose;
    @Nullable
    private ModelPose modelPose;
    private int poseVersion;
    @Nullable
    private String resolvedFor;
    /** Track index -> skeleton joint index, -1 for a track this skeleton has no joint for. */
    private int[] trackJoints = new int[0];
    private int[] trackCursors = new int[0];
    private final float[] scratch = new float[4];
    private final AssetRetry retry = new AssetRetry();

    @Override
    public String type() {
        return "animation";
    }

    // ---- IPoseSource ----

    @Nullable
    @Override
    public Skeleton poseSkeleton() {
        return resolvedSkeleton;
    }

    @Nullable
    @Override
    public ModelPose modelPose() {
        return modelPose;
    }

    @Override
    public int poseVersion() {
        return poseVersion;
    }

    // ---- playback API (used by the preview transport) ----

    public void play() {
        resolve();
        playing = true;
    }

    public void pause() {
        playing = false;
    }

    public void stop() {
        playing = false;
        setTime(0);
    }

    public boolean isPlaying() {
        return playing;
    }

    public float getTime() {
        return time;
    }

    /** Scrub: jumps to a time and applies the pose immediately (works while paused). */
    public void setTime(float newTime) {
        time = Math.max(0, newTime);
        applyPose();
    }

    public float clipDuration() {
        return resolvedClip != null ? resolvedClip.duration() : 0;
    }

    // ---- ITransportTarget

    @Override
    public boolean isScrubbable() {
        return true;
    }

    @Override
    public float duration() {
        return clipDuration();
    }

    @Override
    public float time() {
        return getTime();
    }

    @Override
    public void seek(float time) {
        setTime(time);
    }

    @Override
    public String displayLabel() {
        Clip resolved = clip();
        return resolved != null ? resolved.name() : clipName();
    }

    @Nullable
    public Clip clip() {
        resolve();
        return resolvedClip;
    }

    public String clipName() {
        return clip.ref();
    }

    public void setClipName(String clipName) {
        setClip(AssetRef.of(clipName));
    }

    @ConfigSetter(field = "clip")
    public void setClip(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(this.clip)) {
            return;
        }
        this.clip = next;
        invalidate();
        InspectorRefresh.request();   // clip-dependent rows follow the new reference
    }

    public String skeletonRef() {
        return skeleton.ref();
    }

    public void setSkeletonRef(String skeletonRef) {
        setSkeleton(AssetRef.of(skeletonRef));
    }

    /**
     * Annotated because {@link #resolve()} compares only the clip: a skeleton swapped without
     * clearing the cache would leave the clip bound to the joints of the previous rig, which does
     * not throw — it poses the character wrong.
     */
    @ConfigSetter(field = "skeleton")
    public void setSkeleton(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(this.skeleton)) {
            return;
        }
        this.skeleton = next;
        invalidate();
    }

    public void invalidate() {
        resolvedFor = null;
    }

    // ---- simulation ----

    /**
     * Advances the playhead by the frame the display just spent. <b>Client only.</b>
     *
     * <p>This used to be {@code ClipAnimator}: a client-side singleton registered against this type,
     * keeping a weakly-keyed table of {@code System.nanoTime()} baselines so it could work out how
     * much time each component had missed. None of that was about clips — it was one object
     * measuring a frame, once per component, because there was nowhere else to measure it. The frame
     * driver measures it once for the whole frame now, so what is left is what was always this
     * component's: is it playing, and advance it.
     *
     * <p>⚠️ <b>A paused clip simply does not advance</b>, which is why no baseline has to be dropped
     * on the way out of a pause. The old shape measured "since I last ran", so a ten-second pause
     * arrived as ten seconds and had to be thrown away by hand.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        frameStep = 0f;
        clip();   // lazy resolution; every consumer goes through this
        var owner = owner();
        if (owner == null) {
            return;
        }
        var tree = owner.tree();
        if (!isPlaying() || tree == null || !tree.isPlaying()) {
            return;
        }
        frameStep = deltaSeconds;
    }

    /** How much {@link #evaluateFrame()} will advance by, decided on the render thread. */
    private transient float frameStep;

    /**
     * Sampling and posing, on whatever thread the driver has spare — see
     * {@link ESComponent#evaluateFrame()}.
     *
     * <p>Everything it reads is either this component's own ({@code pose}, {@code trackCursors},
     * {@code scratch}) or immutable and already resolved (the clip, the skeleton). Resolution itself
     * stays in {@link #updateFrame} because it goes to the shared asset library.
     *
     * <p><b>No update-rate throttling here, deliberately.</b> A single clip is a track sample per
     * joint; the graph this sits beside is a tree walk, a blend stack and an Event Graph. Throttling
     * this would buy a fraction of a percent and cost the same second pose buffer and interpolation
     * that make throttling look right on the expensive one.
     */
    @Override
    public void evaluateFrame() {
        if (frameStep > 0f) {
            advance(frameStep);
        }
    }

    /**
     * Advances the playhead by {@code seconds} and re-poses.
     *
     * <p><b>Takes an amount of time, not a frame.</b> Where the number comes from is the caller's
     * problem, and the callers disagree about it on purpose: {@link #updateFrame} passes the frame the
     * display just spent, because a playhead should follow the display, and a server-authoritative
     * montage would pass a fixed 1/20 because a simulation must be replayable. Keeping the two apart
     * is why this is separate from the hook that calls it.
     *
     * <p>Resolution is not done here — {@link #clip()} is lazy and every caller goes through it.
     */
    public void advance(float seconds) {
        if (!playing || seconds <= 0f) {
            return;
        }
        time += seconds * speed;
        Clip resolved = resolvedClip;
        if (resolved != null && !resolved.loop() && time >= resolved.duration()) {
            time = resolved.duration();
            playing = false;
        }
        applyPose();
    }

    /** Samples every track at the current time into the pose, then re-derives the model pose. */
    public void applyPose() {
        Clip clip = resolvedClip;
        LocalPose local = pose;
        ModelPose model = modelPose;
        Skeleton bones = resolvedSkeleton;
        if (clip == null || local == null || model == null || bones == null) {
            return;
        }
        float t = clip.normalizeTime(time);
        for (int i = 0; i < clip.trackCount() && i < trackJoints.length; i++) {
            int joint = trackJoints[i];
            if (joint < 0) {
                continue;
            }
            Track track = clip.track(i);
            trackCursors[i] = track.sample(t, trackCursors[i], scratch);
            switch (track.path()) {
                case TRANSLATION -> local.setTranslation(joint, scratch[0], scratch[1], scratch[2]);
                case ROTATION -> local.setRotation(joint, scratch[0], scratch[1], scratch[2], scratch[3]);
                case SCALE -> local.setScale(joint, scratch[0], scratch[1], scratch[2]);
            }
        }
        model.computeFrom(bones, local);
        poseVersion++;
    }

    // ---- binding ----

    private void resolve() {
        boolean same = clip.ref().equals(resolvedFor);
        if (same && ((resolvedClip != null && resolvedSkeleton != null) || clip.isEmpty())) {
            return;
        }
        if (same && retry.waiting()) {
            return;
        }
        resolvedFor = clip.ref();
        resolvedClip = assets().clip(clip.ref());
        resolvedSkeleton = assets().skeleton(skeleton.ref());   // stated, never guessed
        if (resolvedClip == null || resolvedSkeleton == null) {
            retry.failed();
            releaseBones();
            pose = null;
            modelPose = null;
            trackJoints = new int[0];
            trackCursors = new int[0];
            return;
        }
        retry.resolved();
        pose = new LocalPose(resolvedSkeleton.jointCount());
        resolvedSkeleton.copyBindPoseTo(pose);
        modelPose = new ModelPose(resolvedSkeleton.jointCount());
        modelPose.computeFrom(resolvedSkeleton, pose);
        poseVersion++;
        bindBones();
        trackJoints = new int[resolvedClip.trackCount()];
        trackCursors = new int[resolvedClip.trackCount()];
        for (int i = 0; i < trackJoints.length; i++) {
            trackJoints[i] = resolvedSkeleton.indexOf(resolvedClip.track(i).jointName());
        }
        applyPose();
    }


    // ---- inspector / serialization ----

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        invalidate();
    }
}
