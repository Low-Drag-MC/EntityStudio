package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeActiveStates;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A task written as a graph</b> — Unreal's {@code FStateTreeBlueprintTaskWrapper}
 * ({@code StateTreeTaskBlueprintBase.h:173-207}, {@code .cpp:146-249}): its instance data is the graph's variables
 * ({@link StateTreeGraphSignature}); each call goes to the graph's entry for it on the instance's run
 * ({@link StateTreeGraphNodeRun}). What Unreal reads off the Blueprint as the tree compiles is read off the asset here —
 * whether it ticks (it has a Tick entry), the four other flags from its settings — and stays as compiled until the tree
 * compiles again.
 */
public class StateTreeGraphTask extends StateTreeTaskBase implements StateTreeGraphNodes.GraphNode {

    /** The graph asset — Unreal's {@code TaskClass}: saved, picked as the node's type, no row of its own. */
    @Persisted
    @ESAssetRef(ESAssetKinds.STATE_TREE_NODE_ID)
    public AssetRef graph = AssetRef.EMPTY;

    /** What the tree was compiled with — set by {@link #compile}. */
    @Nullable
    private transient CompoundTag payload;
    /** Its component-typed Context variables' external data — set by {@link #link}. */
    private transient Map<UUID, StateTreeLinker.Handle<?>> components = Map.of();
    /**
     * The graph's "considered for completion" the node's own switch last followed ({@link #followSourceAsset}) — its
     * archetype's value, which a switch still at is no author's; null before it has followed one.
     */
    @Nullable
    private transient Boolean followedCompletion;

    /**
     * A new node of {@code graph} — whether it counts towards its state's completion as the graph's settings start one, as
     * Unreal's new node is an instance of its Blueprint class, made from the class defaults.
     */
    public static StateTreeGraphTask of(AssetRef graph) {
        StateTreeGraphTask task = new StateTreeGraphTask();
        task.graph = graph;
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(task);
        if (signature != null) {
            task.consideredForCompletion = signature.settings().consideredForCompletion;
            task.followedCompletion = task.consideredForCompletion;
        }
        return task;
    }

    @Override
    public boolean link(StateTreeLinker linker) {
        components = StateTreeGraphNodes.linkComponents(this, linker);
        return true;
    }

    @Override
    public boolean findsContext(String property) {
        return StateTreeGraphNodes.findsContext(this, property);
    }

    @Override
    public boolean showsParameter(String property) {
        return StateTreeGraphNodes.showsParameter(this, property);
    }

    @Override
    public AssetRef graph() {
        return graph;
    }

    @Override
    @Nullable
    public CompoundTag compiledPayload() {
        return payload;
    }

    @Override
    public void setCompiledPayload(@Nullable CompoundTag payload) {
        this.payload = payload;
    }

    @Override
    public Class<?> getInstanceDataType() {
        return StateTreePropertyBag.class;
    }

    @Override
    @Nullable
    public StateTreePropertyBag getInstanceDataBag() {
        return StateTreeGraphNodes.layoutOf(this);
    }

    /**
     * Unreal's {@code Compile} ({@code StateTreeTaskBlueprintBase.cpp:186-209}): the flags the graph and its settings give
     * — ticking only when the graph has a Tick entry, as Unreal's {@code bShouldCallTick} for a Blueprint.
     */
    @Override
    public ValidationResult compile(CompileContext context) {
        if (!StateTreeGraphNodes.compile(this, StateTreeNodeTypes.Kind.TASK, context)) {
            return ValidationResult.INVALID;
        }
        StateTreeGraphSignature signature = StateTreeGraphNodes.compiledSignature(this);
        StateTreeNodeGraphSettings settings = signature.settings();
        shouldStateChangeOnReselect = settings.shouldStateChangeOnReselect;
        shouldCallTick = signature.has(EsStateTreeNodes.TaskTick.class);
        shouldCallTickOnlyOnEvents = settings.shouldCallTickOnlyOnEvents;
        shouldCopyBoundPropertiesOnTick = settings.shouldCopyBoundPropertiesOnTick;
        shouldCopyBoundPropertiesOnExitState = settings.shouldCopyBoundPropertiesOnExitState;
        return ValidationResult.VALID;
    }

    /**
     * The node's own switch, unless its graph does not let a node change it: then the graph's — Unreal's, read off the
     * Blueprint node's instance object, which a node can only change where its class lets it
     * ({@code StateTreeEditorNodeUtils.cpp:64-110}).
     */
    @Override
    public boolean isTaskConsideredForCompletion() {
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        return signature != null && !signature.settings().canEditConsideredForCompletion
                ? signature.settings().consideredForCompletion
                : consideredForCompletion;
    }

    @Override
    public boolean canEditTaskConsideredForCompletion() {
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        return signature == null || signature.settings().canEditConsideredForCompletion;
    }

    /**
     * The graph's, as Unreal's Blueprint node keeps its switch on its instance object, whose archetype is the class
     * default object ({@code StateTreeEditorNodeUtils.cpp:66}) — the one the node last followed, so a tree saved as a new
     * default arrives is saved against the one its switch was at.
     */
    @Override
    public boolean defaultConsideredForCompletion() {
        if (followedCompletion != null) {
            return followedCompletion;
        }
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        return signature == null
                ? super.defaultConsideredForCompletion()
                : signature.settings().consideredForCompletion;
    }

    /**
     * Read at a default, the switch follows it — one guessed while the graph cannot be read too, so the graph's own replaces
     * it once it can be, as Unreal's object, loaded only with its class, never holds a guess.
     */
    @Override
    public void readConsideredForCompletion(@Nullable Boolean saved) {
        super.readConsideredForCompletion(saved);
        if (saved == null || !canEditTaskConsideredForCompletion()) {
            followedCompletion = consideredForCompletion;
        }
    }

    /** A switch still at the graph's default it last followed takes the graph's default now. */
    @Override
    public void followSourceAsset() {
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        if (signature == null) {
            return;
        }
        boolean now = signature.settings().consideredForCompletion;
        if (followedCompletion != null && consideredForCompletion == followedCompletion) {
            consideredForCompletion = now;
        }
        followedCompletion = now;
    }

    /**
     * Unreal's {@code EnterState} ({@code StateTreeTaskBlueprintBase.cpp:38-61}): the context taken, the status back to
     * Running, Enter State run — what it finished with there is the answer, else Running.
     */
    @Override
    public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
        if (!(StateTreeGraphNodes.runFor(this, StateTreeNodeTypes.Kind.TASK, data)
                instanceof StateTreeGraphNodeRun.TaskRun run)) {
            return StateTreeRunStatus.FAILED;
        }
        run.enter(context, data, components, true);
        run.runStatus = StateTreeRunStatus.RUNNING;
        return run.answering(
                run.entries(EsStateTreeNodes.EnterState.class),
                new StateTreeGraphNodeRun.Call(transition.copy(), 0.0f, null));
    }

    /** Unreal's {@code Tick} ({@code :88-105}): no new context, no status reset. */
    @Override
    public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
        StateTreeGraphNodeRun.TaskRun run = runOf(context);
        return run == null
                ? StateTreeRunStatus.RUNNING
                : run.answering(
                        run.entries(EsStateTreeNodes.TaskTick.class),
                        new StateTreeGraphNodeRun.Call(null, deltaTime, null));
    }

    /** Unreal's {@code ExitState} ({@code :63-78}): Exit State run, then its waits and timers let go, its context too. */
    @Override
    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        StateTreeGraphNodeRun run = runOf(context);
        if (run == null) {
            return;
        }
        run.run(
                run.entries(EsStateTreeNodes.ExitState.class),
                new StateTreeGraphNodeRun.Call(transition.copy(), 0.0f, null));
        run.leave();
    }

    /** Unreal's {@code StateCompleted} ({@code :80-86}). */
    @Override
    public void stateCompleted(
            StateTreeExecutionContext context,
            StateTreeRunStatus completionStatus,
            StateTreeActiveStates completedActiveStates) {
        StateTreeGraphNodeRun run = runOf(context);
        if (run != null) {
            run.run(
                    run.entries(EsStateTreeNodes.StateCompleted.class),
                    new StateTreeGraphNodeRun.Call(null, 0.0f, completionStatus));
        }
    }

    /**
     * The run kept with the node's data — made now for data the tree gave its defaults again without entering the node: a
     * global task's on a transition to another root (Unreal's {@code UpdateInstanceData},
     * {@code StateTreeExecutionContext.cpp:2502-2546}), whose object made then is still ticked and exited, no context cached.
     */
    @Nullable
    private StateTreeGraphNodeRun.TaskRun runOf(StateTreeExecutionContext context) {
        StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
        if (StateTreeGraphNodes.existingRun(data) instanceof StateTreeGraphNodeRun.TaskRun run) {
            return run;
        }
        if (!(StateTreeGraphNodes.runFor(this, StateTreeNodeTypes.Kind.TASK, data)
                instanceof StateTreeGraphNodeRun.TaskRun run)) {
            return null;
        }
        run.enter(context, data, components, false);
        return run;
    }

    @Override
    @Nullable
    public String getTypeName() {
        return StateTreeGraphNodes.typeName(this);
    }

    @Override
    @Nullable
    public StateTreeText getTypeTooltip() {
        return StateTreeGraphNodes.typeTooltip(this);
    }

    @Override
    @Nullable
    public Object getSourceAsset() {
        return StateTreeGraphNodes.payloadOf(graph);
    }

    @Override
    @Nullable
    public StateTreeText getDescription(DescriptionContext context) {
        return StateTreeGraphNodes.description(this, context);
    }

    @Override
    public String getIconName() {
        return StateTreeGraphNodes.iconName(this);
    }

    @Override
    public int getIconColor() {
        return StateTreeGraphNodes.iconColor(this);
    }
}
