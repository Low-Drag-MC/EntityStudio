package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;

/**
 * <b>How each active task of a frame is doing, two bits a task</b> — Unreal's {@code FStateTreeTasksCompletionStatus}
 * ({@code StateTreeTasksStatus.h:45-391}, {@code .cpp}), ported bit for bit (doc 52 §3.1).
 *
 * <p>Per mask word {@code w} two ints, {@code first[w]} and {@code second[w]}; a task's status is
 * {@code second-bit << 1 | first-bit}: Running 00, Stopped 01, Succeeded 10, Failed 11. Each state (and the frame's global
 * tasks) owns a compiled {@link Mask}: which word, which bit its first task is at, which bits count for completion, and All
 * or Any. Siblings share bit ranges — only one of them is ever active.
 */
public final class StateTreeTasksStatus {

    private final int[] first;
    private final int[] second;

    public StateTreeTasksStatus(int numberOfMasks) {
        first = new int[Math.max(1, numberOfMasks)];
        second = new int[Math.max(1, numberOfMasks)];
    }

    /**
     * A state's or the global tasks' place in the bits, as compiled ({@code StateTreeCompiler.cpp:372-432}).
     *
     * @param mask       the bits that count for completion, already shifted to {@code bitIndex}
     * @param bufferIndex which word
     * @param bitIndex   the bit of the first task
     * @param control    All or Any
     */
    public record Mask(int mask, int bufferIndex, int bitIndex, TasksCompletion control) {
    }

    /** The view of one state's (or the global tasks') bits — Unreal's {@code FTasksCompletionStatus}. */
    public View status(Mask mask) {
        return new View(mask);
    }

    public final class View {
        private final Mask mask;

        private View(Mask mask) {
            this.mask = mask;
        }

        private int bit(int task) {
            return 1 << (mask.bitIndex() + task);
        }

        /** The task's status, 0..3 ({@code StateTreeTasksStatus.h:64-69}). */
        public int taskStatus(int task) {
            int w = mask.bufferIndex();
            int bit = bit(task);
            return ((second[w] & bit) != 0 ? 2 : 0) | ((first[w] & bit) != 0 ? 1 : 0);
        }

        public boolean isConsidered(int task) {
            return (mask.mask() & bit(task)) != 0;
        }

        public boolean isRunning(int task) {
            int w = mask.bufferIndex();
            return ((first[w] | second[w]) & bit(task)) == 0;
        }

        /**
         * Unreal's {@code SetTaskStatusWithPriority} ({@code StateTreeTasksStatus.h:212-226}): only ever goes up; returns the
         * task's status after, and sets {@code changed[0]} when it moved.
         */
        public int setTaskStatusWithPriority(int task, int status, boolean[] changed) {
            int old = taskStatus(task);
            if (status > old) {
                int w = mask.bufferIndex();
                int bit = bit(task);
                first[w] = (status & 1) != 0 ? first[w] | bit : first[w] & ~bit;
                second[w] = (status & 2) != 0 ? second[w] | bit : second[w] & ~bit;
                if (changed != null) {
                    changed[0] = true;
                }
                return status;
            }
            if (changed != null) {
                changed[0] = false;
            }
            return old;
        }

        /** Unreal's {@code HasFailed}: this task Failed. */
        public boolean hasFailed(int task) {
            int w = mask.bufferIndex();
            return (first[w] & second[w] & bit(task)) != 0;
        }

        /** Unreal's {@code HasAllCompleted}: a considered task Failed, or every considered task done. */
        public boolean hasAllCompleted() {
            int w = mask.bufferIndex();
            return hasAnyFailed() || ((first[w] | second[w]) & mask.mask()) == mask.mask();
        }

        /** Unreal's {@code HasAnyCompleted}: a considered task done. */
        public boolean hasAnyCompleted() {
            int w = mask.bufferIndex();
            return ((first[w] | second[w]) & mask.mask()) != 0;
        }

        /** Unreal's {@code SetStatus}: the task's status, whatever it was. */
        public void setStatus(int task, int status) {
            int w = mask.bufferIndex();
            int bit = bit(task);
            first[w] = (status & 1) != 0 ? first[w] | bit : first[w] & ~bit;
            second[w] = (status & 2) != 0 ? second[w] | bit : second[w] & ~bit;
        }

        /** Unreal's {@code SetStatusWithPriority}: only ever up; the status after. */
        public int setStatusWithPriority(int task, int status) {
            return setTaskStatusWithPriority(task, status, null);
        }

        /** Any considered task Failed ({@code StateTreeTasksStatus.h:159-162}). */
        public boolean hasAnyFailed() {
            int w = mask.bufferIndex();
            return (first[w] & second[w] & mask.mask()) != 0;
        }

        /** Unreal's {@code GetCompletionStatus} ({@code StateTreeTasksStatus.h:77-106}), as a task status 0..3. */
        public int completionStatus() {
            int w = mask.bufferIndex();
            int f = first[w] & mask.mask();
            int s = second[w] & mask.mask();
            if ((f & s) != 0) {
                return 3;
            }
            if (mask.control() == TasksCompletion.ALL) {
                if (s == mask.mask()) {
                    return 2;
                }
                if (f == mask.mask()) {
                    return 1;
                }
                if ((f | s) == mask.mask()) {
                    return 2;
                }
                return 0;
            }
            if (s != 0) {
                return 2;
            }
            if (f != 0) {
                return 1;
            }
            return 0;
        }

        public StateTreeRunStatus completionRunStatus() {
            return StateTreeRunStatus.fromTaskStatus(completionStatus());
        }

        /** Unreal's {@code IsCompleted} ({@code StateTreeTasksStatus.h:145-168}). */
        public boolean isCompleted() {
            return mask.control() == TasksCompletion.ALL ? hasAllCompleted() : hasAnyCompleted();
        }

        /** Unreal's {@code SetCompletionStatus} ({@code StateTreeTasksStatus.h:229-242}): every counted bit to one status. */
        public void setCompletionStatus(int status) {
            int w = mask.bufferIndex();
            first[w] &= ~mask.mask();
            second[w] &= ~mask.mask();
            if ((status & 1) != 0) {
                first[w] |= mask.mask();
            }
            if ((status & 2) != 0) {
                second[w] |= mask.mask();
            }
        }

        /**
         * Unreal's {@code ResetStatus} ({@code StateTreeTasksStatus.h:245-265}): clears the tasks' bits — or only the first
         * bit for a state with no tasks. ⚠️ A state whose tasks all do not count keeps its counted "state bit" past its
         * tasks, which this does not clear (Unreal's quirk, doc 52 research E.20).
         */
        public void resetStatus(int numTasks) {
            int w = mask.bufferIndex();
            int clear;
            if (numTasks == 0) {
                clear = 1 << mask.bitIndex();
            } else if (numTasks >= 32) {
                clear = -1;
            } else {
                clear = ((1 << numTasks) - 1) << mask.bitIndex();
            }
            first[w] &= ~clear;
            second[w] &= ~clear;
        }
    }
}
