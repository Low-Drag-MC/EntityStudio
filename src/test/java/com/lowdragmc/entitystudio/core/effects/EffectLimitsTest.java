package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Unreal's numbers an effect is held to</b> (doc 33 §38d): the longest it may last ({@code MaxDurationMagnitude}),
 * the chance it lands at the application's level ({@code ChanceToApplyToTarget}, a scalable float), and an
 * attribute-based magnitude's three numbers at the level and its attribute read through a curve
 * ({@code FAttributeBasedFloat}).
 */
class EffectLimitsTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag LENGTH = GameplayTag.of("data.test.limits_length");

    /** One at level one, three at level three, linear between. */
    private static ClipCurve byLevel() {
        return new ClipCurve("level", Interpolation.LINEAR, new float[]{1f, 3f}, new float[]{1f, 3f});
    }

    private static EffectSpec at(EffectDef def, int level) {
        return new EffectSpec(def, level, EffectContext.NONE, null);
    }

    private static float remaining(Body body) {
        return body.effects.timeRemaining(body.effects.list().getFirst());
    }

    // ---- the longest it may last ----

    /**
     * ⭐⭐ <b>An application lasts no longer than its Max Duration</b> — Unreal's clamp as it lands
     * ({@code GameplayEffect.cpp:4450-4472}): ten seconds asked for, six allowed; one asked for shorter, as it is; and
     * none at all is no limit.
     */
    @Test
    void anApplicationLastsNoLongerThanItsMaxDuration() {
        Body body = new Body();
        EffectDef capped = EffectDef.builder("es:capped").lasting(EffectMagnitude.setByCaller(LENGTH)).maxDuration(6f)
                .build();
        body.effects.apply(at(capped, 1).setByCaller(LENGTH, 10f), 0);
        assertEquals(6f, remaining(body), EPS, "⭐ ten asked for, six allowed");
        body.effects.clear();

        body.effects.apply(at(capped, 1).setByCaller(LENGTH, 4f), 0);
        assertEquals(4f, remaining(body), EPS, "shorter, as it is");
        body.effects.clear();

        body.effects.apply(at(EffectDef.builder("es:free").lasting(10f).build(), 1), 0);
        assertEquals(10f, remaining(body), EPS, "no Max Duration, no limit");
    }

    /** ⭐ <b>Any of the four forms, worked out as the duration is</b>: a scalable float at the application's level. */
    @Test
    void itIsWorkedOutAtTheApplicationsLevel() {
        Body body = new Body();
        EffectDef capped = EffectDef.builder("es:capped").lasting(30f)
                .maxDuration(EffectMagnitude.scalable(4f, byLevel())).build();
        body.effects.apply(at(capped, 3), 0);
        assertEquals(12f, remaining(body), EPS, "four times three at level three");
    }

    /**
     * ⭐⭐ <b>A stack that extends it is held to the new application's Max Duration</b> — Unreal adds what is left and
     * what the stack brings, then clamps ({@code :4444-4472}): six left and six more is twelve, held at ten; a later
     * application whose own Max Duration is shorter than what is left takes time off.
     */
    @Test
    void aStackThatExtendsItIsHeldToTheNewApplicationsMaxDuration() {
        Body body = new Body();
        EffectDef capped = EffectDef.builder("es:capped").lasting(6f).maxDuration(EffectMagnitude.setByCaller(LENGTH))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(Stacking.DurationPolicy.EXTEND_DURATION, Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build();
        body.effects.apply(at(capped, 1).setByCaller(LENGTH, 10f), 0);
        body.effects.apply(at(capped, 1).setByCaller(LENGTH, 10f), 0);
        assertEquals(10f, remaining(body), EPS, "⭐ six and six is twelve, held at ten");

        body.effects.tick(2f);
        body.effects.apply(at(capped, 1).setByCaller(LENGTH, 5f), 0);
        assertEquals(5f, remaining(body), EPS, "⭐ eight left, and the new application allows five");
        assertEquals(3, body.effects.list().getFirst().stacks());
    }

    /** ⭐ <b>A stack that starts the clock over, and a clock started over as it runs out, are held to it too.</b> */
    @Test
    void aClockStartedOverIsHeldToItToo() {
        Body body = new Body();
        EffectDef refreshed = EffectDef.builder("es:refreshed").lasting(EffectMagnitude.setByCaller(LENGTH))
                .maxDuration(4f).stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .stackPolicies(Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION, Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .build();
        body.effects.apply(at(refreshed, 1).setByCaller(LENGTH, 9f), 0);
        body.effects.tick(1f);
        body.effects.apply(at(refreshed, 1).setByCaller(LENGTH, 9f), 0);
        assertEquals(4f, remaining(body), EPS, "⭐ started over: four, not nine");

        body.effects.tick(4.05f);
        assertEquals(1, body.effects.list().getFirst().stacks(), "a stack ran out");
        assertTrue(remaining(body) <= 4f + EPS, "⭐ and the clock started over at four, not nine: " + remaining(body));
    }

    // ---- the chance it lands ----

    /**
     * ⭐⭐ <b>The chance at the application's level</b> — Unreal's {@code ChanceToApplyToTarget} is a scalable float
     * ({@code ChanceToApplyGameplayEffectComponent.h:34}, {@code .cpp:26}): a quarter at level one turns a roll of a
     * half away; three quarters at level three lets it through.
     */
    @Test
    void theChanceIsReadAtTheApplicationsLevel() {
        Body body = new Body();
        EffectDef stun = EffectDef.builder("es:stun").lasting(1f)
                .component(new EffectComponents.ChanceToApply(EffectMagnitude.scalable(0.25f, byLevel()))).build();
        body.nextRandom = 0.5f;
        assertEquals(-1, body.effects.apply(at(stun, 1), 0), "a quarter: turned away");
        assertTrue(body.effects.apply(at(stun, 3), 0) > 0, "⭐ three quarters at level three: through");
    }

    /** A roll exactly at the chance lands, as Unreal turns away only a roll above it ({@code .cpp:29}). */
    @Test
    void aRollAtTheChanceLands() {
        Body body = new Body();
        EffectDef even = EffectDef.builder("es:even").lasting(1f)
                .component(new EffectComponents.ChanceToApply(0.5f)).build();
        body.nextRandom = 0.5f;
        assertTrue(body.effects.apply(at(even, 1), 0) > 0);
    }

    // ---- an attribute-based magnitude's numbers ----

    /**
     * ⭐⭐ <b>Its coefficient, pre-add and post-add scale with level</b> — Unreal's three scalable floats
     * ({@code GameplayEffect.h:152-162}, {@code GameplayEffect.cpp:1092}): at level three a coefficient of 2 × 3, a
     * pre-add of 1 × 3 and a post-add of 0.5 × 3, off four attack power, make 6 × (3 + 4) + 1.5.
     */
    @Test
    void itsThreeNumbersScaleWithLevel() {
        Body attacker = new Body();
        attacker.attributes.setBase(AttributeSets.ATTACK_POWER, 4f);
        EffectMagnitude scaled = EffectMagnitude.fromAttribute(2f,
                        AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true), 1f, 0.5f)
                .withLevelCurves(byLevel(), byLevel(), byLevel());
        assertEquals(2f * (1f + 4f) + 0.5f, scaled.compute(1, attacker.attributes, null, null), EPS,
                "level one: as written");
        assertEquals(6f * (3f + 4f) + 1.5f, scaled.compute(3, attacker.attributes, null, null), EPS,
                "⭐⭐ level three: all three scaled");
        EffectMagnitude coefficientOnly = EffectMagnitude.fromAttribute(2f,
                        AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true), 1f, 0.5f)
                .withLevelCurves(byLevel(), null, null);
        assertEquals(6f * (1f + 4f) + 0.5f, coefficientOnly.compute(3, attacker.attributes, null, null), EPS,
                "⭐ one with no curve does not scale");
    }

    // ---- an attribute through a curve ----

    /**
     * ⭐⭐ <b>An attribute read through a curve</b> — Unreal's {@code AttributeCurve} ({@code GameplayEffect.cpp:1083-1091}):
     * the captured value is looked up and what the curve gives is used, before the pre-add and the coefficient. Armour
     * 40 reads as 0.6, halfway from 0.4 at 20 to 0.8 at 60; plus 0.1, times ten, is seven.
     */
    @Test
    void anAttributeIsReadThroughItsCurve() {
        Body attacker = new Body();
        attacker.attributes.setBase(AttributeSets.ARMOR, 40f);
        Body victim = new Body();
        ClipCurve diminishing = new ClipCurve("armour", Interpolation.LINEAR, new float[]{0f, 20f, 60f},
                new float[]{0f, 0.4f, 0.8f});
        EffectDef reading = EffectDef.builder("es:reading").lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ATTACK_POWER, ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(10f,
                                        AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.SOURCE, true),
                                        0.1f, 0f)
                                .withAttributeCurve(diminishing)))
                .build();
        victim.effects.apply(new EffectSpec(reading, 1, EffectContext.NONE, attacker.attributes), 0);
        float base = new Body().attributes.current(AttributeSets.ATTACK_POWER);
        assertEquals(base + 10f * (0.1f + 0.6f), victim.attributes.current(AttributeSets.ATTACK_POWER), EPS,
                "⭐⭐ forty armour reads as 0.6");
    }
}
