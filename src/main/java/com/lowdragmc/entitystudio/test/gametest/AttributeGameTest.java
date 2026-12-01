package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The attribute layer on a body that is really in a world — doc 33 §6.1b.
 *
 * <p>A GameTest and not a JUnit test because the thing under test is the component's lifecycle: attributes are
 * granted by {@code onLoaded}, which only happens when a {@link PrefabInstance} takes ownership of a tree, and a body's
 * authority is decided by the level it is in. Neither exists in a plain JVM, and the project's rule is that anything
 * touching that machinery gets a GameTest.
 *
 * <p>The headline is {@link #threePressesKillIt}: the whole sixty-minute loop of Epic's own GAS onboarding, minus the
 * input — health of 3, an effect that takes 1, applied three times.
 */
@GameTestHolder(EntityStudio.MODID)
public class AttributeGameTest {

    private static final float EPS = 1e-4f;

    /** An effect that takes one health, exactly as an author's first {@code es_effect} would. */
    private static EffectDef damageOne() {
        return EffectDef.instant("es:test_damage_one", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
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
     * A body that says it does not decide. A subclass and not a client: a GameTest server has no client side, so
     * {@code isAuthority()} is true for every body in one and the refusal below could never be reached. What is under
     * test is the gate — given "not the authority", does applying an effect do nothing? Whether {@code isAuthority}
     * recognises a client is a different claim, and the same method the tag layer relies on for its client refusals.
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
        assertEq(helper, "which starts at the declared base", 20f, system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and it has the combat set too", 1f, system.attribute(AttributeSets.ATTACK_POWER), EPS);
        assertEq(helper, "an attribute nothing declared reads zero", 0f, system.attribute("es:no_such_attribute"), EPS);
        helper.succeed();
    }

    /**
     * Epic's sixty minutes, as an assertion. Three presses of a key that applies a −1 effect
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

        // A fourth press must not take it below zero — the floor is on the attribute, not on
        // whoever remembered to write the check
        system.applyEffectToSelf(damageOne());
        assertEq(helper, "the floor holds", 0f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * Damage moves the base and leaves nothing behind; a buff is a modifier and does not
     * touch the base. The difference is why a buff can be removed without remembering anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageMovesTheBaseAndABuffDoesNot(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        system.applyEffectToSelf(damageOne());
        assertEq(helper, "damage moved the base", 19f, system.attributes().base(AttributeSets.HEALTH), EPS);
        assertEq(
                helper,
                "and left no modifier",
                0,
                system.attributes().modifiers(AttributeSets.HEALTH).size());

        system.attributes().addModifier(99, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);
        assertEq(helper, "the buff raised the ceiling", 30f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "without touching its base", 20f, system.attributes().base(AttributeSets.MAX_HEALTH), EPS);

        system.attributes().removeSource(99);
        assertEq(helper, "and removing it put the ceiling back", 20f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        helper.succeed();
    }

    /**
     * A body on the server is the authority and its effects apply; a client may not apply one. An attribute is the
     * authority's answer: a copy that changed its own would be overwritten by the next update and would have shown a
     * wrong number in between. Prediction is a separate mechanism, with a rollback.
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
        assertEq(
                helper, "which is what a GameTest's level always is", 19f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * And a body that is not the authority changes nothing: its applied effect would be overwritten by the next update
     * after showing a wrong number in between — worse than a stale one, because it looks right.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abodyThatDoesNotDecideAppliesNothing(GameTestHelper helper) {
        AbilitySystemComponent system = loaded(new NotTheAuthority());
        assertEq(helper, "it starts where every body starts", 20f, system.attribute(AttributeSets.HEALTH), EPS);

        assertTrue(helper, "the application is refused", !system.applyEffectToSelf(damageOne()));
        assertEq(helper, "and nothing moved", 20f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * A periodic bite has to be announced. Replication here is declared ({@code markStateDirty}) rather than diffed,
     * and a damage-over-time is the one thing in the layer that moves a replicated number with nobody calling a method
     * on the component — the tick does it from inside. Miss the announcement and the authority's number stays right
     * while every watcher's copy is frozen at the health the body had when the poison landed.
     *
     * <p>Asserted here and not in the world: {@code ESStateSync} audits every component once every 64 ticks and sends
     * whatever it finds, so a client watching a poisoned body does reach the right number within about three seconds,
     * through the safety net, with an error in the log. A world scenario cannot tell the two apart without racing the
     * audit; the flag itself is the claim, and it is a reading.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPeriodicBiteIsAnnouncedRatherThanLeftToTheAudit(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        EffectDef poison = EffectDef.builder("es:test_poison")
                .lasting(30f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        system.applyEffectToSelf(poison);

        system.clearStateDirty();
        system.updateTick(0.5f);
        assertTrue(helper, "half a period in, nothing has happened and nothing is claimed", !system.isStateDirty());
        assertEq(helper, "the health has not moved either", 20f, system.attribute(AttributeSets.HEALTH), EPS);

        system.updateTick(0.5f);
        assertEq(helper, "now it has bitten", 19f, system.attribute(AttributeSets.HEALTH), EPS);
        assertTrue(helper, "and the component said so", system.isStateDirty());
        helper.succeed();
    }

    /**
     * Of two attribute sets declaring one attribute, the one higher in the list decides it, and the lower one's
     * declaration is said in the log — once; one declared the same in both is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLowerSetsDifferentDeclarationIsSaid(GameTestHelper helper) {
        AttributeSets.register(AttributeSetDef.of(
                "estest:shadow_upper",
                AttributeDef.of(AttributeSets.MAX_HEALTH, 50f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast("estest:shadow_same", 3f, 0f)));
        AttributeSets.register(AttributeSetDef.of(
                "estest:shadow_lower",
                AttributeDef.of(AttributeSets.MAX_HEALTH, 80f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast("estest:shadow_same", 3f, 0f)));
        AbilitySystemComponent system = new AbilitySystemComponent();
        system.setAttributeSets(List.of("estest:shadow_upper", "estest:shadow_lower"));
        loaded(system);
        assertEq(helper, "the upper set decides", 50f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(
                helper,
                "⭐ the lower one's declaration is said",
                WarnOnce.said(
                        "attribute-shadowed-estest:shadow_lower-" + AttributeSets.MAX_HEALTH + "-estest:shadow_upper"));
        assertTrue(
                helper,
                "one declared the same is not",
                !WarnOnce.saidAny("attribute-shadowed-estest:shadow_lower-estest:shadow_same"));
        helper.succeed();
    }

    /**
     * A base a mod writes straight into the container ({@code attributes().setBase}, no effect) is announced too, even
     * under an override that keeps the current where it was: the base is sent on its own. A number no client is sent
     * is not announced — the control, without which a flag set by anything at all would pass.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBaseWrittenFromJavaIsAnnounced(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        String power = AttributeSets.ATTACK_POWER;
        String fall = VanillaRule.FALL_DAMAGE.attribute();
        var powerDef = system.attributes().def(power);
        var fallDef = system.attributes().def(fall);
        assertTrue(helper, "attack power is replicated", powerDef != null && powerDef.replicate());
        assertTrue(helper, "the fall dial is not", fallDef != null && !fallDef.replicate());

        system.clearStateDirty();
        system.attributes().setBase(fall, 0.5f);
        assertTrue(helper, "a number nobody is sent claims nothing", !system.isStateDirty());

        system.attributes().setBase(power, 7f);
        assertTrue(helper, "a replicated base said so", system.isStateDirty());

        system.applyEffectToSelf(EffectDef.builder("es:test_pin_power")
                .lasting(30f)
                .modifier(EffectModifier.of(power, ModOp.OVERRIDE, 3f))
                .build());
        system.clearStateDirty();
        system.attributes().setBase(power, 9f);
        assertEq(helper, "under the override the current stays", 3f, system.attribute(power), EPS);
        assertTrue(helper, "and the base it moved under it is said all the same", system.isStateDirty());
        helper.succeed();
    }

    /**
     * <b>A lasting effect's row asking whoever has it for a tag follows that tag</b>: put on without it, the row does not
     * count; the tag arriving afterwards makes it count, its going stops it, and the body is told so its copies hear. A
     * row asking the applier stays as the applier was when the effect was made: the tag it asks for, taken on later,
     * changes nothing — an effect made after it has it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRowAskingTheTargetForATagFollowsIt(GameTestHelper helper) {
        AbilitySystemComponent system = loaded();
        GameplayTag blocking = GameplayTag.of("state.test.row_blocking");
        GameplayTag rallied = GameplayTag.of("state.test.row_rallied");
        EffectDef guard = EffectDef.builder("es:test_row_guard")
                .infinite()
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(10f),
                        null,
                        GameplayTagContainer.of(blocking)))
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(1f),
                        GameplayTagContainer.of(rallied),
                        null))
                .build();
        float bare = system.attribute(AttributeSets.ARMOR);
        system.applyEffect(system.makeOutgoingSpec(guard, 1, null), 0);
        assertEq(
                helper,
                "put on with neither tag: neither row counts",
                bare,
                system.attribute(AttributeSets.ARMOR),
                EPS);

        system.clearStateDirty();
        system.addLooseTag(blocking);
        assertEq(
                helper,
                "⭐ the target taking the tag afterwards: its row counts",
                bare + 10f,
                system.attribute(AttributeSets.ARMOR),
                EPS);
        assertTrue(helper, "and the body says so", system.isStateDirty());

        system.addLooseTag(rallied);
        assertEq(
                helper,
                "the applier's row stays as the applier was when it was made",
                bare + 10f,
                system.attribute(AttributeSets.ARMOR),
                EPS);
        system.applyEffect(system.makeOutgoingSpec(guard, 1, null), 0);
        assertEq(
                helper,
                "one made now has it (and counts while blocking)",
                bare + 21f,
                system.attribute(AttributeSets.ARMOR),
                EPS);

        system.removeLooseTag(blocking);
        assertEq(
                helper,
                "⭐ the tag going: both blocking rows stop",
                bare + 1f,
                system.attribute(AttributeSets.ARMOR),
                EPS);
        system.addLooseTag(blocking);
        assertEq(helper, "and back", bare + 21f, system.attribute(AttributeSets.ARMOR), EPS);
        helper.succeed();
    }
}
