package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The mover's blackboard</b> — Unreal's {@code UMoverBlackboard}, and the two things its shipped
 * modes leave on it: the last floor ({@code LastFloorResult}) and the last change of mode
 * ({@code LastModeChangeRecord}).
 *
 * <p>Who writes and who forgets the floor is the part worth pinning, because a stale floor reads
 * exactly like a real one: a body that has walked off a ledge, or teleported, or started flying,
 * would go on reporting the ground it left.
 */
class BlackboardTest {

    private static final float DT = 0.05f;

    // ---- the board ----

    @Test
    void aValueIsFoundByNameAndType() {
        MoverBlackboard board = new MoverBlackboard();
        board.set("es:test/answer", 42);

        assertEquals(42, board.tryGet("es:test/answer", Integer.class));
        assertNull(board.tryGet("es:test/answer", String.class), "another type is not a match");
        assertNull(board.tryGet("es:test/other", Integer.class));
        assertTrue(board.contains("es:test/answer"));
    }

    @Test
    void invalidatingForgetsOneOrAll() {
        MoverBlackboard board = new MoverBlackboard();
        board.set("a", 1);
        board.set("b", 2);

        board.invalidate("a");
        assertFalse(board.contains("a"));
        assertTrue(board.contains("b"));

        board.invalidate(MoverBlackboard.InvalidationReason.ROLLBACK);
        assertFalse(board.contains("b"), "a rollback forgets everything, as Unreal's does");
    }

    /** ⭐ getOrAdd hands back the same object while it lasts — what keeps a per-tick write free. */
    @Test
    void getOrAddKeepsOneObjectUntilItIsForgotten() {
        MoverBlackboard board = new MoverBlackboard();
        FloorCheckResult first = board.getOrAdd("f", FloorCheckResult.class, FloorCheckResult::new);
        assertSame(first, board.getOrAdd("f", FloorCheckResult.class, FloorCheckResult::new));

        board.invalidate("f");
        assertFalse(
                first == board.getOrAdd("f", FloorCheckResult.class, FloorCheckResult::new),
                "and a new one once it was");
    }

    // ---- the floor: who writes it, who forgets it ----

    private static void step(MoveState state, MoveInput input, MoveEnv env, MoveExecutor world) {
        MoveSolver.step(
                state, input, env, SharedSettings.defaults(), Worlds.characterTable(), world, new MoveSolver.Scratch());
    }

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        return input;
    }

    private static FloorCheckResult floorOn(MoveEnv env) {
        return env.blackboard.tryGet(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class);
    }

    /** ⭐ Walking on a floor leaves it, where the body stood — Unreal's walking does each check. */
    @Test
    void walkingLeavesTheFloorItStandsOn() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.setLocationWorld(3.0, 64.0, -2.0);
        MoveEnv env = new MoveEnv();

        step(state, tick(), env, Worlds.FLOOR);

        FloorCheckResult floor = floorOn(env);
        assertNotNull(floor);
        assertTrue(floor.blockingHit && floor.walkableFloor);
        assertEquals(1f, floor.normal.y, 1e-6f);
        assertEquals(state.locationX(), floor.x, 1e-9);
        assertEquals(state.locationY(), floor.y, 1e-9);
        assertEquals(state.locationZ(), floor.z, 1e-9);
    }

    /** And updates the same one in place every tick, rather than making another. */
    @Test
    void walkingUpdatesTheFloorInPlace() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = new MoveEnv();
        MoveInput forward = tick();
        forward.intent.set(0f, 0f, 1f);
        step(state, forward, env, Worlds.FLOOR);
        FloorCheckResult first = floorOn(env);
        double firstZ = first.z;

        step(state, forward, env, Worlds.FLOOR);

        assertSame(first, floorOn(env));
        assertTrue(first.z > firstZ, "moved with the body: " + firstZ + " -> " + first.z);
    }

    /** Walking off the edge forgets it: there is no floor under a body that has left it. */
    @Test
    void walkingOffTheEdgeForgetsTheFloor() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = new MoveEnv();
        step(state, tick(), env, Worlds.FLOOR);
        assertNotNull(floorOn(env));

        step(state, tick(), env, Worlds.NOWHERE);

        assertNull(floorOn(env));
    }

    /**
     * "Falling = no valid floor" — and a fall that lands leaves the floor it landed on.
     */
    @Test
    void fallingForgetsTheFloorAndLandingFindsOne() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        MoveEnv env = new MoveEnv();
        env.blackboard
                .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                .standingOn(new Vector3f(0f, 1f, 0f), 0, 0, 0);

        step(state, tick(), env, Worlds.NOWHERE);
        assertNull(floorOn(env), "falling, so no floor");

        step(state, tick(), env, Worlds.FLOOR);
        assertNotNull(floorOn(env), "landed");
    }

    /** And every other mode off the ground forgets it: flying as Unreal's does, and the rest alike. */
    @Test
    void theModesOffTheGroundForgetTheFloor() {
        for (String mode : new String[] {
            MovementModes.FLYING, MovementModes.SWIMMING, MovementModes.CLIMBING, MovementModes.GLIDING
        }) {
            MoveState state = Worlds.in(mode);
            state.block(CharacterMoveBlock.TYPE).flying = true;
            MoveEnv env = new MoveEnv();
            env.mayFly = true;
            env.fluidHeight = 1.5f;
            env.climbable = true;
            env.gliding = true;
            env.blackboard
                    .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                    .standingOn(new Vector3f(0f, 1f, 0f), 0, 0, 0);

            MoveSolver.step(
                    state,
                    tick(),
                    env,
                    SharedSettings.defaults(),
                    new ModeTable().put(Worlds.characterTable().get(mode)),
                    Worlds.NOWHERE,
                    new MoveSolver.Scratch());

            assertNull(floorOn(env), mode + " forgot it");
        }
    }

    // ---- the last change of mode ----

    /**
     * ⭐ A change of mode is left on the rollback board, from where to where and on which tick —
     * inside a simulation frame, as the mover runs every step.
     */
    @Test
    void aChangeOfModeIsRecorded() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = Worlds.deepWater();
        MoveInput input = tick();
        input.tick = 17;

        env.rollbackBlackboard.beginSimulationFrame(17);
        step(state, input, env, Worlds.FLOOR);
        env.rollbackBlackboard.endSimulationFrame();

        ModeChangeRecord record =
                env.rollbackBlackboard.tryGet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        assertNotNull(record);
        assertEquals(MovementModes.SWIMMING, record.mode());
        assertEquals(MovementModes.WALKING, record.previousMode());
        assertEquals(17, record.tick());
    }

    /**
     * ⭐ The mode being entered can read what brought it there — Unreal records the change between
     * the old mode's {@code Deactivate} and the new one's {@code Activate}.
     */
    @Test
    void theModeEnteredReadsTheChangeThatBroughtItThere() {
        ModeChangeRecord[] seen = new ModeChangeRecord[1];
        ModeTable table = Worlds.characterTable()
                .put(new com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode() {
                    @Override
                    public void onEnter(MoveState state, String from, MoveEnv env) {
                        seen[0] = env.rollbackBlackboard.tryGet(
                                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
                        super.onEnter(state, from, env);
                    }
                });
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = Worlds.deepWater();
        MoveInput input = tick();
        input.tick = 17;

        env.rollbackBlackboard.beginSimulationFrame(17);
        MoveSolver.step(state, input, env, SharedSettings.defaults(), table, Worlds.FLOOR, new MoveSolver.Scratch());
        env.rollbackBlackboard.endSimulationFrame();

        assertEquals(new ModeChangeRecord(MovementModes.SWIMMING, MovementModes.WALKING, 17), seen[0]);
    }

    /**
     * ⚠️ A prediction writes into a board of its own. Predicting a walk with no world under it
     * falls, and a falling mode forgets the floor — which the live mover, still standing on it,
     * must not. And the fall's change of mode goes into the rollback board's prediction slot,
     * which is thrown away with the prediction.
     */
    @Test
    void aPredictionDoesNotWriteIntoTheLiveBoard() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = new MoveEnv();
        env.rollbackBlackboard.beginSimulationFrame(1);
        step(state, tick(), env, Worlds.FLOOR);
        env.rollbackBlackboard.endSimulationFrame();
        FloorCheckResult live = floorOn(env);
        assertNotNull(live);

        MovePredictor.predict(
                state,
                tick(),
                env,
                SharedSettings.defaults(),
                Worlds.characterTable(),
                DT,
                10,
                new MovePredictor.Scratch(),
                new MoveTrajectory(16));

        assertSame(live, floorOn(env), "still there, untouched");
        assertNull(
                env.rollbackBlackboard.tryGet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class),
                "and the predicted fall changed no mode on it");
    }
}
