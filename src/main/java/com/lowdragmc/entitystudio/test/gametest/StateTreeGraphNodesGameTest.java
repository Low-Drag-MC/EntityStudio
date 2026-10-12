package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphCondition;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphConsideration;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphEvaluator;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphSignature;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * <b>State tree nodes written as graphs, run on a body</b> (doc 52 §4.1–§4.3; Unreal's Blueprint StateTree nodes,
 * {@code 52-research/ue-blueprint-nodes.md}): a task's graph handing its variables on, finishing its state there and then
 * or after a wait, keeping its variables through a re-selection that keeps the state and starting afresh in one that does
 * not; its other entries, its waits let go as it leaves, a flow that throws; a condition's and a consideration's answers,
 * a condition keeping nothing between tests; an evaluator ticking with its tree; events and transition requests sent from
 * a graph; a Context variable handed the owner; a graph of the wrong kind refused; what a node of a graph is called; and
 * the tree's object and component parameters a body's component points at.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StateTreeGraphNodesGameTest {

    private static final String REF = "estest:graph_tree";
    private static final Map<Object, List<String>> HEARD = Collections.synchronizedMap(new WeakHashMap<>());

    static {
        StateTreeNodeTypes.register("estest:graph_probe", FloatProbe.class, FloatProbe::new);
        StateTreeNodeTypes.register("estest:graph_owner_probe", OwnerProbe.class, OwnerProbe::new);
        StateTreeNodeTypes.register("estest:graph_component_probe", ComponentProbe.class, ComponentProbe::new);
        StateTreeNodeTypes.register("estest:graph_change_probe", ChangeProbe.class, ChangeProbe::new);
        StateTreeNodeTypes.register("estest:graph_status_probe", StatusProbe.class, StatusProbe::new);
        StateTreeNodeTypes.register("estest:graph_prefab_probe", PrefabProbe.class, PrefabProbe::new);
        StateTreeNodeTypes.register("estest:graph_bag_probe", BagProbe.class, BagProbe::new);
    }

    private StateTreeGraphNodesGameTest() {
    }

    private static void heard(StateTreeExecutionContext context, String what) {
        HEARD.computeIfAbsent(context.getOwner(), owner -> Collections.synchronizedList(new ArrayList<>())).add(what);
    }

    private static List<String> heard(Object owner) {
        return List.copyOf(HEARD.getOrDefault(owner, List.of()));
    }

    /** Says its label and what its value was bound to as its state is entered. */
    public static class FloatProbe extends StateTreeTaskBase {
        public static class Data {
            @Persisted
            @StateTreeProperty(value = StateTreeProperty.Usage.INPUT, optional = true)
            public float value;
        }

        @Persisted
        public String label = "";

        public FloatProbe() {
            shouldCallTick = false;
        }

        FloatProbe(String label) {
            this();
            this.label = label;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, label + " " + Math.round(context.getInstanceData(this, Data.class).value));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says whether what it was handed is its tree's owner. */
    public static class OwnerProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public Entity who;
        }

        public OwnerProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "owner " + (context.getInstanceData(this, Data.class).who == context.getOwner()));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says whether what it was handed is its body's state tree component. */
    public static class ComponentProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateTreeComponent component;
        }

        public ComponentProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            StateTreeComponent handed = context.getInstanceData(this, Data.class).component;
            heard(context, "component " + (handed != null && handed.hostEntity() == context.getOwner()));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what state change it was handed as its state is entered. */
    public static class ChangeProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateChangeType change = StateChangeType.NONE;
        }

        public ChangeProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "change " + context.getInstanceData(this, Data.class).change);
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what run status it was handed as its state is entered. */
    public static class StatusProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateTreeRunStatus status = StateTreeRunStatus.UNSET;
        }

        public StatusProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "status " + context.getInstanceData(this, Data.class).status);
            return StateTreeRunStatus.RUNNING;
        }
    }

    /**
     * Says what its one property — a perception stimuli source, its data a bag, as a graph node's is — was handed: a bag
     * keeps whatever it is handed, where a field of the class refuses another.
     */
    public static class BagProbe extends StateTreeTaskBase {
        static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
        private final StateTreePropertyBag layout = new StateTreePropertyBag().add(SOURCE, "Source",
                StateTreePropertyType.of(PerceptionStimuliSourceComponent.class), StateTreeProperty.Usage.INPUT);

        public BagProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return StateTreePropertyBag.class;
        }

        @Override
        public StateTreePropertyBag getInstanceDataBag() {
            return layout;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "source " + context.getInstanceData(this, StateTreePropertyBag.class).entry(SOURCE).value());
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says which object and components of its body it was handed. */
    public static class PrefabProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public ESObject thing;
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateTreeComponent part;
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public PerceptionStimuliSourceComponent wrong;
        }

        public PrefabProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            Data data = context.getInstanceData(this, Data.class);
            heard(context, "thing " + (data.thing == null ? null : data.thing.name()) + ", part "
                    + (data.part == null || data.part.owner() == null ? null : data.part.owner().name()) + ", wrong "
                    + data.wrong);
            return StateTreeRunStatus.RUNNING;
        }
    }

    // =====================================================================================================================
    // graphs and trees
    // =====================================================================================================================

    /** A node graph of {@code kind} as its asset holds it: what {@code build} draws on it. */
    private static CompoundTag nodeGraph(StateTreeNodeTypes.Kind kind, Consumer<CustomGraphModelImpl> build) {
        return nodeGraph(kind, build, settings -> {
        });
    }

    /** The same, its settings as {@code set} leaves them. */
    private static CompoundTag nodeGraph(StateTreeNodeTypes.Kind kind, Consumer<CustomGraphModelImpl> build,
                                         Consumer<StateTreeNodeGraphSettings> set) {
        EsStateTreeNodeGraph graph = EsStateTreeNodeGraph.factory(kind).get();
        build.accept(graph.graphModel);
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        settings.base = kind;
        set.accept(settings);
        return StateTreeNodeGraphCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    private static VariableDeclarationModelBase variable(CustomGraphModelImpl model, String name, Class<?> type,
                                                         Object value, StateTreeProperty.Usage usage) {
        var declaration = (VariableDeclarationModelBase) model.createVariable(name, type, value, VariableKind.LOCAL);
        if (!EsStateTreeVariableDeclarationModel.setUsage(declaration, usage)) {
            throw new IllegalStateException("a state tree node graph's variable cannot say what it is to the tree");
        }
        return declaration;
    }

    /** {@code variable} set to what {@code from}'s {@code port} gives, after {@code after}'s {@code afterPort}. */
    private static NodeModel set(CustomGraphModelImpl model, NodeModel after, String afterPort, String variable,
                                 NodeModel from, String fromPort, float x) {
        NodeModel set = setNode(model, after, afterPort, variable, x);
        GraphAuthoring.wire(model, from, fromPort, set, "value");
        return set;
    }

    /** {@code variable} set to {@code source}'s value, after {@code after}'s {@code afterPort}. */
    private static NodeModel set(CustomGraphModelImpl model, NodeModel after, String afterPort, String variable,
                                 VariableDeclarationModelBase source, float x) {
        NodeModel set = setNode(model, after, afterPort, variable, x);
        readInto(model, source, set, "value", x);
        return set;
    }

    private static NodeModel setNode(CustomGraphModelImpl model, NodeModel after, String afterPort, String variable,
                                     float x) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, 0));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.wire(model, after, afterPort, set, "trigger");
        return set;
    }

    /** {@code variable}'s value into {@code to}'s {@code port}. */
    private static void readInto(CustomGraphModelImpl model, VariableDeclarationModelBase variable, NodeModel to,
                                 String port, float x) {
        var read = model.createVariableNode(variable, new Vector2f(x, 200), null, null);
        model.createWire(GraphAuthoring.port(to, port, true), read.getOutputPort());
    }

    /** Finish Task after {@code after}'s {@code port}. */
    private static void finish(CustomGraphModelImpl model, NodeModel after, String port, boolean succeeded, float x) {
        NodeModel finish = GraphAuthoring.addFunction(model, StateTreeGraphNodeRun.TaskRun.class, "finishTask",
                new Vector2f(x, 0));
        GraphAuthoring.setInputConstant(finish, "succeeded", succeeded);
        GraphAuthoring.wire(model, after, port, finish, "trigger");
    }

    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        return data;
    }

    /** A graph node's data as its graph says, so a test can fill it in before any library is there to ask. */
    private static <T extends StateTreeNodeBase> StateTreeEditorNode<T> withData(StateTreeEditorNode<T> node,
                                                                               CompoundTag graph) {
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(graph);
        if (signature == null) {
            throw new IllegalStateException("the test's graph cannot be read");
        }
        node.setInstanceData(signature.layout().copy());
        return node;
    }

    private static StateTreeGraphTask task(String ref) {
        StateTreeGraphTask task = new StateTreeGraphTask();
        task.graph = AssetRef.of(ref);
        return task;
    }

    /** A body running {@code data}, the graphs named by {@code graphs} (ref, payload, ref, payload…) in its library. */
    private static StateTreeComponent body(GameTestHelper helper, int x, StateTreeEditorData data, Object... graphs) {
        Map<String, CompoundTag> byRef = new java.util.concurrent.ConcurrentHashMap<>();
        for (int i = 0; i + 1 < graphs.length; i += 2) {
            byRef.put((String) graphs[i], (CompoundTag) graphs[i + 1]);
        }
        return body(helper, x, data, byRef);
    }

    /** The same, its graphs read from {@code byRef} as it is when asked — a test may save one over. */
    private static StateTreeComponent body(GameTestHelper helper, int x, StateTreeEditorData data,
                                           Map<String, CompoundTag> byRef) {
        CompoundTag asset = StateTreeCodec.write(data);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .source(AssetSource.of(ESAssetKinds.STATE_TREE_NODE, byRef::get)).build();
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            root.addComponent(component);
            return root;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        helper.assertTrue(component != null, "the component is on it");
        StateTreeLogWatch.watch(helper, entity);
        return component;
    }

    // =====================================================================================================================
    // a task's
    // =====================================================================================================================

    /** Out = In: the tree's 21 into the task's Input, its Output on into a probe in the child state. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskGraphHandsItsVariablesOn(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase in = variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
            variable(model, "Out", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Out", in, 300);
        });
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", float.class).set("Value", 21f);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> copy = withData(a.addTask(task("estest:copy")), graph);
        StateTreeEditorNode<FloatProbe> probe = a.addChildState("A1").addTask(new FloatProbe("seen"));
        data.addPropertyBinding(data.rootParametersId, "Value", copy.id, "In");
        data.addPropertyBinding(copy.id, "Out", probe.id, "value");
        StateTreeComponent component = body(helper, 2, data, "estest:copy", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("seen 21")),
                "the probe saw what the graph wrote: " + heard(component.hostEntity())));
    }

    /**
     * A graph saved over while its tree runs: the tree keeps the one it was compiled with — entered anew, still the old —
     * until everything is built again ({@code /es reload}), when it starts over with the new one (doc 52 §4.1.1, ruling 2).
     * A batch of its own: a reload starts every running tree over.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_reload", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphSavedOverRunsOnlyAfterAReload(GameTestHelper helper) {
        CompoundTag copying = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase in = variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
            variable(model, "Out", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Out", in, 300);
        });
        CompoundTag five = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
            variable(model, "Out", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            GraphAuthoring.setInputConstant(add, PortIds.in(1), 2f);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 3f);
            set(model, enter, "next", "Out", add, "out", 400);
        });
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", float.class).set("Value", 21f);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> task = withData(a.addTask(task("estest:saved")), copying);
        StateTreeEditorNode<FloatProbe> probe = a.addChildState("A1").addTask(new FloatProbe("seen"));
        data.addPropertyBinding(data.rootParametersId, "Value", task.id, "In");
        data.addPropertyBinding(task.id, "Out", probe.id, "value");
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.again"), TransitionType.GOTO_STATE, a)
                .reactivateTargetState = ReactivateRule.FORCE_CHANGED;
        Map<String, CompoundTag> library = new java.util.concurrent.ConcurrentHashMap<>(Map.of("estest:saved", copying));
        StateTreeComponent component = body(helper, 2, data, library);
        // the body, not the component: a reload builds the body's prefab again, its components new
        Entity body = component.hostEntity();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(body).equals(List.of("seen 21")),
                        "the graph as compiled: " + heard(body)))
                .thenExecute(() -> {
                    library.put("estest:saved", five);
                    component.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(body).size() == 2, "entered anew: " + heard(body)))
                .thenExecute(() -> {
                    helper.assertTrue(heard(body).get(1).equals("seen 21"),
                            "still the graph it was compiled with: " + heard(body));
                    // what /es reload does on this side
                    ESAssets.reloaded();
                    ESLevelRuntime.reloadPrefabs(helper.getLevel());
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(body).contains("seen 5"),
                        "after the reload, the new one: " + heard(body)))
                .thenSucceed();
    }

    /**
     * Finish Task inside Enter State is Enter State's answer: the state completes and its transition goes to B; one after
     * a Delay goes through the weak context and completes it a quarter second later (Unreal's two roads,
     * {@code StateTreeTaskBlueprintBase.cpp:107-115}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void finishTaskThereAndThenOrAfterAWaitCompletesTheState(GameTestHelper helper) {
        CompoundTag now = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            finish(model, enter, "next", true, 200);
        });
        CompoundTag later = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(wait, "duration", 0.25f);
            GraphAuthoring.wire(model, enter, "next", wait, "trigger");
            finish(model, wait, "completed", true, 400);
        });
        StateTreeComponent quick = body(helper, 2, finishesInto("estest:now", now), "estest:now", now);
        StateTreeComponent slow = body(helper, 6, finishesInto("estest:later", later), "estest:later", later);
        int[] tick = {0};
        int[] slowAt = {-1};
        helper.onEachTick(() -> {
            tick[0]++;
            if (slowAt[0] < 0 && heard(slow.hostEntity()).contains("B 0")) {
                slowAt[0] = tick[0];
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(heard(quick.hostEntity()).contains("B 0"), "the quick one went on to B");
            helper.assertTrue(slowAt[0] > 0, "the slow one went on to B too");
            helper.assertTrue(slowAt[0] >= 5, "after its wait, not at once: tick " + slowAt[0]);
        });
    }

    /** Root ▸ A ⟨the graph task⟩ → B ⟨a probe⟩ on A's completion. */
    private static StateTreeEditorData finishesInto(String ref, CompoundTag graph) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task(ref)), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        return data;
    }

    /**
     * Count = Count + 1 in Enter State, the state taken again by its own event: kept, the same run counts on to 2 (Unreal's
     * object kept through a Sustained re-selection); made anew, it counts 1 again (a fresh copy of the asset's object).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReselectionThatKeepsTheStateKeepsTheGraphsVariables(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase count = variable(model, "Count", float.class, 0f,
                    StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            readInto(model, count, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, enter, "next", "Count", add, "out", 400);
        });
        StateTreeComponent kept = body(helper, 2, counting(graph, ReactivateRule.DEFAULT), "estest:count", graph);
        StateTreeComponent anew = body(helper, 6, counting(graph, ReactivateRule.FORCE_CHANGED), "estest:count", graph);
        GameplayTag again = GameplayTag.of("estest.graph.again");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 1
                        && heard(anew.hostEntity()).size() == 1, "both entered once"))
                .thenExecute(() -> {
                    kept.sendStateTreeEvent(again);
                    anew.sendStateTreeEvent(again);
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 2
                        && heard(anew.hostEntity()).size() == 2, "both entered again"))
                .thenExecute(() -> {
                    helper.assertTrue(heard(kept.hostEntity()).equals(List.of("count 1", "count 2")),
                            "kept: " + heard(kept.hostEntity()));
                    helper.assertTrue(heard(anew.hostEntity()).equals(List.of("count 1", "count 1")),
                            "made anew: " + heard(anew.hostEntity()));
                })
                .thenSucceed();
    }

    /** Root ▸ A ⟨the counting task; on the event, A again by {@code rule}⟩ ▸ A1 ⟨a probe of its Count⟩. */
    private static StateTreeEditorData counting(CompoundTag graph, ReactivateRule rule) {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> counter = withData(a.addTask(task("estest:count")), graph);
        StateTreeEditorNode<FloatProbe> probe = a.addChildState("A1").addTask(new FloatProbe("count"));
        data.addPropertyBinding(counter.id, "Count", probe.id, "value");
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.again"), TransitionType.GOTO_STATE, a)
                .reactivateTargetState = rule;
        return data;
    }

    /** Send Event from Enter State: the tree's transition on that event takes it to B. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEventSentFromATaskGraphReachesItsTree(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel send = GraphAuthoring.addFunction(model, StateTreeGraphNodeRun.class, "stateTreeSendEvent",
                    new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(send, "tag", "estest.graph.sent");
            GraphAuthoring.wire(model, enter, "next", send, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:sender")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.sent"), TransitionType.GOTO_STATE, b);
        StateTreeComponent component = body(helper, 2, data, "estest:sender", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).contains("B 0"),
                "the event took it to B: " + component.getActiveStateNames()));
    }

    /** A Context variable of the owner's class is handed the owner by itself, as Unreal's Context property is. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aContextVariableIsHandedTheOwner(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase owner = variable(model, "Owner", Entity.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            variable(model, "Who", Entity.class, null, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Who", owner, 300);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> whose = withData(a.addTask(task("estest:owner")), graph);
        StateTreeEditorNode<OwnerProbe> probe = a.addChildState("A1").addTask(new OwnerProbe());
        data.addPropertyBinding(whose.id, "Who", probe.id, "who");
        StateTreeComponent component = body(helper, 2, data, "estest:owner", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("owner true")),
                "what the graph was handed: " + heard(component.hostEntity())));
    }

    /**
     * ⚠️ Not Unreal's (doc 52 §4.1.1, ruling 1): a Context variable of a component's class is found on the owner, as a Java
     * node's external data is — here the body's state tree component.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aComponentContextVariableIsFoundOnTheOwner(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase tree = variable(model, "Tree", StateTreeComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            variable(model, "Found", StateTreeComponent.class, null, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Found", tree, 300);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> finder = withData(a.addTask(task("estest:finder")), graph);
        StateTreeEditorNode<ComponentProbe> probe = a.addChildState("A1").addTask(new ComponentProbe());
        data.addPropertyBinding(finder.id, "Found", probe.id, "component");
        StateTreeComponent component = body(helper, 2, data, "estest:finder", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("component true")),
                "what the graph found: " + heard(component.hostEntity())));
    }

    /** A condition's graph in a task's place: the tree does not compile, and says why. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aGraphOfAnotherKindIsRefused(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f()));
        StateTreeEditorData data = tree();
        withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:wrong")), graph);
        StateTreeComponent component = body(helper, 2, data, "estest:wrong", graph);
        StateTreeLogWatch.expect(component.hostEntity(), "The State Tree schema is not ready to run");
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(component.getStateTreeRunStatus() != StateTreeRunStatus.RUNNING,
                    "a tree that did not compile does not run");
            helper.succeed();
        });
    }

    // =====================================================================================================================
    // the questions, and an evaluator
    // =====================================================================================================================

    /** Test Condition answered Value > 10: 21 enters A; 5 does not, and B is selected after it. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aConditionGraphAnswersAnEnterCondition(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase value = variable(model, "Value", float.class, 0f, StateTreeProperty.Usage.INPUT);
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel greater = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(200, 200));
            readInto(model, value, greater, "a", 0);
            GraphAuthoring.setInputConstant(greater, "b", 10f);
            NodeModel answer = GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 0));
            GraphAuthoring.wire(model, greater, "out", answer, "returnValue");
            GraphAuthoring.wire(model, test, "next", answer, "trigger");
        });
        StateTreeComponent big = body(helper, 2, guarded(graph, 21f), "estest:is_big", graph);
        StateTreeComponent small = body(helper, 6, guarded(graph, 5f), "estest:is_big", graph);
        helper.succeedWhen(() -> {
            helper.assertTrue(heard(big.hostEntity()).equals(List.of("A 0")), "21 > 10: " + heard(big.hostEntity()));
            helper.assertTrue(heard(small.hostEntity()).equals(List.of("B 0")), "5 is not: " + heard(small.hostEntity()));
        });
    }

    /** Root ▸ A ⟨if the condition graph says the tree's Value is big⟩, B. */
    private static StateTreeEditorData guarded(CompoundTag graph, float value) {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", float.class).set("Value", value);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of("estest:is_big");
        StateTreeEditorNode<StateTreeGraphCondition> guard = withData(a.addEnterCondition(condition), graph);
        a.addTask(new FloatProbe("A"));
        root.addChildState("B").addTask(new FloatProbe("B"));
        data.addPropertyBinding(data.rootParametersId, "Value", guard.id, "Value");
        return data;
    }

    /** Get Score answered with each state's In: the one scoring higher is selected. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aConsiderationGraphScoresAUtilitySelection(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.CONSIDERATION, model -> {
            VariableDeclarationModelBase in = variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
            NodeModel score = GraphAuthoring.addNode(model, EsStateTreeNodes.GetScore.class, new Vector2f());
            NodeModel answer = GraphAuthoring.addNode(model, EsStateTreeNodes.ScoreReturn.class, new Vector2f(300, 0));
            readInto(model, in, answer, "returnValue", 100);
            GraphAuthoring.wire(model, score, "next", answer, "trigger");
        });
        StateTreeEditorData data = tree();
        data.rootParameters.add("Low", float.class).set("Low", 0.3f);
        data.rootParameters.add("High", float.class).set("High", 0.7f);
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        for (String name : List.of("Low", "High")) {
            StateTreeEditorState state = root.addChildState(name);
            StateTreeGraphConsideration consideration = new StateTreeGraphConsideration();
            consideration.graph = AssetRef.of("estest:score");
            StateTreeEditorNode<StateTreeGraphConsideration> node = withData(state.addConsideration(consideration), graph);
            data.addPropertyBinding(data.rootParametersId, name, node.id, "In");
            state.addTask(new FloatProbe(name));
        }
        StateTreeComponent component = body(helper, 2, data, "estest:score", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("High 0")),
                "the higher score was selected: " + heard(component.hostEntity())));
    }

    /** Ticks = 0 at Tree Start, + 1 every Tick: A goes to B once it is past 5 — an evaluator's Output read by a condition. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEvaluatorGraphTicksWithItsTree(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            VariableDeclarationModelBase ticks = variable(model, "Ticks", float.class, 50f,
                    StateTreeProperty.Usage.OUTPUT);
            NodeModel start = GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStart.class, new Vector2f());
            NodeModel zero = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            GraphAuthoring.setInputConstant(zero, PortIds.in(1), 0f);
            GraphAuthoring.setInputConstant(zero, PortIds.in(2), 0f);
            set(model, start, "next", "Ticks", zero, "out", 400);
            NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.EvaluatorTick.class, new Vector2f(0, 400));
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 600));
            readInto(model, ticks, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, tick, "next", "Ticks", add, "out", 400);
        });
        StateTreeEditorData data = tree();
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = AssetRef.of("estest:ticker");
        StateTreeEditorNode<StateTreeGraphEvaluator> counter = withData(data.addEvaluator(evaluator), graph);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeCommonConditions.CompareFloat past = new StateTreeCommonConditions.CompareFloat(
                StateTreeCommonConditions.ComparisonOperator.GREATER, false);
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> check = a.addTransition(TransitionTrigger.ON_TICK,
                TransitionType.GOTO_STATE, b).addCondition(past);
        check.<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right = 5;
        data.addPropertyBinding(counter.id, "Ticks", check.id, "left");
        StateTreeComponent component = body(helper, 2, data, "estest:ticker", graph);
        int[] tick = {0};
        int[] bAt = {-1};
        helper.onEachTick(() -> {
            tick[0]++;
            if (bAt[0] < 0 && heard(component.hostEntity()).contains("B 0")) {
                bAt[0] = tick[0];
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                    "A, then B: " + heard(component.hostEntity()));
            helper.assertTrue(bAt[0] >= 5, "after the evaluator counted past 5 (from 0, not its default 50): tick "
                    + bAt[0]);
        });
    }

    // =====================================================================================================================
    // a task's other entries, its own functions, its waits
    // =====================================================================================================================

    /**
     * Request Transition from Enter State to the State Link the node was set to in the tree: B, at the tree's next
     * transitions (Unreal's {@code RequestTransition}, {@code StateTreeNodeBlueprintBase.cpp:99-105}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRequestedTransitionGoesWhereTheNodeWasPointed(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase target = variable(model, "Target", StateTreeStateLink.class, null,
                    StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel request = GraphAuthoring.addFunction(model, StateTreeGraphNodeRun.class, "stateTreeRequestTransition",
                    new Vector2f(300, 0));
            readInto(model, target, request, "targetState", 100);
            GraphAuthoring.wire(model, enter, "next", request, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> asker = withData(a.addTask(task("estest:asker")), graph);
        // a type its graph keeps no default for: the tree's empty link, for the Details to set
        helper.assertTrue(asker.<StateTreePropertyBag>getInstanceData().get("Target") instanceof StateTreeStateLink link
                && link.linkType == TransitionType.NONE, "a new node's Target: an empty link");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        asker.<StateTreePropertyBag>getInstanceData().set("Target", StateTreeStateLink.to(b));
        StateTreeComponent component = body(helper, 2, data, "estest:asker", graph);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                "the request took it to B: " + heard(component.hostEntity())));
    }

    /**
     * Enter State told how its state was entered: a new instance Changed, a re-selection that keeps it Sustained (Unreal's
     * {@code FStateTreeTransitionResult::ChangeType}, the event's Transition pin).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void enterStateIsToldWhetherItsStateChanged(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Change", StateChangeType.class, StateChangeType.NONE, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Change", enter, "changeType", 300);
        });
        StateTreeComponent kept = body(helper, 2, changing(graph, ReactivateRule.DEFAULT), "estest:change", graph);
        StateTreeComponent anew = body(helper, 6, changing(graph, ReactivateRule.FORCE_CHANGED), "estest:change", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 1
                        && heard(anew.hostEntity()).size() == 1, "both entered once"))
                .thenExecute(() -> {
                    kept.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                    anew.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 2
                        && heard(anew.hostEntity()).size() == 2, "both entered again"))
                .thenExecute(() -> {
                    helper.assertTrue(heard(kept.hostEntity()).equals(List.of("change CHANGED", "change SUSTAINED")),
                            "kept: " + heard(kept.hostEntity()));
                    helper.assertTrue(heard(anew.hostEntity()).equals(List.of("change CHANGED", "change CHANGED")),
                            "made anew: " + heard(anew.hostEntity()));
                })
                .thenSucceed();
    }

    /** Root ▸ A ⟨the graph task; on the event, A again by {@code rule}⟩ ▸ A1 ⟨a probe of its Change⟩. */
    private static StateTreeEditorData changing(CompoundTag graph, ReactivateRule rule) {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> teller = withData(a.addTask(task("estest:change")), graph);
        StateTreeEditorNode<ChangeProbe> probe = a.addChildState("A1").addTask(new ChangeProbe());
        data.addPropertyBinding(teller.id, "Change", probe.id, "change");
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.again"), TransitionType.GOTO_STATE, a)
                .reactivateTargetState = rule;
        return data;
    }

    /**
     * State Completed told how the state ended: P's watcher keeps the status A's finished task gave — Succeeded — which B,
     * entered after, is handed (Unreal's {@code StateCompleted} is called on every active state's tasks, child first, with
     * the tick's status — {@code StateTreeExecutionContext.cpp:4091-4145}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void stateCompletedIsToldHowTheStateEnded(GameTestHelper helper) {
        CompoundTag watcher = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Status", StateTreeRunStatus.class, StateTreeRunStatus.RUNNING,
                    StateTreeProperty.Usage.OUTPUT);
            NodeModel completed = GraphAuthoring.addNode(model, EsStateTreeNodes.StateCompleted.class, new Vector2f());
            set(model, completed, "next", "Status", completed, "completionStatus", 300);
        });
        CompoundTag now = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            finish(model, enter, "next", true, 200);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState p = data.addSubTree("Root").addChildState("P");
        StateTreeEditorNode<StateTreeGraphTask> watch = withData(p.addTask(task("estest:watcher")), watcher);
        StateTreeEditorState a = p.addChildState("A");
        withData(a.addTask(task("estest:now")), now);
        StateTreeEditorState b = p.addChildState("B");
        StateTreeEditorNode<StatusProbe> probe = b.addTask(new StatusProbe());
        data.addPropertyBinding(watch.id, "Status", probe.id, "status");
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        StateTreeComponent component = body(helper, 2, data, "estest:watcher", watcher, "estest:now", now);
        helper.succeedWhen(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("status SUCCEEDED")),
                "what the watcher was told: " + heard(component.hostEntity())));
    }

    /**
     * Exit State runs as its state is left: the event it sends there is taken at the tree's next transitions, after the
     * clear at the end of this one's ({@code StateTreeExecutionContext.cpp:1984-1992}, {@code StateTreeEvents.cpp:69-80}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void exitStateRunsAsTheStateIsLeft(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel exit = GraphAuthoring.addNode(model, EsStateTreeNodes.ExitState.class, new Vector2f());
            NodeModel send = GraphAuthoring.addFunction(model, StateTreeGraphNodeRun.class, "stateTreeSendEvent",
                    new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(send, "tag", "estest.graph.exited");
            GraphAuthoring.wire(model, exit, "next", send, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:exiter")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorState c = root.addChildState("C");
        c.addTask(new FloatProbe("C"));
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.leave"), TransitionType.GOTO_STATE, b);
        b.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.exited"), TransitionType.GOTO_STATE, c);
        StateTreeComponent component = body(helper, 2, data, "estest:exiter", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")),
                        "in A: " + heard(component.hostEntity())))
                .thenExecute(() -> component.sendStateTreeEvent(GameplayTag.of("estest.graph.leave")))
                .thenWaitUntil(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0", "B 0", "C 0")),
                        "left A, its Exit State's event took B on to C: " + heard(component.hostEntity())))
                .thenSucceed();
    }

    /**
     * A Delay started in Enter State, its state left before it is up: what follows it never runs — the event it would send
     * would take B on to C. Beside it, the same graph left in its state sends it, so the event is not what is missing
     * (Unreal's task {@code ExitState} cancels the node's latent actions, {@code StateTreeTaskBlueprintBase.cpp:63-78}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void aWaitIsLetGoWhenItsStateIsLeft(GameTestHelper helper) {
        CompoundTag graph = lateSender(0.5f);
        StateTreeEditorData leaving = tree();
        StateTreeEditorState root = leaving.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:late")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorState c = root.addChildState("C");
        c.addTask(new FloatProbe("C"));
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.leave"), TransitionType.GOTO_STATE, b);
        b.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.late"), TransitionType.GOTO_STATE, c);
        StateTreeComponent left = body(helper, 2, leaving, "estest:late", graph);
        StateTreeComponent stayed = body(helper, 6, lateInto(graph), "estest:late", graph);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        int[] leftAt = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(left.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenExecute(() -> {
                    leftAt[0] = tick[0];
                    left.sendStateTreeEvent(GameplayTag.of("estest.graph.leave"));
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(stayed.hostEntity()).contains("C 0"),
                        "the one that stayed in A went on to C when its wait was up"))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= leftAt[0] + 30, "well past its wait"))
                .thenExecute(() -> helper.assertTrue(heard(left.hostEntity()).equals(List.of("A 0", "B 0")),
                        "the one that left never sent it: " + heard(left.hostEntity())))
                .thenSucceed();
    }

    /**
     * Enter State → Delay {@code seconds} → the body's state tree component's Send State Tree Event
     * {@code estest.graph.late} — straight to the tree, not through the node's weak context, which is gone once its state
     * is left: what follows the wait is seen whenever it runs.
     */
    private static CompoundTag lateSender(float seconds) {
        return nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(wait, "duration", seconds);
            GraphAuthoring.wire(model, enter, "next", wait, "trigger");
            NodeModel send = GraphAuthoring.addFunction(model, StateTreeComponent.class, "sendStateTreeEvent",
                    new Vector2f(400, 0));
            GraphAuthoring.setInputConstant(send, "tag", "estest.graph.late");
            GraphAuthoring.wire(model, wait, "completed", send, "trigger");
        });
    }

    /** Root ▸ A ⟨the late sender; on the event, A again — kept — and on the late one, C⟩, C. */
    private static StateTreeEditorData lateInto(CompoundTag graph) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:late")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState c = root.addChildState("C");
        c.addTask(new FloatProbe("C"));
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.again"), TransitionType.GOTO_STATE, a);
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.late"), TransitionType.GOTO_STATE, c);
        return data;
    }

    /**
     * ⚠️ Not Unreal's (doc 52 §4.1, deviation 6): a Delay started again by a re-selection that keeps the state runs — the
     * re-selection's Exit State let the first go at once, and the second is a wait of its own, up a quarter second after the
     * re-entry. Unreal cancels a node's latent actions by queueing it, and the one started again at the same node in Enter
     * State would go with the first ({@code ue-blueprint-nodes.md} §4.2).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void aWaitStartedAgainByAReselectionRuns(GameTestHelper helper) {
        CompoundTag graph = lateSender(0.5f);
        StateTreeComponent component = body(helper, 2, lateInto(graph), "estest:late", graph);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        int[] againAt = {-1};
        int[] cAt = {-1};
        helper.onEachTick(() -> {
            if (cAt[0] < 0 && heard(component.hostEntity()).contains("C 0")) {
                cAt[0] = tick[0];
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenIdle(4)
                .thenExecute(() -> {
                    againAt[0] = tick[0];
                    component.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                })
                .thenWaitUntil(() -> helper.assertTrue(cAt[0] > 0, "the wait started again went off: "
                        + heard(component.hostEntity())))
                .thenExecute(() -> helper.assertTrue(cAt[0] - againAt[0] >= 10,
                        "the second wait, not the first: C " + (cAt[0] - againAt[0]) + " ticks after the re-entry"))
                .thenSucceed();
    }

    /**
     * A flow of Enter State that throws is dropped — said once, as the node's asset — and the node goes on: its Tick finishes
     * it. Had the broken flow gone on, its Finish Task would have failed the state (Unreal: a Blueprint runtime error is
     * logged and the event returns, the task left Running).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aFlowThatThrowsIsDroppedAndTheNodeGoesOn(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            // a Branch on the first of an empty list: a node of the graph that throws
            NodeModel first = GraphAuthoring.addNode(model, ListGetNode.class, new Vector2f(100, 200));
            GraphAuthoring.setOption(first, "type", TypeHandles.BOOL.getIdentification());
            NodeModel branch = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(300, 0));
            GraphAuthoring.wire(model, first, "value", branch, "cond");
            GraphAuthoring.wire(model, enter, "next", branch, "in");
            finish(model, branch, "trueExec", false, 500);
            finish(model, branch, "falseExec", false, 500);
            NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.TaskTick.class, new Vector2f(0, 400));
            finish(model, tick, "next", true, 200);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:broken")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorState c = root.addChildState("C");
        c.addTask(new FloatProbe("C"));
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, b);
        a.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, c);
        StateTreeComponent component = body(helper, 2, data, "estest:broken", graph);
        helper.succeedWhen(() -> {
            helper.assertTrue(heard(component.hostEntity()).equals(List.of("B 0")),
                    "its Tick succeeded it, the broken flow went no further: " + heard(component.hostEntity()));
            helper.assertTrue(WarnOnce.saidAny("graph-flow-threw-server-estest:broken#"), "and the throw was said");
        });
    }

    // =====================================================================================================================
    // a condition's data, and what a condition's graph cannot do
    // =====================================================================================================================

    /**
     * Tests = Tests + 1, answered Tests > {@code over}: asked every tick, a condition's data is new each time (Unreal's
     * evaluation-scope instance data) — Tests is 1 at every test, and over 1.5 is never true, while over 0.5 is at once.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aConditionGraphKeepsNothingFromOneTestToTheNext(GameTestHelper helper) {
        CompoundTag never = counted(1.5f);
        CompoundTag atOnce = counted(0.5f);
        StateTreeComponent kept = body(helper, 2, tickingInto(), "estest:counted", never);
        StateTreeComponent control = body(helper, 6, tickingInto(), "estest:counted", atOnce);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(control.hostEntity()).equals(List.of("A 0", "B 0")),
                        "asked, the condition passes when its first test is enough: " + heard(control.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "asked twenty times"))
                .thenExecute(() -> helper.assertTrue(heard(kept.hostEntity()).equals(List.of("A 0")),
                        "nothing kept from one test to the next: " + heard(kept.hostEntity())))
                .thenSucceed();
    }

    /** Test Condition: Tests = Tests + 1, answered Tests > {@code over}. */
    private static CompoundTag counted(float over) {
        return nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase tests = variable(model, "Tests", float.class, 0f,
                    StateTreeProperty.Usage.PARAMETER);
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            readInto(model, tests, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            NodeModel counted = set(model, test, "next", "Tests", add, "out", 400);
            NodeModel greater = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(600, 200));
            readInto(model, tests, greater, "a", 400);
            GraphAuthoring.setInputConstant(greater, "b", over);
            NodeModel answer = GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(800, 0));
            GraphAuthoring.wire(model, greater, "out", answer, "returnValue");
            GraphAuthoring.wire(model, counted, "next", answer, "trigger");
        });
    }

    /** Root ▸ A ⟨a probe; each tick, B if the condition graph says so⟩, B. */
    private static StateTreeEditorData tickingInto() {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of("estest:counted");
        a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b).addCondition(condition);
        return data;
    }

    /**
     * Unreal's, kept: Send Event from a condition's graph goes nowhere — a condition is compiled after every task, and the
     * weak context finds its node outside the state it is asked for ({@code StateTreeCompiler.cpp:600-613},
     * {@code StateTreeAsyncExecutionContext.cpp:372-375}); the transition on that event never comes.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEventSentFromAConditionGraphGoesNowhere(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel send = GraphAuthoring.addFunction(model, StateTreeGraphNodeRun.class, "stateTreeSendEvent",
                    new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(send, "tag", "estest.graph.from_condition");
            GraphAuthoring.wire(model, test, "next", send, "trigger");
            NodeModel answer = GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 0));
            GraphAuthoring.setInputConstant(answer, "returnValue", true);
            GraphAuthoring.wire(model, send, "next", answer, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of("estest:sends");
        a.addEnterCondition(condition);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.from_condition"), TransitionType.GOTO_STATE,
                b);
        StateTreeComponent component = body(helper, 2, data, "estest:sends", graph);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")),
                        "its condition passed: " + heard(component.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "a second"))
                .thenExecute(() -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")),
                        "the event never came: " + heard(component.hostEntity())))
                .thenSucceed();
    }

    // =====================================================================================================================
    // what a node of a graph is called, and parameters that point into the body
    // =====================================================================================================================

    /**
     * A node of a graph with no name of its own goes by the graph's Display Name, else its asset's file name in words; says
     * the graph's Description; and one whose graph cannot be found goes by its type's name (Unreal's Blueprint class display
     * name, {@code StateTreeEditorNode.cpp:201-234}). The compiled node goes by the same.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGraphNodeGoesByItsGraphsName(GameTestHelper helper) {
        CompoundTag plain = nodeGraph(StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()));
        CompoundTag named = nodeGraph(StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()), settings -> {
                    settings.displayName = "Look Both Ways";
                    settings.description = "Looks left, then right";
                });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> byFile = withData(a.addTask(task("estest:ai/look_around")), plain);
        StateTreeEditorNode<StateTreeGraphTask> byName = withData(a.addTask(task("estest:named")), named);
        StateTreeComponent component = body(helper, 2, data, "estest:ai/look_around", plain, "estest:named", named);
        // as the editor and the compiler ask: the library on this side
        helper.assertTrue("Look Around".equals(byFile.getName()), "the file name in words: " + byFile.getName());
        helper.assertTrue("Look Both Ways".equals(byName.getName()), "its Display Name: " + byName.getName());
        helper.assertTrue(byFile.getNode().getDescription(null) == null, "no Description, none said");
        helper.assertTrue("Looks left, then right".equals(String.valueOf(byName.getNode().getDescription(null))),
                "its Description: " + byName.getNode().getDescription(null));
        StateTreeEditorNode<StateTreeGraphTask> missing = new StateTreeEditorNode<>(task("estest:missing"));
        String typeName = StateTreeNodeTypes.displayName(StateTreeNodeTypes.byClass(StateTreeGraphTask.class));
        helper.assertTrue(typeName.equals(missing.getName()), "a graph not found, its type's: " + missing.getName());
        helper.succeedWhen(() -> {
            StateTree running = component.runningTree();
            helper.assertTrue(running != null, "the tree runs");
            List<String> names = new ArrayList<>();
            for (int i = 0; i < running.numNodes(); i++) {
                if (running.node(i) instanceof StateTreeGraphTask node) {
                    names.add(node.getName());
                }
            }
            helper.assertTrue(names.equals(List.of("Look Around", "Look Both Ways")), "the compiled nodes: " + names);
        });
    }

    /**
     * The tree's object and component parameters set on its component to an object and a component of its own prefab:
     * kept as references through the copy the body is made from, and handed to the tree as what they name in the body; one
     * set to a component of another class is left empty (doc 52 §4.1.1, ruling 1).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void objectAndComponentParametersAreWhatTheComponentPointsAt(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Thing", ESObject.class);
        data.rootParameters.add("Part", StateTreeComponent.class);
        data.rootParameters.add("Wrong", PerceptionStimuliSourceComponent.class);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<PrefabProbe> probe = a.addTask(new PrefabProbe());
        StateTreeEditorNode<BagProbe> bagProbe = a.addTask(new BagProbe());
        data.addPropertyBinding(data.rootParametersId, "Thing", probe.id, "thing");
        data.addPropertyBinding(data.rootParametersId, "Part", probe.id, "part");
        data.addPropertyBinding(data.rootParametersId, "Wrong", probe.id, "wrong");
        data.addPropertyBinding(data.rootParametersId, "Wrong", bagProbe.id, "Source");
        CompoundTag asset = StateTreeCodec.write(data);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null)).build();
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(2, 2, 2));
        PrefabInstance body = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            root.addComponent(component);
            ESObject left = new ESObject("Left");
            root.addChild(left);
            left.addComponent(spare());
            ESObject right = new ESObject("Right");
            root.addChild(right);
            StateTreeComponent rightSpare = spare();
            right.addComponent(rightSpare);
            // set before the prefab is anywhere: kept by name, and as references
            component.setParameterOverride("Thing", left);
            component.setParameterOverride("Part", rightSpare);
            // a reference is taken as it is: what it names is checked as the tree starts
            component.setParameterOverride("Wrong", new ESComponentRef(rightSpare));
            return root;
        });
        helper.assertTrue(body != null, "the body's tree built");
        StateTreeLogWatch.watch(helper, entity);
        helper.succeedWhen(() -> helper.assertTrue(heard(entity).equals(List.of("thing Left, part Right, wrong null",
                "source null")), "what the tree was handed: " + heard(entity)));
    }

    /** A state tree component that runs nothing. */
    private static StateTreeComponent spare() {
        StateTreeComponent spare = new StateTreeComponent();
        spare.setStartLogicAutomatically(false);
        return spare;
    }
}
