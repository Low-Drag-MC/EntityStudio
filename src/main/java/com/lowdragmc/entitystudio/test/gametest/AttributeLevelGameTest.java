package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A body's attributes by level, and under ceilings that are attributes</b> (doc 33 §38c) — the bases an ability system
 * starts with at its Attribute Level, Unreal's {@code InitAttributeSetDefaults} for a level gained, a set's Initial Only,
 * and what a client is sent of it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AttributeLevelGameTest {

    private static final float EPS = 1e-3f;
    private static final String MANA = "estest:level_mana";
    private static final String MAX_MANA = "estest:level_max_mana";
    private static final String WISDOM = "estest:level_wisdom";
    private static final String FOCUS_CAP = "estest:level_focus_cap";
    private static final String MAX_FOCUS = "estest:level_max_focus";
    private static final String FOCUS = "estest:level_focus";
    /** A modifier's owner, as an effect would be. */
    private static final int PREDICTED = 9001;

    private AttributeLevelGameTest() {}

    /**
     * Max mana 20 a level, mana under it and starting full — 20 a level, set only as the body starts — and wisdom 5 a
     * level; and focus 15 a level, set at every level, under max focus 20 a level, under a cap 30 a level: three ceilings
     * deep. From level one to level five, linear.
     */
    private static String arcana() {
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 5f}, new float[] {1f, 5f});
        AttributeSets.define(AttributeSetDef.of(
                "estest:level_arcana",
                AttributeDef.atLeast(MAX_MANA, 20f, 0f).withBaseCurve(byLevel, false),
                AttributeDef.atLeast(MANA, 20f, 0f).withMaxAttribute(MAX_MANA).withBaseCurve(byLevel, true),
                AttributeDef.atLeast(WISDOM, 5f, 0f).withBaseCurve(byLevel, false),
                AttributeDef.atLeast(FOCUS, 15f, 0f).withMaxAttribute(MAX_FOCUS).withBaseCurve(byLevel, false),
                AttributeDef.atLeast(MAX_FOCUS, 20f, 0f)
                        .withMaxAttribute(FOCUS_CAP)
                        .withBaseCurve(byLevel, false),
                AttributeDef.atLeast(FOCUS_CAP, 30f, 0f).withBaseCurve(byLevel, false)));
        return "estest:level_arcana";
    }

    private static <T extends AbilitySystemComponent> T at(T system, int level) {
        system.setAttributeSets(List.of(AttributeSets.VITALS, arcana()));
        system.setAttributeLevel(level);
        return loaded(system);
    }

    /** ⭐⭐ <b>A body starts at its Attribute Level</b>: each base times its curve there, the ceiling over all of it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyStartsAtItsAttributeLevel(GameTestHelper helper) {
        AbilitySystemComponent first = at(new AbilitySystemComponent(), 1);
        AbilitySystemComponent third = at(new AbilitySystemComponent(), 3);
        assertEq(helper, "level one: max mana as declared", 20f, first.attribute(MAX_MANA), EPS);
        assertEq(helper, "⭐ level three: max mana 60", 60f, third.attribute(MAX_MANA), EPS);
        assertEq(helper, "⭐ mana full at 60, under its ceiling", 60f, third.attribute(MANA), EPS);
        assertEq(helper, "wisdom 15", 15f, third.attribute(WISDOM), EPS);
        assertEq(helper, "and an attribute with no curve as declared", 20f, third.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A level gained</b> — Unreal's {@code InitAttributeSetDefaults}: a ceiling before what is under it, and its
     * own ceiling before it, so each may rise with the one over it; an Initial Only attribute left as it was — mana spent
     * stays spent — and a ceiling that came down pulls it down, base and all. Its clients are to be sent all of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLevelGained(GameTestHelper helper) {
        AbilitySystemComponent system = at(new AbilitySystemComponent(), 2);
        system.attributes().setBase(MANA, 25f);
        system.clearStateDirty();
        system.initAttributeSetDefaults(4, false);
        assertTrue(helper, "⭐ its clients are to be sent it", system.isStateDirty());
        assertEq(helper, "the level", 4, system.attributeLevel());
        assertEq(helper, "⭐ max mana 80", 80f, system.attribute(MAX_MANA), EPS);
        assertEq(helper, "wisdom 20", 20f, system.attribute(WISDOM), EPS);
        assertEq(
                helper,
                "⭐ mana, Initial Only, as it was — a level gained does not refill it",
                25f,
                system.attribute(MANA),
                EPS);
        // the cap was 60 and max focus 40: either set before the one over it would be held under that one's old value
        assertEq(helper, "the cap 120", 120f, system.attribute(FOCUS_CAP), EPS);
        assertEq(helper, "⭐⭐ max focus 80, over the cap's old 60", 80f, system.attribute(MAX_FOCUS), EPS);
        assertEq(helper, "⭐⭐ focus 60, over max focus's old 40", 60f, system.attribute(FOCUS), EPS);

        system.initAttributeSetDefaults(1, false);
        assertEq(
                helper, "⭐ down to level one: max mana 20, and mana pulled under it", 20f, system.attribute(MANA), EPS);
        assertEq(helper, "base and all", 20f, system.attributes().base(MANA), EPS);
        system.initAttributeSetDefaults(4, false);
        assertEq(
                helper,
                "⭐ back up: the mana the lower ceiling took is not given back",
                20f,
                system.attribute(MANA),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Starting over</b> — Unreal's {@code bInitialInit}: what is set only at first is set again, mana refilled
     * as a body that respawns starts with it full.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void startingOverSetsWhatIsSetOnlyAtFirst(GameTestHelper helper) {
        AbilitySystemComponent system = at(new AbilitySystemComponent(), 3);
        system.attributes().setBase(MANA, 5f);
        system.initAttributeSetDefaults(3, true);
        assertEq(helper, "⭐ mana full again at 60", 60f, system.attribute(MANA), EPS);
        assertEq(helper, "and the rest as at level three", 15f, system.attribute(WISDOM), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A level a curve does not reach sets nothing of it</b> — Unreal's initter has values only for the levels its
     * tables run over, and skips one below them: past the curves' five, each is left as it is; below one, nothing is set
     * at all and the level stays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLevelACurveDoesNotReachSetsNothingOfIt(GameTestHelper helper) {
        AbilitySystemComponent system = at(new AbilitySystemComponent(), 2);
        system.initAttributeSetDefaults(9, false);
        assertEq(helper, "⭐ wisdom as it was at level two", 10f, system.attribute(WISDOM), EPS);
        assertEq(helper, "⭐ max mana too", 40f, system.attribute(MAX_MANA), EPS);
        assertEq(helper, "the level is the one asked for", 9, system.attributeLevel());

        system.initAttributeSetDefaults(0, false);
        assertEq(helper, "⭐ below one: nothing", 10f, system.attribute(WISDOM), EPS);
        assertEq(helper, "and the level as it was", 9, system.attributeLevel());

        AbilitySystemComponent spawned = at(new AbilitySystemComponent(), 7);
        assertEq(
                helper,
                "⭐ a body starting past its curves starts as the set declares",
                5f,
                spawned.attribute(WISDOM),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The server's</b>: a client's copy does not level itself, and takes the bases it is sent as they are — not
     * bounded again by its own ceilings, which are read one by one alongside them (Unreal's
     * {@code SetBaseAttributeValueFromReplication}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServersAndSentToItsClients(GameTestHelper helper) {
        AbilitySystemComponent server = at(new AbilitySystemComponent(), 1);
        Copy client = at(new Copy(true), 1);
        client.initAttributeSetDefaults(5, true);
        assertEq(helper, "a client levels nothing", 20f, client.attribute(MAX_MANA), EPS);
        // the client's own max focus held at nothing by a prediction of its own while the server's numbers arrive: any
        // base it bounded by its own ceilings would be held there, whatever order they are read in
        client.attributes().addModifier(PREDICTED, MAX_FOCUS, ModOp.ADD_BASE, -1000f);
        server.initAttributeSetDefaults(5, false);
        tell(server, client);
        assertEq(helper, "⭐ it is sent the server's", 100f, client.attribute(MAX_MANA), EPS);
        assertEq(helper, "and every one of them", 25f, client.attribute(WISDOM), EPS);
        assertEq(
                helper,
                "⭐⭐ focus's base as the server has it",
                75f,
                client.attributes().base(FOCUS),
                EPS);
        assertEq(helper, "its current under the client's own max focus, as ever", 0f, client.attribute(FOCUS), EPS);
        client.attributes().removeSource(PREDICTED);
        assertEq(helper, "⭐ and the server's once that is gone", 75f, client.attribute(FOCUS), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A client's copy never takes its own base down</b> under a ceiling it lowered itself — a prediction the
     * server may never agree to, after which nothing new would be sent to put it back. Only its current goes down. The
     * server's does take its base down: a ceiling lowered for a while costs it what was above it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientsCopyNeverTakesItsOwnBaseDown(GameTestHelper helper) {
        Copy client = at(new Copy(true), 1);
        client.attributes().addModifier(PREDICTED, MAX_FOCUS, ModOp.ADD_BASE, -10f);
        assertEq(helper, "its current under the lowered max focus", 10f, client.attribute(FOCUS), EPS);
        assertEq(helper, "⭐ its base as it was", 15f, client.attributes().base(FOCUS), EPS);
        client.attributes().removeSource(PREDICTED);
        assertEq(helper, "⭐ and all of it back when the prediction goes", 15f, client.attribute(FOCUS), EPS);

        AbilitySystemComponent server = at(new AbilitySystemComponent(), 1);
        server.attributes().addModifier(PREDICTED, MAX_FOCUS, ModOp.ADD_BASE, -10f);
        server.attributes().removeSource(PREDICTED);
        assertEq(
                helper,
                "⭐ the server's: what was above the lowered ceiling is gone",
                10f,
                server.attribute(FOCUS),
                EPS);
        helper.succeed();
    }
}
