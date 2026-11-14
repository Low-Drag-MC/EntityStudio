package com.lowdragmc.entitystudio.core.tags;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import java.util.List;

/**
 * Gameplay tags as values, for scripts — Unreal's {@code UBlueprintGameplayTagLibrary}, function for function: matching
 * one tag against another or a container, what a container holds, queries, and making each from the others. None of it
 * touches a body: Unreal's functions over what one holds go through its {@code IGameplayTagAssetInterface}, and here
 * through its ability system.
 *
 * <p>Where Unreal changes the container wired in — {@code AddGameplayTag}, {@code RemoveGameplayTag},
 * {@code AppendGameplayTagContainers}, which take it {@code UPARAM(ref)} — these hand back the changed container
 * instead: a wire carries a value, and there is no variable behind it to change. Set the variable with the result.
 */
@ScriptClass(category = "es_tags")
public final class GameplayTagLibrary {

    private GameplayTagLibrary() {}

    // ---- one tag ----

    /**
     * Whether Tag One matches Tag Two — is it, or is under it.
     *
     * @param tagOne     the tag to check
     * @param tagTwo     the tag to check it against
     * @param exactMatch the very same tag only; otherwise Tag One's parents count too
     * @return whether Tag One matches Tag Two
     */
    @ScriptCallable(pure = true, keywords = "do gameplay tags match")
    public static boolean matchesTag(GameplayTag tagOne, GameplayTag tagTwo, boolean exactMatch) {
        return exactMatch ? tagOne.matchesExact(tagTwo) : tagOne.matches(tagTwo);
    }

    /**
     * Whether Tag One matches any tag in Other Container.
     *
     * @param tagOne         the tag to check
     * @param otherContainer the tags to check it against
     * @param exactMatch     the very same tag only; otherwise Tag One's parents count too
     * @return whether Tag One matches any tag explicitly in Other Container
     */
    @ScriptCallable(pure = true)
    public static boolean matchesAnyTags(GameplayTag tagOne, GameplayTagContainer otherContainer, boolean exactMatch) {
        if (exactMatch) {
            return otherContainer.hasTagExact(tagOne);
        }
        for (GameplayTag tag : otherContainer.explicit()) {
            if (tagOne.matches(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the two are the same tag.
     *
     * @param a one tag
     * @param b the other
     */
    @ScriptCallable(pure = true, keywords = "==")
    public static boolean equalGameplayTag(GameplayTag a, GameplayTag b) {
        return a == b;
    }

    /**
     * Whether the two are different tags.
     *
     * @param a one tag
     * @param b the other
     */
    @ScriptCallable(pure = true, keywords = "!=")
    public static boolean notEqualGameplayTag(GameplayTag a, GameplayTag b) {
        return a != b;
    }

    /**
     * Whether the tag is a tag at all — false for the empty one.
     *
     * @param gameplayTag the tag
     */
    @ScriptCallable(pure = true)
    public static boolean isGameplayTagValid(GameplayTag gameplayTag) {
        return gameplayTag.isValid();
    }

    /**
     * The tag's full dotted name — empty for the empty tag.
     *
     * @param gameplayTag the tag
     */
    @ScriptCallable(pure = true)
    public static String getTagName(GameplayTag gameplayTag) {
        return gameplayTag.name();
    }

    /**
     * A tag picked on the node.
     *
     * @param value the tag
     */
    @ScriptCallable(pure = true)
    public static GameplayTag makeLiteralGameplayTag(GameplayTag value) {
        return value;
    }

    /**
     * The tag one level up — {@code ability.attack} of {@code ability.attack.heavy}; the empty tag for a root.
     *
     * @param gameplayTag the tag
     * @implNote Not in Unreal's library; its C++ {@code FGameplayTag::RequestDirectParent}.
     */
    @ScriptCallable(pure = true)
    public static GameplayTag getTagDirectParent(GameplayTag gameplayTag) {
        GameplayTag parent = gameplayTag.parent();
        return parent == null ? GameplayTag.NONE : parent;
    }

    /**
     * How many levels the tag has: 1 for a root, 0 for the empty tag.
     *
     * @param gameplayTag the tag
     * @implNote Not in Unreal's library.
     */
    @ScriptCallable(pure = true)
    public static int getTagDepth(GameplayTag gameplayTag) {
        return gameplayTag.depth();
    }

    /**
     * The tag's name, for a log.
     *
     * @param gameplayTag the tag
     */
    @ScriptCallable(pure = true)
    public static String getDebugStringFromGameplayTag(GameplayTag gameplayTag) {
        return gameplayTag.name();
    }

    // ---- a container ----

    /**
     * How many tags the container holds.
     *
     * @param tagContainer the container
     * @return how many tags were put in it
     */
    @ScriptCallable(pure = true)
    public static int getNumGameplayTagsInContainer(GameplayTagContainer tagContainer) {
        return tagContainer.size();
    }

    /**
     * Whether the container has the tag.
     *
     * @param tagContainer the container to look in
     * @param tag          the tag to look for
     * @param exactMatch   the very same tag only; otherwise a tag under it counts too
     * @return whether the container has it
     */
    @ScriptCallable(pure = true, keywords = "does container have tag")
    public static boolean hasTag(GameplayTagContainer tagContainer, GameplayTag tag, boolean exactMatch) {
        return exactMatch ? tagContainer.hasTagExact(tag) : tagContainer.hasTag(tag);
    }

    /**
     * Whether the container has any of the tags in Other Container — false when Other Container is empty.
     *
     * @param tagContainer   the container to look in
     * @param otherContainer the tags to look for
     * @param exactMatch     the very same tags only; otherwise a tag under one counts too
     * @return whether it has any of them
     */
    @ScriptCallable(pure = true, keywords = "does container match any tags in container")
    public static boolean hasAnyTags(
            GameplayTagContainer tagContainer, GameplayTagContainer otherContainer, boolean exactMatch) {
        return exactMatch ? tagContainer.hasAnyExact(otherContainer) : tagContainer.hasAny(otherContainer);
    }

    /**
     * Whether the container has all of the tags in Other Container — true when Other Container is empty.
     *
     * @param tagContainer   the container to look in
     * @param otherContainer the tags to look for
     * @param exactMatch     the very same tags only; otherwise a tag under one counts too
     * @return whether it has all of them
     */
    @ScriptCallable(pure = true, keywords = "does container match all tags in container")
    public static boolean hasAllTags(
            GameplayTagContainer tagContainer, GameplayTagContainer otherContainer, boolean exactMatch) {
        return exactMatch ? tagContainer.hasAllExact(otherContainer) : tagContainer.hasAll(otherContainer);
    }

    /**
     * The tags of the container that match any tag of Other Container.
     *
     * @param tagContainer   the container to filter
     * @param otherContainer the tags to filter against
     * @param exactMatch     the very same tags only; otherwise a tag under one counts too
     * @return the tags that passed
     */
    @ScriptCallable(pure = true)
    public static GameplayTagContainer filter(
            GameplayTagContainer tagContainer, GameplayTagContainer otherContainer, boolean exactMatch) {
        return exactMatch ? tagContainer.filterExact(otherContainer) : tagContainer.filter(otherContainer);
    }

    /**
     * Whether the two hold the same tags, in any order.
     *
     * @param a one container
     * @param b the other
     */
    @ScriptCallable(pure = true, keywords = "==")
    public static boolean equalGameplayTagContainer(GameplayTagContainer a, GameplayTagContainer b) {
        return a.equals(b);
    }

    /**
     * Whether the two hold different tags.
     *
     * @param a one container
     * @param b the other
     */
    @ScriptCallable(pure = true, keywords = "!=")
    public static boolean notEqualGameplayTagContainer(GameplayTagContainer a, GameplayTagContainer b) {
        return !a.equals(b);
    }

    /**
     * The container with the tag added. The container wired in is left as it is: set the variable with the result.
     *
     * @param tagContainer the container
     * @param tag          the tag to add
     * @return the container with it
     * @implNote Unreal adds it to the container wired in; see the class note.
     */
    @ScriptCallable(pure = true, displayName = "Add Gameplay Tag to Container")
    public static GameplayTagContainer addGameplayTag(GameplayTagContainer tagContainer, GameplayTag tag) {
        GameplayTagContainer out = tagContainer.copy();
        out.add(tag);
        return out;
    }

    /**
     * The container without the tag. The container wired in is left as it is: set the variable with the result.
     *
     * @param tagContainer the container
     * @param tag          the tag to take out; only the tag itself, not the tags under it
     * @return the container without it
     * @implNote Unreal removes it from the container wired in, and says whether it was there; see the class note.
     */
    @ScriptCallable(pure = true, displayName = "Remove Gameplay Tag from Container")
    public static GameplayTagContainer removeGameplayTag(GameplayTagContainer tagContainer, GameplayTag tag) {
        GameplayTagContainer out = tagContainer.copy();
        out.remove(tag);
        return out;
    }

    /**
     * The container with every tag of the other added. The container wired in is left as it is: set the variable with
     * the result.
     *
     * @param inOutTagContainer the container
     * @param inTagContainer    the tags to add
     * @return the container with them
     * @implNote Unreal adds them to the container wired in; see the class note.
     */
    @ScriptCallable(pure = true)
    public static GameplayTagContainer appendGameplayTagContainers(
            GameplayTagContainer inOutTagContainer, GameplayTagContainer inTagContainer) {
        GameplayTagContainer out = inOutTagContainer.copy();
        out.addAll(inTagContainer);
        return out;
    }

    /**
     * A container picked on the node.
     *
     * @param value the container
     */
    @ScriptCallable(pure = true)
    public static GameplayTagContainer makeLiteralGameplayTagContainer(GameplayTagContainer value) {
        return value;
    }

    /**
     * A container holding the tags of the list — each once, and the empty tag not at all.
     *
     * @param gameplayTags the tags
     * @implNote Stricter than Unreal's: a container here is a set, where {@code CreateFromArray} appends the list as it
     * is, repeats and None included.
     */
    @ScriptCallable(pure = true)
    public static GameplayTagContainer makeGameplayTagContainerFromArray(List<GameplayTag> gameplayTags) {
        return GameplayTagContainer.of(gameplayTags);
    }

    /**
     * A container holding one tag — nothing, for the empty tag.
     *
     * @param singleTag the tag
     */
    @ScriptCallable(pure = true)
    public static GameplayTagContainer makeGameplayTagContainerFromTag(GameplayTag singleTag) {
        return GameplayTagContainer.of(singleTag);
    }

    /**
     * The container's tags as a list, in the order they were put in.
     *
     * @param gameplayTagContainer the container
     */
    @ScriptCallable(pure = true)
    @ScriptPin(name = "Gameplay Tags")
    public static List<GameplayTag> breakGameplayTagContainer(GameplayTagContainer gameplayTagContainer) {
        return gameplayTagContainer.explicit();
    }

    /**
     * The container's tags, for a log.
     *
     * @param tagContainer the container
     */
    @ScriptCallable(pure = true)
    public static String getDebugStringFromGameplayTagContainer(GameplayTagContainer tagContainer) {
        return tagContainer.write();
    }

    // ---- a query ----

    /**
     * Whether the query is empty — it has no expression, and matches nothing.
     *
     * @param tagQuery the query
     */
    @ScriptCallable(pure = true)
    public static boolean isTagQueryEmpty(GameplayTagQuery tagQuery) {
        return tagQuery.isEmpty();
    }

    /**
     * Whether the container satisfies the query — never an empty one.
     *
     * @param tagContainer the container to check
     * @param tagQuery     the query to check it against
     */
    @ScriptCallable(pure = true)
    public static boolean doesContainerMatchTagQuery(GameplayTagContainer tagContainer, GameplayTagQuery tagQuery) {
        return tagQuery.matches(tagContainer);
    }

    /**
     * A query written on the node.
     *
     * @param tagQuery the query
     */
    @ScriptCallable(pure = true)
    public static GameplayTagQuery makeGameplayTagQuery(GameplayTagQuery tagQuery) {
        return tagQuery;
    }

    /**
     * A query matching a container with a tag under any of these — over none, it matches nothing.
     *
     * @param inTags the tags
     */
    @ScriptCallable(pure = true)
    public static GameplayTagQuery makeGameplayTagQueryMatchAnyTags(GameplayTagContainer inTags) {
        return GameplayTagQuery.matchingAny(inTags);
    }

    /**
     * A query matching a container with a tag under each of these — over none, it matches everything.
     *
     * @param inTags the tags
     */
    @ScriptCallable(pure = true)
    public static GameplayTagQuery makeGameplayTagQueryMatchAllTags(GameplayTagContainer inTags) {
        return GameplayTagQuery.matchingAll(inTags);
    }

    /**
     * A query matching a container with nothing under any of these — over none, it matches everything.
     *
     * @param inTags the tags
     */
    @ScriptCallable(pure = true)
    public static GameplayTagQuery makeGameplayTagQueryMatchNoTags(GameplayTagContainer inTags) {
        return GameplayTagQuery.matchingNone(inTags);
    }
}
