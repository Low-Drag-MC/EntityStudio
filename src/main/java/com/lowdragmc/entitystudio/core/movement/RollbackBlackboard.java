package com.lowdragmc.entitystudio.core.movement;

import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A blackboard that rolls back with the simulation</b> — Unreal's {@code URollbackBlackboard}
 * ({@code RollbackBlackboard.h}, {@code RollbackBlackboard.cpp}): "a generic map that stores any type
 * of data for local-only access … when movement simulations roll back during a correction, this
 * blackboard also rolls back to previous values."
 *
 * <p>The other board, {@link MoverBlackboard}, forgets everything on a correction. This one keeps a
 * short history per entry, stamped with the frame each value was written on, so a correction that
 * rewinds to frame {@code N} leaves every value written before {@code N} readable and erases the
 * rest — the replay then writes them again. Nothing here is replicated or saved: it is still this
 * copy's own bookkeeping, only bookkeeping that survives being corrected.
 *
 * <h2>Entries are declared, with policies</h2>
 *
 * <p>A value can only be written to an entry {@linkplain #createEntry created} for it — Unreal's
 * {@code CreateEntry} — and the entry says how much history to keep ({@link SizingPolicy}), how long
 * a value stays readable ({@link PersistencePolicy}) and what a rollback does to it
 * ({@link RollbackPolicy}). The policies Unreal declares and has not implemented
 * ({@code FixedBackendBufferSize}, {@code LimitedTime}, {@code WritableDuringResimulation},
 * {@code LockedDuringResimulation}) are not here either.
 *
 * <h2>Three ways in, chosen by what is running</h2>
 *
 * <p>Unreal hands a simulation, a prediction and the game thread three different wrappers over the
 * same board. There is one thread here, so {@link #tryGet} and {@link #trySet} ask the board what it
 * is in the middle of instead:
 * <ul>
 *   <li><b>A simulation frame</b> ({@link #beginSimulationFrame}…{@link #endSimulationFrame}): writes
 *       go one slot ahead of what the rest of the world can see, and become visible when the frame
 *       ends — Unreal's {@code _Internal}.</li>
 *   <li><b>A prediction</b> ({@link #beginPredictionFrame}…{@link #endPrediction}): writes go to a
 *       shadow slot per entry that is thrown away when the prediction ends, and reads see it or,
 *       failing that, the committed value — Unreal's {@code _Predictive}.</li>
 *   <li><b>Neither</b>: the committed values, at the last frame that finished — Unreal's
 *       {@code _External}.</li>
 * </ul>
 *
 * <p>⚠️ Values are kept by reference — Unreal copies them in and out. A history of values is only a
 * history if nobody changes them after the fact, so <b>store values that are not changed once
 * set</b>: a record, a fresh copy.
 */
public final class RollbackBlackboard {

    /** How much history an entry keeps — Unreal's {@code EBlackboardSizingPolicy}. */
    public enum SizingPolicy {
        /** {@link EntrySettings#fixedSize} slots, at least two, rounded up to a power of two. */
        FIXED_DECLARED_SIZE,
        /**
         * One value, for one that should not change on a rollback or is only read in the frame
         * that set it. Two slots all the same, as Unreal's: one ahead for the frame in progress.
         */
        SINGLE_ENTRY
    }

    /** How long a value stays readable — Unreal's {@code EBlackboardPersistencePolicy}. */
    public enum PersistencePolicy {
        /** Until overwritten — though never by a reader at a frame before it was written. */
        FOREVER,
        /** Through the rest of the frame it was set on and the whole of the next one. */
        THROUGH_NEXT_FRAME,
        /** Through the rest of the frame it was set on. */
        CURRENT_FRAME_ONLY
    }

    /** What a rollback does to an entry — Unreal's {@code EBlackboardRollbackPolicy}. */
    public enum RollbackPolicy {
        /** Values written at or after the frame rolled back to are erased. */
        INVALIDATED_ON_ROLLBACK,
        /** The current value stands whatever is rolled back. Usually with {@link SizingPolicy#SINGLE_ENTRY}. */
        IGNORE_ROLLBACK
    }

    /**
     * Unreal's {@code URollbackBlackboard::EntrySettings}, with the three presets of its
     * {@code URollbackBlackboardLibrary} ({@code RollbackBlackboardLibrary.cpp:8-37}).
     */
    public record EntrySettings(
            SizingPolicy sizing, int fixedSize, PersistencePolicy persistence, RollbackPolicy rollback) {

        /** Unreal's defaults: a fixed size (of two), readable forever, erased by a rollback. */
        public static EntrySettings defaults() {
            return new EntrySettings(
                    SizingPolicy.FIXED_DECLARED_SIZE,
                    0,
                    PersistencePolicy.FOREVER,
                    RollbackPolicy.INVALIDATED_ON_ROLLBACK);
        }

        /**
         * For something that happens now and then and is looked back on a while later — the height
         * of a jump's apex, read on landing. Unreal's {@code MakeEventEntrySettings}.
         *
         * @param maxHistoryCount how many times it might change within the longest correction —
         *                        Unreal's guidance is a second's worth
         */
        public static EntrySettings event(int maxHistoryCount) {
            return new EntrySettings(
                    SizingPolicy.FIXED_DECLARED_SIZE,
                    maxHistoryCount,
                    PersistencePolicy.FOREVER,
                    RollbackPolicy.INVALIDATED_ON_ROLLBACK);
        }

        /**
         * For passing something from one part of a frame to a later part, and no further — what a
         * mode worked out in {@code generateMove} and wants in {@code simulate}. Unreal's
         * {@code MakeSingleFrameEntrySettings}.
         */
        public static EntrySettings singleFrame() {
            return new EntrySettings(
                    SizingPolicy.SINGLE_ENTRY,
                    0,
                    PersistencePolicy.CURRENT_FRAME_ONLY,
                    RollbackPolicy.INVALIDATED_ON_ROLLBACK);
        }

        /**
         * For something that changes every frame — a moving target being homed on. Thirty frames of
         * history, Unreal's {@code MakeRollingEntrySettings}.
         */
        public static EntrySettings rolling() {
            return new EntrySettings(
                    SizingPolicy.FIXED_DECLARED_SIZE,
                    30,
                    PersistencePolicy.FOREVER,
                    RollbackPolicy.INVALIDATED_ON_ROLLBACK);
        }

        public EntrySettings persisting(PersistencePolicy persistence) {
            return new EntrySettings(sizing, fixedSize, persistence, rollback);
        }

        public EntrySettings onRollback(RollbackPolicy rollback) {
            return new EntrySettings(sizing, fixedSize, persistence, rollback);
        }

        /** Unreal's {@code ComputeBufferSize}: never under two, rounded up to a power of two. */
        int slots() {
            int size = sizing == SizingPolicy.FIXED_DECLARED_SIZE ? Math.max(2, fixedSize) : 2;
            return Integer.highestOneBit(size - 1) << 1;
        }
    }

    /** A frame stamp; {@code valid} false is Unreal's {@code TimeMs < 0}. */
    private static final int NO_FRAME = Integer.MIN_VALUE;

    private static final class Entry {
        final Class<?> type;
        final EntrySettings settings;
        final Object[] values;
        final int[] frames; // NO_FRAME where the slot has never been written or was invalidated
        final int mask;
        /** The last slot on a committed frame — Unreal's {@code ExternalIdx}. Grows without wrapping. */
        int externalIdx;
        /** Where the frame in progress reads and writes — Unreal's {@code InternalIdx}. */
        int internalIdx;

        Object predictiveValue;
        int predictiveFrame = NO_FRAME;

        Entry(Class<?> type, EntrySettings settings) {
            this.type = type;
            this.settings = settings;
            int slots = settings.slots();
            this.values = new Object[slots];
            this.frames = new int[slots];
            java.util.Arrays.fill(frames, NO_FRAME);
            this.mask = slots - 1;
        }

        int frameAt(int index) {
            return frames[index & mask];
        }

        Object valueAt(int index) {
            return values[index & mask];
        }

        void write(int index, Object value, int frame) {
            values[index & mask] = value;
            frames[index & mask] = frame;
        }

        boolean readable(int readerFrame, int entryFrame) {
            if (entryFrame == NO_FRAME || readerFrame == NO_FRAME) {
                return false; // never set, or no frame has ever run
            }
            return switch (settings.persistence) {
                case THROUGH_NEXT_FRAME -> readerFrame == entryFrame || readerFrame == entryFrame + 1;
                case CURRENT_FRAME_ONLY -> readerFrame == entryFrame;
                case FOREVER -> readerFrame >= entryFrame; // a reader in the past cannot see it
            };
        }

        /**
         * Unreal's {@code RollBack}: the newest slot written before {@code newPendingFrame}, or —
         * when the whole history is at or after it — an invalidated one.
         */
        void rollBack(int newPendingFrame) {
            if (settings.rollback == RollbackPolicy.IGNORE_ROLLBACK) {
                return;
            }
            int lowest = Math.max(externalIdx - frames.length, 0);
            for (int index = externalIdx; index >= lowest; index--) {
                int frame = frameAt(index);
                if (frame != NO_FRAME && frame < newPendingFrame) {
                    externalIdx = internalIdx = index;
                    return;
                }
            }
            frames[externalIdx & mask] = NO_FRAME; // the stamp only, as Unreal's: that is what reads ask
        }

        void clearPrediction() {
            predictiveFrame = NO_FRAME;
            predictiveValue = null;
        }

        void clear() {
            java.util.Arrays.fill(values, null);
            java.util.Arrays.fill(frames, NO_FRAME);
            externalIdx = internalIdx = 0;
            clearPrediction();
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();

    private boolean simulating;
    private boolean rollingBack;
    private boolean predicting;
    /** The committed frame — Unreal's {@code CurrentSimTimeStamp}. */
    private int currentFrame = NO_FRAME;
    /** The frame being run — Unreal's {@code InProgressSimTimeStamp}. */
    private int inProgressFrame = NO_FRAME;

    // ---- entries ----

    /**
     * Declares an entry — Unreal's {@code CreateEntry}. A value can only be written to a declared
     * entry, as the policies are the entry's.
     *
     * @return false when there already is one of that name, whose policies stand — Unreal's rule
     */
    public boolean createEntry(String name, Class<?> type, EntrySettings settings) {
        if (entries.containsKey(name)) {
            return false;
        }
        entries.put(name, new Entry(type, settings));
        return true;
    }

    /** Unreal's {@code HasEntry}. */
    public boolean hasEntry(String name) {
        return entries.containsKey(name);
    }

    /**
     * The value of {@code name} as whatever is running should see it — see the class note.
     *
     * @return null when there is no such entry, it holds another type, nothing readable was set
     */
    @Nullable
    public <T> T tryGet(String name, Class<T> type) {
        Entry entry = entries.get(name);
        if (entry == null || !type.isAssignableFrom(entry.type)) {
            return null;
        }
        Object found;
        if (predicting) {
            // a value written during this prediction, or failing that the committed one
            if (entry.predictiveFrame != NO_FRAME) {
                found = entry.readable(inProgressFrame, entry.predictiveFrame) ? entry.predictiveValue : null;
            } else {
                found = entry.readable(inProgressFrame, entry.frameAt(entry.externalIdx))
                        ? entry.valueAt(entry.externalIdx)
                        : null;
            }
        } else if (simulating || rollingBack) {
            found = entry.readable(inProgressFrame, entry.frameAt(entry.internalIdx))
                    ? entry.valueAt(entry.internalIdx)
                    : null;
        } else {
            found = entry.readable(currentFrame, entry.frameAt(entry.externalIdx))
                    ? entry.valueAt(entry.externalIdx)
                    : null;
        }
        return type.cast(found);
    }

    /**
     * Sets {@code name} as whatever is running writes it — see the class note.
     *
     * @return false when there is no such entry, or {@code value} is not its type — Unreal's
     *         {@code TrySet}
     */
    public boolean trySet(String name, Object value) {
        Entry entry = entries.get(name);
        if (entry == null || value == null || !entry.type.isInstance(value)) {
            return false;
        }
        if (predicting) {
            entry.predictiveValue = value;
            entry.predictiveFrame = inProgressFrame;
        } else if (simulating || rollingBack) {
            // always one slot ahead of the committed one, so the world keeps reading the committed
            // value until the frame ends — Unreal's SetValueAtTime_Internal
            entry.internalIdx = entry.externalIdx + 1;
            entry.write(entry.internalIdx, value, inProgressFrame);
        } else {
            entry.write(entry.externalIdx, value, currentFrame);
        }
        return true;
    }

    // ---- the frames, which the mover drives ----

    /**
     * A simulation frame starts — Unreal's {@code BeginSimulationFrame}.
     *
     * <p>Unreal's also takes whether the frame is a replay, and stores it for the resimulation
     * policies it has not implemented; nothing reads it. Not taken here.
     */
    public void beginSimulationFrame(int frame) {
        if (simulating || rollingBack) {
            throw new IllegalStateException("a simulation frame is already in progress");
        }
        this.simulating = true;
        this.inProgressFrame = frame;
    }

    /** It ends, and what it wrote becomes what the world reads — Unreal's {@code EndSimulationFrame}. */
    public void endSimulationFrame() {
        if (!simulating) {
            throw new IllegalStateException("no simulation frame is in progress");
        }
        simulating = false;
        currentFrame = inProgressFrame;
        for (Entry entry : entries.values()) {
            entry.externalIdx = entry.internalIdx;
        }
    }

    /**
     * The simulation is being rewound so that {@code newPendingFrame} is the next frame to run —
     * Unreal's {@code BeginRollback}. Every entry that rolls back loses what was written at or after
     * it.
     */
    public void beginRollback(int newPendingFrame) {
        if (simulating || rollingBack) {
            throw new IllegalStateException("a rollback cannot start inside a frame or a rollback");
        }
        rollingBack = true;
        for (Entry entry : entries.values()) {
            entry.rollBack(newPendingFrame);
        }
        currentFrame = inProgressFrame = newPendingFrame;
    }

    /** Unreal's {@code EndRollback}. */
    public void endRollback() {
        if (!rollingBack) {
            throw new IllegalStateException("no rollback is in progress");
        }
        rollingBack = false;
    }

    /**
     * A predicted frame starts — Unreal's {@code BeginPredictionFrame}. Several may follow each other
     * before {@link #endPrediction}; like Unreal's, they do not advance the frame.
     */
    public void beginPredictionFrame() {
        predicting = true;
    }

    /** Everything a prediction wrote is thrown away — Unreal's {@code EndPrediction}. */
    public void endPrediction() {
        if (!predicting) {
            throw new IllegalStateException("no prediction is in progress");
        }
        predicting = false;
        for (Entry entry : entries.values()) {
            entry.clearPrediction();
        }
    }

    /**
     * Forgets every value and every frame, keeping the entries — for a simulation whose frame
     * numbers are starting again.
     *
     * <p>⚠️ Ours, not Unreal's: Unreal's frames are the network's and only ever count up. Ours are
     * the backend's, and a fresh {@code ReplayBackend} counts from zero where the backend before it
     * counted game ticks. A value stamped with frame 5000 is then "in the future" of every frame for
     * the next four minutes — unreadable, by the rule that a reader in the past cannot see it — and a
     * correction to frame 12 would erase it anyway. Forgetting it is the honest version of both.
     */
    public void restart() {
        if (simulating || rollingBack || predicting) {
            throw new IllegalStateException("cannot restart the board in the middle of a frame");
        }
        for (Entry entry : entries.values()) {
            entry.clear();
        }
        currentFrame = inProgressFrame = NO_FRAME;
    }
}
