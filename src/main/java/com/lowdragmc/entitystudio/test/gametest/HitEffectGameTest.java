package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackAction;
import com.lowdragmc.entitystudio.runtime.combat.AttackActionTypes;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.UnknownAttackAction;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>What a hit does</b> — an attack's actions (doc 33 §21, doc 41 §7.5).
 *
 * <p>The attack names its effects; the hit <i>is</i> those effects. No graph, no {@code Apply Damage}
 * node, no number typed twice: the numbers ride along as Set By Caller, what kind of blow it was as
 * attack tags, and the two events go to whoever asked for them.
 *
 * <h2>⚠️ What is being tested, and where the seam is</h2>
 *
 * <p>The hits are <b>delivered through {@link HitEvents#dispatch}</b> rather than produced by a real
 * sweep. That is deliberate and it is not a shortcut: dispatch is exactly what an attack's sink is, and
 * going through it proves the thing a hand-written call could not — that the ability system is
 * <b>found as a {@code HitReceiver} on the attacking body</b>. Whether a sweep finds the right bodies,
 * and whether a window's actions reach its hits, are {@code AttackWindowGameTest}'s questions and are
 * answered there against a real blade.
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
    /** One whose shove comes off the attack's Set By Caller, like its damage. */
    private static final String CALLED_SHOVE = "estest:hit_called_shove";
    /** Four more damage, but only from a blow tagged {@link #HEAVY}. */
    private static final String HEAVY_ONLY = "estest:hit_heavy_only";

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

    /** ⚠️ A plain modifier on the meta attribute: an effect does not need a formula to say this. */
    private static EffectDef withShove(String id, float shove) {
        return EffectDef.builder(id)
                .execution(DamageExecution.ID)
                .modifier(EffectModifier.of(
                        AttributeSets.KNOCKBACK, com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE, shove))
                .build();
    }

    /** The same, reading the attack's {@code shove} number instead of a constant. */
    private static EffectDef calledShove() {
        return EffectDef.builder(CALLED_SHOVE)
                .execution(DamageExecution.ID)
                .modifier(EffectModifier.of(
                        AttributeSets.KNOCKBACK,
                        com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE,
                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.setByCaller(SHOVE_BY)))
                .build();
    }

    /** Unreal's modifier {@code SourceTags}: the line only counts while the applier — here, the blow — is heavy. */
    private static EffectDef heavyOnly() {
        return EffectDef.builder(HEAVY_ONLY)
                .modifier(new EffectModifier(
                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(AttributeSets.DAMAGE),
                        com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE,
                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.constant(4f),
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

    /** Lasting and periodic: one health a second, the shape a plain body could not hold. */
    private static EffectDef plague() {
        return EffectDef.builder(PLAGUE)
                .lasting(30f)
                .every(1f, false)
                .modifier(EffectModifier.of(
                        AttributeSets.HEALTH, com.lowdragmc.entitystudio.core.attributes.ModOp.ADD_BASE, -1f))
                .build();
    }

    private record Fixture(
            Entity pig, AbilitySystemComponent system, com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance tree) {}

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
            case HEAVY_ONLY -> heavyOnly();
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
     * ⭐ <b>The exit gate.</b> An attack that names an effect applies it, and its Set By Caller numbers
     * are what the formula reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowThatNamesAnEffectAppliesIt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        float before = ((LivingEntity) victim.pig).getHealth();

        // ⚠️ damage=7 comes off the ATTACK, which is how one effect asset serves a light swing and a
        // heavy one — the shipped formula reads the caller's number before it falls back to the
        // attacker's attack power.
        land(hit(attacker, victim.pig, doing(STRIKE, 7f)));

        assertEq(
                helper,
                "seven minus the victim's armour reached the health bar",
                5f,
                before - ((LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ The pair: an attack with <b>no</b> effect named still delivers its hit and applies nothing.
     * Both shapes are ordinary — a hit that opens a parry window does not want an effect.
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
     * ⭐⭐ <b>Every effect in the list lands</b>, each with the attack's numbers — the damage and the
     * burning are two assets, and one blow brings both.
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
     * ⚠️⚠️⚠️ <b>Resolved in the attacker's library, which it is by construction.</b> The victim here
     * has no library at all — a mob from another mod — and the attack still exists. This is the M2 /
     * M3a / M3c bug ("who you hit decides whether your attack exists") in the one place it cannot be
     * written, because {@code HitEvents} runs the actions on the <i>attacking</i> body.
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

    /** And everything else an effect does comes with it — here, a tag the effect grants. */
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
     * ⭐⭐⭐ <b>An attack's tags are the blow's</b> — Unreal's {@code DynamicAssetTags}: a modifier that
     * only counts from a heavy source counts for a blow tagged {@code attack.heavy}, and does not for
     * the same effect from a light one. One asset, two blows, told apart by nothing but the attack.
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
     * ⭐⭐ <b>The two events go where they say</b> — Unreal's {@code SendGameplayEventToActor} to the
     * attacker and to the one hit, carrying the blow's tags as the instigator's and the hit as its
     * target data: what a combo counter waits on, and what a hit reaction is triggered by.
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
            attacker.system.removeEventListener(toAttacker);
            victim.system.removeEventListener(toVictim);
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
     * ⭐⭐⭐ <b>A hit a shield stopped does nothing but tell both sides</b> — the gate's parry: the guard
     * takes none of the blow it blocked, and neither event goes out. What it does about the block is its
     * {@code On Take Hit}'s, and the attacker's recoil is its {@code On Hit}'s.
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
        var defender =
                com.lowdragmc.entitystudio.runtime.collision.Body.of(victim.pig).onTakeHit(h -> told.add(h.blocked()));
        try {
            land(blocked(attacker, victim.pig, doing(STRIKE, 7f).eventToTarget(HIT_TAKEN)));
        } finally {
            victim.system.removeEventListener(toVictim);
            defender.close();
        }

        assertEq(helper, "the defender was told it blocked", List.of(true), told);
        assertEq(helper, "and took none of it", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        assertEq(helper, "and heard no event", 0, taken.size());
        helper.succeed();
    }

    /** ⚠️ And the switch that makes a guard break: the same blocked blow, told to land anyway. */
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

        land(hit(attacker, victim.pig, doing(STRIKE, 7f), false));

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
        plain.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)
                .setBaseValue(3d);
        float before = plain.getHealth();

        land(hit(attacker, plain, doing(STRIKE, 9f)));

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

        land(hit(attacker, plain, doing(IGNITE)));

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

        land(hit(attacker, plain, doing(IGNITE)));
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
     * ⭐ <b>A parked body's tag requirements are answered as its tags move</b>, as a body with an ability system's are:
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
        var parked = PlainBodyEffects.park(plain, null);
        assertTrue(helper, "parked", parked != null);
        parked.apply(EffectSpec.of(ward), 0);
        ActiveEffect held = parked.active().getFirst();
        assertTrue(helper, "the ward is awake", !held.isInhibited());

        parked.apply(EffectSpec.of(heat), 0);
        assertTrue(helper, "⭐ asleep as the heat lands, no tick between", held.isInhibited());
        for (int tick = 0; tick <= 11; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        assertTrue(helper, "the heat is over", !PlainBodyEffects.hasTag(plain, hot));
        assertTrue(helper, "⭐ and the ward awake again", !held.isInhibited());
        helper.succeed();
    }

    /**
     * ⚠️ <b>An effect's tags coming off a parked body are heard once all of them are off</b>, as a body with an ability
     * system hears them: a ward that needs the warmth and sleeps through the heat stays asleep as a fever granting both
     * ends. Told one tag at a time, the heat going first woke it for the moment before the warmth went.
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
        var parked = PlainBodyEffects.park(plain, null);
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

        for (int tick = 0; tick <= 11; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        assertTrue(
                helper,
                "the fever is over",
                !PlainBodyEffects.hasTag(plain, hot) && !PlainBodyEffects.hasTag(plain, warm));
        assertTrue(helper, "the ward still asleep, nothing warm left", held.isInhibited());
        assertEq(helper, "⭐ and never woken between the two", 0, woke[0]);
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

        land(hit(attacker, plain, doing(IGNITE)));
        var parked = PlainBodyEffects.of(plain);
        assertTrue(helper, "parked", parked != null);

        // something else entirely takes it down — nothing here was told
        plain.setHealth(7f);
        PlainBodyEffects.tick(helper.getLevel());

        assertEq(helper, "the parked body knows", 7f, parked.attributes().current(AttributeSets.HEALTH), EPS);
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

        land(hit(attacker, plain, doing(IGNITE)));
        assertEq(helper, "parked", before + 1, PlainBodyEffects.count(helper.getLevel()));

        plain.discard();
        PlainBodyEffects.tick(helper.getLevel());

        assertTrue(helper, "forgotten", PlainBodyEffects.of(plain) == null);
        assertEq(helper, "and the table is back where it was", before, PlainBodyEffects.count(helper.getLevel()));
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

        land(hit(attacker, plain, doing(PLAGUE)));

        // a second and a bit, so the bite at one second has certainly landed
        for (int tick = 0; tick < 21; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        float afterOne = plain.getHealth();
        assertTrue(helper, "the first bite landed: " + before + " -> " + afterOne, afterOne < before - 0.01f);

        for (int tick = 0; tick < 21; tick++) {
            PlainBodyEffects.tick(helper.getLevel());
        }
        assertTrue(
                helper,
                "and a second one: " + afterOne + " -> " + plain.getHealth(),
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

        land(hit(attacker, arrow, doing(STRIKE, 9f)));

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

        land(hit(attacker, victim.pig, doing(STRIKE, 3f)));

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

        land(hit(attacker, victim.pig, doing(SHOVE, 3f)));

        assertEq(helper, "exactly what was asked for, not that plus vanilla's", 1.2f, shove(victim), 1e-3f);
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

        land(hit(attacker, victim.pig, doing(PLANTED, 3f)));

        assertEq(helper, "it did not move", 0f, shove(victim), 1e-3f);
        assertEq(helper, "and still took the hit", 3f, before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>And on a body with no ability system.</b> The replace rule was kept by an ability system's
     * knockback handler, which a zombie has not got, so on a plain body an authored shove landed on top of
     * Minecraft's 0.4 and zero was not zero — a beam striking five times a second pushed what it struck out of
     * its own far end. The hit's source says it now ({@code EsDamageSource.shoveSaid}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlainBodyIsShovedByWhatTheEffectSaysAndOnlyThat(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = withPlayerHealth(pig(helper, new BlockPos(5, 2, 5)));
        plain.setDeltaMovement(0, 0, 0);
        float before = plain.getHealth();

        land(hit(attacker, plain, doing(PLANTED, 3f)));
        assertEq(
                helper,
                "zero is zero: it did not move",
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
        land(hit(attacker, plain, doing(STRIKE, 3f)));
        assertEq(
                helper,
                "and an effect that says nothing leaves Minecraft's own",
                0.4f,
                (float) plain.getDeltaMovement().horizontalDistance(),
                1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ And the shove is a number an author can put on the attack, like the damage — so one effect
     * asset serves a light swing and a heavy one.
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
        land(hit(attacker, victim.pig, doing(PLANTED, 1f)));
        assertEq(helper, "that one did not move it", 0f, shove(victim), 1e-3f);

        still(victim);
        ((LivingEntity) victim.pig).knockback(0.5, 1, 0);

        assertEq(helper, "and the next one does", 0.5f, shove(victim), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ An attack that does not say how much falls back to the attacker's attack power — the shipped
     * formula's own rule, reached through the actions rather than around them.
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
     * ⭐⭐⭐ <b>Both sides hear a hit, attacker first, and the defender before the attack's effect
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
        List<String> order = new ArrayList<>();
        float[] healthWhenTold = {Float.NaN};
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker.pig)
                .onHit(h -> order.add("attacker"));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim.pig)
                .onTakeHit(h -> {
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
        List<String> heard = new ArrayList<>();
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker.pig)
                .onInstigatedAnyDamage(info -> heard.add(
                        "dealt " + info.amount() + " to " + info.victim().getId()));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim.pig)
                .onAnyDamage(info -> heard.add("took " + info.amount() + " from "
                        + (info.attacker() == null ? "?" : info.attacker().getId())));
        try {
            land(hit(attacker, victim.pig, doing(STRIKE, 7f)));
        } finally {
            dealt.close();
            taken.close();
        }
        assertEq(
                helper,
                "the victim heard it arrive, then the attacker heard it dealt — the same five",
                List.of("took 5.0 from " + attacker.pig.getId(), "dealt 5.0 to " + victim.pig.getId()),
                heard);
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
        List<String> heard = new ArrayList<>();
        var dealt = com.lowdragmc.entitystudio.runtime.collision.Body.of(attacker)
                .onInstigatedAnyDamage(info -> heard.add("dealt " + info.amount()));
        var taken = com.lowdragmc.entitystudio.runtime.collision.Body.of(victim)
                .onAnyDamage(info -> heard.add("took " + info.amount()));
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
     * ⭐⭐ <b>Another mod's listener throwing on the bus stops nothing of ours</b> — the attack's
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
            land(hit(attacker, victim.pig, doing(STRIKE, 7f)));
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(broken);
        }
        assertTrue(helper, "the attack's effect landed all the same", ((LivingEntity) victim.pig).getHealth() < before);
        helper.succeed();
    }

    // ---- More Actions: kinds Java registered (doc 41 §14) ----

    /**
     * A kind of attack action as a mod registers one: it writes down each hit it ran for, and the
     * victim's health at that moment — which says whether it ran after the effects.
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

    /** ⭐⭐ A kind Java registered runs for the hit, once, after the attack's effect has landed. */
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

    /** ⚠️ And it needs no ability system: an attacker without one still runs it. */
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
     * ⭐ Saved as its kind and its fields; and one of a kind this build has not got — an addon that is
     * not installed — is kept exactly as it was read, and does nothing when a hit lands.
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
