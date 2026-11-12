package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog.Message;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.junit.jupiter.api.Test;

/**
 * <b>A compiler message says which state it is about</b> — Unreal's {@code FStateTreeCompilerLogStateScope}, which the editor's
 * Compiler Results use to select the state a message is clicked for: what is said while a state is made, while its tasks and
 * parameters are, while its transitions are and while its considerations are carries the state; what is said about the tree
 * itself, after the states, carries none.
 */
class StateTreeCompilerMessagesTest {

    /** An evaluator with an input — bound to a parameter that is not there, the compiler says so about the tree. */
    public static class Reads extends StateTreeEvaluatorBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int value;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    /** A condition with an input — left unbound, the compiler names it in its message. */
    public static class Unbound extends StateTreeConditionBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int value;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            return true;
        }
    }

    private static Message saying(StateTreeCompilerLog log, String text) {
        for (Message message : log.messages()) {
            if (message.text().contains(text)) {
                return message;
            }
        }
        throw new AssertionError("nothing says '" + text + "': " + log);
    }

    private static void about(Message message, StateTreeEditorState state) {
        assertEquals(state.id, message.stateId(), message + " is about " + state.name);
        assertEquals(state.name, message.stateName());
    }

    @Test
    void aWarningWhileAStateIsMadeOrItsTransitionsOrConsiderationsAreIsAboutThatState() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState rate = root.addChildState("Rate");
        rate.hasCustomTickRate = true;
        rate.customTickRate = -1f;
        StateTreeEditorState sub = data.addSubTree("Sub", StateType.SUBTREE);
        StateTreeEditorState jumper = root.addChildState("Jumper");
        jumper.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, sub);
        StateTreeEditorState weighed = root.addChildState("Weighed");
        weighed.addConsideration(new StateTreeCommonConsiderations.Constant());
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNotNull(new StateTreeCompiler(log).compile(data), log.toString());
        about(saying(log, "custom tick rate has to be greater"), rate);
        about(saying(log, "Transitioning directly to a Subtree State"), jumper);
        about(saying(log, "Utility Considerations data are compiled but they don't have effect"), weighed);
    }

    @Test
    void anErrorWhileAStatesParametersAreMadeIsAboutThatState() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addChildState("Fine");
        StateTreeEditorState waiting = root.addChildState("Waiting");
        waiting.hasRequiredEventToEnter = true;
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(log).compile(data));
        about(saying(log, "Event is marked as required, but isn't set up"), waiting);
    }

    @Test
    void anUnnamedNodeGoesByItsTypesNameAndAConditionByWhereItIs() {
        StateTreeNodeTypes.register("estest:unbound_input", Unbound.class, Unbound::new);
        for (boolean onTransition : new boolean[] {false, true}) {
            StateTreeEditorData data = new StateTreeEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorState b = root.addChildState("B");
            if (onTransition) {
                a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b)
                        .addCondition(new Unbound());
            } else {
                a.addEnterCondition(new Unbound());
            }
            StateTreeCompilerLog log = new StateTreeCompilerLog();
            assertNull(new StateTreeCompiler(log).compile(data));
            // no translation here for the test's type: its id, as Unreal's display name where no text is at hand
            saying(
                    log,
                    "Input property 'value' on Root/A/" + (onTransition ? "Transition[0]" : "EnterConditions")
                            + "/estest:unbound_input is expected to have a binding.");
        }
    }

    @Test
    void anErrorAboutTheTreeItselfAfterTheStatesIsAboutNoState() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState last = root.addChildState("Last");
        last.hasCustomTickRate = true;
        last.customTickRate = -1f;
        StateTreeEditorNode<Reads> evaluator = data.addEvaluator(new Reads());
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Missing"),
                PropertyBindingPath.parse(evaluator.id, "value"));
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(log).compile(data));
        about(saying(log, "custom tick rate has to be greater"), last);
        Message evaluatorError = saying(log, "Missing");
        assertNull(
                evaluatorError.stateId(), "said about the evaluator, after the last state was made: " + evaluatorError);
        assertEquals("", evaluatorError.stateName());
    }
}
