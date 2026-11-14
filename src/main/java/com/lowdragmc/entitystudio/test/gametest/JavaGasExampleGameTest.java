package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.JavaGasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The whole gameplay layer, from registrations only (doc 33 §25).
 *
 * <p>Unlike every other test in this folder, the body is built with a library that answers null to everything. So
 * every reference below (an attribute set, an ability, a cost, a formula, a conditional effect) can only resolve
 * through a registry, and if any one of them still needed a file, the chain stops and the health does not move.
 * That is what the {@code GameplayEffects} registry exists for: without it an ability's cost alone would fail here,
 * because a cost is a reference and a reference could only be an asset.
 */
@GameTestHolder(EntityStudio.MODID)
public class JavaGasExampleGameTest {

    private static final float EPS = 1e-4f;

    private record Fixture(Entity pig, AbilitySystemComponent system) {}

    /**
     * {@code clipLibrary(ref -> null, ref -> null)} and nothing else (no {@code withEffects}, {@code withAbilities}
     * or {@code withCalculations}): a body whose library is empty.
     */
    private static Fixture body(GameTestHelper helper) {
        // No resetForTests here. These registries are shared by the whole run, and VanillaRulesGameTest registers
        // its two executions in a static block, once at class load: Executions.resetForTests() here once wiped them
        // and failed two of its tests. JavaGasExample.register is idempotent (every define replaces), which is all
        // the independence this needs. A reset is only safe for a registry whose every other client re-registers
        // per test.
        JavaGasExample.register();

        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
                    AbilitySystemComponent system = new AbilitySystemComponent();
                    system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, JavaGasExample.SET));
                    system.setAbilityRefs(List.of(JavaGasExample.ABILITY));
                    root.addComponent(system);
                });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);
        return new Fixture(pig, system);
    }

    /**
     * The exit gate: a set declared in Java is granted, an ability registered in Java is granted by reference, it
     * pays a cost that is also only a registration, and a formula that is only a registration decides what the hit
     * was worth.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyReferenceResolvesWithNoLibraryAtAll(GameTestHelper helper) {
        Fixture f = body(helper);

        // the attribute set: an attribute nothing built-in declares
        assertEq(helper, "the Java-declared set was granted", 10f, f.system.attribute(JavaGasExample.VIGOUR), EPS);

        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        assertTrue(helper, "and the Java ability was granted by reference", spec != null);

        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        f.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        float health = f.system.attribute(AttributeSets.HEALTH);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(spec.handle()));

        // The formula is power - armour = 4, a lambda in JavaGasExample. The shipped formula reads the same two
        // attributes, so this reading does not tell them apart; the burn bonus does
        // (theBurningBonusIsTheFormulaSayingItIsItsOwn).
        assertEq(
                helper,
                "the Java formula's answer reached the health bar",
                4f,
                health - f.system.attribute(AttributeSets.HEALTH),
                EPS);
        // The cost is a reference too, resolved through GameplayEffects.
        assertEq(
                helper,
                "and the cost — also only a registration — was spent",
                10f - JavaGasExample.COST,
                f.system.attribute(JavaGasExample.VIGOUR),
                EPS);
        helper.succeed();
    }

    /**
     * The effect the formula brings along is a registration too. A conditional effect is resolved by the effect
     * engine, not the ability: a different code path from the cost, and one that used to reach only the library.
     * The burn is also something a built-in formula could never have applied.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theConditionalEffectIsARegistrationToo(GameTestHelper helper) {
        Fixture f = body(helper);
        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(spec.handle()));

        assertTrue(
                helper,
                "the burn it brought along is on the body",
                f.system.effectNamed(JavaGasExample.BURN_EFFECT) != null);
        assertTrue(helper, "and its tag with it", f.system.hasTag(GameplayTag.of(JavaGasExample.BURNING_TAG)));
        helper.succeed();
    }

    /**
     * The formula really is the Java one. The two tests above would both pass for a body that had quietly fallen
     * through to {@code es:damage_execution}, which reads the same two attributes. The burn's {@code +2} is the term
     * only this formula has, so a second swing while burning has to take more than the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBurningBonusIsTheFormulaSayingItIsItsOwn(GameTestHelper helper) {
        Fixture f = body(helper);
        var spec = f.system.abilityNamed(JavaGasExample.ABILITY);
        f.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        f.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        // Enough to pay for two swings, or the cost refuses the second and the reading below is 0 for a reason that
        // has nothing to do with the formula.
        f.system.attributes().setBase(JavaGasExample.VIGOUR, 10f);

        float before = f.system.attribute(AttributeSets.HEALTH);
        assertTrue(helper, "the first swing lands", f.system.tryActivateAbility(spec.handle()));
        float first = before - f.system.attribute(AttributeSets.HEALTH);

        float between = f.system.attribute(AttributeSets.HEALTH);
        assertTrue(helper, "and the second", f.system.tryActivateAbility(spec.handle()));
        float second = between - f.system.attribute(AttributeSets.HEALTH);

        assertEq(helper, "the first took power minus armour", 4f, first, EPS);
        assertEq(helper, "and the second took two more, because it was burning by then", 6f, second, EPS);
        helper.succeed();
    }
}
