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
        return loaded(new AbilitySystemComponent());
    }

    private static AbilitySystemComponent loaded(AbilitySystemComponent system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        return system;
    }

    /**
     * A body that says it does not decide.
     *
     * <p>⚠️⚠️ <b>Why a subclass and not a client.</b> A GameTest server has no client side, so
     * {@code isAuthority()} is true for every body in one and the refusal below could never be
     * reached — a surviving mutant said so. What is under test here is the <b>gate</b>: given "not
     * the authority", does applying an effect do nothing? Whether {@code isAuthority} correctly
     * recognises a client is a different claim, and it is the same method the tag layer already
     * relies on for its own client refusals.
     */
    private static final class NotTheAuthority extends AbilitySystemComponent {
        @Override
        public boolean isAuthority() {
            return false;
        }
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

    /**
     * ⚠️⚠️ <b>And a body that is not the authority changes nothing.</b> A copy that applied its own
     * effect would be overwritten by the next update and would have shown a wrong number in between
     * — worse than showing a stale one, because it looks right.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abodyThatDoesNotDecideAppliesNothing(GameTestHelper helper) {
        AbilitySystemComponent system = loaded(new NotTheAuthority());
        assertEq(helper, "it starts where every body starts", 20f,
                system.attribute(AttributeSets.HEALTH), EPS);

        assertTrue(helper, "the application is refused", !system.applyEffectToSelf(damageOne()));
        assertEq(helper, "and nothing moved", 20f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A periodic bite has to be announced.</b> Replication here is <i>declared</i>
     * ({@code markStateDirty}) rather than diffed, and a damage-over-time is the one thing in the
     * whole layer that moves a replicated number with <b>nobody calling a method on the
     * component</b> — the tick does it from inside. Miss the announcement and the authority's own
     * number stays right while every watcher's copy is frozen at the health the body had when the
     * poison landed.
     *
     * <p>⚠️⚠️ <b>Why this is asserted here and not in the world.</b> {@code ESStateSync} audits
     * every component once every 64 ticks and sends whatever it finds, so a client watching a
     * poisoned body <i>does</i> reach the right number eventually — within about three seconds,
     * through the safety net, with an error in the log. A world scenario therefore cannot tell the
     * two apart without racing the audit, and a mutation of the announcement survived exactly that
     * way. The flag itself is the claim, and it is a reading.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPeriodicBiteIsAnnouncedRatherThanLeftToTheAudit(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        EffectDef poison = EffectDef.builder("es:test_poison").lasting(30f).every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)).build();
        system.applyEffectToSelf(poison);

        system.clearStateDirty();
        system.updateTick(0.5f);
        assertTrue(helper, "half a period in, nothing has happened and nothing is claimed",
                !system.isStateDirty());
        assertEq(helper, "the health has not moved either", 20f,
                system.attribute(AttributeSets.HEALTH), EPS);

        system.updateTick(0.5f);
        assertEq(helper, "now it has bitten", 19f, system.attribute(AttributeSets.HEALTH), EPS);
        assertTrue(helper, "and the component said so", system.isStateDirty());
        helper.succeed();
    }
}
