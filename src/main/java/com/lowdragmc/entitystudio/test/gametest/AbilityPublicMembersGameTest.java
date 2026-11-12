package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>An ability's functions, called on any ability from any graph</b> (doc 52 §4.18.7) — Unreal's {@code UGameplayAbility},
 * whose native {@code BlueprintCallable}s all take any ability wired into their Target pin (its C++ protected section
 * restricts nothing in a Blueprint): an AI's graph asks a body's ability whether it is ready, commits it, ends it. A call so
 * aimed acts as that ability; what stands for an ability's class answers questions and changes nothing.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityPublicMembersGameTest {

    private static final String BATCH = "ability_public_members";
    private static final String SCRIPT_REF = "estest:public_members";
    private static final String ASK = "ask";
    private static final String COOLDOWN = "estest:public_cooldown";
    private static final GameplayTag COOLING = GameplayTag.of("cooldown.estest.public");
    private static final float EPS = 1e-3f;

    private record Fixture(Entity pig, ScriptComponent script, AbilitySystemComponent system) {}

    /** A pig with an ability system and {@link #askingScript} — the graph that asks, a script's: not the ability's. */
    private static Fixture fixture(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        CompoundTag script = askingScript();
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        var root = component.owner();
        return new Fixture(
                pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class));
    }

    /** A two-second cooldown granting {@link #COOLING}, and an ability that commits it as it starts. */
    private static AbilityDef cooling(String name) {
        GameplayEffects.define(EffectDef.builder(COOLDOWN)
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
                .build());
        return GameplayAbilities.define(
                "estest:public_" + name,
                AbilitySettings.of(null, null, null, null, null, "", COOLDOWN),
                () -> AbilityActivation::commitAbility);
    }

    /**
     * {@code ask → Check Ability Cooldown(Target = the ability) → Set remaining = Get Cooldown Time Remaining(Target = the
     * ability) → Set ready = what Check said}; {@code commit → Commit Ability(Target = the ability)}; {@code cancel → Cancel
     * Ability(Target = the ability)} — the ability being Get Gameplay Ability From Spec Handle(Get Ability System
     * Component(self), 1).Ability, its body's first grant.
     */
    private static CompoundTag askingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel ask = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        setOption(ask, "name", ASK);
        NodeModel system =
                addFunction(model, AbilitySystemLibrary.class, "getAbilitySystemComponent", new Vector2f(0, 200));
        NodeModel lookup = addFunction(
                model, AbilitySystemLibrary.class, "getGameplayAbilityFromSpecHandle", new Vector2f(200, 200));
        wire(model, system, MemberNodes.RESULT, lookup, "abilitySystem");
        setInputConstant(lookup, "abilitySpecHandle", 1);
        NodeModel check = addFunction(model, AbilityActivation.class, "checkAbilityCooldown", new Vector2f(400, 0));
        wire(model, lookup, "ability", check, ScriptTargets.PORT);
        wire(model, ask, "next", check, "trigger");
        NodeModel remaining =
                addFunction(model, AbilityActivation.class, "getCooldownTimeRemaining", new Vector2f(400, 300));
        wire(model, lookup, "ability", remaining, ScriptTargets.PORT);
        NodeModel setRemaining = setFrom(model, "remaining", remaining, MemberNodes.RESULT, 600, 0);
        wire(model, check, "next", setRemaining, "trigger");
        NodeModel setReady = setFrom(model, "ready", check, MemberNodes.RESULT, 800, 0);
        wire(model, setRemaining, "next", setReady, "trigger");
        for (String call : List.of(COMMIT, CANCEL)) {
            NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 500));
            setOption(event, "name", call);
            NodeModel node = addFunction(model, AbilityActivation.class, call + "Ability", new Vector2f(400, 500));
            wire(model, lookup, "ability", node, ScriptTargets.PORT);
            wire(model, event, "next", node, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static final String COMMIT = "commit";
    private static final String CANCEL = "cancel";

    /** {@code settings} granted as Instanced Per Actor: one instance, run again and again — Is Instance true. */
    private static AbilitySettings perActor(AbilitySettings settings) {
        return settings.withNet(settings.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    /** What the key of a description is. */
    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey()
                : text.getString();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .filter(member -> member.owner() == AbilityActivation.class || member.owner() == WaitDelayTask.class)
                .map(Member::name)
                .toList();
    }

    // ---- the menus ----

    /**
     * ⭐ <b>Every function of an ability is offered in every graph</b> — Unreal's native ones are, its C++ protected section
     * restricting nothing in a Blueprint — and an ability task, whose hidden owning ability only an ability's run hands
     * over, in an ability's alone as before.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void everyFunctionOfAnAbilityIsOfferedEverywhereAndItsTasksInItsGraph(GameTestHelper helper) {
        List<String> functions = ScriptMembers.of(AbilityActivation.class).functions().stream()
                .map(MemberFunction::name)
                .toList();
        helper.assertTrue(
                functions.containsAll(List.of(
                        "getCooldownTimeRemaining",
                        "checkAbilityCooldown",
                        "commitAbility",
                        "endAbility",
                        "sendGameplayEvent",
                        "applyGameplayEffectToOwner",
                        "montageStop")),
                "the functions this asks about are an ability's: " + functions);
        List<String> inAbility = offered(EsAbilityGraph.class);
        helper.assertTrue(
                inAbility.containsAll(functions) && inAbility.contains("waitDelay"),
                "an ability's graph offers all of them, and its tasks");
        for (Class<?> graph : List.of(
                EsScriptGraph.class,
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get().getClass(),
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.EVALUATOR)
                        .get()
                        .getClass())) {
            List<String> offered = offered(graph);
            for (String name : functions) {
                helper.assertTrue(offered.contains(name), "⭐ " + graph.getSimpleName() + " offers " + name);
            }
            helper.assertFalse(offered.contains("waitDelay"), "⭐ " + graph.getSimpleName() + " does not offer a task");
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>An ability's Target, as each kind of graph aims it</b>: in an ability's graph a pin that, left alone, is the run's
     * own ability — and says so — and, wired, is the ability wired in; in a script's a pin that means nothing unwired. A
     * task's hidden owning ability is the run's own, with no pin, in an ability's graph alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAbilitysTargetAsEachGraphAimsIt(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int first = f.system.grantAbility(cooling("aim_first"), 1);
        int second = f.system.grantAbility(cooling("aim_second"), 1);
        AbilityActivation running = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(f.system, first)
                .ability();
        AbilityActivation other = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(f.system, second)
                .ability();
        ScriptContext run = ScriptContext.of(null, null, 0f, null, running);
        MemberTargets.TargetCache cache = new MemberTargets.TargetCache();

        MemberTargets.Rule inAbility = MemberTargets.ruleFor(AbilityActivation.class, EsAbilityGraph.class);
        assertTrue(helper, "a pin in an ability's graph", inAbility.pin(AbilityActivation.class) != null);
        assertTrue(
                helper,
                "⭐ which, left alone, is the run's own",
                inAbility.ownWhenUnwired(AbilityActivation.class)
                        && inAbility.target(null, run, AbilityActivation.class, cache) == running);
        assertEq(
                helper,
                "⭐ and says so",
                "es.node.member.target.own",
                key(inAbility.describe(AbilityActivation.class, false)));
        assertTrue(
                helper,
                "⭐ wired, the ability wired in — not the run's own",
                inAbility.target(other, run, AbilityActivation.class, cache) == other);
        assertTrue(helper, "a target that is not there is said", !inAbility.quiet());

        MemberTargets.Rule inScript = MemberTargets.ruleFor(AbilityActivation.class, EsScriptGraph.class);
        assertTrue(
                helper,
                "⭐ a script's pin means nothing unwired",
                inScript.pin(AbilityActivation.class) != null
                        && !inScript.ownWhenUnwired(AbilityActivation.class)
                        && inScript.target(null, run, AbilityActivation.class, cache) == null);

        MemberTargets.Rule task = MemberTargets.ownRuleFor(AbilityActivation.class);
        assertTrue(
                helper,
                "⭐ a task's owning ability: no pin, the run's own, in an ability's graph alone",
                task.pin(AbilityActivation.class) == null
                        && task.availableIn(EsAbilityGraph.class)
                        && !task.availableIn(EsScriptGraph.class)
                        && task.inGraph(EsAbilityGraph.class).target(null, run, AbilityActivation.class, cache)
                                == running);
        helper.succeed();
    }

    /**
     * ⭐ <b>A call aimed at an ability acts as that ability</b>, not as the run it came from — Unreal's is made on the ability
     * itself: Make Outgoing Spec from a script's run, aimed at the body's ability, names that ability and its level in the
     * spec's context; from that ability's own run, it keeps the run's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCallAimedAtAnAbilityActsAsThatAbility(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int handle = f.system.grantAbility(cooling("acts_as"), 3);
        AbilityActivation ability = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(f.system, handle)
                .ability();
        ScriptContext script = ScriptContext.of(f.script.owner(), f.script, 0f, null);
        assertTrue(helper, "a script's run is no ability's", !(script.latent() instanceof AbilityActivation));

        EffectSpec spec = ability.makeOutgoingGameplayEffectSpec(script, COOLDOWN, 1);
        assertTrue(helper, "a spec", spec != null);
        assertEq(
                helper,
                "⭐ its context names the ability aimed at",
                "estest:public_acts_as",
                spec.context().abilityId());
        assertEq(helper, "⭐ at its level", 3, spec.context().abilityLevel());
        helper.succeed();
    }

    // ---- called from another graph ----

    /**
     * ⭐⭐ <b>A body's script asks its ability whether it is ready</b>, through the Target pin: ready with no time left until
     * the ability commits its cooldown, then not ready, the two seconds counting down.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptAsksAnAbilityItsCooldownThroughTheTargetPin(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int handle = f.system.grantAbility(cooling("asked"), 1);
        assertEq(helper, "its first grant, which the script names", 1, handle);
        frameThenTick(f.pig);

        assertTrue(helper, "the script heard", f.script.callCustomScriptEvent(ASK));
        assertEq(helper, "ready", true, f.script.runner().variable("ready"));
        assertEq(helper, "no time left", 0f, ((Number) f.script.runner().variable("remaining")).floatValue(), EPS);

        f.system.tryActivateAbility(handle);
        assertTrue(helper, "it committed its cooldown", f.system.hasTag(COOLING));
        assertTrue(helper, "the script heard again", f.script.callCustomScriptEvent(ASK));
        assertEq(helper, "⭐ not ready", false, f.script.runner().variable("ready"));
        float remaining = ((Number) f.script.runner().variable("remaining")).floatValue();
        assertTrue(helper, "⭐ two seconds or just under left: " + remaining, remaining > 1.5f && remaining <= 2f + EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A script ends and commits a running ability through the Target pin</b>: an Instanced Per Actor grant — Is Instance
     * true — running; Cancel Ability on it ends it, and, run again, Commit Ability on it starts its cooldown.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptCancelsAndCommitsARunningAbilityThroughTheTargetPin(GameTestHelper helper) {
        Fixture f = fixture(helper);
        GameplayEffects.define(EffectDef.builder(COOLDOWN)
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
                .build());
        int handle = f.system.grantAbility(
                GameplayAbilities.define(
                        "estest:public_running",
                        perActor(AbilitySettings.of(null, null, null, null, null, "", COOLDOWN)),
                        () -> run -> {}),
                1);
        assertEq(helper, "its first grant, which the script names", 1, handle);
        frameThenTick(f.pig);
        assertTrue(
                helper,
                "an instance of its own",
                AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(f.system, handle)
                        .isInstance());

        f.system.tryActivateAbility(handle);
        assertTrue(helper, "running", f.system.ability(handle).isActive());
        assertTrue(helper, "the script heard", f.script.callCustomScriptEvent(CANCEL));
        assertTrue(
                helper, "⭐ cancelled through the pin", !f.system.ability(handle).isActive());

        f.system.tryActivateAbility(handle);
        assertTrue(
                helper, "running again, not cooling", f.system.ability(handle).isActive() && !f.system.hasTag(COOLING));
        assertTrue(helper, "the script heard", f.script.callCustomScriptEvent(COMMIT));
        assertTrue(helper, "⭐ committed through the pin: cooling", f.system.hasTag(COOLING));
        helper.succeed();
    }

    /**
     * <b>What stands for an ability's class answers questions and changes nothing</b>: Get Gameplay Ability From Spec
     * Handle's with Is Instance false never runs — a commit, a cancel, a Set Can Be Canceled on it is said once and does
     * nothing, as Unreal's class default asserts — while its cooldown is read off its body as an instance's would be.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatStandsForAnAbilitysClassAnswersAndTakesNoCommit(GameTestHelper helper) {
        Fixture f = fixture(helper);
        int handle = f.system.grantAbility(cooling("class"), 1);
        var lookup = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(f.system, handle);
        assertTrue(helper, "what stands for its class", !lookup.isInstance() && lookup.ability() != null);
        AbilityActivation asClass = lookup.ability();

        assertTrue(helper, "⭐ a commit on it is refused", !asClass.commitAbility());
        assertTrue(
                helper,
                "⭐ so is the cost's — which, with no cost, would have gone through",
                !asClass.commitAbilityCost(false));
        assertTrue(helper, "⭐ and the cooldown's, forced", !asClass.commitAbilityCooldown(false, true));
        assertTrue(helper, "⭐ and nothing is on", !f.system.hasTag(COOLING));
        asClass.cancelAbility();
        assertTrue(
                helper,
                "a cancel on it is said",
                WarnOnce.said("ability-class-call:Cancel Ability:" + "estest:public_class"));
        boolean cancelable = asClass.canBeCanceled();
        asClass.setCanBeCanceled(!cancelable);
        assertEq(helper, "⭐ Set Can Be Canceled changes nothing on it", cancelable, asClass.canBeCanceled());
        assertTrue(helper, "ready", asClass.checkAbilityCooldown());

        f.system.tryActivateAbility(handle);
        assertTrue(helper, "a real run committed it", f.system.hasTag(COOLING));
        assertTrue(
                helper,
                "⭐ which it answers",
                !asClass.checkAbilityCooldown() && asClass.getCooldownTimeRemaining() > 1.5f);
        helper.succeed();
    }
}
