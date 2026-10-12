package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionExtension;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeWeakExecutionContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.LatentAction;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * <b>One node made of a state tree node graph, running</b> — Unreal's Blueprint node instance ({@code UStateTree*BlueprintBase}
 * object, {@code 52-research/ue-blueprint-nodes.md} §4–§6): the graph's runner, the node's properties synced with its
 * variables around each call, the weak context it reaches its tree through from anywhere else, and the waits it started.
 * One for each instance of the node's data — a task's state entered anew makes a new one, a re-selection that keeps the
 * state keeps it ({@link StateTreeGraphNodes}).
 *
 * <p>Its own functions — {@code StateTree Send Event}, {@code StateTree Request Transition} — are found in every state tree
 * node graph and nowhere else; a task's has {@code Finish Task} ({@link TaskRun}).
 */
@ScriptClass(category = "es_state_tree_node_graph")
public class StateTreeGraphNodeRun implements LatentHost, ScriptTaskHost {

    /** What one of the node's calls hands its entry — put on the run as its {@code extra}. */
    public static final class Call {
        @Nullable
        public final StateTreeTransitionResult transition;
        public final float deltaTime;
        @Nullable
        public final StateTreeRunStatus completionStatus;
        private boolean answered;
        private boolean condition;
        private float score;

        Call(@Nullable StateTreeTransitionResult transition, float deltaTime, @Nullable StateTreeRunStatus completionStatus) {
            this.transition = transition;
            this.deltaTime = deltaTime;
            this.completionStatus = completionStatus;
        }

        /** A Test Condition's Return: the first one reached answers. */
        public void answerCondition(boolean result) {
            if (!answered) {
                answered = true;
                condition = result;
            }
        }

        /** A Get Score's Return: the first one reached answers. */
        public void answerScore(float result) {
            if (!answered) {
                answered = true;
                score = result;
            }
        }
    }

    final EsScriptRunner runner;
    final StateTreeGraphSignature signature;
    /** What its failures are said under: the asset. */
    private final String sayAs;
    /** Each entry class's nodes in the graph, found once. */
    private final Map<Class<?>, List<NodeModel>> entries = new HashMap<>();
    private final Map<UUID, LatentAction> latentActions = new HashMap<>();
    private final List<ScriptTask> tasks = new ArrayList<>();
    private final BoundEvents boundEvents = new BoundEvents(this::side);
    /** Unreal's cached weak execution context: set as the node is entered (or asked), gone as it leaves. */
    StateTreeWeakExecutionContext weak = StateTreeWeakExecutionContext.EMPTY;
    @Nullable
    private StateTreeComponent component;
    @Nullable
    private ESObject owner;
    @Nullable
    private StateTreePropertyBag bag;
    /** Counts each time the node is entered: a chain of an earlier entry still queued does not go on in a later one. */
    private int serial;
    /** Entered and not yet left: what a wait coming back is still wanted for. */
    private boolean live;
    /** How deep the node's own calls are in one another: only the outermost syncs the properties ({@link #synced}). */
    private int depth;
    /** The graph's custom events by name, found once. */
    @Nullable
    private Map<String, List<NodeModel>> customEvents;

    StateTreeGraphNodeRun(EsScriptRunner runner, StateTreeGraphSignature signature, String sayAs) {
        this.runner = runner;
        this.signature = signature;
        this.sayAs = sayAs;
        runner.keepFailuresInTheirFlow(sayAs, signature, side());
        runner.retainExecOutputsWhile(() -> live);
    }

    // =====================================================================================================================
    // the node's calls
    // =====================================================================================================================

    /** The graph's entries of {@code type}, in graph order. */
    List<NodeModel> entries(Class<?> type) {
        return entries.computeIfAbsent(type, runner.graph()::entriesOf);
    }

    /**
     * Takes the call's context: the host it runs under and, for a call that enters the node, the weak context to reach the
     * tree by later — Unreal's {@code SetCachedInstanceDataFromContext}, which Enter State, Tree Start and the questions
     * call. A run made for data the tree gave its defaults again (a transition to another root) at a Tick has none, as
     * Unreal's object made then has none.
     */
    void attach(StateTreeExecutionContext context, StateTreePropertyBag data, boolean entering) {
        bag = data;
        StateTreeExecutionExtension extension = context.getExecutionExtension();
        StateTreeComponent host = extension instanceof StateTreeComponent.Extension found ? found.component() : null;
        if (host != component) {
            component = host;
            owner = host == null ? null : host.owner();
            // which copy runs it, now that it is known: a world played alone runs the server's and the client's
            runner.keepFailuresInTheirFlow(sayAs, signature, side());
        }
        if (entering) {
            weak = context.makeWeakExecutionContext();
        }
    }

    /** Starts an entry: entered anew from now on, as far as waits coming back are concerned, and taking bindings again. */
    void begin() {
        serial++;
        live = true;
        boundEvents.open();
    }

    /**
     * A question's evaluation from a clean slate — Unreal's condition and consideration objects are new for every
     * evaluation, so no node of the graph remembers the last one (a Do Once, a Flip Flop): the runner is kept, its nodes'
     * memory is not.
     */
    void startAfresh() {
        runner.clearNodeState();
    }

    /**
     * Lets go of what the node started — Unreal's task {@code ExitState} ({@code StateTreeTaskBlueprintBase.cpp:63-78}):
     * its waits and timers, and the weak context; and what its graph bound with {@code Bind Event}, which Unreal's weak
     * delegates drop with the object. Its async tasks are its author's to end (Unreal's too).
     */
    void leave() {
        live = false;
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
        if (!latentActions.isEmpty()) {
            List<LatentAction> pending = List.copyOf(latentActions.values());
            latentActions.clear();
            for (LatentAction action : pending) {
                try {
                    action.cancel();
                } catch (Exception | LinkageError e) {
                    WarnOnce.warn("state-tree-graph-cancel-threw", e, "a wait a state tree node graph left threw as it was"
                            + " cancelled; the rest are let go all the same");
                }
            }
        }
        boundEvents.close();
        weak = StateTreeWeakExecutionContext.EMPTY;
        // nothing comes back for what its entries published now
        runner.settle();
    }

    /** Runs the entries now, the node's properties in its variables before and back after. */
    boolean run(List<NodeModel> entries, Call call) {
        if (entries.isEmpty()) {
            return false;
        }
        return synced(() -> runner.executeNow(context(call), entries));
    }

    /**
     * {@code flow} run with the node's properties in the graph's variables, and read back after — by the outermost of the
     * node's calls only: a callback that comes while a flow of the node runs (a task's delegate fired as the task starts, an
     * event broadcast mid-flow) runs on what that flow has written so far, which that flow reads back as it ends.
     */
    private boolean synced(BooleanSupplier flow) {
        boolean outermost = depth == 0;
        if (outermost) {
            writeVariables();
        }
        depth++;
        try {
            return flow.getAsBoolean();
        } finally {
            depth--;
            if (outermost) {
                readVariables();
            }
        }
    }

    /** What a Test Condition answered: false for none, or a flow that threw (Unreal's unimplemented answer). */
    static boolean conditionAnswer(Call call, boolean threw) {
        return call.answered && call.condition && !threw;
    }

    /** What a Get Score answered: 0 for none, or a flow that threw. */
    static float scoreAnswer(Call call, boolean threw) {
        return call.answered && !threw ? call.score : 0.0f;
    }

    private ScriptContext context(@Nullable Object extra) {
        int entered = serial;
        return ScriptContext.of(owner, component, extra instanceof Call call ? call.deltaTime : 0.0f, extra, this)
                .whileLive(() -> serial == entered && live);
    }

    /** The node's properties into the graph's variables. */
    private void writeVariables() {
        if (bag == null) {
            return;
        }
        for (StateTreeGraphSignature.Variable variable : signature.variables()) {
            StateTreePropertyBag.Entry entry = bag.entry(variable.id());
            if (entry != null) {
                runner.setVariable(variable.name(), StateTreeGraphTypes.toGraph(entry.value(), variable.handle()));
            }
        }
    }

    /** And back: what the graph wrote is what the tree's bindings copy out. */
    private void readVariables() {
        if (bag == null) {
            return;
        }
        for (StateTreeGraphSignature.Variable variable : signature.variables()) {
            StateTreePropertyBag.Entry entry = bag.entry(variable.id());
            if (entry != null && runner.hasVariable(variable.name())) {
                bag.set(entry.name(), StateTreeGraphTypes.toTree(runner.variable(variable.name()), variable.handle()));
            }
        }
    }

    // =====================================================================================================================
    // its own functions
    // =====================================================================================================================

    /**
     * <b>StateTree Send Event</b> — Unreal's {@code SendEvent} ({@code StateTreeNodeBlueprintBase.cpp:91-97}): through the
     * weak context, for the tree's next tick; said when the tree is not there to take it.
     *
     * @param tag     what the event is — what the tree's transitions and states wait for
     * @param payload what it carries, which a binding can read; nothing for none
     * @param origin  who sent it, for the debugger; blank for none
     */
    @ScriptCallable(name = "stateTreeSendEvent")
    public void sendEvent(GameplayTag tag, @Nullable Object payload, String origin) {
        if (!weak.sendEvent(tag == null ? GameplayTag.NONE : tag, payload, origin == null ? "" : origin)) {
            WarnOnce.warn("state-tree-graph-send-event-failed-" + side(),
                    "Failed to send the event. The instance probably stopped.");
        }
    }

    /**
     * <b>StateTree Request Transition</b> — Unreal's {@code RequestTransition} ({@code :99-105}): always for the next
     * transition pass, never there and then; said when the node is no longer where it was asked from.
     *
     * @param targetState where to go — a State Link the tree's Details set on the node
     * @param priority    how it ranks against the tree's own transitions that pass
     */
    @ScriptCallable(name = "stateTreeRequestTransition")
    public void requestTransition(StateTreeStateLink targetState,
                                  @ScriptPin(defaultValue = "NORMAL") TransitionPriority priority) {
        if (targetState == null || !weak.requestTransition(targetState.stateHandle,
                priority == null ? TransitionPriority.NORMAL : priority, targetState.fallback)) {
            WarnOnce.warn("state-tree-graph-request-transition-failed-" + side(),
                    "Failed to request a transition. The instance probably stopped.");
        }
    }

    // =====================================================================================================================
    // a task's
    // =====================================================================================================================

    /** A task's run: its status, and {@code Finish Task}. */
    @ScriptClass(category = "es_state_tree_node_graph")
    public static final class TaskRun extends StateTreeGraphNodeRun {
        /** Unreal's {@code RunStatus}: what Enter State and Tick return; Running until Finish Task says otherwise. */
        StateTreeRunStatus runStatus = StateTreeRunStatus.RUNNING;
        /** Unreal's {@code bIsProcessingEnterStateOrTick}: Finish Task is then the call's answer, not a request. */
        boolean processingEnterStateOrTick;

        TaskRun(EsScriptRunner runner, StateTreeGraphSignature signature, String sayAs) {
            super(runner, signature, sayAs);
        }

        /**
         * <b>Finish Task</b> — Unreal's {@code FinishTask} ({@code StateTreeTaskBlueprintBase.cpp:107-115}): inside Enter
         * State or Tick it is what they return; anywhere else — after a wait, in a timer, in Exit State or State Completed —
         * it goes through the weak context and is seen at the tree's next tick, silently nothing once the task has left.
         *
         * @param succeeded whether the task succeeded; off, it failed
         */
        @ScriptCallable
        public void finishTask(@ScriptPin(defaultValue = "true") boolean succeeded) {
            runStatus = succeeded ? StateTreeRunStatus.SUCCEEDED : StateTreeRunStatus.FAILED;
            if (!processingEnterStateOrTick) {
                weak.finishTask(succeeded ? FinishTaskType.SUCCEEDED : FinishTaskType.FAILED);
            }
        }
    }

    // =====================================================================================================================
    // the latent host: where the graph's waits come back
    // =====================================================================================================================

    @Override
    @Nullable
    public ESTimers timers() {
        return component == null ? null : component.timers();
    }

    /** The run, not the component: leaving clears this node's timers, not another node's on the same tree. */
    @Override
    public Object timerOwner() {
        return this;
    }

    @Override
    public void resume(NodeModel node, Object extra) {
        if (live) {
            synced(() -> {
                runner.execute(context(extra), List.of(node));
                return false;
            });
        } else if (extra instanceof com.lowdragmc.entitystudio.runtime.script.LatentInfo.Resume finished) {
            finished.completes();
        }
    }

    @Override
    @Nullable
    public LatentAction latentAction(UUID node) {
        return latentActions.get(node);
    }

    /** ⚠️ Not once the node has left: nothing would ever take a wait started then back. */
    @Override
    public void putLatentAction(UUID node, @Nullable LatentAction action) {
        if (action == null) {
            latentActions.remove(node);
        } else if (!live) {
            action.cancel();
        } else {
            latentActions.put(node, action);
        }
    }

    /**
     * A custom event of the graph called — through {@code Create Event}'s handle, a timer set by event, a bound event: its
     * entries run while the node runs, as a Blueprint object's events do; its Exit State clears the timers that would call
     * one later ({@code StateTreeTaskBlueprintBase.cpp:70-74}).
     *
     * @return whether the graph has it — true even when the node has left
     */
    @Override
    public boolean callCustomScriptEvent(String name, @Nullable Map<String, Object> args) {
        List<NodeModel> named = customEvents().get(name);
        if (named == null || named.isEmpty()) {
            return false;
        }
        if (live) {
            EsLatentNodes.CustomScriptEventCall call = new EsLatentNodes.CustomScriptEventCall(name,
                    args == null ? Map.of() : args);
            synced(() -> {
                runner.execute(context(call), named);
                return false;
            });
        }
        return true;
    }

    private Map<String, List<NodeModel>> customEvents() {
        Map<String, List<NodeModel>> found = customEvents;
        if (found == null) {
            found = new HashMap<>();
            for (NodeModel node : runner.graph().entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
                if (node instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                        && !event.eventName().isEmpty()) {
                    found.computeIfAbsent(event.eventName(), k -> new ArrayList<>()).add(node);
                }
            }
            customEvents = found;
        }
        return found;
    }

    @Override
    public BoundEvents boundEvents() {
        return boundEvents;
    }

    // ---- tasks: the waits that are subscriptions, not timers ----

    /**
     * Holds a task and starts it. ⚠️ Not let go when the node leaves: Unreal's Blueprint node cancels its latent actions
     * and timers as it leaves, and nothing else — a node's async tasks are its author's to cancel in Exit State
     * ({@code StateTreeTaskBlueprintBase.h:32-33}).
     */
    @Override
    public boolean beginTask(ScriptTask task) {
        if (task == null) {
            return false;
        }
        tasks.add(task);
        task.activate();
        return true;
    }

    @Override
    public void endTask(ScriptTask task) {
        if (tasks.remove(task)) {
            task.cancel();
        }
    }

    @Override
    public boolean hasTask(ScriptTask task) {
        return tasks.contains(task);
    }

    @Override
    public void fireTask(NodeModel node, Object extra) {
        synced(() -> runner.executeNow(context(extra), List.of(node)));
    }

    private String side() {
        return component != null && component.level() != null && component.level().isClientSide() ? "client" : "server";
    }
}
