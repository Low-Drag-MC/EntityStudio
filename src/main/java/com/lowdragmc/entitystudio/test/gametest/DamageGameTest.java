package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.EsDamageSource;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Stack;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>Damage, and where it came from</b> — doc 41 §8 (C4).
 *
 * <p>The gate: <b>a headshot doubles, for a vanilla arrow and for our blade alike</b> — one graph
 * ({@code On Damage Incoming → part is Head? → Set Damage(amount × 2)}) reading the part off the
 * damage, whoever dealt it — <b>and a blast does not reach behind a wall</b>.
 *
 * <p>⚠️ The blasts each have a batch of their own: a blast reaches every body in its radius, and the
 * tests of one batch stand a few blocks apart in one level, running at once. Batches run one after
 * another, but a finished test's bodies stay where they were — so a blast's victims are asserted by
 * membership, never as a whole list.
 */
@GameTestHolder(EntityStudio.MODID)
public final class DamageGameTest {

    private DamageGameTest() {}

    private static final String BATCH = "damage";
    private static final String SCRIPT_REF = "estest:headshot";
    private static final String STRIKE = "estest:damage_strike";
    private static final GameplayTag DAMAGE = DamageExecution.DAMAGE_CALLER;
    private static final float EPS = 1e-3f;
    /** Well above a pig's box (0.9 tall), so nothing but the volume can be met there. */
    private static final float HEAD_HEIGHT = 1.6f;
    /** Inside the box: only precise-first makes it the volume and not the box that is met. */
    private static final float CHEST_HEIGHT = 0.45f;

    /**
     * The headshot, as an author writes it: {@code On Damage Incoming → Branch(part matches Head) →
     * Set Damage(amount × 2)}; and what it heard, kept for the assertions.
     */
    private static CompoundTag headshotScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel incoming = addEvent(model, Body.ON_DAMAGE_INCOMING, new Vector2f(0, 0));
        NodeModel part = setFrom(model, "lastPart", incoming, "part", 300, 0);
        wire(model, incoming, "next", part, "trigger");
        NodeModel window = setFrom(model, "lastWindow", incoming, "window", 600, 0);
        wire(model, part, "next", window, "trigger");
        NodeModel isHead = addNode(model, MatchesNode.class, new Vector2f(600, 250));
        wire(model, incoming, "part", isHead, "in");
        setInputConstant(isHead, "pattern", "Head");
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(900, 0));
        wire(model, window, "next", branch, "in");
        wire(model, isHead, "out", branch, "cond");
        NodeModel doubled = addNode(model, MultiplyNode.class, new Vector2f(900, 250));
        wire(model, incoming, "amount", doubled, "in1");
        setInputConstant(doubled, "in2", 2f);
        NodeModel set = addFunction(model, DamageEvents.Incoming.class, "setDamage", new Vector2f(1200, 0));
        wire(model, branch, "trueExec", set, "trigger");
        wire(model, doubled, "out", set, "amount");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A pig with a Head and a Chest hurt volume, and the headshot graph when {@code script} is given. */
    private record Victim(Pig pig, @Nullable ScriptComponent script, ColliderComponent head, ColliderComponent chest) {

        Object heard(String variable) {
            return script == null ? null : script.runner().variable(variable);
        }
    }

    private static Victim victim(GameTestHelper helper, BlockPos at, @Nullable CompoundTag script) {
        CollisionChannels.bootstrap();
        Pig pig = withPlayerHealth(pig(helper, at));
        var assets = clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? script : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            if (script != null) {
                ScriptComponent scripted = new ScriptComponent();
                scripted.setScriptRef(SCRIPT_REF);
                root.addComponent(scripted);
            }
            root.addChild(volume("Head", HEAD_HEIGHT, 0.3f));
            root.addChild(volume("Chest", CHEST_HEIGHT, 0.4f));
        });
        ESObject root = component.owner();
        ticks(pig, 2);
        return new Victim(pig, root.getComponent(ScriptComponent.class), part(root, "Head"), part(root, "Chest"));
    }

    private static ESObject volume(String name, float height, float radius) {
        ESObject carrier = new ESObject(name);
        ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(radius));
        collider.offset().set(0f, height, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    private static ColliderComponent part(ESObject root, String name) {
        for (ColliderComponent collider : root.getComponentsInChildren(ColliderComponent.class, new ArrayList<>())) {
            if (collider.owner() != null && name.equals(collider.owner().name())) {
                return collider;
            }
        }
        throw new IllegalStateException("no volume on an object called " + name);
    }

    private static void ticks(net.minecraft.world.entity.Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(entity);
        }
    }

    /**
     * A real vanilla arrow, a block short of {@code part} and flying straight at it, ticked until it
     * lands. {@code 1.5} a tick is three damage ({@code ceil(1.5 × 2.0)}).
     *
     * @return what the pig lost
     */
    private static float shoot(Pig pig, ColliderComponent part) {
        return shoot(null, pig, part);
    }

    /** The same, shot by {@code owner} — whom the arrow's damage and its hit are blamed on. */
    private static float shoot(@Nullable Entity owner, Pig pig, ColliderComponent part) {
        float before = pig.getHealth();
        Vec3 at = part.worldPositionAbsolute();
        // ⚠️ The way in cleared first: scenes are one-block templates laid a few blocks apart, each walled
        // in barrier, and whichever test the layout puts beside this one can have its wall where the arrow
        // starts — it did the day tests joined other batches (2026-09-25), and the arrow sat in it, stuck
        for (double z = at.z - 1.0; z <= at.z; z += 0.5) {
            BlockPos on = BlockPos.containing(at.x, at.y, z);
            if (!pig.level().getBlockState(on).isAir()) {
                pig.level().setBlockAndUpdate(on, Blocks.AIR.defaultBlockState());
            }
        }
        Arrow arrow = new Arrow(pig.level(), at.x, at.y, at.z - 1.0, new ItemStack(Items.ARROW), null);
        if (owner != null) {
            arrow.setOwner(owner);
        }
        arrow.setDeltaMovement(0.0, 0.0, 1.5);
        for (int i = 0; i < 4 && !arrow.isRemoved(); i++) {
            arrow.tick();
        }
        return before - pig.getHealth();
    }

    /**
     * ⭐⭐⭐ <b>A vanilla arrow in the head is doubled</b> — the gate's first half. Nothing of ours dealt
     * this damage: Minecraft's arrow, Minecraft's {@code arrow} source, Minecraft's {@code hurt()}. The
     * part comes from where the arrow's flight met the volume ({@code ProjectileUtilMixin}), and the
     * graph reads it off the damage like any other.
     *
     * <p>⚠️ Against the chest as well, with the same graph: a doubling that doubled everything, or a
     * part pin that always said Head, would pass the head half alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVanillaArrowInTheHeadIsDoubled(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim headshot = victim(helper, new BlockPos(1, 2, 2), headshotScript());
        Victim bodyshot = victim(helper, new BlockPos(5, 2, 2), headshotScript());

        float chest = shoot(bodyshot.pig(), bodyshot.chest());
        float head = shoot(headshot.pig(), headshot.head());

        assertEq(helper, "the chest was named", "Chest", bodyshot.heard("lastPart"));
        assertEq(helper, "and took the arrow's own three", 3f, chest, EPS);
        assertEq(helper, "the head was named", "Head", headshot.heard("lastPart"));
        assertEq(helper, "and took it doubled", 6f, head, EPS);
        helper.succeed();
    }

    /** A body with an ability system whose library strikes with the shipped formula. */
    private record Attacker(Pig pig, PrefabInstance tree) {}

    private static Attacker attacker(GameTestHelper helper, BlockPos at) {
        Pig pig = withPlayerHealth(pig(helper, at));
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> null),
                ref -> STRIKE.equals(ref)
                        ? EffectDef.builder(STRIKE)
                                .execution(DamageExecution.ID)
                                .build()
                        : null);
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), assets, root -> root.addComponent(new AbilitySystemComponent()));
        return new Attacker(pig, component.owner().tree());
    }

    /** A blow of our attack pipeline on {@code part}: three damage through the attack's effect. */
    private static float strike(Attacker attacker, Pig victim, ColliderComponent part) {
        return strike(attacker, victim, part, false);
    }

    /** The same, by an attack told to strike allies or not ({@link AttackInfo#hitsAllies()}). */
    private static float strike(Attacker attacker, Pig victim, ColliderComponent part, boolean hitsAllies) {
        float before = victim.getHealth();
        AttackActions actions = new AttackActions().effect(STRIKE).setByCaller(DAMAGE, 3f);
        HitEvents.dispatch(Hit.on(
                victim,
                part,
                part.worldPositionAbsolute(),
                new Vector3f(0f, 0f, -1f),
                false,
                new AttackInfo(attacker.pig(), attacker.tree(), "Slash", 1, 0, actions, true, hitsAllies)));
        return before - victim.getHealth();
    }

    /**
     * ⭐⭐ <b>An attack's hit on a teammate does damage only when the attack strikes allies</b> (doc 52 §4.19.20) —
     * through the whole of our side, its effect dealing the damage: refused for an attack that does not (its sweep would
     * have left the teammate out; struck anyway, the damage is still the gate's to refuse), through for one that does.
     * And damage on a hit is asked of whoever it is blamed on: a hit by a body on no team, blamed on the victim's
     * teammate (a blade wave's, cast by her), is refused — unless the damage itself says it hurts allies.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttacksHitOnATeammateHurtsOnlyWhenItStrikesAllies(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Attacker attacker = attacker(helper, new BlockPos(3, 2, 5));
        Victim mate = victim(helper, new BlockPos(1, 2, 2), null);
        Pig wave = withPlayerHealth(pig(helper, new BlockPos(5, 2, 2)));
        GameplayTag team = GameplayTag.of("team.test.blade");
        com.lowdragmc.entitystudio.runtime.ai.perception.Teams.setTeam(attacker.pig(), team);
        com.lowdragmc.entitystudio.runtime.ai.perception.Teams.setTeam(mate.pig(), team);

        assertEq(
                helper,
                "⭐ an attack that does not strike allies: its effect does nothing to a teammate",
                0f,
                strike(attacker, mate.pig(), mate.chest(), false),
                EPS);
        mate.pig().invulnerableTime = 0;
        assertEq(
                helper,
                "⭐ one that does: the attack's three",
                3f,
                strike(attacker, mate.pig(), mate.chest(), true),
                EPS);

        Hit byTheWave = Hit.on(
                mate.pig(),
                mate.chest(),
                mate.chest().worldPositionAbsolute(),
                new Vector3f(0f, 0f, -1f),
                false,
                new AttackInfo(wave, null, "Wave", 1, 0, new AttackActions(), true));
        mate.pig().invulnerableTime = 0;
        assertEq(
                helper,
                "⭐ a teamless wave's hit, blamed on the teammate: refused",
                0f,
                EsDamage.applyPoint(byTheWave, 4f, attacker.pig(), null, ""),
                EPS);
        mate.pig().invulnerableTime = 0;
        assertEq(
                helper,
                "and through when the damage hurts allies (Apply Damage's Hit Allies)",
                4f,
                EsDamage.applyPoint(byTheWave, 4f, attacker.pig(), null, "", true),
                EPS);
        mate.pig().invulnerableTime = 0;
        assertEq(
                helper,
                "blamed on the wave itself, which is on no team: through",
                4f,
                EsDamage.applyPoint(byTheWave, 4f, null, null, ""),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Our blade in the head is doubled</b> — the gate's second half, through the whole of our
     * side: the attack's hit is delivered as an attack delivers it ({@link HitEvents#dispatch}), its
     * effect deals the damage, and the effect's context carries the hit onto the damage source. The
     * same graph as the arrow's, and the attack's Name comes along.
     *
     * <p>Whether a sweep meets the head is {@code AttackWindowGameTest}'s; this is what happens after.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void ourBladeInTheHeadIsDoubled(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Attacker attacker = attacker(helper, new BlockPos(3, 2, 5));
        Victim headshot = victim(helper, new BlockPos(1, 2, 2), headshotScript());
        Victim bodyshot = victim(helper, new BlockPos(5, 2, 2), headshotScript());

        float chest = strike(attacker, bodyshot.pig(), bodyshot.chest());
        float head = strike(attacker, headshot.pig(), headshot.head());

        assertEq(helper, "the chest was named", "Chest", bodyshot.heard("lastPart"));
        assertEq(helper, "and took the attack's three", 3f, chest, EPS);
        assertEq(helper, "the head was named", "Head", headshot.heard("lastPart"));
        assertEq(helper, "and took it doubled", 6f, head, EPS);
        assertEq(helper, "and the attack is named too", "Slash", headshot.heard("lastWindow"));
        var source = headshot.pig().getLastDamageSource();
        assertTrue(
                helper,
                "the source is ours and says it came from an effect: " + source,
                source instanceof EsDamageSource ours && ours.origin() == EsDamageSource.Origin.EFFECT);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A vanilla arrow is a hit</b> (doc 41 §6.3): the body it strikes hears {@code On Take Hit} —
     * vanilla, with the part its flight met and the arrow as what struck — as it would a blade's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVanillaArrowIsAHitOnThePartItStruck(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 3), null);
        List<Hit> taken = new ArrayList<>();
        var told = Body.of(victim.pig()).onTakeHit(taken::add);
        try {
            shoot(victim.pig(), victim.head());
        } finally {
            told.close();
        }
        assertEq(helper, "one hit", 1, taken.size());
        Hit hit = taken.get(0);
        assertTrue(
                helper,
                "vanilla's, on the head, struck by an arrow: " + hit,
                hit.vanilla()
                        && "Head".equals(hit.targetPartName())
                        && hit.causer() instanceof Arrow
                        && hit.authority());
        // ⚠️ Its query blocks at every part — that is how an arrow stops at the first — so "blocked" has to
        // be asked of what the part does to a blade: a head is no shield
        assertTrue(helper, "and not blocked, a head being no shield", !hit.blocked());
        helper.succeed();
    }

    /** ⭐⭐ <b>And so is a vanilla player's swing</b>, on the part they looked at. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayersSwingIsAHitOnThePartTheyLookedAt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Pig pig = victim.pig();
        var player = helper.makeMockServerPlayerInLevel();
        List<Hit> taken = new ArrayList<>();
        List<Hit> dealt = new ArrayList<>();
        var told = Body.of(pig).onTakeHit(taken::add);
        var toldPlayer = Body.of(player).onHit(dealt::add);
        try {
            player.moveTo(pig.getX(), pig.getY(), pig.getZ() - 2.0, 0f, 0f);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, victim.chest().worldPositionAbsolute());
            player.attack(pig);
        } finally {
            told.close();
            toldPlayer.close();
        }
        assertEq(helper, "one hit taken", 1, taken.size());
        assertTrue(
                helper,
                "vanilla's, on the chest, struck by the player: " + taken.get(0),
                taken.get(0).vanilla()
                        && "Chest".equals(taken.get(0).targetPartName())
                        && taken.get(0).causer() == player);
        assertTrue(helper, "not blocked", !taken.get(0).blocked());
        assertEq(helper, "and the player's side heard it too", 1, dealt.size());

        // and a part that stops a blade is a shield to a fist too
        victim.chest()
                .setResponse(
                        com.lowdragmc.entitystudio.core.collision.CollisionChannels.ATTACK_ID,
                        com.lowdragmc.entitystudio.core.collision.ChannelResponse.BLOCK);
        taken.clear();
        var again = Body.of(pig).onTakeHit(taken::add);
        try {
            player.attack(pig);
        } finally {
            again.close();
        }
        assertTrue(
                helper,
                "a chest that blocks blades blocks the swing: " + taken,
                taken.size() == 1 && taken.get(0).blocked());
        helper.succeed();
    }

    /**
     * ⭐ <b>A vanilla arrow from a teammate is no hit</b> (doc 52 §4.19.21): its damage is refused at the door, and no On
     * Take Hit goes out ahead of that for a blow that does nothing — the leaving out an attack of ours does in its sweep.
     * From another team, the same arrow is a hit.
     *
     * <p>⚠️ A pig shoots it, not a player: a mock player cannot carry a team — the team is sent to clients, and a mock's
     * connection refuses NeoForge's attachment message — so a player's swing is not tested here; it is the same
     * {@code VanillaHits.dispatch}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVanillaArrowFromATeammateIsNoHit(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Pig shooter = withPlayerHealth(pig(helper, new BlockPos(5, 2, 1)));
        GameplayTag team = GameplayTag.of("team.test.arrow");
        com.lowdragmc.entitystudio.runtime.ai.perception.Teams.setTeam(shooter, team);
        com.lowdragmc.entitystudio.runtime.ai.perception.Teams.setTeam(victim.pig(), team);
        List<Hit> taken = new ArrayList<>();
        var told = Body.of(victim.pig()).onTakeHit(taken::add);
        try {
            assertEq(
                    helper,
                    "⭐ a teammate's arrow: nothing lost",
                    0f,
                    shoot(shooter, victim.pig(), victim.chest()),
                    EPS);
            assertEq(helper, "and no hit taken", 0, taken.size());
            com.lowdragmc.entitystudio.runtime.ai.perception.Teams.setTeam(
                    victim.pig(), GameplayTag.of("team.test.arrow_other"));
            victim.pig().invulnerableTime = 0;
            assertTrue(helper, "another team's: hurt", shoot(shooter, victim.pig(), victim.chest()) > 0f);
            assertEq(helper, "and a hit", 1, taken.size());
        } finally {
            told.close();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A vanilla arrow into a plain body is point damage too</b> — where its flight met the box,
     * as vanilla's own test met it (the box grown by the arrow's 0.3), and no part.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVanillaArrowIntoAPlainBodyIsPointDamage(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        List<HitResult> landed = new ArrayList<>();
        var told = Body.of(pig).onPointDamage(info -> landed.add(info.hit()));
        try {
            Vec3 middle = pig.getBoundingBox().getCenter();
            Arrow arrow = new Arrow(pig.level(), middle.x, middle.y, middle.z - 1.5, new ItemStack(Items.ARROW), null);
            arrow.setDeltaMovement(0.0, 0.0, 1.5);
            for (int i = 0; i < 4 && !arrow.isRemoved(); i++) {
                arrow.tick();
            }
        } finally {
            told.close();
        }
        assertEq(helper, "one arrow, one point damage", 1, landed.size());
        HitResult hit = landed.get(0);
        assertTrue(helper, "on the pig's own box, with no part: " + hit, hit.entity() == pig && hit.volume() == null);
        double face = pig.getBoundingBox().minZ - 0.3;
        assertEq(helper, "where the flight met the box vanilla tests (0.3 larger)", face, hit.impactPoint().z, 1e-3);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A vanilla player's swing names the part the player looked at</b> — found again on the
     * server, since the client sends only which entity it hit (doc 41 §8.5).
     *
     * <p>⚠️ And the remembered hit names only the blow it was found for: the same player's attack
     * landing on somebody else in the same tick — a sweep — names nothing, and neither does the next
     * tick's damage from that player with no swing behind it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayersSwingNamesThePartTheyLookedAt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Pig pig = victim.pig();
        Pig bystander = pig(helper, new BlockPos(6, 2, 4));
        List<String> parts = new ArrayList<>();
        var told = Body.of(pig).onDamageIncoming(in -> parts.add(in.info().partName()));
        List<String> bystanderParts = new ArrayList<>();
        var toldBystander = Body.of(bystander)
                .onDamageIncoming(in -> bystanderParts.add(in.info().partName()));
        var player = helper.makeMockServerPlayerInLevel();
        player.moveTo(pig.getX(), pig.getY(), pig.getZ() - 2.0, 0f, 0f);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, victim.head().worldPositionAbsolute());
        player.attack(pig);
        bystander.hurt(bystander.damageSources().playerAttack(player), 1f);

        pig.invulnerableTime = 0;
        player.lookAt(EntityAnchorArgument.Anchor.EYES, victim.chest().worldPositionAbsolute());
        player.attack(pig);
        helper.runAfterDelay(1, () -> {
            pig.invulnerableTime = 0;
            pig.hurt(pig.damageSources().playerAttack(player), 1f);
            told.close();
            toldBystander.close();
            assertEq(helper, "the head, the chest, then nothing a tick later", List.of("Head", "Chest", ""), parts);
            assertEq(helper, "and nothing for the body the swing did not find", List.of(""), bystanderParts);
            helper.succeed();
        });
    }

    /**
     * ⭐⭐ <b>Our blade through Apply Damage</b>: the attacker's {@code On Hit → Apply Damage}, nothing
     * wired — the second way an attack of ours deals damage. The node hurts the body the hit struck
     * with that hit on the source, so the victim's headshot doubles it just the same.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void ourBladeThroughApplyDamageInTheHeadIsDoubled(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(3, 2, 5)));
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel onHit = addEvent(model, Body.ON_HIT, new Vector2f(0, 0));
        NodeModel apply = addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(300, 0));
        setInputConstant(apply, "baseDamage", 3f);
        wire(model, onHit, "next", apply, "trigger");
        CompoundTag swing = model.serializeNBT(Platform.getFrozenRegistry());
        var component = giveBlueprintUnresolved(
                attacker,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? swing : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        ticks(attacker, 2);
        Attacker swinging = new Attacker(attacker, component.owner().tree());
        Victim headshot = victim(helper, new BlockPos(1, 2, 2), headshotScript());
        Victim bodyshot = victim(helper, new BlockPos(5, 2, 2), headshotScript());

        float chest = land(swinging, bodyshot.pig(), bodyshot.chest());
        float head = land(swinging, headshot.pig(), headshot.head());

        assertEq(helper, "the chest was named", "Chest", bodyshot.heard("lastPart"));
        assertEq(helper, "and took Apply Damage's three", 3f, chest, EPS);
        assertEq(helper, "the head was named", "Head", headshot.heard("lastPart"));
        assertEq(helper, "and took it doubled", 6f, head, EPS);
        assertEq(helper, "from the attack called", "Slash", headshot.heard("lastWindow"));
        helper.succeed();
    }

    /** A hit with no actions, delivered as an attack delivers it — whatever it does is the graph's. */
    private static float land(Attacker attacker, Pig victim, ColliderComponent part) {
        float before = victim.getHealth();
        HitEvents.dispatch(Hit.on(
                victim,
                part,
                part.worldPositionAbsolute(),
                new Vector3f(0f, 0f, -1f),
                false,
                new AttackInfo(attacker.pig(), attacker.tree(), "Slash", 1, 0, new AttackActions(), true)));
        return before - victim.getHealth();
    }

    /**
     * ⚠️⚠️ <b>An effect's damage carries only a hit that struck its own victim.</b> The context of an
     * effect a defender applies from inside {@code On Take Hit} holds the hit it is answering — the one
     * that struck the defender. Dealt to the attacker, that is a new blow: carried over, the attacker
     * would read the defender's part off its own damage.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectsDamageCarriesOnlyTheHitThatStruckItsVictim(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim defender = victim(helper, new BlockPos(1, 2, 2), null);
        Pig attacker = withPlayerHealth(pig(helper, new BlockPos(5, 2, 2)));
        Hit struck = Hit.on(
                defender.pig(),
                defender.head(),
                defender.head().worldPositionAbsolute(),
                new Vector3f(0f, 0f, -1f),
                false,
                new AttackInfo(attacker, null, "Slash", 1, 0, new AttackActions(), true));
        var context = EffectContext.from(defender.pig(), defender.pig()).withHit(struck);
        var spec = new EffectSpec(
                EffectDef.builder(STRIKE).execution(DamageExecution.ID).build(), 1, context, new AttributeContainer());

        EsDamageSource onTheStruck = EsDamage.effectSource(defender.pig(), spec, null);
        EsDamageSource onTheOther = EsDamage.effectSource(attacker, spec, null);

        assertEq(
                helper,
                "damage to the body the hit struck names it",
                "Head",
                onTheStruck.hit() == null ? "" : onTheStruck.hit().partName());
        assertEq(
                helper,
                "and the attack",
                "Slash",
                onTheStruck.attack() == null ? "" : onTheStruck.attack().name());
        assertTrue(
                helper,
                "damage to anybody else is a new blow",
                onTheOther.hit() == null && onTheOther.attack() == null);
        assertEq(helper, "both blamed on whoever applied the effect", defender.pig(), onTheOther.getEntity());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The hit rides the source through Minecraft's own events</b> — any mod listening on
     * {@code LivingIncomingDamageEvent} or {@code LivingDamageEvent.Post} reads it with
     * {@link EsDamage#hitOf}; the combat tracker keeps the same object; and the apply answers what got
     * through, as Unreal's does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theHitRidesTheSourceThroughMinecraftsOwnEvents(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 3), null);
        Pig attacker = pig(helper, new BlockPos(3, 2, 6));
        Pig pig = victim.pig();
        HitResult hit = Hit.on(
                        pig,
                        victim.head(),
                        victim.head().worldPositionAbsolute(),
                        new Vector3f(0f, 0f, -1f),
                        false,
                        new AttackInfo(attacker, null, "", 0, 0, new AttackActions(), true))
                .result();
        List<HitResult> incoming = new ArrayList<>();
        List<HitResult> landed = new ArrayList<>();
        Consumer<LivingIncomingDamageEvent> before = event -> {
            if (event.getEntity() == pig) {
                incoming.add(EsDamage.hitOf(event.getSource(), event.getEntity()));
            }
        };
        Consumer<LivingDamageEvent.Post> after = event -> {
            if (event.getEntity() == pig) {
                landed.add(EsDamage.hitOf(event.getSource(), event.getEntity()));
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingIncomingDamageEvent.class, before);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDamageEvent.Post.class, after);
        // ⚠️ Doubled on the way in, so "what got through" and "what was asked for" are different numbers
        var doubling = Body.of(pig).onDamageIncoming(in -> in.setAmount(in.amount() * 2f));
        float dealt;
        try {
            dealt = EsDamage.applyPoint(pig, 4f, new Vec3(0, 0, 1), hit, attacker, null, "");
        } finally {
            NeoForge.EVENT_BUS.unregister(before);
            NeoForge.EVENT_BUS.unregister(after);
            doubling.close();
        }
        assertEq(helper, "what got through is what the apply answers", 8f, dealt, EPS);
        assertEq(helper, "and what the health bar says", 12f, pig.getHealth(), EPS);
        assertEq(helper, "the incoming event read the hit", List.of(hit), incoming);
        assertEq(helper, "and so did the one after it", List.of(hit), landed);
        var source = pig.getLastDamageSource();
        assertTrue(helper, "the combat tracker kept our source", source instanceof EsDamageSource);
        assertEq(helper, "blaming the attacker", attacker, source.getEntity());
        assertEq(helper, "from an apply", EsDamageSource.Origin.SCRIPT, EsDamage.origin(source));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Point and radial damage are told before any damage</b>, as {@code AActor::TakeDamage} tells
     * them; plain damage is only any damage.
     */
    @GameTest(template = "empty", batch = "damage_order")
    @PrefixGameTestTemplate(false)
    public static void pointAndRadialDamageAreToldBeforeAnyDamage(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 3), null);
        Pig pig = victim.pig();
        List<String> heard = new ArrayList<>();
        Body body = Body.of(pig);
        var subscriptions = List.of(
                body.onPointDamage(info -> heard.add("point")),
                body.onRadialDamage(info -> heard.add("radial")),
                body.onAnyDamage(info -> heard.add("any")));
        try {
            EsDamage.apply(pig, 1f, null, null, "");
            heard.add("|");
            pig.invulnerableTime = 0;
            EsDamage.applyPoint(
                    pig,
                    1f,
                    null,
                    Hit.on(
                                    pig,
                                    victim.chest(),
                                    victim.chest().worldPositionAbsolute(),
                                    new Vector3f(0f, 1f, 0f),
                                    false,
                                    new AttackInfo(null, null, "", 0, 0, new AttackActions(), true))
                            .result(),
                    null,
                    null,
                    "");
            heard.add("|");
            pig.invulnerableTime = 0;
            EsDamage.applyRadial(
                    pig.level(),
                    4f,
                    pig.getBoundingBox().getCenter().add(0, 0, -1.5),
                    3f,
                    "",
                    List.of(),
                    null,
                    null,
                    true,
                    CollisionChannels.VISIBILITY_ID);
        } finally {
            subscriptions.forEach(Subscription::close);
        }
        assertEq(
                helper,
                "plain, then point, then radial",
                List.of("any", "|", "point", "any", "|", "radial", "any"),
                heard);
        helper.succeed();
    }

    /** A pig standing with its middle exactly at {@code centre}, not yet ticked. */
    private static Pig standing(GameTestHelper helper, BlockPos cell, Vec3 centre) {
        Pig pig = withPlayerHealth(pig(helper, cell));
        pig.setPos(centre.x, centre.y - pig.getBbHeight() / 2.0, centre.z);
        pig.setDeltaMovement(Vec3.ZERO);
        return pig;
    }

    /**
     * ⭐⭐⭐ <b>A blast falls off as Unreal's does</b> ({@code ApplyRadialDamageWithFalloff}): base 8,
     * minimum 2, radii 1 and 5, falloff exponent 2. Each victim is measured from the epicentre to its
     * nearest part — here its body's middle, since nothing on the prevention channel is in the way:
     * <ul>
     *   <li>0.5 away — inside the inner radius: all 8;</li>
     *   <li>3.0 away — halfway through the falloff, squared: {@code 2 + 6 × 0.5² = 3.5};</li>
     *   <li>5.3 away — its box still touches the sphere, its middle is past it: the minimum, 2. Unreal
     *       does exactly this ({@code Lerp(Minimum, Base, 0)}), so it is pinned rather than fixed;</li>
     *   <li>the causer and an ignored body — nothing.</li>
     * </ul>
     *
     * <p>⚠️ Squared rather than linear: at an exponent of 1 a falloff that ignored its exponent reads
     * the same. The linear shape is {@link #aWallSheltersWhatStandsBehindIt}'s.
     */
    @GameTest(template = "empty", batch = "damage_falloff")
    @PrefixGameTestTemplate(false)
    public static void aBlastFallsOffAsUnrealsDoes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Vec3 origin = helper.absoluteVec(new Vec3(1.5, 2.45, 3.5));
        Pig causer = standing(helper, new BlockPos(1, 2, 3), origin);
        Pig near = standing(helper, new BlockPos(2, 2, 3), origin.add(0.5, 0, 0));
        Pig far = standing(helper, new BlockPos(4, 2, 3), origin.add(3.0, 0, 0));
        Pig edge = standing(helper, new BlockPos(6, 2, 3), origin.add(5.3, 0, 0));
        Pig ignored = standing(helper, new BlockPos(1, 2, 5), origin.add(0, 0, 2.0));

        List<Entity> victims = EsDamage.applyRadialWithFalloff(
                helper.getLevel(),
                8f,
                2f,
                origin,
                1f,
                5f,
                2f,
                "",
                List.of(ignored),
                causer,
                null,
                CollisionChannels.VISIBILITY_ID);

        assertEq(helper, "inside the inner radius, all of it", 12f, near.getHealth(), EPS);
        assertEq(helper, "halfway through the falloff, a quarter of the difference", 16.5f, far.getHealth(), EPS);
        assertEq(helper, "touching, but measured past the edge: the minimum", 18f, edge.getHealth(), EPS);
        assertEq(helper, "the causer is not hurt by its own blast", 20f, causer.getHealth(), EPS);
        assertEq(helper, "nor is a body it was told to leave out", 20f, ignored.getHealth(), EPS);
        // ⚠️ Membership, not a count: a finished test's pigs stay in the level, a few blocks away
        assertTrue(
                helper,
                "and those three are who it reached",
                victims.containsAll(List.of(near, far, edge))
                        && !victims.contains(causer)
                        && !victims.contains(ignored));
        var source = near.getLastDamageSource();
        assertTrue(
                helper,
                "a radial source, with the epicentre on it",
                EsDamage.radialOf(source) != null
                        && EsDamage.radialOf(source).origin().equals(origin));
        HitResult reached = EsDamage.hitOf(source, near);
        assertTrue(
                helper,
                "and where it reached the body — its middle, nothing being in the way: " + reached,
                reached != null
                        && reached.entity() == near
                        && reached.impactPoint()
                                        .distanceTo(near.getBoundingBox().getCenter())
                                < 1e-6);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A victim is measured by its nearest part</b> (Unreal's {@code InternalTakeRadialDamage}): a
     * blast 1.5 above a head takes the head's distance — {@code 2 + 6 × (1 − 0.5 / 4) = 7.25} — not the
     * body's or the chest's 2.65 ({@code 5.525}).
     */
    @GameTest(template = "empty", batch = "damage_nearest")
    @PrefixGameTestTemplate(false)
    public static void aBlastMeasuresEachVictimByItsNearestPart(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 3), null);
        Pig pig = victim.pig();
        float before = pig.getHealth();
        Vec3 origin = victim.head().worldPositionAbsolute().add(0, 1.5, 0);

        EsDamage.applyRadialWithFalloff(
                helper.getLevel(),
                8f,
                2f,
                origin,
                1f,
                5f,
                1f,
                "",
                List.of(),
                null,
                null,
                CollisionChannels.VISIBILITY_ID);

        assertEq(helper, "measured to the head", 7.25f, before - pig.getHealth(), EPS);
        HitResult nearest = EsDamage.hitOf(pig.getLastDamageSource(), pig);
        assertEq(helper, "which is the hit it reports", "Head", nearest == null ? "" : nearest.partName());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A wall shelters what stands behind it</b> — the gate's last line. Two pigs the same
     * distance from the epicentre, one in the open and one behind a block: the line from the epicentre to
     * the second one's middle meets the block first (Unreal's {@code ComponentIsDamageableFrom}).
     *
     * <p>⚠️ And with no prevention channel the same pig is reached — so it was the wall, and not the
     * arrangement, that kept it out.
     */
    @GameTest(template = "empty", batch = "damage_wall")
    @PrefixGameTestTemplate(false)
    public static void aWallSheltersWhatStandsBehindIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Vec3 origin = helper.absoluteVec(new Vec3(2.5, 2.45, 2.5));
        Pig open = standing(helper, new BlockPos(5, 2, 2), origin.add(2.5, 0, 0));
        Pig walled = standing(helper, new BlockPos(2, 2, 5), origin.add(0, 0, 2.5));
        helper.setBlock(new BlockPos(2, 2, 3), Blocks.STONE);

        var reached = EsDamage.applyRadial(
                helper.getLevel(), 8f, origin, 4f, "", List.of(), null, null, false, CollisionChannels.VISIBILITY_ID);
        assertEq(helper, "the one in the open took 8 × (1 − 2.5 / 4)", 17f, open.getHealth(), EPS);
        assertEq(helper, "the one behind the wall took nothing", 20f, walled.getHealth(), EPS);
        // ⚠️ Membership, not the whole list: a finished test's pigs stay in the level, a few blocks away
        assertTrue(helper, "and was not reached", reached.contains(open) && !reached.contains(walled));

        EsDamage.applyRadial(helper.getLevel(), 8f, origin, 4f, "", List.of(open), null, null, false, "");
        assertEq(helper, "with nothing to shelter it, the same body is reached", 17f, walled.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A refused hit leaves nothing behind</b> — NeoForge pushes a damage container at the top of
     * {@code hurt()} and does not pop it when {@code LivingIncomingDamageEvent} is cancelled
     * (doc 41 §8.6). Three refusals would leave three.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRefusedHitLeavesNoDamageContainerBehind(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var refuse = Body.of(pig).onDamageIncoming(DamageEvents.Incoming::cancel);
        try {
            for (int i = 0; i < 3; i++) {
                pig.invulnerableTime = 0;
                pig.hurt(pig.damageSources().generic(), 2f);
            }
        } finally {
            refuse.close();
        }
        assertEq(helper, "every hit was refused", 20f, pig.getHealth(), EPS);
        assertEq(
                helper,
                "and none of them left its container",
                0,
                containers(pig).size());
        helper.succeed();
    }

    // ---- the review round (2026-09-25) ----

    /**
     * ⚠️ A batch of their own: these put volumes and players beside the arrow tests above, whose arrows fly
     * five blocks and struck a neighbour's four-block capsule the day they joined the batch.
     */
    private static final String REVIEW = "damage_review";

    /**
     * A server player that is what its game mode says — the helper's mock answers {@code isSpectator()} with
     * false and {@code isCreative()} with true whatever it is set to.
     */
    private static net.minecraft.server.level.ServerPlayer realPlayer(GameTestHelper helper) {
        var level = helper.getLevel();
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "test-real-player"), false);
        var player = new net.minecraft.server.level.ServerPlayer(
                level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /**
     * ⭐⭐ <b>A spectator is no body</b> — nor are the volumes it carries: vanilla leaves one out of every pick
     * and every projectile. One flying through a trigger opened pairs and took attack hits.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aSpectatorIsNoBody(GameTestHelper helper) {
        buildFloor(helper);
        var player = realPlayer(helper);
        player.moveTo(helper.absoluteVec(new Vec3(3.5, 2.0, 3.5)));
        java.util.function.Supplier<Boolean> met = () -> com.lowdragmc.entitystudio.runtime.collision.Collision.overlap(
                        player.level(),
                        EsShape.sphere(0.5f),
                        new org.joml.Quaternionf(),
                        player.getBoundingBox().getCenter())
                .byChannel(CollisionChannels.ATTACK_ID)
                .world(false)
                .filter(e -> e == player)
                .multi()
                .stream()
                .anyMatch(found -> found.entity() == player);
        assertTrue(helper, "a player in survival is met", met.get());
        player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        try {
            assertTrue(helper, "a spectator takes no part in collision", !Body.enabled(player));
            assertTrue(helper, "and is not met", !met.get());
        } finally {
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A thrown thing never meets what it starts inside</b> — vanilla's thrown test only clips
     * ({@code ProjectileUtil.java:111–125}); the crosshair's does meet it, as vanilla's picks a box its eye
     * is in.
     *
     * <p>⚠️ A mob firing from a socket inside its own hurt box shot itself; a snowball the client keeps
     * moving struck again from inside the volume it had just hit.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aThrownThingNeverMeetsWhatItStartsIn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Pig shooter = pig(helper, new BlockPos(6, 2, 4));
        Vec3 inChest = victim.chest().worldPositionAbsolute();
        Vec3 up = inChest.add(0.0, 2.0, 0.0);
        HitResult thrown =
                com.lowdragmc.entitystudio.runtime.collision.VanillaHits.nearest(shooter, inChest, up, e -> true, true);
        assertTrue(
                helper,
                "thrown from inside the chest, it meets the head: " + thrown,
                thrown != null && thrown.volume() == victim.head());
        HitResult picked = com.lowdragmc.entitystudio.runtime.collision.VanillaHits.nearest(
                shooter, inChest, up, e -> true, false);
        assertTrue(
                helper,
                "looked at from inside it, the chest is what is picked: " + picked,
                picked != null && picked.volume() == victim.chest());
        helper.succeed();
    }

    /**
     * ⭐ <b>The crosshair looks past the rider's own mount</b>, as vanilla's does
     * ({@code ProjectileUtil.java:84}): looking down through its head, a rider picked and struck its own
     * mount.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void theCrosshairLooksPastTheRidersMount(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim mount = victim(helper, new BlockPos(3, 2, 4), null);
        Pig rider = pig(helper, new BlockPos(6, 2, 4));
        Pig onlooker = pig(helper, new BlockPos(6, 2, 6));
        Vec3 head = mount.head().worldPositionAbsolute();
        Vec3 above = head.add(0.0, 1.5, 0.0);
        Vec3 below = head.add(0.0, -0.2, 0.0);
        assertTrue(
                helper,
                "somebody else looking down at it picks its head",
                com.lowdragmc.entitystudio.runtime.collision.VanillaHits.nearest(
                                onlooker, above, below, e -> true, false)
                        != null);
        assertTrue(helper, "the rider mounted", rider.startRiding(mount.pig(), true));
        try {
            assertTrue(
                    helper,
                    "its rider looks past it",
                    com.lowdragmc.entitystudio.runtime.collision.VanillaHits.nearest(
                                    rider, above, below, e -> true, false)
                            == null);
        } finally {
            rider.stopRiding();
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A swing reaches a volume by its own shape</b> — vanilla's own measure, from the eyes to the
     * nearest point. A box around the bounding sphere let a long thin capsule be struck two blocks off its side.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aSwingReachesAVolumeByItsShape(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(3, 2, 4));
        ColliderComponent pole = ColliderGameTest.mounted(helper, pig, c -> {
            c.setProfile(com.lowdragmc.entitystudio.core.collision.CollisionProfiles.HURT_BOX);
            c.shape().kind = EsShape.Kind.CAPSULE;
            c.shape().radius = 0.2f;
            c.shape().halfHeight = 2.0f;
        });
        ticks(pig, 2);
        var player = helper.makeMockServerPlayerInLevel();
        Vec3 centre = pole.worldPositionAbsolute();
        double padding = 1.0;
        double reach = player.entityInteractionRange() + padding;
        player.moveTo(centre.x + reach + 1.0, centre.y - player.getEyeHeight(), centre.z);
        assertTrue(
                helper,
                "a stride past reach from its side, it is out of reach",
                !com.lowdragmc.entitystudio.runtime.collision.VanillaHits.anyColliderWithinReach(player, pig, padding));
        player.moveTo(centre.x + reach - 0.5, centre.y - player.getEyeHeight(), centre.z);
        assertTrue(
                helper,
                "and half a block inside it, within",
                com.lowdragmc.entitystudio.runtime.collision.VanillaHits.anyColliderWithinReach(player, pig, padding));
        helper.succeed();
    }

    /**
     * ⭐ <b>A player's aim is their swing's</b>: thorns they deal back in the same tick land nowhere they
     * looked, and a head's doubling does not double them.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void thornsLandNowhereTheSwingerLooked(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        var player = helper.makeMockServerPlayerInLevel();
        Vec3 at = victim.head().worldPositionAbsolute();
        HitResult onHead = new HitResult(
                victim.pig(),
                victim.head(),
                null,
                null,
                CollisionChannels.HURT_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                true,
                false,
                null);
        com.lowdragmc.entitystudio.runtime.collision.VanillaHits.aimed(player, onHead);
        var sources = helper.getLevel().damageSources();
        assertEq(
                helper, "the swing names the head", onHead, EsDamage.hitOf(sources.playerAttack(player), victim.pig()));
        assertTrue(
                helper,
                "thorns from the same player, the same tick, name nothing",
                EsDamage.hitOf(sources.thorns(player), victim.pig()) == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>A dragon's head is the dragon's</b>: an arrow's aim at one of its parts names the damage the
     * dragon takes, and a blade through two of its parts is one hit on it — not one per part.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aPartIsItsEntitysForAimAndForTheLedger(GameTestHelper helper) {
        buildFloor(helper);
        var dragon = net.minecraft.world.entity.EntityType.ENDER_DRAGON.create(helper.getLevel());
        assertTrue(helper, "a dragon was made", dragon != null);
        var head = dragon.getSubEntities()[0];
        var neck = dragon.getSubEntities()[1];
        Pig aimer = pig(helper, new BlockPos(3, 2, 3));
        Vec3 at = aimer.position();
        HitResult onHead = new HitResult(
                head,
                null,
                null,
                null,
                CollisionChannels.BODY_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                true,
                false,
                null);
        HitResult onNeck = new HitResult(
                neck,
                null,
                null,
                null,
                CollisionChannels.BODY_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                true,
                false,
                null);
        com.lowdragmc.entitystudio.runtime.collision.VanillaHits.aimed(aimer, onHead);
        assertEq(
                helper,
                "the aim at its head is the dragon's damage's",
                onHead,
                com.lowdragmc.entitystudio.runtime.collision.VanillaHits.aimedHit(aimer, dragon));

        List<Hit> hits = new ArrayList<>();
        var window = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow(
                List.of(new StillSource(at)),
                scripted(List.of(onHead, onNeck)),
                hits::add,
                new AttackInfo(null, null, "Sweep", 1, 1, new AttackActions(), true),
                new com.lowdragmc.entitystudio.runtime.combat.AttackRules());
        window.begin();
        window.close();
        assertEq(helper, "two of its parts at once are one hit on it", 1, hits.size());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A shield met at the same instant as the chest behind it blocks, whichever came back first</b> —
     * a blade opening inside both, or held in both across a re-hit.
     *
     * <p>⚠️ The first result per body was the one admitted, and at one instant an overlap sorts before a
     * block: blocked or not came down to the order the backend handed the two parts back in.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aShieldAtTheSameInstantAsTheChestBlocks(GameTestHelper helper) {
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Vec3 at = victim.chest().worldPositionAbsolute();
        HitResult chest = new HitResult(
                victim.pig(),
                victim.chest(),
                null,
                null,
                CollisionChannels.HURT_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                false,
                true,
                null);
        HitResult shield = new HitResult(
                victim.pig(),
                victim.head(),
                null,
                null,
                CollisionChannels.HURT_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                true,
                true,
                null);
        for (List<HitResult> order : List.of(List.of(chest, shield), List.of(shield, chest))) {
            List<Hit> hits = new ArrayList<>();
            var window = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow(
                    List.of(new StillSource(at)),
                    scripted(order),
                    hits::add,
                    new AttackInfo(null, null, "Cut", 1, 1, new AttackActions(), true),
                    new com.lowdragmc.entitystudio.runtime.combat.AttackRules());
            window.begin();
            window.close();
            assertTrue(
                    helper,
                    "one hit, and blocked, answered in the order "
                            + order.stream().map(HitResult::blocking).toList() + ": " + hits,
                    hits.size() == 1 && hits.get(0).blocked());
        }
        helper.succeed();
    }

    /** A source standing still at one point, for a window driven by a scripted query. */
    private record StillSource(Vec3 at) implements com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Source {
        @Override
        public boolean sample(com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Sample dest) {
            dest.x = at.x;
            dest.y = at.y;
            dest.z = at.z;
            dest.rotation.identity();
            EsShape.sphere(0.2f).scaled(1f, dest.shape);
            return true;
        }

        @Override
        public ColliderComponent collider() {
            return null;
        }

        @Override
        public String bone() {
            return "";
        }
    }

    /** A query answering every question with {@code results}, in that order. */
    private static com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Query scripted(List<HitResult> results) {
        return new com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Query() {
            @Override
            public List<HitResult> cast(
                    EsShape shape,
                    double fromX,
                    double fromY,
                    double fromZ,
                    org.joml.Quaternionf rotation,
                    double toX,
                    double toY,
                    double toZ) {
                return new ArrayList<>(results);
            }

            @Override
            public List<HitResult> overlap(EsShape shape, double x, double y, double z, org.joml.Quaternionf rotation) {
                return new ArrayList<>(results);
            }
        };
    }

    /**
     * ⭐ <b>Damage of not-a-number is not dealt</b>, from an apply or from a listener's Set Damage: a health of
     * NaN is a body that can never die.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void damageOfNotANumberIsNotDealt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        assertEq(helper, "nothing came through", 0f, EsDamage.apply(pig, Float.NaN, null, null, ""), 0f);
        assertEq(helper, "and the health is untouched", 20f, pig.getHealth(), EPS);
        var poison = Body.of(pig).onDamageIncoming(incoming -> incoming.setAmount(Float.NaN));
        try {
            pig.invulnerableTime = 0;
            EsDamage.apply(pig, 2f, null, null, "");
        } finally {
            poison.close();
        }
        assertEq(helper, "a listener's not-a-number was ignored, and the two came through", 18f, pig.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A blast passes by what cannot be hurt</b> — Unreal's {@code CanBeDamaged}
     * ({@code GameplayStatics.cpp:746}), Minecraft's {@code isInvulnerableTo}: an invulnerable body is not
     * among those it reached.
     */
    @GameTest(template = "empty", batch = "damage_invulnerable")
    @PrefixGameTestTemplate(false)
    public static void aBlastPassesByWhatCannotBeHurt(GameTestHelper helper) {
        buildFloor(helper);
        Vec3 origin = helper.absoluteVec(new Vec3(3.5, 2.45, 3.5));
        Pig guarded = withPlayerHealth(pig(helper, new BlockPos(3, 2, 4)));
        Pig open = withPlayerHealth(pig(helper, new BlockPos(4, 2, 3)));
        guarded.setInvulnerable(true);
        var reached = EsDamage.applyRadial(helper.getLevel(), 4f, origin, 3f, "", List.of(), null, null, true, "");
        assertTrue(helper, "the one that can be hurt was reached", reached.contains(open));
        assertTrue(helper, "and the invulnerable one was not", !reached.contains(guarded));
        helper.succeed();
    }

    /**
     * ⭐ <b>An attack that fails to open gives back what it borrowed</b> — a source throwing on its first
     * sample left the window it was opening unreturned, and every blade it had lit, lit for good.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void anAttackThatFailsToOpenGivesItsLeasesBack(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig attacker = pig(helper, new BlockPos(3, 2, 3));
        ColliderComponent blade = ColliderGameTest.mounted(
                helper,
                attacker,
                c -> c.setProfile(com.lowdragmc.entitystudio.core.collision.CollisionProfiles.ATTACK_VOLUME));
        ticks(attacker, 2);
        var broken = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Source() {
            @Override
            public boolean sample(com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Sample dest) {
                throw new IllegalStateException("a source that cannot say where it is");
            }

            @Override
            public ColliderComponent collider() {
                return null;
            }

            @Override
            public String bone() {
                return "";
            }
        };
        boolean threw = false;
        try {
            com.lowdragmc.entitystudio.runtime.combat.Attacks.by(attacker)
                    .volume(blade)
                    .source(broken)
                    .open();
        } catch (IllegalStateException expected) {
            threw = true;
        }
        assertTrue(helper, "opening it threw", threw);
        assertEq(helper, "and the blade it had borrowed is given back", 0, blade.leaseCount());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A window closed from inside its own tick stops there</b> — a hit's listener closing it (a recoil
     * that plays another montage, the attacker leaving the world): the rest of that tick samples nothing
     * and reports nothing.
     *
     * <p>⚠️ It went on: the next source was sampled — a Shape brought back into the world it had just been
     * discarded from, for good — and its hits dealt.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aWindowClosedFromItsOwnTickStopsThere(GameTestHelper helper) {
        buildFloor(helper);
        Victim victim = victim(helper, new BlockPos(3, 2, 4), null);
        Vec3 at = victim.chest().worldPositionAbsolute();
        HitResult onChest = new HitResult(
                victim.pig(),
                victim.chest(),
                null,
                null,
                CollisionChannels.HURT_ID,
                at,
                at,
                new Vector3f(0f, 1f, 0f),
                0f,
                0.0,
                at,
                at,
                false,
                true,
                null);
        int[] sampled = new int[2];
        List<com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Source> sources =
                List.of(new CountedSource(at, sampled, 0), new CountedSource(at, sampled, 1));
        List<Hit> hits = new ArrayList<>();
        var holder = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow[1];
        holder[0] = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow(
                sources,
                scripted(List.of(onChest)),
                hit -> {
                    hits.add(hit);
                    holder[0].close();
                },
                new AttackInfo(null, null, "Recoil", 1, 1, new AttackActions(), true),
                new com.lowdragmc.entitystudio.runtime.combat.AttackRules().reHitSeconds(0.05f));
        holder[0].begin();
        assertEq(helper, "the first source's hit closed it", 1, hits.size());
        assertEq(helper, "and the second source was never sampled", 0, sampled[1]);
        holder[0].tick(0.05f);
        assertEq(helper, "nor was anything after it, however it was ticked", 1, sampled[0]);
        helper.succeed();
    }

    /** A source standing still, counting how often it is asked where it is. */
    private record CountedSource(Vec3 at, int[] counts, int index)
            implements com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Source {
        @Override
        public boolean sample(com.lowdragmc.entitystudio.runtime.combat.AttackWindow.Sample dest) {
            counts[index]++;
            return new StillSource(at).sample(dest);
        }

        @Override
        public ColliderComponent collider() {
            return null;
        }

        @Override
        public String bone() {
            return "";
        }
    }

    /**
     * ⭐⭐ <b>A carried volume, once discarded, is out for good</b> — whoever asks where it is; and a Shape
     * whose attacker its level stops tracking goes out of the world until the window places it again.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aCarriedVolumeStaysWhereItsOwnerPutsIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Victim attacker = victim(helper, new BlockPos(3, 2, 4), null);
        PrefabInstance tree = attacker.head().tree();
        ColliderComponent.Placement overHead = (dest, partialTicks, ox, oy, oz) -> {
            dest.translation(
                    (float) (attacker.pig().getX() - ox),
                    (float) (attacker.pig().getY() + 2.5 - oy),
                    (float) (attacker.pig().getZ() - oz));
            return true;
        };
        ColliderComponent shape = ColliderComponent.carried(
                tree,
                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.ATTACK_VOLUME,
                EsShape.sphere(0.3f),
                new Vector3f(),
                new Vector3f(),
                overHead);
        var lit = shape.lease(); // what the window swinging it does
        shape.updateTick(0.05f);
        assertTrue(helper, "carried and lit, it is in the world", shape.isInWorld());
        int volumes = CollisionWorld.existing(helper.getLevel()).census().volumes();

        var window = new com.lowdragmc.entitystudio.runtime.combat.AttackWindow(
                List.of(),
                scripted(List.of()),
                hit -> {},
                new AttackInfo(attacker.pig(), tree, "Shape", 1, 1, new AttackActions(), true),
                new com.lowdragmc.entitystudio.runtime.combat.AttackRules());
        window.own(shape);
        com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows.opened(window);
        try {
            Vec3 was = attacker.pig().position();
            attacker.pig().setPos(was.x, was.y, was.z + 4096.0);
            assertTrue(helper, "its attacker untracked, the Shape is out of the world", !shape.isInWorld());
            attacker.pig().setPos(was.x, was.y, was.z);
        } finally {
            com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows.closed(window);
        }
        window.close();
        assertTrue(helper, "closed, the window discarded it", !shape.isInWorld());
        shape.syncNow();
        assertTrue(helper, "and asked where it is, it stays out", !shape.isInWorld());
        assertEq(
                helper,
                "with no volume left in the world for it",
                volumes - 1,
                CollisionWorld.existing(helper.getLevel()).census().volumes());
        lit.close();
        helper.succeed();
    }

    /**
     * ⭐ <b>An attack's sweep that starts inside a shield stops at the shield</b> — Unreal's multi sweep goes on
     * past what it starts inside, and the attack cuts its answer there itself: nothing behind a raised
     * shield the blade is already in is struck.
     */
    @GameTest(template = "empty", batch = REVIEW)
    @PrefixGameTestTemplate(false)
    public static void aSweepStartingInAShieldStopsThere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig guard = pig(helper, new BlockPos(3, 2, 3));
        ColliderComponent shield = ColliderGameTest.mounted(helper, guard, c -> {
            c.setProfile(com.lowdragmc.entitystudio.core.collision.CollisionProfiles.SHIELD);
            c.shape().radius = 1.0f;
            c.offset().set(0f, 0.5f, 0f);
        });
        ticks(guard, 2);
        Pig behind = pig(helper, new BlockPos(3, 2, 6));
        Vec3 inShield = shield.worldPositionAbsolute();
        Vec3 through = new Vec3(behind.getX(), inShield.y, behind.getZ() + 1.0);
        var query = new com.lowdragmc.entitystudio.runtime.combat.LevelSweepQuery(
                helper.getLevel(), CollisionChannels.ATTACK_ID, List.of(), null);
        List<HitResult> met = query.cast(
                EsShape.sphere(0.1f),
                inShield.x,
                inShield.y,
                inShield.z,
                new org.joml.Quaternionf(),
                through.x,
                through.y,
                through.z);
        assertTrue(
                helper,
                "the shield it starts in is met, blocking: " + met,
                met.stream().anyMatch(hit -> hit.volume() == shield && hit.blocking()));
        assertTrue(helper, "and the body behind it is not", met.stream().noneMatch(hit -> hit.entity() == behind));
        helper.succeed();
    }

    /** NeoForge's stack, which nothing outside {@code LivingEntity} is given. */
    private static Stack<?> containers(LivingEntity entity) {
        try {
            var field = LivingEntity.class.getDeclaredField("damageContainers");
            field.setAccessible(true);
            return (Stack<?>) field.get(entity);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("NeoForge's damage container stack has moved", e);
        }
    }
}
