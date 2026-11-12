package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>The tag conditions every tree has</b> — Unreal's {@code StateTreeGameplayTagConditions}
 * ({@code Conditions/StateTreeGameplayTagConditions.h}, {@code .cpp}): a tag matching a tag, a container holding a tag, a
 * container holding any or all of another, a container satisfying a query; each {@code ^ invert}, and "exact" leaving a
 * tag's parents out. Matching is the tag classes' own ({@link GameplayTag#matches} and the like), as Unreal's.
 */
public final class StateTreeGameplayTagConditions {

    private StateTreeGameplayTagConditions() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeGameplayTagConditions.cpp:28-32)
                context.setNodeCustomTraceText(
                        true,
                        StateTreeCommonConditions.notText(invert) + "'" + tagText(data.left) + "' matches '"
                                + exactText(exactMatch) + tagText(data.right) + "'");
            }
            boolean matches = exactMatch ? data.left.matchesExact(data.right) : data.left.matches(data.right);
            return matches ^ invert;
        }

        /** Unreal's ({@code StateTreeGameplayTagConditions.cpp:38-67}): {@code [Not] Left matches [exactly] Right}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return sentence(
                    invert,
                    StateTreeDescriptions.boundOr(context, "left", () -> StateTreeDescriptions.tag(data.left)),
                    StateTreeText.translatable("es.state_tree.desc.matches"),
                    exactMatch,
                    StateTreeDescriptions.boundOr(context, "right", () -> StateTreeDescriptions.tag(data.right)));
        }

        @Override
        public String getIconName() {
            return ICON_TAG;
        }
    }

    /** A tag as the trace text writes it: its name, or empty for none (Unreal's {@code FGameplayTag::ToString}). */
    static String tagText(GameplayTag tag) {
        return tag.isValid() ? tag.name() : "";
    }

    /** Unreal's {@code GetExactMatchText} in plain text. */
    static String exactText(boolean exact) {
        return exact ? "exactly " : "";
    }

    /** Unreal's {@code GetGameplayTagContainerAsText} ({@code StateTreeNodeDescriptionHelpers.cpp:126-158}), 60 characters. */
    static String containerText(GameplayTagContainer container) {
        if (container.isEmpty()) {
            return "Empty";
        }
        StringBuilder combined = new StringBuilder();
        for (GameplayTag tag : container) {
            String name = tag.name();
            if (!combined.isEmpty()) {
                combined.append(", ");
            }
            if (combined.length() + name.length() > 60) {
                if (combined.isEmpty()) {
                    combined.append(name, 0, 60);
                }
                combined.append("...");
                break;
            }
            combined.append(name);
        }
        return combined.toString();
    }

    /** {@code [Not] left verb [exactly] right}, the verb subdued — every tag condition's description. */
    static StateTreeText sentence(
            boolean invert, StateTreeText left, StateTreeText verb, boolean exact, StateTreeText right) {
        return StateTreeText.join(
                StateTreeDescriptions.invert(invert),
                left,
                StateTreeText.literal(" "),
                verb.subdued(),
                StateTreeText.literal(" "),
                StateTreeDescriptions.exactly(exact),
                right);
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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeGameplayTagConditions.cpp:79-83)
                context.setNodeCustomTraceText(
                        true,
                        StateTreeCommonConditions.notText(invert) + "'"
                                + containerText(data.tagContainer) + "' contains '" + exactText(exactMatch)
                                + tagText(data.tag)
                                + "'");
            }
            boolean has = exactMatch ? data.tagContainer.hasTagExact(data.tag) : data.tagContainer.hasTag(data.tag);
            return has ^ invert;
        }

        /** Unreal's ({@code StateTreeGameplayTagConditions.cpp:89-118}): {@code [Not] Container contains [exactly] Tag}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return sentence(
                    invert,
                    StateTreeDescriptions.boundOr(
                            context, "tagContainer", () -> StateTreeDescriptions.tagContainer(data.tagContainer, 60)),
                    StateTreeText.translatable("es.state_tree.desc.contains"),
                    exactMatch,
                    StateTreeDescriptions.boundOr(context, "tag", () -> StateTreeDescriptions.tag(data.tag)));
        }

        @Override
        public String getIconName() {
            return ICON_TAG;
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
            boolean result =
                    switch (matchType) {
                        case ANY ->
                            exactMatch
                                    ? data.tagContainer.hasAnyExact(data.otherContainer)
                                    : data.tagContainer.hasAny(data.otherContainer);
                        case ALL ->
                            exactMatch
                                    ? data.tagContainer.hasAllExact(data.otherContainer)
                                    : data.tagContainer.hasAll(data.otherContainer);
                    };
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeGameplayTagConditions.cpp:142-147): the match type as its value's name
                context.setNodeCustomTraceText(
                        true,
                        StateTreeCommonConditions.notText(invert) + "'"
                                + containerText(data.tagContainer) + "' contains '"
                                + (matchType == ContainerMatchType.ANY
                                        ? "EGameplayContainerMatchType::Any"
                                        : "EGameplayContainerMatchType::All")
                                + " "
                                + exactText(exactMatch) + containerText(data.otherContainer) + "'");
            }
            return result ^ invert;
        }

        /**
         * Unreal's ({@code StateTreeGameplayTagConditions.cpp:153-184}): {@code [Not] Container contains Any|All [exactly]
         * Other}.
         */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            StateTreeText anyOrAll = StateTreeText.translatable(
                    matchType == ContainerMatchType.ANY ? "es.state_tree.desc.any" : "es.state_tree.desc.all");
            return sentence(
                    invert,
                    StateTreeDescriptions.boundOr(
                            context, "tagContainer", () -> StateTreeDescriptions.tagContainer(data.tagContainer, 60)),
                    StateTreeText.translatable("es.state_tree.desc.contains_match", anyOrAll),
                    exactMatch,
                    StateTreeDescriptions.boundOr(
                            context,
                            "otherContainer",
                            () -> StateTreeDescriptions.tagContainer(data.otherContainer, 60)));
        }

        @Override
        public String getIconName() {
            return ICON_TAG;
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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeGameplayTagConditions.cpp:195-198)
                String query = tagQuery.isEmpty() ? "Empty" : tagQuery.toString();
                context.setNodeCustomTraceText(
                        true,
                        StateTreeCommonConditions.notText(invert) + "'"
                                + containerText(data.tagContainer) + "' matches "
                                + (query.length() > 120 ? query.substring(0, 120) + "..." : query));
            }
            return tagQuery.matches(data.tagContainer) ^ invert;
        }

        /** Unreal's ({@code StateTreeGameplayTagConditions.cpp:204-228}): {@code [Not] Container matches Query}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return sentence(
                    invert,
                    StateTreeDescriptions.boundOr(
                            context, "tagContainer", () -> StateTreeDescriptions.tagContainer(data.tagContainer, 60)),
                    StateTreeText.translatable("es.state_tree.desc.matches"),
                    false,
                    StateTreeDescriptions.tagQuery(tagQuery));
        }

        @Override
        public String getIconName() {
            return ICON_TAG;
        }
    }
}
