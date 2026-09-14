package com.lowdragmc.entitystudio.core.tags;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;

/**
 * <b>"All of these, none of those, and this"</b> — Unreal's {@code FGameplayTagRequirements}
 * ({@code GameplayEffectTypes.h:1521-1553}): the gate an effect puts on the target it is applied
 * to, that an effect keeps checking while it lasts, that an ability puts on its owner.
 *
 * <p>{@link #met}: has all of {@link #require}, has none of {@link #ignore}, and — <b>only when a
 * query is written</b> — satisfies {@link #query}. Every part empty means every container passes
 * ({@code GameplayEffectTypes.cpp:1165-1172}), which is what an unconfigured requirement should mean.
 *
 * <p>Mutable and {@code @Configurable}, because it is a sub-object of an asset the Inspector edits
 * in place; the three rows draw with the tag types' own widgets.
 */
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

    public GameplayTagContainer require() {
        return require;
    }

    public GameplayTagContainer ignore() {
        return ignore;
    }

    public GameplayTagQuery query() {
        return query;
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
