package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import org.junit.jupiter.api.Test;

/** {@link EffectApplication}: the instant path, which is the whole of M1's effect layer. */
class EffectApplicationTest {

    private static final float EPS = 1e-5f;

    private static AttributeContainer owner() {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSets.get(AttributeSets.VITALS));
        container.grant(AttributeSets.get(AttributeSets.COMBAT));
        AttributeSets.installCeilings(container, true);
        return container;
    }

    /** The sixty-minute loop, in one test: three applications of a −1 effect and it is dead. */
    @Test
    void threeApplicationsOfAMinusOneEffectTakeThreeHealth() {
        AttributeContainer target = owner();
        target.setBase(AttributeSets.HEALTH, 3f);
        EffectDef damage =
                EffectDef.instant("es:damage_one", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));

        assertTrue(EffectApplication.apply(target, damage));
        assertEquals(2f, target.current(AttributeSets.HEALTH), EPS);
        EffectApplication.apply(target, damage);
        EffectApplication.apply(target, damage);
        assertEquals(0f, target.current(AttributeSets.HEALTH), EPS);
    }

    /**
     * ⚠️ An instant effect moves the <b>base</b>. If it added a modifier instead, it would be undone
     * the moment anything recomputed — which is the difference between damage and a buff.
     */
    @Test
    void anInstantEffectMovesTheBaseAndLeavesNoModifierBehind() {
        AttributeContainer target = owner();
        EffectApplication.apply(
                target, EffectDef.instant("es:hurt", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f)));
        assertEquals(15f, target.base(AttributeSets.HEALTH), EPS);
        assertEquals(0, target.modifiers(AttributeSets.HEALTH).size());
    }

    /**
     * ⚠️⚠️ The instant arithmetic is <b>not</b> the aggregation formula. A {@code 1.5} multiply here
     * is ×1.5 outright; the same number as a lasting modifier would mean "+50% into a shared pile"
     * and two of them would give ×2.0, not ×2.25.
     */
    @Test
    void theInstantArithmeticIsNotTheAggregationOne() {
        assertEquals(150f, EffectApplication.applyToBase(100f, ModOp.MULTIPLY_ADDITIVE, 1.5f), EPS);
        assertEquals(150f, EffectApplication.applyToBase(100f, ModOp.MULTIPLY_COMPOUND, 1.5f), EPS);
        assertEquals(50f, EffectApplication.applyToBase(100f, ModOp.DIVIDE_ADDITIVE, 2f), EPS);
        assertEquals(110f, EffectApplication.applyToBase(100f, ModOp.ADD_BASE, 10f), EPS);
        assertEquals(110f, EffectApplication.applyToBase(100f, ModOp.ADD_FINAL, 10f), EPS);
        assertEquals(7f, EffectApplication.applyToBase(100f, ModOp.OVERRIDE, 7f), EPS);
    }

    /**
     * ⚠️ And its divide-by-zero rule is the <b>other</b> one: the line does nothing, quietly. The
     * aggregation path substitutes 1 and warns. Both are Unreal's; the asymmetry is real and copied.
     */
    @Test
    void anInstantDivideByZeroDoesNothingRatherThanSubstitutingOne() {
        assertEquals(100f, EffectApplication.applyToBase(100f, ModOp.DIVIDE_ADDITIVE, 0f), EPS);
    }

    @Test
    void aLineNamingAnAttributeTheTargetHasNotIsSkipped() {
        AttributeContainer target = owner();
        assertTrue(EffectApplication.apply(
                target,
                EffectDef.instant(
                        "es:mixed",
                        EffectModifier.of("es:no_such_attribute", ModOp.ADD_BASE, -5f),
                        EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -5f))));
        assertEquals(15f, target.current(AttributeSets.HEALTH), EPS, "the line it could apply still applied");
    }

    /** ⚠️ Refused out loud: a ten-second buff that silently became permanent looks like balance. */
    @Test
    void aLastingEffectIsRefusedRatherThanAppliedAsInstant() {
        AttributeContainer target = owner();
        EffectDef buff = EffectDef.builder("es:buff")
                .lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f))
                .build();
        assertFalse(EffectApplication.apply(target, buff));
        assertEquals(20f, target.current(AttributeSets.MAX_HEALTH), EPS);
    }

    /** Blank rows an editor leaves behind never reach the runtime. */
    @Test
    void anEmptyRowIsDroppedWhenTheEffectIsBuilt() {
        EffectDef def = EffectDef.instant(
                "es:half_filled",
                EffectModifier.of("", ModOp.ADD_BASE, -5f),
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
        assertEquals(1, def.modifiers().size());
    }
}
