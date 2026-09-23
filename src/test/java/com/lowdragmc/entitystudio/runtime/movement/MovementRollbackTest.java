package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>Who gets told when the simulation is corrected</b> — Unreal's {@code OnPostSimulationRollback}
 * broadcast, which here reaches every component on the mover's prefab tree.
 *
 * <p>Here rather than in a GameTest because the interesting part is the fan-out, and that needs a
 * prefab tree built to be counted — which a spawned entity does not let a test choose. What needs a
 * real world is only that the count comes out right after a real replay, which
 * {@code MovementBackendGameTest} covers.
 *
 * <p>The modes are not told, as Unreal's are not: what a mode derives lives on the blackboards,
 * which a correction clears and winds back by itself ({@code MoverBlackboardTest}).
 */
class MovementRollbackTest {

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
        public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                                 ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
        }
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

        mover.notifySimulationRollback(0);   // would not return at all if the two were one method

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
