package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What one update's players crossed, filtered at the moment of crossing — Unreal's
 * {@code FAnimNotifyQueue} ({@code AnimNotifyQueue.h}, filtering at {@code AnimNotifyQueue.cpp:53-78}).
 *
 * <p><b>Filled on whatever thread the update runs on, drained on the game thread.</b> That is the
 * whole design: the tree walk that finds a crossing may be on a worker, and a notify may spawn a
 * particle or deal damage, so the crossing is recorded here and the notify is called later, once
 * the frame has joined — see {@link NotifyDispatcher}. Nothing here is synchronised because the
 * two halves are never concurrent: the queue belongs to one instance, the update fills it, the
 * dispatch that reads it runs after the update's join and before the next update's clear.
 *
 * <p><b>Filtering happens here, not at dispatch</b>, exactly where Unreal puts it: a notify that
 * fails a check never reaches the game thread at all. The checks, in Unreal's order —
 *
 * <ol>
 *   <li>a sync-group <b>follower</b> is skipped unless the event says {@code triggerOnFollower};</li>
 *   <li>a <b>dedicated server</b> skips events that opted out of it;</li>
 *   <li>the source's <b>weight</b> has to reach the event's threshold;</li>
 *   <li>an instant rolls its <b>chance</b>; a state never does.</li>
 * </ol>
 *
 * <p><b>A state is queued once per update</b> however many players crossed it ({@code AddUnique},
 * {@code AnimNotifyQueue.cpp:73}) — two players on the same clip are one active state, not two.
 * "The same" is {@link NotifyRef#sameWindow}.
 */
public final class NotifyQueue implements NotifyCollector {

    private final List<NotifyRef> refs = new ArrayList<>();
    private boolean dedicatedServer;
    // what collectFrom binds for the crossings it is about to receive — one set of fields rather
    // than a lambda per player per update
    private Object source;
    private String sourceName = "";
    private float weight;
    private boolean sourceIsLeader;
    private int montageInstanceId;

    /** Tells the queue it is on a dedicated server, so events that opted out are dropped. */
    public void setDedicatedServer(boolean dedicatedServer) {
        this.dedicatedServer = dedicatedServer;
    }

    public boolean isDedicatedServer() {
        return dedicatedServer;
    }

    /** Forgets everything. The update calls this as it opens; the dispatcher as it finishes. */
    public void reset() {
        refs.clear();
    }

    public boolean isEmpty() {
        return refs.isEmpty();
    }

    public int size() {
        return refs.size();
    }

    /** What is queued, in crossing order. Read by the dispatcher and by tests; never held. */
    public List<NotifyRef> refs() {
        return refs;
    }

    /**
     * Collects a clip's crossings over {@code (prev, cur]} straight into this queue.
     *
     * <p>The rule for what counts as crossed is the clip's own ({@code Clip.collectNotifies}), so a
     * graph player, a blend-space sample and the editor's single-clip preview cannot disagree about
     * when a footstep fires.
     *
     * @param clip              the source; must carry at least one notify or this returns at once
     * @param prev              the raw, monotonic playhead before this update
     * @param cur               the raw playhead after it
     * @param loop              whether the source is cycling — the player's word, which may override the clip's
     * @param weight            the source's share of the final pose this update
     * @param sourceIsLeader    whether the source leads its sync group (or is in none)
     * @param montageInstanceId which montage play this is for, or {@code 0}
     */
    public void collectFrom(
            Clip clip,
            float prev,
            float cur,
            boolean loop,
            float weight,
            boolean sourceIsLeader,
            int montageInstanceId) {
        collectFrom(clip, prev, cur, loop, weight, sourceIsLeader, montageInstanceId, false);
    }

    /**
     * The same for the first update after the playhead was <b>placed</b> at {@code prev} — a play, a
     * scrub, a jump — which also takes the points sitting exactly there ({@code Clip.collectNotifies}).
     */
    public void collectFrom(
            Clip clip,
            float prev,
            float cur,
            boolean loop,
            float weight,
            boolean sourceIsLeader,
            int montageInstanceId,
            boolean placed) {
        if (clip.notifyCount() == 0) {
            return;
        }
        this.source = clip;
        this.sourceName = clip.name();
        this.weight = weight;
        this.sourceIsLeader = sourceIsLeader;
        this.montageInstanceId = montageInstanceId;
        clip.collectNotifies(prev, cur, loop, placed, this);
    }

    /** One crossing, from {@link #collectFrom}'s bound source. Public because it is the collector. */
    @Override
    public void accept(NotifyEvent event, float atTime, boolean reachedEnd) {
        add(event, source, sourceName, weight, atTime, reachedEnd, sourceIsLeader, montageInstanceId);
    }

    /**
     * One crossing with everything stated. The filters live here; {@link #accept} is a thin call.
     */
    public void add(
            NotifyEvent event,
            Object source,
            String sourceName,
            float weight,
            float atTime,
            boolean reachedEnd,
            boolean sourceIsLeader,
            int montageInstanceId) {
        if (!sourceIsLeader && !event.triggerOnFollower()) {
            return;
        }
        if (dedicatedServer && !event.triggerOnDedicatedServer()) {
            return;
        }
        if (weight < event.triggerWeightThreshold()) {
            return;
        }
        if (event.isState()) {
            // a state seen twice in one update — two players, or two laps — is one state
            for (int i = 0; i < refs.size(); i++) {
                NotifyRef existing = refs.get(i);
                if (existing.sameWindow(montageInstanceId, sourceName, event)) {
                    if (reachedEnd && !existing.reachedEnd()) {
                        // the later crossing knows more: it saw the window close
                        refs.set(i, new NotifyRef(event, source, sourceName, weight, atTime, true, montageInstanceId));
                    }
                    return;
                }
            }
        } else if (event.triggerChance() < 1f && ThreadLocalRandom.current().nextFloat() >= event.triggerChance()) {
            return;
        }
        refs.add(new NotifyRef(event, source, sourceName, weight, atTime, reachedEnd, montageInstanceId));
    }

    /**
     * Appends another queue's crossings — a montage's slot-track notifies joining the instance's,
     * or a test assembling a frame by hand. States stay unique across the two.
     */
    public void addAll(NotifyQueue other) {
        for (NotifyRef ref : other.refs) {
            if (ref.event().isState()) {
                boolean present = false;
                for (NotifyRef mine : refs) {
                    if (mine.sameWindow(ref)) {
                        present = true;
                        break;
                    }
                }
                if (present) {
                    continue;
                }
            }
            refs.add(ref);
        }
    }
}
