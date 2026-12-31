package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.notify.*;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a single animation clip — the Unity legacy Animation component analog, and what a freshly imported model gets
 * so that "import a model, see it move" works before anyone authors a graph.
 *
 * <p>Like {@link AnimationBlueprintComponent} it is an {@link IPoseSource}: it samples the clip's tracks into a
 * {@link LocalPose} indexed by the skeleton and hands out the resulting {@link ModelPose}, so a renderer need not care
 * which of the two drives it.
 *
 * <p>Tracks bind to joints by name (Unity generic late binding); a track naming a joint this skeleton does not have is
 * skipped rather than failing the clip.
 */
public class AnimationComponent extends PoseSourceComponent {

    @Configurable(name = "es.animation.clip")
    @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef clip = AssetRef.EMPTY;

    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;
    /**
     * How fast the clip plays — 1 as authored, 2 twice as fast.
     *
     * @implNote Unreal's {@code Get/SetPlayRate} on a skeletal mesh.
     */
    @Configurable(name = "speed")
    @ScriptProperty(
            getter = "playRate",
            setter = "setPlayRate",
            category = "es_animation_playback",
            keywords = "play rate")
    private float speed = 1f;

    // playback state (runtime-only, not serialized)
    /**
     * Plays on its own, Unity's {@code Animation.playAutomatically} default. In the editor the transport and
     * {@code ESPlayback} still gate it; in the world there is no transport, so a clip that waited to be started would
     * leave every imported prefab standing in bind pose.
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
    /** Track/retarget binding for the resolved clip on the resolved skeleton. */
    @Nullable
    private ClipBinding clipBinding;

    @Nullable
    private SampleCursors sampleCursors;
    /** Where the clip's lifted root is on this skeleton, to put its height back — see {@link #applyPose}. */
    @Nullable
    private ClipBinding rootBinding;

    private final AssetRetry retry = new AssetRetry();
    /** Calls left until the clip is looked at again for a save, as {@link AnimationBlueprintComponent} looks at its own. */
    private int clipCheckCooldown = 60;

    /** Editor-only; see {@link #setLiveClip}. Never serialized — a document is not an asset. */
    @Nullable
    private Supplier<Clip> liveClip;

    @Nullable
    private Clip liveClipInstance;
    /** False until the current live supplier has been bound once, so a null clip still rebinds. */
    private boolean liveBound;

    /** See {@link #setNotifyListener}. */
    @Nullable
    private Consumer<NotifyFire> notifyListener;
    /** What this clip crossed since the last dispatch, and which of its windows are open. */
    private final NotifyQueue notifyQueue = new NotifyQueue();
    /**
     * Delivers what the queue holds. No named target: there is no Event Graph here, so a named notify reaches only the
     * listener — the clip editor's highlight.
     */
    private final NotifyDispatcher notifyDispatcher = new NotifyDispatcher(new NotifyEnvironment());
    /**
     * Whether the next {@link #advance} should treat the playhead as having just arrived. Notify collection covers the
     * half-open window {@code (prev, cur]}, so a notify exactly at the start time would never be inside one; a
     * {@code placed} crossing takes the points sitting there too, as {@code SequencePlayerNode}'s {@code justReset}
     * does — what makes a footstep at t=0 fire when you press play.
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

    // ---- playback API: the preview transport, and scripts (Unreal's single-node animation functions) ----
    //
    // Acts on the copy it is called on: the playhead is not replicated, as Unreal's single-node instance's is not.

    /**
     * Plays the clip from where it is; whether it loops is the clip's.
     *
     * @implNote Unreal's {@code Play} on a skeletal mesh.
     */
    @ScriptCallable(category = "es_animation_playback")
    public void play() {
        resolve();
        playing = true;
    }

    /**
     * Holds the clip where it is. Stop rewinds it as well.
     *
     * @implNote Unreal's {@code Stop} on a skeletal mesh does this; ours rewinds too.
     */
    @ScriptCallable(category = "es_animation_playback")
    public void pause() {
        playing = false;
    }

    /**
     * Stops the clip and rewinds it to the start, cutting every open notify state short.
     *
     * @implNote Unreal's {@code Stop} leaves the position where it was — that is Pause here.
     */
    @ScriptCallable(category = "es_animation_playback")
    public void stop() {
        playing = false;
        setTime(0);
        endNotifyStates(); // a rewind cuts every open window short; nothing will tick it again
    }

    /**
     * Whether the clip is advancing.
     *
     * @implNote Unreal's {@code IsPlaying} on a skeletal mesh.
     */
    @ScriptCallable(category = "es_animation_playback", pure = true)
    public boolean isPlaying() {
        return playing;
    }

    /**
     * Where the playhead is, in seconds.
     *
     * @implNote Unreal's {@code GetPosition} on a skeletal mesh.
     */
    @ScriptCallable(name = "getPosition", category = "es_animation_playback", pure = true)
    public float getTime() {
        return time;
    }

    /**
     * Jumps the playhead, in seconds, and poses the body there at once, playing or not.
     *
     * <p>With Fire Notifies the notifies it jumps over fire at once — going forward only: a jump back fires none.
     *
     * @param inPos        where to, in seconds; below zero is the start
     * @param fireNotifies whether the notifies between here and there fire
     * @implNote Unreal's {@code SetPosition} on a skeletal mesh, which fires the notifies it jumps over too, but on a
     *     jump back plays the stretch backwards.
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
     * An asset cannot change between two scrubs, so {@link #applyPose} does not resolve; a document can, on every
     * keystroke. Only a live clip pays for that here: when nothing was edited the supplier hands back the same instance
     * and {@link #resolve} returns on an identity compare.
     */
    private void resolveIfLive() {
        if (liveClip != null) {
            resolve();
        }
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
        InspectorRefresh.request(); // clip-dependent rows follow the new reference
    }

    /**
     * Puts a clip on, stopped at its start, at a speed of 1 — the same clip again as well: that is how one is started
     * over.
     *
     * @param newAnimToPlay the clip; none takes it off
     * @implNote Unreal's {@code SetAnimation} on a skeletal mesh, which resets the time and the play rate and stops
     *     playing.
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
     * Puts a clip on and plays it from its start: Set Animation, then Play; the same clip again starts it over. Whether
     * it loops is the clip's own setting.
     *
     * @param newAnimToPlay the clip
     * @implNote Unreal's {@code PlayAnimation} on a skeletal mesh, which takes a Looping pin instead.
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

    @Override
    public String skeletonRef() {
        return skeleton.ref();
    }

    // ---- what the debugger reads (doc 51) ----
    //
    // All passive: clip() resolves, and a failed resolve counts against the retry's back-off, so a debugger asking
    // every frame would decide when a missing clip is looked for again.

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
        Clip clip = resolvedClip;
        ClipBinding binding = clipBinding;
        if (clip == null || binding == null) {
            return 0;
        }
        int bound = 0;
        for (int i = 0; i < clip.trackCount(); i++) {
            if (binding.jointOf(i) >= 0) {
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
    public boolean isNotifyStateOpen(NotifyEvent event) {
        return notifyDispatcher.isActive(event);
    }

    public void setSkeletonRef(String skeletonRef) {
        setSkeleton(AssetRef.of(skeletonRef));
    }

    /**
     * Annotated because {@link #resolve()} compares only the clip: a skeleton swapped without clearing the cache would
     * leave the clip bound to the previous rig's joints, which does not throw — it poses the character wrong.
     */
    @ConfigSetter(field = "skeleton")
    public void setSkeleton(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(this.skeleton)) {
            return;
        }
        this.skeleton = next;
        invalidate();
        // as the blueprint component's: a rig put together by hand finds its bones once it names its skeleton
        if (hasNoBones()) {
            rebindByName();
            bindBones();
        }
    }

    public void invalidate() {
        resolvedFor = null;
        liveBound = false;
    }

    /**
     * Editor-only: drives this component from a live, unsaved {@link Clip} instead of an asset reference — the
     * single-clip counterpart of {@code AnimationBlueprintComponent.setLiveIr}.
     *
     * <p>The supplier is asked on every resolve and its answer compared by identity, which is exact because
     * {@link Clip} is immutable: {@code ClipDocument} hands back the same instance until an edit makes a new one.
     *
     * <p>The skeleton still comes from {@link #setSkeletonRef}: a clip is skeleton-independent by design (doc 05 §1),
     * so which rig to pose is stated by the caller, never guessed.
     */
    public void setLiveClip(@Nullable Supplier<Clip> supplier) {
        this.liveClip = supplier;
        this.liveClipInstance = null;
        invalidate();
        // Eagerly, unlike everything else here: resolution is lazy because a consumer always asks (updateFrame calls
        // clip() every frame), but clearing a live clip has no consumer of its own — without this the component would
        // go on posing the document it was just detached from.
        resolve();
    }

    // ---- simulation ----

    /**
     * Advances the playhead (in {@link #evaluateFrame}) by the frame the display just spent, which the frame driver
     * measures once for everybody. Client only. A paused clip simply does not advance; nothing measures "since I last
     * ran", so no baseline has to be dropped after a pause.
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
        // a cloth goes on hanging from a clip that is stopped, or from no clip at all: it stops with the tree
        preparePostPose(tree != null && tree.isPlaying() ? deltaSeconds : 0f);
        if (tree == null || !tree.isPlaying() || !isPlaying()) {
            // not stepped, the pose is posed again only for the rig layers over it, whose keys go on changing
            reposePending |= hasRigLayers();
            return;
        }
        frameStep = deltaSeconds;
        frameDispatchPending = true;
        // a frame with no time in it (the game paused, the body held still by a paused sequence) steps nothing either
        reposePending |= deltaSeconds <= 0f && hasRigLayers();
    }

    /** Whether this frame poses the clip where it stands, for the rig layers laid on, over or taken off it. */
    private transient boolean reposePending;

    @Override
    protected void rigLayersChanged() {
        reposePending = true;
        if (clip.isEmpty() && liveClip == null) {
            // with no clip the rig is bound only while something is laid over it: looked at again on the next resolve
            resolvedFor = null;
        }
    }

    /**
     * Whether this component poses its skeleton with no clip: its rest pose, with the rig layers over it (a sequence's
     * stand-in for a body). With no clip and no layers it poses nothing and binds no bone, as it always has.
     */
    private boolean posesRestPose() {
        return clip.isEmpty() && liveClip == null && hasRigLayers();
    }

    /** How much {@link #evaluateFrame()} will advance by, decided on the render thread. */
    private transient float frameStep;
    /**
     * Whether this frame's {@link #updateFrame} ran. {@code afterFrame} is not gated on visibility the way
     * {@code updateFrame} is, so on a frame the component was skipped on (nothing drew the entity) {@code frameStep}
     * still holds the last value — and dispatching an empty queue would end every open state window for want of a
     * mention.
     */
    private transient boolean frameDispatchPending;

    /** A frame prepared before the switch-off must not be dispatched after a switch back on. */
    @Override
    public void onDisable() {
        frameDispatchPending = false;
        super.onDisable();
    }

    /**
     * Sampling and posing, on whatever thread the driver has spare — see {@link ESComponent#evaluateFrame()}.
     * Everything it reads is this component's own ({@code pose}, {@code trackCursors}, {@code scratch}) or immutable
     * and already resolved (the clip, the skeleton); resolution stays in {@link #updateFrame} because it goes to the
     * shared asset library.
     *
     * <p>No update-rate throttling, deliberately: a single clip is a track sample per joint, and throttling it would
     * buy a fraction of a percent at the cost of the second pose buffer and interpolation that make throttling look
     * right on a blueprint.
     */
    @Override
    public void evaluateFrame() {
        evaluatePose();
        // the pose final: what runs over it, on this worker (doc 72 §4.3)
        runPostPose();
    }

    private void evaluatePose() {
        if (frameStep <= 0f) {
            if (reposePending) {
                reposePending = false;
                applyPose();
            }
            return;
        }
        reposePending = false;
        // A plain clip player has no bone controllers, as in Unreal: a skeletal mesh playing one animation without an
        // Animation Blueprint has no AnimDynamics, IK or foot placement. A swinging tail needs a blueprint, where the
        // chain is a node with an Alpha — see AnimDynamicsNode.
        step(frameStep);
    }

    /**
     * The end of the frame: delivers what {@link #evaluateFrame} queued, on the render thread — see
     * {@link ESComponent#afterFrame}.
     */
    @Override
    public void afterFrame(float deltaSeconds) {
        endPostPoseFrame();
        if (frameDispatchPending) {
            frameDispatchPending = false;
            if (frameStep > 0f) {
                dispatchNotifies(frameStep);
            }
        }
    }

    /**
     * Advances the playhead by {@code seconds}, re-poses and delivers the notifies it crossed — both halves and the
     * frame's end in one call, for a caller holding this component directly.
     *
     * <p>Takes an amount of time, not a frame: where it comes from is the caller's business. A playhead following the
     * display takes the frame just spent; a server-authoritative montage would take a fixed 1/20, because a simulation
     * must be replayable.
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
        // On the queue, not the environment: the dedicated-server opt-out is applied at the moment of crossing
        // (NotifyQueue.add), the only reader of this flag. Set on the environment, it was never read, and a dedicated
        // server ran every notify that had opted out. AnimGraphInstance and AnimationBlueprintComponent bind the queue
        // too.
        notifyQueue.setDedicatedServer(
                level != null && level.getServer() != null && level.getServer().isDedicatedServer());
    }

    /** Answers a bone's world matrix off this player's last evaluated pose, for a notify that attaches to one. */
    private final transient PoseBoneLocator bones = new PoseBoneLocator(this);

    {
        // The bones are bound once, here: a final locator on a final dispatcher. Here rather than per dispatch because
        // whoever reads notifyEnvironment() before the first crossing (a preview installing its scene, a test) has to
        // see them too.
        notifyDispatcher.env().setBones(bones);
    }

    /** The dispatcher's environment — a preview installs its scene here. */
    public NotifyEnvironment notifyEnvironment() {
        return notifyDispatcher.env();
    }

    /**
     * Watches every notify delivery this clip makes as it plays — the clip editor's preview, and nothing in the world.
     *
     * <p>Only {@link #advance} (or the frame pass) delivers, never {@link #setTime}: scrubbing is looking, not playing
     * — dragging the playhead across a footstep should not stamp a footprint, and Unreal's scrub does not fire
     * notifies either.
     */
    public void setNotifyListener(@Nullable Consumer<NotifyFire> listener) {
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
        if (local == null || model == null || bones == null) {
            return;
        }
        if (clip == null) {
            // bound with no clip only while rigs are laid over it (posesRestPose): they are laid over the rest pose
            bones.copyBindPoseTo(local);
            model.computeFrom(bones, local);
            applyRigLayers(bones, local, model);
            physics().blend();
            poseVersion++;
            return;
        }
        float t = clip.normalizeTime(time);
        if (clipBinding != null && sampleCursors != null) {
            clip.sample(t, clipBinding, local, sampleCursors);
        }
        // The height and heading the import lifted go back on; the travel does not — this player never moves its
        // owner. Without them an imported model's own animation loses its jumps and walk bob and holds its first
        // frame's turn. A locked clip's root is instead held at the first frame (Clip.forceRootLock)
        ClipBinding root = rootBinding;
        if (root != null && clip.rootMotion() != null && clip.forceRootLock()) {
            root.lockRoot(local, clip.rootMotion());
        } else if (root != null && clip.rootMotion() != null) {
            root.addRootRise(local, clip.rootMotion().riseAt(t));
            root.addRootTurn(local, clip.rootMotion().turnAt(t));
        }
        model.computeFrom(bones, local);
        applyRigLayers(bones, local, model);
        physics().blend();
        poseVersion++;
    }

    /**
     * The clip's pose at {@code seconds} as {@link #applyPose} poses it then, into {@code local}: its keys, and the
     * height and heading the import lifted (or the root held where a locked clip holds it). Not its rig layers nor its
     * physics, and nothing of this component is touched: for an editor asking about a moment that has passed (an
     * effect replayed from when it fired).
     *
     * @param local as many joints as {@link #poseSkeleton()} has
     * @return false while no clip is bound, or {@code local} is the wrong size
     */
    public boolean samplePoseAt(float seconds, LocalPose local) {
        Clip clip = resolvedClip;
        Skeleton bones = resolvedSkeleton;
        ClipBinding binding = clipBinding;
        if (clip == null || bones == null || binding == null || local.size() != bones.jointCount()) {
            return false;
        }
        bones.copyBindPoseTo(local);
        float t = clip.normalizeTime(seconds);
        // cursors of its own: the live ones are mid-walk from the playhead
        clip.sample(t, binding, local, new SampleCursors(clip));
        ClipBinding root = rootBinding;
        if (root != null && clip.rootMotion() != null && clip.forceRootLock()) {
            root.lockRoot(local, clip.rootMotion());
        } else if (root != null && clip.rootMotion() != null) {
            root.addRootRise(local, clip.rootMotion().riseAt(t));
            root.addRootTurn(local, clip.rootMotion().turnAt(t));
        }
        return true;
    }

    @Nullable
    @Override
    public LocalPose animationPose() {
        return layeredOr(pose);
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
            // Bound only once it actually bound: a live clip installed before the component is in a tree resolves no
            // skeleton, and latching "done" on that would make every later resolve return on the identity compare — a
            // preview silently never wired.
            liveBound = resolvedSkeleton != null || current == null;
            return;
        }
        boolean same = clip.ref().equals(resolvedFor);
        if (same && resolvedClip != null && resolvedSkeleton != null) {
            if (--clipCheckCooldown <= 0) {
                clipCheckCooldown = 60;
                Clip saved = SavedClips.savedSince(assets(), clip.ref(), resolvedClip);
                if (saved != null) {
                    // played on from where it is; an import writes the skeleton anew with its clips
                    Skeleton bones = assets().get(ESAssetKinds.SKELETON, skeleton.ref());
                    rebind(saved, bones == null ? resolvedSkeleton : bones);
                }
            }
            return;
        }
        if (same && clip.isEmpty() && (pose != null || !posesRestPose())) {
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
     * Points this component at a clip/skeleton pair: rebuilds the pose buffers, the bone links and the track→joint map,
     * then poses once. Shared by the asset path and the live-document path so the two cannot drift — the track map is
     * derived from the clip's track order, and a live clip's track set changes the moment the author keys a joint that
     * had no channel.
     */
    private void rebind(@Nullable Clip nextClip, @Nullable Skeleton nextSkeleton) {
        Skeleton previous = resolvedSkeleton;
        resolvedClip = nextClip;
        resolvedSkeleton = nextSkeleton;
        if (nextSkeleton == null || (nextClip == null && !posesRestPose())) {
            releaseBones();
            pose = null;
            modelPose = null;
            clipBinding = null;
            sampleCursors = null;
            rootBinding = null;
            return;
        }
        // The buffers and the bone links belong to the skeleton, and a live clip re-resolves on every edit —
        // reallocating them would re-resolve every bone reference in the tree each frame of a keyframe drag.
        if (nextSkeleton != previous || pose == null || modelPose == null) {
            pose = new LocalPose(nextSkeleton.jointCount());
            modelPose = new ModelPose(nextSkeleton.jointCount());
            bindBones();
        }
        // Refilled every time, not just on allocation: a clip only writes the channels it has (Clip.sample's
        // contract), so a joint whose channel was just deleted would otherwise stay frozen at its last value instead of
        // falling back to the bind pose.
        nextSkeleton.copyBindPoseTo(pose);
        if (nextClip == null) {
            clipBinding = null;
            sampleCursors = null;
            rootBinding = null;
            applyPose();
            return;
        }
        clipBinding = ClipBinding.bind(nextClip, nextSkeleton, ref -> assets().get(ESAssetKinds.SKELETON, ref));
        sampleCursors = new SampleCursors(nextClip);
        rootBinding = nextClip.rootMotion() == null ? null : clipBinding;
        applyPose();
    }

    // ---- inspector / serialization ----

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        invalidate();
    }
}
