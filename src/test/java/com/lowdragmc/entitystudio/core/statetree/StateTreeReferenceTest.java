package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG2;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG3;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Not Unreal's tests — {@code StateTreeReference.cpp} and {@code FStateTreeReferenceOverrides}: a reference's parameters
 * follow its tree but for the ones set there, and the override table's add / remove.
 */
class StateTreeReferenceTest extends StateTreeTestBase {

    /** A tree whose root parameters are {@code names}, ints, each defaulting to its place plus one. */
    private static StateTree treeOf(String... names) {
        StateTreeEditorData data = newEditorData();
        for (int i = 0; i < names.length; i++) {
            data.rootParameters.add(names[i], int.class).set(names[i], i + 1);
        }
        data.addSubTree("Root");
        return compile(data);
    }

    @Test
    void aReferenceTakesItsTreesParameters() {
        StateTree tree = treeOf("A", "B");
        StateTreeReference reference = StateTreeReference.of(tree);
        assertTrue(reference.isValid());
        assertSame(tree, reference.getStateTree());
        assertTrue(reference.getParameters().sameStruct(tree.defaultParameters));
        assertEquals(1, reference.getParameters().get("A"));
        assertEquals(2, reference.getParameters().get("B"));
        assertEquals(List.of(), reference.propertyOverrides());
    }

    @Test
    void aValueSetButNotOverriddenIsPutBackToTheTrees() {
        StateTreeReference reference = StateTreeReference.of(treeOf("A"));
        reference.getParameters().set("A", 7);
        assertTrue(reference.requiresParametersSync());
        assertEquals(1, reference.getParameters().get("A"), "auto-fixed as it is read");
        assertFalse(reference.requiresParametersSync());
    }

    @Test
    void anOverriddenValueStaysUntilTheOverrideIsTakenOff() {
        StateTree tree = treeOf("A");
        UUID a = tree.defaultParameters.entry("A").id();
        StateTreeReference reference = StateTreeReference.of(tree);
        reference.setPropertyOverridden(a, true);
        reference.getParameters().set("A", 7);
        assertTrue(reference.isPropertyOverridden(a));
        assertFalse(reference.requiresParametersSync());
        assertEquals(7, reference.getParameters().get("A"));
        reference.setPropertyOverridden(a, false);
        assertFalse(reference.isPropertyOverridden(a));
        assertEquals(1, reference.getParameters().get("A"), "the tree's again");
    }

    @Test
    void anotherTreeKeepsTheOverridesItHasAPropertyFor() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("A", int.class).set("A", 1);
        data.addSubTree("Root");
        StateTree first = compile(data);
        UUID a = first.defaultParameters.entry("A").id();
        StateTreeReference reference = StateTreeReference.of(first);
        reference.setPropertyOverridden(a, true);
        reference.getParameters().set("A", 7);

        // the same asset saved again with one more parameter: A's override kept, B the tree's
        data.rootParameters.add("B", int.class).set("B", 2);
        StateTree second = compile(data);
        reference.setStateTree(second);
        assertEquals(7, reference.getParameters().get("A"));
        assertEquals(2, reference.getParameters().get("B"));
        assertEquals(List.of(a), reference.propertyOverrides());

        // a tree without A: the override dropped
        reference.setStateTree(treeOf("B"));
        assertEquals(List.of(), reference.propertyOverrides());
        assertEquals(1, reference.getParameters().get("B"));
    }

    @Test
    void noTreeNoParameters() {
        StateTreeReference reference = StateTreeReference.of(treeOf("A"));
        reference.setStateTree(null);
        assertFalse(reference.isValid());
        assertEquals(0, reference.getParameters().size());
        reference.getParameters().add("X", int.class);
        assertTrue(reference.requiresParametersSync(), "a parameter with no tree");
        assertEquals(0, reference.getParameters().size(), "auto-fixed as it is read");
    }

    @Test
    void aCopyIsAValueOfItsOwn() {
        StateTree tree = treeOf("A");
        UUID a = tree.defaultParameters.entry("A").id();
        StateTreeReference reference = StateTreeReference.of(tree);
        reference.setPropertyOverridden(a, true);
        reference.getParameters().set("A", 7);
        StateTreeReference copy = reference.copy();
        copy.getParameters().set("A", 9);
        copy.setPropertyOverridden(a, false);
        assertSame(tree, copy.getStateTree());
        assertNotSame(reference.getParameters(), copy.getParameters());
        assertEquals(7, reference.getParameters().get("A"));
        assertTrue(reference.isPropertyOverridden(a));
    }

    @Test
    void anOverrideForATagTakesThePlaceOfTheOneThereAndRemovingMovesTheLastIn() {
        StateTree one = treeOf("A");
        StateTree two = treeOf("B");
        StateTree three = treeOf("C");
        StateTreeReferenceOverrides overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(TAG1, StateTreeReference.of(one));
        overrides.addOverride(TAG2, StateTreeReference.of(two));
        overrides.addOverride(TAG3, StateTreeReference.of(three));
        overrides.addOverride(TAG1, StateTreeReference.of(two));
        assertEquals(List.of(TAG1, TAG2, TAG3), tags(overrides), "replaced where it was");
        assertSame(two, overrides.getOverrideItems().get(0).stateTreeReference().getStateTree());

        assertTrue(overrides.removeOverride(TAG1));
        assertEquals(List.of(TAG3, TAG2), tags(overrides), "the last one moved into its place");
        assertFalse(overrides.removeOverride(TAG1), "none left for the tag");
        overrides.reset();
        assertEquals(List.of(), overrides.getOverrideItems());
    }

    @Test
    void anOverrideAddedIsACopyOfTheReference() {
        StateTree tree = treeOf("A");
        StateTreeReference reference = StateTreeReference.of(tree);
        StateTreeReferenceOverrides overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(TAG1, reference);
        reference.setStateTree(treeOf("B"));
        assertSame(
                tree, overrides.getOverrideItems().get(0).stateTreeReference().getStateTree());
        StateTreeReferenceOverrides copy = overrides.copy();
        assertNotSame(
                overrides.getOverrideItems().get(0).stateTreeReference(),
                copy.getOverrideItems().get(0).stateTreeReference());
    }

    private static List<GameplayTag> tags(StateTreeReferenceOverrides overrides) {
        return overrides.getOverrideItems().stream()
                .map(StateTreeReferenceOverrides.Item::stateTag)
                .toList();
    }
}
