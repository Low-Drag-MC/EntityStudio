package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;

/**
 * <b>What asking for a move answered</b> — Unreal's {@code FPathFollowingRequestResult}: whether a move was made,
 * and its id.
 *
 * <p>As doc 50 §5.5 deviation 4 has it: a request that fails here is only this answer, and nobody is told; one that
 * fails later — a path not found on the worker — is told to the listeners with its id. One already at its goal is
 * both: this answer, and a {@code SUCCESS | ALREADY_AT_GOAL} told at once.
 *
 * <p>A script reads both (doc 50 §5.11): Unreal's Blueprint gets the code alone, its request id being opaque there, and
 * cannot tell its move's Move Completed from another's.
 *
 * @param code   how it went
 * @param moveId the move's id; {@link PathFollower#INVALID_REQUEST} when none was made
 */
@ScriptStruct
@ScriptClass(category = "es_ai/es_navigation")
public record MoveRequestResult(@ScriptProperty(name = "result") Code code,
                                @ScriptProperty(name = "requestId") long moveId) {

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
