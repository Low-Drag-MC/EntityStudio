package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG2;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG3;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStructA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Events — ours, written against Unreal's {@code FStateTreeEventQueue::SendEvent} / {@code ConsumeEvent} and the
 * consumption in {@code TriggerTransitions} and selection ({@code RequestTransitionInternal}): no Unreal test leaves an
 * event unconsumed, consumes one from a task, reads its origin or fills the queue ({@code ue-test-suite.md} §4.4).
 */
class StateTreeEventTest extends StateTreeTestBase {

    /**
     * Root ⟨T: OnEvent Tag1 → Y, High⟩ → A ⟨T: OnEvent Tag1 → X, Normal⟩, X, Y. Transitions are tried leaf first and a
     * later one only when strictly higher ({@code TriggerTransitions}), so Root's sees the event only if A's left it in the
     * queue.
     */
    private static String afterTag1(boolean consumeOnSelect) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState x = root.addChildState("X");
        StateTreeEditorState y = root.addChildState("Y");
        a.addTask(new StandNoTick("TaskA"));
        x.addTask(new StandNoTick("TaskX"));
        y.addTask(new StandNoTick("TaskY"));
        StateTreeEditorTransition fromA =
                a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, x);
        fromA.requiredEvent.consumeEventOnSelect = consumeOnSelect;
        StateTreeEditorTransition fromRoot =
                root.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, y);
        fromRoot.priority = TransitionPriority.HIGH;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "A");
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        return exec.getActiveStateNames().get(exec.getActiveStateNames().size() - 1);
    }

    @Test
    void aConsumedEventIsGoneForTheTransitionsAfterIt() {
        assertEquals("X", afterTag1(true));
    }

    @Test
    void anEventNotConsumedOnSelectReachesLaterTransitions() {
        assertEquals("Y", afterTag1(false));
    }

    /**
     * Root ⟨T: OnEvent Tag1 → Y, High⟩ → A ⟨T: OnTick → B⟩, B (requires Tag1), Y. Selecting B uses the queued Tag1; Root's
     * later, higher transition sees it only if B left it there. (Inside an entered state's tasks the queue is already
     * cleared — Unreal clears it as the transition pass ends, in {@code TriggerTransitions}, before the transition is
     * carried out.)
     */
    @Test
    void aRequiredEventNotConsumedOnSelectStaysForLaterTransitions() {
        for (boolean consume : new boolean[] {true, false}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorState b = root.addChildState("B");
            StateTreeEditorState y = root.addChildState("Y");
            a.addTask(new StandNoTick("TaskA"));
            b.addTask(new StandNoTick("TaskB"));
            y.addTask(new StandNoTick("TaskY"));
            b.hasRequiredEventToEnter = true;
            b.requiredEventToEnter.tag = TAG1;
            b.requiredEventToEnter.consumeEventOnSelect = consume;
            // not an event transition: Unreal's compiler refuses one whose event differs from the target's required one
            a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b);
            root.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, y).priority =
                    TransitionPriority.HIGH;
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            assertActive(exec, "Root", "A");
            exec.sendEvent(TAG1);
            exec.tick(0.1f);
            assertActive(exec, "Root", consume ? "B" : "Y");
        }
    }

    /** A task that takes the first Tag1 event out of the queue when transitions are tried, before its state's own. */
    static class Consumer extends StateTreeTaskBase {
        StateTreeLinker.Handle<TestLog> logHandle;

        Consumer() {
            shouldCallTick = false;
            shouldAffectTransitions = true;
        }

        Consumer(String name) {
            this();
            this.name = name;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public void triggerTransitions(StateTreeExecutionContext context) {
            for (StateTreeEvent.Shared event : context.getEventsToProcess()) {
                if (event.get().tag().equals(TAG1)) {
                    context.getExternalData(logHandle)
                            .log(name, "Consumed from " + event.get().origin());
                    context.consumeEvent(event);
                    return;
                }
            }
        }
    }

    @Test
    void aTaskCanConsumeAnEventBeforeItsStatesTransitions() {
        for (boolean withConsumer : new boolean[] {false, true}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorState x = root.addChildState("X");
            a.addTask(new StandNoTick("TaskA"));
            if (withConsumer) {
                a.addTask(new Consumer("Consumer"));
            }
            x.addTask(new StandNoTick("TaskX"));
            a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, x);
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            exec.sendEvent(TAG1, null, "the test");
            exec.tick(0.1f);
            if (withConsumer) {
                assertActive(exec, "Root", "A");
                assertLog(exec, exec.expect("Consumer", "Consumed from the test"), "the origin travels with the event");
            } else {
                assertActive(exec, "Root", "X");
            }
        }
    }

    /** Unreal's {@code ForEachEvent}: in order — one consumed as it is visited, the walk going on, and a break stopping it. */
    @Test
    void forEachEventConsumesAsItGoesAndBreaks() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addChildState("A").addTask(new StandNoTick("TaskA"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.sendEvent(TAG1, null, "first");
        exec.sendEvent(TAG2, null, "second");
        exec.sendEvent(TAG1, null, "third");
        exec.sendEvent(TAG3, null, "fourth");
        List<String> visited = new ArrayList<>();
        exec.forEachEvent(event -> {
            visited.add(event.get().origin());
            if (event.get().tag().equals(TAG3)) {
                return StateTreeEventQueue.Visit.BREAK;
            }
            return event.get().tag().equals(TAG1)
                    ? StateTreeEventQueue.Visit.CONSUME
                    : StateTreeEventQueue.Visit.CONTINUE;
        });
        assertEquals(
                List.of("first", "second", "third", "fourth"), visited, "each once, in order, through the consumed");
        assertEquals(
                List.of("second", "fourth"),
                exec.getEventsToProcess().stream()
                        .map(event -> event.get().origin())
                        .toList(),
                "the Tag1s taken away, the rest in order");
        exec.forEachEvent(event -> StateTreeEventQueue.Visit.BREAK);
        assertEquals(2, exec.getEventsToProcess().size(), "a break at once takes nothing");
    }

    @Test
    void theQueueHoldsSixtyFourEvents() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addChildState("A").addTask(new StandNoTick("TaskA"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        for (int i = 0; i < StateTreeEventQueue.MAX_ACTIVE_EVENTS; i++) {
            exec.sendEvent(TAG1);
        }
        assertEquals(64, exec.getEventsToProcess().size());
        assertEquals(0, exec.captured.errors.size());
        // FStateTreeEventQueue::SendEvent's error, word for word
        expectError("SendEvent: Too many events send on '" + exec.getOwner() + "'. Dropping event " + TAG2, 1);
        exec.sendEvent(TAG2);
        assertEquals(64, exec.getEventsToProcess().size(), "the 65th is dropped");
        assertEquals(1, exec.captured.errors.size());
        exec.tick(0.1f);
        assertEquals(0, exec.getEventsToProcess().size(), "a tick clears them");
        exec.sendEvent(TAG2);
        assertEquals(1, exec.getEventsToProcess().size());
    }

    @Test
    void anEventNeedsATagOrAPayload() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addChildState("A").addTask(new StandNoTick("TaskA"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        // FStateTreeEventQueue::SendEvent's error, word for word
        expectError(
                "SendEvent: An event with an invalid tag and payload has been sent to '" + exec.getOwner()
                        + "'. This is not allowed.",
                1);
        exec.sendEvent(GameplayTag.NONE, null, "");
        assertEquals(0, exec.getEventsToProcess().size());
        assertEquals(1, exec.captured.errors.size());
        exec.sendEvent(GameplayTag.NONE, new PropertyStructA(3), "");
        assertEquals(1, exec.getEventsToProcess().size(), "a payload alone is an event");
        exec.sendEvent(TAG1, null, "");
        assertEquals(2, exec.getEventsToProcess().size(), "a tag alone too");
        assertFalse(exec.getEventsToProcess().get(0).get().hasTag());
    }

    @Test
    void anEventWithAPayloadButNoTagMatchesATransitionThatAsksOnlyForThePayload() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState x = root.addChildState("X");
        a.addTask(new StandNoTick("TaskA"));
        x.addTask(new StandNoTick("TaskX"));
        StateTreeEditorTransition t = a.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, x);
        t.requiredEvent.payloadStruct = PropertyStructA.class;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.sendEvent(TAG1, null, "");
        exec.tick(0.1f);
        assertActive(exec, "Root", "A");
        exec.sendEvent(GameplayTag.NONE, new PropertyStructA(1), "");
        exec.tick(0.1f);
        assertActive(exec, "Root", "X");
    }
}
