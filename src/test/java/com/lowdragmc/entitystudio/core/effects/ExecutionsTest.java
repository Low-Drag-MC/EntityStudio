package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link Executions}, {@link ExecutionDef} and the built-in {@link DamageExecution}: "read several attributes, write
 * one answer, once".
 *
 * <p>What is worth asserting here is almost entirely order and scope: the arithmetic is three lines, and the hard parts
 * are when things run and what they are allowed to see.
 */
class ExecutionsTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag BURNING = GameplayTag.of("state.burning");
    private static final GameplayTag ENRAGED = GameplayTag.of("state.enraged");

    @AfterEach
    void putTheRegistryBack() {
        // every test that registers its own has to, or the next file to run inherits it. The reset re-installs the
        // built-ins, which is why es:damage_execution still works afterwards
        Executions.resetForTests();
    }

    // ---- the registry -----------------------------------------------------------------------

    @Test
    void theBuiltInDamageExecutionIsRegisteredWithoutAnybodyInstallingIt() {
        assertTrue(Executions.has(DamageExecution.ID));
        assertTrue(Executions.all().contains(DamageExecution.ID));
    }

    /** What the effect editor's scoped modifier offers for a Java formula: the temporary names it reads. */
    @Test
    void theBuiltInDamageFormulasSayTheyReadTheMultiplier() {
        assertEquals(List.of(DamageExecution.MULTIPLIER), Executions.transientNamesOf(DamageExecution.ID));
        assertEquals(List.of(DamageExecution.MULTIPLIER), Executions.transientNamesOf(IncomingDamageExecution.ID));
        assertEquals(List.of(), Executions.transientNamesOf("estest:nobody_registered_this"));
    }

    /**
     * The reset puts the built-ins back. A reset that emptied the registry would take the damage formula away from
     * every test that ran after it, and the symptom — damage silently becoming zero — reads as a broken formula rather
     * than a broken fixture.
     */
    @Test
    void resettingForTestsForgetsWhatATestAddedAndKeepsTheBuiltIns() {
        Executions.register("test:temporary", (context, output) -> {});
        assertTrue(Executions.has("test:temporary"));

        Executions.resetForTests();

        assertFalse(Executions.has("test:temporary"));
        assertTrue(Executions.has(DamageExecution.ID), "the built-in came back");
    }

    /**
     * A name nobody registered does nothing and says so — the {@link CustomMagnitudes} rule. An asset naming a
     * calculation from a mod that is not installed goes quiet; it does not throw inside a tick.
     */
    @Test
    void anUnregisteredCalculationChangesNothingAndDoesNotThrow() {
        Body body = new Body();
        EffectDef effect = EffectDef.builder("es:mystery")
                .execution("nobody:registered_this")
                .build();

        body.effects.apply(EffectSpec.of(effect), 0);

        assertEquals(20f, body.health(), EPS);
    }

    // ---- order ------------------------------------------------------------------------------

    /**
     * Modifiers first, then executions — Unreal's order in {@code ExecuteActiveEffectsFrom}, and load-bearing: it is
     * what makes "strip the armour, then compute the damage" one effect. Run the other way round the pair silently
     * means nothing, and nothing else in the suite would notice.
     */
    @Test
    void anExecutionSeesWhatTheModifiersAlreadyDid() {
        Body body = new Body().with(AttributeSets.ARMOR, 10f);
        List<Float> armourSeen = new ArrayList<>();
        Executions.register(
                "test:watch_armour", (context, output) -> armourSeen.add(context.captureTarget(AttributeSets.ARMOR)));

        EffectDef effect = EffectDef.builder("es:sunder")
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -6f))
                .execution("test:watch_armour")
                .build();
        body.effects.apply(EffectSpec.of(effect), 0);

        assertEquals(1, armourSeen.size());
        assertEquals(4f, armourSeen.getFirst(), EPS, "the modifier had already taken 6 off");
    }

    // ---- scoped modifiers -------------------------------------------------------------------

    /**
     * The half that is easy to fake: a scoped modifier adjusts what the calculation reads and never touches the
     * attribute. An implementation that applied it and undid it afterwards would pass "the armour is unchanged at the
     * end", so this asserts the stronger thing: nothing on the body ever observed the adjusted value.
     */
    @Test
    void aScopedModifierMovesWhatTheCalculationReadsAndNothingElse() {
        Body body = new Body().with(AttributeSets.ARMOR, 10f);
        List<Float> observed = new ArrayList<>();
        body.attributes.addListener((owner, def, before, after) -> {
            if (def.id().equals(AttributeSets.ARMOR)) {
                observed.add(after);
            }
        });
        List<Float> seenByCalculation = new ArrayList<>();
        Executions.register(
                "test:watch_armour",
                (context, output) -> seenByCalculation.add(context.captureTarget(AttributeSets.ARMOR)));

        ExecutionDef def = new ExecutionDef(
                "test:watch_armour",
                GameplayTagContainer.EMPTY,
                List.of(ScopedModifier.over(
                        AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(-6f))),
                List.of());
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:pierce").execution(def).build()), 0);

        assertEquals(4f, seenByCalculation.getFirst(), EPS, "the calculation saw it lowered");
        assertEquals(10f, body.armour(), EPS, "and the armour itself never moved");
        assertTrue(observed.isEmpty(), "nothing on the body ever saw the adjusted number: " + observed);
    }

    /**
     * A capture is a side as well as an attribute. "The target's armour" and "the source's armour" are two captures,
     * and a scoped modifier over one must leave the other alone.
     *
     * <p>Keying the adjustment by attribute id alone passes every other test in this file, as none of them captures the
     * same attribute from both sides at once — and a damage formula that reads both is the normal case.
     */
    @Test
    void aScopedModifierOverOneSideLeavesTheOtherSideAlone() {
        Body attacker = new Body().with(AttributeSets.ARMOR, 7f);
        Body victim = new Body().with(AttributeSets.ARMOR, 10f);
        List<Float> sourceSide = new ArrayList<>();
        List<Float> targetSide = new ArrayList<>();
        Executions.register("test:both_sides", (context, output) -> {
            sourceSide.add(
                    context.capture(AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.SOURCE, true)));
            targetSide.add(
                    context.capture(AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false)));
        });

        ExecutionDef def = new ExecutionDef(
                "test:both_sides",
                GameplayTagContainer.EMPTY,
                List.of(ScopedModifier.over(
                        AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(-6f))),
                List.of());
        EffectSpec spec = new EffectSpec(
                EffectDef.builder("es:pierce").execution(def).build(), 1, EffectContext.NONE, attacker.attributes);
        victim.effects.apply(spec, 0);

        assertEquals(4f, targetSide.getFirst(), EPS, "the target's armour was lowered");
        assertEquals(7f, sourceSide.getFirst(), EPS, "and the attacker's own was not touched");
    }

    /** A transient is a temporary variable the effect names and the calculation reads back. */
    @Test
    void aTransientCarriesAPerEffectParameterIntoASharedCalculation() {
        Body body = new Body();
        List<Float> seen = new ArrayList<>();
        Executions.register(
                "test:read_transient", (context, output) -> seen.add(context.transientValue("multiplier", 1f)));

        ExecutionDef def = new ExecutionDef(
                "test:read_transient",
                GameplayTagContainer.EMPTY,
                List.of(ScopedModifier.transientValue(
                        "multiplier", ModOp.MULTIPLY_ADDITIVE, EffectMagnitude.constant(2f))),
                List.of());
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:crit").execution(def).build()), 0);

        assertEquals(2f, seen.getFirst(), EPS);
    }

    /** Unset reads as the fallback, not as zero — a formula multiplying by it must still work. */
    @Test
    void aTransientNobodySetReadsAsTheFallback() {
        Body body = new Body();
        List<Float> seen = new ArrayList<>();
        Executions.register(
                "test:read_transient", (context, output) -> seen.add(context.transientValue("multiplier", 1f)));

        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:plain")
                        .execution("test:read_transient")
                        .build()),
                0);

        assertEquals(1f, seen.getFirst(), EPS);
    }

    // ---- what the calculation is handed -----------------------------------------------------

    @Test
    void theRowsPassedInTagsReachTheCalculation() {
        Body body = new Body();
        List<Boolean> sawIt = new ArrayList<>();
        Executions.register(
                "test:read_tags",
                (context, output) -> sawIt.add(context.passedInTags().hasTag(BURNING)));

        ExecutionDef def = new ExecutionDef("test:read_tags", GameplayTagContainer.of(BURNING), List.of(), List.of());
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:scorch").execution(def).build()), 0);

        assertTrue(sawIt.getFirst());
    }

    @Test
    void theCalculationReadsWhatTheAbilitySetByTag() {
        Body body = new Body();
        List<Float> seen = new ArrayList<>();
        Executions.register(
                "test:read_caller",
                (context, output) -> seen.add(context.setByCaller(DamageExecution.DAMAGE_CALLER, -1f)));

        EffectSpec spec = EffectSpec.of(EffectDef.builder("es:strike")
                        .execution("test:read_caller")
                        .build())
                .setByCaller(DamageExecution.DAMAGE_CALLER, 7f);
        body.effects.apply(spec, 0);

        assertEquals(7f, seen.getFirst(), EPS);
    }

    // ---- output -----------------------------------------------------------------------------

    @Test
    void anOutputModifierMovesTheBaseValue() {
        Body body = new Body();
        Executions.register("test:burn", (context, output) -> output.add(AttributeSets.HEALTH, -4f));

        body.effects.apply(
                EffectSpec.of(
                        EffectDef.builder("es:burn").execution("test:burn").build()),
                0);

        assertEquals(16f, body.health(), EPS);
    }

    /** An attribute this body has not got is skipped, as an ordinary modifier on one would be. */
    @Test
    void anOutputModifierForAnAttributeTheBodyLacksIsSkipped() {
        Body body = new Body();
        Executions.register("test:exotic", (context, output) -> output.add("mod:mana", -4f));

        body.effects.apply(
                EffectSpec.of(
                        EffectDef.builder("es:drain").execution("test:exotic").build()),
                0);

        assertEquals(20f, body.health(), EPS);
    }

    // ---- stacking ---------------------------------------------------------------------------

    /**
     * The engine scales what an execution emitted by the stack count, exactly as it scales an ordinary modifier (as
     * Unreal's {@code ExecuteActiveEffectsFrom} does unless the output says it handled the count).
     *
     * <p>Driven by the tick, not by the second application: a second application of a periodic effect adds a stack and
     * refreshes the clock but does not execute, so asserting on the application measures nothing.
     */
    @Test
    void theStackCountScalesWhatAnExecutionEmitted() {
        Body body = new Body();
        Executions.register("test:tick", (context, output) -> output.add(AttributeSets.HEALTH, -1f));

        EffectDef effect = EffectDef.builder("es:bleed")
                .lasting(10f)
                .every(1f, false)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .execution("test:tick")
                .build();
        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);
        assertEquals(19f, body.health(), EPS, "one stack, one point");

        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);
        assertEquals(17f, body.health(), EPS, "two stacks, two points");
    }

    /**
     * Unless the calculation says it already did. Three stacks of "the higher of two numbers" is not three times
     * anything, and the engine scaling it would invent a number nobody computed.
     */
    @Test
    void aCalculationThatHandledStacksItselfIsNotScaledAgain() {
        Body body = new Body();
        Executions.register("test:flat", (context, output) -> output.add(AttributeSets.HEALTH, -1f)
                .markStackCountHandledManually());

        EffectDef effect = EffectDef.builder("es:flat")
                .lasting(10f)
                .every(1f, false)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .execution("test:flat")
                .build();
        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);
        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);

        assertEquals(18f, body.health(), EPS, "two ticks of one point, not one of two");
    }

    @Test
    void theCalculationIsToldHowManyStacksAreExecuting() {
        Body body = new Body();
        List<Integer> stacks = new ArrayList<>();
        Executions.register("test:count", (context, output) -> stacks.add(context.stacks()));

        EffectDef effect = EffectDef.builder("es:count")
                .lasting(10f)
                .every(1f, false)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .execution("test:count")
                .build();
        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);
        body.effects.apply(EffectSpec.of(effect), 0);
        body.effects.tick(1f);

        assertEquals(List.of(1, 2), stacks);
    }

    // ---- conditional effects ----------------------------------------------------------------

    @Test
    void aConditionalEffectFollowsWhenTheExecutionSucceeded() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());
        Executions.register("test:hit", (context, output) -> output.add(AttributeSets.HEALTH, -1f));

        ExecutionDef def = new ExecutionDef(
                "test:hit", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fire_strike").execution(def).build()), 0);

        assertTrue(body.tags.hasTag(BURNING));
    }

    /** And does not when it said the hit came to nothing — the "armour is not working" bug. */
    @Test
    void aConditionalEffectIsHeldBackWhenTheExecutionSaysSo() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());
        Executions.register("test:blocked", (context, output) -> output.setTriggerConditionalEffects(false));

        ExecutionDef def = new ExecutionDef(
                "test:blocked", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fire_strike").execution(def).build()), 0);

        assertFalse(body.tags.hasTag(BURNING));
    }

    /**
     * A row with no calculation at all applies its effects unconditionally — Unreal's own default in
     * {@code ExecuteActiveEffectsFrom} ("Default to true if there is no CalculationClass specified"). That is what
     * makes a calculation-less row a usable "and also apply these" list, and it is the branch an implementation is most
     * likely to get backwards.
     */
    @Test
    void aRowWithNoCalculationAppliesItsEffectsUnconditionally() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());

        ExecutionDef def =
                new ExecutionDef("", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:also").execution(def).build()), 0);

        assertTrue(body.tags.hasTag(BURNING));
    }

    /** But a row whose calculation is missing must not fire what that calculation would have gated. */
    @Test
    void aRowWhoseCalculationIsNotInstalledHoldsItsEffectsBack() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());

        ExecutionDef def = new ExecutionDef(
                "nobody:registered_this",
                GameplayTagContainer.EMPTY,
                List.of(),
                List.of(ConditionalEffect.of("es:ignite")));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fire_strike").execution(def).build()), 0);

        assertFalse(body.tags.hasTag(BURNING), "a missing formula is not a formula that said yes");
    }

    /** The condition is about the applier's tags, which is the only reason it cannot be a plain list. */
    @Test
    void aConditionalEffectChecksTheAppliersTags() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());
        Executions.register("test:hit", (context, output) -> output.add(AttributeSets.HEALTH, -1f));

        ExecutionDef def = new ExecutionDef(
                "test:hit",
                GameplayTagContainer.EMPTY,
                List.of(),
                List.of(new ConditionalEffect("es:ignite", GameplayTagContainer.of(ENRAGED))));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fire_strike").execution(def).build()), 0);

        assertFalse(body.tags.hasTag(BURNING), "the applier is not enraged");
    }

    /**
     * The applier's own tags — Unreal's {@code CapturedSourceTags.GetActorTags()} — not what the spec says about
     * itself: a blow an ability tagged {@code state.enraged} does not make the caster enraged.
     */
    @Test
    void aConditionalEffectReadsTheAppliersOwnTagsNotTheSpecs() {
        Executions.register("test:hit", (context, output) -> output.add(AttributeSets.HEALTH, -1f));
        ExecutionDef def = new ExecutionDef(
                "test:hit",
                GameplayTagContainer.EMPTY,
                List.of(),
                List.of(new ConditionalEffect("es:ignite", GameplayTagContainer.of(ENRAGED))));
        EffectDef strike = EffectDef.builder("es:fire_strike").execution(def).build();
        EffectDef ignite = EffectDef.builder("es:ignite")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                .build();

        Body said = new Body();
        said.library.put("es:ignite", ignite);
        said.effects.apply(
                EffectSpec.of(strike)
                        .captureSourceTags(GameplayTagContainer.EMPTY)
                        .addDynamicAssetTags(GameplayTagContainer.of(ENRAGED)),
                0);
        assertFalse(said.tags.hasTag(BURNING), "the spec saying so is not the caster being so");

        Body enraged = new Body();
        enraged.library.put("es:ignite", ignite);
        enraged.effects.apply(EffectSpec.of(strike).captureSourceTags(GameplayTagContainer.of(ENRAGED)), 0);
        assertTrue(enraged.tags.hasTag(BURNING), "a caster who is");
    }

    /**
     * The applier's library, not the victim's. A conditional effect is named by an asset that belongs to whoever
     * swung, so a victim with no library of their own — a vanilla zombie, a mob from another mod — must still catch
     * fire.
     *
     * <p>{@code Apply Effect} once resolved through the source while the effects that effect names did not, so "who
     * did I hit" silently decided whether the follow-up existed.
     */
    @Test
    void aConditionalEffectIsFoundInTheAppliersLibraryNotTheVictims() {
        Body victim = new Body(); // library: empty
        EffectDef ignite = EffectDef.builder("es:ignite")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                .build();
        Executions.register("test:hit", (context, output) -> output.add(AttributeSets.HEALTH, -1f));

        ExecutionDef def = new ExecutionDef(
                "test:hit", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        EffectSpec spec = EffectSpec.of(
                        EffectDef.builder("es:fire_strike").execution(def).build())
                .fromLibrary(ref -> "es:ignite".equals(ref) ? ignite : null);
        victim.effects.apply(spec, 0);

        assertTrue(victim.tags.hasTag(BURNING), "the attacker's library was asked");
    }

    /** And the fallback still works: an effect a body applied to itself has no other library. */
    @Test
    void aSpecWithNoLibraryOfItsOwnFallsBackToTheBodysOwn() {
        Body body = new Body();
        body.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());
        Executions.register("test:hit", (context, output) -> output.add(AttributeSets.HEALTH, -1f));

        ExecutionDef def = new ExecutionDef(
                "test:hit", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:self").execution(def).build()), 0);

        assertTrue(body.tags.hasTag(BURNING));
    }

    // ---- the meta attributes ----------------------------------------------------------------

    /**
     * {@code es:damage} is what an execution writes, and the set's own rule turns it into a real change to health. It
     * was once declared, granted and documented that way while nothing in the project read it, so an effect that wrote
     * damage changed nothing at all.
     */
    @Test
    void writingTheDamageMetaAttributeTakesHealth() {
        Body body = new Body();
        Executions.register("test:raw", (context, output) -> output.add(AttributeSets.DAMAGE, 6f));

        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:true_damage")
                        .execution("test:raw")
                        .build()),
                0);

        assertEquals(14f, body.health(), EPS);
        assertEquals(0f, body.attributes.base(AttributeSets.DAMAGE), EPS, "and the scratchpad is empty");
    }

    @Test
    void writingTheHealingMetaAttributeGivesHealthBack() {
        Body body = new Body().with(AttributeSets.HEALTH, 10f);
        Executions.register("test:mend", (context, output) -> output.add(AttributeSets.HEALING, 6f));

        body.effects.apply(
                EffectSpec.of(
                        EffectDef.builder("es:mend").execution("test:mend").build()),
                0);

        assertEquals(16f, body.health(), EPS);
    }

    /**
     * Consumed once, after the whole pass — not once per write. An execution emitting {@code damage += 10} and then
     * {@code damage ×= 0.5} means 5. Consuming on each write means 10 and then 5, which is 15: three times what it
     * says.
     */
    @Test
    void theDamageScratchpadIsConsumedOnceAfterEverythingHasWrittenToIt() {
        Body body = new Body();
        Executions.register("test:two_writes", (context, output) -> output.add(AttributeSets.DAMAGE, 10f)
                .addOutputModifier(AttributeSets.DAMAGE, ModOp.MULTIPLY_ADDITIVE, 0.5f));

        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:halved")
                        .execution("test:two_writes")
                        .build()),
                0);

        assertEquals(15f, body.health(), EPS, "20 − 5, not 20 − 15");
    }

    /** Nothing is left behind for the next effect to add again — the poison tick carrying a sword hit. */
    @Test
    void theScratchpadDoesNotCarryIntoTheNextEffect() {
        Body body = new Body();
        Executions.register("test:raw", (context, output) -> output.add(AttributeSets.DAMAGE, 6f));
        EffectDef hit = EffectDef.builder("es:hit").execution("test:raw").build();
        EffectDef nudge = EffectDef.builder("es:nudge")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();

        body.effects.apply(EffectSpec.of(hit), 0);
        body.effects.apply(EffectSpec.of(nudge), 0);

        assertEquals(13f, body.health(), EPS, "6 then 1, not 6 then 7");
    }

    // ---- the built-in damage formula --------------------------------------------------------

    /**
     * The attacker's power, and none of the victim's armour: the armour is Minecraft's curve's, inside {@code hurt()},
     * once for every hit.
     */
    @Test
    void theDamageFormulaIsTheAttackersPowerAndTakesNoArmour() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 5f);
        Body victim = new Body().with(AttributeSets.ARMOR, 2f);

        victim.effects.apply(strike(attacker), 0);

        assertEquals(15f, victim.health(), EPS, "20 − 5");
    }

    @Test
    void anAbilityThatWorkedTheNumberOutItselfWinsOverTheAttackersPower() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 5f);
        Body victim = new Body().with(AttributeSets.ARMOR, 2f);

        victim.effects.apply(strike(attacker).setByCaller(DamageExecution.DAMAGE_CALLER, 12f), 0);

        assertEquals(8f, victim.health(), EPS, "20 − 12");
    }

    /**
     * A number below nothing is no hit, not a heal.
     *
     * <p>The victim starts hurt on purpose: at full health the max-health clamp catches the heal, and the assertion
     * passes on a formula that is adding three. A clamp is not a test.
     */
    @Test
    void aNegativeNumberIsNoHitRatherThanAHeal() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 3f);
        Body victim = new Body().with(AttributeSets.HEALTH, 10f);

        victim.effects.apply(strike(attacker).setByCaller(DamageExecution.DAMAGE_CALLER, -3f), 0);

        assertEquals(10f, victim.health(), EPS);
    }

    /**
     * And a hit worth nothing takes its conditional effects with it — otherwise "and also set them on fire" fires off a
     * hit that did nothing.
     */
    @Test
    void aHitWorthNothingDoesNotBringItsConditionalEffects() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 0f);
        Body victim = new Body();
        victim.library.put(
                "es:ignite",
                EffectDef.builder("es:ignite")
                        .infinite()
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(BURNING)))
                        .build());

        ExecutionDef def = new ExecutionDef(
                DamageExecution.ID, GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:ignite")));
        EffectSpec spec = new EffectSpec(
                EffectDef.builder("es:fire_strike").execution(def).build(), 1, EffectContext.NONE, attacker.attributes);
        victim.effects.apply(spec, 0);

        assertEquals(20f, victim.health(), EPS);
        assertFalse(victim.tags.hasTag(BURNING));
    }

    /** The multiplier is what a head shot or a finisher sets, without needing its own effect asset. */
    @Test
    void theMultiplierScalesTheDamage() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 5f);
        Body victim = new Body().with(AttributeSets.ARMOR, 2f);

        ExecutionDef def = new ExecutionDef(
                DamageExecution.ID,
                GameplayTagContainer.EMPTY,
                List.of(ScopedModifier.transientValue(
                        DamageExecution.MULTIPLIER, ModOp.MULTIPLY_ADDITIVE, EffectMagnitude.constant(2f))),
                List.of());
        EffectSpec spec = new EffectSpec(
                EffectDef.builder("es:head_shot").execution(def).build(), 1, EffectContext.NONE, attacker.attributes);
        victim.effects.apply(spec, 0);

        assertEquals(10f, victim.health(), EPS, "20 − 5×2");
    }

    /**
     * Snapshotted. A hit is as strong as the swing that threw it: the attacker's power is read into the spec when it is
     * made, so a buff expiring while the arrow is in the air must not weaken the arrow.
     */
    @Test
    void theAttackersPowerIsTheOneTheSwingWasMadeWith() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 8f);
        Body victim = new Body();
        EffectSpec spec = strike(attacker);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 1f);
        victim.effects.apply(spec, 0);

        assertEquals(12f, victim.health(), EPS, "the swing was worth 8 when it started");
    }

    // ---- snapshot vs live, which is the same flag both halves of the layer read ---------------

    /**
     * The other branch, and the reason the flag exists. A capture that asked not to be snapshotted reads the applier as
     * they are now — a lasting aura whose strength follows the caster. Without this test the flag could be hard-wired
     * to "always frozen" and every other test in this file would still pass.
     */
    @Test
    void aLiveSourceCaptureReadsTheApplierAsTheyAreNow() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 8f);
        Body victim = new Body();
        EffectDef def = EffectDef.builder("es:live_strike")
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                -1f,
                                new AttributeCapture(
                                        AttributeRef.of(AttributeSets.ATTACK_POWER),
                                        AttributeCapture.Side.SOURCE,
                                        AttributeCapture.Calculation.MAGNITUDE,
                                        false),
                                0f,
                                0f)))
                .build();
        EffectSpec spec = new EffectSpec(def, 1, EffectContext.NONE, attacker.attributes);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 1f);
        victim.effects.apply(spec, 0);

        assertEquals(19f, victim.health(), EPS, "read now, so the weakened attacker hits for 1");
    }

    /** And the same magnitude with the flag on freezes at the bow. */
    @Test
    void aSnapshotSourceCaptureReadsTheApplierAsTheyWere() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 8f);
        Body victim = new Body();
        EffectDef def = EffectDef.builder("es:snapshot_strike")
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                -1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true),
                                0f,
                                0f)))
                .build();
        EffectSpec spec = new EffectSpec(def, 1, EffectContext.NONE, attacker.attributes);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 1f);
        victim.effects.apply(spec, 0);

        assertEquals(12f, victim.health(), EPS, "frozen at 8");
    }

    /**
     * A snapshot keeps base and current apart, so a capture asking for either gets what it would have got then.
     * Freezing only the current would make {@code BASE_VALUE} read the buffed number.
     */
    @Test
    void aSnapshotKeepsTheBaseAndTheBonusApart() {
        Body attacker = new Body().with(AttributeSets.ATTACK_POWER, 5f);
        attacker.attributes.addModifier(1, AttributeSets.ATTACK_POWER, ModOp.ADD_BASE, 3f);
        var frozen = attacker.attributes.snapshot();

        assertEquals(5f, frozen.base(AttributeSets.ATTACK_POWER), EPS);
        assertEquals(8f, frozen.current(AttributeSets.ATTACK_POWER), EPS);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 100f);
        assertEquals(5f, frozen.base(AttributeSets.ATTACK_POWER), EPS, "and it is a copy, not a view");
    }

    // ---- round trip -------------------------------------------------------------------------

    @Test
    void anExecutionRowSurvivesTheBuilderWithEverythingOnIt() {
        ExecutionDef def = new ExecutionDef(
                DamageExecution.ID,
                GameplayTagContainer.of(BURNING),
                List.of(ScopedModifier.transientValue(
                        "multiplier", ModOp.MULTIPLY_ADDITIVE, EffectMagnitude.constant(2f))),
                List.of(new ConditionalEffect("es:ignite", GameplayTagContainer.of(ENRAGED))));
        EffectDef effect = EffectDef.builder("es:strike").execution(def).build();

        assertEquals(1, effect.executions().size());
        ExecutionDef kept = effect.executions().getFirst();
        assertEquals(DamageExecution.ID, kept.calculation());
        assertTrue(kept.passedInTags().hasTag(BURNING));
        assertEquals(1, kept.scopedModifiers().size());
        assertEquals(1, kept.conditionalEffects().size());
    }

    /** A row an author added and changed their mind about must not reach the engine. */
    @Test
    void anEmptyExecutionRowIsDropped() {
        EffectDef effect = EffectDef.builder("es:nothing")
                .execution(new ExecutionDef("", GameplayTagContainer.EMPTY, List.of(), List.of()))
                .build();

        assertTrue(effect.executions().isEmpty());
    }

    // ---- Minecraft's own armour curve ---------------------------------------------------------

    /**
     * Against arithmetic done by hand from Minecraft's constants, not against our own output.
     *
     * <pre>
     *   armour 20, toughness 0, hit 8
     *   f    = 2 + 0/4            = 2
     *   eff  = clamp(20 − 8/2, 4, 20) = 16
     *   out  = 8 × (1 − 16/25)    = 2.88
     * </pre>
     *
     * <p>2.88, not "20% of 8": the familiar "full diamond is 80% reduction" is the ceiling term alone, not what a hit
     * of this size gets.
     */
    @Test
    void theVanillaArmourCurveMatchesMinecraftsArithmetic() {
        assertEquals(2.88f, VanillaArmorExecution.afterArmor(8f, 20f, 0f), 1e-4f);
    }

    /**
     * Toughness matters more the bigger the hit, which is the reason it exists: it is a divisor on the term that erodes
     * armour, so it does little against a nibble and a great deal against something that would otherwise punch
     * straight through. The gap it makes at a hit of 8 is under one; at 60 it is several times that.
     */
    @Test
    void toughnessMattersMoreTheBiggerTheHit() {
        float smallGap = VanillaArmorExecution.afterArmor(8f, 20f, 0f) - VanillaArmorExecution.afterArmor(8f, 20f, 8f);
        float bigGap = VanillaArmorExecution.afterArmor(60f, 20f, 0f) - VanillaArmorExecution.afterArmor(60f, 20f, 8f);

        assertEquals(0.64f, smallGap, 1e-3f);
        assertEquals(2.4f, bigGap, 1e-3f);
        assertTrue(bigGap > smallGap);
    }

    /**
     * Heavy armour always keeps a fifth of its value ({@code MIN_ARMOR_RATIO}). Without that floor a big enough hit
     * negates armour entirely, which is not how Minecraft behaves: the difference between "diminishing" and "useless".
     */
    @Test
    void armourIsNeverNegatedCompletelyByASingleHugeHit() {
        float dealt = VanillaArmorExecution.afterArmor(1000f, 20f, 0f);
        assertEquals(1000f * (1f - (20f * 0.2f) / 25f), dealt, 1e-2f);
        assertTrue(dealt < 1000f);
    }

    /** No armour is no reduction, and it must not be a special case that rounds. */
    @Test
    void noArmourTakesNothingOff() {
        assertEquals(7.5f, VanillaArmorExecution.afterArmor(7.5f, 0f, 0f), 1e-4f);
    }

    // ---- fixtures ---------------------------------------------------------------------------

    /** A plain damage spec from {@code attacker}, snapshotting their power. */
    private static EffectSpec strike(Body attacker) {
        EffectDef def =
                EffectDef.builder("es:strike").execution(DamageExecution.ID).build();
        EffectSpec spec = new EffectSpec(def, 1, EffectContext.NONE, attacker.attributes);
        assertNotNull(spec.source());
        return spec;
    }
}
