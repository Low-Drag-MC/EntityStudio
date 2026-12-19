package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * {@link VanillaRule#MELEE}, how much of Minecraft's own melee a body deals (doc 94, gap 5): a mob's blow and a player's
 * click scaled by their striker's dial and refused at 0 — a player's on the server, whatever the client sent — and
 * nothing else touched: an arrow, an effect, an effect a player lands on a thing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaMeleeGameTest {

    private static final float EPS = 1e-3f;

    private static final EffectDef BLOW =
            EffectDef.builder("estest:melee_blow").execution(DamageExecution.ID).build();

    private VanillaMeleeGameTest() {}

    /**
     * A zombie's blow, its own melee, lands whole at the dial's 1, half at 0.5, and at 0 not at all — no damage, no
     * shove, the target not even made invulnerable for a moment. Its arrow and its effect are not its melee: at 0 they
     * still land.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobsBlowIsScaledByItsMeleeDial(GameTestHelper helper) {
        buildFloor(helper);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(3, 2, 1));
        zombie.setNoAi(true);
        AbilitySystemComponent striker = withAbilitySystem(zombie);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        frameThenTick(zombie);
        assertEq(
                helper,
                "set up: the dial is there, at 1",
                1f,
                VanillaDamageBridge.factor(zombie, VanillaRule.MELEE),
                EPS);

        float whole = lost(pig, () -> zombie.doHurtTarget(pig));
        assertTrue(helper, "set up: its blow lands", whole > 1f);

        dial(striker, 0.5f);
        assertEq(helper, "⭐ at 0.5 half of it", whole * 0.5f, lost(pig, () -> zombie.doHurtTarget(pig)), EPS);

        dial(striker, 0f);
        assertEq(helper, "⭐ at 0 none of it", 0f, lost(pig, () -> zombie.doHurtTarget(pig)), EPS);
        assertEq(helper, "⭐ nor a shove", 0.0, pig.getDeltaMovement().horizontalDistance(), 1e-6);
        assertEq(helper, "and the target is not made invulnerable by it", 0, pig.invulnerableTime);

        Arrow arrow = new Arrow(EntityType.ARROW, helper.getLevel());
        arrow.setOwner(zombie);
        assertEq(
                helper,
                "⭐ its arrow is not its melee",
                4f,
                lost(pig, () -> pig.hurt(helper.getLevel().damageSources().arrow(arrow, zombie), 4f)),
                EPS);
        assertTrue(
                helper,
                "⭐ nor its effect",
                lost(pig, () -> striker.applySpecToTargets(TargetDataHandle.fromActor(pig), spec(striker, 4f), null))
                        > 1f);
        helper.succeed();
    }

    /** A bee's sting is its melee too, though Minecraft gives it a damage type of its own. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBeesStingIsScaledByItsMeleeDial(GameTestHelper helper) {
        buildFloor(helper);
        Bee bee = helper.spawn(EntityType.BEE, new BlockPos(3, 2, 1));
        bee.setNoAi(true);
        AbilitySystemComponent striker = withAbilitySystem(bee);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        frameThenTick(bee);

        float whole = lost(pig, () -> bee.doHurtTarget(pig));
        assertTrue(helper, "set up: its sting lands", whole > 1f);
        dial(striker, 0.5f);
        assertEq(helper, "⭐ at 0.5 half of it", whole * 0.5f, lost(pig, () -> bee.doHurtTarget(pig)), EPS);
        dial(striker, 0f);
        assertEq(helper, "⭐ at 0 none of it", 0f, lost(pig, () -> bee.doHurtTarget(pig)), EPS);
        helper.succeed();
    }

    /**
     * A player's click, Minecraft's melee, on the server: scaled by the player's dial like a mob's blow, and at 0 refused
     * before any of it happens — on a living body (no damage, no shove) and on a thing (a boat takes nothing). The
     * player's own effect on the same boat still lands: it is their move, not Minecraft's melee.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayersClickIsScaledByTheirMeleeDialAndRefusedAtZero(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer player = player(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 2)));
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        try {
            AbilitySystemComponent swordsman = withAbilitySystem(player);
            player.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(10.0);
            assertEq(
                    helper,
                    "set up: the dial is there, at 1",
                    1f,
                    VanillaDamageBridge.factor(player, VanillaRule.MELEE),
                    EPS);

            float whole = lost(pig, () -> click(player, pig));
            assertTrue(helper, "set up: the click lands", whole > 1f);
            dial(swordsman, 0.5f);
            assertEq(helper, "⭐ at 0.5 half of it", whole * 0.5f, lost(pig, () -> click(player, pig)), EPS);

            dial(swordsman, 0f);
            assertEq(helper, "⭐ at 0 none of it", 0f, lost(pig, () -> click(player, pig)), EPS);
            assertEq(helper, "⭐ nor a shove", 0.0, pig.getDeltaMovement().horizontalDistance(), 1e-6);
            click(player, boat);
            assertEq(helper, "⭐ and a thing takes nothing either", 0f, boat.getDamage(), EPS);

            swordsman.applySpecToTargets(TargetDataHandle.fromActor(boat), spec(swordsman, 2f), null);
            assertEq(helper, "⭐ the player's own effect on it still lands", 20f, boat.getDamage(), EPS);
        } finally {
            boat.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A blow, from fresh: the target at full health, still, and open to being hurt. */
    private static float lost(LivingEntity target, Runnable blow) {
        target.setHealth(target.getMaxHealth());
        target.invulnerableTime = 0;
        target.hurtTime = 0;
        target.setDeltaMovement(Vec3.ZERO);
        target.hasImpulse = false;
        blow.run();
        return target.getMaxHealth() - target.getHealth();
    }

    /** A click as the server takes it, each from the same charge. */
    private static void click(ServerPlayer player, Entity target) {
        player.resetAttackStrengthTicker();
        player.attack(target);
    }

    private static void dial(AbilitySystemComponent system, float value) {
        system.attributes().setBase(VanillaRule.MELEE.attribute(), value);
    }

    private static EffectSpec spec(AbilitySystemComponent by, float raw) {
        Entity host = by.hostEntity();
        return by.makeOutgoingSpec(BLOW, 1, EffectContext.from(host, host))
                .setByCaller(DamageExecution.DAMAGE_CALLER, raw);
    }

    private static AbilitySystemComponent withAbilitySystem(Entity entity) {
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, ESAssets.NONE, () -> {
            ESObject root = new ESObject();
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
            root.addComponent(system);
            return root;
        });
        return tree.root().getComponent(AbilitySystemComponent.class);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 4.5)));
        // a mount is sent to the player and to every player tracking it, mock players included, whose connections take
        // no attachments until told they do (as DefaultPlayerBodyGameTest)
        for (ServerPlayer each : helper.getLevel().getServer().getPlayerList().getPlayers()) {
            ChannelAttributes.getOrCreateCommonChannels(each.connection.getConnection(), ConnectionProtocol.PLAY)
                    .add(SyncAttachmentsPayload.TYPE.id());
        }
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        IESEntity body = IESEntity.of(player);
        for (ESMount mount : List.copyOf(body.esMounts())) {
            body.removeESMount(mount.id());
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
