package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.IncomingHealingExecution;
import com.lowdragmc.entitystudio.core.effects.VanillaArmorExecution;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Minecraft's behaviours as dials the ability system owns</b> — doc 33 §18.
 *
 * <h2>⚠️ Three settings, not two</h2>
 *
 * <p>Each rule is tested at <b>1</b> (untouched — the body behaves exactly like one with no ability
 * system at all), at <b>0</b> (the behaviour does not happen) and, where the arithmetic is visible,
 * at <b>a half</b>. The third is the one that matters: a build where every dial was secretly a
 * boolean passes the first two and fails the third, and a boolean is precisely what this layer must
 * not be — "halve their armour for ten seconds" is the thing an author actually wants to write.
 *
 * <h2>⚠️⚠️ Why every one of these is a world test</h2>
 *
 * <p>Armour reduction is {@code LivingEntity.actuallyHurt}'s, the invulnerability window is a field
 * on the entity, the attribute bridge pushes an {@code AttributeModifier} onto Minecraft's own map,
 * and the point of the exercise is that {@code getHealth()} — the number a player can see — moves by
 * what the dials said. A unit test can check the arithmetic and none of that.
 */
@GameTestHolder(EntityStudio.MODID)
public class VanillaRulesGameTest {

    private static final float EPS = 1e-4f;
    /** An incoming-damage effect that halves whatever it is handed. */
    private static final String HALVING_EFFECT = "estest:incoming_halved";

    private static final String HALVE_EXECUTION = "estest:halve";
    /** An effect that writes no damage at all, for "an author's mistake does not delete the hit". */
    private static final String MUTE_EFFECT = "estest:writes_no_damage";
    /** An incoming-healing effect that doubles what Minecraft offered. */
    private static final String DOUBLING_EFFECT = "estest:incoming_doubled";

    private static final String DOUBLE_EXECUTION = "estest:double_healing";
    /** A lasting effect that doubles what this body takes — the dial, turned by a buff. */
    private static final String BRITTLE_EFFECT = "estest:brittle";

    static {
        Executions.define(
                HALVE_EXECUTION,
                (context, output) -> output.add(
                        AttributeSets.DAMAGE, context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f) * 0.5f));
        Executions.define(
                DOUBLE_EXECUTION,
                (context, output) -> output.add(
                        AttributeSets.HEALING, context.setByCaller(IncomingHealingExecution.HEALING_CALLER, 0f) * 2f));
    }

    private record Fixture(
            net.minecraft.world.entity.animal.Pig pig,
            AbilitySystemComponent system,
            net.minecraft.world.entity.animal.Pig attacker) {
        LivingEntity body() {
            return pig;
        }

        float health() {
            return pig.getHealth();
        }

        /** Turns a dial. The whole of "configuring" this layer is writing an attribute. */
        void dial(VanillaRule rule, float value) {
            system.attributes().setBase(rule.attribute(), value);
        }
    }

    private static Fixture body(GameTestHelper helper) {
        return body(helper, "");
    }

    private static Fixture body(GameTestHelper helper, String incomingEffect) {
        return body(helper, incomingEffect, true);
    }

    /**
     * @param vanillaSet whether to grant {@code es:vanilla} at all — false is a prefab written
     *                   before any of this existed, and the most important body in the file
     */
    private static Fixture body(GameTestHelper helper, String incomingEffect, boolean vanillaSet) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case HALVING_EFFECT ->
                EffectDef.builder(HALVING_EFFECT).execution(HALVE_EXECUTION).build();
            case DOUBLING_EFFECT ->
                EffectDef.builder(DOUBLING_EFFECT).execution(DOUBLE_EXECUTION).build();
            case MUTE_EFFECT ->
                EffectDef.instant(MUTE_EFFECT, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, 4f));
            default -> null;
        });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setIncomingDamageEffect(incomingEffect);
            if (!vanillaSet) {
                system.setAttributeSets(java.util.List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
            }
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        var attacker = pig(helper, new BlockPos(5, 2, 5));
        // ⚠️ One tick, because the bridge cannot install until the body is in a world — the
        // component is built before its entity exists, which is true of every prefab.
        frameThenTick(pig);
        return new Fixture(pig, system, attacker);
    }

    /**
     * A hit from a body, which is what a hit normally is.
     *
     * <p>⚠️⚠️⚠️ <b>With an attacker, and that is not decoration.</b> A hit with
     * nobody on it is {@code generic()}, and {@code minecraft:generic} is in the
     * {@code bypasses_armor} tag — so the first cut of the armour tests hit with something armour
     * was never going to stop, and "the dial at zero means all of it lands" passed against a build
     * that did nothing at all.
     */
    private static void hurtBy(Fixture f, float amount) {
        f.body().invulnerableTime = 0;
        f.body().hurt(f.body().level().damageSources().mobAttack(f.attacker), amount);
    }

    /** What Minecraft's armour would take off a hit of this size, for a test to compare against. */
    private static float vanillaArmourReduction(float damage, float armour) {
        return damage - VanillaArmorExecution.afterArmor(damage, armour, 0f);
    }

    // ---- the default is "exactly like Minecraft" ----------------------------------------------

    /**
     * ⭐ <b>The claim that makes all the rest safe to ship.</b> A body that has an ability system and
     * has said nothing about any of this behaves like a body that has none: armour reduces, the hurt
     * cooldown eats the second hit, falling hurts.
     *
     * <p>⚠️ Without this, "granting the vanilla set costs nothing" is an assertion nobody has
     * checked — and the failure mode of getting it wrong is every enchantment, potion and shield in
     * the game quietly doing nothing on any body with an ability system.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abodyThatSaysNothingBehavesLikeMinecraft(GameTestHelper helper) {
        Fixture f = body(helper);
        f.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);

        float before = f.health();
        hurtBy(f, 8f);
        assertEq(
                helper,
                "armour reduced it by Minecraft's own curve",
                vanillaArmourReduction(8f, 20f),
                8f - (before - f.health()),
                1e-3f);

        // and the second hit inside the window is eaten, as Minecraft eats it
        float between = f.health();
        f.body().hurt(f.body().level().damageSources().mobAttack(f.attacker), 1f);
        assertEq(helper, "and the cooldown ate the next one", between, f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>And a body that was never granted the set at all.</b> Every other test here has
     * {@code es:vanilla} because it is granted by default — so nothing in the file could tell
     * "the dial is at one" from "there is no dial", and those two must not be the same thing:
     * a prefab written before any of this existed, or one whose author trimmed its attribute sets,
     * would otherwise have <b>no armour, no shield, no absorption and no fall damage</b>, with
     * nothing anywhere saying why.
     *
     * <p>A mutation making the missing case read zero survived this entire file until this test
     * existed. It is the single most dangerous line in the layer and it is one ternary.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abodyWithoutTheVanillaSetStillBehavesLikeMinecraft(GameTestHelper helper) {
        Fixture f = body(helper, "", false);
        assertTrue(
                helper,
                "this body really has not got the dials",
                !f.system.attributes().has(VanillaRule.ARMOR.attribute()));
        f.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);

        float before = f.health();
        hurtBy(f, 8f);
        assertEq(
                helper,
                "and its armour reduces by Minecraft's own curve",
                vanillaArmourReduction(8f, 20f),
                8f - (before - f.health()),
                1e-3f);

        float between = f.health();
        f.body().hurt(f.body().level().damageSources().mobAttack(f.attacker), 1f);
        assertEq(helper, "and the cooldown still eats the next one", between, f.health(), EPS);

        f.body().invulnerableTime = 0;
        float beforeFall = f.health();
        f.body().causeFallDamage(13f, 1f, f.body().level().damageSources().generic());
        assertEq(helper, "and falling still hurts", 10f, beforeFall - f.health(), EPS);
        helper.succeed();
    }

    // ---- the number ---------------------------------------------------------------------------

    /** ⭐ A hit the world produced, worth what the author's effect says rather than what Minecraft said. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anIncomingEffectDecidesWhatAVanillaHitIsWorth(GameTestHelper helper) {
        Fixture f = body(helper, HALVING_EFFECT);
        float before = f.health();

        hurtBy(f, 6f);

        assertEq(helper, "the hit was halved by our effect", 3f, before - f.health(), EPS);
        assertEq(
                helper,
                "and our reading agrees with the health bar",
                f.health(),
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    /** The pair: with no effect named, the number is Minecraft's. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNoEffectNamedTheHitIsStillMinecrafts(GameTestHelper helper) {
        Fixture f = body(helper);
        float before = f.health();

        hurtBy(f, 6f);

        assertEq(helper, "all six landed", 6f, before - f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A hit we worked out ourselves is not worked out twice.</b> Our own damage path runs an
     * execution and then hands the answer to {@code hurt()}, which arrives at the very same bridge.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitWeWorkedOutOurselvesIsNotWorkedOutTwice(GameTestHelper helper) {
        Fixture f = body(helper, HALVING_EFFECT);
        float before = f.health();

        f.system.damage(8f, EffectSpec.of(EffectDef.instant("estest:direct")));

        assertEq(helper, "all eight landed, not four", 8f, before - f.health(), EPS);
        helper.succeed();
    }

    /** An effect that writes no damage leaves the hit alone rather than silently deleting it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectThatWritesNoDamageLeavesTheHitAlone(GameTestHelper helper) {
        Fixture f = body(helper, MUTE_EFFECT);
        float before = f.health();

        hurtBy(f, 5f);

        assertEq(helper, "Minecraft's number stood", 5f, before - f.health(), EPS);
        helper.succeed();
    }

    /** The damage-taken dial, at a half — a flat vulnerability knob with no effect asset at all. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDamageTakenDialScalesEveryHit(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.DAMAGE_TAKEN, 0.5f);
        float before = f.health();

        hurtBy(f, 8f);

        assertEq(helper, "it took half", 4f, before - f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The whole point of the layer.</b> A lasting gameplay effect turns a dial, the world
     * behaves differently while it is on, and when it comes off the world goes back. Nothing here
     * knows anything about vanilla damage: it is a modifier on an attribute, applied and removed by
     * the same machinery as every other buff in the game.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectCanTurnADialAndGiveItBack(GameTestHelper helper) {
        Fixture f = body(helper);
        assertTrue(
                helper,
                "the debuff went on",
                f.system.applyEffectToSelf(EffectDef.builder(BRITTLE_EFFECT)
                        .lasting(60f)
                        .modifier(EffectModifier.of(VanillaRule.DAMAGE_TAKEN.attribute(), ModOp.MULTIPLY_ADDITIVE, 2f))
                        .build()));
        int handle = f.system.active().get(0).handle();

        float before = f.health();
        hurtBy(f, 4f);
        assertEq(helper, "and doubled the hit while it was on", 8f, before - f.health(), EPS);

        assertTrue(helper, "it came off", f.system.removeEffect(handle));
        float between = f.health();
        hurtBy(f, 4f);
        assertEq(helper, "and the world went back to normal", 4f, between - f.health(), EPS);
        helper.succeed();
    }

    // ---- armour -------------------------------------------------------------------------------

    /** The dial at zero: Minecraft's armour stops reducing, and {@code es:armor} is expected to. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theArmourDialAtZeroStopsMinecraftReducing(GameTestHelper helper) {
        Fixture f = body(helper);
        f.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);
        f.dial(VanillaRule.ARMOR, 0f);
        float before = f.health();

        hurtBy(f, 8f);

        assertEq(helper, "the armour did not stop any of it", 8f, before - f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>And at a half it takes off half as much.</b> This is the assertion a boolean cannot pass,
     * and the reason this layer is attributes rather than switches.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theArmourDialAtAHalfHalvesTheReduction(GameTestHelper helper) {
        Fixture f = body(helper);
        f.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);
        f.dial(VanillaRule.ARMOR, 0.5f);
        float before = f.health();

        hurtBy(f, 8f);

        assertEq(
                helper,
                "half the reduction, so more of the hit landed",
                8f - vanillaArmourReduction(8f, 20f) * 0.5f,
                before - f.health(),
                1e-3f);
        helper.succeed();
    }

    // ---- the hurt cooldown --------------------------------------------------------------------

    /**
     * ⚠️⚠️⚠️ At zero ticks, two hits in one tick both land. Minecraft's twenty are its rate limit for
     * its own melee; a body paced by ability cooldowns has its own, and two stacked means the second
     * silently does nothing — {@code hurt()} returns false and no layer reports it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCooldownDialAtZeroLetsASecondHitLand(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.HURT_COOLDOWN, 0f);
        float before = f.health();

        f.body().hurt(f.body().level().damageSources().mobAttack(f.attacker), 3f);
        f.body().hurt(f.body().level().damageSources().mobAttack(f.attacker), 3f);

        assertEq(helper, "both threes landed", 6f, before - f.health(), EPS);
        helper.succeed();
    }

    // ---- how being struck looks and sounds ---------------------------------------------------

    /**
     * ⭐ <b>The hurt sound is the struck body's to say</b> — whatever struck it: Minecraft's whole for a body with no
     * ability system, as its dial says for one with. What the damage event's sound is scaled by (LivingEntityMixin).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHurtSoundIsTheStruckBodysToSay(GameTestHelper helper) {
        Fixture f = body(helper);
        assertEq(
                helper,
                "a body with no ability system: Minecraft's sound",
                1f,
                VanillaDamageBridge.factor(f.attacker(), VanillaRule.HURT_SOUND),
                0f);
        assertEq(
                helper,
                "an untouched dial: Minecraft's",
                1f,
                VanillaDamageBridge.factor(f.body(), VanillaRule.HURT_SOUND),
                0f);
        f.dial(VanillaRule.HURT_SOUND, 0.5f);
        assertEq(
                helper,
                "⭐ the sound at a half",
                0.5f,
                VanillaDamageBridge.factor(f.body(), VanillaRule.HURT_SOUND),
                0f);
        helper.succeed();
    }

    /**
     * ⭐ <b>The hurt tilt is the struck body's camera's to say</b> (the user, 10-27, and 11-08: not the ability system's)
     * — whatever struck it: Minecraft's whole for a body with no camera of ours, its camera's number for one with. What
     * the client's tilt is scaled by (GameRendererMixin).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHurtTiltIsTheStruckBodysCameraToSay(GameTestHelper helper) {
        Fixture f = body(helper);
        assertEq(
                helper,
                "a body with nothing of ours: Minecraft's tilt",
                1f,
                com.lowdragmc.entitystudio.runtime.camera.CameraComponent.hurtTiltOf(f.attacker()),
                0f);
        assertEq(
                helper,
                "a body with no camera: Minecraft's tilt",
                1f,
                com.lowdragmc.entitystudio.runtime.camera.CameraComponent.hurtTiltOf(f.body()),
                0f);
        var camera = new com.lowdragmc.entitystudio.runtime.camera.CameraComponent();
        camera.hurtTilt = 0f;
        f.system().owner().addComponent(camera);
        assertEq(
                helper,
                "⭐ its camera's: none",
                0f,
                com.lowdragmc.entitystudio.runtime.camera.CameraComponent.hurtTiltOf(f.body()),
                0f);
        camera.hurtTilt = 2f;
        assertEq(
                helper,
                "⭐ and twice Minecraft's",
                2f,
                com.lowdragmc.entitystudio.runtime.camera.CameraComponent.hurtTiltOf(f.body()),
                0f);
        helper.succeed();
    }

    // ---- knockback ----------------------------------------------------------------------------

    /** At zero the body does not move. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKnockbackDialAtZeroMakesItImmovable(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.KNOCKBACK, 0f);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;

        f.body().knockback(1.0, 1.0, 0.0);

        assertEq(
                helper,
                "it did not move",
                0f,
                (float) f.body().getDeltaMovement().horizontalDistance(),
                1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ And at a half it moves half as far. The test above it takes the "cancel outright" branch
     * and never reaches the arithmetic — a mutation that read the dial and then ignored it survived
     * the whole file until this existed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKnockbackDialAtAHalfHalvesTheShove(GameTestHelper helper) {
        Fixture f = body(helper);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;
        f.body().knockback(1.0, 1.0, 0.0);
        double full = f.body().getDeltaMovement().horizontalDistance();

        f.dial(VanillaRule.KNOCKBACK, 0.5f);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;
        f.body().knockback(1.0, 1.0, 0.0);
        double halved = f.body().getDeltaMovement().horizontalDistance();

        assertTrue(helper, "the untouched dial moved it", full > 1e-3);
        assertEq(helper, "and half of it moved it half as far", (float) (full * 0.5), (float) halved, 1e-3f);
        helper.succeed();
    }

    // ---- falling ------------------------------------------------------------------------------

    /** At zero, landing costs nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFallDialAtZeroCostsNothing(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.FALL_DAMAGE, 0f);
        float before = f.health();

        f.body().causeFallDamage(13f, 1f, f.body().level().damageSources().generic());

        assertEq(helper, "the landing cost nothing", before, f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ And at a half it costs half — feather fall and immunity are the same dial at two settings.
     *
     * <p>⚠️⚠️ Thirteen blocks on purpose: vanilla's {@code calculateFallDamage} takes the ceiling of
     * {@code (distance − 3) × multiplier}, so a drop that is not a multiple of two makes "half"
     * round and the assertion unreadable. Ten halves cleanly; nine would not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFallDialAtAHalfHalvesTheLanding(GameTestHelper helper) {
        Fixture full = body(helper);
        float beforeFull = full.health();
        full.body().causeFallDamage(13f, 1f, full.body().level().damageSources().generic());
        float cost = beforeFull - full.health();
        assertEq(helper, "thirteen blocks costs ten", 10f, cost, EPS);

        full.dial(VanillaRule.FALL_DAMAGE, 0.5f);
        full.body().invulnerableTime = 0;
        float beforeHalf = full.health();
        full.body().causeFallDamage(13f, 1f, full.body().level().damageSources().generic());

        assertEq(helper, "and half the dial costs five", 5f, beforeHalf - full.health(), EPS);
        helper.succeed();
    }

    // ---- healing ------------------------------------------------------------------------------

    /**
     * At zero this body does not heal by itself — which is the thing people actually want from this
     * dial, and which used to need a gamerule that applies to the whole world.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHealingDialAtZeroStopsItHealing(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.HEALING, 0f);
        f.body().setHealth(6f);

        f.body().heal(4f);

        assertEq(helper, "nothing came back", 6f, f.health(), EPS);
        helper.succeed();
    }

    /** And an effect can make a heal worth more, the same way an effect makes a hit worth more. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anIncomingHealingEffectDecidesWhatAHealIsWorth(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.setIncomingHealingEffect(DOUBLING_EFFECT);
        f.body().setHealth(6f);

        f.body().heal(4f);

        assertEq(helper, "four became eight", 14f, f.health(), EPS);
        // ⚠️ A tick, and the asymmetry is real: damage has a Post event to mirror from and healing
        // has none, so a heal Minecraft caused reaches our reading on the next reconcile rather than
        // immediately. Asserted so that the latency is a stated property and not a surprise.
        frameThenTick(f.pig);
        assertEq(
                helper,
                "and our reading catches up on the next tick",
                14f,
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    // ---- dying --------------------------------------------------------------------------------

    /** Dying tears the ability system down, once the author has turned that dial up. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void dyingClearsTheEffectsWhenTheDialIsOn(GameTestHelper helper) {
        Fixture f = body(helper);
        f.dial(VanillaRule.CLEAR_ON_DEATH, 1f);
        f.system.applyEffectToSelf(EffectDef.builder("estest:a_buff")
                .lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());
        assertTrue(helper, "it is carrying something", !f.system.active().isEmpty());

        f.body().hurt(f.body().level().damageSources().generic(), 1000f);

        assertTrue(helper, "the body is dead", f.body().isDeadOrDying());
        assertTrue(helper, "and carrying nothing", f.system.active().isEmpty());
        assertTrue(
                helper,
                "and says so",
                f.system.hasTag(com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags.STATE_DEAD));
        helper.succeed();
    }

    /** The pair: off by default, because a curse meant to outlive the body is a real design. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void dyingLeavesTheEffectsOnByDefault(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.applyEffectToSelf(EffectDef.builder("estest:a_curse")
                .lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());

        f.body().hurt(f.body().level().damageSources().generic(), 1000f);

        assertTrue(helper, "the body is dead", f.body().isDeadOrDying());
        assertTrue(helper, "and still carrying its curse", !f.system.active().isEmpty());
        assertTrue(
                helper,
                "and says it is dead all the same",
                f.system.hasTag(com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags.STATE_DEAD));
        helper.succeed();
    }

    // ---- our attributes, seen by Minecraft -----------------------------------------------------

    /**
     * ⭐ <b>Our ceiling drives Minecraft's, with nothing to declare.</b> A buff on
     * {@code es:max_health} shows up as more hearts; a body with no buff contributes nothing and so
     * needs no switch.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourMaxHealthBuffReachesMinecraft(GameTestHelper helper) {
        Fixture f = body(helper);
        assertEq(
                helper,
                "our ceiling starts agreeing with the body",
                20f,
                f.system.attribute(AttributeSets.MAX_HEALTH),
                EPS);
        assertTrue(
                helper,
                "and we have contributed nothing to it",
                !f.body().getAttribute(Attributes.MAX_HEALTH).hasModifier(VanillaAttributeBridge.ID));

        f.system.attributes().addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);

        assertEq(helper, "Minecraft sees thirty", 30f, f.body().getMaxHealth(), EPS);
        assertEq(
                helper,
                "as one modifier of ours",
                10f,
                (float) f.body()
                        .getAttribute(Attributes.MAX_HEALTH)
                        .getModifier(VanillaAttributeBridge.ID)
                        .amount(),
                EPS);

        // ⚠️⚠️⚠️ And it STAYS thirty. The reconcile runs every tick and reads Minecraft's ceiling
        // back into our base; reading the whole value rather than Minecraft's own base would fold
        // our own buff back in — 30, then 40, then 50, once a tick, for ever. A mutation survived
        // exactly this, because one frame after the modifier goes on the two readings agree.
        for (int i = 0; i < 3; i++) {
            frameThenTick(f.pig);
        }
        assertEq(helper, "and is still thirty three ticks later", 30f, f.body().getMaxHealth(), EPS);
        assertEq(
                helper,
                "with our base still Minecraft's own part",
                20f,
                f.system.attributes().base(AttributeSets.MAX_HEALTH),
                EPS);
        helper.succeed();
    }

    /** And it goes away with the buff, rather than being frozen at whatever was last pushed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourContributionLeavesWhenTheBuffDoes(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.attributes().addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);
        assertEq(helper, "thirty to begin with", 30f, f.body().getMaxHealth(), EPS);

        f.system.attributes().removeSource(7);

        assertEq(helper, "and twenty again once it is gone", 20f, f.body().getMaxHealth(), EPS);
        assertTrue(
                helper,
                "with nothing of ours left on it",
                !f.body().getAttribute(Attributes.MAX_HEALTH).hasModifier(VanillaAttributeBridge.ID));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Blocks per second here, blocks per tick there.</b> The one link with a scale on it, and
     * the one whose absence would look like "the speed attribute is broken" rather than like a unit
     * mistake — everything would be twenty times too fast.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourSpeedIsPerSecondAndMinecraftsIsPerTick(GameTestHelper helper) {
        Fixture f = body(helper);
        double before = f.body().getAttributeValue(Attributes.MOVEMENT_SPEED);

        f.system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, 2f);

        assertEq(
                helper,
                "two blocks a second is a tenth of a block a tick",
                0.1f,
                (float) (f.body().getAttributeValue(Attributes.MOVEMENT_SPEED) - before),
                1e-4f);
        helper.succeed();
    }
}
