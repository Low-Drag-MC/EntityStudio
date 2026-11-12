package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToSelfTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectBlockedImmunityTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectStackChangeTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The effect tasks, placed as a script places them</b> (doc 33 §26) — Unreal's {@code WaitGameplayEffect*} ability
 * tasks, which are not hand-written nodes: each is a function of its task class, and the node the menu places for it
 * is the async one the script-member build gives every function returning a task with delegates
 * ({@code MemberNodes.CallTask}). So each test is also the framework's: the node starts the task, goes on by
 * {@code Then}, and fires a delegate's output with its payload's properties on the outputs.
 *
 * <p>Read off marks the graph applies to its own body, as {@link AbilityGameTest} reads them — an ability's variables
 * go when it ends, which is what most of these assert happened.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectTasksGameTest {

    private static final float EPS = 1e-4f;
    private static final String ABILITY = "estest:effect_task_ability";
    private static final String MARK_SET = "estest:effect_task_marks";
    private static final String HEARD = "estest:task_heard";
    private static final String OTHER = "estest:task_other";
    private static final String THEN = "estest:task_then";
    private static final String HEARD_REF = "estest:task_heard_mark";
    private static final String OTHER_REF = "estest:task_other_mark";
    private static final String THEN_REF = "estest:task_then_mark";
    private static final String BUFF_REF = "estest:task_buff";
    private static final String STACKING_REF = "estest:task_stacking";
    private static final String INSTANT_REF = "estest:task_instant";
    private static final GameplayTag MARKED = GameplayTag.of("buff.task.marked");
    private static final GameplayTag FIRE = GameplayTag.of("damage.task.fire");
    /** An instant effect the task below waits for, and a lasting one an On End takes off — told apart by asset tag. */
    private static final String ECHO_REF = "estest:task_echo";

    private static final String WARD_REF = "estest:task_ward_on";
    private static final GameplayTag ECHO = GameplayTag.of("effect.task.echo");
    private static final GameplayTag WARDED = GameplayTag.of("buff.task.warded");
    /** What the ability holds while it runs — the reading that says whether a chain ran before its End or after. */
    private static final String CASTING = "state.task.casting";

    static {
        AttributeSets.define(AttributeSetDef.of(
                MARK_SET,
                AttributeDef.atLeast(HEARD, 0f, 0f),
                AttributeDef.atLeast(OTHER, 0f, 0f),
                AttributeDef.atLeast(THEN, 0f, 0f)));
    }

    private EffectTasksGameTest() {}

    private static EffectDef effect(String ref) {
        return switch (ref) {
            case HEARD_REF -> EffectDef.instant(HEARD_REF, EffectModifier.of(HEARD, ModOp.ADD_BASE, 1f));
            case OTHER_REF -> EffectDef.instant(OTHER_REF, EffectModifier.of(OTHER, ModOp.ADD_BASE, 1f));
            case THEN_REF -> EffectDef.instant(THEN_REF, EffectModifier.of(THEN, ModOp.ADD_BASE, 1f));
            case BUFF_REF -> EffectDef.builder(BUFF_REF).lasting(30f).build();
            case STACKING_REF ->
                EffectDef.builder(STACKING_REF)
                        .lasting(30f)
                        .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                        .build();
            case INSTANT_REF ->
                EffectDef.instant(INSTANT_REF, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
            case ECHO_REF ->
                EffectDef.builder(ECHO_REF)
                        .duration(com.lowdragmc.entitystudio.core.effects.EffectDuration.INSTANT)
                        .modifier(EffectModifier.of(THEN, ModOp.ADD_BASE, 1f))
                        .component(new EffectComponents.AssetTags(GameplayTagContainer.of(ECHO)))
                        .build();
            case WARD_REF ->
                EffectDef.builder(WARD_REF)
                        .lasting(30f)
                        .component(new EffectComponents.AssetTags(GameplayTagContainer.of(WARDED)))
                        .build();
            default -> null;
        };
    }

    private record Fixture(LivingEntity pig, AbilitySystemComponent system, int ability) {
        float marks(String attribute) {
            return system.attribute(attribute);
        }

        boolean running() {
            return system.ability(ability).isActive();
        }
    }

    private static Fixture fixture(GameTestHelper helper, CompoundTag graph) {
        return fixture(helper, graph, null);
    }

    /** The same, the ability holding {@code ownedWhileActive} while it runs. */
    private static Fixture fixture(GameTestHelper helper, CompoundTag graph, @Nullable String ownedWhileActive) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        AbilityDef def = ownedWhileActive == null
                ? AbilityDef.of(ABILITY, graph)
                : AbilityDef.of(
                        ABILITY,
                        graph,
                        com.lowdragmc.entitystudio.core.ability.AbilitySettings.of(
                                GameplayTagContainer.EMPTY,
                                new GameplayTagRequirements(),
                                GameplayTagContainer.parse(ownedWhileActive),
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.EMPTY,
                                "",
                                ""));
        var assets = withAbilities(
                withEffects(clipLibrary(ref -> null, ref -> null), EffectTasksGameTest::effect),
                ref -> ABILITY.equals(ref) ? def : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
        });
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
        for (int i = 0; i < 2; i++) {
            frameThenTick(pig);
        }
        return new Fixture(pig, system, system.grantAbility(def, 1));
    }

    /** An Apply Gameplay Effect To Self of {@code ref}, placed at {@code x}. */
    private static NodeModel apply(CustomGraphModelImpl model, String ref, float x, float y) {
        NodeModel node = addApplyEffectToSelf(model, new Vector2f(x, y));
        setInputConstant(node, EFFECT_CLASS_PIN, ref);
        return node;
    }

    private static NodeModel end(CustomGraphModelImpl model, float x, float y) {
        return addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(x, y));
    }

    // ---- the node itself ----

    /**
     * ⭐ <b>A task function is placed as a task node, and only where a task can be held</b> — the menu offers the effect
     * tasks in an ability's graph and not a character script's, as Unreal offers its latent ability calls only in a
     * {@code GameplayAbility} Blueprint; the node has {@code Then}, an output per delegate and the payload's properties,
     * and no pin for the owning ability.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskFunctionIsATaskNodeOfferedWhereATaskCanBeHeld(GameTestHelper helper) {
        Supplier<List<String>> inAbility = () -> offered(EsAbilityGraph.class);
        assertTrue(
                helper,
                "an ability's graph offers Wait For Gameplay Effect Removed: " + inAbility.get(),
                inAbility.get().contains("waitForGameplayEffectRemoved"));
        assertTrue(
                helper,
                "a character script's does not",
                !offered(EsScriptGraph.class).contains("waitForGameplayEffectRemoved"));

        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel wait = addFunction(
                model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved", new Vector2f(0, 0));
        assertTrue(
                helper,
                "placed as a task node",
                ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel) wait).getNode()
                        instanceof MemberNodes.CallTask);
        for (String output : List.of(
                "next",
                "onRemoved",
                "invalidHandle",
                MemberNodes.RESULT,
                "prematureRemoval",
                "stackCount",
                "effectContext")) {
            assertTrue(helper, "it has " + output, wait.getOutputsById().containsKey(output));
        }
        assertTrue(helper, "and a pin for the handle", wait.getInputsById().containsKey("handle"));
        assertTrue(
                helper,
                "but none for the ability it waits in",
                !wait.getInputsById().containsKey("owningAbility"));

        MemberNodes.mirror(model);
        String saved = model.serializeNBT(Platform.getFrozenRegistry()).toString();
        assertTrue(
                helper,
                "a save writes its delegates' outputs down, so a task that goes missing keeps its wires",
                saved.contains("flow\tonRemoved") && saved.contains("flow\tinvalidHandle"));
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .map(Member::name)
                .toList();
    }

    // ---- Wait For Gameplay Effect Removed ----

    /**
     * <pre>
     *   [Activate] → Apply(buff) → Wait For Gameplay Effect Removed(handle) →Then→ Apply(then)
     *                                                                        →On Removed→ Branch(premature) → Apply(heard) → End
     * </pre>
     */
    private static CompoundTag waitsForRemoval() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel buff = apply(model, BUFF_REF, 200, 0);
        wire(model, activate, "next", buff, "trigger");
        NodeModel wait = addFunction(
                model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved", new Vector2f(400, 0));
        wire(model, buff, "next", wait, "trigger");
        wire(model, buff, MemberNodes.RESULT, wait, "handle");
        NodeModel then = apply(model, THEN_REF, 600, -150);
        wire(model, wait, "next", then, "trigger");
        NodeModel premature = addNode(model, BranchNode.class, new Vector2f(600, 0));
        wire(model, wait, "onRemoved", premature, "in");
        wire(model, wait, "prematureRemoval", premature, "cond");
        NodeModel heard = apply(model, HEARD_REF, 800, 0);
        wire(model, premature, "trueExec", heard, "trigger");
        wire(model, heard, "next", end(model, 1000, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>Wait For Gameplay Effect Removed</b> — the ability goes on by {@code Then}, and when the effect comes off
     * {@code On Removed} fires with its removal info on the outputs; once, and the task is done.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWaitsForItsEffectToComeOff(GameTestHelper helper) {
        Fixture f = fixture(helper, waitsForRemoval());
        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "went on by Then", 1f, f.marks(THEN), EPS);
        assertTrue(helper, "and is waiting", f.running());
        assertEq(helper, "nothing heard yet", 0f, f.marks(HEARD), EPS);

        f.system.removeEffect(f.system.effectNamed(BUFF_REF).handle());
        assertEq(helper, "On Removed fired, and its info said premature", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and the ability ended down it", !f.running());
        helper.succeed();
    }

    /** <pre>[Activate] → Apply(instant) → Wait For Gameplay Effect Removed →Invalid Handle→ Apply(other) → End</pre> */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandleThatNamesNothingIsAnsweredAtOnce(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel hit = apply(model, INSTANT_REF, 200, 0);
        wire(model, activate, "next", hit, "trigger");
        NodeModel wait = addFunction(
                model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved", new Vector2f(400, 0));
        wire(model, hit, "next", wait, "trigger");
        wire(model, hit, MemberNodes.RESULT, wait, "handle");
        NodeModel invalid = apply(model, OTHER_REF, 600, 0);
        wire(model, wait, "invalidHandle", invalid, "trigger");
        wire(model, invalid, "next", end(model, 800, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "an instant effect's handle names nothing: Invalid Handle", 1f, f.marks(OTHER), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A task goes with its ability</b>: ended before the effect comes off, nothing is fired into it — and nothing
     * of the task is left listening. The second is its own reading: three gates stop a leaked listener firing anything
     * (the task's, the activation's, the cancel), so "nothing fired" alone would pass with the listener still there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskGoesWithItsAbility(GameTestHelper helper) {
        Fixture f = fixture(helper, waitsForRemoval());
        f.system.tryActivateAbility(f.ability);
        var buff = f.system.effectNamed(BUFF_REF);
        assertTrue(
                helper,
                "while it waits, it listens to the buff",
                !buff.events().onEffectRemoved.isEmpty());
        f.system.endAbility(f.ability, true);
        assertTrue(helper, "ended, it does not", buff.events().onEffectRemoved.isEmpty());
        f.system.removeEffect(buff.handle());
        assertEq(helper, "the removal came after the ability ended, and fired nothing", 0f, f.marks(HEARD), EPS);
        helper.succeed();
    }

    // ---- a delegate's chain runs inside the broadcast, as Unreal's VM runs it ----

    /**
     * ⚠️⚠️ <b>A chain that applies what its own task waits for is told once, not for ever</b> — Unreal's recursion
     * guard ({@code AbilityTask_WaitGameplayEffectApplied.cpp:92-104}), which only works because the chain runs inside
     * the broadcast: the second application arrives while the first is still being told, and is not.
     *
     * <pre>
     *   [Activate] → Wait Gameplay Effect Applied To Self(asset query any(echo)) → Then → Apply(echo)
     *                                                                             → On Applied → Apply(echo) → Apply(heard)
     * </pre>
     *
     * <p>It used to queue the chain behind the run instead, where the guard was already let go: each echo was heard
     * afresh and queued another, and the server's tick never came back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChainThatAppliesWhatItsTaskWaitsForIsToldOnce(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(
                model,
                WaitGameplayEffectAppliedToSelfTask.class,
                "waitGameplayEffectAppliedToSelfQuery",
                new Vector2f(200, 0));
        wire(model, activate, "next", wait, "trigger");
        setInputConstant(wait, "assetTagQuery", "any(" + ECHO.name() + ")");
        NodeModel first = apply(model, ECHO_REF, 400, 0);
        wire(model, wait, "next", first, "trigger");
        NodeModel again = apply(model, ECHO_REF, 400, 200);
        wire(model, wait, "onApplied", again, "trigger");
        NodeModel heard = apply(model, HEARD_REF, 600, 200);
        wire(model, again, "next", heard, "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "the echo went on twice: Then's, and the one its chain applied", 2f, f.marks(THEN), EPS);
        assertEq(helper, "and was heard once — the second arrived inside the first's telling", 1f, f.marks(HEARD), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A delegate's chain runs before the End Ability that follows the broadcast</b> — Unreal's VM runs it inside
     * the broadcast, while the ability is whole.
     *
     * <pre>
     *   [Activate] → Wait Gameplay Effect Applied To Self(asset query any(echo), trigger once) → Then → Apply(echo) → End
     *                On Applied → Branch(has state.task.casting) →true→ Apply(heard) / →false→ Apply(other)
     * </pre>
     *
     * <p>It used to be queued behind the run, which had ended the ability by the time it came round: the chain read a
     * body that no longer held what the ability holds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDelegatesChainRunsBeforeTheEndThatFollowsIt(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(
                model,
                WaitGameplayEffectAppliedToSelfTask.class,
                "waitGameplayEffectAppliedToSelfQuery",
                new Vector2f(200, 0));
        wire(model, activate, "next", wait, "trigger");
        setInputConstant(wait, "assetTagQuery", "any(" + ECHO.name() + ")");
        setInputConstant(wait, "triggerOnce", true);
        NodeModel echo = apply(model, ECHO_REF, 400, 0);
        wire(model, wait, "next", echo, "trigger");
        wire(model, echo, "next", end(model, 600, 0), "trigger");
        NodeModel casting =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(400, 350));
        setInputConstant(casting, "tagToCheck", CASTING);
        NodeModel whole = addNode(model, BranchNode.class, new Vector2f(600, 200));
        wire(model, wait, "onApplied", whole, "in");
        wire(model, casting, MemberNodes.RESULT, whole, "cond");
        wire(model, whole, "trueExec", apply(model, HEARD_REF, 800, 150), "trigger");
        wire(model, whole, "falseExec", apply(model, OTHER_REF, 800, 300), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()), CASTING);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "the chain ran while the ability still held its tag", 1f, f.marks(HEARD), EPS);
        assertEq(helper, "not after it had let go", 0f, f.marks(OTHER), EPS);
        assertTrue(helper, "and the ability ended down Then", !f.running());
        helper.succeed();
    }

    /**
     * ⚠️ <b>An On End that takes off what its own task waits on is heard</b> — Unreal's ability is still active inside
     * {@code K2_OnEndAbility} ({@code GameplayAbility.cpp:819}, inactive at {@code :847}), so its tasks still broadcast.
     *
     * <pre>
     *   [Activate] → Apply(ward) → Wait For Gameplay Effect Removed →On Removed→ Apply(heard)
     *   [On End]   → Remove Active Effects Matching Query(any(buff.task.warded))
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOnEndThatTakesTheEffectOffIsHeardByItsOwnTask(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel ward = apply(model, WARD_REF, 200, 0);
        wire(model, activate, "next", ward, "trigger");
        NodeModel wait = addFunction(
                model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved", new Vector2f(400, 0));
        wire(model, ward, "next", wait, "trigger");
        wire(model, ward, MemberNodes.RESULT, wait, "handle");
        wire(model, wait, "onRemoved", apply(model, HEARD_REF, 600, 0), "trigger");
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 300));
        NodeModel cure = addFunction(
                model, AbilitySystemComponent.class, "removeActiveEffectsMatchingQuery", new Vector2f(200, 300));
        setInputConstant(cure, "query", "any(" + WARDED.name() + ")");
        wire(model, ended, "next", cure, "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertTrue(helper, "and waits on its ward", f.running() && f.system.effectNamed(WARD_REF) != null);
        f.system.endAbility(f.ability, true);
        assertTrue(helper, "its On End took the ward off", f.system.effectNamed(WARD_REF) == null);
        assertEq(helper, "and its task heard it, inside On End", 1f, f.marks(HEARD), EPS);
        helper.succeed();
    }

    // ---- a task of another mod's: a plain ScriptTask reaching its host through a hidden pin ----

    /**
     * <b>A task another mod could write</b>: not an ability task, a {@link ScriptTask} whose factory takes the run's
     * {@link ScriptTaskHost} hidden — what it ends itself by — and whose delegate hands over nothing ({@code Void}).
     * Pinged from outside, as a mod's own event would.
     */
    public static final class Ping implements ScriptTask {

        /** Every ping waiting right now. */
        static final List<Ping> WAITING = new java.util.ArrayList<>();

        /** Pinged. */
        @ScriptDelegate
        public final MulticastDelegate<Void> onPing = new MulticastDelegate<>();

        private final ScriptTaskHost host;
        private final boolean once;

        private Ping(ScriptTaskHost host, boolean once) {
            this.host = host;
            this.once = once;
        }

        /**
         * Waits for a ping.
         *
         * @param host the run holding it
         * @param once end after the first
         * @return the task
         */
        @ScriptCallable
        public static Ping waitForPing(@ScriptPin(hidden = true) ScriptTaskHost host, boolean once) {
            return new Ping(host, once);
        }

        @Override
        public void activate() {
            WAITING.add(this);
        }

        @Override
        public void cancel() {
            WAITING.remove(this);
        }

        static void pingAll() {
            for (Ping ping : List.copyOf(WAITING)) {
                ping.onPing.broadcast(null);
                if (ping.once) {
                    ping.host.endTask(ping);
                }
            }
        }
    }

    /**
     * ⭐ <b>A task of another mod's is placed and run as ours are</b> — a node whose only outputs are {@code Then},
     * {@code Async Task} and the delegate's (nothing handed over, so nothing more), and the host handed in hidden.
     *
     * <pre>
     *   [Activate] → Wait For Ping(once = false) → On Ping → Apply(heard)
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskAnotherModWritesIsPlacedAndRunAsOursAre(GameTestHelper helper) {
        Ping.WAITING.clear();
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel ping = addFunction(model, Ping.class, "waitForPing", new Vector2f(300, 0));
        wire(model, activate, "next", ping, "trigger");
        wire(model, ping, "onPing", apply(model, HEARD_REF, 600, 0), "trigger");
        assertTrue(
                helper,
                "placed as a task node",
                ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel) ping).getNode()
                        instanceof MemberNodes.CallTask);
        java.util.Set<String> outputs =
                new java.util.HashSet<>(ping.getOutputsById().keySet());
        assertEq(
                helper,
                "with Then, Async Task and On Ping, and nothing handed over",
                java.util.Set.of(MemberNodes.NEXT, MemberNodes.RESULT, "onPing"),
                outputs);
        assertTrue(helper, "and no pin for its host", !ping.getInputsById().containsKey("host"));
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "and waits", 1, Ping.WAITING.size());
        Ping.pingAll();
        assertEq(helper, "a ping is heard", 1f, f.marks(HEARD), EPS);
        Ping.pingAll();
        assertEq(helper, "and every ping after it, while it waits", 2f, f.marks(HEARD), EPS);
        f.system.endAbility(f.ability, true);
        assertEq(helper, "ended with its ability", 0, Ping.WAITING.size());
        helper.succeed();
    }

    /**
     * ⭐ A task node reached again starts another task beside the one still waiting, as each execution of Unreal's
     * async node calls its factory anew (doc 47 §13.3) — both come back through the node — and a task that ends itself
     * leaves the run's list.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskNodeReachedAgainStartsAnotherBesideIt(GameTestHelper helper) {
        Ping.WAITING.clear();
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel again = addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        setOption(again, "name", "again");
        NodeModel ping = addFunction(model, Ping.class, "waitForPing", new Vector2f(300, 300));
        setInputConstant(ping, "once", true);
        wire(model, again, "next", ping, "trigger");
        wire(model, ping, "onPing", apply(model, HEARD_REF, 600, 300), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        var run = f.system.activation(f.ability);
        run.callCustomScriptEvent("again", null);
        Ping first = Ping.WAITING.getFirst();
        run.callCustomScriptEvent("again", null);
        assertEq(helper, "reached twice, two tasks wait", 2, Ping.WAITING.size());
        Ping second = Ping.WAITING.get(1);
        assertTrue(helper, "the first still among them", Ping.WAITING.getFirst() == first && second != first);
        Ping.pingAll();
        assertEq(helper, "one ping is heard by each, through the one node", 2f, f.marks(HEARD), EPS);
        assertEq(helper, "each ended itself through its host", 0, Ping.WAITING.size());
        assertTrue(helper, "and left the run's list", !run.hasTask(first) && !run.hasTask(second));
        run.callCustomScriptEvent("again", null);
        assertEq(helper, "reached again, it starts one more", 1, Ping.WAITING.size());
        f.system.endAbility(f.ability, true);
        assertEq(helper, "which the ability ending takes away", 0, Ping.WAITING.size());
        helper.succeed();
    }

    /**
     * ⭐ A wait whose chain sets it off again runs inside itself — and is stopped at Unreal's script recursion limit
     * (120) and said, rather than taking the server down with a stack overflow.
     *
     * <pre>
     *   [Activate] → Wait Gameplay Event(ping) →Event Received→ Apply(heard) → Send Gameplay Event(ping)
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitThatSetsItselfOffIsStoppedAtTheRecursionLimit(GameTestHelper helper) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.forget();
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.class,
                "waitGameplayEvent",
                new Vector2f(300, 0));
        setInputConstant(wait, "eventTag", "test.tasks.ping");
        wire(model, activate, "next", wait, "trigger");
        NodeModel heard = apply(model, HEARD_REF, 600, 0);
        wire(model, wait, "eventReceived", heard, "trigger");
        NodeModel send = addFunction(model, AbilityActivation.class, "sendGameplayEvent", new Vector2f(900, 0));
        setInputConstant(send, "eventTag", "test.tasks.ping");
        wire(model, heard, "next", send, "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        f.system.handleGameplayEvent(
                com.lowdragmc.entitystudio.core.ability.GameplayEventData.of(GameplayTag.of("test.tasks.ping")));
        assertEq(
                helper,
                "⭐ heard as deep as the limit, and no deeper",
                (float) MemberNodes.CallTask.RECURSE_LIMIT,
                f.marks(HEARD),
                EPS);
        assertTrue(
                helper, "and said so", com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("member-task-recursion:"));
        f.system.endAbility(f.ability, true);
        helper.succeed();
    }

    /**
     * ⭐ A task started from On End runs, as Unreal's does — On End runs while the ability is still active — and the
     * sweep right after takes it: one answered at once answers.
     *
     * <pre>
     *   [On End] → Wait Gameplay Tag Removed(absent) →Removed→ Apply(heard)
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskStartedFromOnEndRuns(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 300));
        NodeModel wait = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask.class,
                "waitGameplayTagRemove",
                new Vector2f(300, 300));
        setInputConstant(wait, "tag", "test.tasks.absent");
        wire(model, ended, "next", wait, "trigger");
        wire(model, wait, "removed", apply(model, HEARD_REF, 600, 300), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        int listeners = f.system.tagListenerCount();
        f.system.endAbility(f.ability, false);
        assertEq(helper, "⭐ the wait On End started answered at once", 1f, f.marks(HEARD), EPS);
        assertEq(helper, "and the sweep after it took its listener", listeners, f.system.tagListenerCount());
        helper.succeed();
    }

    // ---- Wait For Gameplay Effect Stack Change ----

    /**
     * <pre>
     *   [Activate] → Apply(stacking) → Wait For Gameplay Effect Stack Change(handle) →On Change→ Branch(new ≥ 3) →
     *                                                                                 true: Apply(heard) → End
     *                                                                                 false: Apply(other)
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsEachStackAnEffectGains(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel stack = apply(model, STACKING_REF, 200, 0);
        wire(model, activate, "next", stack, "trigger");
        NodeModel wait = addFunction(
                model,
                WaitGameplayEffectStackChangeTask.class,
                "waitForGameplayEffectStackChange",
                new Vector2f(400, 0));
        wire(model, stack, "next", wait, "trigger");
        wire(model, stack, MemberNodes.RESULT, wait, "handle");
        NodeModel three = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode.class, new Vector2f(600, 100));
        wire(model, wait, "newStackCount", three, "a");
        setInputConstant(three, "b", 3f);
        NodeModel enough = addNode(model, BranchNode.class, new Vector2f(800, 0));
        wire(model, wait, "onChange", enough, "in");
        wire(model, three, "out", enough, "cond");
        NodeModel heard = apply(model, HEARD_REF, 1000, 0);
        wire(model, enough, "trueExec", heard, "trigger");
        wire(model, heard, "next", end(model, 1200, 0), "trigger");
        NodeModel other = apply(model, OTHER_REF, 1000, 150);
        wire(model, enough, "falseExec", other, "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        f.system.tryActivateAbility(f.ability);
        f.system.applyEffect(EffectSpec.of(effect(STACKING_REF)), 0);
        assertEq(helper, "the second stack was heard, and its count read two", 1f, f.marks(OTHER), EPS);
        assertTrue(helper, "and it waits on", f.running());
        f.system.applyEffect(EffectSpec.of(effect(STACKING_REF)), 0);
        assertEq(helper, "the third was heard with its count", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    // ---- Wait Gameplay Effect Applied To Self ----

    /**
     * <pre>
     *   [Activate] → Wait Gameplay Effect Applied To Self(assetTagRequirements = Make(require buff.task.marked),
     *                triggerOnce) →On Applied→ Apply(heard) → End
     * </pre>
     *
     * <p>⚠️ Its own mark is an application too — which is why the filter is there: without it the task hears the mark
     * it applies in answer, and a Trigger Once is what stops that being for ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsTheEffectsItsFiltersLetThrough(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel requirements = addFunction(
                model, GameplayTagRequirements.class, "makeGameplayTagRequirements", new Vector2f(200, 200));
        setInputConstant(
                requirements, "requireTags", GameplayTagContainer.of(MARKED).write());
        NodeModel wait = addFunction(
                model,
                WaitGameplayEffectAppliedToSelfTask.class,
                "waitGameplayEffectAppliedToSelf",
                new Vector2f(400, 0));
        wire(model, activate, "next", wait, "trigger");
        wire(model, requirements, MemberNodes.RESULT, wait, "assetTagRequirements");
        setInputConstant(wait, "triggerOnce", true);
        NodeModel heard = apply(model, HEARD_REF, 600, 0);
        wire(model, wait, "onApplied", heard, "trigger");
        wire(model, heard, "next", end(model, 800, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        f.system.tryActivateAbility(f.ability);
        f.system.applyEffect(EffectSpec.of(effect(BUFF_REF)), 0);
        assertEq(helper, "an effect without the tag is let past", 0f, f.marks(HEARD), EPS);
        f.system.applyEffect(EffectSpec.of(effect(BUFF_REF)).addDynamicAssetTags(GameplayTagContainer.of(MARKED)), 0);
        assertEq(helper, "one carrying it is heard", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    // ---- Wait Gameplay Effect Blocked By Immunity ----

    /** <pre>[Activate] → Wait Gameplay Effect Blocked By Immunity →Blocked→ Apply(heard) → End</pre> */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsAnImmunityTurnAnEffectAway(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(
                model,
                WaitGameplayEffectBlockedImmunityTask.class,
                "waitGameplayEffectBlockedByImmunity",
                new Vector2f(200, 0));
        wire(model, activate, "next", wait, "trigger");
        NodeModel heard = apply(model, HEARD_REF, 400, 0);
        wire(model, wait, "blocked", heard, "trigger");
        wire(model, heard, "next", end(model, 600, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));
        f.system.applyEffect(
                EffectSpec.of(EffectDef.builder("estest:task_ward")
                        .infinite()
                        .component(new EffectComponents.Immunity(
                                GameplayTagQuery.matchingAny(GameplayTagContainer.of(FIRE))))
                        .build()),
                0);

        f.system.tryActivateAbility(f.ability);
        int refused = f.system.applyEffect(
                EffectSpec.of(EffectDef.builder("estest:task_burn")
                        .lasting(3f)
                        .component(new EffectComponents.AssetTags(GameplayTagContainer.of(FIRE)))
                        .build()),
                0);
        assertEq(helper, "the burn was turned away", -1, refused);
        assertEq(helper, "and the ability heard it", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and ended down it", !f.running());
        helper.succeed();
    }

    /** The removal info a task hands over is the one a Break takes apart — its struct is a table. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRemovalInfoIsAStructAScriptTakesApart(GameTestHelper helper) {
        assertTrue(
                helper,
                "Effect Removal Info has a Break",
                ScriptMembers.of(EffectRemovalInfo.class).struct() != null);
        helper.succeed();
    }
}
