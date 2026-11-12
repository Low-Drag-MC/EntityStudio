package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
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
 * <b>A condition written as a graph</b> — Unreal's {@code FStateTreeBlueprintConditionWrapper}
 * ({@code StateTreeConditionBlueprintBase.cpp:20-45}): Test Condition asked, its Return the answer — false when the graph
 * has none or reaches none. Its data is new for every evaluation, as Unreal's default copies the Blueprint object each
 * time; the graph's runner is kept from one evaluation to the next instead of read again (doc 52 §4.1), which comes to the
 * same — every variable is given its value afresh and every node forgets what it remembered.
 */
public class StateTreeGraphCondition extends StateTreeConditionBase implements StateTreeGraphNodes.GraphNode {

    /** The graph asset — Unreal's {@code ConditionClass}: saved, picked as the node's type, no row of its own. */
    @Persisted
    @ESAssetRef(ESAssetKinds.STATE_TREE_NODE_ID)
    public AssetRef graph = AssetRef.EMPTY;

    @Nullable
    private transient CompoundTag payload;

    private transient Map<UUID, StateTreeLinker.Handle<?>> components = Map.of();

    /** A new node of {@code graph}. */
    public static StateTreeGraphCondition of(AssetRef graph) {
        StateTreeGraphCondition condition = new StateTreeGraphCondition();
        condition.graph = graph;
        return condition;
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
        return StateTreeGraphNodes.compile(this, StateTreeNodeTypes.Kind.CONDITION, context)
                ? ValidationResult.VALID
                : ValidationResult.INVALID;
    }

    /** Unreal's {@code TestCondition}: the context taken for the call only. */
    @Override
    public boolean testCondition(StateTreeExecutionContext context) {
        StateTreeGraphNodeRun run = StateTreeGraphNodes.runFor(
                this, StateTreeNodeTypes.Kind.CONDITION, context.getExecutionRuntimeData(this));
        if (run == null || !run.signature.has(EsStateTreeNodes.TestCondition.class)) {
            return false;
        }
        StateTreeGraphNodeRun.Call call = new StateTreeGraphNodeRun.Call(null, 0.0f, null);
        boolean threw = run.ask(
                context,
                context.getInstanceData(this, StateTreePropertyBag.class),
                components,
                EsStateTreeNodes.TestCondition.class,
                call);
        return call.conditionAnswer(threw);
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
