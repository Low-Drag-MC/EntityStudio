package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOpsTest.Sink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * <b>What every edit is followed by</b> ({@link StateTreeEditorValidation}) — Unreal's {@code ValidateStateTree}, step by
 * step: parents set again, duplicated ids made unique with their bindings copied, bindings into what is gone dropped and the
 * rest kept, link names caught up, what the schema forbids cleared, the theme kept whole. Research {@code ue-editor.md} §8.5.
 */
class StateTreeEditorValidationTest {

    /** An evaluator with an input — something global a binding can target. */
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

    /** Root → A (A1), B. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        root.addChildState("A").addChildState("A1");
        root.addChildState("B");
        return data;
    }

    private static StateTreeEditorState find(StateTreeEditorData data, String name) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data.forEachState(s -> {
            if (s.name.equals(name)) {
                found[0] = s;
            }
        });
        return found[0];
    }

    private static PropertyBindingPath value(StateTreeEditorData data) {
        return PropertyBindingPath.parse(data.rootParametersId, "Value");
    }

    private static Set<UUID> targets(StateTreeEditorData data) {
        Set<UUID> out = new HashSet<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            out.add(binding.targetPath().structId());
        }
        return out;
    }

    // ---- parents ----

    @Test
    void statesReadWithoutTheirParentsGetThemBack() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = new StateTreeEditorState("Root");
        StateTreeEditorState child = new StateTreeEditorState("Child");
        StateTreeEditorState grandchild = new StateTreeEditorState("Grandchild");
        root.children.add(child);
        child.children.add(grandchild);
        data.subTrees.add(root);
        StateTreeEditorValidation.validate(data);
        assertSame(root, child.parent());
        assertSame(child, grandchild.parent());
        assertNull(root.parent());
    }

    // ---- duplicated ids ----

    @Test
    void aDuplicatedNodeIdIsMadeUniqueAndTheBindingsIntoItCopied() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<Sink> first = find(data, "A1").addTask(new Sink());
        StateTreeEditorNode<Sink> second = find(data, "B").addTask(new Sink());
        second.id = first.id;
        StateTreeEditorPropertyBinding intoNode =
                new StateTreeEditorPropertyBinding(value(data), PropertyBindingPath.parse(first.id, "value"), false);
        StateTreeEditorPropertyBinding intoItsStruct = new StateTreeEditorPropertyBinding(
                value(data), PropertyBindingPath.parse(first.nodeId(), "name"), false);
        data.addPropertyBinding(intoNode);
        data.addPropertyBinding(intoItsStruct);
        StateTreeEditorValidation.validate(data);
        assertNotEquals(first.id, second.id);
        assertEquals(
                Set.of(first.id, second.id, first.nodeId(), second.nodeId()),
                targets(data),
                "Unreal's CopyBindings: the copy is bound as the original was, its own struct too");
        assertEquals(4, data.bindings.size());
    }

    @Test
    void aDuplicatedGlobalNodeIdIsMadeUniqueToo() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<Reads> evaluator = data.addEvaluator(new Reads());
        StateTreeEditorNode<Sink> global = data.addGlobalTask(new Sink());
        StateTreeEditorNode<Sink> task = find(data, "A").addTask(new Sink());
        global.id = evaluator.id;
        task.id = evaluator.id;
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(evaluator.id, "value"));
        StateTreeEditorValidation.validate(data);
        assertEquals(3, Set.of(evaluator.id, global.id, task.id).size(), "every one its own id");
        assertEquals(evaluator.id, data.bindings.getFirst().targetPath().structId(), "the first keeps its id");
    }

    @Test
    void aDuplicatedStateOrTransitionIdIsMadeUnique() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        b.id = a.id;
        StateTreeEditorTransition one = a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        StateTreeEditorTransition two = b.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        two.id = one.id;
        StateTreeEditorValidation.validate(data);
        assertNotEquals(a.id, b.id, "a repeated state id would make every link to it ambiguous");
        assertNotEquals(one.id, two.id);
    }

    // ---- bindings ----

    @Test
    void aBindingWhoseTargetIsGoneOrDoesNotResolveIsDroppedAndOneWhoseSourceIsGoneKept() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<Sink> sink = find(data, "A1").addTask(new Sink());
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(sink.id, "gone"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(UUID.randomUUID(), "value"));
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Missing"),
                PropertyBindingPath.parse(sink.id, "value"));
        StateTreeEditorValidation.validate(data);
        assertEquals(1, data.bindings.size(), "the path 'gone' does not resolve; the other target is no struct");
        assertEquals(
                "Missing",
                data.bindings.getFirst().sourcePath().toString(),
                "a source that does not resolve is kept, to be shown broken");
    }

    @Test
    void aBindingIntoAnElementPastTheEndOfAListMadeShorterIsDropped() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        a.parameters.add(
                "Waits", new StateTreePropertyType(List.class, int.class, StateTreePropertyType.Container.LIST));
        a.parameters.set("Waits", new java.util.ArrayList<>(List.of(1, 2, 3)));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(a.parametersId, "Waits[2]"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(a.parametersId, "Waits[1]"));
        StateTreeEditorValidation.validate(data);
        assertEquals(2, data.bindings.size(), "three elements: both kept");
        a.parameters.set("Waits", new java.util.ArrayList<>(List.of(1, 2)));
        StateTreeEditorValidation.validate(data);
        assertEquals(
                List.of("Waits[1]"),
                data.bindings.stream()
                        .map(binding -> binding.targetPath().toString())
                        .toList(),
                "two now: the one into the third goes, as Unreal's resolves it against the value");
    }

    @Test
    void aBindingIntoAGlobalNodeOrAStatesOwnStructIsKept() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<Reads> evaluator = data.addEvaluator(new Reads());
        StateTreeEditorNode<Sink> global = data.addGlobalTask(new Sink());
        StateTreeEditorState a = find(data, "A");
        a.parameters.add("Local", int.class);
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(evaluator.id, "value"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(global.id, "value"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(a.parametersId, "Local"));
        StateTreeEditorValidation.validate(data);
        assertEquals(Set.of(evaluator.id, global.id, a.parametersId), targets(data));
    }

    @Test
    void aBindingIntoANodeOfATypeThisBuildDoesNotHaveIsKept() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeUnknownNode> task =
                new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:task", null));
        find(data, "A").tasks.add(task);
        StateTreeEditorNode<StateTreeUnknownNode> condition =
                new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:condition", null));
        find(data, "B")
                .addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED)
                .conditions
                .add(condition);
        StateTreeEditorNode<StateTreeUnknownNode> evaluator =
                new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:evaluator", null));
        data.evaluators.add(evaluator);
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(task.id, "whatever"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(task.nodeId(), "knob"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(condition.id, "left"));
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(evaluator.id, "input"));
        StateTreeEditorValidation.validate(data);
        assertEquals(
                Set.of(task.id, task.nodeId(), condition.id, evaluator.id),
                targets(data),
                "kept with the node, to be saved back as they were read — nothing here can say they do not resolve");
    }

    // ---- link names ----

    @Test
    void linkNamesCatchUpWithTheirStates() {
        StateTreeEditorData data = tree();
        StateTreeEditorState b = find(data, "B");
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorTransition toB =
                a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        StateTreeEditorState linked = find(data, "A1");
        linked.type = StateType.LINKED;
        linked.linkedSubtree = StateTreeStateLink.to(b);
        StateTreeEditorTransition toGone = b.addTransition(
                TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, new StateTreeEditorState("Gone"));
        b.name = "Renamed";
        StateTreeEditorValidation.validate(data);
        assertEquals("Renamed", toB.state.name);
        assertEquals("Renamed", linked.linkedSubtree.name, "a linked subtree's too");
        assertEquals("Gone", toGone.state.name, "a link to a state that is gone keeps the name it had");
    }

    // ---- the schema ----

    @Test
    void whatTheSchemaForbidsIsCleared() {
        StateTreeEditorData data = tree();
        data.schema = new StateTreeSchema() {
            @Override
            public boolean allowEnterConditions() {
                return false;
            }

            @Override
            public boolean allowUtilityConsiderations() {
                return false;
            }

            @Override
            public boolean allowEvaluators() {
                return false;
            }
        };
        data.addEvaluator(new Reads());
        StateTreeEditorState a1 = find(data, "A1");
        a1.addEnterCondition(new StateTreeCommonConditions.CompareBool());
        a1.addConsideration(new StateTreeCommonConsiderations.Constant());
        a1.addTask(new Sink());
        StateTreeEditorValidation.validate(data);
        assertTrue(data.evaluators.isEmpty());
        assertTrue(a1.enterConditions.isEmpty());
        assertTrue(a1.considerations.isEmpty());
        assertEquals(1, a1.tasks.size(), "many tasks allowed: the tasks stay");
    }

    @Test
    void aStateUsesOnlyTheTaskListItsSchemaAllows() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 = find(data, "A1");
        a1.addTask(new Sink());
        a1.singleTask = new StateTreeEditorNode<>(new Sink());
        StateTreeEditorValidation.validate(data);
        assertEquals(1, a1.tasks.size());
        assertNull(a1.singleTask, "many tasks a state: its single task goes (StateTreeEditorSchema.cpp:67-74)");

        data.schema = new StateTreeSchema() {
            @Override
            public boolean allowMultipleTasks() {
                return false;
            }
        };
        a1.singleTask = new StateTreeEditorNode<>(new Sink());
        StateTreeEditorValidation.validate(data);
        assertTrue(
                a1.tasks.isEmpty(), "one task a state: its tasks go — none of them becomes the single task (:55-61)");
        assertEquals("A1", a1.singleTask.getNode().name, "and its single task is named after the state (:63-66)");
    }

    @Test
    void aTreeWithNoSchemaIsLeftAsItIs() {
        StateTreeEditorData data = tree();
        data.schema = null;
        StateTreeEditorNode<Reads> evaluator = data.addEvaluator(new Reads());
        StateTreeEditorState a1 = find(data, "A1");
        a1.addTask(new Sink());
        a1.singleTask = new StateTreeEditorNode<>(new Sink());
        data.addPropertyBinding(value(data), PropertyBindingPath.parse(evaluator.id, "value"));
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of(evaluator), data.evaluators);
        assertEquals(1, a1.tasks.size());
        assertTrue(a1.singleTask != null, "nothing cleared without a schema to say what is allowed");
        assertEquals(1, data.bindings.size());
    }

    // ---- the theme ----

    @Test
    void theThemeIsKeptWholeAndAStateWhoseColourWentIsDrawnInTheDefault() {
        StateTreeEditorData data = tree();
        StateTreeEditorColor red = new StateTreeEditorColor(UUID.randomUUID(), "Red", 0xFF0000);
        data.colors.add(red);
        StateTreeEditorState a = find(data, "A");
        a.colorRef = red.id;
        StateTreeEditorValidation.validate(data);
        assertEquals(red.id, a.colorRef, "a colour the theme has stays");
        assertEquals(0xFF0000, data.colorOf(a));
        data.colors.remove(red);
        StateTreeEditorValidation.validate(data);
        assertEquals(StateTreeEditorColor.DEFAULT_ID, a.colorRef);
        data.colors.clear();
        StateTreeEditorValidation.validate(data);
        assertEquals(
                List.of(StateTreeEditorColor.defaultColor()), data.colors, "a theme left empty gets the default back");
        assertEquals(StateTreeEditorColor.DEFAULT_RGB, data.colorOf(a));
    }
}
