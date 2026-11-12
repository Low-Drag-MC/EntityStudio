package com.lowdragmc.entitystudio.core.navigation.follow;

/**
 * <b>How a move ended</b> — Unreal's {@code FPathFollowingResult}: a code and the flags that say more (doc 50 §5.4 2,
 * §5.5).
 *
 * <p>The flag bits are Unreal's, in its order; {@link #PARTIAL_PATH} is ours (§5.5 deviation 2: the end of a partial
 * path is not Unreal's Success), so a game's own flags start one bit later, at {@link #FIRST_GAMEPLAY_FLAG_SHIFT}.
 * Constructed from a code, the code's own bit is or-ed in, as Unreal's constructor does; {@link Code#INVALID} has none.
 *
 * @param code  how it ended
 * @param flags {@link #SUCCESS} and the rest
 */
public record PathFollowingResult(Code code, int flags) {

    public enum Code {
        /** At the goal. */
        SUCCESS,
        /** Stuck — or at the end of a partial path, as near the goal as there is a way ({@link #PARTIAL_PATH}). */
        BLOCKED,
        /** Not on its path any more. */
        OFF_PATH,
        /** Stopped before it got there: asked to, or a new request took its place. */
        ABORTED,
        /** There was no path to follow. */
        INVALID
    }

    public static final int SUCCESS = 1;
    public static final int BLOCKED = 1 << 1;
    public static final int OFF_PATH = 1 << 2;
    /** Stopped by somebody: an abort, or a new request. */
    public static final int USER_ABORT = 1 << 3;
    /** The one that asked went away (its task or owner finished). */
    public static final int OWNER_FINISHED = 1 << 4;
    /** The path stopped being one. */
    public static final int INVALID_PATH = 1 << 5;
    /** The mover was told to stop (Unreal's {@code StopMovement}). */
    public static final int MOVEMENT_STOP = 1 << 6;
    /** A new request replaced it. */
    public static final int NEW_REQUEST = 1 << 7;
    /** A script forced the change. */
    public static final int FORCED_SCRIPT = 1 << 8;
    /** It was there already when asked. */
    public static final int ALREADY_AT_GOAL = 1 << 9;
    /** Ours: the path ended short of the goal — the body got as near as there is a way (doc 50 §5.5 deviation 2). */
    public static final int PARTIAL_PATH = 1 << 10;
    /** A game's own flags start here. */
    public static final int FIRST_GAMEPLAY_FLAG_SHIFT = 11;
    /** What an abort may carry: everything but the outcome bits. */
    public static final int USER_ABORT_FLAG_MASK = ~(SUCCESS | BLOCKED | OFF_PATH);

    /** {@code code}, with its own bit or-ed into {@code extraFlags}. */
    public static PathFollowingResult of(Code code, int extraFlags) {
        int own =
                switch (code) {
                    case SUCCESS -> SUCCESS;
                    case BLOCKED -> BLOCKED;
                    case OFF_PATH -> OFF_PATH;
                    case ABORTED -> USER_ABORT;
                    case INVALID -> 0;
                };
        return new PathFollowingResult(code, extraFlags | own);
    }

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }

    public boolean isSuccess() {
        return code == Code.SUCCESS;
    }

    public boolean isFailure() {
        return code != Code.SUCCESS;
    }

    /** Stopped by somebody, or replaced — Unreal's {@code IsInterrupted}. */
    public boolean isInterrupted() {
        return has(USER_ABORT) || has(NEW_REQUEST);
    }

    private static final String[] CODE_NAMES = {"Success", "Blocked", "OffPath", "Aborted", "Invalid"};
    private static final String[] FLAG_NAMES = {
        "Success",
        "Blocked",
        "OffPath",
        "UserAbort",
        "OwnerFinished",
        "InvalidPath",
        "MovementStop",
        "NewRequest",
        "ForcedScript",
        "AlreadyAtGoal",
        "PartialPath"
    };

    /** Unreal's {@code ToString}: the code and every flag — {@code Aborted[UserAbort NewRequest]}. */
    @Override
    public String toString() {
        return CODE_NAMES[code.ordinal()] + "[" + flagsToString(flags) + "]";
    }

    /** Unreal's {@code FPathFollowingResultFlags::ToString}: each flag's name, a game's own {@code Game0} and on. */
    public static String flagsToString(int flags) {
        StringBuilder text = new StringBuilder();
        for (int bit = 0; bit < FIRST_GAMEPLAY_FLAG_SHIFT; bit++) {
            if ((flags & 1 << bit) != 0) {
                text.append(text.isEmpty() ? "" : " ").append(FLAG_NAMES[bit]);
            }
        }
        for (int bit = FIRST_GAMEPLAY_FLAG_SHIFT; bit < Integer.SIZE; bit++) {
            if ((flags & 1 << bit) != 0) {
                text.append(text.isEmpty() ? "" : " ").append("Game").append(bit - FIRST_GAMEPLAY_FLAG_SHIFT);
            }
        }
        return text.toString();
    }
}
