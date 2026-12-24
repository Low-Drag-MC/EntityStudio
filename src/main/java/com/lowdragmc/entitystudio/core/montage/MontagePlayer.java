package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.notify.BranchingPointSink;
import com.lowdragmc.entitystudio.core.notify.NotifyCollector;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyQueue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The montage half of Unreal's {@code UAnimInstance} (doc 24 §4.2, §4.9.2): the list of playing
 * {@link MontageInstance}s, the calls that start and steer them, one {@link #advance} per frame,
 * the snapshot the worker's Slot nodes read, and the event queue that keeps listeners out of the
 * middle of a step. Lives on the animation blueprint component on both sides; needs no graph.
 *
 * <p>Notifies leave here two ways. Queued ones (the montage's own track, and the notifies inside the
 * segments' clips) go into {@link #notifyQueue()} and are dispatched by whoever advanced the
 * montages: the graph instance's dispatcher when they advance on the frame, the component's tick
 * dispatcher when they advance without one (a server, a body nothing draws, a copy with no rig).
 * Branching points fire synchronously from inside {@link #advance}, through {@link #setNotifySink},
 * because a handler is allowed to change the montage that is mid-step
 * ({@code UAnimInstance::UpdateMontage}: "branch points need to execute arbitrary code").
 *
 * <p>Segment-clip notifies are gated on slot relevance: a Slot node reports whether it was relevant
 * this frame ({@link #noteSlotRelevance}), and the next frame's advance queues that slot's clip
 * notifies only if it was ({@code IsSlotNodeRelevantForNotifies}). A player nobody has reported to
 * (a server with no graph) treats every slot as relevant.
 */
public final class MontagePlayer {

    /** How many times {@link #terminateAll} will end what a listener started while it was ending. */
    private static final int MAX_TERMINATE_ROUNDS = 8;

    private final ClipResolver clips;
    private final List<MontageInstance> instances = new ArrayList<>();
    private final List<MontageListener> listeners = new ArrayList<>();
    private final NotifyQueue notifyQueue = new NotifyQueue();
    private BranchingPointSink notifySink = BranchingPointSink.NONE;
    private int nextInstanceId;

    @Nullable
    private MontageInstance rootMotionInstance;
    /**
     * Which slots a Slot node reported as relevant during the last frame's graph update — Unreal's
     * {@code SlotNodeWeights}, and like Unreal's it is cleared every frame
     * ({@code ClearSlotNodeWeights}). Written on a worker, read here on the game thread, so it is
     * concurrent; empty means nobody has reported, which is a server with no graph.
     */
    private final Map<String, Boolean> slotRelevance = new ConcurrentHashMap<>();
    /** What {@link #clipMissing} has already logged, so that it says each montage-and-clip once. */
    private final Set<String> loggedMissingClips = new HashSet<>();

    /**
     * Which named montage windows are open right now, and how many plays have each open — what
     * {@link #isWindowOpen} answers.
     *
     * <p>Kept here rather than in the graph that cares because this is the single funnel: every named
     * window opens and closes through {@link #broadcastMontageNotify}, including when a montage is
     * stopped inside one (the dispatcher ends its open windows on the way out). So "every way a montage
     * can stop closes it" holds by construction — the invariant a graph keeping the same bookkeeping in
     * a variable has to remember by hand, and has got wrong before.
     *
     * <p>Windows only, i.e. state notifies: the instant {@code Montage Notify} broadcasts through the
     * same funnel and is deliberately not counted, because it has no end — see
     * {@link #broadcastMontageNotify}.
     *
     * <p>Counted, not a set: two plays may have a window of the same name open at once (the stages of a
     * chain do), and the first one to close must not answer for the other.
     */
    private final Map<String, Integer> openWindows = new HashMap<>();

    /**
     * Bumped by everything that changes what a replicated record would say — a play, a stop, a
     * jump, a link, a rate, an instance ending. The component that replicates the montages asks
     * this rather than diffing records every tick (doc 24 §4.5).
     */
    private int version;
    /** Root motion accumulated by the instances' sub-steps, {@code [dx, dy, dz, dyaw]}, model space. */
    private final float[] rootMotion = new float[4];

    private final Vector3f scratch = new Vector3f();

    // the queues TriggerQueuedMontageEvents drains, in this order
    private final List<Object[]> blendingOut = new ArrayList<>();
    private final List<MontageInstance> blendedIn = new ArrayList<>();
    private final List<Object[]> sectionChanged = new ArrayList<>();
    private final List<Object[]> ended = new ArrayList<>();

    private MontageEvalState[] evalStates = new MontageEvalState[2];
    private int evalCount;

    /** The instance whose own track {@link #ownTrack} is collecting for. */
    @Nullable
    private MontageInstance collectingFor;

    private final NotifyCollector ownTrack = (event, atTime, reachedEnd) -> {
        // branching points are handled synchronously by the sub-stepper, never queued
        MontageInstance instance = collectingFor;
        if (instance != null && !event.isBranchingPoint()) {
            notifyQueue.add(
                    event,
                    instance.montage(),
                    instance.montage().name(),
                    instance.notifyWeight(),
                    atTime,
                    reachedEnd,
                    true,
                    instance.instanceId());
        }
    };

    public MontagePlayer(ClipResolver clips) {
        this.clips = clips;
    }

    // ---- wiring ----

    /**
     * Where branching points go, synchronously — the dispatcher that also delivers this player's
     * queue, so that its windows sit in the same table. Null means nobody is listening.
     */
    public void setNotifySink(@Nullable BranchingPointSink sink) {
        this.notifySink = sink == null ? BranchingPointSink.NONE : sink;
    }

    /** The current sink; {@link BranchingPointSink#NONE} when nobody is listening. */
    public BranchingPointSink notifySink() {
        return notifySink;
    }

    /** What {@link #advance} queued: the montage's own track and the segments' clips. */
    public NotifyQueue notifyQueue() {
        return notifyQueue;
    }

    public void addListener(MontageListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(MontageListener listener) {
        listeners.remove(listener);
    }

    /** A Slot node saying whether its slot was relevant this frame. Read by the next advance. */
    public void noteSlotRelevance(String slot, boolean relevant) {
        slotRelevance.put(slot, relevant);
    }

    /** Whether a slot's segment-clip notifies are wanted: yes unless a Slot node has said otherwise. */
    public boolean isSlotRelevant(String slot) {
        return slotRelevance.isEmpty() || Boolean.TRUE.equals(slotRelevance.get(slot));
    }

    /**
     * {@link #isSlotRelevant} for one play. A report from before any graph update has had the play in it says the slot
     * was empty, not that the play is out of sight: taken at its word, the clip notifies of a play's first step were
     * dropped on every body that was idle. A slot no node has reported, others having been, still has no node. Unreal
     * asks after the same frame's graph update ({@code ApplyMontageNotifies}).
     */
    private boolean isSlotRelevant(String slot, MontageInstance instance) {
        return isSlotRelevant(slot) || !instance.isSnapshotted() && slotRelevance.containsKey(slot);
    }

    // ---- the API (Montage_* on UAnimInstance) ----

    /**
     * {@code Montage_Play}: stop the group, make an instance, start it at {@code startAt}.
     *
     * @return the new instance's id, or -1 for a montage with nothing to play
     */
    public int play(Montage montage, float playRate, float startAt, boolean stopAllInGroup) {
        return play(montage, "", playRate, startAt, stopAllInGroup);
    }

    /**
     * {@link #play(Montage, float, float, boolean)} with the reference the montage was resolved
     * from. The instance carries it for whoever has to name this montage to another copy of the
     * entity — a mover's root-motion move, a replicated record — neither of which can hand over
     * the object itself. An empty reference plays exactly the same and simply cannot be named.
     */
    public int play(Montage montage, String assetRef, float playRate, float startAt, boolean stopAllInGroup) {
        return play(montage, assetRef, playRate, startAt, stopAllInGroup, 0);
    }

    /**
     * For tests only: {@link #play(Montage, float, float, boolean)} at rate 1 from 0, stopping the
     * group. Production callers name a reference, so that another copy of the entity can be told what
     * is playing.
     */
    public int play(Montage montage) {
        return play(montage, 1f, 0f, true);
    }

    /**
     * The next prediction key this process hands out — GAS's {@code FPredictionKey::GenerateNewPredictionKey}.
     * The same counter an ability's keys come from ({@code PredictionKey.nextClientKey}), so a play a
     * script predicted and one an ability predicted can never be filed under the same number.
     */
    public static int nextPredictionKey() {
        return PredictionKey.nextClientKey();
    }

    /**
     * {@link #play(Montage, String, float, float, boolean)} under a prediction key — see
     * {@link MontageInstance#predictionKey()}. Zero is "none": a play the server made on its own,
     * or a client's play that nobody will confirm.
     */
    public int play(
            Montage montage,
            String assetRef,
            float playRate,
            float startAt,
            boolean stopAllInGroup,
            int predictionKey) {
        return play(montage, assetRef, playRate, startAt, stopAllInGroup, predictionKey, RootMotionMix.DEFAULT);
    }

    /**
     * {@link #play(Montage, String, float, float, boolean, int)} saying how this play's root motion
     * moves the body — Unreal's {@code UPlayMoverMontageCallbackProxy::PlayMoverMontage(…, MixMode)} —
     * and whether the mode may still turn it. Set before {@link MontageListener#onMontageStarted},
     * which is where the body's move is made.
     */
    public int play(
            Montage montage,
            String assetRef,
            float playRate,
            float startAt,
            boolean stopAllInGroup,
            int predictionKey,
            RootMotionMix rootMotionMix) {
        if (montage == null || montage.length() <= 0f || !montage.hasValidSlotSetup()) {
            return -1;
        }
        if (stopAllInGroup) {
            stopAllInGroup(montage.group(), montage.blendIn());
        }
        MontageInstance instance = new MontageInstance(this, montage, ++nextInstanceId, clips);
        instance.assetRef(assetRef == null ? "" : assetRef);
        instance.predictionKey(predictionKey);
        instance.rootMotionMix(rootMotionMix);
        version++;
        if (instance.hasRootMotion() && rootMotionInstance != null && rootMotionInstance.isValid()) {
            // one root-motion montage at a time: two would both move the owner
            rootMotionInstance.stop(montage.blendIn(), true);
        }
        instance.play(playRate, montage.blendIn());
        instance.setPosition(Math.max(0f, Math.min(startAt, montage.length())));
        instances.add(instance);
        if (instance.hasRootMotion()) {
            rootMotionInstance = instance;
        }
        for (MontageListener listener : listeners.toArray(new MontageListener[0])) {
            listener.onMontageStarted(instance);
        }
        return instance.instanceId();
    }

    /** What a replicated record would say has changed since the last time this was asked. */
    public int version() {
        return version;
    }

    /**
     * The valid instance of {@code ref} predicted under {@code key}, the latest of several, or null — how the server
     * finds its own play of one a client predicted. A play is named by its key and its montage together: a key alone
     * can name several, since an ability run files every play it makes outside a prediction window under its
     * activation key ({@code AbilityActivation.montagePredictionKey}).
     */
    @Nullable
    public MontageInstance instanceByPredictionKey(int key, String ref) {
        if (key == 0) {
            return null;
        }
        for (int i = instances.size() - 1; i >= 0; i--) {
            MontageInstance instance = instances.get(i);
            if (instance.isValid()
                    && instance.predictionKey() == key
                    && instance.assetRef().equals(ref)) {
                return instance;
            }
        }
        return null;
    }

    // ---- steering by instance id: what a replicated record applies (doc 24 §4.5) ----

    /**
     * Sets an instance's position, through the notifies in between when {@code withEvents}.
     *
     * <p>A move that lands in another section is a section change, and is announced as one: every
     * other way a playhead reaches a new section tells the listeners — a link followed at a boundary
     * ({@code MontageInstance.advance}) and {@code jumpToSection} both queue the event.
     *
     * <p>It used to be silent. {@code MontageReplication} snaps this copy to the section the authority
     * names when the two disagree, which near a boundary is "a frame short of section 3, and the record
     * already says 3". The animation then played section 3 while
     * {@code AnimationBlueprintComponent.onMontageSectionChanged} — the listener that re-anchors
     * {@code MontageRootMotionMove} — never heard of it, so the travel move stayed pinned to the section
     * it was made in ({@code clampToSection} held its read range to that section's end) and contributed
     * nothing for the whole next section while still overriding the walking mode's velocity: a body
     * frozen under a lunging animation. A race — the record has to arrive between the authority
     * crossing the boundary and this copy crossing it — so it happened only sometimes.
     */
    public boolean setPositionOf(int instanceId, float position, boolean withEvents) {
        MontageInstance instance = instance(instanceId);
        if (instance == null || !instance.isValid()) {
            return false;
        }
        int before = instance.currentSectionIndex();
        if (withEvents) {
            instance.advanceTo(position);
        } else {
            instance.setPosition(position);
        }
        int after = instance.currentSectionIndex();
        if (after != before && after >= 0) {
            // Never `looped`: that names a link pointing at its own section, and a move between
            // two different sections is by definition not one.
            queueSectionChanged(instance, instance.montage().sectionName(after), false);
        }
        version++;
        return true;
    }

    /**
     * Fires, for an instance just played at a record's position, what the authority's crossed on its way there from
     * {@code from} ({@link MontageInstance#crossSince}). The playhead, and any travel anchored at it, stays put.
     */
    void crossSince(int instanceId, float from) {
        MontageInstance instance = instance(instanceId);
        if (instance != null && instance.isValid()) {
            instance.crossSince(from);
        }
    }

    public boolean setPlayRateOf(int instanceId, float playRate) {
        MontageInstance instance = instance(instanceId);
        if (instance == null || !instance.isValid()) {
            return false;
        }
        applyPlayRate(instance, playRate);
        version++;
        return true;
    }

    /** Links section {@code from} to section {@code to} by index; {@code -1} clears the link. */
    public boolean setNextSectionOf(int instanceId, int from, int to) {
        MontageInstance instance = instance(instanceId);
        if (instance == null || !instance.isValid() || !instance.setNextSectionId(from, to)) {
            return false;
        }
        version++;
        return true;
    }

    /** {@code StopAllMontagesByGroupName}: every instance of the group, stopping ones included. */
    private void stopAllInGroup(String group, MontageBlend blendOut) {
        for (int i = instances.size() - 1; i >= 0; i--) {
            MontageInstance instance = instances.get(i);
            if (instance.isValid() && instance.montage().group().equals(group)) {
                instance.stop(blendOut, true);
                version++;
            }
        }
    }

    /**
     * {@code Montage_Stop}: blend out the active instance of {@code montage}, or every active one
     * for null. {@code blendOutTime < 0} means the montage's own.
     */
    public void stop(float blendOutTime, @Nullable Montage montage) {
        stop(blendOutTime, montage, "");
    }

    /** {@link #stop(float, Montage)}, the montage named by the reference it was resolved from too — see {@link #plays}. */
    public void stop(float blendOutTime, @Nullable Montage montage, String ref) {
        if (montage == null) {
            for (int i = instances.size() - 1; i >= 0; i--) {
                MontageInstance instance = instances.get(i);
                if (instance.isActive()) {
                    instance.stop(blendOutTime, true);
                    version++;
                }
            }
            return;
        }
        MontageInstance instance = activeInstance(montage, ref);
        if (instance != null) {
            instance.stop(blendOutTime, true);
            version++;
        }
    }

    /**
     * Keeps a play out of what a question that names no montage is about, and a jump that names none steers: see
     * {@link MontageInstance#isAside}. Stopping or slowing with none named means every play, this one too.
     */
    public void setAside(int instanceId) {
        MontageInstance instance = instance(instanceId);
        if (instance != null) {
            instance.aside();
        }
    }

    /** Stop one instance by id — what a rejected prediction does. */
    public boolean stopInstance(int instanceId, float blendOutTime) {
        MontageInstance instance = instance(instanceId);
        if (instance == null || !instance.isActive()) {
            return false;
        }
        instance.stop(blendOutTime, true);
        version++;
        return true;
    }

    /**
     * {@code Montage_Pause} / {@code Montage_Resume}. Steering, like every other call here, so the authority publishes
     * it, and its copies pause and resume with it ({@code MontageReplication.Record#paused}) — all but the client
     * steering the body, for a play it predicted: that one takes nothing from the authority's records.
     */
    public void setPaused(boolean paused, @Nullable Montage montage) {
        MontageInstance instance = target(montage);
        if (instance != null) {
            setPaused(instance, paused);
        }
    }

    /** {@link #setPaused(boolean, Montage)} for one instance by id: what a copy does on its authority's word. */
    public boolean setPausedOf(int instanceId, boolean paused) {
        MontageInstance instance = instance(instanceId);
        if (instance == null || !instance.isValid()) {
            return false;
        }
        setPaused(instance, paused);
        return true;
    }

    private void setPaused(MontageInstance instance, boolean paused) {
        if (paused) {
            instance.pause();
        } else {
            instance.resume();
        }
        version++;
    }

    /** {@code Montage_JumpToSection}: to its start, or to its end when playing backwards. */
    public boolean jumpToSection(String section, @Nullable Montage montage) {
        return jumpToSection(section, montage, false);
    }

    /**
     * The same, {@code predicted} when this copy is jumping ahead of the authority it is about to
     * ask: the jump is then held against the authority's older records until one arrives at the
     * same section — see {@link MontageInstance#isSectionPredicted()}.
     */
    public boolean jumpToSection(String section, @Nullable Montage montage, boolean predicted) {
        return jumpToSection(section, montage, "", predicted);
    }

    /** The same, the montage named by the reference it was resolved from too — see {@link #plays}. */
    public boolean jumpToSection(String section, @Nullable Montage montage, String ref, boolean predicted) {
        MontageInstance instance = target(montage, ref);
        boolean jumped = instance != null && instance.jumpToSection(section, instance.playRate() < 0f);
        if (jumped) {
            version++;
            if (predicted) {
                instance.markSectionPredicted();
            }
        }
        return jumped;
    }

    /** {@code Montage_SetNextSection}. */
    public boolean setNextSection(String from, String to, @Nullable Montage montage) {
        return setNextSection(from, to, montage, 0);
    }

    /**
     * The same, made ahead of the authority this copy has asked to do the same under the prediction key
     * {@code heldUnder}: the link is held against the authority's older records until the key is settled — see
     * {@link MontageInstance#isLinkHeld}. 0 holds nothing.
     */
    public boolean setNextSection(String from, String to, @Nullable Montage montage, int heldUnder) {
        return link(from, to, montage, "", heldUnder, false);
    }

    /**
     * {@link #setNextSection(String, String, Montage)}, the montage named by its reference too, and {@code predicted}
     * when this copy changes the link ahead of the authority with no prediction key to hold it under — the copy
     * steering the body, from a script. The link is then held against the authority's records until one agrees, as a
     * predicted {@link #jumpToSection(String, Montage, String, boolean) jump} is; see
     * {@link MontageInstance#isLinkHeld}.
     */
    public boolean setNextSection(String from, String to, @Nullable Montage montage, String ref, boolean predicted) {
        return link(from, to, montage, ref, 0, predicted);
    }

    private boolean link(
            String from, String to, @Nullable Montage montage, String ref, int heldUnder, boolean predicted) {
        MontageInstance instance = target(montage, ref);
        boolean linked = instance != null && instance.setNextSection(from, to);
        if (linked) {
            version++;
            int section = instance.montage().sectionIndex(from);
            instance.holdLink(section, heldUnder);
            if (predicted) {
                instance.predictLink(section);
            }
        }
        return linked;
    }

    /**
     * {@code Montage_SetPlayRate}: the named montage's active instance, or for null every active one,
     * as Unreal's does ("If no Montage reference, do it on all active ones").
     *
     * <p>Null is the only case where this differs from its neighbours: {@link #setPosition} and
     * {@link #position} answer for one instance, because a position is a place in one montage. A rate
     * is a multiplier and applies to as many as are running — a character playing an upper-body and a
     * full-body montage in slow motion means both.
     *
     * @return whether anything was set at all
     */
    public boolean setPlayRate(float playRate, @Nullable Montage montage) {
        return setPlayRate(playRate, montage, 0);
    }

    /**
     * The same, made ahead of the authority this copy has asked to do the same under the prediction key
     * {@code heldUnder}: the rate is held against the authority's older records until the key is settled — see
     * {@link MontageInstance#isRateHeld}. 0 holds nothing.
     */
    public boolean setPlayRate(float playRate, @Nullable Montage montage, int heldUnder) {
        return rate(playRate, montage, "", heldUnder, false);
    }

    /**
     * {@link #setPlayRate(float, Montage)}, the montage named by its reference too, and {@code predicted} as
     * {@link #setNextSection(String, String, Montage, String, boolean)} is: the rate held against the authority's
     * records until one agrees.
     */
    public boolean setPlayRate(float playRate, @Nullable Montage montage, String ref, boolean predicted) {
        return rate(playRate, montage, ref, 0, predicted);
    }

    private boolean rate(float playRate, @Nullable Montage montage, String ref, int heldUnder, boolean predicted) {
        if (montage != null) {
            MontageInstance instance = target(montage, ref);
            if (instance == null) {
                return false;
            }
            applyPlayRate(instance, playRate);
            version++;
            instance.holdRate(heldUnder);
            if (predicted) {
                instance.predictRate();
            }
            return true;
        }
        boolean any = false;
        // Collected and told afterwards rather than per instance: a listener may play, stop or
        // re-anchor a montage from this, and doing that while walking `instances` is a modification
        // under the iterator.
        List<MontageInstance> changed = null;
        for (MontageInstance instance : instances) {
            if (instance.isActive()) {
                if (differentRate(instance, playRate)) {
                    (changed == null ? changed = new ArrayList<>() : changed).add(instance);
                }
                instance.setPlayRate(playRate);
                instance.holdRate(heldUnder);
                if (predicted) {
                    instance.predictRate();
                }
                any = true;
            }
        }
        if (changed != null) {
            for (MontageInstance instance : changed) {
                tellPlayRateChanged(instance, playRate);
            }
        }
        if (any) {
            version++;
        }
        return any;
    }

    /**
     * Sets one instance's rate and tells the listeners when it is a different one.
     *
     * <p>Only on a change, which is what makes it safe to listen to: a script that writes the same rate
     * every tick would otherwise re-anchor the travel every tick — not wrong, but it marks the mover's
     * state dirty each time. Compared against an epsilon rather than {@code !=}: a rate arrived at by
     * arithmetic can differ in its last bit and mean the same thing.
     */
    private void applyPlayRate(MontageInstance instance, float playRate) {
        boolean changed = differentRate(instance, playRate);
        instance.setPlayRate(playRate);
        if (changed) {
            tellPlayRateChanged(instance, playRate);
        }
    }

    private static boolean differentRate(MontageInstance instance, float playRate) {
        return Math.abs(instance.playRate() - playRate) > PLAY_RATE_EPSILON;
    }

    /** Below this two rates are the same rate — a millionth, which no author types. */
    private static final float PLAY_RATE_EPSILON = 1e-6f;

    private void tellPlayRateChanged(MontageInstance instance, float playRate) {
        for (MontageListener listener : listeners.toArray(new MontageListener[0])) {
            listener.onMontagePlayRateChanged(instance, playRate);
        }
    }

    /**
     * {@code Montage_GetPlayRate}: the rate of the named montage's instance, or of the current one;
     * 0 when it is not playing, as Unreal answers.
     *
     * <p>Unreal also has {@code Montage_GetEffectivePlayRate}, which multiplies in the asset's own
     * {@code RateScale}. A montage here has no such constant — the rate a play was made with is the
     * whole of it — so the two would be the same number and only one exists.
     */
    public float playRate(@Nullable Montage montage) {
        return playRate(montage, "");
    }

    /** {@link #playRate(Montage)}, the montage named by its reference too. */
    public float playRate(@Nullable Montage montage, String ref) {
        MontageInstance instance = target(montage, ref);
        return instance == null ? 0f : instance.playRate();
    }

    /** {@code Montage_SetPosition}. */
    public boolean setPosition(float position, @Nullable Montage montage) {
        return setPosition(position, montage, "");
    }

    /** {@link #setPosition(float, Montage)}, the montage named by its reference too. */
    public boolean setPosition(float position, @Nullable Montage montage, String ref) {
        MontageInstance instance = target(montage, ref);
        // through setPositionOf: a move into another section is announced like any other, which is what re-anchors
        // the root-motion travel; set silently, the body stood still under a lunge played from the new section
        return instance != null && setPositionOf(instance.instanceId(), position, false);
    }

    /** {@code Montage_GetPosition}: 0 when nothing matches. */
    public float position(@Nullable Montage montage) {
        return position(montage, "");
    }

    /** {@link #position(Montage)}, the montage named by its reference too. */
    public float position(@Nullable Montage montage, String ref) {
        MontageInstance instance = target(montage, ref);
        return instance == null ? 0f : instance.position();
    }

    /**
     * {@code Montage_IsPlaying}: for null, whether any instance is active and playing, so one blending out is not
     * counted, named or not.
     */
    public boolean isPlaying(@Nullable Montage montage) {
        return isPlaying(montage, "");
    }

    /** {@link #isPlaying(Montage)}, the montage named by its reference too. */
    public boolean isPlaying(@Nullable Montage montage, String ref) {
        if (montage == null) {
            for (MontageInstance instance : instances) {
                if (instance.isActive() && instance.isPlaying() && !instance.isAside()) {
                    return true;
                }
            }
            return false;
        }
        MontageInstance instance = activeInstance(montage, ref);
        return instance != null && instance.isPlaying();
    }

    /** {@code Montage_IsActive}. */
    public boolean isActive(@Nullable Montage montage) {
        return isActive(montage, "");
    }

    /** {@link #isActive(Montage)}, the montage named by its reference too. */
    public boolean isActive(@Nullable Montage montage, String ref) {
        if (montage == null) {
            for (MontageInstance instance : instances) {
                if (instance.isActive() && !instance.isAside()) {
                    return true;
                }
            }
            return false;
        }
        return activeInstance(montage, ref) != null;
    }

    /**
     * Whether an instance of {@code montage} is still around at all, a blending-out one included —
     * the whole of what separates this from {@link #isActive}.
     *
     * <p>Unreal has no such question, because nothing there needs one: {@code Montage_IsActive} and
     * {@code Montage_IsPlaying} both go through {@code GetActiveInstanceForMontage}, which passes over
     * an instance told to stop. This exists for {@code MontageRootMotionMove}, which ends itself when
     * its montage has gone, and for which "told to stop" is too early a moment to agree on: the two
     * ends of a connection advance their montages on different clocks (a client's on the frame, a
     * server's on the tick, doc 24 §4.3), so they reach a blend-out a fraction of a tick apart, and a
     * travel that ended on different ticks on the two ends disagrees about where the body is — a
     * correction. An instance's existence is what {@link MontageReplication} lists, and by the time
     * one is gone the montage's own exit has long since been delivered.
     */
    public boolean hasInstanceOf(@Nullable Montage montage) {
        if (montage == null) {
            for (MontageInstance instance : instances) {
                if (!instance.isAside()) {
                    return true;
                }
            }
            return false;
        }
        for (int i = instances.size() - 1; i >= 0; i--) {
            if (plays(instances.get(i), montage, "")) {
                return true;
            }
        }
        return false;
    }

    /** {@code Montage_GetCurrentSection}: empty when nothing matches. */
    public String currentSection(@Nullable Montage montage) {
        return currentSection(montage, "");
    }

    /** {@link #currentSection(Montage)}, the montage named by its reference too. */
    public String currentSection(@Nullable Montage montage, String ref) {
        MontageInstance instance = target(montage, ref);
        return instance == null ? "" : instance.currentSection();
    }

    // ---- one play following another (Unreal's MontageSync) ----

    /**
     * Has the active play of {@code follower} here follow the active play of {@code leader} on {@code leaderPlayer}:
     * its position, rate and next section, each time this player advances, until either ends or
     * {@link #syncStopFollowing} — two plays of different montages kept in step, a body's and a weapon's. Both must be
     * playing already; a play follows one leader, a leader may have several.
     *
     * @return whether both were playing, so the two now follow
     * @implNote Unreal's {@code UAnimInstance::MontageSync_Follow}. Its frame counter is {@link #setSyncFrame}.
     */
    public boolean syncFollow(
            Montage follower, String followerRef, MontagePlayer leaderPlayer, Montage leader, String leaderRef) {
        MontageInstance mine = activeInstance(follower, followerRef);
        MontageInstance theirs = leaderPlayer.activeInstance(leader, leaderRef);
        if (mine == null || theirs == null) {
            return false;
        }
        mine.syncFollow(theirs);
        return true;
    }

    /**
     * The active play of {@code follower} stops following; it keeps the position and rate it has.
     *
     * @implNote Unreal's {@code UAnimInstance::MontageSync_StopFollowing}.
     */
    public void syncStopFollowing(Montage follower, String followerRef) {
        MontageInstance mine = activeInstance(follower, followerRef);
        if (mine != null) {
            mine.syncStopFollowing();
        }
    }

    private long syncFrame;

    /**
     * The frame the next {@link #advance} belongs to, set by whoever advances this player, on one clock for every
     * player of a side: a follower tells by it whether its leader has advanced this frame yet. Unreal's
     * {@code GFrameCounter}.
     */
    public void setSyncFrame(long frame) {
        syncFrame = frame;
    }

    long syncFrame() {
        return syncFrame;
    }

    /** {@code GetActiveInstanceForMontage}: the most recently played active instance of it. */
    @Nullable
    public MontageInstance activeInstance(Montage montage) {
        return activeInstance(montage, "");
    }

    /** {@link #activeInstance(Montage)}, the montage named by the reference it was resolved from too. */
    @Nullable
    public MontageInstance activeInstance(Montage montage, String ref) {
        for (int i = instances.size() - 1; i >= 0; i--) {
            MontageInstance instance = instances.get(i);
            if (instance.isActive() && plays(instance, montage, ref)) {
                return instance;
            }
        }
        return null;
    }

    /**
     * Whether {@code instance} plays the montage a caller names: the same object, or the same asset.
     *
     * <p>The same asset is the reference both were resolved from, when both have one. Identity alone is not enough:
     * the library hands out a new object for an asset whenever it is saved over, so after an author saves a montage an
     * entity is playing, Is Playing / Stop / Get Position would quietly answer about nothing.
     *
     * <p>Only where either side has no reference (a play by object, a caller that named none) is the asset's Name
     * compared, and every new montage is called "Montage": by name, stopping one unrenamed montage stopped another.
     */
    private static boolean plays(MontageInstance instance, Montage wanted, String wantedRef) {
        Montage playing = instance.montage();
        if (playing == wanted) {
            return true;
        }
        String playedRef = instance.assetRef();
        if (!playedRef.isEmpty() && wantedRef != null && !wantedRef.isEmpty()) {
            return playedRef.equals(wantedRef);
        }
        return !wanted.name().isEmpty() && wanted.name().equals(playing.name());
    }

    @Nullable
    public MontageInstance instance(int instanceId) {
        for (MontageInstance instance : instances) {
            if (instance.instanceId() == instanceId) {
                return instance;
            }
        }
        return null;
    }

    /**
     * Every instance not yet let go. One that terminated stays until the end of the next {@link #advance} (or
     * {@link #terminateAll}), so the listeners that advance calls see it too; {@link MontageInstance#isValid} tells.
     */
    public List<MontageInstance> instances() {
        return instances;
    }

    /** null → the first active instance, else the active instance of that montage. */
    @Nullable
    private MontageInstance target(@Nullable Montage montage) {
        return target(montage, "");
    }

    @Nullable
    private MontageInstance target(@Nullable Montage montage, String ref) {
        if (montage != null) {
            return activeInstance(montage, ref);
        }
        for (MontageInstance instance : instances) {
            if (instance.isActive() && !instance.isAside()) {
                return instance;
            }
        }
        return null;
    }

    // ---- per frame ----

    /**
     * {@code UpdateMontage}: every instance's weight, then every instance's advance, then the
     * queued events in Unreal's order, then the terminated instances are let go.
     */
    public void advance(float deltaSeconds) {
        for (int i = 0; i < instances.size(); i++) {
            instances.get(i).updateWeight(deltaSeconds);
        }
        for (int i = 0; i < instances.size(); i++) {
            MontageInstance instance = instances.get(i);
            if (!instance.weighed()) {
                // Started from inside this advance (a branching point's handler playing the next swing), after the
                // weights above: weighed now, as a play made between frames is before its first step. At weight 0
                // that step's notifies, those at its very start among them, fell under every weight threshold.
                // Unreal advances such a play at NotifyWeight 0 and drops them; ours fires what sits at a start.
                instance.updateWeight(deltaSeconds);
            }
            instance.syncPreUpdate();
            instance.advance(deltaSeconds);
            instance.syncPostUpdate();
        }
        if (!blendingOut.isEmpty() || !ended.isEmpty() || !sectionChanged.isEmpty()) {
            version++; // an auto blend-out, an ending, a section boundary: a record would read differently
        }
        flushEvents();
        if (instances.removeIf(instance -> !instance.isValid())) {
            version++;
        }
        if (rootMotionInstance != null && !rootMotionInstance.isValid()) {
            rootMotionInstance = null;
        }
        // Cleared after the advance that read it, so what the graph writes during this frame's
        // update is what the next advance sees. A stale entry is worse than none: a slot whose
        // node stopped being updated — a state machine branch went inactive, a rebuilt graph no
        // longer has it — would keep queueing its segments' notifies for ever.
        slotRelevance.clear();
    }

    /**
     * Ends everything now — the component is going away or the preview was reset. Active
     * branching-point windows end as not reached; every listener hears ended.
     *
     * <p>A round at a time, not one pass: {@link #flushEvents} delivers {@code onMontageEnded}
     * synchronously, and a listener is allowed to {@link #play} from it (a script's On Blend Out
     * starting the next montage). Clearing the list unconditionally dropped that instance without
     * terminating it: no ended event of its own, and its branching-point windows left open for ever
     * on a player nothing will advance again.
     */
    public void terminateAll() {
        if (!instances.isEmpty()) {
            version++; // the copies must hear that everything ended, as they hear a stop
        }
        for (int round = 0; round < MAX_TERMINATE_ROUNDS && !instances.isEmpty(); round++) {
            for (int i = instances.size() - 1; i >= 0; i--) {
                instances.get(i).terminate();
            }
            flushEvents();
            instances.removeIf(instance -> !instance.isValid());
        }
        if (!instances.isEmpty()) {
            LOGGER.warn(
                    "[es] terminateAll gave up after {} rounds with {} montage(s) still playing — "
                            + "a listener keeps starting another one from onMontageEnded",
                    MAX_TERMINATE_ROUNDS,
                    instances.size());
            instances.clear();
        }
        rootMotionInstance = null;
        notifyQueue.reset();
        // And the named windows. The terminations above close them one by one (each END decrements the
        // count), so on every ordinary path this is already empty. The give-up branch above drops
        // instances without terminating them, and a count left standing would make isWindowOpen answer
        // yes for ever — a character permanently interruptible with nothing playing. This keeps
        // "every way a montage can stop closes its windows" true on that path too.
        openWindows.clear();
    }

    /** {@code UpdateMontageEvaluationData}: what the worker reads — instances with any weight. */
    public void snapshotForEvaluation() {
        evalCount = 0;
        for (int i = 0; i < instances.size(); i++) {
            MontageInstance instance = instances.get(i);
            if (!instance.isValid() || instance.weight() <= MontageInstance.ZERO_WEIGHT) {
                continue;
            }
            if (evalCount == evalStates.length) {
                MontageEvalState[] grown = new MontageEvalState[evalStates.length * 2];
                System.arraycopy(evalStates, 0, grown, 0, evalStates.length);
                evalStates = grown;
            }
            if (evalStates[evalCount] == null) {
                evalStates[evalCount] = new MontageEvalState();
            }
            evalStates[evalCount++].set(instance);
            instance.noteSnapshotted();
        }
    }

    public int evalCount() {
        return evalCount;
    }

    public MontageEvalState evalState(int index) {
        return evalStates[index];
    }

    /**
     * Hands out what the instances' sub-steps accumulated since the last call, and clears it: the
     * displacement in the root's heading where the first sub-step began, and the turn
     * ({@link MontageRootMotion#accumulate}). Unweighted — Unreal applies a montage's root motion at
     * full strength.
     *
     * @return whether anything was accumulated
     */
    public boolean consumeRootMotion(float[] dest) {
        boolean any = rootMotion[0] != 0f || rootMotion[1] != 0f || rootMotion[2] != 0f || rootMotion[3] != 0f;
        System.arraycopy(rootMotion, 0, dest, 0, 4);
        rootMotion[0] = rootMotion[1] = rootMotion[2] = rootMotion[3] = 0f;
        return any;
    }

    // ---- what instances call back into ----

    /**
     * Said once per montage-and-clip, when it happens: a segment whose clip the resolver has nothing
     * for poses the bind pose and offers no root motion, and without a log line that is "the montage
     * plays but the body does not move" with nothing to go on.
     */
    void clipMissing(Montage montage, String clipName) {
        String key = montage.name() + " -> " + clipName;
        if (loggedMissingClips.add(key)) {
            LOGGER.warn(
                    "[es] montage '{}' plays a clip the library cannot resolve: '{}' — that segment poses nothing",
                    montage.name(),
                    clipName);
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(MontagePlayer.class);

    void queueBlendingOut(MontageInstance instance, boolean interrupted) {
        blendingOut.add(new Object[] {instance, interrupted});
    }

    void queueBlendedIn(MontageInstance instance) {
        blendedIn.add(instance);
    }

    void queueSectionChanged(MontageInstance instance, String section, boolean looped) {
        sectionChanged.add(new Object[] {instance, section, looped});
    }

    void queueEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
        ended.add(new Object[] {montage, assetRef, instanceId, interrupted});
    }

    /** {@code TriggerQueuedMontageEvents}: from copies, in order, each queue emptied first. */
    private void flushEvents() {
        if (blendingOut.isEmpty() && blendedIn.isEmpty() && sectionChanged.isEmpty() && ended.isEmpty()) {
            return;
        }
        MontageListener[] targets = listeners.toArray(new MontageListener[0]);
        Object[][] outs = blendingOut.toArray(new Object[0][]);
        blendingOut.clear();
        for (Object[] event : outs) {
            for (MontageListener listener : targets) {
                listener.onMontageBlendingOut((MontageInstance) event[0], (Boolean) event[1]);
            }
        }
        MontageInstance[] ins = blendedIn.toArray(new MontageInstance[0]);
        blendedIn.clear();
        for (MontageInstance instance : ins) {
            for (MontageListener listener : targets) {
                listener.onMontageBlendedIn(instance);
            }
        }
        Object[][] sections = sectionChanged.toArray(new Object[0][]);
        sectionChanged.clear();
        for (Object[] event : sections) {
            for (MontageListener listener : targets) {
                listener.onMontageSectionChanged((MontageInstance) event[0], (String) event[1], (Boolean) event[2]);
            }
        }
        Object[][] ends = ended.toArray(new Object[0][]);
        ended.clear();
        for (Object[] event : ends) {
            for (MontageListener listener : targets) {
                listener.onMontageEnded((Montage) event[0], (String) event[1], (Integer) event[2], (Boolean) event[3]);
            }
        }
    }

    /**
     * What a Montage Notify calls to reach the listeners — Unreal's
     * {@code OnPlayMontageNotifyBegin / End} broadcast ({@code UAnimNotify_PlayMontageNotify} and its
     * {@code Window}).
     *
     * @param name the notify's own name field, which is what a Play Montage node's pins report
     */
    public void broadcastMontageNotify(NotifyFire fire, String name, boolean begin) {
        int instanceId = fire.ref().montageInstanceId();
        // Before the listeners, not after: a handler may ask whether it is inside the window it was
        // just told about, and the answer has to be yes.
        //
        // Counted off the phase, not off `begin`. Two notify types broadcast through here and only one
        // is a window: `Montage Notify` is an instant — Unreal's OnPlayMontageNotifyBegin, with no End
        // to answer it — and `begin` is true for that one crossing. Counted as an open, its name would
        // stay open for the rest of the entity's life, and `Montage In Window` would answer yes for ever
        // about a name an author happened to reuse. A state notify's begin and end carry BEGIN and END;
        // a point notify carries POINT and opens nothing. Reading the delivery keeps the invariant
        // above true by construction rather than by every caller remembering.
        if (!name.isEmpty()) {
            if (fire.phase() == NotifyPhase.BEGIN) {
                openWindows.merge(name, 1, Integer::sum);
            } else if (fire.phase() == NotifyPhase.END) {
                openWindows.compute(name, (key, count) -> count == null || count <= 1 ? null : count - 1);
            }
        }
        for (MontageListener listener : listeners.toArray(new MontageListener[0])) {
            if (begin) {
                listener.onMontageNotifyBegin(instanceId, name, fire);
            } else {
                listener.onMontageNotifyEnd(instanceId, name, fire);
            }
        }
    }

    /**
     * Whether a named window of any montage playing here is open.
     *
     * <p>What "may this be interrupted now" is asked with: a montage marks the part of itself that can
     * be cut short with a named window, and whatever reads it decides what may cut in. That split is
     * deliberate and is the one Unreal makes too: the engine has {@code Montage_Stop} and a
     * {@code bInterrupted} flag on the way out, and no notion of when a montage is willing to be
     * stopped (no interrupt or cancel window anywhere in it); in GAS the ability decides, by holding a
     * blocking tag for as long as it will not be cancelled. Here the graph decides, and this is what it
     * reads.
     *
     * <p>An empty name answers false: a graph that lost its window's name should do nothing rather than
     * everything.
     */
    public boolean isWindowOpen(String name) {
        return !name.isEmpty() && openWindows.containsKey(name);
    }

    /**
     * {@code HandleEvents}' queued half: the montage's own track over the step, then every
     * relevant slot's segment clips over the same step in their own time.
     *
     * @param placed whether the playhead was put at {@code previousTrackPos} rather than moved there:
     *               the points sitting exactly there are crossed too — on the montage's track, and in
     *               the clip of the segment it was put in ({@code Clip.collectNotifies})
     */
    void collectQueuedNotifies(
            MontageInstance instance, float previousTrackPos, float currentTrackPos, boolean placed) {
        Montage montage = instance.montage();
        if (montage.notifyCount() > 0) {
            collectingFor = instance;
            Clip.collectNonLooping(
                    montage.notifies(), previousTrackPos, currentTrackPos, montage.length(), placed, ownTrack);
            collectingFor = null;
        }
        for (int s = 0; s < montage.slotTrackCount(); s++) {
            MontageSlotTrack track = montage.slotTrack(s);
            if (!isSlotRelevant(track.slot(), instance)) {
                continue;
            }
            List<MontageSegment> segments = track.segments();
            for (int i = 0; i < segments.size(); i++) {
                Clip clip = instance.clip(s, i);
                if (clip == null || clip.notifyCount() == 0) {
                    continue;
                }
                MontageSegment segment = segments.get(i);
                // the first piece of the segment the playhead was put in starts where it was put
                boolean[] placedHere = {
                    placed && segment.startPos() <= previousTrackPos && previousTrackPos <= segment.endPos()
                };
                forEachAnimPiece(segment, previousTrackPos, currentTrackPos, (from, to) -> {
                    notifyQueue.collectFrom(
                            clip, from, to, false, instance.notifyWeight(), true, instance.instanceId(), placedHere[0]);
                    placedHere[0] = false;
                });
            }
        }
    }

    /**
     * {@code ExtractRootMotionFromTrackRange}: the first slot track only, segments whose clip
     * enables root motion, each lap piece as one delta.
     */
    void accumulateRootMotion(MontageInstance instance, float previousTrackPos, float currentTrackPos) {
        MontageRootMotion.accumulate(
                instance.montage(), instance.firstTrackClips(), previousTrackPos, currentTrackPos, rootMotion, scratch);
    }

    interface PieceVisitor {
        void piece(float animFrom, float animTo);
    }

    /**
     * {@code FAnimSegment::GetAnimNotifiesFromTrackPositions}' walk, shared with root motion: the
     * part of a track step that lies on {@code segment}, as one or more pieces of clip time,
     * one per lap, each in the direction the clip is being played. A step that did not move yields
     * one empty piece at the playhead — what keeps notify states alive while paused.
     */
    static void forEachAnimPiece(
            MontageSegment segment, float previousTrackPos, float currentTrackPos, PieceVisitor visitor) {
        boolean trackBackwards = previousTrackPos > currentTrackPos;
        boolean zeroDelta = previousTrackPos == currentTrackPos;
        float segmentStart = segment.startPos();
        float segmentEnd = segment.endPos();
        boolean overlaps;
        if (zeroDelta) {
            overlaps = segment.isInRange(currentTrackPos);
        } else if (trackBackwards) {
            overlaps = currentTrackPos < segmentEnd && previousTrackPos > segmentStart;
        } else {
            overlaps = previousTrackPos < segmentEnd && currentTrackPos > segmentStart;
        }
        if (!overlaps) {
            return;
        }
        float from = Math.max(segmentStart, Math.min(previousTrackPos, segmentEnd));
        float to = Math.max(segmentStart, Math.min(currentTrackPos, segmentEnd));
        float animStart = segment.animStart();
        float animEnd = segment.animEnd();
        float rate = segment.validPlayRate();
        float animPos = Math.max(animStart, Math.min(segment.convertTrackPosToAnimPos(from), animEnd));
        float trackTimeToGo = Math.abs(to - from);
        boolean animBackwards = trackBackwards ^ (rate < 0f);
        float resetStart = animBackwards ? animEnd : animStart;
        float endPoint = animBackwards ? animStart : animEnd;
        float signedRate = animBackwards ? -Math.abs(rate) : Math.abs(rate);
        for (int lapsLeft = Math.max(segment.loopCount(), 1);
                lapsLeft > 0 && (trackTimeToGo > 0f || zeroDelta);
                lapsLeft--) {
            float trackTimeToEnd = Math.abs(endPoint - animPos) / Math.abs(rate);
            if (zeroDelta || trackTimeToGo < trackTimeToEnd) {
                visitor.piece(animPos, animPos + trackTimeToGo * signedRate);
                return;
            }
            visitor.piece(animPos, endPoint);
            trackTimeToGo -= trackTimeToEnd;
            animPos = resetStart;
        }
    }
}
