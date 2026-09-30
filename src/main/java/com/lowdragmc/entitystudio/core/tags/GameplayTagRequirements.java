package com.lowdragmc.entitystudio.core.tags;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;

/**
 * <b>"All of these, none of those, and this"</b> — Unreal's {@code FGameplayTagRequirements}: the gate an effect puts on
 * the target it is applied to, that an effect keeps checking while it lasts, that an ability puts on its owner.
 *
 * <p>Met by tags that hold every one of Require Tags, none of Ignore Tags, and — <b>only when a query is written</b> —
 * match Tag Query. Every part empty means every set of tags passes, which is what an unconfigured requirement should
 * mean.
 *
 * <p>A script makes one with Make Gameplay Tag Requirements and takes one apart with its Break — Unreal's
 * {@code BlueprintType} struct, what a {@code Wait Gameplay Effect Applied} is given.
 *
 * @implNote {@code GameplayEffectTypes.h:1521-1553}; every part empty passes, {@code GameplayEffectTypes.cpp:1165-1172}.
 * Mutable and {@code @Configurable}, because it is a sub-object of an asset the Inspector edits in place; the three rows
 * draw with the tag types' own widgets.
 */
@ScriptStruct
@ScriptClass(threadSafe = true)
public final class GameplayTagRequirements {

    @Configurable(name = "es.tags.require", tips = "es.tags.require.tips")
    @Persisted
    private GameplayTagContainer require = new GameplayTagContainer();

    @Configurable(name = "es.tags.ignore", tips = "es.tags.ignore.tips")
    @Persisted
    private GameplayTagContainer ignore = new GameplayTagContainer();

    @Configurable(name = "es.tags.query", tips = "es.tags.query.tips")
    @Persisted
    private GameplayTagQuery query = GameplayTagQuery.EMPTY;

    public GameplayTagRequirements() {
    }

    public GameplayTagRequirements(GameplayTagContainer require, GameplayTagContainer ignore,
                                   @Nullable GameplayTagQuery query) {
        this.require.set(require);
        this.ignore.set(ignore);
        this.query = query == null ? GameplayTagQuery.EMPTY : query;
    }

    /** Whether a container satisfies the requirement; see the class note. */
    public boolean met(GameplayTagContainer tags) {
        return tags.hasAll(require) && !tags.hasAny(ignore) && (query.isEmpty() || query.matches(tags));
    }

    /** The same, against what is currently held. */
    public boolean met(GameplayTagCountContainer counts) {
        return counts.hasAll(require) && !counts.hasAny(ignore)
                && (query.isEmpty() || query.matches(counts.explicitTags()));
    }

    /** Nothing required, nothing ignored, no query — every container passes. */
    public boolean isEmpty() {
        return require.isEmpty() && ignore.isEmpty() && query.isEmpty();
    }

    /** Every one of these must be held — Unreal's {@code RequireTags}. */
    @ScriptProperty(name = "requireTags")
    public GameplayTagContainer require() {
        return require;
    }

    /** None of these may be held — Unreal's {@code IgnoreTags}. */
    @ScriptProperty(name = "ignoreTags")
    public GameplayTagContainer ignore() {
        return ignore;
    }

    /** And, when one is written, this must match — Unreal's {@code TagQuery}. */
    @ScriptProperty(name = "tagQuery")
    public GameplayTagQuery query() {
        return query;
    }

    /**
     * Requirements for a script to hand on — Unreal's Make of {@code FGameplayTagRequirements}: all of the tags to
     * require, none of the tags to ignore, and a query that must match when one is written.
     *
     * @param requireTags every one of these must be held
     * @param ignoreTags  none of these may be held
     * @param tagQuery    and this must match, when one is written
     * @return the requirements
     */
    @ScriptCallable(pure = true)
    public static GameplayTagRequirements makeGameplayTagRequirements(GameplayTagContainer requireTags,
                                                                      GameplayTagContainer ignoreTags,
                                                                      GameplayTagQuery tagQuery) {
        return new GameplayTagRequirements(requireTags == null ? GameplayTagContainer.EMPTY : requireTags,
                ignoreTags == null ? GameplayTagContainer.EMPTY : ignoreTags, tagQuery);
    }

    public void setQuery(@Nullable GameplayTagQuery query) {
        this.query = query == null ? GameplayTagQuery.EMPTY : query;
    }

    public GameplayTagRequirements copy() {
        return new GameplayTagRequirements(require, ignore, query);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof GameplayTagRequirements other && other.require.equals(require)
                && other.ignore.equals(ignore) && other.query.equals(query);
    }

    @Override
    public int hashCode() {
        return require.hashCode() * 31 + ignore.hashCode() * 17 + query.hashCode();
    }

    @Override
    public String toString() {
        return "require " + require + " ignore " + ignore + (query.isEmpty() ? "" : " query " + query);
    }
}
