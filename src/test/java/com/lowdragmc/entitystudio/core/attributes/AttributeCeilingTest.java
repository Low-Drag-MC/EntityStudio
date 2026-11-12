package com.lowdragmc.entitystudio.core.attributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.runtime.asset.AttributeSetCodec;
import org.junit.jupiter.api.Test;

/**
 * <b>A ceiling that is another attribute, and a base by level</b> (doc 33 §38c) — what an Unreal project hand-writes in
 * its own set, said by an asset; and the base Unreal's attribute initter reads off a table by level, as a scalable
 * float. Through the container, the asset codec and the editor's row.
 */
class AttributeCeilingTest {

    private static final float EPS = 1e-4f;
    private static final String MANA = "estest:ceiling_mana";
    private static final String MAX_MANA = "estest:ceiling_max_mana";

    /** One at level 1, three at level 3, linear between. */
    private static ClipCurve byLevel() {
        return new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 3f}, new float[] {1f, 3f});
    }

    private static AttributeContainer arcana(float mana, float maxMana) {
        return arcana(mana, maxMana, true);
    }

    /** @param authority whether the bases are its own, or a client's copy's that it is sent */
    private static AttributeContainer arcana(float mana, float maxMana, boolean authority) {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSetDef.of(
                "estest:ceiling_arcana",
                AttributeDef.atLeast(MANA, mana, 0f).withMaxAttribute(MAX_MANA),
                AttributeDef.atLeast(MAX_MANA, maxMana, 0f)));
        AttributeSets.installCeilings(container, authority);
        return container;
    }

    /**
     * ⭐⭐ <b>An attribute stays under the attribute that is its ceiling</b>: what it starts at is brought under at once; a
     * ceiling that comes down pulls it down with it; one that goes up lets it rise but does not raise it.
     */
    @Test
    void anAttributeStaysUnderTheAttributeThatIsItsCeiling() {
        AttributeContainer container = arcana(100f, 50f);
        assertEquals(50f, container.base(MANA), EPS, "⭐ started above its ceiling: brought under at once");
        assertEquals(50f, container.current(MANA), EPS);

        container.setBase(MAX_MANA, 30f);
        assertEquals(30f, container.current(MANA), EPS, "⭐ the ceiling came down: so did it");
        container.setBase(MAX_MANA, 80f);
        assertEquals(30f, container.current(MANA), EPS, "the ceiling went up: it did not");
        container.setBase(MANA, 70f);
        assertEquals(70f, container.current(MANA), EPS, "and may now rise to it");
        container.setBase(MANA, 90f);
        assertEquals(80f, container.current(MANA), EPS, "⭐ but not past it");
    }

    /**
     * ⭐ <b>A ceiling lowered for a while costs the authority what was above it</b>: a modifier — a debuff — takes the
     * ceiling down, the value comes down base and all, and the ceiling coming back does not give it back.
     */
    @Test
    void aCeilingLoweredForAWhileCostsTheAuthorityWhatWasAboveIt() {
        AttributeContainer container = arcana(50f, 50f);
        container.addModifier(1, MAX_MANA, ModOp.ADD_BASE, -20f);
        assertEquals(30f, container.base(MANA), EPS, "⭐ base and all");
        container.removeSource(1);
        assertEquals(50f, container.current(MAX_MANA), EPS);
        assertEquals(30f, container.current(MANA), EPS, "⭐ not given back");
    }

    /**
     * ⭐⭐ <b>A client's copy takes the bases it is sent as they are</b> — Unreal's
     * {@code SetBaseAttributeValueFromReplication}: mana read before the max mana that rose with it is not held under
     * the old max mana. Its current is bounded as ever, by what it has at the time.
     */
    @Test
    void aCopyTakesTheBasesItIsSentAsTheyAre() {
        AttributeContainer copy = arcana(40f, 40f, false);
        copy.setBaseFromReplication(MANA, 80f);
        assertEquals(80f, copy.base(MANA), EPS, "⭐ the server's base");
        assertEquals(40f, copy.current(MANA), EPS, "its current under the max mana it has so far");
        copy.setBaseFromReplication(MAX_MANA, 80f);
        assertEquals(80f, copy.current(MANA), EPS, "⭐⭐ and up to the server's once max mana is read");
    }

    /**
     * ⭐⭐ <b>A client's copy never takes its own base down</b> under a ceiling it lowered itself — a prediction the
     * server may never agree to, after which nothing would be sent to put the base back. Only its current comes down.
     */
    @Test
    void aCopyNeverTakesItsOwnBaseDown() {
        AttributeContainer copy = arcana(50f, 50f, false);
        copy.addModifier(1, MAX_MANA, ModOp.ADD_BASE, -20f);
        assertEquals(30f, copy.current(MANA), EPS, "its current under the lowered ceiling");
        assertEquals(50f, copy.base(MANA), EPS, "⭐ its base as it was");
        copy.removeSource(1);
        assertEquals(50f, copy.current(MANA), EPS, "⭐ and all of it back");

        AttributeContainer above = arcana(100f, 50f, false);
        assertEquals(100f, above.base(MANA), EPS, "⭐ not even as it is set up");
        assertEquals(50f, above.current(MANA), EPS, "its current under the ceiling at once");
    }

    /** A ceiling the body has not got bounds nothing beyond the attribute's own bounds; its own self is no ceiling. */
    @Test
    void aMissingCeilingOrItselfBoundsNothing() {
        AttributeContainer container = new AttributeContainer();
        container.grant(AttributeSetDef.of(
                "estest:ceiling_lonely", AttributeDef.of(MANA, 100f, 0f, 120f).withMaxAttribute(MAX_MANA)));
        AttributeSets.installCeilings(container, true);
        container.setBase(MANA, 200f);
        assertEquals(120f, container.current(MANA), EPS, "only its own constant ceiling");
        assertFalse(
                AttributeDef.atLeast(MANA, 1f, 0f).withMaxAttribute(MANA).hasMaxAttribute(), "its own ceiling is none");
        assertEquals(
                MAX_MANA,
                AttributeDef.atLeast(MANA, 1f, 0f)
                        .withMaxAttribute("ESTEST:Ceiling_Max_Mana")
                        .maxAttribute(),
                "folded to lower case, as every attribute id is");
    }

    /** The vitals still say theirs: health under max health, stamina under max stamina. */
    @Test
    void theVitalsSayTheirsTheSameWay() {
        AttributeDef health = AttributeSets.get(AttributeSets.VITALS).find(AttributeSets.HEALTH);
        AttributeDef stamina = AttributeSets.get(AttributeSets.VITALS).find(AttributeSets.STAMINA);
        assertNotNull(health);
        assertNotNull(stamina);
        assertEquals(AttributeSets.MAX_HEALTH, health.maxAttribute());
        assertEquals(AttributeSets.MAX_STAMINA, stamina.maxAttribute());
    }

    /** ⭐ <b>The base by level</b> is the base times the curve there — Unreal's scalable float; with no curve, the base. */
    @Test
    void theBaseByLevelIsTheBaseTimesItsCurve() {
        AttributeDef plain = AttributeDef.atLeast(MANA, 20f, 0f);
        AttributeDef leveled = plain.withBaseCurve(byLevel(), false);
        assertEquals(20f, plain.baseAt(3), EPS);
        assertEquals(20f, leveled.baseAt(1), EPS);
        assertEquals(40f, leveled.baseAt(2), EPS);
        assertEquals(60f, leveled.baseAt(3), EPS);
        assertEquals(20f, leveled.baseAt(0), EPS, "below one is one");
    }

    /**
     * ⭐ <b>The asset keeps all of it</b> — the ceiling, the level curve and whether only the first initialisation sets
     * it; and an attribute that has none of them writes none.
     */
    @Test
    void theAssetKeepsTheCeilingTheCurveAndInitialOnly() {
        AttributeSetDef written = AttributeSetDef.of(
                "estest:ceiling_saved",
                AttributeDef.atLeast(MANA, 20f, 0f).withMaxAttribute(MAX_MANA).withBaseCurve(byLevel(), true),
                AttributeDef.atLeast(MAX_MANA, 50f, 0f));

        var tag = AttributeSetCodec.write(written);
        AttributeSetDef read = AttributeSetCodec.read("estest:ceiling_saved", tag);

        AttributeDef mana = read.find(MANA);
        assertNotNull(mana);
        assertEquals(MAX_MANA, mana.maxAttribute());
        assertTrue(mana.initialOnly());
        assertNotNull(mana.baseCurve());
        assertEquals(60f, mana.baseAt(3), EPS, "its curve came back");
        AttributeDef maxMana = read.find(MAX_MANA);
        assertNotNull(maxMana);
        assertTrue(!maxMana.hasMaxAttribute() && maxMana.baseCurve() == null && !maxMana.initialOnly());
        var plain = tag.getList("attributes", 10).getCompound(1);
        assertFalse(
                plain.contains("maxAttribute") || plain.contains("baseCurve") || plain.contains("initialOnly"),
                "an attribute with none of them writes none");
    }

    /** ⭐ <b>The editor's row keeps all of it</b>, its curve as the effect editor's scalable float keeps one. */
    @Test
    void theEditorsRowKeepsAllOfIt() {
        AttributeDef mana =
                AttributeDef.atLeast(MANA, 20f, 0f).withMaxAttribute(MAX_MANA).withBaseCurve(byLevel(), true);
        AttributeDef back = new AttributeSetDocument.Row(mana).toDef();
        assertEquals(MAX_MANA, back.maxAttribute());
        assertTrue(back.initialOnly());
        assertEquals(20f, back.base(), EPS);
        assertEquals(60f, back.baseAt(3), EPS);
        AttributeDef plain = new AttributeSetDocument.Row(AttributeDef.atLeast(MAX_MANA, 50f, 0f)).toDef();
        assertNull(plain.baseCurve(), "no curve stays no curve");
        assertFalse(plain.hasMaxAttribute() || plain.initialOnly());
    }
}
