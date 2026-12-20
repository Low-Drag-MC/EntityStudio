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
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.ActorClassFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AoeSelection;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.joml.Vector3f;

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
     * Damage Incoming, and tells On Any Damage and the attacker's On Instigated Any Damage; an end crystal is broken by
     * any blow and goes off. A lasting effect is not kept.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectBreaksWhatIsNotAlive(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent swordsman = withAbilitySystem(pig);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        List<Float> told = new ArrayList<>();
        List<Float> instigated = new ArrayList<>();
        Subscription heard = Body.of(boat).onAnyDamage(info -> told.add(info.amount()));
        Subscription dealt = Body.of(pig).onInstigatedAnyDamage(info -> instigated.add(info.amount()));
        Subscription halved = Body.of(boat).onDamageIncoming(incoming -> incoming.setAmount(incoming.amount() / 2f));
        try {
            hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 2f);
        } finally {
            heard.close();
            dealt.close();
            halved.close();
        }
        assertEq(
                helper,
                "⭐ the boat took what its On Damage Incoming left, at vanilla's ten",
                10f,
                boat.getDamage(),
                EPS);
        assertEq(helper, "and told On Any Damage", List.of(1f), told);
        assertEq(helper, "and the attacker's On Instigated Any Damage", List.of(1f), instigated);
        assertTrue(helper, "and is still there", !boat.isRemoved());
        assertEq(
                helper,
                "a lasting effect has nothing to stay on",
                0,
                swordsman.applySpecToTargets(TargetDataHandle.fromActor(boat), spec(swordsman, LINGER, 0f), null));
        hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 10f);
        assertTrue(helper, "⭐ enough of one breaks it", boat.isRemoved());
        assertEq(
                helper,
                "and a broken one takes nothing more",
                0,
                swordsman.applySpecToTargets(TargetDataHandle.fromActor(boat), spec(swordsman, BLOW, 1f), null));

        EndCrystal crystal = helper.spawn(EntityType.END_CRYSTAL, new BlockPos(5, 2, 1));
        int blasts = blastsOf(crystal, () -> hit(swordsman, TargetDataHandle.fromActor(crystal), BLOW, 1f));
        assertTrue(helper, "⭐ an end crystal is broken by any blow", crystal.isRemoved());
        assertEq(helper, "and goes off, as vanilla's", 1, blasts);
        helper.succeed();
    }

    /**
     * What keeps a living body from a blow keeps a thing from it too, and nothing is told of a blow that never came:
     * the thing's own invulnerability, On Damage Incoming cancelling it, the attacker's team.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsNotAliveIsKeptFromABlowAsALivingBodyIs(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent swordsman = withAbilitySystem(pig);

        Boat invulnerable = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        invulnerable.setInvulnerable(true);
        refused(helper, "⭐ an invulnerable boat takes nothing", swordsman, invulnerable, false);

        Boat refusing = helper.spawn(EntityType.BOAT, new BlockPos(5, 2, 1));
        refused(helper, "⭐ nor one whose On Damage Incoming cancels it", swordsman, refusing, true);

        Boat mate = helper.spawn(EntityType.BOAT, new BlockPos(1, 2, 3));
        GameplayTag side = GameplayTag.of("team.test.things");
        Teams.setTeam(pig, side);
        Teams.setTeam(mate, side);
        refused(helper, "⭐ nor a teammate's", swordsman, mate, false);
        helper.succeed();
    }

    /**
     * A player's effect on a thing passes what a player's own melee passes: a protection mod cancelling the attack
     * ({@link AttackEntityEvent}) keeps it, and what a player cannot attack (a dropped item) is not hit. Anybody else's
     * still lands, as an explosion's does.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayersEffectOnAThingPassesAPlayersMeleeGates(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        ItemEntity stick = helper.spawnItem(Items.STICK, new BlockPos(5, 2, 1));
        try {
            AbilitySystemComponent swordsman = withAbilitySystem(player);
            List<Entity> attackers = new ArrayList<>();
            Consumer<AttackEntityEvent> claim = event -> {
                if (event.getTarget() == boat) {
                    attackers.add(event.getEntity());
                    event.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AttackEntityEvent.class, claim);
            try {
                hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 2f);
            } finally {
                NeoForge.EVENT_BUS.unregister(claim);
            }
            assertEq(helper, "⭐ a protection mod cancelling the attack keeps the boat", 0f, boat.getDamage(), EPS);
            assertEq(helper, "and was told it was this player", List.of(player), attackers);
            hit(swordsman, TargetDataHandle.fromActor(boat), BLOW, 2f);
            assertEq(helper, "not cancelled, it lands", 20f, boat.getDamage(), EPS);

            hit(swordsman, TargetDataHandle.fromActor(stick), BLOW, 10f);
            assertTrue(helper, "⭐ what a player cannot attack is not hit", !stick.isRemoved());
            AbilitySystemComponent npc = withAbilitySystem(pig(helper, new BlockPos(1, 2, 1)));
            hit(npc, TargetDataHandle.fromActor(stick), BLOW, 10f);
            assertTrue(helper, "⭐ anybody else's lands", stick.isRemoved());
        } finally {
            boat.discard();
            stick.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A blow on {@code boat} takes nothing, and nothing is told of it. */
    private static void refused(
            GameTestHelper helper, String what, AbilitySystemComponent by, Boat boat, boolean cancelled) {
        List<Float> told = new ArrayList<>();
        Subscription heard = Body.of(boat).onAnyDamage(info -> told.add(info.amount()));
        Subscription asked = cancelled ? Body.of(boat).onDamageIncoming(DamageEvents.Incoming::cancel) : null;
        try {
            hit(by, TargetDataHandle.fromActor(boat), BLOW, 2f);
        } finally {
            heard.close();
            if (asked != null) {
                asked.close();
            }
        }
        assertEq(helper, what, 0f, boat.getDamage(), EPS);
        assertEq(helper, "and nothing told of it", List.of(), told);
    }

    /**
     * A player's effect on the ender dragon goes in by the part it hit, and the dragon works out what that is worth as
     * vanilla's does: the head whole, anywhere else a quarter and one. Two in one tick both land. Anybody but a player
     * does it nothing (vanilla's rule). Two parts one sweep met are one body hit once, a filter asks a part as its
     * dragon, and a hit on a part survives the wire.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectReachesTheDragonByThePartItHit(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        EnderDragon dragon = stillDragon(helper);
        try {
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
            assertEq(
                    helper,
                    "a hit's target data names the dragon",
                    List.of(dragon),
                    struck(head, player).actors(0));
            assertTrue(
                    helper,
                    "a filter asks a part as its dragon",
                    new TargetDataFilter(null, TargetDataFilter.Self.ANY, null, EnderDragon.class, false).passes(head)
                            && !TargetDataFilter.noSelf(dragon).passes(head));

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

    /**
     * An attack window's hit — what a combo lands — on the dragon's head, its body and an end crystal: the attack's
     * effect lands on each, by the part it met, and the dragon hears the hit on its head as its own.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttacksHitLandsOnTheDragonAndACrystal(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        EnderDragon dragon = stillDragon(helper);
        EndCrystal crystal = helper.spawn(EntityType.END_CRYSTAL, new BlockPos(1, 2, 1));
        try {
            AbilitySystemComponent swordsman = withAbilitySystem(
                    player, withEffects(ESAssets.NONE, ref -> BLOW.id().equals(ref) ? BLOW : null));
            List<Hit> heard = new ArrayList<>();
            Subscription told = Body.of(dragon).onTakeHit(heard::add);
            try {
                assertEq(
                        helper,
                        "⭐ the attack's effect on its head is the dragon's whole",
                        10f,
                        lost(dragon, () -> HitEvents.dispatch(attack(swordsman, dragon.head, 10f))),
                        EPS);
            } finally {
                told.close();
            }
            assertEq(helper, "⭐ and the dragon heard it", 1, heard.size());
            Hit onHead = heard.get(0);
            assertTrue(
                    helper,
                    "a hit on the dragon, by its head",
                    onHead.target() == dragon && onHead.result().entity() == dragon.head);
            assertTrue(
                    helper,
                    "a graph answering it moves the dragon, not its head",
                    ScriptTargets.bodyOf(ScriptContext.of(null, null, 0f, onHead)) == dragon);
            assertEq(
                    helper,
                    "on its body a quarter and one",
                    3.5f,
                    lost(dragon, () -> HitEvents.dispatch(attack(swordsman, part(dragon, "body"), 10f))),
                    EPS);

            int blasts = blastsOf(crystal, () -> HitEvents.dispatch(attack(swordsman, crystal, 1f)));
            assertTrue(helper, "⭐ the attack breaks a crystal", crystal.isRemoved());
            assertEq(helper, "which goes off", 1, blasts);
        } finally {
            dragon.discard();
            crystal.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * An area finds the dragon by its parts and counts it once: a targeting area hands back the dragon once, past a
     * filter asking for a dragon, and its target data lands one blow; radial damage is one blow, in by the part nearest
     * the blast; a radius target actor hands back the dragon. What leaves the dragon out leaves its parts out — a blast's
     * ignore list, its collision switched off, its own attack. Apply Damage on a part past the cooldown is past the
     * dragon's.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAreaFindsTheDragonByItsPartsAndCountsItOnce(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        EnderDragon dragon = stillDragon(helper);
        try {
            Vec3 atHead = dragon.head.getBoundingBox().getCenter();
            Vec3 atBody = part(dragon, "body").getBoundingBox().getCenter();

            AoeSelection area = new AoeSelection();
            area.radius = 7f;
            ActorClassFilter dragons = new ActorClassFilter();
            dragons.requiredClasses.add(EnderDragon.class.getName());
            TargetingRequest request =
                    Targeting.execute(TargetingPreset.of(area, dragons), TargetingSourceContext.of(player));
            assertEq(helper, "⭐ a targeting area finds the dragon once", List.of(dragon), request.actors());
            AbilitySystemComponent swordsman = withAbilitySystem(player);
            float once = lost(dragon, () -> hit(swordsman, request.toTargetData(), BLOW, 10f));
            assertTrue(
                    helper,
                    "⭐ and its target data lands one blow, by whichever part was found first: " + once,
                    Math.abs(once - 10f) < EPS || Math.abs(once - 3.5f) < EPS);

            Body.of(dragon).setCollisionEnabled(false);
            assertEq(helper, "⭐ its collision off, its parts are not found", List.of(), radius(player, atHead, 7f));
            Body.of(dragon).setCollisionEnabled(true);
            assertTrue(
                    helper,
                    "its own attack leaves its parts out",
                    new AttackExclusion(dragon, false, true, true).excludes(dragon.head)
                            && !new AttackExclusion(player, false, true, true).excludes(dragon.head));
            dragon.invulnerableTime = 0;

            assertEq(
                    helper,
                    "⭐ a radius target actor finds the dragon by its head",
                    List.of(dragon),
                    radius(player, atHead, 0.5f));
            assertEq(helper, "and by all its parts, once", List.of(dragon), radius(player, atHead, 7f));

            assertEq(
                    helper,
                    "⭐ a blast that leaves the dragon out leaves its parts out",
                    0f,
                    lost(dragon, () -> blast(player, atHead, List.of(player, dragon))),
                    EPS);
            List<Entity> reached = new ArrayList<>();
            assertEq(
                    helper,
                    "⭐ a blast at its head: one blow, its head's whole",
                    10f,
                    lost(dragon, () -> reached.addAll(blast(player, atHead, List.of(player)))),
                    EPS);
            assertEq(helper, "the dragon reached once", List.of(dragon), reached);
            dragon.invulnerableTime = 0;
            assertEq(
                    helper,
                    "⭐ at its body: by the body, a quarter and one",
                    3.5f,
                    lost(dragon, () -> blast(player, atBody, List.of(player))),
                    EPS);

            assertEq(
                    helper,
                    "⭐ Apply Damage on its head, past the cooldown",
                    10f,
                    lost(dragon, () -> applyDamage(dragon.head, player, true)),
                    EPS);
            assertEq(
                    helper,
                    "not past it: refused",
                    0f,
                    lost(dragon, () -> applyDamage(dragon.head, player, false)),
                    EPS);
            assertEq(
                    helper,
                    "past it again: lands",
                    10f,
                    lost(dragon, () -> applyDamage(dragon.head, player, true)),
                    EPS);
        } finally {
            dragon.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    // ---- helpers ----

    /**
     * A dragon held still, its head four blocks ahead of the rest. Its own AI places its parts and, flying, breaks
     * the blocks it flies through; held still, it places none (EnderDragon.aiStep), so they are placed here.
     */
    private static EnderDragon stillDragon(GameTestHelper helper) {
        EnderDragon dragon = helper.spawn(EntityType.ENDER_DRAGON, new BlockPos(4, 4, 4));
        dragon.setNoAi(true);
        for (EnderDragonPart part : dragon.getSubEntities()) {
            part.setPos(part == dragon.head ? dragon.position().add(0, 1, 4) : dragon.position());
        }
        return dragon;
    }

    private static AbilitySystemComponent withAbilitySystem(Entity entity) {
        return withAbilitySystem(entity, ESAssets.NONE);
    }

    private static AbilitySystemComponent withAbilitySystem(Entity entity, ESAssets library) {
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, library, () -> {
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

    /** An attack window's hit on {@code target}, by the server, applying {@link #BLOW} worth {@code raw}. */
    private static Hit attack(AbilitySystemComponent by, Entity target, float raw) {
        AttackActions actions = new AttackActions().effect(BLOW.id()).setByCaller(DamageExecution.DAMAGE_CALLER, raw);
        return Hit.on(
                target,
                null,
                target.getBoundingBox().getCenter(),
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(by.hostEntity(), by.owner().tree(), "Slash", 1, 0, actions, true));
    }

    private static List<Entity> blast(ServerPlayer by, Vec3 at, List<Entity> ignore) {
        return EsDamage.applyRadial(by.serverLevel(), 10f, at, 7f, "", ignore, null, by, true, "");
    }

    private static void applyDamage(Entity part, ServerPlayer by, boolean pastCooldown) {
        CombatLibrary.applyDamage(
                ScriptContext.of(null, null, 0f, null), part, 10f, by, null, "", 0f, pastCooldown, false);
    }

    /** What a radius target actor confirmed at {@code at} would hand back, its caster left out. */
    private static List<Entity> radius(Entity from, Vec3 at, float blocks) {
        return new RadiusTargetActor() {
            List<Entity> around() {
                sourceActor = from;
                setRadius(blocks);
                setFilter(TargetDataFilter.noSelf(from));
                return performOverlap(at);
            }
        }.around();
    }

    /** How often {@code crystal} went off while {@code hit} ran; cancelled, as its blast would reach the next test. */
    private static int blastsOf(EndCrystal crystal, Runnable hit) {
        int[] blasts = {0};
        Consumer<ExplosionEvent.Start> stop = event -> {
            if (event.getExplosion().getDirectSourceEntity() == crystal) {
                blasts[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ExplosionEvent.Start.class, stop);
        try {
            hit.run();
        } finally {
            NeoForge.EVENT_BUS.unregister(stop);
        }
        return blasts[0];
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
