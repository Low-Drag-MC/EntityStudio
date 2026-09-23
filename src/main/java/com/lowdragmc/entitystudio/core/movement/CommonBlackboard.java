package com.lowdragmc.entitystudio.core.movement;

/**
 * The {@link MoverBlackboard} keys this package writes — Unreal's {@code CommonBlackboard}
 * ({@code MoverSimulationTypes.h:34-46}).
 *
 * <p>Only the ones something here actually writes. Unreal's list also names the last water result,
 * the last dynamic base and its accumulated transform, and the time since the body was supported;
 * the first is a question the world is asked every tick here ({@code MoveEnv.fluidHeight}), and the
 * rest are kept in the {@link MoveState}, where a correction can restore them — see
 * {@link MoverBlackboard} for why a blackboard cannot.
 */
public final class CommonBlackboard {

    /**
     * The floor the body last found — a {@link FloorCheckResult}, updated in place while it walks.
     * Unreal's {@code LastFloorResult}:
     * written by walking and by a fall that lands, forgotten by a fall and by flight ("falling = no
     * valid floor"), by walking as it is entered ("make sure we test the floor ourselves upon
     * activation") and by a teleport.
     */
    public static final String LAST_FLOOR_RESULT = "es:last_floor_result";

    /**
     * The last change of mode — a {@link ModeChangeRecord}. Unreal's {@code LastModeChangeRecord},
     * written as the state machine switches.
     */
    public static final String LAST_MODE_CHANGE_RECORD = "es:last_mode_change_record";

    private CommonBlackboard() {
    }
}
