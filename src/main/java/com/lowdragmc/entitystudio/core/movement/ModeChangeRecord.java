package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>The last time the mode changed</b> — Unreal's {@code FMovementModeChangeRecord}
 * ({@code MoverTypes.h:464-470}), which its state machine leaves on the blackboard as it switches
 * ({@code MovementModeStateMachine.cpp:867-877}).
 *
 * <p>What a mode that wants to know "how long since I landed" or "where did I come from" reads,
 * without either end keeping a clock of its own for it. Updated in place, like
 * {@link FloorCheckResult}, for the same reason.
 *
 * <p>⚠️ Unreal keeps this one on its <b>rollback</b> blackboard, which a correction winds back to
 * the value it had at the frame rewound to. {@link MoverBlackboard} forgets it instead — as it
 * forgets everything on a correction — and the replay writes it again from its own mode changes; a
 * change older than the rewind is not remembered.
 */
public final class ModeChangeRecord {

    /** The mode that was entered — Unreal's {@code ModeName}. */
    public String mode = MovementModes.NONE;
    /** The mode that was left — Unreal's {@code PrevModeName}. */
    public String previousMode = MovementModes.NONE;
    /**
     * The tick it happened on — {@code MoveInput.tick}, the number a correction refers to. Unreal's
     * {@code Frame}; its {@code SimTimeMs} is this times the tick length here.
     */
    public int tick;

    public ModeChangeRecord set(String mode, String previousMode, int tick) {
        this.mode = mode;
        this.previousMode = previousMode;
        this.tick = tick;
        return this;
    }
}
