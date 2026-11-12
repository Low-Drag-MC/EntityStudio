package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>One active state's data</b> — the slots Unreal gives each state in its instance-data stack (doc 52 research A.2
 * {@code InstanceDataNum}): its parameters, the event it was entered with (when it requires one), and each task's instance
 * data, made from the tree's defaults when the state is entered as a new instance.
 */
final class StateTreeStateInstanceData {

    final int handle;

    @Nullable
    StateTreePropertyBag parameters;

    @Nullable
    StateTreeEvent.Shared event;
    /** By {@code nodeIndex − tasksBegin}. */
    final Object[] tasks;

    StateTreeStateInstanceData(StateTree tree, int handle) {
        this.handle = handle;
        StateTreeCompactState state = tree.states[handle];
        this.parameters = state.parameters == null ? null : state.parameters.copy();
        this.tasks = new Object[state.tasksNum];
        for (int i = 0; i < state.tasksNum; i++) {
            Object template = tree.defaultInstanceData[state.tasksBegin + i];
            tasks[i] = template == null ? null : StateTreeStructs.copy(template);
        }
    }
}
