package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>The tag conditions every tree has</b> — Unreal's {@code StateTreeGameplayTagConditions} ({@code Conditions/StateTreeGameplayTagConditions.h},
 * {@code .cpp}): a tag matching a tag, a container holding a tag, a container holding any or all of another, a container
 * satisfying a query; each {@code ^ invert}, and "exact" leaving a tag's parents out. Matching is the tags' own
 * ({@link GameplayTag#matches}, the container's {@code has*}, the query's {@code matches}) — Unreal's.
 */
public final class StateTreeGameplayTagConditions {

    private StateTreeGameplayTagConditions() {
    }

    /** Unreal's {@code EGameplayContainerMatchType}. */
    public enum ContainerMatchType {
        ANY,
        ALL
    }

    /** Unreal's {@code FGameplayTagSingleMatchCondition} — "Matches Tag" ({@code .cpp:24-35}). */
    public static class MatchesTag extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.exact_match", tips = "es.state_tree.property.exact_match.tips")
        public boolean exactMatch;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public GameplayTag left = GameplayTag.NONE;
            @Configurable(name = "es.state_tree.property.right")
            public GameplayTag right = GameplayTag.NONE;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            boolean matches = exactMatch ? data.left.matchesExact(data.right) : data.left.matches(data.right);
            return matches ^ invert;
        }
    }

    /**
     * Unreal's {@code FGameplayTagMatchCondition} — "Has Tag" ({@code .cpp:75-86}). The container is a Parameter, not an Input:
     * it need not be bound.
     */
    public static class HasTag extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.exact_match", tips = "es.state_tree.property.exact_match.tips")
        public boolean exactMatch;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.tag_container")
            public GameplayTagContainer tagContainer = new GameplayTagContainer();
            @Configurable(name = "es.state_tree.property.tag")
            public GameplayTag tag = GameplayTag.NONE;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            boolean has = exactMatch ? data.tagContainer.hasTagExact(data.tag) : data.tagContainer.hasTag(data.tag);
            return has ^ invert;
        }
    }

    /**
     * Unreal's {@code FGameplayTagContainerMatchCondition} — "Has Tags" ({@code .cpp:125-150}): any or all of the other
     * container's tags. An empty other container decides by itself — Any false, All true.
     */
    public static class HasTags extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.match_type")
        public ContainerMatchType matchType = ContainerMatchType.ANY;
        @Configurable(name = "es.state_tree.property.exact_match", tips = "es.state_tree.property.exact_match.tips")
        public boolean exactMatch;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.tag_container")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public GameplayTagContainer tagContainer = new GameplayTagContainer();
            @Configurable(name = "es.state_tree.property.other_container")
            public GameplayTagContainer otherContainer = new GameplayTagContainer();
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            boolean result = switch (matchType) {
                case ANY -> exactMatch ? data.tagContainer.hasAnyExact(data.otherContainer)
                        : data.tagContainer.hasAny(data.otherContainer);
                case ALL -> exactMatch ? data.tagContainer.hasAllExact(data.otherContainer)
                        : data.tagContainer.hasAll(data.otherContainer);
            };
            return result ^ invert;
        }
    }

    /**
     * Unreal's {@code FGameplayTagQueryCondition} — "Does Container Match Tag Query" ({@code .cpp:191-201}). The query is the
     * node's own, not bindable; an empty query matches nothing.
     */
    public static class MatchesQuery extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.tag_query")
        public GameplayTagQuery tagQuery = GameplayTagQuery.EMPTY;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.tag_container")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public GameplayTagContainer tagContainer = new GameplayTagContainer();
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return tagQuery.matches(data.tagContainer) ^ invert;
        }
    }
}
