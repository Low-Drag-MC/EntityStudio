package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionExtension;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.NodeFormatting;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeWeakExecutionContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.LatentAction;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.locale.Language;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One node made of a state tree node graph, running</b> — Unreal's Blueprint node instance ({@code UStateTree*BlueprintBase}
 * object, {@code 52-research/ue-blueprint-nodes.md} §4–§6): the graph's runner, the node's properties synced with its
 * variables around each call, the weak context it reaches its tree through from anywhere else, and the waits it started.
 * Kept with what it runs for ({@link StateTreeGraphNodes#runFor}): a task's or an evaluator's data — a state entered anew
 * gets a new one, a re-selection that keeps the state keeps it — or a condition's or a consideration's runtime data, one per
 * tree instance, started afresh at each question.
 *
 * <p>Its own functions — {@code StateTree Send Event}, {@code StateTree Request Transition} — are found in every state tree
 * node graph and nowhere else; a task's has {@code Finish Task} ({@link TaskRun}).
 */
@ScriptClass(category = "es_state_tree_node_graph")
public class StateTreeGraphNodeRun implements LatentHost, ScriptTaskHost, StateTreePropertyBag.Attachment {

    /** What one of the node's calls hands its entry — put on the run as its {@code extra}. */
    public static final class Call {
        @Nullable
        public final StateTreeTransitionResult transition;

        public final float deltaTime;

        @Nullable
        public final StateTreeRunStatus completionStatus;
        /** How Get Description is to write its answer; rich text for any other call. */
        public final NodeFormatting formatting;

        private boolean answered;
        private boolean condition;
        private float score;
        private String description = "";

        Call(
                @Nullable StateTreeTransitionResult transition,
                float deltaTime,
                @Nullable StateTreeRunStatus completionStatus) {
            this(transition, deltaTime, completionStatus, NodeFormatting.RICH_TEXT);
        }

        /** Get Description's: written as {@code formatting} says. */
        Call(NodeFormatting formatting) {
            this(null, 0.0f, null, formatting);
        }

        private Call(
                @Nullable StateTreeTransitionResult transition,
                float deltaTime,
                @Nullable StateTreeRunStatus completionStatus,
                NodeFormatting formatting) {
            this.transition = transition;
            this.deltaTime = deltaTime;
            this.completionStatus = completionStatus;
            this.formatting = formatting;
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

        /** What a Test Condition answered: false for none, or a flow that threw (Unreal's unimplemented answer). */
        boolean conditionAnswer(boolean threw) {
            return answered && condition && !threw;
        }

        /** What a Get Score answered: 0 for none, or a flow that threw. */
        float scoreAnswer(boolean threw) {
            return answered && !threw ? score : 0.0f;
        }

        /** A Get Description's Return: the first one reached answers. */
        public void answerDescription(@Nullable String result) {
            if (!answered) {
                answered = true;
                description = result == null ? "" : result;
            }
        }

        /** What a Get Description answered: nothing for none, or a flow that threw. */
        String descriptionAnswer(boolean threw) {
            return answered && !threw ? description : "";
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
    /** What Get Description asks of the edited tree while it runs — Unreal's statics around it; null any other time. */
    @Nullable
    private StateTreeNodeBase.DescriptionContext describing;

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
     * Takes the call and starts the node anew: the components it finds put in its data, the host it runs under and — for a
     * call that enters the node — the weak context to reach the tree by later: Unreal's
     * {@code SetCachedInstanceDataFromContext}, which Enter State, Tree Start and the questions call. A run made for data the
     * tree gave its defaults again (a transition to another root) gets none, as Unreal's object made then has none. From
     * here a wait coming back belongs to this entry, and Bind Event binds again.
     */
    void enter(
            StateTreeExecutionContext context,
            StateTreePropertyBag data,
            Map<UUID, StateTreeLinker.Handle<?>> components,
            boolean entering) {
        StateTreeGraphNodes.fillComponents(components, context, data);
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
        serial++;
        live = true;
        boundEvents.open();
    }

    /**
     * A condition's or a consideration's question: {@code entry} run on a clean slate and the node let go after. Unreal's
     * objects for these are new for every evaluation, so no node of the graph remembers the last one (a Do Once, a Flip
     * Flop): the runner is kept, its nodes' memory is not.
     *
     * @return whether the flow threw
     */
    boolean ask(
            StateTreeExecutionContext context,
            StateTreePropertyBag data,
            Map<UUID, StateTreeLinker.Handle<?>> components,
            Class<?> entry,
            Call call) {
        enter(context, data, components, true);
        runner.clearNodeState();
        try {
            return run(entries(entry), call);
        } finally {
            leave();
        }
    }

    /**
     * Lets go of what the node started — its waits and timers — and its weak context: Unreal's task {@code ExitState}
     * ({@code StateTreeTaskBlueprintBase.cpp:63-78}); also as an evaluator's Tree Stop ends and after each question.
     * ⚠️ What its graph bound with Bind Event goes too, an evaluator's waits at Tree Stop, and a global node's when the
     * tree drops its data ({@link #dropped}) — not Unreal's (doc 52 §4.4.1, deviations 8–9; §4.6). Its async tasks:
     * {@link #beginTask}.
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
                    WarnOnce.warn(
                            "state-tree-graph-cancel-threw",
                            e,
                            "a wait a state tree node graph left threw as it was"
                                    + " cancelled; the rest are let go all the same");
                }
            }
        }
        boundEvents.close();
        weak = StateTreeWeakExecutionContext.EMPTY;
        // not live any more: what its entries published is let go now (retainExecOutputsWhile)
        runner.settle();
    }

    /**
     * What a node of the graph says it does in the tree editor — Unreal's {@code GetDescription}
     * ({@code StateTreeNodeBlueprintBase.cpp:137-161}, editor only): Get Description run on a clean slate with a copy of the
     * node's properties as edited and the formatting {@code context} asks for, Get Description for a variable reading where
     * {@code context} says each is bound from; on no body. Blank when it answers nothing, or throws.
     */
    String describe(StateTreePropertyBag data, StateTreeNodeBase.DescriptionContext context) {
        List<NodeModel> entries = entries(EsStateTreeNodes.GetDescription.class);
        if (entries.isEmpty()) {
            return "";
        }
        bag = data.copy();
        describing = context;
        serial++;
        live = true;
        runner.clearNodeState();
        Call call = new Call(context.formatting());
        try {
            return call.descriptionAnswer(run(entries, call));
        } finally {
            describing = null;
            leave();
            bag = null;
        }
    }

    /**
     * The tree dropped the node's data ({@link StateTreePropertyBag.Attachment#dropped}): what it started goes, as it
     * would have at Exit State or Tree Stop — a global node's that never left too — and its async tasks with it, which
     * leaving does not take (Unreal's go when the Blueprint object holding them is collected, here at once).
     */
    @Override
    public void dropped() {
        if (live) {
            leave();
        }
        if (!tasks.isEmpty()) {
            List<ScriptTask> held = List.copyOf(tasks);
            tasks.clear();
            for (ScriptTask task : held) {
                try {
                    task.cancel();
                } catch (Exception | LinkageError e) {
                    WarnOnce.warn(
                            "state-tree-graph-task-cancel-threw",
                            e,
                            "an async task a state tree node graph held "
                                    + "threw as it was let go; the rest are let go all the same");
                }
            }
        }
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
            WarnOnce.warn(
                    "state-tree-graph-send-event-failed-" + side(),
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
    public void requestTransition(
            StateTreeStateLink targetState, @ScriptPin(defaultValue = "NORMAL") TransitionPriority priority) {
        if (targetState == null
                || !weak.requestTransition(
                        targetState.stateHandle,
                        priority == null ? TransitionPriority.NORMAL : priority,
                        targetState.fallback)) {
            WarnOnce.warn(
                    "state-tree-graph-request-transition-failed-" + side(),
                    "Failed to request a transition. The instance probably stopped.");
        }
    }

    /**
     * Unreal's {@code GetPropertyDescriptionByPropertyName} ({@code StateTreeNodeBlueprintBase.cpp:164-187}) — what a graph's
     * Get Description for a variable asks ({@link EsStateTreeNodes.GetPropertyDescription}), hidden from graphs as Unreal's
     * is: inside Get Description, where the node's property is bound from in the tree, else its value as Unreal's Details
     * write it ({@link #exportText}); nothing anywhere else, as in a game Unreal built without its editor.
     */
    public String getPropertyDescriptionByPropertyName(String propertyName) {
        if (describing == null || bag == null || propertyName == null) {
            return "";
        }
        StateTreeText bound = describing.boundTo(propertyName);
        if (bound != null && !bound.isEmpty()) {
            return bound.toPlainString(key -> Language.getInstance().getOrDefault(key));
        }
        StateTreePropertyBag.Entry entry = bag.entry(propertyName);
        return entry == null ? "" : exportText(entry.value());
    }

    /** The node's property a variable of the graph is — by the variable's id, else by its name; null for none. */
    @Nullable
    public String propertyOf(@Nullable UUID variable, String name) {
        for (StateTreeGraphSignature.Variable known : signature.variables()) {
            if (known.id().equals(variable)) {
                return known.property();
            }
        }
        for (StateTreeGraphSignature.Variable known : signature.variables()) {
            if (known.name().equals(name)) {
                return known.property();
            }
        }
        return null;
    }

    /**
     * A value as Unreal's Details write a property ({@code ExportText} with {@code PPF_PropertyWindow}): True or False
     * ({@code PropertyBool.cpp:349-365}); a float or a double with six decimals ({@code LexToString}'s {@code %f},
     * {@code UnrealTypeTraits.h:115-116}); an enum by its name in words, as Unreal's by its display name
     * ({@code EnumProperty.cpp:163-166}); a tag by its name and an object by its own; None for nothing.
     */
    static String exportText(@Nullable Object value) {
        if (value == null) {
            return "None";
        }
        if (value instanceof Boolean flag) {
            return flag ? "True" : "False";
        }
        if (value instanceof Float || value instanceof Double) {
            return String.format(Locale.ROOT, "%f", ((Number) value).doubleValue());
        }
        if (value instanceof Enum<?> constant) {
            StringBuilder words = new StringBuilder();
            for (String word : constant.name().split("_")) {
                if (!word.isEmpty()) {
                    words.append(words.isEmpty() ? "" : " ")
                            .append(word.charAt(0))
                            .append(word.substring(1).toLowerCase(Locale.ROOT));
                }
            }
            return words.toString();
        }
        if (value instanceof GameplayTag tag) {
            return tag.isValid() ? tag.name() : "None";
        }
        if (value instanceof ESObject object) {
            return object.name();
        }
        return String.valueOf(value);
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
        private boolean processingEnterStateOrTick;

        TaskRun(EsScriptRunner runner, StateTreeGraphSignature signature, String sayAs) {
            super(runner, signature, sayAs);
        }

        /**
         * {@code entries} run as Enter State or Tick, what Finish Task said there their answer — the flag set for the call
         * and put back after, as Unreal's {@code FGuardValue_Bitfield}.
         */
        StateTreeRunStatus answering(List<NodeModel> entries, Call call) {
            boolean processing = processingEnterStateOrTick;
            processingEnterStateOrTick = true;
            try {
                run(entries, call);
            } finally {
                processingEnterStateOrTick = processing;
            }
            return runStatus;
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
        } else if (extra instanceof LatentInfo.Resume finished) {
            finished.completes();
        }
    }

    /** {@link #resume} there and then while the node runs — a bound event's firing. */
    @Override
    public void resumeNow(NodeModel node, Object extra) {
        if (live) {
            synced(() -> runner.executeNow(context(extra), List.of(node)));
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
     * A custom event of the graph called — through {@code Call Custom Script Event}, {@code Create Event}'s handle, a timer
     * set by event: its entries run while the node runs, as a Blueprint object's events do — there and then, called from
     * inside a flow of the node too, before the calling node goes on, as Unreal's call; its Exit State clears the timers
     * that would call one later ({@code StateTreeTaskBlueprintBase.cpp:70-74}).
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
            EsLatentNodes.CustomScriptEventCall call =
                    new EsLatentNodes.CustomScriptEventCall(name, args == null ? Map.of() : args);
            synced(() -> runner.executeNow(context(call), named));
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
                    found.computeIfAbsent(event.eventName(), k -> new ArrayList<>())
                            .add(node);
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
     * and timers as it leaves, and nothing else — a node's async tasks are its author's to end in Exit State
     * ({@code StateTreeTaskBlueprintBase.h:32-33}) — but let go once the tree drops the node's data ({@link #dropped}),
     * where Unreal's go with the collected object. Refused, and the task cancelled, once the node has left — a flow that
     * goes on after it stopped its own tree: nothing would take the task back.
     */
    @Override
    public boolean beginTask(ScriptTask task) {
        if (task == null) {
            return false;
        }
        if (!live) {
            task.cancel();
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
        return component != null
                        && component.level() != null
                        && component.level().isClientSide()
                ? "client"
                : "server";
    }
}
