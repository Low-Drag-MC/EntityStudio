package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One playing montage — Unreal's {@code FAnimMontageInstance}, and its {@code FMontageSubStepper},
 * ported from {@code AnimMontage.cpp} (doc 24 §4.9.2). Owned and driven by a {@link MontagePlayer};
 * everything that reaches outside — queued notifies, synchronous branching points, root motion,
 * the delegates — goes through the player.
 *
 * <p><b>What is kept exactly:</b> the sub-step loop of {@link #advance} (stop at the first
 * branching point or the section end, whichever is nearer; {@value #MAX_ITERATIONS} iterations
 * per advance with the time left carried over), the two auto blend-out triggers, re-reading the
 * next section <i>after</i> the events so a handler's {@code setNextSection} takes effect on the
 * boundary it fired at, the sticky {@link #isInterrupted() interrupted} flag that silences every
 * notify afterwards, and {@code stop} on an already stopping instance only ever shortening the
 * blend.
 *
 * <p><b>What is dropped:</b> marker sync, the time-stretch curve, inertialization, and the
 * {@code OnComputeDeltaFrameTime} hook — none of which the design calls for (§9-10).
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

    enum SubStepResult { MOVED, NOT_MOVED, INVALID_SECTION }

    /** One active branching-point state, with the notify-instance id its begin was given. */
    record ActiveState(NotifyEvent event, int notifyInstanceId) {
    }

    private final MontagePlayer player;
    private final Montage montage;
    private final int instanceId;
    /** {@code [slot][segment]}; null where the clip could not be resolved. */
    private final Clip[][] clips;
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

    private boolean playing;
    private float position;
    private float playRate = 1f;
    private final AlphaBlend blend = new AlphaBlend();
    private boolean interrupted;
    private float previousWeight;
    private float notifyWeight;
    private float blendStartAlpha;
    private boolean enableAutoBlendOut = true;
    private final int[] nextSections;
    private final int[] prevSections;
    private final List<ActiveState> activeStateBranchingPoints = new ArrayList<>();
    private int disableRootMotionCount;
    private boolean terminated;

    // ---- FDeltaTimeRecord ----
    private float previousPosition;
    private float deltaMoved;

    // ---- FMontageSubStepper ----
    private float timeRemaining;
    private float subPlayRate;
    private float deltaMove;
    private boolean playingForward = true;
    private int sectionIndex = -1;
    private float sectionStart;
    private float sectionLength;
    private boolean reachedEndOfSection;
    /** The branching point the last sub-step stopped on, as an index into the montage's table. */
    private int lastMarker = -1;

    /** {@code Initialize}: resolve the clips, sit at 0, blend range 0..1, links from the asset. */
    MontageInstance(MontagePlayer player, Montage montage, int instanceId, ClipResolver resolver) {
        this.player = player;
        this.montage = montage;
        this.instanceId = instanceId;
        this.clips = new Clip[montage.slotTrackCount()][];
        boolean rootMotion = false;
        for (int s = 0; s < clips.length; s++) {
            MontageSlotTrack track = montage.slotTrack(s);
            clips[s] = new Clip[track.segments().size()];
            for (int i = 0; i < clips[s].length; i++) {
                Clip clip = resolver.resolve(track.segments().get(i).clipName());
                clips[s][i] = clip;
                if (clip == null) {
                    player.clipMissing(montage, track.segments().get(i).clipName());
                } else if (s == 0 && clip.enableRootMotion() && clip.rootMotion() != null) {
                    // root motion comes from the first slot track only (AnimMontage.cpp:958)
                    rootMotion = true;
                }
            }
        }
        this.hasRootMotion = rootMotion;
        this.position = 0f;
        this.blendStartAlpha = 0f;
        this.blend.setValueRange(0f, 1f);
        this.nextSections = new int[montage.sectionCount()];
        this.prevSections = new int[montage.sectionCount()];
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

    /** The key this play was predicted under, or 0 — see the field. */
    public int predictionKey() {
        return predictionKey;
    }

    void predictionKey(int key) {
        this.predictionKey = key;
    }

    /**
     * Moves to {@code target} <b>through</b> the notifies in between — what a position correction
     * from the authority does, so a footstep the network skipped over still sounds
     * ({@code OnRep_ReplicatedAnimMontage}, {@code ASC_Abilities.cpp:3425-3446}: {@code HandleEvents}
     * over the gap, then {@code Montage_SetPosition}).
     */
    void advanceTo(float target) {
        if (target == position) {
            return;
        }
        float from = position;
        handleEvents(from, target, -1);
        if (!terminated) {
            position = target;
        }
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

    /** Where the last {@link #advance} started — {@code DeltaTimeRecord.GetPrevious()}. */
    public float previousPosition() {
        return previousPosition;
    }

    /** How far the last {@link #advance} moved, sub-steps summed — {@code GetDeltaMoved()}. */
    public float deltaMoved() {
        return deltaMoved;
    }

    public float playRate() {
        return playRate;
    }

    /** {@code GetWeight}: the blend's current value. */
    public float weight() {
        return blend.blendedValue();
    }

    /** {@code GetDesiredWeight}. */
    public float desiredWeight() {
        return blend.desiredValue();
    }

    /** The weight notifies queued this step are filtered by: the larger of before and after. */
    public float notifyWeight() {
        return notifyWeight;
    }

    public AlphaBlend blend() {
        return blend;
    }

    /** {@code IsValid}: not yet terminated. */
    public boolean isValid() {
        return !terminated;
    }

    /** {@code IsPlaying}: valid and advancing. Paused and blending-out instances say no. */
    public boolean isPlaying() {
        return !terminated && playing;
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

    public boolean hasRootMotion() {
        return hasRootMotion;
    }

    public boolean isRootMotionDisabled() {
        return disableRootMotionCount > 0;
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

    /** Sub-step time not yet spent — carried into the next {@link #advance}. For tests. */
    float timeRemaining() {
        return timeRemaining;
    }

    List<ActiveState> activeStateBranchingPoints() {
        return activeStateBranchingPoints;
    }

    // ---- lifecycle ----

    /** {@code Play(InPlayRate, BlendInSettings)}. Does not touch the position. */
    void play(float rate, MontageBlend blendIn) {
        playing = true;
        playRate = rate;
        float currentWeight = blend.blendedValue();
        blend.initializeBlend(blendIn);
        blendStartAlpha = blend.alpha();
        blend.setValueRange(currentWeight, 1f);
        enableAutoBlendOut = montage.enableAutoBlendOut();
    }

    /**
     * {@code Stop(BlendOutSettings, bInterrupt)}: begin blending out, or — if already blending out
     * — only shorten the blend. {@code interrupt} latches either way.
     */
    void stop(MontageBlend blendOut, boolean interrupt) {
        if (!interrupted && interrupt) {
            interrupted = true;
        }
        if (!isStopped()) {
            blend.initializeBlend(blendOut);
            blendStartAlpha = blend.alpha();
            blend.setDesiredValue(0f);
            // forces ResetAlpha / ResetBlendTime now, so this frame's weight is already on the
            // way out (AnimMontage.cpp:1586)
            blend.update(0f);
            player.queueBlendingOut(this, interrupted);
        } else if (blendOut.time() < blend.blendTime()) {
            blend.setBlendTime(blendOut.time());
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
    }

    /** {@code Montage_Resume}. */
    void resume() {
        playing = true;
    }

    /**
     * {@code Terminate}: end the active branching-point states (as not reached), queue
     * {@code OnMontageEnded}, and forget the montage. Idempotent.
     */
    void terminate() {
        if (terminated) {
            return;
        }
        for (int i = activeStateBranchingPoints.size() - 1; i >= 0; i--) {
            ActiveState state = activeStateBranchingPoints.get(i);
            player.fireBranchingPoint(this, state.event(), NotifyPhase.END, false, 0f, state.notifyInstanceId());
        }
        activeStateBranchingPoints.clear();
        terminated = true;
        player.queueEnded(montage, instanceId, interrupted);
    }

    /**
     * {@code JumpToSectionName}: to the start of the section (or just before its end), and tell
     * the listeners. {@code looped} when the section under the playhead is the one jumped to.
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
        position = newPosition;
    }

    void setPlayRate(float rate) {
        playRate = rate;
    }

    void pushDisableRootMotion() {
        disableRootMotionCount++;
    }

    void popDisableRootMotion() {
        disableRootMotionCount = Math.max(0, disableRootMotionCount - 1);
    }

    // ---- per frame ----

    /** {@code UpdateWeight}: advance the blend; the blended-in event on the rising edge of complete. */
    void updateWeight(float deltaSeconds) {
        if (terminated) {
            return;
        }
        previousWeight = blend.blendedValue();
        boolean wasComplete = blend.isComplete();
        blend.update(deltaSeconds);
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
            previousPosition = position;
            deltaMoved = 0f;
            int iterations = 0;
            // time is banked, not spent per call; a step that hits MaxIterations keeps the rest
            if (timeRemaining < 10f) {
                timeRemaining += deltaSeconds;
            }
            if (deltaSeconds == 0f) {
                // keeps branching-point states alive while paused inside one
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
                deltaMoved += deltaMove;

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
                if (moved && hasRootMotion && !isRootMotionDisabled()) {
                    player.accumulateRootMotion(this, previousSubStepPosition, position);
                }

                float positionBeforeFiringEvents = position;
                if (moved && !interrupted) {
                    handleEvents(previousSubStepPosition, position, marker);
                    if (terminated) {
                        return;
                    }
                }

                // section boundary: only when nothing above moved the playhead, and re-reading
                // the link now, after the events, so a handler's setNextSection counts
                if (reachedEndOfSection && marker < 0 && positionBeforeFiringEvents == position) {
                    int current = sectionIndex;
                    int recentNext = playingForward ? nextSections[current] : prevSections[current];
                    float endOffset = KINDA_SMALL / 2f;
                    if (recentNext >= 0) {
                        position = playingForward ? montage.sectionStart(recentNext)
                                : montage.sectionEnd(recentNext) - endOffset;
                        result = SubStepResult.MOVED;
                        boolean looped = current == recentNext;
                        player.queueSectionChanged(this, montage.sectionName(recentNext), looped);
                    } else {
                        // ran off the end with nowhere to go: park just inside the last section
                        playing = false;
                        position = playingForward ? montage.sectionEnd(current) - endOffset
                                : montage.sectionStart(current);
                        break;
                    }
                }
                if (result == SubStepResult.NOT_MOVED) {
                    break;
                }
            }
        }
        if (isStopped() && blend.isComplete()) {
            terminate();
            return;
        }
        if (!interrupted) {
            for (int i = 0; i < activeStateBranchingPoints.size(); i++) {
                ActiveState state = activeStateBranchingPoints.get(i);
                player.fireBranchingPoint(this, state.event(), NotifyPhase.TICK, false, deltaSeconds,
                        state.notifyInstanceId());
                if (terminated) {
                    return;
                }
            }
        }
    }

    private boolean hasTimeRemaining() {
        return timeRemaining > SMALL;
    }

    /** {@code FMontageSubStepper::Advance}: one step, to the nearer of a branching point and the section end. */
    private SubStepResult subStep() {
        deltaMove = 0f;
        lastMarker = -1;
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
        deltaMove = timeRemaining * subPlayRate;

        // stop on the first branching point in the way …
        int marker = montage.findFirstBranchingPoint(position, position + deltaMove);
        if (marker >= 0) {
            deltaMove = montage.branchingPoint(marker).triggerTime() - position;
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
        if (interrupted) {
            return;
        }
        player.collectQueuedNotifies(this, previousTrackPos, currentTrackPos);
        if (!updateActiveStateBranchingPoints(currentTrackPos)) {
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
     * @return false if a handler terminated this instance
     */
    private boolean updateActiveStateBranchingPoints(float currentTrackPos) {
        int[] stateIndices = montage.branchingStateNotifyIndices();
        if (stateIndices.length == 0) {
            return true;
        }
        for (int i = activeStateBranchingPoints.size() - 1; i >= 0; i--) {
            ActiveState state = activeStateBranchingPoints.get(i);
            NotifyEvent event = state.event();
            boolean active = currentTrackPos > event.time() && currentTrackPos <= event.endTime();
            if (!active) {
                player.fireBranchingPoint(this, event, NotifyPhase.END, true, 0f, state.notifyInstanceId());
                if (terminated) {
                    return false;
                }
                activeStateBranchingPoints.remove(i);
            }
        }
        for (int index : stateIndices) {
            NotifyEvent event = montage.notify(index);
            boolean active = currentTrackPos > event.time() && currentTrackPos <= event.endTime();
            if (active && !isActiveState(event)) {
                beginState(event);
                if (terminated) {
                    return false;
                }
            }
        }
        return true;
    }

    /** {@code BranchingPointEventHandler}: the marker the sub-step stopped on, right now. */
    private void branchingPointEventHandler(int marker) {
        Montage.BranchingPoint point = montage.branchingPoint(marker);
        NotifyEvent event = montage.notify(point.notifyIndex());
        if (event.isState()) {
            if (point.begin()) {
                if (!isActiveState(event)) {
                    beginState(event);
                }
            } else {
                for (int i = 0; i < activeStateBranchingPoints.size(); i++) {
                    ActiveState state = activeStateBranchingPoints.get(i);
                    if (state.event() == event) {
                        player.fireBranchingPoint(this, event, NotifyPhase.END, true, 0f, state.notifyInstanceId());
                        if (!terminated) {
                            activeStateBranchingPoints.remove(i);
                        }
                        break;
                    }
                }
            }
        } else {
            player.fireBranchingPoint(this, event, NotifyPhase.POINT, false, 0f, player.nextNotifyInstanceId());
        }
    }

    private void beginState(NotifyEvent event) {
        int notifyInstanceId = player.nextNotifyInstanceId();
        activeStateBranchingPoints.add(new ActiveState(event, notifyInstanceId));
        player.fireBranchingPoint(this, event, NotifyPhase.BEGIN, false, 0f, notifyInstanceId);
    }

    private boolean isActiveState(NotifyEvent event) {
        for (int i = 0; i < activeStateBranchingPoints.size(); i++) {
            if (activeStateBranchingPoints.get(i).event() == event) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "MontageInstance#" + instanceId + "[" + montage.name() + " @" + position
                + (playing ? " playing" : "") + (isStopped() ? " stopping" : "") + " w=" + weight() + "]";
    }
}
