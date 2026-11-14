package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code FGameplayEffectQuery} ({@code Matches}) and what a body does with it —
 * finds, removes some stacks of, re-levels and re-numbers the effects on it; and the immunity and "removes other
 * effects" components asking a list of them (doc 33 §38b).
 */
class EffectQueryTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag POISON = GameplayTag.of("effect.test.query_poison");
    private static final GameplayTag WEAK = GameplayTag.of("state.test.query_weak");
    private static final GameplayTag SPELL = GameplayTag.of("source.test.query_spell");
    private static final GameplayTag ENRAGED = GameplayTag.of("state.test.query_enraged");
    private static final GameplayTag AMOUNT = GameplayTag.of("data.test.query_amount");

    /** Asset tag poison, grants weak, armour +1 a stack (armour cannot go below nothing, so up is what shows). */
    private static EffectDef venom() {
        return EffectDef.builder("es:venom")
                .lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISON)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(WEAK)))
                .build();
    }

    /** A plain lasting effect on health, nothing else. */
    private static EffectDef salve() {
        return EffectDef.builder("es:salve")
                .lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, 1f))
                .build();
    }

    // ---- matching ----

    /**
     * Every part asks what Unreal's {@code FGameplayEffectQuery::Matches} asks: owning tags are asset and granted
     * tags; effect tags asset tags alone; source spec tags what the application said of itself; source aggregate tags
     * the applier's with those; the attribute a modifier; the source object by identity; the definition by name.
     */
    @Test
    void everyPartAsksWhatUnrealsAsks() {
        Object sword = new Object();
        EffectSpec spec = new EffectSpec(venom(), 1, EffectContext.NONE.withSourceObject(sword), null)
                .addDynamicAssetTags(GameplayTagContainer.of(SPELL))
                .captureSourceTags(GameplayTagContainer.of(ENRAGED));

        assertTrue(EffectQuery.matchAnyOwningTags(GameplayTagContainer.of(WEAK)).matches(spec), "owning: granted");
        assertTrue(
                EffectQuery.matchAnyOwningTags(GameplayTagContainer.of(POISON)).matches(spec), "owning: asset");
        assertFalse(
                EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(WEAK)).matches(spec),
                "effect tags are not what it grants");
        assertTrue(
                EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(SPELL)).matches(spec),
                "effect tags: its application's too");
        assertTrue(
                EffectQuery.matchAnySourceSpecTags(GameplayTagContainer.of(SPELL))
                        .matches(spec),
                "source spec: what the application said");
        assertFalse(
                EffectQuery.matchAnySourceSpecTags(GameplayTagContainer.of(ENRAGED))
                        .matches(spec),
                "source spec is not the applier's own");
        assertTrue(
                new EffectQuery(
                                null,
                                null,
                                null,
                                GameplayTagQuery.matchingAll(GameplayTagContainer.of(ENRAGED, SPELL)),
                                null,
                                null,
                                "",
                                List.of(),
                                null)
                        .matches(spec),
                "source aggregate: both together");
        assertTrue(
                new EffectQuery(null, null, null, null, AttributeRef.of(AttributeSets.ARMOR), null, "", List.of(), null)
                        .matches(spec),
                "an attribute it modifies");
        assertFalse(
                new EffectQuery(
                                null,
                                null,
                                null,
                                null,
                                AttributeRef.of(AttributeSets.HEALTH),
                                null,
                                "",
                                List.of(),
                                null)
                        .matches(spec),
                "one it does not");
        assertTrue(
                new EffectQuery(null, null, null, null, null, sword, "", List.of(), null).matches(spec),
                "its source object");
        assertFalse(
                new EffectQuery(null, null, null, null, null, new Object(), "", List.of(), null).matches(spec),
                "another one");
        assertTrue(EffectQuery.ofDefinition("es:venom").matches(spec));
        assertTrue(
                EffectQuery.ofDefinition("ES:Venom").matches(spec),
                "⭐ a definition typed with capitals names the same effect, as every effect id is folded");
        assertFalse(EffectQuery.ofDefinition("es:salve").matches(spec));
        assertTrue(EffectQuery.EMPTY.isEmpty() && EffectQuery.EMPTY.matches(spec), "the empty query: everything");
    }

    /** All parts must hold; handles it is told to ignore never match; a custom match is asked too. */
    @Test
    void allPartsMustHoldAndTheIgnoredNeverMatch() {
        Body body = new Body();
        int venom = body.effects.apply(EffectSpec.of(venom()), 0);
        body.effects.apply(EffectSpec.of(salve()), 0);
        EffectQuery both = new EffectQuery(
                GameplayTagQuery.matchingAny(GameplayTagContainer.of(POISON)),
                null,
                null,
                null,
                AttributeRef.of(AttributeSets.HEALTH),
                null,
                "",
                List.of(),
                null);
        assertTrue(body.effects.matching(both).isEmpty(), "poison and on health: nothing is both");
        assertEquals(2, body.effects.matching(EffectQuery.EMPTY).size());
        assertEquals(
                1,
                body.effects
                        .matching(EffectQuery.EMPTY.ignoring(List.of(venom)))
                        .size());
        assertEquals(
                List.of("es:salve"),
                body
                        .effects
                        .matching(EffectQuery.matching(
                                effect -> effect.def().modifiers().size() == 1
                                        && effect.def().assetTags().isEmpty()))
                        .stream()
                        .map(effect -> effect.def().id())
                        .toList());
    }

    // ---- what a body does with one ----

    /**
     * Removing by query takes off the stacks asked — Unreal's {@code RemoveActiveEffects(Query, StacksToRemove)}: two
     * of three, and all at -1; and counts every match, a count taken down included.
     */
    @Test
    void removingByQueryTakesOffTheStacksAsked() {
        Body body = new Body();
        for (int i = 0; i < 3; i++) {
            body.effects.apply(EffectSpec.of(venom()), 0);
        }
        assertEquals(3f, body.armour(), EPS);
        assertEquals(
                1, body.effects.removeMatching(EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(POISON)), 2));
        assertEquals(1f, body.armour(), EPS, "one stack left");
        assertEquals(1, body.effects.removeMatching(EffectQuery.ofDefinition("es:venom"), -1));
        assertTrue(body.effects.list().isEmpty());
    }

    /**
     * A level set on an effect that is on is what its modifiers are worth from then — Unreal's
     * {@code SetActiveGameplayEffectLevel}; its clock goes on as it was.
     */
    @Test
    void aLevelSetOnAnEffectIsWhatItsModifiersAreWorth() {
        Body body = new Body();
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 3f}, new float[] {1f, 3f});
        EffectDef plate = EffectDef.builder("es:plate")
                .lasting(10f)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.scalable(2f, byLevel),
                        null,
                        null))
                .build();
        int handle = body.effects.apply(EffectSpec.of(plate), 0);
        body.effects.tick(4f);
        assertEquals(2f, body.armour(), EPS, "two at level one");

        assertTrue(body.effects.setLevel(handle, 3));
        ActiveEffect effect = body.effects.byHandle(handle);
        assertEquals(3, effect.spec().level());
        assertEquals(6f, body.armour(), EPS, "six at level three");
        assertEquals(6f, body.effects.timeRemaining(effect), 1e-3f, "its clock as it was");
    }

    /**
     * A Set By Caller number set on an effect that is on is what it is worth from then — Unreal's
     * {@code UpdateActiveGameplayEffectSetByCallerMagnitude}.
     */
    @Test
    void aSetByCallerSetOnAnEffectIsWhatItIsWorth() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:buff")
                .lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                .build();
        int handle = body.effects.apply(EffectSpec.of(buff).setByCaller(AMOUNT, 2f), 0);
        assertEquals(2f, body.armour(), EPS);
        assertTrue(body.effects.setSetByCaller(handle, Map.of(AMOUNT, 5f)));
        assertEquals(5f, body.armour(), EPS);
        float[] single = body.effects.byHandle(handle).evaluatedMagnitudes();
        assertNotNull(single);
        assertEquals(5f, single[0], EPS, "what a client is sent of it");
    }

    /**
     * Asleep, its numbers are worked out again all the same — Unreal's {@code SetActiveGameplayEffectLevel} and
     * {@code UpdateActiveGameplayEffectSetByCallerMagnitude} recalculate whatever the inhibition: what a client is
     * sent, and what it installs once it wakes, is the new number. And one stack of a modifier reads its worth whatever
     * its tag requirements, as {@code CalculateModifierMagnitudes} does.
     */
    @Test
    void asleepItsNumbersAreWorkedOutAgainAllTheSame() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:sleepy_buff")
                .lasting(10f)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(AMOUNT),
                        null,
                        GameplayTagContainer.of(ENRAGED)))
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(WEAK), GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY),
                        null))
                .build();
        int handle = body.effects.apply(EffectSpec.of(buff).setByCaller(AMOUNT, 2f), 0);
        assertTrue(body.effects.byHandle(handle).isInhibited(), "asleep: the body is not weak");
        assertTrue(body.effects.setSetByCaller(handle, Map.of(AMOUNT, 5f)));
        float[] sent = body.effects.byHandle(handle).evaluatedMagnitudes();
        assertTrue(sent != null && Float.isNaN(sent[0]), "the row does not qualify — the body is not enraged");
        assertEquals(
                5f,
                body.effects.magnitudeOf(handle, AttributeSets.ARMOR),
                EPS,
                "⭐ one stack reads its worth whatever its tag requirements");

        body.hold(ENRAGED);
        assertTrue(body.effects.setSetByCaller(handle, Map.of(AMOUNT, 7f)));
        assertEquals(
                7f,
                body.effects.byHandle(handle).evaluatedMagnitudes()[0],
                EPS,
                "⭐ asleep, the number a client is sent is the new one");
        assertEquals(-1f, body.effects.magnitudeOf(handle, AttributeSets.HEALTH), EPS, "-1 for a modifier it has not");
    }

    /** A copy of the authority's effect is never changed by the copy — the server's next word would put it back. */
    @Test
    void aCopyOfTheServersEffectIsNotChangedHere() {
        Body body = new Body();
        ActiveEffect mirror = body.effects.addMirror(7, EffectSpec.of(venom()), 0, 1, 10f, 0L, 0f, new float[] {-1f});
        assertFalse(body.effects.setLevel(mirror.handle(), 4));
        assertFalse(body.effects.setSetByCaller(mirror.handle(), Map.of(AMOUNT, 1f)));
        assertEquals(1, mirror.spec().level());
    }

    // ---- the two components that ask a list of them ----

    /**
     * An immunity turns away what any of its queries names — Unreal 5.8's {@code ImmunityQueries}, in
     * {@code UImmunityGameplayEffectComponent::AllowGameplayEffectApplication}; a query that asks nothing turns away
     * nothing.
     */
    @Test
    void anImmunityTurnsAwayWhatAnyOfItsQueriesNames() {
        Body body = new Body();
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:ward")
                        .lasting(10f)
                        .component(new EffectComponents.Immunity(List.of(
                                EffectQuery.EMPTY,
                                EffectQuery.ofDefinition("es:salve"),
                                EffectQuery.matchAnyOwningTags(GameplayTagContainer.of(WEAK)))))
                        .build()),
                0);
        assertTrue(body.effects.apply(EffectSpec.of(venom()), 0) < 0, "what it grants is named by the third");
        assertTrue(body.effects.apply(EffectSpec.of(salve()), 0) < 0, "the salve by the second");
        assertTrue(
                body.effects.apply(
                                EffectSpec.of(EffectDef.instant(
                                        "es:hit", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))),
                                0)
                        >= 0,
                "and nothing else by the first");
    }

    /**
     * Removing other effects takes off what any query names, never its own — Unreal 5.8's
     * {@code RemoveGameplayEffectQueries}, sparing its own definition for every query.
     */
    @Test
    void removingOtherEffectsTakesOffWhatAnyQueryNamesNeverItsOwn() {
        Body body = new Body();
        // the cure changes health itself, so the SECOND query names it. This is where ours and Unreal's differ: Unreal
        // spares its own only for the first, its handles moved into that one in the loop
        // (URemoveOtherGameplayEffectComponent::OnGameplayEffectApplied)
        EffectDef cure = EffectDef.builder("es:cure")
                .lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, 1f))
                .component(new EffectComponents.RemoveOtherEffects(List.of(
                        EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(POISON)),
                        new EffectQuery(
                                null,
                                null,
                                null,
                                null,
                                AttributeRef.of(AttributeSets.HEALTH),
                                null,
                                "",
                                List.of(),
                                null))))
                .build();
        body.effects.apply(EffectSpec.of(cure), 0);
        body.effects.apply(EffectSpec.of(venom()), 0);
        body.effects.apply(EffectSpec.of(salve()), 0);
        body.effects.apply(EffectSpec.of(cure), 0);
        assertEquals(
                List.of("es:cure", "es:cure"),
                body.effects.list().stream().map(effect -> effect.def().id()).toList(),
                "the venom by the first query, the salve by the second — and the first cure, which the second names too, "
                        + "spared");
    }
}
