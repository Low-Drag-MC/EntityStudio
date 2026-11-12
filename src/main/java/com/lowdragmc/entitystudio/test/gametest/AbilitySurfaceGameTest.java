package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.EFFECT_CLASS_PIN;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilityActorInfo;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAbilityActivateTask;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The rest of an ability's Blueprint surface, and the ability system's queries</b> — doc 33 §35.35 (35d): which entry
 * a start runs, Edit Spec Values on every spec an ability makes, the two branches, what an ability acts through and where
 * its effects came from, a spec on every body target data names, the ability system's finds, cancels and blocks, the
 * library's grant lookups, and a grant's own triggers. Each against Unreal 5.8's {@code UGameplayAbility},
 * {@code UAbilitySystemComponent} and {@code UAbilitySystemBlueprintLibrary}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilitySurfaceGameTest {

    private static final float EPS = 1e-4f;
    private static final String AMOUNT_NAME = "test.surface.amount";
    private static final String DURATION_NAME = "test.surface.duration";
    private static final GameplayTag AMOUNT = GameplayTag.of(AMOUNT_NAME);
    private static final GameplayTag DURATION = GameplayTag.of(DURATION_NAME);
    private static final GameplayTag COOLING = GameplayTag.of("test.surface.cooling");
    private static final String EVENT_NAME = "test.surface.event";
    private static final GameplayTag EVENT = GameplayTag.of(EVENT_NAME);

    /** Stamina, by as much as the spec's {@link #AMOUNT} says. */
    private static final EffectDef BY_CALLER = GameplayEffects.define(EffectDef.instant(
            "estest:surface_by_caller",
            EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT))));
    /** {@link #COOLING} for as long as the spec's {@link #DURATION} says. */
    private static final EffectDef COOLDOWN = GameplayEffects.define(EffectDef.builder("estest:surface_cooldown")
            .lasting(EffectMagnitude.setByCaller(DURATION))
            .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
            .build());
    /** Lasting, and changing nothing: there to be looked at, context and all. */
    private static final EffectDef STAIN = GameplayEffects.define(
            EffectDef.builder("estest:surface_stain").lasting(30f).build());

    private AbilitySurfaceGameTest() {}

    /**
     * What a test graph calls to write down what reached it — fixtures, as {@code AbilityGameTest.Probes} are, left out
     * of what is shipped and translated. Read and cleared by one test at a time: every test here runs to its end in the
     * tick it starts in.
     */
    public static final class Probes {
        static final List<String> seen = new ArrayList<>();

        private Probes() {}

        /** Writes down {@code label}. */
        @ScriptCallable
        public static void see(String label) {
            seen.add(label);
        }

        /** Writes down {@code label}, then the event's tag and magnitude, or that there was none. */
        @ScriptCallable
        public static void seeEvent(String label, @Nullable GameplayEventData eventData) {
            seen.add(label + " " + (eventData == null ? "none" : eventData.tag().name() + " " + eventData.magnitude()));
        }

        /** Writes down {@code label} and {@code value}. */
        @ScriptCallable
        public static void seeBool(String label, boolean value) {
            seen.add(label + " " + value);
        }

        /** Writes down {@code label} and the spec's effect. */
        @ScriptCallable
        public static void seeSpec(String label, @Nullable EffectSpec specHandle) {
            seen.add(label + " "
                    + (specHandle == null ? "none" : specHandle.def().id()));
        }
    }

    // ---- fixtures ----

    /** A body of its own, the authority, with stamina to spend — no entity, so no world and a clock at 0. */
    private static AbilitySystemComponent body() {
        AbilitySystemComponent system = loaded(new AbilitySystemComponent());
        system.attributes().setBase(AttributeSets.STAMINA, 20f);
        return system;
    }

    private static float stamina(AbilitySystemComponent system) {
        return system.attribute(AttributeSets.STAMINA);
    }

    private static AbilityDef ability(String name, AbilitySettings settings, Supplier<GameplayAbility> body) {
        return GameplayAbilities.define("estest:surface_" + name, settings, body);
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

    /** Pays {@link #BY_CALLER} and cools down by {@link #COOLDOWN} — both empty until something fills them in. */
    private static AbilitySettings paysByCaller() {
        return AbilitySettings.of(null, null, null, null, null, BY_CALLER.id(), COOLDOWN.id());
    }

    private static GameplayTag tag(String name) {
        return GameplayTag.of(name);
    }

    private static GameplayTagContainer tags(String names) {
        return GameplayTagContainer.parse(names);
    }

    private static NodeModel probe(CustomGraphModelImpl model, String what, String label, float x, float y) {
        NodeModel probe = GraphAuthoring.addFunction(model, Probes.class, what, new Vector2f(x, y));
        GraphAuthoring.setInputConstant(probe, "label", label);
        return probe;
    }

    // ---- which entry a start runs (GameplayAbility.cpp:904-938) ----

    /**
     * <pre>
     *   [Activate Ability]            → see("activate")                      (when {@code activate})
     *   [Activate Ability From Event] → seeEvent("from event", Event Data)   (when {@code fromEvent})
     *   [On End Ability]              → seeBool("ended, cancelled", Was Cancelled)
     * </pre>
     */
    private static CompoundTag entriesGraph(boolean activate, boolean fromEvent) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        if (activate) {
            NodeModel entry = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
            GraphAuthoring.wire(model, entry, "next", probe(model, "see", "activate", 240, 0), "trigger");
        }
        if (fromEvent) {
            NodeModel entry =
                    GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivateFromEvent.class, new Vector2f(0, 200));
            NodeModel seen = probe(model, "seeEvent", "from event", 240, 200);
            GraphAuthoring.wire(model, entry, "next", seen, "trigger");
            GraphAuthoring.wire(model, entry, "eventData", seen, "eventData");
        }
        NodeModel ended = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel seen = probe(model, "seeBool", "ended, cancelled", 240, 400);
        GraphAuthoring.wire(model, ended, "next", seen, "trigger");
        GraphAuthoring.wire(model, ended, "wasCancelled", seen, "value");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>An event runs Activate Ability From Event, with the event; a name runs Activate Ability</b> — Unreal's
     * {@code ActivateAbility} ({@code GameplayAbility.cpp:904-914}): the event entry when there is event data and the
     * graph has it, else the plain one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventRunsActivateFromEventAndANameRunsActivate(GameTestHelper helper) {
        AbilityDef both = AbilityDef.of(
                "estest:surface_both_entries",
                entriesGraph(true, true),
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_NAME)));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(both, 1);

        Probes.seen.clear();
        assertEq(
                helper,
                "the event starts it",
                1,
                system.handleGameplayEvent(GameplayEventData.of(EVENT, null, null, 7f)));
        assertEq(
                helper,
                "⭐ through Activate Ability From Event, handed the event",
                List.of("from event " + EVENT_NAME + " 7.0"),
                List.copyOf(Probes.seen));
        Probes.seen.clear();
        assertTrue(helper, "a name starts it", system.tryActivateAbility(handle));
        assertEq(helper, "⭐ through Activate Ability", List.of("activate"), List.copyOf(Probes.seen));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A graph with only Activate Ability From Event is an ability; started with no event it ends at once,
     * cancelled</b> — Unreal's {@code bHasBlueprintActivateFromEvent} without event data ({@code GameplayAbility.cpp:916-922}):
     * a warning, then {@code EndAbility} with {@code bWasCancelled} and not replicated. It used to be refused as having
     * nothing to run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyActivateFromEventEndsAStartWithNoEvent(GameTestHelper helper) {
        AbilityDef only = AbilityDef.of(
                "estest:surface_only_from_event",
                entriesGraph(false, true),
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_NAME)));
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(only, 1);

        Probes.seen.clear();
        assertTrue(helper, "⭐ not refused: Activate Ability From Event is an entry", system.tryActivateAbility(handle));
        assertEq(
                helper,
                "⭐ ended there and then, cancelled",
                List.of("ended, cancelled true"),
                List.copyOf(Probes.seen));
        assertTrue(helper, "and not running", system.activations(handle).isEmpty());
        assertTrue(helper, "said", WarnOnce.saidAny("ability-from-event-without-event-"));
        Probes.seen.clear();
        system.handleGameplayEvent(GameplayEventData.of(EVENT, null, null, 2f));
        assertEq(helper, "an event runs it", List.of("from event " + EVENT_NAME + " 2.0"), List.copyOf(Probes.seen));

        // the player's own client: its end is not told to the server, as Unreal's bReplicateEndAbility is false there
        AbilityCopies.Telling owner = loaded(
                new AbilityCopies.Telling(),
                ESGameTestHelpers.withAbilities(clipLibrary(), ref -> ref.equals(only.id()) ? only : null));
        tell(system, owner);
        Probes.seen.clear();
        assertTrue(helper, "the client predicts it", owner.tryActivateAbility(handle));
        assertEq(helper, "and ends it there, cancelled", List.of("ended, cancelled true"), List.copyOf(Probes.seen));
        assertTrue(
                helper,
                "⭐ the server was asked to start it and told nothing of its end: " + owner.told,
                owner.told.size() == 1 && owner.told.get(0).startsWith("try "));
        helper.succeed();
    }

    // ---- Edit Spec Values (GameplayAbility.cpp:1349-1379) ----

    /**
     * <pre>
     *   [Edit Spec Values] → Assign(Spec, amount, -3) → Assign(Spec, duration, 4) → seeSpec("edited", Spec)
     *   [Activate Ability] → Apply Gameplay Effect To Owner(by caller)
     *                      → Apply Gameplay Effect Spec To Owner(Make Outgoing Gameplay Effect Spec(by caller))
     *                      → Commit Ability → End Ability
     * </pre>
     */
    private static CompoundTag editsGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel edit = GraphAuthoring.addNode(model, EsAbilityGraphNodes.EditSpecValues.class, new Vector2f(0, 400));
        NodeModel amount = GraphAuthoring.addFunction(
                model, AbilitySystemLibrary.class, "assignTagSetByCallerMagnitude", new Vector2f(240, 400));
        GraphAuthoring.setInputConstant(amount, "dataTag", AMOUNT_NAME);
        GraphAuthoring.setInputConstant(amount, "magnitude", -3f);
        GraphAuthoring.wire(model, edit, "next", amount, "trigger");
        GraphAuthoring.wire(model, edit, "specHandle", amount, "specHandle");
        NodeModel duration = GraphAuthoring.addFunction(
                model, AbilitySystemLibrary.class, "assignTagSetByCallerMagnitude", new Vector2f(480, 400));
        GraphAuthoring.setInputConstant(duration, "dataTag", DURATION_NAME);
        GraphAuthoring.setInputConstant(duration, "magnitude", 4f);
        GraphAuthoring.wire(model, amount, "next", duration, "trigger");
        GraphAuthoring.wire(model, edit, "specHandle", duration, "specHandle");
        NodeModel seen = probe(model, "seeSpec", "edited", 720, 400);
        GraphAuthoring.wire(model, duration, "next", seen, "trigger");
        GraphAuthoring.wire(model, edit, "specHandle", seen, "specHandle");

        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel owner = GraphAuthoring.addFunction(
                model, AbilityActivation.class, "applyGameplayEffectToOwner", new Vector2f(240, 0));
        GraphAuthoring.setInputConstant(owner, EFFECT_CLASS_PIN, BY_CALLER.id());
        GraphAuthoring.wire(model, activate, "next", owner, "trigger");
        NodeModel make = GraphAuthoring.addFunction(
                model, AbilityActivation.class, "makeOutgoingGameplayEffectSpec", new Vector2f(480, 200));
        GraphAuthoring.setInputConstant(make, EFFECT_CLASS_PIN, BY_CALLER.id());
        NodeModel spec = GraphAuthoring.addFunction(
                model, AbilityActivation.class, "applyGameplayEffectSpecToOwner", new Vector2f(480, 0));
        GraphAuthoring.wire(model, owner, "next", spec, "trigger");
        GraphAuthoring.wire(model, make, MemberNodes.RESULT, spec, "effectSpecHandle");
        NodeModel commit =
                GraphAuthoring.addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(720, 0));
        GraphAuthoring.wire(model, spec, "next", commit, "trigger");
        NodeModel end = GraphAuthoring.addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(960, 0));
        GraphAuthoring.wire(model, commit, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐⭐ <b>A graph's Edit Spec Values fills in every spec its ability makes</b> — Unreal calls {@code BP_EditSpecValues}
     * at the end of {@code MakeOutgoingGameplayEffectSpec} ({@code GameplayAbility.cpp:1376}), which Apply Gameplay Effect
     * To Owner ({@code :2044}), the Make node and the cost and cooldown ({@code :1106-1145}) all go through: here the
     * cooldown's length and three stamina costs are numbers only Edit Spec Values gives. The Make node is pure — the entry
     * runs from inside a node of the same graph being worked out.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void editSpecValuesFillsInEverySpecAGraphAbilityMakes(GameTestHelper helper) {
        AbilityDef edits = AbilityDef.of("estest:surface_graph_edits", editsGraph(), paysByCaller());
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(edits, 1);

        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        String edited = "edited " + BY_CALLER.id();
        assertEq(
                helper,
                "⭐ each spec it made went through it, once — to owner, made, then the cooldown and the cost",
                List.of(edited, edited, "edited " + COOLDOWN.id(), edited),
                List.copyOf(Probes.seen));
        assertEq(helper, "⭐ three stamina costs of the amount Edit Spec Values gave", 11f, stamina(system), EPS);
        assertEq(
                helper,
                "⭐ and the cooldown as long as it said",
                4f,
                system.cooldownTimeRemaining(handle).duration(),
                EPS);
        assertTrue(helper, "the run went to its end", system.activations(handle).isEmpty());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Java ability's {@code editSpecValues} fills in its cost and its cooldown, and what it makes itself</b> — the
     * same hook, as a C++ ability overrides {@code BP_EditSpecValues}' caller: the built-in cost and cooldown, put on by the
     * run as its own effects ({@code ApplyGameplayEffectToOwner}), carry the ability's context.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilitysEditSpecValuesFillsInItsCostAndCooldown(GameTestHelper helper) {
        AtomicInteger edits = new AtomicInteger();
        List<EffectContext> contexts = new ArrayList<>();
        AbilityDef java = ability("java_edits", paysByCaller(), () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.commitAbility();
            }

            @Override
            public void editSpecValues(AbilityActivation run, EffectSpec spec) {
                spec.setByCaller(AMOUNT, -2f);
                spec.setByCaller(DURATION, 5f);
                contexts.add(spec.context());
                edits.incrementAndGet();
            }
        });
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(java, 3);

        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        assertEq(helper, "⭐ the cooldown and the cost, each once", 2, edits.get());
        assertEq(helper, "⭐ the cost it filled in", 18f, stamina(system), EPS);
        assertEq(
                helper,
                "⭐ the cooldown's length it filled in",
                5f,
                system.cooldownTimeRemaining(handle).duration(),
                EPS);
        assertEq(
                helper,
                "⭐ their context is the ability's — Unreal's MakeEffectContext",
                java.id(),
                contexts.get(0).abilityId());
        assertEq(helper, "at its level", 3, contexts.get(1).abilityLevel());

        AbilityActivation run = system.activation(handle);
        EffectSpec made = run.makeOutgoingGameplayEffectSpec(BY_CALLER, 2, run.makeEffectContext());
        assertEq(helper, "what it makes itself goes through it too", 3, edits.get());
        assertEq(
                helper, "and comes back filled in", -2f, made.callerMagnitudes().get(AMOUNT), EPS);
        assertEq(helper, "at the level asked", 2, made.level());
        assertTrue(helper, "applied to its body", run.applyGameplayEffectToOwner(BY_CALLER, 1, 1) >= 0);
        assertEq(helper, "once more", 4, edits.get());
        assertEq(helper, "and paid", 16f, stamina(system), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>No spec is made for an application that cannot go on</b> — Unreal asks {@code HasAuthorityOrPredictionKey}
     * before {@code MakeOutgoingGameplayEffectSpec} in Apply Gameplay Effect To Owner ({@code GameplayAbility.cpp:2042}) and
     * To Target ({@code :2091-2105}): a client's run outside its window asks Edit Spec Values nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void noSpecIsMadeForAnApplicationThatCannotGoOn(GameTestHelper helper) {
        AtomicInteger edits = new AtomicInteger();
        List<AbilityActivation> runs = new ArrayList<>();
        AbilityDef predicted = ability("refused_edits", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                runs.add(run);
                // inside the window its start opened: predicted
                run.applyGameplayEffectToOwner(BY_CALLER, 1, 1);
            }

            @Override
            public void editSpecValues(AbilityActivation run, EffectSpec spec) {
                spec.setByCaller(AMOUNT, -1f);
                edits.incrementAndGet();
            }
        });
        AbilitySystemComponent server = body();
        Copy owner = loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(predicted, 1);
        tell(server, owner);

        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        assertEq(helper, "inside its window: a spec, edited", 1, edits.get());
        AbilityActivation run = runs.get(0);
        assertEq(helper, "⭐ outside it: refused", -1, run.applyGameplayEffectToOwner(BY_CALLER, 1, 1));
        ScriptContext graph = ScriptContext.of(owner.owner(), owner, 0f, null, run);
        assertEq(
                helper,
                "the graph's Apply Gameplay Effect To Owner too",
                -1,
                run.applyGameplayEffectToOwner(graph, BY_CALLER.id(), 1, 1));
        TargetDataHandle somewhere = TargetDataHandle.fromLocations(
                TargetingLocation.literal(Vec3.ZERO), TargetingLocation.literal(new Vec3(1, 0, 0)));
        assertTrue(
                helper,
                "and on targets, refused",
                run.applyGameplayEffectToTarget(graph, somewhere, BY_CALLER.id(), 1, 1)
                        .isEmpty());
        assertEq(helper, "⭐ and none of them made a spec to edit", 1, edits.get());
        assertTrue(
                helper,
                "a client's run of an ability is not told off — its server's run applies it",
                !WarnOnce.said("apply-effect-client:Apply Gameplay Effect To Owner"));
        helper.succeed();
    }

    /**
     * <pre>
     *   [Edit Spec Values] → seeSpec("edited", Spec) → Apply Gameplay Effect To Owner(by caller)
     *   [Activate Ability] → Apply Gameplay Effect To Owner(by caller)
     * </pre>
     */
    private static CompoundTag nestedEditsGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel edit = GraphAuthoring.addNode(model, EsAbilityGraphNodes.EditSpecValues.class, new Vector2f(0, 400));
        NodeModel seen = probe(model, "seeSpec", "edited", 240, 400);
        GraphAuthoring.wire(model, edit, "next", seen, "trigger");
        GraphAuthoring.wire(model, edit, "specHandle", seen, "specHandle");
        NodeModel again = GraphAuthoring.addFunction(
                model, AbilityActivation.class, "applyGameplayEffectToOwner", new Vector2f(480, 400));
        GraphAuthoring.setInputConstant(again, EFFECT_CLASS_PIN, BY_CALLER.id());
        GraphAuthoring.wire(model, seen, "next", again, "trigger");
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel owner = GraphAuthoring.addFunction(
                model, AbilityActivation.class, "applyGameplayEffectToOwner", new Vector2f(240, 0));
        GraphAuthoring.setInputConstant(owner, EFFECT_CLASS_PIN, BY_CALLER.id());
        GraphAuthoring.wire(model, activate, "next", owner, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A spec made from inside Edit Spec Values is not edited again</b> — or every one would make another, for ever,
     * and the stack overflow is an {@code Error} nothing catches. Unreal's const Edit Spec Values cannot apply anything,
     * and its VM stops a Make reached from it at the recursion limit ({@code ScriptCore.cpp:1241-1260}): a graph's and a
     * Java ability's alike.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpecMadeInsideEditSpecValuesIsNotEditedAgain(GameTestHelper helper) {
        AbilityDef graph = AbilityDef.of("estest:surface_nested_edits", nestedEditsGraph(), AbilitySettings.NONE);
        AbilitySystemComponent system = body();
        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(system.grantAbility(graph, 1)));
        assertEq(
                helper,
                "⭐ a graph's: its own spec edited once, the one it made in there not at all",
                List.of("edited " + BY_CALLER.id()),
                List.copyOf(Probes.seen));
        assertTrue(helper, "said", WarnOnce.saidAny("ability-edit-spec-values-nested-"));

        AtomicInteger edits = new AtomicInteger();
        AbilityDef java = ability("nested_edits", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.applyGameplayEffectToOwner(BY_CALLER, 1, 1);
            }

            @Override
            public void editSpecValues(AbilityActivation run, EffectSpec spec) {
                edits.incrementAndGet();
                spec.setByCaller(AMOUNT, -1f);
                run.applyGameplayEffectToOwner(BY_CALLER, 1, 1);
            }
        });
        AbilitySystemComponent other = body();
        assertTrue(helper, "it starts", other.tryActivateAbility(other.grantAbility(java, 1)));
        assertEq(helper, "⭐ a Java one's alike", 1, edits.get());
        assertEq(
                helper,
                "the one it made in there went on unedited, paying nothing; its own paid",
                19f,
                stamina(other),
                EPS);
        helper.succeed();
    }

    // ---- the two branches (GameplayAbility.h:227-235) ----

    /**
     * <pre>
     *   [Activate Ability] → Is Locally Controlled ─True→ see("local") ──┐
     *                                              └False→ see("remote") ─┴→ Has Authority ─True→ see("authority")
     *                                                                                      └False→ see("not authority")
     * </pre>
     */
    private static CompoundTag branchesGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel local =
                GraphAuthoring.addNode(model, EsAbilityGraphNodes.IsLocallyControlled.class, new Vector2f(240, 0));
        GraphAuthoring.wire(model, activate, "next", local, "trigger");
        NodeModel yes = probe(model, "see", "local", 480, -100);
        NodeModel no = probe(model, "see", "remote", 480, 100);
        GraphAuthoring.wire(model, local, "trueExec", yes, "trigger");
        GraphAuthoring.wire(model, local, "falseExec", no, "trigger");
        NodeModel authority =
                GraphAuthoring.addNode(model, EsAbilityGraphNodes.HasAuthority.class, new Vector2f(720, 0));
        GraphAuthoring.wire(model, yes, "next", authority, "trigger");
        GraphAuthoring.wire(model, no, "next", authority, "trigger");
        GraphAuthoring.wire(model, authority, "trueExec", probe(model, "see", "authority", 960, -100), "trigger");
        GraphAuthoring.wire(model, authority, "falseExec", probe(model, "see", "not authority", 960, 100), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>Has Authority asks the run, Is Locally Controlled the body</b> — Unreal's {@code K2_HasAuthority} is the
     * activation mode ({@code GameplayAbility.cpp:1989-1997}), so the owner's predicted run is not one, and its
     * {@code IsLocallyControlled} the actor info's ({@code :1978-1987}), so the server's run of a player's body is not
     * steered there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void hasAuthorityAsksTheRunAndIsLocallyControlledTheBody(GameTestHelper helper) {
        AbilityDef branches = AbilityDef.of("estest:surface_branches", branchesGraph(), AbilitySettings.NONE);
        AbilityDef serverBranches = AbilityDef.of(
                "estest:surface_server_branches",
                branchesGraph(),
                AbilitySettings.NONE.withNet(
                        AbilitySettings.NONE.net().withExecutionPolicy(NetExecutionPolicy.SERVER_ONLY)));

        AbilitySystemComponent alone = body();
        Probes.seen.clear();
        alone.tryActivateAbility(alone.grantAbility(branches, 1));
        assertEq(
                helper,
                "⭐ a body nobody plays, on the server",
                List.of("local", "authority"),
                List.copyOf(Probes.seen));

        AbilitySystemComponent server = loaded(new AbilityCopies.Answering());
        // a graph is the library's, and the client finds the grant's ability in its own
        Copy owner = loaded(
                new AbilityCopies.Telling(),
                ESGameTestHelpers.withAbilities(
                        clipLibrary(),
                        ref -> ref.equals(branches.id())
                                ? branches
                                : ref.equals(serverBranches.id()) ? serverBranches : null));
        int predicted = server.grantAbility(branches, 1);
        int serverOnly = server.grantAbility(serverBranches, 1);
        tell(server, owner);
        Probes.seen.clear();
        assertTrue(helper, "the player's client predicts it", owner.tryActivateAbility(predicted));
        assertEq(
                helper,
                "⭐ the player's own client, predicting: steered here, not the server's run",
                List.of("local", "not authority"),
                List.copyOf(Probes.seen));
        assertEq(
                helper,
                "its activation info says so",
                AbilityActivation.ActivationMode.PREDICTING,
                owner.activation(predicted).currentActivationInfo().activationMode());
        Probes.seen.clear();
        assertTrue(helper, "the server runs its own", server.tryActivateAbility(serverOnly));
        assertEq(
                helper,
                "⭐ the server's run of a player's body: the server's run, not steered there",
                List.of("remote", "authority"),
                List.copyOf(Probes.seen));
        assertEq(
                helper,
                "and its activation info",
                AbilityActivation.ActivationMode.AUTHORITY,
                server.activation(serverOnly).currentActivationInfo().activationMode());
        helper.succeed();
    }

    // ---- what an ability acts through ----

    private record Body(
            Entity pig, AbilitySystemComponent system, AnimationBlueprintComponent blueprint, PrefabInstance tree) {
        ESObject find(String path) {
            return tree.root().findByPath(path);
        }
    }

    /**
     * A pig with an ability system, a controller, an animation blueprint, and a skinned mesh whose rig has a hand with a
     * muzzle.
     */
    private static Body body(GameTestHelper helper, BlockPos at) {
        return body(withPlayerHealth(pig(helper, at)));
    }

    /** The same parts on any body — a player's too. */
    private static Body body(Entity entity) {
        var blueprint = giveBlueprintUnresolved(entity, montageSlotBlueprint("idle"), clipLibrary(), root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
            root.addComponent(system);
            root.addComponent(new ControllerComponent());
            ESObject mesh = new ESObject("mesh");
            root.addChild(mesh);
            SkinnedMeshRendererComponent skin = new SkinnedMeshRendererComponent();
            mesh.addComponent(skin);
            ESObject rig = new ESObject("rig");
            root.addChild(rig);
            ESObject hand = new ESObject("hand_r");
            rig.addChild(hand);
            hand.addChild(new ESObject("muzzle"));
            skin.setRootBone(rig);
        });
        ESObject root = blueprint.owner();
        return new Body(entity, root.getComponent(AbilitySystemComponent.class), blueprint, root.tree());
    }

    /**
     * ⭐⭐ <b>Get Actor Info names the body and the parts of it an ability reaches for</b> — Unreal's
     * {@code FGameplayAbilityActorInfo} ({@code GameplayAbilityTypes.h:123-181}); and the two targeting locations made from
     * it ({@code GameplayAbility.cpp:1522-1539}): the body, and a socket of its mesh — a bone of its rig, by name or path,
     * or the mesh itself for a name it has not got, as Unreal's socket transform falls back to the component's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void getActorInfoNamesTheBodyAndItsParts(GameTestHelper helper) {
        buildFloor(helper);
        Body b = body(helper, new BlockPos(1, 2, 1));
        frameThenTick(b.pig);
        AbilityDef idle = idle("actor_info", AbilitySettings.NONE);
        int handle = b.system.grantAbility(idle, 3);
        assertTrue(helper, "it starts", b.system.tryActivateAbility(handle));
        AbilityActivation run = b.system.activation(handle);

        GameplayAbilityActorInfo info = run.getActorInfo();
        assertTrue(
                helper,
                "⭐ the owner and the avatar are the body",
                info.ownerActor() == b.pig && info.avatarActor() == b.pig);
        assertTrue(helper, "its ability system", info.abilitySystemComponent() == b.system);
        assertTrue(
                helper,
                "⭐ its skinned mesh",
                info.skeletalMeshComponent() == b.find("mesh").getComponent(SkinnedMeshRendererComponent.class));
        assertTrue(
                helper,
                "the same as Get Skeletal Mesh Component From Actor Info",
                run.getOwningComponentFromActorInfo() == info.skeletalMeshComponent());
        assertTrue(helper, "⭐ the animation blueprint its montages play on", info.animInstance() == b.blueprint);
        assertTrue(
                helper,
                "⭐ a body its AI steers has no player controller, though it has a controller",
                info.playerController() == null && b.tree.root().getComponent(ControllerComponent.class) != null);
        assertTrue(helper, "nor a movement component, having none", info.movementComponent() == null);
        assertEq(
                helper,
                "⭐ Get Ability Level Non Instanced reads the grant on its system",
                3,
                run.getAbilityLevelNonInstanced(handle, info));
        assertEq(
                helper,
                "1 for actor info with none — an unwired pin",
                1,
                run.getAbilityLevelNonInstanced(
                        handle, new GameplayAbilityActorInfo(null, null, null, null, null, null, null)));
        assertEq(
                helper,
                "the last start's time, the world's",
                b.pig.level().getGameTime() / 20f,
                b.system.getAbilityLastActivatedTime(),
                EPS);

        TargetingLocation self = run.makeTargetLocationInfoFromOwnerActor();
        assertTrue(
                helper,
                "⭐ the body, read when asked",
                self.kind() == TargetingLocation.Kind.ACTOR && self.actor() == b.pig);
        TargetingLocation hand = run.makeTargetLocationInfoFromOwnerSkeletalMeshComponent("hand_r");
        assertTrue(
                helper,
                "⭐ a socket is a bone of the mesh's rig",
                hand.kind() == TargetingLocation.Kind.OBJECT && hand.object() == b.find("rig/hand_r"));
        assertTrue(
                helper,
                "or what hangs under one, by path",
                run.makeTargetLocationInfoFromOwnerSkeletalMeshComponent("hand_r/muzzle")
                                .object()
                        == b.find("rig/hand_r/muzzle"));
        assertTrue(
                helper,
                "⭐ a name its rig has not got: the mesh itself",
                run.makeTargetLocationInfoFromOwnerSkeletalMeshComponent("tail").object() == b.find("mesh"));
        b.pig.discard();

        // a body a player steers: its controller is the player's — Unreal's pawn with a PlayerController
        Body boat = body(helper.spawn(net.minecraft.world.entity.EntityType.BOAT, new BlockPos(3, 2, 3)));
        int steered = boat.system.grantAbility(idle, 1);
        AbilityActivation asked = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(boat.system, steered)
                .ability();
        assertTrue(
                helper,
                "nobody aboard: no player controller",
                asked != null && asked.getActorInfo().playerController() == null);
        net.minecraft.server.level.ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the player got aboard", driver.startRiding(boat.pig, true));
            assertTrue(
                    helper,
                    "⭐ steered by a player: its controller",
                    asked.getActorInfo().playerController()
                            == boat.tree.root().getComponent(ControllerComponent.class));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(driver);
            boat.pig.discard();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Get Granted By Effect Context is the context of the effect that granted the ability, and Remove Granted By
     * Effect takes that effect off</b> — Unreal's {@code GameplayAbility.cpp:1849-1873} through
     * {@code FindActiveGameplayEffectHandle} ({@code AbilitySystemComponent.cpp:1401-1423}): an empty context, and nothing to
     * take off, for an ability no effect granted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theGrantedByEffectContextAndRemoveGrantedByEffect(GameTestHelper helper) {
        AbilityDef granted = idle("granted", AbilitySettings.NONE);
        EffectDef granting = GameplayEffects.define(EffectDef.builder("estest:surface_granting")
                .lasting(30f)
                .component(new EffectComponents.GrantAbilities(
                        List.of(EffectComponents.GrantAbilities.AbilityGrant.of(granted.id()))))
                .build());
        AbilitySystemComponent system = body();
        int effect = system.applyEffect(
                new EffectSpec(granting, 1, EffectContext.NONE.withAbility("estest:surface_giver", 4), null), 0);
        AbilitySpec grant = system.abilityNamed(granted.id());
        assertTrue(helper, "the effect granted it", grant != null);
        assertEq(helper, "found by its grant", effect, system.findActiveGameplayEffectHandle(grant.handle()));
        assertEq(helper, "with its stacks", 1, system.getCurrentStackCount(grant.handle()));
        system.tryActivateAbility(grant.handle());
        AbilityActivation run = system.activation(grant.handle());
        EffectContext context = run.getGrantedByEffectContext();
        assertEq(helper, "⭐ the granting effect's context", "estest:surface_giver", context.abilityId());
        assertEq(helper, "all of it", 4, context.abilityLevel());

        int plain = system.grantAbility(idle("not_granted", AbilitySettings.NONE), 1);
        system.tryActivateAbility(plain);
        AbilityActivation plainRun = system.activation(plain);
        assertTrue(
                helper,
                "⭐ none for an ability no effect granted",
                plainRun.getGrantedByEffectContext() == EffectContext.NONE);
        assertEq(helper, "nothing found", 0, system.findActiveGameplayEffectHandle(plain));
        assertEq(helper, "no stacks", 0, system.getCurrentStackCount(plain));
        plainRun.removeGrantedByEffect();
        assertTrue(helper, "and nothing taken off", system.effects().byHandle(effect) != null);

        // the owner's client, holding copies of the body's effects: Unreal's GrantedAbilityHandles is replicated
        AbilityCopies.Telling owner = loaded(new AbilityCopies.Telling());
        tell(system, owner);
        int copied = owner.findActiveGameplayEffectHandle(grant.handle());
        assertTrue(
                helper,
                "⭐ the owner's client finds the effect that granted it",
                copied > 0
                        && owner.effects().byHandle(copied) != null
                        && owner.effects().byHandle(copied).isMirror());
        assertEq(helper, "with its stacks", 1, owner.getCurrentStackCount(grant.handle()));
        assertTrue(helper, "it starts there", owner.tryActivateAbility(grant.handle()));
        assertEq(
                helper,
                "⭐ and a run there reads the granting effect's context",
                "estest:surface_giver",
                owner.activation(grant.handle()).getGrantedByEffectContext().abilityId());
        assertEq(helper, "nothing for one no effect granted", 0, owner.findActiveGameplayEffectHandle(plain));

        run.removeGrantedByEffect();
        assertTrue(helper, "⭐ the effect is off", system.effects().byHandle(effect) == null);
        assertTrue(
                helper,
                "⭐ and with it the ability, as its grant's policy says",
                system.abilityNamed(granted.id()) == null);

        // a grant taken away while its effect stays: the effect no longer says it made it (ASCA:721-735)
        int again = system.applyEffect(new EffectSpec(granting, 1, EffectContext.NONE, null), 0);
        AbilitySpec regranted = system.abilityNamed(granted.id());
        assertTrue(
                helper,
                "granted again",
                regranted != null && system.findActiveGameplayEffectHandle(regranted.handle()) == again);
        system.clearAbility(regranted.handle());
        assertEq(
                helper,
                "⭐ taken away: its effect is not found for it any more",
                0,
                system.findActiveGameplayEffectHandle(regranted.handle()));
        assertTrue(
                helper,
                "and the effect's grants are empty again",
                system.effects().byHandle(again).grantedAbilityHandles().isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>Get Context From Owner is the ability's context with the target data written on it</b> — Unreal's
     * {@code GameplayAbility.cpp:1789-1803}: this ability and its level, then each entry's origin.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void getContextFromOwnerWritesTheTargetDataOnTheAbilitysContext(GameTestHelper helper) {
        AbilityDef idle = idle("context", AbilitySettings.NONE);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(idle, 2);
        system.tryActivateAbility(handle);
        AbilityActivation run = system.activation(handle);

        EffectContext bare = run.getContextFromOwner(null);
        assertEq(helper, "⭐ the ability", idle.id(), bare.abilityId());
        assertEq(helper, "and its level", 2, bare.abilityLevel());
        assertTrue(helper, "nothing else", !bare.hasOrigin() && bare.hit() == null);
        EffectContext written = run.getContextFromOwner(TargetDataHandle.fromLocations(
                TargetingLocation.literal(new Vec3(1, 2, 3)), TargetingLocation.literal(new Vec3(4, 5, 6))));
        assertTrue(
                helper,
                "⭐ the target data's origin, written on",
                written.hasOrigin() && written.origin().equals(new Vec3(1, 2, 3)));
        assertEq(helper, "on the ability's context", idle.id(), written.abilityId());
        helper.succeed();
    }

    // ---- a spec on every body target data names (GameplayAbility.cpp:2081-2151) ----

    /** A hit by {@code from} on {@code target} at {@code point}, as an attack window makes one. */
    private static Hit hit(Body from, Entity target, Vec3 point) {
        return Hit.on(
                target,
                null,
                point,
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(from.pig, from.tree, "Slash", 1, 0, new AttackActions(), true));
    }

    /**
     * ⭐⭐⭐ <b>A spec goes on every body the target data names, each told its own hit</b> — Unreal's
     * {@code K2_ApplyGameplayEffectSpecToTarget} ({@code GameplayAbility.cpp:2131-2151}) copies the spec for each body with
     * that entry written on its context ({@code GameplayAbilityTargetTypes.cpp:31-63}); and Apply Gameplay Effect To
     * Target makes one spec — one Edit Spec Values — for all of them ({@code GameplayAbility.cpp:2105-2115}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpecGoesOnEveryBodyTargetDataNames(GameTestHelper helper) {
        buildFloor(helper);
        Body caster = body(helper, new BlockPos(1, 2, 1));
        Body a = body(helper, new BlockPos(3, 2, 1));
        Body b = body(helper, new BlockPos(1, 2, 3));
        for (int i = 0; i < 2; i++) {
            frameThenTick(caster.pig);
            frameThenTick(a.pig);
            frameThenTick(b.pig);
        }
        AtomicInteger edits = new AtomicInteger();
        AbilityDef aim = ability("aim", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void editSpecValues(AbilityActivation run, EffectSpec spec) {
                edits.incrementAndGet();
            }
        });
        int handle = caster.system.grantAbility(aim, 1);
        caster.system.tryActivateAbility(handle);
        AbilityActivation run = caster.system.activation(handle);
        TargetDataHandle data = TargetDataHandle.fromHits(List.of(
                hit(caster, a.pig, a.pig.position().add(0, 0.5, 0)),
                hit(caster, b.pig, b.pig.position().add(0, 0.9, 0))));

        EffectSpec spec = run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext());
        List<Integer> handles = run.applyGameplayEffectSpecToTarget(spec, data);
        assertEq(helper, "⭐ a handle for each body", 2, handles.size());
        ActiveEffect onA = a.system.effects().byHandle(handles.get(0));
        ActiveEffect onB = b.system.effects().byHandle(handles.get(1));
        assertTrue(helper, "on each", onA != null && onB != null);
        assertEq(
                helper,
                "⭐ each told its own hit",
                a.pig.getId(),
                onA.spec().context().hit().targetId());
        assertEq(
                helper,
                "the other its own",
                b.pig.getId(),
                onB.spec().context().hit().targetId());
        assertTrue(
                helper,
                "⭐ each a copy: the spec handed in is not changed",
                spec.context().hit() == null && onA.spec() != spec && onB.spec() != spec);
        assertEq(helper, "the spec was edited once, as it was made", 1, edits.get());

        List<Integer> again = run.applyGameplayEffectToTarget(
                ScriptContext.of(caster.tree.root(), caster.system, 0f, null, run), data, STAIN.id(), 1, 1);
        assertEq(helper, "Apply Gameplay Effect To Target: both", 2, again.size());
        assertEq(helper, "⭐ from one spec, edited once", 2, edits.get());
        caster.pig.discard();
        a.pig.discard();
        b.pig.discard();
        helper.succeed();
    }

    // ---- an ability's cost and cooldown are its own effects ----

    /**
     * ⭐⭐ <b>A cost and a cooldown come from the ability, on its body</b> — Unreal's {@code ApplyCooldown} / {@code ApplyCost}
     * put them on through {@code ApplyGameplayEffectToOwner} ({@code GameplayAbility.cpp:1106-1145}, {@code :2040-2054}),
     * whose context is {@code MakeEffectContext} ({@code :1907-1928}): the body as instigator and causer, and the ability.
     * So the body is their source, and it hears it applied them — Unreal's {@code OnGameplayEffectAppliedDelegateToTarget}
     * ({@code AbilitySystemComponent.cpp:1173-1176}). They used to name nobody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCostAndACooldownComeFromTheAbility(GameTestHelper helper) {
        buildFloor(helper);
        Body b = body(helper, new BlockPos(1, 2, 1));
        frameThenTick(b.pig);
        EffectDef cost = GameplayEffects.define(EffectDef.instant(
                "estest:surface_plain_cost", EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -1f)));
        EffectDef cooldown = GameplayEffects.define(EffectDef.builder("estest:surface_plain_cooldown")
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.of(tag("test.surface.plain_cooling"))))
                .build());
        AbilityDef paid = ability(
                "plainly_paid",
                AbilitySettings.of(null, null, null, null, null, cost.id(), cooldown.id()),
                () -> AbilityActivation::commitAbility);
        List<String> applied = new ArrayList<>();
        b.system
                .onGameplayEffectAppliedToTarget()
                .add(told -> applied.add(told.spec().def().id()));
        int handle = b.system.grantAbility(paid, 2);

        assertTrue(helper, "it starts and commits", b.system.tryActivateAbility(handle));
        ActiveEffect cooling = null;
        for (ActiveEffect effect : b.system.effects().list()) {
            if (effect.def().id().equals(cooldown.id())) {
                cooling = effect;
            }
        }
        assertTrue(helper, "it is cooling down", cooling != null);
        assertEq(
                helper,
                "⭐ the cooldown names the body as its instigator",
                b.pig.getId(),
                cooling.spec().context().instigatorId());
        assertEq(
                helper,
                "and its causer",
                b.pig.getId(),
                cooling.spec().context().causerId());
        assertEq(
                helper,
                "and the ability, at its level",
                paid.id() + " 2",
                cooling.spec().context().abilityId() + " "
                        + cooling.spec().context().abilityLevel());
        assertEq(helper, "⭐ the body is its source", b.pig.getId(), cooling.sourceId());
        assertEq(helper, "⭐ and heard it applied both, the cooldown first", List.of(cooldown.id(), cost.id()), applied);
        b.pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An effect a body put on itself deals its damage as nobody's</b> — a cost now names its ability's body (above),
     * and dealt as that body's own attack Minecraft refuses a player's cost when PvP is off or its team keeps friendly fire
     * off ({@code ServerPlayer.hurt}, {@code canHarmPlayer}), and credits the death to the body. Somebody else's effect is
     * still theirs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectABodyPutOnItselfHurtsAsNobodys(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var other = pig(helper, new BlockPos(3, 2, 1));
        EffectSpec own =
                new EffectSpec(STAIN, 1, EffectContext.from(pig, pig).withAbility("estest:surface_own", 1), null);
        com.lowdragmc.entitystudio.runtime.combat.EsDamageSource itself =
                com.lowdragmc.entitystudio.runtime.combat.EsDamage.effectSource(pig, own, null);
        assertTrue(
                helper,
                "⭐ a body's own effect is no attack by it",
                itself.getEntity() == null && itself.getDirectEntity() == null);
        assertTrue(helper, "but plain damage", itself.is(net.minecraft.world.damagesource.DamageTypes.GENERIC));
        EffectSpec theirs = new EffectSpec(STAIN, 1, EffectContext.from(other, other), null);
        assertTrue(
                helper,
                "somebody else's is theirs",
                com.lowdragmc.entitystudio.runtime.combat.EsDamage.effectSource(pig, theirs, null)
                                .getEntity()
                        == other);
        pig.discard();
        other.discard();
        helper.succeed();
    }

    // ---- the ability system's finds, cancels and blocks ----

    /**
     * ⭐⭐ <b>Find All Abilities With Tags: Exact Match is every one of the tags, and otherwise any — both up the tag tree</b>
     * — Unreal's {@code HasAll} / {@code HasAny} ({@code AbilitySystemComponent_Abilities.cpp:1091-1137}); it was a
     * tag-for-tag match here. And the query form ({@code :1140-1167}), whose empty query matches nothing, and the library's
     * Has Any Abilities With Asset Tag ({@code AbilitySystemBlueprintLibrary.cpp:1589-1601}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFindsMatchAsUnrealsDo(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        int heavy = system.grantAbility(idle("find_heavy", tagged("test.surface.attack.heavy")), 1);
        int light = system.grantAbility(idle("find_light", tagged("test.surface.attack.light test.surface.quick")), 1);
        int spell = system.grantAbility(idle("find_spell", tagged("test.surface.spell")), 1);

        assertEq(
                helper,
                "⭐ Exact Match: a parent tag is had by its children",
                List.of(heavy, light),
                system.findAllAbilitiesWithTags(tags("test.surface.attack"), true));
        assertEq(
                helper,
                "⭐ every one of them",
                List.of(light),
                system.findAllAbilitiesWithTags(tags("test.surface.attack test.surface.quick"), true));
        assertEq(
                helper,
                "⭐ without it, any of them",
                List.of(heavy, light, spell),
                system.findAllAbilitiesWithTags(tags("test.surface.attack test.surface.spell"), false));
        assertEq(
                helper,
                "no tags with Exact Match: every grant",
                List.of(heavy, light, spell),
                system.findAllAbilitiesWithTags(new GameplayTagContainer(), true));
        assertEq(
                helper,
                "no tags without: none",
                List.of(),
                system.findAllAbilitiesWithTags(new GameplayTagContainer(), false));

        assertEq(
                helper,
                "a query",
                List.of(heavy, light),
                system.findAllAbilitiesMatchingQuery(GameplayTagQuery.matchingAny(tags("test.surface.attack"))));
        assertEq(
                helper,
                "⭐ an empty query matches nothing",
                List.of(),
                system.findAllAbilitiesMatchingQuery(GameplayTagQuery.EMPTY));

        assertTrue(
                helper,
                "⭐ an asset tag, or one under it",
                AbilitySystemLibrary.hasAnyAbilitiesWithAssetTag(system, tag("test.surface.attack")));
        assertTrue(
                helper,
                "not one above them all",
                !AbilitySystemLibrary.hasAnyAbilitiesWithAssetTag(system, tag("test.surface.attack.heavy.charged")));
        assertTrue(
                helper,
                "nobody has nothing",
                !AbilitySystemLibrary.hasAnyAbilitiesWithAssetTag(null, tag("test.surface.attack")));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Cancel Ability, Cancel Abilities and Cancel All Abilities</b> — Unreal's {@code AbilitySystemComponent_Abilities.cpp:1304-1384}:
     * every grant of a class; every running one carrying any of With Tags (none if empty, all if not given) and none of
     * Without Tags; every running one — each but the run it ignores, and none that may not be cancelled.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCancelsAskWhatUnrealsAsk(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        AbilityDef heavyDef = idle("cancel_heavy", tagged("test.surface.attack.heavy"));
        int heavy = system.grantAbility(heavyDef, 1);
        int heavyAgain = system.grantAbility(heavyDef, 1);
        int light = system.grantAbility(idle("cancel_light", tagged("test.surface.attack.light")), 1);
        int spell = system.grantAbility(idle("cancel_spell", tagged("test.surface.spell")), 1);
        for (int handle : List.of(heavy, heavyAgain, light, spell)) {
            system.tryActivateAbility(handle);
        }

        assertEq(helper, "⭐ Cancel Ability: every grant of the class", 2, system.cancelAbility(heavyDef));
        assertTrue(
                helper,
                "the rest run on",
                !system.activations(light).isEmpty()
                        && !system.activations(spell).isEmpty());
        system.tryActivateAbility(heavy);
        assertEq(
                helper,
                "⭐ Without Tags spares",
                1,
                system.cancelAbilities(tags("test.surface.attack"), tags("test.surface.attack.light"), null));
        assertEq(
                helper,
                "⭐ an empty With Tags cancels nothing",
                0,
                system.cancelAbilities(new GameplayTagContainer(), null, null));
        assertEq(
                helper,
                "With Tags: any of them, up the tag tree",
                1,
                system.cancelAbilities(tags("test.surface.attack"), null, null));
        List<AbilitySpec> changed = new ArrayList<>();
        Runnable unheard = system.onAbilitySpecDirtied(changed::add);
        assertEq(helper, "nothing of those runs", 0, system.cancelAbilities(tags("test.surface.attack"), null, null));
        unheard.run();
        assertTrue(
                helper,
                "⭐ only running grants are looked at: an idle one is not even marked changed, as Unreal's "
                        + "IsActive filter skips its CancelAbilitySpec",
                changed.isEmpty());

        system.tryActivateAbility(heavy);
        system.tryActivateAbility(light);
        AbilityActivation spellRun = system.activation(spell);
        AbilityActivation heavyRun = system.activation(heavy);
        heavyRun.setCanBeCanceled(false);
        assertEq(
                helper,
                "⭐ Cancel All Abilities: all but the one ignored and the one that may not be",
                1,
                system.cancelAllAbilities(spellRun));
        assertTrue(helper, "the ignored one runs on", !system.activations(spell).isEmpty());
        assertTrue(
                helper,
                "and the one that may not be cancelled",
                !system.activations(heavy).isEmpty());
        assertTrue(helper, "the other is cancelled", system.activations(light).isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>Block Abilities With Tags is counted, and blocks the tags under it</b> — Unreal's {@code BlockAbilitiesWithTags} /
     * {@code UnBlockAbilitiesWithTags} ({@code AbilitySystemComponent_Abilities.cpp:1454-1462}) count on the same tags every
     * start asks ({@code AreAbilityTagsBlocked}, {@code :1448-1452}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blockAbilitiesWithTagsIsCounted(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        AbilityDef heavyDef = idle("block_heavy", tagged("test.surface.attack.heavy"));
        int heavy = system.grantAbility(heavyDef, 1);
        GameplayTagContainer attack = tags("test.surface.attack");

        system.blockAbilitiesWithTags(attack);
        system.blockAbilitiesWithTags(attack);
        assertTrue(
                helper,
                "⭐ a parent's block is its children's",
                system.areAbilityTagsBlocked(heavyDef.settings().assetTags()));
        assertTrue(helper, "so it does not start", !system.tryActivateAbility(heavy));
        system.unBlockAbilitiesWithTags(attack);
        assertTrue(helper, "⭐ counted: one block is left", !system.tryActivateAbility(heavy));
        system.unBlockAbilitiesWithTags(attack);
        assertTrue(helper, "none left: it starts", system.tryActivateAbility(heavy));
        helper.succeed();
    }

    /**
     * ⭐ <b>The grant lookups</b> — Unreal's {@code FindAbilitySpecFromClass}, {@code FindAbilitySpecFromInputID} and
     * {@code FindAllAbilitySpecsFromInputID} ({@code AbilitySystemComponent_Abilities.cpp:986-1056}), and
     * {@code HasActivatableTriggeredAbility} ({@code :2473-2494}): an ability's own trigger of exactly the tag, on a grant
     * that could start — not the grant's own triggers, as Unreal's does not look.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theGrantLookups(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        AbilityDef heavyDef = idle("lookup_heavy", tagged("test.surface.lookup.heavy"));
        AbilityDef lightDef = idle("lookup_light", AbilitySettings.NONE);
        int heavy = system.grantAbility(heavyDef, 1, 5);
        int light = system.grantAbility(lightDef, 1, 5);
        int other = system.grantAbility(heavyDef, 1, 6);

        assertEq(
                helper,
                "the first grant of a class",
                heavy,
                system.findAbilitySpecFromClass(heavyDef).handle());
        assertTrue(
                helper,
                "none of one not given",
                system.findAbilitySpecFromClass(idle("lookup_none", AbilitySettings.NONE)) == null);
        assertEq(
                helper,
                "the first on an input",
                heavy,
                system.findAbilitySpecFromInputID(5).handle());
        assertEq(
                helper,
                "every one on it",
                List.of(heavy, light),
                system.findAllAbilitySpecsFromInputID(5).stream()
                        .map(AbilitySpec::handle)
                        .toList());
        assertEq(
                helper,
                "the other input's",
                other,
                system.findAbilitySpecFromInputID(6).handle());
        assertTrue(helper, "none for no input", system.findAbilitySpecFromInputID(AbilitySpec.NO_INPUT) == null);

        AbilityDef pinged = ability(
                "lookup_pinged",
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent("test.surface.ping")),
                () -> run -> {});
        AbilityDef taggedPinged = ability(
                "lookup_tagged_pinged",
                AbilitySettings.of(tags("test.surface.lookup.pinged"), null, null, null, null, "", "")
                        .withTriggers(List.of(AbilityTrigger.onEvent("test.surface.pong"))),
                () -> run -> {});
        system.grantAbility(pinged, 1);
        system.grantAbility(taggedPinged, 1);
        system.grantAbility(lightDef, 1, AbilitySpec.NO_INPUT, List.of(AbilityTrigger.onEvent("test.surface.own")));
        assertTrue(
                helper,
                "⭐ an ability whose trigger is the tag",
                system.hasActivatableTriggeredAbility(tag("test.surface.ping")));
        assertTrue(helper, "exactly the tag", !system.hasActivatableTriggeredAbility(tag("test.surface.ping.child")));
        assertTrue(
                helper,
                "⭐ a grant's own trigger is not looked at, as Unreal's is not",
                !system.hasActivatableTriggeredAbility(tag("test.surface.own")));
        assertTrue(helper, "one that could start", system.hasActivatableTriggeredAbility(tag("test.surface.pong")));
        system.blockAbilitiesWithTags(tags("test.surface.lookup.pinged"));
        assertTrue(
                helper,
                "⭐ nor one that could not start",
                !system.hasActivatableTriggeredAbility(tag("test.surface.pong")));
        helper.succeed();
    }

    // ---- the library's grant lookups (AbilitySystemBlueprintLibrary.cpp:1490-1539) ----

    /**
     * ⭐⭐ <b>Get Gameplay Ability From Spec Handle: a Per Actor grant's instance, else what stands for its class; Is Active
     * of a running instance</b> — Unreal's {@code GetPrimaryInstance}, else the class default object with Is Instance false;
     * and {@code IsGameplayAbilityActive}, which refuses what is not an instance. What stands for the class is the same each
     * time, and never runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLibrarysGrantLookups(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        int kept = system.grantAbility(idle("library_kept", perActor(AbilitySettings.NONE)), 1);
        int each = system.grantAbility(idle("library_each", AbilitySettings.NONE), 1);
        int graph = system.grantAbility(
                AbilityDef.of("estest:surface_library_graph", entriesGraph(true, false), AbilitySettings.NONE), 1);

        var fromKept = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, kept);
        assertTrue(
                helper,
                "⭐ a Per Actor grant: its one instance",
                fromKept.isInstance() && fromKept.ability() == system.primaryInstance(kept));
        var fromEach = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, each);
        assertTrue(
                helper,
                "⭐ a Per Execution grant: what stands for its class",
                !fromEach.isInstance() && fromEach.ability() != null);
        assertTrue(
                helper,
                "the same each time",
                AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, each)
                                .ability()
                        == fromEach.ability());
        var fromGraph = AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, graph);
        assertTrue(
                helper,
                "a graph's too, though it asks nothing",
                !fromGraph.isInstance()
                        && fromGraph.ability() != null
                        && AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, graph)
                                        .ability()
                                == fromGraph.ability());
        assertTrue(
                helper,
                "nothing for a grant it has not got",
                AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(system, 9999)
                                .ability()
                        == null);
        assertTrue(
                helper,
                "nor with no ability system",
                AbilitySystemLibrary.getGameplayAbilityFromSpecHandle(null, kept)
                                .ability()
                        == null);

        assertTrue(
                helper,
                "a kept instance between runs is not active",
                !AbilitySystemLibrary.isGameplayAbilityActive(fromKept.ability()));
        system.tryActivateAbility(kept);
        assertTrue(helper, "⭐ running, it is", AbilitySystemLibrary.isGameplayAbilityActive(fromKept.ability()));
        system.tryActivateAbility(each);
        AbilityActivation run = system.activation(each);
        assertTrue(helper, "⭐ a run is not what stands for its class", run != fromEach.ability());
        assertTrue(helper, "a Per Execution run is", AbilitySystemLibrary.isGameplayAbilityActive(run));
        run.endAbility();
        assertTrue(helper, "⭐ ended, it is not", !AbilitySystemLibrary.isGameplayAbilityActive(run));
        assertTrue(
                helper,
                "⭐ what stands for a class never is",
                !AbilitySystemLibrary.isGameplayAbilityActive(fromEach.ability()));
        assertTrue(helper, "and that is said", WarnOnce.saidAny("is-gameplay-ability-active-default"));
        assertTrue(helper, "nothing is not", !AbilitySystemLibrary.isGameplayAbilityActive(null));
        assertTrue(
                helper,
                "⭐ the graph still starts, what stands for its class handed out",
                system.tryActivateAbility(graph));
        assertTrue(
                helper,
                "and its runs are its own",
                system.activation(graph) != null && system.activation(graph) != fromGraph.ability());
        system.primaryInstance(kept).endAbility();
        assertTrue(
                helper,
                "a kept instance whose run ended is not active",
                !AbilitySystemLibrary.isGameplayAbilityActive(fromKept.ability()));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Is Active holds through the ability's own end</b> — Unreal's {@code IsActive} ({@code GameplayAbility.cpp:210-226}):
     * a Per Actor instance's {@code bIsActive} goes false only after {@code K2_OnEndAbility} and the ended broadcasts
     * ({@code :819-849}); a Per Execution one is valid until the ability system lets go of it. So its On End and who hears
     * it end see it active, and after, it is not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void isActiveHoldsThroughTheAbilitysOwnEnd(GameTestHelper helper) {
        for (boolean kept : List.of(true, false)) {
            List<String> seen = new ArrayList<>();
            AbilityDef def = ability(
                    kept ? "active_kept" : "active_each",
                    kept ? perActor(AbilitySettings.NONE) : AbilitySettings.NONE,
                    () -> new GameplayAbility() {
                        @Override
                        public void onActivate(AbilityActivation run) {
                            seen.add("running " + AbilitySystemLibrary.isGameplayAbilityActive(run));
                            run.onGameplayAbilityEnded.add(ended ->
                                    seen.add("heard it end " + AbilitySystemLibrary.isGameplayAbilityActive(ended)));
                        }

                        @Override
                        public void onEnd(AbilityActivation run, boolean cancelled) {
                            seen.add("its own end " + AbilitySystemLibrary.isGameplayAbilityActive(run));
                        }
                    });
            AbilitySystemComponent system = body();
            int handle = system.grantAbility(def, 1);
            assertTrue(helper, "it starts", system.tryActivateAbility(handle));
            AbilityActivation run = system.activation(handle);
            run.endAbility();
            seen.add("after " + AbilitySystemLibrary.isGameplayAbilityActive(run));
            assertEq(
                    helper,
                    "⭐ active through its own end — " + (kept ? "Per Actor" : "Per Execution"),
                    List.of("running true", "its own end true", "heard it end true", "after false"),
                    seen);
        }
        helper.succeed();
    }

    /**
     * <pre>
     *   [Activate Ability] → seeBool("active", Is Active())     — its Gameplay Ability pin unwired
     * </pre>
     */
    private static CompoundTag isActiveGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel active = GraphAuthoring.addFunction(
                model, AbilitySystemLibrary.class, "isGameplayAbilityActive", new Vector2f(240, 200));
        NodeModel seen = probe(model, "seeBool", "active", 480, 0);
        GraphAuthoring.wire(model, activate, "next", seen, "trigger");
        GraphAuthoring.wire(model, active, MemberNodes.RESULT, seen, "value");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** ⭐ <b>Is Active, unwired, is the ability asking</b> — Unreal's {@code DefaultToSelf=GameplayAbility}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void isActiveUnwiredIsTheAbilityAsking(GameTestHelper helper) {
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(
                AbilityDef.of("estest:surface_is_active", isActiveGraph(), AbilitySettings.NONE), 1);
        Probes.seen.clear();
        system.tryActivateAbility(handle);
        assertEq(helper, "⭐ itself, running", List.of("active true"), List.copyOf(Probes.seen));
        helper.succeed();
    }

    // ---- a grant's own triggers (GameplayAbilitySpec.h:252-254) ----

    /**
     * ⭐⭐ <b>A grant's own triggers start it as its ability's do, count as triggers, and reach its owner</b> — Unreal's
     * {@code DynamicAbilityTriggers}: registered as it is given ({@code AbilitySystemComponent_Abilities.cpp:577-578}),
     * asked as a tag comes ({@code :2665-2667}), {@code IsTriggered} for Wait Ability Activate ({@code GameplayAbility.cpp:1930-1941}),
     * and replicated with the grant.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantsOwnTriggersStartItAndReachItsOwner(GameTestHelper helper) {
        List<String> ran = new ArrayList<>();
        AbilityDef plain = ability(
                "dynamic",
                AbilitySettings.NONE,
                () -> run -> ran.add(
                        run.event() == null ? "by name" : run.event().tag().name()));
        AbilitySystemComponent system = body();
        List<AbilityTrigger> own = List.of(
                AbilityTrigger.onEvent("test.surface.dynamic"), AbilityTrigger.onTagAdded("test.surface.dynamic_tag"));
        int handle = system.grantAbility(plain, 1, AbilitySpec.NO_INPUT, own);

        assertEq(
                helper,
                "⭐ an event its grant names starts it",
                1,
                system.handleGameplayEvent(GameplayEventData.of(tag("test.surface.dynamic"))));
        system.addLooseTag(tag("test.surface.dynamic_tag"));
        assertEq(
                helper,
                "⭐ and a tag its grant names",
                List.of("test.surface.dynamic", "test.surface.dynamic_tag"),
                ran);

        AbilityDef waiter = idle("dynamic_waiter", perActor(AbilitySettings.NONE));
        int waiting = system.grantAbility(waiter, 1);
        int untriggered = system.grantAbility(idle("dynamic_plain", AbilitySettings.NONE), 1);
        system.tryActivateAbility(waiting);
        AbilityActivation waiterRun = system.activation(waiting);
        List<String> heard = new ArrayList<>();
        WaitAbilityActivateTask task =
                WaitAbilityActivateTask.waitForAbilityActivate(waiterRun, null, null, false, false);
        task.onActivate.add(
                started -> heard.add(started.activatedAbility().spec().def().id()));
        waiterRun.beginTask(task);
        assertTrue(helper, "it starts by name too", system.tryActivateAbility(handle));
        assertTrue(helper, "and so does the other", system.tryActivateAbility(untriggered));
        assertEq(
                helper,
                "⭐ a grant with triggers of its own is a triggered one — left out unless asked for",
                List.of(system.ability(untriggered).def().id()),
                heard);

        // a tag that must stay on: its going cancels the run, as an ability's own Owned Tag Present does (:2687-2691)
        List<String> ends = new ArrayList<>();
        AbilityDef present = ability("dynamic_present", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void onEnd(AbilityActivation run, boolean cancelled) {
                ends.add("ended, cancelled " + cancelled);
            }
        });
        int presentHandle = system.grantAbility(
                present,
                1,
                AbilitySpec.NO_INPUT,
                List.of(AbilityTrigger.whileTagPresent("test.surface.dynamic_present")));
        system.addLooseTag(tag("test.surface.dynamic_present"));
        assertTrue(
                helper,
                "⭐ a tag its grant needs present starts it",
                !system.activations(presentHandle).isEmpty());
        system.removeLooseTag(tag("test.surface.dynamic_present"));
        assertTrue(
                helper,
                "⭐ and its going cancels it",
                system.activations(presentHandle).isEmpty() && ends.equals(List.of("ended, cancelled true")));

        AbilityCopies.Telling owner = loaded(new AbilityCopies.Telling());
        tell(system, owner);
        assertEq(
                helper,
                "⭐ the owner's copy holds the grant's own triggers",
                own,
                owner.ability(handle).dynamicAbilityTriggers());
        assertTrue(helper, "and counts it triggered", owner.ability(handle).isTriggered());
        assertTrue(
                helper,
                "a grant without has none",
                owner.ability(untriggered).dynamicAbilityTriggers().isEmpty());
        ran.clear();
        owner.handleGameplayEvent(GameplayEventData.of(tag("test.surface.dynamic")));
        assertEq(
                helper,
                "⭐ and an event its grant names starts it there, predicted",
                List.of("test.surface.dynamic"),
                ran);
        assertTrue(
                helper,
                "the server asked to run it too: " + owner.told,
                owner.told.stream().anyMatch(said -> said.startsWith("try ")));
        helper.succeed();
    }
}
