package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionRules;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Runs a tree for one owner</b> — Unreal's {@code FStateTreeExecutionContext} ({@code StateTreeExecutionContext.cpp},
 * "EC" below), ported function by function from the specs in {@code docs/design/52-research/} (doc 52 §3.1).
 *
 * <p>Made per call, as Unreal's is: {@code new StateTreeExecutionContext(owner, tree, instanceData)} then {@link #start},
 * {@link #tick} or {@link #stop}. Everything that lasts lives in the {@link StateTreeInstanceData}.
 *
 * <p>A Linked state runs its subtree, a Linked Asset state another tree, in a frame of its own (doc 52 §4.19.1, §4.19.3).
 */
public class StateTreeExecutionContext {

    /**
     * What {@link #start} may be given — Unreal's {@code FStartParameters} ({@code StateTreeExecutionContext.h:440-471}):
     * global parameters, a random seed, the extension that wakes the tree, another tree's event queue, and a state to start
     * in by tag instead of the root ({@code startStateTag}, matched exactly or hierarchically).
     */
    public record StartParameters(@Nullable StateTreePropertyBag globalParameters, @Nullable Integer randomSeed,
                                  @Nullable StateTreeExecutionExtension extension,
                                  @Nullable StateTreeEventQueue sharedEventQueue, @Nullable GameplayTag startStateTag,
                                  boolean startStateTagExact) {
        public static final StartParameters DEFAULT = new StartParameters(null, null, null, null, null, true);

        public static StartParameters seeded(int randomSeed) {
            return new StartParameters(null, randomSeed, null, null, null, true);
        }

        public StartParameters withGlobalParameters(@Nullable StateTreePropertyBag parameters) {
            return new StartParameters(parameters, randomSeed, extension, sharedEventQueue, startStateTag, startStateTagExact);
        }

        public StartParameters withRandomSeed(@Nullable Integer seed) {
            return new StartParameters(globalParameters, seed, extension, sharedEventQueue, startStateTag, startStateTagExact);
        }

        public StartParameters withExtension(@Nullable StateTreeExecutionExtension value) {
            return new StartParameters(globalParameters, randomSeed, value, sharedEventQueue, startStateTag, startStateTagExact);
        }

        public StartParameters withSharedEventQueue(@Nullable StateTreeEventQueue queue) {
            return new StartParameters(globalParameters, randomSeed, extension, queue, startStateTag, startStateTagExact);
        }

        public StartParameters withStartState(@Nullable GameplayTag tag, boolean exact) {
            return new StartParameters(globalParameters, randomSeed, extension, sharedEventQueue, tag, exact);
        }
    }

    /** Hands a tree the external data its nodes linked — Unreal's {@code CollectExternalData} callback. */
    public interface ExternalDataCollector {
        /** Fills {@code out} (one per desc); false when it cannot — the context asks again the next time it needs them. */
        boolean collect(StateTreeExecutionContext context, StateTree tree, List<StateTreeLinker.ExternalDataDesc> descs,
                        Object[] out);
    }

    protected final Object owner;
    protected final StateTree rootTree;
    protected final StateTreeInstanceData storage;
    protected StateTreeLog log = StateTreeLog.DEFAULT;
    @Nullable
    private ExternalDataCollector collector;
    /**
     * Each tree's external data this context has collected — Unreal's {@code CollectedExternalCache}, the root tree's and each
     * linked asset's: a required item missing is kept too ({@link #COLLECT_FAILED}), so that tree is not asked for again.
     */
    private final Map<StateTree, Object[]> collectedExternal = new IdentityHashMap<>();
    private static final Object[] COLLECT_FAILED = new Object[0];
    /** Every active frame has its tree's external data — Unreal's {@code bActiveExternalDataCollected}. */
    private boolean activeExternalCollected;
    private final Object[] contextData;
    /**
     * Linked Asset states that run another tree by their tag — Unreal's {@code LinkedAssetStateTreeOverrides}: this
     * context's, not the instance data's (ST-33).
     */
    private StateTreeReferenceOverrides linkedAssetStateTreeOverrides = new StateTreeReferenceOverrides();

    // ---- per-call state (Unreal's context members) ----
    @Nullable
    private RequestedTransition requested;
    private boolean allowDirectTransitions;
    @Nullable
    private StateTreeExecutionFrame currentFrame;
    @Nullable
    private StateTreeExecutionFrame currentParentFrame;
    private int currentState = StateTreeStateHandle.INVALID;
    @Nullable
    private StateTreeNodeBase currentNode;
    @Nullable
    private Object currentNodeData;
    @Nullable
    private StateTreeEvent.Shared currentTransitionEvent;
    @Nullable
    private SelectStateResult currentSelection;
    /**
     * The selection being made or entered — Unreal's {@code CurrentlyProcessedTemporaryStorage}: what a weak context made
     * now remembers, to find the frames of it that are not running yet (a linked asset's, LK-09).
     */
    @Nullable
    private SelectStateResult temporaryStorage;
    private boolean allowedToScheduleNextTick = true;
    /** The property functions' data of the batches being copied, the latest last — Unreal's evaluation scope stack. */
    private final List<EvaluationScope> evaluationScopes = new ArrayList<>();
    /** Where a copy's source is now ({@link #resolveDataHandle}), made once. */
    private final java.util.function.Function<StateTreeDataHandle, Object> resolver = this::resolveDataHandle;

    public StateTreeExecutionContext(Object owner, StateTree tree, StateTreeInstanceData instanceData) {
        this.owner = owner;
        this.rootTree = tree;
        this.storage = instanceData;
        List<StateTreeSchema.ContextDataDesc> descs = tree.schema.contextData();
        this.contextData = new Object[descs.size()];
        if (contextData.length > 0) {
            contextData[0] = owner;
        }
    }

    public void setLog(StateTreeLog log) {
        this.log = log;
    }

    /** Where this run says what went wrong — a node's own messages go here too (Unreal's {@code UE_VLOG} to the owner). */
    public StateTreeLog getLog() {
        return log;
    }

    // =====================================================================================================================
    // The debugger's trace — Unreal's UE_STATETREE_DEBUG_* macros: each a no-op unless the run is recorded (StateTreeTrace)
    // =====================================================================================================================

    /** Whether the run is being recorded for the debugger — what a node asks before it words {@link #setNodeCustomTraceText}. */
    public boolean isTracing() {
        return storage.trace != null;
    }

    /**
     * What the node being run says of itself on its next trace event — Unreal's {@code SET_NODE_CUSTOM_TRACE_TEXT}
     * ({@code StateTreeNodeBase.h:14-24}): {@code override} shows it instead of the node's data, else beside it. A built-in
     * condition writes the test it made ("5 > 3").
     */
    public void setNodeCustomTraceText(boolean override, String text) {
        if (storage.trace != null) {
            storage.trace.setCustomText(text, override);
        }
    }

    private void tracePhasePush(UpdatePhase phase, @Nullable StateTree tree, int state) {
        if (storage.trace != null) {
            storage.trace.phasePush(phase, tree, state);
        }
    }

    private void tracePhasePop(UpdatePhase phase) {
        if (storage.trace != null) {
            storage.trace.phasePop(phase);
        }
    }

    private void traceState(StateTreeTraceEventType type, StateTree tree, int state) {
        if (storage.trace != null && StateTreeStateHandle.isValid(state)) {
            storage.trace.state(type, tree, state);
        }
    }

    private void traceTask(StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data,
                           StateTreeRunStatus status) {
        if (storage.trace != null) {
            storage.trace.task(type, tree, node, data, status);
        }
    }

    private void traceEvaluator(StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data) {
        if (storage.trace != null) {
            storage.trace.evaluator(type, tree, node, data);
        }
    }

    private void traceCondition(StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data) {
        if (storage.trace != null) {
            storage.trace.condition(type, tree, node, data);
        }
    }

    private void traceTransition(StateTreeTraceEventType type, TransitionSource source) {
        if (storage.trace != null) {
            storage.trace.transition(type, source.type(), source.tree(), source.index(), source.target(), source.priority());
        }
    }

    /** An asset's transition — its source made only while recording: every transition evaluated each tick says this. */
    private void traceTransition(StateTreeTraceEventType type, StateTree tree, int transitionIndex) {
        if (storage.trace != null) {
            traceTransition(type, TransitionSource.asset(tree, transitionIndex));
        }
    }

    /** ⚠️ A message that has to be put together is put together under {@link #isTracing()}: nothing is built for nobody. */
    private void traceLog(StateTreeTraceEvent.Verbosity verbosity, String message) {
        if (storage.trace != null) {
            storage.trace.log(verbosity, message);
        }
    }

    private void traceActiveStates() {
        if (storage.trace != null) {
            storage.trace.activeStates(exec().activeFrames);
        }
    }

    /**
     * Unreal's {@code SetUpdatePhaseInExecutionState} (EC:1441-1459): the run's phase, the old one's trace scope closed and
     * the new one's opened.
     */
    private void setUpdatePhase(UpdatePhase phase) {
        StateTreeExecutionState exec = exec();
        if (exec.currentPhase == phase) {
            return;
        }
        if (exec.currentPhase != UpdatePhase.UNSET) {
            tracePhasePop(exec.currentPhase);
        }
        exec.currentPhase = phase;
        if (phase != UpdatePhase.UNSET) {
            tracePhasePush(phase, null, StateTreeStateHandle.INVALID);
        }
    }

    /**
     * Where a requested transition came from — Unreal's {@code FStateTreeTransitionSource} ({@code StateTreeExecutionTypes.h
     * :599-660}): one of an asset's ({@code index} its compiled index), one asked for from outside the pass, or the run's own
     * jump back to the root.
     */
    record TransitionSource(StateTreeTraceEvent.SourceType type, StateTree tree, int index, int target,
                            TransitionPriority priority) {
        static TransitionSource asset(StateTree tree, int index) {
            StateTreeCompactTransition transition = tree.transitions[index];
            return new TransitionSource(StateTreeTraceEvent.SourceType.ASSET, tree, index, transition.state,
                    transition.priority);
        }

        static TransitionSource of(StateTreeTraceEvent.SourceType type, StateTree tree, int target,
                                   TransitionPriority priority) {
            return new TransitionSource(type, tree, -1, target, priority);
        }
    }

    public void setExternalDataCollector(@Nullable ExternalDataCollector collector) {
        this.collector = collector;
        collectedExternal.clear();
        activeExternalCollected = false;
    }

    /** Sets a context item other than the owner (index 0). */
    public void setContextData(int index, Object value) {
        contextData[index] = value;
    }

    /**
     * Unreal's {@code SetLinkedStateTreeOverrides} (EC:1197-1282): a copy of {@code overrides} is what this context's Linked
     * Asset states look up as they are made ({@link #getLinkedStateTreeOverrideForTag}) — each tree ready to run, handing the
     * context it needs (this tree's to it, L.17), with a schema of this tree's class. One that is not ⇒ its error, and no
     * overrides at all: the ones set before taken off too. The extension is told when they changed.
     */
    public void setLinkedStateTreeOverrides(@Nullable StateTreeReferenceOverrides overrides) {
        if (!isValid()) {
            log.warning("SetLinkedStateTreeOverrides: StateTree context is not initialized properly ('" + owner
                    + "' using StateTree '" + rootTree + "')");
            return;
        }
        StateTreeReferenceOverrides given = overrides != null ? overrides : new StateTreeReferenceOverrides();
        boolean valid = true;
        for (StateTreeReferenceOverrides.Item item : given.getOverrideItems()) {
            StateTree tree = item.stateTreeReference().getStateTree();
            if (tree == null) {
                continue;
            }
            String problem = !tree.isReadyToRun() ? "the tree is not initialized properly"
                    : !rootTree.hasCompatibleContextData(tree) ? "the tree context data is not compatible"
                    : tree.schema == null ? "the tree does not have a schema"
                    : rootTree.schema.getClass() != tree.schema.getClass() ? "their schemas don't match" : null;
            if (problem != null) {
                log.error("SetLinkedStateTreeOverrides: '" + owner + "' using StateTree '" + rootTree
                        + "' trying to set override '" + tree + "' but " + problem + ".");
                valid = false;
                break;
            }
        }
        boolean changed = false;
        if (valid) {
            linkedAssetStateTreeOverrides = given.copy();
            changed = !linkedAssetStateTreeOverrides.getOverrideItems().isEmpty();
        } else if (!linkedAssetStateTreeOverrides.getOverrideItems().isEmpty()) {
            linkedAssetStateTreeOverrides = new StateTreeReferenceOverrides();
            changed = true;
        }
        if (changed && exec().executionExtension != null) {
            exec().executionExtension.onLinkedStateTreeOverridesSet(linkedAssetStateTreeOverrides);
        }
    }

    /**
     * Unreal's {@code GetLinkedStateTreeOverrideForTag} (EC:1284-1295): the first override whose tag {@code stateTag} is, or
     * is under — Unreal's {@code MatchesTag}, though its item says "exact tag" (L.16); null when none.
     */
    @Nullable
    public StateTreeReference getLinkedStateTreeOverrideForTag(GameplayTag stateTag) {
        for (StateTreeReferenceOverrides.Item item : linkedAssetStateTreeOverrides.getOverrideItems()) {
            if (stateTag.matches(item.stateTag())) {
                return item.stateTreeReference();
            }
        }
        return null;
    }

    public Object getOwner() {
        return owner;
    }

    public StateTree getStateTree() {
        return rootTree;
    }

    public StateTreeInstanceData getInstanceDataStorage() {
        return storage;
    }

    private StateTreeExecutionState exec() {
        return storage.executionState;
    }

    /** Unreal's {@code IsValid}: a tree ready to run. */
    public boolean isValid() {
        return rootTree.isReadyToRun();
    }

    /**
     * Unreal's {@code SetGlobalParameters} (EC:3526-3536): the run's global parameters made {@code parameters} — only when
     * they are the tree's own struct; false, and nothing set, otherwise.
     */
    public boolean setGlobalParameters(StateTreePropertyBag parameters) {
        if (!rootTree.defaultParameters.sameStruct(parameters)) {
            log.error("SetGlobalParameters: Parameters must be of the same struct type. Make sure to migrate the provided "
                    + "parameters to the same type as the StateTree default parameters.");
            return false;
        }
        storage.setGlobalParameters(parameters);
        return true;
    }

    /**
     * Unreal's {@code CollectActiveExternalData} (EC:3415-3450): every active frame given its tree's external data — one
     * running the same tree as the frame before it shares that one's; kept until a Stop or a new collector. False when a
     * tree's cannot be collected.
     */
    private boolean collectActiveExternalData() {
        if (activeExternalCollected) {
            return true;
        }
        boolean ok = true;
        StateTreeExecutionFrame previous = null;
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            frame.externalData = previous != null && previous.tree == frame.tree ? previous.externalData
                    : collectExternalData(frame.tree);
            ok &= frame.externalData != null;
            previous = frame;
        }
        activeExternalCollected = ok;
        return ok;
    }

    /**
     * Unreal's {@code CollectExternalData} (EC:3452-3524): {@code tree}'s external data, collected once by this context —
     * null when the collector fails, asked again next time (EC:3478-3484), or when a required item is missing, which is kept.
     */
    @Nullable
    private Object[] collectExternalData(StateTree tree) {
        Object[] cached = collectedExternal.get(tree);
        if (cached != null) {
            return cached == COLLECT_FAILED ? null : cached;
        }
        List<StateTreeLinker.ExternalDataDesc> descs = tree.externalData();
        Object[] data = new Object[descs.size()];
        boolean ok = true;
        if (!descs.isEmpty()) {
            if (collector != null && !collector.collect(this, tree, descs, data)) {
                return null;
            }
            for (int i = 0; ok && i < descs.size(); i++) {
                ok = !descs.get(i).required() || data[i] != null;
            }
        }
        collectedExternal.put(tree, ok ? data : COLLECT_FAILED);
        return ok ? data : null;
    }

    // =====================================================================================================================
    // Start / Stop / Tick — doc 52 research ue-selection-enter-exit.md D
    // =====================================================================================================================

    public StateTreeRunStatus start() {
        return start(StartParameters.DEFAULT);
    }

    /** Unreal's {@code Start} (EC:1461-1673, spec D.1). */
    public StateTreeRunStatus start(StartParameters params) {
        if (!isValid()) {
            log.warning("StateTree: Start failed — the tree is not ready to run.");
            return StateTreeRunStatus.FAILED;
        }
        if (exec().currentPhase != UpdatePhase.UNSET) {
            log.error("StateTree: Start called while the tree is running a phase (reentrant).");
            return StateTreeRunStatus.FAILED;
        }
        if (exec().treeRunStatus == StateTreeRunStatus.RUNNING) {
            stop(StateTreeRunStatus.STOPPED);
        }
        boolean wasAllowed = allowedToScheduleNextTick;
        allowedToScheduleNextTick = false;
        SelectStateResult savedProcessed = temporaryStorage;
        try {
            storage.reset();
            StateTreeExecutionState exec = exec();
            exec.executionExtension = params.extension();
            if (params.sharedEventQueue() != null) {
                storage.setSharedEventQueue(params.sharedEventQueue());
            }
            StateTreePropertyBag defaults = rootTree.defaultParameters;
            if (params.globalParameters() != null && params.globalParameters().sameLayout(defaults)) {
                storage.globalParameters = params.globalParameters().copy();
            } else {
                storage.globalParameters = defaults.copy();
            }
            exec.randomStream.initialize(params.randomSeed() != null ? params.randomSeed() : (int) System.nanoTime());

            SelectStateResult selection = new SelectStateResult();
            // EC:1520-1521: the start's selection, made and entered, is the one weak contexts made in it remember
            temporaryStorage = selection;
            int initId = storage.generateUniqueId();
            // GetSelectStartStateInfo (EC:258-294): the root, or the tagged state under its top state
            int startState = StateTreeStateHandle.INVALID;
            int frameRoot = StateTreeStateHandle.INVALID;
            if (params.startStateTag() != null) {
                if (params.startStateTag().isValid()) {
                    int tagged = rootTree.findStateByTag(params.startStateTag(), params.startStateTagExact());
                    if (StateTreeStateHandle.isValid(tagged)) {
                        startState = tagged;
                        frameRoot = tagged;
                        for (int p = rootTree.states[tagged].parent; StateTreeStateHandle.isValid(p);
                             p = rootTree.states[p].parent) {
                            frameRoot = p;
                        }
                    }
                }
            } else if (rootTree.states.length > 0) {
                startState = StateTreeStateHandle.ROOT;
                frameRoot = StateTreeStateHandle.ROOT;
            }
            if (!StateTreeStateHandle.isValid(startState)) {
                log.warning("Start: The start state in tree " + rootTree + " could not be found. The overriding state tag is "
                        + "either invalid or no state corresponds to that tag.");
                return StateTreeRunStatus.FAILED;
            }
            StateTreeExecutionFrame frame0 = new StateTreeExecutionFrame(rootTree, frameRoot, initId, true);
            selection.temporaryFrames.add(frame0);
            frame0.externalData = collectExternalData(rootTree);
            if (frame0.externalData == null) {
                log.warning("Start: Failed to collect external data ('" + owner + "' using StateTree '" + rootTree + "')");
                return StateTreeRunStatus.FAILED;
            }
            // the run's creation traced first, then the phase (EC:1556-1563)
            if (storage.trace != null) {
                storage.trace.instance(StateTreeTraceEventType.PUSH, rootTree);
            }
            setUpdatePhase(UpdatePhase.START_TREE);
            selection.selectedFrames.add(frame0.frameId);
            StateTreeTransitionResult startTransition = new StateTreeTransitionResult();
            startTransition.changeType = StateChangeType.CHANGED;
            startTransition.currentRunStatus = StateTreeRunStatus.RUNNING;
            StateTreeRunStatus globals = startGlobalsForFrame(null, frame0, startTransition, false);
            if (globals == StateTreeRunStatus.RUNNING) {
                tickEvaluatorsForFrame(frame0, 0.0f);
                exec.treeRunStatus = StateTreeRunStatus.RUNNING;
                exec.lastTickStatus = StateTreeRunStatus.UNSET;
                SelectArgs args = new SelectArgs();
                args.activeStates = new ArrayList<>();
                args.source = new ActiveState(frame0.frameId, 0, StateTreeStateHandle.INVALID);
                args.targetTree = rootTree;
                args.targetState = startState;
                args.selectionRules = rootTree.stateSelectionRules;
                if (selectState(args, selection)) {
                    StateTreeTransitionResult transition = new StateTreeTransitionResult();
                    transition.targetState = frameRoot;
                    transition.currentRunStatus = StateTreeRunStatus.UNSET;
                    exec.lastTickStatus = enterState(selection, transition);
                    if (exec.lastTickStatus != StateTreeRunStatus.RUNNING) {
                        stateCompleted();
                    }
                    if (exec.activeFrames.isEmpty() || exec.activeFrames.get(0).activeStates.isEmpty()) {
                        globals = StateTreeRunStatus.FAILED;
                        exec.treeRunStatus = StateTreeRunStatus.FAILED;
                        log.error("Start: Failed to enter the initial state on '" + owner + "' using StateTree '" + rootTree
                                + "'. Check that the StateTree logic can always select a state at start.");
                    }
                } else {
                    globals = StateTreeRunStatus.FAILED;
                    exec.treeRunStatus = StateTreeRunStatus.FAILED;
                    log.error("Start: Failed to select initial state on '" + owner + "' using StateTree '" + rootTree
                            + "'. Check that the StateTree logic can always select a state at start.");
                }
            } else {
                exec.treeRunStatus = globals;
            }
            if (exec.treeRunStatus != StateTreeRunStatus.RUNNING) {
                StateTreeTransitionResult end = new StateTreeTransitionResult();
                end.targetState = StateTreeStateHandle.fromCompletionStatus(globals);
                end.currentRunStatus = globals;
                end.changeType = StateChangeType.CHANGED;
                stopGlobalsForFrame(null, frame0, end, false);
                // the first frame, whose globals started, may never have been listed: a selection that failed
                clearFrames(exec, List.of(frame0));
                exec.treeRunStatus = globals;
            }
            releaseSelection(selection);
            storage.resetTemporaryInstances();
            setUpdatePhase(UpdatePhase.UNSET);
            StateTreeRunStatus result = exec.treeRunStatus;
            if (exec.requestedStop != StateTreeRunStatus.UNSET && exec.treeRunStatus == StateTreeRunStatus.RUNNING) {
                traceLog(StateTreeTraceEvent.Verbosity.LOG, "Processing Deferred Stop");
                result = stop(exec.requestedStop);
            }
            return result;
        } catch (Throwable thrown) {
            abandonPhase();
            throw thrown;
        } finally {
            allowedToScheduleNextTick = wasAllowed;
            temporaryStorage = savedProcessed;
        }
    }

    /**
     * A node threw: the phase ends all the same, or every later Start and Tick would be refused as reentrant and every Stop
     * deferred (Unreal has no exceptions). The exception goes on out; a Stop then exits what was entered.
     */
    private void abandonPhase() {
        exec().currentPhase = UpdatePhase.UNSET;
        storage.resetTemporaryInstances();
        if (storage.trace != null) {
            storage.trace.abandonPhases();
        }
    }

    public StateTreeRunStatus stop() {
        return stop(StateTreeRunStatus.STOPPED);
    }

    /** Unreal's {@code Stop} (EC:1675-1752, spec D.2): deferred while the tree is busy. */
    public StateTreeRunStatus stop(StateTreeRunStatus completionStatus) {
        if (!isValid()) {
            log.warning("Stop: StateTree context is not initialized properly ('" + owner + "' using StateTree '" + rootTree
                    + "')");
            return StateTreeRunStatus.FAILED;
        }
        if (!collectActiveExternalData()) {
            log.warning("Stop: Failed to collect external data ('" + owner + "' using StateTree '" + rootTree + "')");
            return StateTreeRunStatus.FAILED;
        }
        StateTreeRunStatus status = completionStatus;
        if (status == StateTreeRunStatus.UNSET || status == StateTreeRunStatus.RUNNING) {
            status = StateTreeRunStatus.STOPPED;
        }
        StateTreeExecutionState exec = exec();
        if (exec.currentPhase != UpdatePhase.UNSET) {
            if (isTracing()) {
                traceLog(StateTreeTraceEvent.Verbosity.LOG, "Deferring Stop at end of " + exec.currentPhase.displayName);
            }
            exec.requestedStop = status;
            return StateTreeRunStatus.RUNNING;
        }
        boolean wasAllowed = allowedToScheduleNextTick;
        allowedToScheduleNextTick = false;
        try {
            setUpdatePhase(UpdatePhase.STOP_TREE);
            StateTreeRunStatus result = exec.treeRunStatus;
            if (exec.treeRunStatus == StateTreeRunStatus.RUNNING) {
                StateTreeTransitionResult transition = new StateTreeTransitionResult();
                transition.targetState = StateTreeStateHandle.fromCompletionStatus(status);
                transition.currentRunStatus = status;
                // taken before the exit, which lists them off as it stops each
                List<StateTreeExecutionFrame> ending = List.copyOf(exec.activeFrames);
                exitState(null, transition);
                clearFrames(exec, ending);
                result = status;
            }
            exec.treeRunStatus = status;
            // traced before the data goes, which every event's information needs (EC:1740-1743)
            if (storage.trace != null) {
                storage.trace.activeStates(List.of());
                storage.trace.phasePop(UpdatePhase.STOP_TREE);
                storage.trace.instance(StateTreeTraceEventType.POP, rootTree);
            }
            exec.currentPhase = UpdatePhase.UNSET;
            // Unreal's InstanceData.Reset(): a new execution state — the tree reads Unset again
            storage.reset();
            activeExternalCollected = false;
            return result;
        } catch (Throwable thrown) {
            abandonPhase();
            throw thrown;
        } finally {
            allowedToScheduleNextTick = wasAllowed;
        }
    }

    /** Unreal's {@code Tick} (EC:1812-1831): update tasks, then transitions. */
    public StateTreeRunStatus tick(float deltaTime) {
        boolean wasAllowed = allowedToScheduleNextTick;
        allowedToScheduleNextTick = false;
        try {
            StateTreeRunStatus prelude = tickPrelude();
            if (prelude != StateTreeRunStatus.RUNNING) {
                return prelude;
            }
            tickUpdateTasksInternal(deltaTime);
            tickTriggerTransitionsInternal();
            return tickPostlude();
        } catch (Throwable thrown) {
            abandonPhase();
            throw thrown;
        } finally {
            allowedToScheduleNextTick = wasAllowed;
        }
    }

    /** Unreal's {@code TickUpdateTasks}: only the task half of a tick. */
    public StateTreeRunStatus tickUpdateTasks(float deltaTime) {
        boolean wasAllowed = allowedToScheduleNextTick;
        allowedToScheduleNextTick = false;
        try {
            StateTreeRunStatus prelude = tickPrelude();
            if (prelude != StateTreeRunStatus.RUNNING) {
                return prelude;
            }
            tickUpdateTasksInternal(deltaTime);
            return tickPostlude();
        } catch (Throwable thrown) {
            abandonPhase();
            throw thrown;
        } finally {
            allowedToScheduleNextTick = wasAllowed;
        }
    }

    /** Unreal's {@code TickTriggerTransitions}: only the transition half of a tick. */
    public StateTreeRunStatus tickTriggerTransitions() {
        boolean wasAllowed = allowedToScheduleNextTick;
        allowedToScheduleNextTick = false;
        try {
            StateTreeRunStatus prelude = tickPrelude();
            if (prelude != StateTreeRunStatus.RUNNING) {
                return prelude;
            }
            tickTriggerTransitionsInternal();
            return tickPostlude();
        } catch (Throwable thrown) {
            abandonPhase();
            throw thrown;
        } finally {
            allowedToScheduleNextTick = wasAllowed;
        }
    }

    private StateTreeRunStatus tickPrelude() {
        if (!isValid()) {
            log.warning("StateTree: Tick failed — the tree is not ready to run.");
            return StateTreeRunStatus.FAILED;
        }
        if (!collectActiveExternalData()) {
            log.warning("StateTree: Tick failed — the external data could not be collected.");
            return StateTreeRunStatus.FAILED;
        }
        StateTreeExecutionState exec = exec();
        if (exec.treeRunStatus != StateTreeRunStatus.RUNNING) {
            return exec.treeRunStatus;
        }
        if (exec.currentPhase != UpdatePhase.UNSET) {
            log.error("StateTree: Tick called while the tree is running a phase (reentrant).");
            return StateTreeRunStatus.FAILED;
        }
        setUpdatePhase(UpdatePhase.TICK_STATE_TREE);
        return StateTreeRunStatus.RUNNING;
    }

    private StateTreeRunStatus tickPostlude() {
        StateTreeExecutionState exec = exec();
        setUpdatePhase(UpdatePhase.UNSET);
        StateTreeRunStatus result = exec.treeRunStatus;
        if (exec.requestedStop != StateTreeRunStatus.UNSET) {
            traceLog(StateTreeTraceEvent.Verbosity.LOG, "Processing Deferred Stop");
            result = stop(exec.requestedStop);
        }
        return result;
    }

    /** EC:1873-1963 (spec D.4). */
    private void tickUpdateTasksInternal(float deltaTime) {
        StateTreeExecutionState exec = exec();
        if (exec.requestedStop != StateTreeRunStatus.UNSET) {
            return;
        }
        float dt = Math.max(0.0f, deltaTime);
        for (StateTreeExecutionState.DelayedTransition delayed : exec.delayedTransitions) {
            delayed.timeLeft -= dt;
        }
        StateTreeRunStatus previous = exec.lastTickStatus;
        exec.lastTickStatus = tickTasks(dt);
        if (exec.lastTickStatus != StateTreeRunStatus.RUNNING && exec.requestedStop == StateTreeRunStatus.UNSET
                && previous == StateTreeRunStatus.RUNNING) {
            stateCompleted();
        }
        if (exec.requestedStop != StateTreeRunStatus.UNSET && isTracing()) {
            traceLog(StateTreeTraceEvent.Verbosity.LOG, "Global tasks completed (" + exec.requestedStop.displayName()
                    + "), stopping the tree");
        }
    }

    /** EC:1965-2033 (spec D.5): up to five transitions in one tick. */
    private void tickTriggerTransitionsInternal() {
        tracePhasePush(UpdatePhase.TICK_TRANSITIONS, null, StateTreeStateHandle.INVALID);
        try {
            StateTreeExecutionState exec = exec();
            if (exec.requestedStop != StateTreeRunStatus.UNSET) {
                return;
            }
            for (int iteration = 0; iteration < 5; iteration++) {
                try {
                    if (!applyTriggeredTransition()) {
                        break;
                    }
                } finally {
                    storage.resetTemporaryInstances();
                }
            }
        } finally {
            tracePhasePop(UpdatePhase.TICK_TRANSITIONS);
        }
    }

    /** One iteration of the loop (EC:1980-2032): false to stop iterating — the tree finished, or a state runs. */
    private boolean applyTriggeredTransition() {
        StateTreeExecutionState exec = exec();
        if (triggerTransitions()) {
            RequestedTransition applying = requested;
            tracePhasePush(UpdatePhase.APPLY_TRANSITIONS, null, StateTreeStateHandle.INVALID);
            try {
                if (applying.source != null) {
                    traceTransition(StateTreeTraceEventType.ON_TRANSITION, applying.source);
                }
                // taken before the exit, which lists off the frames it stops — all of them, when the tree finishes
                List<StateTreeExecutionFrame> before = List.copyOf(exec.activeFrames);
                exitState(applying.selection, applying.transition);
                if (StateTreeStateHandle.isCompletion(applying.transition.targetState)) {
                    exec.treeRunStatus = StateTreeStateHandle.toCompletionStatus(applying.transition.targetState);
                    // ExitState with no selection stopped every frame; Unreal only ensures it did
                    if (!exec.activeFrames.isEmpty()) {
                        StateTreeTransitionResult end = new StateTreeTransitionResult();
                        end.targetState = StateTreeStateHandle.fromCompletionStatus(exec.treeRunStatus);
                        end.currentRunStatus = exec.treeRunStatus;
                        for (int fi = exec.activeFrames.size() - 1; fi >= 0; fi--) {
                            stopGlobalsForFrame(fi > 0 ? exec.activeFrames.get(fi - 1) : null, exec.activeFrames.get(fi),
                                    end, true);
                        }
                    }
                    clearFrames(exec, before);
                    // ⚠️ not Unreal's: it traces no active states here, and its timeline goes on showing the states the tree
                    // just left until somebody stops it (ue-debugger.md §6 #18)
                    traceActiveStates();
                    requested = null;
                    return false;
                }
                StateTreeRunStatus status = enterState(applying.selection, applying.transition);
                requested = null;
                releaseSelection(applying.selection);
                exec.lastTickStatus = status;
                if (exec.lastTickStatus != StateTreeRunStatus.RUNNING) {
                    stateCompleted();
                }
            } finally {
                tracePhasePop(UpdatePhase.APPLY_TRANSITIONS);
            }
        }
        // ⏳ delegates: Unreal goes on while delegates were broadcast
        return exec.lastTickStatus != StateTreeRunStatus.RUNNING;
    }

    // =====================================================================================================================
    // Update tasks — spec D.4
    // =====================================================================================================================

    /** EC:4747-4921, in its trace scope (EC:4755). */
    private StateTreeRunStatus tickTasks(float deltaTime) {
        tracePhasePush(UpdatePhase.TICKING_TASKS, null, StateTreeStateHandle.INVALID);
        try {
            return tickTasksInScope(deltaTime);
        } finally {
            tracePhasePop(UpdatePhase.TICKING_TASKS);
        }
    }

    private StateTreeRunStatus tickTasksInScope(float deltaTime) {
        StateTreeExecutionState exec = exec();
        exec.hasPendingCompletedState = false;
        if (exec.activeFrames.isEmpty()) {
            return StateTreeRunStatus.FAILED;
        }
        int enabledTotal = 0;
        boolean shouldTick = true;
        for (int fi = 0; fi < exec.activeFrames.size(); fi++) {
            StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
            StateTreeExecutionFrame parent = fi > 0 ? exec.activeFrames.get(fi - 1) : null;
            if (frame.globalFrame) {
                StateTreeRunStatus frameResult = tickGlobalsForFrame(parent, frame, deltaTime);
                if (frameResult != StateTreeRunStatus.RUNNING) {
                    if (fi == 0) {
                        exec.requestedStop = StateTreeRunStatus.priority(exec.requestedStop, frameResult);
                    }
                    shouldTick = false;
                    break;
                }
            }
            StateTree tree = frame.tree;
            StateTreeExecutionFrame savedFrame = currentFrame;
            StateTreeExecutionFrame savedParent = currentParentFrame;
            int savedState = currentState;
            currentFrame = frame;
            currentParentFrame = parent;
            try {
                for (int si = 0; si < frame.activeStates.num(); si++) {
                    int handle = frame.activeStates.get(si);
                    int stateId = frame.activeStates.stateId(si);
                    StateTreeCompactState state = tree.states[handle];
                    StateTreeTasksStatus.View status = frame.status(handle);
                    currentState = handle;
                    // Unreal's scoped state (EC:4814): what its tasks did this tick nests under it
                    traceState(StateTreeTraceEventType.PUSH, tree, handle);
                    if (state.copyParameterBindingsOnTick && state.parameterBindingsBatch >= 0) {
                        StateTreeStateInstanceData data = frame.stateData.get(stateId);
                        if (data != null && data.parameters != null) {
                            copyBatch(tree, state.parameterBindingsBatch, data.parameters, false);
                        }
                    }
                    boolean stop = false;
                    if (state.shouldTickTasks(storage.eventQueue.hasEvents())) {
                        boolean result = tickTaskRange(frame, stateId, state.tasksBegin, state.tasksNum, status, shouldTick,
                                deltaTime);
                        shouldTick = result && !status.hasAnyFailed();
                        stop = !result;
                    }
                    enabledTotal += state.enabledTasksNum;
                    traceState(StateTreeTraceEventType.POP, tree, handle);
                    if (stop) {
                        break;
                    }
                }
            } finally {
                currentFrame = savedFrame;
                currentParentFrame = savedParent;
                currentState = savedState;
            }
        }
        StateTreeRunStatus first = StateTreeRunStatus.RUNNING;
        StateTreeRunStatus frames = StateTreeRunStatus.RUNNING;
        StateTreeRunStatus states = StateTreeRunStatus.RUNNING;
        for (int fi = 0; fi < exec.activeFrames.size(); fi++) {
            StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
            if (frame.globalFrame) {
                StateTreeRunStatus g = frame.globalStatus().completionRunStatus();
                if (fi == 0) {
                    first = g;
                }
                frames = StateTreeRunStatus.priority(frames, g);
            }
            for (int si = 0; si < frame.activeStates.num() && states != StateTreeRunStatus.FAILED; si++) {
                states = StateTreeRunStatus.priority(states,
                        frame.status(frame.activeStates.get(si)).completionRunStatus());
            }
        }
        if (first != StateTreeRunStatus.RUNNING) {
            exec.requestedStop = StateTreeRunStatus.priority(exec.requestedStop, frames);
        } else if (enabledTotal == 0 && states == StateTreeRunStatus.RUNNING && frames == StateTreeRunStatus.RUNNING) {
            StateTreeExecutionFrame last = exec.activeFrames.get(exec.activeFrames.size() - 1);
            if (!last.activeStates.isEmpty()) {
                last.status(last.activeStates.last()).setCompletionStatus(StateTreeRunStatus.SUCCEEDED.toTaskStatus());
            } else {
                last.globalStatus().setCompletionStatus(StateTreeRunStatus.SUCCEEDED.toTaskStatus());
            }
            states = StateTreeRunStatus.SUCCEEDED;
        }
        exec.hasPendingCompletedState = states != StateTreeRunStatus.RUNNING || frames != StateTreeRunStatus.RUNNING;
        return states;
    }

    /** EC:4923-5037: one state's (or the global) tasks. */
    private boolean tickTaskRange(StateTreeExecutionFrame frame, int stateId, int begin, int num,
                                  StateTreeTasksStatus.View status, boolean shouldTick, float deltaTime) {
        StateTree tree = frame.tree;
        for (int k = 0; k < num; k++) {
            int t = begin + k;
            StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
            if (!task.taskEnabled) {
                continue;
            }
            if (t > frame.activeNodeIndex) {
                shouldTick = false;
                break;
            }
            boolean hasEvents = storage.eventQueue.hasEvents();
            boolean running = status.isRunning(k);
            boolean needs = shouldTick && running
                    && (task.shouldCallTick || (hasEvents && task.shouldCallTickOnlyOnEvents));
            Object data = stateId == 0 ? frame.globalInstances[tree.globalInstanceIndex(t)] : nodeData(frame, stateId, t);
            if (needs && task.bindingsBatch >= 0 && task.shouldCopyBoundPropertiesOnTick) {
                copyInputBindings(task, data);
            }
            if (!needs) {
                if (!running && shouldTick && status.hasAnyFailed()) {
                    shouldTick = false;
                }
                continue;
            }
            StateTreeRunStatus result;
            StateTreeNodeBase savedNode = currentNode;
            Object savedData = currentNodeData;
            currentNode = task;
            currentNodeData = data;
            try {
                result = task.tick(this, deltaTime);
            } finally {
                currentNode = savedNode;
                currentNodeData = savedData;
            }
            int current = status.setTaskStatusWithPriority(k, result.toTaskStatus(), null);
            result = StateTreeRunStatus.fromTaskStatus(current);
            if (result != StateTreeRunStatus.FAILED) {
                copyOutputBindings(task, data);
            }
            traceTask(result != StateTreeRunStatus.RUNNING ? StateTreeTraceEventType.ON_TASK_COMPLETED
                    : StateTreeTraceEventType.ON_TICKED, tree, t, data, result);
            if (status.isConsidered(k) && result == StateTreeRunStatus.FAILED) {
                shouldTick = false;
                break;
            }
        }
        return shouldTick;
    }

    // =====================================================================================================================
    // Global evaluators and tasks — spec C.9
    // =====================================================================================================================

    /**
     * EC:4349-4537. {@code onActiveInstances}: the frame runs already, its globals started as it is entered — Unreal's
     * {@code StartGlobalsForFrameOnActiveInstances}; else they start while it is selected ({@code ...WithValidation}), which
     * its trace tells apart by the phase.
     */
    private StateTreeRunStatus startGlobalsForFrame(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame,
                                                    StateTreeTransitionResult transition, boolean onActiveInstances) {
        if (!frame.globalFrame) {
            return StateTreeRunStatus.RUNNING;
        }
        UpdatePhase phase = onActiveInstances ? UpdatePhase.START_GLOBAL_TASKS : UpdatePhase.START_GLOBAL_TASKS_FOR_SELECTION;
        tracePhasePush(phase, null, StateTreeStateHandle.INVALID);
        frame.haveEntered = true;
        StateTree tree = frame.tree;
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = StateTreeStateHandle.INVALID;
        try {
            for (int e = tree.evaluatorsBegin; e < tree.evaluatorsEnd(); e++) {
                StateTreeEvaluatorBase evaluator = (StateTreeEvaluatorBase) tree.nodes[e];
                frame.activeNodeIndex = e;
                Object data = frame.globalInstances[tree.globalInstanceIndex(e)];
                copyInputBindings(evaluator, data);
                callNode(evaluator, data, () -> evaluator.treeStart(this));
                traceEvaluator(StateTreeTraceEventType.ON_TREE_STARTED, tree, e, data);
                copyOutputBindings(evaluator, data);
            }
            StateTreeRunStatus result = StateTreeRunStatus.RUNNING;
            StateTreeTasksStatus.View globalStatus = frame.globalStatus();
            StateTreeTransitionResult tr = transition.copy();
            tr.currentState = StateTreeStateHandle.INVALID;
            for (int k = 0; k < tree.globalTasksNum; k++) {
                int t = tree.globalTasksBegin + k;
                StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                if (!task.taskEnabled) {
                    continue;
                }
                frame.activeNodeIndex = t;
                Object data = frame.globalInstances[tree.globalInstanceIndex(t)];
                copyInputBindings(task, data);
                StateTreeRunStatus r = callNode(task, data, () -> task.enterState(this, tr));
                int current = globalStatus.setTaskStatusWithPriority(k, r.toTaskStatus(), null);
                r = StateTreeRunStatus.fromTaskStatus(current);
                if (r != StateTreeRunStatus.FAILED) {
                    copyOutputBindings(task, data);
                }
                traceTask(StateTreeTraceEventType.ON_ENTERED, tree, t, data, r);
                if (globalStatus.isConsidered(k)) {
                    result = StateTreeRunStatus.priority(result, r);
                    if (result == StateTreeRunStatus.FAILED) {
                        break;
                    }
                }
            }
            return result;
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
            tracePhasePop(phase);
        }
    }

    /**
     * EC:4629-4720: global tasks exit in reverse, then evaluators stop in reverse. {@code onActiveInstances} as
     * {@link #startGlobalsForFrame}: a running frame's ({@code StopGlobalsForFrameOnActiveInstances}), or one a selection
     * started ({@code ...WithValidation}).
     */
    private void stopGlobalsForFrame(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame,
                                     StateTreeTransitionResult transition, boolean onActiveInstances) {
        if (!frame.globalFrame || !frame.haveEntered) {
            return;
        }
        UpdatePhase phase = onActiveInstances ? UpdatePhase.STOP_GLOBAL_TASKS : UpdatePhase.STOP_GLOBAL_TASKS_FOR_SELECTION;
        tracePhasePush(phase, null, StateTreeStateHandle.INVALID);
        StateTree tree = frame.tree;
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = StateTreeStateHandle.INVALID;
        try {
            StateTreeTransitionResult tr = transition.copy();
            tr.currentState = StateTreeStateHandle.INVALID;
            for (int t = Math.min(frame.activeNodeIndex + 1, tree.globalTasksEnd()) - 1; t >= tree.globalTasksBegin; t--) {
                StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                Object data = frame.globalInstances[tree.globalInstanceIndex(t)];
                if (task.taskEnabled) {
                    callNode(task, data, () -> {
                        task.exitState(this, tr);
                        return null;
                    });
                    copyOutputBindings(task, data);
                    // the transition's status, not the task's own — as Unreal traces it (EC:4679)
                    traceTask(StateTreeTraceEventType.ON_EXITED, tree, t, data, tr.currentRunStatus);
                }
                frame.activeNodeIndex = t - 1;
            }
            for (int e = Math.min(frame.activeNodeIndex + 1, tree.evaluatorsEnd()) - 1; e >= tree.evaluatorsBegin; e--) {
                StateTreeEvaluatorBase evaluator = (StateTreeEvaluatorBase) tree.nodes[e];
                Object data = frame.globalInstances[tree.globalInstanceIndex(e)];
                callNode(evaluator, data, () -> evaluator.treeStop(this));
                traceEvaluator(StateTreeTraceEventType.ON_TREE_STOPPED, tree, e, data);
                copyOutputBindings(evaluator, data);
                frame.activeNodeIndex = e - 1;
            }
            frame.activeNodeIndex = -1;
            frame.haveEntered = false;
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
            tracePhasePop(phase);
        }
    }

    /** EC:4261-4302. */
    private StateTreeRunStatus tickGlobalsForFrame(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame,
                                                   float deltaTime) {
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = StateTreeStateHandle.INVALID;
        try {
            tickEvaluatorsForFrame(frame, deltaTime);
            StateTree tree = frame.tree;
            StateTreeTasksStatus.View globalStatus = frame.globalStatus();
            if (!globalStatus.hasAnyFailed() && tree.shouldTickGlobalTasks(storage.eventQueue.hasEvents())) {
                tickTaskRange(frame, 0, tree.globalTasksBegin, tree.globalTasksNum, globalStatus, true, deltaTime);
            }
            return globalStatus.completionRunStatus();
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
        }
    }

    private void tickEvaluatorsForFrame(StateTreeExecutionFrame frame, float deltaTime) {
        StateTree tree = frame.tree;
        StateTreeExecutionFrame savedFrame = currentFrame;
        currentFrame = frame;
        try {
            for (int e = tree.evaluatorsBegin; e < tree.evaluatorsEnd(); e++) {
                StateTreeEvaluatorBase evaluator = (StateTreeEvaluatorBase) tree.nodes[e];
                Object data = frame.globalInstances[tree.globalInstanceIndex(e)];
                copyInputBindings(evaluator, data);
                callNode(evaluator, data, () -> evaluator.tick(this, deltaTime));
                traceEvaluator(StateTreeTraceEventType.ON_TICKED, tree, e, data);
                copyOutputBindings(evaluator, data);
            }
        } finally {
            currentFrame = savedFrame;
        }
    }

    // =====================================================================================================================
    // Trigger transitions — spec D.6 / transitions spec A.5
    // =====================================================================================================================

    private record Handler(int frameIndex, int state, int stateId, int task, TransitionPriority priority) {
        boolean isTask() {
            return task >= 0;
        }
    }

    /** EC:5734-6386. */
    private boolean triggerTransitions() {
        return triggerTransitions(-1);
    }

    /**
     * EC:5734-6386; {@code completedSubtreeParentFrameIndex}, when not −1, is the frame whose Linked state a sub-frame just
     * completed (step 6): the pass runs again from that frame up, the sub-frame's own transitions not looked at again.
     */
    private boolean triggerTransitions(int completedSubtreeParentFrameIndex) {
        StateTreeExecutionState exec = exec();
        tracePhasePush(UpdatePhase.TRIGGER_TRANSITIONS, null, StateTreeStateHandle.INVALID);
        boolean wasAllowed = allowDirectTransitions;
        allowDirectTransitions = true;
        if (storage.trace != null && storage.eventQueue.hasEvents()) {
            traceLog(StateTreeTraceEvent.Verbosity.LOG, "Trigger transitions with events: " + eventsAsString());
        }
        // EC:5758: what was asked for before is let go
        if (requested != null) {
            releaseSelection(requested.selection);
        }
        requested = null;
        // set when this pass handed over to the one for the frame above: that one ends the phase (EC:5766-5779)
        boolean fromSubtree = false;
        try {
            // 1. buffered requests
            List<StateTreeInstanceData.TransitionRequest> requests = new ArrayList<>(storage.transitionRequests);
            storage.transitionRequests.clear();
            for (StateTreeInstanceData.TransitionRequest request : requests) {
                StateTreeExecutionFrame frame = findActiveFrame(request.sourceFrameId());
                if (frame != null && frame.activeStates.containsId(request.sourceStateId())) {
                    TransitionArgs args = new TransitionArgs();
                    args.priority = request.priority();
                    args.fallback = request.fallback();
                    if (requestTransitionInternal(frame, request.sourceStateId(), frame.tree, request.targetState(), args)) {
                        requested.source = TransitionSource.of(StateTreeTraceEvent.SourceType.EXTERNAL_REQUEST, frame.tree,
                                request.targetState(), request.priority());
                    }
                }
            }

            // 2. expired delays (swap removal)
            List<StateTreeExecutionState.DelayedTransition> expired = new ArrayList<>();
            List<StateTreeExecutionState.DelayedTransition> delays = exec.delayedTransitions;
            int di = 0;
            while (di < delays.size()) {
                if (delays.get(di).timeLeft <= 0.0f) {
                    expired.add(delays.get(di));
                    removeAtSwap(delays, di);
                } else {
                    di++;
                }
            }

            // 3. handlers, deepest frame first, leaf to root — from the frame above a completed sub-frame when there is one:
            // "We do not want to evaluate the transition from that sub-frame." (EC:5864-5867)
            List<Handler> handlers = new ArrayList<>();
            if (!exec.activeFrames.isEmpty()) {
                boolean hasEvents = storage.eventQueue.hasEvents();
                int lastFrame = completedSubtreeParentFrameIndex >= 0 ? completedSubtreeParentFrameIndex
                        : exec.activeFrames.size() - 1;
                for (int fi = lastFrame; fi >= 0; fi--) {
                    StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
                    StateTree tree = frame.tree;
                    int activeNode = frame.activeNodeIndex;
                    for (int si = frame.activeStates.num() - 1; si >= 0; si--) {
                        int handle = frame.activeStates.get(si);
                        int id = frame.activeStates.stateId(si);
                        StateTreeCompactState state = tree.states[handle];
                        if (state.hasTransitionTasks) {
                            for (int t = Math.min(activeNode + 1, state.tasksBegin + state.tasksNum) - 1;
                                 t >= state.tasksBegin; t--) {
                                StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                                if (task.shouldAffectTransitions && task.taskEnabled) {
                                    handlers.add(new Handler(fi, handle, id, t, task.transitionHandlingPriority));
                                }
                            }
                        }
                        boolean hasExpired = false;
                        for (StateTreeExecutionState.DelayedTransition delayed : expired) {
                            if (delayed.stateId == id) {
                                hasExpired = true;
                                break;
                            }
                        }
                        if (state.shouldTickTransitions(hasEvents, false) || state.hasTransitionTasks || hasExpired) {
                            handlers.add(new Handler(fi, handle, id, -1, TransitionPriority.NORMAL));
                        }
                    }
                    if (frame.globalFrame && tree.hasGlobalTransitionTasks) {
                        for (int t = Math.min(activeNode + 1, tree.globalTasksEnd()) - 1; t >= tree.globalTasksBegin; t--) {
                            StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                            if (task.shouldAffectTransitions && task.taskEnabled) {
                                handlers.add(new Handler(fi, StateTreeStateHandle.INVALID, 0, t,
                                        task.transitionHandlingPriority));
                            }
                        }
                    }
                }
                // stable sort, priority descending
                List<Handler> sorted = new ArrayList<>(handlers);
                sorted.sort((a, b) -> b.priority().compareTo(a.priority()));
                handlers = sorted;
            }

            // 4. tick / event / delayed transitions
            for (Handler handler : handlers) {
                StateTreeExecutionFrame frame = exec.activeFrames.get(handler.frameIndex());
                StateTreeExecutionFrame parent = handler.frameIndex() > 0
                        ? exec.activeFrames.get(handler.frameIndex() - 1) : null;
                StateTreeExecutionFrame savedFrame = currentFrame;
                StateTreeExecutionFrame savedParent = currentParentFrame;
                int savedState = currentState;
                currentFrame = frame;
                currentParentFrame = parent;
                currentState = handler.state();
                // Unreal's scoped state per handler (EC:5951)
                traceState(StateTreeTraceEventType.PUSH, frame.tree, handler.state());
                try {
                    StateTree tree = frame.tree;
                    if (handler.isTask()) {
                        StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[handler.task()];
                        if (!task.taskEnabled) {
                            continue;
                        }
                        Object data = handler.state() == StateTreeStateHandle.INVALID
                                ? frame.globalInstances[tree.globalInstanceIndex(handler.task())]
                                : nodeData(frame, handler.stateId(), handler.task());
                        copyInputBindings(task, data);
                        traceTask(StateTreeTraceEventType.ON_EVALUATING, tree, handler.task(), data,
                                StateTreeRunStatus.RUNNING);
                        callNode(task, data, () -> {
                            task.triggerTransitions(this);
                            return null;
                        });
                        continue;
                    }
                    StateTreeCompactState state = tree.states[handler.state()];
                    for (int k = 0; k < state.transitionsNum; k++) {
                        int transitionIndex = state.transitionsBegin + k;
                        StateTreeCompactTransition transition = tree.transitions[transitionIndex];
                        if (!transition.enabled) {
                            continue;
                        }
                        if (requested != null && !transition.priority.isAbove(requested.transition.priority)) {
                            continue;
                        }
                        if (TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_COMPLETED)) {
                            continue;
                        }
                        if (transition.hasDelay()) {
                            boolean fired = false;
                            for (StateTreeExecutionState.DelayedTransition delayed : expired) {
                                if (delayed.stateId != handler.stateId() || delayed.transitionIndex != transitionIndex) {
                                    continue;
                                }
                                TransitionArgs args = new TransitionArgs();
                                args.priority = transition.priority;
                                args.transitionEvent = delayed.capturedEvent;
                                args.fallback = transition.fallback;
                                args.selectionRules = transition.selectionRules(SelectionRules.NONE);
                                if (requestTransitionInternal(frame, handler.stateId(), tree, transition.state, args)) {
                                    if (delayed.capturedEvent != null && transition.consumeEventOnSelect) {
                                        consumeEvent(delayed.capturedEvent);
                                    }
                                    requested.source = TransitionSource.asset(tree, transitionIndex);
                                    fired = true;
                                    break;
                                }
                            }
                            if (fired) {
                                continue;
                            }
                        }
                        List<StateTreeEvent.Shared> events = triggerEvents(transition, null);
                        for (StateTreeEvent.Shared event : events) {
                            StateTreeEvent.Shared savedEvent = currentTransitionEvent;
                            currentTransitionEvent = event;
                            boolean passed;
                            try {
                                traceTransition(StateTreeTraceEventType.ON_EVALUATING, tree, transitionIndex);
                                passed = testAllConditions(parent, frame, handler.state(), transition.conditionsBegin,
                                        transition.conditionsNum, true, UpdatePhase.TRANSITION_CONDITIONS);
                            } finally {
                                currentTransitionEvent = savedEvent;
                            }
                            if (!passed) {
                                continue;
                            }
                            if (transition.hasDelay()) {
                                int hash = event != null ? System.identityHashCode(event) : 0;
                                boolean pending = false;
                                for (StateTreeExecutionState.DelayedTransition delayed : exec.delayedTransitions) {
                                    if (delayed.stateId == handler.stateId() && delayed.transitionIndex == transitionIndex
                                            && delayed.capturedEventHash == hash) {
                                        pending = true;
                                        break;
                                    }
                                }
                                if (pending) {
                                    continue;
                                }
                                float duration = transition.delay.randomDuration(exec.randomStream);
                                if (duration > 0.0f) {
                                    exec.delayedTransitions.add(new StateTreeExecutionState.DelayedTransition(
                                            handler.stateId(), transitionIndex, duration, event, hash));
                                    continue;
                                }
                            }
                            traceTransition(StateTreeTraceEventType.ON_REQUESTING, tree, transitionIndex);
                            TransitionArgs args = new TransitionArgs();
                            args.priority = transition.priority;
                            args.transitionEvent = event;
                            args.fallback = transition.fallback;
                            args.selectionRules = transition.selectionRules(SelectionRules.NONE);
                            if (requestTransitionInternal(frame, handler.stateId(), tree, transition.state, args)) {
                                if (event != null && transition.consumeEventOnSelect) {
                                    consumeEvent(event);
                                }
                                requested.source = TransitionSource.asset(tree, transitionIndex);
                                break;
                            }
                        }
                    }
                } finally {
                    currentFrame = savedFrame;
                    currentParentFrame = savedParent;
                    currentState = savedState;
                    traceState(StateTreeTraceEventType.POP, frame.tree, handler.state());
                }
            }

            // 5. completion — only if nothing was requested
            boolean processSubtreeCompletion = true;
            if (requested == null && (exec.lastTickStatus != StateTreeRunStatus.RUNNING || exec.hasPendingCompletedState)) {
                StateTreeRunStatus completed = StateTreeRunStatus.UNSET;
                int startFrame = -1;
                int startState = -1;
                for (int fi = 0; fi < exec.activeFrames.size(); fi++) {
                    StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
                    if (frame.globalFrame) {
                        StateTreeRunStatus g = frame.globalStatus().completionRunStatus();
                        if (g != StateTreeRunStatus.RUNNING) {
                            if (fi == 0) {
                                exec.requestedStop = StateTreeRunStatus.priority(exec.requestedStop, g);
                                break;
                            }
                            // EC:6168-6189 (GlobalTasksCompleteOwningFrame, on by default): a linked asset's global tasks
                            // complete the Linked Asset state that runs it, and the search starts there — the asset's own
                            // states not looked at
                            StateTreeExecutionFrame parentFrame = exec.activeFrames.get(fi - 1);
                            int linkedState = parentFrame.activeStates.isEmpty() ? StateTreeStateHandle.INVALID
                                    : parentFrame.activeStates.last();
                            if (StateTreeStateHandle.isValid(linkedState)) {
                                parentFrame.status(linkedState).setCompletionStatus(g.toTaskStatus());
                                exec.hasPendingCompletedState = true;
                                completed = g;
                                startFrame = fi - 1;
                                startState = parentFrame.activeStates.num() - 1;
                                break;
                            }
                        }
                    }
                    for (int si = 0; si < frame.activeStates.num(); si++) {
                        StateTreeRunStatus s = frame.status(frame.activeStates.get(si)).completionRunStatus();
                        if (s != StateTreeRunStatus.RUNNING) {
                            completed = s;
                            startFrame = fi;
                            startState = si;
                            break;
                        }
                    }
                    if (completed != StateTreeRunStatus.UNSET) {
                        break;
                    }
                }
                if (completed != StateTreeRunStatus.UNSET) {
                    boolean succeeded = completed == StateTreeRunStatus.SUCCEEDED;
                    boolean failed = completed == StateTreeRunStatus.FAILED;
                    boolean stopped = completed == StateTreeRunStatus.STOPPED;
                    int trigger = succeeded ? TransitionTrigger.ON_STATE_SUCCEEDED : TransitionTrigger.ON_STATE_FAILED;
                    outer:
                    for (int fi = startFrame; fi >= 0; fi--) {
                        StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
                        StateTreeExecutionFrame parent = fi > 0 ? exec.activeFrames.get(fi - 1) : null;
                        StateTree tree = frame.tree;
                        StateTreeExecutionFrame savedFrame = currentFrame;
                        StateTreeExecutionFrame savedParent = currentParentFrame;
                        int savedState = currentState;
                        currentFrame = frame;
                        currentParentFrame = parent;
                        try {
                            for (int si = fi == startFrame ? startState : frame.activeStates.num() - 1; si >= 0; si--) {
                                int handle = frame.activeStates.get(si);
                                StateTreeCompactState state = tree.states[handle];
                                if (!state.shouldTickCompletionTransitions(succeeded, failed)) {
                                    continue;
                                }
                                currentState = handle;
                                // a scope per state whose completion transitions are looked at (EC:6243)
                                tracePhasePush(UpdatePhase.TRIGGER_TRANSITIONS, tree, handle);
                                try {
                                    for (int k = 0; k < state.transitionsNum; k++) {
                                        int transitionIndex = state.transitionsBegin + k;
                                        StateTreeCompactTransition transition = tree.transitions[transitionIndex];
                                        if (!transition.enabled) {
                                            continue;
                                        }
                                        boolean accepted = !stopped ? TransitionTrigger.hasAny(transition.trigger, trigger)
                                                : transition.trigger == TransitionTrigger.ON_STATE_COMPLETED;
                                        if (!accepted) {
                                            continue;
                                        }
                                        traceTransition(StateTreeTraceEventType.ON_EVALUATING, tree, transitionIndex);
                                        if (testAllConditions(parent, frame, handle, transition.conditionsBegin,
                                                transition.conditionsNum, true, UpdatePhase.TRANSITION_CONDITIONS)) {
                                            traceTransition(StateTreeTraceEventType.ON_REQUESTING, tree,
                                                    transitionIndex);
                                            TransitionArgs args = new TransitionArgs();
                                            args.priority = TransitionPriority.NORMAL;
                                            args.fallback = transition.fallback;
                                            args.selectionRules = transition.selectionRules(SelectionRules.NONE);
                                            if (requestTransitionInternal(frame, frame.activeStates.stateId(si), tree,
                                                    transition.state, args)) {
                                                requested.source = TransitionSource.asset(tree, transitionIndex);
                                                break;
                                            }
                                        }
                                    }
                                } finally {
                                    tracePhasePop(UpdatePhase.TRIGGER_TRANSITIONS);
                                }
                                if (requested != null) {
                                    break outer;
                                }
                            }
                        } finally {
                            currentFrame = savedFrame;
                            currentParentFrame = savedParent;
                            currentState = savedState;
                        }
                    }
                    if (requested == null) {
                        traceLog(StateTreeTraceEvent.Verbosity.LOG,
                                "Could not trigger completion transition, jump back to root state.");
                        StateTreeExecutionFrame root = exec.activeFrames.get(0);
                        TransitionSource toRoot = TransitionSource.of(StateTreeTraceEvent.SourceType.INTERNAL, root.tree,
                                StateTreeStateHandle.ROOT, TransitionPriority.NORMAL);
                        traceTransition(StateTreeTraceEventType.ON_REQUESTING, toRoot);
                        if (requestTransitionInternal(root, root.activeStates.stateId(0), root.tree,
                                StateTreeStateHandle.ROOT, new TransitionArgs())) {
                            requested.source = toRoot;
                        } else {
                            // Unreal's error row (EC:6324) is the log's: a component's log is traced as it writes
                            log.error("Failed to select root state. Stopping the tree with failure.");
                            exec.requestedStop = StateTreeRunStatus.priority(exec.requestedStop,
                                    StateTreeRunStatus.FAILED);
                            // "we don't want to complete subtrees, we want to force the whole tree to stop"
                            processSubtreeCompletion = false;
                        }
                    }
                }
            }

            // 6. Succeeded or Failed from a sub-frame completes the state that entered it, not the tree: that state is
            // marked completed and the pass runs again from its frame (EC:6335-6377)
            if (requested != null && StateTreeStateHandle.isCompletion(requested.transition.targetState)
                    && processSubtreeCompletion) {
                int sourceFrameIndex = indexOfActiveFrame(requested.transition.sourceFrameId);
                if (sourceFrameIndex > 0) {
                    int parentFrameIndex = sourceFrameIndex - 1;
                    StateTreeExecutionFrame parentFrame = exec.activeFrames.get(parentFrameIndex);
                    int linkedState = parentFrame.activeStates.isEmpty() ? StateTreeStateHandle.INVALID
                            : parentFrame.activeStates.last();
                    if (StateTreeStateHandle.isValid(linkedState)) {
                        StateTreeRunStatus status = StateTreeStateHandle.toCompletionStatus(
                                requested.transition.targetState);
                        parentFrame.status(linkedState).setCompletionStatus(status.toTaskStatus());
                        exec.hasPendingCompletedState = true;
                        exec.lastTickStatus = status;
                        storage.resetTemporaryInstances();
                        fromSubtree = true;
                        return triggerTransitions(parentFrameIndex);
                    }
                }
            }

            // 7. a None target only blocks
            if (requested != null && !StateTreeStateHandle.isValid(requested.transition.targetState)) {
                requested = null;
            }
            return requested != null;
        } finally {
            allowDirectTransitions = wasAllowed;
            // the events are for this whole phase: the pass a sub-frame's completion handed over to clears them, not this
            // one, or the frame above would not see them (EC:5766-5779)
            if (!fromSubtree && storage.owningEventQueue) {
                storage.eventQueue.clearEventsForCurrentTransitionProcessingPhase();
            }
            tracePhasePop(UpdatePhase.TRIGGER_TRANSITIONS);
        }
    }

    /**
     * The events waiting, as the trace's "Trigger transitions with events" line writes them — Unreal's
     * {@code DebugGetEventsAsString} (EC:5433-5478), its double space before "Payload" left out.
     */
    private String eventsAsString() {
        StringBuilder out = new StringBuilder();
        for (StateTreeEvent.Shared shared : storage.eventQueue.events()) {
            StateTreeEvent event = shared.get();
            boolean hasTag = event.tag() != null && event.tag().isValid();
            boolean hasPayload = event.payload() != null;
            if (!hasTag && !hasPayload) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append('(');
            if (hasTag) {
                out.append("Tag: '").append(event.tag().name()).append('\'');
            }
            if (hasTag && hasPayload) {
                out.append(", ");
            }
            if (hasPayload) {
                out.append("Payload: '").append(event.payload().getClass().getSimpleName()).append('\'');
            }
            out.append(')');
        }
        return out.toString();
    }

    /** EC:170-209: which events a transition is tested with; a single null for a tick trigger. */
    private List<StateTreeEvent.Shared> triggerEvents(StateTreeCompactTransition transition,
                                                      @Nullable StateTreeEvent.Shared transitionEvent) {
        List<StateTreeEvent.Shared> out = new ArrayList<>();
        if (transition.trigger == TransitionTrigger.ON_EVENT) {
            if (transitionEvent != null) {
                out.add(transitionEvent);
            } else {
                for (StateTreeEvent.Shared event : storage.eventQueue.events()) {
                    if (transition.requiredEvent.matches(event.get())) {
                        out.add(event);
                    }
                }
            }
        } else if (TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_TICK)) {
            out.add(null);
        }
        // ⏳ OnDelegate
        return out;
    }

    // =====================================================================================================================
    // Requesting a transition — spec B.2, D.7
    // =====================================================================================================================

    private static final class TransitionArgs {
        TransitionPriority priority = TransitionPriority.NORMAL;
        @Nullable
        StateTreeEvent.Shared transitionEvent;
        SelectionFallback fallback = SelectionFallback.NONE;
        int selectionRules = SelectionRules.NONE;
    }

    private static final class RequestedTransition {
        @Nullable
        SelectStateResult selection;
        final StateTreeTransitionResult transition = new StateTreeTransitionResult();
        /** Where it came from — Unreal's {@code Source}, set by whoever asked for it; what Applying Transition traces. */
        @Nullable
        TransitionSource source;
    }

    /** EC:5501-5678. */
    private boolean requestTransitionInternal(StateTreeExecutionFrame sourceFrame, int sourceStateId, StateTree targetTree,
                                              int targetState, TransitionArgs args) {
        if (requested != null && !args.priority.isAbove(requested.transition.priority)) {
            return false;
        }
        if (StateTreeStateHandle.isCompletion(targetState)) {
            setupNextTransition(sourceFrame, sourceStateId, targetState, args);
            return true;
        }
        if (!StateTreeStateHandle.isValid(targetState) || targetTree == null) {
            setupNextTransition(sourceFrame, sourceStateId, StateTreeStateHandle.INVALID, args);
            return true;
        }
        SelectStateResult selection = new SelectStateResult();
        SelectArgs select = new SelectArgs();
        select.activeStates = activePath();
        if (sourceStateId != 0) {
            int handle = sourceFrame.activeStates.findHandle(sourceStateId);
            if (!StateTreeStateHandle.isValid(handle)) {
                return false;
            }
            select.source = new ActiveState(sourceFrame.frameId, sourceStateId, handle);
        } else {
            select.source = new ActiveState(sourceFrame.frameId, 0, StateTreeStateHandle.INVALID);
        }
        select.targetTree = targetTree;
        select.targetState = targetState;
        select.transitionEvent = args.transitionEvent;
        select.fallback = args.fallback;
        select.selectionRules = sourceFrame.tree.stateSelectionRules | args.selectionRules;
        if (!selectState(select, selection)) {
            releaseSelection(selection);
            return false;
        }
        if (requested != null && requested.selection != null) {
            // the selection this one takes the place of is not entered (EC:5560-5594): its frames made for it are stopped,
            // newest first, and this one's frames for other roots take their "entered" marks over as if it had been the only
            // one
            SelectStateResult saved = temporaryStorage;
            temporaryStorage = requested.selection;
            try {
                stopReplacedSelection(requested.selection);
            } finally {
                temporaryStorage = saved;
            }
            for (StateTreeExecutionFrame frame : selection.temporaryFrames) {
                if (selection.selectedFrames.contains(frame.frameId)) {
                    frame.takeEnteredOver();
                }
            }
        }
        setupNextTransition(sourceFrame, sourceStateId, targetState, args);
        requested.selection = selection;
        for (SelectionEvent selectionEvent : selection.selectionEvents) {
            StateTreeExecutionFrame frame = findFrame(selectionEvent.state().frameId(), selection);
            StateTree tree = frame != null ? frame.tree : rootTree;
            if (tree.states[selectionEvent.state().handle()].consumeEventOnSelect) {
                consumeEvent(selectionEvent.event());
            }
        }
        return true;
    }

    /**
     * A selection another took the place of (EC:5560-5594): its frames made for it, from the last selected back to the first
     * that runs already, are stopped — a linked asset's whose globals started, with Stopped. ⚠️ A frame for another root of
     * the same tree gives its "entered" mark back instead of stopping the globals it shares with the running frame (doc 52
     * §3.11, deviation ①).
     */
    private void stopReplacedSelection(SelectStateResult old) {
        for (int i = old.selectedFrames.size() - 1; i >= 0; i--) {
            StateTreeExecutionFrame frame = old.temporaryFrame(old.selectedFrames.get(i));
            if (frame == null) {
                // "stop as soon as the frame is active already: no more temporary frames forward"
                break;
            }
            if (frame.enteredFrom != null) {
                frame.giveEnteredBack();
            } else if (frame.globalFrame && frame.haveEntered) {
                StateTreeExecutionFrame parent = i > 0 ? findFrame(old.selectedFrames.get(i - 1), old) : null;
                stopTemporaryEvaluatorsAndGlobalTasks(parent, frame, StateTreeRunStatus.STOPPED);
            }
        }
        // a frame for another root left in a branch that failed gave its mark back as the branch failed
        for (int i = old.temporaryFrames.size() - 1; i >= 0; i--) {
            old.temporaryFrames.get(i).giveEnteredBack();
        }
    }

    /**
     * A selection dropped — entered, or never to be: what its linked assets' frames that are not running hold is told it is
     * dropped. ⚠️ Not Unreal's in the cases it starts a linked asset's globals and never stops them (L.9 — a completion or a
     * None transition took its place, a completed state above it refused it, entering broke off before it): as there, no
     * Exit State, but the data is let go as doc 52 §4.6 lets a node's go.
     */
    private void releaseSelection(@Nullable SelectStateResult selection) {
        if (selection == null) {
            return;
        }
        selection.released = true;
        for (StateTreeExecutionFrame frame : selection.temporaryFrames) {
            if (!exec().activeFrames.contains(frame)) {
                frame.dropOwnGlobals();
            }
        }
    }

    private void setupNextTransition(StateTreeExecutionFrame sourceFrame, int sourceStateId, int targetState,
                                     TransitionArgs args) {
        if (requested != null) {
            releaseSelection(requested.selection);
        }
        requested = new RequestedTransition();
        StateTreeTransitionResult transition = requested.transition;
        transition.sourceFrameId = sourceFrame.frameId;
        transition.sourceStateId = sourceStateId;
        transition.targetState = targetState;
        transition.currentState = StateTreeStateHandle.INVALID;
        transition.currentRunStatus = exec().lastTickStatus;
        transition.changeType = StateChangeType.CHANGED;
        transition.priority = args.priority;
    }

    /**
     * <b>Asks for a transition</b> — Unreal's {@code RequestTransition} (EC:2176-2239, spec D.7): applied at once from inside
     * the transition pass (a task's {@code triggerTransitions}), otherwise buffered for the next one.
     */
    public void requestTransition(int targetState, TransitionPriority priority, SelectionFallback fallback) {
        if (!isValid()) {
            log.warning("StateTree: RequestTransition on a tree that is not ready.");
            return;
        }
        if (allowDirectTransitions && currentFrame != null) {
            TransitionArgs args = new TransitionArgs();
            args.priority = priority;
            args.fallback = fallback;
            int stateId = currentFrame.activeStates.findStateId(currentState);
            if (requestTransitionInternal(currentFrame, stateId, currentFrame.tree, targetState, args)) {
                requested.source = TransitionSource.of(StateTreeTraceEvent.SourceType.EXTERNAL_REQUEST, currentFrame.tree,
                        targetState, priority);
            }
            return;
        }
        StateTreeExecutionState exec = exec();
        if (exec.activeFrames.isEmpty()) {
            log.warning("StateTree: RequestTransition before Start — Start() must be called first.");
            return;
        }
        StateTreeExecutionFrame frame = currentFrame != null ? currentFrame : exec.activeFrames.get(0);
        if (frame.activeStates.isEmpty()) {
            log.warning("StateTree: RequestTransition on a frame with no active state.");
            return;
        }
        int index = frame.activeStates.indexOfReverse(currentState);
        int sourceStateId = index >= 0 ? frame.activeStates.stateId(index) : frame.activeStates.stateId(0);
        storage.addTransitionRequest(new StateTreeInstanceData.TransitionRequest(targetState, priority, fallback,
                frame.frameId, sourceStateId), log);
        scheduleNextTick(StateTreeScheduledTick.Reason.TRANSITION_REQUEST);
    }

    public void requestTransition(int targetState) {
        requestTransition(targetState, TransitionPriority.NORMAL, SelectionFallback.NONE);
    }

    // =====================================================================================================================
    // State selection — spec B.3–B.11
    // =====================================================================================================================

    /** An active state in a path: its frame, the id it was entered under (0 for none yet), and its handle. */
    record ActiveState(int frameId, int stateId, int handle) {
    }

    record SelectionEvent(ActiveState state, StateTreeEvent.Shared event) {
    }

    /** Unreal's {@code FSelectStateResult}. */
    static final class SelectStateResult {
        final List<ActiveState> selectedStates = new ArrayList<>();
        final List<Integer> selectedFrames = new ArrayList<>();
        final List<StateTreeExecutionFrame> temporaryFrames = new ArrayList<>();
        final List<SelectionEvent> selectionEvents = new ArrayList<>();
        @Nullable
        ActiveState targetState;
        /**
         * Done with — entered or dropped: Unreal's shared selection let go, which the weak contexts made in it only point
         * at weakly, so they find nothing in it any more.
         */
        boolean released;

        SelectStateResult copy() {
            SelectStateResult copy = new SelectStateResult();
            copy.selectedStates.addAll(selectedStates);
            copy.selectedFrames.addAll(selectedFrames);
            copy.temporaryFrames.addAll(temporaryFrames);
            copy.selectionEvents.addAll(selectionEvents);
            copy.targetState = targetState;
            return copy;
        }

        /** A frame made for it — not running yet — by id, or null: Unreal's {@code ITemporaryStorage::GetExecutionFrame}. */
        @Nullable
        StateTreeExecutionFrame temporaryFrame(int frameId) {
            for (StateTreeExecutionFrame frame : temporaryFrames) {
                if (frame.frameId == frameId) {
                    return frame;
                }
            }
            return null;
        }

        /** The frame selected before {@code frameId} — what it hangs from — or 0 for none. */
        int parentFrameId(int frameId) {
            int index = selectedFrames.indexOf(frameId);
            return index > 0 ? selectedFrames.get(index - 1) : 0;
        }

        /** The handle the state selected under {@code stateId} has, or invalid: {@code ITemporaryStorage::GetStateHandle}. */
        int handleOf(int stateId) {
            for (ActiveState state : selectedStates) {
                if (state.stateId() == stateId) {
                    return state.handle();
                }
            }
            return StateTreeStateHandle.INVALID;
        }

        void restore(SelectStateResult from) {
            selectedStates.clear();
            selectedStates.addAll(from.selectedStates);
            selectedFrames.clear();
            selectedFrames.addAll(from.selectedFrames);
            temporaryFrames.clear();
            temporaryFrames.addAll(from.temporaryFrames);
            selectionEvents.clear();
            selectionEvents.addAll(from.selectionEvents);
            targetState = from.targetState;
        }
    }

    /** Unreal's {@code FSelectStateArguments}. */
    private static final class SelectArgs {
        List<ActiveState> activeStates = new ArrayList<>();
        ActiveState source;
        StateTree targetTree;
        int targetState = StateTreeStateHandle.INVALID;
        @Nullable
        StateTreeEvent.Shared transitionEvent;
        SelectionFallback fallback = SelectionFallback.NONE;
        boolean forced;
        int selectionRules;

        SelectArgs withTarget(int target) {
            SelectArgs copy = copy();
            copy.targetState = target;
            return copy;
        }

        /** The same with other selection rules — a linked asset's own (EC:7889-7890). */
        SelectArgs withRules(int rules) {
            SelectArgs copy = copy();
            copy.selectionRules = rules;
            return copy;
        }

        private SelectArgs copy() {
            SelectArgs copy = new SelectArgs();
            copy.activeStates = activeStates;
            copy.source = source;
            copy.targetTree = targetTree;
            copy.targetState = targetState;
            copy.transitionEvent = transitionEvent;
            copy.fallback = fallback;
            copy.forced = forced;
            copy.selectionRules = selectionRules;
            return copy;
        }
    }

    /** A view on an int array — Unreal's {@code TArrayView} over the path, which the fallback writes through. */
    private static final class IntView {
        final int[] array;
        final int begin;
        final int end;

        IntView(int[] array, int begin, int end) {
            this.array = array;
            this.begin = begin;
            this.end = end;
        }

        int size() {
            return end - begin;
        }

        int get(int i) {
            return array[begin + i];
        }

        IntView from(int i) {
            return new IntView(array, Math.min(begin + i, end), end);
        }

        static IntView of(int... values) {
            return new IntView(values, 0, values.length);
        }

        static final IntView EMPTY = new IntView(new int[0], 0, 0);
    }

    /**
     * Unreal's {@code FSelectStateInternalArguments}; {@code tree} is the tree of the path's states — Unreal's path elements
     * each carry theirs ({@code FStateHandleContext}), and past a Linked Asset state the path is in the asset's.
     */
    private record InternalArgs(List<ActiveState> missingActiveStates, int missingSourceFrameId,
                                List<ActiveState> missingSourceStates, StateTree tree, IntView missingStatesToReachTarget) {
    }

    /** The active path: every frame's states, root frame first. */
    private List<ActiveState> activePath() {
        List<ActiveState> path = new ArrayList<>();
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            for (int i = 0; i < frame.activeStates.num(); i++) {
                path.add(new ActiveState(frame.frameId, frame.activeStates.stateId(i), frame.activeStates.get(i)));
            }
        }
        return path;
    }

    /**
     * EC:6600-6888 (spec B.3): the selection being made is the one a weak context made in it remembers — Unreal scopes it
     * where each selection is made (EC:1520-1521, 2904, 5559).
     */
    private boolean selectState(SelectArgs args, SelectStateResult result) {
        SelectStateResult saved = temporaryStorage;
        temporaryStorage = result;
        try {
            return selectStateBody(args, result);
        } finally {
            temporaryStorage = saved;
        }
    }

    private boolean selectStateBody(SelectArgs args, SelectStateResult result) {
        if (!StateTreeStateHandle.isValid(args.targetState) || StateTreeStateHandle.isCompletion(args.targetState)) {
            return false;
        }
        if (args.targetTree == null || args.targetState >= args.targetTree.states.length) {
            return false;
        }
        if (args.source.frameId() == 0) {
            return false;
        }
        StateTree tree = args.targetTree;
        List<Integer> reversed = new ArrayList<>();
        for (int h = args.targetState; StateTreeStateHandle.isValid(h); h = tree.states[h].parent) {
            reversed.add(h);
        }
        if (reversed.size() > StateTreeActiveStates.MAX_STATES) {
            log.error("SelectState: Reached max execution depth when trying to select state " + tree.states[args.targetState]
                    + " from '" + stateStatus() + "'.  '" + owner + "' using StateTree '" + rootTree + "'.");
            return false;
        }
        int[] path = new int[reversed.size()];
        for (int i = 0; i < path.length; i++) {
            path[i] = reversed.get(reversed.size() - 1 - i);
        }
        List<ActiveState> sourceStates;
        if (args.source.stateId() != 0) {
            int index = args.activeStates.indexOf(args.source);
            if (index < 0) {
                log.error("SelectState: The source do not exist in the active path when trying to select state "
                        + tree.states[args.targetState] + " from '" + stateStatus() + "'. '" + owner + "' using StateTree '"
                        + rootTree + "'.");
                return false;
            }
            sourceStates = args.activeStates.subList(0, index + 1);
        } else {
            int index = -1;
            for (int i = 0; i < args.activeStates.size(); i++) {
                if (args.activeStates.get(i).frameId() == args.source.frameId()) {
                    index = i;
                    break;
                }
            }
            sourceStates = index >= 0 ? args.activeStates.subList(0, index + 1) : List.of();
        }
        StateTreeExecutionFrame sourceFrame = findFrame(args.source.frameId(), result);
        if (sourceFrame == null) {
            return false;
        }
        result.selectedStates.clear();
        int targetFrameId = 0;
        if (sourceFrame.hasRoot(tree, path[0])) {
            targetFrameId = sourceFrame.frameId;
            // EC:6755-6769: the active states of the frames before the source's, as they are
            int currentFrameId = 0;
            for (ActiveState active : args.activeStates) {
                if (currentFrameId != active.frameId()) {
                    currentFrameId = active.frameId();
                    if (active.frameId() == args.source.frameId()) {
                        break;
                    }
                    result.selectedFrames.add(currentFrameId);
                }
                result.selectedStates.add(active);
            }
        } else {
            // EC:6771-6834: the target is not under the source frame's root — a frame up the path, or another root
            int found = sourceStates.size() - 1;
            boolean foundRootState = false;
            boolean foundStateTree = false;
            // Unreal never updates this id in the search, so every state's frame is looked at
            int currentFrameId = 0;
            for (; found >= 0; found--) {
                int frameId = sourceStates.get(found).frameId();
                if (frameId != currentFrameId) {
                    StateTreeExecutionFrame processFrame = findFrame(frameId, result);
                    if (processFrame == null) {
                        return false;
                    }
                    if (processFrame.tree == tree) {
                        foundStateTree = true;
                        if (processFrame.rootState == path[0]) {
                            foundRootState = true;
                        } else if (foundRootState) {
                            targetFrameId = frameId;
                            break;
                        }
                    } else if (foundStateTree) {
                        break;
                    }
                }
            }
            if (found < 0 && !foundStateTree) {
                log.error("SelectState: Encountered unrecognized state " + tree.states[args.targetState]
                        + " during state selection from '" + stateStatus() + "'.  '" + owner + "' using StateTree '"
                        + rootTree + "'.");
                return false;
            }
            for (int i = 0; i < found + 1; i++) {
                ActiveState active = args.activeStates.get(i);
                if (currentFrameId != active.frameId()) {
                    currentFrameId = active.frameId();
                    result.selectedFrames.add(currentFrameId);
                }
                result.selectedStates.add(active);
            }
        }
        int done = result.selectedStates.size();
        InternalArgs internal = new InternalArgs(
                done <= args.activeStates.size() ? args.activeStates.subList(done, args.activeStates.size()) : List.of(),
                targetFrameId,
                done <= sourceStates.size() ? sourceStates.subList(done, sourceStates.size()) : List.of(),
                tree, new IntView(path, 0, path.length));
        if (selectStateInternal(args, internal, result)) {
            return true;
        }
        if (args.fallback == SelectionFallback.NEXT_SELECTABLE_SIBLING && path.length >= 2 && targetFrameId != 0) {
            StateTreeCompactState parent = tree.states[path[path.length - 2]];
            int child = tree.states[path[path.length - 1]].childrenEnd;
            while (child < parent.childrenEnd) {
                path[path.length - 1] = child;
                if (selectStateInternal(args.withTarget(child), internal, result)) {
                    return true;
                }
                child = tree.states[child].childrenEnd;
            }
        }
        return false;
    }

    /** EC:6904-7418 (spec B.4): one state of the path per call. */
    private boolean selectStateInternal(SelectArgs args, InternalArgs internal, SelectStateResult result) {
        if (internal.missingStatesToReachTarget().size() == 0) {
            return true;
        }
        StateTree tree = internal.tree();
        int handle = internal.missingStatesToReachTarget().get(0);
        StateTreeCompactState state = tree.states[handle];
        if (!state.enabled) {
            return false;
        }
        if (state.selectionBehavior == SelectionBehavior.NONE) {
            return false;
        }
        boolean stateAdded = false;
        boolean frameAdded = false;
        boolean success = false;
        StateTreeExecutionFrame madeFrame = null;
        try {
            boolean newFrame = false;
            if (internal.missingSourceStates().isEmpty() && internal.missingSourceFrameId() == 0) {
                // EC:6979-7007: going down from what is selected; a state that is not under it starts a frame of its own
                if (result.selectedStates.isEmpty()) {
                    return false;
                }
                ActiveState previous = result.selectedStates.get(result.selectedStates.size() - 1);
                if (previous.handle() != state.parent) {
                    StateTreeExecutionFrame previousFrame = findFrame(previous.frameId(), result);
                    if (previousFrame == null) {
                        return false;
                    }
                    StateTreeExecutionFrame frame = StateTreeExecutionFrame.withNewRoot(storage.generateUniqueId(),
                            handle, previousFrame);
                    result.temporaryFrames.add(frame);
                    result.selectedFrames.add(frame.frameId);
                    madeFrame = frame;
                    frameAdded = true;
                    newFrame = true;
                }
            } else {
                int missingFrameId = !internal.missingSourceStates().isEmpty()
                        ? internal.missingSourceStates().get(0).frameId() : internal.missingSourceFrameId();
                StateTreeExecutionFrame missingFrame = findFrame(missingFrameId, result);
                if (missingFrame == null || missingFrame.tree != tree) {
                    return false;
                }
                int nextFrameId = missingFrameId;
                // EC:7019-7038: a top state that is not the frame's root — another root of the tree — gets a new frame
                if ((!internal.missingSourceStates().isEmpty() && !StateTreeStateHandle.isValid(state.parent)
                        && missingFrame.rootState != handle)
                        || (internal.missingSourceStates().isEmpty() && missingFrame.rootState != handle)) {
                    StateTreeExecutionFrame frame = StateTreeExecutionFrame.withNewRoot(storage.generateUniqueId(),
                            handle, missingFrame);
                    result.temporaryFrames.add(frame);
                    madeFrame = frame;
                    nextFrameId = frame.frameId;
                    newFrame = true;
                }
                if (result.selectedFrames.isEmpty()
                        || result.selectedFrames.get(result.selectedFrames.size() - 1) != nextFrameId) {
                    result.selectedFrames.add(nextFrameId);
                    frameAdded = true;
                }
                Boolean fromSource = selectStateFromSourceInternal(args, internal, result, missingFrame, state, handle,
                        newFrame);
                if (fromSource != null) {
                    success = fromSource;
                    return success;
                }
            }
            StateTreeExecutionFrame nextFrame = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1),
                    result);
            StateTreeExecutionFrame nextParentFrame = result.selectedFrames.size() > 1
                    ? findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2), result) : null;
            // EC:7084: from here on, a state event binding reads this selection's events
            SelectStateResult savedSelection = currentSelection;
            currentSelection = result;
            // Unreal's "Try Enter 'State'" (EC:7086)
            tracePhasePush(UpdatePhase.STATE_SELECTION, tree, handle);
            try {
                boolean isTarget = internal.missingStatesToReachTarget().size() <= 1;
                boolean checkPrerequisites = !args.forced
                        && (isTarget || state.checkPrerequisitesWhenActivatingChildDirectly);
                boolean inActive = !newFrame && !internal.missingActiveStates().isEmpty()
                        && internal.missingActiveStates().get(0).handle() == handle
                        && internal.missingActiveStates().get(0).frameId() == nextFrame.frameId;
                boolean completed = nextFrame.status(handle).isCompleted();
                boolean createNew = decideNew(args.selectionRules, inActive, isTarget, completed);
                // EC:7115-7160: the asset a Linked Asset state runs — a kept one the asset its frame runs now, and kept only
                // while its parameters are still that asset's; a new one the override for its tag, when it may have one
                StateTree nextAsset = null;
                StateTreePropertyBag overrideParameters = null;
                if (state.type == StateType.LINKED_ASSET) {
                    nextAsset = tree.linkedAsset(state);
                    if (!createNew) {
                        createNew = true;
                        if (internal.missingActiveStates().size() > 1) {
                            StateTreeExecutionFrame linkedFrame = findFrame(
                                    internal.missingActiveStates().get(1).frameId(), result);
                            if (linkedFrame != null) {
                                nextAsset = linkedFrame.tree;
                                StateTreePropertyBag parameters = stateParameters(nextFrame, handle);
                                createNew = parameters == null || !nextAsset.defaultParameters.sameStruct(parameters);
                            }
                        }
                    }
                    if (createNew && state.canOverrideLinkedAssetAtRuntime) {
                        StateTreeReference override = getLinkedStateTreeOverrideForTag(state.tag);
                        if (override != null) {
                            nextAsset = override.getStateTree();
                            overrideParameters = override.getParameters();
                        }
                    }
                }
                updateSelectionParameters(nextParentFrame, nextFrame, state, handle, overrideParameters);
                List<StateTreeEvent.Shared> events = requiredEventCandidates(args, tree, state, handle, isTarget,
                        checkPrerequisites);
                if (events.isEmpty()) {
                    return false;
                }
                if (createNew) {
                    result.selectedStates.add(new ActiveState(nextFrame.frameId, storage.generateUniqueId(), handle));
                    stateAdded = true;
                    int inFrame = 0;
                    for (int i = result.selectedStates.size() - 1; i >= 0
                            && result.selectedStates.get(i).frameId() == nextFrame.frameId; i--) {
                        inFrame++;
                    }
                    if (inFrame > StateTreeActiveStates.MAX_STATES) {
                        log.error("SelectStateInternal: Reached max execution depth when trying to select state "
                                + state.name + " from '" + tree + "'.  '" + owner + "' using StateTree '" + rootTree + "'.");
                        return false;
                    }
                } else {
                    result.selectedStates.add(internal.missingActiveStates().get(0));
                    stateAdded = true;
                }
                ActiveState added = result.selectedStates.get(result.selectedStates.size() - 1);
                if (isTarget && result.targetState == null) {
                    result.targetState = added;
                }
                InternalArgs next = new InternalArgs(
                        createNew ? List.of() : tail(internal.missingActiveStates()), 0, List.of(), tree,
                        isTarget ? IntView.EMPTY : internal.missingStatesToReachTarget().from(1));
                for (StateTreeEvent.Shared event : events) {
                    boolean recorded = false;
                    if (event != null) {
                        result.selectionEvents.add(new SelectionEvent(added, event));
                        recorded = true;
                    }
                    if (checkPrerequisites && !testAllConditions(nextParentFrame, nextFrame, handle,
                            state.enterConditionsBegin, state.enterConditionsNum, false, UpdatePhase.ENTER_CONDITIONS)) {
                        if (recorded) {
                            result.selectionEvents.remove(result.selectionEvents.size() - 1);
                        }
                        continue;
                    }
                    boolean ok;
                    if (state.type == StateType.LINKED) {
                        // EC:7352-7356: target or not, on into its subtree — its own selection behavior is not read
                        ok = selectStateInternalLinked(args, next, result, tree, state, handle, createNew);
                    } else if (state.type == StateType.LINKED_ASSET) {
                        // EC:7357-7361: the same, into its asset
                        ok = selectStateInternalLinkedAsset(args, next, result, tree, handle, nextAsset, createNew);
                    } else if (!isTarget) {
                        ok = selectStateInternal(args, next, result);
                    } else if (!args.forced) {
                        ok = selectByBehavior(args, next, result, tree, state, handle);
                    } else {
                        ok = true;
                    }
                    if (ok) {
                        success = true;
                        break;
                    }
                    if (recorded) {
                        result.selectionEvents.remove(result.selectionEvents.size() - 1);
                    }
                }
                return success;
            } finally {
                currentSelection = savedSelection;
                tracePhasePop(UpdatePhase.STATE_SELECTION);
            }
        } finally {
            if (!success) {
                if (stateAdded && !result.selectedStates.isEmpty()) {
                    result.selectedStates.remove(result.selectedStates.size() - 1);
                }
                if (frameAdded && !result.selectedFrames.isEmpty()) {
                    result.selectedFrames.remove(result.selectedFrames.size() - 1);
                }
                if (madeFrame != null) {
                    madeFrame.giveEnteredBack();
                }
            }
        }
    }

    /**
     * <b>On into a Linked state's subtree</b> — Unreal's {@code SelectStateInternal_Linked} (EC:7557-7698): the subtree runs
     * in a frame of its own, not global, rooted at the subtree; a Linked state kept keeps its frame. The subtree's root is
     * then selected as the first state of that frame.
     */
    private boolean selectStateInternalLinked(SelectArgs args, InternalArgs next, SelectStateResult result, StateTree tree,
                                              StateTreeCompactState linkedState, int linkedHandle, boolean createNew) {
        int root = linkedState.linkedState;
        if (!StateTreeStateHandle.isValid(root)) {
            log.warning("SelectStateInternal_Linked: Trying to enter invalid linked subtree from '" + stateStatus() + "'. '"
                    + owner + "' using StateTree '" + tree + "'.");
            return false;
        }
        boolean forcedPath = next.missingStatesToReachTarget().size() > 0 && args.forced;
        if (forcedPath && next.missingStatesToReachTarget().get(0) != root) {
            log.error("SelectStateInternal_Linked: The missing state is not from the same state tree. '" + owner
                    + "' using StateTree '" + tree + "'.");
            return false;
        }
        if (preventRecursionCheck(tree, root, result)) {
            log.error("SelectStateInternal_Linked: Trying to recursively enter subtree '" + tree.states[root].name
                    + "' from '" + stateStatus() + "'. '" + owner + "' using StateTree '" + tree + "'.");
            return false;
        }
        if (tree.frameIndexOfRoot(root) < 0) {
            log.error("SelectStateInternal_Linked: The frame '" + tree.states[root].name + "' from '" + stateStatus()
                    + "' does not exist. '" + owner + "' using StateTree '" + tree + "'.");
            return false;
        }
        StateTreeExecutionFrame frame = selectedFrameLinkedFrame(createNew, next.missingActiveStates(), tree, root,
                args.selectionRules);
        if (frame != null && !frame.hasRoot(tree, root)) {
            if (args.forced) {
                frame = null;
            } else {
                log.error("SelectStateInternal_Linked: The frame '" + tree.states[root].name + "' from '" + stateStatus()
                        + "' does not have the same root as the active frame. '" + owner + "' using StateTree '"
                        + tree + "'.");
                return false;
            }
        }
        boolean isNew = frame == null;
        if (isNew) {
            // the Linked state's frame — looked for again, as Unreal's (a temporary frame may have been made since)
            StateTreeExecutionFrame parent = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1), result);
            if (parent == null) {
                return false;
            }
            frame = StateTreeExecutionFrame.linked(storage.generateUniqueId(), root, parent, linkedHandle);
            result.temporaryFrames.add(frame);
        }
        result.selectedFrames.add(frame.frameId);
        InternalArgs inner = new InternalArgs(isNew ? List.of() : next.missingActiveStates(), frame.frameId, List.of(),
                tree, forcedPath ? next.missingStatesToReachTarget() : IntView.of(root));
        boolean ok = selectStateInternal(args, inner, result);
        if (!ok) {
            // ⏳ delegates: Unreal also drops the frame's listeners here (CleanFrame); the frame itself stays among the
            // selection's temporaries, as Unreal's
            result.selectedFrames.remove(result.selectedFrames.size() - 1);
        }
        return ok;
    }

    /**
     * <b>On into a Linked Asset state's tree</b> — Unreal's {@code SelectStateInternal_LinkedAsset} (EC:7700-7915): the asset
     * runs in a global frame of its own rooted at its first state, its global parameters the Linked Asset state's, its states
     * selected by its own rules — "a transition outside the frame should not impact the current frame". A new frame's
     * evaluators and global tasks start before its states are selected, so their data is there for the selection; they are
     * stopped when they cannot start or no state of it can be selected. A kept Linked Asset state keeps its frame.
     */
    private boolean selectStateInternalLinkedAsset(SelectArgs args, InternalArgs next, SelectStateResult result,
                                                   StateTree tree, int linkedAssetHandle, @Nullable StateTree asset,
                                                   boolean createNew) {
        if (asset == null) {
            return false;
        }
        if (asset.states.length == 0 || !asset.isReadyToRun()) {
            log.error("SelectStateInternal_LinkedAsset: The linked State Tree is invalid. '" + owner + "' using StateTree '"
                    + tree + "'.");
            return false;
        }
        int root = StateTreeStateHandle.ROOT;
        boolean forcedPath = next.missingStatesToReachTarget().size() > 0 && args.forced;
        if (forcedPath) {
            // "In a force transition, the root could be different from what is expected."
            if (next.tree() != asset) {
                log.error("SelectStateInternal_LinkedAsset: The missing state is not from the same state tree. '" + owner
                        + "' using StateTree '" + tree + "'.");
                return false;
            }
            root = next.missingStatesToReachTarget().get(0);
        }
        if (!asset.hasCompatibleContextData(rootTree) || asset.schema.getClass() != tree.schema.getClass()) {
            log.error("SelectStateInternal_LinkedAsset: The linked State Tree '" + asset + "' does not have compatible schema, "
                    + "trying to select state " + asset.states[root].name + " from '" + stateStatus() + "'. '" + owner
                    + "' using StateTree '" + tree + "'.");
            return false;
        }
        if (preventRecursionCheck(asset, root, result)) {
            log.error("SelectStateInternal_LinkedAsset: Trying to recursively enter subtree '" + asset.states[root].name
                    + "' from '" + stateStatus() + "'. '" + owner + "' using StateTree '" + tree + "'.");
            return false;
        }
        if (asset.frameIndexOfRoot(root) < 0) {
            log.error("SelectStateInternal_LinkedAsset: The frame '" + asset.states[root].name + "' from '" + stateStatus()
                    + "' does not exist. '" + owner + "' using StateTree '" + tree + "'.");
            return false;
        }
        int rules = asset.stateSelectionRules;
        StateTreeExecutionFrame frame = selectedFrameLinkedFrame(createNew, next.missingActiveStates(), asset, root, rules);
        if (frame != null && !frame.hasRoot(asset, root)) {
            if (args.forced) {
                frame = null;
            } else {
                log.error("SelectStateInternal_LinkedAsset: The frame '" + asset.states[root].name + "' from '"
                        + stateStatus() + "' does not have the same root as the active frame. '" + owner
                        + "' using StateTree '" + tree + "'.");
                return false;
            }
        }
        boolean isNew = frame == null;
        if (isNew) {
            Object[] external = collectExternalData(asset);
            if (external == null) {
                // VeryVerbose in Unreal: "Cannot select state … because failed to collect external data for nested tree"
                return false;
            }
            StateTreeExecutionFrame parent = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1), result);
            if (parent == null) {
                return false;
            }
            // L.28: the parameters it hands the asset must be the asset's root parameters — Unreal checks it as it lays the
            // instance data out (EC:2506-2514) and refuses to Link a tree whose linked asset changed them (StateTree.cpp
            // :1159-1171); an asset saved again since this tree was compiled fails here, cleanly. Only this selection's copy
            // is the instance's to be: one that runs and is made again (L.7) takes the asset's defaults as it is entered
            // (EC:2617-2644) — which fit, whatever the old one held
            StateTreePropertyBag handed = storage.temporaryParameters(parent.frameId, linkedAssetHandle);
            if (handed != null && !handed.sameStruct(asset.defaultParameters)) {
                log.error("SelectStateInternal_LinkedAsset: The parameters on state '" + tree.states[linkedAssetHandle].name
                        + "' does not match the linked asset parameters '" + asset + "'. Please recompile the StateTree "
                        + "asset.");
                return false;
            }
            frame = StateTreeExecutionFrame.linkedAsset(storage.generateUniqueId(), asset, root, parent, linkedAssetHandle);
            frame.externalData = external;
            result.temporaryFrames.add(frame);
        }
        result.selectedFrames.add(frame.frameId);
        if (isNew) {
            // "Start global tasks and evaluators temporarily, so that their data is available already during select."
            StateTreeExecutionFrame parent = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2), result);
            StateTreeRunStatus started = startTemporaryEvaluatorsAndGlobalTasks(parent, frame);
            if (started != StateTreeRunStatus.RUNNING) {
                // VeryVerbose in Unreal: "Cannot select state … because cannot start nested tree's … global tasks"
                stopTemporaryEvaluatorsAndGlobalTasks(parent, frame, started);
                result.selectedFrames.remove(result.selectedFrames.size() - 1);
                return false;
            }
        }
        InternalArgs inner = new InternalArgs(isNew ? List.of() : next.missingActiveStates(), frame.frameId, List.of(),
                asset, forcedPath ? next.missingStatesToReachTarget() : IntView.of(root));
        boolean ok = selectStateInternal(args.withRules(rules), inner, result);
        if (!ok) {
            if (isNew) {
                StateTreeExecutionFrame parent = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2),
                        result);
                stopTemporaryEvaluatorsAndGlobalTasks(parent, frame, StateTreeRunStatus.STOPPED);
            }
            // ⏳ delegates: Unreal also drops the frame's listeners here (CleanFrame)
            result.selectedFrames.remove(result.selectedFrames.size() - 1);
        }
        return ok;
    }

    /**
     * Unreal's {@code StartTemporaryEvaluatorsAndGlobalTasks} (EC:4573-4581): a linked asset's frame's evaluators and global
     * tasks started while it is being selected, as a change, the run going on.
     */
    private StateTreeRunStatus startTemporaryEvaluatorsAndGlobalTasks(@Nullable StateTreeExecutionFrame parent,
                                                                      StateTreeExecutionFrame frame) {
        StateTreeTransitionResult transition = new StateTreeTransitionResult();
        transition.changeType = StateChangeType.CHANGED;
        transition.currentRunStatus = StateTreeRunStatus.RUNNING;
        return startGlobalsForFrame(parent, frame, transition, false);
    }

    /**
     * Unreal's {@code StopTemporaryEvaluatorsAndGlobalTasks} (EC:4735-4745): what the selection started stopped — they could
     * not all start, nothing of the asset could be selected, or another selection took this one's place.
     */
    private void stopTemporaryEvaluatorsAndGlobalTasks(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame,
                                                       StateTreeRunStatus status) {
        StateTreeTransitionResult transition = new StateTreeTransitionResult();
        transition.targetState = StateTreeStateHandle.fromCompletionStatus(status);
        transition.currentRunStatus = status;
        transition.changeType = StateChangeType.CHANGED;
        stopGlobalsForFrame(parent, frame, transition, false);
    }

    /**
     * Unreal's {@code PreventRecursionCheck} (EC:7510-7522): whether a frame of this selection — the part copied from the
     * active path included — is rooted at {@code root} of {@code tree} already.
     */
    private boolean preventRecursionCheck(StateTree tree, int root, SelectStateResult result) {
        for (int frameId : result.selectedFrames) {
            StateTreeExecutionFrame frame = findFrame(frameId, result);
            if (frame != null && frame.hasRoot(tree, root)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Unreal's {@code SelectedFrameLinkedFrame} (EC:7524-7554): the frame a kept Linked state keeps — the next active frame
     * — or null for a new one: a new state, or a frame of that root whose global tasks completed under the rule that
     * completed states are made again (a linked subtree's frame has none, so it is always kept).
     */
    @Nullable
    private StateTreeExecutionFrame selectedFrameLinkedFrame(boolean createNew, List<ActiveState> matching, StateTree tree,
                                                             int root, int rules) {
        if (createNew || matching.isEmpty()) {
            return null;
        }
        StateTreeExecutionFrame frame = findActiveFrame(matching.get(0).frameId());
        if (frame == null) {
            return null;
        }
        if (frame.hasRoot(tree, root) && (rules & SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES) != 0
                && frame.globalStatus().isCompleted()) {
            return null;
        }
        return frame;
    }

    private static <T> List<T> tail(List<T> list) {
        return list.isEmpty() ? list : list.subList(1, list.size());
    }

    /** EC:7092-7113 (spec B.5). */
    private static boolean decideNew(int rules, boolean inActive, boolean isTarget, boolean completed) {
        int both = SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES
                | SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES;
        if ((rules & both) != 0) {
            boolean createNew = false;
            if ((rules & SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES) != 0) {
                createNew = !inActive || completed;
            }
            if ((rules & SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES) != 0) {
                createNew = createNew || isTarget || !inActive;
            }
            return createNew;
        }
        return !inActive;
    }

    /** EC:7420-7506 (spec B.11): states shared by the source's path and the target's are kept as they are. */
    @Nullable
    private Boolean selectStateFromSourceInternal(SelectArgs args, InternalArgs internal, SelectStateResult result,
                                                  StateTreeExecutionFrame frame, StateTreeCompactState state, int handle,
                                                  boolean newFrame) {
        if (internal.missingSourceStates().isEmpty() || internal.missingStatesToReachTarget().size() <= 1 || newFrame) {
            return null;
        }
        ActiveState source0 = internal.missingSourceStates().get(0);
        boolean diverged = handle != source0.handle();
        boolean completedAncestor = false;
        if (!diverged) {
            boolean completedRule = (args.selectionRules & SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES) != 0;
            if (internal.missingSourceStates().size() == 1) {
                if (completedRule) {
                    diverged = frame.status(handle).isCompleted();
                }
            } else if (completedRule) {
                completedAncestor = frame.status(handle).isCompleted();
            }
        }
        if (diverged) {
            return null;
        }
        result.selectedStates.add(source0);
        boolean ok = selectStateInternal(args, new InternalArgs(tail(internal.missingActiveStates()), 0,
                tail(internal.missingSourceStates()), internal.tree(), internal.missingStatesToReachTarget().from(1)), result);
        if (ok && completedAncestor && result.selectedStates.contains(source0)) {
            if (isTracing()) {
                traceLog(StateTreeTraceEvent.Verbosity.LOG, "Selection fails because parent state '" + state.name
                        + "' is completed.");
            }
            ok = false;
        }
        if (!ok && !result.selectedStates.isEmpty()) {
            result.selectedStates.remove(result.selectedStates.size() - 1);
        }
        return ok;
    }

    /**
     * EC:7206-7255 (spec B.6): the events a state with a required event could be entered with; a single null when none is
     * needed, or none matched and prerequisites are not checked.
     */
    private List<StateTreeEvent.Shared> requiredEventCandidates(SelectArgs args, StateTree tree, StateTreeCompactState state,
                                                                int handle, boolean isTarget, boolean checkPrerequisites) {
        List<StateTreeEvent.Shared> list = new ArrayList<>();
        if (!state.hasRequiredEventToEnter) {
            list.add(null);
            return list;
        }
        // the transition's own target, of its tree (EC:7213-7215): never a linked root (L.27)
        boolean canUseTransitionEvent = args.transitionEvent != null && args.targetTree == tree && args.targetState == handle
                && isTarget;
        if (canUseTransitionEvent && state.requiredEventToEnter.matches(args.transitionEvent.get())) {
            list.add(args.transitionEvent);
            return list;
        }
        for (StateTreeEvent.Shared event : storage.eventQueue.events()) {
            if (state.requiredEventToEnter.matches(event.get())) {
                list.add(event);
            }
        }
        if (!checkPrerequisites && list.isEmpty()) {
            list.add(null);
        }
        return list;
    }

    /**
     * Spec B.8: the target picks its leaf by its selection behavior. A children selector on a state with none enters the state
     * itself; one with children selects among them in its trace scope (EC:7925-8100).
     */
    private boolean selectByBehavior(SelectArgs args, InternalArgs next, SelectStateResult result, StateTree tree,
                                     StateTreeCompactState state, int handle) {
        switch (state.selectionBehavior) {
            case TRY_ENTER_STATE -> {
                traceState(StateTreeTraceEventType.ON_STATE_SELECTED, tree, handle);
                return true;
            }
            case TRY_FOLLOW_TRANSITIONS -> {
                return tryFollowTransitions(args, result, tree, state, handle);
            }
            case TRY_SELECT_CHILDREN_IN_ORDER, TRY_SELECT_CHILDREN_AT_RANDOM, TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY,
                 TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY -> {
                if (!state.hasChildren()) {
                    traceState(StateTreeTraceEventType.ON_STATE_SELECTED, tree, handle);
                    return true;
                }
                tracePhasePush(UpdatePhase.TRY_SELECT_BEHAVIOR, tree, handle);
                try {
                    return selectChildren(args, next, result, tree, state);
                } finally {
                    tracePhasePop(UpdatePhase.TRY_SELECT_BEHAVIOR);
                }
            }
            default -> {
                return false;
            }
        }
    }

    /** One of the four children selectors, on a state that has children. */
    private boolean selectChildren(SelectArgs args, InternalArgs next, SelectStateResult result, StateTree tree,
                                   StateTreeCompactState state) {
        switch (state.selectionBehavior) {
            case TRY_SELECT_CHILDREN_IN_ORDER -> {
                for (int c = state.childrenBegin; c < state.childrenEnd; c = tree.states[c].childrenEnd) {
                    if (selectStateInternal(args, childArgs(next, c), result)) {
                        return true;
                    }
                }
                return false;
            }
            case TRY_SELECT_CHILDREN_AT_RANDOM -> {
                List<Integer> children = new ArrayList<>();
                for (int c = state.childrenBegin; c < state.childrenEnd; c = tree.states[c].childrenEnd) {
                    children.add(c);
                }
                while (!children.isEmpty()) {
                    int index = exec().randomStream.randRange(0, children.size() - 1);
                    if (selectStateInternal(args, childArgs(next, children.get(index)), result)) {
                        return true;
                    }
                    removeAtSwap(children, index);
                }
                return false;
            }
            case TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY -> {
                List<int[]> children = new ArrayList<>();
                List<Float> scores = new ArrayList<>();
                StateTreeExecutionFrame frame = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1),
                        result);
                StateTreeExecutionFrame parent = result.selectedFrames.size() > 1
                        ? findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2), result) : null;
                for (int c = state.childrenBegin; c < state.childrenEnd; c = tree.states[c].childrenEnd) {
                    children.add(new int[]{c});
                    scores.add(utilityScore(parent, frame, tree, c));
                }
                while (!children.isEmpty()) {
                    int best = -1;
                    float high = -Float.MAX_VALUE;
                    for (int i = 0; i < children.size(); i++) {
                        if (scores.get(i) > high) {
                            high = scores.get(i);
                            best = i;
                        }
                    }
                    if (best < 0) {
                        return false;
                    }
                    if (selectStateInternal(args, childArgs(next, children.get(best)[0]), result)) {
                        return true;
                    }
                    removeAtSwap(children, best);
                    removeAtSwap(scores, best);
                }
                return false;
            }
            case TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY -> {
                List<Integer> children = new ArrayList<>();
                List<Float> scores = new ArrayList<>();
                float total = 0.0f;
                StateTreeExecutionFrame frame = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1),
                        result);
                StateTreeExecutionFrame parent = result.selectedFrames.size() > 1
                        ? findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2), result) : null;
                for (int c = state.childrenBegin; c < state.childrenEnd; c = tree.states[c].childrenEnd) {
                    float score = utilityScore(parent, frame, tree, c);
                    if (score > 0.0f) {
                        children.add(c);
                        scores.add(score);
                        total += score;
                    }
                }
                while (!children.isEmpty()) {
                    float pick = exec().randomStream.fRand() * total;
                    float accumulated = 0.0f;
                    for (int i = 0; i < children.size(); i++) {
                        accumulated += scores.get(i);
                        if (pick <= accumulated || i == children.size() - 1) {
                            if (selectStateInternal(args, childArgs(next, children.get(i)), result)) {
                                return true;
                            }
                            total -= scores.get(i);
                            removeAtSwap(children, i);
                            removeAtSwap(scores, i);
                            break;
                        }
                    }
                }
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    private static InternalArgs childArgs(InternalArgs next, int child) {
        return new InternalArgs(next.missingActiveStates(), 0, List.of(), next.tree(), IntView.of(child));
    }

    /** EC:8150-8285 (spec B.8.7), in its trace scope (EC:8162). */
    private boolean tryFollowTransitions(SelectArgs args, SelectStateResult result, StateTree tree,
                                         StateTreeCompactState state, int handle) {
        tracePhasePush(UpdatePhase.TRY_SELECT_BEHAVIOR, tree, handle);
        try {
            return tryFollowTransitionsInScope(args, result, tree, state, handle);
        } finally {
            tracePhasePop(UpdatePhase.TRY_SELECT_BEHAVIOR);
        }
    }

    private boolean tryFollowTransitionsInScope(SelectArgs args, SelectStateResult result, StateTree tree,
                                                StateTreeCompactState state, int handle) {
        boolean success = false;
        TransitionPriority current = TransitionPriority.NONE;
        StateTreeExecutionFrame frame = findFrame(result.selectedFrames.get(result.selectedFrames.size() - 1), result);
        StateTreeExecutionFrame parent = result.selectedFrames.size() > 1
                ? findFrame(result.selectedFrames.get(result.selectedFrames.size() - 2), result) : null;
        for (int k = 0; k < state.transitionsNum; k++) {
            int transitionIndex = state.transitionsBegin + k;
            StateTreeCompactTransition transition = tree.transitions[transitionIndex];
            if (!transition.enabled) {
                continue;
            }
            if (!transition.priority.isAbove(current)) {
                continue;
            }
            if (TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_COMPLETED)) {
                continue;
            }
            if (!StateTreeStateHandle.isValid(transition.state) || StateTreeStateHandle.isCompletion(transition.state)) {
                continue;
            }
            if (transition.hasDelay()) {
                continue;
            }
            boolean loop = false;
            for (ActiveState selected : result.selectedStates) {
                if (selected.handle() == transition.state) {
                    loop = true;
                    break;
                }
            }
            if (loop) {
                log.warning("SelectStateInternal_TryFollowTransitions: Loop detected when trying to select state "
                        + tree.states[transition.state] + " from '" + stateStatus() + "'. Prior states: "
                        + describePath(result.selectedStates) + ".  '" + owner + "' using StateTree '" + tree + "'.");
                continue;
            }
            for (StateTreeEvent.Shared event : triggerEvents(transition, args.transitionEvent)) {
                StateTreeEvent.Shared savedEvent = currentTransitionEvent;
                SelectStateResult savedSelection = currentSelection;
                currentTransitionEvent = event;
                currentSelection = result;
                boolean passed;
                try {
                    traceTransition(StateTreeTraceEventType.ON_EVALUATING, tree, transitionIndex);
                    passed = testAllConditions(parent, frame, handle, transition.conditionsBegin, transition.conditionsNum,
                            false, UpdatePhase.TRANSITION_CONDITIONS);
                } finally {
                    currentTransitionEvent = savedEvent;
                    currentSelection = savedSelection;
                }
                if (!passed) {
                    continue;
                }
                SelectStateResult backup = result.copy();
                SelectArgs followArgs = new SelectArgs();
                followArgs.activeStates = new ArrayList<>(backup.selectedStates);
                followArgs.source = backup.selectedStates.get(backup.selectedStates.size() - 1);
                followArgs.targetTree = tree;
                followArgs.targetState = transition.state;
                followArgs.transitionEvent = event;
                followArgs.fallback = transition.fallback;
                followArgs.selectionRules = transition.selectionRules(tree.stateSelectionRules);
                result.selectedStates.clear();
                result.selectedFrames.clear();
                if (selectState(followArgs, result)) {
                    current = transition.priority;
                    success = true;
                    if (event != null && transition.consumeEventOnSelect) {
                        consumeEvent(event);
                    }
                    break;
                }
                result.restore(backup);
            }
        }
        return success;
    }

    /** EC:5278-5392 (spec B.9): a state's utility, 0 without considerations. */
    private float utilityScore(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame, StateTree tree,
                               int handle) {
        StateTreeCompactState state = tree.states[handle];
        if (state.considerationsNum == 0) {
            return 0.0f;
        }
        ExpressionOperand[] operands = new ExpressionOperand[5];
        float[] values = new float[5];
        java.util.Arrays.fill(operands, ExpressionOperand.COPY);
        int level = 0;
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = handle;
        try {
            for (int i = 0; i < state.considerationsNum; i++) {
                int index = state.considerationsBegin + i;
                StateTreeConsiderationBase consideration = (StateTreeConsiderationBase) tree.nodes[index];
                Object template = tree.defaultInstanceData[index];
                Object data = template == null ? null : StateTreeStructs.copy(template);
                if (data != null && consideration.bindingsBatch >= 0
                        && !copyBatchWithValidation(tree, consideration.bindingsBatch, data)) {
                    values[0] = 0.0f;
                    break;
                }
                float value = callNode(consideration, data, () -> consideration.getNormalizedScore(this));
                int open = Math.max(0, consideration.deltaIndent) + 1;
                int close = Math.max(0, -consideration.deltaIndent) + 1;
                operands[level] = i == 0 ? ExpressionOperand.COPY : consideration.operand;
                level += open;
                values[level] = value;
                for (int c = 0; c < close; c++) {
                    level--;
                    values[level] = switch (operands[level]) {
                        case COPY -> values[level + 1];
                        case AND -> Math.min(values[level], values[level + 1]);
                        case OR -> Math.max(values[level], values[level + 1]);
                        case MULTIPLY -> values[level] * values[level + 1];
                    };
                    operands[level] = ExpressionOperand.COPY;
                }
            }
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
        }
        return state.weight * values[0];
    }

    // =====================================================================================================================
    // Conditions — spec B.7
    // =====================================================================================================================

    /**
     * EC:5055-5181: indent = parentheses, no short circuit; a condition whose bindings cannot be copied makes the whole
     * expression false. {@code onActive}: the transition pass; else selection, whose copy stops at the first missing source.
     */
    private boolean testAllConditions(@Nullable StateTreeExecutionFrame parent, @Nullable StateTreeExecutionFrame frame,
                                      int stateHandle, int begin, int num, boolean onActive, UpdatePhase phase) {
        if (num == 0) {
            return true;
        }
        StateTree tree = frame != null ? frame.tree : rootTree;
        // the scope Unreal opens for them, the enter conditions' or a transition's (EC:5071)
        tracePhasePush(phase, null, StateTreeStateHandle.INVALID);
        ExpressionOperand[] operands = new ExpressionOperand[5];
        boolean[] values = new boolean[5];
        java.util.Arrays.fill(operands, ExpressionOperand.COPY);
        int level = 0;
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = stateHandle;
        try {
            for (int i = 0; i < num; i++) {
                int index = begin + i;
                StateTreeConditionBase condition = (StateTreeConditionBase) tree.nodes[index];
                boolean value;
                if (condition.evaluationMode == StateTreeTypes.ConditionEvaluationMode.EVALUATED) {
                    Object template = tree.defaultInstanceData[index];
                    Object data = template == null ? null : StateTreeStructs.copy(template);
                    if (condition.bindingsBatch >= 0 && data != null) {
                        boolean copied = copyBatch(tree, condition.bindingsBatch, data, !onActive);
                        if (!copied) {
                            // EC:5107-5116
                            traceCondition(StateTreeTraceEventType.INTERNAL_FORCED_FAILURE, tree, index, data);
                            // Unreal's warning row after it (EC:5112) is the log's: a component's log is traced as it writes
                            log.warning("Evaluation forced to false: source data cannot be accessed (e.g. enter conditions "
                                    + "trying to access inactive parent state)");
                            values[0] = false;
                            break;
                        }
                    }
                    value = callNode(condition, data, () -> condition.testCondition(this));
                    traceCondition(value ? StateTreeTraceEventType.PASSED : StateTreeTraceEventType.FAILED, tree, index,
                            data);
                } else {
                    value = condition.evaluationMode == StateTreeTypes.ConditionEvaluationMode.FORCED_TRUE;
                    traceCondition(value ? StateTreeTraceEventType.FORCED_SUCCESS : StateTreeTraceEventType.FORCED_FAILURE,
                            tree, index, null);
                }
                int open = Math.max(0, condition.deltaIndent) + 1;
                int close = Math.max(0, -condition.deltaIndent) + 1;
                operands[level] = i == 0 ? ExpressionOperand.COPY : condition.operand;
                level += open;
                values[level] = value;
                for (int c = 0; c < close; c++) {
                    level--;
                    values[level] = switch (operands[level]) {
                        case COPY -> values[level + 1];
                        case AND -> values[level] && values[level + 1];
                        case OR -> values[level] || values[level + 1];
                        case MULTIPLY -> throw new IllegalStateException("Multiply is for considerations only");
                    };
                    operands[level] = ExpressionOperand.COPY;
                }
            }
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
            tracePhasePop(phase);
        }
        return values[0];
    }

    /** EC:5183-5269: an enter condition's own state-change callbacks. */
    private void runConditionCallbacks(StateTreeExecutionFrame frame, StateTreeCompactState state, int handle, int phase,
                                       StateTreeTransitionResult transition) {
        if (!state.hasStateChangeConditions) {
            return;
        }
        StateTree tree = frame.tree;
        int first = state.enterConditionsBegin;
        int last = first + state.enterConditionsNum - 1;
        boolean forward = phase == 0;
        for (int n = 0; n < state.enterConditionsNum; n++) {
            int index = forward ? first + n : last - n;
            StateTreeConditionBase condition = (StateTreeConditionBase) tree.nodes[index];
            if (!condition.hasShouldCallStateChangeEvents) {
                continue;
            }
            boolean call = phase == 2 || transition.changeType == StateChangeType.CHANGED
                    || (transition.changeType == StateChangeType.SUSTAINED && condition.shouldStateChangeOnReselect);
            if (!call) {
                continue;
            }
            Object template = tree.defaultInstanceData[index];
            Object data = template == null ? null : StateTreeStructs.copy(template);
            if (data != null && condition.bindingsBatch >= 0) {
                copyInputBindings(condition, data);
            }
            callNode(condition, data, () -> {
                switch (phase) {
                    case 0 -> condition.enterState(this, transition);
                    case 1 -> condition.exitState(this, transition);
                    default -> condition.stateCompleted(this, exec().lastTickStatus, frame.activeStates);
                }
                return null;
            });
        }
    }

    // =====================================================================================================================
    // Exit / Enter / StateCompleted — spec C
    // =====================================================================================================================

    /** EC:3904-4084 (spec C.1). */
    private void exitState(@Nullable SelectStateResult selection, StateTreeTransitionResult transition) {
        StateTreeExecutionState exec = exec();
        if (exec.activeFrames.isEmpty()) {
            return;
        }
        copyAllBindingsOnActiveInstancesForExit();
        // in its trace scope (EC:3932)
        tracePhasePush(UpdatePhase.EXIT_STATES, null, StateTreeStateHandle.INVALID);
        try {
            exitStateInScope(selection, transition);
        } finally {
            tracePhasePop(UpdatePhase.EXIT_STATES);
        }
    }

    private void exitStateInScope(@Nullable SelectStateResult selection, StateTreeTransitionResult transition) {
        StateTreeExecutionState exec = exec();
        List<ActiveState> active = activePath();
        ActiveState target = selection != null ? selection.targetState : null;
        int common = 0;
        if (selection != null) {
            int n = Math.min(active.size(), selection.selectedStates.size());
            while (common < n && active.get(common).equals(selection.selectedStates.get(common))) {
                common++;
            }
        }
        List<ActiveState> changed = active.subList(common, active.size());
        boolean hasSustained = target != null && active.subList(0, common).contains(target);
        List<Integer> selectedFrames = selection != null ? selection.selectedFrames : List.of();
        boolean proceed = true;
        StateTreeTransitionResult tr = transition.copy();
        for (int fi = exec.activeFrames.size() - 1; fi >= 0 && proceed; fi--) {
            StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
            StateTreeExecutionFrame parent = fi > 0 ? exec.activeFrames.get(fi - 1) : null;
            StateTree tree = frame.tree;
            StateTreeExecutionFrame savedFrame = currentFrame;
            StateTreeExecutionFrame savedParent = currentParentFrame;
            int savedState = currentState;
            currentFrame = frame;
            currentParentFrame = parent;
            try {
                for (int si = frame.activeStates.num() - 1; si >= 0 && proceed; si--) {
                    ActiveState s = new ActiveState(frame.frameId, frame.activeStates.stateId(si),
                            frame.activeStates.get(si));
                    StateTreeCompactState state = tree.states[s.handle()];
                    boolean isCommon = !changed.contains(s);
                    if (isCommon && !hasSustained) {
                        proceed = false;
                        break;
                    }
                    if (isCommon && s.equals(target)) {
                        proceed = false;
                    }
                    currentState = s.handle();
                    tr.currentState = s.handle();
                    tr.changeType = isCommon ? StateChangeType.SUSTAINED : StateChangeType.CHANGED;
                    traceState(StateTreeTraceEventType.ON_EXITING, tree, s.handle());
                    for (int t = Math.min(frame.activeNodeIndex + 1, state.tasksBegin + state.tasksNum) - 1;
                         t >= state.tasksBegin; t--) {
                        StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                        if (task.taskEnabled && (tr.changeType == StateChangeType.CHANGED
                                || task.shouldStateChangeOnReselect)) {
                            Object data = nodeData(frame, s.stateId(), t);
                            StateTreeTransitionResult call = tr.copy();
                            callNode(task, data, () -> {
                                task.exitState(this, call);
                                return null;
                            });
                            copyOutputBindings(task, data);
                            // the transition's status, not the task's own — as Unreal traces it (EC:4046)
                            traceTask(StateTreeTraceEventType.ON_EXITED, tree, t, data, transition.currentRunStatus);
                        }
                        frame.activeNodeIndex = t - 1;
                    }
                    runConditionCallbacks(frame, state, s.handle(), 1, tr);
                    if ((tree.stateSelectionRules & SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES) == 0
                            && isCommon) {
                        frame.status(s.handle()).resetStatus(state.tasksNum);
                    }
                    if (!isCommon) {
                        cleanState(s.stateId());
                        frame.activeStates.pop();
                    }
                    traceState(StateTreeTraceEventType.ON_EXITED, tree, s.handle());
                }
            } finally {
                currentFrame = savedFrame;
                currentParentFrame = savedParent;
                currentState = savedState;
            }
            boolean frameCommon = selectedFrames.contains(frame.frameId);
            if (frame.globalFrame && (proceed || !frameCommon)) {
                StateTreeTransitionResult globalTransition = tr.copy();
                globalTransition.currentState = StateTreeStateHandle.INVALID;
                globalTransition.changeType = frameCommon ? StateChangeType.SUSTAINED : StateChangeType.CHANGED;
                stopGlobalsForFrame(parent, frame, globalTransition, true);
            }
            if (!frameCommon) {
                exec.activeFrames.remove(fi);
                // its states' data goes with it, and in a transition a linked asset's frame's own globals' (E4); globals a
                // frame for another root took over are told as the transition gives them up (updateInstanceData), the rest
                // as the tree ends (clearFrames)
                frame.dropStates();
                if (selection != null && !globalsInUse(frame.globalInstances, selection)) {
                    frame.dropOwnGlobals();
                }
            }
        }
    }

    /**
     * Whether a frame still runs on {@code data} — the one they were borrowed from when it stays (Unreal gives a linked
     * subtree's frame globals of its own the same way, {@code MakeAndAddTemporaryFrameWithNewRoot}), or another frame of the
     * selection not given its own yet.
     */
    private boolean globalsInUse(Object[] data, SelectStateResult selection) {
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            if (frame.holdsGlobals(data)) {
                return true;
            }
        }
        for (StateTreeExecutionFrame frame : selection.temporaryFrames) {
            if (frame.holdsGlobals(data)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A Linked or Linked Asset state's parameter bindings copied into its active parameters — Unreal's
     * {@code CopyBatchOnActiveInstances} of its {@code ParameterBindingsBatch}: what its subtree, or its asset, reads as its
     * parameters. The frame and the state are the ones being processed.
     */
    private void copyLinkedParameterBindings(StateTreeExecutionFrame frame, int stateId, StateTreeCompactState state) {
        if (state.parameterBindingsBatch < 0) {
            return;
        }
        StateTreeStateInstanceData data = frame.stateData.get(stateId);
        if (data != null && data.parameters != null) {
            copyBatch(frame.tree, state.parameterBindingsBatch, data.parameters, false);
        }
    }

    /** EC:226-233: the delayed transitions of a state that left. */
    private void cleanState(int stateId) {
        exec().delayedTransitions.removeIf(delayed -> delayed.stateId == stateId);
    }

    /** EC:3245-3332 (ExitState copy): inputs of active evaluators, and of active tasks that copy on exit, before any Exit. */
    private void copyAllBindingsOnActiveInstancesForExit() {
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            StateTree tree = frame.tree;
            StateTreeExecutionFrame savedFrame = currentFrame;
            currentFrame = frame;
            try {
                if (frame.globalFrame) {
                    for (int e = tree.evaluatorsBegin; e < tree.evaluatorsEnd() && e <= frame.activeNodeIndex; e++) {
                        copyInputBindings(tree.nodes[e], frame.globalInstances[tree.globalInstanceIndex(e)]);
                    }
                    for (int t = tree.globalTasksBegin; t < tree.globalTasksEnd() && t <= frame.activeNodeIndex; t++) {
                        StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                        if (task.shouldCopyBoundPropertiesOnExitState) {
                            copyInputBindings(task, frame.globalInstances[tree.globalInstanceIndex(t)]);
                        }
                    }
                }
                for (int si = 0; si < frame.activeStates.num(); si++) {
                    int handle = frame.activeStates.get(si);
                    int stateId = frame.activeStates.stateId(si);
                    StateTreeCompactState state = tree.states[handle];
                    int savedState = currentState;
                    currentState = handle;
                    try {
                        if (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) {
                            // EC:3302-3311: what a linked state hands its subtree, as it is about to be left
                            copyLinkedParameterBindings(frame, stateId, state);
                        }
                        for (int t = state.tasksBegin; t < state.tasksBegin + state.tasksNum && t <= frame.activeNodeIndex;
                             t++) {
                            StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                            if (task.shouldCopyBoundPropertiesOnExitState) {
                                copyInputBindings(task, nodeData(frame, stateId, t));
                            }
                        }
                    } finally {
                        currentState = savedState;
                    }
                }
            } finally {
                currentFrame = savedFrame;
            }
        }
    }

    /** EC:2374-2729 (spec C.2): kept states keep their data, new ones get the tree's defaults, the rest goes. */
    private void updateInstanceData(SelectStateResult selection) {
        for (int i = 0; i < selection.selectedStates.size(); i++) {
            ActiveState s = selection.selectedStates.get(i);
            StateTreeExecutionFrame frame = findFrame(s.frameId(), selection);
            if (frame == null) {
                continue;
            }
            if (findActiveFrame(frame.frameId) == null) {
                // EC:2502-2546
                Object[] borrowed = frame.resetBorrowedGlobals();
                if (borrowed != null && !globalsInUse(borrowed, selection)) {
                    // the frame they came from has been left: ⚠️ not Unreal's, whose dropped objects run on until they are
                    // collected (doc 52 §4.6)
                    StateTreeExecutionFrame.dropData(borrowed);
                }
            }
            if (!frame.activeStates.containsId(s.stateId()) || !frame.stateData.containsKey(s.stateId())) {
                StateTreeStateInstanceData data = new StateTreeStateInstanceData(frame.tree, s.handle());
                if (s.handle() == frame.rootState && frame.rootParametersElsewhere()) {
                    // EC:2585-2599: a subtree entered through a Linked state has no parameters of its own — its nodes
                    // read the Linked state's
                    data.parameters = null;
                } else {
                    // EC:2603-2668: a new state takes the parameters its selection made; a Linked Asset state that has
                    // none (kept, or made again while active, L.7) the asset's below it, as they are by default
                    StateTreePropertyBag temporary = storage.consumeTemporaryParameters(frame.frameId, s.handle());
                    if (temporary != null) {
                        data.parameters = temporary;
                    } else if (frame.tree.states[s.handle()].type == StateType.LINKED_ASSET
                            && i + 1 < selection.selectedStates.size()) {
                        StateTreeExecutionFrame below = findFrame(selection.selectedStates.get(i + 1).frameId(), selection);
                        if (below != null) {
                            data.parameters = below.tree.defaultParameters.copy();
                        }
                    }
                }
                frame.stateData.put(s.stateId(), data);
            }
        }
        List<StateTreeStateInstanceData> gone = new ArrayList<>(0);
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            frame.stateData.entrySet().removeIf(entry -> {
                for (ActiveState s : selection.selectedStates) {
                    if (s.stateId() == entry.getKey()) {
                        return false;
                    }
                }
                gone.add(entry.getValue());
                return true;
            });
        }
        // what their nodes keep with them is told, once the data is out — Unreal's objects in it are collected
        for (StateTreeStateInstanceData data : gone) {
            StateTreeExecutionFrame.dropData(data.tasks);
        }
    }

    /**
     * The frames go — the tree stopped, finished or failed to start: those still listed and those {@code ending}, taken
     * before an exit that already listed them off, each told ({@link StateTreeExecutionFrame#dropAll}; telling one twice is
     * nothing).
     */
    private static void clearFrames(StateTreeExecutionState exec, List<StateTreeExecutionFrame> ending) {
        List<StateTreeExecutionFrame> frames = new ArrayList<>(ending);
        frames.addAll(exec.activeFrames);
        exec.activeFrames.clear();
        for (StateTreeExecutionFrame frame : frames) {
            frame.dropAll();
        }
    }

    /** EC:3545-3626 (spec C.3). */
    private void captureNewStateEvents(SelectStateResult selection) {
        List<StateTreeEvent.Shared> inUse = new ArrayList<>();
        for (StateTreeExecutionState.DelayedTransition delayed : exec().delayedTransitions) {
            if (delayed.capturedEvent != null) {
                inUse.add(delayed.capturedEvent);
            }
        }
        boolean targetReached = false;
        for (ActiveState s : selection.selectedStates) {
            StateTreeExecutionFrame frame = findFrame(s.frameId(), selection);
            if (frame == null) {
                continue;
            }
            boolean common = frame.activeStates.containsId(s.stateId());
            targetReached |= s.equals(selection.targetState);
            if (!(!common || targetReached)) {
                continue;
            }
            StateTreeCompactState state = frame.tree.states[s.handle()];
            if (!state.hasRequiredEventToEnter) {
                continue;
            }
            StateTreeEvent.Shared event = null;
            for (SelectionEvent selectionEvent : selection.selectionEvents) {
                if (selectionEvent.state().equals(s)) {
                    event = selectionEvent.event();
                    break;
                }
            }
            if (event == null) {
                continue;
            }
            StateTreeStateInstanceData data = frame.stateData.get(s.stateId());
            if (data != null) {
                data.event = inUse.contains(event) ? event.copy() : event;
            }
            inUse.add(event);
        }
    }

    /** EC:3634-3897 (spec C.4). */
    private StateTreeRunStatus enterState(@Nullable SelectStateResult selection, StateTreeTransitionResult transition) {
        try {
            return enterStateInternal(selection, transition);
        } finally {
            // EC:3648
            storage.resetTemporaryInstances();
        }
    }

    private StateTreeRunStatus enterStateInternal(@Nullable SelectStateResult selection,
                                                  StateTreeTransitionResult transition) {
        StateTreeExecutionState exec = exec();
        if (selection == null) {
            return StateTreeRunStatus.FAILED;
        }
        updateInstanceData(selection);
        if (selection.selectedStates.isEmpty()) {
            return StateTreeRunStatus.FAILED;
        }
        captureNewStateEvents(selection);
        exec.stateChangeCount++;
        StateTreeTransitionResult tr = transition.copy();
        StateTreeRunStatus result = StateTreeRunStatus.RUNNING;
        boolean targetReached = false;
        int currentFrameId = 0;
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        // in its trace scope (EC:3681) — closed whatever happens, where an early return in Unreal leaves it open (§6 #17)
        tracePhasePush(UpdatePhase.ENTER_STATES, null, StateTreeStateHandle.INVALID);
        try {
            for (ActiveState s : selection.selectedStates) {
                boolean frameIsNew = s.frameId() != currentFrameId;
                currentFrameId = s.frameId();
                int fi = indexOfActiveFrame(s.frameId());
                boolean added = false;
                if (fi < 0) {
                    StateTreeExecutionFrame temporary = selection.temporaryFrame(s.frameId());
                    if (temporary == null) {
                        break;
                    }
                    exec.activeFrames.add(temporary);
                    fi = exec.activeFrames.size() - 1;
                    added = true;
                }
                StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
                StateTreeExecutionFrame parent = fi > 0 ? exec.activeFrames.get(fi - 1) : null;
                boolean common = frame.activeStates.containsId(s.stateId());
                targetReached |= s.equals(selection.targetState);
                boolean sustained = common && targetReached;
                if (common && !sustained) {
                    continue;
                }
                if (frameIsNew && !added && !frame.haveEntered && frame.globalFrame) {
                    StateTreeTransitionResult globalTransition = tr.copy();
                    globalTransition.currentState = StateTreeStateHandle.INVALID;
                    globalTransition.changeType = StateChangeType.SUSTAINED;
                    result = StateTreeRunStatus.priority(result, startGlobalsForFrame(parent, frame, globalTransition,
                            true));
                    if (result == StateTreeRunStatus.FAILED) {
                        break;
                    }
                }
                StateTree tree = frame.tree;
                StateTreeCompactState state = tree.states[s.handle()];
                currentFrame = frame;
                currentParentFrame = parent;
                currentState = s.handle();
                if (!sustained) {
                    frame.status(s.handle()).resetStatus(state.tasksNum);
                    if (!frame.activeStates.push(s.handle(), s.stateId())) {
                        log.error("StateTree: Reached the maximum number of active states (" + StateTreeActiveStates.MAX_STATES
                                + ").");
                        break;
                    }
                }
                tr.currentState = s.handle();
                tr.changeType = sustained ? StateChangeType.SUSTAINED : StateChangeType.CHANGED;
                if (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) {
                    // EC:3787-3796: what a linked state hands its subtree is copied again as it is entered, sustained too
                    copyLinkedParameterBindings(frame, s.stateId(), state);
                }
                traceState(StateTreeTraceEventType.ON_ENTERING, tree, s.handle());
                runConditionCallbacks(frame, state, s.handle(), 0, tr);
                StateTreeTasksStatus.View status = frame.status(s.handle());
                for (int k = 0; k < state.tasksNum; k++) {
                    int t = state.tasksBegin + k;
                    StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                    if (!task.taskEnabled) {
                        continue;
                    }
                    frame.activeNodeIndex = t;
                    Object data = nodeData(frame, s.stateId(), t);
                    copyInputBindings(task, data);
                    if (tr.changeType == StateChangeType.CHANGED || task.shouldStateChangeOnReselect) {
                        StateTreeTransitionResult call = tr.copy();
                        StateTreeRunStatus r = callNode(task, data, () -> task.enterState(this, call));
                        int current = status.setTaskStatusWithPriority(k, r.toTaskStatus(), null);
                        r = StateTreeRunStatus.fromTaskStatus(current);
                        if (r != StateTreeRunStatus.FAILED) {
                            copyOutputBindings(task, data);
                        }
                        traceTask(StateTreeTraceEventType.ON_ENTERED, tree, t, data, r);
                        if (status.isConsidered(k)) {
                            result = StateTreeRunStatus.priority(result, r);
                            if (result == StateTreeRunStatus.FAILED) {
                                break;
                            }
                        }
                    }
                }
                // after its tasks, the one that failed too (EC:3883)
                traceState(StateTreeTraceEventType.ON_ENTERED, tree, s.handle());
                if (result == StateTreeRunStatus.FAILED) {
                    break;
                }
            }
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
            tracePhasePop(UpdatePhase.ENTER_STATES);
        }
        traceActiveStates();
        exec.hasPendingCompletedState = result != StateTreeRunStatus.RUNNING;
        return result;
    }

    /** EC:4091-4154 (spec C.6): every active state of every frame, leaf to root, tasks in reverse. */
    private void stateCompleted() {
        StateTreeExecutionState exec = exec();
        if (exec.activeFrames.isEmpty()) {
            return;
        }
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        // in its trace scope (EC:4103)
        tracePhasePush(UpdatePhase.STATE_COMPLETED, null, StateTreeStateHandle.INVALID);
        try {
            for (int fi = exec.activeFrames.size() - 1; fi >= 0; fi--) {
                StateTreeExecutionFrame frame = exec.activeFrames.get(fi);
                StateTree tree = frame.tree;
                currentFrame = frame;
                currentParentFrame = fi > 0 ? exec.activeFrames.get(fi - 1) : null;
                for (int si = frame.activeStates.num() - 1; si >= 0; si--) {
                    int handle = frame.activeStates.get(si);
                    int stateId = frame.activeStates.stateId(si);
                    StateTreeCompactState state = tree.states[handle];
                    currentState = handle;
                    traceState(StateTreeTraceEventType.ON_STATE_COMPLETED, tree, handle);
                    for (int t = state.tasksBegin + state.tasksNum - 1; t >= state.tasksBegin; t--) {
                        StateTreeTaskBase task = (StateTreeTaskBase) tree.nodes[t];
                        if (t <= frame.activeNodeIndex && task.taskEnabled) {
                            Object data = nodeData(frame, stateId, t);
                            callNode(task, data, () -> {
                                task.stateCompleted(this, exec.lastTickStatus, frame.activeStates);
                                return null;
                            });
                        }
                    }
                    runConditionCallbacks(frame, state, handle, 2, new StateTreeTransitionResult());
                }
            }
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
            tracePhasePop(UpdatePhase.STATE_COMPLETED);
        }
    }

    // =====================================================================================================================
    // Finishing a task — spec C.8
    // =====================================================================================================================

    /**
     * <b>Completes a task from inside its own callback</b> — Unreal's {@code FinishTask} (EC:2246-2306): only the node being
     * called; its status goes up to Succeeded or Failed, and the tree looks at it at its next transitions.
     */
    public void finishTask(StateTreeTaskBase task, FinishTaskType type) {
        if (currentNode != task || currentFrame == null) {
            log.warning("StateTree: FinishTask can only be called on the node being called.");
            return;
        }
        int taskStatus = type == FinishTaskType.SUCCEEDED ? StateTreeRunStatus.SUCCEEDED.toTaskStatus()
                : StateTreeRunStatus.FAILED.toTaskStatus();
        StateTree tree = currentFrame.tree;
        if (StateTreeStateHandle.isValid(currentState) && !StateTreeStateHandle.isCompletion(currentState)) {
            StateTreeCompactState state = tree.states[currentState];
            int k = task.nodeIndex - state.tasksBegin;
            StateTreeTasksStatus.View status = currentFrame.status(currentState);
            status.setTaskStatusWithPriority(k, taskStatus, null);
            exec().hasPendingCompletedState |= status.isCompleted();
        } else {
            int k = task.nodeIndex - tree.globalTasksBegin;
            StateTreeTasksStatus.View status = currentFrame.globalStatus();
            status.setTaskStatusWithPriority(k, taskStatus, null);
            exec().hasPendingCompletedState |= status.isCompleted();
        }
    }

    // =====================================================================================================================
    // Events — transitions spec B
    // =====================================================================================================================

    /** Unreal's {@code SendEvent} (EC:918-938): queued for the next transitions; wakes a sleeping tree. */
    public void sendEvent(GameplayTag tag, @Nullable Object payload, String origin) {
        if (!isValid()) {
            log.warning("StateTree: SendEvent on a tree that is not ready.");
            return;
        }
        if (isTracing()) {
            traceLog(StateTreeTraceEvent.Verbosity.LOG, "Send Event '" + (tag != null && tag.isValid() ? tag.name() : "")
                    + "'");
        }
        if (storage.eventQueue.sendEvent(owner, tag, payload, origin, log)) {
            scheduleNextTick(StateTreeScheduledTick.Reason.EVENT);
        }
    }

    public void sendEvent(GameplayTag tag) {
        sendEvent(tag, null, "");
    }

    /** Unreal's {@code ConsumeEvent}: by identity. */
    public boolean consumeEvent(StateTreeEvent.Shared event) {
        return storage.eventQueue.consumeEvent(event);
    }

    /** The events waiting — Unreal's {@code GetEventsToProcessView}; to consume some on the way, {@link #forEachEvent}. */
    public List<StateTreeEvent.Shared> getEventsToProcess() {
        return storage.eventQueue.events();
    }

    /**
     * Unreal's {@code ForEachEvent}: the events waiting, in order; {@link StateTreeEventQueue.Visit#CONSUME} takes the one
     * visited away and goes on, {@link StateTreeEventQueue.Visit#BREAK} stops.
     */
    public void forEachEvent(java.util.function.Function<StateTreeEvent.Shared, StateTreeEventQueue.Visit> visitor) {
        storage.eventQueue.forEachEvent(visitor);
    }

    // =====================================================================================================================
    // Scheduling — transitions spec D
    // =====================================================================================================================

    /** Unreal's {@code AddScheduledTickRequest}: a handle to update or remove it with. */
    public int addScheduledTickRequest(StateTreeScheduledTick tick) {
        int handle = exec().addScheduledTickRequest(tick);
        scheduleNextTick(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
        return handle;
    }

    public void updateScheduledTickRequest(int handle, StateTreeScheduledTick tick) {
        if (exec().updateScheduledTickRequest(handle, tick)) {
            scheduleNextTick(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
        }
    }

    public void removeScheduledTickRequest(int handle) {
        if (exec().removeScheduledTickRequest(handle)) {
            scheduleNextTick(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
        }
    }

    /**
     * Unreal's {@code GetMutableExecutionExtension}: what the tree was started with to wake its host
     * ({@link StartParameters#withExtension}) — through which a node finds the host running it — or null.
     */
    @Nullable
    public StateTreeExecutionExtension getExecutionExtension() {
        return exec().executionExtension;
    }

    /**
     * <b>A handle to reach this tree later</b> — Unreal's {@code MakeWeakExecutionContext}: made in a node's callback, it
     * remembers that node, its state and its frame (see {@link StateTreeWeakExecutionContext}).
     */
    public StateTreeWeakExecutionContext makeWeakExecutionContext() {
        return new StateTreeWeakExecutionContext(this);
    }

    @Nullable
    StateTreeExecutionFrame currentlyProcessedFrame() {
        return currentFrame;
    }

    /**
     * Unreal's {@code GetCurrentlyProcessedStateSelection} (EC:4303-4309): the selection being made, else the requested
     * transition's — "use the current transition request first (for linked frame)".
     */
    @Nullable
    SelectStateResult currentlyProcessedStateSelection() {
        return temporaryStorage != null ? temporaryStorage : requested != null ? requested.selection : null;
    }

    int currentlyProcessedNodeIndex() {
        return currentNode != null ? currentNode.nodeIndex : -1;
    }

    /** EC:945-954. */
    private void scheduleNextTick(StateTreeScheduledTick.Reason reason) {
        if (allowedToScheduleNextTick && rootTree.isScheduledTickAllowed() && exec().executionExtension != null) {
            exec().executionExtension.scheduleNextTick(reason);
        }
    }

    /** Unreal's {@code GetNextScheduledTick} (EC:409-570, transitions spec D.2). */
    public StateTreeScheduledTick getNextScheduledTick() {
        if (!isValid()) {
            return StateTreeScheduledTick.sleep();
        }
        StateTreeExecutionState exec = exec();
        if (exec.treeRunStatus != StateTreeRunStatus.RUNNING) {
            return StateTreeScheduledTick.sleep();
        }
        for (StateTreeExecutionFrame frame : exec.activeFrames) {
            if (!frame.tree.isScheduledTickAllowed()) {
                return StateTreeScheduledTick.everyFrames(StateTreeScheduledTick.Reason.FORCED);
            }
        }
        boolean hasEvents = storage.eventQueue.hasEvents();
        Float customRate = null;
        StateTreeScheduledTick.Reason customReason = StateTreeScheduledTick.Reason.NONE;
        boolean everyFrame = false;
        StateTreeScheduledTick.Reason reason = StateTreeScheduledTick.Reason.NONE;
        for (StateTreeExecutionFrame frame : exec.activeFrames) {
            if (frame.tree.doesRequestTickGlobalTasks(hasEvents)) {
                everyFrame = true;
            }
            for (int si = 0; si < frame.activeStates.num(); si++) {
                StateTreeCompactState state = frame.tree.states[frame.activeStates.get(si)];
                if (state.hasCustomTickRate) {
                    if (customRate == null || customRate > state.customTickRate) {
                        customRate = state.customTickRate;
                        customReason = StateTreeScheduledTick.Reason.STATE_CUSTOM_TICK_RATE;
                    }
                } else if (customRate == null) {
                    if (state.doesRequestTickTasks(hasEvents)) {
                        everyFrame = true;
                        reason = StateTreeScheduledTick.Reason.TASK_TICKING;
                    } else if (state.shouldTickTransitions(hasEvents, false)) {
                        everyFrame = true;
                        reason = StateTreeScheduledTick.Reason.TRANSITION_TICKING;
                    }
                }
            }
        }
        if (customRate == null && everyFrame) {
            return StateTreeScheduledTick.everyFrames(reason);
        }
        if (customRate != null && customRate <= 0.0f) {
            return StateTreeScheduledTick.everyFrames(customReason);
        }
        if (!exec.scheduledTickRequests.isEmpty()) {
            StateTreeScheduledTick request = exec.cachedScheduledTickRequest;
            if (request.shouldTickEveryFrames() || request.shouldTickOnceNextFrame()) {
                return request;
            }
            // FMath::Min(A, B) = A < B ? A : B — a tie takes the newer one's reason
            if (customRate == null || request.tickRate() <= customRate) {
                customRate = request.tickRate();
                customReason = request.reason();
            }
        }
        if (!storage.transitionRequests.isEmpty()) {
            return StateTreeScheduledTick.nextFrame(StateTreeScheduledTick.Reason.TRANSITION_REQUEST);
        }
        if (hasEvents && storage.owningEventQueue) {
            return StateTreeScheduledTick.nextFrame(StateTreeScheduledTick.Reason.EVENT);
        }
        if (exec.hasPendingCompletedState) {
            return StateTreeScheduledTick.nextFrame(StateTreeScheduledTick.Reason.COMPLETED_STATE);
        }
        for (StateTreeExecutionState.DelayedTransition delayed : exec.delayedTransitions) {
            if (customRate == null || delayed.timeLeft <= customRate) {
                customRate = delayed.timeLeft;
                customReason = StateTreeScheduledTick.Reason.DELAYED_TRANSITION;
            }
        }
        if (customRate != null) {
            return StateTreeScheduledTick.customTickRate(customRate, customReason);
        }
        return StateTreeScheduledTick.sleep();
    }

    // =====================================================================================================================
    // Node data and bindings
    // =====================================================================================================================

    /** <b>A node's instance data</b>, read in its callback — Unreal's {@code GetInstanceData}; null for a node with none. */
    @Nullable
    public Object getInstanceData(StateTreeNodeBase node) {
        if (node == currentNode) {
            return currentNodeData;
        }
        if (currentFrame == null) {
            return null;
        }
        StateTree tree = currentFrame.tree;
        int index = node.nodeIndex;
        if (tree.isGlobalNode(index) && currentFrame.globalsData() != null) {
            // a linked subtree's frame reads the global frame's it hangs from (Unreal's GetDataView by handle)
            return currentFrame.globalsData()[tree.globalInstanceIndex(index)];
        }
        if (node instanceof StateTreePropertyFunctionBase) {
            return propertyFunctionData(tree, index);
        }
        for (int si = currentFrame.activeStates.num() - 1; si >= 0; si--) {
            StateTreeCompactState state = tree.states[currentFrame.activeStates.get(si)];
            if (index >= state.tasksBegin && index < state.tasksBegin + state.tasksNum) {
                return nodeData(currentFrame, currentFrame.activeStates.stateId(si), index);
            }
        }
        return null;
    }

    /** {@link #getInstanceData}, cast. */
    @SuppressWarnings("unchecked")
    public <T> T getInstanceData(StateTreeNodeBase node, Class<T> type) {
        return (T) getInstanceData(node);
    }

    /** A node's Start-to-Stop data — Unreal's execution runtime data. */
    @Nullable
    public Object getExecutionRuntimeData(StateTreeNodeBase node) {
        return storage.executionRuntimeData(currentFrame != null ? currentFrame.tree : rootTree, node.nodeIndex);
    }

    /**
     * An item of external data a node linked — Unreal's {@code GetExternalData} (ECH:671-697): the one of the tree of the frame
     * being processed, a linked asset's its own.
     */
    @SuppressWarnings("unchecked")
    public <T> T getExternalData(StateTreeLinker.Handle<T> handle) {
        Object[] data = currentFrame != null && currentFrame.externalData != null ? currentFrame.externalData
                : collectExternalData(currentFrame != null ? currentFrame.tree : rootTree);
        return data != null && handle.index() < data.length ? (T) data[handle.index()] : null;
    }

    /** The state being processed, or invalid — Unreal's {@code GetCurrentlyProcessedState}. */
    public int getCurrentlyProcessedState() {
        return currentState;
    }

    @Nullable
    private Object nodeData(StateTreeExecutionFrame frame, int stateId, int nodeIndex) {
        StateTreeStateInstanceData data = frame.stateData.get(stateId);
        if (data == null) {
            return null;
        }
        StateTreeCompactState state = frame.tree.states[data.handle];
        int k = nodeIndex - state.tasksBegin;
        return k >= 0 && k < data.tasks.length ? data.tasks[k] : null;
    }

    private interface NodeCall<R> {
        R call();
    }

    private <R> R callNode(StateTreeNodeBase node, @Nullable Object data, NodeCall<R> call) {
        StateTreeNodeBase savedNode = currentNode;
        Object savedData = currentNodeData;
        currentNode = node;
        currentNodeData = data;
        try {
            return call.call();
        } finally {
            currentNode = savedNode;
            currentNodeData = savedData;
        }
    }

    private void callNode(StateTreeNodeBase node, @Nullable Object data, Runnable call) {
        callNode(node, data, () -> {
            call.run();
            return null;
        });
    }

    /** A node's input bindings into its data; false when a copy failed (the rest still copied). */
    private boolean copyInputBindings(StateTreeNodeBase node, @Nullable Object data) {
        if (node.bindingsBatch < 0 || data == null) {
            return true;
        }
        return copyBatch(treeOf(currentFrame), node.bindingsBatch, data, false);
    }

    /**
     * <b>One batch of copies into {@code target}</b> — Unreal's {@code CopyBatchInternal} (EC:3346-3412): the property
     * functions the batch runs first, each on data fresh from the tree's defaults — Unreal's evaluation scope, put up for the
     * batch and taken down after it — then the copies, which read what they worked out. On the active instances every copy
     * is made, a failed one too; {@code withValidation} stops at the first source that is not there now (EC:3384-3399). False
     * when a copy failed.
     */
    private boolean copyBatch(StateTree tree, int batchIndex, Object target, boolean withValidation) {
        StateTreePropertyBindings.Batch batch = tree.bindings.batch(batchIndex);
        if (batch == null) {
            return true;
        }
        if (!batch.hasFunctions()) {
            return withValidation ? copyCopiesWithValidation(tree, batchIndex, target)
                    : tree.bindings.copyBatch(batchIndex, target, resolver);
        }
        EvaluationScope scope = new EvaluationScope(tree, batch.functionsBegin(), batch.functionsEnd());
        evaluationScopes.add(scope);
        try {
            evaluatePropertyFunctions(scope, withValidation);
            return withValidation ? copyCopiesWithValidation(tree, batchIndex, target)
                    : tree.bindings.copyBatch(batchIndex, target, resolver);
        } finally {
            evaluationScopes.remove(evaluationScopes.size() - 1);
        }
    }

    /**
     * Unreal's {@code EvaluatePropertyFunctionsInternal} (EC:5406-5430): in order — a function's own functions before it —
     * its inputs copied in (a copy that fails is let be, as Unreal's), then its {@code execute}.
     */
    private void evaluatePropertyFunctions(EvaluationScope scope, boolean withValidation) {
        StateTree tree = scope.tree;
        for (int index = scope.begin; index < scope.end; index++) {
            StateTreePropertyFunctionBase function = (StateTreePropertyFunctionBase) tree.nodes[index];
            Object data = scope.data[index - scope.begin];
            if (function.bindingsBatch >= 0 && data != null) {
                copyBatch(tree, function.bindingsBatch, data, withValidation);
            }
            callNode(function, data, () -> function.execute(this));
        }
    }

    /**
     * The data of the property functions one batch runs — Unreal's {@code FEvaluationScopeInstanceContainer}: nodes
     * {@code [begin, end)} of {@code tree}, each made from the tree's defaults (EC:241-251), gone with the batch.
     */
    private static final class EvaluationScope {
        final StateTree tree;
        final int begin;
        final int end;
        final Object[] data;

        EvaluationScope(StateTree tree, int begin, int end) {
            this.tree = tree;
            this.begin = begin;
            this.end = end;
            this.data = new Object[end - begin];
            for (int i = begin; i < end; i++) {
                Object template = tree.defaultInstanceData[i];
                data[i - begin] = template == null ? null : StateTreeStructs.copy(template);
            }
        }
    }

    /**
     * A property function's data as it is now — EC:2790-2810: in the scopes put up, from the latest, the one of this tree
     * that holds it; null outside the batch it runs for.
     */
    @Nullable
    private Object propertyFunctionData(StateTree tree, int nodeIndex) {
        for (int s = evaluationScopes.size() - 1; s >= 0; s--) {
            EvaluationScope scope = evaluationScopes.get(s);
            if (scope.tree == tree && nodeIndex >= scope.begin && nodeIndex < scope.end) {
                return scope.data[nodeIndex - scope.begin];
            }
        }
        return null;
    }

    /** A node's output bindings out of its data. */
    private void copyOutputBindings(StateTreeNodeBase node, @Nullable Object data) {
        if (node.outputBindingsBatch < 0 || data == null) {
            return;
        }
        StateTreePropertyBindings bindings = treeOf(currentFrame).bindings;
        for (StateTreePropertyBindings.Copy copy : bindings.batchCopies(node.outputBindingsBatch)) {
            bindings.copyProperty(copy, resolveDataHandle(copy.externalHandle), data);
        }
    }

    /** The tree {@code frame} runs — a linked asset's frame its asset — and the root tree outside of any frame. */
    private StateTree treeOf(@Nullable StateTreeExecutionFrame frame) {
        return frame != null ? frame.tree : rootTree;
    }

    /**
     * A state's parameters as a binding reads them — Unreal's {@code GetDataViewOrTemporary} for state parameter data: the
     * active instance of that state (by handle, as Unreal's {@code IsActiveInstanceHandleSourceValid}), else the temporary
     * copy made while selecting it; null when neither exists.
     */
    @Nullable
    private StateTreePropertyBag stateParameters(StateTreeExecutionFrame frame, int stateHandle) {
        return frame.parametersOf(stateHandle, storage);
    }

    /**
     * EC:7162-7204: while a state is selected its parameters exist — the active ones, else a temporary copy of its defaults
     * — and its parameter bindings are copied into them, so its enter conditions and its children can read them. ⚠️ As
     * Unreal: when the state is active and is selected as a new instance, the bindings land in the active instance and the
     * new one starts from the defaults (doc 52 §3.2). A subtree's root reads its parameters where its frame says
     * ({@link StateTreeExecutionFrame#rootParameters}) — entered through a Linked state, they are the Linked state's, which
     * its selection made already.
     */
    private void updateSelectionParameters(@Nullable StateTreeExecutionFrame parent, StateTreeExecutionFrame frame,
                                           StateTreeCompactState state, int handle,
                                           @Nullable StateTreePropertyBag overrideParameters) {
        StateTreeExecutionFrame savedFrame = currentFrame;
        StateTreeExecutionFrame savedParent = currentParentFrame;
        int savedState = currentState;
        currentFrame = frame;
        currentParentFrame = parent;
        currentState = handle;
        try {
            boolean subtreeRoot = state.type == StateType.SUBTREE && handle == frame.rootState;
            StateTreePropertyBag parameters = subtreeRoot ? frame.rootParameters(storage) : stateParameters(frame, handle);
            // EC:7170-7174: none, or none to see — an empty bag is no struct, so Unreal makes one even for a state that runs,
            // which a Linked Asset state made again while it runs (L.7) then takes, a linked override's values with it
            if (parameters == null || !subtreeRoot && parameters.size() == 0) {
                // EC:7175-7192: a linked override's parameters, else the state's template
                parameters = overrideParameters != null ? overrideParameters.copy()
                        : state.parameters != null ? state.parameters.copy() : new StateTreePropertyBag();
                if (subtreeRoot) {
                    storage.addTemporaryParameters(frame.rootParametersFrame.frameId, frame.rootParametersState, parameters);
                } else {
                    storage.addTemporaryParameters(frame.frameId, handle, parameters);
                }
            }
            if (state.parameterBindingsBatch >= 0) {
                // the copy may fail — by design, as Unreal's (EC:7200-7202)
                copyBatchWithValidation(frame.tree, state.parameterBindingsBatch, parameters);
            }
        } finally {
            currentFrame = savedFrame;
            currentParentFrame = savedParent;
            currentState = savedState;
        }
    }

    /**
     * Unreal's {@code CopyBatchWithValidation} (EC:3340-3412): stops at the first source that is not there now — a state that
     * is not active, an event not being tested — and says so; the copies before it stay done.
     */
    private boolean copyBatchWithValidation(StateTree tree, int batchIndex, Object target) {
        return copyBatch(tree, batchIndex, target, true);
    }

    private boolean copyCopiesWithValidation(StateTree tree, int batchIndex, Object target) {
        StateTreePropertyBindings bindings = tree.bindings;
        boolean ok = true;
        for (StateTreePropertyBindings.Copy copy : bindings.batchCopies(batchIndex)) {
            Object source = resolveDataHandle(copy.externalHandle);
            if (source == null) {
                return false;
            }
            ok &= bindings.copyProperty(copy, source, target);
        }
        return ok;
    }

    /** The active states, for messages — Unreal's {@code GetStateStatusString}. */
    private String stateStatus() {
        return String.join("/", getActiveStateNames());
    }

    private String describePath(List<ActiveState> path) {
        StringBuilder text = new StringBuilder();
        for (ActiveState state : path) {
            StateTreeExecutionFrame frame = findActiveFrame(state.frameId());
            if (!text.isEmpty()) {
                text.append('.');
            }
            text.append(frame != null ? frame.tree.states[state.handle()].name : String.valueOf(state.handle()));
        }
        return text.toString();
    }

    /** Where a binding's source is now — Unreal's {@code GetDataViewOrTemporary}: the active data or the selection's. */
    @Nullable
    Object resolveDataHandle(StateTreeDataHandle handle) {
        StateTreeExecutionFrame frame = currentFrame;
        switch (handle.source()) {
            case CONTEXT -> {
                return handle.index() < contextData.length ? contextData[handle.index()] : null;
            }
            case EXTERNAL -> {
                // the frame's tree's (Unreal's ExternalDataBaseIndex, EC:2813-2815)
                Object[] external = frame != null && frame.externalData != null ? frame.externalData
                        : collectExternalData(frame != null ? frame.tree : rootTree);
                return external != null && handle.index() < external.length ? external[handle.index()] : null;
            }
            case GLOBAL_PARAMETER -> {
                return frame != null ? frame.globalParameters(storage) : storage.globalParameters;
            }
            case EVALUATOR, GLOBAL_TASK -> {
                StateTreeExecutionFrame global = frame != null ? frame
                        : (exec().activeFrames.isEmpty() ? null : exec().activeFrames.get(0));
                Object[] globals = global == null ? null : global.globalsData();
                return globals == null ? null : globals[global.tree.globalInstanceIndex(handle.index())];
            }
            case SUBTREE_PARAMETER -> {
                // only the frame's own root's (Unreal checks it, IDC:390)
                return frame == null || handle.stateHandle() != frame.rootState ? null : frame.rootParameters(storage);
            }
            case TASK -> {
                if (frame == null) {
                    return null;
                }
                int index = frame.activeStates.indexOfReverse(handle.stateHandle());
                return index >= 0 ? nodeData(frame, frame.activeStates.stateId(index), handle.index()) : null;
            }
            case STATE_PARAMETER -> {
                return frame == null ? null : stateParameters(frame, handle.stateHandle());
            }
            case STATE_EVENT -> {
                if (currentSelection != null && frame != null) {
                    for (SelectionEvent selectionEvent : currentSelection.selectionEvents) {
                        if (selectionEvent.state().handle() == handle.stateHandle()
                                && selectionEvent.state().frameId() == frame.frameId) {
                            return selectionEvent.event().get();
                        }
                    }
                }
                if (frame == null) {
                    return null;
                }
                int index = frame.activeStates.indexOfReverse(handle.stateHandle());
                if (index >= 0) {
                    StateTreeStateInstanceData data = frame.stateData.get(frame.activeStates.stateId(index));
                    return data != null && data.event != null ? data.event.get() : null;
                }
                return null;
            }
            case TRANSITION_EVENT -> {
                return currentTransitionEvent != null ? currentTransitionEvent.get() : null;
            }
            case PROPERTY_FUNCTION -> {
                return propertyFunctionData(treeOf(frame), handle.index());
            }
            default -> {
                return null;
            }
        }
    }

    // =====================================================================================================================
    // Queries
    // =====================================================================================================================

    /** The tree's status — Unreal's {@code GetStateTreeRunStatus}. */
    public StateTreeRunStatus getStateTreeRunStatus() {
        return exec().treeRunStatus;
    }

    public StateTreeRunStatus getLastTickStatus() {
        return exec().lastTickStatus;
    }

    /** The names of the active states, every frame in order — Unreal's {@code GetActiveStateNames}. */
    public List<String> getActiveStateNames() {
        List<String> names = new ArrayList<>();
        for (StateTreeExecutionFrame frame : exec().activeFrames) {
            for (int i = 0; i < frame.activeStates.num(); i++) {
                names.add(frame.tree.states[frame.activeStates.get(i)].name);
            }
        }
        return names;
    }

    // =====================================================================================================================
    // Helpers
    // =====================================================================================================================

    @Nullable
    private StateTreeExecutionFrame findActiveFrame(int frameId) {
        return exec().findActiveFrame(frameId);
    }

    private int indexOfActiveFrame(int frameId) {
        return exec().indexOfActiveFrame(frameId);
    }

    @Nullable
    private StateTreeExecutionFrame findFrame(int frameId, @Nullable SelectStateResult selection) {
        StateTreeExecutionFrame frame = findActiveFrame(frameId);
        if (frame != null || selection == null) {
            return frame;
        }
        return selection.temporaryFrame(frameId);
    }

    /** Unreal's {@code RemoveAtSwap}. */
    private static <T> void removeAtSwap(List<T> list, int index) {
        int last = list.size() - 1;
        if (index != last) {
            list.set(index, list.get(last));
        }
        list.remove(last);
    }
}
