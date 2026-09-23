package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>The last time the mode changed</b> — Unreal's {@code FMovementModeChangeRecord}
 * ({@code MoverTypes.h:464-470}), which its state machine leaves on the rollback blackboard as it
 * switches ({@code MovementModeStateMachine.cpp:867-877}).
 *
 * <p>What a mode that wants to know "how long since I landed" or "where did I come from" reads,
 * without either end keeping a clock of its own for it. On the {@link RollbackBlackboard}, as
 * Unreal keeps it, so a correction winds it back to the change that was current at the frame it
 * rewinds to — immutable, since that board keeps a history of values.
 *
 * @param mode         the mode that was entered — Unreal's {@code ModeName}
 * @param previousMode the mode that was left — Unreal's {@code PrevModeName}
 * @param tick         the frame it happened on — {@code MoveInput.tick}, Unreal's {@code Frame}: for a
 *                     body a client drives, that client's request number, the same on the client and
 *                     on the server running its requests; for anything else, the game tick
 */
public record ModeChangeRecord(String mode, String previousMode, int tick) {
}
