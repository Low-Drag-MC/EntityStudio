package com.lowdragmc.entitystudio.core.movement;

/**
 * The last time the mode changed — Unreal's {@code FMovementModeChangeRecord}, which its state machine leaves on the
 * rollback blackboard as it switches. What a mode that wants "how long since I landed" or "where did I come from"
 * reads, without either end keeping a clock for it. On the {@link RollbackBlackboard}, as in Unreal, so a correction
 * winds it back to the change current at the frame it rewinds to; immutable, since that board keeps a history of
 * values.
 *
 * @param mode         the mode that was entered — Unreal's {@code ModeName}
 * @param previousMode the mode that was left — Unreal's {@code PrevModeName}
 * @param tick         the frame it happened on — {@code MoveInput.tick}, Unreal's {@code Frame}: for a
 *                     body a client drives, that client's request number, the same on the client and
 *                     on the server running its requests; for anything else, the game tick
 */
public record ModeChangeRecord(String mode, String previousMode, int tick) {}
