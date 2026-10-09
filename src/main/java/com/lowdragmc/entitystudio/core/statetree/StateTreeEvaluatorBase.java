package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>An evaluator: a value the whole tree reads</b> — Unreal's {@code FStateTreeEvaluatorBase} ({@code StateTreeEvaluatorBase.h:20-39}):
 * started with the tree, ticked every tick before any task, stopped with it; its Output properties are binding sources for
 * every node.
 */
public abstract class StateTreeEvaluatorBase extends StateTreeNodeBase {

    public void treeStart(StateTreeExecutionContext context) {
    }

    public void treeStop(StateTreeExecutionContext context) {
    }

    public void tick(StateTreeExecutionContext context, float deltaTime) {
    }
}
