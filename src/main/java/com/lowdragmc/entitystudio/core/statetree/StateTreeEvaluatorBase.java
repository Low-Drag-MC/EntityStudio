package com.lowdragmc.entitystudio.core.statetree;

/**
 * An evaluator: a value the whole tree reads — Unreal's {@code FStateTreeEvaluatorBase}: started with the tree, ticked
 * every tick before any task, stopped with it; its properties are binding sources for every node.
 */
public abstract class StateTreeEvaluatorBase extends StateTreeNodeBase {

    public void treeStart(StateTreeExecutionContext context) {}

    public void treeStop(StateTreeExecutionContext context) {}

    public void tick(StateTreeExecutionContext context, float deltaTime) {}
}
