package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A compiled state</b> — Unreal's {@code FCompactStateTreeState} ({@code StateTreeTypes.h:774-1039}): ranges into the tree's
 * arrays and flags worked out once (doc 52 research A.2). States are stored depth first, pre-order: a state's descendants are
 * {@code [childrenBegin, childrenEnd)}, and a child's next sibling is that child's {@code childrenEnd}.
 */
public final class StateTreeCompactState {

    String name = "";
    GameplayTag tag = GameplayTag.NONE;
    int parent = StateTreeStateHandle.INVALID;
    int childrenBegin;
    int childrenEnd;
    int depth;

    int tasksBegin;
    int tasksNum;
    int enabledTasksNum;
    int enterConditionsBegin;
    int enterConditionsNum;
    int considerationsBegin;
    int considerationsNum;
    float weight = 1.0f;
    int transitionsBegin;
    int transitionsNum;

    SelectionBehavior selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;
    StateType type = StateType.STATE;
    boolean enabled = true;

    /** Unreal's {@code EventDataIndex.IsValid()}: the state needs an event to be entered. */
    boolean hasRequiredEventToEnter;

    StateTreeEventDesc requiredEventToEnter = StateTreeEventDesc.NONE;
    boolean consumeEventOnSelect = true;
    boolean checkPrerequisitesWhenActivatingChildDirectly;

    StateTreeTasksStatus.Mask completionMask;

    boolean hasTransitionTasks;
    boolean hasStateChangeConditions;
    boolean hasTickTriggerTransitions;
    boolean hasEventTriggerTransitions;
    boolean hasDelegateTriggerTransitions;
    boolean hasCompletedTriggerTransitions;
    boolean hasSucceededTriggerTransitions;
    boolean hasFailedTriggerTransitions;
    boolean hasTickTasks;
    boolean hasTickTasksOnlyOnEvents;
    boolean cachedRequestTick;
    boolean cachedRequestTickOnlyOnEvents;
    boolean hasCustomTickRate;
    float customTickRate;

    /** The state's parameters as compiled, or null. */
    @Nullable
    StateTreePropertyBag parameters;

    int parameterBindingsBatch = -1;
    boolean copyParameterBindingsOnTick;

    /** A Linked state's subtree. */
    int linkedState = StateTreeStateHandle.INVALID;
    /** A Linked Asset state's asset, by its reference — found through {@link StateTree#linkedAsset} each time. */
    @Nullable
    String linkedAsset;
    /**
     * Whether a linked override for its tag may run another tree in its place — Unreal's
     * {@code bCanOverrideLinkedAssetAtRuntime}: not when its parameters take part in a binding of its own.
     */
    boolean canOverrideLinkedAssetAtRuntime = true;

    public String name() {
        return name;
    }

    public GameplayTag tag() {
        return tag;
    }

    public int parent() {
        return parent;
    }

    public int childrenBegin() {
        return childrenBegin;
    }

    public int childrenEnd() {
        return childrenEnd;
    }

    public boolean hasChildren() {
        return childrenEnd > childrenBegin;
    }

    public int tasksBegin() {
        return tasksBegin;
    }

    public int tasksNum() {
        return tasksNum;
    }

    public int transitionsBegin() {
        return transitionsBegin;
    }

    public int transitionsNum() {
        return transitionsNum;
    }

    public SelectionBehavior selectionBehavior() {
        return selectionBehavior;
    }

    public StateType type() {
        return type;
    }

    public boolean enabled() {
        return enabled;
    }

    public float weight() {
        return weight;
    }

    public int depth() {
        return depth;
    }

    /** {@code StateTreeTypes.h:797-800}. */
    boolean shouldTickTasks(boolean hasEvents) {
        return hasTickTasks || (hasEvents && hasTickTasksOnlyOnEvents);
    }

    /** {@code StateTreeTypes.h:803-806}. */
    boolean shouldTickTransitions(boolean hasEvents, boolean hasDelegates) {
        return hasTickTriggerTransitions
                || (hasEvents && hasEventTriggerTransitions)
                || (hasDelegates && hasDelegateTriggerTransitions);
    }

    /** {@code StateTreeTypes.h:815-820}. */
    boolean shouldTickCompletionTransitions(boolean succeeded, boolean failed) {
        return hasCompletedTriggerTransitions
                || (hasSucceededTriggerTransitions && succeeded)
                || (hasFailedTriggerTransitions && failed);
    }

    /** {@code StateTreeTypes.h:791-794}. */
    boolean doesRequestTickTasks(boolean hasEvents) {
        return cachedRequestTick || (hasEvents && cachedRequestTickOnlyOnEvents);
    }

    @Override
    public String toString() {
        return name;
    }
}
