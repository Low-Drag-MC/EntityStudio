package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Instant effects and layered moves waiting for a frame</b> — what Unreal's state machine keeps as
 * {@code QueuedInstantEffects} and {@code QueuedLayeredMoves}, each a {@code FScheduledInstantMovementEffect}
 * or {@code FScheduledLayeredMove} carrying the frame it was issued on and the frame it is to run on
 * ({@code MoverSimulationTypes.h:81-180}).
 *
 * <p>What {@code ScheduleInstantMovementEffect} and {@code ScheduleLayeredMove} put things into: an
 * effect or a move to happen a little in the future, on a frame both ends number the same — so that
 * an effect the server scheduled as the authority, and told the client driving the body about, runs
 * on that frame on both and neither has to be corrected. Each copy's own: what this copy scheduled
 * itself, and what an authority told it of. Nothing a client schedules reaches a server.
 *
 * <h2>⭐ A correction needs nothing from here</h2>
 *
 * <p>Each entry remembers the frame it actually ran on, and stays until that frame can no longer be
 * replayed. A frame asks {@link #due} for what is due, and the answer is the same whether the frame
 * is being run for the first time or replayed: what ran on it before, plus what is waiting and has
 * come due. So a replay runs every entry again on exactly the frame it ran on, and a correction has
 * nothing to put back.
 *
 * <p>⚠️ Unreal's does it differently, and loses things: its state machine removes an entry from the
 * queue when it runs, and a rollback to before that frame restores a state without it — so an
 * effect the game thread scheduled is simply gone after a correction that reaches back past it
 * ({@code MovementModeStateMachine.cpp:582-600, 895-925}). Its rollback also drops every entry
 * issued at or after the frame rewound to, because an entry the simulation itself issued will be
 * issued again by the replay; here the same is done by making entries idempotent instead — see
 * {@link #schedule}.
 *
 * <h2>Frames that have not been numbered yet</h2>
 *
 * <p>An entry can be scheduled by delay alone, before the frame it counts from is known — a mover
 * that has never simulated, or one whose frame numbering is starting again ({@link #restart}). It is
 * pinned to a frame by the first {@link #due} after.
 */
public final class ScheduledMovementQueue {

    /** More than this waiting at once is a bug — what an authority sends arrives here too. */
    public static final int MAX_ENTRIES = 32;

    /**
     * How many frames an entry is kept for after it ran, so a replay can run it again. The longest
     * history a predicting mover keeps is shorter than this.
     */
    public static final int REPLAY_WINDOW = 128;

    private static final int NOT_YET = Integer.MIN_VALUE;

    private static final class Entry {
        final long origin;

        @Nullable
        final InstantMoveEffect effect;

        @Nullable
        final LayeredMove move;
        /** The frame to run on, or {@link #NOT_YET} while it is still counted by {@link #delay}. */
        int executeFrame;
        /** While unpinned: which frame to ask it runs on — 1 is the first. */
        int delay;
        /** The frame it ran on, or {@link #NOT_YET}. */
        int ranOn = NOT_YET;

        Entry(
                long origin,
                @Nullable InstantMoveEffect effect,
                @Nullable LayeredMove move,
                int executeFrame,
                int delay) {
            this.origin = origin;
            this.effect = effect;
            this.move = move;
            this.executeFrame = executeFrame;
            this.delay = delay;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /**
     * Schedules an effect for {@code executeFrame}.
     *
     * @param origin what identifies this scheduling, so hearing of it twice schedules it once
     * @return false when it was already scheduled or the queue is full
     */
    public boolean schedule(long origin, int executeFrame, InstantMoveEffect effect) {
        return add(new Entry(origin, effect.copy(), null, executeFrame, 0));
    }

    /** The same for a layered move. */
    public boolean schedule(long origin, int executeFrame, LayeredMove move) {
        return add(new Entry(origin, null, move.copy(), executeFrame, 0));
    }

    /**
     * Schedules an effect for the {@code frames}-th frame to ask from now — 1 is the next one — for
     * when the frame it counts from is not known yet; see the class note.
     */
    public boolean scheduleAfter(long origin, int frames, InstantMoveEffect effect) {
        return add(new Entry(origin, effect.copy(), null, NOT_YET, Math.max(1, frames)));
    }

    /** The same for a layered move. */
    public boolean scheduleAfter(long origin, int frames, LayeredMove move) {
        return add(new Entry(origin, null, move.copy(), NOT_YET, Math.max(1, frames)));
    }

    private boolean add(Entry entry) {
        // ⚠️ what is waiting, not what is kept: an entry stays REPLAY_WINDOW frames after it ran, and
        // counting those refused every schedule after the 32nd in six seconds
        if (waiting() >= MAX_ENTRIES || has(entry.origin)) {
            return false;
        }
        entries.add(entry);
        return true;
    }

    private int waiting() {
        int waiting = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).ranOn == NOT_YET) {
                waiting++;
            }
        }
        return waiting;
    }

    /** Whether something with this origin is scheduled, waiting or run. */
    public boolean has(long origin) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).origin == origin) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /**
     * Removes every <b>waiting</b> layered move carrying {@code tag} — Unreal's
     * {@code CancelFeaturesWithTag} reaches its scheduled moves, which wait in the same
     * {@code QueuedLayeredMoves} ({@code MovementModeStateMachine.cpp:760-765}). One that has run is
     * the layered group's to end; its entry stays for the replays.
     *
     * @return whether anything waiting carried it
     */
    public boolean cancelMovesWithTag(GameplayTag tag, boolean exact) {
        return entries.removeIf(
                entry -> entry.ranOn == NOT_YET && entry.move != null && entry.move.hasGameplayTag(tag, exact));
    }

    /** Whether a waiting layered move carries {@code tag} — Unreal's {@code HasFeaturesWithTag} (:799-806). */
    public boolean hasMoveWithTag(GameplayTag tag, boolean exact) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.ranOn == NOT_YET && entry.move != null && entry.move.hasGameplayTag(tag, exact)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What runs on {@code frame}, in the order it was scheduled: what ran on it before — a replay —
     * and what is waiting and has come due, which is marked as having run on it. Copies, so what a
     * frame does to them cannot reach a replay of the same frame.
     *
     * <p>"Come due" is Unreal's {@code ShouldExecuteAtFrame}: the execution frame has been reached,
     * so an entry that arrived too late for its frame runs on the first frame after it rather than
     * never.
     *
     * @param replaying whether this frame is being run again. ⚠️⚠️ Only then does what ran on it run
     *                  again: a server whose driver has gone quiet runs the body as the last request
     *                  over and over — the same frame number, and not a replay — and an entry that ran
     *                  on that request relaunched the body on every silent tick.
     */
    public void due(int frame, boolean replaying, List<InstantMoveEffect> effects, List<LayeredMove> moves) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.executeFrame == NOT_YET) {
                entry.executeFrame = frame + entry.delay - 1;
            }
            boolean runs =
                    (replaying && entry.ranOn == frame) || (entry.ranOn == NOT_YET && frame >= entry.executeFrame);
            if (!runs) {
                continue;
            }
            entry.ranOn = frame;
            if (entry.effect != null) {
                effects.add(entry.effect.copy());
            } else if (entry.move != null) {
                moves.add(entry.move.copy());
            }
        }
        forgetBefore(frame - REPLAY_WINDOW);
    }

    private void forgetBefore(int frame) {
        entries.removeIf(entry -> entry.ranOn != NOT_YET && entry.ranOn < frame);
    }

    /**
     * An authoritative state for the end of {@code frame} has arrived: everything waiting that was
     * due by then is already in it, so it is marked as having run on its frame rather than run again
     * on the first frame the correction replays.
     *
     * <p>⚠️ Without it, one arriving late together with a correction that already covers it — a lag
     * spike delivers both — ran twice: once in the server's state, once more in the replay.
     */
    public void ranThrough(int frame) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.ranOn == NOT_YET && entry.executeFrame != NOT_YET && entry.executeFrame <= frame) {
                entry.ranOn = entry.executeFrame;
            }
        }
    }

    /**
     * The frame numbering is starting again — the mover changed backend, or a server started
     * running a client's requests. What has run is forgotten, as it can no longer be replayed; what
     * is waiting keeps the wait it had left and is pinned again by the next {@link #due}.
     *
     * @param nextFrame the frame that would have come next in the old numbering
     */
    public void restart(int nextFrame) {
        entries.removeIf(entry -> entry.ranOn != NOT_YET);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.executeFrame != NOT_YET) {
                entry.delay = Math.max(1, entry.executeFrame - nextFrame + 1);
                entry.executeFrame = NOT_YET;
            }
        }
    }

    public void clear() {
        entries.clear();
    }
}
