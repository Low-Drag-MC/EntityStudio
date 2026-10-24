package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestLog;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * <b>Unreal's test harness, ported</b> ({@code ue-test-suite.md} §2): a schema with no context and settable selection rules,
 * an execution context that owns a {@link TestLog} and hands it to the nodes as external data, the log's
 * {@code Expect(…).Then(…)} (searching forward from the last match, inclusive; names and messages compared ignoring case, as
 * Unreal's {@code FName} and {@code FString} compare), the six sibling test tags, and a log that keeps each context's
 * warnings and errors.
 */
final class StateTreeTestSupport {

    private StateTreeTestSupport() {
    }

    /** {@code Test.StateTree.Tag} … {@code Tag6}: siblings, none under another. */
    static final GameplayTag TAG1 = GameplayTag.of("Test.StateTree.Tag");
    static final GameplayTag TAG2 = GameplayTag.of("Test.StateTree.Tag2");
    static final GameplayTag TAG3 = GameplayTag.of("Test.StateTree.Tag3");
    static final GameplayTag TAG4 = GameplayTag.of("Test.StateTree.Tag4");
    static final GameplayTag TAG5 = GameplayTag.of("Test.StateTree.Tag5");
    static final GameplayTag TAG6 = GameplayTag.of("Test.StateTree.Tag6");

    /** Unreal's {@code UStateTreeTestSchema} ({@code StateTreeTest.h:9-39}); ours also lets a test forbid sleeping. */
    static final class TestSchema extends StateTreeSchema {
        int rules = StateTreeTypes.SelectionRules.DEFAULT;
        boolean scheduledTickAllowed = true;

        @Override
        public List<ContextDataDesc> contextData() {
            return List.of();
        }

        @Override
        public int stateSelectionRules() {
            return rules;
        }

        @Override
        public boolean isScheduledTickAllowed() {
            return scheduledTickAllowed;
        }
    }

    /** Unreal's {@code UStateTreeTestSchema2} ({@code StateTreeTest.h:41-45}): a schema of another class, nothing else. */
    static final class TestSchema2 extends StateTreeSchema {
        @Override
        public List<ContextDataDesc> contextData() {
            return List.of();
        }
    }

    /** Unreal's {@code NewStateTree}: editor data with the test schema. */
    static StateTreeEditorData newEditorData() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new TestSchema();
        return data;
    }

    /** Compiles, failing the test with the compiler's messages when it does not. */
    static StateTree compile(StateTreeEditorData data) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = new StateTreeCompiler(log).compile(data);
        assertNotNull(tree, () -> "StateTree should compile: " + log);
        return tree;
    }

    /** Compiles; null when it does not. */
    static StateTree tryCompile(StateTreeEditorData data, StateTreeCompilerLog log) {
        return new StateTreeCompiler(log).compile(data);
    }

    /** Unreal's {@code State.Type = LinkedAsset; State.SetLinkedStateAsset(&Asset)}. */
    static void linkAsset(StateTreeEditorData data, StateTreeEditorState state, String asset) {
        state.type = StateTreeTypes.StateType.LINKED_ASSET;
        StateTreeEditorOps.setLinkedStateAsset(data, state, asset);
    }

    /**
     * <b>The assets of a test</b> — Unreal's {@code NewStateTree()} objects as a Linked Asset state points at them: each tree
     * by its reference, a new compile replacing it there (not in place, as Unreal's compile is), so a tree that links one
     * picks the new compile up the next time it enters it (L.29) without being compiled again itself.
     */
    static final class TestAssets implements StateTreeAssets {
        private final java.util.Map<String, StateTree> trees = new java.util.HashMap<>();

        @Override
        public StateTree get(String ref) {
            return trees.get(ref);
        }

        /** {@code data} made the asset {@code ref}: it finds what it links here. */
        StateTreeEditorData adopt(String ref, StateTreeEditorData data) {
            data.ref = ref;
            data.assets = this;
            return data;
        }

        /** Unreal's {@code Compiler.Compile(StateTreeN)}: the asset {@code ref}'s tree is now {@code data} compiled. */
        StateTree compile(String ref, StateTreeEditorData data) {
            StateTree tree = StateTreeTestSupport.compile(adopt(ref, data));
            tree.setName(ref);
            trees.put(ref, tree);
            return tree;
        }

        /** The asset {@code ref} deleted: a tree linking it finds nothing there. */
        void remove(String ref) {
            trees.remove(ref);
        }
    }

    /** Every context's log in the running test, for {@link StateTreeTestBase}'s checks. */
    static final List<CapturingLog> LOGS = Collections.synchronizedList(new ArrayList<>());

    /** A context's warnings and errors, kept for {@link StateTreeTestBase} (Unreal's automation log capture). */
    static final class CapturingLog implements StateTreeLog {
        final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        final List<String> errors = Collections.synchronizedList(new ArrayList<>());

        CapturingLog() {
            LOGS.add(this);
        }

        @Override
        public void warning(String message) {
            warnings.add(message);
        }

        @Override
        public void error(String message) {
            errors.add(message);
        }
    }

    /** The handle of the state with this name, or invalid. */
    static int stateNamed(StateTree tree, String name) {
        for (int i = 0; i < tree.numStates(); i++) {
            if (tree.state(i).name().equals(name)) {
                return i;
            }
        }
        return StateTreeStateHandle.INVALID;
    }

    /** Unreal's {@code FTestStateTreeExecutionContext}: the log belongs to the context, not the instance data. */
    static final class TestContext extends StateTreeExecutionContext {
        final TestLog testLog = new TestLog();
        final CapturingLog captured = new CapturingLog();

        TestContext(StateTree tree, StateTreeInstanceData instanceData) {
            this(tree, tree, instanceData);
        }

        TestContext(Object owner, StateTree tree, StateTreeInstanceData instanceData) {
            super(owner, tree, instanceData);
            setLog(captured);
            setExternalDataCollector((context, stateTree, descs, out) -> {
                for (int i = 0; i < descs.size(); i++) {
                    if (descs.get(i).type() == TestLog.class) {
                        out[i] = testLog;
                        break;
                    }
                }
                return true;
            });
        }

        void logClear() {
            testLog.items.clear();
        }

        LogOrder expect(String name) {
            return new LogOrder(0).then(name);
        }

        LogOrder expect(String name, String message) {
            return new LogOrder(0).then(name, message);
        }

        /** Exactly these, in order, over every frame — Unreal's {@code ExpectInActiveStates}. */
        boolean expectInActiveStates(String... names) {
            List<String> active = getActiveStateNames();
            if (active.size() != names.length) {
                return false;
            }
            for (int i = 0; i < names.length; i++) {
                if (!active.get(i).equalsIgnoreCase(names[i])) {
                    return false;
                }
            }
            return true;
        }

        String logDump() {
            StringBuilder out = new StringBuilder();
            for (TestLog.Item item : testLog.items) {
                out.append("\n  ").append(item.name()).append(": ").append(item.message());
            }
            return out.toString();
        }

        /** Unreal's {@code FLogOrder}: a position in the log; {@code then} searches from it, inclusive. */
        final class LogOrder {
            private final int index;

            LogOrder(int index) {
                this.index = index;
            }

            LogOrder then(String name) {
                int next = index;
                while (next < testLog.items.size()) {
                    if (testLog.items.get(next).name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) {
                        break;
                    }
                    next++;
                }
                return new LogOrder(next);
            }

            LogOrder then(String name, String message) {
                int next = index;
                while (next < testLog.items.size()) {
                    TestLog.Item item = testLog.items.get(next);
                    if (item.name().equalsIgnoreCase(name) && item.message().equalsIgnoreCase(message)) {
                        break;
                    }
                    next++;
                }
                return new LogOrder(next);
            }

            boolean found() {
                return index < testLog.items.size();
            }
        }
    }

    static void assertLog(TestContext exec, TestContext.LogOrder order, String what) {
        if (!order.found()) {
            fail(what + " — log:" + exec.logDump());
        }
    }

    static void assertNoLog(TestContext exec, TestContext.LogOrder order, String what) {
        if (order.found()) {
            fail(what + " — log:" + exec.logDump());
        }
    }

    static void assertActive(TestContext exec, String... names) {
        if (!exec.expectInActiveStates(names)) {
            fail("expected active " + String.join(", ", names) + " but was " + exec.getActiveStateNames());
        }
    }
}
