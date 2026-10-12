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
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * <b>An evaluator written as a graph</b> — Unreal's {@code FStateTreeBlueprintEvaluatorWrapper}
 * ({@code StateTreeEvaluatorBlueprintBase.cpp:22-75}): Tree Start takes the context, Tick uses it, Tree Stop lets it go
 * — and, not Unreal's, what its graph started with it ({@link #treeStop}).
 */
public class StateTreeGraphEvaluator extends StateTreeEvaluatorBase implements StateTreeGraphNodes.GraphNode {

    /** The graph asset — Unreal's {@code EvaluatorClass}. */
    @Configurable(name = "es.state_tree.node.graph", tips = "es.state_tree.node.graph.tips")
    @ESAssetRef(ESAssetKinds.STATE_TREE_NODE_ID)
    public AssetRef graph = AssetRef.EMPTY;

    @Nullable
    private transient CompoundTag payload;
    private transient Map<UUID, StateTreeLinker.Handle<?>> components = Map.of();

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
        return StateTreeGraphNodes.compile(this, StateTreeNodeTypes.Kind.EVALUATOR, context) ? ValidationResult.VALID
                : ValidationResult.INVALID;
    }

    /** Unreal's {@code TreeStart} ({@code StateTreeEvaluatorBlueprintBase.cpp:22-30}): the context taken, Tree Start run. */
    @Override
    public void treeStart(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = runFor(context, true);
        if (run != null) {
            run.run(run.entries(EsStateTreeNodes.TreeStart.class), new StateTreeGraphNodeRun.Call(null, 0.0f, null));
        }
    }

    @Override
    public void tick(StateTreeExecutionContext context, float deltaTime) {
        StateTreeGraphNodeRun run = runFor(context, false);
        if (run != null) {
            run.run(run.entries(EsStateTreeNodes.EvaluatorTick.class),
                    new StateTreeGraphNodeRun.Call(null, deltaTime, null));
        }
    }

    /**
     * Unreal's {@code TreeStop} ({@code :32-41}): Tree Stop run, the context let go. ⚠️ Not Unreal's: its waits, timers and
     * bindings go too — Unreal's go only when the dropped object is collected, at no time anyone can tell, and a loop in
     * them would otherwise run on beside the next start's for as long as the body lives.
     */
    @Override
    public void treeStop(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = StateTreeGraphNodes.existingRun(context.getInstanceData(this));
        if (run != null) {
            run.run(run.entries(EsStateTreeNodes.TreeStop.class), new StateTreeGraphNodeRun.Call(null, 0.0f, null));
            run.leave();
        }
    }

    /**
     * The run kept with this tree's instance, made the first time — at Tree Start, the context taken; or, for data the tree
     * gave its defaults again (a transition to another root), at the next Tick, with none: Unreal's object made then has
     * none ({@code :43-49} caches nothing).
     */
    @Nullable
    private StateTreeGraphNodeRun runFor(StateTreeExecutionContext context, boolean starting) {
        StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
        StateTreeGraphNodes.fillComponents(components, context, data);
        StateTreeGraphNodeRun run = StateTreeGraphNodes.existingRun(data);
        if (run == null) {
            run = StateTreeGraphNodes.runFor(this, StateTreeNodeTypes.Kind.EVALUATOR, data);
            if (run != null) {
                run.attach(context, data, starting);
                run.begin();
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
    public StateTreeText getDescription(DescriptionContext context) {
        return StateTreeGraphNodes.description(this);
    }

    @Override
    public String getIconName() {
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        return signature == null ? "" : signature.settings().iconName;
    }

    @Override
    public int getIconColor() {
        StateTreeGraphSignature signature = StateTreeGraphNodes.signatureOf(this);
        return signature == null ? GREY : signature.settings().iconColor;
    }
}
