package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.JavaGasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>The whole gameplay layer, from registrations only</b> — doc 33 §25.
 *
 * <h2>⚠️⚠️⚠️ What makes this different from every other test in this folder</h2>
 *
 * <p>The body is built with a library that answers <b>null to everything</b>. Not "a library with
 * the test's assets in it" — nothing. So every reference below (an attribute set, an ability, a
 * cost, a formula, a conditional effect) can only resolve one way, and if any one of them still
 * secretly needed a file, the chain stops and the health does not move.
 *
 * <p>That is the assertion the {@code GameplayEffects} registry exists for: before it, an ability's
 * <b>cost</b> alone would have failed here, because a cost is a reference and a reference could only
 * be an asset.
 */
@GameTestHolder(EntityStudio.MODID)
public class JavaGasExampleGameTest {

    private static final float EPS = 1e-4f;

    private record Fixture(net.minecraft.world.entity.Entity pig, AbilitySystemComponent system) {
    }

    /**
     * ⚠️ {@code clipLibrary(ref -> null, ref -> null)} and <b>nothing else</b> — no
     * {@code withEffects}, no {@code withAbilities}, no {@code withCalculations}. A body whose
     * library is empty.
     */
    private static Fixture body(GameTestHelper helper) {
        // ⚠️⚠️⚠️ <b>No resetForTests here, and that is not tidiness.</b> These registries are shared
        // by the whole run, and {@code VanillaRulesGameTest} registers its two executions in a
        // STATIC BLOCK — which runs once, at class load. Calling {@code Executions.resetForTests()}
        // here wiped them, and that suite then failed two tests with "the hit was halved: expected
        // 3, got 0" — a failure in a file this one does not touch, caused by a line meant to make
        // this one independent.
        //
        // ⇒ {@link JavaGasExample#register} is idempotent (every define replaces), so calling it is
        // all the independence this needs. A reset is only safe for a registry whose every other
        // client re-registers per test.
        JavaGasExample.register();

        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null), root -> {
                    AbilitySystemComponent system = new AbilitySystemComponent();
                    system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT,
                            JavaGasExample.SET));
                    system.setAbilityRefs(List.of(JavaGasExample.ABILITY));
                    root.addComponent(system);
                });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);
        return new Fixture(pig, system);
    }

    /**
     * ⭐ <b>The exit gate.</b> A set declared in Java is granted, an ability registered in Java is
     * granted by reference, it pays a cost that is also only a registration, and a formula that is
     * only a registration decides what the hit was worth.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyReferenceResolvesWithNoLibraryAtAll(GameTestHelper helper) {
        Fixture f = body(helper);

        // the attribute set: an attribute nothing built-in declares
        assertEq(helper, "the Java-declared set was granted", 10f,
                f.system.attribute(JavaGasExample.VIGOUR), EPS);

        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        assertTrue(helper, "and the Java ability was granted by reference", spec != null);

        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        f.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        float health = f.system.attribute(AttributeSets.HEALTH);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(spec.handle()));

        // ⚠️ The formula is power − armour = 4, and it is a lambda in JavaGasExample. A body that
        // had fallen back to any built-in formula would not produce this number by accident: the
        // shipped one reads the same two attributes, so the reading that separates them is the
        // CONDITIONAL below, not this.
        assertEq(helper, "the Java formula's answer reached the health bar", 4f,
                health - f.system.attribute(AttributeSets.HEALTH), EPS);
        // ⚠️⚠️ The cost. This is the line that could not have existed before GameplayEffects: an
        // ability's cost is a reference, and a reference could only be a file.
        assertEq(helper, "and the cost — also only a registration — was spent",
                10f - JavaGasExample.COST, f.system.attribute(JavaGasExample.VIGOUR), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The effect the formula brings along is a registration too.</b> A conditional effect is
     * resolved by the effect engine, not by the ability — a different code path from the cost, and
     * one that used to reach only the library.
     *
     * <p>⭐ It is also what tells this formula apart from the shipped one: the burn is what a
     * built-in could never have applied.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theConditionalEffectIsARegistrationToo(GameTestHelper helper) {
        Fixture f = body(helper);
        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(spec.handle()));

        assertTrue(helper, "the burn it brought along is on the body",
                f.system.effectNamed(JavaGasExample.BURN_EFFECT) != null);
        assertTrue(helper, "and its tag with it",
                f.system.hasTag(GameplayTag.of(JavaGasExample.BURNING_TAG)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>And the formula really is the Java one.</b> The two tests above would both pass for a
     * body that had quietly fallen through to {@code es:damage_execution}, which reads the same two
     * attributes. The burn's {@code +2} is the term only this formula has — so a second swing, while
     * burning, has to take more than the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBurningBonusIsTheFormulaSayingItIsItsOwn(GameTestHelper helper) {
        Fixture f = body(helper);
        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        f.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        // ⚠️ Enough to pay for two swings, or the second is refused by the cost and the reading
        // below would be "0 damage" for a reason that has nothing to do with the formula.
        f.system.attributes().setBase(JavaGasExample.VIGOUR, 10f);

        float before = f.system.attribute(AttributeSets.HEALTH);
        assertTrue(helper, "the first swing lands", f.system.tryActivateAbility(spec.handle()));
        float first = before - f.system.attribute(AttributeSets.HEALTH);

        float between = f.system.attribute(AttributeSets.HEALTH);
        assertTrue(helper, "and the second", f.system.tryActivateAbility(spec.handle()));
        float second = between - f.system.attribute(AttributeSets.HEALTH);

        assertEq(helper, "the first took power minus armour", 4f, first, EPS);
        assertEq(helper, "and the second took two more, because it was burning by then", 6f,
                second, EPS);
        helper.succeed();
    }
}
