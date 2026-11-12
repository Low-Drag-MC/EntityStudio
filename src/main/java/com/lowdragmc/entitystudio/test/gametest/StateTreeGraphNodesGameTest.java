package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.NodeFormatting;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.script.TimerLibrary;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeActorPropertyFunctions;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphCondition;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphConsideration;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphEvaluator;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodeRun;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodes;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphSignature;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.FlipFlopNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ConcatNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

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
        StateTreeNodeTypes.register("estest:graph_priority_probe", PriorityProbe.class, PriorityProbe::new);
        StateTreeNodeTypes.register("estest:graph_tags_probe", TagsProbe.class, TagsProbe::new);
        StateTreeNodeTypes.register("estest:graph_part_probe", PartProbe.class, PartProbe::new);
        StateTreeNodeTypes.register("estest:graph_capturing_task", CapturingTask.class, CapturingTask::new);
        StateTreeNodeTypes.register("estest:graph_thing_probe", ThingProbe.class, ThingProbe::new);
        StateTreeNodeTypes.register("estest:graph_query_probe", QueryProbe.class, QueryProbe::new);
        StateTreeNodeTypes.register("estest:graph_text_probe", TextProbe.class, TextProbe::new);
    }

    private StateTreeGraphNodesGameTest() {}

    private static void heard(StateTreeExecutionContext context, String what) {
        HEARD.computeIfAbsent(context.getOwner(), owner -> Collections.synchronizedList(new ArrayList<>()))
                .add(what);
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
        private final StateTreePropertyBag layout = new StateTreePropertyBag()
                .add(
                        SOURCE,
                        "Source",
                        StateTreePropertyType.of(PerceptionStimuliSourceComponent.class),
                        StateTreeProperty.Usage.INPUT);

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
            heard(
                    context,
                    "source "
                            + context.getInstanceData(this, StateTreePropertyBag.class)
                                    .entry(SOURCE)
                                    .value());
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what transition priority it was handed as its state is entered. */
    public static class PriorityProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public TransitionPriority priority = TransitionPriority.NONE;
        }

        public PriorityProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "priority " + context.getInstanceData(this, Data.class).priority);
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what tags it was handed as its state is entered. */
    public static class TagsProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public GameplayTagContainer tags = new GameplayTagContainer();
        }

        public TagsProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(
                    context,
                    "tags " + context.getInstanceData(this, Data.class).tags.write());
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says which object the state tree component it was handed is on. */
    public static class PartProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateTreeComponent part;
        }

        public PartProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            StateTreeComponent part = context.getInstanceData(this, Data.class).part;
            heard(
                    context,
                    "part "
                            + (part == null || part.owner() == null
                                    ? null
                                    : part.owner().name()));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what tag query it was handed as its state is entered. */
    public static class QueryProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public GameplayTagQuery query = GameplayTagQuery.EMPTY;
        }

        public QueryProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(
                    context,
                    "query " + context.getInstanceData(this, Data.class).query.write());
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says what words it was handed as its state is entered, in brackets. */
    public static class TextProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public String text = "unset";
        }

        public TextProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            heard(context, "text [" + context.getInstanceData(this, Data.class).text + "]");
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Says which object it was handed — nothing allowed. */
    public static class ThingProbe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public ESObject thing;
        }

        public ThingProbe() {
            shouldCallTick = false;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            ESObject thing = context.getInstanceData(this, Data.class).thing;
            heard(context, "thing " + (thing == null ? null : thing.name()));
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** A task made of a graph that keeps a weak reference to each instance of its data: what the tree drops, a test sees go. */
    public static class CapturingTask extends StateTreeGraphTask {
        static final List<WeakReference<Object>> INSTANCES = Collections.synchronizedList(new ArrayList<>());

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            INSTANCES.add(new WeakReference<>(context.getInstanceData(this)));
            return super.enterState(context, transition);
        }
    }

    /**
     * <b>A task that answers as it starts</b> — its delegate fired from inside its own activation, as a wait with nothing to
     * wait for does: what a graph's flow sees mid-way.
     */
    public static final class AtOnce implements ScriptTask {

        /** Answered — at once. */
        @ScriptDelegate
        public final MulticastDelegate<Void> onDone = new MulticastDelegate<>();

        private final ScriptTaskHost host;

        private AtOnce(ScriptTaskHost host) {
            this.host = host;
        }

        /**
         * Answers at once.
         *
         * @param host the run holding it
         * @return the task
         */
        @ScriptCallable
        public static AtOnce answerAtOnce(@ScriptPin(hidden = true) ScriptTaskHost host) {
            return new AtOnce(host);
        }

        @Override
        public void activate() {
            onDone.broadcast(null);
            host.endTask(this);
        }

        @Override
        public void cancel() {}
    }

    /** <b>A task that waits for nothing</b>, by a label of its own: whether it was started, and whether it was let go. */
    public static final class Held implements ScriptTask {
        static final Map<String, Held> BY_LABEL = new ConcurrentHashMap<>();

        /** Never. */
        @ScriptDelegate
        public final MulticastDelegate<Void> onReleased = new MulticastDelegate<>();

        private volatile boolean activated;
        private volatile boolean cancelled;

        /**
         * Waits for nothing, ever.
         *
         * @param host  the run holding it
         * @param label what a test finds it by
         * @return the task
         */
        @ScriptCallable
        public static Held holdForever(@ScriptPin(hidden = true) ScriptTaskHost host, String label) {
            Held held = new Held();
            BY_LABEL.put(label, held);
            return held;
        }

        @Override
        public void activate() {
            activated = true;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    /** What a test graph calls to be counted — how often a question was asked, by body. */
    public static final class Asked {
        static final Map<ESObject, Integer> BY_OWNER = Collections.synchronizedMap(new WeakHashMap<>());

        private Asked() {}

        /**
         * Counts one more for the body asking.
         *
         * @param context the run asking
         */
        @ScriptCallable
        public static void countAsked(ScriptContext context) {
            if (context.owner() != null) {
                BY_OWNER.merge(context.owner(), 1, Integer::sum);
            }
        }

        static int of(@Nullable ESObject owner) {
            return owner == null ? 0 : BY_OWNER.getOrDefault(owner, 0);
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
            heard(
                    context,
                    "thing " + (data.thing == null ? null : data.thing.name()) + ", part "
                            + (data.part == null || data.part.owner() == null
                                    ? null
                                    : data.part.owner().name()) + ", wrong "
                            + data.wrong);
            return StateTreeRunStatus.RUNNING;
        }
    }

    // =====================================================================================================================
    // graphs and trees
    // =====================================================================================================================

    /** A node graph of {@code kind} as its asset holds it: what {@code build} draws on it. */
    private static CompoundTag nodeGraph(StateTreeNodeTypes.Kind kind, Consumer<CustomGraphModelImpl> build) {
        return nodeGraph(kind, build, settings -> {});
    }

    /** The same, its settings as {@code set} leaves them. */
    private static CompoundTag nodeGraph(
            StateTreeNodeTypes.Kind kind,
            Consumer<CustomGraphModelImpl> build,
            Consumer<StateTreeNodeGraphSettings> set) {
        EsStateTreeNodeGraph graph = EsStateTreeNodeGraph.factory(kind).get();
        build.accept(graph.graphModel);
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        settings.base = kind;
        set.accept(settings);
        return StateTreeNodeGraphCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    private static VariableDeclarationModelBase variable(
            CustomGraphModelImpl model, String name, Class<?> type, Object value, StateTreeProperty.Usage usage) {
        var declaration = (VariableDeclarationModelBase) model.createVariable(name, type, value, VariableKind.LOCAL);
        if (!EsStateTreeVariableDeclarationModel.setUsage(declaration, usage)) {
            throw new IllegalStateException("a state tree node graph's variable cannot say what it is to the tree");
        }
        return declaration;
    }

    /** {@code variable} set to what {@code from}'s {@code port} gives, after {@code after}'s {@code afterPort}. */
    private static NodeModel set(
            CustomGraphModelImpl model,
            NodeModel after,
            String afterPort,
            String variable,
            NodeModel from,
            String fromPort,
            float x) {
        NodeModel set = setNode(model, after, afterPort, variable, x);
        GraphAuthoring.wire(model, from, fromPort, set, "value");
        return set;
    }

    /** {@code variable} set to {@code source}'s value, after {@code after}'s {@code afterPort}. */
    private static NodeModel set(
            CustomGraphModelImpl model,
            NodeModel after,
            String afterPort,
            String variable,
            VariableDeclarationModelBase source,
            float x) {
        NodeModel set = setNode(model, after, afterPort, variable, x);
        readInto(model, source, set, "value", x);
        return set;
    }

    private static NodeModel setNode(
            CustomGraphModelImpl model, NodeModel after, String afterPort, String variable, float x) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, 0));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.wire(model, after, afterPort, set, "trigger");
        return set;
    }

    /** {@code variable}'s value into {@code to}'s {@code port}. */
    private static void readInto(
            CustomGraphModelImpl model, VariableDeclarationModelBase variable, NodeModel to, String port, float x) {
        var read = model.createVariableNode(variable, new Vector2f(x, 200), null, null);
        model.createWire(GraphAuthoring.port(to, port, true), read.getOutputPort());
    }

    /** Finish Task after {@code after}'s {@code port}. */
    private static void finish(CustomGraphModelImpl model, NodeModel after, String port, boolean succeeded, float x) {
        NodeModel finish = GraphAuthoring.addFunction(
                model, StateTreeGraphNodeRun.TaskRun.class, "finishTask", new Vector2f(x, 0));
        GraphAuthoring.setInputConstant(finish, "succeeded", succeeded);
        GraphAuthoring.wire(model, after, port, finish, "trigger");
    }

    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        return data;
    }

    /** A graph node's data as its graph says, so a test can fill it in before any library is there to ask. */
    private static <T extends StateTreeNodeBase> StateTreeEditorNode<T> withData(
            StateTreeEditorNode<T> node, CompoundTag graph) {
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(graph);
        if (signature == null) {
            throw new IllegalStateException("the test's graph cannot be read");
        }
        node.setInstanceData(signature.layout().newInstance());
        return node;
    }

    private static StateTreeGraphTask task(String ref) {
        StateTreeGraphTask task = new StateTreeGraphTask();
        task.graph = AssetRef.of(ref);
        return task;
    }

    /** A body running {@code data}, the graphs named by {@code graphs} (ref, payload, ref, payload…) in its library. */
    private static StateTreeComponent body(GameTestHelper helper, int x, StateTreeEditorData data, Object... graphs) {
        Map<String, CompoundTag> byRef = new ConcurrentHashMap<>();
        for (int i = 0; i + 1 < graphs.length; i += 2) {
            byRef.put((String) graphs[i], (CompoundTag) graphs[i + 1]);
        }
        return body(helper, x, data, byRef);
    }

    /** The same, its graphs read from {@code byRef} as it is when asked — a test may save one over. */
    private static StateTreeComponent body(
            GameTestHelper helper, int x, StateTreeEditorData data, Map<String, CompoundTag> byRef) {
        return body(helper, x, library(data, byRef), root -> {});
    }

    /** The library a body reads: {@code data} as the tree, the graphs from {@code byRef} as they are when asked. */
    private static ESAssets library(StateTreeEditorData data, Map<String, CompoundTag> byRef) {
        CompoundTag asset = StateTreeCodec.write(data);
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .source(graphs(byRef))
                .build();
    }

    /** The graphs of {@code byRef} as they are when asked — listed too, as a library's are to the node picker. */
    private static AssetSource graphs(Map<String, CompoundTag> byRef) {
        return new AssetSource() {
            @Nullable
            @Override
            public <T> T find(ESAssetKind<T> kind, String ref) {
                return kind == ESAssetKinds.STATE_TREE_NODE ? kind.cast(byRef.get(ref)) : null;
            }

            @Override
            public List<String> refs(ESAssetKind<?> kind) {
                return kind == ESAssetKinds.STATE_TREE_NODE ? List.copyOf(byRef.keySet()) : List.of();
            }
        };
    }

    /**
     * A body reading {@code assets} — two bodies on one library share what it compiled — its prefab's root also holding
     * what {@code extra} adds.
     */
    private static StateTreeComponent body(GameTestHelper helper, int x, ESAssets assets, Consumer<ESObject> extra) {
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, 2, 2));
        // watched before it has a tree: the tree's first start comes with the body, and a broken one says so there
        StateTreeLogWatch.watch(helper, entity);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            root.addComponent(component);
            extra.accept(root);
            return root;
        });
        helper.assertTrue(tree != null, "the body's tree built");
        StateTreeComponent component = tree.root().getComponent(StateTreeComponent.class);
        helper.assertTrue(component != null, "the component is on it");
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
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("seen 21")),
                "the probe saw what the graph wrote: " + heard(component.hostEntity())));
    }

    /**
     * A graph saved over while its tree runs: the tree keeps the one it was compiled with — entered anew, still the old, and
     * so does a body that starts the same tree after the save — until {@code /es reload}, when both start over with the new
     * one (doc 52 §4.1.1, ruling 2). A batch of its own: a reload starts every running tree over.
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
                        .reactivateTargetState =
                ReactivateRule.FORCE_CHANGED;
        Map<String, CompoundTag> graphs = new ConcurrentHashMap<>(Map.of("estest:saved", copying));
        ESAssets assets = library(data, graphs);
        StateTreeComponent component = body(helper, 2, assets, root -> {});
        // the bodies, not the components: a reload builds a body's prefab again, its components new
        Entity first = component.hostEntity();
        Entity[] later = {null};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(first).equals(List.of("seen 21")), "the graph as compiled: " + heard(first)))
                .thenExecute(() -> {
                    graphs.put("estest:saved", five);
                    component.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                    later[0] = body(helper, 6, assets, root -> {}).hostEntity();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(first).size() == 2 && heard(later[0]).size() == 1,
                        "entered anew, and the later body started: " + heard(first) + " " + heard(later[0])))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(first).get(1).equals("seen 21"),
                            "still the graph it was compiled with: " + heard(first));
                    helper.assertTrue(
                            heard(later[0]).equals(List.of("seen 21")),
                            "and the tree a body started after the save: " + heard(later[0]));
                    MinecraftServer server = helper.getLevel().getServer();
                    server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es reload");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(first).contains("seen 5") && heard(later[0]).contains("seen 5"),
                        "after /es reload, the new one: " + heard(first) + " " + heard(later[0])))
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
            VariableDeclarationModelBase count =
                    variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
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
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(kept.hostEntity()).size() == 1
                                && heard(anew.hostEntity()).size() == 1,
                        "both entered once"))
                .thenExecute(() -> {
                    kept.sendStateTreeEvent(again);
                    anew.sendStateTreeEvent(again);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(kept.hostEntity()).size() == 2
                                && heard(anew.hostEntity()).size() == 2,
                        "both entered again"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(kept.hostEntity()).equals(List.of("count 1", "count 2")),
                            "kept: " + heard(kept.hostEntity()));
                    helper.assertTrue(
                            heard(anew.hostEntity()).equals(List.of("count 1", "count 1")),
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
            NodeModel send = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.class, "stateTreeSendEvent", new Vector2f(200, 0));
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
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).contains("B 0"),
                "the event took it to B: " + component.getActiveStateNames()));
    }

    /** A Context variable of the owner's class is handed the owner by itself, as Unreal's Context property is. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aContextVariableIsHandedTheOwner(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase owner =
                    variable(model, "Owner", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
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
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("owner true")),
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
            VariableDeclarationModelBase tree =
                    variable(model, "Tree", StateTreeComponent.class, null, StateTreeProperty.Usage.CONTEXT);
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
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("component true")),
                "what the graph found: " + heard(component.hostEntity())));
    }

    /**
     * The node picker lists a node written as a graph as each graph of its kind (doc 52 §4.5; Unreal's picker lists each
     * Blueprint class of a node base): called by the graph's Display Name, else its file name in words, filed under its
     * Category, none that its settings keep out or of another kind; a node made from an entry is of that graph, counts towards
     * its state's completion as the graph starts one, and is the entry's — what Replace With opens on.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void eachGraphOfAKindIsAnEntryOfThePicker(GameTestHelper helper) {
        CompoundTag plain = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()));
        CompoundTag filed = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()),
                settings -> {
                    settings.displayName = "Wander Off";
                    settings.category = "AI | Moving";
                    settings.consideredForCompletion = false;
                });
        CompoundTag kept = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()),
                settings -> settings.hidden = true);
        CompoundTag asked = nodeGraph(
                StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f()));
        StateTreeEditorData data = tree();
        data.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        // the library on this side, as the editor asks it
        body(
                helper,
                2,
                data,
                "estest:pick/look_around",
                plain,
                "estest:pick/wander",
                filed,
                "estest:pick/kept",
                kept,
                "estest:pick/asked",
                asked);
        Map<String, StateTreeNodeTypes.Entry> tasks = picked(StateTreeNodeTypes.Kind.TASK);
        helper.assertTrue(
                tasks.keySet().equals(Set.of("estest:pick/look_around", "estest:pick/wander")),
                "the task graphs the picker may show: " + tasks.keySet());
        helper.assertTrue(
                "Look Around".equals(tasks.get("estest:pick/look_around").name().literal()),
                "by the file name in words: "
                        + tasks.get("estest:pick/look_around").name());
        StateTreeNodeTypes.Entry wander = tasks.get("estest:pick/wander");
        helper.assertTrue(
                "Wander Off".equals(wander.name().literal())
                        && wander.categoryPath().equals(List.of("AI", "Moving")),
                "by its Display Name, under its Category: " + wander.name() + " " + wander.categoryPath());
        helper.assertTrue(
                picked(StateTreeNodeTypes.Kind.CONDITION).containsKey("estest:pick/asked"),
                "the condition graph among the conditions");
        StateTreeNodeBase made = wander.create();
        helper.assertTrue(
                made instanceof StateTreeGraphTask task
                        && AssetRef.of("estest:pick/wander").equals(task.graph)
                        && !task.consideredForCompletion,
                "a node of the graph, not counting as the graph starts one");
        helper.assertTrue(
                wander.isOf(made) && !tasks.get("estest:pick/look_around").isOf(made),
                "the entry's own node, not the other's");
        helper.succeed();
    }

    /**
     * Each kind's graphs are entries of its own picker alone, and an entry makes its kind's node — a task's a task of the
     * graph, a condition's a condition, an evaluator's an evaluator, a consideration's a consideration — made from the very
     * payload the library holds, which an open tree watches to follow a save (doc 52 §4.10).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void eachKindsGraphIsAnEntryOfItsOwnPickerAndMakesItsNode(GameTestHelper helper) {
        Map<StateTreeNodeTypes.Kind, CompoundTag> graphs = new java.util.EnumMap<>(StateTreeNodeTypes.Kind.class);
        graphs.put(
                StateTreeNodeTypes.Kind.TASK,
                nodeGraph(
                        StateTreeNodeTypes.Kind.TASK,
                        model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f())));
        graphs.put(
                StateTreeNodeTypes.Kind.CONDITION,
                nodeGraph(
                        StateTreeNodeTypes.Kind.CONDITION,
                        model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f())));
        graphs.put(
                StateTreeNodeTypes.Kind.EVALUATOR,
                nodeGraph(
                        StateTreeNodeTypes.Kind.EVALUATOR,
                        model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStart.class, new Vector2f())));
        graphs.put(
                StateTreeNodeTypes.Kind.CONSIDERATION,
                nodeGraph(
                        StateTreeNodeTypes.Kind.CONSIDERATION,
                        model -> GraphAuthoring.addNode(model, EsStateTreeNodes.GetScore.class, new Vector2f())));
        Map<StateTreeNodeTypes.Kind, Class<?>> wrappers = Map.of(
                StateTreeNodeTypes.Kind.TASK,
                StateTreeGraphTask.class,
                StateTreeNodeTypes.Kind.CONDITION,
                StateTreeGraphCondition.class,
                StateTreeNodeTypes.Kind.EVALUATOR,
                StateTreeGraphEvaluator.class,
                StateTreeNodeTypes.Kind.CONSIDERATION,
                StateTreeGraphConsideration.class);
        List<Object> library = new ArrayList<>();
        graphs.forEach((kind, graph) -> {
            library.add("estest:pick/four_" + kind.name().toLowerCase(java.util.Locale.ROOT));
            library.add(graph);
        });
        StateTreeEditorData data = tree();
        data.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        // the library on this side, as the editor asks it
        body(helper, 2, data, library.toArray());
        for (StateTreeNodeTypes.Kind kind : StateTreeNodeTypes.Kind.GRAPH_KINDS) {
            String ref = "estest:pick/four_" + kind.name().toLowerCase(java.util.Locale.ROOT);
            Map<String, StateTreeNodeTypes.Entry> entries = picked(kind);
            helper.assertTrue(
                    entries.keySet().equals(Set.of(ref)), kind + "'s picker, its own graph alone: " + entries.keySet());
            StateTreeNodeBase made = entries.get(ref).create();
            helper.assertTrue(
                    wrappers.get(kind).isInstance(made),
                    kind + "'s entry makes a " + wrappers.get(kind).getSimpleName() + ", not a "
                            + made.getClass().getSimpleName());
            helper.assertTrue(entries.get(ref).isOf(made), kind + "'s entry knows the node it made");
            helper.assertTrue(
                    made.getSourceAsset() == graphs.get(kind), kind + "'s node made from the library's graph");
        }
        helper.succeed();
    }

    /** What a variable can be to the tree, by its graph's kind: an Output only in a task's or an evaluator's (BP§7.1). */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 20)
    @PrefixGameTestTemplate(false)
    public static void aVariableIsAnOutputOnlyInATasksOrAnEvaluatorsGraph(GameTestHelper helper) {
        List<StateTreeProperty.Usage> withOutput = List.of(
                StateTreeProperty.Usage.INPUT,
                StateTreeProperty.Usage.PARAMETER,
                StateTreeProperty.Usage.OUTPUT,
                StateTreeProperty.Usage.CONTEXT);
        List<StateTreeProperty.Usage> without = List.of(
                StateTreeProperty.Usage.INPUT, StateTreeProperty.Usage.PARAMETER, StateTreeProperty.Usage.CONTEXT);
        for (StateTreeNodeTypes.Kind kind : StateTreeNodeTypes.Kind.GRAPH_KINDS) {
            boolean outputs = kind == StateTreeNodeTypes.Kind.TASK || kind == StateTreeNodeTypes.Kind.EVALUATOR;
            List<StateTreeProperty.Usage> usages = EsStateTreeVariableDeclarationModel.usagesFor(kind);
            helper.assertTrue(usages.equals(outputs ? withOutput : without), kind + ": " + usages);
        }
        helper.succeed();
    }

    /** The picker's entries of graphs written as nodes of {@code kind}, by their graph's reference. */
    private static Map<String, StateTreeNodeTypes.Entry> picked(StateTreeNodeTypes.Kind kind) {
        Map<String, StateTreeNodeTypes.Entry> found = new HashMap<>();
        for (StateTreeNodeTypes.Entry entry : StateTreeEditorOps.pickable(new StateTreeComponentSchema(), kind)) {
            if (entry.create() instanceof StateTreeGraphNodes.GraphNode node
                    && node.graph().ref().startsWith("estest:pick/")) {
                found.put(node.graph().ref(), entry);
            }
        }
        return found;
    }

    /**
     * A node graph's variable types include each kind of component (doc 52 §4.5): a Context variable of the type it offers
     * for state tree components is found on the owner, as one declared by the class is.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aKindOfComponentOfferedAsAVariableTypeIsFoundOnTheOwner(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            TypeHandle offered = null;
            for (TypeHandle handle : model.getVariableSupportTypes()) {
                if (handle.resolve() == StateTreeComponent.class) {
                    offered = handle;
                }
            }
            helper.assertTrue(offered != null, "the state tree component is one of the types offered");
            var tree = (VariableDeclarationModelBase) model.createVariable("Tree", offered, null, VariableKind.LOCAL);
            EsStateTreeVariableDeclarationModel.setUsage(tree, StateTreeProperty.Usage.CONTEXT);
            variable(model, "Found", StateTreeComponent.class, null, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Found", tree, 300);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> finder = withData(a.addTask(task("estest:offered")), graph);
        StateTreeEditorNode<ComponentProbe> probe = a.addChildState("A1").addTask(new ComponentProbe());
        data.addPropertyBinding(finder.id, "Found", probe.id, "component");
        StateTreeComponent component = body(helper, 2, data, "estest:offered", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("component true")),
                "what the graph found: " + heard(component.hostEntity())));
    }

    /** A condition's graph in a task's place: the tree does not compile, and says why. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aGraphOfAnotherKindIsRefused(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(
                StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f()));
        StateTreeEditorData data = tree();
        withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:wrong")), graph);
        StateTreeComponent component = body(helper, 2, data, "estest:wrong", graph);
        StateTreeLogWatch.expect(component.hostEntity(), "The State Tree schema is not ready to run");
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(
                    component.getStateTreeRunStatus() != StateTreeRunStatus.RUNNING,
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
            VariableDeclarationModelBase value =
                    variable(model, "Value", float.class, 0f, StateTreeProperty.Usage.INPUT);
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel greater = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(200, 200));
            readInto(model, value, greater, "a", 0);
            GraphAuthoring.setInputConstant(greater, "b", 10f);
            NodeModel answer =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 0));
            GraphAuthoring.wire(model, greater, "out", answer, "returnValue");
            GraphAuthoring.wire(model, test, "next", answer, "trigger");
        });
        StateTreeComponent big = body(helper, 2, guarded(graph, 21f), "estest:is_big", graph);
        StateTreeComponent small = body(helper, 6, guarded(graph, 5f), "estest:is_big", graph);
        helper.succeedWhen(() -> {
            helper.assertTrue(heard(big.hostEntity()).equals(List.of("A 0")), "21 > 10: " + heard(big.hostEntity()));
            helper.assertTrue(
                    heard(small.hostEntity()).equals(List.of("B 0")), "5 is not: " + heard(small.hostEntity()));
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
            StateTreeEditorNode<StateTreeGraphConsideration> node =
                    withData(state.addConsideration(consideration), graph);
            data.addPropertyBinding(data.rootParametersId, name, node.id, "In");
            state.addTask(new FloatProbe(name));
        }
        StateTreeComponent component = body(helper, 2, data, "estest:score", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("High 0")),
                "the higher score was selected: " + heard(component.hostEntity())));
    }

    /** Ticks = 0 at Tree Start, + 1 every Tick: A goes to B once it is past 5 — an evaluator's Output read by a condition. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEvaluatorGraphTicksWithItsTree(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            VariableDeclarationModelBase ticks =
                    variable(model, "Ticks", float.class, 50f, StateTreeProperty.Usage.OUTPUT);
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
        StateTreeCommonConditions.CompareFloat past =
                new StateTreeCommonConditions.CompareFloat(StateTreeCommonConditions.ComparisonOperator.GREATER, false);
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> check = a.addTransition(
                        TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b)
                .addCondition(past);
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
            helper.assertTrue(
                    heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                    "A, then B: " + heard(component.hostEntity()));
            helper.assertTrue(
                    bAt[0] >= 5, "after the evaluator counted past 5 (from 0, not its default 50): tick " + bAt[0]);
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
            VariableDeclarationModelBase target =
                    variable(model, "Target", StateTreeStateLink.class, null, StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel request = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.class, "stateTreeRequestTransition", new Vector2f(300, 0));
            readInto(model, target, request, "targetState", 100);
            GraphAuthoring.wire(model, enter, "next", request, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> asker = withData(a.addTask(task("estest:asker")), graph);
        // a type its graph keeps no default for: the tree's empty link, for the Details to set
        helper.assertTrue(
                asker.<StateTreePropertyBag>getInstanceData().get("Target") instanceof StateTreeStateLink link
                        && link.linkType == TransitionType.NONE,
                "a new node's Target: an empty link");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        asker.<StateTreePropertyBag>getInstanceData().set("Target", StateTreeStateLink.to(b));
        StateTreeComponent component = body(helper, 2, data, "estest:asker", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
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
        StateTreeComponent anew =
                body(helper, 6, changing(graph, ReactivateRule.FORCE_CHANGED), "estest:change", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(kept.hostEntity()).size() == 1
                                && heard(anew.hostEntity()).size() == 1,
                        "both entered once"))
                .thenExecute(() -> {
                    kept.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                    anew.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(kept.hostEntity()).size() == 2
                                && heard(anew.hostEntity()).size() == 2,
                        "both entered again"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(kept.hostEntity()).equals(List.of("change CHANGED", "change SUSTAINED")),
                            "kept: " + heard(kept.hostEntity()));
                    helper.assertTrue(
                            heard(anew.hostEntity()).equals(List.of("change CHANGED", "change CHANGED")),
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
     * State Completed told how the state ended: P's watcher keeps the status A's finished task gave — Succeeded, or Failed —
     * which B, entered after, is handed (Unreal's {@code StateCompleted} is called on every active state's tasks, child
     * first, with the tick's status — {@code StateTreeExecutionContext.cpp:4091-4145}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void stateCompletedIsToldHowTheStateEnded(GameTestHelper helper) {
        CompoundTag watcher = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(
                    model,
                    "Status",
                    StateTreeRunStatus.class,
                    StateTreeRunStatus.RUNNING,
                    StateTreeProperty.Usage.OUTPUT);
            NodeModel completed = GraphAuthoring.addNode(model, EsStateTreeNodes.StateCompleted.class, new Vector2f());
            set(model, completed, "next", "Status", completed, "completionStatus", 300);
        });
        CompoundTag succeeds = finishing(true);
        CompoundTag fails = finishing(false);
        StateTreeComponent good =
                body(helper, 2, watched(watcher, succeeds), "estest:watcher", watcher, "estest:ends", succeeds);
        StateTreeComponent bad =
                body(helper, 6, watched(watcher, fails), "estest:watcher", watcher, "estest:ends", fails);
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(good.hostEntity()).equals(List.of("status SUCCEEDED")),
                    "told it succeeded: " + heard(good.hostEntity()));
            helper.assertTrue(
                    heard(bad.hostEntity()).equals(List.of("status FAILED")),
                    "told it failed: " + heard(bad.hostEntity()));
        });
    }

    /** Enter State → Finish Task({@code succeeded}). */
    private static CompoundTag finishing(boolean succeeded) {
        return nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            finish(model, enter, "next", succeeded, 200);
        });
    }

    /** Root ▸ P ⟨the watcher⟩ ▸ A ⟨the ending task⟩ → B ⟨a probe of the watcher's Status⟩ when A completes. */
    private static StateTreeEditorData watched(CompoundTag watcher, CompoundTag ends) {
        StateTreeEditorData data = tree();
        StateTreeEditorState p = data.addSubTree("Root").addChildState("P");
        StateTreeEditorNode<StateTreeGraphTask> watch = withData(p.addTask(task("estest:watcher")), watcher);
        StateTreeEditorState a = p.addChildState("A");
        withData(a.addTask(task("estest:ends")), ends);
        StateTreeEditorState b = p.addChildState("B");
        StateTreeEditorNode<StatusProbe> probe = b.addTask(new StatusProbe());
        data.addPropertyBinding(watch.id, "Status", probe.id, "status");
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        return data;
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
            NodeModel send = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.class, "stateTreeSendEvent", new Vector2f(200, 0));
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
        b.addTransition(
                TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.exited"), TransitionType.GOTO_STATE, c);
        StateTreeComponent component = body(helper, 2, data, "estest:exiter", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0")), "in A: " + heard(component.hostEntity())))
                .thenExecute(() -> component.sendStateTreeEvent(GameplayTag.of("estest.graph.leave")))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0", "B 0", "C 0")),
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
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(stayed.hostEntity()).contains("C 0"),
                        "the one that stayed in A went on to C when its wait was up"))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= leftAt[0] + 30, "well past its wait"))
                .thenExecute(() -> helper.assertTrue(
                        heard(left.hostEntity()).equals(List.of("A 0", "B 0")),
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
            NodeModel send = GraphAuthoring.addFunction(
                    model, StateTreeComponent.class, "sendStateTreeEvent", new Vector2f(400, 0));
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
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenIdle(4)
                .thenExecute(() -> {
                    againAt[0] = tick[0];
                    component.sendStateTreeEvent(GameplayTag.of("estest.graph.again"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        cAt[0] > 0, "the wait started again went off: " + heard(component.hostEntity())))
                .thenExecute(() -> helper.assertTrue(
                        cAt[0] - againAt[0] >= 10,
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
            helper.assertTrue(
                    heard(component.hostEntity()).equals(List.of("B 0")),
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
        StateTreeComponent kept = body(helper, 2, tickingInto("estest:counted"), "estest:counted", never);
        StateTreeComponent control = body(helper, 6, tickingInto("estest:counted"), "estest:counted", atOnce);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(control.hostEntity()).equals(List.of("A 0", "B 0")),
                        "asked, the condition passes when its first test is enough: " + heard(control.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "a second"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(kept.hostEntity()).equals(List.of("A 0")),
                            "nothing kept from one test to the next: " + heard(kept.hostEntity()));
                    helper.assertTrue(Asked.of(kept.owner()) >= 10, "asked again and again: " + Asked.of(kept.owner()));
                })
                .thenSucceed();
    }

    /** Test Condition → counted: Tests = Tests + 1, answered Tests > {@code over}. */
    private static CompoundTag counted(float over) {
        return nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase tests =
                    variable(model, "Tests", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            readInto(model, tests, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            NodeModel counted = set(model, askedOnce(model, test, "next", 100), "next", "Tests", add, "out", 400);
            NodeModel greater = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(600, 200));
            readInto(model, tests, greater, "a", 400);
            GraphAuthoring.setInputConstant(greater, "b", over);
            NodeModel answer =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(800, 0));
            GraphAuthoring.wire(model, greater, "out", answer, "returnValue");
            GraphAuthoring.wire(model, counted, "next", answer, "trigger");
        });
    }

    /** {@link Asked} told once more, after {@code after}'s {@code port}. */
    private static NodeModel askedOnce(CustomGraphModelImpl model, NodeModel after, String port, float x) {
        NodeModel asked = GraphAuthoring.addFunction(model, Asked.class, "countAsked", new Vector2f(x, -200));
        GraphAuthoring.wire(model, after, port, asked, "trigger");
        return asked;
    }

    /** Root ▸ A ⟨a probe; each tick, B if the condition graph {@code ref} says so⟩, B. */
    private static StateTreeEditorData tickingInto(String ref) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of(ref);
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
            NodeModel send = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.class, "stateTreeSendEvent", new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(send, "tag", "estest.graph.from_condition");
            GraphAuthoring.wire(model, test, "next", send, "trigger");
            NodeModel answer =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 0));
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
        a.addTransition(
                TransitionTrigger.ON_EVENT,
                GameplayTag.of("estest.graph.from_condition"),
                TransitionType.GOTO_STATE,
                b);
        StateTreeComponent component = body(helper, 2, data, "estest:sends", graph);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0")),
                        "its condition passed: " + heard(component.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "a second"))
                .thenExecute(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0")),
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
        CompoundTag plain = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()));
        CompoundTag named = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()),
                settings -> {
                    settings.displayName = "Look Both Ways";
                    settings.description = "Looks left, then right";
                });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> byFile = withData(a.addTask(task("estest:ai/look_around")), plain);
        StateTreeEditorNode<StateTreeGraphTask> byName = withData(a.addTask(task("estest:named")), named);
        // a library's own reference: a resource path, its file's type and the provider around it
        String libraryRef = "file(/ldlib2/resources/global/ai/stand_guard.es_state_tree_node.nbt)";
        StateTreeEditorNode<StateTreeGraphTask> byPath = withData(a.addTask(task(libraryRef)), plain);
        StateTreeComponent component =
                body(helper, 2, data, "estest:ai/look_around", plain, "estest:named", named, libraryRef, plain);
        // as the editor and the compiler ask: the library on this side
        helper.assertTrue("Look Around".equals(byFile.getName()), "the file name in words: " + byFile.getName());
        helper.assertTrue("Look Both Ways".equals(byName.getName()), "its Display Name: " + byName.getName());
        helper.assertTrue(
                "Stand Guard".equals(byPath.getName()), "a library path's file name in words: " + byPath.getName());
        helper.assertTrue(byFile.getNode().getDescription(null) == null, "no Description, none said");
        helper.assertTrue(
                "Looks left, then right".equals(String.valueOf(byName.getNode().getDescription(null))),
                "its Description: " + byName.getNode().getDescription(null));
        StateTreeEditorNode<StateTreeGraphTask> missing = new StateTreeEditorNode<>(task("estest:missing"));
        String typeName = StateTreeNodeTypes.displayName(StateTreeNodeTypes.byClass(StateTreeGraphTask.class));
        helper.assertTrue(typeName.equals(missing.getName()), "a graph not found, its type's: " + missing.getName());
        // what an open editor watches to follow a save: the graph as the library holds it, the very payload
        helper.assertTrue(
                byFile.getNode().getSourceAsset() == plain && byName.getNode().getSourceAsset() == named,
                "each made from its graph's payload");
        helper.assertTrue(missing.getNode().getSourceAsset() == null, "a graph not found, nothing");
        helper.succeedWhen(() -> {
            StateTree running = component.runningTree();
            helper.assertTrue(running != null, "the tree runs");
            List<String> names = new ArrayList<>();
            for (int i = 0; i < running.numNodes(); i++) {
                if (running.node(i) instanceof StateTreeGraphTask node) {
                    names.add(node.getName());
                }
            }
            helper.assertTrue(
                    names.equals(List.of("Look Around", "Look Both Ways", "Stand Guard")),
                    "the compiled nodes: " + names);
        });
    }

    /**
     * Get Description answers for a node of its graph as the tree has it (Unreal's {@code ReceiveGetDescription} and
     * {@code UK2Node_StateTreeNodeGetPropertyDescription}, {@code StateTreeNodeBlueprintBase.cpp:137-187}): Get Description
     * for a variable says where the property is bound from, the source and its path, else its value as Unreal's Details write
     * it — a float with six decimals, True, a tag's name, None for nothing. Asked for rich text the answer is read as marked
     * up; asked for plain text it is kept as written; the Formatting pin says which.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionSaysWhereEachPropertyIsBoundFromElseItsValue(GameTestHelper helper) {
        CompoundTag graph = describing(settings -> {});
        StateTreeEditorData data = tree();
        data.rootParameters.add("Pace", float.class);
        StateTreeEditorNode<StateTreeGraphTask> node =
                withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:runs")), graph);
        node.<StateTreePropertyBag>getInstanceData().set("Speed", 7.5f);
        node.<StateTreePropertyBag>getInstanceData().set("Loud", true);
        node.<StateTreePropertyBag>getInstanceData().set("Wanted", GameplayTag.of("estest.graph.wanted"));
        data.addPropertyBinding(data.rootParametersId, "Pace", node.id, "Goal");
        body(helper, 2, data, "estest:runs", graph);
        // as the editor asks, the library on this side
        StateTreeText rich = StateTreeEditorDescriptions.title(data, node);
        String said = rich == null ? null : rich.toPlainString(english());
        helper.assertTrue(
                "Run at 7.500000 to Parameters.Pace True estest.graph.wanted None RICH_TEXT".equals(said),
                "bound from, else the value: " + said);
        helper.assertTrue(
                StateTreeText.literal("Run").bold().equals(rich.parts().getFirst()),
                "its marked-up words bold: " + rich.parts());
        StateTreeText plain = node.getNode().getDescription(asText(StateTreeEditorDescriptions.context(data, node)));
        helper.assertTrue(
                StateTreeText.literal("<b>Run</> at 7.500000 to Parameters.Pace True estest.graph.wanted None TEXT")
                        .equals(plain),
                "asked for plain text, kept as written: " + plain);
        helper.succeed();
    }

    /** The graph's Description comes before its Get Description, and is read as marked up too; plain, as it is written. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGraphsDescriptionComesBeforeItsGetDescription(GameTestHelper helper) {
        CompoundTag graph = describing(settings -> settings.description = "<s>Runs</> somewhere");
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> node =
                withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:runs")), graph);
        body(helper, 2, data, "estest:runs", graph);
        StateTreeText rich = StateTreeEditorDescriptions.title(data, node);
        helper.assertTrue(
                rich != null
                        && rich.parts()
                                .equals(List.of(
                                        StateTreeText.literal("Runs").subdued(), StateTreeText.literal(" somewhere"))),
                "the Description, its subdued word subdued: " + rich);
        StateTreeText plain = node.getNode().getDescription(asText(StateTreeEditorDescriptions.context(data, node)));
        helper.assertTrue(StateTreeText.literal("<s>Runs</> somewhere").equals(plain), "plain: " + plain);
        helper.succeed();
    }

    /**
     * A Get Description that reaches no answer says nothing, and the editor goes by the graph's name, as Unreal's by the
     * Blueprint class's; the type line of its tips is the graph's Tooltip, none without one.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionReachingNoAnswerLeavesTheGraphsName(GameTestHelper helper) {
        CompoundTag silent = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.GetDescription.class, new Vector2f()),
                settings -> settings.tooltip = "Waits, and says nothing");
        CompoundTag bare = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()));
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> quiet = withData(a.addTask(task("estest:says_nothing")), silent);
        StateTreeEditorNode<StateTreeGraphTask> plain = withData(a.addTask(task("estest:bare")), bare);
        body(helper, 2, data, "estest:says_nothing", silent, "estest:bare", bare);
        StateTreeText title = StateTreeEditorDescriptions.title(data, quiet);
        helper.assertTrue(title == null, "nothing said: " + title);
        helper.assertTrue("Says Nothing".equals(quiet.getName()), "its graph's name: " + quiet.getName());
        helper.assertTrue(
                StateTreeText.literal("Waits, and says nothing")
                        .equals(quiet.getNode().getTypeTooltip()),
                "its graph's Tooltip: " + quiet.getNode().getTypeTooltip());
        helper.assertTrue(plain.getNode().getTypeTooltip() == null, "no Tooltip, none");
        helper.succeed();
    }

    /**
     * Get Description for a variable follows it through a rename, by the variable's id — its node's title too — where a
     * name alone would find nothing.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionForAVariableFollowsItThroughARename(GameTestHelper helper) {
        CompoundTag after = renamed(describing(settings -> {}), "Speed", "Tempo");
        EsStateTreeNodeGraph read =
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get();
        read.graphModel.deserializeNBT(Platform.getFrozenRegistry(), StateTreeNodeGraphCodec.graphOf(after));
        List<String> titles = new ArrayList<>();
        for (var model : read.graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsStateTreeNodes.GetPropertyDescription asking) {
                titles.add(asking.getDisplayName().getString());
            }
        }
        helper.assertTrue(
                titles.contains("Get Description for Tempo") && titles.contains("Get Description for Goal"),
                "each titled by its variable as it is called now: " + titles);
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> node =
                withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:runs")), after);
        node.<StateTreePropertyBag>getInstanceData().set("Tempo", 7.5f);
        body(helper, 2, data, "estest:runs", after);
        StateTreeText title = StateTreeEditorDescriptions.title(data, node);
        String said = title == null ? null : title.toPlainString(english());
        helper.assertTrue(
                "Run at 7.500000 to 0.000000 False None None RICH_TEXT".equals(said),
                "the renamed one's value: " + said);
        helper.succeed();
    }

    /** Get Description for a variable gives nothing outside Get Description: Enter State hands on what it gave. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionForAVariableSaysNothingOutsideGetDescription(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase speed =
                    variable(model, "Speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            variable(model, "Said", String.class, "unset", StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Said", describeFor(model, speed, 0), "returnValue", 300);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> node = withData(a.addTask(task("estest:asks")), graph);
        node.<StateTreePropertyBag>getInstanceData().set("Speed", 7.5f);
        StateTreeEditorNode<TextProbe> probe = a.addChildState("A1").addTask(new TextProbe());
        data.addPropertyBinding(node.id, "Said", probe.id, "text");
        StateTreeComponent component = body(helper, 2, data, "estest:asks", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("text []")),
                "nothing, in a running tree: " + heard(component.hostEntity())));
    }

    /**
     * Get Description runs on a copy of the node's data: a flow that sets a variable before it answers changes nothing of
     * the node as edited, which would else be rewritten — and saved — every time its title is drawn.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionChangesNothingOfTheNode(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            NodeModel entry = GraphAuthoring.addNode(model, EsStateTreeNodes.GetDescription.class, new Vector2f());
            NodeModel set = setNode(model, entry, "next", "Speed", 300);
            GraphAuthoring.setInputConstant(set, "value", 99f);
            NodeModel answer =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.DescriptionReturn.class, new Vector2f(600, 0));
            GraphAuthoring.setInputConstant(answer, "returnValue", "Sets its speed");
            GraphAuthoring.wire(model, set, "next", answer, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> node =
                withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:setter")), graph);
        node.<StateTreePropertyBag>getInstanceData().set("Speed", 7.5f);
        body(helper, 2, data, "estest:setter", graph);
        StateTreeText title = StateTreeEditorDescriptions.title(data, node);
        helper.assertTrue(StateTreeText.literal("Sets its speed").equals(title), "it answered: " + title);
        helper.assertTrue(
                Float.valueOf(7.5f)
                        .equals(node.<StateTreePropertyBag>getInstanceData().get("Speed")),
                "the node's Speed as it was: "
                        + node.<StateTreePropertyBag>getInstanceData().get("Speed"));
        helper.succeed();
    }

    /**
     * Get Description for a variable pointed at by its name alone — no id, as a node saved before it kept one — finds it by
     * the name.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void getDescriptionForAVariableNamedAloneFindsItByItsName(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            NodeModel entry = GraphAuthoring.addNode(model, EsStateTreeNodes.GetDescription.class, new Vector2f());
            NodeModel asking =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.GetPropertyDescription.class, new Vector2f(0, 300));
            GraphAuthoring.setOption(asking, SetVarNode.NAME_OPTION, "Speed");
            NodeModel answer =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.DescriptionReturn.class, new Vector2f(600, 0));
            GraphAuthoring.wire(model, asking, "returnValue", answer, "returnValue");
            GraphAuthoring.wire(model, entry, "next", answer, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> node =
                withData(data.addSubTree("Root").addChildState("A").addTask(task("estest:by_name")), graph);
        node.<StateTreePropertyBag>getInstanceData().set("Speed", 7.5f);
        body(helper, 2, data, "estest:by_name", graph);
        StateTreeText title = StateTreeEditorDescriptions.title(data, node);
        helper.assertTrue(StateTreeText.literal("7.500000").equals(title), "Speed's value: " + title);
        helper.succeed();
    }

    /**
     * A task graph that says what it does: "<b>Run</> at {Speed} to {Goal} {Loud} {Wanted} {Who} {Formatting}" — float, bool
     * and tag Parameters (an Input would have to be bound for the tree to compile), an entity Context — each through a Get
     * Description for it.
     */
    private static CompoundTag describing(Consumer<StateTreeNodeGraphSettings> set) {
        return nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase speed =
                            variable(model, "Speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
                    VariableDeclarationModelBase goal =
                            variable(model, "Goal", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
                    VariableDeclarationModelBase loud =
                            variable(model, "Loud", boolean.class, false, StateTreeProperty.Usage.PARAMETER);
                    VariableDeclarationModelBase wanted =
                            tagVariable(model, "Wanted", EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
                    VariableDeclarationModelBase who =
                            variable(model, "Who", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
                    NodeModel entry =
                            GraphAuthoring.addNode(model, EsStateTreeNodes.GetDescription.class, new Vector2f());
                    NodeModel words = GraphAuthoring.addNode(model, ConcatNode.class, new Vector2f(300, 100));
                    GraphAuthoring.setOption(words, "inputs", 12);
                    Object[] pieces = {
                        "<b>Run</> at ", speed, " to ", goal, " ", loud, " ", wanted, " ", who, " ", entry
                    };
                    for (int i = 0; i < pieces.length; i++) {
                        String port = PortIds.in(i + 1);
                        if (pieces[i] instanceof String text) {
                            GraphAuthoring.setInputConstant(words, port, text);
                        } else if (pieces[i] instanceof VariableDeclarationModelBase variable) {
                            GraphAuthoring.wire(
                                    model, describeFor(model, variable, i * 40), "returnValue", words, port);
                        } else {
                            GraphAuthoring.wire(model, (NodeModel) pieces[i], "formatting", words, port);
                        }
                    }
                    NodeModel answer = GraphAuthoring.addNode(
                            model, EsStateTreeNodes.DescriptionReturn.class, new Vector2f(600, 0));
                    GraphAuthoring.wire(model, words, "out", answer, "returnValue");
                    GraphAuthoring.wire(model, entry, "next", answer, "trigger");
                },
                set);
    }

    /** A Get Description for {@code variable}, pointed at it as picking it on the node does — its id kept beside its name. */
    private static NodeModel describeFor(CustomGraphModelImpl model, VariableDeclarationModelBase variable, float x) {
        NodeModel node =
                GraphAuthoring.addNode(model, EsStateTreeNodes.GetPropertyDescription.class, new Vector2f(x, 300));
        SetVarNode.prefill(node, variable);
        return node;
    }

    /** {@code context}, asking for plain text. */
    private static StateTreeNodeBase.DescriptionContext asText(StateTreeNodeBase.DescriptionContext context) {
        return new StateTreeNodeBase.DescriptionContext() {
            @Override
            public UUID id() {
                return context.id();
            }

            @Nullable
            @Override
            public Object instanceData() {
                return context.instanceData();
            }

            @Nullable
            @Override
            public StateTreeText boundTo(String path) {
                return context.boundTo(path);
            }

            @Override
            public NodeFormatting formatting() {
                return NodeFormatting.TEXT;
            }
        };
    }

    /** The words of a key, as the server's English has them. */
    private static java.util.function.UnaryOperator<String> english() {
        return key -> net.minecraft.locale.Language.getInstance().getOrDefault(key);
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
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .build();
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(2, 2, 2));
        StateTreeLogWatch.watch(helper, entity);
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
        helper.succeedWhen(() -> helper.assertTrue(
                heard(entity).equals(List.of("thing Left, part Right, wrong null", "source null")),
                "what the tree was handed: " + heard(entity)));
    }

    /** A state tree component that runs nothing. */
    private static StateTreeComponent spare() {
        StateTreeComponent spare = new StateTreeComponent();
        spare.setStartLogicAutomatically(false);
        return spare;
    }

    // =====================================================================================================================
    // and more of each: what a node lets go, its flags, callbacks and timers, its entries' pins, evaluators and global
    // tasks, questions left unanswered, a graph's settings, compile messages, parameters and property names
    // =====================================================================================================================

    /**
     * A task's data, and the run kept with it, go when the tree drops them: entered anew twice, the first instance — left with
     * a looping timer and a wait still pending — is collected (Unreal's dropped instance object is garbage), and the body's
     * timers are the last entry's alone.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aLeftTaskInstanceIsLetGo(GameTestHelper helper) {
        CapturingTask.INSTANCES.clear();
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel timer = loopingTimer(model, enter, "next", 300);
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(600, 0));
            GraphAuthoring.setInputConstant(wait, "duration", 30f);
            GraphAuthoring.wire(model, timer, "next", wait, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        CapturingTask capturing = new CapturingTask();
        capturing.graph = AssetRef.of("estest:waiting");
        withData(a.addTask(capturing), graph);
        a.addTask(new FloatProbe("A"));
        GameplayTag again = GameplayTag.of("estest.graph.again");
        a.addTransition(TransitionTrigger.ON_EVENT, again, TransitionType.GOTO_STATE, a).reactivateTargetState =
                ReactivateRule.FORCE_CHANGED;
        StateTreeComponent component = body(helper, 2, data, "estest:waiting", graph);
        int[] perEntry = {-1};
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).size() == 1, "entered"))
                .thenExecute(() -> {
                    perEntry[0] = component.timers().size();
                    component.sendStateTreeEvent(again);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).size() == 2, "entered anew"))
                .thenExecute(() -> component.sendStateTreeEvent(again))
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).size() == 3, "and again"))
                .thenExecute(() -> helper.assertTrue(
                        perEntry[0] > 0 && component.timers().size() == perEntry[0],
                        "the timers of the entry still in A, and no others: "
                                + component.timers().size() + " against " + perEntry[0]))
                .thenWaitUntil(() -> {
                    System.gc();
                    helper.assertTrue(
                            CapturingTask.INSTANCES.size() == 3
                                    && CapturingTask.INSTANCES.get(0).get() == null,
                            "the first instance was let go of: " + CapturingTask.INSTANCES.size() + " seen");
                })
                .thenSucceed();
    }

    /**
     * Whether a graph's task counts towards its state's completion: a graph that does not let a node change it decides — here
     * it does not count, whatever the node's own switch says (Unreal's reads the instance object,
     * {@code StateTreeEditorNodeUtils.cpp:64-110}); one that does lets the node's switch decide — here switched off. Either
     * way a state whose every task must finish finishes with the other task alone, where a task that counts and never
     * finishes keeps it.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGraphOrItsNodeDecidesWhetherItCounts(GameTestHelper helper) {
        CompoundTag bystander = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()),
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.canEditConsideredForCompletion = false;
                });
        CompoundTag idle = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()));
        CompoundTag succeeds = finishing(true);
        // each asked as the editor asks — the library on this side, the last body's — right after its body
        AllMustFinish byGraph = allMustFinish("estest:bystander", bystander, succeeds, true);
        StateTreeComponent graphSays =
                body(helper, 2, byGraph.data(), "estest:bystander", bystander, "estest:ends", succeeds);
        StateTreeGraphTask watching = byGraph.watching().getNode();
        helper.assertTrue(watching.consideredForCompletion, "the node's own switch says it counts");
        helper.assertTrue(
                !watching.isTaskConsideredForCompletion() && !watching.canEditTaskConsideredForCompletion(),
                "its graph says it does not, for good");
        AllMustFinish byNode = allMustFinish("estest:idle", idle, succeeds, false);
        StateTreeComponent nodeSays = body(helper, 6, byNode.data(), "estest:idle", idle, "estest:ends", succeeds);
        StateTreeGraphTask switchedOff = byNode.watching().getNode();
        helper.assertTrue(
                !switchedOff.isTaskConsideredForCompletion() && switchedOff.canEditTaskConsideredForCompletion(),
                "the other's graph lets its switch say");
        StateTreeComponent counted = body(
                helper,
                10,
                allMustFinish("estest:idle", idle, succeeds, true).data(),
                "estest:idle",
                idle,
                "estest:ends",
                succeeds);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(
                            heard(graphSays.hostEntity()).equals(List.of("B 0")),
                            "the graph's say: finished with the other task alone: " + heard(graphSays.hostEntity()));
                    helper.assertTrue(
                            heard(nodeSays.hostEntity()).equals(List.of("B 0")),
                            "the node's say: the same: " + heard(nodeSays.hostEntity()));
                })
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "a second"))
                .thenExecute(() -> helper.assertTrue(
                        heard(counted.hostEntity()).isEmpty(),
                        "a task that counts and never finishes keeps its state: " + heard(counted.hostEntity())))
                .thenSucceed();
    }

    private record AllMustFinish(StateTreeEditorData data, StateTreeEditorNode<StateTreeGraphTask> watching) {}

    /**
     * Root ▸ A ⟨the graph {@code ref}, its own switch {@code counts}; {@code estest:ends}⟩ → B on success, every task of A
     * to finish.
     */
    private static AllMustFinish allMustFinish(String ref, CompoundTag watching, CompoundTag ends, boolean counts) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.tasksCompletion = TasksCompletion.ALL;
        StateTreeEditorNode<StateTreeGraphTask> watcher = withData(a.addTask(task(ref)), watching);
        watcher.getNode().consideredForCompletion = counts;
        withData(a.addTask(task("estest:ends")), ends);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, b);
        return new AllMustFinish(data, watcher);
    }

    /**
     * A task's delegate fired while the flow that started the task runs — inside its activation — runs on what that flow has
     * written: Phase set to 2 first is 2 in On Done, and stays 2 after.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aCallbackDuringAFlowSeesWhatTheFlowWrote(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase phase =
                    variable(model, "Phase", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            variable(model, "Seen", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel two = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            GraphAuthoring.setInputConstant(two, PortIds.in(1), 2f);
            GraphAuthoring.setInputConstant(two, PortIds.in(2), 0f);
            NodeModel setPhase = set(model, enter, "next", "Phase", two, "out", 300);
            NodeModel atOnce = GraphAuthoring.addFunction(model, AtOnce.class, "answerAtOnce", new Vector2f(500, 0));
            GraphAuthoring.wire(model, setPhase, "next", atOnce, "trigger");
            set(model, atOnce, "onDone", "Seen", phase, 700);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> writer = withData(a.addTask(task("estest:at_once")), graph);
        StateTreeEditorState a1 = a.addChildState("A1");
        StateTreeEditorNode<FloatProbe> phase = a1.addTask(new FloatProbe("phase"));
        StateTreeEditorNode<FloatProbe> seen = a1.addTask(new FloatProbe("seen"));
        data.addPropertyBinding(writer.id, "Phase", phase.id, "value");
        data.addPropertyBinding(writer.id, "Seen", seen.id, "value");
        StateTreeComponent component = body(helper, 2, data, "estest:at_once", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("phase 2", "seen 2")),
                "what the flow wrote, kept through its callback: " + heard(component.hostEntity())));
    }

    /**
     * What a task's graph bound with Bind Event is let go of as its state is left (Unreal's weak delegate dies with the
     * dropped object): a tag added to the body afterwards reaches the one still in A, not the one that left.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aNodeLetsGoOfWhatItBoundAsItLeaves(GameTestHelper helper) {
        GameplayTag poke = GameplayTag.of("estest.graph.poke");
        CompoundTag graph = binding(poke);
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:binder")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        GameplayTag leave = GameplayTag.of("estest.graph.leave");
        a.addTransition(TransitionTrigger.ON_EVENT, leave, TransitionType.GOTO_STATE, b);
        Map<String, CompoundTag> graphs = Map.of("estest:binder", graph);
        StateTreeComponent left = body(helper, 2, library(data, graphs), StateTreeGraphNodesGameTest::withAbilities);
        StateTreeComponent stayed = body(helper, 6, library(data, graphs), StateTreeGraphNodesGameTest::withAbilities);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(left.hostEntity()).equals(List.of("A 0"))
                                && heard(stayed.hostEntity()).equals(List.of("A 0")),
                        "both in A"))
                .thenExecute(() -> left.sendStateTreeEvent(leave))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(left.hostEntity()).equals(List.of("A 0", "B 0")),
                        "one left A: " + heard(left.hostEntity())))
                // the subscription itself gone from the source, not only its chain muted
                .thenExecute(() -> helper.assertTrue(
                        listeners(stayed) - listeners(left) == 1,
                        "the one that left no longer listens: " + listeners(left) + " against " + listeners(stayed)))
                .thenExecute(() -> {
                    abilities(left).addLooseTag(poke);
                    abilities(stayed).addLooseTag(poke);
                })
                .thenExecute(() -> {
                    helper.assertTrue(!stayed.startsLogicAutomatically(), "the one still in A heard it");
                    helper.assertTrue(left.startsLogicAutomatically(), "the one that left had let go of it");
                })
                .thenSucceed();
    }

    /**
     * A re-selection that keeps the state binds again what its Enter State binds — what was bound let go of at its Exit
     * State, and taken once more: the body listens as often as one never selected again, and the poke runs the chain.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReselectionThatKeepsTheStateBindsAgain(GameTestHelper helper) {
        GameplayTag poke = GameplayTag.of("estest.graph.poke_again");
        CompoundTag graph = binding(poke);
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        withData(a.addTask(task("estest:binder")), graph);
        a.addTask(new FloatProbe("A"));
        GameplayTag again = GameplayTag.of("estest.graph.again");
        a.addTransition(TransitionTrigger.ON_EVENT, again, TransitionType.GOTO_STATE, a);
        Map<String, CompoundTag> graphs = Map.of("estest:binder", graph);
        StateTreeComponent reselected =
                body(helper, 2, library(data, graphs), StateTreeGraphNodesGameTest::withAbilities);
        StateTreeComponent untouched =
                body(helper, 6, library(data, graphs), StateTreeGraphNodesGameTest::withAbilities);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(reselected.hostEntity()).equals(List.of("A 0"))
                                && heard(untouched.hostEntity()).equals(List.of("A 0")),
                        "both in A"))
                .thenExecute(() -> reselected.sendStateTreeEvent(again))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(reselected.hostEntity()).equals(List.of("A 0", "A 0")),
                        "selected again, the state kept: " + heard(reselected.hostEntity())))
                .thenExecute(() -> helper.assertTrue(
                        listeners(reselected) == listeners(untouched),
                        "bound again, once: " + listeners(reselected) + " against " + listeners(untouched)))
                .thenExecute(() -> abilities(reselected).addLooseTag(poke))
                .thenExecute(
                        () -> helper.assertTrue(!reselected.startsLogicAutomatically(), "the chain bound again ran"))
                .thenSucceed();
    }

    /**
     * An event broadcast while a flow of the node runs — a tag the flow itself adds, heard by what it bound just before —
     * runs its chain on what the flow has written: Phase set to 2 first is 2 in the bound chain, and stays 2 after. Inside
     * the broadcast, as Unreal's delegate runs its bound event (doc 52 §4.15): the node right after the tag reads Seen at 2
     * already.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBroadcastDuringAFlowSeesWhatTheFlowWrote(GameTestHelper helper) {
        GameplayTag poke = GameplayTag.of("estest.graph.poke_in_flow");
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase phase =
                    variable(model, "Phase", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            VariableDeclarationModelBase seenVar =
                    variable(model, "Seen", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            variable(model, "After", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel bind = bindTagChanged(model, poke, enter, "next", 200);
            NodeModel two = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(400, 200));
            GraphAuthoring.setInputConstant(two, PortIds.in(1), 2f);
            GraphAuthoring.setInputConstant(two, PortIds.in(2), 0f);
            NodeModel setPhase = set(model, bind, "next", "Phase", two, "out", 500);
            NodeModel tag = GraphAuthoring.addFunction(
                    model, AbilitySystemComponent.class, "addLooseGameplayTag", new Vector2f(700, 0));
            GraphAuthoring.setInputConstant(tag, "gameplayTag", poke.name());
            GraphAuthoring.wire(model, setPhase, "next", tag, "trigger");
            set(model, tag, "next", "After", seenVar, 900);
            set(model, bind, EsDelegateNodes.ON_FIRED, "Seen", phase, 500);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> writer = withData(a.addTask(task("estest:in_flow")), graph);
        StateTreeEditorState a1 = a.addChildState("A1");
        StateTreeEditorNode<FloatProbe> phase = a1.addTask(new FloatProbe("phase"));
        StateTreeEditorNode<FloatProbe> seen = a1.addTask(new FloatProbe("seen"));
        StateTreeEditorNode<FloatProbe> after = a1.addTask(new FloatProbe("after"));
        data.addPropertyBinding(writer.id, "Phase", phase.id, "value");
        data.addPropertyBinding(writer.id, "Seen", seen.id, "value");
        data.addPropertyBinding(writer.id, "After", after.id, "value");
        StateTreeComponent component = body(
                helper, 2, library(data, Map.of("estest:in_flow", graph)), StateTreeGraphNodesGameTest::withAbilities);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("phase 2", "seen 2", "after 2")),
                "what the flow wrote, seen by the chain its own broadcast ran there and then: "
                        + heard(component.hostEntity())));
    }

    /** Enter State → Bind Event(a tag changed: {@code poke}) → on fired, the body's tree told not to start by itself. */
    private static CompoundTag binding(GameplayTag poke) {
        return nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel bind = bindTagChanged(model, poke, enter, "next", 300);
            GraphAuthoring.wire(model, bind, EsDelegateNodes.ON_FIRED, quieting(model, 600), "trigger");
        });
    }

    /** Bind Event on a tag's count changing, the tag {@code poke}, after {@code after}'s {@code port}. */
    private static NodeModel bindTagChanged(
            CustomGraphModelImpl model, GameplayTag poke, NodeModel after, String port, float x) {
        NodeModel bind = GraphAuthoring.addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(x, 0));
        GraphAuthoring.setOption(bind, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        GraphAuthoring.setFilter(bind, "tag", poke.name());
        GraphAuthoring.wire(model, after, port, bind, "trigger");
        return bind;
    }

    /** A body's tags held where a graph's tag nodes and Bind Event find them. */
    private static void withAbilities(ESObject root) {
        root.addComponent(new AbilitySystemComponent());
    }

    private static AbilitySystemComponent abilities(StateTreeComponent component) {
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /** How many listen for tag changes on the body — a binding still there, or gone. */
    private static int listeners(StateTreeComponent component) {
        return abilities(component).tagListenerCount();
    }

    /**
     * Set Timer by Event on the graph's own custom event: a quarter second later the event runs, as a Blueprint task's timer
     * calls its own event — on the node's properties, its write read back: Count = Count + 1 there takes A on to B.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTimerSetByEventCallsTheGraphsOwnEvent(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase count =
                    variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel timer =
                    GraphAuthoring.addFunction(model, TimerLibrary.class, "setTimerByEvent", new Vector2f(300, 0));
            GraphAuthoring.wire(
                    model,
                    GraphAuthoring.addCreateEvent(model, "fire", new Vector2f(100, 250)),
                    "event",
                    timer,
                    "event");
            GraphAuthoring.setInputConstant(timer, "time", 0.25f);
            GraphAuthoring.setInputConstant(timer, "looping", false);
            GraphAuthoring.wire(model, enter, "next", timer, "trigger");
            NodeModel fire = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
            GraphAuthoring.setOption(fire, "name", "fire");
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 600));
            readInto(model, count, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, fire, "next", "Count", add, "out", 400);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> timed = withData(a.addTask(task("estest:timed")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        greaterThan(
                data, timed, "Count", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b), 0.5f);
        StateTreeComponent component = body(helper, 2, data, "estest:timed", graph);
        int[] tick = {0};
        int[] bAt = {-1};
        helper.onEachTick(() -> {
            tick[0]++;
            if (bAt[0] < 0 && heard(component.hostEntity()).contains("B 0")) {
                bAt[0] = tick[0];
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(bAt[0] > 0, "the timer's event counted, and A went on: " + heard(component.hostEntity()));
            helper.assertTrue(bAt[0] >= 5, "a quarter second on, not at once: tick " + bAt[0]);
        });
    }

    /** {@code transition} taken once {@code from}'s {@code property} is past {@code over}. */
    private static void greaterThan(
            StateTreeEditorData data,
            StateTreeEditorNode<?> from,
            String property,
            StateTreeEditorTransition transition,
            float over) {
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> check =
                transition.addCondition(new StateTreeCommonConditions.CompareFloat(
                        StateTreeCommonConditions.ComparisonOperator.GREATER, false));
        check.<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right = over;
        data.addPropertyBinding(from.id, property, check.id, "left");
    }

    /**
     * A condition's graph starts each test from scratch, its nodes' memory too: a Flip Flop whose first way answers false
     * answers false every time (Unreal's condition object is new for every evaluation), where the one remembering its side
     * would answer true at the second test. Beside it, the first way answering true passes at once.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aConditionsNodesRememberNothingFromOneTestToTheNext(GameTestHelper helper) {
        CompoundTag never = flipping(false);
        CompoundTag atOnce = flipping(true);
        StateTreeComponent kept = body(helper, 2, tickingInto("estest:flip"), "estest:flip", never);
        StateTreeComponent control = body(helper, 6, tickingInto("estest:flip"), "estest:flip", atOnce);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(control.hostEntity()).equals(List.of("A 0", "B 0")),
                        "its first way, at once: " + heard(control.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= 20, "a second"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(kept.hostEntity()).equals(List.of("A 0")),
                            "the first way every time: " + heard(kept.hostEntity()));
                    helper.assertTrue(Asked.of(kept.owner()) >= 10, "asked again and again: " + Asked.of(kept.owner()));
                })
                .thenSucceed();
    }

    /** Test Condition → counted → Flip Flop: its first way answers {@code first}, its second the other. */
    private static CompoundTag flipping(boolean first) {
        return nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            NodeModel test = GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f());
            NodeModel flip = GraphAuthoring.addNode(model, FlipFlopNode.class, new Vector2f(200, 0));
            GraphAuthoring.wire(model, askedOnce(model, test, "next", 100), "next", flip, "in");
            NodeModel onA = GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 0));
            GraphAuthoring.setInputConstant(onA, "returnValue", first);
            GraphAuthoring.wire(model, flip, "a", onA, "trigger");
            NodeModel onB =
                    GraphAuthoring.addNode(model, EsStateTreeNodes.ConditionReturn.class, new Vector2f(400, 200));
            GraphAuthoring.setInputConstant(onB, "returnValue", !first);
            GraphAuthoring.wire(model, flip, "b", onB, "trigger");
        });
    }

    /**
     * A consideration's graph starts each score from scratch, its nodes' memory too: a Flip Flop whose first way scores 0.2
     * scores 0.2 every time the root is selected again, so a Constant of 0.5 wins each time, where one remembering its side
     * would score 0.9 the second time (Unreal's consideration object is new for every evaluation).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aConsiderationsNodesRememberNothingFromOneScoreToTheNext(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.CONSIDERATION, model -> {
            NodeModel score = GraphAuthoring.addNode(model, EsStateTreeNodes.GetScore.class, new Vector2f());
            NodeModel flip = GraphAuthoring.addNode(model, FlipFlopNode.class, new Vector2f(200, 0));
            GraphAuthoring.wire(model, score, "next", flip, "in");
            NodeModel onA = GraphAuthoring.addNode(model, EsStateTreeNodes.ScoreReturn.class, new Vector2f(400, 0));
            GraphAuthoring.setInputConstant(onA, "returnValue", 0.2f);
            GraphAuthoring.wire(model, flip, "a", onA, "trigger");
            NodeModel onB = GraphAuthoring.addNode(model, EsStateTreeNodes.ScoreReturn.class, new Vector2f(400, 200));
            GraphAuthoring.setInputConstant(onB, "returnValue", 0.9f);
            GraphAuthoring.wire(model, flip, "b", onB, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState byGraph = root.addChildState("Graph");
        StateTreeGraphConsideration consideration = new StateTreeGraphConsideration();
        consideration.graph = AssetRef.of("estest:flip_score");
        withData(byGraph.addConsideration(consideration), graph);
        byGraph.addTask(new FloatProbe("graph"));
        StateTreeEditorState byJava = root.addChildState("Java");
        byJava.addConsideration(new StateTreeCommonConsiderations.Constant())
                .<StateTreeCommonConsiderations.Constant.Data>getInstanceData()
                .constant = 0.5f;
        byJava.addTask(new FloatProbe("java"));
        GameplayTag again = GameplayTag.of("estest.graph.again");
        byJava.addTransition(TransitionTrigger.ON_EVENT, again, TransitionType.GOTO_STATE, root).reactivateTargetState =
                ReactivateRule.FORCE_CHANGED;
        StateTreeComponent component = body(helper, 2, data, "estest:flip_score", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("java 0")),
                        "the Constant first: " + heard(component.hostEntity())))
                .thenExecute(() -> component.sendStateTreeEvent(again))
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).size() == 2, "selected again"))
                .thenExecute(() -> component.sendStateTreeEvent(again))
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).size() == 3, "and again"))
                .thenExecute(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("java 0", "java 0", "java 0")),
                        "the graph's first way every time: " + heard(component.hostEntity())))
                .thenSucceed();
    }

    /**
     * Finish Task(false) fails the state; a Finish Task left as placed succeeds it — Unreal's {@code bSucceeded = true}
     * default ({@code StateTreeTaskBlueprintBase.h:87}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void finishTaskFailsWhenToldAndSucceedsByDefault(GameTestHelper helper) {
        CompoundTag fails = finishing(false);
        CompoundTag placed = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel finish = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.TaskRun.class, "finishTask", new Vector2f(200, 0));
            GraphAuthoring.wire(model, enter, "next", finish, "trigger");
        });
        StateTreeComponent failing = body(helper, 2, endsInto(fails), "estest:ends", fails);
        StateTreeComponent byDefault = body(helper, 6, endsInto(placed), "estest:ends", placed);
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(failing.hostEntity()).equals(List.of("failed 0")),
                    "told it failed: " + heard(failing.hostEntity()));
            helper.assertTrue(
                    heard(byDefault.hostEntity()).equals(List.of("succeeded 0")),
                    "left as placed, it succeeded: " + heard(byDefault.hostEntity()));
        });
    }

    /** Root ▸ A ⟨the ending task⟩ → Succeeded ⟨a probe⟩ or Failed ⟨a probe⟩, as A ends. */
    private static StateTreeEditorData endsInto(CompoundTag graph) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:ends")), graph);
        StateTreeEditorState succeeded = root.addChildState("Succeeded");
        succeeded.addTask(new FloatProbe("succeeded"));
        StateTreeEditorState failed = root.addChildState("Failed");
        failed.addTask(new FloatProbe("failed"));
        a.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, succeeded);
        a.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, failed);
        return data;
    }

    /**
     * Tag variables are the tree's tag types: a Gameplay Tag Input bound from a tree parameter is the tag the graph sends,
     * which the tree's transition waits for; a Tag Container Input and a Tag Query Input, each copied to an Output, reach
     * their probes whole.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void tagVariablesAreTheTreesTagTypes(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase wanted =
                    tagVariable(model, "Wanted", EsTagTypeHandles.TAG, StateTreeProperty.Usage.INPUT);
            VariableDeclarationModelBase given =
                    tagVariable(model, "Given", EsTagTypeHandles.TAG_CONTAINER, StateTreeProperty.Usage.INPUT);
            VariableDeclarationModelBase query =
                    tagVariable(model, "Query", EsTagTypeHandles.TAG_QUERY, StateTreeProperty.Usage.INPUT);
            tagVariable(model, "Same", EsTagTypeHandles.TAG_CONTAINER, StateTreeProperty.Usage.OUTPUT);
            tagVariable(model, "SameQuery", EsTagTypeHandles.TAG_QUERY, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel same = set(model, enter, "next", "Same", given, 300);
            NodeModel sameQuery = set(model, same, "next", "SameQuery", query, 500);
            NodeModel send = GraphAuthoring.addFunction(
                    model, StateTreeGraphNodeRun.class, "stateTreeSendEvent", new Vector2f(700, 0));
            readInto(model, wanted, send, "tag", 700);
            GraphAuthoring.wire(model, sameQuery, "next", send, "trigger");
        });
        StateTreeEditorData data = tree();
        data.rootParameters.add("Tag", GameplayTag.class).set("Tag", GameplayTag.of("estest.graph.tagged"));
        data.rootParameters
                .add("Tags", GameplayTagContainer.class)
                .set("Tags", GameplayTagContainer.parse("estest.graph.one, estest.graph.two"));
        data.rootParameters
                .add("Query", GameplayTagQuery.class)
                .set("Query", GameplayTagQuery.parse("all(estest.graph.one, estest.graph.two)"));
        StateTreeEditorState p = data.addSubTree("Root").addChildState("P");
        StateTreeEditorNode<StateTreeGraphTask> tagger = withData(p.addTask(task("estest:tagger")), graph);
        StateTreeEditorState a = p.addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = p.addChildState("B");
        StateTreeEditorNode<TagsProbe> probe = b.addTask(new TagsProbe());
        StateTreeEditorNode<QueryProbe> queryProbe = b.addTask(new QueryProbe());
        data.addPropertyBinding(data.rootParametersId, "Tag", tagger.id, "Wanted");
        data.addPropertyBinding(data.rootParametersId, "Tags", tagger.id, "Given");
        data.addPropertyBinding(data.rootParametersId, "Query", tagger.id, "Query");
        data.addPropertyBinding(tagger.id, "Same", probe.id, "tags");
        data.addPropertyBinding(tagger.id, "SameQuery", queryProbe.id, "query");
        a.addTransition(
                TransitionTrigger.ON_EVENT, GameplayTag.of("estest.graph.tagged"), TransitionType.GOTO_STATE, b);
        StateTreeComponent component = body(helper, 2, data, "estest:tagger", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity())
                        .equals(List.of(
                                "A 0",
                                "tags estest.graph.one, estest.graph.two",
                                "query all(estest.graph.one, estest.graph.two)")),
                "the tag sent, and the tags and the query handed on: " + heard(component.hostEntity())));
    }

    /** A variable of one of the tag handles — text in the graph. */
    private static VariableDeclarationModelBase tagVariable(
            CustomGraphModelImpl model, String name, TypeHandle handle, StateTreeProperty.Usage usage) {
        VariableDeclarationModelBase declaration = variable(model, name, String.class, "", usage);
        declaration.setDataTypeHandle(handle);
        return declaration;
    }

    /** Tick's Delta Time is the tick's: A goes to B once the Delta its task wrote is between 0.04 and 0.06 (a tick is 0.05). */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void tickIsHandedTheTimeSinceTheLast(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Delta", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.TaskTick.class, new Vector2f());
            set(model, tick, "next", "Delta", tick, "deltaTime", 300);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> clock = withData(a.addTask(task("estest:clock")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorTransition toB = a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b);
        greaterThan(data, clock, "Delta", toB, 0.04f);
        // and not a whole tick counted as a second
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> under = toB.addCondition(
                new StateTreeCommonConditions.CompareFloat(StateTreeCommonConditions.ComparisonOperator.LESS, false));
        under.<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right = 0.06f;
        data.addPropertyBinding(clock.id, "Delta", under.id, "left");
        StateTreeComponent component = body(helper, 2, data, "estest:clock", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                "its Tick wrote the tick's time: " + heard(component.hostEntity())));
    }

    /**
     * Enter State's Current Run Status and Priority are its transition's: B entered as A succeeded is told Succeeded — and
     * Normal, whatever the transition's priority, as Unreal gives a completion transition none
     * ({@code StateTreeExecutionContext.cpp:6271-6275}); entered by a High event transition while A runs, Running and High.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void enterStateIsToldItsTransitionsStatusAndPriority(GameTestHelper helper) {
        CompoundTag teller = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(
                    model,
                    "Status",
                    StateTreeRunStatus.class,
                    StateTreeRunStatus.UNSET,
                    StateTreeProperty.Usage.OUTPUT);
            variable(
                    model,
                    "Priority",
                    TransitionPriority.class,
                    TransitionPriority.NONE,
                    StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel status = set(model, enter, "next", "Status", enter, "currentRunStatus", 300);
            set(model, status, "next", "Priority", enter, "priority", 500);
        });
        CompoundTag succeeds = finishing(true);
        GameplayTag go = GameplayTag.of("estest.graph.go");
        StateTreeComponent completed = body(
                helper,
                2,
                toldInto(teller, succeeds, TransitionTrigger.ON_STATE_SUCCEEDED, null),
                "estest:ends",
                succeeds,
                "estest:teller",
                teller);
        StateTreeComponent sent =
                body(helper, 6, toldInto(teller, null, TransitionTrigger.ON_EVENT, go), "estest:teller", teller);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(completed.hostEntity()).equals(List.of("status SUCCEEDED", "priority NORMAL")),
                        "entered as A succeeded: " + heard(completed.hostEntity())))
                .thenWaitUntil(() -> helper.assertTrue(heard(sent.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenExecute(() -> sent.sendStateTreeEvent(go))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(sent.hostEntity()).equals(List.of("A 0", "status RUNNING", "priority HIGH")),
                        "entered by the High event transition: " + heard(sent.hostEntity())))
                .thenSucceed();
    }

    /**
     * Root ▸ A ⟨{@code ends}, or a probe⟩ → B ⟨the teller⟩ ▸ B1 ⟨probes of its Status and Priority⟩, by a High transition
     * of {@code trigger}.
     */
    private static StateTreeEditorData toldInto(
            CompoundTag teller, @Nullable CompoundTag ends, int trigger, @Nullable GameplayTag event) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        if (ends != null) {
            withData(a.addTask(task("estest:ends")), ends);
        } else {
            a.addTask(new FloatProbe("A"));
        }
        StateTreeEditorState b = root.addChildState("B");
        StateTreeEditorNode<StateTreeGraphTask> told = withData(b.addTask(task("estest:teller")), teller);
        StateTreeEditorState b1 = b.addChildState("B1");
        StateTreeEditorNode<StatusProbe> status = b1.addTask(new StatusProbe());
        StateTreeEditorNode<PriorityProbe> priority = b1.addTask(new PriorityProbe());
        data.addPropertyBinding(told.id, "Status", status.id, "status");
        data.addPropertyBinding(told.id, "Priority", priority.id, "priority");
        a.addTransition(trigger, event, TransitionType.GOTO_STATE, b).priority = TransitionPriority.HIGH;
        return data;
    }

    /**
     * An evaluator's Tree Stop runs as its tree stops; and, not Unreal's, the waits its Tree Start began go with it — beside
     * it, the same graph in a tree left running has its wait go off.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void anEvaluatorsTreeStopRunsAndItsWaitsGoWithIt(GameTestHelper helper) {
        CompoundTag stopper = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            NodeModel stop = GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStop.class, new Vector2f());
            GraphAuthoring.wire(model, stop, "next", quieting(model, 300), "trigger");
        });
        CompoundTag sleeper = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            NodeModel start = GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStart.class, new Vector2f());
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(wait, "duration", 0.5f);
            GraphAuthoring.wire(model, start, "next", wait, "trigger");
            GraphAuthoring.wire(model, wait, "completed", quieting(model, 400), "trigger");
        });
        StateTreeComponent stopped = body(helper, 2, evaluated(stopper), "estest:evaluated", stopper);
        StateTreeComponent sleeping = body(helper, 6, evaluated(sleeper), "estest:evaluated", sleeper);
        StateTreeComponent running = body(helper, 10, evaluated(sleeper), "estest:evaluated", sleeper);
        int[] tick = {0};
        helper.onEachTick(() -> tick[0]++);
        int[] stoppedAt = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(stopped.hostEntity()).size() == 1
                                && heard(sleeping.hostEntity()).size() == 1
                                && heard(running.hostEntity()).size() == 1,
                        "all in A"))
                .thenExecute(() -> {
                    stoppedAt[0] = tick[0];
                    stopped.stopLogic("estest");
                    sleeping.stopLogic("estest");
                    helper.assertTrue(!stopped.startsLogicAutomatically(), "Tree Stop ran as the tree stopped");
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(!running.startsLogicAutomatically(), "the running one's wait went off"))
                .thenWaitUntil(() -> helper.assertTrue(tick[0] >= stoppedAt[0] + 20, "well past it"))
                .thenExecute(() -> helper.assertTrue(
                        sleeping.startsLogicAutomatically(), "the stopped one's wait went with its tree"))
                .thenSucceed();
    }

    /** The body's state tree component told not to start by itself — something a test can see happen. */
    private static NodeModel quieting(CustomGraphModelImpl model, float x) {
        NodeModel quiet = GraphAuthoring.addFunction(
                model, StateTreeComponent.class, "setStartLogicAutomatically", new Vector2f(x, 0));
        GraphAuthoring.setInputConstant(quiet, "startLogicAutomatically", false);
        return quiet;
    }

    /** The evaluator graph {@code estest:evaluated}, and Root ▸ A ⟨a probe⟩. */
    private static StateTreeEditorData evaluated(CompoundTag graph) {
        StateTreeEditorData data = tree();
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = AssetRef.of("estest:evaluated");
        withData(data.addEvaluator(evaluator), graph);
        data.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        return data;
    }

    /**
     * A global task's graph ticks with its tree — and goes on ticking after a transition to another root, whose data it is
     * handed afresh without being entered again (Unreal's object made then is still ticked, {@code
     * StateTreeExecutionContext.cpp:2502-2546}): Ticks counts past 3 in Root's A, and again, from nothing, in Other's O.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void aGlobalTaskGraphTicksOnAfterAnotherRootIsTaken(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase ticks =
                    variable(model, "Ticks", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.TaskTick.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            readInto(model, ticks, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, tick, "next", "Ticks", add, "out", 400);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> counter = withData(data.addGlobalTask(task("estest:counter")), graph);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState other = data.addSubTree("Other");
        StateTreeEditorState o = other.addChildState("O");
        o.addTask(new FloatProbe("O"));
        StateTreeEditorState p = other.addChildState("P");
        p.addTask(new FloatProbe("P"));
        greaterThan(
                data, counter, "Ticks", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, o), 3);
        greaterThan(
                data, counter, "Ticks", o.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, p), 3);
        StateTreeComponent component = body(helper, 2, data, "estest:counter", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("A 0", "O 0", "P 0")),
                "counted past 3 in each root: " + heard(component.hostEntity())));
    }

    /**
     * ⚠️ Not Unreal's (doc 52 §4.6): a global task's and an evaluator's graphs let go of what they started when a transition
     * to another root gives their data the tree's defaults again — each set a looping timer as it began, and neither is
     * left once Other is taken (Unreal's dropped objects run on until they are collected).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGlobalNodesWaitsGoWhenAnotherRootIsTaken(GameTestHelper helper) {
        CompoundTag task = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> loopingTimer(
                        model,
                        GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f()),
                        "next",
                        300));
        CompoundTag evaluator = nodeGraph(
                StateTreeNodeTypes.Kind.EVALUATOR,
                model -> loopingTimer(
                        model,
                        GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStart.class, new Vector2f()),
                        "next",
                        300));
        StateTreeEditorData data = tree();
        withData(data.addGlobalTask(task("estest:looping")), task);
        StateTreeGraphEvaluator looping = new StateTreeGraphEvaluator();
        looping.graph = AssetRef.of("estest:evaluated");
        withData(data.addEvaluator(looping), evaluator);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState o = data.addSubTree("Other").addChildState("O");
        o.addTask(new FloatProbe("O"));
        GameplayTag other = GameplayTag.of("estest.graph.other");
        a.addTransition(TransitionTrigger.ON_EVENT, other, TransitionType.GOTO_STATE, o);
        StateTreeComponent component = body(helper, 2, data, "estest:looping", task, "estest:evaluated", evaluator);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            component.timers().size() == 2,
                            "a timer each: " + component.timers().size());
                    component.sendStateTreeEvent(other);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0", "O 0")),
                        "in O: " + heard(component.hostEntity())))
                .thenExecute(() -> helper.assertTrue(
                        component.timers().size() == 0,
                        "both let go with their data: " + component.timers().size()))
                .thenSucceed();
    }

    /**
     * An evaluator's Tree Stop runs on data the tree gave its defaults again before any Tick made its run there: the tree
     * stopped by O's task in the tick a transition to another root took it there (Unreal calls TreeStop on the object made
     * then, {@code StateTreeEvaluatorBlueprintBase.cpp:33-41}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEvaluatorsTreeStopRunsOnDataGivenItsDefaultsAgain(GameTestHelper helper) {
        CompoundTag stopper = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            NodeModel stop = GraphAuthoring.addNode(model, EsStateTreeNodes.TreeStop.class, new Vector2f());
            GraphAuthoring.wire(model, stop, "next", quieting(model, 300), "trigger");
        });
        CompoundTag stopping = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel stop =
                    GraphAuthoring.addFunction(model, StateTreeComponent.class, "stopLogic", new Vector2f(300, 0));
            GraphAuthoring.setInputConstant(stop, "reason", "estest");
            GraphAuthoring.wire(model, enter, "next", stop, "trigger");
        });
        StateTreeEditorData data = evaluated(stopper);
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        StateTreeEditorState o = data.addSubTree("Other").addChildState("O");
        withData(o.addTask(task("estest:stopping")), stopping);
        GameplayTag other = GameplayTag.of("estest.graph.other");
        a.addTransition(TransitionTrigger.ON_EVENT, other, TransitionType.GOTO_STATE, o);
        StateTreeComponent component = body(helper, 2, data, "estest:evaluated", stopper, "estest:stopping", stopping);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenExecute(() -> component.sendStateTreeEvent(other))
                .thenWaitUntil(() -> helper.assertTrue(!component.isRunning(), "O stopped the tree"))
                .thenExecute(() -> helper.assertTrue(!component.startsLogicAutomatically(), "its Tree Stop ran"))
                .thenSucceed();
    }

    /**
     * Set Timer by Event — looping, ten seconds — after {@code after}'s {@code port}, on the graph's own event, which does
     * nothing: a timer a test can count.
     */
    private static NodeModel loopingTimer(CustomGraphModelImpl model, NodeModel after, String port, float x) {
        NodeModel timer = GraphAuthoring.addFunction(model, TimerLibrary.class, "setTimerByEvent", new Vector2f(x, 0));
        GraphAuthoring.wire(
                model,
                GraphAuthoring.addCreateEvent(model, "idle", new Vector2f(x - 200, 250)),
                "event",
                timer,
                "event");
        GraphAuthoring.setInputConstant(timer, "time", 10f);
        GraphAuthoring.setInputConstant(timer, "looping", true);
        GraphAuthoring.wire(model, after, port, timer, "trigger");
        NodeModel idle = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(idle, "name", "idle");
        return timer;
    }

    /**
     * A question with no answer is no: a Test Condition that reaches no Return, and a condition graph with no Test Condition,
     * are false; a Get Score that reaches no Return scores 0, under a Constant of 0.1 (Unreal's unimplemented answers).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aQuestionWithNoAnswerIsNo(GameTestHelper helper) {
        CompoundTag silent = nodeGraph(
                StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f()));
        CompoundTag entryless = nodeGraph(
                StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, AddNode.class, new Vector2f()));
        CompoundTag scoreless = nodeGraph(
                StateTreeNodeTypes.Kind.CONSIDERATION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.GetScore.class, new Vector2f()));
        StateTreeComponent quiet = body(helper, 2, guardedBy(), "estest:guard", silent);
        StateTreeComponent empty = body(helper, 6, guardedBy(), "estest:guard", entryless);
        StateTreeEditorData utility = tree();
        StateTreeEditorState root = utility.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState byGraph = root.addChildState("Graph");
        StateTreeGraphConsideration consideration = new StateTreeGraphConsideration();
        consideration.graph = AssetRef.of("estest:score");
        withData(byGraph.addConsideration(consideration), scoreless);
        byGraph.addTask(new FloatProbe("graph"));
        StateTreeEditorState byJava = root.addChildState("Java");
        byJava.addConsideration(new StateTreeCommonConsiderations.Constant())
                .<StateTreeCommonConsiderations.Constant.Data>getInstanceData()
                .constant = 0.1f;
        byJava.addTask(new FloatProbe("java"));
        StateTreeComponent scored = body(helper, 10, utility, "estest:score", scoreless);
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(quiet.hostEntity()).equals(List.of("B 0")), "no Return: " + heard(quiet.hostEntity()));
            helper.assertTrue(
                    heard(empty.hostEntity()).equals(List.of("B 0")),
                    "no Test Condition: " + heard(empty.hostEntity()));
            helper.assertTrue(
                    heard(scored.hostEntity()).equals(List.of("java 0")), "no score, 0: " + heard(scored.hostEntity()));
        });
    }

    /** Root ▸ A ⟨if the condition graph {@code estest:guard} says so⟩, B. */
    private static StateTreeEditorData guardedBy() {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = AssetRef.of("estest:guard");
        a.addEnterCondition(condition);
        a.addTask(new FloatProbe("A"));
        root.addChildState("B").addTask(new FloatProbe("B"));
        return data;
    }

    /**
     * A graph whose settings say a re-selection that keeps its state is no state change: Enter State does not run again
     * (Count stays 1), where by default it does (the Count test above counts to 2).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGraphSettingNoStateChangeOnReselectIsNotEnteredAgain(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase count =
                            variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
                    NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
                    NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
                    readInto(model, count, add, PortIds.in(1), 0);
                    GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
                    set(model, enter, "next", "Count", add, "out", 400);
                },
                settings -> settings.shouldStateChangeOnReselect = false);
        StateTreeComponent kept = body(helper, 2, counting(graph, ReactivateRule.DEFAULT), "estest:count", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 1, "entered once"))
                .thenExecute(() -> kept.sendStateTreeEvent(GameplayTag.of("estest.graph.again")))
                .thenWaitUntil(() -> helper.assertTrue(heard(kept.hostEntity()).size() == 2, "selected again"))
                .thenExecute(() -> helper.assertTrue(
                        heard(kept.hostEntity()).equals(List.of("count 1", "count 1")),
                        "not entered again: " + heard(kept.hostEntity())))
                .thenSucceed();
    }

    /**
     * A graph whose settings say its bindings are not copied before Tick reads, at Tick, what its Input was as it was
     * entered: an evaluator's count past 3 reaches the follower's Seen where the bindings are copied, never where not — its
     * Tick running all the same, its own count past 10 taking it to C instead.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGraphSettingNoCopyOnTickKeepsWhatItWasHanded(GameTestHelper helper) {
        CompoundTag ticker = nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            VariableDeclarationModelBase ticks =
                    variable(model, "Ticks", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.EvaluatorTick.class, new Vector2f());
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 200));
            readInto(model, ticks, add, PortIds.in(1), 0);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, tick, "next", "Ticks", add, "out", 400);
        });
        CompoundTag copying = following(true);
        CompoundTag keeping = following(false);
        StateTreeComponent copied =
                body(helper, 2, followed(ticker, copying), "estest:ticker", ticker, "estest:follower", copying);
        StateTreeComponent kept =
                body(helper, 6, followed(ticker, keeping), "estest:ticker", ticker, "estest:follower", keeping);
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(copied.hostEntity()).equals(List.of("A 0", "B 0")),
                    "copied before each Tick, Seen went past 3: " + heard(copied.hostEntity()));
            helper.assertTrue(
                    heard(kept.hostEntity()).equals(List.of("A 0", "C 0")),
                    "not copied, Seen stayed what it was while its Tick counted on: " + heard(kept.hostEntity()));
        });
    }

    /** Tick → Seen = In → Ticks = Ticks + 1; its bindings copied before Tick as {@code copy} says. */
    private static CompoundTag following(boolean copy) {
        return nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase in =
                            variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
                    variable(model, "Seen", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
                    VariableDeclarationModelBase ticks =
                            variable(model, "Ticks", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
                    NodeModel tick = GraphAuthoring.addNode(model, EsStateTreeNodes.TaskTick.class, new Vector2f());
                    NodeModel seen = set(model, tick, "next", "Seen", in, 300);
                    NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(400, 200));
                    readInto(model, ticks, add, PortIds.in(1), 300);
                    GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
                    set(model, seen, "next", "Ticks", add, "out", 600);
                },
                settings -> settings.shouldCopyBoundPropertiesOnTick = copy);
    }

    /** The ticker's Ticks into the follower's In; A ⟨the follower⟩ → B once its Seen is past 3, else C past 10 Ticks. */
    private static StateTreeEditorData followed(CompoundTag ticker, CompoundTag follower) {
        StateTreeEditorData data = tree();
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = AssetRef.of("estest:ticker");
        StateTreeEditorNode<StateTreeGraphEvaluator> counting = withData(data.addEvaluator(evaluator), ticker);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> following = withData(a.addTask(task("estest:follower")), follower);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorState c = root.addChildState("C");
        c.addTask(new FloatProbe("C"));
        data.addPropertyBinding(counting.id, "Ticks", following.id, "In");
        greaterThan(
                data, following, "Seen", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b), 3);
        greaterThan(
                data, following, "Ticks", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, c), 10);
        return data;
    }

    /**
     * A node of a graph that cannot run says why as its tree compiles — validated and compiled as the editor and the runtime
     * do: no graph set, a graph not found, a graph of another kind (Unreal's wrapper compile messages); never only that its
     * data's layout cannot be told.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aGraphNodeThatCannotRunSaysWhy(GameTestHelper helper) {
        CompoundTag condition = nodeGraph(
                StateTreeNodeTypes.Kind.CONDITION,
                model -> GraphAuthoring.addNode(model, EsStateTreeNodes.TestCondition.class, new Vector2f()));
        StateTreeEditorData data = tree();
        data.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        // the library on this side, as the compiler and the editor ask it
        body(helper, 2, data, "estest:condition", condition);
        for (List<String> refAndSaid : List.of(
                List.of("", "No graph is set: the node does nothing."),
                List.of("estest:missing", "The graph 'estest:missing' cannot be found."),
                List.of("estest:condition", "The graph 'estest:condition' is a CONDITION graph, not a TASK one."))) {
            StateTreeEditorData using = tree();
            using.addSubTree("Root").addChildState("A").addTask(task(refAndSaid.get(0)));
            String said = compileLog(using);
            helper.assertTrue(
                    said.contains(refAndSaid.get(1)) && !said.contains("layout cannot be told"),
                    "'" + refAndSaid.get(0) + "': " + said);
        }
        helper.succeed();
    }

    /** What compiling {@code data} says, validated first as the editor and the runtime do — failing it must. */
    private static String compileLog(StateTreeEditorData data) {
        StateTreeEditorValidation.validate(data);
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        return new StateTreeCompiler(log).compile(data) == null ? log.toString() : "compiled: " + log;
    }

    /**
     * A Context variable of any component — the component variable a graph's blackboard offers — is not looked for on the
     * owner, which has many: its tree does not compile until it is bound, as Unreal's Context property that matches nothing.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aContextVariableOfAnyComponentMustBeBound(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Any", ESComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
        });
        StateTreeEditorData idle = tree();
        idle.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        // the library on this side, as the compiler and the editor ask it
        body(helper, 2, idle, "estest:any", graph);
        StateTreeEditorData using = tree();
        withData(using.addSubTree("Root").addChildState("A").addTask(task("estest:any")), graph);
        String said = compileLog(using);
        helper.assertTrue(said.contains("Could not find matching Context object for Context property 'Any'"), said);
        helper.succeed();
    }

    /**
     * A tree parameter pointing into the body, set on its component once the component sees its tree: the next start hands
     * the tree the new object; cleared, nothing. And a copy of the body's prefab beside it (a duplicate) has the copy's
     * references re-pointed at its own objects.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void objectAndComponentParametersFollowTheirComponent(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Thing", ESObject.class);
        data.rootParameters.add("Part", StateTreeComponent.class);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<PartProbe> part = a.addTask(new PartProbe());
        StateTreeEditorNode<ThingProbe> thing = a.addTask(new ThingProbe());
        data.addPropertyBinding(data.rootParametersId, "Part", part.id, "part");
        data.addPropertyBinding(data.rootParametersId, "Thing", thing.id, "thing");
        StateTreeComponent component = body(helper, 2, library(data, Map.of()), root -> {
            ESObject left = new ESObject("Left");
            root.addChild(left);
            left.addComponent(spare());
            ESObject right = new ESObject("Right");
            root.addChild(right);
            right.addComponent(spare());
        });
        Entity entity = component.hostEntity();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(entity).equals(List.of("part null", "thing null")), "nothing set: " + heard(entity)))
                .thenExecute(() -> {
                    ESObject root = component.owner();
                    helper.assertTrue(component.setParameterOverride("Thing", child(root, "Right")), "an object taken");
                    helper.assertTrue(
                            component.setParameterOverride(
                                    "Part", child(root, "Left").getComponent(StateTreeComponent.class)),
                            "a component taken");
                    helper.assertTrue(
                            !component.setParameterOverride("Part", child(root, "Left")),
                            "an object refused where a component is wanted");
                    component.restartLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(entity).size() == 4, "started again: " + heard(entity)))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard(entity).subList(2, 4).equals(List.of("part Left", "thing Right")),
                            "what it was set to: " + heard(entity));
                    // a duplicate of the prefab beside it: its references are to its own objects
                    ESObject copy = component.owner().copyWithNewIds();
                    StateTreeComponent copied = copy.getComponent(StateTreeComponent.class);
                    ESComponent copiedPart = null;
                    for (StateTreePropertyBag.Entry override : copied.parameterOverrides()) {
                        if (override.value() instanceof ESComponentRef ref) {
                            copiedPart = ref.resolve(copy);
                        }
                    }
                    helper.assertTrue(
                            copiedPart != null && copiedPart.owner() == child(copy, "Left"),
                            "the copy's Part is the copy's Left's");
                    component.clearParameterOverride("Thing");
                    component.restartLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(entity).size() == 6, "started again: " + heard(entity)))
                .thenExecute(() -> helper.assertTrue(
                        heard(entity).subList(4, 6).equals(List.of("part Left", "thing null")),
                        "Thing cleared, Part kept: " + heard(entity)))
                .thenSucceed();
    }

    /**
     * The tree's object and component parameters set to an object and a component of another body: kept as themselves — a
     * reference into this body's prefab would find nothing — and handed to the tree at its next start (Unreal's object
     * parameter points at any object).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void objectAndComponentParametersElsewhereAreKeptAsThemselves(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Thing", ESObject.class);
        data.rootParameters.add("Part", StateTreeComponent.class);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<PartProbe> part = a.addTask(new PartProbe());
        StateTreeEditorNode<ThingProbe> thing = a.addTask(new ThingProbe());
        data.addPropertyBinding(data.rootParametersId, "Part", part.id, "part");
        data.addPropertyBinding(data.rootParametersId, "Thing", thing.id, "thing");
        StateTreeComponent component = body(helper, 2, library(data, Map.of()), root -> {});
        StateTreeComponent another = body(helper, 6, library(data, Map.of()), root -> {
            ESObject marker = new ESObject("Marker");
            root.addChild(marker);
            marker.addComponent(spare());
        });
        Entity entity = component.hostEntity();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(entity).equals(List.of("part null", "thing null")), "nothing set: " + heard(entity)))
                .thenExecute(() -> {
                    ESObject marker = child(another.owner(), "Marker");
                    StateTreeComponent markerPart = marker.getComponent(StateTreeComponent.class);
                    helper.assertTrue(component.setParameterOverride("Thing", marker), "another body's object taken");
                    helper.assertTrue(component.setParameterOverride("Part", markerPart), "and its component");
                    List<Object> kept = new ArrayList<>();
                    for (StateTreePropertyBag.Entry override : component.parameterOverrides()) {
                        kept.add(override.value());
                    }
                    helper.assertTrue(
                            kept.contains(marker) && kept.contains(markerPart), "kept as themselves: " + kept);
                    component.restartLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(heard(entity).size() == 4, "started again: " + heard(entity)))
                .thenExecute(() -> helper.assertTrue(
                        heard(entity).subList(2, 4).equals(List.of("part Marker", "thing Marker")),
                        "what it was set to: " + heard(entity)))
                .thenSucceed();
    }

    /** {@code root}'s child named {@code name}. */
    private static ESObject child(ESObject root, String name) {
        for (ESObject child : root.childObjects()) {
            if (name.equals(child.name())) {
                return child;
            }
        }
        throw new IllegalStateException("no child " + name);
    }

    /**
     * ⚠️ Not Unreal's (doc 52 §4.1.1, ruling 1): a component Context variable whose component the body does not have stops
     * the tree from starting, as a Java node's missing external data does; one bound to a tree parameter is handed what is
     * bound — another component than the owner's own.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aComponentContextVariableIsFoundOrBound(GameTestHelper helper) {
        CompoundTag needy = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "Source", PerceptionStimuliSourceComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
        });
        StateTreeEditorData missing = tree();
        withData(missing.addSubTree("Root").addChildState("A").addTask(task("estest:needy")), needy);
        StateTreeComponent stuck = body(helper, 2, missing, "estest:needy", needy);
        // said as the body first starts it, and at every later try
        StateTreeLogWatch.expect(
                stuck.hostEntity(),
                "Could not find required component PerceptionStimuliSourceComponent",
                "Missing external data requirements");

        CompoundTag finder = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase tree =
                    variable(model, "Tree", StateTreeComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            variable(model, "Found", StateTreeComponent.class, null, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Found", tree, 300);
        });
        StateTreeEditorData bound = tree();
        bound.rootParameters.add("Part", StateTreeComponent.class);
        StateTreeEditorState a = bound.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> finding = withData(a.addTask(task("estest:finder")), finder);
        StateTreeEditorNode<PartProbe> probe = a.addChildState("A1").addTask(new PartProbe());
        bound.addPropertyBinding(bound.rootParametersId, "Part", finding.id, "Tree");
        bound.addPropertyBinding(finding.id, "Found", probe.id, "part");
        StateTreeComponent handed = body(helper, 6, library(bound, Map.of("estest:finder", finder)), root -> {
            ESObject spareOne = new ESObject("Spare");
            root.addChild(spareOne);
            StateTreeComponent spare = spare();
            spareOne.addComponent(spare);
            ((StateTreeComponent) root.components().getFirst()).setParameterOverride("Part", spare);
        });
        helper.runAfterDelay(20, () -> {
            // compiled, and stopped where the components are looked for — not a tree that failed for another reason
            helper.assertTrue(
                    stuck.runningTree() != null && !stuck.isRunning(),
                    "without the component, the tree compiled and did not start");
            helper.assertTrue(
                    heard(handed.hostEntity()).equals(List.of("part Spare")),
                    "bound, what was bound: " + heard(handed.hostEntity()));
            helper.succeed();
        });
    }

    /**
     * What a node's properties are called: a graph variable's name, its {@code .} {@code [} {@code ]} — which a binding path
     * cannot hold — each {@code _}, and one whose name another has, upper or lower case, numbered (Unreal's property bag,
     * {@code PropertyBag.cpp:3515-3534}).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aGraphVariablesPropertyNameIsOneAPathCanHold(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            variable(model, "a.b[0]", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            variable(model, "Speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
            variable(model, "speed", float.class, 0f, StateTreeProperty.Usage.PARAMETER);
        });
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(graph);
        helper.assertTrue(signature != null, "the graph reads");
        List<String> properties = new ArrayList<>();
        for (StateTreeGraphSignature.Variable variable : signature.variables()) {
            properties.add(variable.property());
        }
        helper.assertTrue(properties.equals(List.of("a_b_0_", "Speed", "speed_1")), "the properties: " + properties);
        helper.succeed();
    }

    /**
     * A graph variable renamed in its asset: the tree's binding to it follows by the variable's id when the tree is next
     * checked — the asset read again, as it would be after a save — and the value still flows (doc 52 §4.2, deviation ①).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRenamedGraphVariableKeepsItsBinding(GameTestHelper helper) {
        CompoundTag before = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase in = variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
            variable(model, "Out", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            set(model, enter, "next", "Out", in, 300);
        });
        CompoundTag after = renamed(before, "In", "Speed");
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", float.class).set("Value", 21f);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> copy = withData(a.addTask(task("estest:renamed")), before);
        StateTreeEditorNode<FloatProbe> probe = a.addChildState("A1").addTask(new FloatProbe("seen"));
        data.addPropertyBinding(data.rootParametersId, "Value", copy.id, "In");
        data.addPropertyBinding(copy.id, "Out", probe.id, "value");
        // checked as the editor checks a tree it opens or saves — the ids of what the bindings name taken down —
        // against the
        // graph as it was; then against the graph saved after the rename
        StateTreeEditorData nothing = tree();
        nothing.addSubTree("Root").addChildState("Idle").addTask(new FloatProbe("idle"));
        body(helper, 10, nothing, "estest:renamed", before);
        StateTreeEditorValidation.validate(data);
        body(helper, 6, nothing, "estest:renamed", after);
        StateTreeEditorValidation.validate(data);
        String target = "";
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (copy.id.equals(binding.targetPath().structId())) {
                target = binding.targetPath().segments().getFirst().name();
            }
        }
        helper.assertTrue("Speed".equals(target), "the binding follows the variable: " + target);
        helper.assertTrue(copy.<StateTreePropertyBag>getInstanceData().has("Speed"), "and the node's property too");
        StateTreeComponent component = body(helper, 2, data, "estest:renamed", after);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).equals(List.of("seen 21")),
                "the value through the renamed variable: " + heard(component.hostEntity())));
    }

    /** {@code payload} saved again with its variable {@code from} called {@code to} — the same variable, its id kept. */
    private static CompoundTag renamed(CompoundTag payload, String from, String to) {
        EsStateTreeNodeGraph graph =
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get();
        graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), StateTreeNodeGraphCodec.graphOf(payload));
        for (VariableDeclarationModelBase declaration : graph.graphModel.getGraphVariableModels()) {
            if (declaration != null && from.equals(declaration.getName())) {
                declaration.setName(to);
            }
        }
        return StateTreeNodeGraphCodec.write(
                graph.graphModel.serializeNBT(Platform.getFrozenRegistry()),
                StateTreeNodeGraphCodec.settingsOf(payload));
    }

    /**
     * A tree's file keeps of a node written as a graph only what differs from its graph's defaults — the values an author
     * changed, and whether it counts towards its state's completion where that is not the graph's — so a tree read after the
     * graph's defaults changed has the new ones wherever no author changed them (doc 52 §4.6 ①): Unreal's asset keeps a
     * Blueprint node's object as its difference from its class defaults, the switch with it, which lives on that object
     * ({@code StateTreeEditorNodeUtils.cpp:64-93}). An item, which a copy makes a new object of, is told the same by value.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aTreeReadAfterItsGraphChangedHasTheNewDefaults(GameTestHelper helper) {
        StateTreeEditorData idle = tree();
        idle.addSubTree("Root").addChildState("Idle").addTask(new FloatProbe("idle"));
        CompoundTag graph = defaults(2f, 3f, Items.STICK, false);
        body(helper, 2, idle, "estest:defaults", graph);
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> untouched =
                a.addTask(StateTreeGraphTask.of(AssetRef.of("estest:defaults")));
        StateTreeEditorNode<StateTreeGraphTask> changed =
                a.addTask(StateTreeGraphTask.of(AssetRef.of("estest:defaults")));
        changed.<StateTreePropertyBag>getInstanceData().set("Height", 9f);
        // the same item, more of it: the count is the author's too
        changed.<StateTreePropertyBag>getInstanceData().set("Held", new ItemStack(Items.STICK, 5));
        changed.getNode().consideredForCompletion = true;
        CompoundTag saved = StateTreeCodec.write(data);
        List<CompoundTag> tasks = tasksSaved(saved);
        helper.assertTrue(
                !tasks.get(0).contains("data") && !tasks.get(0).contains("completion"),
                "nothing of the untouched node's own: " + tasks.get(0));
        helper.assertTrue(
                keptValues(tasks.get(1)).equals(List.of("Height", "Held"))
                        && tasks.get(1).getBoolean("completion"),
                "of the changed node, its Height, its five sticks and its switch: " + tasks.get(1));
        helper.assertTrue(untouched.getNode().graph.equals(changed.getNode().graph), "two nodes of one graph");

        body(helper, 4, idle, "estest:defaults", resaved(graph, 5f, 4f, Items.APPLE, true));
        StateTreeEditorState read =
                StateTreeCodec.read(saved).subTrees.getFirst().children.getFirst();
        StateTreePropertyBag first = read.tasks.get(0).getInstanceData();
        StateTreePropertyBag second = read.tasks.get(1).getInstanceData();
        helper.assertTrue(
                Float.valueOf(5f).equals(first.get("Speed"))
                        && Float.valueOf(4f).equals(first.get("Height"))
                        && first.get("Held") instanceof ItemStack held
                        && held.is(Items.APPLE),
                "the untouched node at the graph's new defaults: " + first);
        helper.assertTrue(
                Float.valueOf(5f).equals(second.get("Speed"))
                        && Float.valueOf(9f).equals(second.get("Height"))
                        && second.get("Held") instanceof ItemStack sticks
                        && sticks.is(Items.STICK)
                        && sticks.getCount() == 5,
                "the changed node: its own Height and sticks, the new default else: " + second);
        helper.assertTrue(
                ((StateTreeGraphTask) read.tasks.get(0).getNode()).consideredForCompletion,
                "the untouched node counts, as the graph says now");

        body(helper, 6, idle, "estest:defaults", resaved(graph, 5f, 4f, Items.APPLE, false));
        StateTreeEditorState again =
                StateTreeCodec.read(saved).subTrees.getFirst().children.getFirst();
        helper.assertTrue(
                !((StateTreeGraphTask) again.tasks.get(0).getNode()).consideredForCompletion
                        && ((StateTreeGraphTask) again.tasks.get(1).getNode()).consideredForCompletion,
                "the graph back to not counting: the untouched node with it, the changed one as its file says");
        helper.succeed();
    }

    /**
     * An open tree follows its graph saved with new defaults (doc 52 §4.10, §4.6 ①): checked again, a value and a completion
     * switch no author changed take them and what an author changed stays; saved before it is checked again it says what it
     * said — its values against the defaults they were at — so a follow alone leaves it nothing to save. A switch a later
     * default came round to is no author's any more, as Unreal's reinstancing finds it identical to the old class default.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void anOpenTreeFollowsItsGraphsNewDefaults(GameTestHelper helper) {
        StateTreeEditorData idle = tree();
        idle.addSubTree("Root").addChildState("Idle").addTask(new FloatProbe("idle"));
        CompoundTag graph = defaults(2f, 3f, Items.STICK, true);
        body(helper, 2, idle, "estest:followed", graph);
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> untouched =
                a.addTask(StateTreeGraphTask.of(AssetRef.of("estest:followed")));
        StateTreeEditorNode<StateTreeGraphTask> changed =
                a.addTask(StateTreeGraphTask.of(AssetRef.of("estest:followed")));
        changed.<StateTreePropertyBag>getInstanceData().set("Height", 9f);
        changed.getNode().consideredForCompletion = false;
        CompoundTag saved = StateTreeCodec.write(data);

        body(helper, 4, idle, "estest:followed", resaved(graph, 5f, 4f, Items.STICK, false));
        helper.assertTrue(StateTreeCodec.write(data).equals(saved), "saved before it follows: as it was");
        StateTreeEditorValidation.validate(data);
        StateTreePropertyBag first = untouched.getInstanceData();
        StateTreePropertyBag second = changed.getInstanceData();
        helper.assertTrue(
                Float.valueOf(5f).equals(first.get("Speed"))
                        && Float.valueOf(4f).equals(first.get("Height"))
                        && !untouched.getNode().consideredForCompletion,
                "the untouched node at the new defaults: " + first);
        helper.assertTrue(
                Float.valueOf(5f).equals(second.get("Speed"))
                        && Float.valueOf(9f).equals(second.get("Height")),
                "the changed node keeps its Height: " + second);

        body(helper, 6, idle, "estest:followed", resaved(graph, 5f, 4f, Items.STICK, true));
        StateTreeEditorValidation.validate(data);
        helper.assertTrue(
                untouched.getNode().consideredForCompletion && changed.getNode().consideredForCompletion,
                "counting again: the untouched node, and the changed one, whose switch the last default came round to");
        helper.succeed();
    }

    /**
     * A graph task's completion switch an author changed stays theirs: checked again and again with its graph as it was — as
     * every edit of the tree checks it, the one that changed it first — it is still as set, and the file keeps it (doc 52
     * §4.13).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aSwitchAnAuthorChangedStaysThroughEveryCheck(GameTestHelper helper) {
        StateTreeEditorData idle = tree();
        idle.addSubTree("Root").addChildState("Idle").addTask(new FloatProbe("idle"));
        body(helper, 2, idle, "estest:switched", defaults(2f, 3f, Items.STICK, true));
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeGraphTask> switched = data.addSubTree("Root")
                .addChildState("A")
                .addTask(StateTreeGraphTask.of(AssetRef.of("estest:switched")));
        StateTreeEditorValidation.validate(data);
        switched.getNode().consideredForCompletion = false;
        StateTreeEditorValidation.validate(data);
        StateTreeEditorValidation.validate(data);
        CompoundTag saved = tasksSaved(StateTreeCodec.write(data)).getFirst();
        helper.assertTrue(
                !switched.getNode().consideredForCompletion
                        && saved.contains("completion")
                        && !saved.getBoolean("completion"),
                "still off, and the file keeps it: " + saved);
        helper.succeed();
    }

    /**
     * A tree read while a graph of its nodes cannot be read keeps what its file says of such a node — what is bound into the
     * node too, though the file keeps none of the values it is bound into — and saved meanwhile says just that; once the
     * graph can be read the node has the graph's defaults, the completion switch the file left out among them, never taken
     * for an author's (doc 52 §4.13).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aTreeReadWhileItsGraphIsMissingKeepsItsBindingsAndFollowsItAfter(GameTestHelper helper) {
        StateTreeEditorData idle = tree();
        idle.addSubTree("Root").addChildState("Idle").addTask(new FloatProbe("idle"));
        CompoundTag graph = nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    variable(model, "In", float.class, 0f, StateTreeProperty.Usage.INPUT);
                    variable(model, "Speed", float.class, 2f, StateTreeProperty.Usage.PARAMETER);
                    GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
                },
                settings -> settings.consideredForCompletion = false);
        body(helper, 2, idle, "estest:gone_a_while", graph);
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", float.class);
        StateTreeEditorNode<StateTreeGraphTask> node = data.addSubTree("Root")
                .addChildState("A")
                .addTask(StateTreeGraphTask.of(AssetRef.of("estest:gone_a_while")));
        data.addPropertyBinding(data.rootParametersId, "Value", node.id, "In");
        StateTreeEditorValidation.validate(data);
        CompoundTag saved = StateTreeCodec.write(data);
        CompoundTag task = tasksSaved(saved).getFirst();
        helper.assertTrue(
                !task.contains("data") && !task.contains("completion") && data.bindings.size() == 1,
                "nothing of the node's own in the file, its binding beside it: " + task);

        body(helper, 4, idle);
        StateTreeEditorData read = StateTreeCodec.read(saved);
        StateTreeEditorValidation.validate(read);
        helper.assertTrue(read.bindings.size() == 1, "the binding into In kept while the graph cannot be read");
        helper.assertTrue(StateTreeCodec.write(read).equals(saved), "and saved meanwhile, as it was");

        body(helper, 6, idle, "estest:gone_a_while", graph);
        StateTreeEditorValidation.validate(read);
        StateTreeEditorNode<?> back =
                read.subTrees.getFirst().children.getFirst().tasks.getFirst();
        helper.assertTrue(
                !((StateTreeGraphTask) back.getNode()).consideredForCompletion,
                "the graph back: its switch at the graph's default, not counting");
        helper.assertTrue(
                Float.valueOf(2f)
                                .equals(back.<StateTreePropertyBag>getInstanceData()
                                        .get("Speed"))
                        && read.bindings.size() == 1,
                "its data the graph's again, its binding there");
        helper.assertTrue(StateTreeCodec.write(read).equals(saved), "and saved, as it was");
        helper.succeed();
    }

    /** A task graph of Speed and Height (numbers) and Held (an item) at these, counting towards completion or not. */
    private static CompoundTag defaults(float speed, float height, Item held, boolean counts) {
        return nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    variable(model, "Speed", float.class, speed, StateTreeProperty.Usage.PARAMETER);
                    variable(model, "Height", float.class, height, StateTreeProperty.Usage.PARAMETER);
                    variable(model, "Held", ItemStack.class, new ItemStack(held), StateTreeProperty.Usage.PARAMETER);
                    GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
                },
                settings -> settings.consideredForCompletion = counts);
    }

    /**
     * {@link #defaults}'s {@code payload} saved again at these — the same variables, their ids kept, as a save of the same
     * graph keeps them.
     */
    private static CompoundTag resaved(CompoundTag payload, float speed, float height, Item held, boolean counts) {
        EsStateTreeNodeGraph graph =
                EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get();
        graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), StateTreeNodeGraphCodec.graphOf(payload));
        Map<String, Object> values = Map.of("Speed", speed, "Height", height, "Held", new ItemStack(held));
        for (VariableDeclarationModelBase declaration : graph.graphModel.getGraphVariableModels()) {
            if (declaration != null
                    && values.containsKey(declaration.getName())
                    && declaration.getInitializationModel() != null) {
                declaration.getInitializationModel().setValue(values.get(declaration.getName()));
            }
        }
        StateTreeNodeGraphSettings settings = StateTreeNodeGraphCodec.readSettings(payload);
        settings.consideredForCompletion = counts;
        return StateTreeNodeGraphCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    /** The tasks of {@code saved}'s Root ▸ A, as its file has them. */
    private static List<CompoundTag> tasksSaved(CompoundTag saved) {
        var tasks = saved.getList("states", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("children", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("tasks", Tag.TAG_COMPOUND);
        List<CompoundTag> list = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            list.add(tasks.getCompound(i));
        }
        return list;
    }

    /** The properties a task's file keeps values of. */
    private static List<String> keptValues(CompoundTag task) {
        List<String> names = new ArrayList<>();
        for (Tag entry : task.getCompound("data").getList("entries", Tag.TAG_COMPOUND)) {
            names.add(((CompoundTag) entry).getString("name"));
        }
        return names;
    }

    /**
     * A node graph's Call Custom Script Event with nothing wired to its target calls the graph's own event, as a Blueprint
     * calls a custom event on itself (doc 52 §4.6 ②): Enter State calls bump(2) — not on the body, which has no script —
     * and bump adds its By to Count, which the state's transition waits on, the graph's write read back. There and then,
     * as Unreal's call (doc 52 §4.15): the node right after the call reads Count at 2 already. Its Ok says the graph has the
     * event: true for bump, false for nobody, which only then sets Checked — the transition's other condition.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anUnaimedCallRunsTheGraphsOwnEvent(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase count =
                    variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            variable(model, "Checked", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            bumpEvent(model, count);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel call =
                    GraphAuthoring.addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(300, 0));
            GraphAuthoring.setOption(call, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "bump");
            GraphAuthoring.setInputConstant(call, "p0", 2f);
            GraphAuthoring.wire(model, enter, "next", call, "trigger");
            // Count read right after the call: past 1.5 only if bump has run already
            NodeModel already = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(400, 0));
            NodeModel past = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(400, 200));
            readInto(model, count, past, "a", 300);
            GraphAuthoring.setInputConstant(past, "b", 1.5f);
            GraphAuthoring.wire(model, past, "out", already, "cond");
            GraphAuthoring.wire(model, call, "next", already, "in");
            NodeModel found = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(500, 0));
            GraphAuthoring.wire(model, call, "ok", found, "cond");
            GraphAuthoring.wire(model, already, "trueExec", found, "in");
            NodeModel nobody =
                    GraphAuthoring.addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(700, 0));
            GraphAuthoring.setOption(nobody, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "nobody");
            GraphAuthoring.wire(model, found, "trueExec", nobody, "trigger");
            NodeModel missing = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(900, 0));
            GraphAuthoring.wire(model, nobody, "ok", missing, "cond");
            GraphAuthoring.wire(model, nobody, "next", missing, "in");
            GraphAuthoring.setInputConstant(setNode(model, missing, "falseExec", "Checked", 1100), "value", 1f);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> calling = withData(a.addTask(task("estest:bumped")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        StateTreeEditorTransition on = a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b);
        greaterThan(data, calling, "Count", on, 1.5f);
        greaterThan(data, calling, "Checked", on, 0.5f);
        StateTreeComponent component = body(helper, 2, data, "estest:bumped", graph);
        helper.succeedWhen(() -> helper.assertTrue(
                heard(component.hostEntity()).contains("B 0"),
                "the graph's own bump ran with By 2, Ok true for it and false for nobody, and A went on: "
                        + heard(component.hostEntity())));
    }

    /**
     * Call Custom Script Event aimed elsewhere in a node graph is not the graph's own (doc 52 §4.13): wired — here to the
     * body's state tree component, so to its object — it runs the object's scripts' bump(2); unwired but naming a script, the
     * owner's scripts' bump(3), as anywhere else. The graph's own bump runs neither time: its Count, which A's transition
     * waits on, stays 0.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aCallAimedElsewhereGoesToTheOwnersScripts(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase count =
                    variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            VariableDeclarationModelBase brain =
                    variable(model, "Brain", StateTreeComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            bumpEvent(model, count);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            // a moment first: the script beside the tree reads its asset as it first ticks
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(150, 0));
            GraphAuthoring.setInputConstant(wait, "duration", 0.1f);
            GraphAuthoring.wire(model, enter, "next", wait, "trigger");
            NodeModel wired =
                    GraphAuthoring.addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(300, 0));
            GraphAuthoring.setOption(wired, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "bump");
            GraphAuthoring.setInputConstant(wired, "p0", 2f);
            readInto(model, brain, wired, ScriptTargets.PORT, 300);
            GraphAuthoring.wire(model, wait, "completed", wired, "trigger");
            NodeModel named =
                    GraphAuthoring.addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(600, 0));
            GraphAuthoring.setOption(named, EsLatentNodes.CallCustomScriptEvent.SCRIPT_OPTION, BUMP_SCRIPT);
            // the pins as the script declares them, which the library this graph is built without cannot say
            GraphAuthoring.setOption(
                    named,
                    EsLatentNodes.CallCustomScriptEvent.MIRROR_OPTION,
                    EventParams.write(List.of(new EventParams.Param("By", TypeHandles.FLOAT))));
            GraphAuthoring.setOption(named, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "bump");
            GraphAuthoring.setInputConstant(named, "p0", 3f);
            GraphAuthoring.wire(model, wired, "next", named, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> calling = withData(a.addTask(task("estest:aimed")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        greaterThan(
                data, calling, "Count", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b), 0.5f);
        CompoundTag asset = StateTreeCodec.write(data);
        CompoundTag script = bumpScript();
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .source(graphs(Map.of("estest:aimed", graph)))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> BUMP_SCRIPT.equals(ref) ? script : null))
                .build();
        StateTreeComponent component = body(helper, 2, assets, owner -> {
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(BUMP_SCRIPT);
            owner.addComponent(scripted);
        });
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        seen(scripted) == 5f, "the object's script took bump(2) and bump(3): " + seen(scripted)))
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(
                        !heard(component.hostEntity()).contains("B 0") && seen(scripted) == 5f,
                        "the graph's own bump ran neither time: " + heard(component.hostEntity())))
                .thenSucceed();
    }

    private static final String BUMP_SCRIPT = "estest:bump_script";

    /** bump(By) — Count += By — the event a graph calls in these tests. */
    private static void bumpEvent(CustomGraphModelImpl model, VariableDeclarationModelBase count) {
        NodeModel bump = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        GraphAuthoring.setOption(bump, "name", "bump");
        GraphAuthoring.setOption(
                bump, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("By", TypeHandles.FLOAT))));
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 600));
        readInto(model, count, add, PortIds.in(1), 0);
        GraphAuthoring.wire(model, bump, "p0", add, PortIds.in(2));
        set(model, bump, "next", count.getName(), add, "out", 400);
    }

    /** An object's script whose bump(By) adds By to its Seen. */
    private static CompoundTag bumpScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var seen = (VariableDeclarationModelBase) model.createVariable("Seen", float.class, 0f, VariableKind.LOCAL);
        bumpEvent(model, seen);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The script's Seen, or NaN before it runs. */
    private static float seen(ScriptComponent script) {
        Object seen = script == null || script.runner() == null
                ? null
                : script.runner().variable("Seen");
        return seen instanceof Number number ? number.floatValue() : Float.NaN;
    }

    /**
     * Async tasks in a task's graph: started in Enter State, their delegate's chain runs with the node's properties and its
     * writes read back — here Count, which the state's transition waits on. Leaving does not end them
     * ({@code StateTreeTaskBlueprintBase.h:32-33}); the state's data going does — the object holding them collected, in
     * Unreal — and here the state left is gone from the selection, so its data went with the transition.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anAsyncTaskInATaskGraphRunsItsChain(GameTestHelper helper) {
        EffectTasksGameTest.Ping.WAITING.clear();
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase count =
                    variable(model, "Count", float.class, 0f, StateTreeProperty.Usage.OUTPUT);
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel ping = GraphAuthoring.addFunction(
                    model, EffectTasksGameTest.Ping.class, "waitForPing", new Vector2f(300, 0));
            GraphAuthoring.setInputConstant(ping, "once", false);
            GraphAuthoring.wire(model, enter, "next", ping, "trigger");
            NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(500, 200));
            readInto(model, count, add, PortIds.in(1), 300);
            GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
            set(model, ping, "onPing", "Count", add, "out", 700);
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<StateTreeGraphTask> waiting = withData(a.addTask(task("estest:pinged")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        greaterThan(
                data, waiting, "Count", a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b), 0.5f);
        StateTreeComponent component = body(helper, 2, data, "estest:pinged", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0"))
                                && EffectTasksGameTest.Ping.WAITING.size() == 1,
                        "in A, its task waiting"))
                .thenExecute(EffectTasksGameTest.Ping::pingAll)
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                        "the chain's Count took it to B: " + heard(component.hostEntity())))
                .thenExecute(() -> helper.assertTrue(
                        EffectTasksGameTest.Ping.WAITING.isEmpty(),
                        "its task let go as its state's data went: " + EffectTasksGameTest.Ping.WAITING.size()))
                // not kept for the rest of the run, whatever the assertion found: the task holds its node's run, and
                // the
                // run the body
                .thenExecute(EffectTasksGameTest.Ping.WAITING::clear)
                .thenSucceed();
    }

    /**
     * An async task a flow starts after that flow stopped its own tree — its node left mid-flow — is cancelled, never
     * started: nothing would ever take it back.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskStartedAfterItsNodeLeftIsCancelled(GameTestHelper helper) {
        String label = "estest-after-leaving";
        Held.BY_LABEL.remove(label);
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel wait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
            GraphAuthoring.setInputConstant(wait, "duration", 0.1f);
            GraphAuthoring.wire(model, enter, "next", wait, "trigger");
            // after a wait, outside the tree's own tick: the stop leaves the node there and then
            NodeModel stop =
                    GraphAuthoring.addFunction(model, StateTreeComponent.class, "stopLogic", new Vector2f(400, 0));
            GraphAuthoring.setInputConstant(stop, "reason", "estest");
            GraphAuthoring.wire(model, wait, "completed", stop, "trigger");
            NodeModel hold = GraphAuthoring.addFunction(model, Held.class, "holdForever", new Vector2f(600, 0));
            GraphAuthoring.setInputConstant(hold, "label", label);
            GraphAuthoring.wire(model, stop, "next", hold, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        withData(a.addTask(task("estest:stops_itself")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeComponent component = body(helper, 2, data, "estest:stops_itself", graph);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(heard(component.hostEntity()).equals(List.of("A 0")), "in A"))
                .thenWaitUntil(() -> helper.assertTrue(
                        !component.isRunning() && Held.BY_LABEL.containsKey(label),
                        "the flow stopped its tree and went on"))
                .thenExecute(() -> {
                    Held held = Held.BY_LABEL.remove(label);
                    helper.assertTrue(
                            held.cancelled && !held.activated,
                            "cancelled, never started: activated " + held.activated + ", cancelled " + held.cancelled);
                })
                .thenSucceed();
    }

    // =====================================================================================================================
    // the ability system's async actions, held by a task's graph (doc 52 §4.18.2 1a)
    // =====================================================================================================================

    private static final GameplayTag CASTING = GameplayTag.of("state.estest.async_casting");
    private static final GameplayTag GO = GameplayTag.of("estest.graph.async_go");

    /** A body running {@code data} with {@code graph} under {@code ref}, an ability system beside the tree. */
    private static StateTreeComponent bodyWithAbilities(
            GameTestHelper helper, int x, StateTreeEditorData data, String ref, CompoundTag graph) {
        return body(helper, x, library(data, new ConcurrentHashMap<>(Map.of(ref, graph))), root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(com.lowdragmc.entitystudio.core.attributes.AttributeSets.VITALS));
            root.addComponent(system);
        });
    }

    private static AbilitySystemComponent systemOf(StateTreeComponent component) {
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /**
     * Wait — on Go — A, whose task waits for a tag to go and finishes as it goes — then B. The boss's way of waiting out a
     * skill: its tag on while it runs; and when it never started, the wait answers at once.
     */
    private static StateTreeEditorData waitsOutATag(CompoundTag graph) {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState idle = root.addChildState("Wait");
        idle.addTask(new FloatProbe("Wait"));
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:waits_out")), graph);
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        idle.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, a);
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        return data;
    }

    private static CompoundTag waitsOutGraph() {
        return nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel wait = GraphAuthoring.addFunction(
                    model,
                    com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagRemoved.class,
                    "waitGameplayTagRemoveFromActor",
                    new Vector2f(300, 0));
            GraphAuthoring.setInputConstant(wait, "tag", CASTING.name());
            GraphAuthoring.setInputConstant(wait, "onlyTriggerOnce", true);
            GraphAuthoring.wire(model, enter, "next", wait, "trigger");
            finish(model, wait, "removed", true, 600);
        });
    }

    /** The tag on as A is entered: A waits; the tag going finishes the task, and the tree goes on to B. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskGraphWaitsOutATagWithAnAsyncAction(GameTestHelper helper) {
        CompoundTag graph = waitsOutGraph();
        StateTreeComponent component = bodyWithAbilities(helper, 2, waitsOutATag(graph), "estest:waits_out", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("Wait 0")),
                        "waiting: " + heard(component.hostEntity())))
                .thenExecute(() -> {
                    systemOf(component).addLooseTag(CASTING);
                    component.sendStateTreeEvent(GO);
                })
                .thenIdle(5)
                .thenExecute(() -> helper.assertTrue(
                        component.getActiveStateNames().contains("A"),
                        "in A, the tag on, its task waiting: " + component.getActiveStateNames()))
                .thenExecute(() -> systemOf(component).removeLooseTag(CASTING))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("Wait 0", "B 0")),
                        "the tag went: the task finished, and B: " + heard(component.hostEntity())))
                .thenSucceed();
    }

    /** The tag never on: the wait answers at once, in the node's own Enter State, and the tree goes straight on to B. */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskGraphsTagWaitAnswersAtOnceWhenTheTagIsOff(GameTestHelper helper) {
        CompoundTag graph = waitsOutGraph();
        StateTreeComponent component = bodyWithAbilities(helper, 2, waitsOutATag(graph), "estest:waits_out", graph);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("Wait 0")),
                        "waiting: " + heard(component.hostEntity())))
                .thenExecute(() -> component.sendStateTreeEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("Wait 0", "B 0")),
                        "nothing to wait out: B at once — " + heard(component.hostEntity())))
                .thenSucceed();
    }

    /**
     * An action that never ends by itself — a tag count watched — is let go of as the state it was started in is left and
     * its data goes, not kept for the rest of the body's life: its listener is off the ability system. The state still
     * running, it is still held.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTaskGraphsAsyncActionGoesWithItsStatesData(GameTestHelper helper) {
        CompoundTag graph = nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            NodeModel enter = GraphAuthoring.addNode(model, EsStateTreeNodes.EnterState.class, new Vector2f());
            NodeModel watch = GraphAuthoring.addFunction(
                    model,
                    com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagCountChanged.class,
                    "waitGameplayTagCountChangedOnActor",
                    new Vector2f(300, 0));
            GraphAuthoring.setInputConstant(watch, "tag", CASTING.name());
            GraphAuthoring.wire(model, enter, "next", watch, "trigger");
        });
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        withData(a.addTask(task("estest:watches")), graph);
        a.addTask(new FloatProbe("A"));
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new FloatProbe("B"));
        a.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, b);
        StateTreeComponent component = bodyWithAbilities(helper, 2, data, "estest:watches", graph);
        int[] before = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0")), "in A: " + heard(component.hostEntity())))
                .thenExecute(() -> {
                    before[0] = systemOf(component).tagListenerCount();
                    helper.assertTrue(before[0] > 0, "its action listens on the ability system");
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0", "B 0")),
                        "in B: " + heard(component.hostEntity())))
                .thenExecute(() -> helper.assertTrue(
                        systemOf(component).tagListenerCount() == before[0] - 1,
                        "A's data went, and its action with it: "
                                + systemOf(component).tagListenerCount() + " of " + before[0]))
                .thenSucceed();
    }

    /** A graph of {@code kind} whose {@code entry} starts a tag count watch that never ends by itself. */
    private static CompoundTag watchesFrom(StateTreeNodeTypes.Kind kind, Class<? extends Node> entry) {
        return nodeGraph(kind, model -> {
            NodeModel start = GraphAuthoring.addNode(model, entry, new Vector2f());
            NodeModel watch = GraphAuthoring.addFunction(
                    model,
                    com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagCountChanged.class,
                    "waitGameplayTagCountChangedOnActor",
                    new Vector2f(300, 0));
            GraphAuthoring.setInputConstant(watch, "tag", CASTING.name());
            GraphAuthoring.wire(model, start, "next", watch, "trigger");
        });
    }

    /**
     * An evaluator's action — started in Tree Start — is let go of as the tree stops, and a restart does not pile another
     * on: the tree's data goes as it stops (Unreal's instance data reset and collected).
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEvaluatorsAsyncActionGoesAsTheTreeStops(GameTestHelper helper) {
        CompoundTag graph = watchesFrom(StateTreeNodeTypes.Kind.EVALUATOR, EsStateTreeNodes.TreeStart.class);
        StateTreeEditorData data = tree();
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = AssetRef.of("estest:watching_evaluator");
        withData(data.addEvaluator(evaluator), graph);
        data.addSubTree("Root").addChildState("A").addTask(new FloatProbe("A"));
        StateTreeComponent component = bodyWithAbilities(helper, 2, data, "estest:watching_evaluator", graph);
        int[] watching = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("A 0")),
                        "running: " + heard(component.hostEntity())))
                .thenExecute(() -> {
                    watching[0] = systemOf(component).tagListenerCount();
                    helper.assertTrue(watching[0] > 0, "its evaluator's action listens");
                    component.stopLogic("estest");
                    helper.assertTrue(
                            systemOf(component).tagListenerCount() == watching[0] - 1,
                            "stopped: the action let go of — "
                                    + systemOf(component).tagListenerCount() + " of " + watching[0]);
                    component.restartLogic();
                    component.restartLogic();
                    helper.assertTrue(
                            systemOf(component).tagListenerCount() == watching[0],
                            "restarted twice: one action, not three — "
                                    + systemOf(component).tagListenerCount());
                })
                .thenSucceed();
    }

    // =====================================================================================================================
    // property functions on a body (doc 52 §4.18.5)
    // =====================================================================================================================

    /**
     * "Near" or "Far" by how far the body is from a place: Distance Compare's Source worked out by Get Actor Location of the
     * tree's owner — Unreal's way of choosing by distance, made of what every tree has. A body at the place is near; one six
     * blocks off is far.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aDistanceWorkedOutByGetActorLocationChoosesTheState(GameTestHelper helper) {
        net.minecraft.world.phys.Vec3 place = helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5));
        StateTreeEditorData data = tree();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState near = root.addChildState("Near");
        near.addTask(new FloatProbe("Near"));
        StateTreeEditorNode<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareDistance>
                within = near.addEnterCondition(
                        new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareDistance(
                                com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator
                                        .LESS,
                                false));
        within
                        .<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareDistance.Data>
                                getInstanceData()
                        .target =
                place;
        within
                        .<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareDistance.Data>
                                getInstanceData()
                        .distance =
                3;
        StateTreeEditorNode<StateTreeActorPropertyFunctions.GetActorLocation> location =
                data.addFunctionBinding(new StateTreeActorPropertyFunctions.GetActorLocation(), within, "source");
        data.addPropertyBinding(
                com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath.empty(
                        data.schema.contextData().getFirst().id()),
                com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath.parse(location.id, "input"));
        root.addChildState("Far").addTask(new FloatProbe("Far"));
        StateTreeComponent atThePlace = body(helper, 2, data);
        StateTreeComponent offIt = body(helper, 8, data);
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(atThePlace.hostEntity()).equals(List.of("Near 0")),
                    "the body at the place: " + heard(atThePlace.hostEntity()));
            helper.assertTrue(
                    heard(offIt.hostEntity()).equals(List.of("Far 0")),
                    "the body six blocks off: " + heard(offIt.hostEntity()));
        });
    }

    /**
     * Root picks the child of highest utility: "Curved" — a Float Input of the parameter In ({@code in}) read through its
     * curve, a single key of {@code value} — or "Plain", a constant 0.5. Curved is first, so it wins a tie.
     */
    private static StateTreeEditorData scoredByCurve(float in, float value) {
        StateTreeEditorData data = tree();
        data.rootParameters.add("In", float.class);
        data.rootParameters.set("In", in);
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior
                .TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState curved = root.addChildState("Curved");
        curved.addTask(new FloatProbe("Curved"));
        StateTreeEditorNode<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.FloatInput> input =
                curved.addConsideration(
                        new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.FloatInput());
        input.getNode().responseCurve.curveInfo.addKey(0.0f, value);
        data.addPropertyBinding(data.rootParametersId, "In", input.id, "input");
        StateTreeEditorState plain = root.addChildState("Plain");
        plain.addTask(new FloatProbe("Plain"));
        plain.addConsideration(new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant())
                .<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant.Data>
                        getInstanceData()
                .constant = 0.5f;
        return data;
    }

    /**
     * A Float Input's curve is held in the node (doc 53) and goes with the saved tree to the server: a body whose input is 0.3
     * but whose curve says 0.8 beats the constant 0.5; one whose input is 0.6 but whose curve says 0.2 does not — each the
     * other way round were the curve not read.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aFloatInputReadsItsCurveOnTheServer(GameTestHelper helper) {
        CompoundTag highTree = StateTreeCodec.write(scoredByCurve(0.3f, 0.8f));
        CompoundTag lowTree = StateTreeCodec.write(scoredByCurve(0.6f, 0.2f));
        ESAssets high = ESAssets.builder()
                .server()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? highTree : null))
                .build();
        ESAssets low = ESAssets.builder()
                .server()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? lowTree : null))
                .build();
        StateTreeComponent curved = body(helper, 2, high, root -> {});
        StateTreeComponent plain = body(helper, 6, low, root -> {});
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(curved.hostEntity()).equals(List.of("Curved 0")),
                    "its curve's 0.8: " + heard(curved.hostEntity()));
            helper.assertTrue(
                    heard(plain.hostEntity()).equals(List.of("Plain 0")),
                    "its curve's 0.2: " + heard(plain.hostEntity()));
        });
    }

    /**
     * Root picks the child of highest utility: "Scored" by an Enum Input of the parameter Day — Tuesday 0.9, Monday 0.1 — or
     * "Plain", a constant 0.5. The body whose Day is Tuesday is Scored; Monday's, Plain; Friday's, which no pair holds, scores
     * 0 and is Plain too.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEnumInputScoresByTheValueItIsBoundTo(GameTestHelper helper) {
        java.util.function.Function<java.time.DayOfWeek, StateTreeEditorData> scored = day -> {
            StateTreeEditorData data = tree();
            data.rootParameters.add("Day", java.time.DayOfWeek.class);
            data.rootParameters.set("Day", day);
            StateTreeEditorState root = data.addSubTree("Root");
            root.selectionBehavior = com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior
                    .TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
            StateTreeEditorState scoredState = root.addChildState("Scored");
            scoredState.addTask(new FloatProbe("Scored"));
            StateTreeEditorNode<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.EnumInput>
                    input = scoredState.addConsideration(
                            new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.EnumInput());
            com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.bind(
                    data,
                    com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath.parse(data.rootParametersId, "Day"),
                    com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath.parse(input.id, "input"));
            var pairs = input.getNode().enumValueScorePairs;
            pairs.data.add(com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs.Pair.of(
                    java.time.DayOfWeek.TUESDAY, 0.9f));
            pairs.data.add(com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs.Pair.of(
                    java.time.DayOfWeek.MONDAY, 0.1f));
            StateTreeEditorState plain = root.addChildState("Plain");
            plain.addTask(new FloatProbe("Plain"));
            plain.addConsideration(
                            new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant())
                    .<com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant.Data>
                            getInstanceData()
                    .constant = 0.5f;
            return data;
        };
        StateTreeComponent tuesday = body(helper, 2, scored.apply(java.time.DayOfWeek.TUESDAY));
        StateTreeComponent monday = body(helper, 5, scored.apply(java.time.DayOfWeek.MONDAY));
        StateTreeComponent friday = body(helper, 8, scored.apply(java.time.DayOfWeek.FRIDAY));
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    heard(tuesday.hostEntity()).equals(List.of("Scored 0")),
                    "Tuesday, 0.9: " + heard(tuesday.hostEntity()));
            helper.assertTrue(
                    heard(monday.hostEntity()).equals(List.of("Plain 0")),
                    "Monday, 0.1: " + heard(monday.hostEntity()));
            helper.assertTrue(
                    heard(friday.hostEntity()).equals(List.of("Plain 0")),
                    "Friday, held by no pair: " + heard(friday.hostEntity()));
        });
    }

    /**
     * A global task's action is let go of as the tree finishes by itself: its only state completes, and the tree with it.
     */
    @GameTest(template = "empty", batch = "state_tree_graph_nodes", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aGlobalTasksAsyncActionGoesAsTheTreeFinishes(GameTestHelper helper) {
        CompoundTag graph = watchesFrom(StateTreeNodeTypes.Kind.TASK, EsStateTreeNodes.EnterState.class);
        StateTreeEditorData data = tree();
        withData(data.addGlobalTask(task("estest:watching_global")), graph);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState done = root.addChildState("Done");
        done.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.SUCCEEDED, null);
        done.addTask(new FloatProbe("Done"));
        StateTreeComponent component = bodyWithAbilities(helper, 2, data, "estest:watching_global", graph);
        int[] watching = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        heard(component.hostEntity()).equals(List.of("Done 0")),
                        "running: " + heard(component.hostEntity())))
                .thenExecute(() -> {
                    watching[0] = systemOf(component).tagListenerCount();
                    helper.assertTrue(watching[0] > 0, "its global task's action listens");
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        systemOf(component).tagListenerCount() == watching[0] - 1,
                        "finished: the action let go of — "
                                + systemOf(component).tagListenerCount() + " of " + watching[0]))
                .thenSucceed();
    }
}
