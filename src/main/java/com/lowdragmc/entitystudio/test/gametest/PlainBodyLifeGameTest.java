package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodySync;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * How long the effects on a body with no ability system are kept: while Minecraft has the body, and no clock of theirs
 * running while it does not tick. What {@link PlainBodyEffects} holds is static, so what it does not let go of stays for
 * as long as the game runs.
 */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class PlainBodyLifeGameTest {

    private static final String CURSE = "estest:pbl_curse";
    private static final GameplayTag STATE = GameplayTag.of("state.pbl.cursed");
    private static final GameplayTag CUE = GameplayTag.of("gameplaycue.pbl.cursed");

    private PlainBodyLifeGameTest() {}

    /** A state, armour, one of Minecraft's effects and a cue: everything an effect puts on a body. */
    private static EffectSpec curse(float seconds) {
        return EffectSpec.of(EffectDef.builder(CURSE)
                .lasting(seconds)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(STATE)))
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:glowing", 0))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 6f))
                .cue(EffectCue.of(GameplayTagContainer.of(CUE)))
                .build());
    }

    private static void curse(GameTestHelper helper, LivingEntity body, float seconds) {
        int bare = body.getArmorValue();
        PlainBodyTarget.applyTo(body, null, curse(seconds), 0);
        assertTrue(helper, "cursed", cursed(body));
        assertEq(helper, "armoured", bare + 6, body.getArmorValue());
        assertTrue(helper, "glowing", body.hasEffect(MobEffects.GLOWING));
    }

    private static boolean cursed(Entity body) {
        return PlainBodyEffects.hasTag(body, STATE);
    }

    private static void assertClean(GameTestHelper helper, String who, LivingEntity body, int armour) {
        assertTrue(helper, "⭐ nothing kept of " + who, PlainBodyEffects.of(body) == null);
        assertTrue(helper, "⭐ nor held by it", !BodyTags.of(body).hasTag(STATE));
        assertEq(helper, "⭐ nor its armour", armour, body.getArmorValue());
        assertTrue(helper, "⭐ nor its glow", !body.hasEffect(MobEffects.GLOWING));
    }

    private static void logOut(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** Out where Minecraft ticks nothing, a second's curse stays as it is, and runs out a second after the pig is back. */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void aBodyTooFarToTickKeepsItsEffectsAsTheyAre(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        Vec3 home = pig.position();
        curse(helper, pig, 1f);
        pig.setPos(home.add(0, 0, 4096));
        assertTrue(helper, "nothing ticks there", !helper.getLevel().isPositionEntityTicking(pig.blockPosition()));
        helper.runAfterDelay(40, () -> {
            assertTrue(helper, "it is alive", pig.isAlive());
            assertTrue(helper, "⭐ still cursed", cursed(pig));
            pig.setPos(home);
        });
        helper.runAfterDelay(55, () -> assertTrue(helper, "⭐ and has the second it had", cursed(pig)));
        helper.runAfterDelay(65, () -> {
            assertClean(helper, "the pig", pig, 0);
            helper.succeed();
        });
    }

    /** A body riding another is ticked by what carries it. */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void aRidersEffectsRunOut(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        Minecart cart = helper.spawn(EntityType.MINECART, new BlockPos(2, 2, 2));
        assertTrue(helper, "riding", pig.startRiding(cart, true));
        curse(helper, pig, 0.5f);
        helper.runAfterDelay(15, () -> {
            assertTrue(helper, "still riding", pig.getVehicle() == cart);
            assertClean(helper, "the rider", pig, 0);
            helper.succeed();
        });
    }

    /**
     * A chunk unloading takes what is kept of its bodies with it, and the pig loaded again, another object, has none of
     * it.
     */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void aBodyUnloadedWithItsChunkIsLetGoOf(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos far = helper.absolutePos(new BlockPos(2, 60, 2)).offset(0, 0, 1024);
        int chunkX = far.getX() >> 4;
        int chunkZ = far.getZ() >> 4;
        Pig[] pig = new Pig[1];
        level.setChunkForced(chunkX, chunkZ, true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", level.isPositionEntityTicking(far)))
                .thenExecute(() -> {
                    pig[0] = EntityType.PIG.create(level);
                    pig[0].moveTo(far, 0f, 0f);
                    pig[0].setNoGravity(true);
                    pig[0].setNoAi(true);
                    pig[0].setPersistenceRequired();
                    level.addFreshEntity(pig[0]);
                    curse(helper, pig[0], 600f);
                    level.setChunkForced(chunkX, chunkZ, false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "unloaded", pig[0].isRemoved()))
                .thenExecuteAfter(2, () -> {
                    assertTrue(helper, "⭐ let go of", PlainBodyEffects.of(pig[0]) == null);
                    assertTrue(helper, "⭐ and nothing waiting to be told", PlainBodySync.take(pig[0]) == null);
                    level.setChunkForced(chunkX, chunkZ, true);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "loaded again",
                        level.getEntity(pig[0].getUUID()) instanceof Pig back && back != pig[0]))
                .thenExecute(() -> {
                    Pig back = (Pig) level.getEntity(pig[0].getUUID());
                    assertClean(helper, "the pig loaded again", back, 0);
                    back.discard();
                    level.setChunkForced(chunkX, chunkZ, false);
                })
                .thenSucceed();
    }

    /** A level closing takes its bodies' with it. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aLevelThatClosesIsLetGoOf(GameTestHelper helper) {
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel sandbox =
                Sandboxes.create(helper.getLevel().getServer(), SimulationStage.FLAT, SimulationMode.PLAY, owner);
        Pig pig;
        try {
            BlockPos at = new BlockPos(0, -58, 0);
            sandbox.getChunkAt(at);
            pig = EntityType.PIG.create(sandbox);
            pig.moveTo(at, 0f, 0f);
            sandbox.addFreshEntity(pig);
            curse(helper, pig, 600f);
            assertEq(helper, "one kept there", 1, PlainBodyEffects.count(sandbox));
        } finally {
            Sandboxes.close(sandbox);
            logOut(helper, owner);
        }
        helper.succeedWhen(() -> {
            assertTrue(
                    helper, "the level is gone", helper.getLevel().getServer().getLevel(sandbox.dimension()) == null);
            assertEq(helper, "⭐ nothing kept there", 0, PlainBodyEffects.count(sandbox));
            assertTrue(helper, "⭐ nor waiting to be told", PlainBodySync.take(pig) == null);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void aPlayerWhoLogsOutIsLetGoOf(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setPos(helper.absoluteVec(new Vec3(2, 2, 2)));
        curse(helper, player, 600f);
        logOut(helper, player);
        helper.runAfterDelay(2, () -> {
            assertTrue(helper, "⭐ let go of", PlainBodyEffects.of(player) == null);
            assertTrue(helper, "⭐ nothing waiting to be told", PlainBodySync.take(player) == null);
            helper.succeed();
        });
    }

    /**
     * A player back from death, or out of the End, is another object under the same id: it starts with nothing, and what
     * is put on it is its own — the old one let go of late takes nothing off it.
     */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void aPlayerMadeAnewStartsWithNothing(GameTestHelper helper) {
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        first.setPos(helper.absoluteVec(new Vec3(2, 2, 2)));
        PlayerList players = helper.getLevel().getServer().getPlayerList();
        ServerPlayer[] now = {first};
        try {
            curse(helper, first, 600f);
            now[0] = players.respawn(first, true, Entity.RemovalReason.CHANGED_DIMENSION);
            assertTrue(helper, "out of the End as another object", now[0] != first);
            assertClean(helper, "the one out of the End", now[0], 0);

            curse(helper, now[0], 600f);
            now[0].kill();
            now[0] = players.respawn(now[0], false, Entity.RemovalReason.KILLED);
            assertClean(helper, "the one back from death", now[0], 0);
            curse(helper, now[0], 600f);
        } catch (RuntimeException e) {
            logOut(helper, now[0]);
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                assertTrue(helper, "⭐ its own curse stays", cursed(now[0]));
                assertEq(helper, "⭐ and its armour", 6, now[0].getArmorValue());
            } finally {
                logOut(helper, now[0]);
            }
            helper.succeed();
        });
    }

    /** Through a portal a player is the same object, a mob another: the one keeps what is on it, the other starts anew. */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void aPortalTakesAPlayersAlongAndNotAMobs(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        assertTrue(helper, "there is a Nether", nether != null);
        DimensionTransition through = new DimensionTransition(
                nether, new Vec3(0.5, 130, 0.5), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING);
        Pig pig = pig(helper, new BlockPos(4, 2, 4));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setPos(helper.absoluteVec(new Vec3(2, 2, 2)));
        try {
            curse(helper, player, 600f);
            player.changeDimension(through);
            assertTrue(helper, "in the Nether", player.level() == nether);
            assertTrue(helper, "⭐ the player cursed still", cursed(player));
            assertTrue(helper, "⭐ and glowing", player.hasEffect(MobEffects.GLOWING));

            curse(helper, pig, 600f);
            Entity there = pig.changeDimension(through);
            assertTrue(helper, "the pig is another there", there instanceof Pig && there != pig);
            assertClean(helper, "the pig there", (Pig) there, 0);
            there.discard();
        } catch (RuntimeException e) {
            logOut(helper, player);
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                assertTrue(helper, "⭐ let go of the pig here", PlainBodyEffects.of(pig) == null);
                assertTrue(helper, "⭐ the player glowing ticks later", player.hasEffect(MobEffects.GLOWING));
                PlainBodyEffects.of(player).removeMatching(EffectQuery.ofDefinition(CURSE), null);
                assertTrue(helper, "⭐ and not once cured", !player.hasEffect(MobEffects.GLOWING));
            } finally {
                logOut(helper, player);
            }
            helper.succeed();
        });
    }

    /** A zombie turned drowned is another body. */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void aBodyTurnedIntoAnotherStartsWithNothing(GameTestHelper helper) {
        buildFloor(helper);
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        int bare = zombie.getArmorValue();
        curse(helper, zombie, 600f);
        Zombie drowned = zombie.convertTo(EntityType.DROWNED, true);
        assertTrue(helper, "turned", drowned != null);
        assertClean(helper, "what it turned into", drowned, bare);
        helper.runAfterDelay(2, () -> {
            assertTrue(helper, "⭐ what it was let go of", PlainBodyEffects.of(zombie) == null);
            drowned.discard();
            helper.succeed();
        });
    }

    /** What the effects on a body gave it goes as it gets an ability system, the potion effect with the rest. */
    @GameTest(template = "empty")
    public static void anAbilitySystemArrivingTakesEverythingOff(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        curse(helper, pig, 600f);
        AbilitySystemComponent system = systemOn(pig);
        assertTrue(helper, "the system runs on it", system.hostEntity() == pig);
        assertClean(helper, "the pig with a system", pig, 0);
        helper.succeed();
    }

    private static AbilitySystemComponent systemOn(LivingEntity body) {
        return giveBlueprintUnresolved(
                        body,
                        montageSlotBlueprint("idle"),
                        clipLibrary(ref -> null, ref -> null),
                        root -> root.addComponent(new AbilitySystemComponent()))
                .owner()
                .getComponent(AbilitySystemComponent.class);
    }

    /**
     * An effect whose attacker is gone goes on reading the attacker's numbers, and keeps no more of it than those: what
     * listened to them reaches the attacker, its level with it.
     */
    @GameTest(template = "empty")
    public static void anEffectKeepsOnlyTheNumbersOfAnAttackerThatIsGone(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        AbilitySystemComponent attacker = systemOn(pig(helper, new BlockPos(4, 2, 4)));
        int[] told = {0};
        attacker.attributes().addListener((owner, def, before, now) -> told[0]++);
        EffectSpec landed = new EffectSpec(curse(30f).def(), 1, EffectContext.NONE, attacker.attributes());
        PlainBodyTarget.applyTo(pig, null, landed, 0);
        attacker.owner().tree().destroy();

        AttributeContainer left =
                PlainBodyEffects.of(pig).active().getFirst().spec().liveSource();
        left.setBase(AttributeSets.ATTACK_POWER, 9f);
        assertEq(helper, "still read", 9f, left.current(AttributeSets.ATTACK_POWER), 1e-4f);
        assertEq(helper, "⭐ and nobody listening", 0, told[0]);
        helper.succeed();
    }

    /** Once an effect has taken the last of its health, one that gives some back does not bring a body back to life. */
    @GameTest(template = "empty")
    public static void aDeadBodyIsNotGivenItsHealthBack(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        PlainBodyTarget parked = PlainBodyEffects.park(pig);
        parked.apply(EffectSpec.of(health("estest:pbl_drain", -100f)), 0);
        assertTrue(helper, "dead", pig.isDeadOrDying());
        parked.apply(EffectSpec.of(health("estest:pbl_mend", 5f)), 0);
        assertTrue(helper, "⭐ and stays so", pig.isDeadOrDying());
        assertEq(helper, "⭐ with nothing left", 0f, parked.attributes().current(AttributeSets.HEALTH), 1e-4f);
        helper.succeed();
    }

    private static EffectDef health(String id, float by) {
        return EffectDef.builder(id)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, by))
                .build();
    }

    /** Damage nobody is named behind is nobody's, whoever struck the body first. */
    @GameTest(template = "empty")
    public static void damageNobodyIsBehindIsNotTheFirstAttackers(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        Pig first = pig(helper, new BlockPos(4, 2, 4));
        PlainBodyTarget.applyTo(pig, first, curse(30f), first.getId());
        assertTrue(helper, "cursed", cursed(pig));

        EffectDef trap = EffectDef.builder("estest:pbl_trap")
                .modifier(EffectModifier.of(AttributeSets.DAMAGE, ModOp.ADD_BASE, 2f))
                .build();
        PlainBodyTarget.applyTo(pig, null, EffectSpec.of(trap), 0);
        assertTrue(helper, "it hurt", pig.getHealth() < pig.getMaxHealth());
        assertTrue(helper, "⭐ and is nobody's", pig.getLastDamageSource().getEntity() == null);
        helper.succeed();
    }
}
