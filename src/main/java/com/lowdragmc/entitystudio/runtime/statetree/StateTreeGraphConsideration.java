package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeConsiderationBase;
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
 * <b>A consideration written as a graph</b> — Unreal's {@code FStateTreeBlueprintConsiderationWrapper}
 * ({@code StateTreeConsiderationBlueprintBase.cpp:19-34, 82-87}): Get Score asked, its Return the score — 0 when the graph
 * has none or reaches none — which the tree holds to 0..1. Data new for every evaluation, runner kept, as a condition's
 * ({@link StateTreeGraphCondition}).
 */
public class StateTreeGraphConsideration extends StateTreeConsiderationBase implements StateTreeGraphNodes.GraphNode {

    /** The graph asset — Unreal's {@code ConsiderationClass}: saved, picked as the node's type, no row of its own. */
    @Persisted
    @ESAssetRef(ESAssetKinds.STATE_TREE_NODE_ID)
    public AssetRef graph = AssetRef.EMPTY;

    @Nullable
    private transient CompoundTag payload;

    private transient Map<UUID, StateTreeLinker.Handle<?>> components = Map.of();

    /** A new node of {@code graph}. */
    public static StateTreeGraphConsideration of(AssetRef graph) {
        StateTreeGraphConsideration consideration = new StateTreeGraphConsideration();
        consideration.graph = graph;
        return consideration;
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
    public Class<?> getExecutionRuntimeDataType() {
        return StateTreeGraphNodes.RunSlot.class;
    }

    @Override
    public ValidationResult compile(CompileContext context) {
        return StateTreeGraphNodes.compile(this, StateTreeNodeTypes.Kind.CONSIDERATION, context)
                ? ValidationResult.VALID
                : ValidationResult.INVALID;
    }

    @Override
    protected float getScore(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = StateTreeGraphNodes.runFor(
                this, StateTreeNodeTypes.Kind.CONSIDERATION, context.getExecutionRuntimeData(this));
        if (run == null || !run.signature.has(EsStateTreeNodes.GetScore.class)) {
            return 0.0f;
        }
        StateTreeGraphNodeRun.Call call = new StateTreeGraphNodeRun.Call(null, 0.0f, null);
        boolean threw = run.ask(
                context,
                context.getInstanceData(this, StateTreePropertyBag.class),
                components,
                EsStateTreeNodes.GetScore.class,
                call);
        return call.scoreAnswer(threw);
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
