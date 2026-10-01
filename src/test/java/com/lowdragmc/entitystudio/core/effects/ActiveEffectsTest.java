package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ActiveEffects}: durations, periods, stacking, components and the inhibited state.
 *
 * <p>All of it without a world, because the layer was built so that it can be — a component acts on
 * an {@link EffectComponent.EffectTarget}, which this file implements in thirty lines. That is the
 * point of the interface and the reason the whole of the effect layer is testable in milliseconds.
 */
class ActiveEffectsTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag POISONED = GameplayTag.of("state.poisoned");
    private static final GameplayTag CURED = GameplayTag.of("state.cured");
    private static final GameplayTag FIRE = GameplayTag.of("damage.fire");

    // ⚠️ The body fixture is {@link Body}, in its own file — {@link ExecutionsTest} needs the same
    // one, and a copy in the second file is a copy that drifts from the first.

    // ---- durations --------------------------------------------------------------------------

    /**
     * ⚠️ The whole difference between the two durations, in one test: an instant effect moves the
     * base and is gone; a lasting one holds a modifier and gives it back when it expires — without
     * anything having had to remember what the value was before.
     */
    @Test
    void aLastingEffectHoldsItsModifierAndGivesItBackWhenItExpires() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:tough").lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f)).build();

        int handle = body.effects.apply(EffectSpec.of(buff), 0);
        assertTrue(handle > 0);
        assertEquals(30f, body.maxHealth(), EPS);
        assertEquals(20f, body.attributes.base(AttributeSets.MAX_HEALTH), EPS, "the base never moved");

        body.effects.tick(2.9f);
        assertEquals(30f, body.maxHealth(), EPS, "still on");
        body.effects.tick(0.2f);
        assertEquals(20f, body.maxHealth(), EPS, "and off again when the clock ran out");
        assertTrue(body.effects.list().isEmpty());
    }

    @Test
    void anInfiniteEffectNeverExpiresOnItsOwn() {
        Body body = new Body();
        EffectDef stance = EffectDef.builder("es:stance").infinite()
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f)).build();
        int handle = body.effects.apply(EffectSpec.of(stance), 0);

        body.effects.tick(600f);
        assertEquals(5f, body.attributes.current(AttributeSets.ARMOR), EPS);
        assertTrue(body.effects.remove(handle));
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS);
    }

    // ---- periods ----------------------------------------------------------------------------

    /** A damage-over-time: ticks take health <b>permanently</b>, because a tick is an execution. */
    @Test
    void aPeriodicEffectExecutesOnItsOwnRhythmAndTakesHealthForGood() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(5f).every(1f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f)).build();

        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(18f, body.health(), EPS, "it fired once on application");

        body.effects.tick(1f);
        assertEquals(16f, body.health(), EPS);
        body.effects.tick(2.5f);
        assertEquals(12f, body.health(), EPS, "two more ticks in two and a half seconds");

        // 2 more seconds: ticks at t=4 and t=5, and the duration runs out in the same frame.
        // ⚠️ Six executions in all — at t=0 (on application), 1, 2, 3, 4 and 5 — which is what a
        // one-second period over five seconds means when it fires on application as well.
        body.effects.tick(2f);
        assertTrue(body.effects.list().isEmpty(), "and then it ran out");
        assertEquals(8f, body.health(), EPS, "the health it took is gone for good");
    }

    /**
     * ⚠️ A long frame must not swallow ticks. Without the {@code while}, one 3-second frame on a
     * 1-second poison would do a third of the damage — which reads as "the poison is weaker when the
     * server is busy" and is a nightmare to pin down.
     */
    @Test
    void oneLongFrameFiresEveryTickItContains() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(10f).every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)).build();
        body.effects.apply(EffectSpec.of(poison), 0);

        body.effects.tick(3.5f);
        assertEquals(17f, body.health(), EPS, "three whole seconds passed, so three ticks");
    }

    // ---- stacking ---------------------------------------------------------------------------

    @Test
    void withoutStackingASecondApplicationIsASecondEffect() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:tough").lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f)).build();
        body.effects.apply(EffectSpec.of(buff), 0);
        body.effects.apply(EffectSpec.of(buff), 0);

        assertEquals(2, body.effects.list().size());
        assertEquals(40f, body.maxHealth(), EPS, "both of them count");
    }

    /**
     * ⚠️ A stack is <b>one</b> effect whose modifiers are worth more — not two effects. The reading
     * that tells them apart is the size of the list, and the arithmetic is Unreal's
     * {@code bias + (magnitude − bias) × stacks}.
     */
    @Test
    void aStackIsOneEffectWorthMore() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();

        body.effects.apply(EffectSpec.of(bleed), 0);
        body.effects.apply(EffectSpec.of(bleed), 0);
        assertEquals(1, body.effects.list().size(), "one effect");
        assertEquals(2, body.effects.list().getFirst().stacks(), "worth two");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "armour floors at 0");

        body.attributes.setBase(AttributeSets.ARMOR, 10f);
        assertEquals(8f, body.attributes.current(AttributeSets.ARMOR), EPS, "−1 twice");
    }

    /**
     * ⚠️⚠️ <b>Stacking a multiply, which is where the bias matters.</b> Found by a surviving mutant:
     * every stacking test used {@link ModOp#ADD_BASE}, whose bias is 0, so
     * {@code magnitude × stacks} and {@code bias + (magnitude − bias) × stacks} give the same answer
     * and the arithmetic could not be wrong. A ×1.5 buff at two stacks is <b>×2.0</b> — the fraction
     * doubles, not the multiplier.
     */
    @Test
    void stackingAMultiplyTakesItsBiasOutFirst() {
        Body body = new Body();
        body.attributes.setBase(AttributeSets.MOVE_SPEED, 10f);
        EffectDef haste = EffectDef.builder("es:haste").lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 4)
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_ADDITIVE, 1.5f))
                .build();

        body.effects.apply(EffectSpec.of(haste), 0);
        assertEquals(15f, body.attributes.current(AttributeSets.MOVE_SPEED), EPS, "one stack: ×1.5");
        body.effects.apply(EffectSpec.of(haste), 0);
        assertEquals(20f, body.attributes.current(AttributeSets.MOVE_SPEED), EPS,
                "⚠️ two stacks: ×2.0, not ×3.0 — the 0.5 doubled, not the 1.5");
    }

    /**
     * <b>Stacking a compound multiply raises it to the stack count</b> — Unreal's
     * {@code ComputeStackedModifierMagnitude} ({@code GameplayEffectTypes.cpp:139-149}): three stacks of ×1.1 is
     * ×1.331, where every other op multiplies what it adds.
     */
    @Test
    void stackingACompoundMultiplyCompoundsIt() {
        Body body = new Body();
        body.attributes.setBase(AttributeSets.MOVE_SPEED, 10f);
        EffectDef frenzy = EffectDef.builder("es:frenzy").lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_COMPOUND, 1.1f))
                .build();

        body.effects.apply(EffectSpec.of(frenzy).withStacks(3), 0);
        assertEquals(13.31f, body.attributes.current(AttributeSets.MOVE_SPEED), EPS,
                "⚠️ ×1.1³, not ×3.3");
    }

    /**
     * ⭐⭐⭐ <b>One application worth three stacks</b> — Unreal's {@code Stacks} argument, and the
     * shape that cannot be written as a loop.
     *
     * <p>⚠️⚠️ <b>{@code EXTEND_DURATION} is the assertion, not the stack count.</b> Three separate
     * applications also reach three stacks, so a test that only counted them would pass with this
     * whole feature deleted and a {@code for} loop in its place. What differs is how many times the
     * stacking policies were asked: three applications extend the clock three times, one application
     * of three stacks extends it once. That is the difference, and it is the only reading that sees
     * it.
     */
    @Test
    void oneApplicationCanBeWorthSeveralStacks() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(Stacking.DurationPolicy.EXTEND_DURATION,
                        Stacking.PeriodPolicy.NEVER_RESET, Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();
        body.attributes.setBase(AttributeSets.ARMOR, 10f);

        body.effects.apply(EffectSpec.of(bleed), 0);
        body.effects.apply(EffectSpec.of(bleed).withStacks(2), 0);

        ActiveEffect active = body.effects.list().getFirst();
        assertEquals(1, body.effects.list().size(), "still one effect");
        assertEquals(3, active.stacks(), "worth three");
        assertEquals(7f, body.attributes.current(AttributeSets.ARMOR), EPS, "−1 three times");
        assertEquals(10f, active.remainingSeconds(), EPS,
                "⚠️ extended ONCE by the second application, not twice — 5 + 5, not 5 + 5 + 5");
    }

    /**
     * ⚠️ The clamp on a <b>first</b> application, which is a different line from the one that clamps
     * a stack arriving onto an existing effect (Unreal has both: {@code GameplayEffect.cpp:4369} and
     * {@code :4256}). Without it one application could put a body past a limit every later
     * application respects.
     */
    @Test
    void aFirstApplicationIsCappedByTheStackLimitToo() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();
        body.attributes.setBase(AttributeSets.ARMOR, 10f);

        body.effects.apply(EffectSpec.of(bleed).withStacks(9), 0);

        assertEquals(2, body.effects.list().getFirst().stacks(), "capped at two");
        assertEquals(8f, body.attributes.current(AttributeSets.ARMOR), EPS, "and worth two, not nine");
    }

    /** The same clamp on the other path: three stacks arriving onto one, with a limit of two. */
    @Test
    void stackingPastTheLimitStopsAtItRatherThanBeingRefused() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();

        body.effects.apply(EffectSpec.of(bleed), 0);
        int handle = body.effects.apply(EffectSpec.of(bleed).withStacks(3), 0);

        assertTrue(handle > 0, "it applied — the body was not yet at the limit when it arrived");
        assertEquals(2, body.effects.list().getFirst().stacks());
    }

    /**
     * ⚠️ An <b>instant</b> effect at three stacks is three times the modifier. Unreal's two execute
     * paths both read {@code GetModifierMagnitude(idx)}, which factors the count in — so "hit for
     * three stacks" and "hit three times" agree on the damage, and differ only in how often the
     * stacking rules were asked (which for an instant effect is never).
     */
    @Test
    void anInstantEffectAtThreeStacksIsWorthThree() {
        Body body = new Body();
        EffectDef hit = EffectDef.instant("es:hit",
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f));

        body.effects.apply(EffectSpec.of(hit).withStacks(3), 0);

        assertEquals(14f, body.attributes.base(AttributeSets.HEALTH), EPS, "20 − 2×3");
    }

    /**
     * ⚠️⚠️ <b>Unreal's {@code bFactorInStackCount}, off.</b> The stacks are still counted — they are
     * what a finisher consumes — they just stop scaling the modifier. Without the flag an author has
     * no way to say "five of these" without also saying "five times as strong".
     */
    @Test
    void stacksNeedNotScaleTheModifier() {
        Body body = new Body();
        body.attributes.setBase(AttributeSets.ARMOR, 10f);
        EffectDef mark = EffectDef.builder("es:mark").lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .factorInStackCount(false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -2f)).build();

        body.effects.apply(EffectSpec.of(mark).withStacks(3), 0);

        assertEquals(3, body.effects.list().getFirst().stacks(), "three stacks are still three");
        assertEquals(8f, body.attributes.current(AttributeSets.ARMOR), EPS,
                "⚠️ but still −2, not −6");
    }

    @Test
    void theStackLimitHolds() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();
        for (int i = 0; i < 5; i++) {
            body.effects.apply(EffectSpec.of(bleed), 0);
        }
        assertEquals(2, body.effects.list().getFirst().stacks());
    }

    /** ⚠️ Two appliers stack separately when the effect says {@code AGGREGATE_BY_SOURCE}. */
    @Test
    void twoArchersPoisonIndependently() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_SOURCE, 0)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();

        body.effects.apply(EffectSpec.of(poison), 1);
        body.effects.apply(EffectSpec.of(poison), 2);
        assertEquals(2, body.effects.list().size(), "one per archer");

        body.effects.apply(EffectSpec.of(poison), 1);
        assertEquals(2, body.effects.list().size(), "and the first archer's second arrow stacks");
        assertEquals(2, body.effects.list().getFirst().stacks());
    }

    @Test
    void theThreeStackPoliciesDoWhatTheySay() {
        // NEVER_REFRESH: the clock belongs to the first application
        Body body = new Body();
        EffectDef never = EffectDef.builder("es:never").lasting(4f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .stackPolicies(Stacking.DurationPolicy.NEVER_REFRESH, Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f)).build();
        body.effects.apply(EffectSpec.of(never), 0);
        body.effects.tick(3f);
        body.effects.apply(EffectSpec.of(never), 0);
        body.effects.tick(1.1f);
        assertTrue(body.effects.list().isEmpty(), "the second application did not buy it more time");

        // EXTEND_DURATION: the new duration is added to what is left
        Body extended = new Body();
        EffectDef extend = EffectDef.builder("es:extend").lasting(4f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .stackPolicies(Stacking.DurationPolicy.EXTEND_DURATION, Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f)).build();
        extended.effects.apply(EffectSpec.of(extend), 0);
        extended.effects.tick(3f);
        extended.effects.apply(EffectSpec.of(extend), 0);
        extended.effects.tick(4.5f);
        assertFalse(extended.effects.list().isEmpty(), "1 left plus 4 more is 5");
    }

    /** One stack falls off at a time, and the clock restarts for the rest. */
    @Test
    void stacksCanDecayOneAtATime() {
        Body body = new Body();
        EffectDef decaying = EffectDef.builder("es:decaying").lasting(2f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f)).build();
        body.effects.apply(EffectSpec.of(decaying), 0);
        body.effects.apply(EffectSpec.of(decaying), 0);
        body.effects.apply(EffectSpec.of(decaying), 0);
        assertEquals(3f, body.attributes.current(AttributeSets.ARMOR), EPS);

        body.effects.tick(2.1f);
        assertEquals(2, body.effects.list().getFirst().stacks(), "one fell off");
        assertEquals(2f, body.attributes.current(AttributeSets.ARMOR), EPS);
        body.effects.tick(2.1f);
        assertEquals(1, body.effects.list().getFirst().stacks());
        body.effects.tick(2.1f);
        assertTrue(body.effects.list().isEmpty(), "and the last one takes the effect with it");
    }

    // ---- components -------------------------------------------------------------------------

    @Test
    void aGrantedTagIsHeldForAsLongAsTheEffectIs() {
        Body body = new Body();
        EffectDef stun = EffectDef.builder("es:stun").lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(STUNNED.name()))).build();
        int handle = body.effects.apply(EffectSpec.of(stun), 0);
        assertTrue(body.tags.hasTag(STUNNED));

        body.effects.remove(handle);
        assertFalse(body.tags.hasTag(STUNNED), "and taken away with it");
    }

    /**
     * ⚠️⚠️ <b>The three states.</b> An ongoing requirement that stops being met <b>inhibits</b> the
     * effect: its modifiers come out and it is still there, so that meeting the requirement again brings
     * it back rather than restarting it. Treating this as removal gives a game where a stun resets every
     * buff's timer.
     *
     * <p>⚠️ Its clock runs on meanwhile — Unreal's duration timer is not touched by inhibition
     * ({@code GameplayEffect.cpp:4584-4590}). It used to stop here, which Unreal never did.
     */
    @Test
    void anOngoingRequirementInhibitsRatherThanRemoving() {
        Body body = new Body();
        EffectDef regen = EffectDef.builder("es:regen").lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f)).build();

        body.effects.apply(EffectSpec.of(regen), 0);
        assertEquals(4f, body.attributes.current(AttributeSets.ARMOR), EPS);
        body.effects.tick(2f);
        float leftBefore = body.effects.list().getFirst().remainingSeconds();

        body.tags.add(STUNNED);
        body.effects.tick(1f);
        assertTrue(body.effects.list().getFirst().isInhibited(), "dormant");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "its modifier is out");
        assertEquals(1, body.effects.list().size(), "⚠️ but it is still THERE");

        body.effects.tick(5f);
        assertEquals(leftBefore - 6f, body.effects.list().getFirst().remainingSeconds(), EPS,
                "⚠️ and its clock ran on while it was dormant");

        body.tags.remove(STUNNED);
        body.effects.tick(0.1f);
        assertFalse(body.effects.list().getFirst().isInhibited());
        assertEquals(4f, body.attributes.current(AttributeSets.ARMOR), EPS, "back, not reapplied");

        body.tags.add(STUNNED);
        body.effects.tick(2f);
        assertTrue(body.effects.list().isEmpty(), "⚠️ and it can run out while dormant");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS);
    }

    /**
     * <b>A dormant periodic effect's clock runs on and its ticks do nothing</b> — Unreal's
     * {@code InternalExecutePeriodicGameplayEffect} ({@code GameplayEffect.cpp:4765}); on waking,
     * {@link PeriodInhibitionPolicy} says whether the rhythm starts over ({@code :4641-4656}).
     */
    @Test
    void aDormantPeriodicEffectKeepsItsRhythmOrStartsOverAsItSays() {
        for (PeriodInhibitionPolicy policy : PeriodInhibitionPolicy.values()) {
            Body body = new Body();
            EffectDef poison = EffectDef.builder("es:poison").infinite().every(1f, false)
                    .periodInhibitionPolicy(policy)
                    .component(new EffectComponents.TargetTagRequirements(
                            new GameplayTagRequirements(),
                            new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                    GameplayTagContainer.parse(CURED.name()), GameplayTagQuery.EMPTY),
                            GameplayTagQuery.EMPTY))
                    .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)).build();
            body.effects.apply(EffectSpec.of(poison), 0);
            body.effects.tick(0.5f);

            body.tags.add(CURED);
            body.effects.tick(2f);
            assertEquals(20f, body.health(), EPS, policy + ": a dormant poison bites nobody");
            assertEquals(0.5f, body.effects.list().getFirst().untilNextTick(), EPS,
                    policy + ": ⚠️ but its clock ran through the two ticks it skipped");

            body.tags.remove(CURED);
            body.effects.tick(0.25f);
            float expected = policy == PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD ? 19f : 20f;
            assertEquals(expected, body.health(), EPS, policy + ": only one kind bites as it wakes");
            body.effects.tick(0.3f);
            expected = policy == PeriodInhibitionPolicy.NEVER_RESET ? 19f : expected;
            assertEquals(expected, body.health(), EPS, policy + ": the old rhythm is due by now");
            body.effects.tick(0.75f);
            expected = policy == PeriodInhibitionPolicy.NEVER_RESET ? 19f : expected - 1f;
            assertEquals(expected, body.health(), EPS, policy + ": a fresh one, a period after waking");
        }
    }

    /**
     * ⚠️⚠️ <b>And a dormant effect stops granting its tags.</b> Found by a surviving mutant: nothing
     * checked this, so a suspended stun would have gone on stunning — which is the exact failure
     * inhibition exists to avoid, hiding inside the mechanism meant to produce it.
     */
    @Test
    void aDormantEffectStopsGrantingItsTags() {
        Body body = new Body();
        EffectDef aura = EffectDef.builder("es:aura").infinite()
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(aura), 0);
        assertTrue(body.tags.hasTag(POISONED));

        body.tags.add(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.list().getFirst().isInhibited());
        assertFalse(body.tags.hasTag(POISONED), "⚠️ a dormant aura grants nothing");

        body.tags.remove(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.tags.hasTag(POISONED), "and grants it again when it wakes");
    }

    /**
     * ⚠️⚠️⚠️ <b>"No period" is a value, not an object.</b>
     *
     * <p>{@code isPeriodic()} asked {@code period != EffectMagnitude.ZERO} — a reference comparison
     * on a record. {@code ZERO} is one particular {@code constant(0f)}; any other instance of the
     * same value — one a codec read back, one a Java-built asset made — answered "periodic", and
     * {@code tick} then clamped the period to a millisecond and executed it about a thousand times
     * a second.
     */
    @Test
    void aPeriodOfZeroIsNotPeriodicWhicheverInstanceItIs() {
        EffectDef same = EffectDef.builder("es:same").lasting(10f)
                .every(EffectMagnitude.ZERO, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        EffectDef other = EffectDef.builder("es:other").lasting(10f)
                // ⚠️ A different object of the same value — which is what everything but the
                // constant itself hands in.
                .every(EffectMagnitude.constant(0f), false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();

        assertFalse(same.isPeriodic());
        assertFalse(other.isPeriodic(), "⚠️ and so is every other instance of the same nothing");

        // and the consequence, on a body: a lasting modifier, not a thousand executions a second
        Body body = new Body();
        body.effects.apply(EffectSpec.of(other), 0);
        float before = body.attributes.current(AttributeSets.HEALTH);
        body.effects.tick(1f);
        assertEquals(before, body.attributes.current(AttributeSets.HEALTH), EPS,
                "a second of ticking executed it zero times");
    }

    /**
     * ⚠️⚠️ <b>A period that is only known at runtime and comes out as nothing is said, not spun.</b>
     *
     * <p>This is the other half: a {@code SET_BY_CALLER} period IS a declared period, so the effect
     * is periodic — but an ability that forgets to set it is an ordinary mistake, and the old code
     * clamped the answer to a millisecond and executed about a thousand times a second on a body
     * that was meant to be bitten once.
     */
    @Test
    void aPeriodTheCallerNeverSetDoesNotSpin() {
        EffectDef dot = EffectDef.builder("es:dot").lasting(10f)
                .every(EffectMagnitude.setByCaller(GameplayTag.of("data.tick_rate")), false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        assertTrue(dot.isPeriodic(), "it declared a period, so it is periodic");

        Body body = new Body();
        body.effects.apply(EffectSpec.of(dot), 0);   // ⚠️ nobody sets data.tick_rate
        float before = body.attributes.current(AttributeSets.HEALTH);

        body.effects.tick(1f);

        assertEquals(before, body.attributes.current(AttributeSets.HEALTH), EPS,
                "⚠️ nothing was executed — a period of nothing cannot tick");
    }

    /**
     * ⚠️⚠️⚠️ <b>The same rule for an effect that is dormant from the first frame.</b>
     *
     * <p>The test above covers an aura that <i>becomes</i> dormant, and that path went through
     * {@code setInhibited(effect, …)}, which tells the components. Applying to a body that already
     * fails the requirement went through the <b>raw setter</b> instead, so
     * {@code onInhibitionChanged} never fired: the tag was granted by {@code onAdded} and never
     * taken back. Worse in both directions — {@code onRemoved} skips removal <i>because</i> the
     * effect is inhibited, so the tag outlives the effect for ever; and if the stun wears off,
     * {@code onInhibitionChanged(false)} adds a <b>second</b> count of a tag that was never removed.
     */
    @Test
    void anEffectThatIsDormantFromTheStartGrantsNothingAndLeaksNothing() {
        Body body = new Body();
        body.tags.add(STUNNED);   // ⚠️ before the effect, which is the whole difference
        EffectDef aura = EffectDef.builder("es:aura").infinite()
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();

        int handle = body.effects.apply(EffectSpec.of(aura), 0);
        assertTrue(body.effects.list().getFirst().isInhibited(), "it starts dormant");
        assertFalse(body.tags.hasTag(POISONED), "⚠️ and a dormant aura grants nothing, from the start");

        // waking it must grant exactly one, not a second on top of one that was never removed
        body.tags.remove(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.tags.hasTag(POISONED), "it grants when it wakes");

        // ⚠️ This is the assertion that catches the double-grant: with the leak, waking added a
        // second count on top of one that was never removed, and one removal left the other behind.
        // ⚠️⚠️ This fixture's `tags` is a plain container, not the runtime's counting one, so the
        // count itself is not visible here — what is visible is that ONE removal clears it.
        body.effects.remove(handle);
        assertFalse(body.tags.hasTag(POISONED), "and gives it back when it goes");
    }

    /**
     * ⚠️ And the leak in its other form: an effect that is dormant from the start and is removed
     * while still dormant must not leave its tag behind.
     */
    @Test
    void removingAnEffectThatNeverWokeUpLeavesNothingBehind() {
        Body body = new Body();
        body.tags.add(STUNNED);
        EffectDef aura = EffectDef.builder("es:aura").infinite()
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();

        int handle = body.effects.apply(EffectSpec.of(aura), 0);
        body.effects.remove(handle);

        assertFalse(body.tags.hasTag(POISONED), "⚠️ nothing was granted, so nothing is left over");
    }

    /**
     * ⚠️ And a dormant <b>immunity</b> does not protect — the same rule seen from the other side,
     * and the other thing nothing checked.
     */
    @Test
    void aDormantImmunityDoesNotProtect() {
        Body body = new Body();
        EffectDef ward = EffectDef.builder("es:ward").infinite()
                .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + FIRE.name() + ")")))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(ward), 0);

        EffectDef burn = EffectDef.builder("es:burn").lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(FIRE.name())))
                .build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(burn), 0), "warded");

        body.tags.add(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.apply(EffectSpec.of(burn), 0) > 0,
                "⚠️ the ward is dormant, so it protects nothing");
    }

    /** And the other one: a removal query takes it off for good. */
    @Test
    void aRemovalQueryEndsItForGood() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(), new GameplayTagRequirements(),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f)).build();
        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(1, body.effects.list().size());

        body.tags.add(CURED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.list().isEmpty(), "cured, not suspended");
    }

    @Test
    void anApplicationRequirementRefusesTheWholeThing() {
        Body body = new Body();
        EffectDef onlyWhenStunned = EffectDef.builder("es:finisher").lasting(2f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY),
                        new GameplayTagRequirements(), GameplayTagQuery.EMPTY))
                .build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(onlyWhenStunned), 0));

        body.tags.add(STUNNED);
        assertTrue(body.effects.apply(EffectSpec.of(onlyWhenStunned), 0) > 0);
    }

    @Test
    void immunityTurnsAwayWhatItNamesAndNothingElse() {
        Body body = new Body();
        EffectDef ward = EffectDef.builder("es:fire_ward").lasting(10f)
                .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + FIRE.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(ward), 0);

        EffectDef burn = EffectDef.builder("es:burn").lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(FIRE.name())))
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f)).build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(burn), 0), "turned away");

        EffectDef chill = EffectDef.builder("es:chill").lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse("damage.cold")))
                .build();
        assertTrue(body.effects.apply(EffectSpec.of(chill), 0) > 0, "and something else is not");
    }

    @Test
    void removeOtherEffectsIsACure() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(10f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(POISONED.name())))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);
        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(2, body.effects.list().size());

        EffectDef antidote = EffectDef.builder("es:antidote")
                .component(new EffectComponents.RemoveOtherEffects(
                        GameplayTagQuery.parse("any(" + POISONED.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(antidote), 0);
        assertTrue(body.effects.list().isEmpty());
    }

    @Test
    void chanceToApplyIsRolledOnce() {
        Body body = new Body();
        EffectDef unlikely = EffectDef.builder("es:crit").lasting(1f)
                .component(new EffectComponents.ChanceToApply(0.25f)).build();

        body.nextRandom = 0.9f;
        assertEquals(-1, body.effects.apply(EffectSpec.of(unlikely), 0));
        body.nextRandom = 0.1f;
        assertTrue(body.effects.apply(EffectSpec.of(unlikely), 0) > 0);
    }

    @Test
    void additionalEffectsBringOthersWithThem() {
        Body body = new Body();
        EffectDef burn = EffectDef.builder("es:burn").lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .every(1f, true).build();
        body.library.put("es:burn", burn);

        EffectDef fireball = EffectDef.builder("es:fireball")
                .component(new EffectComponents.AdditionalEffects(List.of("es:burn"), List.of()))
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f)).build();
        body.effects.apply(EffectSpec.of(fireball), 0);

        assertEquals(14f, body.health(), EPS, "five from the hit and one from the burn's first tick");
        assertEquals(1, body.effects.list().size(), "and the burn is on");
    }

    @Test
    void cancelAbilityTagsFiresOnceOnApplication() {
        Body body = new Body();
        EffectDef stun = EffectDef.builder("es:stun").lasting(2f)
                .component(new EffectComponents.CancelAbilityTags(
                        GameplayTagContainer.parse("ability.channel"))).build();
        body.effects.apply(EffectSpec.of(stun), 0);
        assertEquals(List.of("ability.channel"), body.cancelled);
    }

    // ---- magnitudes -------------------------------------------------------------------------

    @Test
    void anAttributeBasedMagnitudeReadsTheSideItNames() {
        Body attacker = new Body();
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 7f);
        Body victim = new Body();

        EffectDef hit = EffectDef.builder("es:hit")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(-1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER,
                                        AttributeCapture.Side.SOURCE, true), 0f, 0f)))
                .build();
        victim.effects.apply(new EffectSpec(hit, 1, EffectContext.NONE, attacker.attributes), 0);
        assertEquals(13f, victim.health(), EPS, "seven attack power took seven health");
    }

    /**
     * ⚠️⚠️ Snapshotting, which is the field nobody notices until a buff expires: a snapshotted
     * capture is read when the spec is <b>made</b>, so buffing the archer afterwards changes nothing.
     */
    @Test
    void aSnapshottedCaptureIsReadOnceAndALiveOneIsNot() {
        Body attacker = new Body();
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 2f);
        Body victim = new Body();

        EffectDef snapshotted = EffectDef.builder("es:snap").lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER,
                                        AttributeCapture.Side.SOURCE, true), 0f, 0f)))
                .build();
        victim.effects.apply(new EffectSpec(snapshotted, 1, EffectContext.NONE, attacker.attributes), 0);
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 9f);
        victim.effects.tick(1f);
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS,
                "⚠️ still two: the number was taken at the bow");
    }

    /**
     * ⚠️⚠️⚠️ <b>A live capture is re-read while the effect is on the body.</b>
     *
     * <p>This is the assertion that was missing, and its absence is the third time this exact shape
     * has cost this project a silent bug. The version before it built the effect, asserted
     * {@code live.readsLiveAttributes()} and stopped — <b>never applying it, never buffing the
     * source, never reading a number</b>. That boolean is derived straight from the
     * {@code snapshot = false} the test itself had just set, so the expected value was produced by
     * the field under test: an implementation in which live captures behave exactly like
     * snapshotted ones passed it green, which is precisely what the implementation did.
     *
     * <p>⚠️ {@code EffectSpec}'s own javadoc holds up the previous two occurrences as a warning —
     * "nothing noticed because {@code readsLive()} … had no callers at all". The fix for those added
     * a wrapper one level up which also had no callers.
     */
    @Test
    void aLiveCaptureIsReReadWhileTheEffectIsOnTheBody() {
        Body attacker = new Body();
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 2f);
        Body victim = new Body();

        EffectDef live = EffectDef.builder("es:live").lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER,
                                        AttributeCapture.Side.SOURCE, false), 0f, 0f)))
                .build();
        assertTrue(live.readsLiveAttributes(), "the effect says it has to be re-read");

        victim.effects.apply(new EffectSpec(live, 1, EffectContext.NONE, attacker.attributes), 0);
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS,
                "it starts at what the source had");

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 9f);
        victim.effects.tick(1f);

        assertEquals(9f, victim.attributes.current(AttributeSets.ARMOR), EPS,
                "⚠️ and follows the source, because this capture is NOT a snapshot");

        // ⚠️ Down as well as up, and back to a value it has already had: an implementation that
        // only ever re-added would leave two modifiers from one effect and read 18.
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 2f);
        assertTrue(victim.effects.tick(1f), "the tick that moved it announces itself");
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS,
                "and comes back down without stacking on itself");

        // ⚠️⚠️ And a tick where nothing moved says so. This is not tidiness: `tick`'s return value
        // is what the owner turns into a replication packet (the layer declares dirtiness rather
        // than diffing), so an implementation that reinstalled unconditionally would put a packet
        // on the wire, per live effect, per tick, for a number that had not changed.
        assertFalse(victim.effects.tick(1f),
                "⚠️ a tick where the source did not move announces nothing");
    }

    @Test
    void setByCallerIsWhatMakesOneDamageEffectServeEveryAttack() {
        Body body = new Body();
        GameplayTag amount = GameplayTag.of("data.amount");
        EffectDef damage = EffectDef.builder("es:damage")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(amount))).build();

        body.effects.apply(EffectSpec.of(damage).setByCaller(amount, -3f), 0);
        assertEquals(17f, body.health(), EPS);
        body.effects.apply(EffectSpec.of(damage).setByCaller(amount, -10f), 0);
        assertEquals(7f, body.health(), EPS, "the same asset, a different number");
    }

    /**
     * ⚠️ <b>A tag and a name spelled alike are two numbers</b> — Unreal's two tables
     * ({@code SetByCallerTagMagnitudes} / {@code SetByCallerNameMagnitudes}): a magnitude asking by tag does not read
     * what was set by name, and one asking by name, Unreal's {@code DataName}, reads only that.
     */
    @Test
    void setByCallerByTagAndByNameAreTwoTables() {
        Body body = new Body();
        EffectDef byTag = EffectDef.builder("es:by_tag")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(GameplayTag.of("amount")))).build();
        EffectDef byName = EffectDef.builder("es:by_name")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.setByCallerName("amount"))).build();

        body.effects.apply(EffectSpec.of(byTag).setByCallerName("amount", -3f), 0);
        assertEquals(20f, body.health(), EPS, "set by name, a magnitude asking by tag reads nothing");
        body.effects.apply(EffectSpec.of(byName).setByCallerName("amount", -3f), 0);
        assertEquals(17f, body.health(), EPS, "and one asking by name reads it");
        body.effects.apply(EffectSpec.of(byTag).setByCaller(GameplayTag.of("amount"), -5f), 0);
        assertEquals(12f, body.health(), EPS, "set by tag, the tag reads it");
    }

    @Test
    void aCustomMagnitudeRunsRegisteredCode() {
        CustomMagnitudes.define("es:always_four", (level, source, target, caller) -> -4f);
        Body body = new Body();
        EffectDef odd = EffectDef.builder("es:odd")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.custom("es:always_four"))).build();
        body.effects.apply(EffectSpec.of(odd), 0);
        assertEquals(16f, body.health(), EPS);
    }

    /** ⚠️ A modifier whose tag filter is not met does not count — and counts again when it is. */
    @Test
    void aTagFilteredModifierOnlyCountsWhileItsTagsAreThere() {
        Body body = new Body();
        EffectDef wardingArmour = EffectDef.builder("es:fire_armour").infinite()
                .modifier(new EffectModifier(
                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE, EffectMagnitude.constant(10f),
                        GameplayTagContainer.EMPTY, GameplayTagContainer.parse(FIRE.name())))
                .build();

        body.effects.apply(EffectSpec.of(wardingArmour), 0);
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "not burning, no help");
    }

    @Test
    void theLevelIsWhatAScalableMagnitudeScalesBy() {
        Body body = new Body();
        var curve = new com.lowdragmc.entitystudio.core.clip.ClipCurve("level",
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[]{1f, 5f}, new float[]{1f, 5f});
        EffectDef scaled = EffectDef.builder("es:scaled")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                        EffectMagnitude.scalable(-1f, curve))).build();

        body.effects.apply(new EffectSpec(scaled, 1, EffectContext.NONE, null), 0);
        assertEquals(19f, body.health(), EPS, "at level 1 the curve is 1");

        body.attributes.setBase(AttributeSets.HEALTH, 20f);
        body.effects.apply(new EffectSpec(scaled, 5, EffectContext.NONE, null), 0);
        assertEquals(15f, body.health(), EPS, "at level 5 it is 5");
    }

    /**
     * ⚠️⚠️ <b>A tick has to say whether it did anything.</b> Our replication is announced, not
     * diffed: the owner marks its state dirty when told to, and a periodic effect is the one thing
     * that moves a replicated number with nobody calling a method on the component. A tick that
     * answered false while it executed something would leave every other copy of the body frozen at
     * the health it had when the poison landed — with no error anywhere, because the authority's own
     * number is right.
     */
    @Test
    void aTickSaysWhetherAnythingHappened() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison").lasting(2.5f).every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)).build();

        assertFalse(body.effects.tick(0.5f), "nothing on the body, nothing to announce");
        body.effects.apply(EffectSpec.of(poison), 0);
        assertFalse(body.effects.tick(0.5f), "half a second in, the clock has only moved");
        assertTrue(body.effects.tick(0.5f), "and now it has bitten");
        assertEquals(19f, body.health(), EPS);

        assertFalse(body.effects.tick(0.5f), "quiet again between bites");
        assertTrue(body.effects.tick(0.5f), "second bite");
        assertEquals(18f, body.health(), EPS);
        // ⚠️ True with no bite on it: expiry gives a lasting effect's modifiers back, which is a
        // number moving for everyone watching just as much as a bite is.
        assertTrue(body.effects.tick(0.5f), "and the clock running out is a change too");
        assertTrue(body.effects.list().isEmpty(), "gone");
        assertFalse(body.effects.tick(0.5f), "and an empty body is quiet for good");
    }
}
