package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * Which active effects — Unreal's {@code FGameplayEffectQuery} (matched by {@code FGameplayEffectQuery::Matches}):
 * every part that is set must hold, and one that is not set asks nothing. What finds, removes and re-levels effects by
 * more than a handle, and what an immunity or a "removes other effects" component asks.
 *
 * @param owningTagQuery          asked of the effect's asset tags and the tags it grants, its own and its application's
 *                                — Unreal's {@code OwningTagQuery}, which compares against both
 * @param effectTagQuery          asked of its asset tags, its own and its application's — {@code EffectTagQuery}
 * @param sourceSpecTagQuery      asked of what its application said about itself ({@link EffectSpec#specTags}) —
 *                                {@code SourceTagQuery}, shown as Source Spec Tag Query
 * @param sourceAggregateTagQuery asked of the applier's tags and those together ({@link EffectSpec#aggregatedSourceTags})
 *                                — {@code SourceAggregateTagQuery}
 * @param modifyingAttribute      an effect with a modifier on this attribute, or null — {@code ModifyingAttribute}
 * @param effectSource            an effect whose context names this source object, or null — {@code EffectSource}
 * @param effectDefinition        an effect of this definition, by reference, or empty — {@code EffectDefinition}
 * @param ignoreHandles           never these — {@code IgnoreHandles}
 * @param customMatch             asked last, or null — {@code CustomMatchDelegate}; Java's, as Unreal's native one is
 */
@ScriptClass(category = "es_effects")
public record EffectQuery(
        GameplayTagQuery owningTagQuery,
        GameplayTagQuery effectTagQuery,
        GameplayTagQuery sourceSpecTagQuery,
        GameplayTagQuery sourceAggregateTagQuery,
        @Nullable AttributeRef modifyingAttribute,
        @Nullable Object effectSource,
        String effectDefinition,
        List<Integer> ignoreHandles,
        @Nullable Predicate<ActiveEffect> customMatch) {

    /** Asks nothing — and so, as Unreal's empty query, matches every effect. */
    public static final EffectQuery EMPTY = new EffectQuery(null, null, null, null, null, null, "", List.of(), null);

    public EffectQuery {
        owningTagQuery = owningTagQuery == null ? GameplayTagQuery.EMPTY : owningTagQuery;
        effectTagQuery = effectTagQuery == null ? GameplayTagQuery.EMPTY : effectTagQuery;
        sourceSpecTagQuery = sourceSpecTagQuery == null ? GameplayTagQuery.EMPTY : sourceSpecTagQuery;
        sourceAggregateTagQuery = sourceAggregateTagQuery == null ? GameplayTagQuery.EMPTY : sourceAggregateTagQuery;
        if (modifyingAttribute != null && modifyingAttribute.id().isEmpty()) {
            modifyingAttribute = null;
        }
        // folded as every effect's id is (EffectDef.idOf): a reference typed with a capital names the same effect
        effectDefinition = EffectDef.idOf(effectDefinition);
        ignoreHandles = ignoreHandles == null ? List.of() : List.copyOf(ignoreHandles);
    }

    /**
     * Makes a query that picks active effects. Every part that is set must match; a part left unset asks nothing, so a
     * query with nothing set matches every effect.
     *
     * @param owningTagQuery          asked of the effect's asset tags and the tags it grants
     * @param effectTagQuery          asked of its asset tags
     * @param sourceSpecTagQuery      asked of the tags the application carries: the effect's asset tags, those added
     *                                when it was applied, and those passed on by an effect that applied it
     * @param sourceAggregateTagQuery asked of the applier's tags, taken when the effect was applied, together with the
     *                                tags the application carries
     * @param modifyingAttribute      only an effect with a modifier on this attribute
     * @param effectSource            only an effect whose context names this source object
     * @param effectDefinition        only an effect of this definition
     * @return the query
     * @implNote Unreal's {@code Make GameplayEffectQuery}.
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public static EffectQuery makeGameplayEffectQuery(
            GameplayTagQuery owningTagQuery,
            GameplayTagQuery effectTagQuery,
            GameplayTagQuery sourceSpecTagQuery,
            GameplayTagQuery sourceAggregateTagQuery,
            @Nullable AttributeRef modifyingAttribute,
            @Nullable Object effectSource,
            @ScriptPin(kind = "asset:effect") String effectDefinition) {
        return new EffectQuery(
                owningTagQuery,
                effectTagQuery,
                sourceSpecTagQuery,
                sourceAggregateTagQuery,
                modifyingAttribute,
                effectSource,
                effectDefinition,
                List.of(),
                null);
    }

    // ---- Unreal's MakeQuery_* ----

    public static EffectQuery matchAnyOwningTags(GameplayTagContainer tags) {
        return owning(GameplayTagQuery.matchingAny(tags));
    }

    public static EffectQuery matchAllOwningTags(GameplayTagContainer tags) {
        return owning(GameplayTagQuery.matchingAll(tags));
    }

    public static EffectQuery matchNoOwningTags(GameplayTagContainer tags) {
        return owning(GameplayTagQuery.matchingNone(tags));
    }

    public static EffectQuery matchAnyEffectTags(GameplayTagContainer tags) {
        return effect(GameplayTagQuery.matchingAny(tags));
    }

    public static EffectQuery matchAllEffectTags(GameplayTagContainer tags) {
        return effect(GameplayTagQuery.matchingAll(tags));
    }

    public static EffectQuery matchNoEffectTags(GameplayTagContainer tags) {
        return effect(GameplayTagQuery.matchingNone(tags));
    }

    public static EffectQuery matchAnySourceSpecTags(GameplayTagContainer tags) {
        return sourceSpec(GameplayTagQuery.matchingAny(tags));
    }

    public static EffectQuery matchAllSourceSpecTags(GameplayTagContainer tags) {
        return sourceSpec(GameplayTagQuery.matchingAll(tags));
    }

    public static EffectQuery matchNoSourceSpecTags(GameplayTagContainer tags) {
        return sourceSpec(GameplayTagQuery.matchingNone(tags));
    }

    /** Only effects whose asset tags answer {@code query} — what an immunity or a cure asks most often. */
    public static EffectQuery ofEffectTags(GameplayTagQuery query) {
        return effect(query);
    }

    /** Only effects of this definition. */
    public static EffectQuery ofDefinition(String effectDefinition) {
        return new EffectQuery(null, null, null, null, null, null, effectDefinition, List.of(), null);
    }

    /** Only what {@code match} says. */
    public static EffectQuery matching(Predicate<ActiveEffect> match) {
        return new EffectQuery(null, null, null, null, null, null, "", List.of(), match);
    }

    private static EffectQuery owning(GameplayTagQuery query) {
        return new EffectQuery(query, null, null, null, null, null, "", List.of(), null);
    }

    private static EffectQuery effect(GameplayTagQuery query) {
        return new EffectQuery(null, query, null, null, null, null, "", List.of(), null);
    }

    private static EffectQuery sourceSpec(GameplayTagQuery query) {
        return new EffectQuery(null, null, query, null, null, null, "", List.of(), null);
    }

    /** The same, never matching these handles. */
    public EffectQuery ignoring(List<Integer> handles) {
        return new EffectQuery(
                owningTagQuery,
                effectTagQuery,
                sourceSpecTagQuery,
                sourceAggregateTagQuery,
                modifyingAttribute,
                effectSource,
                effectDefinition,
                handles,
                customMatch);
    }

    // ---- matching ----

    /** Whether it asks nothing at all — Unreal's {@code IsEmpty}. */
    public boolean isEmpty() {
        return customMatch == null
                && owningTagQuery.isEmpty()
                && effectTagQuery.isEmpty()
                && sourceAggregateTagQuery.isEmpty()
                && sourceSpecTagQuery.isEmpty()
                && modifyingAttribute == null
                && effectSource == null
                && effectDefinition.isEmpty();
    }

    /** Whether an active effect answers it — its handle, the custom match, then its application. */
    public boolean matches(ActiveEffect effect) {
        if (ignoreHandles.contains(effect.handle())) {
            return false;
        }
        if (customMatch != null && !customMatch.test(effect)) {
            return false;
        }
        return matches(effect.spec());
    }

    /** Whether an application answers it — every part that is set, in Unreal's order. */
    public boolean matches(EffectSpec spec) {
        if (!owningTagQuery.isEmpty()) {
            GameplayTagContainer owning = new GameplayTagContainer();
            owning.addAll(spec.allAssetTags());
            owning.addAll(spec.allGrantedTags());
            if (!owningTagQuery.matches(owning)) {
                return false;
            }
        }
        if (!effectTagQuery.isEmpty() && !effectTagQuery.matches(spec.allAssetTags())) {
            return false;
        }
        if (!sourceAggregateTagQuery.isEmpty() && !sourceAggregateTagQuery.matches(spec.aggregatedSourceTags())) {
            return false;
        }
        if (!sourceSpecTagQuery.isEmpty() && !sourceSpecTagQuery.matches(spec.specTags())) {
            return false;
        }
        if (modifyingAttribute != null && !modifies(spec.def(), modifyingAttribute)) {
            return false;
        }
        if (effectSource != null && spec.context().sourceObject() != effectSource) {
            return false;
        }
        return effectDefinition.isEmpty() || effectDefinition.equals(spec.def().id());
    }

    private static boolean modifies(EffectDef def, AttributeRef attribute) {
        for (EffectModifier modifier : def.modifiers()) {
            if (modifier.attribute().id().equals(attribute.id())) {
                return true;
            }
        }
        return false;
    }
}
