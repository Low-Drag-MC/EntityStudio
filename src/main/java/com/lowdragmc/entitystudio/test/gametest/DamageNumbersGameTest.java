package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.DamageKinds;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumberPresets;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbers;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Damage numbers (doc 87 §22), the server's half: who is sent which number. The viewers are pigs carrying the built-in
 * prefab — a remote call to a player's machine runs where it is made on a body no player has, so what a pig's
 * component is told is what a player's machine would be. Only the bodies each test made are asked about: the server
 * tells every viewer near of every body near, and tests run side by side.
 */
@GameTestHolder(EntityStudio.MODID)
public final class DamageNumbersGameTest {

    /** Alone: what is shown goes to every viewer on the server, and these make viewers that see other bodies' hits. */
    private static final String BATCH = "damage_numbers";

    private static final String GUARD = "estest:damage_numbers_guard";
    private static final String PARRY = "estest:damage_numbers_parry";
    private static final String MARKED = "estest:damage_numbers_marked";
    /** A formula that rolls every hit critical, and the effect dealing it. */
    private static final String ROLLED = "estest:damage_numbers_rolled";

    private static final String ROLLED_HEAL = "estest:damage_numbers_rolled_heal";

    private DamageNumbersGameTest() {}

    /** A pig carrying {@code es:damage_numbers}, begun play, near enough only for the test's own bodies. */
    private static DamageNumbersComponent viewer(Pig pig) {
        IESEntity.of(pig).addESMount(new ESMount("numbers", DamageNumberPresets.PREFAB, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(pig);
        DamageNumbersComponent numbers = ESEntityRuntime.find(pig, DamageNumbersComponent.class);
        if (numbers == null) {
            throw new IllegalStateException("es:damage_numbers built no Damage Numbers component");
        }
        numbers.setMaxDistance(8f);
        return numbers;
    }

    /** What {@code numbers} was told about {@code body}, oldest first. */
    private static List<DamageNumbers.Pop> on(DamageNumbersComponent numbers, Entity body) {
        return numbers.recentPops().stream()
                .filter(pop -> pop.body() == body.getId())
                .toList();
    }

    private static void strike(LivingEntity victim, Entity attacker, float amount) {
        victim.invulnerableTime = 0;
        victim.hurt(victim.damageSources().mobAttack((LivingEntity) attacker), amount);
    }

    /** What it deals is shown, unless asked not to; what it takes, and what others take, only when asked. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aViewerIsSentWhatItDealsAndWhatItAsksFor(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig other = withPlayerHealth(pig(helper, new BlockPos(3, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(2, 2, 3)));
        DamageNumbersComponent numbers = viewer(self);

        strike(target, self, 3f);
        List<DamageNumbers.Pop> dealt = on(numbers, target);
        assertEq(helper, "⭐ a blow it dealt is shown once", 1, dealt.size());
        assertEq(helper, "the number is what was taken", 3f, dealt.get(0).amount(), 1e-4f);
        assertTrue(
                helper,
                "⭐ of its kind, as its own",
                dealt.get(0).has(DamageKinds.PHYSICAL) && dealt.get(0).has(DamageNumbers.DEALT));
        assertTrue(helper, "a number, not words", dealt.get(0).isNumber());

        strike(target, other, 2f);
        strike(self, other, 2f);
        target.invulnerableTime = 0;
        target.hurt(target.damageSources().fall(), 1f);
        assertEq(
                helper,
                "⭐ another's blow is not shown unless asked",
                1,
                on(numbers, target).size());
        assertEq(helper, "⭐ nor what it takes", 0, on(numbers, self).size());

        numbers.setShowTaken(true);
        numbers.setShowOthers(true);
        strike(self, other, 2f);
        strike(target, other, 1f);
        target.invulnerableTime = 0;
        target.hurt(target.damageSources().fall(), 1f);
        List<DamageNumbers.Pop> taken = on(numbers, self);
        assertTrue(
                helper,
                "⭐ what it takes, asked for",
                taken.size() == 1 && taken.get(0).has(DamageNumbers.TAKEN));
        List<DamageNumbers.Pop> others = on(numbers, target);
        assertEq(helper, "⭐ what others take, a blow and a fall", 3, others.size());
        assertTrue(
                helper,
                "as another's",
                others.get(1).has(DamageNumbers.OTHER) && others.get(2).has(DamageNumbers.OTHER));

        numbers.setShowDealt(false);
        strike(target, self, 1f);
        assertEq(
                helper,
                "⭐ its own blows hidden when asked",
                3,
                on(numbers, target).size());
        helper.succeed();
    }

    /**
     * Far bodies, hidden kinds and hidden tags are shown nothing; a viewer switched off is sent nothing; a body with
     * nobody watching costs nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void farHiddenAndSwitchedOffAreShownNothing(GameTestHelper helper) {
        buildFloor(helper);
        registerMarked();
        Pig self = withPlayerHealth(pig(helper, new BlockPos(0, 2, 0)));
        Pig near = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig far = withPlayerHealth(pig(helper, new BlockPos(4, 2, 4)));
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 0));
        Pig marked = withPlayerHealth(pig(helper, new BlockPos(0, 2, 2)));
        DamageNumbersComponent numbers = viewer(self);
        numbers.setMaxDistance(3f);

        strike(far, self, 1f);
        assertEq(helper, "⭐ past Max Distance, nothing", 0, on(numbers, far).size());

        numbers.hiddenTypes().add("#minecraft:undead");
        strike(zombie, self, 1f);
        assertEq(
                helper,
                "⭐ a hidden kind, by its tag, nothing",
                0,
                on(numbers, zombie).size());
        numbers.hiddenTypes().clear();
        strike(zombie, self, 1f);
        assertEq(helper, "shown once it is not hidden", 1, on(numbers, zombie).size());

        PlainBodyTarget parked = PlainBodyEffects.park(marked, null);
        assertTrue(helper, "the marked pig parked", parked != null);
        parked.apply(EffectSpec.of(GameplayEffects.def(MARKED)), 0);
        numbers.hiddenTags().add(EsGameplayTags.STATE_AIMING);
        strike(marked, self, 1f);
        assertEq(
                helper,
                "⭐ a body holding a hidden tag, nothing",
                0,
                on(numbers, marked).size());

        numbers.setEnabled(false);
        strike(near, self, 1f);
        assertEq(helper, "⭐ switched off, sent nothing", 0, on(numbers, near).size());
        numbers.setEnabled(true);
        ESLevelRuntime.tick(self);
        strike(near, self, 1f);
        assertEq(helper, "and sent again once on", 1, on(numbers, near).size());
        helper.succeed();
    }

    /** Fire is fire; a player's jumping blow is a critical one; absorption hearts' share is in the number. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void kindsCritsAndAbsorption(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        Pig guarded = withPlayerHealth(pig(helper, new BlockPos(1, 2, 3)));
        DamageNumbersComponent numbers = viewer(self);
        numbers.setShowOthers(true);

        target.invulnerableTime = 0;
        target.hurt(target.damageSources().onFire(), 1f);
        assertTrue(helper, "⭐ burning is fire", on(numbers, target).get(0).has(DamageKinds.FIRE));

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5)));
            NeoForge.EVENT_BUS.post(new CriticalHitEvent(player, target, 1.5f, true));
            target.invulnerableTime = 0;
            target.hurt(target.damageSources().playerAttack(player), 3f);
            DamageNumbers.Pop crit = on(numbers, target).get(1);
            assertTrue(helper, "⭐ a critical blow is a crit", crit.has(DamageNumbers.CRIT));
            target.invulnerableTime = 0;
            target.hurt(target.damageSources().playerAttack(player), 3f);
            assertTrue(
                    helper,
                    "⭐ only the blow it was for",
                    !on(numbers, target).get(2).has(DamageNumbers.CRIT));

            // a critical blow refused, then another the same tick: not taken for the critical one
            Subscription refusing = Body.of(guarded).onDamageIncoming(incoming -> incoming.cancel());
            NeoForge.EVENT_BUS.post(new CriticalHitEvent(player, guarded, 1.5f, true));
            guarded.invulnerableTime = 0;
            guarded.hurt(guarded.damageSources().playerAttack(player), 3f);
            refusing.close();
            guarded.invulnerableTime = 0;
            guarded.hurt(guarded.damageSources().playerAttack(player), 3f);
            List<DamageNumbers.Pop> after = on(numbers, guarded);
            assertTrue(
                    helper,
                    "⭐ a later blow is not the refused critical one",
                    after.size() == 1 && !after.get(0).has(DamageNumbers.CRIT));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }

        target.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(20);
        target.setAbsorptionAmount(4f);
        float health = target.getHealth();
        strike(target, self, 3f);
        DamageNumbers.Pop absorbed = on(numbers, target).get(3);
        assertEq(helper, "the hearts took it all", health, target.getHealth(), 1e-4f);
        assertEq(helper, "⭐ what absorption took is in the number", 3f, absorbed.amount(), 1e-4f);

        int before = on(numbers, target).size();
        target.kill();
        assertEq(
                helper,
                "⭐ a removal (/kill) shows no number",
                before,
                on(numbers, target).size());
        helper.succeed();
    }

    /** A heal shows what was won back, never past full, and with the heal's class; at full, nothing. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void healsShowWhatWasWonBack(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        DamageNumbersComponent numbers = viewer(self);
        numbers.setShowOthers(true);
        target.setHealth(target.getMaxHealth() - 2f);
        target.heal(5f);
        List<DamageNumbers.Pop> heals = on(numbers, target);
        assertEq(helper, "⭐ one heal", 1, heals.size());
        assertEq(
                helper,
                "⭐ what was won back, not what was offered",
                2f,
                heals.get(0).amount(),
                1e-4f);
        assertTrue(helper, "a heal", heals.get(0).has(DamageNumbers.HEAL));
        target.heal(5f);
        assertEq(helper, "⭐ at full, nothing", 1, on(numbers, target).size());
        target.setHealth(target.getMaxHealth() - 2f);
        target.heal(0.01f);
        assertEq(
                helper,
                "⭐ a heal that would be written as 0, nothing",
                1,
                on(numbers, target).size());

        // an effect's heal on a body with no ability system is the effect instigator's: shown as dealt, unasked
        numbers.setShowOthers(false);
        EffectSpec mine = EffectSpec.of(GameplayEffects.def(StandardEffects.INVULNERABLE))
                .copyWithContext(EffectContext.from(self, self));
        PlainBodyEffects.park(target, null).heal(1f, mine);
        List<DamageNumbers.Pop> healed = on(numbers, target);
        assertTrue(
                helper,
                "⭐ a plain body's effect heal is its instigator's",
                healed.size() == 2
                        && healed.get(1).has(DamageNumbers.HEAL)
                        && healed.get(1).has(DamageNumbers.DEALT));

        numbers.setShowOthers(true);
        numbers.setShowHeals(false);
        target.setHealth(target.getMaxHealth() - 2f);
        target.heal(1f);
        assertEq(helper, "⭐ heals hidden when asked", 2, on(numbers, target).size());
        helper.succeed();
    }

    /**
     * A blow refused an invulnerable body says the immune words; one a guard refused, or took all of, the blocked words,
     * the parry's for a parry — once in half a second; none at all for a blow nobody dealt.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void blocksParriesAndImmunitySayTheirWords(GameTestHelper helper) {
        buildFloor(helper);
        registerGuards();
        Pig self = withPlayerHealth(pig(helper, new BlockPos(0, 2, 0)));
        Pig immune = withPlayerHealth(pig(helper, new BlockPos(2, 2, 0)));
        Pig guard = withPlayerHealth(pig(helper, new BlockPos(0, 2, 2)));
        Pig parry = withPlayerHealth(pig(helper, new BlockPos(2, 2, 2)));
        DamageNumbersComponent numbers = viewer(self);

        PlainBodyEffects.park(immune, null).apply(EffectSpec.of(GameplayEffects.def(StandardEffects.INVULNERABLE)), 0);
        strike(immune, self, 2f);
        List<DamageNumbers.Pop> said = on(numbers, immune);
        assertEq(helper, "⭐ refused for invulnerability, once", 1, said.size());
        assertEq(
                helper,
                "⭐ the immune words",
                DamageNumbers.IMMUNE_TEXT,
                said.get(0).text());
        assertTrue(
                helper,
                "words, not a number",
                !said.get(0).isNumber() && said.get(0).has(DamageNumbers.IMMUNE));
        strike(immune, self, 2f);
        assertEq(
                helper,
                "⭐ not again within half a second",
                1,
                on(numbers, immune).size());
        immune.invulnerableTime = 0;
        immune.hurt(immune.damageSources().onFire(), 1f);
        assertEq(
                helper,
                "⭐ nothing for a blow nobody dealt",
                1,
                on(numbers, immune).size());

        PlainBodyEffects.park(guard, null).apply(EffectSpec.of(GameplayEffects.def(GUARD)), 0);
        Body.of(guard).onDamageIncoming(incoming -> incoming.cancel());
        strike(guard, self, 2f);
        List<DamageNumbers.Pop> blocked = on(numbers, guard);
        assertTrue(
                helper,
                "⭐ a guard that refused it says blocked",
                blocked.size() == 1
                        && DamageNumbers.BLOCKED_TEXT.equals(blocked.get(0).text()));

        PlainBodyEffects.park(parry, null).apply(EffectSpec.of(GameplayEffects.def(PARRY)), 0);
        Body.of(parry).onDamageIncoming(incoming -> incoming.setDamageFromScript(0f));
        strike(parry, self, 2f);
        List<DamageNumbers.Pop> parried = on(numbers, parry);
        assertTrue(
                helper,
                "⭐ a parry that took it all says parried",
                parried.size() == 1
                        && DamageNumbers.PARRIED_TEXT.equals(parried.get(0).text()));

        numbers.setImmuneText("");
        helper.runAfterDelay(DamageNumbers.WORDS_EVERY + 1, () -> {
            strike(immune, self, 2f);
            assertEq(helper, "⭐ empty words say nothing", 1, on(numbers, immune).size());
            numbers.setShowBlocked(false);
            strike(guard, self, 2f);
            assertEq(helper, "⭐ blocks hidden when asked", 1, on(numbers, guard).size());
            helper.succeed();
        });
    }

    /**
     * A shield that takes the whole blow says the guard's word once: blocked, or parried in a parry window — not the
     * one after the other for the shield and the hurt for nothing that follows it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShieldSaysTheGuardsWordOnce(GameTestHelper helper) {
        buildFloor(helper);
        registerGuards();
        Pig self = withPlayerHealth(pig(helper, new BlockPos(0, 2, 0)));
        Pig guard = withPlayerHealth(pig(helper, new BlockPos(0, 2, 2)));
        Pig parry = withPlayerHealth(pig(helper, new BlockPos(2, 2, 2)));
        DamageNumbersComponent numbers = viewer(self);
        PlainBodyEffects.park(guard, null).apply(EffectSpec.of(GameplayEffects.def(GUARD)), 0);
        PlainBodyEffects.park(parry, null).apply(EffectSpec.of(GameplayEffects.def(PARRY)), 0);
        Body.of(guard).onDamageIncoming(incoming -> incoming.setDamageFromScript(0f));
        Body.of(parry).onDamageIncoming(incoming -> incoming.setDamageFromScript(0f));

        shieldTakesIt(guard, self);
        strike(guard, self, 2f);
        List<DamageNumbers.Pop> blocked = on(numbers, guard);
        assertTrue(
                helper,
                "⭐ a shield taking it all says blocked, once",
                blocked.size() == 1
                        && DamageNumbers.BLOCKED_TEXT.equals(blocked.get(0).text()));

        shieldTakesIt(parry, self);
        strike(parry, self, 2f);
        List<DamageNumbers.Pop> parried = on(numbers, parry);
        assertTrue(
                helper,
                "⭐ in a parry window it says parried, once",
                parried.size() == 1
                        && DamageNumbers.PARRIED_TEXT.equals(parried.get(0).text()));
        helper.succeed();
    }

    /** As Minecraft does when a raised shield takes the whole of a blow, before it hurts the body for nothing. */
    private static void shieldTakesIt(LivingEntity body, LivingEntity attacker) {
        NeoForge.EVENT_BUS.post(new LivingShieldBlockEvent(
                body, new DamageContainer(body.damageSources().mobAttack(attacker), 2f), true));
    }

    /** A body wearing two of the component is shown each hit once, by the one put on last; taken off, by the other. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void twoOnOneBodyShowEachHitOnce(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        DamageNumbersComponent first = viewer(self);
        IESEntity.of(self).addESMount(new ESMount("numbers_again", DamageNumberPresets.PREFAB, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(self);
        List<DamageNumbersComponent> both =
                ESEntityRuntime.findAll(self, DamageNumbersComponent.class, new ArrayList<>());
        assertEq(helper, "two of the component on the body", 2, both.size());
        DamageNumbersComponent second = both.get(0) == first ? both.get(1) : both.get(0);
        second.setMaxDistance(8f);

        strike(target, self, 3f);
        assertEq(
                helper,
                "⭐ the hit is shown once between the two",
                1,
                on(first, target).size() + on(second, target).size());
        assertEq(helper, "⭐ by the one put on last", 1, on(second, target).size());

        IESEntity.of(self).removeESMount("numbers_again");
        ESLevelRuntime.tick(self);
        strike(target, self, 2f);
        assertEq(
                helper,
                "⭐ the other one shows it once the last is taken off",
                1,
                on(first, target).size());
        helper.succeed();
    }

    /** A script shows its own number or words to whoever would see a hit on the body by its instigator. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptShowsItsOwn(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        DamageNumbersComponent numbers = viewer(self);
        DamageNumbers.showDamageText(target, self, "Weak Point", "weak");
        DamageNumbers.showDamageNumber(target, self, 7f, "fire crit");
        DamageNumbers.showDamageNumber(target, null, 7f, "");
        List<DamageNumbers.Pop> shown = on(numbers, target);
        assertEq(helper, "⭐ two of the instigator's, none of nobody's", 2, shown.size());
        assertTrue(
                helper,
                "⭐ the words, with the script's class and whose they are",
                "Weak Point".equals(shown.get(0).text())
                        && shown.get(0).has("weak")
                        && shown.get(0).has(DamageNumbers.DEALT));
        assertTrue(
                helper,
                "⭐ the number with its classes",
                shown.get(1).amount() == 7f
                        && shown.get(1).has("crit")
                        && shown.get(1).has("fire"));
        numbers.showText(target, "Mine", "");
        assertEq(
                helper,
                "⭐ shown to this viewer alone",
                "Mine",
                on(numbers, target).get(2).text());
        assertTrue(
                helper,
                "⭐ words are given the words class, a number is not",
                shown.get(0).has(DamageNumbers.WORDS) && !shown.get(1).has(DamageNumbers.WORDS));

        numbers.setEnabled(false);
        numbers.showText(target, "Off", "");
        numbers.showNumber(target, 3f, "");
        assertEq(
                helper,
                "⭐ switched off, a script's own shows nothing",
                3,
                on(numbers, target).size());
        numbers.setEnabled(true);
        ESLevelRuntime.tick(self);

        helper.runAfterDelay(1, () -> {
            numbers.setMaxShown(3);
            for (int i = 1; i <= 5; i++) {
                DamageNumbers.showDamageNumber(target, self, i, "");
            }
            assertEq(
                    helper,
                    "⭐ no more than Max Shown are sent a tick",
                    6,
                    on(numbers, target).size());
            helper.succeed();
        });
    }

    /**
     * The standard effect.critical is a viewer's Crit Tags unless it says otherwise: a hit its formula marked critical
     * shows as one, and so does a heal whose effect carries it or whose formula rolled it. Emptied, the setting is
     * saved empty.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void effectCriticalIsACritUnlessTheViewerSaysOtherwise(GameTestHelper helper) {
        buildFloor(helper);
        Pig self = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        Pig target = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        DamageNumbersComponent numbers = viewer(self);
        assertTrue(
                helper, "⭐ effect.critical by default", numbers.critTags().hasTagExact(EsGameplayTags.EFFECT_CRITICAL));

        Executions.register(ROLLED, (context, output) -> output.add(AttributeSets.DAMAGE, 3f)
                .addAssetTag(EsGameplayTags.EFFECT_CRITICAL));
        EffectSpec rolled = EffectSpec.of(
                        EffectDef.builder(ROLLED).execution(ROLLED).build())
                .copyWithContext(EffectContext.from(self, self));
        PlainBodyEffects.park(target, null).apply(rolled, 0);
        List<DamageNumbers.Pop> hits = on(numbers, target);
        assertTrue(
                helper,
                "⭐ a hit its formula rolled critical shows as one",
                hits.size() == 1
                        && hits.get(0).has(DamageNumbers.CRIT)
                        && hits.get(0).has(DamageNumbers.DEALT));
        assertTrue(
                helper,
                "the formula's mark was that hit's alone",
                !rolled.allAssetTags().hasTag(EsGameplayTags.EFFECT_CRITICAL));

        target.setHealth(target.getMaxHealth() - 4f);
        EffectSpec mending = EffectSpec.of(GameplayEffects.def(StandardEffects.INVULNERABLE))
                .copyWithContext(EffectContext.from(self, self))
                .addDynamicAssetTags(GameplayTagContainer.of(EsGameplayTags.EFFECT_CRITICAL));
        PlainBodyEffects.park(target, null).heal(2f, mending);
        DamageNumbers.Pop healed = on(numbers, target).get(1);
        assertTrue(helper, "⭐ a critical heal", healed.has(DamageNumbers.HEAL) && healed.has(DamageNumbers.CRIT));

        Executions.register(ROLLED_HEAL, (context, output) -> output.add(AttributeSets.HEALING, 2f)
                .addAssetTag(EsGameplayTags.EFFECT_CRITICAL));
        EffectSpec rolledHeal = EffectSpec.of(
                        EffectDef.builder(ROLLED_HEAL).execution(ROLLED_HEAL).build())
                .copyWithContext(EffectContext.from(self, self));
        PlainBodyEffects.park(target, null).apply(rolledHeal, 0);
        DamageNumbers.Pop rolledHealed = on(numbers, target).get(2);
        assertTrue(
                helper,
                "⭐ a heal its formula rolled critical shows as one",
                rolledHealed.has(DamageNumbers.HEAL) && rolledHealed.has(DamageNumbers.CRIT));

        numbers.critTags().remove(EsGameplayTags.EFFECT_CRITICAL);
        PlainBodyEffects.park(target, null).apply(rolled, 0);
        assertTrue(
                helper,
                "⭐ not a crit once the viewer leaves it out",
                !on(numbers, target).get(3).has(DamageNumbers.CRIT));

        DamageNumbersComponent emptied = new DamageNumbersComponent();
        emptied.critTags().remove(EsGameplayTags.EFFECT_CRITICAL);
        DamageNumbersComponent loaded = new DamageNumbersComponent();
        loaded.deserialize(emptied.serialize());
        assertTrue(helper, "⭐ emptied, it is saved empty", loaded.critTags().isEmpty());
        helper.succeed();
    }

    private static void registerGuards() {
        GameplayEffects.register(lasting(GUARD, EsGameplayTags.STATE_GUARD_BLOCKING));
        GameplayEffects.register(lasting(PARRY, EsGameplayTags.STATE_GUARD_PARRY_WINDOW));
    }

    private static void registerMarked() {
        GameplayEffects.register(lasting(MARKED, EsGameplayTags.STATE_AIMING));
    }

    private static EffectDef lasting(String id, GameplayTag grants) {
        return EffectDef.builder(id)
                .lasting(EffectMagnitude.constant(30f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(grants)))
                .build();
    }
}
