package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.RepeatTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeRatioThresholdTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeThresholdTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagCountChangedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagQueryTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitMovementModeChangeTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitVelocityChangeTask;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The ability tasks doc 33 §37.1 adds (37a1)</b> — tasks that tick, tasks that wait on the body, and Unreal 5.8's
 * Wait Delay, Repeat Action, the two attribute thresholds, Wait Gameplay Tag Count Change, Wait Gameplay Tag Query, Wait
 * Velocity Change and Wait Movement Mode Change, each against its source.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityWaitTasksGameTest {

    private static final String SET = "estest:wait_tasks_set";
    private static final String HP = "estest:wait_hp";
    private static final String HP_MAX = "estest:wait_hp_max";
    private static final GameplayTag MARK = GameplayTag.of("test.wait_tasks.mark");
    private static final GameplayTag MARK_CHILD = GameplayTag.of("test.wait_tasks.mark.child");
    private static final String SCRIPT_REF = "estest:wait_tasks_script";

    static {
        AttributeSets.define(
                AttributeSetDef.of(SET, AttributeDef.atLeast(HP, 0f, 0f), AttributeDef.atLeast(HP_MAX, 0f, 0f)));
    }

    private AbilityWaitTasksGameTest() {}

    /**
     * What a test graph calls to write down what reached it — a fixture, as {@code AbilitySurfaceGameTest.Probes} is.
     * Read and cleared by one test at a time.
     */
    public static final class Probes {
        static final List<String> seen = new ArrayList<>();

        private Probes() {}

        /** Writes down {@code label} and {@code value}. */
        @ScriptCallable
        public static void seeNumber(String label, int value) {
            seen.add(label + " " + value);
        }
    }

    // ---- fixtures ----

    /** A pig with an ability system holding {@link #SET}, whose timers tick as it does. */
    private static AbilitySystemComponent body(Pig pig) {
        var component = giveBlueprintUnresolved(
                pig, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
                    AbilitySystemComponent system = new AbilitySystemComponent();
                    system.setAttributeSets(List.of(SET));
                    root.addComponent(system);
                });
        frameThenTick(pig);
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /** A body with a mover and an ability system on it, settled on the floor. */
    private static AbilitySystemComponent moverBody(GameTestHelper helper) {
        buildFloor(helper);
        Entity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, () -> {
            ESObject root = new ESObject("Mover");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new ControllerComponent());
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        assertTrue(helper, "the body built", tree != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(entity);
        }
        return tree.root().getComponent(AbilitySystemComponent.class);
    }

    /**
     * An ability that runs until something ends it — defined as it is asked for, as the other task tests do: one defined
     * as the class loads is gone from the registry by the time a test runs.
     */
    private static AbilityDef idle() {
        return GameplayAbilities.define("estest:wait_tasks_idle", AbilitySettings.NONE, () -> run -> {});
    }

    /** {@link #idle}, running on {@code system}. */
    private static AbilityActivation running(GameTestHelper helper, AbilitySystemComponent system) {
        int handle = system.grantAbility(idle(), 1);
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));
        return system.activation(handle);
    }

    /** A task that ticks, counting its ticks and doing {@link #onTick} in each. */
    private static final class Ticking implements AbilityTask {
        int ticks;
        Runnable onTick = () -> {};

        @Override
        public boolean isTickingTask() {
            return true;
        }

        @Override
        public void tickTask(float deltaSeconds) {
            ticks++;
            onTick.run();
        }

        @Override
        public void cancel() {}
    }

    // ---- the task tick (GameplayTask.h:170-171, 343-344; GameplayTasksComponent.cpp:258-307) ----

    /**
     * ⭐⭐ <b>A task that ticks is ticked from its host's tick, never as it starts</b> — once a tick, over a copy: one
     * another's tick ended that tick is not ticked; one that throws is said once and ended; none once the ability ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskTicksFromItsHostsTickNotAsItStarts(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        Ticking first = new Ticking();
        Ticking endedByFirst = new Ticking();
        Ticking breaks = new Ticking();
        first.onTick = () -> run.endTask(endedByFirst);
        breaks.onTick = () -> {
            throw new IllegalStateException("a broken tick");
        };
        run.beginTask(first);
        run.beginTask(endedByFirst);
        run.beginTask(breaks);
        assertEq(helper, "⭐ nothing as it starts — Unreal never ticks from Activate", 0, first.ticks);

        frameThenTick(pig);
        assertEq(helper, "⭐ once a tick", 1, first.ticks);
        assertEq(helper, "⭐ one another's tick ended this tick is not ticked", 0, endedByFirst.ticks);
        assertTrue(
                helper,
                "⭐ one that throws is said and ended",
                !run.hasTask(breaks) && WarnOnce.saidAny("ability-task-tick-threw-"));
        frameThenTick(pig);
        frameThenTick(pig);
        assertEq(helper, "once each tick after", 3, first.ticks);
        assertEq(helper, "and the broken one is not ticked again", 1, breaks.ticks);
        run.end(false);
        frameThenTick(pig);
        assertEq(helper, "none once the ability has ended", 3, first.ticks);

        // on a run of its own, nothing else in its list to move it along: one a tick starts waits for the next
        AbilityActivation other = running(helper, system);
        Ticking starter = new Ticking();
        Ticking started = new Ticking();
        starter.onTick = () -> {
            if (starter.ticks == 1) {
                other.beginTask(started);
            }
        };
        other.beginTask(starter);
        frameThenTick(pig);
        assertEq(helper, "⭐ one another's tick started is not ticked that tick", 0, started.ticks);
        frameThenTick(pig);
        assertEq(helper, "but from the next", 1, started.ticks);
        other.end(false);
        pig.discard();
        helper.succeed();
    }

    /** ⭐ <b>A character script's tasks tick too</b> — the general half of a task, as Unreal's tasks component ticks any. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCharacterScriptsTaskTicksToo(GameTestHelper helper) {
        CompoundTag saved = new EsScriptGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? saved : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "the script runs", script.runner() != null);
        Ticking ticking = new Ticking();
        Ticking endedByTicking = new Ticking();
        Ticking breaks = new Ticking();
        ticking.onTick = () -> script.endTask(endedByTicking);
        breaks.onTick = () -> {
            throw new IllegalStateException("a broken tick");
        };
        assertTrue(
                helper,
                "it holds the tasks",
                script.beginTask(ticking) && script.beginTask(endedByTicking) && script.beginTask(breaks));
        assertEq(helper, "nothing as it starts", 0, ticking.ticks);
        frameThenTick(pig);
        frameThenTick(pig);
        assertEq(helper, "⭐ once a tick", 2, ticking.ticks);
        assertEq(helper, "⭐ one another's tick ended is not ticked", 0, endedByTicking.ticks);
        assertTrue(
                helper,
                "⭐ one that throws is said and ended",
                !script.hasTask(breaks) && breaks.ticks == 1 && WarnOnce.saidAny("script-task-tick-threw-"));
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ <b>A predicted run's tasks tick on the client</b> — the ability system ticks its runs' tasks on both sides, as
     * Unreal's tasks component ticks wherever the ability runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictedRunsTasksTickOnTheClient(GameTestHelper helper) {
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityDef idle = idle();
        int handle = server.grantAbility(idle, 1);
        AbilityCopies.Telling owner = AbilityCopies.loaded(
                new AbilityCopies.Telling(),
                ESGameTestHelpers.withAbilities(clipLibrary(), ref -> ref.equals(idle.id()) ? idle : null));
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the client predicts it", owner.tryActivateAbility(handle));
        AbilityActivation predicted = owner.activation(handle);
        Ticking ticking = new Ticking();
        predicted.beginTask(ticking);
        owner.updateTick(0.05f);
        owner.updateTick(0.05f);
        assertEq(helper, "⭐ ticked by the client's ability system", 2, ticking.ticks);
        helper.succeed();
    }

    // ---- Wait Delay (AbilityTask_WaitDelay.cpp:21-50) ----

    /**
     * ⭐⭐ <b>Wait Delay finishes once its time is up, each on its own</b> — no time at all is the next tick; two side by
     * side both finish, as tasks do and the script's {@code Delay} does not; the ability's end takes its timer.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void waitDelayFinishesWhenItsTimeIsUp(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        WaitDelayTask soon = WaitDelayTask.waitDelay(run, 0f);
        soon.onFinish.add(nothing -> heard.add("soon"));
        WaitDelayTask later = WaitDelayTask.waitDelay(run, 0.2f);
        later.onFinish.add(nothing -> heard.add("later"));
        WaitDelayTask beside = WaitDelayTask.waitDelay(run, 0.2f);
        beside.onFinish.add(nothing -> heard.add("beside"));
        run.beginTask(soon);
        run.beginTask(later);
        run.beginTask(beside);
        assertTrue(helper, "nothing as it starts", heard.isEmpty());
        frameThenTick(pig);
        assertEq(helper, "⭐ no time at all is the next tick", List.of("soon"), heard);
        assertTrue(helper, "and it has ended", !run.hasTask(soon) && run.hasTask(later));
        for (int i = 0; i < 8 && heard.size() < 3; i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "⭐ two side by side both finish", List.of("soon", "later", "beside"), heard);
        assertTrue(helper, "each ended", !run.hasTask(later) && !run.hasTask(beside));

        // what a wait leaves behind, counted: a stray timer would be silenced by the ended run, not seen
        ESTimers timers = run.timers();
        int before = timers.size();
        WaitDelayTask named = WaitDelayTask.waitDelay(run, 0.1f);
        run.beginTask(named);
        assertEq(helper, "it waits on a timer", before + 1, timers.size());
        run.endTask(named);
        assertEq(helper, "⭐ ended on its own, the ability still running, it takes its timer", before, timers.size());

        WaitDelayTask cut = WaitDelayTask.waitDelay(run, 0.1f);
        cut.onFinish.add(nothing -> heard.add("cut"));
        run.beginTask(cut);
        run.end(true);
        assertEq(helper, "⭐ the ability's end takes its timer", before, timers.size());
        for (int i = 0; i < 6; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "and nothing is heard of it", !heard.contains("cut"));
        pig.discard();
        helper.succeed();
    }

    // ---- Repeat Action (AbilityTask_Repeat.cpp:14-73) ----

    /**
     * ⭐⭐ <b>Repeat Action does the first at once and the rest apart, then finishes with -1</b> — none to do finishes at
     * once; with no time between them, one a tick and it finishes, where Unreal's never would.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void repeatDoesTheFirstAtOnceThenTheRestApart(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();

        RepeatTask three = heard(RepeatTask.repeatAction(run, 0.1f, 3), heard);
        run.beginTask(three);
        assertEq(helper, "⭐ the first at once", List.of("action 0"), heard);
        frameThenTick(pig);
        assertEq(helper, "and not the next before its time", List.of("action 0"), heard);
        for (int i = 0; i < 10 && run.hasTask(three); i++) {
            frameThenTick(pig);
        }
        assertEq(
                helper,
                "⭐ the rest apart, then finished with -1",
                List.of("action 0", "action 1", "action 2", "finished -1"),
                heard);
        assertTrue(helper, "and ended", !run.hasTask(three));

        heard.clear();
        RepeatTask none = heard(RepeatTask.repeatAction(run, 0.1f, 0), heard);
        run.beginTask(none);
        assertEq(helper, "⭐ none to do: finished at once", List.of("finished -1"), heard);
        assertTrue(helper, "and ended", !run.hasTask(none));

        heard.clear();
        RepeatTask quick = heard(RepeatTask.repeatAction(run, 0f, 3), heard);
        run.beginTask(quick);
        frameThenTick(pig);
        assertEq(helper, "no time between: the next a tick later", List.of("action 0", "action 1"), heard);
        frameThenTick(pig);
        assertEq(
                helper,
                "⭐ and it finishes — Unreal's never does",
                List.of("action 0", "action 1", "action 2", "finished -1"),
                heard);

        // its actions are told whether or not the ability may still broadcast, as Unreal's: only its timer going stops
        // them
        heard.clear();
        RepeatTask named = heard(RepeatTask.repeatAction(run, 0.1f, 5), heard);
        run.beginTask(named);
        run.endTask(named);
        for (int i = 0; i < 10; i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "⭐ ended on its own, the ability still running, it does no more", List.of("action 0"), heard);
        heard.clear();
        RepeatTask cut = heard(RepeatTask.repeatAction(run, 0.1f, 5), heard);
        run.beginTask(cut);
        run.end(true);
        for (int i = 0; i < 10; i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "⭐ the ability's end stops it after the first", List.of("action 0"), heard);
        pig.discard();
        helper.succeed();
    }

    private static RepeatTask heard(RepeatTask task, List<String> heard) {
        task.onPerformAction.add(action -> heard.add("action " + action.actionNumber()));
        task.onFinished.add(action -> heard.add("finished " + action.actionNumber()));
        return task;
    }

    /**
     * <pre>
     *   [Activate] → Repeat Action(0, 3) →On Perform Action→ seeNumber("action", Action Number)
     *                                    →On Finished→      seeNumber("finished", Action Number)
     * </pre>
     */
    private static CompoundTag repeatGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel repeat = GraphAuthoring.addFunction(model, RepeatTask.class, "repeatAction", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(repeat, "timeBetweenActions", 0f);
        GraphAuthoring.setInputConstant(repeat, "totalActionCount", 3);
        GraphAuthoring.wire(model, activate, "next", repeat, "trigger");
        NodeModel action = GraphAuthoring.addFunction(model, Probes.class, "seeNumber", new Vector2f(400, -100));
        GraphAuthoring.setInputConstant(action, "label", "action");
        GraphAuthoring.wire(model, repeat, "onPerformAction", action, "trigger");
        GraphAuthoring.wire(model, repeat, "actionNumber", action, "value");
        NodeModel finished = GraphAuthoring.addFunction(model, Probes.class, "seeNumber", new Vector2f(400, 100));
        GraphAuthoring.setInputConstant(finished, "label", "finished");
        GraphAuthoring.wire(model, repeat, "onFinished", finished, "trigger");
        GraphAuthoring.wire(model, repeat, "actionNumber", finished, "value");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** ⭐ <b>From a graph</b>: each action, and the end, run their own chains with the number on the output. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphsRepeatRunsAChainForEachAction(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityDef def = AbilityDef.of("estest:wait_tasks_repeat_graph", repeatGraph(), AbilitySettings.NONE);
        int handle = system.grantAbility(def, 1);
        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        assertEq(helper, "the first at once", List.of("action 0"), List.copyOf(Probes.seen));
        frameThenTick(pig);
        frameThenTick(pig);
        assertEq(
                helper,
                "⭐ a chain for each, and the end's",
                List.of("action 0", "action 1", "action 2", "finished -1"),
                List.copyOf(Probes.seen));
        pig.discard();
        helper.succeed();
    }

    // ---- the attribute thresholds (AbilityTask_WaitAttributeChangeThreshold.cpp / …RatioThreshold.cpp) ----

    /**
     * ⭐⭐ <b>A threshold answers as it starts, then only when the answer flips</b> — trigger once ends it at the first
     * flip, not at the answer it starts with.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aThresholdAnswersAsItStartsThenOnlyWhenItFlips(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        system.attributes().setBase(HP, 0f);
        List<String> heard = new ArrayList<>();
        WaitAttributeChangeThresholdTask watch = WaitAttributeChangeThresholdTask.waitForAttributeChangeThreshold(
                run, AttributeRef.of(HP), WaitAttributeChangeTask.Comparison.GREATER_THAN, 5f, false, null);
        watch.onChange.add(change -> heard.add(change.matchesComparison() + " " + change.currentValue()));
        run.beginTask(watch);
        assertEq(helper, "⭐ as it starts, always", List.of("false 0.0"), heard);
        system.attributes().setBase(HP, 3f);
        system.attributes().setBase(HP, 6f);
        system.attributes().setBase(HP, 7f);
        system.attributes().setBase(HP, 4f);
        assertEq(helper, "⭐ then only the flips", List.of("false 0.0", "true 6.0", "false 4.0"), heard);
        assertTrue(helper, "and it goes on", run.hasTask(watch));

        system.attributes().setBase(HP, 0f);
        List<String> once = new ArrayList<>();
        WaitAttributeChangeThresholdTask first = WaitAttributeChangeThresholdTask.waitForAttributeChangeThreshold(
                run, AttributeRef.of(HP), WaitAttributeChangeTask.Comparison.GREATER_THAN, 5f, true, null);
        first.onChange.add(change -> once.add(change.matchesComparison() + " " + change.currentValue()));
        run.beginTask(first);
        assertTrue(helper, "⭐ the answer it starts with does not end it", run.hasTask(first));
        system.attributes().setBase(HP, 9f);
        assertEq(helper, "the first flip is told", List.of("false 0.0", "true 9.0"), once);
        assertTrue(helper, "⭐ and ends it", !run.hasTask(first));
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A ratio threshold looks a tick later, and holds with nothing to divide by</b> — a max moving before the
     * health it caps is not taken for a crossing ({@code AbilityTask_WaitAttributeChangeRatioThreshold.h:52-53}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRatioThresholdLooksATickLater(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        system.attributes().setBase(HP, 50f);
        system.attributes().setBase(HP_MAX, 100f);
        List<String> heard = new ArrayList<>();
        WaitAttributeChangeRatioThresholdTask low =
                WaitAttributeChangeRatioThresholdTask.waitForAttributeChangeRatioThreshold(
                        run,
                        AttributeRef.of(HP),
                        AttributeRef.of(HP_MAX),
                        WaitAttributeChangeTask.Comparison.LESS_THAN,
                        0.25f,
                        false,
                        null);
        low.onChange.add(change -> heard.add(change.matchesComparison() + " " + change.currentRatio()));
        run.beginTask(low);
        assertEq(helper, "⭐ as it starts, always", List.of("false 0.5"), heard);
        system.attributes().setBase(HP, 20f);
        assertEq(helper, "⭐ not there and then", List.of("false 0.5"), heard);
        frameThenTick(pig);
        assertEq(helper, "but a tick later", List.of("false 0.5", "true 0.2"), heard);
        system.attributes().setBase(HP_MAX, 40f);
        system.attributes().setBase(HP, 8f);
        frameThenTick(pig);
        assertEq(helper, "⭐ the max moving first is no crossing", List.of("false 0.5", "true 0.2"), heard);
        system.attributes().setBase(HP_MAX, 0f);
        frameThenTick(pig);
        assertEq(helper, "⭐ nothing to divide by: the answer stays", List.of("false 0.5", "true 0.2"), heard);
        system.attributes().setBase(HP_MAX, 100f);
        system.attributes().setBase(HP, 50f);
        frameThenTick(pig);
        assertEq(helper, "and a real crossing back is told", List.of("false 0.5", "true 0.2", "false 0.5"), heard);

        // with nothing to divide by as it starts: 0, and not passing — Unreal's (:34-41, 100-105)
        system.attributes().setBase(HP_MAX, 0f);
        List<String> once = new ArrayList<>();
        WaitAttributeChangeRatioThresholdTask first =
                WaitAttributeChangeRatioThresholdTask.waitForAttributeChangeRatioThreshold(
                        run,
                        AttributeRef.of(HP),
                        AttributeRef.of(HP_MAX),
                        WaitAttributeChangeTask.Comparison.GREATER_THAN,
                        0.25f,
                        true,
                        null);
        first.onChange.add(change -> once.add(change.matchesComparison() + " " + change.currentRatio()));
        run.beginTask(first);
        assertEq(helper, "⭐ nothing to divide by as it starts: 0, not passing", List.of("false 0.0"), once);
        system.attributes().setBase(HP_MAX, 100f);
        frameThenTick(pig);
        assertEq(helper, "⭐ only once: the first flip, and done", List.of("false 0.0", "true 0.5"), once);
        assertTrue(helper, "ended", !run.hasTask(first));

        // a change still to be looked at goes with the task
        ESTimers timers = run.timers();
        int before = timers.size();
        system.attributes().setBase(HP, 10f);
        assertEq(helper, "a change waits a tick to be looked at", before + 1, timers.size());
        run.endTask(low);
        assertEq(helper, "⭐ ended before that tick, it takes the look with it", before, timers.size());
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The waits watch another body they are handed</b> — its attribute, its ratio, its tag's count, its tags — and
     * not their own; the thresholds handed a body with no ability system watch their own, as Unreal's fall back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWaitsWatchAnotherBodyTheyAreHanded(GameTestHelper helper) {
        buildFloor(helper);
        Pig mine = pig(helper, new BlockPos(1, 2, 1));
        Pig theirs = pig(helper, new BlockPos(3, 2, 1));
        Pig bare = pig(helper, new BlockPos(5, 2, 1));
        AbilitySystemComponent own = body(mine);
        AbilitySystemComponent other = body(theirs);
        AbilityActivation run = running(helper, own);
        for (AbilitySystemComponent each : List.of(own, other)) {
            each.attributes().setBase(HP, 0f);
            each.attributes().setBase(HP_MAX, 100f);
        }
        List<String> heard = new ArrayList<>();
        WaitAttributeChangeThresholdTask threshold = WaitAttributeChangeThresholdTask.waitForAttributeChangeThreshold(
                run, AttributeRef.of(HP), WaitAttributeChangeTask.Comparison.GREATER_THAN, 5f, false, theirs);
        threshold.onChange.add(change -> heard.add("threshold " + change.matchesComparison()));
        WaitAttributeChangeThresholdTask fallback = WaitAttributeChangeThresholdTask.waitForAttributeChangeThreshold(
                run, AttributeRef.of(HP), WaitAttributeChangeTask.Comparison.GREATER_THAN, 5f, false, bare);
        fallback.onChange.add(change -> heard.add("fallback " + change.matchesComparison()));
        WaitAttributeChangeRatioThresholdTask ratio =
                WaitAttributeChangeRatioThresholdTask.waitForAttributeChangeRatioThreshold(
                        run,
                        AttributeRef.of(HP),
                        AttributeRef.of(HP_MAX),
                        WaitAttributeChangeTask.Comparison.GREATER_THAN,
                        0.5f,
                        false,
                        theirs);
        ratio.onChange.add(change -> heard.add("ratio " + change.matchesComparison()));
        WaitGameplayTagCountChangedTask count =
                WaitGameplayTagCountChangedTask.waitGameplayTagCountChange(run, MARK, theirs);
        count.tagCountChanged.add(changed -> heard.add("count " + changed.tagCount()));
        WaitGameplayTagQueryTask query = WaitGameplayTagQueryTask.waitGameplayTagQuery(
                run,
                GameplayTagQuery.matchingAny(GameplayTagContainer.of(MARK)),
                theirs,
                WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE,
                false);
        query.triggered.add(nothing -> heard.add("query"));
        for (var task : List.of(threshold, fallback, ratio, count, query)) {
            run.beginTask(task);
        }
        heard.clear();
        own.attributes().setBase(HP, 9f);
        own.addLooseTag(MARK);
        frameThenTick(mine);
        frameThenTick(theirs);
        assertEq(
                helper,
                "⭐ its own body moving is heard only by the one with nothing else to watch",
                List.of("fallback true"),
                heard);
        heard.clear();
        other.attributes().setBase(HP, 90f);
        other.addLooseTag(MARK);
        frameThenTick(mine);
        frameThenTick(theirs);
        // whatever order one tag's listeners are told in
        assertEq(
                helper,
                "⭐ the other body's attribute, ratio, tag count and tags",
                java.util.Set.of("threshold true", "count 1", "query", "ratio true"),
                java.util.Set.copyOf(heard));
        assertEq(helper, "each once", 4, heard.size());
        mine.discard();
        theirs.discard();
        bare.discard();
        helper.succeed();
    }

    // ---- the tag waits (AbilityTask_WaitGameplayTagCountChanged.cpp / …Query.cpp) ----

    /**
     * ⭐⭐ <b>Every change of a tag's count is told, children included; nothing as it starts, and it never ends by
     * itself</b> — and, not Unreal's, its listener goes with it ({@code :60} unbinds from the wrong list).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagsCountChangesAreToldChildrenIncluded(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Pig bare = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        int listening = system.tagListenerCount();
        List<Integer> heard = new ArrayList<>();
        WaitGameplayTagCountChangedTask count =
                WaitGameplayTagCountChangedTask.waitGameplayTagCountChange(run, MARK, null);
        count.tagCountChanged.add(changed -> heard.add(changed.tagCount()));
        run.beginTask(count);
        assertTrue(helper, "⭐ nothing as it starts", heard.isEmpty());
        system.addLooseTag(MARK);
        system.addLooseTag(MARK);
        system.addLooseTag(MARK_CHILD);
        system.removeLooseTag(MARK_CHILD);
        assertEq(helper, "⭐ each change with the count, its child's included", List.of(1, 2, 3, 2), heard);
        assertTrue(helper, "and it goes on", run.hasTask(count));

        List<Integer> fallback = new ArrayList<>();
        WaitGameplayTagCountChangedTask other =
                WaitGameplayTagCountChangedTask.waitGameplayTagCountChange(run, MARK, bare);
        other.tagCountChanged.add(changed -> fallback.add(changed.tagCount()));
        run.beginTask(other);
        system.removeLooseTag(MARK);
        assertEq(helper, "⭐ a body with no ability system: its own is watched instead", List.of(1), fallback);
        assertTrue(helper, "and said", WarnOnce.saidAny("ability-task-tag-count-no-target"));
        run.end(false);
        assertEq(helper, "⭐ its listeners go with it", listening, system.tagListenerCount());
        pig.discard();
        bare.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A tag query triggers at once when already met, then each time it crosses in</b> — When False the other
     * way; only once ends it; an empty query never triggers; another body with no ability system is nothing to watch.
     * Not Unreal's: "exactly {@code a}" is not met by {@code a}'s child alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagQueryTriggersAsItCrossesIn(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Pig bare = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent system = body(pig);
        AbilityActivation run = running(helper, system);
        GameplayTagQuery marked = GameplayTagQuery.matchingAny(GameplayTagContainer.of(MARK));
        List<String> heard = new ArrayList<>();
        system.addLooseTag(MARK);

        WaitGameplayTagQueryTask whenTrue =
                query(run, marked, null, WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE, false, "true", heard);
        assertEq(helper, "⭐ already met: at once", List.of("true"), heard);
        WaitGameplayTagQueryTask whenFalse =
                query(run, marked, null, WaitGameplayTagQueryTask.TriggerCondition.WHEN_FALSE, true, "false", heard);
        WaitGameplayTagQueryTask empty = query(
                run,
                GameplayTagQuery.EMPTY,
                null,
                WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE,
                false,
                "empty",
                heard);
        // the one an empty query could trip: When False starts out "met", and an empty query never matches
        WaitGameplayTagQueryTask emptyFalse = query(
                run,
                GameplayTagQuery.EMPTY,
                null,
                WaitGameplayTagQueryTask.TriggerCondition.WHEN_FALSE,
                false,
                "empty false",
                heard);
        WaitGameplayTagQueryTask elsewhere = query(
                run, marked, bare, WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE, false, "elsewhere", heard);
        assertEq(helper, "When False, met already, waits", List.of("true"), heard);
        system.removeLooseTag(MARK);
        assertEq(helper, "⭐ When False as it stops matching", List.of("true", "false"), heard);
        assertTrue(helper, "⭐ only once ends it", !run.hasTask(whenFalse) && run.hasTask(whenTrue));
        system.addLooseTag(MARK);
        assertEq(helper, "⭐ When True again as it crosses back in", List.of("true", "false", "true"), heard);
        assertTrue(
                helper,
                "⭐ an empty query, either way, and a body with nothing to watch never trigger",
                run.hasTask(empty)
                        && run.hasTask(emptyFalse)
                        && run.hasTask(elsewhere)
                        && !heard.contains("empty")
                        && !heard.contains("empty false")
                        && !heard.contains("elsewhere"));

        // met at once and only once: it lets go of every tag it listened to — Unreal's never does (:90)
        int listening = system.tagListenerCount();
        WaitGameplayTagQueryTask atOnce =
                query(run, marked, null, WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE, true, "at once", heard);
        assertTrue(helper, "triggered and ended", heard.contains("at once") && !run.hasTask(atOnce));
        assertEq(helper, "⭐ and its listener is gone", listening, system.tagListenerCount());

        // ⭐ exactly the tag, with its child held all along: its count never crosses zero, and each change is heard
        system.removeLooseTag(MARK);
        system.addLooseTag(MARK_CHILD);
        WaitGameplayTagQueryTask exact = query(
                run,
                GameplayTagQuery.matchingAnyExact(GameplayTagContainer.of(MARK)),
                null,
                WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE,
                false,
                "exact",
                heard);
        assertTrue(helper, "⭐ not Unreal's: exactly the tag is not met by its child", !heard.contains("exact"));
        system.addLooseTag(MARK);
        assertTrue(helper, "⭐ the tag itself coming, its child held, is", heard.contains("exact"));
        WaitGameplayTagQueryTask exactGone = query(
                run,
                GameplayTagQuery.matchingAnyExact(GameplayTagContainer.of(MARK)),
                null,
                WaitGameplayTagQueryTask.TriggerCondition.WHEN_FALSE,
                true,
                "exact gone",
                heard);
        system.removeLooseTag(MARK);
        assertTrue(
                helper,
                "⭐ and its going, its child still held",
                heard.contains("exact gone") && !run.hasTask(exactGone) && run.hasTask(exact));

        // ⭐ told among the tag's waits where Unreal tells it — the new-or-removed list, the last started first: a Wait
        // Gameplay Tag Added started after it, ending the ability as it hears, leaves it unheard (Unreal's order)
        system.removeLooseTag(MARK_CHILD);
        AbilityActivation other = running(helper, system);
        query(other, marked, null, WaitGameplayTagQueryTask.TriggerCondition.WHEN_TRUE, false, "query first", heard);
        WaitGameplayTagAddedTask added = WaitGameplayTagAddedTask.waitGameplayTagAdd(other, MARK, null, false);
        added.added.add(nothing -> {
            heard.add("added");
            other.end(true);
        });
        other.beginTask(added);
        system.addLooseTag(MARK);
        assertTrue(
                helper,
                "⭐ the wait started after it is told first, and its ending the ability leaves it unheard: " + heard,
                heard.contains("added") && !heard.contains("query first"));
        pig.discard();
        bare.discard();
        helper.succeed();
    }

    private static WaitGameplayTagQueryTask query(
            AbilityActivation run,
            GameplayTagQuery query,
            Entity external,
            WaitGameplayTagQueryTask.TriggerCondition condition,
            boolean once,
            String label,
            List<String> heard) {
        WaitGameplayTagQueryTask task =
                WaitGameplayTagQueryTask.waitGameplayTagQuery(run, query, external, condition, once);
        task.triggered.add(nothing -> heard.add(label));
        run.beginTask(task);
        return task;
    }

    // ---- the movement waits (AbilityTask_WaitVelocityChange.cpp / …MovementModeChange.cpp) ----

    /**
     * ⭐⭐ <b>Wait Velocity Change ticks until the body goes faster than the minimum along the direction</b> — the
     * direction's length does not count; a direction of nothing is not met by a minimum of 0; with no mover it ends on its first tick
     * without telling anyone.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aVelocityWaitTicksUntilTheBodyGoesFastEnough(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        Entity body = system.hostEntity();
        MovementComponent mover = system.owner().getComponent(MovementComponent.class);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        WaitVelocityChangeTask up = WaitVelocityChangeTask.createWaitVelocityChange(run, new Vector3f(0f, 2f, 0f), 6f);
        up.onVelocityChange.add(nothing -> heard.add("up"));
        WaitVelocityChangeTask nowhere = WaitVelocityChangeTask.createWaitVelocityChange(run, new Vector3f(), 0f);
        nowhere.onVelocityChange.add(nothing -> heard.add("nowhere"));
        // twice as long a direction is not twice the speed: 12 up is under 15 however long the arrow
        WaitVelocityChangeTask tooFast =
                WaitVelocityChangeTask.createWaitVelocityChange(run, new Vector3f(0f, 2f, 0f), 15f);
        tooFast.onVelocityChange.add(nothing -> heard.add("too fast"));
        run.beginTask(up);
        run.beginTask(nowhere);
        run.beginTask(tooFast);
        frameThenTick(body);
        frameThenTick(body);
        assertTrue(helper, "standing still, nothing", heard.isEmpty() && run.hasTask(up));
        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 12f, 0f).forcing(MovementModes.FALLING));
        for (int i = 0; i < 3 && heard.isEmpty(); i++) {
            frameThenTick(body);
        }
        assertEq(helper, "⭐ faster than the minimum along the direction, whatever its length", List.of("up"), heard);
        assertTrue(helper, "and ended", !run.hasTask(up));
        assertTrue(helper, "⭐ a direction of nothing is not met by a minimum of 0", run.hasTask(nowhere));
        assertTrue(
                helper,
                "⭐ nor a speed it has not reached, the direction's length aside",
                run.hasTask(tooFast) && !heard.contains("too fast"));

        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(3, 2, 3));
        AbilityActivation still = running(helper, body(pig));
        WaitVelocityChangeTask noMover =
                WaitVelocityChangeTask.createWaitVelocityChange(still, new Vector3f(0f, 1f, 0f), -1f);
        noMover.onVelocityChange.add(nothing -> heard.add("no mover"));
        still.beginTask(noMover);
        frameThenTick(pig);
        assertTrue(
                helper,
                "⭐ no mover: ended on its first tick, telling nobody, said",
                !still.hasTask(noMover)
                        && !heard.contains("no mover")
                        && WarnOnce.saidAny("ability-task-velocity-no-mover"));
        pig.discard();
        body.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Wait Movement Mode Change hears the change into its mode, or any change</b> — each wait on the same change
     * hears it, even as an earlier one lets go as it hears; a change into another mode is not its own.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aModeWaitHearsTheModeItWaitsFor(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        Entity body = system.hostEntity();
        MovementComponent mover = system.owner().getComponent(MovementComponent.class);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        WaitMovementModeChangeTask falling = mode(run, MovementModes.FALLING, "falling", heard);
        WaitMovementModeChangeTask any = mode(run, "", "any", heard);
        WaitMovementModeChangeTask walking = mode(run, MovementModes.WALKING, "walking", heard);
        // a wait started as a change is told hears the next change, not that one — Unreal's copied invocation list
        WaitMovementModeChangeTask[] late = new WaitMovementModeChangeTask[1];
        any.onChange.add(change -> late[0] = mode(run, "", "late", heard));
        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 10f, 0f).forcing(MovementModes.FALLING));
        frameThenTick(body);
        assertTrue(
                helper,
                "⭐ the change into its mode, with the mode: " + heard,
                heard.contains("falling " + MovementModes.FALLING));
        assertTrue(
                helper,
                "⭐ and any change — heard though the wait before it let go as it heard: " + heard,
                heard.contains("any " + MovementModes.FALLING));
        assertTrue(helper, "both ended", !run.hasTask(falling) && !run.hasTask(any));
        assertTrue(helper, "⭐ a change into another mode is not its own", run.hasTask(walking));
        assertTrue(
                helper,
                "⭐ one started as the change was told did not hear it: " + heard,
                late[0] != null && run.hasTask(late[0]) && heard.stream().noneMatch(said -> said.startsWith("late")));
        for (int i = 0; i < 80 && run.hasTask(walking); i++) {
            frameThenTick(body);
        }
        assertTrue(helper, "and landing is: " + heard, heard.contains("walking " + MovementModes.WALKING));
        assertTrue(helper, "heard by the late one too: " + heard, heard.contains("late " + MovementModes.WALKING));
        body.discard();
        helper.succeed();
    }

    private static WaitMovementModeChangeTask mode(
            AbilityActivation run, String mode, String label, List<String> heard) {
        WaitMovementModeChangeTask task = WaitMovementModeChangeTask.createWaitMovementModeChange(run, mode);
        task.onChange.add(change -> heard.add(label + " " + change.newMovementMode()));
        run.beginTask(task);
        return task;
    }

    // ---- waiting on the body: not ported (doc 33 §37.2) ----

    /**
     * ⭐ <b>A run ends with its body, its waits with it</b> — why Unreal's {@code SetWaitingOnAvatar}, which cancels an
     * ability whose task waits on an avatar that is gone ({@code AbilityTask.cpp:253-260}), has nothing to do here: the
     * body going takes the run down, cancelled, and every task it held.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRunEndsWithItsBodyAndItsWaitsWithIt(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        Entity body = system.hostEntity();
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        WaitMovementModeChangeTask any = mode(run, "", "any", heard);
        body.discard();
        assertTrue(helper, "⭐ the run ended with the body, cancelled", !run.isRunnable() && run.wasCancelled());
        assertTrue(helper, "and let go of what it waited on", !run.hasTask(any));
        helper.succeed();
    }

    // ---- the nodes ----

    /**
     * ⭐ <b>Each is a task node in an ability's graph and not a character script's</b> — with an output per delegate and
     * per payload field, the task's own, and no pin for the ability it waits in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachIsATaskNodeOfAnAbilitysGraph(GameTestHelper helper) {
        List<String> inAbility = offered(EsAbilityGraph.class);
        List<String> inScript = offered(EsScriptGraph.class);
        record Shape(Class<?> type, String factory, List<String> outputs, List<String> inputs) {}
        List<Shape> shapes = List.of(
                new Shape(WaitDelayTask.class, "waitDelay", List.of("onFinish"), List.of("time")),
                new Shape(
                        RepeatTask.class,
                        "repeatAction",
                        List.of("onPerformAction", "onFinished", "actionNumber"),
                        List.of("timeBetweenActions", "totalActionCount")),
                new Shape(
                        WaitAttributeChangeThresholdTask.class,
                        "waitForAttributeChangeThreshold",
                        List.of("onChange", "matchesComparison", "currentValue"),
                        List.of(
                                "attribute",
                                "comparisonType",
                                "comparisonValue",
                                "triggerOnce",
                                "optionalExternalOwner")),
                new Shape(
                        WaitAttributeChangeRatioThresholdTask.class,
                        "waitForAttributeChangeRatioThreshold",
                        List.of("onChange", "matchesComparison", "currentRatio"),
                        List.of(
                                "attributeNumerator",
                                "attributeDenominator",
                                "comparisonType",
                                "comparisonValue",
                                "triggerOnce",
                                "optionalExternalOwner")),
                new Shape(
                        WaitGameplayTagCountChangedTask.class,
                        "waitGameplayTagCountChange",
                        List.of("tagCountChanged", "tagCount"),
                        List.of("tag", "inOptionalExternalTarget")),
                new Shape(
                        WaitGameplayTagQueryTask.class,
                        "waitGameplayTagQuery",
                        List.of("triggered"),
                        List.of("tagQuery", "inOptionalExternalTarget", "triggerCondition", "onlyTriggerOnce")),
                new Shape(
                        WaitVelocityChangeTask.class,
                        "createWaitVelocityChange",
                        List.of("onVelocityChange"),
                        List.of("direction", "minimumMagnitude")),
                new Shape(
                        WaitMovementModeChangeTask.class,
                        "createWaitMovementModeChange",
                        List.of("onChange", "newMovementMode"),
                        List.of("newMode")));
        for (Shape shape : shapes) {
            assertTrue(helper, "an ability's graph offers " + shape.factory(), inAbility.contains(shape.factory()));
            assertTrue(
                    helper,
                    "a character script's does not offer " + shape.factory(),
                    !inScript.contains(shape.factory()));
            EsAbilityGraph graph = new EsAbilityGraph();
            NodeModel node =
                    GraphAuthoring.addFunction(graph.graphModel, shape.type(), shape.factory(), new Vector2f(0, 0));
            assertTrue(
                    helper,
                    shape.factory() + " is a task node",
                    ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel) node).getNode()
                            instanceof MemberNodes.CallTask);
            List<String> outputs = new ArrayList<>(shape.outputs());
            outputs.add("next");
            outputs.add(MemberNodes.RESULT);
            for (String output : outputs) {
                assertTrue(
                        helper,
                        shape.factory() + " has " + output,
                        node.getOutputsById().containsKey(output));
            }
            for (String input : shape.inputs()) {
                assertTrue(
                        helper,
                        shape.factory() + " takes " + input,
                        node.getInputsById().containsKey(input));
            }
            assertTrue(
                    helper,
                    shape.factory() + " has no pin for its ability",
                    !node.getInputsById().containsKey("owningAbility"));
        }
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .map(Member::name)
                .toList();
    }
}
