package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.notify.BranchingPointSink;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One playing montage — Unreal's {@code FAnimMontageInstance} and its {@code FMontageSubStepper},
 * ported from {@code AnimMontage.cpp} (doc 24 §4.9.2). Owned and driven by a {@link MontagePlayer};
 * everything that reaches outside — queued notifies, synchronous branching points, root motion,
 * the delegates — goes through the player.
 *
 * <p>Kept exactly: the sub-step loop of {@link #advance} (stop at the first branching point or the
 * section end, whichever is nearer; Unreal's iteration cap per advance, {@link #MAX_ITERATIONS},
 * with the time left carried over), the two auto blend-out triggers, re-reading the next section
 * after the events so a handler's {@code setNextSection} takes effect on the boundary it fired at,
 * the sticky {@link #isInterrupted() interrupted} flag that silences every notify afterwards, and
 * {@code stop} on an already stopping instance only ever shortening the blend.
 *
 * <p>Dropped: marker sync, the time-stretch curve, inertialization and the
 * {@code OnComputeDeltaFrameTime} hook — none of which the design calls for (doc 24 §9-10).
 */
public final class MontageInstance {

    /** {@code MaxIterations} in {@code Advance}: with the pre-increment test, nine sub-steps. */
    public static final int MAX_ITERATIONS = 10;
    /** {@code UE_KINDA_SMALL_NUMBER}. */
    public static final float KINDA_SMALL = 1e-4f;
    /** {@code UE_SMALL_NUMBER}: what "no time remaining" means. */
    public static final float SMALL = 1e-8f;
    /** {@code ZERO_ANIMWEIGHT_THRESH}. */
    public static final float ZERO_WEIGHT = 0.00001f;

    enum SubStepResult {
        MOVED,
        NOT_MOVED,
        INVALID_SECTION
    }

    private final MontagePlayer player;
    private final Montage montage;
    private final int instanceId;
    /** {@code [slot][segment]}; null where the clip could not be resolved. */
    private final Clip[][] clips;
    /**
     * Per segment, the clip its additive base pose is measured against — null unless the segment's
     * clip is additive against another clip ({@code ANIM_FRAME} / {@code ANIM_SCALED}, doc 30 §3.2).
     */
    private final Clip[][] baseClips;

    private final boolean hasRootMotion;
    /** The reference {@link #montage} was resolved from, or empty — see {@code MontagePlayer.play}. */
    private String assetRef = "";
    /**
     * The prediction key this play was made under, or 0 — GAS's {@code FPredictionKey.Current}
     * on {@code FGameplayAbilityRepAnimMontage} (doc 24 §4.5): a client that predicted a play
     * generates one and sends it with the request; the server's instance inherits it; when the
     * server's record comes back, the client recognises its own play by it rather than playing
     * it again.
     */
    private int predictionKey;
    /**
     * How this play's root motion moves the body — Unreal's per-play {@code MixMode} (an argument of
     * {@code UPlayMoverMontageCallbackProxy::PlayMoverMontage}), and whether the mode may still turn
     * it. Read by whoever makes the play's {@code MontageRootMotionMove}, at its start and at every
     * re-anchor.
     */
    private RootMotionMix rootMotionMix = RootMotionMix.DEFAULT;

    /** See {@link #isAside()}. */
    private boolean aside;

    private boolean playing;
    /**
     * Ours: held still by {@link #pause}, rather than parked at an end or stopped dead. Unreal's instance knows only
     * {@code bPlaying}; the record a copy follows needs the difference ({@code MontageReplication.Record#paused}).
     */
    private boolean paused;

    private float position;
    private float playRate = 1f;
    private final AlphaBlend blend = new AlphaBlend();
    private boolean interrupted;
    /** See {@link #isSectionPredicted()}. */
    private boolean sectionPredicted;
    /** Per section, the prediction key its link was last changed under ahead of the authority; 0 for none — see {@link #isLinkHeld}. */
    private final int[] heldLinks;
    /** The prediction key the rate was last changed under ahead of the authority; 0 for none — see {@link #isRateHeld}. */
    private int heldRate;
    /**
     * Per section, whether its link was changed ahead of the authority with no key to hold it under (a script on the
     * copy steering the body) — held until a record agrees, as {@link #sectionPredicted} is. See {@link #isLinkHeld}.
     */
    private final boolean[] predictedLinks;
    /** The rate's half of {@link #predictedLinks}. */
    private boolean ratePredicted;

    private float notifyWeight;
    private boolean enableAutoBlendOut = true;
    /**
     * The blend profile this blend is running under, or {@code ""} — the name of a per-bone table on
     * the skeleton the pose is evaluated against ({@code FAnimMontageInstance::ActiveBlendProfile}).
     *
     * <p>Whose profile it is depends on which blend is running: the montage's own blend in when it
     * was played, its blend out when it stopped itself — and the new montage's blend in when a montage
     * of the same group pushed this one out, because that is the blend being shared
     * ({@code Montage_Play} hands its blend-in settings to {@code StopAllMontagesByGroupName}).
     */
    private String activeBlendProfile = "";
    /**
     * The blend's linear alpha at the moment it was last aimed somewhere new — Unreal keeps this
     * outside its {@code FAlphaBlend} ({@code FAnimMontageInstance::BlendStartAlpha}) and so do we,
     * because only a Time Factor profile reads it: it is what stops a bone jumping when a blend
     * reverses mid-flight.
     */
    private float blendStartAlpha;

    private final int[] nextSections;
    private final int[] prevSections;
    private boolean terminated;
    /** See {@link #isSnapshotted}. */
    private boolean snapshotted;

    // ---- FMontageSubStepper ----
    private float timeRemaining;
    private float subPlayRate;
    private boolean playingForward = true;
    private int sectionIndex = -1;
    private float sectionStart;
    private float sectionLength;
    private boolean reachedEndOfSection;
    /** The branching point the last sub-step stopped on, as an index into the montage's table. */
    private int lastMarker = -1;
    /** This play's own branching point, montage seconds, and what it runs — see {@link #stopAt}; none while null. */
    private float stopPoint = -1f;

    @Nullable
    private Runnable atStopPoint;
    /** Whether the last sub-step stopped on {@link #stopPoint}. */
    private boolean stoppedOnPoint;

    /** {@code Initialize}: resolve the clips, sit at 0, blend range 0..1, links from the asset. */
    MontageInstance(MontagePlayer player, Montage montage, int instanceId, ClipResolver resolver) {
        this.player = player;
        this.montage = montage;
        this.instanceId = instanceId;
        this.clips = new Clip[montage.slotTrackCount()][];
        this.baseClips = new Clip[montage.slotTrackCount()][];
        boolean rootMotion = false;
        for (int s = 0; s < clips.length; s++) {
            MontageSlotTrack track = montage.slotTrack(s);
            clips[s] = new Clip[track.segments().size()];
            baseClips[s] = new Clip[track.segments().size()];
            for (int i = 0; i < clips[s].length; i++) {
                Clip clip = resolver.resolve(track.segments().get(i).clipName());
                clips[s][i] = clip;
                // An additive segment needs its base pose, and two of the four base pose modes name
                // another clip — resolved here, with the segment's own, because this is the only
                // place a montage instance is handed a resolver (doc 30 §3.4).
                if (clip != null && !clip.additive().baseClipRef().isEmpty()) {
                    baseClips[s][i] = resolver.resolve(clip.additive().baseClipRef());
                }
                if (clip == null) {
                    player.clipMissing(montage, track.segments().get(i).clipName());
                } else if (clip.enableRootMotion()) {
                    // The flag alone, as Unreal's UAnimSequence::HasRootMotion is bEnableRootMotion: a clip
                    // whose root never moves but which offers root motion makes a montage that holds the
                    // body still, which is how a stance is played. And from any slot track, as
                    // UAnimMontage::HasRootMotion asks every one; only the travel is read from the first
                    // (UAnimMontage::ExtractRootMotionFromTrackRange, MontageRootMotion.accumulate)
                    rootMotion = true;
                }
            }
        }
        this.hasRootMotion = rootMotion;
        this.position = 0f;
        this.blend.setValueRange(0f, 1f);
        this.nextSections = new int[montage.sectionCount()];
        this.prevSections = new int[montage.sectionCount()];
        this.heldLinks = new int[montage.sectionCount()];
        this.predictedLinks = new boolean[montage.sectionCount()];
        refreshNextPrevSections();
    }

    /** {@code RefreshNextPrevSections}: the asset's links, as indices both ways. */
    private void refreshNextPrevSections() {
        for (int i = 0; i < prevSections.length; i++) {
            prevSections[i] = -1;
        }
        for (int i = 0; i < nextSections.length; i++) {
            nextSections[i] = montage.nextSectionIndex(i);
            if (nextSections[i] >= 0) {
                prevSections[nextSections[i]] = i;
            }
        }
    }

    // ---- reads ----

    /** The reference this montage was played by, so another copy can find it; empty if none was given. */
    public String assetRef() {
        return assetRef;
    }

    void assetRef(String ref) {
        this.assetRef = ref;
    }

    /**
     * Whether a question about "any montage", none named, passes this play over: one of this copy's own, laid over what
     * the body is doing, such as the flinch of a hit. A script that waits for the body to be free does not wait for it.
     */
    public boolean isAside() {
        return aside;
    }

    void aside() {
        aside = true;
    }

    /** The key this play was predicted under, or 0 — see the field. */
    public int predictionKey() {
        return predictionKey;
    }

    void predictionKey(int key) {
        this.predictionKey = key;
    }

    /** How this play's root motion mixes into the body's movement — see the field. */
    public RootMotionMix rootMotionMix() {
        return rootMotionMix;
    }

    void rootMotionMix(RootMotionMix mix) {
        this.rootMotionMix = mix == null ? RootMotionMix.DEFAULT : mix;
    }

    /**
     * Moves to {@code target} through the notifies in between — what a position correction from the
     * authority does, so a footstep the network skipped over still sounds
     * ({@code OnRep_ReplicatedAnimMontage}: {@code HandleEvents} over the gap, then
     * {@code Montage_SetPosition}).
     */
    void advanceTo(float target) {
        if (target == position) {
            return;
        }
        float from = position;
        handleEvents(from, target, -1, takePlaced());
        if (!terminated) {
            position = target;
        }
    }

    /**
     * Fires what lies between {@code from} and the position this was just played at, both included: what a copy does
     * with a play it first hears of underway. A record is mostly written a tick or two into a play, so without it a
     * watcher heard no notify before that — a swing's sound, the burst a dash sets off with.
     *
     * <p>Filtered at full weight: this copy's own blend only begins now. Points marked as branching points are not
     * fired, as by no correction ({@link #advanceTo}, and Unreal's): they steer the play, and the authority has.
     */
    void crossSince(float from) {
        notifyWeight = 1f;
        takePlaced(); // what sits at this very position is crossed here
        handleEvents(from, position, -1, true);
    }

    /** Whether a graph update has had this play to look at: until one has, no Slot node's report is about it. */
    boolean isSnapshotted() {
        return snapshotted;
    }

    void noteSnapshotted() {
        snapshotted = true;
    }

    public Montage montage() {
        return montage;
    }

    public int instanceId() {
        return instanceId;
    }

    public float position() {
        return position;
    }

    public float playRate() {
        return playRate;
    }

    /** {@code GetWeight}: the blend's current value. */
    public float weight() {
        return blend.blendedValue();
    }

    /** The weight notifies queued this step are filtered by: the larger of before and after. */
    public float notifyWeight() {
        return notifyWeight;
    }

    public AlphaBlend blend() {
        return blend;
    }

    /** The per-bone table this blend is scaled by, or {@code ""} — see {@link #activeBlendProfile}. */
    public String activeBlendProfile() {
        return activeBlendProfile;
    }

    /** See {@link #blendStartAlpha} — only a Time Factor profile reads it. */
    public float blendStartAlpha() {
        return blendStartAlpha;
    }

    /**
     * How long the blend now running takes, seconds — once something has stopped this instance, the
     * time the cut asked for, which is not the asset's: {@code Montage_Stop} takes a blend-out as an
     * argument, and a cancel window uses a much shorter one than the montage's own ending. A listener
     * that fades something alongside the picture (the root-motion move does) needs this and cannot
     * derive it.
     */
    public float blendTime() {
        return blend.blendTime();
    }

    /** {@code IsValid}: not yet terminated. */
    public boolean isValid() {
        return !terminated;
    }

    /**
     * {@code IsPlaying}: valid and advancing. A paused instance says no; one blending out still says yes until it ends
     * (the player's queries add {@link #isActive} to leave it out).
     */
    public boolean isPlaying() {
        return !terminated && playing;
    }

    /** Paused ({@code Montage_Pause}) and not resumed since: not a play parked at an end, or one stopped dead. */
    public boolean isPaused() {
        return !terminated && paused;
    }

    /** {@code IsStopped}: asked to blend out (or never asked to blend in). */
    public boolean isStopped() {
        return blend.desiredValue() == 0f;
    }

    /** {@code IsActive}: valid and not stopped — still contributing or on its way in. */
    public boolean isActive() {
        return !terminated && !isStopped();
    }

    public boolean isInterrupted() {
        return interrupted;
    }

    /**
     * Whether this copy jumped to its current section ahead of the authority and is waiting for
     * the authority's record to arrive there. While it is, a record still naming the section the
     * jump left was written before the request was served, not a correction. See
     * {@code MontageReplication.apply}. Ours: GAS has no such flag, because its owner applies no
     * record at all ({@code OnRep_ReplicatedAnimMontage} skips a locally controlled owner).
     */
    public boolean isSectionPredicted() {
        return sectionPredicted;
    }

    void markSectionPredicted() {
        sectionPredicted = true;
    }

    void confirmSection() {
        sectionPredicted = false;
    }

    /**
     * Whether this copy changed {@code section}'s link ahead of the authority it has asked, and the authority has not
     * yet been heard to answer — the request's prediction key neither acknowledged nor given up on. While it is, a
     * record still carrying the old link was written before the request was served, not a correction
     * ({@code MontageReplication.apply}).
     *
     * <p>Released by the key, never by a record that agrees: two changes inside one round trip — linked, then
     * unlinked — meet an old record that agrees with the second, which would release it early, and the authority's
     * record of the first then arrives and undoes it.
     *
     * <p>A change made with no key at all — a script's Montage Set Next Section on the copy steering the body, which
     * has nothing the authority will acknowledge — is held the way a predicted jump is instead
     * ({@link #isSectionPredicted()}): until a record agrees ({@link #confirmLink}). It has the weakness above, and no
     * better signal.
     */
    public boolean isLinkHeld(int section) {
        if (section < 0 || section >= heldLinks.length) {
            return false;
        }
        if (heldLinks[section] != 0 && !PredictionKeyDelegates.isPending(heldLinks[section])) {
            heldLinks[section] = 0; // settled, or given up on as stale without being told (dropStale)
        }
        return heldLinks[section] != 0 || predictedLinks[section];
    }

    /** The rate's half of {@link #isLinkHeld}: a hit-stop slowed and restored inside one round trip is the case it is for. */
    public boolean isRateHeld() {
        if (heldRate != 0 && !PredictionKeyDelegates.isPending(heldRate)) {
            heldRate = 0;
        }
        return heldRate != 0 || ratePredicted;
    }

    /** Holds {@code section}'s link against the authority's records until one agrees — see {@link #isLinkHeld}. */
    void predictLink(int section) {
        if (section >= 0 && section < predictedLinks.length) {
            predictedLinks[section] = true;
        }
    }

    /** A record arrived with the link this copy predicted for {@code section}. */
    void confirmLink(int section) {
        if (section >= 0 && section < predictedLinks.length) {
            predictedLinks[section] = false;
        }
    }

    /** Holds the rate against the authority's records until one agrees — see {@link #isLinkHeld}. */
    void predictRate() {
        ratePredicted = true;
    }

    /** A record arrived at the rate this copy predicted. */
    void confirmRate() {
        ratePredicted = false;
    }

    /** Holds {@code section}'s link against the authority's records until {@code key} is settled; 0 holds nothing. */
    void holdLink(int section, int key) {
        if (key == 0 || section < 0 || section >= heldLinks.length) {
            return;
        }
        heldLinks[section] = key;
        PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> {
            if (heldLinks[section] == key) {
                heldLinks[section] = 0;
            }
        });
    }

    /** Holds the rate against the authority's records until {@code key} is settled; 0 holds nothing. */
    void holdRate(int key) {
        if (key == 0) {
            return;
        }
        heldRate = key;
        PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> {
            if (heldRate == key) {
                heldRate = 0;
            }
        });
    }

    public boolean hasRootMotion() {
        return hasRootMotion;
    }

    /** The section under the playhead, or -1. */
    public int currentSectionIndex() {
        return montage.sectionIndexFromPosition(position);
    }

    public String currentSection() {
        return montage.sectionName(currentSectionIndex());
    }

    /** The instance's link out of a section (the asset's, unless {@link #setNextSection} changed it). */
    public int nextSectionIndex(int section) {
        return section >= 0 && section < nextSections.length ? nextSections[section] : -1;
    }

    /** The resolved clip of a segment, or null if the resolver had none. */
    @Nullable
    public Clip clip(int slotIndex, int segmentIndex) {
        return clips[slotIndex][segmentIndex];
    }

    /**
     * The clip an additive segment's base pose comes from, or null — either because the segment is
     * not additive, or because its base pose is the rig's own (doc 30 §3.2).
     */
    @Nullable
    public Clip baseClip(int slotIndex, int segmentIndex) {
        return baseClips[slotIndex][segmentIndex];
    }

    /** The first slot track's clips and their additive bases, what the root motion is read from. */
    MontageRootMotion.SegmentClips firstTrackClips() {
        return firstTrackClips;
    }

    private final MontageRootMotion.SegmentClips firstTrackClips = new MontageRootMotion.SegmentClips() {
        @Override
        public @Nullable Clip clip(int segmentIndex) {
            return MontageInstance.this.clip(0, segmentIndex);
        }

        @Override
        public @Nullable Clip baseClip(int segmentIndex) {
            return MontageInstance.this.baseClip(0, segmentIndex);
        }
    };

    /** Sub-step time not yet spent — carried into the next {@link #advance}. For tests. */
    float timeRemaining() {
        return timeRemaining;
    }

    // ---- lifecycle ----

    /** {@code Play(InPlayRate, BlendInSettings)}. Does not touch the position. */
    void play(float rate, MontageBlend blendIn) {
        playing = true;
        paused = false;
        playRate = rate;
        float currentWeight = blend.blendedValue();
        // Before the range moves, so it is the alpha the blend turns around from rather than the one
        // it heads to (as Unreal's Play)
        blendStartAlpha = blend.alpha();
        blend.initializeBlend(blendIn);
        blend.setValueRange(currentWeight, 1f);
        activeBlendProfile = blendIn.blendProfile();
        enableAutoBlendOut = montage.enableAutoBlendOut();
    }

    /**
     * {@code Stop(BlendOutSettings, bInterrupt)}: begin blending out, or — if already blending out
     * — only shorten the blend. {@code interrupt} latches either way.
     */
    void stop(MontageBlend blendOut, boolean interrupt) {
        if (!interrupted && interrupt) {
            interrupted = true;
            // Being cut closes the windows now, not when the blend-out reaches terminate: a window
            // offers to be cut out of, and something already has. The open count is by name across
            // plays, so a blending-out montage otherwise went on answering yes, and every press during
            // it restarted the chain instead of advancing it.
            // Interrupted only: a montage blending out at the end of its chain still owns its
            // windows, which is what blendOutTriggerTime exists for.
            closeOpenWindows();
        }
        if (!isStopped()) {
            blendStartAlpha = blend.alpha();
            blend.initializeBlend(blendOut);
            blend.setDesiredValue(0f);
            // Only here, not in the shorten-the-blend branch below, as Unreal's Stop: swapping the
            // profile of a blend that is already running would jump every bone it scales
            activeBlendProfile = blendOut.blendProfile();
            // forces ResetAlpha / ResetBlendTime now, so this frame's weight is already on the
            // way out (Unreal's Stop does the same)
            blend.update(0f);
            player.queueBlendingOut(this, interrupted);
        } else if (blendOut.time() < blend.blendTime()) {
            blend.setBlendTime(blendOut.time());
            // Re-sampled here as well, as Unreal's Stop does: the profile is left alone on this path,
            // but shortening re-derives the blend's alpha from where the value now sits, so a start
            // alpha left over from the first stop would send every bone a Time Factor scales back
            // towards full weight for a frame — a visible tug on a montage already on its way out.
            blendStartAlpha = blend.alpha();
            blend.setDesiredValue(0f);
        }
        if (blend.blendTime() <= 0f) {
            playing = false;
        }
    }

    /** {@code Stop} with a time only: the montage's own blend-out curve, {@code < 0} = its own time too. */
    void stop(float blendOutTime, boolean interrupt) {
        MontageBlend blendOut = montage.blendOut();
        stop(blendOutTime < 0f ? blendOut : blendOut.withTime(blendOutTime), interrupt);
    }

    void pause() {
        playing = false;
        paused = true;
    }

    /** {@code Montage_Resume}. */
    void resume() {
        playing = true;
        paused = false;
    }

    /**
     * {@code Terminate}: end the open branching-point windows (as not reached), queue
     * {@code OnMontageEnded}, and forget the montage. Idempotent.
     */
    void terminate() {
        if (terminated) {
            return;
        }
        closeOpenWindows();
        // Unreal's ClearMontageInstanceReferences
        syncStopFollowing();
        syncStopLeading();
        terminated = true;
        activeBlendProfile = ""; // as Unreal's Terminate
        player.queueEnded(montage, assetRef, instanceId, interrupted);
    }

    /**
     * Ends every branching-point window this instance still has open, as not reached.
     *
     * <p>Backwards over the notify list so that nested windows close from the inside out, and only
     * for the ones the sink says are actually open — the count they come off is shared by name
     * across every instance, so ending one that was never begun would take somebody else's with it.
     *
     * <p>Called from {@link #terminate} and from an interrupted {@link #stop}; see the note there
     * for why being cut is enough on its own.
     */
    private void closeOpenWindows() {
        BranchingPointSink sink = player.notifySink();
        int[] stateIndices = montage.branchingStateNotifyIndices();
        for (int i = stateIndices.length - 1; i >= 0; i--) {
            NotifyEvent event = montage.notify(stateIndices[i]);
            if (sink.isActive(this, event)) {
                sink.end(this, event, false);
            }
        }
    }

    /**
     * {@code JumpToSectionName}: to the start of the section (or just before its end), and tell
     * the listeners. {@code looped} when the section the last sub-step was in — -1 before the
     * first advance — is the one jumped to.
     */
    boolean jumpToSection(String name, boolean endOfSection) {
        int index = montage.sectionIndex(name);
        if (index < 0) {
            return false;
        }
        float within = endOfSection ? montage.sectionLength(index) - KINDA_SMALL : 0f;
        setPosition(montage.calculatePos(index, within));
        onPositionChanged();
        boolean looped = sectionIndex >= 0 && sectionIndex == index;
        player.queueSectionChanged(this, name, looped);
        return true;
    }

    /** {@code SetNextSectionName}. */
    boolean setNextSection(String from, String to) {
        return setNextSectionId(montage.sectionIndex(from), montage.sectionIndex(to));
    }

    /** {@code SetNextSectionID}: rewires both directions; -1 for {@code to} unlinks. */
    boolean setNextSectionId(int from, int to) {
        boolean hasValidFrom = from >= 0 && from < nextSections.length;
        if (hasValidFrom && nextSections[from] >= 0) {
            prevSections[nextSections[from]] = -1;
        }
        if (to >= 0 && to < prevSections.length) {
            prevSections[to] = from;
        }
        if (hasValidFrom) {
            nextSections[from] = to;
            onPositionChanged();
            return true;
        }
        return false;
    }

    /**
     * {@code OnMontagePositionChanged}: a jump or a relink while blending out restarts the blend
     * in — the montage was told to keep going.
     */
    private void onPositionChanged() {
        if (playing && isStopped()) {
            play(playRate, montage.blendIn());
        }
    }

    void setPosition(float newPosition) {
        // Put here rather than moved here, so the next step crosses what sits at this very position —
        // a play's Start At, a scrub, a jump (see positionPlaced).
        //
        // Only ever set, never cleared, and only by a placement that moved something. Cleared here, a
        // fresh play would lose it: MontagePlayer.play seeds a new instance with setPosition(startAt),
        // and startAt is 0 on an instance already at 0. Set unconditionally, a re-placement onto the
        // position the playhead already sits at — a paused editor does that every frame — would make
        // the next step cross a notify it just crossed.
        positionPlaced |= newPosition != position;
        position = newPosition;
    }

    /**
     * Whether the playhead was placed where it is rather than having moved there — a fresh play, a
     * {@code SetPosition}, a jump, a section link that teleports.
     *
     * <p>The crossing window is half-open ({@code (prev, cur]}, {@code Clip.collectNotifies}), so a
     * point notify sitting exactly where a play begins is never inside one: the first step asks
     * {@code (0, 0.05]} and a notify at 0 fails {@code 0 > 0}. So the first crossing after a placement
     * also takes the points at the placed position ({@code Clip.collectNotifies}'s {@code placed}), as
     * the clip players do ({@code AnimationComponent.playheadJustSet}, {@code SequencePlayerNode.justReset})
     * — without it an FX or a sound at the very start of a montage, or at the start of any section a
     * link jumps back to, silently never fired.
     *
     * <p>Points only: a window that ends exactly where the playhead was put closed before it arrived.
     * Nudging the crossing's lower bound below the playhead instead took those windows too — a montage
     * jumping into a section began and ended, for one step, every window of the section before that
     * closed on the boundary.
     *
     * <p>Deviation: Unreal fires a notify at 0 by moving the notify rather than the playhead (+1e-4,
     * {@code UAnimSequenceBase::CalculateOffsetForNotify}), and one on a section's start it moves
     * before it ({@code UAnimMontage::CalculateOffsetFromSections}), so a jump to that section does not
     * fire it there. Ours does, on purpose: a loop back to a section's start plays what sits on it
     * every lap.
     *
     * <p>Set on a section link only when the playhead teleported
     * ({@code position != positionBeforeFiringEvents}). Two adjacent sections share a boundary —
     * {@code sectionStart(next) == sectionEnd(current)} — and a notify sitting exactly on it has
     * already been crossed as the end of the first section; taking it again there would fire it twice.
     */
    private boolean positionPlaced = true;

    void setPlayRate(float rate) {
        playRate = rate;
    }

    // ---- following another play (Unreal's FAnimMontageInstance::MontageSync_*) ----

    @Nullable
    private MontageInstance syncLeader;

    @Nullable
    private List<MontageInstance> syncFollowers;

    /** The {@link MontagePlayer#syncFrame} this last advanced in; whether a leader has advanced this frame yet. */
    private long syncUpdatedFrame = Long.MIN_VALUE;

    /** Follows {@code leader}'s position, rate and section links from now on; null or itself stops following. */
    void syncFollow(@Nullable MontageInstance leader) {
        syncStopFollowing();
        if (leader != null && leader != this) {
            if (leader.syncFollowers == null) {
                leader.syncFollowers = new ArrayList<>(1);
            }
            if (!leader.syncFollowers.contains(this)) {
                leader.syncFollowers.add(this);
            }
            syncLeader = leader;
        }
    }

    void syncStopFollowing() {
        MontageInstance leader = syncLeader;
        if (leader != null) {
            if (leader.syncFollowers != null) {
                leader.syncFollowers.remove(this);
            }
            syncLeader = null;
        }
    }

    void syncStopLeading() {
        List<MontageInstance> followers = syncFollowers;
        if (followers != null) {
            for (MontageInstance follower : followers) {
                follower.syncLeader = null;
            }
            followers.clear();
        }
    }

    @Nullable
    public MontageInstance syncLeader() {
        return syncLeader;
    }

    /** Before advancing: a leader that has not advanced this frame is followed as it was, its last frame's. */
    void syncPreUpdate() {
        MontageInstance leader = syncLeader;
        if (leader != null && leader.syncUpdatedFrame != player.syncFrame()) {
            syncToLeader(leader);
        }
    }

    /** After: one that already has is followed as it is now, so the two are in step before they are drawn. */
    void syncPostUpdate() {
        syncUpdatedFrame = player.syncFrame();
        MontageInstance leader = syncLeader;
        if (leader != null && leader.syncUpdatedFrame == syncUpdatedFrame) {
            syncToLeader(leader);
        }
    }

    /**
     * Unreal's {@code MontageSync_PerformSyncToLeader}: the position only when it is off (a jump each frame would skip
     * notifies), the rate, and the next section when both are in a section of the same name, so jumps and loops agree.
     */
    private void syncToLeader(MontageInstance leader) {
        if (Math.abs(position - leader.position) > SYNC_POSITION_TOLERANCE) {
            player.setPositionOf(instanceId, leader.position, false);
        }
        if (playRate != leader.playRate) {
            player.setPlayRateOf(instanceId, leader.playRate);
        }
        String section = leader.currentSection();
        int from = currentSectionIndex();
        if (!section.isEmpty() && section.equals(montage.sectionName(from))) {
            int leaderNext = leader.nextSectionIndex(leader.currentSectionIndex());
            int to = leaderNext < 0 ? -1 : montage.sectionIndex(leader.montage.sectionName(leaderNext));
            if (nextSectionIndex(from) != to) {
                player.setNextSectionOf(instanceId, from, to);
            }
        }
    }

    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}. */
    private static final float SYNC_POSITION_TOLERANCE = 1e-4f;

    /**
     * A branching point of this play's own: at {@code at} montage seconds the playhead stops and {@code handler} runs,
     * synchronously from inside the advance that reaches it, as a branching point the montage carries does (Unreal's
     * {@code FMontageSubStepper} stops on the nearer of a marker and the section end, and runs its handler right
     * there). So what drives the play acts on that very position before the rest of the step — not a tick later,
     * after the mover has acted on windows that end there. Ours, not Unreal's: for a point only the driver knows,
     * such as a combo's cancel point.
     *
     * <p>One at a time, a new one replacing it. Fired once, playing forward, as the playhead goes from before it to it —
     * one set at or behind the playhead never fires; gone with the play.
     */
    public void stopAt(float at, Runnable handler) {
        stopPoint = at;
        atStopPoint = handler;
    }

    /** Takes back what {@link #stopAt} set. */
    public void clearStopPoint() {
        stopPoint = -1f;
        atStopPoint = null;
    }

    // ---- per frame ----

    /** Whether {@link #updateWeight} has run yet — see {@link MontagePlayer#advance}. */
    private boolean weighed;

    boolean weighed() {
        return weighed;
    }

    /** {@code UpdateWeight}: advance the blend; the blended-in event on the rising edge of complete. */
    void updateWeight(float deltaSeconds) {
        if (terminated) {
            return;
        }
        weighed = true;
        float previousWeight = blend.blendedValue();
        boolean wasComplete = blend.isComplete();
        blend.update(deltaSeconds);
        // The profile is dropped the moment the blend is over, as Unreal's UpdateWeight does: a
        // montage at full weight is the same pose on every bone, so keeping it would buy nothing and
        // cost a per-bone pass for as long as the montage plays.
        if (blend.blendTimeRemaining() < KINDA_SMALL) {
            activeBlendProfile = "";
        }
        if (!isStopped() && !wasComplete && blend.isComplete()) {
            player.queueBlendedIn(this);
        }
        notifyWeight = Math.max(previousWeight, blend.blendedValue());
    }

    /** {@code Advance(DeltaTime, RootMotionParams)}, sub-step loop and all. */
    void advance(float deltaSeconds) {
        if (terminated) {
            return;
        }
        if (playing) {
            int iterations = 0;
            // time is banked, not spent per call; a step that hits MaxIterations keeps the rest
            if (timeRemaining < 10f) {
                timeRemaining += deltaSeconds;
            }
            if (deltaSeconds == 0f) {
                // keeps branching-point states alive on a zero-length step
                handleEvents(position, position, -1);
                if (terminated) {
                    return;
                }
            }
            while (playing && hasTimeRemaining() && ++iterations < MAX_ITERATIONS) {
                float previousSubStepPosition = position;
                SubStepResult result = subStep();
                int marker = lastMarker;
                if (result == SubStepResult.INVALID_SECTION) {
                    stop(montage.blendOut(), false);
                    break;
                }

                // auto blend-out: checked even when this sub-step did not move
                if (!isStopped() && enableAutoBlendOut) {
                    int next = playingForward ? nextSections[sectionIndex] : prevSections[sectionIndex];
                    if (next < 0) {
                        float playTimeToEnd = remainingPlayTimeToSectionEnd(position);
                        boolean customTrigger = montage.blendOutTriggerTime() >= 0f;
                        float defaultBlendOutTime = montage.blendOut().time();
                        float trigger = customTrigger ? montage.blendOutTriggerTime() : defaultBlendOutTime;
                        if (playTimeToEnd <= Math.max(trigger, KINDA_SMALL)) {
                            // a custom trigger blends over the authored time; the default blends
                            // over exactly what is left, so the blend ends with the montage
                            float blendOutTime = customTrigger ? defaultBlendOutTime : playTimeToEnd;
                            stop(montage.blendOut().withTime(blendOutTime), false);
                        }
                    }
                }

                boolean moved = result == SubStepResult.MOVED;
                if (moved && hasRootMotion) {
                    player.accumulateRootMotion(this, previousSubStepPosition, position);
                }

                float positionBeforeFiringEvents = position;
                if (moved && !interrupted) {
                    handleEvents(previousSubStepPosition, position, marker, takePlaced());
                    if (terminated) {
                        return;
                    }
                }
                // this play's own branching point, reached: its handler, right here (see stopAt)
                if (moved && stoppedOnPoint && !interrupted) {
                    Runnable handler = atStopPoint;
                    clearStopPoint();
                    stoppedOnPoint = false;
                    if (handler != null) {
                        handler.run();
                        if (terminated) {
                            return;
                        }
                    }
                }

                // section boundary: only when nothing above moved the playhead, and re-reading
                // the link now, after the events, so a handler's setNextSection counts
                if (reachedEndOfSection && marker < 0 && positionBeforeFiringEvents == position) {
                    int current = sectionIndex;
                    int recentNext = playingForward ? nextSections[current] : prevSections[current];
                    float endOffset = KINDA_SMALL / 2f;
                    if (recentNext >= 0) {
                        position = playingForward
                                ? montage.sectionStart(recentNext)
                                : montage.sectionEnd(recentNext) - endOffset;
                        // a link that jumped somewhere else is a placement; two adjacent sections
                        // share their boundary and moved nothing — see positionPlaced
                        positionPlaced = position != positionBeforeFiringEvents;
                        result = SubStepResult.MOVED;
                        boolean looped = current == recentNext;
                        player.queueSectionChanged(this, montage.sectionName(recentNext), looped);
                    } else {
                        // ran off the end with nowhere to go: park just inside the last section
                        playing = false;
                        position = playingForward
                                ? montage.sectionEnd(current) - endOffset
                                : montage.sectionStart(current);
                        break;
                    }
                }
                if (result == SubStepResult.NOT_MOVED) {
                    if (iterations == 1 && deltaSeconds != 0f) {
                        // a rate of zero: nothing crossed, but the windows the playhead stands in are still open.
                        // Unreal reports nothing here and lets them close, which cut a sword trail on every hit-stop.
                        // A pause (playing off) still closes them: the montage editor's paused preview replays the
                        // effects for the frame it shows and hands them to the windows reopened on resume
                        // (PreviewFxHandoff)
                        handleEvents(position, position, -1);
                        if (terminated) {
                            return;
                        }
                    }
                    break;
                }
            }
        }
        if (isStopped() && blend.isComplete()) {
            terminate();
            return;
        }
        if (!interrupted) {
            player.notifySink().tick(this, deltaSeconds);
        }
    }

    /**
     * Whether this step starts where the playhead was placed rather than moved to.
     *
     * <p>One-shot: the flag is consumed here, so only the first step after a play, a scrub or a
     * teleporting link crosses its own start. See {@link #positionPlaced}.
     */
    private boolean takePlaced() {
        boolean placed = positionPlaced;
        positionPlaced = false;
        return placed;
    }

    private boolean hasTimeRemaining() {
        return timeRemaining > SMALL;
    }

    /** {@code FMontageSubStepper::Advance}: one step, to the nearer of a branching point and the section end. */
    private SubStepResult subStep() {
        lastMarker = -1;
        stoppedOnPoint = false;
        reachedEndOfSection = false;
        sectionIndex = montage.sectionIndexFromPosition(position);
        if (sectionIndex < 0) {
            return SubStepResult.INVALID_SECTION;
        }
        float positionInSection = montage.positionInSection(sectionIndex, position);
        sectionStart = montage.sectionStart(sectionIndex);
        sectionLength = montage.sectionLength(sectionIndex);
        if (!playing || Math.abs(timeRemaining) <= SMALL) {
            return SubStepResult.NOT_MOVED;
        }
        subPlayRate = playRate;
        if (Math.abs(subPlayRate) <= SMALL) {
            return SubStepResult.NOT_MOVED;
        }
        playingForward = subPlayRate > 0f;
        float deltaMove = timeRemaining * subPlayRate;

        // stop on the first branching point in the way …
        int marker = montage.findFirstBranchingPoint(position, position + deltaMove);
        if (marker >= 0) {
            deltaMove = montage.branchingPoint(marker).triggerTime() - position;
        }
        // … or on this play's own, if it comes first — both, on the same spot (see stopAt)
        boolean onPoint = false;
        if (atStopPoint != null && playingForward && position < stopPoint) {
            float toPoint = stopPoint - position;
            if (toPoint < deltaMove) {
                deltaMove = toPoint;
                marker = -1;
                onPoint = true;
            } else if (toPoint == deltaMove) {
                onPoint = true;
            }
        }
        // … unless the section end is nearer, in which case the marker waits for the next sub-step
        float before = deltaMove;
        if (playingForward) {
            float maxMove = sectionLength - positionInSection;
            if (deltaMove >= maxMove) {
                deltaMove = maxMove;
                reachedEndOfSection = true;
            }
        } else {
            float minMove = -positionInSection;
            if (deltaMove <= minMove) {
                deltaMove = minMove;
                reachedEndOfSection = true;
            }
        }
        if (marker >= 0 && before != deltaMove) {
            marker = -1;
        }
        lastMarker = marker;
        stoppedOnPoint = onPoint && before == deltaMove;

        if (Math.abs(deltaMove) > 0f) {
            position += deltaMove;
            float timeStep = deltaMove / subPlayRate;
            timeRemaining = Math.max(timeRemaining - timeStep, 0f);
            return SubStepResult.MOVED;
        }
        return SubStepResult.NOT_MOVED;
    }

    /** {@code GetRemainingPlayTimeToSectionEnd}, in play seconds at the current rate. */
    private float remainingPlayTimeToSectionEnd(float at) {
        if (Math.abs(subPlayRate) <= SMALL) {
            return Float.MAX_VALUE;
        }
        float end = playingForward ? sectionStart + sectionLength : sectionStart;
        return Math.abs((end - at) / subPlayRate);
    }

    // ---- events ----

    /**
     * {@code HandleEvents}: queue what the step crossed (the montage's own track and every slot's
     * segment clips), keep the branching-point states in step, then fire the branching point the
     * sub-step stopped on — synchronously, right here.
     */
    private void handleEvents(float previousTrackPos, float currentTrackPos, int marker) {
        handleEvents(previousTrackPos, currentTrackPos, marker, false);
    }

    /** @param placed whether the playhead was put at {@code previousTrackPos} — see {@link #positionPlaced} */
    private void handleEvents(float previousTrackPos, float currentTrackPos, int marker, boolean placed) {
        if (interrupted) {
            return;
        }
        player.collectQueuedNotifies(this, previousTrackPos, currentTrackPos, placed);
        if (!updateActiveStateBranchingPoints(currentTrackPos, !placed && previousTrackPos == currentTrackPos)) {
            return;
        }
        if (marker >= 0) {
            branchingPointEventHandler(marker);
        }
    }

    /**
     * {@code UpdateActiveStateBranchingPoints}: end what the playhead left (as reached), then
     * begin what it entered. A window is active on {@code (time, endTime]}.
     *
     * <p>Against the montage's trigger times ({@link Montage#triggerTimeOf}), which is what Unreal
     * compares here as well: the markers the sub-stepper
     * stops on carry the same offset, and reading one through it and the other around it makes a
     * window whose end sits on a section boundary close on its marker and then look open again on
     * the boundary itself — a second BEGIN, and a second END after that.
     *
     * <p>By that rule a playhead on a window's start is before the window, and one on its end is still inside — while
     * the marker it reached there has just opened the one and closed the other. Standing on a marker crosses nothing, so
     * it changes nothing either: a hit-stop, or what a tick has left over once it reached the marker and which is too
     * little to move a float, would otherwise undo what the marker did, and the next step would do it a second time.
     *
     * @param standing whether the playhead did not move, and was not put there either
     * @return false if a handler terminated this instance
     */
    private boolean updateActiveStateBranchingPoints(float currentTrackPos, boolean standing) {
        int[] stateIndices = montage.branchingStateNotifyIndices();
        if (stateIndices.length == 0) {
            return true;
        }
        BranchingPointSink sink = player.notifySink();
        // end what the playhead left, then begin what it entered — two passes, like Unreal's
        for (int i = stateIndices.length - 1; i >= 0; i--) {
            int index = stateIndices[i];
            NotifyEvent event = montage.notify(index);
            if (standing && isWindowEdge(index, currentTrackPos)) {
                continue;
            }
            if (!isWindowActive(index, currentTrackPos) && sink.isActive(this, event)) {
                sink.end(this, event, true);
                if (terminated) {
                    return false;
                }
            }
        }
        for (int index : stateIndices) {
            NotifyEvent event = montage.notify(index);
            if (standing && isWindowEdge(index, currentTrackPos)) {
                continue;
            }
            if (isWindowActive(index, currentTrackPos) && !sink.isActive(this, event)) {
                sink.begin(this, event);
                if (terminated) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether {@code currentTrackPos} is inside that window, as the sub-stepper's markers see it. */
    private boolean isWindowActive(int notifyIndex, float currentTrackPos) {
        return currentTrackPos > montage.triggerTimeOf(notifyIndex)
                && currentTrackPos <= montage.endTriggerTimeOf(notifyIndex);
    }

    /** Whether {@code currentTrackPos} is exactly where that window starts or ends: on one of its two markers. */
    private boolean isWindowEdge(int notifyIndex, float currentTrackPos) {
        return currentTrackPos == montage.triggerTimeOf(notifyIndex)
                || currentTrackPos == montage.endTriggerTimeOf(notifyIndex);
    }

    /** {@code BranchingPointEventHandler}: the marker the sub-step stopped on, right now. */
    private void branchingPointEventHandler(int marker) {
        Montage.BranchingPoint point = montage.branchingPoint(marker);
        NotifyEvent event = montage.notify(point.notifyIndex());
        BranchingPointSink sink = player.notifySink();
        if (event.isState()) {
            if (point.begin()) {
                sink.begin(this, event); // a no-op if already open
            } else if (sink.isActive(this, event)) {
                sink.end(this, event, true);
            }
        } else {
            sink.point(this, event);
        }
    }

    @Override
    public String toString() {
        return "MontageInstance#" + instanceId + "[" + montage.name() + " @" + position + (playing ? " playing" : "")
                + (isStopped() ? " stopping" : "") + " w=" + weight() + "]";
    }
}
