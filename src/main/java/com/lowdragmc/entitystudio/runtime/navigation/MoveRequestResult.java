package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;

/**
 * What asking for a move answered — Unreal's {@code FPathFollowingRequestResult}: whether a move was made, and its id.
 *
 * <p>A request refused at once is only this answer: no Move Completed is told of it. One that fails later — no path
 * found — ends with a Move Completed under its id. One already at its goal is both: this answer, and a Move Completed
 * with Success at once.
 *
 * <p>Unlike Unreal's Blueprint, which gets the code alone, a script gets the id too, and so can tell its own move's Move
 * Completed from another's.
 *
 * @param code   how it went
 * @param moveId the move's id; -1 when none was made
 * @implNote The split between an answer and a told failure is doc 50 §5.5 deviation 4; handing the id to scripts is
 *           §5.11 (Unreal's request id is opaque to Blueprint). {@code moveId} is {@link PathFollower#INVALID_REQUEST}
 *           when none was made.
 */
@ScriptStruct
@ScriptClass(category = "es_ai/es_navigation")
public record MoveRequestResult(
        @ScriptProperty(name = "result") Code code, @ScriptProperty(name = "requestId") long moveId) {

    public enum Code {
        /** No move was made. */
        FAILED,
        /** The body was there already; a move was made and ended at once. */
        ALREADY_AT_GOAL,
        /** A move is under way. */
        REQUEST_SUCCESSFUL
    }

    public static final MoveRequestResult FAILED = new MoveRequestResult(Code.FAILED, PathFollower.INVALID_REQUEST);

    public boolean isSuccessful() {
        return code != Code.FAILED;
    }
}
