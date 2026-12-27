package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.*;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * What a hit does: an attack's actions (doc 33 §21, doc 41 §7.5).
 *
 * <p>The attack names its effects; the hit is those effects. No graph, no {@code Apply Damage} node, no number typed
 * twice: the numbers ride along as Set By Caller, what kind of blow it was as attack tags, and the two events go to
 * whoever asked for them.
 *
 * <p>The hits are delivered through {@link HitEvents#dispatch} rather than produced by a real sweep. Deliberate, not a
 * shortcut: dispatch is exactly what an attack's sink is, and going through it proves what a hand-written call could
 * not, that the ability system is found as a {@code HitReceiver} on the attacking body. Whether a sweep finds the
 * right bodies, and whether a window's actions reach its hits, are {@code AttackWindowGameTest}'s questions, answered
 * there against a real blade.
 */
@GameTestHolder(EntityStudio.MODID)
public class HitEffectGameTest {

    private static final float EPS = 1e-4f;
    private static final String STRIKE = "estest:hit_strike";
    private static final String IGNITE = "estest:hit_ignite";
    private static final String BURNING = "state.burning";
    /** Lasting and periodic: what a plain body once had no way to hold. */
    private static final String PLAGUE = "estest:hit_plague";
    /** Damage plus a shove of its own. */
    private static final String SHOVE = "estest:hit_shove";
    /** A shove and no damage — the second effect of a blow whose damage is the first, as a window lists them. */
    private static final String SHOVE_ONLY = "estest:hit_shove_only";
    /** One whose shove comes off the attack's Set By Caller, like its damage. */
    private static final String CALLED_SHOVE = "estest:hit_called_shove";
    /** Four more damage, but only from a blow tagged {@link #HEAVY}. */
    private static final String HEAVY_ONLY = "estest:hit_heavy_only";
    /**
     * A second effect of one blow that reads {@code data.damage} too — into the victim's armour, where what it read
     * stays to be looked at (a second hurt in the same tick would be lost to Minecraft's invulnerability frames).
     */
    private static final String SECOND_READER = "estest:hit_second_reader";
    /** A rule of its own that does something to the entity itself, which no attribute and no tag says. */
    private static final String FROSTBITE = "estest:hit_frostbite";

    /** The tag the shipped formula reads its damage under. */
    private static final GameplayTag DAMAGE = DamageExecution.DAMAGE_CALLER;

    private static final GameplayTag SHOVE_BY = GameplayTag.of("shove");
    private static final GameplayTag HEAVY = GameplayTag.of("attack.heavy");
    private static final GameplayTag HIT_LANDED = GameplayTag.of("event.hit.landed");
    private static final GameplayTag HIT_TAKEN = GameplayTag.of("event.hit.taken");

    /** The whole content of a melee effect: run the shipped formula. */
    private static EffectDef strike() {
        return EffectDef.builder(STRIKE).execution(DamageExecution.ID).build();
    }

    private static EffectDef withShove(String id, float shove) {
        return EffectDef.builder(id)
                .execution(DamageExecution.ID)
                .component(new EffectComponents.Knockback(EffectMagnitude.constant(shove)))
                .build();
    }

    /** The same, reading the attack's {@code shove} number instead of a constant. */
    private static EffectDef calledShove() {
        return EffectDef.builder(CALLED_SHOVE)
                .execution(DamageExecution.ID)
                .component(new EffectComponents.Knockback(EffectMagnitude.setByCaller(SHOVE_BY)))
                .build();
    }

    private static EffectDef shoveOnly() {
        return EffectDef.builder(SHOVE_ONLY)
                .component(new EffectComponents.Knockback(EffectMagnitude.setByCaller(SHOVE_BY)))
                .build();
    }

    /** Unreal's modifier {@code SourceTags}: the line only counts while the applier — here, the blow — is heavy. */
    private static EffectDef heavyOnly() {
        return EffectDef.builder(HEAVY_ONLY)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.DAMAGE),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(4f),
                        GameplayTagContainer.of(HEAVY),
                        GameplayTagContainer.EMPTY))
                .build();
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE)
                .lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .build();
    }

    /** Lasting and periodic: one health a second, the shape a plain body once could not hold. */
    private static EffectDef plague() {
        return EffectDef.builder(PLAGUE)
                .lasting(30f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
    }

    /** Freezes whoever it lands on as powder snow does: on {@code EffectTarget.body()}. */
    private record Frostbite(int ticks) implements EffectComponent {
        @Override
        public String kind() {
            return "estest_frostbite";
        }

        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            if (target.hasAuthority() && target.body() != null) {
                target.body().setTicksFrozen(ticks);
            }
        }
    }

    private static EffectDef frostbite() {
        return EffectDef.builder(FROSTBITE).component(new Frostbite(200)).build();
    }

    private record Fixture(Entity pig, AbilitySystemComponent system, PrefabInstance tree) {}

    private static Fixture attacker(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case STRIKE -> strike();
            case IGNITE -> ignite();
            case PLAGUE -> plague();
            case SHOVE -> withShove(SHOVE, 1.2f);
            case SHOVE_ONLY -> shoveOnly();
            case CALLED_SHOVE -> calledShove();
            case HEAVY_ONLY -> heavyOnly();
            case FROSTBITE -> frostbite();
            case SECOND_READER ->
                EffectDef.instant(
                        SECOND_READER,
                        EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCaller(DAMAGE)));
            default -> null;
        });
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), assets, root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** A body to be hit, with an ability system and no library of its own. */
    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** An attack that applies {@code effect} — none when empty — and carries {@code damage}. */
    private static AttackActions doing(String effect, float damage) {
        return doing(effect).setByCaller(DAMAGE, damage);
    }

    /** An attack that applies {@code effect} and carries no numbers. */
    private static AttackActions doing(String effect) {
        AttackActions actions = new AttackActions();
        return effect.isEmpty() ? actions : actions.effect(effect);
    }

    /** A hit as an attack produces one, on {@code target}'s body, by the server. */
    private static Hit hit(Fixture from, Entity target, AttackActions actions) {
        return hit(from, target, actions, true);
    }

    private static Hit hit(Fixture from, Entity target, AttackActions actions, boolean authority) {
        return Hit.on(
                target,
                null,
                target.position(),
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(from.pig, from.tree, "Slash", 1, 0, actions, authority));
    }

    /** Delivers it the way an attack does: both sides, the bus, then the attacker's receiver. */
    private static void land(Hit hit) {
        HitEvents.dispatch(hit);
    }

    /**
     * Each effect reads its own numbers and nobody else's (es-builtin-res sheet): one blow, two effects reading
     * {@code data.damage}
     * — the strike its seven, the second its own two — and the hit's parameters, read by a graph answering the hit,
     * reach neither. A poisoned blade is this shape: the blow's damage and the poison's bite, under the one name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachEffectReadsOnlyItsOwnNumbers(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 0f);
        float before = ((LivingEntity) victim.pig).getHealth();
        AttackActions actions =
                doing(STRIKE, 7f).effect(SECOND_READER).setByCaller(DAMAGE, 2f).hitParameter(DAMAGE, 100f);

        land(hit(attacker, victim.pig, actions));

        assertEq(helper, "the strike read its seven", 7f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        assertEq(
                helper,
                "⭐ the second read its own two, neither the strike's seven nor the hit's hundred",
                2f,
                victim.system.attributes().base(AttributeSets.ARMOR),
                EPS);
        AttackActions copy = actions.copy();
        assertEq(
                helper,
                "the strike's number survives a save",
                7f,
                copy.effects.get(0).parameters().get(0).value(),
                EPS);
        assertEq(
                helper,
                "and the second's",
                2f,
                copy.effects.get(1).parameters().get(0).value(),
                EPS);
        assertEq(helper, "and the hit's", 100f, copy.getHitParameter(DAMAGE, -1f), EPS);

        // an effect with no number of its own reads nothing off the hit
        victim.system.attributes().setBase(AttributeSets.ARMOR, 0f);
        land(hit(attacker, victim.pig, doing(SECOND_READER).hitParameter(DAMAGE, 100f)));
        assertEq(
                helper,
                "⭐ a hit parameter reaches no effect",
                0f,
                victim.system.attributes().base(AttributeSets.ARMOR),
                EPS);
        helper.succeed();
    }

    /**
     * The exit gate: an attack that names an effect applies it, and its Set By Caller numbers are what the formula
     * reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowThatNamesAnEffectAppliesIt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        // damage=7 comes off the attack, which is how one effect asset serves a light swing and a heavy one: the
        // shipped formula reads the caller's number before it falls back to the attacker's attack power.
        land(hit(attacker, victim.pig, doing(STRIKE, 7f)));

        assertEq(
                helper,
                "the attack's seven reached the health bar",
                7f,
                before - ((LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * A rule written outside EntityStudio reaches the entity its effect landed on, whichever of the three kinds of body
     * that is: one with an ability system, a mob with none, and a boat, which is not even living.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectsRuleReachesTheBodyItIsOn(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Entity own = victim(helper).pig;
        Entity plain = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(1, 2, 3));
        Entity boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 1));
        for (Entity body : List.of(own, plain, boat)) {
            land(hit(attacker, body, doing(FROSTBITE)));
            assertEq(helper, body.getType() + " is frozen", 200, body.getTicksFrozen());
        }
        helper.succeed();
    }

    /**
     * The pair: an attack with no effect named still delivers its hit and applies nothing. Both shapes are ordinary; a
     * hit that opens a parry window does not want an effect.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowWithNoEffectAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing("", 7f)));

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * Every effect in the list lands, each with the attack's numbers: the damage and the burning are two assets, and
     * one blow brings both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyEffectInTheListLands(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE, 3f).effect(IGNITE)));

        assertEq(helper, "the damage landed", 3f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        assertTrue(helper, "and so did the burning", victim.system.ownedTags().hasTag(GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * Resolved in the attacker's library, which it is by construction. The victim here has no library at all (a mob
     * from another mod) and the attack still exists. The bug of earlier rounds, "who you hit decides whether your
     * attack exists", in the one place it cannot be written, because {@code HitEvents} runs the actions on the
     * attacking body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEffectComesOutOfTheAttackersLibrary(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        assertTrue(
                helper,
                "the victim's library has no idea what this effect is",
                victim.tree.assets().get(ESAssetKinds.EFFECT, STRIKE) == null);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE, 4f)));

        assertEq(helper, "and the attack happened anyway", 4f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /** And everything else an effect does comes with it: here, a tag the effect grants. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHitBringsTheWholeEffectNotJustItsNumber(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);

        land(hit(attacker, victim.pig, doing(IGNITE)));

        assertTrue(
                helper,
                "the effect's tag is on the victim",
                victim.system.ownedTags().hasTag(GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * An attack's tags are the blow's (Unreal's {@code DynamicAssetTags}): a modifier that only counts from a heavy
     * source counts for a blow tagged {@code attack.heavy}, and not for the same effect from a light one. One asset,
     * two blows, told apart by nothing but the attack.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttacksTagsAreWhatTheEffectsRequirementsSee(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        LivingEntity body = (LivingEntity) victim.pig;
        float before = body.getHealth();

        land(hit(attacker, victim.pig, doing(HEAVY_ONLY)));
        assertEq(helper, "a light blow does not qualify", before, body.getHealth(), EPS);

        body.invulnerableTime = 0;
        land(hit(attacker, victim.pig, doing(HEAVY_ONLY).attackTag(HEAVY)));
        assertEq(helper, "a heavy one does", 4f, before - body.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * The two events go where they say: Unreal's {@code SendGameplayEventToActor} to the attacker and to the one hit,
     * carrying the blow's tags as the instigator's and the hit as its target data. What a combo counter waits on, and
     * what a hit reaction is triggered by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAttacksEventsReachTheAttackerAndTheOneHit(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        List<GameplayEventData> landed = new ArrayList<>();
        List<GameplayEventData> taken = new ArrayList<>();
        var toAttacker = attacker.system.addEventListener(HIT_LANDED, landed::add);
        var toVictim = victim.system.addEventListener(HIT_TAKEN, taken::add);
        try {
            land(hit(
                    attacker,
                    victim.pig,
                    doing("").attackTag(HEAVY).eventToInstigator(HIT_LANDED).eventToTarget(HIT_TAKEN)));
        } finally {
            toAttacker.close();
            toVictim.close();
        }

        assertEq(helper, "the attacker heard it landed, once", 1, landed.size());
        assertEq(helper, "the one hit heard it arrive, once", 1, taken.size());
        GameplayEventData event = taken.getFirst();
        assertTrue(helper, "from the attacker", event.instigator() == attacker.pig);
        assertTrue(helper, "on the victim", event.target() == victim.pig);
        assertTrue(helper, "tagged as the blow was", event.instigatorTags().hasTag(HEAVY));
        assertEq(helper, "carrying the hit as one entry", 1, event.targetData().size());
        assertTrue(
                helper,
                "a hit on the victim",
                event.targetData().hit(0) != null && event.targetData().containsActor(0, victim.pig));
        assertTrue(
                helper,
                "and the attacker's copy is the same blow",
                landed.getFirst().instigatorTags().hasTag(HEAVY));
        helper.succeed();
    }

    /**
     * A hit a shield stopped does nothing but tell both sides (the gate's parry): the guard takes none of the blow it
     * blocked, and neither event goes out. What it does about the block is its {@code On Take Hit}'s, and the
     * attacker's recoil is its {@code On Hit}'s.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockedHitRunsNoneOfTheAttacksActions(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();
        List<GameplayEventData> taken = new ArrayList<>();
        var toVictim = victim.system.addEventListener(HIT_TAKEN, taken::add);
        List<Boolean> told = new ArrayList<>();
        var defender = Body.of(victim.pig).onTakeHit(h -> told.add(h.blocked()));
        try {
            land(blocked(attacker, victim.pig, doing(STRIKE, 7f).eventToTarget(HIT_TAKEN)));
        } finally {
            toVictim.close();
            defender.close();
        }

        assertEq(helper, "the defender was told it blocked", List.of(true), told);
        assertEq(helper, "and took none of it", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        assertEq(helper, "and heard no event", 0, taken.size());
        helper.succeed();
    }

    /** And the switch that makes a guard break: the same blocked blow, told to land anyway. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGuardBreakLandsThroughTheBlock(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(blocked(attacker, victim.pig, doing(STRIKE, 7f).whenBlocked(true)));

        assertEq(helper, "the whole blow landed", 7f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /** The same hit, on a part that said Block. */
    private static Hit blocked(Fixture from, Entity target, AttackActions actions) {
        return Hit.on(
                target,
                null,
                target.position(),
                new Vector3f(0, 0, 1),
                true,
                new AttackInfo(from.pig, from.tree, "Slash", 1, 0, actions, true));
    }

    /**
     * A hit that is not the authority's applies nothing. Both sides run the sweep (that is how a client draws its own
     * swing without waiting for a round trip), so the hit arrives twice and only one may change anything. Without the
     * gate a single-player swing applies its effect twice, and in multiplayer a client applies effects at all.
     *
     * <p>The flag on the hit is the half a test can reach: {@code isAuthority()} is always true on a GameTest server,
     * so the other half needs a body that declares itself a client, which is {@code AbilityGameTest}'s trick and not
     * worth a second fixture here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitThatIsNotTheAuthoritysAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE, 7f), false));

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * A zombie takes it too. Almost nothing a character fights in Minecraft has an ability system, so an effect-on-hit
     * that only worked against other authored characters would look broken the first time anybody swings at something.
     *
     * <p>And its own armour reduces it as it reduces any hit: this pig wears three points, and Minecraft's curve takes
     * nine to {@code 9 × (1 − 0.6 / 25)} — once, inside {@code hurt()}; the shipped formula takes none off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoAbilitySystemTakesTheEffectToo(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        plain.getAttribute(Attributes.ARMOR).setBaseValue(3d);
        float before = plain.getHealth();

        land(hit(attacker, plain, doing(STRIKE, 9f)));

        assertEq(helper, "nine through the zombie's own three", 8.784f, before - plain.getHealth(), 1e-3f);
        helper.succeed();
    }

    /**
     * A lasting effect on a plain body parks and is held. The per-hit target is thrown away with the hit, so this was
     * once refused with a warning: a damage-over-time authored here worked against authored characters and did nothing
     * to every mob in the game. {@code PlainBodyEffects} holds it now.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLastingEffectOnAPlainBodyIsHeld(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(hit(attacker, plain, doing(IGNITE)));

        var parked = PlainBodyEffects.of(plain);
        assertTrue(helper, "the pig is carrying it", parked != null);
        assertTrue(helper, "and it is burning", parked.ownedTags().hasTag(GameplayTag.of(BURNING)));
        assertEq(helper, "one effect on it", 1, parked.active().size());
        helper.succeed();
    }

    /**
     * And it goes when it is over, taking its entry with it. A parked body that outlived its effects would be a mob
     * permanently marked by a plague that has ended and, because the table is static and keyed by level, a slow leak of
     * every mob anything ever poisoned.
     *
     * <p>Thirty seconds of {@code IGNITE} is too long to sit through, so the clock is driven rather than waited on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedEffectLetsGoWhenItExpires(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(hit(attacker, plain, doing(IGNITE)));
        assertTrue(helper, "parked", PlainBodyEffects.of(plain) != null);

        // 30 s at a twentieth of a second each, and one more to notice
        tickParked(plain, 602);

        assertTrue(helper, "this body is parked no longer", PlainBodyEffects.of(plain) == null);
        assertTrue(helper, "and not burning", !PlainBodyEffects.hasTag(plain, GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * A parked body's tag requirements are answered as its tags move, as a body with an ability system's are:
     * a ward that sleeps while the pig is hot sleeps as the heat lands on it, no tick between, and wakes as it goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedBodysTagRequirementsAreAnsweredAsItsTagsMove(GameTestHelper helper) {
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        GameplayTag hot = GameplayTag.of("state.estest.parked_hot");
        EffectDef ward = EffectDef.builder("estest:parked_ward")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(hot), GameplayTagQuery.EMPTY),
                        null))
                .build();
        EffectDef heat = EffectDef.builder("estest:parked_heat")
                .lasting(0.5f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(hot)))
                .build();
        var parked = PlainBodyEffects.park(plain);
        assertTrue(helper, "parked", parked != null);
        parked.apply(EffectSpec.of(ward), 0);
        ActiveEffect held = parked.active().getFirst();
        assertTrue(helper, "the ward is awake", !held.isInhibited());

        parked.apply(EffectSpec.of(heat), 0);
        assertTrue(helper, "⭐ asleep as the heat lands, no tick between", held.isInhibited());
        tickParked(plain, 12);
        assertTrue(helper, "the heat is over", !PlainBodyEffects.hasTag(plain, hot));
        assertTrue(helper, "⭐ and the ward awake again", !held.isInhibited());
        helper.succeed();
    }

    /**
     * An effect's tags coming off a parked body are heard once all of them are off, as a body with an ability system
     * hears them: a ward that needs the warmth and sleeps through the heat stays asleep as a fever granting both ends.
     * Told one tag at a time, the heat going first woke it for the moment before the warmth went.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedBodyHearsAnEffectsTagsComeOffOnceAllAreOff(GameTestHelper helper) {
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        GameplayTag hot = GameplayTag.of("state.estest.parked_fever_hot");
        GameplayTag warm = GameplayTag.of("state.estest.parked_fever_warm");
        EffectDef ward = EffectDef.builder("estest:parked_warm_ward")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(warm), GameplayTagContainer.of(hot), GameplayTagQuery.EMPTY),
                        null))
                .build();
        // the heat first, so a tag at a time lets the ward see warmth without heat
        EffectDef fever = EffectDef.builder("estest:parked_fever")
                .lasting(0.5f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(hot, warm)))
                .build();
        var parked = PlainBodyEffects.park(plain);
        assertTrue(helper, "parked", parked != null);
        parked.apply(EffectSpec.of(fever), 0);
        parked.apply(EffectSpec.of(ward), 0);
        ActiveEffect held = parked.active().stream()
                .filter(effect -> effect.def().id().equals(ward.id()))
                .findFirst()
                .orElseThrow();
        assertTrue(helper, "the ward sleeps through the heat", held.isInhibited());
        int[] woke = {0};
        held.events().onInhibitionChanged.add(change -> woke[0]++);

        tickParked(plain, 12);
        assertTrue(
                helper,
                "the fever is over",
                !PlainBodyEffects.hasTag(plain, hot) && !PlainBodyEffects.hasTag(plain, warm));
        assertTrue(helper, "the ward still asleep, nothing warm left", held.isInhibited());
        assertEq(helper, "⭐ and never woken between the two", 0, woke[0]);
        helper.succeed();
    }

    /**
     * A parked body re-reads Minecraft's numbers every tick. A per-hit target reads them once at construction because
     * it lives for one hit; a parked one outlives the hit, and everything else in the world goes on moving the health
     * bar underneath it (vanilla regen, an arrow, another mob). A formula capturing {@code es:health} would otherwise
     * compute every bite of a six-second plague against the health the body had when it landed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aParkedBodyReadsTheLiveNumbers(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));

        land(hit(attacker, plain, doing(IGNITE)));
        var parked = PlainBodyEffects.of(plain);
        assertTrue(helper, "parked", parked != null);

        // something else entirely takes it down — nothing here was told
        plain.setHealth(7f);
        tickParked(plain, 1);

        assertEq(helper, "the parked body knows", 7f, parked.attributes().current(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * A body that is gone takes its entry with it. The sweep asks the entity, not the level: one merely untracked (it
     * walked into a chunk that is not loaded) is alive and coming back, and dropping its poison there would cure it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDeadBodyIsForgotten(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        // Relative, because the table is per level and every test in this file shares one: an absolute count reads
        // whatever the neighbours happen to have parked.
        int before = PlainBodyEffects.count(helper.getLevel());

        land(hit(attacker, plain, doing(IGNITE)));
        assertEq(helper, "parked", before + 1, PlainBodyEffects.count(helper.getLevel()));

        plain.discard();
        PlainBodyEffects.sweep(helper.getLevel());

        assertTrue(helper, "forgotten", PlainBodyEffects.of(plain) == null);
        // at most: the sweep lets the neighbours' finished ones go too — every fight parks both sides
        assertTrue(helper, "and the table no bigger than it was", PlainBodyEffects.count(helper.getLevel()) <= before);
        helper.succeed();
    }

    /**
     * The bite lands again, and again: the reading a lasting effect exists for, and the one an instant effect of the
     * same total could fake. Health has to fall a second time, with nothing else happening in between.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPeriodicEffectKeepsBitingAPlainBody(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        float before = plain.getHealth();

        land(hit(attacker, plain, doing(PLAGUE)));

        // a second and a bit, so the bite at one second has certainly landed
        tickParked(plain, 21);
        float afterOne = plain.getHealth();
        assertTrue(helper, "the first bite landed: " + before + " -> " + afterOne, afterOne < before - 0.01f);

        tickParked(plain, 21);
        assertTrue(
                helper,
                "and a second one: " + afterOne + " -> " + plain.getHealth(),
                plain.getHealth() < afterOne - 0.01f);
        helper.succeed();
    }

    /**
     * A hit on a body with no ability system is ordinary (most things in Minecraft have none) and must not throw or
     * warn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitOnSomethingThatIsNotABodyIsQuiet(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        // An arrow, on purpose: an Entity and not a LivingEntity, so it has no health, no attributes and nothing for an
        // effect to be about. A window sweeping through one is ordinary, and the answer is to do nothing rather than
        // reach for numbers it has not got.
        var arrow = helper.spawn(EntityType.ARROW, new BlockPos(5, 2, 5));

        land(hit(attacker, arrow, doing(STRIKE, 9f)));

        assertTrue(helper, "it is still there and nothing threw", arrow.isAlive());
        helper.succeed();
    }

    // ---- knockback: an effect's damage never shoves; a knockback is what moves them -------

    /** How far a hit threw it, horizontally. */
    private static float shove(Fixture f) {
        return (float) ((LivingEntity) f.pig).getDeltaMovement().horizontalDistance();
    }

    private static void still(Fixture f) {
        f.pig.setDeltaMovement(0, 0, 0);
        f.pig.hasImpulse = false;
    }

    /**
     * An effect's damage does not shove — Minecraft's {@code hurt()} would add its {@code 0.4} to every one of them,
     * and a beam striking five times a second pushed what it struck out of its own far end.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectsDamageAloneDoesNotShove(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE, 3f)));

        assertEq(helper, "⭐ it did not move", 0f, shove(victim), 1e-3f);
        assertEq(helper, "and still took the hit", 3f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * A knockback is exactly what the author asked for: {@code hurt()} does not add its {@code 0.4} to the damage in
     * the same effect, so an implementation that let it would read {@code 1.6} here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKnockbackIsExactlyWhatTheEffectSays(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);

        land(hit(attacker, victim.pig, doing(SHOVE, 3f)));

        assertEq(helper, "exactly what was asked for, not that plus vanilla's", 1.2f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⭐ The shape a window has: its damage one effect, its shove another. It shoved twice while the rule that kept
     * Minecraft's shove away spanned only the effect that said one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowsDamageAndKnockbackShoveOnce(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE, 3f).effect(SHOVE_ONLY).setByCaller(SHOVE_BY, 0.9f)));

        assertEq(helper, "⭐ the knockback's, once", 0.9f, shove(victim), 1e-3f);
        assertEq(helper, "and the damage's", 3f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * And on a body with no ability system, which has no knockback handler to keep a rule in: its damage is dealt with
     * a source Minecraft reads as {@code no_knockback}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlainBodyIsShovedOnlyByAKnockback(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        plain.setDeltaMovement(0, 0, 0);
        float before = plain.getHealth();

        land(hit(attacker, plain, doing(STRIKE, 3f)));
        assertEq(
                helper,
                "damage alone: it did not move",
                0f,
                (float) plain.getDeltaMovement().horizontalDistance(),
                1e-3f);
        assertEq(helper, "and still took the hit", 3f, before - plain.getHealth(), EPS);

        plain.setDeltaMovement(0, 0, 0);
        land(hit(attacker, plain, doing(SHOVE, 3f)));
        assertEq(
                helper,
                "and 1.2 is 1.2, not that and vanilla's",
                1.2f,
                (float) plain.getDeltaMovement().horizontalDistance(),
                1e-3f);

        plain.setDeltaMovement(0, 0, 0);
        land(hit(attacker, plain, doing(STRIKE, 3f).effect(SHOVE_ONLY).setByCaller(SHOVE_BY, 0.7f)));
        assertEq(
                helper,
                "and a window's damage and knockback shove once",
                0.7f,
                (float) plain.getDeltaMovement().horizontalDistance(),
                1e-3f);
        helper.succeed();
    }

    /**
     * And the shove is a number an author can put on the attack, like the damage, so one effect asset serves a light
     * swing and a heavy one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWindowCanSayHowHardItShoves(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);

        land(hit(attacker, victim.pig, doing(CALLED_SHOVE, 3f).setByCaller(SHOVE_BY, 0.9f)));

        assertEq(helper, "the attack's own number", 0.9f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * A body Minecraft keeps from harm — its Invulnerable flag — is not shoved by a knockback either: Minecraft's own
     * shove comes inside the hurt it refuses, and the shove used to be that one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyMinecraftKeepsFromHarmIsNotShoved(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        plain.setInvulnerable(true);
        plain.setDeltaMovement(0, 0, 0);

        land(hit(attacker, plain, doing(SHOVE, 3f)));

        assertEq(
                helper,
                "⭐ it did not move",
                0f,
                (float) plain.getDeltaMovement().horizontalDistance(),
                1e-3f);
        helper.succeed();
    }

    /**
     * The rule is an effect's damage's, not every hurt's: Minecraft's own blow still shoves, also straight after one
     * of ours did not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void minecraftsOwnBlowStillShoves(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        still(victim);
        land(hit(attacker, victim.pig, doing(STRIKE, 1f)));
        assertEq(helper, "ours did not move it", 0f, shove(victim), 1e-3f);

        still(victim);
        victim.pig.invulnerableTime = 0;
        victim.pig.hurt(victim.pig.level().damageSources().mobAttack((LivingEntity) attacker.pig), 1f);

        assertEq(helper, "⭐ Minecraft's own four tenths", 0.4f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * An attack that does not say how much falls back to the attacker's attack power: the shipped formula's own rule,
     * reached through the actions rather than around them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttackThatSaysNoNumberFallsBackToAttackPower(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(hit(attacker, victim.pig, doing(STRIKE)));

        assertEq(helper, "it fell back to attack power", 6f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    // ---- both sides of a hit (doc 41 §6.3) ----

    /**
     * Both sides hear a hit, attacker first, and the defender before the attack's effect lands.
     *
     * <p>The ordering is the feature, not a detail: a defender told after the damage could react to a hit and never do
     * anything about it; a parry that grants a guard tag in {@code On Take Hit} has to be in place before the effect
     * checks its requirements. So the defender's reading is its own health at the moment it was told, which must be
     * the health from before the swing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDefenderHearsTheHitBeforeTheWindowsEffectLands(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        LivingEntity body = (LivingEntity) victim.pig;
        float before = body.getHealth();
        List<String> order = new ArrayList<>();
        float[] healthWhenTold = {Float.NaN};
        var dealt = Body.of(attacker.pig).onHit(h -> order.add("attacker"));
        var taken = Body.of(victim.pig).onTakeHit(h -> {
            order.add("defender");
            healthWhenTold[0] = body.getHealth();
        });
        try {
            land(hit(attacker, victim.pig, doing(STRIKE, 7f)));
        } finally {
            dealt.close();
            taken.close();
        }
        assertEq(helper, "the attacker's side first, then the defender's", List.of("attacker", "defender"), order);
        assertEq(helper, "the defender was told before the effect took anything", before, healthWhenTold[0], EPS);
        assertTrue(helper, "and the effect did land afterwards", body.getHealth() < before);
        helper.succeed();
    }

    /**
     * The attacker hears the damage it dealt (Unreal's {@code OnInstigatedAnyDamage}, from {@code AActor::TakeDamage})
     * and the victim hears it arrive, with the same number.
     *
     * <p>A hit is not damage: hearing its hit does not tell the attacker how much got through the armour, which is
     * what life steal and a combo meter need.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAttackerHearsTheDamageItDealt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        List<String> heard = new ArrayList<>();
        var dealt = Body.of(attacker.pig)
                .onInstigatedAnyDamage(info -> heard.add(
                        "dealt " + info.amount() + " to " + info.victim().getId()));
        var taken = Body.of(victim.pig)
                .onAnyDamage(info -> heard.add("took " + info.amount() + " from "
                        + (info.attacker() == null ? "?" : info.attacker().getId())));
        try {
            land(hit(attacker, victim.pig, doing(STRIKE, 7f)));
        } finally {
            dealt.close();
            taken.close();
        }
        // seven through two points of armour: Minecraft's curve, 7 × (1 − 0.4 / 25)
        assertEq(
                helper,
                "the victim heard it arrive, then the attacker heard it dealt — the same 6.888",
                List.of("took 6.888 from " + attacker.pig.getId(), "dealt 6.888 to " + victim.pig.getId()),
                heard);
        helper.succeed();
    }

    /**
     * Damage none of which got through tells nobody, as Unreal's {@code if (ActualDamage != 0.f)} in
     * {@code AActor::TakeDamage}. Minecraft posts its own event for a hit its absorption hearts took all of, and a hit
     * reaction playing on that is a flinch at nothing.
     *
     * <p>The same two bodies are hurt again once the hearts are gone, so the silence is the zero's and not a pipeline
     * that tells nobody anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void damageNoneOfWhichGotThroughTellsNobody(GameTestHelper helper) {
        buildFloor(helper);
        var attacker = pig(helper, new BlockPos(1, 2, 1));
        var victim = pig(helper, new BlockPos(3, 2, 3));
        var maxAbsorption = victim.getAttribute(Attributes.MAX_ABSORPTION);
        assertTrue(helper, "a pig can hold absorption hearts", maxAbsorption != null);
        maxAbsorption.setBaseValue(20.0);
        victim.setAbsorptionAmount(10f);
        List<String> heard = new ArrayList<>();
        var dealt = Body.of(attacker).onInstigatedAnyDamage(info -> heard.add("dealt " + info.amount()));
        var taken = Body.of(victim).onAnyDamage(info -> heard.add("took " + info.amount()));
        try {
            float before = victim.getHealth();
            victim.hurt(victim.damageSources().mobAttack(attacker), 3f);
            assertEq(helper, "the hearts took it all", before, victim.getHealth(), EPS);
            assertEq(helper, "so nobody was told", List.of(), heard);

            victim.setAbsorptionAmount(0f);
            victim.invulnerableTime = 0;
            victim.hurt(victim.damageSources().mobAttack(attacker), 3f);
            assertEq(
                    helper,
                    "without them it got through, and both sides heard it",
                    List.of("took 3.0", "dealt 3.0"),
                    heard);
        } finally {
            dealt.close();
            taken.close();
        }
        helper.succeed();
    }

    /**
     * Another mod's listener throwing on the bus stops nothing of ours: the attack's effect still lands.
     *
     * <p>NeoForge's bus logs a listener that threw and then rethrows it ({@code EventBus.post}). Posted bare from
     * inside the delivery, one bug in somebody else's handler aborted the rest of it: the effect never landed, on a
     * body the window had already counted as hit.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerThrowingOnTheBusStopsNothingOfOurs(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();
        Consumer<AttackHitEvent> broken = event -> {
            if (event.hit().attacker() == attacker.pig) {
                throw new IllegalStateException("another mod's bug");
            }
        };
        NeoForge.EVENT_BUS.addListener(broken);
        try {
            land(hit(attacker, victim.pig, doing(STRIKE, 7f)));
        } finally {
            NeoForge.EVENT_BUS.unregister(broken);
        }
        assertTrue(helper, "the attack's effect landed all the same", ((LivingEntity) victim.pig).getHealth() < before);
        helper.succeed();
    }

    // ---- More Actions: kinds Java registered (doc 41 §14) ----

    /**
     * A kind of attack action as a mod registers one: it writes down each hit it ran for, and the victim's health at
     * that moment, which says whether it ran after the effects.
     */
    public static final class Recording extends AttackAction {
        static final AttackActionTypes.Type<Recording> TYPE =
                AttackActionTypes.register("estest:record", Recording::new);

        @Configurable
        public String label = "";
        /** Not settings: what this one saw. */
        final List<Hit> ran = new ArrayList<>();

        final List<Float> healthThen = new ArrayList<>();

        @Override
        public AttackActionTypes.Type<?> type() {
            return TYPE;
        }

        @Override
        public void run(Hit hit) {
            ran.add(hit);
            healthThen.add(hit.target() instanceof LivingEntity living ? living.getHealth() : Float.NaN);
        }
    }

    /** A kind Java registered runs for the hit, once, after the attack's effect has landed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKindJavaRegisteredRunsForTheHitAfterItsEffects(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();
        Recording recording = new Recording();

        Hit hit = hit(attacker, victim.pig, doing(STRIKE, 7f).add(recording));
        land(hit);

        float after = ((LivingEntity) victim.pig).getHealth();
        assertEq(helper, "it ran once, for that hit", List.of(hit), recording.ran);
        assertTrue(helper, "the effect landed: " + before + " -> " + after, after < before);
        assertEq(helper, "before it ran", after, recording.healthThen.get(0), EPS);
        helper.succeed();
    }

    /** And it needs no ability system: an attacker without one still runs it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKindJavaRegisteredNeedsNoAbilitySystem(GameTestHelper helper) {
        buildFloor(helper);
        var plain = pig(helper, new BlockPos(1, 2, 1));
        var target = pig(helper, new BlockPos(3, 2, 3));
        Recording recording = new Recording();

        land(Hit.on(
                target,
                null,
                target.position(),
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(plain, null, "Slash", 1, 0, new AttackActions().add(recording), true)));

        assertEq(helper, "it ran", 1, recording.ran.size());
        helper.succeed();
    }

    /** Under the gates the others keep: not for a blocked hit unless Also When Blocked, never for a client's. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKindJavaRegisteredKeepsTheGatesTheOthersKeep(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        Recording blocked = new Recording();
        Recording guardBreak = new Recording();
        Recording clients = new Recording();

        land(blocked(attacker, victim.pig, doing("").add(blocked)));
        land(blocked(attacker, victim.pig, doing("").whenBlocked(true).add(guardBreak)));
        land(hit(attacker, victim.pig, doing("").add(clients), false));

        assertEq(helper, "not for a hit a shield stopped", 0, blocked.ran.size());
        assertEq(helper, "unless the attack goes through shields", 1, guardBreak.ran.size());
        assertEq(helper, "and never for a hit that is not the authority's", 0, clients.ran.size());
        helper.succeed();
    }

    /**
     * Saved as its kind and its fields; and one of a kind this build has not got (an addon that is not installed) is
     * kept exactly as it was read, and does nothing when a hit lands.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anActionIsSavedAsItsKindAndAnUnknownKindKeepsItsBytes(GameTestHelper helper) {
        Recording recording = new Recording();
        recording.label = "left hook";
        AttackActions saved = new AttackActions().add(recording);

        AttackActions copy = saved.copy();
        assertEq(helper, "one action came back", 1, copy.more.size());
        assertTrue(
                helper,
                "of its kind, with its field: " + copy.more,
                copy.more.getFirst() instanceof Recording again && "left hook".equals(again.label));

        CompoundTag file = saved.save();
        file.getList("more", Tag.TAG_COMPOUND).getCompound(0).putString("type", "estest:not_installed");
        AttackActions foreign = new AttackActions();
        foreign.load(file);
        assertTrue(
                helper,
                "an unknown kind loads as one: " + foreign.more,
                foreign.more.size() == 1 && foreign.more.getFirst() instanceof UnknownAttackAction);
        assertEq(helper, "and is written back exactly as it was read", file, foreign.save());

        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();
        land(hit(attacker, victim.pig, foreign));
        assertEq(
                helper,
                "a hit carrying it lands and nothing happens",
                before,
                ((LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }
}
