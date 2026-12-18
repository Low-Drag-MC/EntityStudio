package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.*;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityActivateTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityCommitTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The activation API (doc 33 §35.28): whether an ability may start and why not, who hears it start, commit,
 * end and be refused, what may cancel it and what it blocks, and what a Java ability answers for itself. Each against
 * Unreal 5.8's {@code CanActivateAbility}, {@code DoesAbilitySatisfyTagRequirements}, {@code NotifyAbilityFailed},
 * {@code CancelAbility} and {@code ApplyAbilityBlockAndCancelTags}.
 *
 * <p>On ability systems in trees of their own ({@link AbilityCopies}): no entity, no world, nothing waits a tick.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityActivationApiGameTest {

    private static final GameplayTag FAIL_CAN_ACTIVATE = GameplayTag.of("test.api.fail.can_activate");
    private static final GameplayTag FAIL_COOLDOWN = GameplayTag.of("test.api.fail.cooldown");
    private static final GameplayTag FAIL_COST = GameplayTag.of("test.api.fail.cost");
    private static final GameplayTag FAIL_NETWORKING = GameplayTag.of("test.api.fail.networking");
    private static final GameplayTag FAIL_BLOCKED = GameplayTag.of("test.api.fail.blocked");
    private static final GameplayTag FAIL_MISSING = GameplayTag.of("test.api.fail.missing");

    private static final String COST = "estest:api_cost";
    private static final String COOLDOWN = "estest:api_cooldown";
    private static final GameplayTag COOLING = GameplayTag.of("test.api.cooling");
    private static final GameplayTag COOLING_LONG = GameplayTag.of("test.api.cooling.long");

    private AbilityActivationApiGameTest() {}

    // ---- fixtures ----

    /** A body of its own: the authority, steered here. */
    private static AbilitySystemComponent body() {
        AbilitySystemComponent system = loaded(ESGameTestHelpers.withStamina(new AbilitySystemComponent()));
        system.attributes().setBase(AttributeSets.STAMINA, 10f);
        return system;
    }

    /** An ability with these settings that does {@code body} as it starts. */
    private static AbilityDef ability(String name, AbilitySettings settings, Supplier<GameplayAbility> body) {
        return GameplayAbilities.register("estest:api_" + name, settings, body);
    }

    /** An ability that starts, and runs until something ends it. */
    private static AbilityDef idle(String name, AbilitySettings settings) {
        return ability(name, settings, () -> run -> {});
    }

    private static AbilitySettings tagged(String assetTags) {
        return AbilitySettings.of(GameplayTagContainer.parse(assetTags), null, null, null, null, "", "");
    }

    private static AbilitySettings perActor(AbilitySettings settings) {
        return settings.withNet(settings.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    /** The cost (5 stamina) and the cooldown (2 s of {@link #COOLING} and {@link #COOLING_LONG}) these tests pay. */
    private static void costAndCooldown() {
        GameplayEffects.register(
                EffectDef.instant(COST, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -5f)));
        GameplayEffects.register(EffectDef.builder(COOLDOWN)
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING, COOLING_LONG)))
                .build());
    }

    /**
     * {@code test} with Unreal's six failure tags set to this test's own — what a project naming its own in place of
     * the standard {@code ability.activate_fail.*} does — and the settings as they were afterwards. Our two more (an
     * interrupt window, a dead body) keep theirs: nothing here is refused for either.
     */
    private static void withFailTags(Runnable test) {
        GameplayTag canActivate = AbilitySystemSettings.activateFailCanActivateAbilityTag;
        GameplayTag cooldown = AbilitySystemSettings.activateFailCooldownTag;
        GameplayTag cost = AbilitySystemSettings.activateFailCostTag;
        GameplayTag networking = AbilitySystemSettings.activateFailNetworkingTag;
        GameplayTag blocked = AbilitySystemSettings.activateFailTagsBlockedTag;
        GameplayTag missing = AbilitySystemSettings.activateFailTagsMissingTag;
        AbilitySystemSettings.activateFailCanActivateAbilityTag = FAIL_CAN_ACTIVATE;
        AbilitySystemSettings.activateFailCooldownTag = FAIL_COOLDOWN;
        AbilitySystemSettings.activateFailCostTag = FAIL_COST;
        AbilitySystemSettings.activateFailNetworkingTag = FAIL_NETWORKING;
        AbilitySystemSettings.activateFailTagsBlockedTag = FAIL_BLOCKED;
        AbilitySystemSettings.activateFailTagsMissingTag = FAIL_MISSING;
        try {
            test.run();
        } finally {
            AbilitySystemSettings.activateFailCanActivateAbilityTag = canActivate;
            AbilitySystemSettings.activateFailCooldownTag = cooldown;
            AbilitySystemSettings.activateFailCostTag = cost;
            AbilitySystemSettings.activateFailNetworkingTag = networking;
            AbilitySystemSettings.activateFailTagsBlockedTag = blocked;
            AbilitySystemSettings.activateFailTagsMissingTag = missing;
        }
    }

    /**
     * {@code test} with Unreal's six failure tags switched off — Unreal's defaults, which set none — and the settings
     * as they were afterwards; our two more as for {@link #withFailTags}.
     */
    private static void withoutFailTags(Runnable test) {
        GameplayTag canActivate = AbilitySystemSettings.activateFailCanActivateAbilityTag;
        GameplayTag cooldown = AbilitySystemSettings.activateFailCooldownTag;
        GameplayTag cost = AbilitySystemSettings.activateFailCostTag;
        GameplayTag networking = AbilitySystemSettings.activateFailNetworkingTag;
        GameplayTag blocked = AbilitySystemSettings.activateFailTagsBlockedTag;
        GameplayTag missing = AbilitySystemSettings.activateFailTagsMissingTag;
        AbilitySystemSettings.activateFailCanActivateAbilityTag = null;
        AbilitySystemSettings.activateFailCooldownTag = null;
        AbilitySystemSettings.activateFailCostTag = null;
        AbilitySystemSettings.activateFailNetworkingTag = null;
        AbilitySystemSettings.activateFailTagsBlockedTag = null;
        AbilitySystemSettings.activateFailTagsMissingTag = null;
        try {
            test.run();
        } finally {
            AbilitySystemSettings.activateFailCanActivateAbilityTag = canActivate;
            AbilitySystemSettings.activateFailCooldownTag = cooldown;
            AbilitySystemSettings.activateFailCostTag = cost;
            AbilitySystemSettings.activateFailNetworkingTag = networking;
            AbilitySystemSettings.activateFailTagsBlockedTag = blocked;
            AbilitySystemSettings.activateFailTagsMissingTag = missing;
        }
    }

    /** What {@code system} says stops {@code handle}, as tags. */
    private static List<GameplayTag> why(
            AbilitySystemComponent system,
            int handle,
            @Nullable GameplayTagContainer source,
            @Nullable GameplayTagContainer target) {
        GameplayTagContainer why = new GameplayTagContainer();
        system.canActivateAbility(handle, source, target, why);
        return why.explicit();
    }

    private static List<GameplayTag> tags(GameplayTag... tags) {
        return List.of(tags);
    }

    private static GameplayTag tag(String name) {
        return GameplayTag.of(name);
    }

    // ---- A. the gates: why, as tags (UGameplayAbility::CanActivateAbility) ----

    /**
     * Each gate gives its failure tag and what stopped it: Unreal's {@code CheckCooldown}, its tag and the cooldown tags
     * the body holds; {@code CheckCost}, its tag alone. By default the tags are the standard
     * {@code ability.activate_fail.*}; with one switched off (Unreal's default, none set) a cooldown still names the
     * tags that hold it, and a cost names nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachGateGivesItsFailureTagAndWhatStoppedIt(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef spell = idle("spell", AbilitySettings.of(null, null, null, null, null, COST, COOLDOWN));
        AbilitySystemComponent standard = body();
        int standardHandle = standard.grantAbility(spell, 1);
        standard.addLooseTag(COOLING);
        assertEq(
                helper,
                "by default: the standard cooldown tag, and the cooldown tag held",
                tags(AbilitySystemSettings.ACTIVATE_FAIL_COOLDOWN, COOLING),
                why(standard, standardHandle, null, null));
        standard.removeLooseTag(COOLING);
        standard.attributes().setBase(AttributeSets.STAMINA, 2f);
        assertEq(
                helper,
                "by default: the standard cost tag",
                tags(AbilitySystemSettings.ACTIVATE_FAIL_COST),
                why(standard, standardHandle, null, null));
        GameplayTag cooldownWas = AbilitySystemSettings.activateFailCooldownTag;
        GameplayTag costWas = AbilitySystemSettings.activateFailCostTag;
        AbilitySystemSettings.activateFailCooldownTag = null;
        AbilitySystemSettings.activateFailCostTag = null;
        try {
            AbilitySystemComponent unset = body();
            int unsetHandle = unset.grantAbility(spell, 1);
            unset.addLooseTag(COOLING);
            assertEq(
                    helper,
                    "switched off: the cooldown tag held, and nothing else",
                    tags(COOLING),
                    why(unset, unsetHandle, null, null));
            unset.removeLooseTag(COOLING);
            unset.attributes().setBase(AttributeSets.STAMINA, 2f);
            assertEq(helper, "switched off: a cost names nothing", tags(), why(unset, unsetHandle, null, null));
            assertEq(helper, "and says why", "cannot afford the cost", unset.whyNotActivate(unsetHandle));
        } finally {
            AbilitySystemSettings.activateFailCooldownTag = cooldownWas;
            AbilitySystemSettings.activateFailCostTag = costWas;
        }
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(spell, 1);
            assertEq(helper, "it may start, and nothing is said", tags(), why(system, handle, null, null));
            system.addLooseTag(COOLING_LONG);
            assertEq(
                    helper,
                    "⭐ cooling down: its tag, then the cooldown tag held",
                    tags(FAIL_COOLDOWN, COOLING_LONG),
                    why(system, handle, null, null));
            assertEq(helper, "on cooldown", "on cooldown", system.whyNotActivate(handle));
            system.attributes().setBase(AttributeSets.STAMINA, 2f);
            assertEq(
                    helper,
                    "the cooldown is asked first, and stops there",
                    tags(FAIL_COOLDOWN, COOLING_LONG),
                    why(system, handle, null, null));
            system.removeLooseTag(COOLING_LONG);
            assertEq(helper, "⭐ cannot pay: the cost's tag alone", tags(FAIL_COST), why(system, handle, null, null));
        });
        helper.succeed();
    }

    /**
     * Every tag check is made, blocked before missing, as Unreal's {@code DoesAbilitySatisfyTagRequirements}: the body's
     * tags against Activation Blocked, an event's instigator and target
     * against theirs, then what each must hold; each kind adds its tag once, then what it found. It used to stop at the
     * first and name nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTagCheckIsMadeBlockedFirstThenMissing(GameTestHelper helper) {
        AbilitySettings settings = AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse("test.api.ready, test.api.armed"),
                                GameplayTagContainer.parse("test.api.stunned"),
                                null),
                        null,
                        null,
                        null,
                        "",
                        "")
                .withSourceRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.parse("test.api.team"),
                        GameplayTagContainer.parse("test.api.disguised"),
                        null))
                .withTargetRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.parse("test.api.exposed"), GameplayTagContainer.EMPTY, null));
        AbilityDef picky = idle("picky", settings);
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(picky, 1);
            system.addLooseTag(tag("test.api.stunned.hard"));
            system.addLooseTag(tag("test.api.ready"));
            GameplayTagContainer source = GameplayTagContainer.parse("test.api.disguised");
            GameplayTagContainer target = GameplayTagContainer.EMPTY;
            assertEq(
                    helper,
                    "⭐ the blocked first — each found under a blocked tag — then the missing",
                    tags(
                            FAIL_BLOCKED,
                            tag("test.api.stunned.hard"),
                            tag("test.api.disguised"),
                            FAIL_MISSING,
                            tag("test.api.armed"),
                            tag("test.api.team"),
                            tag("test.api.exposed")),
                    why(system, handle, source, target));
            GameplayEventData event = new GameplayEventData(
                    GameplayTag.of("test.api.ping"), null, null, 0f, source, target, null, null, null, null);
            assertEq(
                    helper,
                    "and the first found is what it says",
                    "tag requirements not met",
                    system.whyNotActivate(handle, event));
            system.removeLooseTag(tag("test.api.stunned.hard"));
            assertEq(
                    helper,
                    "the instigator's block found first once the body's is gone",
                    "the event's instigator does not meet its source tags",
                    system.whyNotActivate(handle, event));
            assertEq(
                    helper,
                    "by name, nothing of an event's is asked",
                    tags(FAIL_MISSING, tag("test.api.armed")),
                    why(system, handle, null, null));
        });
        helper.succeed();
    }

    /**
     * A block on a parent tag stops the child, and not the other way round: Unreal's {@code AreAbilityTagsBlocked},
     * "expand the passed in tags to get parents, not the blocked tags". Both of ours once asked it the other way round
     * (a running ability's blocks and an effect's alike), so blocking {@code ability.attack} let
     * {@code ability.attack.heavy} start, and blocking {@code ability.attack.heavy} stopped {@code ability.attack}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockOnAParentTagStopsTheChildAndNotTheOtherWayRound(GameTestHelper helper) {
        AbilityDef heavy = idle("heavy", tagged("test.api.attack.heavy"));
        AbilityDef plain = idle("plain", tagged("test.api.attack"));
        AbilityDef blocksParent = idle(
                "blocks_parent",
                AbilitySettings.of(null, null, null, null, GameplayTagContainer.parse("test.api.attack"), "", ""));
        AbilityDef blocksChild = idle(
                "blocks_child",
                AbilitySettings.of(
                        null, null, null, null, GameplayTagContainer.parse("test.api.attack.heavy"), "", ""));
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int heavyHandle = system.grantAbility(heavy, 1);
            int plainHandle = system.grantAbility(plain, 1);
            int parent = system.grantAbility(blocksParent, 1);
            int child = system.grantAbility(blocksChild, 1);

            assertTrue(helper, "one that blocks the parent tag runs", system.tryActivateAbility(parent));
            assertEq(
                    helper,
                    "⭐ the child is blocked, and named",
                    tags(FAIL_BLOCKED, tag("test.api.attack.heavy")),
                    why(system, heavyHandle, null, null));
            assertEq(helper, "by another ability", "blocked by another ability", system.whyNotActivate(heavyHandle));
            assertTrue(helper, "and the parent itself", !system.canActivateAbility(plainHandle));
            system.activation(parent).endAbility();

            assertTrue(helper, "one that blocks the child tag runs", system.tryActivateAbility(child));
            assertTrue(helper, "the child is blocked", !system.canActivateAbility(heavyHandle));
            assertEq(helper, "⭐ the parent is not", null, system.whyNotActivate(plainHandle));
            system.activation(child).endAbility();
            assertTrue(
                    helper,
                    "nothing is blocked once both ended",
                    system.getBlockedAbilityTags().isEmpty());

            EffectDef blockParent = EffectDef.builder("estest:api_block_parent")
                    .infinite()
                    .component(new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse("test.api.attack")))
                    .build();
            int effect = system.applyEffect(system.makeOutgoingSpec(blockParent, 1, null), 0);
            assertEq(
                    helper,
                    "an effect's block: the child is blocked",
                    "blocked by an effect",
                    system.whyNotActivate(heavyHandle));
            assertEq(
                    helper,
                    "and named",
                    tags(FAIL_BLOCKED, tag("test.api.attack.heavy")),
                    why(system, heavyHandle, null, null));
            system.removeEffect(effect);
            EffectDef blockChild = EffectDef.builder("estest:api_block_child")
                    .infinite()
                    .component(
                            new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse("test.api.attack.heavy")))
                    .build();
            system.applyEffect(system.makeOutgoingSpec(blockChild, 1, null), 0);
            assertTrue(helper, "an effect blocking the child stops the child", !system.canActivateAbility(heavyHandle));
            assertEq(helper, "⭐ and not the parent", null, system.whyNotActivate(plainHandle));
        });
        helper.succeed();
    }

    // ---- E. who hears a refusal (UAbilitySystemComponent::TryActivateAbility, InternalTryActivateAbility) ----

    /** Says no to every event, yes to every start: the event half of a refusal. */
    private static final class TurnsEventsDown implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            return false;
        }
    }

    /** Says no, with a tag of its own, while {@link #SAYS_NO} holds — and counts how often it was asked. */
    private static final class Picky implements GameplayAbility {
        static final AtomicInteger ASKED = new AtomicInteger();
        static boolean sayNo = true;

        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean canActivateAbility(AbilityActivation source, GameplayTagContainer relevantTags) {
            ASKED.incrementAndGet();
            if (sayNo) {
                relevantTags.add(SAYS_NO);
            }
            return !sayNo;
        }
    }

    private static final GameplayTag SAYS_NO = GameplayTag.of("test.api.says_no");

    /**
     * A refusal is told with why, where Unreal's {@code InternalTryActivateAbility} calls {@code NotifyAbilityFailed}:
     * the gates' tags, {@code ActivateFailCanActivateAbilityTag} standing in when nothing said (the user's activation
     * inhibited says nothing); the ability's own Can Activate's tag and its tags; an event turned down with nothing.
     * Handed the instance that answered (a Per Actor grant's own), and kept as the last refusal's tags
     * ({@code InternalTryActivateAbilityFailureTags}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRefusalIsToldWithWhyWhereUnrealTellsIt(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef costly = idle("costly", AbilitySettings.of(null, null, null, null, null, COST, ""));
        AbilityDef turnsDown = ability(
                "turns_down",
                perActor(AbilitySettings.triggeredBy(AbilityTrigger.onEvent("test.api.ping"))),
                TurnsEventsDown::new);
        AbilityDef picky = ability("picky_java", AbilitySettings.NONE, Picky::new);
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int costlyHandle = system.grantAbility(costly, 1);
            int turnsDownHandle = system.grantAbility(turnsDown, 1);
            int pickyHandle = system.grantAbility(picky, 1);
            List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
            Subscription stop = system.onAbilityFailed(told::add);

            system.attributes().setBase(AttributeSets.STAMINA, 2f);
            assertTrue(helper, "it cannot pay", !system.tryActivateAbility(costlyHandle));
            assertEq(helper, "told once", 1, told.size());
            assertEq(
                    helper,
                    "⭐ with the cost's tag",
                    tags(FAIL_COST),
                    told.get(0).failureReason().explicit());
            assertTrue(helper, "of its grant", told.get(0).spec() == system.ability(costlyHandle));
            assertEq(
                    helper,
                    "and kept as the last refusal's",
                    tags(FAIL_COST),
                    system.internalTryActivateAbilityFailureTags().explicit());

            system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of("test.api.ping")));
            assertEq(helper, "⭐ an event turned down is told", 2, told.size());
            assertEq(
                    helper,
                    "with nothing to say why",
                    tags(),
                    told.get(1).failureReason().explicit());
            assertTrue(
                    helper,
                    "handed the instance that answered — the grant's own",
                    told.get(1).ability() == system.primaryInstance(turnsDownHandle));

            Picky.sayNo = true;
            Picky.ASKED.set(0);
            assertTrue(helper, "its own answer is no", !system.tryActivateAbility(pickyHandle));
            assertEq(
                    helper,
                    "⭐ its Can Activate's tag, then its own",
                    tags(FAIL_CAN_ACTIVATE, SAYS_NO),
                    told.get(2).failureReason().explicit());
            assertEq(helper, "it says so", "its Can Activate Ability said no", system.whyNotActivate(pickyHandle));

            system.setUserAbilityActivationInhibited(true);
            assertTrue(helper, "inhibited, nothing starts", !system.tryActivateAbility(pickyHandle));
            assertEq(
                    helper,
                    "⭐ the stand-in tag, as nothing said why",
                    tags(FAIL_CAN_ACTIVATE),
                    told.get(3).failureReason().explicit());
            system.setUserAbilityActivationInhibited(false);

            stop.close();
            system.tryActivateAbility(costlyHandle);
            assertEq(helper, "one taken out hears nothing more", 4, told.size());
            Picky.sayNo = true;
        });
        helper.succeed();
    }

    /**
     * Asked of a copy that does not run it, it is told only when the networking tag is set, Unreal's own condition in
     * {@code InternalTryActivateAbility}: with Unreal's defaults these refusals are silent.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyThatDoesNotRunItToldOnlyWithTheNetworkingTag(GameTestHelper helper) {
        AbilityDef serverOnly = idle(
                "server_only",
                AbilitySettings.NONE.withNet(
                        AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_ONLY)));
        AbilitySystemComponent server = body();
        int handle = server.grantAbility(serverOnly, 1);
        Copy owner = loaded(new Copy(true));
        tell(server, owner);
        List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
        owner.onAbilityFailed(told::add);
        assertTrue(helper, "the owner has the grant", owner.ability(handle) != null);
        withoutFailTags(() -> {
            assertTrue(
                    helper,
                    "it is not the owner's to start",
                    !owner.internalTryActivateAbility(handle, PredictionKey.NONE, null));
            assertEq(helper, "⭐ and with no networking tag nobody is told", 0, told.size());
        });
        withFailTags(() -> {
            owner.internalTryActivateAbility(handle, PredictionKey.NONE, null);
            assertEq(helper, "⭐ with one, told", 1, told.size());
            assertEq(
                    helper,
                    "with that tag alone",
                    tags(FAIL_NETWORKING),
                    told.get(0).failureReason().explicit());
        });
        helper.succeed();
    }

    /**
     * A client asks the gates first, and is told why it sent nothing, as Unreal's {@code TryActivateAbility} on a client
     * for a server-run ability: the gates' own tags, and no stand-in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientAsksTheGatesFirstAndIsToldWhyItSentNothing(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef serverInitiated = idle(
                "server_initiated",
                AbilitySettings.of(null, null, null, null, null, "", COOLDOWN)
                        .withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)));
        AbilitySystemComponent server = body();
        int handle = server.grantAbility(serverInitiated, 1);
        AbilityCopies.Telling owner = loaded(ESGameTestHelpers.withStamina(new AbilityCopies.Telling()));
        tell(server, owner);
        List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
        owner.onAbilityFailed(told::add);
        withFailTags(() -> {
            owner.addLooseTag(COOLING);
            assertTrue(helper, "cooling down here, it is refused here", !owner.tryActivateAbility(handle));
            assertEq(helper, "and nothing was sent", List.of(), owner.told);
            assertEq(
                    helper,
                    "⭐ told with the gates' tags",
                    tags(FAIL_COOLDOWN, COOLING),
                    told.get(0).failureReason().explicit());
            owner.removeLooseTag(COOLING);
            owner.setUserAbilityActivationInhibited(true);
            assertTrue(helper, "inhibited here, it is refused here", !owner.tryActivateAbility(handle));
            assertEq(
                    helper,
                    "⭐ told with nothing — no stand-in for a gate that names nothing, unlike a start's",
                    tags(),
                    told.get(1).failureReason().explicit());
            owner.setUserAbilityActivationInhibited(false);
            assertTrue(helper, "off cooldown, it is sent", owner.tryActivateAbility(handle));
            assertEq(helper, "as a request with no key", List.of("try 0"), owner.told);
            assertEq(helper, "and nothing more told", 2, told.size());
        });
        helper.succeed();
    }

    /**
     * The server refusing a client says why on the server, and its client hears only that it failed, as Unreal's
     * {@code ClientActivateAbilityFailed} carries no reason; the grant is marked changed, as in Unreal's
     * {@code InternalServerTryActivateAbility}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerRefusingAClientSaysWhyOnTheServer(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef costly = idle("costly_remote", AbilitySettings.of(null, null, null, null, null, COST, ""));
        withFailTags(() -> {
            AbilityCopies.Answering server = loaded(new AbilityCopies.Answering());
            server.attributes().setBase(AttributeSets.STAMINA, 2f);
            int handle = server.grantAbility(costly, 1);
            List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
            List<AbilitySpec> changed = new ArrayList<>();
            server.onAbilityFailed(told::add);
            server.onAbilitySpecDirtied(changed::add);
            server.serverTryActivateAbility(handle, true, new PredictionKey(7, 0, false), null);
            assertEq(helper, "the client hears only that it failed", List.of("failed 7"), server.told);
            assertEq(
                    helper,
                    "⭐ the server says why",
                    tags(FAIL_COST),
                    told.get(0).failureReason().explicit());
            assertEq(helper, "and the grant is marked changed", List.of(server.ability(handle)), changed);
            assertTrue(helper, "its input let go of", !server.ability(handle).isInputPressed());
        });
        helper.succeed();
    }

    // ---- F. the user's activation inhibited (UAbilitySystemComponent::Get/SetUserAbilityActivationInhibited) ----

    /**
     * Inhibiting the user stops every start on this copy, and nothing else: by name, by tag, by an event; a run
     * already going runs on; set where nobody steers it does nothing; not counted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void inhibitingTheUserStopsEveryStartHereAndNothingElse(GameTestHelper helper) {
        AbilityDef swing = idle("inhibited_swing", tagged("test.api.inhibited"));
        AbilityDef onPing =
                idle("inhibited_on_ping", AbilitySettings.triggeredBy(AbilityTrigger.onEvent("test.api.ping")));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(swing, 1);
        system.grantAbility(onPing, 1);
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));
        AbilityActivation running = system.activation(handle);

        system.setUserAbilityActivationInhibited(true);
        assertTrue(helper, "inhibited", system.getUserAbilityActivationInhibited());
        assertEq(helper, "⭐ it says why", "the user's ability activation is inhibited", system.whyNotActivate(handle));
        assertTrue(helper, "not by name", !system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "not by tag",
                !system.tryActivateAbilitiesByTag(GameplayTagContainer.parse("test.api.inhibited"), true));
        assertEq(
                helper,
                "not by an event",
                0,
                system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of("test.api.ping"))));
        assertTrue(helper, "⭐ what runs runs on", !running.hasEnded());

        system.setUserAbilityActivationInhibited(true); // said, not counted
        system.setUserAbilityActivationInhibited(false);
        assertTrue(helper, "⭐ one lift lets it start again", system.tryActivateAbility(handle));

        AbilityCopies.Answering remote = loaded(new AbilityCopies.Answering());
        remote.setUserAbilityActivationInhibited(true);
        assertTrue(helper, "⭐ a copy nobody here steers ignores it", !remote.getUserAbilityActivationInhibited());
        helper.succeed();
    }

    // ---- D. what may cancel a run, and what it blocks (UGameplayAbility's CanBeCanceled to CancelAbility,
    // PreActivate, EndAbility) ----

    /** What each run of {@link Recorded} heard as it ended: whether it was cancelled. */
    private static final List<String> ENDS = new ArrayList<>();

    /** Makes itself uncancellable as it starts when {@link #STEADY} is in its name, and writes down how it ended. */
    private static final class Recorded implements GameplayAbility {
        private final String name;

        Recorded(String name) {
            this.name = name;
        }

        @Override
        public void onActivate(AbilityActivation run) {
            if (name.contains(STEADY)) {
                run.setCanBeCanceled(false);
            }
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.add(name + (cancelled ? " cancelled" : " ended"));
        }
    }

    private static final String STEADY = "steady";

    private static AbilityDef recorded(String name, AbilitySettings settings) {
        return ability(name, settings, () -> new Recorded(name));
    }

    /**
     * A run that made itself uncancellable runs on through every cancel: Unreal's {@code CancelAbility} does nothing
     * when {@code !CanBeCanceled()}. A cancel by tag, by grant, its own Cancel
     * Ability, a body dying. What is not a cancel ends it: End Ability, a revoke.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUncancellableRunRunsOnThroughEveryCancel(GameTestHelper helper) {
        ENDS.clear();
        AbilityDef steady = recorded("cancel_steady", tagged("test.api.steady"));
        AbilityDef loose = recorded("cancel_loose", tagged("test.api.steady"));
        AbilitySystemComponent system = body();
        int steadyHandle = system.grantAbility(steady, 1);
        int looseHandle = system.grantAbility(loose, 1);
        system.tryActivateAbility(steadyHandle);
        system.tryActivateAbility(looseHandle);
        AbilityActivation run = system.activation(steadyHandle);
        assertTrue(helper, "it may not be cancelled", !run.canBeCanceled());

        assertEq(
                helper,
                "⭐ a cancel by tag takes the other alone",
                1,
                system.cancelAbilitiesWithTags(GameplayTagContainer.parse("test.api.steady")));
        assertEq(helper, "which heard it was cancelled", List.of("cancel_loose cancelled"), ENDS);
        assertEq(helper, "by grant: nothing", 0, system.cancelAbilityHandle(steadyHandle));
        run.cancelAbility();
        assertTrue(helper, "⭐ its own Cancel Ability: nothing", !run.hasEnded());
        system.clearOnDeath();
        assertTrue(helper, "nor the teardown of a death", !run.hasEnded());
        system.endAbility(steadyHandle);
        assertEq(
                helper,
                "⭐ End Ability ends it, not cancelled",
                List.of("cancel_loose cancelled", "cancel_steady ended"),
                ENDS);

        system.tryActivateAbility(steadyHandle);
        system.revokeAbility(steadyHandle);
        assertEq(helper, "and a revoke ends it", "cancel_steady ended", ENDS.get(ENDS.size() - 1));
        helper.succeed();
    }

    /**
     * The other side's cancel is forced through, as Unreal's {@code ForceCancelAbilityDueToReplication}: "we do not
     * support 'server says ability was cancelled but client disagrees that it can be'". Made cancellable (told so), then
     * cancelled.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theOtherSidesCancelIsForcedThrough(GameTestHelper helper) {
        ENDS.clear();
        AbilityDef steady = recorded("forced_steady", AbilitySettings.NONE);
        AbilitySystemComponent server = body();
        int handle = server.grantAbility(steady, 1);
        AbilityCopies.Telling owner = loaded(ESGameTestHelpers.withStamina(new AbilityCopies.Telling()));
        tell(server, owner);
        List<String> changes = new ArrayList<>();
        owner.onAbilityCanBeCanceledChanged((tags, ability, can) -> changes.add(String.valueOf(can)));
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        AbilityActivation run = owner.activation(handle);
        assertEq(helper, "cancellable as it began, then not", List.of("true", "false"), changes);
        owner.remoteEndOrCancelAbility(handle, run.activationKey(), true);
        assertEq(helper, "⭐ the server's cancel ends it, cancelled", List.of("forced_steady cancelled"), ENDS);
        assertEq(
                helper,
                "made cancellable to be cancelled, and no longer as it ended",
                List.of("true", "false", "true", "false"),
                changes);
        assertEq(helper, "not told back", 1, owner.told.size());
        helper.succeed();
    }

    /**
     * A body switched off cancels what it may and ends the rest, as Unreal's {@code DestroyActiveState}: cancel, then
     * end what was left "because not all abilities CanBeCanceled()".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodySwitchedOffCancelsWhatItMayAndEndsTheRest(GameTestHelper helper) {
        ENDS.clear();
        AbilityDef steady = recorded("off_steady", AbilitySettings.NONE);
        AbilityDef loose = recorded("off_loose", AbilitySettings.NONE);
        AbilitySystemComponent system = body();
        int steadyHandle = system.grantAbility(steady, 1);
        int looseHandle = system.grantAbility(loose, 1);
        system.tryActivateAbility(steadyHandle);
        system.tryActivateAbility(looseHandle);
        system.setEnabled(false);
        assertEq(
                helper,
                "⭐ the cancellable cancelled, the other ended",
                List.of("off_steady ended", "off_loose cancelled"),
                ENDS.stream().sorted(Comparator.reverseOrder()).toList());
        assertTrue(
                helper,
                "nothing runs",
                !system.ability(steadyHandle).isActive()
                        && !system.ability(looseHandle).isActive());
        helper.succeed();
    }

    /**
     * <b>Whoever hears cancellability is told as Unreal tells it</b> — as a run is set up (yes, {@code PreActivate}), as
     * it changes ({@code SetCanBeCanceled}), and as it ends while still cancellable (no, {@code EndAbility}) — and not as
     * nothing changes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void cancellabilityIsToldAsItBeginsChangesAndEnds(GameTestHelper helper) {
        AbilityDef plain = idle("cancellability", tagged("test.api.cancellability"));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(plain, 1);
        List<String> changes = new ArrayList<>();
        List<AbilityActivation> told = new ArrayList<>();
        system.onAbilityCanBeCanceledChanged((tags, ability, can) -> {
            changes.add(tags.write() + " " + can);
            told.add(ability);
        });
        system.tryActivateAbility(handle);
        AbilityActivation run = system.activation(handle);
        run.setCanBeCanceled(true);
        run.setCanBeCanceled(false);
        run.setCanBeCanceled(true);
        run.endAbility();
        assertEq(
                helper,
                "⭐ begun, changed twice, ended — and not the change that was none",
                List.of(
                        "test.api.cancellability true", "test.api.cancellability false",
                        "test.api.cancellability true", "test.api.cancellability false"),
                changes);
        assertTrue(helper, "each of the run, with its asset tags", told.stream().allMatch(ability -> ability == run));
        changes.clear();
        system.tryActivateAbility(handle);
        system.activation(handle).setCanBeCanceled(false);
        system.activation(handle).endAbility();
        assertEq(helper, "ended already uncancellable: not told again", 2, changes.size());
        helper.succeed();
    }

    /**
     * A run's blocks go on before its cancel set runs: Unreal's {@code ApplyAbilityBlockAndCancelTags} blocks, then
     * cancels, so what a cancelled ability's On End starts is already blocked. Ours once cancelled first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsBlocksGoOnBeforeItsCancelSetRuns(GameTestHelper helper) {
        AbilityDef next = idle("blocked_next", tagged("test.api.next"));
        AtomicInteger nextStarted = new AtomicInteger();
        AbilitySystemComponent system = body();
        int nextHandle = system.grantAbility(next, 1);
        system.onAbilityActivated(run -> {
            if (run.spec().handle() == nextHandle) {
                nextStarted.incrementAndGet();
            }
        });
        AbilityDef old = ability("blocked_old", tagged("test.api.old"), () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void onEnd(AbilityActivation run, boolean cancelled) {
                run.system().tryActivateAbility(nextHandle); // what an interrupted swing chains into
            }
        });
        AbilityDef interrupter = idle(
                "blocked_interrupter",
                AbilitySettings.of(
                        null,
                        null,
                        null,
                        GameplayTagContainer.parse("test.api.old"),
                        GameplayTagContainer.parse("test.api.next"),
                        "",
                        ""));
        int oldHandle = system.grantAbility(old, 1);
        int interrupterHandle = system.grantAbility(interrupter, 1);
        system.tryActivateAbility(oldHandle);
        assertTrue(helper, "the interrupter starts", system.tryActivateAbility(interrupterHandle));
        assertTrue(
                helper, "and cancelled the old one", !system.ability(oldHandle).isActive());
        assertEq(helper, "⭐ whose On End could not start what the interrupter blocks", 0, nextStarted.get());
        helper.succeed();
    }

    /**
     * Set Should Block Other Abilities counts a run's blocks off and on: Unreal's {@code BlockedAbilityTags} is a count
     * ({@code BlockAbilitiesWithTags}). Two runs blocking one tag, one stopping leaves
     * it blocked; only while it runs; what it took off is not taken off again as it ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void setShouldBlockOtherAbilitiesCountsARunsBlocks(GameTestHelper helper) {
        AbilityDef blocker = idle(
                "count_blocker",
                AbilitySettings.of(null, null, null, null, GameplayTagContainer.parse("test.api.blocked"), "", ""));
        AbilityDef blocked = idle("count_blocked", tagged("test.api.blocked"));
        AbilitySystemComponent system = body();
        int blockerHandle = system.grantAbility(blocker, 1);
        int blockedHandle = system.grantAbility(blocked, 1);
        system.tryActivateAbility(blockerHandle);
        system.tryActivateAbility(blockerHandle);
        List<AbilityActivation> runs = system.activations(blockerHandle);
        assertEq(helper, "two runs", 2, runs.size());
        assertTrue(helper, "they block it", !system.canActivateAbility(blockedHandle));
        runs.get(0).setShouldBlockOtherAbilities(false);
        assertTrue(helper, "⭐ one stops: the other still blocks it", !system.canActivateAbility(blockedHandle));
        runs.get(1).setShouldBlockOtherAbilities(false);
        assertTrue(helper, "⭐ both stop: it may start", system.canActivateAbility(blockedHandle));
        runs.get(0).setShouldBlockOtherAbilities(true);
        assertTrue(helper, "one blocks again", !system.canActivateAbility(blockedHandle));
        runs.get(1).endAbility();
        assertTrue(
                helper,
                "⭐ the one that had stopped ends: nothing taken off twice",
                !system.canActivateAbility(blockedHandle));
        runs.get(0).endAbility();
        assertTrue(
                helper,
                "and once the other ends, nothing is blocked",
                system.getBlockedAbilityTags().isEmpty());
        runs.get(0).setShouldBlockOtherAbilities(false);
        runs.get(0).setShouldBlockOtherAbilities(true);
        assertTrue(
                helper,
                "⭐ not while it does not run",
                system.getBlockedAbilityTags().isEmpty());
        helper.succeed();
    }

    /**
     * One told not to block before its blocks go on never blocks, and leaves nothing behind. Ours, not Unreal's:
     * Unreal's {@code SetShouldBlockOtherAbilities} takes off what it never put on, then {@code PreActivate} puts it on,
     * and {@code EndAbility} never takes it off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneToldNotToBlockAsItStartsNeverBlocks(GameTestHelper helper) {
        AbilityDef blocker = idle(
                "early_blocker",
                AbilitySettings.of(null, null, null, null, GameplayTagContainer.parse("test.api.early"), "", ""));
        AbilityDef blocked = idle("early_blocked", tagged("test.api.early"));
        AbilitySystemComponent system = body();
        int blockerHandle = system.grantAbility(blocker, 1);
        int blockedHandle = system.grantAbility(blocked, 1);
        system.onAbilityActivated(run -> {
            if (run.spec().handle() == blockerHandle) {
                run.setShouldBlockOtherAbilities(false);
            }
        });
        system.tryActivateAbility(blockerHandle);
        assertTrue(helper, "⭐ it does not block", system.canActivateAbility(blockedHandle));
        system.activation(blockerHandle).endAbility();
        assertTrue(
                helper,
                "⭐ and nothing is left blocked, or owed",
                system.getBlockedAbilityTags().isEmpty());
        system.tryActivateAbility(blockedHandle);
        assertTrue(helper, "it starts", system.ability(blockedHandle).isActive());
        helper.succeed();
    }

    // ---- G. who hears what abilities do (UAbilitySystemComponent's AbilityActivatedCallbacks and the rest) ----

    /**
     * Who hears starts is told once the owned tags are on, before the blocks, the count and the body: Unreal's
     * {@code NotifyAbilityActivated} in {@code PreActivate}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whoHearsStartsIsToldBetweenTheOwnedTagsAndTheBlocks(GameTestHelper helper) {
        AtomicInteger bodies = new AtomicInteger();
        AbilityDef starting = ability(
                "heard_start",
                AbilitySettings.of(
                        null,
                        null,
                        GameplayTagContainer.parse("test.api.casting"),
                        null,
                        GameplayTagContainer.parse("test.api.later"),
                        "",
                        ""),
                () -> run -> bodies.incrementAndGet());
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(starting, 1);
        List<String> seen = new ArrayList<>();
        system.onAbilityActivated(run -> seen.add("owned " + system.hasTag(tag("test.api.casting"))
                + ", blocked " + system.areAbilityTagsBlocked(GameplayTagContainer.parse("test.api.later"))
                + ", counted " + run.spec().isActive() + ", ran " + bodies.get()
                + ", the run " + (run.spec().handle() == handle && !run.hasEnded())));
        system.tryActivateAbility(handle);
        assertEq(
                helper,
                "⭐ told between its tags and its blocks",
                List.of("owned true, blocked false, counted false, ran 0, the run true"),
                seen);
        assertTrue(
                helper,
                "which then went on",
                system.areAbilityTagsBlocked(GameplayTagContainer.parse("test.api.later")) && bodies.get() == 1);
        helper.succeed();
    }

    /**
     * Who hears ends is told last, once the run no longer counts: Unreal's {@code AbilityEndedCallbacks} and
     * {@code OnAbilityEnded} in {@code NotifyAbilityEnded}, after {@code ActiveCount--}, with whether it was cancelled and
     * {@code bReplicateEndAbility} false; not for a run whose grant went from inside its own end.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whoHearsEndsIsToldOnceTheRunNoLongerCounts(GameTestHelper helper) {
        AbilityDef plain = idle("heard_end", tagged("test.api.heard_end"));
        AbilityDef leaving = ability("heard_leaving", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void onEnd(AbilityActivation run, boolean cancelled) {
                run.system().revokeAbility(run.spec().handle()); // takes itself away on its way out
            }
        });
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(plain, 1);
        int leavingHandle = system.grantAbility(leaving, 1);
        List<String> ended = new ArrayList<>();
        List<AbilitySystemComponent.AbilityEndedData> data = new ArrayList<>();
        system.onAbilityEnded(run ->
                ended.add(run.spec().def().id() + " counted " + run.spec().isActive()));
        system.onAbilityEndedWithData(data::add);
        system.tryActivateAbility(handle);
        AbilityActivation first = system.activation(handle);
        first.endAbility();
        system.tryActivateAbility(handle);
        system.cancelAbilityHandle(handle);
        assertEq(
                helper,
                "⭐ told twice, no longer counted",
                List.of("estest:api_heard_end counted false", "estest:api_heard_end counted false"),
                ended);
        assertTrue(
                helper,
                "handed the run that ended",
                data.get(0).abilityThatEnded() == first && data.get(0).abilitySpecHandle() == handle);
        assertEq(
                helper,
                "⭐ whether each was cancelled",
                List.of(false, true),
                data.stream()
                        .map(AbilitySystemComponent.AbilityEndedData::wasCancelled)
                        .toList());
        assertEq(
                helper,
                "and never that it was told to the other side — Unreal's NotifyAbilityEnded passes false",
                List.of(false, false),
                data.stream()
                        .map(AbilitySystemComponent.AbilityEndedData::replicateEndAbility)
                        .toList());

        system.tryActivateAbility(leavingHandle);
        system.activation(leavingHandle).endAbility();
        assertEq(helper, "⭐ one whose grant went from inside its end is told to nobody", 2, ended.size());
        helper.succeed();
    }

    /**
     * A grant's changes are told on the authority where Unreal marks it dirty: given ({@code GiveAbility}), started
     * ({@code InternalTryActivateAbility}), a run ended ({@code NotifyAbilityEnded}), cancelled by grant
     * ({@code CancelAbilitySpec}); a client's copy is told nothing ({@code MarkAbilitySpecDirty}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantsChangesAreToldOnTheAuthority(GameTestHelper helper) {
        AbilityDef plain = idle("dirtied", AbilitySettings.NONE);
        AbilitySystemComponent system = body();
        List<String> changed = new ArrayList<>();
        system.onAbilitySpecDirtied(spec -> changed.add(spec.def().id() + (spec.isActive() ? " running" : " idle")));
        int handle = system.grantAbility(plain, 1);
        system.tryActivateAbility(handle);
        system.activation(handle).endAbility();
        system.cancelAbilityHandle(handle);
        assertEq(
                helper,
                "⭐ given, started, ended, cancelled by grant",
                List.of(
                        "estest:api_dirtied idle",
                        "estest:api_dirtied running",
                        "estest:api_dirtied idle",
                        "estest:api_dirtied idle"),
                changed);

        AbilityCopies.Telling owner = loaded(ESGameTestHelpers.withStamina(new AbilityCopies.Telling()));
        List<AbilitySpec> heard = new ArrayList<>();
        owner.onAbilitySpecDirtied(heard::add);
        tell(system, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        owner.activation(handle).endAbility();
        assertEq(helper, "⭐ a client's copy is told nothing", List.of(), heard);
        helper.succeed();
    }

    /**
     * A run's own end listeners are told once and let go: Unreal's {@code OnGameplayAbilityEnded} and
     * {@code OnGameplayAbilityEndedWithData}, broadcast and cleared in {@code EndAbility}. A Per Actor instance's next
     * run tells only those added for it. A cancel is told to the other side as a cancel, so its
     * end says it was not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsOwnEndListenersAreToldOnceAndLetGo(GameTestHelper helper) {
        AbilityDef kept = idle("own_end", perActor(AbilitySettings.NONE));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(kept, 1);
        system.tryActivateAbility(handle);
        AbilityActivation instance = system.activation(handle);
        List<String> heard = new ArrayList<>();
        instance.onGameplayAbilityEnded.add(run -> heard.add("ended " + run.hasEnded()));
        instance.onGameplayAbilityEndedWithData.add(
                data -> heard.add("data cancelled " + data.wasCancelled() + " told " + data.replicateEndAbility()));
        instance.endAbility();
        assertEq(helper, "⭐ told once it ended", List.of("ended true", "data cancelled false told true"), heard);
        system.tryActivateAbility(handle);
        assertTrue(helper, "the same instance runs again", system.activation(handle) == instance);
        instance.endAbility();
        assertEq(helper, "⭐ and the last run's listeners are not told of the next", 2, heard.size());
        system.tryActivateAbility(handle);
        instance.onGameplayAbilityEndedWithData.add(
                data -> heard.add("data cancelled " + data.wasCancelled() + " told " + data.replicateEndAbility()));
        instance.cancelAbility();
        assertEq(helper, "a cancel: not told as an end", "data cancelled true told false", heard.get(2));
        helper.succeed();
    }

    /**
     * Who hears commits is handed the run that committed, Unreal's {@code NotifyAbilityCommit(this)}; a partial commit
     * asked to tell tells before it checks, so even when the body cannot pay ({@code K2_CommitAbilityCooldown},
     * {@code K2_CommitAbilityCost}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whoHearsCommitsIsHandedTheRunThatCommitted(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef costly = idle("heard_commit", AbilitySettings.of(null, null, null, null, null, COST, ""));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(costly, 1);
        List<AbilityActivation> heard = new ArrayList<>();
        system.onAbilityCommitted(heard::add);
        system.tryActivateAbility(handle);
        AbilityActivation run = system.activation(handle);
        assertTrue(helper, "it commits", run.commitAbility());
        assertTrue(helper, "⭐ handed the run", heard.size() == 1 && heard.get(0) == run);
        system.attributes().setBase(AttributeSets.STAMINA, 2f);
        assertTrue(helper, "it cannot pay again", !run.commitAbilityCost(true));
        assertTrue(helper, "⭐ told all the same, before the check", heard.size() == 2 && heard.get(1) == run);
        assertTrue(helper, "a whole commit that cannot pay tells nobody", !run.commitAbility() && heard.size() == 2);
        helper.succeed();
    }

    // ---- I–K. what a Java ability answers for itself (UGameplayAbility's C++ virtuals) ----

    private static final GameplayTag CHARGING = GameplayTag.of("test.api.charging");

    /**
     * Its cooldown is a tag of its own rather than its effect's; it pays by a flag; its cooldown and cost are tags it puts
     * on — what a C++ ability overriding {@code GetCooldownTags}, {@code CheckCost}, {@code ApplyCooldown} and
     * {@code ApplyCost} does.
     */
    private static final class OwnEconomy implements GameplayAbility {
        static boolean broke;

        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public GameplayTagContainer getCooldownTags(AbilityActivation instance) {
            return GameplayTagContainer.of(CHARGING);
        }

        @Override
        public boolean checkCost(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
            // its own, then the built-in, as a C++ override asks Super
            return !broke && GameplayAbility.super.checkCost(instance, optionalRelevantTags);
        }

        @Override
        public void applyCooldown(AbilityActivation run) {
            run.system().addLooseTag(CHARGING);
        }

        @Override
        public void applyCost(AbilityActivation run) {
            run.system().addLooseTag(tag("test.api.paid"));
        }
    }

    /**
     * A Java ability's own cost and cooldown are what the gates and the commits ask, as Unreal's C++ virtuals, which a
     * Blueprint cannot override: the start's gates ask the instance that
     * answers for the grant, a commit asks the run, how long is left reads its own cooldown tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilitysOwnCostAndCooldownAreAsked(GameTestHelper helper) {
        OwnEconomy.broke = false;
        AbilityDef own = ability("own_economy", AbilitySettings.NONE, OwnEconomy::new);
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(own, 1);
            assertTrue(helper, "it starts", system.tryActivateAbility(handle));
            AbilityActivation run = system.activation(handle);
            assertTrue(helper, "and commits", run.commitAbility());
            assertTrue(
                    helper,
                    "⭐ by its own cooldown and cost",
                    system.hasTag(CHARGING) && system.hasTag(tag("test.api.paid")));
            run.endAbility();
            assertEq(
                    helper,
                    "⭐ its own cooldown tag stops it, and is named",
                    tags(FAIL_COOLDOWN, CHARGING),
                    why(system, handle, null, null));
            system.removeLooseTag(CHARGING);
            OwnEconomy.broke = true;
            assertEq(
                    helper,
                    "⭐ its own cost check says no — with no tag, as it never asked the built-in, as in Unreal",
                    tags(),
                    why(system, handle, null, null));
            assertEq(helper, "it says why", "cannot afford the cost", system.whyNotActivate(handle));
            assertTrue(helper, "and refuses", !system.tryActivateAbility(handle));
            assertEq(
                    helper,
                    "a start told with the stand-in, nothing else having said why",
                    tags(FAIL_CAN_ACTIVATE),
                    system.internalTryActivateAbilityFailureTags().explicit());
            OwnEconomy.broke = false;
            EffectDef charge = EffectDef.builder("estest:api_charge")
                    .lasting(3f)
                    .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(CHARGING)))
                    .build();
            system.applyEffect(system.makeOutgoingSpec(charge, 1, null), 0);
            assertEq(
                    helper,
                    "⭐ how long is left reads its own cooldown tags",
                    3f,
                    system.cooldownTimeRemaining(handle).remaining(),
                    1e-4f);
        });
        OwnEconomy.broke = false;
        helper.succeed();
    }

    /**
     * A Java ability says last whether it may start, as Unreal's {@code K2_CanActivateAbility} and a C++ override that
     * asks {@code Super} first: only once every built-in gate passed (the end of {@code CanActivateAbility}), so an
     * ability on cooldown is not asked at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilitySaysLastWhetherItMayStart(GameTestHelper helper) {
        costAndCooldown();
        AbilityDef picky =
                ability("picky_last", AbilitySettings.of(null, null, null, null, null, "", COOLDOWN), Picky::new);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(picky, 1);
        Picky.ASKED.set(0);
        Picky.sayNo = false;
        assertTrue(helper, "it says yes, and starts", system.tryActivateAbility(handle));
        assertEq(helper, "asked once", 1, Picky.ASKED.get());
        system.addLooseTag(COOLING);
        Picky.ASKED.set(0);
        assertTrue(helper, "cooling down, it is refused", !system.tryActivateAbility(handle));
        assertEq(helper, "⭐ without being asked", 0, Picky.ASKED.get());
        system.removeLooseTag(COOLING);
        Picky.sayNo = true;
        GameplayTagContainer why = new GameplayTagContainer();
        assertTrue(helper, "it says no", !system.canActivateAbility(handle, null, null, why));
        assertEq(
                helper,
                "its own tags, after the standard can-activate tag",
                tags(AbilitySystemSettings.ACTIVATE_FAIL_CAN_ACTIVATE, SAYS_NO),
                why.explicit());
        withoutFailTags(() -> {
            GameplayTagContainer bare = new GameplayTagContainer();
            assertTrue(helper, "it says no again", !system.canActivateAbility(handle, null, null, bare));
            assertEq(helper, "⭐ its own tags, with no failure tag set", tags(SAYS_NO), bare.explicit());
        });
        Picky.sayNo = true;
        helper.succeed();
    }

    /** Refuses whatever its tags say while {@code refuse} holds — a C++ {@code DoesAbilitySatisfyTagRequirements}. */
    private static final class OwnRules implements GameplayAbility {
        static boolean refuse;

        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean doesAbilitySatisfyTagRequirements(
                AbilityActivation source,
                @Nullable GameplayTagContainer sourceTags,
                @Nullable GameplayTagContainer targetTags,
                @Nullable GameplayTagContainer optionalRelevantTags) {
            return !refuse
                    && GameplayAbility.super.doesAbilitySatisfyTagRequirements(
                            source, sourceTags, targetTags, optionalRelevantTags);
        }
    }

    /**
     * A Java ability's own tag rules are asked by the gates and by Try Activate Abilities By Tag: Unreal's virtual
     * {@code DoesAbilitySatisfyTagRequirements}, which {@code GetActivatableGameplayAbilitySpecsByAllMatchingTags} asks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilitysOwnTagRulesAreAsked(GameTestHelper helper) {
        AbilityDef rules = ability("own_rules", tagged("test.api.ruled"), OwnRules::new);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(rules, 1);
        OwnRules.refuse = true;
        assertEq(
                helper,
                "⭐ refused by its own rule, said as one",
                "its own tag requirements are not met",
                system.whyNotActivate(handle));
        assertTrue(
                helper,
                "⭐ and not even tried by tag",
                !system.tryActivateAbilitiesByTag(GameplayTagContainer.parse("test.api.ruled"), true));
        assertEq(
                helper,
                "nor listed",
                List.of(),
                system.activatableAbilitiesWithAllTags(GameplayTagContainer.parse("test.api.ruled"), true));
        OwnRules.refuse = false;
        assertTrue(
                helper,
                "its rule lifted, it starts by tag",
                system.tryActivateAbilitiesByTag(GameplayTagContainer.parse("test.api.ruled"), true));
        helper.succeed();
    }

    /** A tag rule that breaks — a mod's bug. */
    private static final class BrokenRules implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean doesAbilitySatisfyTagRequirements(
                AbilityActivation source,
                @Nullable GameplayTagContainer sourceTags,
                @Nullable GameplayTagContainer targetTags,
                @Nullable GameplayTagContainer optionalRelevantTags) {
            throw new IllegalStateException("a tag rule that breaks");
        }
    }

    /**
     * A tag rule that throws leaves out its own grant, and no other: Try Activate Abilities By Tag asks each grant and
     * tries each one (Unreal's {@code GetActivatableGameplayAbilitySpecsByAllMatchingTags}, then
     * {@code TryActivateAbilitiesByTag}); a broken rule used to throw out of the filter before any grant was tried.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagRuleThatThrowsLeavesOutItsOwnGrantAlone(GameTestHelper helper) {
        AbilityDef broken = ability("broken_rules", tagged("test.api.shared_attack"), BrokenRules::new);
        AbilityDef sound = idle("sound_rules", tagged("test.api.shared_attack"));
        AbilitySystemComponent system = body();
        int brokenHandle = system.grantAbility(broken, 1);
        int soundHandle = system.grantAbility(sound, 1);
        GameplayTagContainer shared = GameplayTagContainer.parse("test.api.shared_attack");
        assertEq(
                helper,
                "⭐ the sound one is listed, the broken one left out",
                List.of(system.ability(soundHandle)),
                system.activatableAbilitiesWithAllTags(shared, true));
        assertTrue(
                helper,
                "⭐ and started by tag",
                system.tryActivateAbilitiesByTag(shared, true)
                        && system.ability(soundHandle).isActive()
                        && !system.ability(brokenHandle).isActive());
        helper.succeed();
    }

    // ---- H. waiting on another ability (AbilityTask_WaitAbilityActivate.cpp, AbilityTask_WaitAbilityCommit.cpp) ----

    /**
     * Wait Ability Activate hears the body start another, by its asset tags, with the filters of Unreal's
     * {@code OnAbilityActivate} in its order: one that has triggers is skipped unless asked for, whoever started it; With
     * / Without Tag, or the requirements in their place; a query; once by default.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void waitAbilityActivateHearsAnotherStartByItsTags(GameTestHelper helper) {
        AbilityDef waiter = idle("waiter", AbilitySettings.NONE);
        AbilityDef fire = idle("wait_fire", tagged("test.api.spell.fire"));
        AbilityDef frost = idle("wait_frost", tagged("test.api.spell.frost"));
        AbilityDef triggered = idle(
                "wait_triggered",
                tagged("test.api.spell.fire").withTriggers(List.of(AbilityTrigger.onEvent("test.api.ping"))));
        AbilitySystemComponent system = body();
        int waiterHandle = system.grantAbility(waiter, 1);
        int fireHandle = system.grantAbility(fire, 1);
        int frostHandle = system.grantAbility(frost, 1);
        int triggeredHandle = system.grantAbility(triggered, 1);
        system.tryActivateAbility(waiterHandle);
        AbilityActivation run = system.activation(waiterHandle);
        List<String> heard = new ArrayList<>();

        WaitAbilityActivateTask spells = WaitAbilityActivateTask.waitForAbilityActivate(
                run, tag("test.api.spell"), tag("test.api.spell.frost"), false, false);
        spells.onActivate.add(started ->
                heard.add("spells " + started.activatedAbility().spec().def().id()));
        run.beginTask(spells);
        system.tryActivateAbility(frostHandle);
        system.tryActivateAbility(triggeredHandle);
        system.tryActivateAbility(fireHandle);
        assertEq(
                helper,
                "⭐ a spell, not frost, not one with triggers though a key started it",
                List.of("spells estest:api_wait_fire"),
                heard);

        WaitAbilityActivateTask once = WaitAbilityActivateTask.waitForAbilityActivateWithTagRequirements(
                run,
                new GameplayTagRequirements(
                        GameplayTagContainer.parse("test.api.spell.frost"), GameplayTagContainer.EMPTY, null),
                true,
                true);
        once.onActivate.add(started ->
                heard.add("once " + started.activatedAbility().spec().def().id()));
        run.beginTask(once);
        system.tryActivateAbility(frostHandle);
        system.tryActivateAbility(frostHandle);
        assertEq(
                helper,
                "⭐ the requirements in place of the tags, and once",
                List.of("spells estest:api_wait_fire", "once estest:api_wait_frost"),
                heard);
        assertTrue(helper, "then it ended itself", !run.hasTask(once));

        WaitAbilityActivateTask query = WaitAbilityActivateTask.waitForAbilityActivateQuery(
                run, GameplayTagQuery.matchingAny(GameplayTagContainer.parse("test.api.spell.fire")), true, true);
        query.onActivate.add(started ->
                heard.add("query " + started.activatedAbility().spec().def().id()));
        run.beginTask(query);
        system.handleGameplayEvent(GameplayEventData.of(tag("test.api.ping")));
        assertEq(
                helper,
                "⭐ with triggered ones asked for, one an event started is heard",
                "query estest:api_wait_triggered",
                heard.get(heard.size() - 1));

        run.endAbility();
        system.tryActivateAbility(fireHandle);
        assertEq(helper, "⭐ nothing once the ability waiting has ended", 3, heard.size());
        helper.succeed();
    }

    /**
     * Wait For New Ability Commit hears the body commit another, and a partial commit that asked to tell (Unreal's
     * {@code OnAbilityCommit}); with Trigger Once it ends at the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void waitForNewAbilityCommitHearsAnotherCommit(GameTestHelper helper) {
        AbilityDef waiter = idle("commit_waiter", AbilitySettings.NONE);
        AbilityDef fire = idle(
                "commit_fire",
                tagged("test.api.spell.fire").withTriggers(List.of(AbilityTrigger.onEvent("test.api.ping"))));
        AbilityDef frost = idle("commit_frost", tagged("test.api.spell.frost"));
        AbilitySystemComponent system = body();
        int waiterHandle = system.grantAbility(waiter, 1);
        int fireHandle = system.grantAbility(fire, 1);
        int frostHandle = system.grantAbility(frost, 1);
        system.tryActivateAbility(waiterHandle);
        AbilityActivation run = system.activation(waiterHandle);
        List<String> heard = new ArrayList<>();
        WaitAbilityCommitTask spells = WaitAbilityCommitTask.waitForAbilityCommit(
                run, tag("test.api.spell"), tag("test.api.spell.frost"), false);
        spells.onCommit.add(committed ->
                heard.add("spells " + committed.activatedAbility().spec().def().id()));
        run.beginTask(spells);
        system.tryActivateAbility(frostHandle);
        system.activation(frostHandle).commitAbility();
        system.tryActivateAbility(fireHandle);
        system.activation(fireHandle).commitAbilityCooldown(true, false);
        assertEq(
                helper,
                "⭐ not frost; a triggered one is heard; a partial commit that told",
                List.of("spells estest:api_commit_fire"),
                heard);

        WaitAbilityCommitTask once = WaitAbilityCommitTask.waitForAbilityCommitQuery(
                run, GameplayTagQuery.matchingAny(GameplayTagContainer.parse("test.api.spell.frost")), true);
        once.onCommit.add(committed ->
                heard.add("once " + committed.activatedAbility().spec().def().id()));
        run.beginTask(once);
        system.activation(frostHandle).commitAbility();
        system.activation(frostHandle).commitAbility();
        assertEq(
                helper,
                "⭐ the query, once",
                List.of("spells estest:api_commit_fire", "once estest:api_commit_frost"),
                heard);
        helper.succeed();
    }

    /** The task nodes take Unreal's pins, the ability they wait in hidden as Unreal's {@code DefaultToSelf} is. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWaitTaskNodesTakeUnrealsPins(GameTestHelper helper) {
        var model = new EsAbilityGraph().graphModel;
        assertEq(
                helper,
                "Wait For Ability Activate",
                List.of("trigger", "withTag", "withoutTag", "includeTriggeredAbilities", "triggerOnce"),
                ScriptMembersGameTest.inputs(GraphAuthoring.addFunction(
                        model, WaitAbilityActivateTask.class, "waitForAbilityActivate", new Vector2f())));
        assertEq(
                helper,
                "with tag requirements",
                List.of("trigger", "tagRequirements", "includeTriggeredAbilities", "triggerOnce"),
                ScriptMembersGameTest.inputs(GraphAuthoring.addFunction(
                        model,
                        WaitAbilityActivateTask.class,
                        "waitForAbilityActivateWithTagRequirements",
                        new Vector2f())));
        assertEq(
                helper,
                "with a query",
                List.of("trigger", "query", "includeTriggeredAbilities", "triggerOnce"),
                ScriptMembersGameTest.inputs(GraphAuthoring.addFunction(
                        model, WaitAbilityActivateTask.class, "waitForAbilityActivateQuery", new Vector2f())));
        assertEq(
                helper,
                "Wait For New Ability Commit",
                List.of("trigger", "withTag", "withoutTag", "triggerOnce"),
                ScriptMembersGameTest.inputs(GraphAuthoring.addFunction(
                        model, WaitAbilityCommitTask.class, "waitForAbilityCommit", new Vector2f())));
        assertEq(
                helper,
                "and its query",
                List.of("trigger", "query", "triggerOnce"),
                ScriptMembersGameTest.inputs(GraphAuthoring.addFunction(
                        model, WaitAbilityCommitTask.class, "waitForAbilityCommitQuery", new Vector2f())));
        NodeModel answer = GraphAuthoring.addNode(model, EsAbilityGraphNodes.ReturnNode.class, new Vector2f());
        assertEq(
                helper,
                "⭐ the Return Node takes the tags Can Activate Ability gives back",
                List.of("trigger", "returnValue", EsAbilityGraphNodes.ReturnNode.RELEVANT_TAGS),
                ScriptMembersGameTest.inputs(answer));
        helper.succeed();
    }

    /**
     * <pre>
     *   [Can Activate Ability] → Return(answer, Relevant Tags = test.api.graph_says)      (no Return when answer is null)
     *   [Activate Ability]
     * </pre>
     */
    private static CompoundTag canActivateGraph(@Nullable Boolean answer) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel asked =
                GraphAuthoring.addNode(model, EsAbilityGraphNodes.CanActivateAbility.class, new Vector2f(0, 300));
        if (answer != null) {
            NodeModel returned =
                    GraphAuthoring.addNode(model, EsAbilityGraphNodes.ReturnNode.class, new Vector2f(300, 300));
            GraphAuthoring.setInputConstant(returned, "returnValue", answer);
            GraphAuthoring.setInputConstant(
                    returned, EsAbilityGraphNodes.ReturnNode.RELEVANT_TAGS, "test.api.graph_says");
            GraphAuthoring.wire(model, asked, "next", returned, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A graph's Can Activate Ability answers with its Return Node, as Unreal's {@code K2_CanActivateAbility}: false
     * refuses, with {@code ActivateFailCanActivateAbilityTag} and the Return
     * Node's Relevant Tags; a flow that answers nothing refuses; true starts it. A Per Execution grant is asked on an
     * instance kept for asking, made the first time; a Per Actor one on its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphsCanActivateAbilityAnswersWithItsReturnNode(GameTestHelper helper) {
        AbilityDef no = AbilityDef.of("estest:api_graph_no", canActivateGraph(false), AbilitySettings.NONE);
        AbilityDef silent = AbilityDef.of("estest:api_graph_silent", canActivateGraph(null), AbilitySettings.NONE);
        AbilityDef yes = AbilityDef.of("estest:api_graph_yes", canActivateGraph(true), AbilitySettings.NONE);
        AbilityDef keptNo =
                AbilityDef.of("estest:api_graph_kept_no", canActivateGraph(false), perActor(AbilitySettings.NONE));
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int noHandle = system.grantAbility(no, 1);
            int silentHandle = system.grantAbility(silent, 1);
            int yesHandle = system.grantAbility(yes, 1);
            int keptNoHandle = system.grantAbility(keptNo, 1);
            List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
            system.onAbilityFailed(told::add);

            assertTrue(helper, "its answer is no", !system.tryActivateAbility(noHandle));
            assertEq(
                    helper,
                    "⭐ told with Can Activate's tag and the Return Node's",
                    tags(FAIL_CAN_ACTIVATE, tag("test.api.graph_says")),
                    told.get(0).failureReason().explicit());
            assertTrue(
                    helper,
                    "asked on an instance kept for asking, not a run",
                    told.get(0).ability() != null
                            && system.activations(noHandle).isEmpty());
            assertEq(helper, "it says so", "its Can Activate Ability said no", system.whyNotActivate(noHandle));
            assertTrue(helper, "⭐ a flow that answers nothing refuses", !system.tryActivateAbility(silentHandle));
            assertTrue(helper, "⭐ yes starts it", system.tryActivateAbility(yesHandle));
            assertTrue(helper, "a Per Actor one is refused too", !system.tryActivateAbility(keptNoHandle));
            assertTrue(
                    helper,
                    "asked on its own instance",
                    told.get(told.size() - 1).ability() == system.primaryInstance(keptNoHandle));
        });
        helper.succeed();
    }

    // ---- edge cases (doc 33 §35.30) ----

    /**
     * A wait for another ability goes with its run, by each of the two things that keep it from hearing after: the
     * run's end lets the task go, so a Per Actor waiter's next run does not hear for the last one (its instance runs
     * again, and would broadcast); and while the run's tasks are being let go, one still listening does not broadcast,
     * as Unreal's {@code ShouldBroadcastAbilityTaskDelegates} ({@code IsActive()}) refuses once {@code bIsActive} is off
     * and {@code EndAbility} ends the tasks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitForAnotherAbilityGoesWithItsRun(GameTestHelper helper) {
        AbilityDef waiter = idle("going_waiter", perActor(AbilitySettings.NONE));
        AbilityDef fire = idle("going_fire", tagged("test.api.spell.fire"));
        AbilitySystemComponent system = body();
        int waiterHandle = system.grantAbility(waiter, 1);
        int fireHandle = system.grantAbility(fire, 1);
        List<String> heard = new ArrayList<>();

        system.tryActivateAbility(waiterHandle);
        AbilityActivation instance = system.activation(waiterHandle);
        WaitAbilityActivateTask first =
                WaitAbilityActivateTask.waitForAbilityActivate(instance, null, null, false, false);
        first.onActivate.add(started -> heard.add("activate, first run"));
        instance.beginTask(first);
        WaitAbilityCommitTask commits = WaitAbilityCommitTask.waitForAbilityCommit(instance, null, null, false);
        commits.onCommit.add(committed -> heard.add("commit, first run"));
        instance.beginTask(commits);
        instance.endAbility();
        system.tryActivateAbility(waiterHandle);
        assertTrue(helper, "the same instance runs again", system.activation(waiterHandle) == instance);
        system.tryActivateAbility(fireHandle);
        system.activation(fireHandle).commitAbility();
        assertEq(helper, "⭐ the last run's waits heard nothing of this run's", List.of(), heard);

        // what a task let go of first sets off reaches one still listening: a start, as the run's tasks go
        instance.beginTask(() -> system.tryActivateAbility(fireHandle));
        WaitAbilityActivateTask second =
                WaitAbilityActivateTask.waitForAbilityActivate(instance, null, null, false, false);
        second.onActivate.add(started -> heard.add("activate, while letting go"));
        instance.beginTask(second);
        int fireRuns = system.activations(fireHandle).size();
        instance.endAbility();
        assertEq(
                helper,
                "the start went through",
                fireRuns + 1,
                system.activations(fireHandle).size());
        assertEq(helper, "⭐ and the wait still listening did not broadcast it", List.of(), heard);
        helper.succeed();
    }

    /**
     * Every cancel passes an uncancellable run by: the cancel set of an ability starting, an effect's Cancel Ability
     * Tags, an Owned Tag Present trigger whose tag went (Unreal's {@code MonitoredTagChanged} calling
     * {@code CancelAbilitySpec}); and that last marks its grant changed whether or not it ran, as Unreal's
     * {@code CancelAbilitySpec} always does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyCancelPassesAnUncancellableRunBy(GameTestHelper helper) {
        ENDS.clear();
        AbilityDef steady = recorded(
                "present_steady",
                tagged("test.api.steady2").withTriggers(List.of(AbilityTrigger.whileTagPresent("test.api.present"))));
        AbilityDef instant = ability(
                "present_instant",
                AbilitySettings.triggeredBy(AbilityTrigger.whileTagPresent("test.api.present2")),
                () -> run -> run.endAbility());
        AbilityDef canceller = idle(
                "present_canceller",
                AbilitySettings.of(null, null, null, GameplayTagContainer.parse("test.api.steady2"), null, "", ""));
        AbilitySystemComponent system = body();
        int steadyHandle = system.grantAbility(steady, 1);
        int instantHandle = system.grantAbility(instant, 1);
        int cancellerHandle = system.grantAbility(canceller, 1);
        system.addLooseTag(tag("test.api.present"));
        AbilityActivation run = system.activation(steadyHandle);
        assertTrue(helper, "its tag started it, and it made itself uncancellable", run != null && !run.canBeCanceled());

        system.tryActivateAbility(cancellerHandle);
        assertTrue(helper, "⭐ an ability's cancel set passes it by", !run.hasEnded());
        EffectDef cancels = EffectDef.builder("estest:api_cancels_steady")
                .infinite()
                .component(new EffectComponents.CancelAbilityTags(GameplayTagContainer.parse("test.api.steady2")))
                .build();
        system.applyEffect(system.makeOutgoingSpec(cancels, 1, null), 0);
        assertTrue(helper, "⭐ so does an effect's Cancel Ability Tags", !run.hasEnded());
        List<AbilitySpec> changed = new ArrayList<>();
        system.onAbilitySpecDirtied(changed::add);
        system.removeLooseTag(tag("test.api.present"));
        assertTrue(helper, "⭐ and its own tag going", !run.hasEnded());
        assertEq(helper, "which marks its grant changed", List.of(system.ability(steadyHandle)), changed);
        assertEq(helper, "nothing ended", List.of(), ENDS);

        system.addLooseTag(tag("test.api.present2"));
        assertTrue(
                helper,
                "one that ends itself at once is idle while its tag holds",
                !system.ability(instantHandle).isActive());
        changed.clear();
        system.removeLooseTag(tag("test.api.present2"));
        assertEq(
                helper,
                "⭐ its tag going marks its grant changed all the same",
                List.of(system.ability(instantHandle)),
                changed);
        helper.succeed();
    }

    /**
     * What is not a cancel ends an uncancellable run: End Ability by grant or by the run asked to end as cancelled
     * (Java's {@code end(true)}, which does not ask), a retrigger ({@code InternalTryActivateAbility}), and the server
     * refusing what its client predicted ({@code ClientActivateAbilityFailed}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsNotACancelEndsAnUncancellableRun(GameTestHelper helper) {
        ENDS.clear();
        AbilitySettings kept = perActor(AbilitySettings.NONE);
        AbilityDef steady = recorded("bypass_steady", kept.withNet(kept.net().withRetriggerInstancedAbility(true)));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(steady, 1);
        system.tryActivateAbility(handle);
        system.endAbility(handle, true);
        system.tryActivateAbility(handle);
        system.activation(handle).end(true);
        system.tryActivateAbility(handle);
        system.tryActivateAbility(handle);
        assertEq(
                helper,
                "⭐ ended as cancelled twice without being asked, then ended by its retrigger",
                List.of("bypass_steady cancelled", "bypass_steady cancelled", "bypass_steady ended"),
                ENDS);
        assertTrue(helper, "and running again", system.ability(handle).isActive());
        system.endAbility(handle);

        ENDS.clear();
        AbilityDef predicted = recorded("refused_steady", AbilitySettings.NONE);
        int predictedHandle = system.grantAbility(predicted, 1);
        AbilityCopies.Telling owner = loaded(ESGameTestHelpers.withStamina(new AbilityCopies.Telling()));
        tell(system, owner);
        owner.tryActivateAbility(predictedHandle);
        AbilityActivation run = owner.activation(predictedHandle);
        assertTrue(helper, "predicted, and uncancellable", run != null && !run.canBeCanceled());
        owner.clientActivateAbilityFailed(predictedHandle, run.activationKey().current());
        assertEq(helper, "⭐ the server's refusal ends it", List.of("refused_steady ended"), ENDS);
        helper.succeed();
    }

    /** Which Activated and Ended the ability system tells, and the instance's own end, for the abandon tests. */
    private static final List<String> TOLD = new ArrayList<>();

    /** Switches its own ability system off as it ends — what a cancel set off by another's start can do. */
    private static final class SwitchesOffAsItEnds implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            run.system().setEnabled(false);
        }
    }

    /**
     * A run given up on as it is set up is told ended, and lets go of its blocks. Its block set goes on before its
     * cancel set, and the cancelled one switches the body off before it counts: whoever was told it began
     * is told it ended, its own ended listeners once (its end told to the other side, not cancelled), and nothing it
     * blocked stays blocked. Ours: Unreal never gives up a run part-way through {@code PreActivate}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunGivenUpAsItIsSetUpIsToldAndLetsGoOfItsBlocks(GameTestHelper helper) {
        TOLD.clear();
        AbilityDef setUp = idle(
                "given_up",
                perActor(AbilitySettings.of(
                        null,
                        null,
                        null,
                        GameplayTagContainer.parse("test.api.switching"),
                        GameplayTagContainer.parse("test.api.later_x"),
                        "",
                        "")));
        AbilityDef switching = ability("switches_off", tagged("test.api.switching"), SwitchesOffAsItEnds::new);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(setUp, 1);
        int switchingHandle = system.grantAbility(switching, 1);
        system.onAbilityActivated(
                run -> TOLD.add("activated " + run.spec().def().id()));
        system.onAbilityEnded(run -> TOLD.add("ended " + run.spec().def().id()));
        AbilityActivation instance = system.primaryInstance(handle);
        instance.onGameplayAbilityEnded.add(run -> TOLD.add("its own end"));
        instance.onGameplayAbilityEndedWithData.add(data ->
                TOLD.add("its own end, told " + data.replicateEndAbility() + ", cancelled " + data.wasCancelled()));
        system.tryActivateAbility(switchingHandle);
        TOLD.clear();
        system.tryActivateAbility(handle);
        assertEq(
                helper,
                "⭐ begun, given up on — each told once",
                List.of(
                        "activated estest:api_given_up",
                        "ended estest:api_switches_off",
                        "its own end",
                        "its own end, told true, cancelled false",
                        "ended estest:api_given_up"),
                TOLD);
        assertTrue(
                helper,
                "⭐ nothing it blocked stays blocked",
                system.getBlockedAbilityTags().isEmpty());
        assertTrue(helper, "and it does not run", !system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * One given up on before anybody was told it began is not told ended: an {@code Error} out of what its
     * owned tag set off stops it there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneGivenUpBeforeItWasToldIsNotToldEnded(GameTestHelper helper) {
        TOLD.clear();
        AbilityDef owning = idle(
                "given_up_early",
                AbilitySettings.of(null, null, GameplayTagContainer.parse("test.api.breaks_on"), null, null, "", ""));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(owning, 1);
        system.onAbilityActivated(run -> TOLD.add("activated"));
        system.onAbilityEnded(run -> TOLD.add("ended"));
        system.addTagListener(
                tag("test.api.breaks_on"),
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (changed, count, previous) -> {
                    if (count > 0) {
                        throw new StackOverflowError("broken as its owned tag went on");
                    }
                });
        try {
            system.tryActivateAbility(handle);
            assertTrue(helper, "the Error went on out", false);
        } catch (StackOverflowError expected) {
            // what an Error out of the setting up does
        }
        assertEq(helper, "⭐ nobody was told it began, nor that it ended", List.of(), TOLD);
        assertTrue(helper, "and it does not run", !system.ability(handle).isActive());
        helper.succeed();
    }

    /** Its Can Activate throws while {@link #broken} holds — a mod's bug. */
    private static final class ThrowsAsItIsAsked implements GameplayAbility {
        static boolean broken = true;

        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public boolean canActivateAbility(AbilityActivation source, GameplayTagContainer relevantTags) {
            if (broken) {
                throw new IllegalStateException("a Can Activate that breaks");
            }
            return true;
        }
    }

    /**
     * A gate that throws as it is asked: a start is refused — told with the stand-in, as nothing said why — and
     * the debugger's reason says so; a Java caller asking it directly is handed the throw (doc 33 §35.28 A).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGateThatThrowsRefusesTheStartAndIsSaid(GameTestHelper helper) {
        ThrowsAsItIsAsked.broken = true;
        AbilityDef throwing = ability("throws_asked", AbilitySettings.NONE, ThrowsAsItIsAsked::new);
        withFailTags(() -> {
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(throwing, 1);
            List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
            system.onAbilityFailed(told::add);
            assertTrue(helper, "⭐ a start is refused, not thrown out of", !system.tryActivateAbility(handle));
            assertEq(
                    helper,
                    "told with the stand-in",
                    tags(FAIL_CAN_ACTIVATE),
                    told.get(0).failureReason().explicit());
            assertEq(
                    helper,
                    "⭐ the debugger's reason says it threw",
                    "what it asks threw",
                    system.whyNotActivate(handle));
            boolean handed = false;
            try {
                system.canActivateAbility(handle);
            } catch (IllegalStateException expected) {
                handed = true;
            }
            assertTrue(helper, "⭐ a Java caller asking it directly is handed the throw", handed);
        });
        ThrowsAsItIsAsked.broken = false;
        helper.succeed();
    }

    /**
     * A locally run ability asked of a copy nobody steers here is told only with the networking tag, as Unreal's
     * {@code InternalTryActivateAbility}; the other networking refusal is
     * {@link #aCopyThatDoesNotRunItToldOnlyWithTheNetworkingTag}'s.
     * And a query required and not matched counts as missing, with nothing to name ({@code TagCheck.missing}, ours).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLocallyRunAbilityAskedOfARemoteBodyAndAQueryNotMatched(GameTestHelper helper) {
        AbilityDef local = idle("remote_local", AbilitySettings.NONE);
        AbilityDef queried = idle(
                "queried",
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.EMPTY,
                                GameplayTagQuery.matchingAny(GameplayTagContainer.parse("test.api.needed"))),
                        null,
                        null,
                        null,
                        "",
                        ""));
        AbilityCopies.Answering server = loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(local, 1);
        List<AbilitySystemComponent.AbilityFailed> told = new ArrayList<>();
        server.onAbilityFailed(told::add);
        withoutFailTags(() -> {
            assertTrue(
                    helper, "not here to start", !server.internalTryActivateAbility(handle, PredictionKey.NONE, null));
            assertEq(helper, "⭐ with no networking tag nobody is told", 0, told.size());
        });
        withFailTags(() -> {
            server.internalTryActivateAbility(handle, PredictionKey.NONE, null);
            assertEq(
                    helper,
                    "⭐ with one, told with it alone",
                    tags(FAIL_NETWORKING),
                    told.get(0).failureReason().explicit());
            assertTrue(helper, "of the instance kept for its grant", told.get(0).ability() != null);

            AbilitySystemComponent system = body();
            int queriedHandle = system.grantAbility(queried, 1);
            assertEq(
                    helper,
                    "⭐ a query not matched is missing, naming nothing",
                    tags(FAIL_MISSING),
                    why(system, queriedHandle, null, null));
            assertEq(helper, "and says so", "tag requirements not met", system.whyNotActivate(queriedHandle));
            system.addLooseTag(tag("test.api.needed"));
            assertEq(helper, "matched, it may start", null, system.whyNotActivate(queriedHandle));
        });
        helper.succeed();
    }
}
