package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * <b>A node that throws</b> — Java has exceptions, Unreal has none: the exception goes on out of Start, Tick or Stop, and the
 * tree is not left inside the step it was in — else every later Start and Tick is refused as reentrant and every Stop put
 * off. A Stop leaves what was entered; it ticks and starts again.
 */
class StateTreeThrowingNodeTest extends StateTreeTestBase {

    /** A {@link Stand} that throws as it is entered, or ticked, while told to. */
    static final class Thrower extends Stand {
        static boolean onEnter;
        static boolean onTick;

        Thrower() {
        }

        Thrower(String name) {
            super(name);
            ticksToCompletion = 100;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (onEnter) {
                throw new IllegalStateException("thrown as entered");
            }
            return super.enterState(context, transition);
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            if (onTick) {
                throw new IllegalStateException("thrown as ticked");
            }
            return super.tick(context, deltaTime);
        }
    }

    @AfterEach
    void quiet() {
        Thrower.onEnter = false;
        Thrower.onTick = false;
    }

    @Test
    void aNodeThrowingAsTheTreeStartsLeavesItToBeStoppedAndStartedAgain() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTask(new Stand("Before")).getNode().ticksToCompletion = 100;
        root.addTask(new Thrower("Thrower"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        Thrower.onEnter = true;
        assertThrows(IllegalStateException.class, exec::start);
        Thrower.onEnter = false;
        assertLog(exec, exec.expect("Before", "EnterState"), "the task before it entered");
        exec.logClear();
        assertEquals(StateTreeRunStatus.STOPPED, exec.stop(), "stopped, not put off as if a step were still going");
        assertLog(exec, exec.expect("Before", "ExitStopped"), "what was entered is left");
        exec.logClear();
        assertEquals(StateTreeRunStatus.RUNNING, exec.start(), "and it starts again");
        assertLog(exec, exec.expect("Before", "EnterState").then("Thrower", "EnterState"), "both entered");
        exec.stop();
    }

    @Test
    void aNodeThrowingAsItTicksLeavesTheTreeTickingAndStopping() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addTask(new Thrower("Thrower"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        Thrower.onTick = true;
        assertThrows(IllegalStateException.class, () -> exec.tick(0.1f));
        Thrower.onTick = false;
        exec.logClear();
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f), "ticked again, not refused as reentrant");
        assertLog(exec, exec.expect("Thrower", "Tick"), "its task ticked");
        assertEquals(StateTreeRunStatus.STOPPED, exec.stop());
        assertLog(exec, exec.expect("Thrower", "ExitStopped"), "and left as it stops");
    }
}
