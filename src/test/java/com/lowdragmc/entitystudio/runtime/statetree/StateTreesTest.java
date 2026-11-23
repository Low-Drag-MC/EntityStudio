package com.lowdragmc.entitystudio.runtime.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAssets;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A state tree written in Java ({@link StateTrees}): found by id as a file is, compiled from what it would be saved as,
 * and refused at registration when it would not run as written.
 */
class StateTreesTest {

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        StateTreeSchemas.register("estest:no_enter_conditions", NoEnterConditions.class, NoEnterConditions::new);
    }

    /** Root ─ Idle (waits {@code Wait} seconds) ─ completed → Chase. */
    private static StateTreeEditorData guard() {
        StateTreeEditorData tree = new StateTreeEditorData();
        tree.schema = new StateTreeComponentSchema();
        tree.rootParameters.add("Wait", float.class);
        StateTreeEditorState root = tree.addSubTree("Root");
        StateTreeEditorState idle = root.addChildState("Idle");
        StateTreeEditorState chase = root.addChildState("Chase");
        StateTreeEditorNode<StateTreeDelayTask> delay = idle.addTask(new StateTreeDelayTask());
        tree.addPropertyBinding(
                PropertyBindingPath.parse(tree.rootParametersId, "Wait"),
                PropertyBindingPath.parse(delay.id, "duration"));
        idle.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, chase);
        chase.addTask(new StateTreeDelayTask());
        return tree;
    }

    @Test
    void aJavaTreeIsTheCompiledTreeItsIdNamesInEitherSpelling() {
        StateTrees.register("estest:java_guard", guard());

        ESAssets library = ESAssets.of();
        StateTree tree = library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:java_guard");
        assertNotNull(tree);
        assertEquals(3, tree.numStates());
        assertSame(
                tree,
                library.get(ESAssetKinds.COMPILED_STATE_TREE, RegistryRefs.pickerRef("estest:java_guard")),
                "made once for both spellings by one library");
        assertTrue(StateTrees.ids().contains("estest:java_guard"));
        assertTrue(ESAssets.registeredRefs(ESAssetKinds.STATE_TREE).contains("estest:java_guard"));
    }

    /** What is registered is what it would be saved as; compiled from that, it is the tree compiled from the model. */
    @Test
    void theRegisteredTreeIsTheOneTheModelCompilesTo() {
        StateTree direct = StateTreeAssetCompiler.compile("estest:direct", guard(), new StateTreeCompilerLog());
        assertNotNull(direct);
        StateTrees.register("estest:saved_guard", guard());
        StateTree saved = ESAssets.of().get(ESAssetKinds.COMPILED_STATE_TREE, "estest:saved_guard");

        assertNotNull(saved);
        assertEquals(direct.numStates(), saved.numStates());
        assertEquals(direct.numNodes(), saved.numNodes());
        assertEquals(direct.numTransitions(), saved.numTransitions());
    }

    @Test
    void aBindingToAFieldThatDoesNotExistIsRefused() {
        StateTreeEditorData tree = guard();
        StateTreeEditorNode<?> delay =
                tree.subTrees.getFirst().children.get(1).tasks.getFirst();
        tree.addPropertyBinding(
                PropertyBindingPath.parse(tree.rootParametersId, "Wait"),
                PropertyBindingPath.parse(delay.id, "durationOfOld"));
        assertThrows(IllegalArgumentException.class, () -> StateTrees.register("estest:bad_binding", tree));
        assertTrue(!StateTrees.has("estest:bad_binding"));
    }

    @Test
    void aTreeThatDoesNotCompileIsRefused() {
        StateTreeEditorData tree = guard();
        StateTreeEditorState self = tree.subTrees.getFirst().addChildState("Self");
        self.type = StateType.LINKED_ASSET;
        self.linkedAsset = "estest:links_itself";
        assertThrows(IllegalArgumentException.class, () -> StateTrees.register("estest:links_itself", tree));
    }

    /** A node the schema forbids would be cleared by validation, so the tree would not run as written: refused. */
    @Test
    void aNodeTheSchemaWouldDropIsRefused() {
        StateTreeEditorData tree = guard();
        tree.schema = new NoEnterConditions();
        tree.subTrees.getFirst().children.getFirst().addEnterCondition(new StateTreeCommonConditions.CompareInt());
        assertThrows(IllegalArgumentException.class, () -> StateTrees.register("estest:schema_drops", tree));
    }

    @Test
    void registeringLeavesTheTreeAsItWasWritten() {
        StateTreeEditorData tree = guard();
        StateTrees.register("estest:untouched", tree);
        assertNull(tree.ref, "not named by the registration");
        assertSame(StateTreeAssets.NONE, tree.assets, "and not compiled in place");
    }

    /** A second registration of an id is not even compiled: the first stays. */
    @Test
    void registeringAnIdTwiceKeepsTheFirst() {
        StateTrees.register("estest:twice", guard());
        StateTreeEditorData broken = guard();
        broken.subTrees.getFirst().addChildState("Self").type = StateType.LINKED_ASSET;
        broken.subTrees.getFirst().children.getLast().linkedAsset = "estest:twice";
        StateTrees.register("estest:twice", broken);
        assertEquals(
                3,
                ESAssets.of()
                        .get(ESAssetKinds.COMPILED_STATE_TREE, "estest:twice")
                        .numStates());
    }

    /** A Linked Asset state is checked against the trees registered before it: a schema of another kind is refused. */
    @Test
    void aLinkToARegisteredTreeOfAnotherSchemaIsRefused() {
        StateTreeEditorData other = new StateTreeEditorData();
        other.schema = new NoEnterConditions();
        other.addSubTree("Root").addTask(new StateTreeDelayTask());
        StateTrees.register("estest:other_kind", other);

        StateTreeEditorData tree = guard();
        StateTreeEditorState link = tree.subTrees.getFirst().addChildState("Link");
        link.type = StateType.LINKED_ASSET;
        link.linkedAsset = "estest:other_kind";
        assertThrows(IllegalArgumentException.class, () -> StateTrees.register("estest:links_other_kind", tree));
    }

    public static final class NoEnterConditions extends StateTreeComponentSchema {
        @Override
        public boolean allowEnterConditions() {
            return false;
        }
    }

    /** A task of a class nothing registered could not be saved, so it is not registered either. */
    @Test
    void aNodeOfAnUnregisteredClassIsRefused() {
        StateTreeEditorData tree = guard();
        tree.subTrees.getFirst().children.getFirst().addTask(new Unregistered());
        assertThrows(IllegalArgumentException.class, () -> StateTrees.register("estest:unregistered_task", tree));
    }

    public static final class Unregistered extends StateTreeTaskBase {}
}
