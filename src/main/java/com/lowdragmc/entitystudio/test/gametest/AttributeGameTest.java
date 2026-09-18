package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The attribute layer on a body that is really in a world</b> — doc 33 §6.1b, M1.
 *
 * <p>A GameTest and not a JUnit test because the thing under test is the component's
 * <b>lifecycle</b>: attributes are granted by {@code onLoaded}, which only happens when a
 * {@link PrefabInstance} takes ownership of a tree, and a body's authority is decided by the level
 * it is in. Neither exists in a plain JVM, and the project's rule is that anything touching that
 * machinery gets a GameTest.
 *
 * <p>The headline is {@link #threePressesKillIt}: the whole sixty-minute loop of Epic's own GAS
 * onboarding, minus the input — health of 3, an effect that takes 1, applied three times.
 */
@GameTestHolder(EntityStudio.MODID)
public class AttributeGameTest {

    private static final float EPS = 1e-4f;

    /** An effect that takes one health, exactly as an author's first {@code es_effect} would. */
    private static EffectDef damageOne() {
        return EffectDef.instant("es:test_damage_one",
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    /** A tree on nothing, which is its own authority — the light fixture. */
    private static AbilitySystemComponent loaded() {
        ESObject root = new ESObject();
        AbilitySystemComponent system = new AbilitySystemComponent();
        root.addComponent(system);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        return system;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void loadingABodyGivesItTheAttributesItsSetsDeclare(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        assertTrue(helper, "it has health", system.attributes().has(AttributeSets.HEALTH));
        assertEq(helper, "which starts at the declared base", 20f,
                system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and it has the combat set too", 1f,
                system.attribute(AttributeSets.ATTACK_POWER), EPS);
        assertEq(helper, "an attribute nothing declared reads zero", 0f,
                system.attribute("es:no_such_attribute"), EPS);
        helper.succeed();
    }

    /**
     * <b>Epic's sixty minutes, as an assertion.</b> Three presses of a key that applies a −1 effect
     * and the thing is dead — the smallest end-to-end loop the whole layer exists to make possible.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void threePressesKillIt(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        system.attributes().setBase(AttributeSets.HEALTH, 3f);

        assertTrue(helper, "the first application lands", system.applyEffectToSelf(damageOne()));
        assertEq(helper, "two left", 2f, system.attribute(AttributeSets.HEALTH), EPS);
        system.applyEffectToSelf(damageOne());
        system.applyEffectToSelf(damageOne());
        assertEq(helper, "and it is dead", 0f, system.attribute(AttributeSets.HEALTH), EPS);

        // ⚠️ A fourth press must not take it below zero — the floor is on the attribute, not on
        // whoever remembered to write the check
        system.applyEffectToSelf(damageOne());
        assertEq(helper, "the floor holds", 0f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ Damage moves the <b>base</b> and leaves nothing behind; a buff is a modifier and does not
     * touch the base. The difference is why a buff can be removed without remembering anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageMovesTheBaseAndABuffDoesNot(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        system.applyEffectToSelf(damageOne());
        assertEq(helper, "damage moved the base", 19f,
                system.attributes().base(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and left no modifier", 0,
                system.attributes().modifiers(AttributeSets.HEALTH).size());

        system.attributes().addModifier(99, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);
        assertEq(helper, "the buff raised the ceiling", 30f,
                system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "without touching its base", 20f,
                system.attributes().base(AttributeSets.MAX_HEALTH), EPS);

        system.attributes().removeSource(99);
        assertEq(helper, "and removing it put the ceiling back", 20f,
                system.attribute(AttributeSets.MAX_HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A client may not apply an effect.</b> An attribute is the authority's answer; a copy
     * that changed its own would be overwritten by the next update and would have shown a wrong
     * number in between. Prediction is a separate mechanism with a rollback, and is M4.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abodyOnTheServerIsTheOneThatDecides(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESObject root = new ESObject();
        AbilitySystemComponent system = new AbilitySystemComponent();
        root.addComponent(system);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).host(entity).adopt(root);

        assertTrue(helper, "a body on the server level is the authority", system.isAuthority());
        assertTrue(helper, "so its effects apply", system.applyEffectToSelf(damageOne()));
        assertEq(helper, "which is what a GameTest's level always is", 19f,
                system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }
}
