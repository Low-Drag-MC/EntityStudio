package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.junit.jupiter.api.Test;

/**
 * <b>Who gets told when the simulation is corrected</b> — Unreal's {@code OnPostSimulationRollback}
 * broadcast, which here reaches every component on the mover's prefab tree.
 *
 * <p>Here rather than in a GameTest because the interesting part is the fan-out, and that needs a
 * prefab tree built to be counted — which a spawned entity does not let a test choose. What needs a
 * real world is only that the count comes out right after a real replay, which
 * {@code MovementBackendGameTest} covers.
 *
 * <p>And the modes are told when the restore put the body in another one — out of the one it was
 * in and into the restored one — as Unreal's state machine is ({@code OnSimulationRollback},
 * {@code MovementModeStateMachine.cpp:539-547}).
 */
class MovementRollbackTest {

    /** Two modes that write down being entered and left. */
    private record Noting(String id, java.util.List<String> heard) implements MovementMode {
        @Override
        public void onEnter(MoveState state, String from, MoveEnv env) {
            heard.add("enter " + id + " from " + from);
        }

        @Override
        public void onExit(MoveState state, String to, MoveEnv env) {
            heard.add("exit " + id + " to " + to);
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}
    }

    private static final class TwoModeMover extends MovementComponent {
        final java.util.List<String> heard = new java.util.ArrayList<>();

        @Override
        public String type() {
            return "test_two_mode_mover";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new Noting("test:a", heard))
                    .put(new Noting("test:b", heard))
                    .starting("test:a");
        }
    }

    private static void tick(MovementComponent mover, int number) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.tick = number;
        mover.solve(input, (delta, out) -> {
            out.reset();
            out.moved.set(delta);
        });
    }

    /**
     * ⭐ A body's first tick enters its starting mode — Unreal's state machine starts in no mode and
     * enters the one the state names at the top of its first tick. It used to be written in and never
     * entered: no {@code onEnter}, no change record, nobody told.
     */
    @Test
    void theFirstTickEntersTheStartingMode() {
        TwoModeMover mover = new TwoModeMover();
        java.util.List<String> told = new java.util.ArrayList<>();
        mover.addMovementModeChangedListener((m, previous, next) -> told.add(previous + " -> " + next));

        tick(mover, 1);
        tick(mover, 2);

        assertEquals(java.util.List.of("enter test:a from "), mover.heard, "entered once");
        assertEquals(java.util.List.of(" -> test:a"), told, "and announced");
    }

    /**
     * ⭐ A correction that restores another mode leaves the one the body was in and enters the
     * restored one, with the change recorded on the frame being run again — Unreal's
     * {@code OnSimulationRollback} does {@code SetModeImmediately} with {@code bIsFromRollback}.
     * They used to be told nothing, and a mode's own bookkeeping carried on as if in the other.
     */
    @Test
    void aRollbackIntoAnotherModeLeavesOneAndEntersTheOther() {
        TwoModeMover mover = new TwoModeMover();
        tick(mover, 1);
        mover.heard.clear();

        mover.state().modeId = "test:b"; // what a restore does
        mover.notifySimulationRollback(7);

        assertEquals(java.util.List.of("exit test:a to test:b", "enter test:b from test:a"), mover.heard);
        mover.heard.clear();
        tick(mover, 7); // the frame run again, which is when the world reads what it wrote
        var record = mover.rollbackBlackboard()
                .tryGet(
                        com.lowdragmc.entitystudio.core.movement.CommonBlackboard.LAST_MODE_CHANGE_RECORD,
                        com.lowdragmc.entitystudio.core.movement.ModeChangeRecord.class);
        assertEquals("test:b", record.mode());
        assertEquals("test:a", record.previousMode());
        assertEquals(7, record.tick(), "on the frame run again");
        assertEquals(java.util.List.of(), mover.heard, "entered once, not again on the frame");

        mover.notifySimulationRollback(8);
        assertEquals(java.util.List.of(), mover.heard, "and a rollback that restores the same mode enters nothing");
    }

    /** A mover whose table is one mode that does nothing — enough to be a mover. */
    private static final class BareMover extends MovementComponent {

        @Override
        public String type() {
            return "test_bare_mover";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new StillMode()).starting(StillMode.ID);
        }
    }

    private static final class StillMode implements MovementMode {
        static final String ID = "test:still";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}
    }

    /** A watcher: the kind of component that derived something from ticks that were withdrawn. */
    private static final class CountingWatcher extends ESComponent {
        int rollbacks;

        @Override
        public String type() {
            return "test_counting_watcher";
        }

        @Override
        public void onSimulationRollback() {
            rollbacks++;
        }
    }

    @Test
    void eachCorrectionIsCounted() {
        BareMover mover = new BareMover();
        mover.notifySimulationRollback(0);
        assertEquals(1, mover.rollbackEpoch());

        mover.notifySimulationRollback(0);
        assertEquals(2, mover.rollbackEpoch(), "once per correction");
    }

    /**
     * Every component on the tree is told, not just the ones beside the mover.
     *
     * <p>A watcher is typically nowhere near it — an animation component hangs off the root while
     * the mover sits wherever it was authored — so a notification that only reached siblings would
     * miss the things that most need it.
     */
    @Test
    void theWholeTreeIsTold() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        ESObject grandchild = new ESObject("grandchild");
        root.addChild(child);
        child.addChild(grandchild);

        BareMover mover = new BareMover();
        CountingWatcher beside = new CountingWatcher();
        CountingWatcher below = new CountingWatcher();
        child.addComponent(mover);
        child.addComponent(beside);
        grandchild.addComponent(below);

        mover.notifySimulationRollback(0);

        assertEquals(1, beside.rollbacks, "the sibling was told");
        assertEquals(1, below.rollbacks, "and so was the one further down");
    }

    /**
     * The mover does not tell itself.
     *
     * <p>{@code MovementComponent} is an {@code ESComponent}, so it is on the tree the announcement
     * walks. If announcing and being-announced-to were the same method, the walk would re-enter the
     * mover that started it and recurse until the stack ran out. They are deliberately two names.
     */
    @Test
    void announcingIsNotTheSameAsBeingTold() {
        ESObject root = new ESObject("root");
        BareMover mover = new BareMover();
        root.addComponent(mover);

        mover.notifySimulationRollback(0); // would not return at all if the two were one method

        assertEquals(1, mover.rollbackEpoch(), "announced once");
    }

    /** A mover with no tree has no watchers, and saying so must not be an error. */
    @Test
    void aMoverWithNoTreeAnnouncesToNobody() {
        BareMover mover = new BareMover();
        mover.notifySimulationRollback(0);
        assertEquals(1, mover.rollbackEpoch());
    }
}
