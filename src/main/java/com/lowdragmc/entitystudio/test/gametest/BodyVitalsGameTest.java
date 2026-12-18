package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * A body's health is its ability system's (doc 52 §4.18.3 item 4, the user's "有属性集就以属性集为准"): when the
 * sets on its ability system have {@code es:health} and {@code es:max_health}, the body starts at their numbers — once,
 * the first time, the ceiling as Minecraft's base — and from then on a change on either side is the other's: ours
 * written into Minecraft at once, Minecraft's taken back each tick. Minecraft's health bar is still what is saved.
 *
 * <p>World tests on pigs, whose own health is ten — so that a body left at its kind's health and one started at the
 * sets' twenty can be told apart — and, once each, an iron golem's hundred and a zombie turning drowned. Every body is
 * taken away at the end: these one-block tests stand a few blocks apart.
 */
@GameTestHolder(EntityStudio.MODID)
public class BodyVitalsGameTest {

    private static final String BATCH = "body_vitals";
    private static final String PLAYER_BATCH = "body_vitals_player";
    private static final float EPS = 1e-3f;

    /** A boss's: four hundred of four hundred. */
    private static final String BOSS = "estest:vitals_boss";
    /** Four hundred, starting at two hundred and fifty — a health of its own, not the ceiling's. */
    private static final String WOUNDED = "estest:vitals_wounded";
    /** A ceiling of fifty and no health of its own. */
    private static final String CEILING_ONLY = "estest:vitals_ceiling_only";
    /** A hundred a level, from level one to five; health set only as the body starts. */
    private static final String LEVELLED = "estest:vitals_levelled";
    /** A ceiling of four and a health of fifty under it, given to a body already bridged. */
    private static final String LATER = "estest:vitals_later";
    /** An execution taking fifty health. */
    private static final String DRAIN = "estest:vitals_drain";
    /** A leader zombie's kind of bonus: Minecraft's ceiling times three. */
    private static final ResourceLocation TRIPLED = ResourceLocation.fromNamespaceAndPath("estest", "vitals_tripled");

    @Nullable
    private static ServerPlayer player;

    private static void defineSets() {
        AttributeSets.register(AttributeSetDef.of(
                BOSS,
                AttributeDef.of(AttributeSets.MAX_HEALTH, 400f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(AttributeSets.HEALTH, 400f, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH)));
        AttributeSets.register(AttributeSetDef.of(
                WOUNDED,
                AttributeDef.of(AttributeSets.MAX_HEALTH, 400f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(AttributeSets.HEALTH, 250f, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH)));
        AttributeSets.register(AttributeSetDef.of(
                CEILING_ONLY, AttributeDef.of(AttributeSets.MAX_HEALTH, 50f, 1f, Float.POSITIVE_INFINITY)));
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 5f}, new float[] {1f, 5f});
        AttributeSets.register(AttributeSetDef.of(
                LEVELLED,
                AttributeDef.of(AttributeSets.MAX_HEALTH, 100f, 1f, Float.POSITIVE_INFINITY)
                        .withBaseCurve(byLevel, false),
                AttributeDef.atLeast(AttributeSets.HEALTH, 100f, 0f)
                        .withMaxAttribute(AttributeSets.MAX_HEALTH)
                        .withBaseCurve(byLevel, true)));
    }

    /** {@code body} given an ability system with {@code sets}; the system, its bridge to the body installed. */
    private static AbilitySystemComponent system(GameTestHelper helper, LivingEntity body, List<String> sets) {
        defineSets();
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("vitals");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(sets);
            root.addComponent(system);
            return root;
        });
        AbilitySystemComponent system = AbilitySystems.of(body);
        assertTrue(helper, "the ability system is on it", system != null);
        return system;
    }

    /** A pig at its own ten of ten — no player health given it. */
    private static Pig pig(GameTestHelper helper, int x, int z) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(x, 2, z));
        assertEq(helper, "a pig's own ceiling", 10f, pig.getMaxHealth(), EPS);
        return pig;
    }

    private static void assertVitals(GameTestHelper helper, String when, LivingEntity body, float health, float max) {
        assertEq(helper, when + ": Minecraft's ceiling", max, body.getMaxHealth(), EPS);
        assertEq(helper, when + ": Minecraft's health", health, body.getHealth(), EPS);
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null && system.attributes().has(AttributeSets.MAX_HEALTH)) {
            assertEq(helper, when + ": es:max_health", max, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        }
        if (system != null && system.attributes().has(AttributeSets.HEALTH)) {
            assertEq(helper, when + ": es:health", health, system.attribute(AttributeSets.HEALTH), EPS);
        }
    }

    private static double base(LivingEntity body) {
        return body.getAttribute(Attributes.MAX_HEALTH).getBaseValue();
    }

    private static boolean started(LivingEntity body) {
        return Boolean.TRUE.equals(body.getExistingDataOrNull(ESAttachments.VITALS_STARTED));
    }

    /** The test's bodies out of the level, then its success. */
    private static void done(GameTestHelper helper, Entity... bodies) {
        for (Entity body : bodies) {
            body.discard();
        }
        helper.succeed();
    }

    // ---- starting ----

    /**
     * A body starts at its sets' health: a pig hurt to six, given an ability system whose set says two hundred
     * and fifty of four hundred, is that — the health the set's, not its own and not full — on Minecraft's own ceiling
     * base, and marked started.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyStartsAtItsSetsHealth(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        pig.setHealth(6f);
        system(helper, pig, List.of(WOUNDED, AttributeSets.COMBAT, AttributeSets.VANILLA));

        assertVitals(helper, "⭐ started", pig, 250f, 400f);
        assertEq(helper, "⭐ on Minecraft's base", 400d, base(pig), EPS);
        assertTrue(helper, "marked started", started(pig));
        done(helper, pig);
    }

    /**
     * The default set counts too — the user's ruling B: a pig given an ability system with the default sets is
     * twenty of twenty, not its own ten, and so is an iron golem, not its hundred. A pig hurt to six whose sets have no
     * health keeps its own six of ten and is not marked; a pig with no ability system keeps its own.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theDefaultSetIsTheBodysHealthToo(GameTestHelper helper) {
        buildFloor(helper);
        Pig given = pig(helper, 1, 1);
        Pig noHealth = pig(helper, 4, 1);
        Pig plain = pig(helper, 1, 4);
        IronGolem golem = helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(5, 2, 5));
        assertEq(helper, "a golem's own ceiling", 100f, golem.getMaxHealth(), EPS);
        noHealth.setHealth(6f);

        // each looked at as it is given, before the next prefab replaces the library its tree was built from
        system(helper, given, List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertVitals(helper, "⭐ the default set's, on a pig", given, 20f, 20f);
        system(helper, golem, List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertVitals(helper, "⭐ and on a golem", golem, 20f, 20f);
        system(helper, noHealth, List.of(AttributeSets.COMBAT));
        assertVitals(helper, "sets with no health: its own", noHealth, 6f, 10f);
        assertTrue(helper, "and not marked started", !started(noHealth));
        assertVitals(helper, "no ability system: its own", plain, 10f, 10f);
        done(helper, given, noHealth, plain, golem);
    }

    /** A ceiling and no health: the body starts full under it, as every new Minecraft body does. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void withACeilingAndNoHealthItStartsFull(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        pig.setHealth(6f);
        system(helper, pig, List.of(CEILING_ONLY));

        assertEq(helper, "the set's ceiling", 50f, pig.getMaxHealth(), EPS);
        assertEq(helper, "⭐ full under it", 50f, pig.getHealth(), EPS);
        done(helper, pig);
    }

    /**
     * What is on the body already counts on top of the sets' ceiling — the sets' number is Minecraft's base, as
     * a base under modifiers is in Unreal: a pig under Health Boost started at four hundred is four hundred and four, and
     * four hundred when the boost ends; a pig with its ceiling tripled, as a leader zombie's is, started at the default
     * set's twenty, is sixty — not a base pushed down by the bonus until the body has one health.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatIsOnTheBodyAlreadyCountsOnTopOfTheSetsCeiling(GameTestHelper helper) {
        buildFloor(helper);
        Pig boosted = pig(helper, 1, 1);
        boosted.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 0));
        assertEq(helper, "boosted before it is given anything", 14f, boosted.getMaxHealth(), EPS);
        system(helper, boosted, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertEq(helper, "⭐ the set's ceiling on Minecraft's base", 400d, base(boosted), EPS);
        assertEq(helper, "⭐ the boost on top", 404f, boosted.getMaxHealth(), EPS);
        boosted.removeEffect(MobEffects.HEALTH_BOOST);
        ESLevelRuntime.tick(boosted);
        assertVitals(helper, "⭐ the boost over: the set's", boosted, 400f, 400f);

        Pig tripled = pig(helper, 4, 1);
        tripled.getAttribute(Attributes.MAX_HEALTH)
                .addTransientModifier(
                        new AttributeModifier(TRIPLED, 2d, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        assertEq(helper, "tripled before it is given anything", 30f, tripled.getMaxHealth(), EPS);
        system(helper, tripled, List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertEq(helper, "⭐ the default set's twenty on Minecraft's base", 20d, base(tripled), EPS);
        assertVitals(helper, "⭐ tripled on top of it", tripled, 20f, 60f);
        done(helper, boosted, tripled);
    }

    /**
     * A body loaded from a save keeps its health and its ceiling — it started once, when it first spawned;
     * loading it again does not start it over at the sets' numbers, health or ceiling.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyLoadedFromASaveKeepsItsHealth(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        system.applyEffectToSelf(EffectDef.instant(
                "estest:vitals_raise_before_save", EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 100f)));
        pig.setHealth(150f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "raised, hurt", pig, 150f, 500f);

        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        pig.discard();
        Pig loaded = EntityType.PIG.create(helper.getLevel());
        assertTrue(helper, "a pig to load into", loaded != null);
        loaded.load(saved);
        assertTrue(helper, "back in the level", helper.getLevel().addFreshEntity(loaded));
        ESLevelRuntime.tick(loaded);

        assertTrue(helper, "its ability system came back with it", AbilitySystems.of(loaded) != null);
        assertVitals(helper, "⭐ loaded: as it was saved, not started over", loaded, 150f, 500f);
        assertEq(helper, "⭐ its ceiling's base too", 500d, base(loaded), EPS);
        done(helper, loaded);
    }

    /**
     * A body loaded under sets whose max health has changed since follows them: its ceiling moves by the change, the
     * permanent hundred it gained in play stays on top, and its health stays — under the new ceiling when that is lower.
     * The set is one of this test's own, edited between the save and the load as an author would edit it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyLoadedUnderEditedSetsFollowsThem(GameTestHelper helper) {
        buildFloor(helper);
        editedSet(400f);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system =
                system(helper, pig, List.of(EDITED, AttributeSets.COMBAT, AttributeSets.VANILLA));
        system.applyEffectToSelf(EffectDef.instant(
                "estest:vitals_raise_before_edit", EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 100f)));
        pig.setHealth(150f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "raised, hurt", pig, 150f, 500f);

        editedSet(600f);
        Pig raised = reload(helper, pig);
        assertVitals(helper, "⭐ the set raised by 200: so is the ceiling, the health kept", raised, 150f, 700f);
        assertEq(helper, "on Minecraft's base", 700d, base(raised), EPS);

        editedSet(40f);
        Pig lowered = reload(helper, raised);
        assertVitals(helper, "⭐ the set lowered by 560: the health kept under the new ceiling", lowered, 140f, 140f);
        editedSet(400f);
        done(helper, lowered);
    }

    /**
     * A level gained is the body's to keep: loaded again under unchanged sets, a body at level three keeps its
     * three hundred rather than going back to the level-one hundred the sets start it at.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLevelGainedOutlivesALoad(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(LEVELLED, AttributeSets.COMBAT));
        system.initAttributeSetDefaults(3, false);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "level three", pig, 100f, 300f);

        Pig loaded = reload(helper, pig);
        assertVitals(helper, "⭐ loaded: still level three's ceiling", loaded, 100f, 300f);
        done(helper, loaded);
    }

    /** A set of this file's own that a test edits: {@code max} of {@code max}. */
    private static final String EDITED = "estest:vitals_edited";

    private static void editedSet(float max) {
        AttributeSets.register(AttributeSetDef.of(
                EDITED,
                AttributeDef.of(AttributeSets.MAX_HEALTH, max, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(AttributeSets.HEALTH, max, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH)));
    }

    /** {@code pig} saved, taken out and loaded back into the level, as a world does on a reload. */
    private static Pig reload(GameTestHelper helper, Pig pig) {
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        pig.discard();
        Pig loaded = EntityType.PIG.create(helper.getLevel());
        assertTrue(helper, "a pig to load into", loaded != null);
        loaded.load(saved);
        assertTrue(helper, "back in the level", helper.getLevel().addFreshEntity(loaded));
        ESLevelRuntime.tick(loaded);
        assertTrue(helper, "its ability system came back with it", AbilitySystems.of(loaded) != null);
        return loaded;
    }

    /**
     * A mob that turns into another starts again — a zombie turned drowned has the drowned's bases, so the mark
     * that the zombie started does not go with it: the drowned, which keeps the prefab, starts at the sets' numbers.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMobThatTurnsIntoAnotherStartsAgain(GameTestHelper helper) {
        buildFloor(helper);
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        system(helper, zombie, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertVitals(helper, "the zombie, started", zombie, 400f, 400f);

        // as Minecraft turns one: the new mob, then the event (Zombie.convertToZombieType)
        Drowned drowned = zombie.convertTo(EntityType.DROWNED, true);
        assertTrue(helper, "a drowned", drowned != null);
        EventHooks.onLivingConvert(zombie, drowned);
        ESLevelRuntime.tick(drowned);

        assertTrue(helper, "it kept the prefab", AbilitySystems.of(drowned) != null);
        assertVitals(helper, "⭐ the drowned, started again at the sets'", drowned, 400f, 400f);
        done(helper, drowned);
    }

    // ---- changes on either side ----

    /**
     * A permanent change to the ceiling is the body's — at once, and still a few ticks later, where it used to
     * be put back to Minecraft's the next tick. Minecraft's own changes go on composing with it: Health Boost on top of
     * it, a permanent change of ours while the boost is on, and the boost wearing off, each counted once.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPermanentChangeToTheCeilingIsTheBodys(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));

        system.applyEffectToSelf(EffectDef.instant(
                "estest:vitals_raise", EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 100f)));
        assertEq(helper, "⭐ raised: Minecraft's ceiling at once", 500f, pig.getMaxHealth(), EPS);
        assertEq(helper, "and es:max_health at once", 500f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        for (int i = 0; i < 3; i++) {
            ESLevelRuntime.tick(pig);
        }
        assertEq(helper, "⭐ and three ticks on, not put back", 500f, pig.getMaxHealth(), EPS);
        assertEq(helper, "es:max_health with it", 500f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "on Minecraft's base", 500d, base(pig), EPS);

        // Health Boost I: four more, Minecraft's
        pig.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 0));
        ESLevelRuntime.tick(pig);
        assertEq(helper, "the boost on top", 504f, pig.getMaxHealth(), EPS);
        assertEq(helper, "and taken back into es:max_health", 504f, system.attribute(AttributeSets.MAX_HEALTH), EPS);

        system.applyEffectToSelf(EffectDef.instant(
                "estest:vitals_lower", EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, -50f)));
        assertEq(helper, "⭐ lowered under the boost: both counted once", 454f, pig.getMaxHealth(), EPS);
        assertEq(helper, "and es:max_health at once", 454f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        ESLevelRuntime.tick(pig);
        assertEq(helper, "and a tick on", 454f, pig.getMaxHealth(), EPS);

        pig.removeEffect(MobEffects.HEALTH_BOOST);
        ESLevelRuntime.tick(pig);
        assertEq(helper, "⭐ the boost gone: ours left", 450f, pig.getMaxHealth(), EPS);
        assertEq(helper, "es:max_health with it", 450f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        done(helper, pig);
    }

    /**
     * Both sides moved before the next tick: a write straight into the ceiling's base — what an execution's
     * output does ({@code ActiveEffects}' execution pass) — and Health Boost going on, in the same tick. The next tick
     * counts each once: our hundred on Minecraft's base, the boost's four on top.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void bothSidesMovingInOneTickAreEachCountedOnce(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));

        pig.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 0));
        system.attributes().setBase(AttributeSets.MAX_HEALTH, 500f);
        ESLevelRuntime.tick(pig);

        assertEq(helper, "⭐ ours on Minecraft's base", 500d, base(pig), EPS);
        assertEq(helper, "⭐ the boost on top", 504f, pig.getMaxHealth(), EPS);
        assertEq(helper, "es:max_health the body's", 504f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        done(helper, pig);
    }

    /**
     * A write straight into {@code es:health}'s base is the body's at once, as one through {@code writeBase} is — a
     * mod's {@code attributes().setBase}, an execution's output — and still is a tick later, where Minecraft's used to
     * be taken back over it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWriteStraightIntoTheHealthIsTheBodysAtOnce(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        Executions.register(DRAIN, (context, output) -> output.add(AttributeSets.HEALTH, -50f));
        assertVitals(helper, "started", pig, 400f, 400f);

        system.attributes().setBase(AttributeSets.HEALTH, 150f);
        assertEq(helper, "⭐ straight into the base: Minecraft's health at once", 150f, pig.getHealth(), EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ and a tick on", pig, 150f, 400f);

        system.applyEffectToSelf(
                EffectDef.builder("estest:vitals_drain_effect").execution(DRAIN).build());
        assertEq(helper, "⭐ an execution's: Minecraft's health at once", 100f, pig.getHealth(), EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ and a tick on", pig, 100f, 400f);
        done(helper, pig);
    }

    /**
     * A write made while Minecraft's health is being taken in — a listener answering the drop, as a graph's Wait
     * Attribute Change does — is the body's like any other: the low health healed by fifty is Minecraft's too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWriteAnsweringMinecraftsHealthIsTheBodysToo(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        boolean[] answered = {false};
        system.attributes().addListener((owner, def, was, now) -> {
            if (def.id().equals(AttributeSets.HEALTH) && now < 100f && !answered[0]) {
                answered[0] = true;
                owner.setBase(AttributeSets.HEALTH, now + 50f);
            }
        });

        pig.setHealth(60f);
        ESLevelRuntime.tick(pig);
        assertTrue(helper, "the drop was answered", answered[0]);
        assertEq(helper, "⭐ the answer is Minecraft's health", 110f, pig.getHealth(), EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ and a tick on", pig, 110f, 400f);
        done(helper, pig);
    }

    /**
     * Minecraft's health is not cut down to a ceiling of ours that has not taken in Minecraft's yet: healed past it —
     * Health Boost put on this tick — es:health is held under the old ceiling until the next tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHealthAboveAStaleCeilingIsNotCutDown(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        pig.setHealth(390f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "hurt", pig, 390f, 400f);

        pig.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 0));
        system.applyEffectToSelf(
                EffectDef.instant("estest:vitals_mend", EffectModifier.of(AttributeSets.HEALING, ModOp.ADD_BASE, 14f)));
        assertEq(helper, "⭐ healed past the old ceiling: Minecraft's health kept", 404f, pig.getHealth(), EPS);
        assertEq(
                helper,
                "es:health under its ceiling until the next tick",
                400f,
                system.attribute(AttributeSets.HEALTH),
                EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ a tick on: both the body's", pig, 404f, 404f);
        done(helper, pig);
    }

    /**
     * An attribute set given to a body already bridged is not a write: its health stays Minecraft's three, though the
     * set brings fifty under a ceiling of four — then taken in from Minecraft at the next tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSetGivenLaterLeavesTheHealthAsItWas(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(AttributeSets.COMBAT));
        AttributeSetDef later = AttributeSets.register(AttributeSetDef.of(
                LATER,
                AttributeDef.of(AttributeSets.MAX_HEALTH, 4f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(AttributeSets.HEALTH, 50f, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH)));
        pig.setHealth(3f);
        ESLevelRuntime.tick(pig);
        assertTrue(helper, "no health of its own yet", !system.attributes().has(AttributeSets.HEALTH));

        system.grantAttributeSet(later);
        assertTrue(helper, "given it", system.attributes().has(AttributeSets.HEALTH));
        assertEq(helper, "⭐ Minecraft's health as it was", 3f, pig.getHealth(), EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ and a tick on, taken in from Minecraft", pig, 3f, 10f);
        done(helper, pig);
    }

    /**
     * A level that does not set the health leaves Minecraft's as it is, though Minecraft's moved since the last tick
     * took it in — the level's ceiling takes it in on the way.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLevelLeavesAHealthItDoesNotSet(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(LEVELLED, AttributeSets.COMBAT));
        assertVitals(helper, "level one", pig, 100f, 100f);
        pig.setHealth(70f);

        system.initAttributeSetDefaults(3, false);
        assertVitals(helper, "⭐ level three: Minecraft's seventy kept", pig, 70f, 300f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "and a tick on", pig, 70f, 300f);
        done(helper, pig);
    }

    /**
     * A NaN written into the health is refused, not given to Minecraft — a body at NaN never dies — and not looped on:
     * es:health is Minecraft's again by the next tick, or at once through {@code writeBase}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNaNWrittenIntoTheHealthIsRefused(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(BOSS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        assertVitals(helper, "started", pig, 400f, 400f);

        system.attributes().setBase(AttributeSets.HEALTH, Float.NaN);
        assertEq(helper, "⭐ straight into the base: Minecraft's untouched", 400f, pig.getHealth(), EPS);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "⭐ and es:health Minecraft's a tick on", pig, 400f, 400f);

        system.writeBase(AttributeSets.HEALTH, Float.NaN);
        assertEq(helper, "⭐ through writeBase: Minecraft's untouched", 400f, pig.getHealth(), EPS);
        assertEq(helper, "and es:health Minecraft's at once", 400f, system.attribute(AttributeSets.HEALTH), EPS);
        done(helper, pig);
    }

    /**
     * A level's ceiling is the body's base — Unreal's {@code InitAttributeSetDefaults}, at once: what else is on
     * the body stays on top of it (a Health Boost is not taken in as part of the level's number), a level gained leaves
     * the health where it was, and starting over at a level refills it under the new ceiling, not the old one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLevelsCeilingIsTheBodysBase(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, 1, 1);
        AbilitySystemComponent system = system(helper, pig, List.of(LEVELLED, AttributeSets.COMBAT));
        assertVitals(helper, "level one", pig, 100f, 100f);
        pig.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 0));
        pig.setHealth(60f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "boosted, hurt", pig, 60f, 104f);

        system.initAttributeSetDefaults(3, false);
        assertEq(helper, "⭐ level three: the level's ceiling on Minecraft's base", 300d, base(pig), EPS);
        assertVitals(helper, "⭐ the boost still on top, the health left", pig, 60f, 304f);

        system.initAttributeSetDefaults(5, true);
        assertVitals(helper, "⭐ started over at five: refilled under the new ceiling", pig, 500f, 504f);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "and a tick on", pig, 500f, 504f);

        pig.removeEffect(MobEffects.HEALTH_BOOST);
        ESLevelRuntime.tick(pig);
        assertVitals(helper, "the boost over: the level's", pig, 500f, 500f);
        done(helper, pig);
    }

    // ---- a client's copy ----

    /**
     * A client's copy never writes the body: it is not started at its sets' numbers and does not mark the body,
     * and a change to its ceiling's base is not pushed into Minecraft's — only the server's copy does either.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientsCopyNeverWritesTheBody(GameTestHelper helper) {
        buildFloor(helper);
        defineSets();
        Pig pig = pig(helper, 1, 1);
        AbilityCopies.Copy copy = new AbilityCopies.Copy(false).hostedBy(pig);
        copy.setAttributeSets(List.of(BOSS));
        AbilityCopies.loaded(copy);

        assertEq(helper, "⭐ the body's own ceiling", 10f, pig.getMaxHealth(), EPS);
        assertEq(helper, "and health", 10f, pig.getHealth(), EPS);
        assertTrue(helper, "⭐ not marked started", !started(pig));
        assertEq(helper, "the copy reads the body", 10f, copy.attribute(AttributeSets.MAX_HEALTH), EPS);

        copy.attributes().setBase(AttributeSets.MAX_HEALTH, 500f);
        VanillaAttributeBridge.reconcileVitals(copy, pig);
        assertEq(helper, "⭐ a change on the copy is not pushed into the body", 10d, base(pig), EPS);
        copy.attributes().setBase(AttributeSets.HEALTH, 3f);
        assertEq(helper, "⭐ nor a write of its health", 10f, pig.getHealth(), EPS);
        done(helper, pig);
    }

    // ---- a player ----

    /**
     * A player who respawns is not started over: the mark that it started goes with it, and Minecraft gives the
     * new player the old one's attribute bases and a full health bar ({@code ServerPlayer.restoreFrom}) — so a permanent
     * change of ours outlives a death, and the player comes back full.
     *
     * <p>Without a prefab: a mock player's connection negotiated no channels, and a mount is sent to its own player
     * ({@code neoforge:sync_attachments}). So the mark — ours — and Minecraft's half are what is tested here; an ability
     * system loading onto a body that has the mark is {@link #aBodyLoadedFromASaveKeepsItsHealth}.
     */
    @GameTest(template = "empty", batch = PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRespawnedPlayerKeepsTheMarkThatItStarted(GameTestHelper helper) {
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        player = first;
        // started, and its ceiling raised for good since
        first.setData(ESAttachments.VITALS_STARTED, true);
        first.getAttribute(Attributes.MAX_HEALTH).setBaseValue(50d);

        first.setHealth(0f);
        first.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        ServerPlayer respawned = first.connection.player;
        player = respawned;
        assertTrue(helper, "a new player", respawned != first);

        assertTrue(helper, "⭐ still marked started: its sets' numbers are not written again", started(respawned));
        assertEq(helper, "the ceiling it had (Minecraft's)", 50f, respawned.getMaxHealth(), EPS);
        assertEq(helper, "and full (Minecraft's)", 50f, respawned.getHealth(), EPS);
        helper.getLevel().getServer().getPlayerList().remove(respawned);
        player = null;
        helper.succeed();
    }

    /** The player out of the level, passed or failed. */
    @AfterBatch(batch = PLAYER_BATCH)
    public static void removePlayer(ServerLevel level) {
        if (player != null) {
            level.getServer().getPlayerList().remove(player);
            player = null;
        }
    }
}
