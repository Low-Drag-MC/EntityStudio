package com.lowdragmc.entitystudio.core.attributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link Aggregator}: the one formula every buff, debuff, cost and armour value in the game is
 * eventually a term in — Unreal's {@code FAggregatorModChannel::EvaluateWithBase}.
 *
 * <p>Every expected number here is worked out from the formula by hand rather than read back from
 * the class, because a test that agrees with whatever the code does could not have caught the
 * thing this file exists to catch: an arithmetic that is <i>plausible</i> and not Unreal's.
 */
class AggregatorTest {

    private static final float EPS = 1e-5f;

    @Test
    void anAttributeWithNoModifiersIsItsBase() {
        assertEquals(20f, new Aggregator().evaluate(20f), EPS);
    }

    @Test
    void plainAddsSum() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.ADD_BASE, 5f);
        a.add(2, ModOp.ADD_BASE, -2f);
        assertEquals(23f, a.evaluate(20f), EPS);
    }

    /**
     * ⚠️⚠️⚠️ <b>The rule everybody gets wrong</b>, and the reason there are two multiply ops at all.
     * Unreal's own README puts it as "10% + 30% is 40%, not 43%".
     */
    @Test
    void twoFiftyPercentBuffsAreDoubleAndNotTwoAndAQuarter() {
        Aggregator additive = new Aggregator();
        additive.add(1, ModOp.MULTIPLY_ADDITIVE, 1.5f);
        additive.add(2, ModOp.MULTIPLY_ADDITIVE, 1.5f);
        assertEquals(
                200f, additive.evaluate(100f), EPS, "the additive multiply adds the fractions first: 1 + 0.5 + 0.5");

        // …and the op that exists precisely so an author can ask for the other answer
        Aggregator compound = new Aggregator();
        compound.add(1, ModOp.MULTIPLY_COMPOUND, 1.5f);
        compound.add(2, ModOp.MULTIPLY_COMPOUND, 1.5f);
        assertEquals(225f, compound.evaluate(100f), EPS, "the compound multiply composes: 1.5 × 1.5");
    }

    /**
     * ⚠️ The gate on the pair above: if the two ops were implemented the same way, one of the two
     * assertions there would still pass. This says they are different <i>on the same pile</i>.
     */
    @Test
    void theTwoMultipliesAreNotTheSameOperation() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.MULTIPLY_ADDITIVE, 2f);
        a.add(2, ModOp.MULTIPLY_COMPOUND, 2f);
        // (100 × (1 + 1)) × 2 = 400
        assertEquals(400f, a.evaluate(100f), EPS);
    }

    @Test
    void divisionSumsTheSameWayTheAdditiveMultiplyDoes() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.DIVIDE_ADDITIVE, 1.5f);
        a.add(2, ModOp.DIVIDE_ADDITIVE, 1.5f);
        assertEquals(50f, a.evaluate(100f), EPS, "divided by 1 + 0.5 + 0.5");
    }

    /**
     * ⚠️ A divisor of zero is a warning and a 1, not an infinity. Unreal does the same
     * ({@code GameplayEffectAggregator.cpp:92-96}) — an author's mistake should show up as "this
     * modifier did nothing", not as a character whose health is {@code NaN} three frames later.
     */
    @Test
    void aDivisorThatLandsOnZeroIsIgnoredRatherThanProducingInfinity() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.DIVIDE_ADDITIVE, 0f);
        float value = a.evaluate(100f);
        assertTrue(Float.isFinite(value), "a zero divisor must not reach the division");
        assertEquals(100f, value, EPS);
    }

    @Test
    void anOverrideWinsOutrightAndTheFirstOneWins() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.ADD_BASE, 1000f);
        a.add(2, ModOp.OVERRIDE, 7f);
        a.add(3, ModOp.OVERRIDE, 9f);
        a.add(4, ModOp.MULTIPLY_COMPOUND, 100f);
        assertEquals(
                7f,
                a.evaluate(100f),
                EPS,
                "the first qualifying override short-circuits, so the order they were added in is part of the answer");
    }

    /**
     * {@link ModOp#ADD_FINAL} is the flat bonus no percentage can scale — it lands outside every
     * multiply. A +10 that came out as +20 under a ×2 buff would be a different game rule.
     */
    @Test
    void theFinalAddIsOutsideTheMultiplies() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.MULTIPLY_ADDITIVE, 2f);
        a.add(2, ModOp.ADD_FINAL, 10f);
        assertEquals(210f, a.evaluate(100f), EPS, "(100 × 2) + 10, not (100 + 10) × 2");
    }

    /** Every op at once, in the order the formula composes them. */
    @Test
    void theWholeFormulaInOnePile() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.ADD_BASE, 10f); // 100 + 10          = 110
        a.add(2, ModOp.MULTIPLY_ADDITIVE, 2f); // × (1 + 1)         = 220
        a.add(3, ModOp.DIVIDE_ADDITIVE, 3f); // ÷ (1 + 2)         = 73.3333
        a.add(4, ModOp.MULTIPLY_COMPOUND, 1.5f); // × 1.5             = 110
        a.add(5, ModOp.ADD_FINAL, 5f); // + 5               = 115
        assertEquals(115f, a.evaluate(100f), 1e-3f);
    }

    /**
     * ⚠️ Removal is by <b>source</b>, not by value: two effects can put an identical-looking
     * modifier on the same attribute, and one of them ending must not take the other's away. This is
     * the whole reason a buff is a modifier rather than a write — and the commonest bug in an ad-hoc
     * stats system, where removing a buff restores a value that something else has since changed.
     */
    @Test
    void oneEffectEndingTakesOnlyItsOwnModifiers() {
        Aggregator a = new Aggregator();
        a.add(1, ModOp.ADD_BASE, 5f);
        a.add(2, ModOp.ADD_BASE, 5f);
        assertEquals(110f, a.evaluate(100f), EPS);

        assertTrue(a.removeAll(1));
        assertEquals(105f, a.evaluate(100f), EPS, "the other effect's identical modifier is still there");
        assertFalse(a.removeAll(1), "and removing it twice changes nothing");

        assertTrue(a.removeAll(2));
        assertEquals(100f, a.evaluate(100f), EPS, "with nothing left, the attribute is its base again");
    }

    /**
     * The bias table, asserted directly because it is a table of constants copied from Unreal
     * ({@code GameplayEffectTypes.cpp:123}, {@code {0, 1, 1, 0, 0, 0}}) and a copied table is
     * exactly the kind of thing that is wrong in one cell.
     *
     * <p>⚠️ {@link ModOp#MULTIPLY_COMPOUND} is the surprising cell: a multiply whose bias is 0. It
     * never goes through the biased sum, and stack count arithmetic reads this for every op but
     * {@link ModOp#OVERRIDE}.
     */
    @Test
    void theBiasTableIsUnrealsAndTheCompoundMultiplyIsTheOddOneOut() {
        assertEquals(0f, ModOp.ADD_BASE.bias(), EPS);
        assertEquals(1f, ModOp.MULTIPLY_ADDITIVE.bias(), EPS);
        assertEquals(1f, ModOp.DIVIDE_ADDITIVE.bias(), EPS);
        assertEquals(0f, ModOp.OVERRIDE.bias(), EPS);
        assertEquals(0f, ModOp.MULTIPLY_COMPOUND.bias(), EPS);
        assertEquals(0f, ModOp.ADD_FINAL.bias(), EPS);
    }

    /**
     * ⚠️ Ops persist by name. A file written by a build that had an op this one does not must keep
     * the rest of its modifier rather than failing to load, and the least surprising thing for an
     * unreadable op to become is the plain add.
     */
    @Test
    void anOpNameThisBuildDoesNotKnowReadsAsThePlainAdd() {
        assertEquals(ModOp.MULTIPLY_COMPOUND, ModOp.byName("MULTIPLY_COMPOUND"));
        assertEquals(ModOp.MULTIPLY_COMPOUND, ModOp.byName("multiply_compound"));
        assertEquals(ModOp.ADD_BASE, ModOp.byName("SOME_FUTURE_OP"));
        assertEquals(ModOp.ADD_BASE, ModOp.byName(null));
    }
}
