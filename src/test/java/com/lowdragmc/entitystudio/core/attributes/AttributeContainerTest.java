package com.lowdragmc.entitystudio.core.attributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.runtime.asset.AttributeSetCodec;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link AttributeContainer}: the two values, the clamps, and what a listener is told. */
class AttributeContainerTest {

    private static final float EPS = 1e-5f;

    private static AttributeContainer vitals() {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSets.get(AttributeSets.VITALS));
        container.grant(AttributeSets.get(AttributeSets.COMBAT));
        AttributeSets.installCeilings(container, true);
        return container;
    }

    @Test
    void aGrantedSetStartsAtItsDeclaredBases() {
        AttributeContainer container = vitals();
        assertTrue(container.has(AttributeSets.HEALTH));
        assertEquals(20f, container.base(AttributeSets.HEALTH), EPS);
        assertEquals(20f, container.current(AttributeSets.HEALTH), EPS);
        assertEquals(1f, container.current(AttributeSets.ATTACK_POWER), EPS);
        assertEquals(
                0f,
                container.current("es:no_such_attribute"),
                EPS,
                "an attribute this owner has not got reads 0 rather than throwing");
    }

    /**
     * The whole reason for the two values. A buff is a modifier; removing it recomputes rather than restoring a
     * remembered number — which by then would be wrong, because the base moved while the buff was on.
     */
    @Test
    void aBuffDoesNotTouchTheBaseAndRemovingItDoesNotUndoDamageTakenMeanwhile() {
        AttributeContainer container = vitals();
        container.addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);
        assertEquals(30f, container.current(AttributeSets.MAX_HEALTH), EPS);
        assertEquals(20f, container.base(AttributeSets.MAX_HEALTH), EPS, "the base never moved");

        container.setBase(AttributeSets.HEALTH, 28f); // healed into the buffed range
        container.removeSource(7);
        assertEquals(20f, container.current(AttributeSets.MAX_HEALTH), EPS);
        assertEquals(
                20f,
                container.current(AttributeSets.HEALTH),
                EPS,
                "health follows the ceiling down when the buff expires");
    }

    @Test
    void theConstantFloorHoldsWhateverTheHookDoes() {
        AttributeContainer container = vitals();
        container.addToBase(AttributeSets.HEALTH, -1000f);
        assertEquals(0f, container.base(AttributeSets.HEALTH), EPS);
        assertEquals(0f, container.current(AttributeSets.HEALTH), EPS);
    }

    /** An authored floor above the ceiling is granted rather than thrown on, and the floor wins. */
    @Test
    void aFloorAboveTheCeilingIsGrantedAndTheFloorWins() {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSetDef.of("estest:upside_down", AttributeDef.of("estest:upside", 5f, 10f, 2f)));
        assertEquals(10f, container.base("estest:upside"), EPS);
        container.addToBase("estest:upside", -100f);
        assertEquals(10f, container.current("estest:upside"), EPS);
    }

    /**
     * And on an attribute with no hook at all — which is most of them.
     *
     * <p>Health is clamped more than once (the constant bound, then the bound that is another attribute, then the
     * constant bound again on the way out), so removing the first of those three leaves health looking perfectly well
     * behaved. On an attribute without a hook — attack power, armour, move speed — the single clamp is the only one,
     * so it has to be asserted there.
     */
    @Test
    void theConstantFloorAlsoHoldsOnAnAttributeThatHasNoHook() {
        AttributeContainer container = vitals();
        assertEquals(0f, container.def(AttributeSets.ATTACK_POWER).min(), EPS, "it has a floor");

        container.addToBase(AttributeSets.ATTACK_POWER, -1000f);
        assertEquals(0f, container.base(AttributeSets.ATTACK_POWER), EPS, "which the base respects");

        // …and through a modifier, which is the other way in
        container.addModifier(1, AttributeSets.ARMOR, ModOp.ADD_BASE, -50f);
        assertEquals(
                0f, container.current(AttributeSets.ARMOR), EPS, "a debuff cannot drive armour below its floor either");
    }

    @Test
    void healthCannotBeSetAboveMaxHealth() {
        AttributeContainer container = vitals();
        container.setBase(AttributeSets.HEALTH, 999f);
        assertEquals(20f, container.current(AttributeSets.HEALTH), EPS);
    }

    /**
     * The half that is easy to leave out: a clamp only runs when the clamped attribute changes, so max health moving
     * has to be a reason to recompute health. Without it a character keeps the health an expired buff let it reach
     * until something else happens to touch it.
     */
    @Test
    void raisingAndLoweringMaxHealthDragsHealthWithIt() {
        AttributeContainer container = vitals();
        container.addModifier(1, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 20f);
        container.setBase(AttributeSets.HEALTH, 40f);
        assertEquals(40f, container.current(AttributeSets.HEALTH), EPS);

        container.removeSource(1);
        assertEquals(
                20f, container.current(AttributeSets.HEALTH), EPS, "the ceiling came down and took health with it");
    }

    /** A listener hears about the value gameplay reads, and only when it actually moved. */
    @Test
    void aListenerHearsTheCurrentValueAndOnlyOnAChange() {
        AttributeContainer container = vitals();
        List<String> heard = new ArrayList<>();
        container.addListener((owner, def, before, after) -> heard.add(def.id() + " " + before + "->" + after));

        container.setBase(AttributeSets.HEALTH, 15f);
        container.setBase(AttributeSets.HEALTH, 15f); // same value again
        assertEquals(List.of("es:health 20.0->15.0"), heard, "setting an attribute to what it already is tells nobody");
    }

    /** "Health reached zero" is the author's business, and this is where it can live. */
    @Test
    void aListenerIsHowDeathIsNoticed() {
        AttributeContainer container = vitals();
        boolean[] died = {false};
        container.addListener((owner, def, before, after) -> {
            if (def.id().equals(AttributeSets.HEALTH) && after <= 0f && before > 0f) {
                died[0] = true;
            }
        });
        container.addToBase(AttributeSets.HEALTH, -5f);
        assertFalse(died[0]);
        container.addToBase(AttributeSets.HEALTH, -15f);
        assertTrue(died[0]);
    }

    /**
     * Granting a set something already has must not reset it. Two sets sharing an id is the normal case, and a grant
     * that quietly restored a boss to full health because a second set mentioned health is a bug that only shows up in
     * a boss fight.
     */
    @Test
    void grantingASetAgainDoesNotHealWhatItAlreadyHas() {
        AttributeContainer container = vitals();
        container.setBase(AttributeSets.HEALTH, 3f);
        assertEquals(0, container.grant(AttributeSets.get(AttributeSets.VITALS)), "nothing new was added");
        assertEquals(3f, container.current(AttributeSets.HEALTH), EPS);
    }

    /** A client's copy, not sent the effect list (another client's under Mixed, anyone's under Minimal). */
    private static AttributeContainer copy() {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSets.get(AttributeSets.VITALS));
        AttributeSets.installCeilings(container, false);
        container.setSentEveryModifier(false);
        return container;
    }

    /**
     * A copy not sent the effect list, holding no modifier on an attribute, shows the current it is sent: the
     * server's buff it was not sent the effect of still counts.
     */
    @Test
    void aCopyThatKnowsNoModifierShowsTheCurrentItIsSent() {
        AttributeContainer copy = copy();
        copy.setFromReplication(AttributeSets.HEALTH, 25f, 25f);
        assertEquals(20f, copy.current(AttributeSets.HEALTH), EPS, "under the max health it has so far");
        copy.setFromReplication(AttributeSets.MAX_HEALTH, 20f, 25f);
        assertEquals(20f, copy.base(AttributeSets.MAX_HEALTH), EPS);
        assertEquals(25f, copy.current(AttributeSets.MAX_HEALTH), EPS, "the server's current, buff and all");
        assertEquals(25f, copy.current(AttributeSets.HEALTH), EPS, "and health rises with it");
    }

    /**
     * One that knows a modifier evaluates it over the base instead, so a predicted buff is not counted twice; with it
     * gone, it is back to what it was sent.
     */
    @Test
    void aCopyThatKnowsAModifierEvaluatesItOverTheBase() {
        AttributeContainer copy = copy();
        copy.addModifier(1, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f);
        copy.setFromReplication(AttributeSets.MAX_HEALTH, 20f, 25f);
        assertEquals(25f, copy.current(AttributeSets.MAX_HEALTH), EPS, "not 30");
        copy.addModifier(2, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 3f);
        assertEquals(28f, copy.current(AttributeSets.MAX_HEALTH), EPS);
        copy.removeSource(1);
        copy.removeSource(2);
        assertEquals(25f, copy.current(AttributeSets.MAX_HEALTH), EPS, "back to the server's");
    }

    /** A base the copy moves itself is newer than the current it was sent. */
    @Test
    void aBaseTheCopyMovesItselfPassesTheCurrentItWasSent() {
        AttributeContainer copy = copy();
        copy.setFromReplication(AttributeSets.MAX_HEALTH, 20f, 25f);
        copy.setBase(AttributeSets.MAX_HEALTH, 30f);
        assertEquals(30f, copy.current(AttributeSets.MAX_HEALTH), EPS);
        copy.setFromReplication(AttributeSets.MAX_HEALTH, 20f, 25f);
        assertEquals(25f, copy.current(AttributeSets.MAX_HEALTH), EPS, "until the server says otherwise");
    }

    /**
     * A copy sent the effect list works every attribute out itself, so a modifier it took out on its own (an effect
     * it inhibited) stays out; it shows the current it is sent once it stops being sent the list.
     */
    @Test
    void aCopySentEveryModifierWorksItOutItself() {
        AttributeContainer copy = copy();
        copy.setSentEveryModifier(true);
        copy.addModifier(1, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f);
        copy.setFromReplication(AttributeSets.MAX_HEALTH, 20f, 25f);
        copy.removeSource(1);
        assertEquals(20f, copy.current(AttributeSets.MAX_HEALTH), EPS, "not the server's 25");
        copy.setSentEveryModifier(false);
        assertEquals(25f, copy.current(AttributeSets.MAX_HEALTH), EPS);
    }

    /** Meta attributes are never replicated, whatever a set says. */
    @Test
    void aMetaAttributeIsNeverReplicated() {
        AttributeDef damage = AttributeSets.findAttribute(AttributeSets.DAMAGE);
        assertTrue(damage != null && damage.meta());
        assertFalse(damage.replicate());
        assertFalse(
                new AttributeDef("es:x", 0f, 0f, 1f, true, true).replicate(),
                "asking for a replicated meta attribute gets a non-replicated one");
    }

    /** Owner Only survives the asset and the editor's row, and narrows Replicate: without it, nobody is sent it. */
    @Test
    void ownerOnlyIsKeptAndOnlyNarrowsReplicate() {
        AttributeDef mana = AttributeDef.of("estest:owner_mana", 50f, 0f, 100f).withOwnerOnly(true);
        AttributeDef armor = AttributeDef.of("estest:owner_armor", 1f, 0f, 10f);
        AttributeSetDef read = AttributeSetCodec.read(
                "estest:owner_set", AttributeSetCodec.write(AttributeSetDef.of("estest:owner_set", mana, armor)));
        assertTrue(read.find("estest:owner_mana").ownerOnly(), "the asset keeps it");
        assertFalse(read.find("estest:owner_armor").ownerOnly(), "and does not give it to the one without");
        assertTrue(new AttributeSetDocument.Row(mana).toDef().ownerOnly(), "so does the editor's row");
        assertFalse(
                new AttributeDef("estest:x", 0f, 0f, 1f, false, false)
                        .withOwnerOnly(true)
                        .ownerOnly(),
                "not replicated is sent to nobody, the owner included");
        assertFalse(AttributeDef.meta("estest:owner_damage").withOwnerOnly(true).ownerOnly());
    }
}
