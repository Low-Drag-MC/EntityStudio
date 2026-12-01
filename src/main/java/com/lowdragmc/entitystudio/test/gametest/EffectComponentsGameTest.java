package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.*;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantAbilities;
import com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantAbilities.AbilityGrant;
import com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantAbilities.RemovalPolicy;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>The effect components that act on the body</b> (doc 33 §26) — Grant Abilities, Block Ability Tags, Apply
 * Vanilla Mob Effect and UI Data, which used to be data nothing read — and the grants that go by themselves: Give
 * Ability And Activate Once, Set Remove Ability On End, and the spec's own tags, length and stacks.
 *
 * <p>Every "taken back" is read as the grant list, not as "the ability refuses to start": a grant left behind and
 * refused for another reason reads the same through the second, and a grant that outlives its effect is the failure
 * here.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectComponentsGameTest {

    private static final float EPS = 1e-4f;
    private static final String SWING = "estest:granted_swing";
    private static final String CAST = "estest:granted_cast";
    private static final String LOCAL = "estest:granted_local";
    private static final String GUARDED = "estest:granted_guarded";
    private static final String MARK_REF = "estest:granted_mark";
    private static final GameplayTag SWING_TAG = GameplayTag.of("ability.granted.swing");
    private static final GameplayTag STUNNED = GameplayTag.of("state.granted.stunned");
    private static final GameplayTag TOTEM = GameplayTag.of("buff.granted.totem");
    private static final GameplayTag HEAVY = GameplayTag.of("attack.granted.heavy");
    private static final String CURE = "estest:granted_cure";
    private static final GameplayTag POISON = GameplayTag.of("effect.granted.poison");
    private static final GameplayTag POISONED = GameplayTag.of("state.granted.poisoned");
    private static final GameplayTag SICK = GameplayTag.of("state.granted.sick");
    private static final GameplayTag CURED = GameplayTag.of("state.granted.cured");
    private static final String MARK_SET = "estest:granted_marks";
    private static final String MARKS = "estest:granted_runs";

    static {
        AttributeSets.register(AttributeSetDef.of(MARK_SET, AttributeDef.atLeast(MARKS, 0f, 0f)));
    }

    private EffectComponentsGameTest() {}

    // ---- what the tests are given ----

    /** {@code [Activate] → Apply(mark) → End}: runs and is done. */
    private static CompoundTag oneShot() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(200, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK_REF);
        wire(model, activate, "next", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(400, 0));
        wire(model, mark, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code [Activate] → Delay(0.5) → Apply(mark) → End}: runs for a while. */
    private static CompoundTag waits() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
        setInputConstant(wait, "duration", 0.5f);
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK_REF);
        wire(model, wait, "completed", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(600, 0));
        wire(model, mark, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code [Activate] → Remove Active Effects Matching Query(any(poison)) → Apply(mark) → End}: a cure. */
    private static CompoundTag cures() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel cure = addFunction(
                model, AbilitySystemComponent.class, "removeActiveEffectsMatchingQuery", new Vector2f(200, 0));
        setInputConstant(cure, "query", "any(" + POISON.name() + ")");
        wire(model, activate, "next", cure, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK_REF);
        wire(model, cure, "next", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(600, 0));
        wire(model, mark, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static AbilityDef ability(String ref) {
        return switch (ref) {
            case CURE ->
                AbilityDef.of(
                        CURE,
                        cures(),
                        AbilitySettings.NONE
                                .withTriggers(List.of(AbilityTrigger.onTagAdded(POISONED.name())))
                                .withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(
                                        NetExecutionPolicy.SERVER_ONLY)));
            case SWING ->
                AbilityDef.of(
                        SWING,
                        oneShot(),
                        AbilitySettings.of(GameplayTagContainer.of(SWING_TAG), null, null, null, null, "", ""));
            case CAST -> AbilityDef.of(CAST, waits());
            case LOCAL ->
                AbilityDef.of(
                        LOCAL,
                        oneShot(),
                        AbilitySettings.NONE.withNet(
                                AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.LOCAL_ONLY)));
            case GUARDED ->
                AbilityDef.of(
                        GUARDED,
                        oneShot(),
                        AbilitySettings.of(
                                GameplayTagContainer.EMPTY,
                                new GameplayTagRequirements(
                                        GameplayTagContainer.of(STUNNED), GameplayTagContainer.EMPTY, null),
                                null,
                                null,
                                null,
                                "",
                                ""));
            default -> null;
        };
    }

    private static EffectDef effect(String ref) {
        return MARK_REF.equals(ref) ? EffectDef.instant(MARK_REF, EffectModifier.of(MARKS, ModOp.ADD_BASE, 1f)) : null;
    }

    private record Fixture(LivingEntity pig, AbilitySystemComponent system) {
        float runs() {
            return system.attribute(MARKS);
        }

        /** How many grants of {@code ref} the body has. */
        long grants(String ref) {
            return system.abilities().stream()
                    .filter(spec -> spec.def().id().equals(AbilityDef.idOf(ref)))
                    .count();
        }

        AbilitySpec grant(String ref) {
            return system.abilityNamed(ref);
        }
    }

    private static Fixture fixture(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withAbilities(
                withEffects(clipLibrary(ref -> null, ref -> null), EffectComponentsGameTest::effect),
                EffectComponentsGameTest::ability);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
        });
        var fixture = new Fixture(pig, component.owner().getComponent(AbilitySystemComponent.class));
        ticks(fixture, 2);
        return fixture;
    }

    private static void ticks(Fixture f, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(f.pig);
        }
    }

    private static EffectDef granting(String id, RemovalPolicy policy, String ability, float level) {
        return EffectDef.builder(id)
                .lasting(30f)
                .component(new GrantAbilities(
                        List.of(new AbilityGrant(ability, EffectMagnitude.constant(level), -1, policy))))
                .build();
    }

    // ---- Grant Abilities ----

    /**
     * <b>An effect's abilities come with it and go as each grant's policy says</b> — Unreal's
     * {@code UAbilitiesGameplayEffectComponent}: granted at the level the grant works out, taken away at once, left
     * alone, or taken away once the run in progress ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectsAbilitiesGoAsEachGrantsPolicySays(GameTestHelper helper) {
        Fixture f = fixture(helper);

        int cancelled = f.system.applyEffect(
                EffectSpec.of(granting("estest:grant_cancel", RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY, SWING, 3f)), 0);
        assertEq(helper, "the effect granted the swing", 1L, f.grants(SWING));
        assertEq(helper, "at the level its grant works out", 3, f.grant(SWING).level());
        assertEq(
                helper,
                "and says it was the one that did",
                cancelled,
                f.grant(SWING).gameplayEffectHandle());
        assertTrue(
                helper, "which runs", f.system.tryActivateAbility(f.grant(SWING).handle()));
        assertEq(helper, "and ran", 1f, f.runs(), EPS);
        f.system.removeEffect(cancelled);
        assertEq(helper, "gone with the effect: Cancel Ability Immediately", 0L, f.grants(SWING));

        int kept = f.system.applyEffect(
                EffectSpec.of(granting("estest:grant_keep", RemovalPolicy.DO_NOTHING, SWING, 1f)), 0);
        f.system.removeEffect(kept);
        assertEq(helper, "left behind: Do Nothing", 1L, f.grants(SWING));
        f.system.clearAbility(f.grant(SWING).handle());

        int later = f.system.applyEffect(
                EffectSpec.of(granting("estest:grant_later", RemovalPolicy.REMOVE_ABILITY_ON_END, CAST, 1f)), 0);
        assertTrue(
                helper,
                "the cast starts",
                f.system.tryActivateAbility(f.grant(CAST).handle()));
        f.system.removeEffect(later);
        assertEq(helper, "Remove Ability On End leaves a running cast its grant", 1L, f.grants(CAST));
        assertTrue(
                helper,
                "and it is not started again meanwhile",
                !f.system.tryActivateAbility(f.grant(CAST).handle()));
        ticks(f, 14);
        assertEq(helper, "it finished its run", 2f, f.runs(), EPS);
        assertEq(helper, "and the grant went with the end", 0L, f.grants(CAST));
        helper.succeed();
    }

    /**
     * <b>An ability an effect grants with input tags is started by those keys</b> — a weapon buff giving a swing the
     * player can press, as an ability set's row binds one; a key it does not list starts nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityAnEffectGrantsStartsByItsInputTag(GameTestHelper helper) {
        Fixture f = fixture(helper);
        GameplayTag key = GameplayTag.of("input.estest_granted.swing");
        GameplayTag other = GameplayTag.of("input.estest_granted.other");
        EffectDef keyed = EffectDef.builder("estest:grant_keyed")
                .lasting(30f)
                .component(new GrantAbilities(
                        List.of(new AbilityGrant(SWING, null, -1, GameplayTagContainer.of(key), null))))
                .build();
        f.system.applyEffect(EffectSpec.of(keyed), 0);
        assertEq(helper, "the effect granted the swing", 1L, f.grants(SWING));
        assertTrue(
                helper,
                "answering to its key",
                f.grant(SWING).dynamicSpecSourceTags().hasTagExact(key));
        f.system.abilityInputTagPressed(other);
        f.system.abilityInputTagReleased(other);
        assertEq(helper, "a key it does not list starts nothing", 0f, f.runs(), EPS);
        f.system.abilityInputTagPressed(key);
        assertEq(helper, "⭐ its own key starts it", 1f, f.runs(), EPS);
        f.system.abilityInputTagReleased(key);
        helper.succeed();
    }

    /**
     * <b>A cure an effect granted, started by the tag a poison grants, takes the poison off as it lands</b> — a ward
     * gives the body a cure whose trigger is {@code state.poisoned}, and the cure runs inside the poison's own
     * application (doc 33 §26.7). The poison comes off whole — neither of its two tags held, the second of which it had
     * not granted yet when the cure ran — and never bites, though it bites on application: Unreal's first bite is next
     * tick, against a handle that names nothing by then.
     *
     * <p>On the real body's tag counts, which do not go below none: undone part-way, the poison once released the second
     * tag before holding it, and then held it for good.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantedCureTakesAPoisonOffAsItLands(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EffectDef ward = EffectDef.builder("estest:grant_ward")
                .lasting(30f)
                .component(new GrantAbilities(List.of(AbilityGrant.of(CURE))))
                .build();
        EffectDef poison = EffectDef.builder("estest:grant_poison")
                .lasting(5f)
                .every(1f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISON)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(POISONED, SICK)))
                .build();
        f.system.applyEffect(EffectSpec.of(ward), 0);
        assertEq(helper, "the ward granted the cure", 1L, f.grants(CURE));
        float health = f.system.attribute(AttributeSets.HEALTH);

        f.system.applyEffect(EffectSpec.of(poison), 0);

        assertEq(helper, "the cure ran, started by the poison's tag", 1f, f.runs(), EPS);
        assertEq(helper, "the poison is off", 0, f.system.getGameplayEffectCount("estest:grant_poison"));
        assertEq(helper, "and never bit", health, f.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "the tag that started the cure is not held", 0, f.system.tagCount(POISONED));
        assertEq(helper, "nor the one it had not granted yet when the cure ran", 0, f.system.tagCount(SICK));
        ticks(f, 30);
        assertEq(helper, "and nothing bites later either", health, f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * <b>A dormant effect's grants follow its policy, and waking grants once</b> — Unreal grants on
     * {@code OnInhibitionChanged(false)} and removes on {@code (true)} ({@code UAbilitiesGameplayEffectComponent}), and
     * never grants what this effect granted already ({@code GrantAbilities}). An effect that arrives dormant grants
     * nothing until it wakes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDormantEffectsGrantsGoAndWakingGrantsOnce(GameTestHelper helper) {
        Fixture f = fixture(helper);
        // reads the totem without minding it, so the totem landing asks it again and the answer stays the same
        EffectDef suspended = EffectDef.builder("estest:grant_suspended")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.of(STUNNED),
                                GameplayTagQuery.parse("anyOf(any(" + TOTEM.name() + "), none(" + TOTEM.name() + "))")),
                        null))
                .component(new GrantAbilities(List.of(AbilityGrant.of(SWING))))
                .build();

        f.system.addLooseTag(STUNNED);
        f.system.applyEffect(EffectSpec.of(suspended), 0);
        assertEq(helper, "arriving dormant grants nothing", 0L, f.grants(SWING));
        f.system.removeLooseTag(STUNNED);
        ticks(f, 1);
        assertEq(helper, "waking grants it", 1L, f.grants(SWING));
        f.system.addLooseTag(STUNNED);
        ticks(f, 1);
        assertEq(helper, "going dormant takes it back, as its policy says", 0L, f.grants(SWING));
        f.system.removeLooseTag(STUNNED);
        ticks(f, 1);
        f.system.addLooseTag(TOTEM); // a tag it reads: a second pass over the same awake effect
        ticks(f, 1);
        assertTrue(helper, "still awake", !f.system.active().getFirst().isInhibited());
        assertEq(helper, "and waking again grants it once, not twice", 1L, f.grants(SWING));
        helper.succeed();
    }

    // ---- Block Ability Tags ----

    /** <b>While the effect is awake, abilities it names are refused</b> — as by another ability's block — and not after. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectBlocksTheAbilitiesItNamesWhileItIsAwake(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int swing = f.system.grantAbility(ability(SWING), 1);
        EffectDef silence = EffectDef.builder("estest:silence")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(STUNNED), GameplayTagQuery.EMPTY),
                        null))
                .component(new EffectComponents.BlockAbilityTags(GameplayTagContainer.of(SWING_TAG)))
                .build();

        int handle = f.system.applyEffect(EffectSpec.of(silence), 0);
        assertEq(helper, "the swing is refused, and says why", "blocked by an effect", f.system.whyNotActivate(swing));
        assertTrue(helper, "so it does not start", !f.system.tryActivateAbility(swing));

        f.system.addLooseTag(STUNNED);
        ticks(f, 1);
        assertTrue(helper, "a dormant silence blocks nothing", f.system.canActivateAbility(swing));
        f.system.removeLooseTag(STUNNED);
        ticks(f, 1);
        assertTrue(helper, "awake again, it does", !f.system.canActivateAbility(swing));
        f.system.removeEffect(handle);
        assertTrue(helper, "and once it is gone the swing starts", f.system.tryActivateAbility(swing));
        helper.succeed();
    }

    // ---- Target Tag Requirements, answered as the tags move ----

    /**
     * <b>A tag requirement is answered as its tags move, the change announced, and nothing is left listening</b> —
     * Unreal binds the tags it reads as the effect goes on ({@code UTargetTagRequirementsGameplayEffectComponent}):
     * a stun puts it to sleep and a cure takes it off there and then, no tick between, each change marking the body for
     * its clients as a tick's change would; a tag it does not read marks nothing; and once it is off the body has as many
     * tag listeners as before.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagRequirementIsAnsweredAsItsTagsMoveAndAnnounced(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int listening = f.system.tagListenerCount();
        EffectDef ward = EffectDef.builder("estest:tag_ward")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(STUNNED), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.parse("any(" + CURED.name() + ")")))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .build();
        f.system.applyEffect(EffectSpec.of(ward), 0);
        assertTrue(helper, "it listens to what it reads", f.system.tagListenerCount() > listening);

        f.system.clearStateDirty();
        f.system.addLooseTag(TOTEM);
        assertTrue(
                helper,
                "a tag it does not read marks nothing — or what follows could not tell",
                !f.system.isStateDirty());
        f.system.addLooseTag(STUNNED);
        assertTrue(
                helper,
                "⭐ stunned: asleep there and then",
                f.system.active().getFirst().isInhibited());
        assertTrue(helper, "⭐ and the body marked for its clients", f.system.isStateDirty());

        f.system.clearStateDirty();
        f.system.addLooseTag(CURED);
        assertEq(helper, "⭐ cured: off there and then", 0, f.system.getGameplayEffectCount("estest:tag_ward"));
        assertTrue(helper, "⭐ and marked", f.system.isStateDirty());
        assertEq(helper, "⭐ nothing left listening", listening, f.system.tagListenerCount());
        helper.succeed();
    }

    // ---- grants that go by themselves ----

    /**
     * <b>Give Ability And Activate Once</b> — granted, run, and gone when the run ends (Unreal's
     * {@code GiveAbilityAndActivateOnce}); a grant that cannot start goes at once, and one the server cannot run is not
     * made.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityGivenToRunOnceRunsAndGoes(GameTestHelper helper) {
        Fixture f = fixture(helper);

        int once = f.system.giveAbilityAndActivateOnce(SWING, 1, -1);
        assertTrue(helper, "it was granted", once > 0);
        assertEq(helper, "and ran", 1f, f.runs(), EPS);
        assertEq(helper, "and, done, is gone", 0L, f.grants(SWING));

        int cast = f.system.giveAbilityAndActivateOnce(CAST, 1, -1);
        assertEq(helper, "a cast keeps its grant while it runs", 1L, f.grants(CAST));
        assertTrue(helper, "and is not started a second time", !f.system.tryActivateAbility(cast));
        ticks(f, 14);
        assertEq(helper, "it finished", 2f, f.runs(), EPS);
        assertEq(helper, "and went", 0L, f.grants(CAST));

        assertEq(
                helper,
                "one that cannot start now is not left granted",
                0,
                f.system.giveAbilityAndActivateOnce(GUARDED, 1, -1));
        assertEq(helper, "not even for a moment", 0L, f.grants(GUARDED));
        assertEq(
                helper,
                "one only a player's client runs is refused",
                0,
                f.system.giveAbilityAndActivateOnce(LOCAL, 1, -1));
        assertEq(helper, "and not granted", 0L, f.grants(LOCAL));
        helper.succeed();
    }

    /** <b>Set Remove Ability On End</b>: a grant not running goes at once; one running goes when it ends. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantMarkedToGoGoesWhenItStopsRunning(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int idle = f.system.grantAbility(ability(SWING), 1);
        f.system.setRemoveAbilityOnEnd(idle);
        assertEq(helper, "not running: gone at once", 0L, f.grants(SWING));

        int running = f.system.grantAbility(ability(CAST), 1);
        f.system.tryActivateAbility(running);
        f.system.setRemoveAbilityOnEnd(running);
        assertEq(helper, "running: kept for now", 1L, f.grants(CAST));
        ticks(f, 14);
        assertEq(helper, "gone once its run ended", 0L, f.grants(CAST));
        helper.succeed();
    }

    // ---- Apply Vanilla Mob Effect ----

    /**
     * <b>A vanilla potion effect beside a gameplay effect</b> — held as long as it, refreshed when its clock is, taken
     * back with it; a potion of another level drunk meanwhile is left alone. An instant effect gives an instantaneous one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVanillaEffectLastsAsLongAsItsGameplayEffect(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EffectDef slow = EffectDef.builder("estest:vanilla_slow")
                .lasting(3f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:slowness", 1))
                .build();

        int handle = f.system.applyEffect(EffectSpec.of(slow), 0);
        MobEffectInstance held = f.pig.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        assertTrue(helper, "vanilla's slowness is on", held != null && held.getAmplifier() == 1);
        assertTrue(helper, "for as long as the effect has left", Math.abs(held.getDuration() - 60) <= 1);

        ticks(f, 20);
        f.system.applyEffect(EffectSpec.of(slow), 0); // a second application refreshes the clock
        held = f.pig.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        assertTrue(
                helper,
                "refreshed with it: " + (held == null ? "none" : held.getDuration()),
                held != null && Math.abs(held.getDuration() - 60) <= 1);

        f.system.removeEffect(handle);
        assertTrue(helper, "and taken back with it", !f.pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN));

        EffectDef forever = EffectDef.builder("estest:vanilla_forever")
                .infinite()
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:slowness", 0))
                .build();
        int endless = f.system.applyEffect(EffectSpec.of(forever), 0);
        assertTrue(
                helper,
                "one that never runs out gives one that never does",
                f.pig.getEffect(MobEffects.MOVEMENT_SLOWDOWN).isInfiniteDuration());
        f.pig.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 3)); // a stronger potion drunk
        f.system.removeEffect(endless);
        assertTrue(
                helper,
                "a potion of another level is left alone",
                f.pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                        && f.pig.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() == 3);

        f.pig.setHealth(10f);
        f.system.applyEffect(
                EffectSpec.of(EffectDef.builder("estest:vanilla_heal")
                        .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:instant_health", 0))
                        .build()),
                0);
        assertTrue(
                helper, "an instant effect gives an instantaneous one: " + f.pig.getHealth(), f.pig.getHealth() > 10f);
        helper.succeed();
    }

    // ---- UI Data ----

    /** <b>What an effect says it is</b> — Get Gameplay Effect UI Data, Unreal's {@code GetGameplayEffectUIData}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectsUIDataIsWhatItSays(GameTestHelper helper) {
        EffectDef shown = EffectDef.builder("estest:shown")
                .lasting(5f)
                .component(new EffectComponents.UIData("effect.shown", "effect.shown.desc", "minecraft:textures/x.png"))
                .build();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets =
                withEffects(clipLibrary(ref -> null, ref -> null), ref -> "estest:shown".equals(ref) ? shown : null);
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), assets, root -> root.addComponent(new AbilitySystemComponent()));
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);

        EffectComponents.UIData data = system.getGameplayEffectUIData("estest:shown");
        assertEq(helper, "its name", "effect.shown", data.nameKey());
        assertEq(helper, "its description", "effect.shown.desc", data.descriptionKey());
        assertEq(helper, "its icon", "minecraft:textures/x.png", data.icon());
        assertEq(
                helper,
                "and nothing for an effect that is not there",
                EffectComponents.UIData.NONE,
                system.getGameplayEffectUIData("estest:not_there"));
        helper.succeed();
    }

    // ---- the spec's own tags, length and stacks ----

    /**
     * <b>A spec's own granted and asset tags, length and stacks</b> — Unreal's {@code AddGrantedTag(s)} /
     * {@code AddAssetTag(s)} / {@code GetGrantedTags} / {@code GetAssetTags} / {@code SetDuration} /
     * {@code SetStackCount(ToMax)} on the spec handle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpecCarriesItsOwnTagsLengthAndStacks(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EffectDef buff = EffectDef.builder("estest:spec_buff")
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 4)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(STUNNED)))
                .build();
        EffectSpec spec = EffectSpec.of(buff);
        AbilitySystemLibrary.addGrantedTag(spec, TOTEM);
        AbilitySystemLibrary.addAssetTags(spec, GameplayTagContainer.of(HEAVY));
        AbilitySystemLibrary.setDuration(spec, 1f);
        AbilitySystemLibrary.setStackCountToMax(spec);

        assertTrue(
                helper,
                "its granted tags are the effect's and its own",
                AbilitySystemLibrary.getGrantedTags(spec).hasTag(STUNNED)
                        && AbilitySystemLibrary.getGrantedTags(spec).hasTag(TOTEM));
        assertTrue(
                helper,
                "its asset tags carry what it was told",
                AbilitySystemLibrary.getAssetTags(spec).hasTag(HEAVY));
        int handle = f.system.applyEffect(spec, 0);
        assertTrue(helper, "on the body it grants its own tag", f.system.hasTag(TOTEM));
        assertEq(
                helper,
                "at the most stacks it allows",
                4,
                f.system.effects().byHandle(handle).stacks());
        ticks(f, 25);
        assertTrue(
                helper,
                "and it lasted as long as it was told, not as long as the asset says",
                f.system.effects().byHandle(handle) == null && !f.system.hasTag(TOTEM));
        helper.succeed();
    }
}
