package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A node as the editor keeps it</b> — Unreal's {@code FStateTreeEditorNode} ({@code StateTreeEditorNode.h}): the node
 * object, its instance data (made from the node's {@link StateTreeNodeBase#getInstanceDataType} — or its
 * {@link StateTreeNodeBase#getInstanceDataBag} — when added, then edited),
 * its execution runtime data, the id bindings name it by, and — for conditions and considerations — how it joins the one
 * before it.
 *
 * <p>The compiler copies the node and the data ({@link StateTreeStructs#copy}), as Unreal's copies the structs: what is
 * changed here after compiling does not reach the compiled tree.
 *
 * @param <T> the node's class
 */
public final class StateTreeEditorNode<T extends StateTreeNodeBase> {

    /** What bindings to its instance data name — given anew to a copy (a paste, a duplicate), as Unreal's {@code ID}. */
    public UUID id;

    private final T node;

    @Nullable
    private Object instanceData;

    @Nullable
    private Object executionRuntimeData;
    /** Conditions and considerations: how deep in the expression's parentheses (0–4). */
    public int expressionIndent;
    /** Conditions and considerations: how it joins the one before it (the first is always Copy). */
    public ExpressionOperand expressionOperand = ExpressionOperand.AND;

    public StateTreeEditorNode(T node) {
        this(UUID.randomUUID(), node);
    }

    public StateTreeEditorNode(UUID id, T node) {
        this.id = id;
        this.node = node;
        this.instanceData = defaultInstanceData(node);
        Class<?> runtime = node.getExecutionRuntimeDataType();
        this.executionRuntimeData = runtime == null ? null : StateTreeStructs.instantiate(runtime);
    }

    /**
     * What a new node's instance data starts as: a new instance of its {@link StateTreeNodeBase#getInstanceDataBag}, which
     * follows it, or an empty bag when that cannot be told now; else a new object of its class; null for none.
     */
    @Nullable
    public static Object defaultInstanceData(StateTreeNodeBase node) {
        Class<?> type = node.getInstanceDataType();
        if (type == StateTreePropertyBag.class) {
            StateTreePropertyBag layout = node.getInstanceDataBag();
            return layout == null ? new StateTreePropertyBag() : layout.newInstance();
        }
        return type == null ? null : StateTreeStructs.instantiate(type);
    }

    /** The node itself — its own settings, shared by every run of the compiled tree. */
    public T getNode() {
        return node;
    }

    /** Its instance data's defaults — what each run starts from. */
    @Nullable
    public Object instanceData() {
        return instanceData;
    }

    @SuppressWarnings("unchecked")
    public <D> D getInstanceData() {
        return (D) instanceData;
    }

    public void setInstanceData(@Nullable Object instanceData) {
        this.instanceData = instanceData;
    }

    @Nullable
    public Object executionRuntimeData() {
        return executionRuntimeData;
    }

    public void setExecutionRuntimeData(@Nullable Object executionRuntimeData) {
        this.executionRuntimeData = executionRuntimeData;
    }

    /**
     * The node's name, else what the node calls itself ({@link StateTreeNodeBase#getTypeName}), else its type's — Unreal's
     * {@code GetName} ({@code StateTreeEditorNode.cpp:201-234}): what the compiler's messages and the running node go by.
     * The editor shows {@link StateTreeEditorDescriptions#nodeName}, translated.
     */
    public String getName() {
        if (node == null) {
            return "";
        }
        if (node.name != null && !node.name.isEmpty()) {
            return node.name;
        }
        if (node instanceof StateTreeUnknownNode unknown) {
            return unknown.typeId();
        }
        String typeName = node.getTypeName();
        if (typeName != null && !typeName.isEmpty()) {
            return typeName;
        }
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(node.getClass());
        return type == null ? node.getClass().getSimpleName() : StateTreeNodeTypes.displayName(type);
    }

    /** What bindings to the node object itself name — Unreal's {@code GetNodeID}. */
    public UUID nodeId() {
        return combine(id, "Node Struct");
    }

    /** Unreal's {@code FGuid::Combine(id, NewDeterministicGuid(salt))}: an id derived from another, the same every time. */
    static UUID combine(UUID id, String salt) {
        return UUID.nameUUIDFromBytes((id + "/" + salt).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String toString() {
        return "EditorNode(" + node + ")";
    }
}
