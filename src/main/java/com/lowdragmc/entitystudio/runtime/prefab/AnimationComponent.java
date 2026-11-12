package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.function.Supplier;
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
public class AnimationComponent extends PoseSourceComponent {

    @Configurable(name = "entitystudio.animation.clip")
    @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef clip = AssetRef.EMPTY;

    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;
    /** How fast the clip plays — 1 as authored, 2 twice as fast; Unreal's {@code Get/SetPlayRate} on a skeletal mesh. */
    @Configurable(name = "speed")
    @ScriptProperty(
            getter = "playRate",
            setter = "setPlayRate",
            category = "es_animation_playback",
            keywords = "play rate")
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
    /** Where the clip's lifted root is on this skeleton, to put its height back — see {@link #applyPose}. */
    @Nullable
    private ClipBinding rootBinding;

    private final float[] scratch = new float[4];
    private final AssetRetry retry = new AssetRetry();

    /** Editor-only; see {@link #setLiveClip}. Never serialized — a document is not an asset. */
    @Nullable
    private Supplier<Clip> liveClip;

    @Nullable
    private Clip liveClipInstance;
    /** False until the current live supplier has been bound once, so a null clip still rebinds. */
    private boolean liveBound;

    /** See {@link #setNotifyListener}. */
    @Nullable
    private java.util.function.Consumer<com.lowdragmc.entitystudio.core.notify.NotifyFire> notifyListener;
    /** What this clip crossed since the last dispatch, and which of its windows are open. */
    private final com.lowdragmc.entitystudio.core.notify.NotifyQueue notifyQueue =
            new com.lowdragmc.entitystudio.core.notify.NotifyQueue();
    /**
     * Delivers what the queue holds. No named target: there is no Event Graph here, so a named
     * notify reaches only the listener — the clip editor's highlight.
     */
    private final com.lowdragmc.entitystudio.core.notify.NotifyDispatcher notifyDispatcher =
            new com.lowdragmc.entitystudio.core.notify.NotifyDispatcher(
                    new com.lowdragmc.entitystudio.core.notify.NotifyEnvironment());
    /**
     * Whether the next {@link #advance} should treat the playhead as having just arrived.
     *
     * <p>{@code collectNotifies} covers the half-open window {@code (prev, cur]}, so a notify sitting
     * exactly at the time playback started would never be inside one. Its {@code placed} crossing
     * takes the points sitting there too — what {@code SequencePlayerNode} does as well
     * ({@code justReset}), and what makes a footstep at t=0 fire when you press play.
     */
    private boolean playheadJustSet = true;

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

    // ---- playback API (used by the preview transport, and by scripts as Unreal's single-node animation functions)
    // ----
    //
    // ⚠️ On the copy it is called on: the playhead is not replicated, as Unreal's single-node instance's is not.

    /** Plays the clip from where it is — Unreal's {@code Play} on a skeletal mesh; whether it loops is the clip's. */
    @ScriptCallable(category = "es_animation_playback")
    public void play() {
        resolve();
        playing = true;
    }

    /** Holds the clip where it is. Unreal's {@code Stop} on a skeletal mesh does this; ours rewinds too. */
    @ScriptCallable(category = "es_animation_playback")
    public void pause() {
        playing = false;
    }

    /**
     * Stops the clip and rewinds it to the start, cutting every open notify state short.
     *
     * <p>⚠️ Unreal's {@code Stop} leaves the position where it was — that is Pause here.
     */
    @ScriptCallable(category = "es_animation_playback")
    public void stop() {
        playing = false;
        setTime(0);
        endNotifyStates(); // a rewind cuts every open window short; nothing will tick it again
    }

    /** Whether the clip is advancing — Unreal's {@code IsPlaying} on a skeletal mesh. */
    @ScriptCallable(category = "es_animation_playback", pure = true)
    public boolean isPlaying() {
        return playing;
    }

    /** Where the playhead is, in seconds — Unreal's {@code GetPosition} on a skeletal mesh. */
    @ScriptCallable(name = "getPosition", category = "es_animation_playback", pure = true)
    public float getTime() {
        return time;
    }

    /**
     * Jumps the playhead, in seconds, and poses the body there at once, playing or not — Unreal's {@code SetPosition}
     * on a skeletal mesh ({@code AnimSingleNodeInstance.cpp:396}).
     *
     * <p>⚠️ With Fire Notifies the notifies it jumps over fire now, as Unreal's do — going forward only: a jump back
     * fires none, where Unreal's plays the stretch backwards.
     *
     * @param inPos        where to, in seconds; below zero is the start
     * @param fireNotifies whether the notifies between here and there fire
     */
    @ScriptCallable(category = "es_animation_playback")
    public void setPosition(float inPos, @ScriptPin(defaultValue = "true") boolean fireNotifies) {
        float previous = time;
        setTime(inPos);
        Clip resolved = resolvedClip;
        if (fireNotifies && resolved != null && time > previous) {
            notifyQueue.collectFrom(resolved, previous, time, false, 1f, true, 0, false);
            // what sits exactly at the new time has fired with the rest: the next update goes on from it, not onto it
            playheadJustSet = false;
            dispatchNotifies(time - previous);
        }
    }

    /** Scrub: jumps to a time and applies the pose immediately (works while paused). */
    public void setTime(float newTime) {
        resolveIfLive();
        time = Math.max(0, newTime);
        playheadJustSet = true;
        applyPose();
    }

    /**
     * An asset cannot change between two scrubs, so {@link #applyPose} deliberately does not
     * resolve. A <b>document</b> can, and does — on every keystroke. This is the one place that
     * difference has to be paid for, and only by whoever installed a live clip: when nothing was
     * edited the supplier hands back the same instance and {@link #resolve} returns on an identity
     * compare.
     */
    private void resolveIfLive() {
        if (liveClip != null) {
            resolve();
        }
    }

    // ⚠️ The transport interface these five methods implemented is gone with the prefab editor's
    // Preview bar — see AnimationBlueprintComponent for why. play/pause/setTime/getTime below are
    // the real API and are what a preview viewport drives.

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
        InspectorRefresh.request(); // clip-dependent rows follow the new reference
    }

    /**
     * Puts a clip on, stopped at its start, at a speed of 1 — Unreal's {@code SetAnimation} on a skeletal mesh, which
     * resets the time and the play rate and stops playing ({@code SkeletalMeshComponent.cpp:4291-4304},
     * {@code AnimSingleNodeInstanceProxy.cpp:213-217}) — the same clip again as well: that is how one is started over.
     *
     * @param newAnimToPlay the clip; none takes it off
     */
    @ScriptCallable(category = "es_animation_playback")
    public void setAnimation(@ScriptPin(kind = "asset:" + ESAssetKinds.CLIP_ID) String newAnimToPlay) {
        setClipName(newAnimToPlay == null ? "" : newAnimToPlay);
        // the new clip resolved before the pose is put at its start: Apply Pose samples what is resolved
        resolve();
        endNotifyStates(); // the clip it was in is left: its open windows close, as a rewind closes them
        speed = 1f;
        playing = false;
        setTime(0);
    }

    /**
     * Puts a clip on and plays it from its start — Unreal's {@code PlayAnimation} on a skeletal mesh: Set Animation,
     * then Play; the same clip again starts it over. Whether it loops is the clip's own setting, where Unreal's takes a
     * Looping pin.
     *
     * @param newAnimToPlay the clip
     */
    @ScriptCallable(category = "es_animation_playback")
    public void playAnimation(@ScriptPin(kind = "asset:" + ESAssetKinds.CLIP_ID) String newAnimToPlay) {
        setAnimation(newAnimToPlay);
        play();
    }

    /** How fast the clip plays — 1 as authored, 2 twice as fast; Unreal's {@code Get/SetPlayRate} on a skeletal mesh. */
    public float playRate() {
        return speed;
    }

    public void setPlayRate(float rate) {
        this.speed = rate;
    }

    public String skeletonRef() {
        return skeleton.ref();
    }

    // ---- what the debugger reads (doc 51) ----
    //
    // ⚠️ Passive, every one: clip() resolves, and a failed resolve counts against the retry's back-off — a
    // debugger asking every frame would be what decides when a missing clip is looked for again. Field reads and a
    // walk of the track map, only when something asks.

    /** The clip as last resolved, without resolving — null while it has not resolved. */
    @Nullable
    public Clip resolvedClip() {
        return resolvedClip;
    }

    /** Whether the current clip reference has been looked up at all — false is "not yet", not "missing". */
    public boolean resolveAttempted() {
        return clip.ref().equals(resolvedFor);
    }

    /** How many of the resolved clip's tracks found a joint of the skeleton by name; the others are skipped. */
    public int boundTrackCount() {
        int bound = 0;
        for (int joint : trackJoints) {
            if (joint >= 0) {
                bound++;
            }
        }
        return bound;
    }

    /** How many notify-state windows are open — between their begin and their end. */
    public int openNotifyStateCount() {
        return notifyDispatcher.activeCount();
    }

    /** Whether the window of one of the clip's state notifies is open. */
    public boolean isNotifyStateOpen(com.lowdragmc.entitystudio.core.notify.NotifyEvent event) {
        return notifyDispatcher.isActive(event);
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
        liveBound = false;
    }

    /**
     * Editor-only: drives this component from a live, unsaved {@link Clip} instead of an asset
     * reference — the single-clip counterpart of {@code AnimationBlueprintComponent.setLiveIr}.
     *
     * <p>A clip being edited has no path to resolve: it is a document, not a file. The supplier is
     * asked on every resolve and its answer compared <b>by identity</b>, which is exact rather than
     * approximate because {@link Clip} is immutable — {@code ClipDocument} hands back the same
     * instance until an edit produces a new one.
     *
     * <p>The skeleton still comes from {@link #setSkeletonRef}. A clip is skeleton-independent by
     * design (doc 05 §1), so which rig to pose is something the caller states and this component
     * never guesses.
     */
    public void setLiveClip(@Nullable Supplier<Clip> supplier) {
        this.liveClip = supplier;
        this.liveClipInstance = null;
        invalidate();
        // Eagerly, unlike everything else here: resolution is lazy because a consumer always asks
        // (updateFrame calls clip() every frame), but CLEARING a live clip has no consumer of its
        // own — without this the component would go on posing the document it was just detached
        // from until something unrelated happened to resolve it.
        resolve();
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
        clip(); // lazy resolution; every consumer goes through this
        var owner = owner();
        if (owner == null) {
            return;
        }
        var tree = owner.tree();
        if (tree == null || !tree.isPlaying()) {
            return;
        }
        if (!isPlaying()) {
            return;
        }
        frameStep = deltaSeconds;
        frameDispatchPending = true;
    }

    /** How much {@link #evaluateFrame()} will advance by, decided on the render thread. */
    private transient float frameStep;
    /**
     * Whether this frame's {@link #updateFrame} ran. ⚠️ {@code afterFrame} is not gated on the
     * frame's visibility the way {@code updateFrame} is, so on a frame the component was skipped
     * on (nothing drew the entity) {@code frameStep} still holds the last value — and dispatching
     * on an empty queue would end every open state window for want of a mention.
     */
    private transient boolean frameDispatchPending;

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
        if (frameStep <= 0f) {
            return;
        }
        // ⚠️ A plain clip player has no bone controllers, and that is Unreal's arrangement too: a
        // skeletal mesh playing one animation with no Animation Blueprint has no AnimDynamics, no IK
        // and no foot placement. A rig that needs a tail that swings needs a blueprint, where the
        // chain is a node with an Alpha like everything else — see AnimDynamicsNode.
        step(frameStep);
    }

    /**
     * The end of the frame: delivers what {@link #evaluateFrame} queued, on the render thread —
     * see {@link ESComponent#afterFrame}.
     */
    @Override
    public void afterFrame(float deltaSeconds) {
        if (frameDispatchPending) {
            frameDispatchPending = false;
            if (frameStep > 0f) {
                dispatchNotifies(frameStep);
            }
        }
    }

    /**
     * Advances the playhead by {@code seconds}, re-poses, <b>and delivers the notifies it crossed</b>
     * — both halves and the frame's end in one call, for a caller holding this component directly.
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
        step(seconds);
        dispatchNotifies(seconds);
    }

    /**
     * The worker-safe half of {@link #advance}: move the playhead, record what it crossed, pose.
     *
     * @return whether the pose was recomposed — false for a clip that is stopped or finished
     */
    private boolean step(float seconds) {
        if (!playing || seconds <= 0f) {
            return false;
        }
        resolveIfLive(); // editing while it plays has to show, see resolveIfLive
        boolean placed = playheadJustSet;
        playheadJustSet = false;
        float previous = time;
        time += seconds * speed;
        Clip resolved = resolvedClip;
        if (resolved != null && !resolved.loop() && time >= resolved.duration()) {
            time = resolved.duration();
            playing = false;
        }
        if (resolved != null) {
            // The clip's own rule, not a second copy of it: laps, the (prev, cur] window and the
            // saturating non-looping case are all decided in one place, which is the only way the
            // editor's preview and a graph in the world can agree about when a notify fires.
            notifyQueue.collectFrom(resolved, previous, time, resolved.loop(), 1f, true, 0, placed);
        }
        applyPose();
        return true;
    }

    /**
     * Delivers what {@link #step} queued — a handler runs, a listener sees it. Game thread. The
     * single-clip counterpart of {@code AnimGraphInstance.dispatchNotifies}; there is no Event Graph
     * here, so a named notify reaches only the listener.
     */
    private void dispatchNotifies(float seconds) {
        if (notifyQueue.isEmpty() && notifyDispatcher.activeCount() == 0) {
            return;
        }
        bindNotifyEnvironment();
        notifyDispatcher.dispatch(notifyQueue, seconds);
    }

    /** Ends every open window now, as cut short. */
    public void endNotifyStates() {
        if (notifyDispatcher.activeCount() != 0) {
            bindNotifyEnvironment();
            notifyDispatcher.endAll();
        }
    }

    /** What is true of this player at the moment it delivers: the host, and whether this is a preview. */
    private void bindNotifyEnvironment() {
        var tree = owner == null ? null : owner.tree();
        var level = tree == null ? null : tree.level();
        notifyDispatcher.setHost(owner);
        notifyDispatcher.env().setEditorPreview(liveClip != null || (tree != null && tree.isEditor()));
        // a preview, in no level, draws and plays here; any tree in a level is on the side its level is
        notifyDispatcher.env().setClientSide(level == null || level.isClientSide());
        // ⚠️ THE QUEUE, not the environment. The dedicated-server opt-out is applied at the moment
        // of crossing (NotifyQueue.add), which is the only place that reads this flag; the copy this
        // used to set on the environment was never read, so a dedicated server ran every notify that
        // had opted out of it. AnimGraphInstance and AnimationBlueprintComponent bind the queue too.
        notifyQueue.setDedicatedServer(
                level != null && level.getServer() != null && level.getServer().isDedicatedServer());
    }

    /** Answers a bone's world matrix off this player's last evaluated pose, for a notify that attaches to one. */
    private final transient PoseBoneLocator bones = new PoseBoneLocator(this);

    {
        // ⚠️ The ONE place the bones are bound: a final locator on a final dispatcher, so binding
        // them again per dispatch said nothing new. Here rather than there because whoever reads
        // notifyEnvironment() before the first crossing — a preview installing its scene, a test —
        // has to see them too.
        notifyDispatcher.env().setBones(bones);
    }

    /** The dispatcher's environment — a preview installs its scene here. */
    public com.lowdragmc.entitystudio.core.notify.NotifyEnvironment notifyEnvironment() {
        return notifyDispatcher.env();
    }

    /**
     * Watches every notify delivery this clip makes as it plays — the clip editor's preview, and
     * nothing in the world.
     *
     * <p><b>Only {@link #advance} (or the frame pass) delivers, never {@link #setTime}.</b> Scrubbing
     * is looking, not playing: dragging the playhead across a footstep in the timeline should not
     * stamp a footprint, and Unreal's scrub does not fire notifies either.
     */
    public void setNotifyListener(
            @Nullable java.util.function.Consumer<com.lowdragmc.entitystudio.core.notify.NotifyFire> listener) {
        if (notifyListener != null) {
            notifyDispatcher.removeListener(notifyListener);
        }
        this.notifyListener = listener;
        if (listener != null) {
            notifyDispatcher.addListener(listener);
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
        // ⚠️ The height and the heading the import lifted go back on; the travel stays where it is,
        // as it always has here — this player never moves its owner. Without them every imported
        // model's own animation lost its jumps and its walk's bob, and held its first frame's turn.
        // A locked clip's are not: its root is held at the first frame (Clip.forceRootLock)
        ClipBinding root = rootBinding;
        if (root != null && clip.rootMotion() != null && clip.forceRootLock()) {
            root.lockRoot(local, clip.rootMotion());
        } else if (root != null && clip.rootMotion() != null) {
            root.addRootRise(local, clip.rootMotion().riseAt(t));
            root.addRootTurn(local, clip.rootMotion().turnAt(t));
        }
        model.computeFrom(bones, local);
        physics().blend();
        poseVersion++;
    }

    @Nullable
    @Override
    public LocalPose animationPose() {
        return pose;
    }

    @Override
    protected void onPhysicsPose() {
        poseVersion++;
    }

    // ---- binding ----

    private void resolve() {
        Supplier<Clip> live = liveClip;
        if (live != null) {
            Clip current = live.get();
            if (liveBound && current == liveClipInstance) {
                return;
            }
            liveClipInstance = current;
            resolvedFor = clip.ref();
            rebind(current, assets().get(ESAssetKinds.SKELETON, skeleton.ref()));
            // Only count it as bound once it actually bound. A live clip installed before the
            // component is in a tree resolves no skeleton, and latching "done" on that first failed
            // attempt would make every later resolve return on the identity compare — a preview that
            // is silently never wired, which is the shape this file's own retry logic exists for.
            liveBound = resolvedSkeleton != null || current == null;
            return;
        }
        boolean same = clip.ref().equals(resolvedFor);
        if (same && ((resolvedClip != null && resolvedSkeleton != null) || clip.isEmpty())) {
            return;
        }
        if (same && retry.waiting()) {
            return;
        }
        resolvedFor = clip.ref();
        Clip found = assets().get(ESAssetKinds.CLIP, clip.ref());
        Skeleton bones = assets().get(ESAssetKinds.SKELETON, skeleton.ref()); // stated, never guessed
        if (found == null || bones == null) {
            retry.failed();
        } else {
            retry.resolved();
        }
        rebind(found, bones);
    }

    /**
     * Points this component at a clip/skeleton pair: rebuilds the pose buffers, the bone links and
     * the track→joint map, then poses once.
     *
     * <p>Shared by the asset path and the live-document path so that the two cannot drift — the
     * track map in particular is derived from the clip's track order, and a live clip's track set
     * changes the moment the author keys a joint that had no channel.
     */
    private void rebind(@Nullable Clip nextClip, @Nullable Skeleton nextSkeleton) {
        Skeleton previous = resolvedSkeleton;
        resolvedClip = nextClip;
        resolvedSkeleton = nextSkeleton;
        if (nextClip == null || nextSkeleton == null) {
            releaseBones();
            pose = null;
            modelPose = null;
            trackJoints = new int[0];
            trackCursors = new int[0];
            rootBinding = null;
            return;
        }
        // The buffers and the bone links are properties of the SKELETON, and a live clip re-resolves
        // on every edit — reallocating them would re-resolve every bone reference in the tree once
        // per frame of a keyframe drag, for nothing.
        if (nextSkeleton != previous || pose == null || modelPose == null) {
            pose = new LocalPose(nextSkeleton.jointCount());
            modelPose = new ModelPose(nextSkeleton.jointCount());
            bindBones();
        }
        // Refilled every time, not just on allocation: a clip only writes the channels it HAS
        // (Clip.sample's contract), so a joint whose channel was just deleted would otherwise stay
        // frozen at that channel's last value instead of falling back to the bind pose.
        nextSkeleton.copyBindPoseTo(pose);
        trackJoints = new int[nextClip.trackCount()];
        trackCursors = new int[nextClip.trackCount()];
        for (int i = 0; i < trackJoints.length; i++) {
            trackJoints[i] = nextSkeleton.indexOf(nextClip.track(i).jointName());
        }
        rootBinding = nextClip.rootMotion() == null ? null : ClipBinding.bind(nextClip, nextSkeleton);
        applyPose();
    }

    // ---- inspector / serialization ----

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        invalidate();
    }
}
