package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaTakeover;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.IncomingHealingExecution;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.VanillaArmorExecution;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.combat.DamageSources;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>Taking Minecraft's behaviours over</b> — doc 33 §18, and the half of the damage pipeline that
 * runs the other way: a hit the <i>world</i> produced, decided by the author's numbers.
 *
 * <h2>⚠️ Why every one of these is a world test</h2>
 *
 * <p>Because every one of them is about something that only exists in a world. Armour reduction is
 * {@code LivingEntity.actuallyHurt}'s, the invulnerability window is a field on the entity, the
 * attribute bridge pushes an {@code AttributeModifier} onto Minecraft's own attribute map, and the
 * whole point of the exercise is that {@code getHealth()} — the number a player can see — moves by
 * what our formula said. A unit test can check the arithmetic and cannot check any of that.
 *
 * <h2>⚠️⚠️ Each test turns on exactly the switches it is about</h2>
 *
 * <p>Nothing is taken over by default, and these read as the documentation of what each switch
 * does. A test that turned them all on would pass for a build where they were one switch.
 */
@GameTestHolder(EntityStudio.MODID)
public class VanillaTakeoverGameTest {

    private static final float EPS = 1e-4f;
    /** An incoming-damage effect whose execution is Minecraft's own armour curve. */
    private static final String ARMOUR_EFFECT = "estest:incoming_with_armour";
    /** One that halves whatever it is handed, so "our formula decided" has an unmistakable reading. */
    private static final String HALVING_EFFECT = "estest:incoming_halved";
    private static final String HALVE_EXECUTION = "estest:halve";
    /** An effect that writes no damage at all, for "an author's mistake does not delete the hit". */
    private static final String MEND_EFFECT = "estest:mend_four";
    /** An incoming-healing effect that doubles what Minecraft offered. */
    private static final String DOUBLING_EFFECT = "estest:incoming_doubled";
    private static final String DOUBLE_EXECUTION = "estest:double_healing";

    static {
        Executions.define(HALVE_EXECUTION, (context, output) ->
                output.add(AttributeSets.DAMAGE, context.setByCaller(DamageExecution.DAMAGE_CALLER, 0f) * 0.5f));
        Executions.define(DOUBLE_EXECUTION, (context, output) -> output.add(AttributeSets.HEALING,
                context.setByCaller(IncomingHealingExecution.HEALING_CALLER, 0f) * 2f));
    }

    private record Fixture(net.minecraft.world.entity.animal.Pig pig, AbilitySystemComponent system,
                           net.minecraft.world.entity.animal.Pig attacker) {
        LivingEntity body() {
            return pig;
        }

        float health() {
            return pig.getHealth();
        }
    }

    private static Fixture body(GameTestHelper helper, VanillaTakeover... takeover) {
        return body(helper, "", takeover);
    }

    private static Fixture body(GameTestHelper helper, String incomingEffect, VanillaTakeover... takeover) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case ARMOUR_EFFECT -> EffectDef.builder(ARMOUR_EFFECT).execution(VanillaArmorExecution.ID).build();
            case HALVING_EFFECT -> EffectDef.builder(HALVING_EFFECT).execution(HALVE_EXECUTION).build();
            case MEND_EFFECT -> EffectDef.instant(MEND_EFFECT,
                    EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, 4f));
            case DOUBLING_EFFECT -> EffectDef.builder(DOUBLING_EFFECT).execution(DOUBLE_EXECUTION).build();
            default -> null;
        });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setVanillaTakeover(List.of(takeover));
            system.setIncomingDamageEffect(incomingEffect);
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
     * <p>⚠️⚠️⚠️ <b>With an attacker, and that is not decoration.</b> A sourceless
     * {@link DamageSources#of} is {@code generic()}, and {@code minecraft:generic} is in the
     * {@code bypasses_armor} tag — so the first cut of the armour tests below hit with something
     * armour was never going to stop, and "taking armour over means all of it lands" passed against
     * a build that did nothing. The pair that has to exist is "armour reduced it" / "armour did not",
     * and only a hit armour applies to can tell them apart.
     */
    private static void hurtBy(Fixture f, float amount) {
        f.body().invulnerableTime = 0;
        f.body().hurt(DamageSources.of(f.body().level(), f.attacker, ""), amount);
    }

    // ---- the number -------------------------------------------------------------------------

    /**
     * ⭐ <b>The exit gate.</b> A hit the world produced, worth what the author's effect says rather
     * than what Minecraft said.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourEffectDecidesWhatAVanillaHitIsWorth(GameTestHelper helper) {
        Fixture f = body(helper, HALVING_EFFECT, VanillaTakeover.INCOMING_DAMAGE);
        float before = f.health();

        hurtBy(f, 6f);

        assertEq(helper, "the hit was halved by our effect", 3f, before - f.health(), EPS);
        assertEq(helper, "and our reading agrees with the health bar", f.health(),
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ The pair that makes the one above mean something: <b>without</b> the switch, the same hit
     * is Minecraft's. A build that ran the effect unconditionally would pass the first and fail this.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutTheSwitchTheHitIsStillMinecrafts(GameTestHelper helper) {
        Fixture f = body(helper, HALVING_EFFECT);
        float before = f.health();

        hurtBy(f, 6f);

        assertEq(helper, "all six landed", 6f, before - f.health(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A hit we worked out ourselves is not worked out twice.</b> Our own damage path runs an
     * execution and then hands the answer to {@code hurt()} — which arrives at the very same bridge.
     * Recognised by the identity of its damage source and passed through; without that, the victim's
     * armour comes off a number it has already come off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitWeWorkedOutOurselvesIsNotWorkedOutTwice(GameTestHelper helper) {
        Fixture f = body(helper, HALVING_EFFECT, VanillaTakeover.INCOMING_DAMAGE);
        float before = f.health();

        // the effect layer's own path: eight damage, straight into hurt()
        f.system.damage(8f, EffectSpec.of(EffectDef.instant("estest:direct")));

        assertEq(helper, "all eight landed, not four", 8f, before - f.health(), EPS);
        helper.succeed();
    }

    /**
     * An effect that writes no damage leaves the hit alone rather than silently deleting it.
     *
     * <p>⚠️ "Nothing hurts me any more, and nothing said why" is the failure this refuses to have.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectThatWritesNoDamageLeavesTheHitAlone(GameTestHelper helper) {
        Fixture f = body(helper, MEND_EFFECT, VanillaTakeover.INCOMING_DAMAGE);
        float before = f.health();

        hurtBy(f, 5f);

        assertEq(helper, "Minecraft's number stood", 5f, before - f.health(), EPS);
        helper.succeed();
    }

    // ---- the mitigations --------------------------------------------------------------------

    /**
     * ⭐ <b>Minecraft's armour stops reducing.</b> Twenty armour normally soaks most of a hit; with
     * the switch on, all of it lands, because {@code es:armor} is expected to do that job instead.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingArmourOverStopsMinecraftReducing(GameTestHelper helper) {
        Fixture armoured = body(helper, VanillaTakeover.ARMOR);
        armoured.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);
        float before = armoured.health();

        hurtBy(armoured, 8f);

        assertEq(helper, "the armour did not stop any of it", 8f, before - armoured.health(), EPS);
        helper.succeed();
    }

    /** The pair: the same armour, the same hit, the switch off — Minecraft reduces it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutTheSwitchMinecraftsArmourStillReduces(GameTestHelper helper) {
        Fixture armoured = body(helper);
        armoured.body().getAttribute(Attributes.ARMOR).setBaseValue(20d);
        float before = armoured.health();

        hurtBy(armoured, 8f);

        float lost = before - armoured.health();
        assertTrue(helper, "the armour stopped some of it, and it was " + lost, lost < 8f - EPS);
        assertEq(helper, "by Minecraft's own curve", VanillaArmorExecution.afterArmor(8f, 20f, 0f), lost, 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Two hits in one tick both land.</b> Minecraft's twenty ticks of invulnerability are
     * its rate limit for its own melee; a body whose pacing is ability cooldowns has its own, and
     * two stacked means the second silently does nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingTheHurtCooldownOverLetsASecondHitLand(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.HURT_COOLDOWN);
        float before = f.health();

        // ⚠️ Not through hurtBy: that zeroes the timer itself, which is the very thing under test.
        f.body().hurt(DamageSources.of(f.body().level(), f.attacker, ""), 3f);
        f.body().hurt(DamageSources.of(f.body().level(), f.attacker, ""), 3f);

        assertEq(helper, "both threes landed", 6f, before - f.health(), EPS);
        helper.succeed();
    }

    /** The pair: without it, Minecraft eats the second hit and says nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutItMinecraftEatsTheSecondHit(GameTestHelper helper) {
        Fixture f = body(helper);
        float before = f.health();

        f.body().hurt(DamageSources.of(f.body().level(), f.attacker, ""), 3f);
        f.body().hurt(DamageSources.of(f.body().level(), f.attacker, ""), 3f);

        assertEq(helper, "only one of them landed", 3f, before - f.health(), EPS);
        helper.succeed();
    }

    // ---- the attribute bridge ----------------------------------------------------------------

    /**
     * ⭐ <b>Our ceiling drives Minecraft's.</b> A buff on {@code es:max_health} shows up as more
     * hearts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourMaxHealthDrivesMinecrafts(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.MAX_HEALTH);
        assertEq(helper, "and starts agreeing with the body", 20f,
                f.system.attribute(AttributeSets.MAX_HEALTH), EPS);

        f.system.attributes().addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);

        assertEq(helper, "Minecraft sees thirty", 30f, f.body().getMaxHealth(), EPS);
        assertEq(helper, "as one modifier of ours", 10f, (float) f.body()
                .getAttribute(Attributes.MAX_HEALTH).getModifier(VanillaAttributeBridge.ID).amount(), EPS);

        // ⚠️⚠️⚠️ And it STAYS thirty. The reconcile runs every tick and reads Minecraft's ceiling
        // back into our base; if it read the whole value rather than Minecraft's own part it would
        // fold our own buff back in — 30, then 40, then 50, once a tick, for ever. A mutation
        // survived exactly this until the assertion below existed, because one frame after the
        // modifier goes on, the two readings are still identical.
        for (int i = 0; i < 3; i++) {
            frameThenTick(f.pig);
        }
        assertEq(helper, "and is still thirty three ticks later", 30f, f.body().getMaxHealth(), EPS);
        assertEq(helper, "with our base still Minecraft's own part", 20f,
                f.system.attributes().base(AttributeSets.MAX_HEALTH), EPS);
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
        Fixture f = body(helper, VanillaTakeover.MOVE_SPEED);
        double before = f.body().getAttributeValue(Attributes.MOVEMENT_SPEED);

        f.system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, 2f);

        assertEq(helper, "two blocks a second is a tenth of a block a tick", 0.1f,
                (float) (f.body().getAttributeValue(Attributes.MOVEMENT_SPEED) - before), 1e-4f);
        helper.succeed();
    }

    /**
     * ⚠️ Turning a switch off takes our modifier back off. Without this, "I turned it off and nothing
     * changed" is a true bug report.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void turningATakeoverOffTakesOurModifierWithIt(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.MAX_HEALTH);
        f.system.attributes().addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);
        assertEq(helper, "thirty to begin with", 30f, f.body().getMaxHealth(), EPS);

        f.system.setVanillaTakeover(List.of());

        assertEq(helper, "and twenty again once it is ours no longer", 20f, f.body().getMaxHealth(), EPS);
        helper.succeed();
    }

    // ---- the rest of the sequence -------------------------------------------------------------

    /**
     * Healing, run through our effect the same way damage is.
     *
     * <p>⚠️⚠️ The first cut of this switch only round-tripped the number through the scratchpad and
     * back, with nothing able to change it on the way — a switch that did nothing. It runs an effect
     * now, for the same reason and through the same machinery as damage: the author writes one kind
     * of thing whichever direction the health is moving.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingHealingOverRunsItThroughOurEffect(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.HEALING);
        f.system.setIncomingHealingEffect(DOUBLING_EFFECT);
        f.body().setHealth(6f);

        f.body().heal(4f);

        assertEq(helper, "four became eight", 14f, f.health(), EPS);
        // ⚠️ A tick, and the asymmetry is real: damage has a Post event to mirror from and healing
        // has none, so a heal Minecraft caused reaches our reading on the next reconcile rather than
        // immediately. Asserted here so that the latency is a stated property and not a surprise.
        frameThenTick(f.pig);
        assertEq(helper, "and our reading catches up on the next tick", 14f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /** The pair: without the switch, Minecraft's four is Minecraft's four. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutTheSwitchTheHealIsStillMinecrafts(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.setIncomingHealingEffect(DOUBLING_EFFECT);
        f.body().setHealth(6f);

        f.body().heal(4f);

        assertEq(helper, "four stayed four", 10f, f.health(), EPS);
        helper.succeed();
    }

    /** Knockback, scaled by an attribute an effect can move. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourKnockbackResistanceStopsTheShove(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.KNOCKBACK);
        f.system.attributes().setBase(AttributeSets.KNOCKBACK_RESISTANCE, 1f);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;

        f.body().knockback(1.0, 1.0, 0.0);

        assertEq(helper, "it did not move", 0f, (float) f.body().getDeltaMovement().horizontalDistance(), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Half resistance is half the shove.</b> The test above it sets the attribute to one,
     * which takes the "cancel it outright" branch and never reaches the arithmetic — a mutation that
     * read the resistance and then ignored it survived the whole file. Partial resistance is the
     * case the line actually exists for, and it is also the case an author will write.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void halfResistanceIsHalfTheShove(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.KNOCKBACK);
        f.system.attributes().setBase(AttributeSets.KNOCKBACK_RESISTANCE, 0f);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;
        f.body().knockback(1.0, 1.0, 0.0);
        double full = f.body().getDeltaMovement().horizontalDistance();

        f.system.attributes().setBase(AttributeSets.KNOCKBACK_RESISTANCE, 0.5f);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;
        f.body().knockback(1.0, 1.0, 0.0);
        double halved = f.body().getDeltaMovement().horizontalDistance();

        assertTrue(helper, "the unresisted shove moved it", full > 1e-3);
        assertEq(helper, "and half resistance halved it", (float) (full * 0.5), (float) halved, 1e-3f);
        helper.succeed();
    }

    /** The pair, so that "it did not move" is not simply what a pig does. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutItTheShoveLands(GameTestHelper helper) {
        Fixture f = body(helper);
        f.body().setDeltaMovement(0, 0, 0);
        f.body().hasImpulse = false;

        f.body().knockback(1.0, 1.0, 0.0);

        assertTrue(helper, "it moved", f.body().getDeltaMovement().horizontalDistance() > 1e-3);
        helper.succeed();
    }

    /** Dying tears the ability system down, once the author has said it should. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void dyingClearsTheEffectsAndMarksTheBody(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.DEATH_CLEANUP);
        f.system.applyEffectToSelf(EffectDef.builder("estest:a_buff").lasting(60f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f)).build());
        assertTrue(helper, "it is carrying something", !f.system.active().isEmpty());

        f.body().hurt(DamageSources.of(f.body().level(), null, ""), 1000f);

        assertTrue(helper, "the body is dead", f.body().isDeadOrDying());
        assertTrue(helper, "and carrying nothing", f.system.active().isEmpty());
        assertTrue(helper, "and says so",
                f.system.hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(
                        AbilitySystemComponent.DEAD_TAG)));
        helper.succeed();
    }

    /** Falling stops hurting, so that an author's own fall rule is the only one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingFallDamageOverStopsMinecraftsFall(GameTestHelper helper) {
        Fixture f = body(helper, VanillaTakeover.FALL_DAMAGE);
        float before = f.health();

        f.body().causeFallDamage(12f, 1f, DamageSources.of(f.body().level(), null, ""));

        assertEq(helper, "the landing cost nothing", before, f.health(), EPS);
        helper.succeed();
    }
}
