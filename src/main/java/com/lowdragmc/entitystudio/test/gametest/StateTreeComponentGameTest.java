package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeReference;
import com.lowdragmc.entitystudio.core.statetree.StateTreeReferenceOverrides;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTrees;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;

/**
 * The {@code state_tree} component runs its asset on its body (doc 52 §3.4) — Unreal's {@code UStateTreeComponent}:
 * started at begin, asleep while the tree has nothing to do and woken by an event, stopped, paused and resumed, restarted
 * when its asset is saved over; the body's components handed to the nodes that ask for them, and a tree that cannot have
 * them not started; parameters set on the component reaching the tree; a body of another class than the asset expects
 * not running it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StateTreeComponentGameTest {

    private static final String REF = "estest:state_tree";
    private static final String JAVA_REF = "estest:state_tree_java";
    private static final String REF2 = "estest:state_tree_other";
    private static final String SCRIPT_REF = "estest:state_tree_script";
    private static final String REF3 = "estest:state_tree_third";
    /** A tree of another kind than the component's ({@link OtherKindSchema}). */
    private static final String OTHER_KIND = "estest:state_tree_other_kind";
    /** A tree that compiles until it is saved again, linking itself. */
    private static final String BREAKS = "estest:state_tree_breaks";

    private static final GameplayTag GO = GameplayTag.of("Test.StateTree.Go");
    private static final GameplayTag BACK = GameplayTag.of("Test.StateTree.Back");
    /** The tag of a Linked Asset state the component's linked state tree overrides swap. */
    private static final GameplayTag SWAP = GameplayTag.of("Test.StateTree.Swap");
    /** Tags of rows of the linked state tree overrides no state has. */
    private static final GameplayTag ROW_A = GameplayTag.of("Test.StateTree.RowA");

    private static final GameplayTag ROW_B = GameplayTag.of("Test.StateTree.RowB");
    private static final GameplayTag ROW_C = GameplayTag.of("Test.StateTree.RowC");
    private static final GameplayTag ROW_D = GameplayTag.of("Test.StateTree.RowD");
    /** An event no transition waits for: it only wakes the tree. */
    private static final GameplayTag NOTHING = GameplayTag.of("Test.StateTree.Nothing");

    /** What each body's tasks did, by body. */
    private static final Map<Object, List<String>> HEARD = Collections.synchronizedMap(new WeakHashMap<>());

    private StateTreeComponentGameTest() {}

    private static void heard(StateTreeExecutionContext context, String what) {
        HEARD.computeIfAbsent(context.getOwner(), owner -> Collections.synchronizedList(new ArrayList<>()))
                .add(what);
    }

    private static List<String> heard(Object owner) {
        return List.copyOf(HEARD.getOrDefault(owner, List.of()));
    }

    /** Says when its state is entered and left; does not tick, so a tree of nothing else can sleep. */
    public static class Recorder extends StateTreeTaskBase {
        public static class Data {
            @Persisted
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int value;
        }

        public Recorder() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "enter " + name + " " + context.getInstanceData(this, Data.class).value);
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "exit " + name);
        }
    }

    /** Needs its body's AI controller, and says whether it got it — its own body's. */
    public static class NeedsController extends StateTreeTaskBase {
        private transient StateTreeLinker.Handle<AIControllerComponent> controller;

        public NeedsController() {
            shouldCallTick = false;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            controller = linker.linkExternalData(AIControllerComponent.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            AIControllerComponent handed = context.getExternalData(controller);
            heard(context, "controller " + (handed != null && handed.hostEntity() == context.getOwner()));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Writes down every run status its object's state tree tells, from before the tree starts. */
    public static final class RunStatuses extends ESComponent {
        static final String TYPE = "estest:state_tree_run_statuses";

        final List<StateTreeRunStatus> told = new ArrayList<>();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onEnable() {
            StateTreeComponent tree = owner().getComponent(StateTreeComponent.class);
            if (tree != null) {
                tree.onStateTreeRunStatusChanged().add(changed -> told.add(changed.runStatus()));
            }
        }
    }

    /** Stops its own tree from its tick, through the component handed to it — and says so, and when it is left. */
    public static class StopsItsTree extends StateTreeTaskBase {
        private transient StateTreeLinker.Handle<StateTreeComponent> component;

        @Override
        public boolean link(StateTreeLinker linker) {
            component = linker.linkExternalData(StateTreeComponent.class);
            return true;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            heard(context, "stop");
            context.getExternalData(component).stopLogic("its task");
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "exit stopper");
        }
    }

    /**
     * Asks for four things of four kinds and says, as its state is entered, whether each is its own body's — the body's AI
     * controller, the body, the body's state tree component, the body's level; ticked, says if the controller it is
     * handed has been destroyed.
     */
    public static class NeedsMany extends StateTreeTaskBase {
        private transient StateTreeLinker.Handle<AIControllerComponent> controller;
        private transient StateTreeLinker.Handle<LivingEntity> body;
        private transient StateTreeLinker.Handle<StateTreeComponent> tree;
        private transient StateTreeLinker.Handle<Level> level;

        @Override
        public boolean link(StateTreeLinker linker) {
            controller = linker.linkExternalData(AIControllerComponent.class);
            body = linker.linkExternalData(LivingEntity.class);
            tree = linker.linkExternalData(StateTreeComponent.class);
            level = linker.linkExternalData(Level.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            Entity owner = (Entity) context.getOwner();
            AIControllerComponent handed = context.getExternalData(controller);
            StateTreeComponent component = context.getExternalData(tree);
            heard(
                    context,
                    "many " + (handed != null && handed.hostEntity() == owner) + " "
                            + (context.getExternalData(body) == owner) + " "
                            + (component != null && component.hostEntity() == owner) + " "
                            + (context.getExternalData(level) == owner.level()));
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            AIControllerComponent handed = context.getExternalData(controller);
            if (handed == null || handed.isDestroyed()) {
                heard(context, "handed " + (handed == null ? "no controller" : "a destroyed controller"));
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** A kind of tree other than the component's — what the linked state tree overrides refuse. */
    public static final class OtherKindSchema extends StateTreeSchema {}

    private static void registerNodes() {
        StateTreeNodeTypes.register("estest:recorder", Recorder.class, Recorder::new);
        StateTreeNodeTypes.register("estest:needs_controller", NeedsController.class, NeedsController::new);
        StateTreeNodeTypes.register("estest:stops_its_tree", StopsItsTree.class, StopsItsTree::new);
        StateTreeNodeTypes.register("estest:needs_many", NeedsMany.class, NeedsMany::new);
        StateTreeNodeTypes.register("estest:thrower", Thrower.class, Thrower::new);
        StateTreeSchemas.register("estest:other_kind", OtherKindSchema.class, OtherKindSchema::new);
    }

    /** The component's linked state tree overrides as it saves them, in order: each row's tag and tree. */
    private static List<String> linkedRows(GameTestHelper helper, StateTreeComponent component) {
        List<String> rows = new ArrayList<>();
        for (CompoundTag row : savedLinkedRows(helper, component)) {
            rows.add(row.getString("tag") + " " + row.getString("tree"));
        }
        return rows;
    }

    private static List<CompoundTag> savedLinkedRows(GameTestHelper helper, StateTreeComponent component) {
        List<CompoundTag> rows = new ArrayList<>();
        if (component.serializeAdditionalNBT(helper.getLevel().registryAccess()) instanceof CompoundTag saved) {
            for (Tag row : saved.getList("linked", Tag.TAG_COMPOUND)) {
                rows.add((CompoundTag) row);
            }
        }
        return rows;
    }

    private static String row(GameplayTag tag, String tree) {
        return tag.name() + " " + tree;
    }

    /** A tree for the component, with an int parameter {@code Value} of 1 for the recorders. */
    private static StateTreeEditorData newTree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", 1);
        return data;
    }

    /** A {@link Recorder} named {@code name} in {@code state}, {@code Value} bound into it. */
    private static void record(StateTreeEditorData data, StateTreeEditorState state, String name) {
        Recorder recorder = new Recorder();
        recorder.name = name;
        StateTreeEditorNode<Recorder> node = state.addTask(recorder);
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(node.id, "value"));
    }

    /** {@code Root → A, B}: A goes to B on {@link #GO}, each records itself; {@code Value} bound into both. */
    private static StateTreeEditorData twoStates() {
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        record(data, a, "A");
        record(data, b, "B");
        a.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, b);
        return data;
    }

    /** {@link #twoStates} saved again: its first state renamed A2, and Value 2. */
    private static StateTreeEditorData savedAgain() {
        StateTreeEditorData changed = twoStates();
        changed.rootParameters.set("Value", 2);
        changed.subTrees.get(0).children.get(0).name = "A2";
        ((Recorder) changed.subTrees.get(0).children.get(0).tasks.get(0).getNode()).name = "A2";
        return changed;
    }

    /** {@code Root → name ⟨Delay seconds, records itself⟩}, its Delay's success taking it to {@code then}, or nowhere. */
    private static StateTreeEditorData delayed(String name, float seconds, @Nullable String then) {
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState waiting = root.addChildState(name);
        StateTreeEditorNode<StateTreeDelayTask> delay = waiting.addTask(new StateTreeDelayTask());
        delay.<StateTreeDelayTask.Data>getInstanceData().duration = seconds;
        record(data, waiting, name);
        if (then != null) {
            StateTreeEditorState next = root.addChildState(then);
            record(data, next, then);
            waiting.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, next);
        }
        return data;
    }

    private static ESAssets library(Supplier<CompoundTag> asset) {
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset.get() : null))
                .build();
    }

    private static boolean in(StateTreeComponent component, String... states) {
        return component.getActiveStateNames().equals(List.of(states));
    }

    /** A body carrying a {@code state_tree} running {@link #REF} from {@code assets}, and whatever else is given. */
    private static StateTreeComponent body(
            GameTestHelper helper,
            int x,
            ESAssets assets,
            Consumer<StateTreeComponent> setUp,
            Supplier<List<ESComponent>> others) {
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            for (ESComponent other : others.get()) {
                root.addComponent(other);
            }
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            setUp.accept(component);
            root.addComponent(component);
            return root;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        helper.assertTrue(component != null, "the component is on it");
        StateTreeLogWatch.watch(helper, entity);
        return component;
    }

    private static StateTreeComponent body(GameTestHelper helper, int x, ESAssets assets) {
        return body(helper, x, assets, component -> {}, List::of);
    }

    @Nullable
    private static Object owner(StateTreeComponent component) {
        return component.hostEntity();
    }

    /**
     * A level going away with a tree running on a body in it is not kept: the level's runtime lets its bodies go, the tree
     * stops and its node's state is left — and the stop, asking about its body, makes no runtime for the level again. In
     * the nether, on a body never put into it — its runtime let go as the server's shutdown does; a batch of its own, as
     * letting go also drops the side's waiting remote calls. Batches run in no set order, and others use the nether: what
     * one left there is let go first.
     */
    @GameTest(template = "empty", batch = "state_tree_unload", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aLevelGoingAwayIsNotKeptByItsTreesStopping(GameTestHelper helper) {
        registerNodes();
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        helper.assertTrue(nether != null, "the nether");
        ESLevelRuntime.unload(nether);
        helper.assertTrue(ESLevelRuntime.existing(nether) == null, "the nether, carrying nothing");
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTask(new NeedsController());
        record(data, root, "Root");
        CompoundTag asset = StateTreeCodec.write(data);
        StudioLivingEntity entity = ESEntities.STUDIO_LIVING.get().create(nether);
        helper.assertTrue(entity != null, "a body for the nether");
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, library(() -> asset), () -> {
            ESObject thinker = new ESObject("Thinker");
            thinker.addComponent(new AIControllerComponent());
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            thinker.addComponent(component);
            return thinker;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running on its body in the nether"))
                .thenExecute(() -> {
                    ESLevelRuntime.unload(nether);
                    helper.assertTrue(
                            ESLevelRuntime.existing(nether) == null,
                            "the nether's runtime gone, not made again by the tree stopping");
                    helper.assertFalse(component.isRunning(), "the tree stopped");
                    helper.assertTrue(
                            heard(entity).equals(List.of("controller true", "enter Root 1", "exit Root")),
                            "its state left: " + heard(entity));
                    helper.assertTrue(
                            ESEntityRuntime.find(entity, AIControllerComponent.class) == null
                                    && ESLevelRuntime.existing(nether) == null,
                            "asking about the body there makes none either");
                })
                .thenSucceed();
    }

    /**
     * Started as its body begins; with nothing to tick it sleeps — its tick off — and an event wakes it: the transition is
     * taken, A left and B entered, and it sleeps again; the run status did not change on the way.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itStartsOnItsBodySleepsAndAnEventWakesIt(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        component.isRunning() && component.getActiveStateNames().equals(List.of("Root", "A")),
                        "running in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.getStateTreeRunStatus() == StateTreeRunStatus.RUNNING,
                            "status " + component.getStateTreeRunStatus());
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1")),
                            "A entered with the parameter bound in: " + heard(owner(component)));
                })
                .thenWaitUntil(() -> helper.assertFalse(component.isTickEnabled(), "asleep: nothing to tick"))
                .thenExecute(() -> {
                    component.sendStateTreeEvent(GO);
                    helper.assertTrue(component.isTickEnabled(), "the event woke it");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "in B: " + component.getActiveStateNames()))
                .thenExecute(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter B 1")),
                        "A left, B entered: " + heard(owner(component))))
                .thenWaitUntil(() -> helper.assertFalse(component.isTickEnabled(), "asleep again"))
                .thenExecute(() -> helper.assertTrue(statuses.isEmpty(), "still running all along: " + statuses))
                .thenSucceed();
    }

    /**
     * Its body dying stops it (doc 52 §4.18.7): the AI controller beside it lets the dead body go as Unreal's lets a
     * dead pawn go, and stops its brain — Unreal's {@code bStopAILogicOnUnposses}, on unless set off: its state left,
     * the tree stopped. Set off, the tree runs on past the body.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itsBodyDyingStopsItUnlessItsControllerSaysOtherwise(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent stops =
                body(helper, 2, library(() -> asset), component -> {}, () -> List.of(new AIControllerComponent()));
        StateTreeComponent runsOn = body(helper, 5, library(() -> asset), component -> {}, () -> {
            AIControllerComponent ai = new AIControllerComponent();
            ai.setStopAILogicOnUnpossess(false);
            return List.of(ai);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(stops.isRunning() && runsOn.isRunning(), "not running yet"))
                .thenExecute(() -> {
                    for (StateTreeComponent component : List.of(stops, runsOn)) {
                        LivingEntity body = (LivingEntity) component.hostEntity();
                        body.hurt(body.damageSources().generic(), 1000f);
                        helper.assertTrue(body.isDeadOrDying(), "the body is dead");
                    }
                    helper.assertFalse(stops.isRunning(), "⭐ its brain stopped with it");
                    helper.assertTrue(
                            heard(owner(stops)).equals(List.of("enter A 1", "exit A")),
                            "its state left: " + heard(owner(stops)));
                    helper.assertTrue(runsOn.isRunning(), "⭐ told otherwise, it runs on");
                    helper.assertTrue(
                            heard(owner(runsOn)).equals(List.of("enter A 1")), "still in A: " + heard(owner(runsOn)));
                })
                .thenSucceed();
    }

    /**
     * A node asking for the body's AI controller gets it when the body has one; on a body without, the tree does not start
     * — nothing entered — as Unreal's does not without its external data.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aNodeGetsTheComponentItAsksForAndATreeWithoutItDoesNotStart(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.addSubTree("Root").addTask(new NeedsController());
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent with =
                body(helper, 2, library(() -> asset), component -> {}, () -> List.of(new AIControllerComponent()));
        StateTreeComponent without = body(helper, 5, library(() -> asset));
        StateTreeLogWatch.expect(without.hostEntity(), "Could not find required component AIControllerComponent");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(with.isRunning(), "the body with a controller runs it"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(with)).equals(List.of("controller true")),
                            "handed the controller: " + heard(owner(with)));
                    helper.assertFalse(without.isRunning(), "the body without one does not run it");
                    helper.assertTrue(heard(owner(without)).isEmpty(), "nothing entered: " + heard(owner(without)));
                    helper.assertFalse(without.isTickEnabled(), "and does not tick");
                })
                .thenSucceed();
    }

    /**
     * A body going away stops its tree, and its states are left — though by then nothing of the body can be found, so its
     * node is handed the component it was handed before ({@code StateTreeComponent.lastExternalData}).
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodyGoingAwayLeavesItsStates(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTask(new NeedsController());
        Recorder recorder = new Recorder();
        recorder.name = "Root";
        StateTreeEditorNode<Recorder> node = root.addTask(recorder);
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(node.id, "value"));
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent component =
                body(helper, 2, library(() -> asset), c -> {}, () -> List.of(new AIControllerComponent()));
        Object[] owner = new Object[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    owner[0] = owner(component);
                    component.hostEntity().discard();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner[0]).contains("exit Root"), "its state left as it went: " + heard(owner[0])))
                .thenExecute(() -> helper.assertFalse(component.isRunning(), "and its tree stopped"))
                .thenSucceed();
    }

    /**
     * The same for a tree its Linked Asset state runs — which collects its external data of its own: the controller the
     * linked tree's node needs is the one handed it before, as the root tree's is, and every frame's state is left rather
     * than the stop failing to find it (doc 52 §4.19.14).
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodyGoingAwayLeavesTheStatesOfATreeItLinks(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData linked = newTree();
        StateTreeEditorState linkedRoot = linked.addSubTree("LinkedRoot");
        linkedRoot.addTask(new NeedsController());
        record(linked, linkedRoot, "Linked");
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        record(data, root, "Root");
        StateTreeEditorState useAsset = root.addChildState("UseAsset", StateTreeTypes.StateType.LINKED_ASSET);
        useAsset.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        useAsset.linkedAsset = REF2;
        data.reparentStates();
        CompoundTag main = StateTreeCodec.write(data);
        CompoundTag linkedAsset = StateTreeCodec.write(linked);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
                    case REF -> main;
                    case REF2 -> linkedAsset;
                    default -> null;
                }))
                .build();
        StateTreeComponent component = body(helper, 2, library, c -> {}, () -> List.of(new AIControllerComponent()));
        Object[] owner = new Object[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).contains("controller true"),
                        "the linked tree running, handed the controller: " + heard(owner(component))))
                .thenExecute(() -> {
                    owner[0] = owner(component);
                    component.hostEntity().discard();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner[0]).contains("exit Linked")
                                && heard(owner[0]).contains("exit Root"),
                        "every frame's state left as it went: " + heard(owner[0])))
                .thenExecute(() -> helper.assertFalse(component.isRunning(), "and its tree stopped"))
                .thenSucceed();
    }

    /**
     * Saved over while it runs: the tree running is stopped — its state left — and the new one started; noticed as it next
     * ticks, which a sleeping tree does when woken.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSaveOverItsAssetRestartsTheTree(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A")),
                        "running in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    asset[0] = StateTreeCodec.write(savedAgain());
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A2")),
                        "the new tree running: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A2 2")),
                            "the old one's state left, the new one's entered: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.STOPPED, StateTreeRunStatus.RUNNING)),
                            "stopped, then running: " + statuses);
                })
                .thenSucceed();
    }

    /**
     * Stop Logic leaves the state and stops; Start Logic starts it again; paused, an event waits — the tree not ticked — and
     * resumed, it is taken.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void stopStartPauseAndResume(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    component.stopLogic("test");
                    helper.assertFalse(component.isRunning(), "stopped");
                    // Unreal's Stop resets the instance data as it ends: the status reads Unset again
                    helper.assertTrue(
                            component.getStateTreeRunStatus() == StateTreeRunStatus.UNSET,
                            "status " + component.getStateTreeRunStatus());
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A")),
                            "A left: " + heard(owner(component)));
                    component.startLogic();
                    helper.assertTrue(
                            component.isRunning()
                                    && component.getActiveStateNames().equals(List.of("Root", "A")),
                            "running in A again: " + component.getActiveStateNames());
                    component.pauseLogic("test");
                    helper.assertTrue(component.isPaused() && !component.isTickEnabled(), "paused, not ticking");
                    component.sendStateTreeEvent(GO);
                    helper.assertFalse(component.isTickEnabled(), "an event does not wake a paused tree");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.getActiveStateNames().equals(List.of("Root", "A")),
                            "still in A while paused: " + component.getActiveStateNames());
                    component.resumeLogic("test");
                    helper.assertTrue(component.isTickEnabled(), "resumed with an event waiting: ticking");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "the event taken after resuming: " + component.getActiveStateNames()))
                .thenSucceed();
    }

    /**
     * Paused before its body's first tick, the tree does not start with it, entering nothing: it starts as it is
     * resumed. A sequence holds a body it plays on before that has ticked this way. Paused while switched off, the same
     * as it is switched on.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void pausedBeforeItBeginsItStartsAsItIsResumed(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(2, 2, 2));
        PrefabInstance tree =
                MoverPrefabs.giveBodyStandingBy(entity, ESMountFlags.CONTROL_ONLY, library(() -> asset), () -> {
                    ESObject root = new ESObject("Thinker");
                    StateTreeComponent brain = new StateTreeComponent();
                    brain.setStateTree(REF);
                    root.addComponent(brain);
                    return root;
                });
        helper.assertTrue(tree != null && tree.isStandingBy(), "built, its body yet to tick");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        StateTreeLogWatch.watch(helper, entity);
        component.pauseLogic("held");
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(component.hasBegunPlay(), "its body ticks");
                    helper.assertFalse(component.isRunning(), "⭐ not started");
                    helper.assertTrue(
                            heard(owner(component)).isEmpty(), "⭐ nothing entered: " + heard(owner(component)));
                    component.resumeLogic("held");
                    helper.assertTrue(component.isRunning() && !component.isPaused(), "⭐ resumed, it starts");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1")), "in A: " + heard(owner(component))))
                .thenExecute(() -> {
                    component.setEnabled(false);
                    component.pauseLogic("held");
                    component.setEnabled(true);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(component.isRunning(), "⭐ paused while off, on again it waits");
                    component.resumeLogic("held");
                    helper.assertTrue(component.isRunning(), "⭐ and starts as it is resumed");
                })
                .thenSucceed();
    }

    /**
     * A parameter set on the component reaches the tree instead of the asset's; it is saved with the component, and one
     * the asset does not have is refused. Set before the component is anywhere — nothing to check it against — one not
     * of the asset's type is taken, and left out as the tree starts.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aParameterSetOnTheComponentReachesTheTree(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component =
                body(helper, 2, library(() -> asset), c -> c.setParameterOverride("Value", 7), List::of);
        boolean[] taken = new boolean[1];
        StateTreeComponent wrongType = body(
                helper, 5, library(() -> asset), c -> taken[0] = c.setParameterOverride("Value", "seven"), List::of);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning() && wrongType.isRunning(), "running"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 7")),
                            "the component's value, not the asset's 1: " + heard(owner(component)));
                    helper.assertTrue(taken[0], "a string for Value taken before the component was anywhere");
                    helper.assertTrue(
                            heard(owner(wrongType)).equals(List.of("enter A 1")),
                            "and left out as the tree started — Value is an int: " + heard(owner(wrongType)));
                    helper.assertFalse(component.setParameterOverride("Nope", 3), "the asset has no Nope");
                    helper.assertFalse(component.setParameterOverride("Value", "seven"), "Value is an int");
                    StateTreeComponent copy = new StateTreeComponent();
                    copy.deserialize(component.serialize());
                    helper.assertTrue(
                            copy.parameterOverrides().size() == 1
                                    && Integer.valueOf(7)
                                            .equals(copy.parameterOverrides()
                                                    .get(0)
                                                    .value()),
                            "saved with the component: " + copy.parameterOverrides());
                    helper.assertTrue(REF.equals(copy.getStateTree()), "and the tree it runs: " + copy.getStateTree());
                })
                .thenSucceed();
    }

    /**
     * A tree linking a subtree and another tree (doc 52 §4.19.6; the component's schema allows them, as Unreal's): the
     * Linked state runs its subtree, the root's value bound into it; the Linked Asset state runs the other
     * tree, handed the value set on the state (7, not its 5). Then the component's linked state tree overrides — Unreal's
     * {@code LinkedStateTreeOverrides}, handed to every context it makes — make the state with their tag run a third tree
     * as it is next entered, with the parameter set on the row (9, not its 3) — saved with the component — or, the row
     * given the tree by its asset, at its own; taken off, the state runs its own tree again.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aLinkedSubtreeAndALinkedAssetRunAndTheOverridesSwapTheAsset(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData other = newTree();
        other.rootParameters.set("Value", 5);
        record(other, other.addSubTree("OtherRoot"), "Other");
        StateTreeEditorData third = newTree();
        third.rootParameters.set("Value", 3);
        record(third, third.addSubTree("ThirdRoot"), "Third");

        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState useSub = root.addChildState("UseSub", StateTreeTypes.StateType.LINKED);
        StateTreeEditorState useAsset = root.addChildState("UseAsset", StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorState sub = data.addSubTree("Sub", StateTreeTypes.StateType.SUBTREE);
        record(data, sub, "Sub");
        useSub.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        useSub.linkedSubtree = StateTreeStateLink.to(sub);
        useSub.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, useAsset);
        useAsset.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        useAsset.tag = SWAP;
        useAsset.linkedAsset = REF2;
        // its Value set here: the other tree's parameter, by its id, overridden
        StateTreePropertyBag.Entry value = other.rootParameters.entry("Value");
        useAsset.parameters.add(value.id(), value.name(), value.type());
        useAsset.parameters.set("Value", 7);
        useAsset.parameterOverrides.add(value.id());
        useAsset.addTransition(TransitionTrigger.ON_EVENT, BACK, TransitionType.GOTO_STATE, useSub);
        data.reparentStates();

        CompoundTag main = StateTreeCodec.write(data);
        CompoundTag otherAsset = StateTreeCodec.write(other);
        CompoundTag thirdAsset = StateTreeCodec.write(third);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
                    case REF -> main;
                    case REF2 -> otherAsset;
                    case REF3 -> thirdAsset;
                    default -> null;
                }))
                .build();
        StateTreeComponent component = body(helper, 2, library);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).contains("enter Sub 1"),
                        "the Linked state runs its subtree, the root's value bound in: " + heard(owner(component))))
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).contains("enter Other 7"),
                        "the Linked Asset state runs the other tree with the value set on it: "
                                + heard(owner(component))))
                .thenExecute(() -> {
                    // Unreal's override flag on the reference's parameters: Value set for the row
                    StateTree thirdTree = library.get(ESAssetKinds.COMPILED_STATE_TREE, REF3);
                    helper.assertTrue(thirdTree != null, "the third tree compiles");
                    StateTreeReference reference = StateTreeReference.of(thirdTree);
                    reference.setPropertyOverridden(
                            thirdTree.defaultParameters().entry("Value").id(), true);
                    reference.getParameters().set("Value", 9);
                    component.addLinkedStateTreeOverrides(SWAP, reference);
                    CompoundTag saved = component.serialize();
                    StateTreeComponent copy = new StateTreeComponent();
                    copy.deserialize(saved);
                    helper.assertTrue(
                            copy.serialize().equals(saved), "saved with the component and read back the same");
                    List<CompoundTag> rows = savedLinkedRows(helper, copy);
                    helper.assertTrue(
                            rows.size() == 1
                                    && rows.get(0).getString("tag").equals(SWAP.name())
                                    && rows.get(0).getString("tree").equals(REF3),
                            "its tag and tree read back: " + rows);
                    StateTreePropertyBag parameters = new StateTreePropertyBag();
                    StateTreeCodec.readOverrides(rows.get(0).getCompound("parameters"), parameters);
                    helper.assertTrue(
                            parameters.size() == 1 && Integer.valueOf(9).equals(parameters.get("Value")),
                            "and the parameter set on the row: " + parameters.entries());
                    component.sendStateTreeEvent(BACK);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).stream()
                                        .filter("enter Sub 1"::equals)
                                        .count()
                                == 2,
                        "back in the subtree: " + heard(owner(component))))
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).contains("enter Third 9"),
                        "the override's tree runs in the state's place, with the row's value: "
                                + heard(owner(component))))
                .thenExecute(() -> {
                    component.addLinkedStateTreeOverrides(SWAP, REF3);
                    component.sendStateTreeEvent(BACK);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).stream()
                                        .filter("enter Sub 1"::equals)
                                        .count()
                                == 3,
                        "back in the subtree again: " + heard(owner(component))))
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).contains("enter Third 3"),
                        "the row given the tree by its asset: at the tree's own value: " + heard(owner(component))))
                .thenExecute(() -> {
                    component.removeLinkedStateTreeOverrides(SWAP);
                    component.sendStateTreeEvent(BACK);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).stream()
                                        .filter("enter Sub 1"::equals)
                                        .count()
                                == 4,
                        "back in the subtree once more: " + heard(owner(component))))
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).stream()
                                        .filter("enter Other 7"::equals)
                                        .count()
                                == 2,
                        "the override taken off: its own asset again: " + heard(owner(component))))
                .thenSucceed();
    }

    /**
     * The linked state tree overrides kept as Unreal's are (doc 52 §4.19.9): a tag's row replaced where it is, else one
     * more; one taken off the way Unreal's {@code RemoveAtSwap} does — the last row moved into its place; a row with no
     * tree kept (Unreal's null reference). Refused, the rows as they were: a tree that cannot be found, a tree of another
     * kind, a tree that is no asset (built in code: it would name nothing), and a whole table with one tree of another
     * kind in it; a table that fits replaces every row. Saved in order.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theLinkedOverridesAreKeptAsUnrealsAre(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData otherKind = new StateTreeEditorData();
        otherKind.schema = new OtherKindSchema();
        otherKind.addSubTree("Root");
        CompoundTag main = StateTreeCodec.write(twoStates());
        CompoundTag otherAsset = StateTreeCodec.write(twoStates());
        CompoundTag thirdAsset = StateTreeCodec.write(twoStates());
        CompoundTag otherKindAsset = StateTreeCodec.write(otherKind);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
                    case REF -> main;
                    case REF2 -> otherAsset;
                    case REF3 -> thirdAsset;
                    case OTHER_KIND -> otherKindAsset;
                    default -> null;
                }))
                .build();
        StateTreeComponent component = body(helper, 2, library);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    component.addLinkedStateTreeOverrides(ROW_A, REF2);
                    component.addLinkedStateTreeOverrides(ROW_B, REF3);
                    component.addLinkedStateTreeOverrides(ROW_C, REF2);
                    helper.assertTrue(
                            linkedRows(helper, component)
                                    .equals(List.of(row(ROW_A, REF2), row(ROW_B, REF3), row(ROW_C, REF2))),
                            "a row each, in order: " + linkedRows(helper, component));
                    component.addLinkedStateTreeOverrides(ROW_B, REF2);
                    helper.assertTrue(
                            linkedRows(helper, component)
                                    .equals(List.of(row(ROW_A, REF2), row(ROW_B, REF2), row(ROW_C, REF2))),
                            "the tag's row replaced where it is: " + linkedRows(helper, component));
                    component.removeLinkedStateTreeOverrides(ROW_A);
                    helper.assertTrue(
                            linkedRows(helper, component).equals(List.of(row(ROW_C, REF2), row(ROW_B, REF2))),
                            "the last row moved into the place of the one taken off: " + linkedRows(helper, component));
                    component.addLinkedStateTreeOverrides(ROW_D, "");
                    List<String> kept = List.of(row(ROW_C, REF2), row(ROW_B, REF2), row(ROW_D, ""));
                    helper.assertTrue(
                            linkedRows(helper, component).equals(kept),
                            "a row with no tree, kept: " + linkedRows(helper, component));

                    component.addLinkedStateTreeOverrides(SWAP, "estest:no_such_tree");
                    helper.assertTrue(linkedRows(helper, component).equals(kept), "a tree not found: refused");
                    StateTree otherKindTree = library.get(ESAssetKinds.COMPILED_STATE_TREE, OTHER_KIND);
                    helper.assertTrue(otherKindTree != null, "the tree of another kind compiles");
                    component.addLinkedStateTreeOverrides(SWAP, StateTreeReference.of(otherKindTree));
                    helper.assertTrue(linkedRows(helper, component).equals(kept), "a tree of another kind: refused");
                    component.addLinkedStateTreeOverrides(SWAP, OTHER_KIND);
                    helper.assertTrue(
                            linkedRows(helper, component).equals(kept),
                            "and by its asset: refused: " + linkedRows(helper, component));
                    StateTree built = new StateTreeCompiler(new StateTreeCompilerLog()).compile(twoStates());
                    helper.assertTrue(built != null, "a tree built in code");
                    component.addLinkedStateTreeOverrides(SWAP, StateTreeReference.of(built));
                    helper.assertTrue(
                            linkedRows(helper, component).equals(kept),
                            "a tree that is no asset: refused: " + linkedRows(helper, component));

                    StateTreeReferenceOverrides wrong = new StateTreeReferenceOverrides();
                    wrong.addOverride(SWAP, StateTreeReference.of(library.get(ESAssetKinds.COMPILED_STATE_TREE, REF3)));
                    wrong.addOverride(ROW_A, StateTreeReference.of(otherKindTree));
                    component.setLinkedStateTreeOverrides(wrong);
                    helper.assertTrue(
                            linkedRows(helper, component).equals(kept),
                            "a table with a tree of another kind: refused whole: " + linkedRows(helper, component));
                    StateTreeReferenceOverrides table = new StateTreeReferenceOverrides();
                    table.addOverride(SWAP, StateTreeReference.of(library.get(ESAssetKinds.COMPILED_STATE_TREE, REF3)));
                    table.addOverride(BACK, StateTreeReference.of(library.get(ESAssetKinds.COMPILED_STATE_TREE, REF2)));
                    component.setLinkedStateTreeOverrides(table);
                    List<String> set = List.of(row(SWAP, REF3), row(BACK, REF2));
                    helper.assertTrue(
                            linkedRows(helper, component).equals(set),
                            "a table that fits: every row replaced: " + linkedRows(helper, component));
                    StateTreeComponent copy = new StateTreeComponent();
                    copy.deserialize(component.serialize());
                    helper.assertTrue(
                            linkedRows(helper, copy).equals(set), "saved in order: " + linkedRows(helper, copy));
                })
                .thenSucceed();
    }

    /**
     * The overrides reach the start as they reach a tick — the first state entered, a Linked Asset state, runs the
     * override's tree; and a row whose tree is there and does not compile is Unreal's tree not ready to run, which the
     * context refuses with every override: said, and the state runs its own tree (doc 52 §4.19.9).
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theStartTakesTheOverridesAndOneThatDoesNotCompileTakesThemAllAway(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData other = newTree();
        other.rootParameters.set("Value", 5);
        record(other, other.addSubTree("OtherRoot"), "Other");
        StateTreeEditorData third = newTree();
        third.rootParameters.set("Value", 3);
        record(third, third.addSubTree("ThirdRoot"), "Third");
        StateTreeEditorData data = newTree();
        StateTreeEditorState useAsset =
                data.addSubTree("Root").addChildState("UseAsset", StateTreeTypes.StateType.LINKED_ASSET);
        useAsset.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        useAsset.tag = SWAP;
        useAsset.linkedAsset = REF2;
        data.reparentStates();
        // saved again linking itself, it does not compile
        StateTreeEditorData linksItself = newTree();
        StateTreeEditorState self =
                linksItself.addSubTree("Root").addChildState("Self", StateTreeTypes.StateType.LINKED_ASSET);
        self.linkedAsset = BREAKS;

        CompoundTag main = StateTreeCodec.write(data);
        CompoundTag otherAsset = StateTreeCodec.write(other);
        CompoundTag thirdAsset = StateTreeCodec.write(third);
        CompoundTag[] breaks = {StateTreeCodec.write(other)};
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
                    case REF -> main;
                    case REF2 -> otherAsset;
                    case REF3 -> thirdAsset;
                    case BREAKS -> breaks[0];
                    default -> null;
                }))
                .build();
        StateTreeComponent component = body(helper, 2, library, c -> c.setStartLogicAutomatically(false), List::of);
        StateTreeLogWatch.expect(component.hostEntity(), "but the tree is not initialized properly");
        helper.startSequence()
                .thenExecute(() -> {
                    component.addLinkedStateTreeOverrides(SWAP, REF3);
                    component.startLogic();
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter Third 3")),
                            "the start ran the override's tree: " + heard(owner(component)));
                    component.stopLogic("the test");
                    component.addLinkedStateTreeOverrides(ROW_A, BREAKS);
                    breaks[0] = StateTreeCodec.write(linksItself);
                    helper.assertTrue(
                            library.get(ESAssetKinds.COMPILED_STATE_TREE, BREAKS) == null,
                            "saved again: it does not compile");
                    component.startLogic();
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter Third 3", "exit Third", "enter Other 5")),
                            "no override at all: the state ran its own tree: " + heard(owner(component)));
                })
                .thenSucceed();
    }

    /**
     * Unreal's {@code SyncParameters}: an override keeps to its parameter by the parameter's id — renamed in the asset, it is
     * still the override (and takes the new name); given another number type, its value is converted; removed from the
     * asset, the override goes. Each save over the asset restarts the tree, which takes the override as it starts.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 150)
    @PrefixGameTestTemplate(false)
    public static void anOverrideKeepsToItsParameterThroughARenameAndATypeAndGoesWithIt(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1")),
                        "started on the asset's 1: " + heard(owner(component))))
                .thenExecute(() -> {
                    helper.assertTrue(component.setParameterOverride("Value", 7), "overridden in the world");
                    StateTreeEditorData renamed = StateTreeCodec.read(asset[0]);
                    helper.assertTrue(
                            StateTreeEditorOps.renameParameter(
                                    renamed, renamed.rootParametersId, renamed.rootParameters, "Value", "Amount"),
                            "renamed in the asset");
                    asset[0] = StateTreeCodec.write(renamed);
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A 7")),
                        "the renamed parameter still overridden: " + heard(owner(component))))
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.parameterOverrides().size() == 1
                                    && component
                                            .parameterOverrides()
                                            .getFirst()
                                            .name()
                                            .equals("Amount"),
                            "the override took the new name: " + component.parameterOverrides());
                    StateTreeEditorData retyped = StateTreeCodec.read(asset[0]);
                    helper.assertTrue(
                            StateTreeEditorOps.retypeParameter(
                                    retyped.rootParameters, "Amount", StateTreePropertyType.of(float.class)),
                            "a float now");
                    asset[0] = StateTreeCodec.write(retyped);
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component))
                                .equals(List.of("enter A 1", "exit A", "enter A 7", "exit A", "enter A 7")),
                        "the int 7 as the float 7: " + heard(owner(component))))
                .thenExecute(() -> {
                    // laid out as the parameter now is: what the Inspector shows and the file saves is a float
                    StateTreePropertyBag.Entry override =
                            component.parameterOverrides().getFirst();
                    helper.assertTrue(
                            override.type().equals(StateTreePropertyType.of(float.class))
                                    && Float.valueOf(7f).equals(override.value()),
                            "the override a float now: " + override.type() + " " + override.value());
                    StateTreePropertyBag saved = new StateTreePropertyBag();
                    StateTreeCodec.readOverrides(
                            (CompoundTag) component.serializeAdditionalNBT(
                                    helper.getLevel().registryAccess()),
                            saved);
                    helper.assertTrue(
                            Float.valueOf(7f).equals(saved.get("Amount")), "and saved as one: " + saved.entries());
                })
                .thenExecute(() -> {
                    // Amount gone; the recorders' Input bound to another parameter instead, or the tree would
                    // not compile
                    StateTreeEditorData removed = StateTreeCodec.read(asset[0]);
                    removed.rootParameters.remove("Amount");
                    removed.rootParameters.add("Fallback", int.class);
                    removed.rootParameters.set("Fallback", 3);
                    List<PropertyBindingPath> targets = removed.bindings.stream()
                            .map(binding -> binding.targetPath())
                            .toList();
                    removed.bindings.clear();
                    for (PropertyBindingPath target : targets) {
                        removed.addPropertyBinding(
                                PropertyBindingPath.parse(removed.rootParametersId, "Fallback"), target);
                    }
                    asset[0] = StateTreeCodec.write(removed);
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component))
                                .equals(List.of(
                                        "enter A 1",
                                        "exit A",
                                        "enter A 7",
                                        "exit A",
                                        "enter A 7",
                                        "exit A",
                                        "enter A 3")),
                        "restarted on the asset's own value: " + heard(owner(component))))
                .thenExecute(() -> helper.assertTrue(
                        component.parameterOverrides().isEmpty(),
                        "the override went with its parameter: " + component.parameterOverrides()))
                .thenSucceed();
    }

    /**
     * An override is its parameter's, not its name's — Unreal's {@code SyncParameters} matches by id alone: the
     * parameter taken out of the asset and another made under the same name, the override goes, as it does from a
     * linked override row given another tree with a parameter of that name. Only one set in code before there was an
     * asset to ask is matched by name.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 150)
    @PrefixGameTestTemplate(false)
    public static void anOverrideIsNotTakenByAnotherParameterOfItsName(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1")),
                        "started on the asset's 1: " + heard(owner(component))))
                .thenExecute(() -> {
                    helper.assertTrue(component.setParameterOverride("Value", 7), "overridden in the world");
                    StateTreeEditorData remade = StateTreeCodec.read(asset[0]);
                    remade.rootParameters.remove("Value");
                    remade.rootParameters.add("Value", int.class);
                    remade.rootParameters.set("Value", 3);
                    List<PropertyBindingPath> targets = remade.bindings.stream()
                            .map(binding -> binding.targetPath())
                            .toList();
                    remade.bindings.clear();
                    for (PropertyBindingPath target : targets) {
                        remade.addPropertyBinding(PropertyBindingPath.parse(remade.rootParametersId, "Value"), target);
                    }
                    asset[0] = StateTreeCodec.write(remade);
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A 3")),
                        "⭐ the new Value's own 3, not the old one's 7: " + heard(owner(component))))
                .thenExecute(() -> helper.assertTrue(
                        component.parameterOverrides().isEmpty(),
                        "the override went with its parameter: " + component.parameterOverrides()))
                .thenSucceed();
    }

    /**
     * What a parameter may be set to: a list's elements each of its element's class; nothing only where the parameter can
     * hold nothing — an object, not a number.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anOverrideIsCheckedElementByElementAndNothingOnlyForAnObject(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = twoStates();
        data.rootParameters.add("Names", StateTreePropertyType.listOf(String.class));
        data.rootParameters.add("Target", StateTreePropertyType.of(Entity.class));
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    helper.assertFalse(component.setParameterOverride("Names", List.of(1, 2)), "numbers are no names");
                    helper.assertTrue(component.setParameterOverride("Names", List.of("a", "b")), "strings are");
                    helper.assertFalse(component.setParameterOverride("Value", null), "an int cannot be nothing");
                    helper.assertTrue(component.setParameterOverride("Target", null), "an entity can");
                    helper.assertTrue(
                            component.parameterOverrides().size() == 2,
                            "two overridden: " + component.parameterOverrides());
                })
                .thenSucceed();
    }

    /**
     * A script on the body drives the tree through its script face: Send State Tree Event takes A to B, and the tree's
     * stopping is heard by On State Tree Run Status Changed, with its status.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aScriptSendsEventsAndHearsTheRunStatus(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(go, "name", "go");
        NodeModel send =
                GraphAuthoring.addFunction(model, StateTreeComponent.class, "sendStateTreeEvent", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(send, "tag", GO.name());
        GraphAuthoring.setInputConstant(send, "origin", "the script");
        GraphAuthoring.wire(model, go, "next", send, "trigger");
        NodeModel changed = GraphAuthoring.addEvent(
                model, StateTreeComponent.ON_STATE_TREE_RUN_STATUS_CHANGED, new Vector2f(0, 300));
        NodeModel status = ESGameTestHelpers.setFrom(model, "status", changed, "runStatus", 300, 300);
        GraphAuthoring.wire(model, changed, "next", status, "trigger");
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                .build();
        ScriptComponent[] scripts = new ScriptComponent[1];
        StateTreeComponent component = body(helper, 2, assets, c -> {}, () -> {
            ScriptComponent scriptComponent = new ScriptComponent();
            scriptComponent.setScriptRef(SCRIPT_REF);
            return List.of(scriptComponent);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A")),
                        "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    scripts[0] = component.owner().getComponent(ScriptComponent.class);
                    helper.assertTrue(scripts[0].callCustomScriptEvent("go"), "the script has its go event");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "the script's event took it to B: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.stopLogic("test");
                    Object heard = scripts[0].runner().variable("status");
                    helper.assertTrue("STOPPED".equals(String.valueOf(heard)), "the script heard it stop: " + heard);
                })
                .thenSucceed();
    }

    /**
     * The asset says its owner is a zombie: a body of another class does not run it (Unreal's Context Actor Class), though
     * the asset compiled and was found; a tree not set to start by itself waits for Start Logic. An event sent to a tree
     * not running — stopped — is dropped, as Unreal's: started again, it stays where it starts.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theOwnerClassAndStartingByItself(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData zombieOnly = twoStates();
        ((StateTreeComponentSchema) zombieOnly.schema).ownerClass = Zombie.class.getName();
        CompoundTag zombieAsset = StateTreeCodec.write(zombieOnly);
        StateTreeComponent wrongBody = body(helper, 2, library(() -> zombieAsset));
        StateTreeLogWatch.expect(
                wrongBody.hostEntity(),
                "Could not find context actor of type Zombie",
                "Missing external data requirements");
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent waiting =
                body(helper, 5, library(() -> asset), c -> c.setStartLogicAutomatically(false), List::of);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(wrongBody.isRunning(), "a studio body is no zombie");
                    helper.assertTrue(
                            wrongBody.runningTree() != null, "though the zombie's asset compiled and was found");
                    helper.assertTrue(heard(owner(wrongBody)).isEmpty(), "nothing entered: " + heard(owner(wrongBody)));
                    helper.assertFalse(waiting.isRunning(), "not started by itself");
                    helper.assertFalse(waiting.isTickEnabled(), "and not ticking while it waits");
                    waiting.startLogic();
                    helper.assertTrue(
                            waiting.isRunning() && in(waiting, "Root", "A"),
                            "started when asked: " + waiting.getActiveStateNames());
                    waiting.stopLogic("test");
                    waiting.sendStateTreeEvent(GO);
                    waiting.startLogic();
                })
                .thenIdle(3)
                .thenExecute(() -> helper.assertTrue(
                        in(waiting, "Root", "A"),
                        "the event sent while it was stopped was dropped: " + waiting.getActiveStateNames()))
                .thenSucceed();
    }

    // ---- pausing, stopping and starting again ----

    /** A tree registered from Java ({@link StateTrees}) runs on a body as a file's does, with no file anywhere. */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 150)
    @PrefixGameTestTemplate(false)
    public static void aTreeRegisteredInJavaRunsAsAFilesDoes(GameTestHelper helper) {
        registerNodes();
        if (!StateTrees.has(JAVA_REF)) {
            StateTrees.register(JAVA_REF, delayed("A", 0.25f, "B"));
        }
        // a library with no files: what runs is what Java registered
        StateTreeComponent component =
                body(helper, 2, ESAssets.builder().build(), c -> c.setStateTree(JAVA_REF), List::of);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenWaitUntil(() ->
                        helper.assertTrue(in(component, "Root", "B"), "then B: " + component.getActiveStateNames()))
                .thenSucceed();
    }

    /**
     * Paused while a Delay waits — the tree ticked at its end — its tick goes off, and the Delay does not end while it is
     * paused though its second runs out; resumed, the tick is back and the state completes.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 150)
    @PrefixGameTestTemplate(false)
    public static void aPausedTreeIsNotTickedUntilResumed(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(delayed("A", 1.0f, "B"));
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        // when A was seen, paused and resumed — the Delay's twenty ticks are the ones it ran, unpaused (the user's
        // ruling, doc 52 §3.5.1 ①): not Unreal's tick bookkeeping (nearly forty more), not a Delay begun again
        // (twenty more)
        long[] at = new long[3];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> at[0] = helper.getLevel().getGameTime())
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.isTickEnabled() && component.tickInterval() > 1,
                            "ticked at the Delay's end: interval " + component.tickInterval());
                    component.pauseLogic("test");
                    at[1] = helper.getLevel().getGameTime();
                    helper.assertTrue(component.isPaused() && !component.isTickEnabled(), "paused: its tick off");
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(
                            in(component, "Root", "A"),
                            "its second is up, but not while paused: " + component.getActiveStateNames());
                    component.resumeLogic("test");
                    at[2] = helper.getLevel().getGameTime();
                    helper.assertTrue(!component.isPaused() && component.isTickEnabled(), "resumed: ticking again");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B"),
                        "the Delay ended after resuming: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    long ran = (at[1] - at[0]) + (helper.getLevel().getGameTime() - at[2]);
                    helper.assertTrue(ran >= 18 && ran <= 22, "a second of running, unpaused: " + ran + " ticks");
                })
                .thenSucceed();
    }

    /**
     * A task stopping its own tree from its tick: the stop waits for the tick's end, as Unreal's does inside a tick — the
     * state left once, Stopped told once — and the tree is off.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskStoppingItsTreeStopsItAsTheTickEnds(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = newTree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.addTask(new StopsItsTree());
        record(data, a, "A");
        CompoundTag asset = StateTreeCodec.write(data);
        ESComponents.register(RunStatuses.TYPE, RunStatuses::new);
        // started at its Begin Play and ticked in the same tick, the one the body was given it on (doc 90 §7.10), so
        // what it is told is heard from before it starts
        StateTreeComponent component = body(helper, 2, library(() -> asset), c -> {}, () -> List.of(new RunStatuses()));
        List<StateTreeRunStatus> statuses = component.owner().getComponent(RunStatuses.class).told;
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertFalse(component.isRunning(), "stopped by its task"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "stop", "exit A", "exit stopper")),
                            "asked to stop in its tick, then left: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.RUNNING, StateTreeRunStatus.STOPPED)),
                            "started, then Stopped told once: " + statuses);
                    helper.assertFalse(component.isTickEnabled(), "and not ticking");
                })
                .thenSucceed();
    }

    /**
     * Restart Logic on a running tree: Unreal's Start stops the run first — B left — and starts again in A; running before
     * and after, so no change of status is told.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void restartLogicLeavesTheStateAndStartsAgain(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "B"), "in B: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.restartLogic();
                    helper.assertTrue(
                            component.isRunning() && in(component, "Root", "A"),
                            "running in A again: " + component.getActiveStateNames());
                    helper.assertTrue(
                            heard(owner(component))
                                    .equals(List.of("enter A 1", "exit A", "enter B 1", "exit B", "enter A 1")),
                            "B left, A entered: " + heard(owner(component)));
                    helper.assertTrue(statuses.isEmpty(), "running all along: " + statuses);
                })
                .thenSucceed();
    }

    /**
     * Switched off, the component stops its tree — its state left, Stopped told — as Unreal's EndPlay does; switched on
     * again, it begins again.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void switchedOffItStopsAndSwitchedOnItBeginsAgain(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    component.setEnabled(false);
                    helper.assertFalse(component.isRunning(), "switched off: stopped");
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A")),
                            "A left: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.STOPPED)), "Stopped told: " + statuses);
                    component.setEnabled(true);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.isRunning() && in(component, "Root", "A"),
                        "begun again: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A 1")),
                            "A entered again: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.STOPPED, StateTreeRunStatus.RUNNING)),
                            "then Running told: " + statuses);
                })
                .thenSucceed();
    }

    /**
     * Paused, then switched off and on again: it begins again not paused — switching off ends the run it was paused in, as
     * Unreal's EndPlay does (after which nothing resumes) — and an event is taken.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aPausedTreeSwitchedOffAndOnBeginsUnpaused(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        StateTreeComponent component = body(helper, 2, library(() -> asset));
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.pauseLogic("test");
                    helper.assertTrue(component.isPaused(), "paused");
                    component.setEnabled(false);
                    component.setEnabled(true);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.isRunning() && in(component, "Root", "A"),
                        "begun again: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertFalse(component.isPaused(), "not paused any more");
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B"), "the event taken: " + component.getActiveStateNames()))
                .thenSucceed();
    }

    /**
     * Restarted after its body's controller was switched off, a tree that needs one is not started again: a start finds
     * what its nodes ask for again, and is not handed the controller an earlier run had, switched off as it is now — the
     * start's requirements fail and its tick goes off, as Unreal's. The earlier run was stopped by the controller going
     * off (Stop AI Logic On Unpossess).
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRestartFindsWhatItsNodesNeedAgain(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.addSubTree("Root").addTask(new NeedsController());
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent component =
                body(helper, 2, library(() -> asset), c -> {}, () -> List.of(new AIControllerComponent()));
        // its controller switched off: a restart cannot find it
        StateTreeLogWatch.expect(component.hostEntity(), "Could not find required component AIControllerComponent");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("controller true")),
                            "handed the controller: " + heard(owner(component)));
                    AIControllerComponent controller = component.owner().getComponent(AIControllerComponent.class);
                    controller.setEnabled(false);
                    helper.assertFalse(controller.isDestroyed(), "switched off, not destroyed");
                    helper.assertFalse(component.isRunning(), "the controller going off stopped the tree");
                    component.restartLogic();
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("controller true")),
                            "not started again with the old controller: " + heard(owner(component)));
                    helper.assertFalse(component.isTickEnabled(), "the start's requirements failed: its tick off");
                })
                .thenSucceed();
    }

    /**
     * A tree that finishes: Succeeded told, and — as Unreal's — still counted running, not ticked; Set State Tree refused
     * while it ran is taken once it has finished, and Start Logic starts the new tree.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aFinishedTreeStillRunsAndTakesANewTree(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData finishing = delayed("A", 0.25f, null);
        finishing
                .subTrees
                .get(0)
                .children
                .get(0)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        CompoundTag first = StateTreeCodec.write(finishing);
        StateTreeEditorData other = newTree();
        record(other, other.addSubTree("Root").addChildState("O"), "O");
        CompoundTag second = StateTreeCodec.write(other);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? first : REF2.equals(ref) ? second : null))
                .build();
        StateTreeComponent component = body(helper, 2, assets);
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    component.setStateTree(REF2);
                    helper.assertTrue(
                            REF.equals(component.getStateTree()), "refused while it runs: " + component.getStateTree());
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getStateTreeRunStatus() == StateTreeRunStatus.SUCCEEDED,
                        "finished: " + component.getStateTreeRunStatus()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.SUCCEEDED)), "Succeeded told: " + statuses);
                    helper.assertTrue(component.isRunning(), "still counted running, as Unreal's bIsRunning");
                    helper.assertFalse(component.isTickEnabled(), "but not ticked");
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A")),
                            "A left as it finished: " + heard(owner(component)));
                    component.setStateTree(REF2);
                    helper.assertTrue(
                            REF2.equals(component.getStateTree()), "taken once finished: " + component.getStateTree());
                    // woken, it is not started by it: the new asset runs from the next Start Logic
                    component.sendStateTreeEvent(NOTHING);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A"))
                                    && component.getStateTreeRunStatus() == StateTreeRunStatus.SUCCEEDED,
                            "not started by a wake: " + heard(owner(component)));
                    component.startLogic();
                    helper.assertTrue(
                            in(component, "Root", "O"), "the new tree started: " + component.getActiveStateNames());
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter O 1")),
                            "nothing more left of the finished one: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.SUCCEEDED, StateTreeRunStatus.RUNNING)),
                            "then Running told: " + statuses);
                })
                .thenSucceed();
    }

    // ---- the tree's asset saved over or gone ----

    /**
     * Saved over and then started by Start Logic before the tree next ticks: the old tree is stopped first — its state
     * left, Stopped told — as Unreal's Start stops a running instance, and the new one started.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void startLogicAfterASaveOverStopsTheOldTreeFirst(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    asset[0] = StateTreeCodec.write(savedAgain());
                    component.startLogic();
                    helper.assertTrue(
                            in(component, "Root", "A2"), "the new tree running: " + component.getActiveStateNames());
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A2 2")),
                            "the old one's state left first: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.STOPPED, StateTreeRunStatus.RUNNING)),
                            "stopped, then running: " + statuses);
                })
                .thenSucceed();
    }

    /**
     * Saved over while it runs, and somebody told of the stop starts the tree again at once: the new tree is entered once
     * — not entered, thrown away and entered again.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aListenerStartingTheTreeAsItIsSavedOverStartsTheNewOneOnce(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        boolean[] restarted = new boolean[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> {
                        statuses.add(changed.runStatus());
                        if (changed.runStatus() == StateTreeRunStatus.STOPPED && !restarted[0]) {
                            restarted[0] = true;
                            component.startLogic();
                        }
                    });
                    asset[0] = StateTreeCodec.write(savedAgain());
                    component.sendStateTreeEvent(NOTHING);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "A2"), "the new tree running: " + component.getActiveStateNames()))
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter A2 2")),
                            "the new one entered once: " + heard(owner(component)));
                    helper.assertTrue(
                            statuses.equals(List.of(StateTreeRunStatus.STOPPED, StateTreeRunStatus.RUNNING)),
                            "stopped, then running once: " + statuses);
                })
                .thenSucceed();
    }

    /**
     * Saved over while the old tree sleeps on a long Delay: the new tree starts from its start — its own Delay counts a
     * whole second from then, not the time the old tree slept — as Unreal's StartTree only schedules the next tick.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 150)
    @PrefixGameTestTemplate(false)
    public static void aTreeSavedOverStartsWithNoneOfTheOldTreesTime(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(delayed("A", 5.0f, null))};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        long[] saved = new long[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenIdle(30)
                .thenExecute(() -> {
                    asset[0] = StateTreeCodec.write(delayed("A2", 1.0f, "B2"));
                    saved[0] = helper.getLevel().getGameTime();
                    component.sendStateTreeEvent(NOTHING);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B2"), "the new tree's Delay ended: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    long waited = helper.getLevel().getGameTime() - saved[0];
                    helper.assertTrue(waited >= 19 && waited <= 24, "a second from the new tree's start: " + waited);
                    helper.assertTrue(
                            heard(owner(component))
                                    .equals(List.of("enter A 1", "exit A", "enter A2 1", "exit A2", "enter B2 1")),
                            "the old tree left, the new one run: " + heard(owner(component)));
                })
                .thenSucceed();
    }

    /**
     * Its asset gone while it runs — deleted, or caught being written — the tree keeps running as it was, as Unreal's
     * keeps the tree it holds: an event still takes it on, and nothing is stopped.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anAssetGoneLeavesTheTreeRunning(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(in(component, "Root", "A"), "in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    asset[0] = null;
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B"), "the event taken: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    helper.assertTrue(component.isRunning(), "still running");
                    helper.assertTrue(statuses.isEmpty(), "nothing stopped: " + statuses);
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("enter A 1", "exit A", "enter B 1")),
                            "A left, B entered: " + heard(owner(component)));
                    // Start Logic with the asset still gone: the tree it holds started again, not let go running
                    component.startLogic();
                    helper.assertTrue(
                            component.isRunning() && in(component, "Root", "A"),
                            "started again from what it holds: " + component.getActiveStateNames());
                    helper.assertTrue(
                            heard(owner(component))
                                    .equals(List.of("enter A 1", "exit A", "enter B 1", "exit B", "enter A 1")),
                            "B left, A entered: " + heard(owner(component)));
                    component.stopLogic("the test");
                    helper.assertTrue(
                            !component.isRunning()
                                    && heard(owner(component)).getLast().equals("exit A"),
                            "and it stops as any: " + heard(owner(component)));
                })
                .thenSucceed();
    }

    /**
     * Saved over while asleep, woken by an event its transition waits for: the new tree started, and handed the event —
     * taken there as it would have been by the old one — not dropped with the old tree's queue.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSaveOverHandsTheNewTreeTheEventThatWokeIt(GameTestHelper helper) {
        registerNodes();
        CompoundTag[] asset = {StateTreeCodec.write(twoStates())};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "A") && !component.isTickEnabled(),
                        "asleep in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    asset[0] = StateTreeCodec.write(savedAgain());
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B"), "the new tree took the event: " + component.getActiveStateNames()))
                .thenExecute(() -> helper.assertTrue(
                        heard(owner(component))
                                .equals(List.of("enter A 1", "exit A", "enter A2 2", "exit A2", "enter B 2")),
                        "A left, A2 entered and left for B: " + heard(owner(component))))
                .thenSucceed();
    }

    /**
     * Two parameters that swap names in the asset: each override keeps to its own parameter, by its id; setting one of them
     * afterwards leaves the other's be — none is lost to a name the other had.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void overridesOfTwoParametersThatSwapNamesKeepToTheirOwn(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        for (String parameter : List.of("Left", "Right")) {
            data.rootParameters.add(parameter, int.class);
            Recorder recorder = new Recorder();
            recorder.name = parameter;
            StateTreeEditorNode<Recorder> node = root.addTask(recorder);
            data.addPropertyBinding(
                    PropertyBindingPath.parse(data.rootParametersId, parameter),
                    PropertyBindingPath.parse(node.id, "value"));
        }
        CompoundTag[] asset = {StateTreeCodec.write(data)};
        StateTreeComponent component = body(helper, 2, library(() -> asset[0]));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).equals(List.of("enter Left 0", "enter Right 0")),
                        "started on the asset's values: " + heard(owner(component))))
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.setParameterOverride("Left", 5) && component.setParameterOverride("Right", 7),
                            "both overridden");
                    StateTreeEditorData swapped = StateTreeCodec.read(asset[0]);
                    for (String[] rename : List.of(
                            new String[] {"Left", "Swap"}, new String[] {"Right", "Left"}, new String[] {"Swap", "Right"
                            })) {
                        StateTreeEditorOps.renameParameter(
                                swapped, swapped.rootParametersId, swapped.rootParameters, rename[0], rename[1]);
                    }
                    asset[0] = StateTreeCodec.write(swapped);
                })
                .thenExecute(() -> component.sendStateTreeEvent(NOTHING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(owner(component)).size() == 6,
                        "restarted on the swapped " + "asset: " + heard(owner(component))))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).subList(4, 6).equals(List.of("enter Left 5", "enter Right 7")),
                            "each override still its own parameter's: " + heard(owner(component)));
                    // the asset's Left now is the parameter the Right recorder is bound to
                    helper.assertTrue(component.setParameterOverride("Left", 9), "Left set again");
                    component.restartLogic();
                    helper.assertTrue(
                            heard(owner(component)).subList(8, 10).equals(List.of("enter Left 5", "enter Right 9")),
                            "the other's override left be: " + heard(owner(component)));
                })
                .thenSucceed();
    }

    /** Throws as its state is entered while {@link #THROWS} says so. */
    public static class Thrower extends StateTreeTaskBase {
        public Thrower() {
            shouldCallTick = false;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (THROWS.get()) {
                throw new IllegalStateException("thrown as entered");
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    private static final AtomicBoolean THROWS = new AtomicBoolean();

    /**
     * A task throwing as Start Logic enters it: the exception goes on out, and the tree is not left half started — counted
     * running, so a Stop leaves what was entered, and it starts again as any.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskThrowingAsTheTreeStartsLeavesItStoppableAndStartable(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = newTree();
        StateTreeEditorState root = data.addSubTree("Root");
        record(data, root, "Before");
        root.addTask(new Thrower());
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent component =
                body(helper, 2, library(() -> asset), c -> c.setStartLogicAutomatically(false), List::of);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertFalse(component.isRunning(), "not started by itself");
                    THROWS.set(true);
                    try {
                        component.startLogic();
                        helper.fail("the task's exception goes on out");
                    } catch (IllegalStateException expected) {
                        // as thrown
                    } finally {
                        THROWS.set(false);
                    }
                    helper.assertTrue(
                            component.isRunning() && heard(owner(component)).equals(List.of("enter Before 1")),
                            "counted running, the task before it entered: " + heard(owner(component)));
                    component.stopLogic("the test");
                    helper.assertTrue(
                            !component.isRunning()
                                    && heard(owner(component)).equals(List.of("enter Before 1", "exit Before")),
                            "stopped: what was entered left — " + heard(owner(component)));
                    component.startLogic();
                    helper.assertTrue(
                            component.isRunning() && in(component, "Root"),
                            "and started again: " + component.getActiveStateNames());
                })
                .thenSucceed();
    }

    // ---- what a tree is handed, and how often it ticks ----

    /**
     * A node asking for four things — a component, the body as a living body, the tree's own component, the level — is
     * handed each of its own body; a component it was handed and that has since been destroyed is not handed again:
     * the tree's tick fails, and the task is not ticked with it.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void eachNodeIsHandedItsOwnBodysThingsAndNoDestroyedOne(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData data = newTree();
        data.addSubTree("Root").addTask(new NeedsMany());
        CompoundTag asset = StateTreeCodec.write(data);
        StateTreeComponent component = body(helper, 2, library(() -> asset), c -> {}, () -> {
            // its brain left running as the controller goes (Stop AI Logic On Unpossess off): the tree ticks on
            // without it
            AIControllerComponent controller = new AIControllerComponent();
            controller.setStopAILogicOnUnpossess(false);
            return List.of(controller);
        });
        // its controller destroyed under it: the tick cannot collect what the node needs
        StateTreeLogWatch.expect(component.hostEntity(), "Could not find required component AIControllerComponent");
        List<StateTreeRunStatus> statuses = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("many true true true true")),
                            "each its own body's: " + heard(owner(component)));
                    component.onStateTreeRunStatusChanged().add(changed -> statuses.add(changed.runStatus()));
                    AIControllerComponent controller = component.owner().getComponent(AIControllerComponent.class);
                    component.owner().removeComponent(controller);
                    helper.assertTrue(controller.isDestroyed(), "the controller destroyed");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(owner(component)).equals(List.of("many true true true true")),
                            "never handed the destroyed controller: " + heard(owner(component)));
                    helper.assertTrue(statuses.contains(StateTreeRunStatus.FAILED), "the tick failed: " + statuses);
                    component.stopLogic("test");
                })
                .thenSucceed();
    }

    /**
     * How often a tree with nothing to tick is ticked: a schema that denies scheduled ticks, every tick — never asleep;
     * one that allows them, asleep; a state of its own tick rate, half a second, every ten ticks.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theTickPolicyAndAStatesTickRate(GameTestHelper helper) {
        registerNodes();
        StateTreeEditorData denied = twoStates();
        ((StateTreeComponentSchema) denied.schema).scheduledTickPolicy =
                StateTreeComponentSchema.ScheduledTickPolicy.DENIED;
        CompoundTag deniedAsset = StateTreeCodec.write(denied);
        StateTreeEditorData allowed = twoStates();
        ((StateTreeComponentSchema) allowed.schema).scheduledTickPolicy =
                StateTreeComponentSchema.ScheduledTickPolicy.ALLOWED;
        CompoundTag allowedAsset = StateTreeCodec.write(allowed);
        StateTreeEditorData rated = twoStates();
        StateTreeEditorState a = rated.subTrees.get(0).children.get(0);
        a.hasCustomTickRate = true;
        a.customTickRate = 0.5f;
        CompoundTag ratedAsset = StateTreeCodec.write(rated);
        StateTreeComponent everyTick = body(helper, 2, library(() -> deniedAsset));
        StateTreeComponent asleep = body(helper, 5, library(() -> allowedAsset));
        StateTreeComponent halfSecond = body(helper, 8, library(() -> ratedAsset));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        everyTick.isRunning() && asleep.isRunning() && halfSecond.isRunning(), "all running"))
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(
                            everyTick.isTickEnabled() && everyTick.tickInterval() == 1,
                            "denied: every tick, interval " + everyTick.tickInterval());
                    helper.assertFalse(asleep.isTickEnabled(), "allowed: asleep");
                    helper.assertTrue(
                            halfSecond.isTickEnabled() && halfSecond.tickInterval() == 10,
                            "half a second: interval " + halfSecond.tickInterval());
                })
                .thenSucceed();
    }

    // ---- begun where it is spawned ----

    /**
     * A body spawned with the tree on it — Spawn Prefab's way, Unreal's actor spawned — begins the tree at once, before
     * any tick, and it runs on: an event takes it to B.
     */
    @GameTest(template = "empty", batch = "state_tree_component", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSpawnedBodyBeginsItsTreeAtOnce(GameTestHelper helper) {
        registerNodes();
        CompoundTag asset = StateTreeCodec.write(twoStates());
        ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "state_tree_body");
        ESObject template = new ESObject("Thinker");
        StateTreeComponent onTemplate = new StateTreeComponent();
        onTemplate.setStateTree(REF);
        template.addComponent(onTemplate);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.PREFAB, ref -> prefab.toString().equals(ref) ? template : null))
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .build();
        ESAssets previous = ESAssets.server();
        StudioEntity body;
        try {
            ESAssets.installServer(library);
            body = StudioEntities.spawn(
                    helper.getLevel(),
                    prefab,
                    helper.absoluteVec(new Vec3(2.5, 2, 2.5)),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.assertTrue(body != null, "spawned");
        StateTreeLogWatch.watch(helper, body);
        StateTreeComponent component =
                ESEntityRuntime.instance(body, ESMount.BODY).root().getComponent(StateTreeComponent.class);
        helper.assertTrue(
                component != null && component.isRunning() && in(component, "Root", "A"),
                "begun as it was spawned: " + (component == null ? null : component.getActiveStateNames()));
        helper.assertTrue(heard(body).equals(List.of("enter A 1")), "A entered: " + heard(body));
        helper.startSequence()
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        in(component, "Root", "B"), "and it runs on: " + component.getActiveStateNames()))
                .thenSucceed();
    }
}
