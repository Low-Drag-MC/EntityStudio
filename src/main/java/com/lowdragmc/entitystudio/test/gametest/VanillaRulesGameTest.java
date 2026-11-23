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
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Minecraft's behaviours as dials the ability system owns — doc 33 §18.
 *
 * <p>Each rule is tested at 1 (untouched — the body behaves exactly like one with no ability system), at 0 (the
 * behaviour does not happen) and, where the arithmetic is visible, at a half. The third is the one that matters: a
 * dial that was secretly a boolean passes the first two and fails it, and "halve their armour for ten seconds" is what
 * an author wants to write.
 *
 * <p>World tests because armour reduction is {@code LivingEntity.actuallyHurt}'s, the invulnerability window is a field
 * on the entity, the attribute bridge pushes an {@code AttributeModifier} onto Minecraft's own map, and the point is
 * that {@code getHealth()} — the number a player sees — moves by what the dials said. A unit test can check only the
 * arithmetic.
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
        Executions.register(
                HALVE_EXECUTION,
                (context, output) -> output.add(
                        AttributeSets.DAMAGE, context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f) * 0.5f));
        Executions.register(
                DOUBLE_EXECUTION,
                (context, output) -> output.add(
                        AttributeSets.HEALING, context.setByCaller(IncomingHealingExecution.HEALING_CALLER, 0f) * 2f));
    }

    private record Fixture(Pig pig, AbilitySystemComponent system, Pig attacker) {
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
            AbilitySystemComponent system = withStamina(new AbilitySystemComponent());
            system.setIncomingDamageEffect(incomingEffect);
            if (!vanillaSet) {
                system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
            }
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        var attacker = pig(helper, new BlockPos(5, 2, 5));
        // One tick, because the bridge cannot install until the body is in a world — the
        // component is built before its entity exists, which is true of every prefab.
        frameThenTick(pig);
        return new Fixture(pig, system, attacker);
    }

    /**
     * A hit from a body, which is what a hit normally is. With an attacker on purpose: a hit with nobody on it is
     * {@code generic()}, and {@code minecraft:generic} is in the {@code bypasses_armor} tag — the first cut of the
     * armour tests hit with that, and "the dial at zero means all of it lands" passed against a build that did nothing.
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
     * The claim that makes the rest safe to ship: a body that has an ability system and has said nothing about any of
     * this behaves like a body that has none — armour reduces, the hurt cooldown eats the second hit, falling hurts.
     * Getting it wrong would leave every enchantment, potion and shield quietly doing nothing on any body with an
     * ability system.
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
     * And a body that was never granted the set at all. Every other test here has {@code es:vanilla}, granted by
     * default, so nothing else could tell "the dial is at one" from "there is no dial" — and they must not be the same:
     * a prefab written before any of this existed, or one whose author trimmed its attribute sets, would otherwise have
     * no armour, no shield, no absorption and no fall damage, with nothing saying why. A mutation making the missing
     * case read zero survived the rest of this file: the most dangerous line in the layer, and it is one ternary.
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

    /** A hit the world produced, worth what the author's effect says rather than what Minecraft said. */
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
     * A hit we worked out ourselves is not worked out twice. Our own damage path runs an execution and then hands the
     * answer to {@code hurt()}, which arrives at the very same bridge.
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
     * The whole point of the layer: a lasting gameplay effect turns a dial, the world behaves differently while it is
     * on, and when it comes off the world goes back. Nothing here knows about vanilla damage: it is a modifier on an
     * attribute, applied and removed by the same machinery as every other buff.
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
     * And at a half it takes off half as much: the assertion a boolean cannot pass, and the reason this layer is
     * attributes rather than switches.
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
     * At zero ticks, two hits in one tick both land. Minecraft's twenty are its rate limit for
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
     * The hurt sound is the struck body's to say — whatever struck it: Minecraft's whole for a body with no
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
     * The hurt tilt is the struck body's camera's to say (the user's ruling: not the ability system's) — whatever
     * struck it: Minecraft's whole for a body with no camera of ours, its camera's number for one with. What
     * the client's tilt is scaled by (GameRendererMixin).
     *
     * <p>Of the camera the body is looked through in the perspective asked about (doc 67): one worn for third person
     * says nothing in first, and the first-person one does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHurtTiltIsTheStruckBodysCameraToSay(GameTestHelper helper) {
        Fixture f = body(helper);
        ViewPerspective behind = ViewPerspective.THIRD_PERSON_BACK;
        assertEq(
                helper,
                "a body with nothing of ours: Minecraft's tilt",
                1f,
                CameraComponent.hurtTiltOf(f.attacker(), behind),
                0f);
        assertEq(
                helper,
                "a body with no camera: Minecraft's tilt",
                1f,
                CameraComponent.hurtTiltOf(f.body(), behind),
                0f);
        var camera = new CameraComponent();
        camera.hurtTilt = 0f;
        f.system().owner().addComponent(camera);
        assertEq(helper, "⭐ its camera's: none", 0f, CameraComponent.hurtTiltOf(f.body(), behind), 0f);
        camera.hurtTilt = 2f;
        assertEq(helper, "⭐ and twice Minecraft's", 2f, CameraComponent.hurtTiltOf(f.body(), behind), 0f);

        camera.perspective = PerspectiveFilter.THIRD_PERSON;
        ViewPerspective inside = ViewPerspective.FIRST_PERSON;
        assertEq(
                helper,
                "a third-person camera says nothing in first person: Minecraft's tilt",
                1f,
                CameraComponent.hurtTiltOf(f.body(), inside),
                0f);
        // on an object of its own, as a head's camera is: one camera to an object
        var firstPerson = new CameraComponent();
        firstPerson.perspective = PerspectiveFilter.FIRST_PERSON;
        firstPerson.hurtTilt = 0.5f;
        var head = new ESObject("Head");
        f.system().owner().addChild(head);
        head.addComponent(firstPerson);
        assertEq(helper, "⭐ the first-person one does", 0.5f, CameraComponent.hurtTiltOf(f.body(), inside), 0f);
        assertEq(
                helper,
                "⭐ and behind the body it is still the other",
                2f,
                CameraComponent.hurtTiltOf(f.body(), behind),
                0f);
        assertEq(
                helper,
                "with no camera on this side only a camera for any perspective answers",
                1f,
                CameraComponent.hurtTiltOf(f.body(), ViewPerspective.NONE),
                0f);

        // the first one, for any perspective, ahead of the first-person one in the tree: it covers what nothing else
        // is for, and stands aside for the one made for first person
        camera.perspective = PerspectiveFilter.ANY;
        assertEq(
                helper,
                "⭐ a camera for any perspective does not hide one made for first person",
                0.5f,
                CameraComponent.hurtTiltOf(f.body(), inside),
                0f);
        assertEq(
                helper,
                "⭐ and is the one for the perspective nothing else is for",
                2f,
                CameraComponent.hurtTiltOf(f.body(), behind),
                0f);
        assertEq(
                helper,
                "with no camera on this side it is the one that answers",
                2f,
                CameraComponent.hurtTiltOf(f.body(), ViewPerspective.NONE),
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
     * And at a half it moves half as far. The test above takes the "cancel outright" branch and never reaches the
     * arithmetic — a mutation that read the dial and then ignored it survived the rest of this file.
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
     * And at a half it costs half — feather fall and immunity are the same dial at two settings.
     *
     * <p>Thirteen blocks on purpose: vanilla's {@code calculateFallDamage} takes the ceiling of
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
        // A tick, and the asymmetry is real: damage has a Post event to mirror from and healing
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

    /** Dying tears the ability system down, once the author has ticked that box. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void dyingClearsTheEffectsWhenTheBoxIsTicked(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.setClearsOnDeath(true);
        f.system.applyEffectToSelf(EffectDef.builder("estest:a_buff")
                .lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());
        assertTrue(helper, "it is carrying something", !f.system.active().isEmpty());

        f.body().hurt(f.body().level().damageSources().generic(), 1000f);

        assertTrue(helper, "the body is dead", f.body().isDeadOrDying());
        assertTrue(helper, "and carrying nothing", f.system.active().isEmpty());
        assertTrue(helper, "and says so", f.system.hasTag(EsGameplayTags.STATE_DEAD));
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
        assertTrue(helper, "and says it is dead all the same", f.system.hasTag(EsGameplayTags.STATE_DEAD));
        helper.succeed();
    }

    // ---- our attributes, seen by Minecraft -----------------------------------------------------

    /**
     * Our ceiling drives Minecraft's, with nothing to declare: a buff on {@code es:max_health} shows up as more hearts;
     * a body with no buff contributes nothing and so needs no switch.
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

        // And it STAYS thirty. The reconcile runs every tick and reads Minecraft's ceiling back
        // into our base; reading the whole value, our own modifier included, would fold our buff
        // back in — 30, then 40, then 50, once a tick, for ever. A mutation survived exactly this,
        // because one frame after the modifier goes on the two readings agree.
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
     * Ours is a scale and so is what Minecraft is given: half of ours is half of Minecraft's movement speed, whatever its
     * own base and its other modifiers are; back to 1, nothing of ours is left on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourSpeedScalesMinecraftsMovementSpeed(GameTestHelper helper) {
        Fixture f = body(helper);
        // another mod's haste on the same attribute, which ours scales along with the rest
        f.body()
                .getAttribute(Attributes.MOVEMENT_SPEED)
                .addTransientModifier(new AttributeModifier(
                        ResourceLocation.fromNamespaceAndPath("estest", "haste"),
                        0.3,
                        AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        double before = f.body().getAttributeValue(Attributes.MOVEMENT_SPEED);

        f.system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        assertEq(
                helper,
                "⭐ a scale of 0.5 is half of Minecraft's speed",
                (float) before * 0.5f,
                (float) f.body().getAttributeValue(Attributes.MOVEMENT_SPEED),
                1e-4f);

        f.system.attributes().removeSource(7);
        assertEq(
                helper,
                "back to 1: Minecraft's own again",
                (float) before,
                (float) f.body().getAttributeValue(Attributes.MOVEMENT_SPEED),
                1e-4f);
        assertTrue(
                helper,
                "with nothing of ours left on it",
                !f.body().getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(VanillaAttributeBridge.ID));
        helper.succeed();
    }

    /**
     * An ability system switched off takes what it put on Minecraft's attributes with it — a slowed pig whose ability
     * system goes moves at its own speed again — and puts it back as it runs again.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemSwitchedOffTakesItsScalesOffMinecraft(GameTestHelper helper) {
        Fixture f = body(helper);
        double before = f.body().getAttributeValue(Attributes.MOVEMENT_SPEED);
        f.system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        f.system.attributes().addModifier(8, AttributeSets.JUMP_HEIGHT_SCALE, ModOp.ADD_BASE, 1f);
        assertTrue(
                helper,
                "slowed and jumping higher",
                f.body().getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(VanillaAttributeBridge.ID)
                        && f.body().getAttribute(Attributes.JUMP_STRENGTH).hasModifier(VanillaAttributeBridge.ID));

        f.system.setEnabled(false);
        assertTrue(
                helper,
                "⭐ off, nothing of ours on either",
                !f.body().getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(VanillaAttributeBridge.ID)
                        && !f.body().getAttribute(Attributes.JUMP_STRENGTH).hasModifier(VanillaAttributeBridge.ID));
        assertEq(
                helper,
                "its own speed",
                (float) before,
                (float) f.body().getAttributeValue(Attributes.MOVEMENT_SPEED),
                1e-4f);
        f.system.attributes().addModifier(9, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.1f);
        assertTrue(
                helper,
                "nor pushed while off",
                !f.body().getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(VanillaAttributeBridge.ID));

        f.system.setEnabled(true);
        frameThenTick(f.pig);
        assertEq(
                helper,
                "⭐ on again, slowed again, by all it has now",
                (float) before * 0.4f,
                (float) f.body().getAttributeValue(Attributes.MOVEMENT_SPEED),
                1e-4f);
        helper.succeed();
    }

    /**
     * Ours is a scale on how high Minecraft's jump rises: at 2 the pig, jumping as Minecraft jumps it, rises twice as
     * high as it did at 1 — measured, not worked out, so the drag Minecraft's fall has is in it; back to 1, nothing of
     * ours is left on its jump strength.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void ourJumpHeightScalesHowHighMinecraftJumps(GameTestHelper helper) {
        Fixture f = body(helper);
        double strength = f.body().getAttributeValue(Attributes.JUMP_STRENGTH);
        float plain = vanillaJumpRise(helper, f.pig);

        f.system.attributes().addModifier(7, AttributeSets.JUMP_HEIGHT_SCALE, ModOp.ADD_BASE, 1f);
        float doubled = vanillaJumpRise(helper, f.pig);
        EntityStudio.LOGGER.info("[es] vanilla jump height scale: plain {} against doubled {}", plain, doubled);
        assertTrue(helper, "it jumped at all: " + plain, plain > 1f);
        assertTrue(
                helper,
                "⭐ twice as high: plain " + plain + " against doubled " + doubled,
                Math.abs(doubled / plain - 2f) < 0.06f);

        f.system.attributes().removeSource(7);
        assertEq(
                helper,
                "back to 1: Minecraft's own strength again",
                (float) strength,
                (float) f.body().getAttributeValue(Attributes.JUMP_STRENGTH),
                1e-4f);
        assertTrue(
                helper,
                "with nothing of ours left on it",
                !f.body().getAttribute(Attributes.JUMP_STRENGTH).hasModifier(VanillaAttributeBridge.ID));
        helper.succeed();
    }

    /**
     * Jump Boost is Minecraft's own, added on top of the jump strength: at 2 a pig under it rises twice as high as it
     * did under it at 1; and the boost worn off while ours is at 2, it rises twice its plain jump — worked out again
     * as the boost went, not left at what it was.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void ourJumpHeightCountsJumpBoost(GameTestHelper helper) {
        Fixture f = body(helper);
        f.pig.addEffect(new MobEffectInstance(MobEffects.JUMP, 2000, 1));
        float boosted = vanillaJumpRise(helper, f.pig);

        f.system.attributes().addModifier(7, AttributeSets.JUMP_HEIGHT_SCALE, ModOp.ADD_BASE, 1f);
        float doubled = vanillaJumpRise(helper, f.pig);
        assertTrue(
                helper,
                "⭐ twice as high, boost and all: " + boosted + " against " + doubled,
                Math.abs(doubled / boosted - 2f) < 0.06f);

        f.pig.removeEffect(MobEffects.JUMP);
        // the tick the bridge looks again on
        frameThenTick(f.pig);
        float plainDoubled = vanillaJumpRise(helper, f.pig);
        assertTrue(
                helper,
                "⭐ the boost gone, twice the plain 1.2522: " + plainDoubled,
                Math.abs(plainDoubled - 2f * 1.2522f) < 0.06f);
        helper.succeed();
    }

    /** How far {@code pig} rises in one jump Minecraft makes for it, from the ground it stands on, and lands again. */
    private static float vanillaJumpRise(GameTestHelper helper, Pig pig) {
        for (int i = 0; i < 40 && !pig.onGround(); i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "standing before it jumps", pig.onGround());
        double ground = pig.getY();
        double top = ground;
        pig.getJumpControl().jump();
        for (int i = 0; i < 40; i++) {
            frameThenTick(pig);
            top = Math.max(top, pig.getY());
        }
        return (float) (top - ground);
    }
}
