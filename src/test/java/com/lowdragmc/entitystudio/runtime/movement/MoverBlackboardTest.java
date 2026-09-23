package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.FloorCheckResult;
import com.lowdragmc.entitystudio.core.movement.ModeChangeRecord;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The blackboards as the mover keeps them</b> — {@code simBlackboard()}, forgotten on a
 * correction, the floor forgotten on a teleport, {@code tryGetFloorCheckHitResult}; and
 * {@code rollbackBlackboard()}, with a mode set by an effect recorded on it, wound back by a
 * correction and started again by a new backend.
 */
class MoverBlackboardTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A target that teleports, so an effect's teleport succeeds — and a world with nothing in it. */
    private static final class Target implements IMovementTarget {
        double x;
        double y;
        double z;

        @Override
        public void sweep(Vector3f delta, MoveExecutor.SweepResult out) {
            out.reset();
            out.moved.set(delta);
        }

        @Override
        public double x() {
            return x;
        }

        @Override
        public double y() {
            return y;
        }

        @Override
        public double z() {
            return z;
        }

        @Override
        public float yaw() {
            return 0f;
        }

        @Override
        public float pitch() {
            return 0f;
        }

        @Override
        public void setLookRotation(float yaw, float pitch) {
        }

        @Override
        public void teleportTo(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    /** Writes down whether there was a floor on the board when it was asked to move. */
    private record Reader(List<Boolean> sawFloor) implements MovementMode {
        @Override
        public String id() {
            return "test:reader";
        }

        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 SharedSettings settings, ProposedMove out) {
            sawFloor.add(env.blackboard.contains(CommonBlackboard.LAST_FLOOR_RESULT));
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
        }
    }

    private static void seedFloor(MovementComponent mover) {
        mover.simBlackboard().getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class,
                FloorCheckResult::new).standingOn(new Vector3f(0f, 1f, 0f), 1, 2, 3);
    }

    private static MoveInput tick(int number) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.tick = number;
        return input;
    }

    /** ⭐ A correction forgets the board — what it held described the timeline thrown away. */
    @Test
    void aCorrectionForgetsTheBoard() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        seedFloor(mover);
        mover.simBlackboard().set("es:test/mine", "kept?");

        mover.notifySimulationRollback(0);

        assertFalse(mover.simBlackboard().contains(CommonBlackboard.LAST_FLOOR_RESULT));
        assertFalse(mover.simBlackboard().contains("es:test/mine"));
    }

    /**
     * ⭐ A teleport forgets the floor, before the mode is asked — a mode that read the board would
     * otherwise believe it was still standing where it left.
     */
    @Test
    void aTeleportForgetsTheFloorBeforeTheModeIsAsked() {
        List<Boolean> sawFloor = new ArrayList<>();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Reader(sawFloor));
        mover.state().modeId = "test:reader";
        Target target = new Target();

        seedFloor(mover);
        mover.solve(tick(1), target);
        seedFloor(mover);
        mover.queueInstantEffect(TeleportEffect.to(10, 70, 10));
        mover.solve(tick(2), target);

        assertEquals(10.0, target.x, 1e-9, "the teleport happened");
        assertEquals(List.of(true, false), sawFloor);
    }

    /** A mode an instant effect set is recorded as a change too, on the tick it happened. */
    @Test
    void aModeSetByAnEffectIsRecorded() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Reader(new ArrayList<>()));
        mover.state().modeId = MovementModes.FALLING;
        mover.queueNextMode("test:reader");

        mover.solve(tick(9), new Target());

        ModeChangeRecord record = mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        assertNotNull(record);
        assertEquals("test:reader", record.mode());
        assertEquals(MovementModes.FALLING, record.previousMode());
        assertEquals(9, record.tick());
    }

    /**
     * ⭐⭐ <b>A correction winds the rollback board back, instead of forgetting it</b> — the reason
     * Unreal keeps the change record there. A change made on frame 3 survives a rollback to frame 4,
     * where it was already the last change; a rollback to frame 3 erases it, since frame 3 is about
     * to be run again and will write it again if it happens again.
     *
     * <p>Frame by frame, so this also pins that the board is stamped with the tick being run: one
     * frame off either way and one of the two answers flips.
     */
    @Test
    void aCorrectionWindsTheRecordBackToTheFrameItRewindsTo() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Reader(new ArrayList<>()));
        mover.state().modeId = MovementModes.FALLING;
        Target target = new Target();
        mover.solve(tick(1), target);
        mover.solve(tick(2), target);
        mover.queueNextMode("test:reader");
        mover.solve(tick(3), target);
        mover.solve(tick(4), target);
        mover.solve(tick(5), target);

        mover.notifySimulationRollback(4);
        ModeChangeRecord kept = mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        assertNotNull(kept, "the change on frame 3 was before the rewind");
        assertEquals(3, kept.tick());

        mover.notifySimulationRollback(3);
        assertNull(mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class),
                "frame 3 is being run again, so what it wrote is gone until it writes it again");
    }

    /**
     * ⭐ A new backend starts the board again: its frames are the backend's numbering, and a fresh
     * {@link ReplayBackend} counts from zero where the one before counted game ticks.
     */
    @Test
    void aNewBackendStartsTheBoardAgain() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Reader(new ArrayList<>()));
        mover.state().modeId = MovementModes.FALLING;
        mover.queueNextMode("test:reader");
        mover.solve(tick(5000), new Target());
        assertNotNull(mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class));

        mover.setBackend(new ReplayBackend());

        assertNull(mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class));
        assertTrue(mover.rollbackBlackboard().hasEntry(CommonBlackboard.LAST_MODE_CHANGE_RECORD),
                "the entry is still declared, so the next change can be recorded");
    }

    /** ⭐ Copied out, as Unreal's out-parameter is — a caller writing to it changes nothing. */
    @Test
    void theFloorIsCopiedOut() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        FloorCheckResult out = new FloorCheckResult();
        assertFalse(mover.tryGetFloorCheckHitResult(out), "nothing has looked");

        seedFloor(mover);
        assertTrue(mover.tryGetFloorCheckHitResult(out));
        assertEquals(3.0, out.z, 1e-9);
        out.z = 99;

        FloorCheckResult again = new FloorCheckResult();
        mover.tryGetFloorCheckHitResult(again);
        assertEquals(3.0, again.z, 1e-9, "the board's own is untouched");
    }
}
