package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeInstanceData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The object conditions, run in a tree</b> — Unreal's {@code StateTreeObjectConditions}: Object Is Valid (something, not
 * destroyed — Unreal's garbage), Object Equals (the same object, or both none), Object Class Is (of the class or under it;
 * false with either missing); each inverted too. The objects come in through bindings from the tree's parameters.
 */
class StateTreeObjectConditionsTest {

    /** A task that holds its state and does nothing. */
    public static class Hold extends StateTreeTaskBase {
        public Hold() {
            shouldCallTick = false;
        }
    }

    /** Something that can be destroyed — a component, as far as Is Valid is concerned. */
    static final class Thing implements Destroyable {
        boolean destroyed;

        @Override
        public boolean isDestroyed() {
            return destroyed;
        }
    }

    /** A thing of a class under {@link Thing}'s — for Class Is. */
    static class Animal {
    }

    static final class Pig extends Animal {
    }

    /**
     * Root ⟨params Left, Right: Object⟩ → A ⟨enter: the condition, its {@code leftPath} bound to Left and its
     * {@code rightPath} (if any) to Right⟩, B. Whether A was entered.
     */
    private static <D> boolean holds(StateTreeConditionBase condition, @Nullable Object left, String leftPath,
                                     @Nullable Object right, @Nullable String rightPath, Consumer<D> setUp) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeSchema();
        data.rootParameters.add("Left", Object.class);
        data.rootParameters.set("Left", left);
        data.rootParameters.add("Right", Object.class);
        data.rootParameters.set("Right", right);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new Hold());
        StateTreeEditorNode<StateTreeConditionBase> node = a.addEnterCondition(condition);
        setUp.accept(node.getInstanceData());
        data.addPropertyBinding(PropertyBindingPath.parse(data.rootParametersId, "Left"),
                PropertyBindingPath.parse(node.id, leftPath));
        if (rightPath != null) {
            data.addPropertyBinding(PropertyBindingPath.parse(data.rootParametersId, "Right"),
                    PropertyBindingPath.parse(node.id, rightPath));
        }
        root.addChildState("B").addTask(new Hold());
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = new StateTreeCompiler(log).compile(data);
        assertNotNull(tree, log.toString());
        StateTreeExecutionContext context = new StateTreeExecutionContext(new Object(), tree, new StateTreeInstanceData());
        context.start();
        List<String> active = context.getActiveStateNames();
        context.stop();
        return active.get(active.size() - 1).equals("A");
    }

    private static boolean isValid(@Nullable Object object, boolean invert) {
        StateTreeObjectConditions.IsValid condition = new StateTreeObjectConditions.IsValid();
        condition.invert = invert;
        return holds(condition, object, "object", null, null, d -> {
        });
    }

    private static boolean equals(@Nullable Object left, @Nullable Object right, boolean invert) {
        StateTreeObjectConditions.Equals condition = new StateTreeObjectConditions.Equals();
        condition.invert = invert;
        return holds(condition, left, "left", right, "right", d -> {
        });
    }

    private static boolean classIs(@Nullable Object object, @Nullable Class<?> type, boolean invert) {
        StateTreeObjectConditions.ClassIs condition = new StateTreeObjectConditions.ClassIs();
        condition.invert = invert;
        return holds(condition, object, "object", null, null,
                (StateTreeObjectConditions.ClassIs.Data d) -> d.type = type);
    }

    @Test
    void isValidIsSomethingNotDestroyed() {
        Thing thing = new Thing();
        assertTrue(isValid(thing, false), "something there");
        assertFalse(isValid(null, false), "nothing");
        thing.destroyed = true;
        assertFalse(isValid(thing, false), "destroyed — Unreal's garbage");
        assertTrue(isValid(thing, true), "inverted");
        assertTrue(isValid(new Object(), false), "an object with no say about being destroyed is there");
    }

    @Test
    void equalsIsTheSameObjectOrBothNone() {
        Thing thing = new Thing();
        assertTrue(equals(thing, thing, false), "the same object");
        assertFalse(equals(thing, new Thing(), false), "another, however alike");
        assertTrue(equals(null, null, false), "both none — not asked whether either is there");
        assertFalse(equals(thing, null, false), "one none");
        assertFalse(equals(thing, thing, true), "inverted");
    }

    @Test
    void classIsTakesTheClassAndTheClassesUnderIt() {
        assertTrue(classIs(new Pig(), Pig.class, false), "its own class");
        assertTrue(classIs(new Pig(), Animal.class, false), "a class above it");
        assertFalse(classIs(new Animal(), Pig.class, false), "a class under it is not");
        assertFalse(classIs(new Pig(), Thing.class, false), "another class");
        assertFalse(classIs(new Pig(), null, false), "no class");
        assertFalse(classIs(null, Pig.class, false), "no object");
        assertFalse(classIs(new Pig(), Pig.class, true), "inverted");
    }
}
