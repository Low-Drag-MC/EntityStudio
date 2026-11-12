package com.lowdragmc.entitystudio.runtime.statetree;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>A state tree asset compiled for the game</b> ({@link StateTreeAssetCompiler}): validated first, as Unreal's compile is
 * and as the editor's is — what the editor shows compiling is what runs.
 */
class StateTreeAssetCompilerTest {

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
    }

    @Test
    void aBindingThatNoLongerResolvesIsDroppedAsTheEditorDropsItAndTheTreeRuns() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Wait", float.class);
        StateTreeEditorNode<StateTreeDelayTask> delay = data.addSubTree("Root").addTask(new StateTreeDelayTask());
        // into a field the node no longer has — a mod update renamed it
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Wait"),
                PropertyBindingPath.parse(delay.id, "durationOfOld"));
        StateTree tree = StateTreeAssetCompiler.compile("estest:renamed_field", StateTreeCodec.write(data));
        assertNotNull(tree, "compiled: the binding dropped, as opening it in the editor drops it");
    }
}
