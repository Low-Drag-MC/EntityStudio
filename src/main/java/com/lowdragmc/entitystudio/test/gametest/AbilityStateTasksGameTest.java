package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.SpawnActorTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.StartAbilityStateTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.VisualizeTargetingTask;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnBody;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The ability tasks doc 33 §37.5 adds: Unreal 5.8's Start Ability State with the ability's End Ability State, Spawn
 * Actor and Visualize Targeting, each against its source.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityStateTasksGameTest {

    private AbilityStateTasksGameTest() {}

    /**
     * What a test graph calls to write down what reached it — a fixture, as {@code AbilitySurfaceGameTest.Probes} is.
     * Read and cleared by one test at a time.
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
    }

    // ---- fixtures ----

    /** An ability system on {@code entity}, in a prefab of its own the server's library serves as {@link MoverPrefabs#REF}. */
    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity) {
        PrefabInstance instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("state_body");
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        return instance == null ? null : instance.root().getComponent(AbilitySystemComponent.class);
    }

    /** A pig nobody steers, its ability system the server's and locally controlled. */
    private static AbilitySystemComponent mob(GameTestHelper helper, Entity pig) {
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        return system;
    }

    /** An ability that runs until something ends it — defined as it is asked for, as the other task tests do. */
    private static AbilityDef idle() {
        return GameplayAbilities.register("estest:state_tasks_idle", AbilitySettings.NONE, () -> run -> {});
    }

    private static AbilityActivation running(GameTestHelper helper, AbilitySystemComponent system) {
        int handle = system.grantAbility(idle(), 1);
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));
        return system.activation(handle);
    }

    private static StartAbilityStateTask state(
            AbilityActivation run, String name, boolean endCurrent, List<String> heard) {
        StartAbilityStateTask task = StartAbilityStateTask.startAbilityState(run, name, endCurrent);
        task.onStateEnded.add(nothing -> heard.add(name + " ended"));
        task.onStateInterrupted.add(nothing -> heard.add(name + " interrupted"));
        run.beginTask(task);
        return task;
    }

    // ---- Start Ability State / End Ability State (AbilityTask_StartAbilityState.cpp,
    // UGameplayAbility::EndAbilityState)
    // ----

    /**
     * A state ends by its name, with every state, when a new one ends the current ones, and as the ability ends:
     * {@code On State Ended} each time, and the task with it. As the ability ends, the last started first, as Unreal's
     * {@code EndAbility} walks its tasks; and a timer what one says sets under the run is cleared with the Per Execution
     * instance, which Unreal's {@code NotifyAbilityEnded} marks garbage.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStateEndsByNameByAllByTheNextAndWithTheAbility(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        StartAbilityStateTask charging = state(run, "charging", true, heard);
        assertEq(helper, "its name is its instance name", "charging", charging.instanceName());
        run.endAbilityState("other");
        assertTrue(helper, "another state's end is not its own", heard.isEmpty() && run.hasTask(charging));
        run.endAbilityState("charging");
        assertEq(helper, "⭐ ended by its name", List.of("charging ended"), heard);
        assertTrue(helper, "and the task with it", !run.hasTask(charging));

        heard.clear();
        StartAbilityStateTask aiming = state(run, "Aiming", true, heard);
        run.endAbilityState("aiming");
        assertEq(helper, "⭐ a name's case does not count, as an FName's does not", List.of("Aiming ended"), heard);
        assertTrue(helper, "its task gone", !run.hasTask(aiming));

        heard.clear();
        state(run, "a", true, heard);
        state(run, "b", false, heard);
        assertTrue(helper, "started without ending the current one, both run", heard.isEmpty());
        run.endAbilityState("");
        // the first started first: our delegates call the first added first, Unreal's native ones the last
        // (TMulticastDelegateBase::Broadcast) — the listener order still to be settled (doc 33 §37.7)
        assertEq(helper, "⭐ no name ends every state", List.of("a ended", "b ended"), heard);

        heard.clear();
        state(run, "c", true, heard);
        StartAbilityStateTask d = state(run, "d", true, heard);
        assertEq(helper, "⭐ a new state ending the current one ends it", List.of("c ended"), heard);
        StartAbilityStateTask e = state(run, "e", false, heard);
        ESTimers timers = run.timers();
        int counting = timers.size();
        d.onStateEnded.add(nothing -> timers.setForNextTick(run, () -> heard.add("a timer d set")));
        run.end(false);
        assertEq(
                helper,
                "⭐ and the ability's end ends the states it is in, the last started first",
                List.of("c ended", "e ended", "d ended"),
                heard);
        assertTrue(helper, "their tasks gone", !run.hasTask(d) && !run.hasTask(e));
        assertEq(helper, "⭐ a timer what d said set under the run is cleared with it", counting, timers.size());
        frameThenTick(pig);
        assertEq(helper, "and never comes", List.of("c ended", "e ended", "d ended"), heard);
        pig.discard();
        helper.succeed();
    }

    /**
     * A cancel interrupts the state, and so does cancelling the task by name; ended or confirmed by name it says
     * neither. Unreal's own gap: its header promises one of the two.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelInterruptsTheState(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        List<String> heard = new ArrayList<>();
        AbilityActivation cancelled = running(helper, system);
        state(cancelled, "aiming", true, heard);
        cancelled.end(true);
        assertEq(
                helper,
                "⭐ the ability cancelled while in it: interrupted, not ended",
                List.of("aiming interrupted"),
                heard);

        heard.clear();
        AbilityActivation run = running(helper, system);
        state(run, "byname", true, heard);
        StartAbilityStateTask quiet = state(run, "quiet", false, heard);
        run.cancelTaskByInstanceName("byname");
        run.endTaskByInstanceName("quiet");
        frameThenTick(pig);
        assertEq(
                helper,
                "⭐ cancelled by name: interrupted; ended by name: nothing, as Unreal's",
                List.of("byname interrupted"),
                heard);
        assertTrue(helper, "⭐ the one ended by name gone all the same", !run.hasTask(quiet));
        StartAbilityStateTask confirmed = state(run, "confirmed", false, heard);
        run.confirmTaskByInstanceName("confirmed", true);
        assertTrue(
                helper,
                "⭐ confirmed and ended by name: gone, saying nothing either",
                !run.hasTask(confirmed) && heard.equals(List.of("byname interrupted")));
        run.end(false);
        assertEq(helper, "and nothing more of either as the ability ends", List.of("byname interrupted"), heard);
        pig.discard();
        helper.succeed();
    }

    /**
     * A Per Actor instance lets go of each run's states with the run: what the next run of the same instance ends or
     * cancels reaches only its own. The task takes its listeners off the ability as it goes, as Unreal's
     * {@code OnDestroy} removes its handles. A timer what a state said
     * as the run ended set under the instance is kept, as the instance is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorInstanceLetsGoOfEachRunsStates(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityDef perActor = GameplayAbilities.register(
                "estest:state_tasks_per_actor",
                AbilitySettings.NONE.withNet(
                        AbilitySettings.NONE.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)),
                () -> started -> {});
        int handle = system.grantAbility(perActor, 1);
        List<String> heard = new ArrayList<>();
        assertTrue(helper, "it runs", system.tryActivateAbility(handle));
        AbilityActivation run = system.activation(handle);
        StartAbilityStateTask first = state(run, "first", true, heard);
        ESTimers timers = run.timers();
        int counting = timers.size();
        first.onStateEnded.add(nothing -> timers.setForNextTick(run, () -> heard.add("a timer first set")));
        run.end(false);
        assertEq(helper, "the first run's state ended with it", List.of("first ended"), heard);
        assertTrue(
                helper,
                "⭐ and nothing of it left listening on the instance",
                run.onGameplayAbilityStateEnded.isEmpty() && run.onGameplayAbilityCancelled.isEmpty());
        assertEq(
                helper,
                "⭐ a timer what it said set under the instance kept: the instance lives on, as Unreal's",
                counting + 1,
                timers.size());
        frameThenTick(pig);
        assertEq(helper, "and it comes", List.of("first ended", "a timer first set"), heard);

        heard.clear();
        assertTrue(helper, "it runs again", system.tryActivateAbility(handle));
        assertTrue(helper, "the same instance", system.activation(handle) == run);
        state(run, "second", true, heard);
        run.endAbilityState("");
        assertEq(
                helper,
                "⭐ the next run's End Ability State reaches its own state only",
                List.of("second ended"),
                heard);
        heard.clear();
        state(run, "third", true, heard);
        run.end(true);
        assertEq(helper, "⭐ and its cancel its own only", List.of("third interrupted"), heard);
        assertTrue(
                helper,
                "⭐ nothing left listening once more",
                run.onGameplayAbilityStateEnded.isEmpty() && run.onGameplayAbilityCancelled.isEmpty());

        // a state whose start ends the current one, which ends the ability: the new one is let go of before it listens
        heard.clear();
        assertTrue(helper, "and again", system.tryActivateAbility(handle));
        StartAbilityStateTask last = state(run, "last", true, heard);
        last.onStateEnded.add(nothing -> run.end(false));
        StartAbilityStateTask next = state(run, "next", true, heard);
        assertEq(
                helper,
                "the last ended, the ability with it, and the next one swept",
                List.of("last ended", "next ended"),
                heard);
        assertTrue(
                helper,
                "⭐ which then listens to nothing",
                !run.hasTask(next)
                        && run.onGameplayAbilityStateEnded.isEmpty()
                        && run.onGameplayAbilityCancelled.isEmpty());
        pig.discard();
        helper.succeed();
    }

    /**
     * <pre>
     *   [Activate] → Start Ability State("charging") →On State Ended→       see("ended")
     *                                                →On State Interrupted→ see("interrupted")
     * </pre>
     */
    private static CompoundTag stateGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel state = GraphAuthoring.addFunction(
                model, StartAbilityStateTask.class, "startAbilityState", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(state, "stateName", "charging");
        GraphAuthoring.wire(model, activate, "next", state, "trigger");
        NodeModel ended = GraphAuthoring.addFunction(model, Probes.class, "see", new Vector2f(400, -100));
        GraphAuthoring.setInputConstant(ended, "label", "ended");
        GraphAuthoring.wire(model, state, "onStateEnded", ended, "trigger");
        NodeModel interrupted = GraphAuthoring.addFunction(model, Probes.class, "see", new Vector2f(400, 100));
        GraphAuthoring.setInputConstant(interrupted, "label", "interrupted");
        GraphAuthoring.wire(model, state, "onStateInterrupted", interrupted, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A graph's state says how it ended as the ability ends, ended or cancelled: its chain runs though the ability is no
     * longer active, as Unreal's {@code OnDestroy} asks whether its ability is still there rather than whether it is
     * active.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphsStateSaysHowItEndedAsTheAbilityEnds(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityDef def = AbilityDef.of("estest:state_tasks_graph", stateGraph(), AbilitySettings.NONE);
        int handle = system.grantAbility(def, 1);
        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        system.activation(handle).end(false);
        assertEq(helper, "⭐ ended with the ability: its chain ran", List.of("ended"), List.copyOf(Probes.seen));
        Probes.seen.clear();
        assertTrue(helper, "it starts again", system.tryActivateAbility(handle));
        system.activation(handle).end(true);
        assertEq(helper, "⭐ cancelled: interrupted", List.of("interrupted"), List.copyOf(Probes.seen));
        Probes.seen.clear();
        assertTrue(helper, "and again", system.tryActivateAbility(handle));
        system.activation(handle).endAbilityState("charging");
        assertEq(helper, "⭐ ended by name while the ability runs", List.of("ended"), List.copyOf(Probes.seen));
        system.activation(handle).end(false);
        assertEq(
                helper,
                "and nothing more as the ability ends: the task had gone",
                List.of("ended"),
                List.copyOf(Probes.seen));
        pig.discard();
        helper.succeed();
    }

    /**
     * <pre>
     *   [Activate] → Start State("a") → Start State("b") → Start State("c", not ending the current) → End Ability State("B")
     *              → End Ability
     *   each state's On State Ended → see("&lt;name&gt; ended"), On State Interrupted → see("&lt;name&gt; interrupted")
     * </pre>
     */
    private static CompoundTag chainGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel at = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        float x = 200;
        for (String name : List.of("a", "b", "c")) {
            NodeModel state = GraphAuthoring.addFunction(
                    model, StartAbilityStateTask.class, "startAbilityState", new Vector2f(x, 0));
            GraphAuthoring.setInputConstant(state, "stateName", name);
            GraphAuthoring.setInputConstant(state, "endCurrentState", !name.equals("c"));
            GraphAuthoring.wire(model, at, "next", state, "trigger");
            for (String said : List.of("ended", "interrupted")) {
                NodeModel seen = GraphAuthoring.addFunction(
                        model, Probes.class, "see", new Vector2f(x, said.equals("ended") ? 200 : 400));
                GraphAuthoring.setInputConstant(seen, "label", name + " " + said);
                GraphAuthoring.wire(
                        model, state, said.equals("ended") ? "onStateEnded" : "onStateInterrupted", seen, "trigger");
            }
            at = state;
            x += 200;
        }
        NodeModel endState =
                GraphAuthoring.addFunction(model, AbilityActivation.class, "endAbilityState", new Vector2f(x, 0));
        GraphAuthoring.setInputConstant(endState, "optionalStateNameToEnd", "B");
        GraphAuthoring.wire(model, at, "next", endState, "trigger");
        NodeModel end =
                GraphAuthoring.addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(x + 200, 0));
        GraphAuthoring.wire(model, endState, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A graph starts and ends its states in its own flow: a state started ending the one before, End Ability
     * State's node ending one by name, and End Ability reached in the same flow ending the one left, its chain run from
     * inside that flow.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphStartsAndEndsStatesInItsOwnFlow(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityDef def = AbilityDef.of("estest:state_tasks_chain_graph", chainGraph(), AbilitySettings.NONE);
        int handle = system.grantAbility(def, 1);
        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        assertEq(
                helper,
                "⭐ b ended a as it started, End Ability State ended b by its name, End Ability ended c",
                List.of("a ended", "b ended", "c ended"),
                List.copyOf(Probes.seen));
        assertTrue(helper, "and the ability is over", system.activations(handle).isEmpty());
        pig.discard();
        helper.succeed();
    }

    /** The event that starts {@link #eventStateGraph}'s ability. */
    private static final String EVENT_NAME = "test.state_tasks.event";

    /**
     * <pre>
     *   [Activate Ability From Event] → Start Ability State("charging") → Start Ability State("aiming", not ending it)
     *   each state's On State Ended → seeEvent("&lt;name&gt; ended", Event Data)
     *   [On End Ability]              → see("on end")
     * </pre>
     */
    private static CompoundTag eventStateGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry =
                GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivateFromEvent.class, new Vector2f(0, 0));
        NodeModel at = entry;
        float x = 200;
        for (String name : List.of("charging", "aiming")) {
            NodeModel state = GraphAuthoring.addFunction(
                    model, StartAbilityStateTask.class, "startAbilityState", new Vector2f(x, 0));
            GraphAuthoring.setInputConstant(state, "stateName", name);
            GraphAuthoring.setInputConstant(state, "endCurrentState", false);
            GraphAuthoring.wire(model, at, "next", state, "trigger");
            NodeModel ended = GraphAuthoring.addFunction(model, Probes.class, "seeEvent", new Vector2f(x, 200));
            GraphAuthoring.setInputConstant(ended, "label", name + " ended");
            GraphAuthoring.wire(model, state, "onStateEnded", ended, "trigger");
            GraphAuthoring.wire(model, entry, "eventData", ended, "eventData");
            at = state;
            x += 200;
        }
        NodeModel onEnd = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel seen = GraphAuthoring.addFunction(model, Probes.class, "see", new Vector2f(200, 400));
        GraphAuthoring.setInputConstant(seen, "label", "on end");
        GraphAuthoring.wire(model, onEnd, "next", seen, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A state's last word as the ability ends reads what its run published: the event that started it, after an
     * {@code On End} whose flow came first, and in every chain the sweep runs, not only the first. Unreal's ubergraph
     * frame outlives the end. What the run published used to be let go as soon as the run was marked ended, and the
     * chain read no event. A Per Actor instance, twice: each run's chains read that run's event.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStatesLastWordReadsWhatItsRunPublished(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilitySettings triggered = AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_NAME));
        AbilityDef def = AbilityDef.of(
                "estest:state_tasks_event_graph",
                eventStateGraph(),
                triggered.withNet(triggered.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)));
        int handle = system.grantAbility(def, 1);
        for (float magnitude : new float[] {7f, 2f}) {
            Probes.seen.clear();
            assertEq(
                    helper,
                    "the event starts it",
                    1,
                    system.handleGameplayEvent(
                            GameplayEventData.of(GameplayTag.of(EVENT_NAME), null, null, magnitude)));
            system.activation(handle).end(false);
            assertEq(
                    helper,
                    "⭐ On End, then each state's chain, the last started first, reading the event its run "
                            + "began with",
                    List.of(
                            "on end",
                            "aiming ended " + EVENT_NAME + " " + magnitude,
                            "charging ended " + EVENT_NAME + " " + magnitude),
                    List.copyOf(Probes.seen));
        }
        pig.discard();
        helper.succeed();
    }

    // ---- Spawn Actor (AbilityTask_SpawnActor.cpp) ----

    /**
     * Spawn Actor puts the prefab where the target data's first entry says (a hit's place, an end point's, else the
     * body's) on the server; a client's copy, or no class, does not spawn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void spawnActorPutsThePrefabWhereTheTargetDataSays(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        Entity aimedAt = pig(helper, new BlockPos(4, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        PrefabClass<ESComponent> prefab = PrefabClass.of(MoverPrefabs.REF);
        List<Entity> spawned = new ArrayList<>();

        Vec3 hitAt = aimedAt.position();
        Vec3 endAt = pig.position().add(2, 0, 3);
        Map<String, TargetDataHandle> aims = new LinkedHashMap<>();
        aims.put("hit", TargetDataHandle.fromHitResult(HitResult.found(aimedAt, null, pig.position(), null, true)));
        aims.put(
                "end point",
                TargetDataHandle.fromLocations(
                        TargetingLocation.of(pig), TargetingLocation.literal(endAt, new Quaternionf())));
        aims.put("nothing", TargetDataHandle.EMPTY);
        Map<String, Vec3> expected = Map.of("hit", hitAt, "end point", endAt, "nothing", pig.position());
        for (var aim : aims.entrySet()) {
            List<String> heard = new ArrayList<>();
            ESObject[] root = new ESObject[1];
            SpawnActorTask task = SpawnActorTask.spawnActor(run, aim.getValue(), prefab);
            task.success.add(made -> {
                heard.add("success");
                root[0] = made.spawnedActor();
            });
            task.didNotSpawn.add(made -> heard.add("did not spawn"));
            run.beginTask(task);
            assertEq(helper, aim.getKey() + ": it spawned", List.of("success"), heard);
            Entity body = root[0] == null || root[0].tree() == null
                    ? null
                    : root[0].tree().host();
            assertTrue(helper, aim.getKey() + ": a body of its own", body != null);
            spawned.add(body);
            assertTrue(
                    helper,
                    "⭐ " + aim.getKey() + ": where the target data says, got " + body.position(),
                    body.position().distanceTo(expected.get(aim.getKey())) < 1.0e-3);
            assertTrue(helper, "and the task ended", !run.hasTask(task));
        }

        List<String> nothing = new ArrayList<>();
        SpawnActorTask noClass = SpawnActorTask.spawnActor(run, TargetDataHandle.EMPTY, null);
        noClass.didNotSpawn.add(made -> nothing.add("did not spawn " + made.spawnedActor()));
        run.beginTask(noClass);
        assertEq(helper, "⭐ no class: did not spawn, with nothing", List.of("did not spawn null"), nothing);
        assertTrue(helper, "said", WarnOnce.saidAny("spawn-actor-task-no-class"));

        // a client's copy, predicting — one that writes down what it asks the server, as a GameTest has no client: only
        // the server spawns
        AbilityCopies.Telling owner = new AbilityCopies.Telling();
        owner.hostedBy(pig);
        AbilityCopies.loaded(
                owner,
                ESGameTestHelpers.withAbilities(
                        ESGameTestHelpers.clipLibrary(), ref -> ref.equals(idle().id()) ? idle() : null));
        int handle = system.grantAbility(idle(), 1);
        AbilityCopies.tell(system, owner);
        assertTrue(helper, "the client predicts it", owner.tryActivateAbility(handle));
        AbilityActivation predicted = owner.activation(handle);
        List<String> client = new ArrayList<>();
        SpawnActorTask onClient = SpawnActorTask.spawnActor(predicted, TargetDataHandle.EMPTY, prefab);
        onClient.success.add(made -> client.add("success"));
        onClient.didNotSpawn.add(made -> client.add("did not spawn " + made.spawnedActor()));
        predicted.beginTask(onClient);
        assertEq(helper, "⭐ a client's copy does not spawn", List.of("did not spawn null"), client);
        spawned.forEach(Entity::discard);
        aimedAt.discard();
        pig.discard();
        helper.succeed();
    }

    /**
     * Spawn Actor faces as the end point does, else as the body does, and sets the class's parameters on what it
     * spawns: {@code FinishSpawningActor}'s end point transform, or the owner's; what it hands back is the prefab's root. (That they are set before
     * Begin Play is Spawn Prefab's, whose script node goes the same way: {@code SpawnPrefabGameTest}.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void spawnActorFacesAsTheTargetDataSaysAndSetsTheClasssParameters(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        List<Entity> spawned = new ArrayList<>();

        // a quarter turn left of north (doc 84): west, which a body faces at yaw 90
        TargetDataHandle turned = TargetDataHandle.fromLocations(
                TargetingLocation.of(pig),
                TargetingLocation.literal(pig.position().add(2, 0, 3), new Quaternionf().rotationY(Mth.HALF_PI)));
        float yaw = spawn(helper, run, turned, PrefabClass.of(MoverPrefabs.REF), spawned)
                .tree()
                .host()
                .getYRot();
        assertTrue(
                helper, "⭐ facing as the end point does, got " + yaw, Math.abs(Mth.wrapDegrees(yaw - 90f)) < 1.0e-2f);

        pig.setYRot(45f);
        yaw = spawn(helper, run, TargetDataHandle.EMPTY, PrefabClass.of(MoverPrefabs.REF), spawned)
                .tree()
                .host()
                .getYRot();
        assertTrue(
                helper,
                "⭐ no target data: facing as the body does, got " + yaw,
                Math.abs(Mth.wrapDegrees(yaw - 45f)) < 1.0e-2f);

        ESObject circle = spawn(
                helper,
                run,
                TargetDataHandle.EMPTY,
                new PrefabClass<>(TargetActorClasses.RADIUS, Map.of("radius", 7f)),
                spawned);
        RadiusTargetActor actor = circle.getComponent(RadiusTargetActor.class);
        assertTrue(
                helper,
                "⭐ the class's parameter set on what it spawned, got "
                        + (actor == null ? "no target actor" : actor.radius()),
                actor != null && actor.radius() == 7f);
        assertTrue(
                helper,
                "and what it hands back is the prefab's root",
                circle.tree().root() == circle);
        spawned.forEach(Entity::discard);
        pig.discard();
        helper.succeed();
    }

    private static final ResourceLocation PLAIN = ResourceLocation.fromNamespaceAndPath("estest", "state_tasks_plain");

    /** A prefab with no Ability System, served beside the pig's own. */
    private record PlainPrefab(ResourceLocation id) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            return kind == ESAssetKinds.PREFAB && id.toString().equals(ref) ? kind.cast(new ESObject("Plain")) : null;
        }
    }

    /**
     * Spawn Actor's Body, as Spawn Prefab's: Auto stands a prefab with an Ability System on a living body and one
     * without on a plain body; Living and Non-living say so whatever the prefab has. The node's pin starts at Auto.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void spawnActorsBodyIsLivingAsItSays(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        // the pig's own prefab, with an Ability System, is MoverPrefabs.REF; the plain one is served beside it
        PrefabInstance mounted =
                MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, ESAssets.of(new PlainPrefab(PLAIN)), () -> {
                    ESObject root = new ESObject("state_body");
                    root.addComponent(new AbilitySystemComponent());
                    return root;
                });
        AbilitySystemComponent system =
                mounted == null ? null : mounted.root().getComponent(AbilitySystemComponent.class);
        assertTrue(helper, "the tree built", system != null);
        AbilityActivation run = running(helper, system);
        PrefabClass<ESComponent> withSystem = PrefabClass.of(MoverPrefabs.REF);
        PrefabClass<ESComponent> plain = PrefabClass.of(PLAIN);
        List<Entity> spawned = new ArrayList<>();

        Entity auto = spawn(helper, run, TargetDataHandle.EMPTY, withSystem, SpawnBody.AUTO, spawned)
                .tree()
                .host();
        Entity autoPlain = spawn(helper, run, TargetDataHandle.EMPTY, plain, SpawnBody.AUTO, spawned)
                .tree()
                .host();
        Entity living = spawn(helper, run, TargetDataHandle.EMPTY, plain, SpawnBody.LIVING, spawned)
                .tree()
                .host();
        Entity nonLiving = spawn(helper, run, TargetDataHandle.EMPTY, withSystem, SpawnBody.NON_LIVING, spawned)
                .tree()
                .host();
        assertTrue(helper, "⭐ Auto, with an Ability System: living", auto instanceof StudioLivingEntity);
        assertTrue(helper, "⭐ Auto, without: not", autoPlain instanceof StudioEntity);
        assertTrue(helper, "⭐ Living: living", living instanceof StudioLivingEntity);
        assertTrue(helper, "⭐ Non-living: not", nonLiving instanceof StudioEntity);

        NodeModel node = GraphAuthoring.addFunction(
                new EsAbilityGraph().graphModel, SpawnActorTask.class, "spawnActor", new Vector2f(0, 0));
        var pin = node.getInputsById().get("body");
        Object initial = pin == null || pin.getEmbeddedValue() == null
                ? null
                : pin.getEmbeddedValue().getValue();
        assertEq(helper, "⭐ the node's Body starts at Auto", "AUTO", String.valueOf(initial));
        spawned.forEach(Entity::discard);
        pig.discard();
        helper.succeed();
    }

    /** What a Spawn Actor of {@code prefab} aimed by {@code aim} hands back, its body written down to be taken away. */
    private static ESObject spawn(
            GameTestHelper helper,
            AbilityActivation run,
            TargetDataHandle aim,
            PrefabClass<ESComponent> prefab,
            List<Entity> spawned) {
        return spawn(helper, run, aim, prefab, SpawnBody.AUTO, spawned);
    }

    private static ESObject spawn(
            GameTestHelper helper,
            AbilityActivation run,
            TargetDataHandle aim,
            PrefabClass<ESComponent> prefab,
            SpawnBody standsOn,
            List<Entity> spawned) {
        ESObject[] root = new ESObject[1];
        SpawnActorTask task = SpawnActorTask.spawnActor(run, aim, prefab, standsOn);
        task.success.add(made -> root[0] = made.spawnedActor());
        run.beginTask(task);
        Entity body = root[0] == null || root[0].tree() == null
                ? null
                : root[0].tree().host();
        assertTrue(helper, "it spawned a body of its own", body != null);
        spawned.add(body);
        return root[0];
    }

    // ---- Visualize Targeting (AbilityTask_VisualizeTargeting.cpp) ----

    /**
     * Visualize Targeting puts up a target actor that aims until its time is up: started, listed, never confirmed;
     * {@code Time Elapsed} and the actor taken down as the task goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void visualizeTargetingShowsAnActorUntilItsTimeIsUp(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        List<String> heard = new ArrayList<>();
        // Minecraft's yaw: -90 faces +X
        pig.setYRot(-90f);
        VisualizeTargetingTask show = VisualizeTargetingTask.visualizeTargeting(
                run, new PrefabClass<>(TargetActorClasses.GROUND_TRACE, Map.of()), "show", 0.1f);
        show.timeElapsed.add(nothing -> heard.add("time elapsed"));
        run.beginTask(show);
        GameplayAbilityTargetActor actor = show.targetActor();
        assertTrue(
                helper,
                "⭐ an actor up, started by this run, listed",
                actor != null
                        && actor.owningAbility() == run
                        && system.spawnedTargetActors().contains(actor));
        Vector3f front = actor.owner().transform().levelForward();
        assertTrue(
                helper,
                "⭐ stood facing the way its avatar faces (doc 84): " + front,
                front.distance(1f, 0f, 0f) < 1e-3f);
        assertEq(helper, "its instance name", "show", show.instanceName());
        for (int i = 0; i < 6 && run.hasTask(show); i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "⭐ Time Elapsed once its time is up", List.of("time elapsed"), heard);
        assertTrue(helper, "⭐ and the actor taken down with the task", !run.hasTask(show) && actor.isDestroyed());
        assertTrue(
                helper, "⭐ and no longer listed", !system.spawnedTargetActors().contains(actor));

        VisualizeTargetingTask forever = VisualizeTargetingTask.visualizeTargeting(
                run, new PrefabClass<>(TargetActorClasses.GROUND_TRACE, Map.of()), "forever", -1f);
        run.beginTask(forever);
        GameplayAbilityTargetActor up = forever.targetActor();
        for (int i = 0; i < 6; i++) {
            frameThenTick(pig);
        }
        assertTrue(
                helper,
                "⭐ no duration: up for as long as the ability runs",
                run.hasTask(forever) && up != null && !up.isDestroyed());
        run.end(false);
        assertTrue(helper, "and down as it ends", up.isDestroyed());
        pig.discard();
        helper.succeed();
    }

    /**
     * Visualize Targeting with no class, or one with no target actor at its root, says so and ends, as Wait Target
     * Data's does; Unreal's {@code check} on the class and {@code CastChecked} of its default object
     * ({@code ShouldSpawnTargetActor}) are crashes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void visualizeTargetingWithNoClassOrTheWrongOneSaysSo(GameTestHelper helper) {
        WarnOnce.forget();
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        ESTimers timers = run.timers();
        int counting = timers.size();
        VisualizeTargetingTask none = VisualizeTargetingTask.visualizeTargeting(run, null, "none", 5f);
        run.beginTask(none);
        assertTrue(
                helper,
                "⭐ no class: said, and the task over with nothing up",
                WarnOnce.said("visualize-targeting-no-class") && !run.hasTask(none) && none.targetActor() == null);
        VisualizeTargetingTask wrong =
                VisualizeTargetingTask.visualizeTargeting(run, PrefabClass.of(MoverPrefabs.REF), "wrong", 5f);
        run.beginTask(wrong);
        assertTrue(
                helper,
                "⭐ a prefab with no target actor at its root: said, and the task over with nothing up",
                WarnOnce.said("visualize-targeting-class:" + MoverPrefabs.REF)
                        && !run.hasTask(wrong)
                        && wrong.targetActor() == null);
        assertEq(helper, "their durations' timers gone with them", counting, timers.size());
        assertTrue(helper, "nothing listed", system.spawnedTargetActors().isEmpty());
        run.end(false);
        pig.discard();
        helper.succeed();
    }

    /**
     * An actor handed in is started where it should be up, taken down where it should not, and taken down as the task
     * goes; none handed in ends the task.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void visualizeTargetingUsingAnActorHandedIn(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mob(helper, pig);
        AbilityActivation run = running(helper, system);
        GameplayAbilityTargetActor given = putUp(helper, pig);
        VisualizeTargetingTask shown = VisualizeTargetingTask.visualizeTargetingUsingActor(run, given, "given", -1f);
        run.beginTask(shown);
        assertTrue(
                helper,
                "⭐ started by this run where it is locally controlled",
                given.owningAbility() == run && !given.isDestroyed());
        run.endTask(shown);
        assertTrue(helper, "⭐ taken down with the task, handed in or not", given.isDestroyed());

        VisualizeTargetingTask none = VisualizeTargetingTask.visualizeTargetingUsingActor(run, null, "none", -1f);
        run.beginTask(none);
        assertTrue(helper, "none handed in: the task ends", !run.hasTask(none));
        run.end(false);

        // a client's copy, predicting — locally controlled there, and no authority: it shows the actor all the same, as
        // Unreal asks only whether it is locally controlled
        AbilityCopies.Telling owner = new AbilityCopies.Telling();
        owner.hostedBy(pig);
        AbilityCopies.loaded(
                owner,
                ESGameTestHelpers.withAbilities(
                        ESGameTestHelpers.clipLibrary(), ref -> ref.equals(idle().id()) ? idle() : null));
        int predictedHandle = system.grantAbility(idle(), 1);
        AbilityCopies.tell(system, owner);
        assertTrue(helper, "the client predicts it", owner.tryActivateAbility(predictedHandle));
        AbilityActivation predicted = owner.activation(predictedHandle);
        GameplayAbilityTargetActor onClient = putUp(helper, pig);
        predicted.beginTask(VisualizeTargetingTask.visualizeTargetingUsingActor(predicted, onClient, "client", -1f));
        assertTrue(
                helper,
                "⭐ started on the client's copy, and listed there",
                onClient.owningAbility() == predicted
                        && !onClient.isDestroyed()
                        && owner.spawnedTargetActors().contains(onClient));
        predicted.end(false);
        assertTrue(helper, "and taken down as its ability ends", onClient.isDestroyed());

        // a body a player drives: its server copy is not locally controlled, and shows nothing
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
        AbilitySystemComponent driven = mountSystem(boat);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the player got aboard", driven != null && driver.startRiding(boat, true));
            // the server's own, so the server starts it on a body a player steers
            AbilityDef serverIdle = GameplayAbilities.register(
                    "estest:state_tasks_server_idle",
                    AbilitySettings.NONE.withNet(
                            AbilitySettings.NONE.net().withExecutionPolicy(NetExecutionPolicy.SERVER_ONLY)),
                    () -> started -> {});
            int handle = driven.grantAbility(serverIdle, 1);
            assertTrue(helper, "the server runs it on the player's body", driven.tryActivateAbility(handle));
            AbilityActivation serverRun = driven.activation(handle);
            assertTrue(helper, "not locally controlled there", !driven.isLocallyControlled());
            GameplayAbilityTargetActor notHere = putUp(helper, boat);
            VisualizeTargetingTask elsewhere =
                    VisualizeTargetingTask.visualizeTargetingUsingActor(serverRun, notHere, "elsewhere", -1f);
            serverRun.beginTask(elsewhere);
            assertTrue(
                    helper,
                    "⭐ not where it should be up: taken down at once, the task waiting on",
                    notHere.isDestroyed() && serverRun.hasTask(elsewhere));
            serverRun.end(false);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(driver);
        }
        boat.discard();
        pig.discard();
        helper.succeed();
    }

    // ---- the nodes ----

    /**
     * Each is a task node in an ability's graph and not a character script's: an output per delegate and per
     * payload field, the task's own, no pin for the ability it runs in; a class picked on the node, its parameters the
     * pins in its place.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachIsATaskNodeOfAnAbilitysGraph(GameTestHelper helper) {
        List<String> inAbility = offered(EsAbilityGraph.class);
        List<String> inScript = offered(EsScriptGraph.class);
        record Shape(
                Class<?> type,
                String factory,
                List<String> outputs,
                List<String> inputs,
                @Nullable String classOption) {}
        List<Shape> shapes = List.of(
                new Shape(
                        StartAbilityStateTask.class,
                        "startAbilityState",
                        List.of("onStateEnded", "onStateInterrupted"),
                        List.of("stateName", "endCurrentState"),
                        null),
                new Shape(
                        SpawnActorTask.class,
                        "spawnActor",
                        List.of("success", "didNotSpawn", "spawnedActor"),
                        List.of("targetData"),
                        "prefabClass"),
                new Shape(
                        VisualizeTargetingTask.class,
                        "visualizeTargeting",
                        List.of("timeElapsed"),
                        List.of("taskInstanceName", "duration"),
                        "targetClass"),
                new Shape(
                        VisualizeTargetingTask.class,
                        "visualizeTargetingUsingActor",
                        List.of("timeElapsed"),
                        List.of("targetActor", "taskInstanceName", "duration"),
                        null));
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
                    ((ICustomNodeModel) node).getNode() instanceof MemberNodes.CallTask);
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
            if (shape.classOption() != null) {
                String radius = PinExpansions.pinId(shape.classOption(), "radius");
                assertTrue(
                        helper,
                        shape.factory() + ": no class picked, no parameter pins",
                        !node.getInputsById().containsKey(radius));
                GraphAuthoring.setOption(node, shape.classOption(), TargetActorClasses.RADIUS.toString());
                assertTrue(
                        helper,
                        "⭐ " + shape.factory() + ": the class picked on the node, its parameters the pins",
                        node.getInputsById().containsKey(radius));
            }
        }
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .map(Member::name)
                .toList();
    }

    /** A ground trace target actor put up by itself at {@code at}'s feet. */
    private static GameplayAbilityTargetActor putUp(GameTestHelper helper, Entity at) {
        PrefabInstance tree = LocalPrefabs.spawn(
                helper.getLevel(), TargetActorClasses.GROUND_TRACE, at.position(), new Quaternionf(), spawned -> {});
        GameplayAbilityTargetActor actor =
                tree == null ? null : tree.root().getComponent(GameplayAbilityTargetActor.class);
        assertTrue(helper, "a target actor stands", actor != null);
        return actor;
    }
}
