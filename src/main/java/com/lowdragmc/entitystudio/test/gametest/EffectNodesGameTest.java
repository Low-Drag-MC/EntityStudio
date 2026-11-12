package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>An effect reaching a body from a graph</b> — {@code Apply Effect} and {@code Get Attribute}
 * on a real entity, resolving a real reference, through the component that runs scripts.
 *
 * <p>The layer beneath is unit-tested; what only a world can show is the wiring: that a reference
 * typed into a node finds the asset, that the node knows whose body to change, and that what it
 * changed is what {@code Get Attribute} then reads.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectNodesGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:effect_script";
    private static final String DAMAGE_REF = "estest:damage_one";
    private static final String BUFF_REF = "estest:a_buff";
    /**
     * ⚠️⚠️ <b>Deliberately mixed case.</b> A definition's id is its reference <b>case-folded</b>
     * ({@code EffectDef.idOf}), so any code that compares a typed reference to an id with a plain
     * {@code equals} works for every all-lowercase test asset and fails for every asset an author
     * named with a capital letter. That is exactly how it shipped: three world assertions and a
     * script node were all comparing raw strings, and only {@code es_gas} — whose assets are called
     * {@code GasDemoPoison} — ever said so.
     */
    private static final String POISON_REF = "estest:A_Poison";
    /** Names nothing in the library — a typo, or an asset renamed under a graph that still points at it. */
    private static final String MISSING_REF = "estest:no_such_effect";

    private static final String BY_ATTACK_REF = "estest:by_attack_power";
    /** An effect whose whole content is "run the built-in damage formula". */
    private static final String EXECUTION_REF = "estest:by_execution";
    /** The same, with an effect it brings along when the hit lands. */
    private static final String FIRE_STRIKE_REF = "estest:fire_strike";

    private static final String IGNITE_REF = "estest:ignite";
    /** An effect whose whole content is the healing scratchpad — the upward half of the bridge. */
    private static final String MEND_REF = "estest:mend";

    private static final String BURNING_TAG = "state.burning";
    private static final String STRIKE_EVENT = "strike";
    /** What a cure asks for, and what only the poison carries. */
    private static final String POISON_TAG = "effect.poison";
    /** A magnitude that is nothing but the level, so that "did the level arrive" has one reading. */
    private static final String PER_LEVEL = "estest:per_level";

    /** The author's first effect: one health, gone. */
    private static EffectDef damageOne() {
        return EffectDef.instant(DAMAGE_REF, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    /** One that lasts, so "held rather than spent" is a thing the graph can observe. */
    private static EffectDef lastingBuff() {
        return EffectDef.builder(BUFF_REF)
                .lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f))
                .build();
    }

    /**
     * One that lasts, stacks twice, carries an asset tag a cure can ask for, and whose magnitude is
     * <b>the level</b> — so one effect answers four of M2's questions at once.
     */
    private static EffectDef poison() {
        CustomMagnitudes.define(PER_LEVEL, (level, source, target, caller) -> -level);
        return EffectDef.builder(POISON_REF)
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_FINAL, EffectMagnitude.custom(PER_LEVEL)))
                .component(new EffectComponents.AssetTags(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.ofNames(List.of(POISON_TAG))))
                .build();
    }

    /**
     * <b>Damage that scales with the attacker's attack power</b> — the one effect whose result
     * depends on <i>whose</i> numbers were read, and therefore the only one that can tell
     * {@code ApplyGameplayEffectToTarget} from {@code ToSelf}.
     */
    private static EffectDef byAttackPower() {
        return EffectDef.instant(
                BY_ATTACK_REF,
                EffectModifier.of(
                        AttributeSets.HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                -1f,
                                new AttributeCapture(
                                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(
                                                AttributeSets.ATTACK_POWER),
                                        AttributeCapture.Side.SOURCE,
                                        AttributeCapture.Calculation.MAGNITUDE,
                                        true),
                                0f,
                                0f)));
    }

    /** The whole of M3a as an asset: one row naming the built-in formula, nothing else. */
    private static EffectDef damageByExecution() {
        return EffectDef.builder(EXECUTION_REF).execution(DamageExecution.ID).build();
    }

    /** The same, plus an effect it brings with it when the hit lands. */
    private static EffectDef fireStrike() {
        return EffectDef.builder(FIRE_STRIKE_REF)
                .execution(new ExecutionDef(
                        DamageExecution.ID,
                        GameplayTagContainer.EMPTY,
                        java.util.List.of(),
                        java.util.List.of(ConditionalEffect.of(IGNITE_REF))))
                .build();
    }

    /** Four health, written to the healing scratchpad rather than to health. */
    private static EffectDef mend() {
        return EffectDef.instant(MEND_REF, EffectModifier.of(AttributeSets.HEALING, ModOp.ADD_BASE, 4f));
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE_REF)
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(BURNING_TAG)))
                .build();
    }

    /** Apply Gameplay Effect To Self({@code effect}), on this body's own ability system. */
    private static NodeModel applyToSelf(CustomGraphModelImpl model, String effect, float x, float y) {
        NodeModel node =
                addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf", new Vector2f(x, y));
        setInputConstant(node, "gameplayEffectClass", effect);
        return node;
    }

    /** Get Gameplay Effect Count({@code effect}) — how many stacks of it this body carries. */
    private static NodeModel effectCount(CustomGraphModelImpl model, String effect, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "getGameplayEffectCount", new Vector2f(x, y));
        setInputConstant(node, "sourceGameplayEffect", effect);
        return node;
    }

    /** Whether an apply's handle, as a variable holds it, says it went on: -1 is "did not apply". */
    private static boolean applied(@org.jetbrains.annotations.Nullable Object handle) {
        return handle instanceof Number number && number.intValue() >= 0;
    }

    /**
     * {@code Begin Play → Apply Gameplay Effect To Self(damage) → applied → Apply …(buff) → refused}, and a
     * {@code Tick} that reads health into a variable every frame.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel hurt = applyToSelf(model, DAMAGE_REF, 200, 0);
        wire(model, begin, "next", hurt, "trigger");
        NodeModel setApplied = setFrom(model, "applied", hurt, MemberNodes.RESULT, 400, 0);
        wire(model, hurt, "next", setApplied, "trigger");

        NodeModel buff = applyToSelf(model, BUFF_REF, 600, 0);
        wire(model, setApplied, "next", buff, "trigger");
        NodeModel setRefused = setFrom(model, "buffApplied", buff, MemberNodes.RESULT, 800, 0);
        wire(model, buff, "next", setRefused, "trigger");

        // ⚠️ And one naming an effect the library has not got — a typo, or an asset that was
        // renamed under a graph that still points at the old name
        NodeModel missing = applyToSelf(model, MISSING_REF, 1000, 0);
        wire(model, setRefused, "next", missing, "trigger");
        NodeModel setMissing = setFrom(model, "missingApplied", missing, MemberNodes.RESULT, 1200, 0);
        wire(model, missing, "next", setMissing, "trigger");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel read = addFunction(model, AbilitySystemComponent.class, "getFloatAttribute", new Vector2f(200, 450));
        setInputConstant(read, "attribute", AttributeSets.HEALTH);
        NodeModel setHealth = setFrom(model, "health", read, MemberNodes.RESULT, 400, 300);
        wire(model, tick, "next", setHealth, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The level pin, the stack count and the reading node, in one graph.</b>
     *
     * <pre>
     *   [begin] Apply(poison, level 3) → Apply(poison, level 3) → Apply(poison, level 3)
     *   [tick]  Effect Stacks(poison) → stacks
     * </pre>
     *
     * Three applications and a limit of two, so the third is the one that proves a limit is a limit.
     */
    private static CompoundTag stackingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel previous = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        for (int i = 0; i < 3; i++) {
            NodeModel apply = applyToSelf(model, POISON_REF, 200 + i * 300, 0);
            setInputConstant(apply, "level", 3);
            wire(model, previous, "next", apply, "trigger");
            previous = apply;
        }

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel count = effectCount(model, POISON_REF, 200, 450);
        NodeModel setStacks = setFrom(model, "stacks", count, MemberNodes.RESULT, 400, 300);
        wire(model, tick, "next", setStacks, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- being hit (doc 33 §35): the half only the attacker had -------------------------------

    /**
     * {@code On Damaged → hurts / lastAmount / lastOrigin}, and an
     * {@code On Damage Incoming → (if guarding) Cancel Damage}.
     *
     * <p>The guard is a graph variable so a test can turn it on between two identical hits, which is
     * the only way to tell "the refusal worked" from "nothing was hit".
     */
    private static CompoundTag damageScript(boolean guarding) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel damaged =
                addEvent(model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ANY_DAMAGE, new Vector2f(0, 0));
        NodeModel amount = setFrom(model, "lastAmount", damaged, "amount", 300, 0);
        wire(model, damaged, "next", amount, "trigger");
        NodeModel origin = setFrom(model, "lastOrigin", damaged, "origin", 600, 0);
        wire(model, amount, "next", origin, "trigger");
        NodeModel attacker = setFrom(model, "lastAttacker", damaged, "attacker", 900, 0);
        wire(model, origin, "next", attacker, "trigger");

        NodeModel incoming = addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_DAMAGE_INCOMING, new Vector2f(0, 500));
        NodeModel offered = setFrom(model, "offered", incoming, "amount", 300, 500);
        wire(model, incoming, "next", offered, "trigger");
        if (guarding) {
            NodeModel cancel = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(600, 500));
            wire(model, offered, "next", cancel, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐⭐ <b>A body is told when the WORLD hits it</b> — Unreal's {@code OnTakeAnyDamage}, and the
     * event this project had no equivalent of at all.
     *
     * <p>⚠️⚠️ The damage here is dealt <b>by plain {@code hurt()}</b>, exactly as a zombie or a fall
     * would: nothing about this hit goes through an attack window, an effect or a node. That is the
     * whole point — {@code On Hit} fired only for our own windows and only on the attacker, so this
     * arrival used to reach no graph anywhere in the world.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyIsToldWhenTheWorldDamagesIt(GameTestHelper helper) {
        Fixture f = fixture(helper, damageScript(false));
        ticks(f.pig, 2);

        hurtBy(f, f.pig.level().damageSources().cactus(), 3f);

        assertTrue(helper, "the graph heard it", f.script.runner().variable("lastAmount") != null);
        assertEq(
                helper,
                "and was told the world did it",
                "VANILLA",
                f.script.runner().variable("lastOrigin"));
        assertTrue(helper, "with nobody to blame", f.script.runner().variable("lastAttacker") == null);
        assertTrue(helper, "and the before-moment ran too", f.script.runner().variable("offered") != null);
        helper.succeed();
    }

    /** One hit, with the graph given two ticks to hear it. */
    private static void hurtBy(Fixture f, net.minecraft.world.damagesource.DamageSource source, float amount) {
        f.pig.invulnerableTime = 0;
        ((net.minecraft.world.entity.LivingEntity) f.pig).hurt(source, amount);
        ticks(f.pig, 2);
    }

    /**
     * ⭐⭐ <b>And it can tell our own damage apart from the world's</b> — by the source alone, since
     * our hits are spelled with the same damage types as everybody else's.
     *
     * <p>⚠️ The SAME damage type both times: nothing but the {@code EsDamageSource} tells them apart.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyCanTellAnAuthoredHitFromTheWorlds(GameTestHelper helper) {
        Fixture f = fixture(helper, damageScript(false));
        ticks(f.pig, 2);

        var cactus = f.pig.level().damageSources().cactus();
        hurtBy(f, cactus, 1f);
        assertEq(helper, "the world's", "VANILLA", f.script.runner().variable("lastOrigin"));

        hurtBy(
                f,
                com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.builder(cactus.typeHolder())
                        .origin(com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.Origin.EFFECT)
                        .build(),
                1f);
        assertEq(helper, "ours", "EFFECT", f.script.runner().variable("lastOrigin"));

        hurtBy(f, cactus, 1f);
        assertEq(
                helper,
                "and the next one is the world's again",
                "VANILLA",
                f.script.runner().variable("lastOrigin"));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>"Already computed" is about ONE hit, and it is on the hit.</b>
     *
     * <p>A formula that has read this body's own armour hands Minecraft a final number, and the
     * incoming pipeline must let that one through untouched or the mitigations come off twice
     * (measured: nine damage against three armour arrived as 5.856 instead of 6). Other damage — thorns
     * reflected from inside that {@code hurt()}, a graph hitting a third body — has been computed by
     * nobody.
     *
     * <p>⚠️⚠️ And the level's {@code generic()} source is one shared instance: the per-thread context
     * this replaced compared sources by identity, so any generic damage arriving while ours was open
     * — a {@code /kill}, another mod's — was waved through as ours (doc 41 §2.4).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyTheHitWeComputedCountsAsComputed(GameTestHelper helper) {
        Fixture f = fixture(helper, damageScript(false));
        var generic = f.pig.level().damageSources().generic();
        var ours = com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.builder(generic.typeHolder())
                .origin(com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.Origin.EFFECT)
                .computed(true)
                .build();

        assertTrue(
                helper,
                "the hit we worked out is let through untouched",
                com.lowdragmc.entitystudio.runtime.combat.EsDamage.isComputed(ours));
        assertTrue(
                helper,
                "⚠️ and the level's own generic() is not, though it is the same type",
                !com.lowdragmc.entitystudio.runtime.combat.EsDamage.isComputed(generic));
        assertTrue(
                helper,
                "nor a hit of ours nobody worked out — Apply Damage's raw number",
                !com.lowdragmc.entitystudio.runtime.combat.EsDamage.isComputed(
                        com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.builder(generic.typeHolder())
                                .build()));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A graph can refuse the damage it is offered.</b>
     *
     * <p>⚠️⚠️ <b>Two bodies, one hit each, and only the graph differs</b> — the same script with and
     * without a {@code Cancel Damage} wired to it. Asserting the refused one alone would pass with
     * the whole feature deleted: "no damage" is also what a broken fixture, a wrong damage source
     * and an invulnerable pig all look like. The one that is <i>not</i> guarded is what makes the
     * other reading mean anything.
     *
     * <p>⚠️ And {@code On Damaged} must not have fired on the guarded one: a refusal that still ran
     * the after-the-fact reaction would play a hit animation for a hit that did not happen.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphCanRefuseTheDamageItIsOffered(GameTestHelper helper) {
        Fixture open = fixture(helper, damageScript(false));
        Fixture guarded = fixture(helper, damageScript(true));
        ticks(open.pig, 2);
        ticks(guarded.pig, 2);
        float openBefore = ((net.minecraft.world.entity.LivingEntity) open.pig).getHealth();
        float guardedBefore = ((net.minecraft.world.entity.LivingEntity) guarded.pig).getHealth();

        hurtBy(open, open.pig.level().damageSources().cactus(), 3f);
        hurtBy(guarded, guarded.pig.level().damageSources().cactus(), 3f);

        float openAfter = ((net.minecraft.world.entity.LivingEntity) open.pig).getHealth();
        assertTrue(
                helper,
                "the unguarded one took it: " + openBefore + " -> " + openAfter,
                openAfter < openBefore - 0.01f);
        assertEq(
                helper,
                "the guarded one did not",
                guardedBefore,
                ((net.minecraft.world.entity.LivingEntity) guarded.pig).getHealth(),
                0.001f);

        assertTrue(
                helper,
                "and its On Damaged never ran — the hit did not happen",
                guarded.script.runner().variable("lastAmount") == null);
        assertTrue(
                helper,
                "though its On Damage Incoming did, or nothing could have refused",
                guarded.script.runner().variable("offered") != null);
        helper.succeed();
    }

    /**
     * Two Sphere Overlap Actors, one centred on the body and one on a point the graph named.
     *
     * <pre>
     *   [begin] Sphere Overlap Actors(r) → here   |   Sphere Overlap Actors(r, at = away) → there
     * </pre>
     *
     * The same radius on both, so the only thing that can make the two answers differ is the pin.
     */
    private static CompoundTag overlapScript(org.joml.Vector3f away, float radius) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel here =
                addFunction(model, CollisionLibrary.class, "sphereOverlapActorsByChannel", new Vector2f(200, 0));
        setInputConstant(here, "sphereRadius", radius);
        wire(model, begin, "next", here, "trigger");
        NodeModel setHere = setFrom(model, "here", here, "actors", 500, 0);
        wire(model, here, "next", setHere, "trigger");

        NodeModel there =
                addFunction(model, CollisionLibrary.class, "sphereOverlapActorsByChannel", new Vector2f(800, 0));
        setInputConstant(there, "sphereRadius", radius);
        setInputConstant(there, "spherePos", new org.joml.Vector3f(away));
        wire(model, setHere, "next", there, "trigger");
        NodeModel setThere = setFrom(model, "there", there, "actors", 1100, 0);
        wire(model, there, "next", setThere, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The sphere can be somewhere the caster is not</b> — Unreal's {@code SpherePos}, which this
     * node shipped without.
     *
     * <p>⚠️⚠️ <b>Both directions are asserted, and neither alone is enough.</b> A pin that is read
     * but ignored leaves both spheres on the body; a pin that is always used leaves both at the
     * point. Only "the near one finds it and the far one does not, and the far one finds the other
     * and the near one does not" separates the three cases — so the victim is placed out of reach of
     * the body and the named point is placed on top of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverlapSphereCanBeCentredOnAPointRatherThanTheBody(GameTestHelper helper) {
        // one pig a block from the body, one well outside the radius below: each sphere has
        // something it must find and something it must not
        var beside = pig(helper, new BlockPos(2, 2, 1));
        var victim = pig(helper, new BlockPos(9, 2, 9));
        org.joml.Vector3f away =
                new org.joml.Vector3f((float) victim.getX(), (float) victim.getY(), (float) victim.getZ());

        Fixture f = fixture(helper, overlapScript(away, 2f));
        ticks(f.pig, 4);

        // ⚠️⚠️ "here" has to FIND something, and it did not use to: its only assertion was that it
        // found nothing, which a sphere sitting at the world's origin — where an unwired pin's (0,0,0)
        // put every one of them — passes as well as one on the body does.
        List<?> here = (List<?>) f.script.runner().variable("here");
        List<?> there = (List<?>) f.script.runner().variable("there");
        assertTrue(helper, "both answers were written", here != null && there != null);
        assertTrue(helper, "centred on the body, it finds the pig beside it: " + here, here.contains(beside));
        assertTrue(helper, "and not the one eight blocks off", !here.contains(victim));
        assertTrue(helper, "nor the body it is centred on: Ignore Self starts on", !here.contains(f.pig));
        assertTrue(helper, "⚠️ centred where the graph said, it finds that one: " + there, there.contains(victim));
        assertTrue(helper, "and not the one beside the body", !there.contains(beside));
        helper.succeed();
    }

    /**
     * <b>One</b> Apply Effect, asking for two stacks.
     *
     * <pre>
     *   [begin] Apply(poison, level 3, stacks 2)
     *   [tick]  Effect Stacks(poison) → stacks
     * </pre>
     */
    private static CompoundTag stacksPinScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel apply = applyToSelf(model, POISON_REF, 200, 0);
        setInputConstant(apply, "level", 3);
        setInputConstant(apply, "stacks", 2);
        wire(model, begin, "next", apply, "trigger");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel count = effectCount(model, POISON_REF, 200, 450);
        NodeModel setStacks = setFrom(model, "stacks", count, MemberNodes.RESULT, 400, 300);
        wire(model, tick, "next", setStacks, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The stacks pin reaches the spec</b> — Unreal's {@code Stacks} argument on
     * {@code ApplyGameplayEffectToTarget}.
     *
     * <p>⚠️ <b>One node.</b> {@link #theLevelScalesTheMagnitudeAndTheLimitCapsTheStack} reaches two
     * stacks by running three Apply nodes; this reaches the same two with one, which is the only
     * reading that says the pin was read at all. Both numbers are asserted because a pin that
     * silently delivered its type's zero would leave one stack and half the damage — and a zero here
     * is clamped up to one rather than refusing, so nothing would warn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theStacksPinAppliesSeveralStacksAtOnce(GameTestHelper helper) {
        Fixture f = fixture(helper, stacksPinScript());
        ticks(f.pig, 4);

        assertEq(
                helper,
                "two stacks from one application",
                2,
                ((Number) f.script.runner().variable("stacks")).intValue());
        assertEq(helper, "as one active effect", 1, f.system.effects().list().size());
        assertEq(helper, "worth both of them", 14f, f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * <b>Removal, both ways</b> — by the handle that came back, and by what the effect <i>is</i>.
     *
     * <pre>
     *   [begin] Apply(buff) → Apply(poison) → Remove Effect(poison's handle) → Remove Effects Matching(any(effect.poison))
     *   [tick]  Effect Stacks(poison) → stacks
     * </pre>
     *
     * ⚠️ The cure runs <b>after</b> the handle has already taken the poison off, so what it reports
     * is zero — which is the reading that separates "the query matched the poison" from "the query
     * matched everything", and the buff surviving both is the other half of the same question.
     *
     * <p>⚠️⚠️ <b>The buff goes on first, on purpose.</b> With the poison first it is also the first
     * entry in the body's list, so "took off the one it was handed" and "took off whatever was at
     * the front" are the same removal and no assertion here can tell them apart — a mutation survived
     * exactly that way. Second in, the handle has to be read for the right effect to come off.
     */
    private static CompoundTag removalScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel buff = applyToSelf(model, BUFF_REF, 200, 0);
        wire(model, begin, "next", buff, "trigger");

        NodeModel poison = applyToSelf(model, POISON_REF, 500, 0);
        wire(model, buff, "next", poison, "trigger");
        NodeModel setHandle = setFrom(model, "handle", poison, MemberNodes.RESULT, 700, -200);
        wire(model, poison, "next", setHandle, "trigger");

        NodeModel remove =
                addFunction(model, AbilitySystemComponent.class, "removeActiveGameplayEffect", new Vector2f(900, 0));
        // ⚠️ Wired, not typed: the handle is a number the graph was handed, and a test that typed a
        // literal 1 would pass for a node that ignored the pin and took off the first thing it found.
        wire(model, poison, MemberNodes.RESULT, remove, "handle");
        wire(model, setHandle, "next", remove, "trigger");
        NodeModel setRemoved = setFrom(model, "removed", remove, MemberNodes.RESULT, 1100, -200);
        wire(model, remove, "next", setRemoved, "trigger");

        NodeModel cure = addFunction(
                model, AbilitySystemComponent.class, "removeActiveEffectsMatchingQuery", new Vector2f(1300, 0));
        setInputConstant(cure, "query", "any(" + POISON_TAG + ")");
        wire(model, setRemoved, "next", cure, "trigger");
        NodeModel setCured = setFrom(model, "cured", cure, MemberNodes.RESULT, 1500, -200);
        wire(model, cure, "next", setCured, "trigger");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel count = effectCount(model, POISON_REF, 200, 450);
        NodeModel setStacks = setFrom(model, "stacks", count, MemberNodes.RESULT, 400, 300);
        wire(model, tick, "next", setStacks, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** As {@link #removalScript}, with the cure alone and no handle to take the poison off first. */
    private static CompoundTag cureScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel poison = applyToSelf(model, POISON_REF, 200, 0);
        wire(model, begin, "next", poison, "trigger");
        NodeModel buff = applyToSelf(model, BUFF_REF, 500, 0);
        wire(model, poison, "next", buff, "trigger");

        NodeModel cure = addFunction(
                model, AbilitySystemComponent.class, "removeActiveEffectsMatchingQuery", new Vector2f(800, 0));
        setInputConstant(cure, "query", "any(" + POISON_TAG + ")");
        wire(model, buff, "next", cure, "trigger");
        NodeModel setCured = setFrom(model, "cured", cure, MemberNodes.RESULT, 1000, -200);
        wire(model, cure, "next", setCured, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>Two bodies</b>: {@code Custom Script Event("strike", victim) → Apply Effect(by_attack_power) at
     * the entity the event was handed}.
     *
     * <p>The one graph shape that can tell the two roles apart, and therefore the only one that can
     * fail the question Unreal's {@code ToTarget}/{@code ToSelf} pair exists to answer.
     */
    private static CompoundTag strikeScript() {
        return strikeScript(BY_ATTACK_REF);
    }

    /** The same shape, naming whichever effect the test is about. */
    private static CompoundTag strikeScript(String effectRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        setOption(event, "name", STRIKE_EVENT);
        // ⚠️ The declaration, not just the name: the event's output pins ARE its parameters, so an
        // event declared with none has nothing to wire the victim out of.
        setOption(
                event,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param(
                        "victim",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.fromType(
                                net.minecraft.world.entity.Entity.class)))));

        NodeModel strike =
                addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToTarget", new Vector2f(300, 0));
        setInputConstant(strike, "gameplayEffectClass", effectRef);
        wire(model, event, EventParams.portId(0), strike, "targetEntity");
        wire(model, event, "next", strike, "trigger");
        NodeModel setApplied = setFrom(model, "applied", strike, MemberNodes.RESULT, 600, 0);
        wire(model, strike, "next", setApplied, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private record Fixture(
            net.minecraft.world.entity.Entity pig, ScriptComponent script, AbilitySystemComponent system) {}

    private static Fixture fixture(GameTestHelper helper) {
        return fixture(helper, script());
    }

    private static Fixture fixture(GameTestHelper helper, CompoundTag scriptTag) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? scriptTag : null), ref -> switch (ref) {
                    case DAMAGE_REF -> damageOne();
                    case BUFF_REF -> lastingBuff();
                    case POISON_REF -> poison();
                    case BY_ATTACK_REF -> byAttackPower();
                    case EXECUTION_REF -> damageByExecution();
                    case FIRE_STRIKE_REF -> fireStrike();
                    case IGNITE_REF -> ignite();
                    case MEND_REF -> mend();
                    default -> null;
                });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(
                pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class));
    }

    /** A second body with an ability system and no script — something to be hit. */
    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, null, root.getComponent(AbilitySystemComponent.class));
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    /**
     * <b>The reference finds the asset, and the node changes the right body.</b> A graph that names
     * an effect and does nothing is the failure this covers, and it looks identical to a graph that
     * was never run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectNamedInAGraphReachesTheBodyTheGraphIsOn(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "Begin Play applied it", applied(f.script.runner().variable("applied")));
        assertEq(helper, "and the body lost a health", 19f, f.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(
                helper,
                "which Get Attribute reads back",
                19f,
                ((Number) f.script.runner().variable("health")).floatValue(),
                EPS);
        helper.succeed();
    }

    /**
     * A <b>lasting</b> effect applies too, and holds its modifier rather than moving a base.
     *
     * <p>⚠️ The two halves are the whole difference between the durations: the instant one took a
     * health permanently, and this one raised a ceiling that will come back down when it expires —
     * without anything having to remember what the ceiling was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLastingEffectHoldsItsModifierRatherThanMovingABase(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "the instant one applied", applied(f.script.runner().variable("applied")));
        assertTrue(
                helper, "and so did the lasting one", applied(f.script.runner().variable("buffApplied")));
        assertEq(helper, "which raised the ceiling", 30f, f.system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "without touching its base", 20f, f.system.attributes().base(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "and it is on the body, as one active effect",
                1,
                f.system.effects().list().size());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A reference that names nothing is refused, and the graph can see that too.</b> Reporting
     * it as applied is the worst of the three outcomes: the graph carries on as though the damage
     * landed, and the only evidence is a number that did not move.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectReferenceThatNamesNothingIsRefused(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "the real one applied", applied(f.script.runner().variable("applied")));
        assertTrue(
                helper,
                "and the missing one did not",
                f.script.runner().variable("missingApplied") instanceof Number missing && missing.intValue() == -1);
        assertEq(
                helper,
                "so only one health was lost in the whole graph",
                19f,
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    /**
     * <b>The level pin reaches the magnitude, and a stack limit is a limit.</b>
     *
     * <p>Three things at once, and each of them is invisible without the other two: the magnitude is
     * nothing but the level, so {@code −3} says the number the graph typed arrived at the asset; the
     * effect stacks, so {@code −6} says the stack multiplied it; and the third application is
     * refused, so {@code −9} would say the limit did not hold.
     *
     * <p>⚠️ Held, not spent: the base is untouched and the current carries both stacks — which is
     * what makes a stack count something that can go back down.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLevelScalesTheMagnitudeAndTheLimitCapsTheStack(GameTestHelper helper) {
        Fixture f = fixture(helper, stackingScript());
        ticks(f.pig, 4);

        assertEq(helper, "two stacks, not three", 2, ((Number) f.script.runner().variable("stacks")).intValue());
        assertEq(helper, "as one active effect", 1, f.system.effects().list().size());
        assertEq(
                helper,
                "the level times the stacks came off the current",
                14f,
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        assertEq(helper, "and the base never moved", 20f, f.system.attributes().base(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * <b>A handle takes off exactly the effect it names</b>, and leaves the other one alone.
     *
     * <p>⚠️ The buff surviving is the assertion. "Remove" that removed everything would pass every
     * reading about the poison and be the worse bug of the two: a cure that also strips your buffs
     * looks like a balance complaint rather than a missing argument.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandleTakesOffExactlyThatEffect(GameTestHelper helper) {
        Fixture f = fixture(helper, removalScript());
        ticks(f.pig, 4);

        assertTrue(
                helper,
                "the handle found something to take off",
                Boolean.TRUE.equals(f.script.runner().variable("removed")));
        assertEq(
                helper,
                "and nothing answers to the poison any more",
                0,
                ((Number) f.script.runner().variable("stacks")).intValue());
        // ⚠️ Zero, because the handle had already taken it off — a cure that reported 1 here would
        // be matching something other than the effect's own asset tags.
        assertEq(
                helper,
                "so the cure after it found nothing left to cure",
                0,
                ((Number) f.script.runner().variable("cured")).intValue());
        assertEq(helper, "the buff is still on", 1, f.system.effects().list().size());
        assertEq(helper, "still holding its ceiling up", 30f, f.system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "and the health the poison was holding down came back",
                20f,
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    /**
     * <b>A cure takes off what matches its query and nothing else</b> — the antidote, as one node.
     *
     * <p>⚠️ Against the effect's own <b>asset</b> tags, which is what makes "cure poison" a statement
     * about which effects are poisons rather than about which bodies look poisoned.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCureTakesOffEveryEffectWhoseAssetTagsMatch(GameTestHelper helper) {
        Fixture f = fixture(helper, cureScript());
        ticks(f.pig, 4);

        assertEq(
                helper,
                "one effect matched the query",
                1,
                ((Number) f.script.runner().variable("cured")).intValue());
        assertEq(
                helper,
                "and the buff, which carries no such tag, stayed",
                1,
                f.system.effects().list().size());
        assertEq(helper, "with its ceiling still up", 30f, f.system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "and the poison's modifier gone from the health",
                20f,
                f.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Whose numbers the effect reads</b> — the question Unreal's {@code ToTarget} and
     * {@code ToSelf} exist to separate, and the one thing about {@code Apply Effect} that no
     * single-body test can fail.
     *
     * <p>The attacker's attack power is 7 and the victim's is 1, and the effect is "take the
     * <b>source's</b> attack power". Seven means the node treated the script's own body as the
     * source; one means it read the receiver's, which is the shape a node that only ever applied to
     * itself would grow into and the bug that would then make every scaling effect in the game read
     * the wrong stats — while still looking like it worked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSourceIsTheScriptsOwnBodyAndTheTargetIsWhoeverWasNamed(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript());
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 7f);
        victim.system.attributes().setBase(AttributeSets.ATTACK_POWER, 1f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertTrue(
                helper,
                "and the node says it applied",
                applied(attacker.script.runner().variable("applied")));
        assertEq(
                helper,
                "the victim lost the ATTACKER's attack power",
                13f,
                victim.system.attribute(AttributeSets.HEALTH),
                EPS);
        assertEq(
                helper,
                "and the attacker lost nothing at all",
                20f,
                attacker.system.attribute(AttributeSets.HEALTH),
                EPS);
        helper.succeed();
    }

    // ---- executions (M3a) ---------------------------------------------------------------------

    /**
     * ⭐ <b>M3a's exit gate: the number is computed, not written down.</b> Attack power 5 against
     * armour 2 takes 3 — and the only place the 3 exists is inside the formula.
     *
     * <p>⚠️⚠️ <b>Two bodies, for the reason the test above it gives.</b> An execution reads the
     * attacker on one side and the victim on the other, and on a single body those are the same
     * container — so a formula that read armour off the <i>attacker</i> would be right by accident
     * in every single-body test that could ever be written.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExecutionComputesTheHitFromBothBodiesNumbers(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        attacker.system.attributes().setBase(AttributeSets.ARMOR, 99f); // the attacker's armour is irrelevant
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        // ⚠️⚠️ Read off <b>Minecraft's</b> health, and that is the M3b claim: an execution's damage
        // goes through {@code hurt()}, so it is the health bar that moves, not a private number
        // beside it.
        //
        // ⚠️ As a <b>delta</b>, not "a pig has ten so it now has seven": nothing between the two
        // readings ticks the world, whereas the absolute is only right while no other test fixture
        // and no stray suffocation has touched this body first.
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        float victimHealth = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();
        assertEq(helper, "the pig really lost power minus its own armour", 3f, before - victimHealth, EPS);
        assertEq(
                helper, "and our reading mirrors it", victimHealth, victim.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and the attacker is untouched", 20f, attacker.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ Armour above the damage blocks it — and does not turn the hit into healing.
     *
     * <p>⚠️⚠️ <b>The victim starts hurt on purpose</b>: at full health the max-health clamp would
     * swallow a heal and this would pass on a formula that adds six. The mutation table proved it —
     * see the unit test of the same name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void armourOverTheDamageBlocksTheHitInTheWorldToo(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 3f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 9f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "the pig is no better and no worse",
                before,
                ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * <b>An execution's conditional effect is resolved through the library</b>, which is a different
     * path from the map a unit test hands the engine — the same gap that made {@code Apply Effect}
     * look broken for an asset whose name had a capital letter in it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExecutionsConditionalEffectIsFoundInTheLibrary(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(FIRE_STRIKE_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "the hit landed on the pig itself",
                5f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        assertTrue(
                helper,
                "and it set them alight",
                victim.system.ownedTags().hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ And the blocked hit brings nothing with it. This is the pair that makes the previous test
     * mean something: without it, a build that ignored {@code shouldTriggerConditionalEffects}
     * entirely would pass every other execution test in the project.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockedHitDoesNotSetThemAlight(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(FIRE_STRIKE_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 3f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 9f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(helper, "nothing landed", 20f, victim.system.attribute(AttributeSets.HEALTH), EPS);
        assertTrue(
                helper,
                "so nothing caught fire",
                !victim.system.ownedTags().hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>The meta attribute is never replicated and never persists.</b> {@code es:damage} is
     * a scratchpad inside one execution; a body left carrying one would send it to every client and
     * add it again the next time anything touched them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDamageScratchpadIsEmptyAgainAfterTheHit(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "the hit landed on the pig itself",
                5f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        assertEq(
                helper,
                "and the scratchpad is empty",
                0f,
                victim.system.attributes().base(AttributeSets.DAMAGE),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Two hits in the same tick both land.</b> Minecraft grants twenty ticks of
     * invulnerability after every hit so a sword cannot be spammed, and that rate limit belongs to
     * vanilla melee — a gameplay effect has its own (an ability's cooldown, an effect's period, an
     * attack window's re-hit time). Left on, the second hit is refused <b>silently</b>: {@code hurt}
     * returns false, no effect reports a failure, and a poison ticking faster than twice a second
     * simply does half of what it says.
     *
     * <p>⚠️ Three and not five: two hits have to leave the pig alive, or the second one is refused
     * for a different reason and this passes for the wrong one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoHitsInOneTickBothLandPastVanillasInvulnerability(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 3f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(
                helper,
                "the first strike went through",
                attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertTrue(helper, "and so did the second", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "both of them took three",
                6f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The hit is credited to whoever swung.</b> The amount landing is only half of what a
     * damage source is for: the other half is the attacker on it, which is what decides the death
     * message, the kill credit, the aggro and every {@code LivingDamageEvent} listener's idea of who
     * did this. A build that passed {@code null} there takes exactly the same health off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHitIsCreditedToWhoeverSwung(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 3f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        var source = ((net.minecraft.world.entity.LivingEntity) victim.pig).getLastDamageSource();
        assertTrue(helper, "the damage carried a source", source != null);
        assertTrue(helper, "and the attacker is the one on it", source != null && source.getEntity() == attacker.pig);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A hit does not overwrite our own ceiling.</b> Mirroring {@code getMaxHealth()} beside
     * {@code getHealth()} reads like finishing the method, and it silently replaces whatever
     * {@code es:max_health} anything else was holding — a boss phase, a buff, a counter — on every
     * single hit. That direction belongs to M3b-2, which watches vanilla's attribute rather than
     * sampling it mid-damage.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitDoesNotOverwriteOurOwnCeiling(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(EXECUTION_REF));
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 3f);
        victim.system.attributes().setBase(AttributeSets.MAX_HEALTH, 99f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "the ceiling is still the one we set",
                99f,
                victim.system.attribute(AttributeSets.MAX_HEALTH),
                EPS);
        helper.succeed();
    }

    /**
     * <b>The other half of the bridge.</b> {@code es:healing} is the same kind of scratchpad as
     * {@code es:damage} and goes out through {@code LivingEntity.heal}, so a regeneration effect
     * moves the health bar and anything watching for a heal sees one.
     *
     * <p>⚠️ The pig is hurt first on purpose: at full health Minecraft's own ceiling swallows the
     * heal, and a build that healed nothing at all would read exactly the same.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHealingScratchpadGoesOutThroughMinecraftsHeal(GameTestHelper helper) {
        Fixture attacker = fixture(helper, strikeScript(MEND_REF));
        Fixture victim = victim(helper);
        var body = (net.minecraft.world.entity.LivingEntity) victim.pig;
        body.setHealth(4f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the mend went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(helper, "the pig really got the health back", 8f, body.getHealth(), EPS);
        assertEq(helper, "and our reading mirrors it", 8f, victim.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(
                helper,
                "and the scratchpad is empty",
                0f,
                victim.system.attributes().base(AttributeSets.HEALING),
                EPS);
        helper.succeed();
    }
}
