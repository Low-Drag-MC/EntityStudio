package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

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
        EffectDef buff = EffectDef.builder("es:tough")
                .lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f))
                .build();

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
        EffectDef stance = EffectDef.builder("es:stance")
                .infinite()
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build();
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
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(5f)
                .every(1f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f))
                .build();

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
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);

        body.effects.tick(3.5f);
        assertEquals(17f, body.health(), EPS, "three whole seconds passed, so three ticks");
    }

    // ---- stacking ---------------------------------------------------------------------------

    @Test
    void withoutStackingASecondApplicationIsASecondEffect() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:tough")
                .lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f))
                .build();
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
        EffectDef bleed = EffectDef.builder("es:bleed")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();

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
        EffectDef haste = EffectDef.builder("es:haste")
                .lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 4)
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_ADDITIVE, 1.5f))
                .build();

        body.effects.apply(EffectSpec.of(haste), 0);
        assertEquals(15f, body.attributes.current(AttributeSets.MOVE_SPEED), EPS, "one stack: ×1.5");
        body.effects.apply(EffectSpec.of(haste), 0);
        assertEquals(
                20f,
                body.attributes.current(AttributeSets.MOVE_SPEED),
                EPS,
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
        EffectDef frenzy = EffectDef.builder("es:frenzy")
                .lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_COMPOUND, 1.1f))
                .build();

        body.effects.apply(EffectSpec.of(frenzy).withStacks(3), 0);
        assertEquals(13.31f, body.attributes.current(AttributeSets.MOVE_SPEED), EPS, "⚠️ ×1.1³, not ×3.3");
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
        EffectDef bleed = EffectDef.builder("es:bleed")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(
                        Stacking.DurationPolicy.EXTEND_DURATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();
        body.attributes.setBase(AttributeSets.ARMOR, 10f);

        body.effects.apply(EffectSpec.of(bleed), 0);
        body.effects.apply(EffectSpec.of(bleed).withStacks(2), 0);

        ActiveEffect active = body.effects.list().getFirst();
        assertEquals(1, body.effects.list().size(), "still one effect");
        assertEquals(3, active.stacks(), "worth three");
        assertEquals(7f, body.attributes.current(AttributeSets.ARMOR), EPS, "−1 three times");
        assertEquals(
                10f,
                active.remainingSeconds(),
                EPS,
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
        EffectDef bleed = EffectDef.builder("es:bleed")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();
        body.attributes.setBase(AttributeSets.ARMOR, 10f);

        body.effects.apply(EffectSpec.of(bleed).withStacks(9), 0);

        assertEquals(2, body.effects.list().getFirst().stacks(), "capped at two");
        assertEquals(8f, body.attributes.current(AttributeSets.ARMOR), EPS, "and worth two, not nine");
    }

    /** The same clamp on the other path: three stacks arriving onto one, with a limit of two. */
    @Test
    void stackingPastTheLimitStopsAtItRatherThanBeingRefused() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();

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
        EffectDef hit = EffectDef.instant("es:hit", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f));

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
        EffectDef mark = EffectDef.builder("es:mark")
                .lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .factorInStackCount(false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -2f))
                .build();

        body.effects.apply(EffectSpec.of(mark).withStacks(3), 0);

        assertEquals(3, body.effects.list().getFirst().stacks(), "three stacks are still three");
        assertEquals(8f, body.attributes.current(AttributeSets.ARMOR), EPS, "⚠️ but still −2, not −6");
    }

    @Test
    void theStackLimitHolds() {
        Body body = new Body();
        EffectDef bleed = EffectDef.builder("es:bleed")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();
        for (int i = 0; i < 5; i++) {
            body.effects.apply(EffectSpec.of(bleed), 0);
        }
        assertEquals(2, body.effects.list().getFirst().stacks());
    }

    /** ⚠️ Two appliers stack separately when the effect says {@code AGGREGATE_BY_SOURCE}. */
    @Test
    void twoArchersPoisonIndependently() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_SOURCE, 0)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();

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
        EffectDef never = EffectDef.builder("es:never")
                .lasting(4f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .stackPolicies(
                        Stacking.DurationPolicy.NEVER_REFRESH,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();
        body.effects.apply(EffectSpec.of(never), 0);
        body.effects.tick(3f);
        body.effects.apply(EffectSpec.of(never), 0);
        body.effects.tick(1.1f);
        assertTrue(body.effects.list().isEmpty(), "the second application did not buy it more time");

        // EXTEND_DURATION: the new duration is added to what is left
        Body extended = new Body();
        EffectDef extend = EffectDef.builder("es:extend")
                .lasting(4f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .stackPolicies(
                        Stacking.DurationPolicy.EXTEND_DURATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();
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
        EffectDef decaying = EffectDef.builder("es:decaying")
                .lasting(2f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();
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

    // ---- a stack is the application that landed (Unreal replaces the spec, GameplayEffect.cpp:4280) ----------

    private static final GameplayTag AMOUNT = GameplayTag.of("data.test.amount");
    private static final GameplayTag MARKED = GameplayTag.of("state.marked");
    private static final GameplayTag BRANDED = GameplayTag.of("state.branded");

    /** {@code amount} armour per stack, read under {@link #AMOUNT}, stacking to {@code limit}. */
    private static EffectDef.Builder sunder(String id, int limit) {
        return EffectDef.builder(id)
                .lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, limit)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)));
    }

    /**
     * ⚠️⚠️ A second application stacks as <b>itself</b>: its Set By Caller number is what every stack is worth from
     * then on. The stack used to keep the first application's spec for ever, so a stronger second hit stacked as the
     * weaker first one.
     */
    @Test
    void aStackIsWorthWhatTheApplicationThatLandedSays() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder", 0).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        assertEquals(2f, body.armour(), EPS);

        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 5f), 0);
        assertEquals(10f, body.armour(), EPS, "two stacks of the second hit's five, not of the first one's two");
        assertEquals(
                5f, body.effects.list().getFirst().spec().callerMagnitudes().get(AMOUNT), EPS);
    }

    /** And its level: a scalable float reads the level of the stack that landed last. */
    @Test
    void aStackAtAHigherLevelRaisesTheWholeEffect() {
        Body body = new Body();
        com.lowdragmc.entitystudio.core.clip.ClipCurve byLevel = new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                "level", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR, new float[] {1f, 2f}, new float[] {
                    1f, 3f
                });
        EffectDef rally = EffectDef.builder("es:rally")
                .lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .factorInStackCount(false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.scalable(2f, byLevel)))
                .build();
        body.effects.apply(new EffectSpec(rally, 1, EffectContext.NONE, null), 0);
        assertEquals(2f, body.armour(), EPS);

        body.effects.apply(new EffectSpec(rally, 2, EffectContext.NONE, null), 0);
        assertEquals(2, body.effects.list().getFirst().spec().level());
        assertEquals(6f, body.armour(), EPS, "2 × curve(2) = 6, the level-two application's worth");
    }

    /** At the limit too: a stack that is not refused still replaces what the effect is made of. */
    @Test
    void aStackAtTheLimitStillTakesTheNewApplication() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_one", 1).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 7f), 0);
        assertEquals(1, body.effects.list().getFirst().stacks());
        assertEquals(7f, body.armour(), EPS);
    }

    /** But a refused one does not: the effect stays the application it was. */
    @Test
    void aRefusedOverflowLeavesTheEffectAsItWas() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_deny", 1).overflow(List.of(), true).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        assertTrue(body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 7f), 0) < 0, "refused");
        assertEquals(2f, body.armour(), EPS);
    }

    /**
     * ⚠️ The tags an application grants on top of its effect's come off with the application they came with: a stack
     * from the fire totem after one from the frost totem leaves the body branded, not marked — and holding neither
     * once the effect is gone.
     */
    @Test
    void aStackSwapsTheTagsItsApplicationGranted() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_tags", 0).build();
        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(MARKED)),
                0);
        assertTrue(body.tags.hasTagExact(MARKED));

        int handle = body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(BRANDED)),
                0);
        assertFalse(body.tags.hasTagExact(MARKED), "the first application's tag went with it");
        assertTrue(body.tags.hasTagExact(BRANDED));

        assertTrue(body.effects.remove(handle));
        assertEquals(0, body.tagCount(MARKED));
        assertEquals(0, body.tagCount(BRANDED), "and nothing is left held after the effect");
    }

    // ---- overflow ---------------------------------------------------------------------------

    /**
     * ⚠️⚠️ An overflow effect is linked to the stack that overflowed (Unreal's {@code InitializeFromLinkedSpec},
     * {@code GameplayEffect.cpp:3711-3719}): it reads that stack's Set By Caller numbers — "at five stacks it bursts
     * for the hit's damage" — where it used to read nothing and burst for zero.
     */
    @Test
    void anOverflowEffectReadsTheSetByCallerOfTheStackThatOverflowed() {
        Body body = new Body();
        body.library.put(
                "es:burst",
                EffectDef.instant(
                        "es:burst",
                        EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT))));
        EffectDef sunder = sunder("es:sunder_burst", 1)
                .overflow(List.of("es:burst"), false)
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, -3f), 0);
        assertEquals(20f, body.health(), EPS);

        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, -4f), 0);
        assertEquals(16f, body.health(), EPS, "the burst read the overflowing hit's −4");
    }

    /**
     * And what the overflowing application said about itself carries on as source tags — Unreal copies its
     * {@code CapturedSourceTags}. That they stay out of the overflow effect's asset tags is
     * {@link #anInheritedTagIsNotWhatImmunityOrACureSees}'s.
     */
    @Test
    void anOverflowEffectCarriesTheOverflowingApplicationsTagsAsSourceTags() {
        Body body = new Body();
        List<Boolean> fromFire = new ArrayList<>();
        // ⚠️ Read by a formula, which is handed the source's tags with the spec's in them — Unreal's
        // FGameplayEffectCustomExecutionParameters (GameplayEffect.cpp:1665). Not by an instant modifier's tag
        // requirement: Unreal asks that of the applier's own tags alone (:3116), see ActiveEffects.sourceTags
        Executions.define(
                "test:flare",
                (context, output) -> fromFire.add(context.sourceTags().hasTag(FIRE)));
        try {
            body.library.put(
                    "es:flare",
                    EffectDef.builder("es:flare").execution("test:flare").build());
            EffectDef sunder = sunder("es:sunder_flare", 1)
                    .overflow(List.of("es:flare"), false)
                    .build();
            body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);

            body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
            body.effects.apply(
                    EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicAssetTags(GameplayTagContainer.of(FIRE)),
                    0);
            assertEquals(List.of(false, true), fromFire, "a plain hit's flare is not from fire, a fire hit's is");
        } finally {
            Executions.resetForTests();
        }
    }

    /** Unreal's {@code bClearStackOnOverflow}: refused at the limit, and the whole stack bursts with it. */
    @Test
    void aClearedOverflowTakesTheStackOff() {
        Body body = new Body();
        body.library.put(
                "es:burst",
                EffectDef.instant("es:burst", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef sunder = sunder("es:sunder_clear", 2)
                .overflow(List.of("es:burst"), true)
                .clearStackOnOverflow(true)
                .build();
        for (int i = 0; i < 2; i++) {
            body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        }
        assertEquals(2f, body.armour(), EPS);

        assertTrue(body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0) < 0);
        assertTrue(body.effects.list().isEmpty(), "the stack came off");
        assertEquals(0f, body.armour(), EPS);
        assertEquals(19f, body.health(), EPS, "and the overflow effect still went off");
    }

    /** It reads only alongside Deny: a stack that is let through is not cleared. */
    @Test
    void clearingTheStackNeedsTheOverflowDenied() {
        Body body = new Body();
        EffectDef sunder =
                sunder("es:sunder_keep", 1).clearStackOnOverflow(true).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        assertTrue(body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0) > 0);
        assertEquals(1, body.effects.list().size());
    }

    // ---- what an effect brings along, fresh or linked -------------------------------------------

    /**
     * An effect a removal brings is linked to the effect that came off ({@code AdditionalEffectsGameplayEffectComponent
     * .cpp:111}): "when the freeze wears off, slow by as much as the freeze was".
     */
    @Test
    void anEffectOnRemovalReadsTheSetByCallerOfTheEffectThatCameOff() {
        Body body = new Body();
        body.library.put(
                "es:aftermath",
                EffectDef.instant(
                        "es:aftermath",
                        EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT))));
        EffectDef freeze = EffectDef.builder("es:freeze")
                .lasting(1f)
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of("es:aftermath")))
                .build();
        body.effects.apply(EffectSpec.of(freeze).setByCaller(AMOUNT, -2f), 0);
        body.effects.tick(1.1f);
        assertEquals(18f, body.health(), EPS);
    }

    /**
     * ⚠️ One an application brings is made afresh from the context and the level, as Unreal's {@code CreateSpec} does
     * (the same file, {@code :54}) — not linked. So it reads none of the application's Set By Caller numbers.
     */
    @Test
    void anEffectOnApplicationIsMadeAfreshAndReadsNoSetByCaller() {
        Body body = new Body();
        // a row of its own beside the caller's: it ran, and read nothing from the caller
        body.library.put(
                "es:follow",
                EffectDef.builder("es:follow")
                        .modifier(EffectModifier.of(
                                AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                        .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                        .build());
        EffectDef strike = EffectDef.builder("es:strike")
                .lasting(5f)
                .component(new EffectComponents.AdditionalEffects(List.of("es:follow"), List.of()))
                .build();
        body.effects.apply(EffectSpec.of(strike).setByCaller(AMOUNT, -2f), 0);
        assertEquals(19f, body.health(), EPS, "its own −1, and the missing Set By Caller as zero, as in Unreal");
    }

    // ---- an application's own asset tags count ------------------------------------------------

    /** Immunity is asked of all an application's asset tags — the effect's and the ones it was given. */
    @Test
    void immunityTurnsAwayAnApplicationTaggedAtRuntime() {
        Body body = new Body();
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fireproof")
                        .lasting(10f)
                        .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + FIRE.name() + ")")))
                        .build()),
                0);
        EffectDef burn = EffectDef.instant("es:hit", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));

        assertTrue(body.effects.apply(EffectSpec.of(burn), 0) >= 0, "a hit nobody called fire lands");
        assertTrue(
                body.effects.apply(EffectSpec.of(burn).addDynamicAssetTags(GameplayTagContainer.of(FIRE)), 0) < 0,
                "the same hit, said to be fire, does not");
        assertEquals(19f, body.health(), EPS);
    }

    /** And so is a removal by query — a cure for poison takes off a poison an attack said was one. */
    @Test
    void removingByQueryFindsAnApplicationTaggedAtRuntime() {
        Body body = new Body();
        EffectDef sting = EffectDef.builder("es:sting")
                .lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();
        body.effects.apply(EffectSpec.of(sting).addDynamicAssetTags(GameplayTagContainer.of(POISONED)), 0);

        assertEquals(
                1,
                body.effects.removeMatching(
                        EffectQuery.ofEffectTags(GameplayTagQuery.parse("any(" + POISONED.name() + ")")), null));
        assertTrue(body.effects.list().isEmpty());
    }

    // ---- a stack starts the period over ----------------------------------------------------------

    /** A bite a second, each worth one whatever the stacks, so the count of bites is the health lost. */
    private static EffectDef.Builder venom(String id, Stacking.PeriodPolicy onStack) {
        return EffectDef.builder(id)
                .lasting(10f)
                .every(1f, true)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .factorInStackCount(false)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        onStack,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    /**
     * ⚠️⚠️ Reset is the period starting over as it does on application: an effect that executes on application
     * executes again — on the next tick, as Unreal sets it (the period's first tick for the next frame,
     * {@code GameplayEffect.cpp:4494-4507}) — and the next regular tick is a whole period after the stack.
     */
    @Test
    void aStackThatResetsThePeriodExecutesAgainOnTheNextTick() {
        Body body = new Body();
        EffectDef venom = venom("es:venom_reset", Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION)
                .build();
        body.effects.apply(EffectSpec.of(venom), 0);
        assertEquals(19f, body.health(), EPS, "a bite on application");
        body.effects.tick(0.5f);
        body.effects.apply(EffectSpec.of(venom), 0);
        assertEquals(19f, body.health(), EPS, "not where the stack lands");
        body.effects.tick(0.05f);
        assertEquals(18f, body.health(), EPS, "but on the next tick");
        body.effects.tick(0.9f);
        assertEquals(18f, body.health(), EPS, "the period started over at the stack");
        body.effects.tick(0.1f);
        assertEquals(17f, body.health(), EPS, "a whole period after it");
    }

    /** ⚠️ And owed to the effect, not to the stack: one taken off before the next tick does not bite. */
    @Test
    void anEffectTakenOffBeforeItsOwedTickDoesNotBite() {
        Body body = new Body();
        EffectDef venom = venom("es:venom_cured", Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION)
                .build();
        body.effects.apply(EffectSpec.of(venom), 0);
        int handle = body.effects.apply(EffectSpec.of(venom), 0);
        assertTrue(body.effects.remove(handle));
        body.effects.tick(0.05f);
        assertEquals(19f, body.health(), EPS, "the application's bite and nothing else");
    }

    /**
     * ⚠️⚠️ A periodic effect whose tick applies itself again: each stack owes one tick, so it bites once a tick rather
     * than recursing — the bite used to run where the stack landed, and the stack it applied landed inside it.
     */
    @Test
    void aPeriodicEffectThatAppliesItselfBitesOnceATickRatherThanRecursing() {
        Body body = new Body();
        ExecutionDef again = new ExecutionDef(
                "", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:venom_again")));
        EffectDef venom = venom("es:venom_again", Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION)
                .execution(again)
                .build();
        body.library.put("es:venom_again", venom);
        body.effects.apply(EffectSpec.of(venom), 0); // bites, which applies a stack, which owes a bite
        for (int i = 0; i < 3; i++) {
            body.effects.tick(0.05f);
        }
        assertEquals(16f, body.health(), EPS, "the application's bite, then one a tick");
    }

    /** Never Reset keeps the rhythm: no bite for the stack — not as it lands, not on the next tick — until its own. */
    @Test
    void aStackThatKeepsThePeriodBitesOnlyOnItsOldRhythm() {
        Body body = new Body();
        EffectDef venom =
                venom("es:venom_keep", Stacking.PeriodPolicy.NEVER_RESET).build();
        body.effects.apply(EffectSpec.of(venom), 0);
        body.effects.tick(0.5f);
        body.effects.apply(EffectSpec.of(venom), 0);
        assertEquals(19f, body.health(), EPS);
        body.effects.tick(0.45f);
        assertEquals(19f, body.health(), EPS, "no tick owed — Reset's would have bitten here");
        body.effects.tick(0.1f);
        assertEquals(18f, body.health(), EPS, "on its old rhythm");
    }

    /**
     * Nor does an inhibited one, as it lands or on the tick it would have owed — the periodic execution skips it
     * (Unreal's {@code :4765}) — and waking does not pay it.
     */
    @Test
    void anInhibitedStackNeitherBitesAsItLandsNorOnItsOwedTick() {
        Body body = new Body();
        EffectDef venom = venom("es:venom_asleep", Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(MARKED), GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY),
                        null))
                .build();
        body.effects.apply(EffectSpec.of(venom), 0);
        body.effects.apply(EffectSpec.of(venom), 0);
        assertTrue(body.effects.list().getFirst().isInhibited());
        assertEquals(20f, body.health(), EPS);
        // the tick it would have owed comes and goes without a bite, and owes nothing after
        body.effects.tick(0.05f);
        assertEquals(20f, body.health(), EPS, "skipped while it sleeps");
        body.hold(MARKED);
        body.effects.tick(0.05f);
        assertFalse(body.effects.list().getFirst().isInhibited());
        assertEquals(20f, body.health(), EPS, "and not paid on waking either");
    }

    // ---- what a stack swaps, and what it must not touch ---------------------------------------------

    /**
     * ⚠️⚠️ A tag both applications grant is never touched by the stack: a body's tags are heard as they change, so one
     * that left and came back would cancel an ability that runs while it is held, and start it again, every stack.
     */
    @Test
    void aTagBothApplicationsGrantStaysOnThroughTheStack() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_same", 0).build();
        List<GameplayTag> heard = new ArrayList<>();
        body.onTagAdded = tag -> heard.add(tag);
        body.onTagRemoved = tag -> heard.add(tag);
        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(MARKED)),
                0);
        heard.clear();

        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(MARKED)),
                0);
        assertEquals(List.of(), heard, "nothing came off and nothing went on");
        assertEquals(1, body.tagCount(MARKED));
    }

    /** A dormant effect holds none of them, so a stack onto it swaps nothing on the body — and its waking puts on the new. */
    @Test
    void aStackOntoADormantEffectGrantsItsTagsWhenItWakes() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_dormant", 0)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(STUNNED), GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY),
                        null))
                .build();
        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(MARKED)),
                0);
        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(BRANDED)),
                0);
        assertEquals(0, body.tagCount(MARKED));
        assertEquals(0, body.tagCount(BRANDED), "dormant: nothing it grants is held");

        body.addTag(STUNNED, 1);
        body.effects.tick(0.05f);
        assertEquals(1, body.tagCount(BRANDED), "awake: the application it is made of now");
        assertEquals(0, body.tagCount(MARKED));
    }

    /** The effect's spec is its own: what the caller does with theirs after the stack lands is not the effect. */
    @Test
    void aStackKeepsACopyOfTheApplication() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_copy", 0).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        EffectSpec second = EffectSpec.of(sunder).setByCaller(AMOUNT, 2f);
        body.effects.apply(second, 0);

        second.setByCaller(AMOUNT, 50f);
        body.effects.tick(0.05f);
        assertEquals(
                2f, body.effects.list().getFirst().spec().callerMagnitudes().get(AMOUNT), EPS);
    }

    /** And it says how many stacks there are, as Unreal's {@code OurCopyOfSpec} does — not how many the stack added. */
    @Test
    void theSpecAStackLandsCarriesTheEffectsStackCount() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_count", 0).build();
        for (int i = 0; i < 3; i++) {
            body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        }
        ActiveEffect effect = body.effects.list().getFirst();
        assertEquals(3, effect.stacks());
        assertEquals(3, effect.spec().stacks());
    }

    /**
     * The same definition by value stacks — read again from an unchanged file, built again by the same Java — and a
     * different one does not, though the name is the same: what the first put on came off under the first.
     */
    @Test
    void aStackNeedsTheSameDefinitionNotJustTheSameName() {
        Body body = new Body();
        body.effects.apply(EffectSpec.of(sunder("es:sunder_def", 0).build()).setByCaller(AMOUNT, 1f), 0);
        body.effects.apply(EffectSpec.of(sunder("es:sunder_def", 0).build()).setByCaller(AMOUNT, 1f), 0);
        assertEquals(1, body.effects.list().size(), "rebuilt the same: one effect, two stacks");
        assertEquals(2, body.effects.list().getFirst().stacks());

        body.effects.apply(
                EffectSpec.of(sunder("es:sunder_def", 0)
                                .factorInStackCount(false)
                                .build())
                        .setByCaller(AMOUNT, 1f),
                0);
        assertEquals(2, body.effects.list().size(), "edited: an effect of its own");
    }

    // ---- overflow, as Unreal 5.8 has it ---------------------------------------------------------------

    /**
     * ⚠️ An application that would take the stack past its limit overflows, not only one onto a stack already there —
     * Unreal 5.8's HandleOverflowingStacksAlways ({@code GameplayEffect.cpp:79-90}). Let through, what fits lands.
     */
    @Test
    void anApplicationCrossingTheLimitOverflows() {
        Body body = new Body();
        body.library.put(
                "es:burst",
                EffectDef.instant("es:burst", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef sunder = sunder("es:sunder_cross", 3)
                .overflow(List.of("es:burst"), false)
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0);
        assertEquals(20f, body.health(), EPS);

        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0);
        assertEquals(19f, body.health(), EPS, "two onto two of three overflows");
        assertEquals(3, body.effects.list().getFirst().stacks(), "and lands what fits");
    }

    /** Denied short of the limit, what fits still lands — Unreal's ApplyRemainingStacksWhenOverflow ({@code :3708-3709}). */
    @Test
    void aDeniedApplicationShortOfTheLimitLandsWhatFits() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_fits", 3).overflow(List.of(), true).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0);
        assertTrue(
                body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0) > 0);
        assertEquals(3, body.effects.list().getFirst().stacks());
        assertTrue(
                body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0) < 0,
                "and at the limit it is refused");
    }

    /** With Clear, crossing the limit bursts the stack, short of it or not. */
    @Test
    void aClearedOverflowBurstsAStackCrossingTheLimit() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_burst_cross", 3)
                .overflow(List.of(), true)
                .clearStackOnOverflow(true)
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0);
        assertTrue(
                body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(2), 0) < 0);
        assertTrue(body.effects.list().isEmpty());
    }

    /** A first application worth more than the limit overflows too — and with Deny + Clear it does not land at all. */
    @Test
    void aFirstApplicationWorthMoreThanTheLimitOverflows() {
        Body body = new Body();
        body.library.put(
                "es:burst",
                EffectDef.instant("es:burst", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef capped = sunder("es:sunder_first", 2)
                .overflow(List.of("es:burst"), false)
                .build();
        body.effects.apply(EffectSpec.of(capped).setByCaller(AMOUNT, 1f).withStacks(5), 0);
        assertEquals(19f, body.health(), EPS, "the overflow went off");
        assertEquals(2, body.effects.list().getFirst().stacks());

        Body other = new Body();
        EffectDef bursting = sunder("es:sunder_first_clear", 2)
                .overflow(List.of(), true)
                .clearStackOnOverflow(true)
                .build();
        assertTrue(other.effects.apply(
                        EffectSpec.of(bursting).setByCaller(AMOUNT, 1f).withStacks(5), 0)
                < 0);
        assertTrue(other.effects.list().isEmpty());
        assertTrue(
                other.effects.apply(EffectSpec.of(bursting).setByCaller(AMOUNT, 1f), 0) > 0,
                "⚠️ a first application that fits lands — Unreal 5.8 refuses even this one, not copied");
    }

    /**
     * Clearing is the authority's: a client predicting the overflow does not take the stack off, as Unreal's does not
     * ({@code :3721-3727}) — it is refused, and the authority's answer clears it.
     */
    @Test
    void onlyTheAuthorityClearsAnOverflowingStack() {
        Body body = new Body();
        body.authority = false;
        EffectDef sunder = sunder("es:sunder_predicted", 1)
                .overflow(List.of(), true)
                .clearStackOnOverflow(true)
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        ActiveEffects.PredictionSink sink = new ActiveEffects.PredictionSink() {
            @Override
            public void added(ActiveEffect effect) {}

            @Override
            public void stacked(ActiveEffect effect, int stacks) {}
        };
        assertTrue(body.effects.applyPredicted(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0, sink) < 0, "refused");
        assertEquals(1, body.effects.list().size(), "but not cleared");
    }

    /**
     * ⚠️ An overflow effect that takes the stack off — a detonation that cleanses — leaves nothing to land on: the
     * application is refused and nothing it would have put on is left behind under a handle that is gone.
     */
    @Test
    void anOverflowThatTakesTheStackOffLeavesNothingBehind() {
        Body body = new Body();
        body.library.put(
                "es:detonate",
                EffectDef.builder("es:detonate")
                        .component(new EffectComponents.RemoveOtherEffects(
                                GameplayTagQuery.parse("any(" + MARKED.name() + ")")))
                        .build());
        EffectDef sunder = sunder("es:sunder_detonate", 1)
                .overflow(List.of("es:detonate"), false)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)))
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 3f), 0);
        assertEquals(3f, body.armour(), EPS);

        assertTrue(body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 3f), 0) < 0);
        assertTrue(body.effects.list().isEmpty());
        assertEquals(0f, body.armour(), EPS, "no modifier left under the gone handle");
    }

    /** A stack that lands brings what it brings on application, as a first application does (Unreal's OnApplied, :1165). */
    @Test
    void aStackThatLandsAppliesItsEffectsOnApplication() {
        Body body = new Body();
        body.library.put(
                "es:jolt", EffectDef.instant("es:jolt", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef sunder = sunder("es:sunder_jolt", 0)
                .component(new EffectComponents.AdditionalEffects(List.of("es:jolt"), List.of()))
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        assertEquals(18f, body.health(), EPS, "a jolt for each application, the stack's too");
    }

    // ---- a linked spec, field by field ----------------------------------------------------------------

    /**
     * Unreal's {@code InitializeFromLinkedSpec} ({@code GameplayEffect.cpp:1738-1759}): the original's spec tags less
     * its own asset tags carry on as source tags — never as the linked effect's asset tags, which immunity and removal
     * read — and every Set By Caller number by tag and by name.
     */
    @Test
    void aLinkedSpecCarriesTheOriginalsSpecTagsAsSourceTagsAndItsNumbers() {
        EffectDef original = EffectDef.builder("es:original")
                .lasting(1f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISONED)))
                .build();
        EffectDef follow = EffectDef.builder("es:follow")
                .lasting(1f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(CURED)))
                .build();
        EffectSpec from = EffectSpec.of(original)
                .addDynamicAssetTags(GameplayTagContainer.of(FIRE))
                .setByCaller(AMOUNT, 4f)
                .setByCallerName("legacy", 2f);

        EffectSpec linked = EffectSpec.of(follow).linkFrom(from);

        assertTrue(linked.sourceSpecTags().hasTagExact(FIRE), "what the blow was said to be carries on");
        assertFalse(linked.sourceSpecTags().hasTagExact(POISONED), "what the original effect was does not");
        assertTrue(linked.aggregatedSourceTags().hasTagExact(FIRE));
        assertFalse(linked.allAssetTags().hasTagExact(FIRE), "and never as the linked effect's own asset tag");
        assertTrue(linked.allAssetTags().hasTagExact(CURED));
        assertEquals(4f, linked.callerMagnitudes().get(AMOUNT), EPS);
        assertEquals(2f, linked.callerMagnitudes().getByName("legacy"), EPS);
    }

    /** ⚠️ Reset is the default, as Unreal's is ({@code GameplayEffect.cpp:193}) — for a built effect and a read one. */
    @Test
    void resetIsTheDefaultPeriodPolicy() {
        assertEquals(
                Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION,
                EffectDef.builder("es:any").build().stackPeriod());
        assertEquals(Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION, Stacking.PeriodPolicy.byName(""));
    }

    /** A linked spec of a linked spec still carries what the first blow was said to be ({@code CapturedSourceTags} copied whole). */
    @Test
    void aLinkCarriesWhatTheOriginalInheritedToo() {
        EffectDef first = EffectDef.builder("es:first").lasting(1f).build();
        EffectDef second = EffectDef.builder("es:second").lasting(1f).build();
        EffectDef third = EffectDef.builder("es:third").lasting(1f).build();
        EffectSpec blow = EffectSpec.of(first).addDynamicAssetTags(GameplayTagContainer.of(FIRE));

        EffectSpec last = EffectSpec.of(third).linkFrom(EffectSpec.of(second).linkFrom(blow));

        assertTrue(last.sourceSpecTags().hasTagExact(FIRE));
    }

    /** ⚠️ And a lasting effect made from a link keeps it: its own spec is a copy, and the copy has to take it along. */
    @Test
    void aLastingLinkedEffectKeepsWhatItInherited() {
        Body body = new Body();
        body.library.put(
                "es:smoulder", EffectDef.builder("es:smoulder").lasting(5f).build());
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(1f)
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of("es:smoulder")))
                .build();
        body.effects.apply(EffectSpec.of(burn).addDynamicAssetTags(GameplayTagContainer.of(FIRE)), 0);
        body.effects.tick(1.1f);

        ActiveEffect smoulder = body.effects.list().getFirst();
        assertEquals("es:smoulder", smoulder.def().id());
        assertTrue(smoulder.spec().sourceSpecTags().hasTagExact(FIRE), "what the burn was said to be is still there");
    }

    /**
     * What an effect inherits is a source tag, never an asset tag: an immunity or a cure asks the asset tags (Unreal's
     * {@code GetAllAssetTags}, which the linked spec's {@code DynamicAssetTags} are left out of —
     * {@code GameplayEffect.cpp:1738-1763}), so a fire blow's after-effect is not a fire effect.
     */
    @Test
    void anInheritedTagIsNotWhatImmunityOrACureSees() {
        Body body = new Body();
        body.library.put(
                "es:smoulder", EffectDef.builder("es:smoulder").lasting(5f).build());
        GameplayTagQuery fire = GameplayTagQuery.parse("any(" + FIRE.name() + ")");
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(1f)
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of("es:smoulder")))
                .build();
        body.effects.apply(EffectSpec.of(burn).addDynamicAssetTags(GameplayTagContainer.of(FIRE)), 0);
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:fireproof")
                        .infinite()
                        .component(new EffectComponents.Immunity(fire))
                        .build()),
                0);
        body.effects.tick(1.1f);

        assertTrue(
                body.effects.list().stream().anyMatch(e -> e.def().id().equals("es:smoulder")),
                "the immunity to fire did not turn it away");
        assertEquals(
                0,
                body.effects.removeMatching(EffectQuery.ofEffectTags(fire), null),
                "nor does a cure for fire take it off");
    }

    /**
     * ⚠️ The period a stack starts over is the period this application works out — a caller's number can make it
     * another — and it is what the effect says its period is from then on (what crosses the wire).
     */
    @Test
    void aStackThatResetsThePeriodTakesTheNewPeriod() {
        Body body = new Body();
        EffectDef venom = EffectDef.builder("es:venom_paced")
                .lasting(10f)
                .every(EffectMagnitude.setByCaller(AMOUNT), true)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        body.effects.apply(EffectSpec.of(venom).setByCaller(AMOUNT, 1f), 0);
        body.effects.apply(EffectSpec.of(venom).setByCaller(AMOUNT, 3f), 0);
        assertEquals(3f, body.effects.list().getFirst().periodSeconds(), EPS);
    }

    /** Clear without Deny does nothing: a first application worth more than the limit still lands, at the limit. */
    @Test
    void aFirstApplicationOverTheLimitWithClearButNoDenyLands() {
        Body body = new Body();
        EffectDef sunder =
                sunder("es:sunder_clear_only", 2).clearStackOnOverflow(true).build();
        assertTrue(
                body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(5), 0) > 0);
        assertEquals(2, body.effects.list().getFirst().stacks());
    }

    /** A first application's overflow is linked to it like any other — the burst reads the hit's Set By Caller numbers. */
    @Test
    void aFirstApplicationsOverflowReadsItsSetByCaller() {
        Body body = new Body();
        body.library.put(
                "es:burst_caller",
                EffectDef.instant(
                        "es:burst_caller",
                        new EffectModifier(
                                com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(AttributeSets.HEALTH),
                                ModOp.ADD_BASE,
                                EffectMagnitude.setByCaller(BRANDED),
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.EMPTY)));
        EffectDef sunder = sunder("es:sunder_first_caller", 2)
                .overflow(List.of("es:burst_caller"), false)
                .build();
        body.effects.apply(
                EffectSpec.of(sunder)
                        .setByCaller(AMOUNT, 1f)
                        .setByCaller(BRANDED, -6f)
                        .withStacks(3),
                0);
        assertEquals(14f, body.health(), EPS);
    }

    /**
     * ⚠️ An overflow effect that puts this same effect on — a first application worth more than the limit, whose burst
     * applies a stack of it — leaves one entry, not two side by side: Unreal's entry is there before its overflow is
     * asked ({@code GameplayEffect.cpp:4310-4364}), so the nested application stacks, and so does this one.
     */
    @Test
    void anOverflowThatPutsTheSameEffectOnLeavesOneEntry() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_reentrant", 3)
                .overflow(List.of("es:sunder_reentrant"), false)
                .build();
        body.library.put("es:sunder_reentrant", sunder);
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).withStacks(4), 0);

        assertEquals(1, body.effects.list().size(), "one entry");
        assertEquals(3, body.effects.list().getFirst().stacks(), "at the limit");
    }

    // ---- what a component does on application, and when -----------------------------------------------

    /**
     * ⚠️⚠️ What a component does on application is for an application that landed: Unreal's {@code OnApplied} comes
     * after its container took the stack ({@code AbilitySystemComponent.cpp:1080-1084}, {@code :1165}). A sixth hit a
     * full, denying stack turns away cancels nobody's ability and cures nothing — it did both, refused or not.
     */
    @Test
    void aRefusedStackCancelsNothingAndCuresNothing() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_refused", 1)
                .overflow(List.of(), true)
                .component(new EffectComponents.CancelAbilityTags(GameplayTagContainer.of(STUNNED)))
                .component(
                        new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse("any(" + POISONED.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        assertEquals(List.of(STUNNED.name()), body.cancelled, "the stack that landed cancelled");
        body.cancelled.clear();
        body.effects.apply(
                EffectSpec.of(EffectDef.builder("es:poison")
                        .lasting(10f)
                        .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISONED)))
                        .build()),
                0);

        assertTrue(body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0) < 0, "refused at the limit");
        assertEquals(List.of(), body.cancelled, "and cancelled nothing");
        assertTrue(body.effects.list().stream().anyMatch(e -> e.def().id().equals("es:poison")), "nor cured anything");
    }

    /**
     * Remove Other Effects never takes off its own effect — a stance that replaces other stances leaves the stack it
     * landed on alone (Unreal ignores the handles of its own definition, {@code RemoveOtherGameplayEffectComponent.cpp:25-48}).
     */
    @Test
    void removeOtherEffectsSparesItsOwnEffect() {
        Body body = new Body();
        GameplayTagQuery stances = GameplayTagQuery.parse("any(" + MARKED.name() + ")");
        EffectDef guard = EffectDef.builder("es:stance_guard")
                .infinite()
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)))
                .component(new EffectComponents.RemoveOtherEffects(stances))
                .build();
        EffectDef rush = EffectDef.builder("es:stance_rush")
                .infinite()
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)))
                .component(new EffectComponents.RemoveOtherEffects(stances))
                .build();

        body.effects.apply(EffectSpec.of(guard), 0);
        body.effects.apply(EffectSpec.of(guard), 0);
        assertEquals(1, body.effects.list().size());
        assertEquals(2, body.effects.list().getFirst().stacks(), "stacked, not taken off and put on afresh");

        body.effects.apply(EffectSpec.of(rush), 0);
        assertEquals(
                List.of("es:stance_rush"),
                body.effects.list().stream().map(e -> e.def().id()).toList(),
                "another stance takes it off");
    }

    // ---- what may happen while a stack lands ----------------------------------------------------------

    /**
     * ⚠️ A stack that lands is an application that landed, even when what hears its new count takes the effect off —
     * "consumed at two stacks": it is told and brings what it brings, as a first application taken off as it lands is,
     * and as Unreal's is (its container hands back the effect the removal is pending on, and its OnApplied and
     * applied follow, {@code AbilitySystemComponent.cpp:1165-1170}).
     */
    @Test
    void aStackTakenOffAsItLandsStillLanded() {
        Body body = new Body();
        body.library.put(
                "es:jolt", EffectDef.instant("es:jolt", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef sunder = sunder("es:sunder_consumed", 0)
                .component(new EffectComponents.AdditionalEffects(List.of("es:jolt"), List.of()))
                .build();
        List<String> told = new ArrayList<>();
        body.effects.setListener(new ActiveEffects.Listener() {
            @Override
            public void applied(EffectSpec spec, int handle) {
                if (spec.def() == sunder) {
                    told.add("applied " + spec.stacks());
                }
            }
        });
        int handle = body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        body.effects.byHandle(handle).events().onStackChanged.add(change -> {
            if (change.newStackCount() >= 2) {
                body.effects.remove(change.activeHandle());
            }
        });

        assertEquals(handle, body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0), "it landed");
        assertTrue(body.effects.list().isEmpty(), "and was consumed");
        assertEquals(List.of("applied 1", "applied 2"), told);
        assertEquals(18f, body.health(), EPS, "both applications' jolts");
        assertEquals(0f, body.armour(), EPS, "nothing left under the gone handle");
    }

    /**
     * ⚠️⚠️ Taken off by what hears its modifiers move, mid-reinstall — a Wait Attribute Change that removes the effect —
     * it comes off once the stack is whole, and nothing is left installed under its handle. The removal used to be done
     * at once, and the reinstall went on regardless: an armour bonus for good.
     */
    @Test
    void aStackTakenOffByWhatHearsItsModifiersLeavesNothingBehind() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_watched", 0).build();
        int handle = body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        assertEquals(2f, body.armour(), EPS);
        body.attributes.addListener((owner, def, before, after) -> {
            if (def.id().equals(AttributeSets.ARMOR) && after == 0f) {
                body.effects.remove(handle); // heard as the stack's modifiers come off to go back on
            }
        });

        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        assertTrue(body.effects.list().isEmpty());
        assertEquals(0f, body.armour(), EPS, "no modifier under the gone handle");
    }

    /**
     * ⚠️⚠️ A swap that a tag starts — the stack's new tag triggers an ability that applies the effect again, granting
     * another — sees what is held then, and every tag ends held by what grants it. Swapped by the list, the nested one
     * took off a tag the outer had not put on yet, and the outer then put it on: held by nobody, for good.
     */
    @Test
    // a swap that does not re-read what it should hold goes round for ever — failed, not hung
    @org.junit.jupiter.api.Timeout(value = 10, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
    void aSwapStartedByATagItGrantsLeavesEveryTagWithItsHolder() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_nested", 0).build();
        body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(POISONED)),
                0);
        // on the first of the two new tags, whichever goes on first — so the other is still to go on when it runs
        boolean[] once = {false};
        body.onTagAdded = tag -> {
            if ((tag == MARKED || tag == BRANDED) && !once[0]) {
                once[0] = true;
                body.effects.apply(
                        EffectSpec.of(sunder)
                                .setByCaller(AMOUNT, 1f)
                                .addDynamicGrantedTags(GameplayTagContainer.of(POISONED)),
                        0);
            }
        };

        body.effects.apply(
                EffectSpec.of(sunder)
                        .setByCaller(AMOUNT, 1f)
                        .addDynamicGrantedTags(GameplayTagContainer.of(MARKED, BRANDED)),
                0);

        ActiveEffect effect = body.effects.list().getFirst();
        assertEquals(3, effect.stacks());
        assertTrue(
                effect.spec().dynamicGrantedTags().hasTagExact(POISONED), "the last application is what it is made of");
        assertEquals(1, body.tagCount(POISONED), "held by it");
        assertEquals(0, body.tagCount(MARKED), "let go of");
        assertEquals(0, body.tagCount(BRANDED), "never left held by nobody");
        assertTrue(body.effects.remove(effect.handle()));
        assertEquals(0, body.tagCount(POISONED), "and what it held comes off with it");
    }

    /**
     * ⚠️ A removal asked for while the stack swaps its tags — a cure that a new tag starts — waits until the swap is
     * done: taken off half-swapped, it let go of tags it had not put on yet, and then put them on for good.
     */
    @Test
    void aCureThatTheStacksNewTagStartsWaitsForTheSwap() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_cured", 0).build();
        int handle = body.effects.apply(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicGrantedTags(GameplayTagContainer.of(POISONED)),
                0);
        body.onTagAdded = tag -> {
            if (tag == MARKED) {
                body.effects.remove(handle);
            }
        };

        body.effects.apply(
                EffectSpec.of(sunder)
                        .setByCaller(AMOUNT, 1f)
                        .addDynamicGrantedTags(GameplayTagContainer.of(MARKED, BRANDED)),
                0);
        assertTrue(body.effects.list().isEmpty());
        for (GameplayTag tag : List.of(POISONED, MARKED, BRANDED)) {
            assertEquals(0, body.tagCount(tag), tag.name());
        }
    }

    /**
     * ⚠️⚠️ "Consume it at two stacks and start again": an application while the effect is on its way off is an effect of
     * its own, as Unreal's is — its iterator passes over one pending removal
     * ({@code ActiveGameplayEffectIterator.h:125-129}). It landed on the one about to go, went with it, and — with no
     * limit — heard its own count again, for ever.
     */
    @Test
    // a stack that lands on the one going off hears its count again — failed, not hung, if that comes back
    @org.junit.jupiter.api.Timeout(value = 10, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
    void anApplicationWhileTheEffectComesOffIsAnEffectOfItsOwn() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_restart", 0).build();
        int first = body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        body.effects.byHandle(first).events().onStackChanged.add(change -> {
            if (change.newStackCount() >= 2) {
                body.effects.remove(change.activeHandle());
                body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
            }
        });

        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);

        assertEquals(1, body.effects.list().size(), "the consumed one went, and a fresh one is on");
        ActiveEffect fresh = body.effects.list().getFirst();
        assertTrue(fresh.handle() != first);
        assertEquals(1, fresh.stacks());
        assertEquals(1f, body.armour(), EPS, "worth its one stack, and nothing of the one that went");
    }

    /** Nor does an immunity on its way off turn anything away — a ward its own tag ends lets in what comes after. */
    @Test
    void anImmunityOnItsWayOffShieldsNothing() {
        Body body = new Body();
        EffectDef ward = EffectDef.builder("es:ward")
                .lasting(10f)
                .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + POISONED.name() + ")")))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(MARKED)))
                .build();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISONED)))
                .build();
        // the ward's own tag ends it, and a poison comes in the same moment
        body.onTagAdded = tag -> {
            if (tag == MARKED) {
                body.effects.list().stream()
                        .filter(effect -> effect.def() == ward)
                        .findFirst()
                        .ifPresent(effect -> body.effects.remove(effect.handle()));
                body.effects.apply(EffectSpec.of(poison), 0);
            }
        };

        body.effects.apply(EffectSpec.of(ward), 0);

        assertEquals(
                List.of("es:poison"),
                body.effects.list().stream().map(effect -> effect.def().id()).toList());
    }

    /**
     * ⚠️ Every reinstall of the modifiers is one nothing takes the effect off part-way through — here a stack running
     * out on its own (Remove Single Stack): a listener that ends the effect on the dip ends it once the stack is
     * reinstalled, and leaves nothing installed under its handle.
     */
    @Test
    void anEffectTakenOffAsAStackRunsOutLeavesNothingBehind() {
        Body body = new Body();
        EffectDef sunder = sunder("es:sunder_fading", 0)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .build();
        int handle = body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 2f), 0);
        assertEquals(4f, body.armour(), EPS);
        body.attributes.addListener((owner, def, before, after) -> {
            if (def.id().equals(AttributeSets.ARMOR) && after == 0f) {
                body.effects.remove(handle); // heard as the stack's modifiers come off to go back on
            }
        });

        body.effects.tick(10.1f); // it lasts ten seconds: one stack runs out

        assertTrue(body.effects.list().isEmpty());
        assertEquals(0f, body.armour(), EPS, "no modifier under the gone handle");
    }

    /**
     * A client's predicted stack keeps the authority's spec (the deviation in land), and is told what landed as
     * Unreal's swapped spec would say it: a Wait Effect Applied filtered on the heavy hit hears the heavy hit.
     */
    @Test
    void aPredictedStackKeepsItsSpecAndIsToldWhatLanded() {
        Body body = new Body();
        GameplayTag heavy = GameplayTag.of("attack.heavy");
        EffectDef sunder = sunder("es:sunder_predicted_spec", 0).build();
        body.effects.apply(EffectSpec.of(sunder).setByCaller(AMOUNT, 1f), 0);
        EffectSpec held = body.effects.list().getFirst().spec();
        List<EffectSpec> told = new ArrayList<>();
        body.effects.setListener(new ActiveEffects.Listener() {
            @Override
            public void applied(EffectSpec spec, int handle) {
                told.add(spec);
            }
        });

        body.effects.applyPredicted(
                EffectSpec.of(sunder).setByCaller(AMOUNT, 1f).addDynamicAssetTags(GameplayTagContainer.of(heavy)),
                0,
                new ActiveEffects.PredictionSink() {
                    @Override
                    public void added(ActiveEffect effect) {}

                    @Override
                    public void stacked(ActiveEffect effect, int stacks) {}
                });

        assertTrue(body.effects.list().getFirst().spec() == held, "the prediction swapped nothing");
        assertEquals(1, told.size());
        assertTrue(told.getFirst().allAssetTags().hasTagExact(heavy), "but was told of the heavy hit");
        assertEquals(2, told.getFirst().stacks(), "at the count it made");
    }

    // ---- components -------------------------------------------------------------------------

    @Test
    void aGrantedTagIsHeldForAsLongAsTheEffectIs() {
        Body body = new Body();
        EffectDef stun = EffectDef.builder("es:stun")
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(STUNNED.name())))
                .build();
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
        EffectDef regen = EffectDef.builder("es:regen")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .build();

        body.effects.apply(EffectSpec.of(regen), 0);
        assertEquals(4f, body.attributes.current(AttributeSets.ARMOR), EPS);
        body.effects.tick(2f);
        float leftBefore = body.effects.list().getFirst().remainingSeconds();

        body.hold(STUNNED);
        body.effects.tick(1f);
        assertTrue(body.effects.list().getFirst().isInhibited(), "dormant");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "its modifier is out");
        assertEquals(1, body.effects.list().size(), "⚠️ but it is still THERE");

        body.effects.tick(5f);
        assertEquals(
                leftBefore - 6f,
                body.effects.list().getFirst().remainingSeconds(),
                EPS,
                "⚠️ and its clock ran on while it was dormant");

        body.drop(STUNNED);
        body.effects.tick(0.1f);
        assertFalse(body.effects.list().getFirst().isInhibited());
        assertEquals(4f, body.attributes.current(AttributeSets.ARMOR), EPS, "back, not reapplied");

        body.hold(STUNNED);
        body.effects.tick(2f);
        assertTrue(body.effects.list().isEmpty(), "⚠️ and it can run out while dormant");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS);
    }

    /**
     * ⭐ <b>A tag requirement is asked again as its tags move, not on the next tick</b> — Unreal's component binds the
     * tags as the effect goes on and answers each change there and then
     * ({@code TargetTagRequirementsGameplayEffectComponent.cpp:88-97, 120-151}). A guard that holds only while its
     * owner acts must hold from the first moment of the act: asked a tick later, a blow on that first tick got through.
     */
    @Test
    void aTagRequirementIsAskedAgainAsItsTagsMoveNotOnTheNextTick() {
        Body body = new Body();
        EffectDef guard = EffectDef.builder("es:guard")
                .infinite()
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse(MARKED.name()),
                                GameplayTagContainer.EMPTY,
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .build();
        body.effects.apply(EffectSpec.of(guard), 0);
        assertTrue(body.effects.list().getFirst().isInhibited(), "unmarked: asleep");

        body.hold(MARKED);
        assertFalse(body.effects.list().getFirst().isInhibited(), "⭐ awake the moment the tag is held — no tick");
        assertEquals(4f, body.attributes.current(AttributeSets.ARMOR), EPS, "its modifier in, there and then");

        body.drop(MARKED);
        assertTrue(body.effects.list().getFirst().isInhibited(), "⭐ and asleep the moment it goes");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS);
    }

    /** ⭐ The removal requirement too: cured the moment the cure is held, and nothing left listening after. */
    @Test
    void aRemovalRequirementTakesItOffTheMomentItIsMetAndLeavesNothingListening() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(2, body.tagListenerCount(), "listening on what it reads: the stun and the cure");

        body.hold(CURED);
        assertTrue(body.effects.list().isEmpty(), "⭐ cured the moment the cure is held — no tick");
        assertEquals(0, body.tagListenerCount(), "⭐ and nothing left listening");

        // nor after an effect that ran out
        EffectDef brief = EffectDef.builder("es:brief")
                .lasting(1f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(brief), 0);
        assertEquals(1, body.tagListenerCount());
        body.effects.tick(2f);
        assertTrue(body.effects.list().isEmpty(), "ran out");
        assertEquals(0, body.tagListenerCount(), "⭐ one that ran out listens no more either");
    }

    /**
     * ⭐ <b>A client's prediction is never cured by its tags</b> — the authority's to do (:31, 137) — but it sleeps and
     * wakes by them as any copy does.
     */
    @Test
    void aPredictionIsNotCuredByItsTagsButSleepsByThem() {
        Body body = new Body();
        body.authority = false;
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .build();
        List<ActiveEffect> predicted = new ArrayList<>();
        body.effects.applyPredicted(EffectSpec.of(poison), 0, new ActiveEffects.PredictionSink() {
            @Override
            public void added(ActiveEffect effect) {
                predicted.add(effect);
            }

            @Override
            public void stacked(ActiveEffect effect, int stacks) {}
        });
        assertEquals(1, predicted.size(), "a prediction");
        assertEquals(1, body.tagListenerCount(), "the cure is not listened for: not this copy's to act on");

        body.hold(CURED);
        assertEquals(1, body.effects.list().size(), "⭐ a client's copy is not cured");
        body.hold(STUNNED);
        assertTrue(body.effects.list().getFirst().isInhibited(), "⭐ but asleep the moment it is stunned");
    }

    /**
     * ⭐ <b>A tag that moves while a stack lands is heard once it has landed</b> — Unreal answers every change as it comes
     * ({@code TargetTagRequirementsGameplayEffectComponent.cpp:120-151}); here an effect that is going on is asked as soon
     * as it is whole. Asked a tick later before, now never: a frenzy that exhausts its holder at its second stack slept
     * for none of it.
     */
    @Test
    void aTagThatMovesWhileAStackLandsIsHeardOnceItHasLanded() {
        GameplayTag exhausted = GameplayTag.of("state.exhausted");
        EffectDef frenzy = EffectDef.builder("es:frenzy")
                .infinite()
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(exhausted), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();

        Body body = new Body();
        int handle = body.effects.apply(EffectSpec.of(frenzy), 0);
        body.effects.byHandle(handle).events().onStackChanged.add(change -> body.hold(exhausted));
        body.effects.apply(EffectSpec.of(frenzy), 0);
        assertTrue(body.effects.byHandle(handle).isInhibited(), "⭐ exhausted as its stack landed: asleep, once it has");
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "its modifiers out");

        // and a cure in that window cures it
        Body cured = new Body();
        int other = cured.effects.apply(EffectSpec.of(frenzy), 0);
        cured.effects.byHandle(other).events().onStackChanged.add(change -> cured.hold(CURED));
        cured.effects.apply(EffectSpec.of(frenzy), 0);
        assertTrue(cured.effects.list().isEmpty(), "⭐ cured as its stack landed: off, once it has");
        assertEquals(0, cured.tagListenerCount(), "and nothing left listening");
    }

    /**
     * ⭐ <b>What its tags change is announced as it is made</b>, as a tick's changes are by its return — once for each
     * change, and not for a listened tag that moved without changing the answer.
     */
    @Test
    void whatItsTagsChangeIsAnnouncedOnceAndNothingElse() {
        Body body = new Body();
        int[] told = new int[1];
        body.effects.setListener(new ActiveEffects.Listener() {
            @Override
            public void changedByTags() {
                told[0]++;
            }
        });
        EffectDef ward = EffectDef.builder("es:ward")
                .infinite()
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name() + "," + POISONED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(ward), 0);
        assertEquals(0, told[0], "applied awake: nothing changed by its tags");

        body.hold(STUNNED);
        assertEquals(1, told[0], "⭐ asleep: told once");
        body.hold(POISONED);
        assertEquals(1, told[0], "⭐ a listened tag that changed nothing: not told");
        body.drop(STUNNED);
        body.drop(POISONED);
        assertEquals(2, told[0], "awake again: told once more");
        body.hold(CURED);
        assertTrue(body.effects.list().isEmpty());
        assertEquals(3, told[0], "⭐ cured: told");
    }

    /**
     * ⚠️ <b>An effect whose waking moves a tag its own requirement reads does not wake and sleep without end</b>: an aura
     * that grants what it may not be held with goes to sleep once, as it sees its own tag, and stays — where Unreal
     * recurses until the stack gives out.
     */
    @Test
    void anEffectThatTripsItsOwnRequirementSettlesRatherThanRecursing() {
        Body body = new Body();
        EffectDef selfDefeating = EffectDef.builder("es:self_defeating")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(POISONED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(selfDefeating), 0);
        assertTrue(body.effects.list().getFirst().isInhibited(), "asleep once it saw its own tag");
        assertFalse(body.tags.hasTag(POISONED), "and so granting nothing");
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
            EffectDef poison = EffectDef.builder("es:poison")
                    .infinite()
                    .every(1f, false)
                    .periodInhibitionPolicy(policy)
                    .component(new EffectComponents.TargetTagRequirements(
                            new GameplayTagRequirements(),
                            new GameplayTagRequirements(
                                    GameplayTagContainer.EMPTY,
                                    GameplayTagContainer.parse(CURED.name()),
                                    GameplayTagQuery.EMPTY),
                            GameplayTagQuery.EMPTY))
                    .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                    .build();
            body.effects.apply(EffectSpec.of(poison), 0);
            body.effects.tick(0.5f);
            // ⚠️ arriving awake is a waking too: every effect starts inhibited and is woken
            // (GameplayEffect.cpp:4583-4590)
            float start = policy == PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD ? 19f : 20f;
            assertEquals(start, body.health(), EPS, policy + ": only one kind bites on the tick after it arrives");

            body.hold(CURED);
            body.effects.tick(2f);
            assertEquals(start, body.health(), EPS, policy + ": a dormant poison bites nobody");
            assertEquals(
                    0.5f,
                    body.effects.list().getFirst().untilNextTick(),
                    EPS,
                    policy + ": ⚠️ but its clock ran through the two ticks it skipped");

            body.drop(CURED);
            body.effects.tick(0.25f);
            float expected = policy == PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD ? start - 1f : start;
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
        EffectDef aura = EffectDef.builder("es:aura")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(aura), 0);
        assertTrue(body.tags.hasTag(POISONED));

        body.hold(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.list().getFirst().isInhibited());
        assertFalse(body.tags.hasTag(POISONED), "⚠️ a dormant aura grants nothing");

        body.drop(STUNNED);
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
        EffectDef same = EffectDef.builder("es:same")
                .lasting(10f)
                .every(EffectMagnitude.ZERO, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        EffectDef other = EffectDef.builder("es:other")
                .lasting(10f)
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
        assertEquals(
                before,
                body.attributes.current(AttributeSets.HEALTH),
                EPS,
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
        EffectDef dot = EffectDef.builder("es:dot")
                .lasting(10f)
                .every(EffectMagnitude.setByCaller(GameplayTag.of("data.tick_rate")), false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        assertTrue(dot.isPeriodic(), "it declared a period, so it is periodic");

        Body body = new Body();
        body.effects.apply(EffectSpec.of(dot), 0); // ⚠️ nobody sets data.tick_rate
        float before = body.attributes.current(AttributeSets.HEALTH);

        body.effects.tick(1f);

        assertEquals(
                before,
                body.attributes.current(AttributeSets.HEALTH),
                EPS,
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
        body.hold(STUNNED); // ⚠️ before the effect, which is the whole difference
        EffectDef aura = EffectDef.builder("es:aura")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();

        int handle = body.effects.apply(EffectSpec.of(aura), 0);
        assertTrue(body.effects.list().getFirst().isInhibited(), "it starts dormant");
        assertFalse(body.tags.hasTag(POISONED), "⚠️ and a dormant aura grants nothing, from the start");

        // waking it must grant exactly one, not a second on top of one that was never removed
        body.drop(STUNNED);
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
        body.hold(STUNNED);
        EffectDef aura = EffectDef.builder("es:aura")
                .infinite()
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(POISONED.name())))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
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
        EffectDef ward = EffectDef.builder("es:ward")
                .infinite()
                .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + FIRE.name() + ")")))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .build();
        body.effects.apply(EffectSpec.of(ward), 0);

        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(FIRE.name())))
                .build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(burn), 0), "warded");

        body.hold(STUNNED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.apply(EffectSpec.of(burn), 0) > 0, "⚠️ the ward is dormant, so it protects nothing");
    }

    /** And the other one: a removal query takes it off for good. */
    @Test
    void aRemovalQueryEndsItForGood() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(1, body.effects.list().size());

        body.hold(CURED);
        body.effects.tick(0.1f);
        assertTrue(body.effects.list().isEmpty(), "cured, not suspended");
    }

    /**
     * ⭐ <b>An effect that would be cured as it lands is refused</b> — Unreal's {@code CanGameplayEffectApply} asks the
     * removal requirement too ({@code TargetTagRequirementsGameplayEffectComponent.cpp:31-34}): not applied, so nothing
     * it does on application happens. Where taking it off is not this copy's to do — a client predicting — it is not
     * asked, as Unreal's is not without authority.
     */
    @Test
    void anEffectTheTargetIsAlreadyCuredOfIsRefused() {
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .build();
        Body body = new Body();
        body.hold(CURED);
        assertTrue(body.effects.apply(EffectSpec.of(poison), 0) < 0, "⭐ refused, not applied and taken off");
        assertTrue(body.effects.list().isEmpty());

        Body predicting = new Body();
        predicting.authority = false;
        predicting.hold(CURED);
        assertTrue(
                EffectComponents.first(poison, EffectComponents.TargetTagRequirements.class)
                        .canApply(predicting, EffectSpec.of(poison)),
                "a copy that may not take it off does not refuse it");
    }

    /**
     * <b>Every tag requirements component on an effect is heard</b>, as each of Unreal's binds its own tags: a second one's
     * tag moving puts the effect to sleep and wakes it, and its removal requirement takes it off. Asleep while either is
     * unmet.
     */
    @Test
    void everyTagRequirementsComponentIsHeard() {
        EffectDef aura = EffectDef.builder("es:aura")
                .infinite()
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(POISONED.name()),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .build();
        Body body = new Body();
        body.effects.apply(EffectSpec.of(aura), 0);
        ActiveEffect effect = body.effects.list().getFirst();
        assertFalse(effect.isInhibited());

        body.hold(POISONED);
        assertTrue(effect.isInhibited(), "⭐ the second one's tag puts it to sleep");
        body.hold(STUNNED);
        body.drop(POISONED);
        assertTrue(effect.isInhibited(), "⭐ still asleep: the first one is unmet now");
        body.drop(STUNNED);
        assertFalse(effect.isInhibited(), "awake once both are met");

        body.hold(CURED);
        assertTrue(body.effects.list().isEmpty(), "⭐ the second one's removal requirement takes it off");
    }

    @Test
    void anApplicationRequirementRefusesTheWholeThing() {
        Body body = new Body();
        EffectDef onlyWhenStunned = EffectDef.builder("es:finisher")
                .lasting(2f)
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse(STUNNED.name()),
                                GameplayTagContainer.EMPTY,
                                GameplayTagQuery.EMPTY),
                        new GameplayTagRequirements(),
                        GameplayTagQuery.EMPTY))
                .build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(onlyWhenStunned), 0));

        body.hold(STUNNED);
        assertTrue(body.effects.apply(EffectSpec.of(onlyWhenStunned), 0) > 0);
    }

    @Test
    void immunityTurnsAwayWhatItNamesAndNothingElse() {
        Body body = new Body();
        EffectDef ward = EffectDef.builder("es:fire_ward")
                .lasting(10f)
                .component(new EffectComponents.Immunity(GameplayTagQuery.parse("any(" + FIRE.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(ward), 0);

        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(FIRE.name())))
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f))
                .build();
        assertEquals(-1, body.effects.apply(EffectSpec.of(burn), 0), "turned away");

        EffectDef chill = EffectDef.builder("es:chill")
                .lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse("damage.cold")))
                .build();
        assertTrue(body.effects.apply(EffectSpec.of(chill), 0) > 0, "and something else is not");
    }

    @Test
    void removeOtherEffectsIsACure() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse(POISONED.name())))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);
        body.effects.apply(EffectSpec.of(poison), 0);
        assertEquals(2, body.effects.list().size());

        EffectDef antidote = EffectDef.builder("es:antidote")
                .component(
                        new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse("any(" + POISONED.name() + ")")))
                .build();
        body.effects.apply(EffectSpec.of(antidote), 0);
        assertTrue(body.effects.list().isEmpty());
    }

    @Test
    void chanceToApplyIsRolledOnce() {
        Body body = new Body();
        EffectDef unlikely = EffectDef.builder("es:crit")
                .lasting(1f)
                .component(new EffectComponents.ChanceToApply(0.25f))
                .build();

        body.nextRandom = 0.9f;
        assertEquals(-1, body.effects.apply(EffectSpec.of(unlikely), 0));
        body.nextRandom = 0.1f;
        assertTrue(body.effects.apply(EffectSpec.of(unlikely), 0) > 0);
    }

    @Test
    void additionalEffectsBringOthersWithThem() {
        Body body = new Body();
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(3f)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .every(1f, true)
                .build();
        body.library.put("es:burn", burn);

        EffectDef fireball = EffectDef.builder("es:fireball")
                .component(new EffectComponents.AdditionalEffects(List.of("es:burn"), List.of()))
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f))
                .build();
        body.effects.apply(EffectSpec.of(fireball), 0);

        assertEquals(14f, body.health(), EPS, "five from the hit and one from the burn's first tick");
        assertEquals(1, body.effects.list().size(), "and the burn is on");
    }

    @Test
    void cancelAbilityTagsFiresOnceOnApplication() {
        Body body = new Body();
        EffectDef stun = EffectDef.builder("es:stun")
                .lasting(2f)
                .component(new EffectComponents.CancelAbilityTags(GameplayTagContainer.parse("ability.channel")))
                .build();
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
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                -1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true),
                                0f,
                                0f)))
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

        EffectDef snapshotted = EffectDef.builder("es:snap")
                .lasting(10f)
                .modifier(EffectModifier.of(
                        AttributeSets.ARMOR,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true),
                                0f,
                                0f)))
                .build();
        victim.effects.apply(new EffectSpec(snapshotted, 1, EffectContext.NONE, attacker.attributes), 0);
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS);

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 9f);
        victim.effects.tick(1f);
        assertEquals(
                2f,
                victim.attributes.current(AttributeSets.ARMOR),
                EPS,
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

        EffectDef live = EffectDef.builder("es:live")
                .lasting(10f)
                .modifier(EffectModifier.of(
                        AttributeSets.ARMOR,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                1f,
                                AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, false),
                                0f,
                                0f)))
                .build();
        assertTrue(live.readsLiveAttributes(), "the effect says it has to be re-read");

        victim.effects.apply(new EffectSpec(live, 1, EffectContext.NONE, attacker.attributes), 0);
        assertEquals(2f, victim.attributes.current(AttributeSets.ARMOR), EPS, "it starts at what the source had");

        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 9f);
        victim.effects.tick(1f);

        assertEquals(
                9f,
                victim.attributes.current(AttributeSets.ARMOR),
                EPS,
                "⚠️ and follows the source, because this capture is NOT a snapshot");

        // ⚠️ Down as well as up, and back to a value it has already had: an implementation that
        // only ever re-added would leave two modifiers from one effect and read 18.
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 2f);
        assertTrue(victim.effects.tick(1f), "the tick that moved it announces itself");
        assertEquals(
                2f,
                victim.attributes.current(AttributeSets.ARMOR),
                EPS,
                "and comes back down without stacking on itself");

        // ⚠️⚠️ And a tick where nothing moved says so. This is not tidiness: `tick`'s return value
        // is what the owner turns into a replication packet (the layer declares dirtiness rather
        // than diffing), so an implementation that reinstalled unconditionally would put a packet
        // on the wire, per live effect, per tick, for a number that had not changed.
        assertFalse(victim.effects.tick(1f), "⚠️ a tick where the source did not move announces nothing");
    }

    @Test
    void setByCallerIsWhatMakesOneDamageEffectServeEveryAttack() {
        Body body = new Body();
        GameplayTag amount = GameplayTag.of("data.amount");
        EffectDef damage = EffectDef.builder("es:damage")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(amount)))
                .build();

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
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(GameplayTag.of("amount"))))
                .build();
        EffectDef byName = EffectDef.builder("es:by_name")
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCallerName("amount")))
                .build();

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
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.custom("es:always_four")))
                .build();
        body.effects.apply(EffectSpec.of(odd), 0);
        assertEquals(16f, body.health(), EPS);
    }

    /** ⚠️ A modifier whose tag filter is not met does not count — and counts again when it is. */
    @Test
    void aTagFilteredModifierOnlyCountsWhileItsTagsAreThere() {
        Body body = new Body();
        EffectDef wardingArmour = EffectDef.builder("es:fire_armour")
                .infinite()
                .modifier(new EffectModifier(
                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(10f),
                        GameplayTagContainer.EMPTY,
                        GameplayTagContainer.parse(FIRE.name())))
                .build();

        body.effects.apply(EffectSpec.of(wardingArmour), 0);
        assertEquals(0f, body.attributes.current(AttributeSets.ARMOR), EPS, "not burning, no help");
    }

    @Test
    void theLevelIsWhatAScalableMagnitudeScalesBy() {
        Body body = new Body();
        var curve = new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                "level", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR, new float[] {1f, 5f}, new float[] {
                    1f, 5f
                });
        EffectDef scaled = EffectDef.builder("es:scaled")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.scalable(-1f, curve)))
                .build();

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
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(2.5f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();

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
