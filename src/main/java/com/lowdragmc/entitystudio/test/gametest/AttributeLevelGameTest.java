package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;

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

    private AttributeLevelGameTest() {
    }

    /**
     * Max mana 20 a level, mana under it and starting full — 20 a level, set only as the body starts — and wisdom 5 a
     * level, from level one to level five, linear.
     */
    private static String arcana() {
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[]{1f, 5f}, new float[]{1f, 5f});
        AttributeSets.define(AttributeSetDef.of("estest:level_arcana",
                AttributeDef.atLeast(MAX_MANA, 20f, 0f).withBaseCurve(byLevel, false),
                AttributeDef.atLeast(MANA, 20f, 0f).withMaxAttribute(MAX_MANA).withBaseCurve(byLevel, true),
                AttributeDef.atLeast(WISDOM, 5f, 0f).withBaseCurve(byLevel, false)));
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
     * ⭐⭐ <b>A level gained</b> — Unreal's {@code InitAttributeSetDefaults}: the ceiling first, so what is under it may
     * rise with it; an Initial Only attribute left as it was — mana spent stays spent — and a ceiling that came down pulls
     * it down, base and all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLevelGained(GameTestHelper helper) {
        AbilitySystemComponent system = at(new AbilitySystemComponent(), 2);
        system.attributes().setBase(MANA, 25f);
        system.initAttributeSetDefaults(4);
        assertEq(helper, "the level", 4, system.attributeLevel());
        assertEq(helper, "⭐ max mana 80", 80f, system.attribute(MAX_MANA), EPS);
        assertEq(helper, "wisdom 20", 20f, system.attribute(WISDOM), EPS);
        assertEq(helper, "⭐ mana, Initial Only, as it was — a level gained does not refill it", 25f,
                system.attribute(MANA), EPS);

        system.initAttributeSetDefaults(1);
        assertEq(helper, "⭐ down to level one: max mana 20, and mana pulled under it", 20f, system.attribute(MANA), EPS);
        assertEq(helper, "base and all", 20f, system.attributes().base(MANA), EPS);
        system.initAttributeSetDefaults(4);
        assertEq(helper, "⭐ back up: the mana the lower ceiling took is not given back", 20f, system.attribute(MANA),
                EPS);
        helper.succeed();
    }

    /** ⭐ <b>The server's</b>: a client's copy does not level itself, and is sent the server's numbers. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServersAndSentToItsClients(GameTestHelper helper) {
        AbilitySystemComponent server = at(new AbilitySystemComponent(), 1);
        Copy client = at(new Copy(true), 1);
        client.initAttributeSetDefaults(5);
        assertEq(helper, "a client levels nothing", 20f, client.attribute(MAX_MANA), EPS);
        server.initAttributeSetDefaults(5);
        tell(server, client);
        assertEq(helper, "⭐ it is sent the server's", 100f, client.attribute(MAX_MANA), EPS);
        assertEq(helper, "and every one of them", 25f, client.attribute(WISDOM), EPS);
        helper.succeed();
    }
}
