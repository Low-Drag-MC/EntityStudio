package com.lowdragmc.entitystudio.core.movement;

/**
 * The blackboard keys this package writes — Unreal's {@code CommonBlackboard}
 * ({@code MoverSimulationTypes.h:34-46}).
 *
 * <p>Only the ones something here actually writes. Unreal's list also names the last water result,
 * the last dynamic base and its accumulated transform, and the time since the body was supported;
 * the first is a question the world is asked every tick here ({@code MoveEnv.fluidHeight}), and the
 * rest are kept in the {@link MoveState}, where a correction can restore them.
 */
public final class CommonBlackboard {

    /**
     * The floor the body last found — a {@link FloorCheckResult} on the {@link MoverBlackboard},
     * updated in place while it walks. Unreal's {@code LastFloorResult}: written by walking and by a
     * fall that lands, forgotten by a fall and by flight ("falling = no valid floor"), and by a
     * teleport.
     */
    public static final String LAST_FLOOR_RESULT = "es:last_floor_result";

    /**
     * The last change of mode — a {@link ModeChangeRecord} on the {@link RollbackBlackboard}, where
     * Unreal keeps it, written as the state machine switches.
     */
    public static final String LAST_MODE_CHANGE_RECORD = "es:last_mode_change_record";

    /**
     * A rollback blackboard with this package's entries declared — what Unreal's mover does in
     * {@code BeginPlay} ({@code MoverComponent.cpp:245-250}), with its settings: four values of
     * history, readable until replaced, erased by a rollback past them.
     */
    public static RollbackBlackboard newRollbackBlackboard() {
        RollbackBlackboard board = new RollbackBlackboard();
        board.createEntry(LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class,
                RollbackBlackboard.EntrySettings.event(4));
        return board;
    }

    private CommonBlackboard() {
    }
}
