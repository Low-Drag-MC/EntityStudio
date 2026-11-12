package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEvaluatorBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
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
 * <b>An evaluator written as a graph</b> — Unreal's {@code FStateTreeBlueprintEvaluatorWrapper}
 * ({@code StateTreeEvaluatorBlueprintBase.cpp:22-75}): Tree Start takes the context, Tick uses it, Tree Stop lets it go
 * — and, not Unreal's, what its graph started with it ({@link #treeStop}).
 */
public class StateTreeGraphEvaluator extends StateTreeEvaluatorBase implements StateTreeGraphNodes.GraphNode {

    /** The graph asset — Unreal's {@code EvaluatorClass}: saved, picked as the node's type, no row of its own. */
    @Persisted
    @ESAssetRef(ESAssetKinds.STATE_TREE_NODE_ID)
    public AssetRef graph = AssetRef.EMPTY;

    @Nullable
    private transient CompoundTag payload;

    private transient Map<UUID, StateTreeLinker.Handle<?>> components = Map.of();

    /** A new node of {@code graph}. */
    public static StateTreeGraphEvaluator of(AssetRef graph) {
        StateTreeGraphEvaluator evaluator = new StateTreeGraphEvaluator();
        evaluator.graph = graph;
        return evaluator;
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

    @Override
    public ValidationResult compile(CompileContext context) {
        return StateTreeGraphNodes.compile(this, StateTreeNodeTypes.Kind.EVALUATOR, context)
                ? ValidationResult.VALID
                : ValidationResult.INVALID;
    }

    /** Unreal's {@code TreeStart} ({@code StateTreeEvaluatorBlueprintBase.cpp:22-31}): the context taken, Tree Start run. */
    @Override
    public void treeStart(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = runOf(context, true);
        if (run != null) {
            run.run(run.entries(EsStateTreeNodes.TreeStart.class), new StateTreeGraphNodeRun.Call(null, 0.0f, null));
        }
    }

    @Override
    public void tick(StateTreeExecutionContext context, float deltaTime) {
        StateTreeGraphNodeRun run = runOf(context, false);
        if (run != null) {
            run.run(
                    run.entries(EsStateTreeNodes.EvaluatorTick.class),
                    new StateTreeGraphNodeRun.Call(null, deltaTime, null));
        }
    }

    /**
     * Unreal's {@code TreeStop} ({@code :33-42}): Tree Stop run, the context let go — on data the tree gave its defaults
     * again too, before any Tick made its run. ⚠️ Not Unreal's (doc 52 §4.4.1, deviation 8): its waits, timers and bindings
     * go too — Unreal's last until the dropped object is collected.
     */
    @Override
    public void treeStop(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = runOf(context, false);
        if (run != null) {
            run.run(run.entries(EsStateTreeNodes.TreeStop.class), new StateTreeGraphNodeRun.Call(null, 0.0f, null));
            run.leave();
        }
    }

    /**
     * The run kept with this tree's instance, made the first time — at Tree Start, the context taken; or, for data the tree
     * gave its defaults again (a transition to another root), at the next Tick or Tree Stop, with none: Unreal's object made
     * then has none ({@code :44-50} caches nothing).
     */
    @Nullable
    private StateTreeGraphNodeRun runOf(StateTreeExecutionContext context, boolean starting) {
        StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
        StateTreeGraphNodeRun run = StateTreeGraphNodes.existingRun(data);
        if (run == null) {
            run = StateTreeGraphNodes.runFor(this, StateTreeNodeTypes.Kind.EVALUATOR, data);
            if (run != null) {
                run.enter(context, data, components, starting);
            }
        }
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
