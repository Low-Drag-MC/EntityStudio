package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.ITransportTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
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
    private long lastNanos;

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
        lastNanos = 0;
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

    // ---- frame update ----

    @Override
    public void updateFrame(float partialTicks) {
        resolve();
        if (playing && owner != null && owner.context().isPlaying()) {
            long now = System.nanoTime();
            if (lastNanos != 0) {
                float delta = Math.min((now - lastNanos) / 1_000_000_000f, 0.25f) * speed;
                time += delta;
                Clip clip = resolvedClip;
                if (clip != null && !clip.loop() && time >= clip.duration()) {
                    time = clip.duration();
                    playing = false;
                }
                applyPose();
            }
            lastNanos = now;
        }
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
        resolvedClip = PrefabAssets.clip(clip.ref());
        resolvedSkeleton = PrefabAssets.skeleton(skeleton.ref());   // stated, never guessed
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
