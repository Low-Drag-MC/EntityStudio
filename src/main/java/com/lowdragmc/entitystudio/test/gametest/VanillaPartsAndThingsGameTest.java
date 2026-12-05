package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * An effect's damage on what vanilla's melee hurts and an ability system used to pass over: something not alive (a
 * boat, an end crystal) and the ender dragon, whose parts are what a swing meets.
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaPartsAndThingsGameTest {

    private static final float EPS = 1e-3f;

    /** The shipped formula, worth what the caller sets. */
    private static final EffectDef BLOW = EffectDef.builder("estest:things_blow")
            .execution(DamageExecution.ID)
            .build();

    /** A lasting effect: nothing not alive holds one. */
    private static final EffectDef LINGER = EffectDef.builder("estest:things_linger")
            .lasting(10f)
            .modifier(EffectModifier.of(AttributeSets.DAMAGE_TAKEN, ModOp.ADD_BASE, 0.5f))
            .build();

    private VanillaPartsAndThingsGameTest() {}

    /**
     * A boat takes an effect's blow as vanilla's own scale has it (ten times the blow, broken past 40), after its On
     * Damage Incoming, and tells On Any Damage; an end crystal is broken by any blow and goes off. A lasting effect is
     * not kept.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectBreaksWhatIsNotAlive(GameTestHelper helper) {
        AbilitySystemComponent swordsman = withAbilitySystem(pig(helper, new BlockPos(1, 2, 1)));
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        List<Float> told = new ArrayList<>();
        Subscription heard = Body.of(boat).onAnyDamage(info -> told.add(info.amount()));
        Subscription halved = Body.of(boat).onDamageIncoming(incoming -> incoming.setAmount(incoming.amount() / 2f));
        try {
            hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 2f);
        } finally {
            halved.close();
        }
        assertEq(
                helper,
                "⭐ the boat took what its On Damage Incoming left, at vanilla's ten",
                10f,
                boat.getDamage(),
                EPS);
        assertEq(helper, "and told On Any Damage", List.of(1f), told);
        assertTrue(helper, "and is still there", !boat.isRemoved());
        assertEq(
                helper,
                "a lasting effect has nothing to stay on",
                0,
                swordsman.applySpecToTargets(TargetDataHandle.fromActor(boat), spec(swordsman, LINGER, 0f), null));
        hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 10f);
        heard.close();
        assertTrue(helper, "⭐ enough of one breaks it", boat.isRemoved());

        EndCrystal crystal = helper.spawn(EntityType.END_CRYSTAL, new BlockPos(5, 2, 1));
        List<Entity> blasts = new ArrayList<>();
        Consumer<ExplosionEvent.Start> stop = event -> {
            if (event.getExplosion().getDirectSourceEntity() == crystal) {
                blasts.add(crystal);
                // its blast would reach the tests beside this one
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ExplosionEvent.Start.class, stop);
        try {
            hit(swordsman, TargetDataHandle.fromActor(crystal), BLOW, 1f);
        } finally {
            NeoForge.EVENT_BUS.unregister(stop);
        }
        assertTrue(helper, "⭐ an end crystal is broken by any blow", crystal.isRemoved());
        assertEq(helper, "and goes off, as vanilla's", 1, blasts.size());
        helper.succeed();
    }

    /**
     * A player's effect on the ender dragon goes in by the part it hit, and the dragon works out what that is worth as
     * vanilla's does: the head whole, anywhere else a quarter and one. Two in one tick both land. Anybody but a player
     * does it nothing (vanilla's rule). Two parts one sweep met are one body hit once, and a hit on a part survives the
     * wire.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectReachesTheDragonByThePartItHit(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        EnderDragon dragon = helper.spawn(EntityType.ENDER_DRAGON, new BlockPos(4, 4, 4));
        try {
            // where it is: a dragon flying breaks the blocks it flies through
            dragon.setNoAi(true);
            AbilitySystemComponent swordsman = withAbilitySystem(player);
            EnderDragonPart head = dragon.head;
            EnderDragonPart body = part(dragon, "body");

            assertEq(
                    helper,
                    "⭐ a blow on its head is the dragon's whole",
                    10f,
                    lost(dragon, () -> hit(swordsman, struck(head, player), BLOW, 10f)),
                    EPS);
            assertEq(
                    helper,
                    "⭐ on its body a quarter and one — and the same tick, past the cooldown the first left",
                    3.5f,
                    lost(dragon, () -> hit(swordsman, struck(body, player), BLOW, 10f)),
                    EPS);
            assertEq(
                    helper,
                    "the dragon named as a whole takes it as its body does",
                    3.5f,
                    lost(dragon, () -> hit(swordsman, TargetDataHandle.fromActor(dragon), BLOW, 10f)),
                    EPS);

            Entity pig = pig(helper, new BlockPos(1, 2, 1));
            AbilitySystemComponent npc = withAbilitySystem(pig);
            assertEq(
                    helper,
                    "⭐ anybody but a player does it nothing, as vanilla's rule",
                    0f,
                    lost(dragon, () -> hit(npc, struck(head, pig), BLOW, 10f)),
                    EPS);

            List<HitResult> both = List.of(found(head, player), found(body, player));
            assertEq(
                    helper,
                    "two parts one sweep met are one hit",
                    1,
                    HitResult.firstPerEntity(both).size());
            assertEq(helper, "on the dragon", List.of(dragon), HitResult.entities(both));

            CompoundTag wire = new CompoundTag();
            TargetDataTypes.writeHit(found(head, player), wire);
            assertTrue(
                    helper,
                    "a hit on a part read back by its id",
                    TargetDataTypes.readHit(wire, helper.getLevel()).entity() == head);
        } finally {
            dragon.discard();
            leave(helper, player);
        }
        helper.succeed();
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

    private static EffectSpec spec(AbilitySystemComponent by, EffectDef def, float raw) {
        Entity host = by.hostEntity();
        return by.makeOutgoingSpec(def, 1, EffectContext.from(host, host))
                .setByCaller(DamageExecution.DAMAGE_CALLER, raw);
    }

    private static void hit(AbilitySystemComponent by, TargetDataHandle targets, EffectDef def, float raw) {
        by.applySpecToTargets(targets, spec(by, def, raw), null);
    }

    private static HitResult found(Entity part, Entity from) {
        return HitResult.found(part, null, from.position(), null, true);
    }

    /** A hit on {@code part} as a sweep from {@code from} would find it. */
    private static TargetDataHandle struck(Entity part, Entity from) {
        return TargetDataHandle.fromHitResult(found(part, from));
    }

    private static float lost(LivingEntity body, Runnable hit) {
        float before = body.getHealth();
        hit.run();
        return before - body.getHealth();
    }

    private static EnderDragonPart part(EnderDragon dragon, String name) {
        for (EnderDragonPart part : dragon.getSubEntities()) {
            if (part.name.equals(name)) {
                return part;
            }
        }
        throw new IllegalStateException("the dragon has no " + name);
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
