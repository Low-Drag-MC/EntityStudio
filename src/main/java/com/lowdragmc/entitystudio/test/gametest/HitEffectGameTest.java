package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.HitPayload;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.Map;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>A swing that applies a gameplay effect</b> — doc 33 §21.
 *
 * <p>The window names an effect; the hit <i>is</i> that effect. No graph, no {@code Apply Damage}
 * node, no number typed twice.
 *
 * <h2>⚠️ What is being tested, and where the seam is</h2>
 *
 * <p>The hits are <b>delivered through {@code HitEvents.sinkFor}</b> rather than produced by a real
 * sweep. That is deliberate and it is not a shortcut: the sink is exactly what an attack window
 * calls, and going through it proves the thing a hand-written call could not — that the ability
 * system is <b>found as a {@code HitReceiver} on the attacker's tree</b>. Whether a sweep finds the
 * right bodies is {@code AttackWindowGameTest}'s question and is answered there against a real
 * blade; re-deriving that scene here would test the sweep twice and this once.
 */
@GameTestHolder(EntityStudio.MODID)
public class HitEffectGameTest {

    private static final float EPS = 1e-4f;
    private static final String STRIKE = "estest:hit_strike";
    private static final String IGNITE = "estest:hit_ignite";
    private static final String BURNING = "state.burning";
    /** Lasting <i>and</i> periodic — what a plain body had no way to hold. */
    private static final String PLAGUE = "estest:hit_plague";
    /** Damage plus a shove of its own. */
    private static final String SHOVE = "estest:hit_shove";
    /** Damage and explicitly no shove — a stab that plants them. */
    private static final String PLANTED = "estest:hit_planted";
    /** One whose shove comes off the window's payload, like its damage. */
    private static final String CALLED_SHOVE = "estest:hit_called_shove";

    /** The whole content of a melee effect: run the shipped formula. */
    private static EffectDef strike() {
        return EffectDef.builder(STRIKE).execution(DamageExecution.ID).build();
    }

    /** ⚠️ A plain modifier on the meta attribute: an effect does not need a formula to say this. */
    private static EffectDef withShove(String id, float shove) {
        return EffectDef.builder(id)
                .execution(DamageExecution.ID)
                .modifier(com.lowdragmc.entitystudio.core.effects.EffectModifier.of(
                        AttributeSets.KNOCKBACK,
                        com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE, shove))
                .build();
    }

    /** The same, reading the window's {@code shove} row instead of a constant. */
    private static EffectDef calledShove() {
        return EffectDef.builder(CALLED_SHOVE)
                .execution(DamageExecution.ID)
                .modifier(com.lowdragmc.entitystudio.core.effects.EffectModifier.of(
                        AttributeSets.KNOCKBACK,
                        com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE,
                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.setByCaller("shove")))
                .build();
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE).lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .build();
    }

    /** Lasting and periodic: one health a second, the shape a plain body could not hold. */
    private static EffectDef plague() {
        return EffectDef.builder(PLAGUE).lasting(30f).every(1f, false)
                .modifier(com.lowdragmc.entitystudio.core.effects.EffectModifier.of(
                        AttributeSets.HEALTH, com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE, -1f))
                .build();
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, AbilitySystemComponent system,
                           com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance tree) {
    }

    private static Fixture attacker(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case STRIKE -> strike();
            case IGNITE -> ignite();
            case PLAGUE -> plague();
            case SHOVE -> withShove(SHOVE, 1.2f);
            case PLANTED -> withShove(PLANTED, 0f);
            case CALLED_SHOVE -> calledShove();
            default -> null;
        });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets,
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** A body to be hit, with an ability system and no library of its own. */
    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** A hit as an attack window produces one, carrying {@code payload}. */
    private static Hit hit(Fixture from, Fixture on, HitPayload payload) {
        return new Hit(from.pig, from.tree, null, "", on.pig, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                payload, payload.tag(), 1, 0, true, true);
    }

    /** Delivers it the way an attack window does — through the attacker's tree. */
    private static void land(Fixture from, Hit hit) {
        HitEvents.sinkFor(from.tree).onHit(hit);
    }

    /**
     * ⭐ <b>The exit gate.</b> A window that names an effect applies it, and the payload's numbers
     * are what the formula reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowThatNamesAnEffectAppliesIt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        float before = ((LivingEntity) victim.pig).getHealth();

        // ⚠️ damage=7 comes off the WINDOW's payload, which is how one effect asset serves a light
        // swing and a heavy one — the shipped formula reads the caller's number before it falls back
        // to the attacker's attack power.
        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7"))));

        assertEq(helper, "seven minus the victim's armour reached the health bar", 5f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ The pair: a window with <b>no</b> effect named still delivers its hit and applies nothing.
     * Both shapes are ordinary — a hit that opens a parry window does not want an effect.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowWithNoEffectAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", "", Map.of(DamageExecution.DAMAGE_CALLER, "7"))));

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Resolved in the attacker's library, which it is by construction.</b> The victim here
     * has no library at all — a mob from another mod — and the attack still exists. This is the M2 /
     * M3a / M3c bug ("who you hit decides whether your attack exists") in the one place it cannot be
     * written, because {@code sinkFor} finds the receivers on the <i>attacking</i> tree.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEffectComesOutOfTheAttackersLibrary(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        assertTrue(helper, "the victim's library has no idea what this effect is",
                victim.tree.assets().effect(STRIKE) == null);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "4"))));

        assertEq(helper, "and the attack happened anyway", 4f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /** And everything else an effect does comes with it — here, a tag the effect grants. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHitBringsTheWholeEffectNotJustItsNumber(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);

        land(attacker, hit(attacker, victim, new HitPayload("Slash", IGNITE, Map.of())));

        assertTrue(helper, "the effect's tag is on the victim",
                victim.system.ownedTags().hasTag(GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A hit that is not the authority's applies nothing.</b> Both sides run the sweep —
     * that is how a client can draw its own swing without waiting for a round trip — so the hit
     * arrives twice and only one of them is allowed to change anything. Without the gate a
     * single-player swing applies its effect <b>twice</b>, and in multiplayer a client applies
     * effects at all.
     *
     * <p>⚠️ The flag on the hit is the half a test can reach: {@code isAuthority()} is always true on
     * a GameTest server, so the other half needs a body that declares itself a client — which is
     * {@code AbilityGameTest}'s trick and is not worth a second fixture here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitThatIsNotTheAuthoritysAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        Hit fromAClient = new Hit(attacker.pig, attacker.tree, null, "", victim.pig, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7")),
                "Slash", 1, 0, true, false);
        land(attacker, fromAClient);

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A zombie takes it too.</b> Almost nothing a character fights in Minecraft has an
     * ability system, so an effect-on-hit that only worked against other authored characters would
     * be a feature that looks broken the first time anybody swings at something.
     *
     * <p>⚠️⚠️ And the formula reads the <b>vanilla</b> body's real numbers: this pig is wearing
     * armour, and the shipped formula's {@code es:armor} capture has to find it rather than a
     * default of zero — see {@code PlainBodyTarget}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoAbilitySystemTakesTheEffectToo(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        plain.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(3d);
        float before = plain.getHealth();

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "9")),
                "Slash", 1, 0, true, true));

        assertEq(helper, "nine minus the zombie's own three", 6f, before - plain.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A lasting effect on a plain body parks and is held.</b> The per-hit target is thrown
     * away with the hit, so for one round this was refused with a warning — which meant a
     * damage-over-time authored in this system worked against authored characters and did nothing at
     * all to every mob in the game. {@code PlainBodyEffects} is what holds it now.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLastingEffectOnAPlainBodyIsHeld(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", IGNITE, Map.of()), "Slash", 1, 0, true, true));

        var parked = PlainBodyEffects.of(plain);
        assertTrue(helper, "the pig is carrying it", parked != null);
        assertTrue(helper, "and it is burning", parked.ownedTags().hasTag(GameplayTag.of(BURNING)));
        assertEq(helper, "one effect on it", 1, parked.active().size());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>And it goes when it is over</b>, taking its entry with it. A parked body that outlived
     * its effects would be a mob permanently marked by a plague that has ended, and — because the
     * table is static and keyed by level — a slow leak of every mob anything ever poisoned.
     *
     * <p>Thirty seconds of {@code IGNITE} is too long to sit through, so the clock is driven rather
     * than waited on: {@link PlainBodyEffects#tick} is the same call the level tick makes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedEffectLetsGoWhenItExpires(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", IGNITE, Map.of()), "Slash", 1, 0, true, true));
        assertTrue(helper, "parked", PlainBodyEffects.of(plain) != null);

        // 30 s at a twentieth of a second each, and one more to notice
        for (int tick = 0; tick <= 601; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }

        assertTrue(helper, "this body is parked no longer", PlainBodyEffects.of(plain) == null);
        assertTrue(helper, "and not burning", !PlainBodyEffects.hasTag(plain, GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A parked body re-reads Minecraft's numbers every tick.</b> They were read once at
     * construction because a per-hit target lives for one hit; a parked one outlives the hit, and
     * everything else in the world goes on moving the health bar underneath it — vanilla regen, an
     * arrow, another mob. A formula capturing {@code es:health} would otherwise compute every bite
     * of a six-second plague against the health the body had when it landed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedBodyReadsTheLiveNumbers(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", IGNITE, Map.of()), "Slash", 1, 0, true, true));
        var parked = PlainBodyEffects.of(plain);
        assertTrue(helper, "parked", parked != null);

        // something else entirely takes it down — nothing here was told
        plain.setHealth(7f);
        PlainBodyEffects.tick(helper.getLevel());

        assertEq(helper, "the parked body knows", 7f,
                parked.attributes().current(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A body that dies takes its entry with it.</b> The sweep asks the entity, not the level:
     * an entity that is merely untracked (its chunk unloaded) is alive and coming back, and dropping
     * its poison there would cure it by walking away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDeadBodyIsForgotten(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        // ⚠️ Relative, because the table is per LEVEL and every test in this file shares one. An
        // absolute count reads whatever the neighbours happen to have parked.
        int before = PlainBodyEffects.count(helper.getLevel());

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", IGNITE, Map.of()), "Slash", 1, 0, true, true));
        assertEq(helper, "parked", before + 1, PlainBodyEffects.count(helper.getLevel()));

        plain.discard();
        PlainBodyEffects.tick(helper.getLevel());

        assertTrue(helper, "forgotten", PlainBodyEffects.of(plain) == null);
        assertEq(helper, "and the table is back where it was", before,
                PlainBodyEffects.count(helper.getLevel()));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The bite lands again, and again</b> — the reading a lasting effect exists for, and the
     * one an instant effect of the same total could fake. Health has to fall a <i>second</i> time,
     * with nothing else happening in between.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPeriodicEffectKeepsBitingAPlainBody(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        float before = plain.getHealth();

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", PLAGUE, Map.of()), "Slash", 1, 0, true, true));

        // a second and a bit, so the bite at one second has certainly landed
        for (int tick = 0; tick < 21; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        float afterOne = plain.getHealth();
        assertTrue(helper, "the first bite landed: " + before + " -> " + afterOne, afterOne < before - 0.01f);

        for (int tick = 0; tick < 21; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        assertTrue(helper, "and a second one: " + afterOne + " -> " + plain.getHealth(),
                plain.getHealth() < afterOne - 0.01f);
        helper.succeed();
    }

    /**
     * ⚠️ A hit on a body with no ability system is ordinary — most things in Minecraft have none —
     * and must not throw or warn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitOnSomethingThatIsNotABodyIsQuiet(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        // ⚠️ An arrow, on purpose: it is an Entity and not a LivingEntity, so it has no health, no
        // attributes and nothing for an effect to be about. A window sweeping through one is
        // ordinary, and the answer is to do nothing rather than to reach for numbers it has not got.
        var arrow = helper.spawn(net.minecraft.world.entity.EntityType.ARROW, new BlockPos(5, 2, 5));

        land(attacker, new Hit(attacker.pig, attacker.tree, null, "", arrow, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "9")),
                "Slash", 1, 0, true, true));

        assertTrue(helper, "it is still there and nothing threw", arrow.isAlive());
        helper.succeed();
    }

    // ---- knockback: the author says what the shove is, and vanilla's does not also happen -------

    /** How far a hit threw it, horizontally. */
    private static float shove(Fixture f) {
        return (float) ((LivingEntity) f.pig).getDeltaMovement().horizontalDistance();
    }

    private static void still(Fixture f) {
        f.pig.setDeltaMovement(0, 0, 0);
        f.pig.hasImpulse = false;
    }

    /**
     * The baseline: an effect that says nothing about knockback leaves Minecraft's alone, and
     * Minecraft's melee is {@code 0.4}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitThatSaysNothingKeepsMinecraftsShove(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "3"))));

        assertEq(helper, "vanilla's own four tenths", 0.4f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Saying what the shove is replaces Minecraft's, it does not add to it.</b>
     *
     * <p>⚠️⚠️ This is the assertion that matters: {@code hurt()} applies {@code 0.4} of its own on
     * the way through, so an implementation that merely added ours would read {@code 1.6} here. It
     * reads {@code 1.2}, which is what the author asked for and nothing else.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatTheEffectSaysTheShoveIsReplacesMinecrafts(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", SHOVE, Map.of(DamageExecution.DAMAGE_CALLER, "3"))));

        assertEq(helper, "exactly what was asked for, not that plus vanilla's", 1.2f,
                shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>And zero means zero.</b> Without the replace rule there is no number at all that
     * means "do not move them" — which is the whole reason this is not simply an extra shove.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectCanSayThatAHitDoesNotShoveAtAll(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", PLANTED, Map.of(DamageExecution.DAMAGE_CALLER, "3"))));

        assertEq(helper, "it did not move", 0f, shove(victim), 1e-3f);
        assertEq(helper, "and still took the hit", 3f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ And the shove is a number an author can put on the window, like the damage — so one effect
     * asset serves a light swing and a heavy one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWindowCanSayHowHardItShoves(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);

        land(attacker, hit(attacker, victim, new HitPayload("Slash", CALLED_SHOVE,
                Map.of(DamageExecution.DAMAGE_CALLER, "3", "shove", "0.9"))));

        assertEq(helper, "the window's own number", 0.9f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>And the marker is put down again.</b> A body shoved by one of our hits must still be
     * shoved by the next ordinary one — leaving "the author has an opinion" set would silently make
     * it immovable for ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theNextOrdinaryShoveStillWorks(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);
        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", PLANTED, Map.of(DamageExecution.DAMAGE_CALLER, "1"))));
        assertEq(helper, "that one did not move it", 0f, shove(victim), 1e-3f);

        still(victim);
        ((LivingEntity) victim.pig).knockback(0.5, 1, 0);

        assertEq(helper, "and the next one does", 0.5f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The author's choice reaches the hit.</b> The one link between "picked an effect in the
     * Details pane" and "the hit applies one" — a window that dropped it would land hits that did
     * nothing, and nothing else in this file would notice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatTheWindowWasGivenIsWhatItsHitsCarry(GameTestHelper helper) {
        AttackNotify notify = new AttackNotify("Slash");
        notify.setEffect(STRIKE);
        notify.setPayload("damage", "3");

        HitPayload payload = notify.payloadFor();

        assertTrue(helper, "the payload names the effect", STRIKE.equals(payload.effect()));
        assertTrue(helper, "and says it has one", payload.hasEffect());
        assertEq(helper, "and carries the author's rows", 3f, payload.number("damage", -1f), EPS);
        assertTrue(helper, "and keeps the window's name", "Slash".equals(payload.tag()));
        helper.succeed();
    }

    /** ⚠️ Only numbers become set-by-caller values; a word is a word and must not become zero. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWordInThePayloadDoesNotBecomeANumber(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        float before = ((LivingEntity) victim.pig).getHealth();

        // ⚠️ "damage" is not a number here. If it became 0 the formula would read 0 and the hit
        // would vanish; it must fall back to the attacker's attack power instead.
        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "heavy"))));

        assertEq(helper, "it fell back to attack power", 6f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    // ---- both sides of a hit (doc 41 §6.3) ----

    /**
     * ⭐⭐⭐ <b>Both sides hear a hit, attacker first, and the defender before the window's effect
     * lands</b>.
     *
     * <p>⚠️⚠️ The ordering is the feature, not a detail: a defender told <i>after</i> the damage could
     * react to a hit and never do anything about it — a parry that grants a guard tag in
     * {@code On Take Hit} has to be in place before the effect checks its requirements. So the
     * defender's reading is its own health <b>at the moment it was told</b>, which must be the health
     * from before the swing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDefenderHearsTheHitBeforeTheWindowsEffectLands(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        LivingEntity body = (LivingEntity) victim.pig;
        float before = body.getHealth();
        java.util.List<String> order = new java.util.ArrayList<>();
        float[] healthWhenTold = {Float.NaN};
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker.pig).onHit(h -> order.add("attacker"));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim.pig).onTakeHit(h -> {
            order.add("defender");
            healthWhenTold[0] = body.getHealth();
        });
        try {
            land(attacker, hit(attacker, victim,
                    new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7"))));
        } finally {
            dealt.close();
            taken.close();
        }
        assertEq(helper, "the attacker's side first, then the defender's", java.util.List.of("attacker", "defender"), order);
        assertEq(helper, "the defender was told before the effect took anything", before, healthWhenTold[0], EPS);
        assertTrue(helper, "and the effect did land afterwards", body.getHealth() < before);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The attacker hears the damage it dealt</b> — Unreal's {@code OnInstigatedAnyDamage}
     * ({@code Actor.cpp:3476}) — and the victim hears it arrive, with the same number.
     *
     * <p>⚠️ A hit is not damage: the attacker already heard its hit, and until now never how much of it
     * got through the armour — which is what life steal and a combo meter need.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAttackerHearsTheDamageItDealt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        java.util.List<String> heard = new java.util.ArrayList<>();
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker.pig).onInstigatedAnyDamage(
                info -> heard.add("dealt " + info.amount() + " to " + info.victim().getId()));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim.pig).onAnyDamage(
                info -> heard.add("took " + info.amount() + " from " + (info.attacker() == null ? "?" : info.attacker().getId())));
        try {
            land(attacker, hit(attacker, victim,
                    new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7"))));
        } finally {
            dealt.close();
            taken.close();
        }
        assertEq(helper, "the victim heard it arrive, then the attacker heard it dealt — the same five",
                java.util.List.of("took 5.0 from " + attacker.pig.getId(), "dealt 5.0 to " + victim.pig.getId()), heard);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Damage none of which got through tells nobody</b> — Unreal's {@code if (ActualDamage != 0.f)}
     * ({@code Actor.cpp:3470}). Minecraft posts its own event for a hit its absorption hearts took all
     * of, and a hit reaction playing on that is a flinch at nothing.
     *
     * <p>The same two bodies are hurt again once the hearts are gone, so the silence is the zero's and
     * not a pipeline that tells nobody anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageNoneOfWhichGotThroughTellsNobody(GameTestHelper helper) {
        buildFloor(helper);
        var attacker = pig(helper, new BlockPos(1, 2, 1));
        var victim = pig(helper, new BlockPos(3, 2, 3));
        var maxAbsorption = victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_ABSORPTION);
        assertTrue(helper, "a pig can hold absorption hearts", maxAbsorption != null);
        maxAbsorption.setBaseValue(20.0);
        victim.setAbsorptionAmount(10f);
        java.util.List<String> heard = new java.util.ArrayList<>();
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker).onInstigatedAnyDamage(
                info -> heard.add("dealt " + info.amount()));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim).onAnyDamage(
                info -> heard.add("took " + info.amount()));
        try {
            float before = victim.getHealth();
            victim.hurt(victim.damageSources().mobAttack(attacker), 3f);
            assertEq(helper, "the hearts took it all", before, victim.getHealth(), EPS);
            assertEq(helper, "so nobody was told", java.util.List.of(), heard);

            victim.setAbsorptionAmount(0f);
            victim.invulnerableTime = 0;
            victim.hurt(victim.damageSources().mobAttack(attacker), 3f);
            assertEq(helper, "without them it got through, and both sides heard it",
                    java.util.List.of("took 3.0", "dealt 3.0"), heard);
        } finally {
            dealt.close();
            taken.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Another mod's listener throwing on the bus stops nothing of ours</b> — the window's
     * effect still lands.
     *
     * <p>⚠️⚠️ NeoForge's bus logs a listener that threw and then rethrows it ({@code EventBus.java:362}).
     * Posted bare from inside the delivery, one bug in somebody else's handler aborted the rest of it:
     * the effect never landed, on a body the window had already counted as hit.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerThrowingOnTheBusStopsNothingOfOurs(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();
        java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.combat.AttackHitEvent> broken = event -> {
            if (event.hit().attacker() == attacker.pig) {
                throw new IllegalStateException("another mod's bug");
            }
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(broken);
        try {
            land(attacker, hit(attacker, victim,
                    new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7"))));
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(broken);
        }
        assertTrue(helper, "the window's effect landed all the same", ((LivingEntity) victim.pig).getHealth() < before);
        helper.succeed();
    }
}
