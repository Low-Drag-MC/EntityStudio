package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * In and out of combat (doc 87 §21): an attack reaching a body puts it and whoever made it in combat as the tick ends,
 * for five seconds after the last one — a blow, a hit with no damage in it, a thrown thing's thrower; bodies with no
 * ability system and ones with it, which can name another effect or none. Not the world's damage, not a body's own,
 * not an ally, not an armour stand, not a dead body. Refused or not; everything the attack sets off reads the state from
 * before it; gone at death, kept through a cleanse.
 */
@GameTestHolder(EntityStudio.MODID)
public final class InCombatGameTest {

    private static final String LONG_FIGHT = "estest:in_combat_long";
    private static final String ARMOUR = "estest:in_combat_armour";

    /**
     * Alone: a fight parks a plain body for five seconds, and another test driving {@code PlainBodyEffects.tick} by hand
     * ends every parked body's on the level.
     */
    private static final String BATCH = "in_combat";

    private InCombatGameTest() {}

    private static AbilitySystemComponent systemOn(LivingEntity living) {
        var component = giveBlueprintUnresolved(
                living,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    private static boolean fighting(Entity body) {
        return BodyTags.has(body, EsGameplayTags.STATE_IN_COMBAT);
    }

    /** One blow from {@code attacker}, past the victim's hurt cooldown. */
    private static void strike(LivingEntity victim, LivingEntity attacker, float amount) {
        victim.invulnerableTime = 0;
        victim.hurt(victim.damageSources().mobAttack(attacker), amount);
    }

    /** A hit of {@code attacker}'s window on {@code target}, landing as one does: nothing in it, not even damage. */
    private static void land(Entity attacker, Entity target, boolean authority) {
        HitEvents.dispatch(Hit.on(
                target,
                null,
                target.position(),
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(attacker, null, "Bash", 1, 0, new AttackActions(), authority)));
    }

    /** Both sides of a blow are in combat; a second blow starts the five seconds over, and both are out after them. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 220)
    @PrefixGameTestTemplate(false)
    public static void anAttackPutsBothSidesInCombatForFiveSeconds(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig victim = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        strike(victim, attacker, 1f);
        assertTrue(helper, "⭐ not before the tick ends", !fighting(attacker) && !fighting(victim));
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "⭐ the one struck is in combat", fighting(victim));
            assertTrue(helper, "⭐ and the one striking", fighting(attacker));
        });
        helper.runAfterDelay(60, () -> strike(victim, attacker, 1f));
        // eight seconds after the first blow, three past where it alone would have ended
        helper.runAfterDelay(
                150,
                () -> assertTrue(
                        helper,
                        "⭐ still fighting five seconds after the second",
                        fighting(victim) && fighting(attacker)));
        helper.runAfterDelay(175, () -> {
            assertTrue(helper, "⭐ out of combat after them", !fighting(victim) && !fighting(attacker));
            helper.succeed();
        });
    }

    /** A fall, a body's own blow, a hit on an ally and a blow at an armour stand put nobody in combat. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theWorldsDamageABodysOwnAndAnAllysPutNobodyInCombat(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig ally = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(3, 2, 3));
        pig.hurt(pig.damageSources().fall(), 1f);
        strike(pig, pig, 1f);
        strike(stand, pig, 1f);
        land(pig, stand, true);
        // the copy a client sweeps of the same window: the authority's decides
        land(pig, ally, false);

        Scoreboard board = helper.getLevel().getScoreboard();
        PlayerTeam kept = board.getPlayerTeam("estest_in_combat_allies");
        PlayerTeam team = kept != null ? kept : board.addPlayerTeam("estest_in_combat_allies");
        try {
            board.addPlayerToTeam(pig.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            land(pig, ally, true);
        } finally {
            board.removePlayerTeam(team);
        }
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "⭐ a fall, its own blow, an armour stand: no fight", !fighting(pig) && !fighting(stand));
            assertTrue(helper, "⭐ nor a hit on an ally, or a client's copy", !fighting(ally));
            helper.succeed();
        });
    }

    /** A hit is an attack with no damage in it — a stun, a shove — and so is a blow a shield stopped. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHitWithNoDamageIsAnAttack(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig victim = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        land(attacker, victim, true);
        helper.runAfterDelay(1, () -> {
            assertEq(helper, "nothing was dealt", victim.getMaxHealth(), victim.getHealth(), 0.01f);
            assertTrue(helper, "⭐ both fight", fighting(victim) && fighting(attacker));
            helper.succeed();
        });
    }

    /**
     * A thrown thing's thrower fights, not the thing; a refused blow is a fight all the same; and everything the blow
     * sets off — hearing it arrive, hearing it land — reads whether the body was fighting before it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aThrownOrRefusedAttackCountsAndReadsTheStateBeforeIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig thrower = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig victim = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        Pig refuser = withPlayerHealth(pig(helper, new BlockPos(1, 2, 3)));
        Snowball ball = new Snowball(helper.getLevel(), thrower);
        List<Boolean> arriving = new ArrayList<>();
        List<Boolean> landed = new ArrayList<>();
        var hearArriving = Body.of(victim).onDamageIncoming(in -> arriving.add(fighting(victim)));
        var hearLanded = Body.of(victim).onAnyDamage(info -> landed.add(fighting(victim)));
        var refuse = Body.of(refuser).onDamageIncoming(in -> in.cancel());
        Runnable unsubscribe = () -> {
            hearArriving.close();
            hearLanded.close();
            refuse.close();
        };
        victim.hurt(victim.damageSources().thrown(ball, thrower), 1f);
        refuser.hurt(refuser.damageSources().thrown(ball, thrower), 1f);
        helper.runAfterDelay(1, () -> {
            victim.invulnerableTime = 0;
            victim.hurt(victim.damageSources().thrown(ball, thrower), 1f);
            unsubscribe.run();
            assertTrue(helper, "⭐ the struck one fights, and the thrower", fighting(victim) && fighting(thrower));
            assertEq(helper, "the refused blow took nothing", refuser.getMaxHealth(), refuser.getHealth(), 0.01f);
            assertTrue(helper, "⭐ refused, it fights all the same", fighting(refuser));
            assertEq(helper, "⭐ heard arriving: not fighting, then fighting", List.of(false, true), arriving);
            assertEq(helper, "⭐ heard landing: the same — not yet in it on the first", List.of(false, true), landed);
            helper.succeed();
        });
    }

    /** A blow that kills puts only its dealer in combat; a body already dead is no body to fight. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aKillingBlowPutsOnlyItsDealerInCombatAndTheDeadNobody(GameTestHelper helper) {
        buildFloor(helper);
        Pig killer = withPlayerHealth(pig(helper, new BlockPos(0, 2, 0)));
        Pig killedPig = withPlayerHealth(pig(helper, new BlockPos(2, 2, 0)));
        AbilitySystemComponent killed = systemOn(killedPig);
        Pig hitter = withPlayerHealth(pig(helper, new BlockPos(0, 2, 4)));
        Pig corpsePig = withPlayerHealth(pig(helper, new BlockPos(2, 2, 4)));
        AbilitySystemComponent corpse = systemOn(corpsePig);
        // a body that stays standing dead — a prop that is not a living thing — holds state.dead and nothing else
        corpse.addLooseTag(EsGameplayTags.STATE_DEAD, 1);

        strike(killedPig, killer, 1000f);
        land(hitter, corpsePig, true);
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "the killed one died", killedPig.isDeadOrDying());
            assertTrue(helper, "⭐ its killer fights", fighting(killer));
            assertTrue(
                    helper,
                    "⭐ nothing went on the dead one",
                    killed.getGameplayEffectCount(StandardEffects.IN_COMBAT) == 0);
            assertTrue(helper, "⭐ a dead body is hit by nobody fighting", !fighting(hitter));
            assertTrue(helper, "⭐ and fights nobody", !corpse.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            helper.succeed();
        });
    }

    private static void longFight(Stacking.Type stacking) {
        GameplayEffects.register(EffectDef.builder(LONG_FIGHT)
                .lasting(EffectMagnitude.constant(10f))
                .component(
                        new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(EsGameplayTags.STATE_IN_COMBAT)))
                .stacking(stacking, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build());
    }

    /**
     * A body with an ability system holds the effect it names: the built-in, another, or none — a training dummy, whose
     * attacker fights all the same. Two blows in one tick are one fight.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyHoldsTheEffectItNamesOrNone(GameTestHelper helper) {
        buildFloor(helper);
        longFight(Stacking.Type.AGGREGATE_BY_TARGET);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(0, 2, 0)));
        Pig plain = withPlayerHealth(pig(helper, new BlockPos(4, 2, 0)));
        Pig builtPig = withPlayerHealth(pig(helper, new BlockPos(0, 2, 4)));
        AbilitySystemComponent built = systemOn(builtPig);
        Pig longPig = withPlayerHealth(pig(helper, new BlockPos(2, 2, 4)));
        AbilitySystemComponent named = systemOn(longPig);
        named.setInCombatEffect(LONG_FIGHT);
        Pig dummyPig = withPlayerHealth(pig(helper, new BlockPos(4, 2, 4)));
        AbilitySystemComponent dummy = systemOn(dummyPig);
        dummy.setInCombatEffect("");

        strike(builtPig, attacker, 1f);
        land(attacker, builtPig, true);
        strike(longPig, attacker, 1f);
        strike(dummyPig, plain, 1f);
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "⭐ the built-in effect", built.getGameplayEffectCount(StandardEffects.IN_COMBAT) == 1);
            assertTrue(helper, "holding the tag", built.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            assertTrue(
                    helper,
                    "⭐ the one it names instead",
                    named.getGameplayEffectCount(LONG_FIGHT) == 1
                            && named.getGameplayEffectCount(StandardEffects.IN_COMBAT) == 0
                            && named.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            assertTrue(helper, "⭐ none named: the dummy never fights", !dummy.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            assertTrue(helper, "⭐ who hit it does", fighting(plain));
            helper.succeed();
        });
    }

    /** A cleanse leaves a fight on; a death takes it off. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCleanseLeavesItAndADeathTakesItOff(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig body = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        AbilitySystemComponent system = systemOn(body);
        strike(body, attacker, 1f);
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "fighting", system.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            system.applyEffect(EffectSpec.of(GameplayEffects.def(StandardEffects.CLEANSE)), 0);
            assertTrue(helper, "⭐ a cleanse leaves it", system.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            body.kill();
            assertTrue(helper, "⭐ a death takes it off", !system.hasTag(EsGameplayTags.STATE_IN_COMBAT));
            helper.succeed();
        });
    }

    /**
     * A plain body given an ability system mid-fight: what was parked on it goes, and the system's own push onto
     * Minecraft's armour outlasts where the parked fight would have ended and taken its pushes off.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 160)
    @PrefixGameTestTemplate(false)
    public static void aBodyGivenAnAbilitySystemMidFightKeepsItsPushes(GameTestHelper helper) {
        buildFloor(helper);
        GameplayEffects.register(EffectDef.builder(ARMOUR)
                .lasting(EffectMagnitude.constant(20f))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 5f))
                .build());
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        strike(pig, attacker, 1f);
        AbilitySystemComponent[] system = new AbilitySystemComponent[1];
        helper.runAfterDelay(1, () -> {
            assertTrue(helper, "parked, fighting", PlainBodyEffects.of(pig) != null && fighting(pig));
            system[0] = systemOn(pig);
        });
        helper.runAfterDelay(4, () -> {
            assertTrue(helper, "⭐ the parked entry went as the system came", PlainBodyEffects.of(pig) == null);
            system[0].applyEffect(EffectSpec.of(GameplayEffects.def(ARMOUR)), 0);
            assertEq(helper, "the system's armour on Minecraft's", 5, pig.getArmorValue());
        });
        helper.runAfterDelay(130, () -> {
            assertEq(helper, "⭐ still there past where the fight ended", 5, pig.getArmorValue());
            helper.succeed();
        });
    }

    /** The row is saved with the prefab; a save from before the row puts the built-in effect on. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theInCombatEffectIsSavedWithThePrefab(GameTestHelper helper) {
        AbilitySystemComponent none = new AbilitySystemComponent();
        none.setInCombatEffect("");
        CompoundTag saved = none.serialize();
        AbilitySystemComponent loaded = new AbilitySystemComponent();
        loaded.deserialize(saved);
        assertEq(helper, "⭐ none, as it was saved", "", loaded.inCombatEffect());

        CompoundTag old = saved.copy();
        old.remove("inCombatEffect");
        AbilitySystemComponent fromOld = new AbilitySystemComponent();
        fromOld.deserialize(old);
        assertEq(helper, "⭐ an old save: the built-in effect", StandardEffects.IN_COMBAT, fromOld.inCombatEffect());
        helper.succeed();
    }
}
