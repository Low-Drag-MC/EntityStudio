package com.lowdragmc.entitystudio.core.statetree;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the editor says about a node in a tree</b> — Unreal's {@code UStateTreeEditorData::GetNodeDescription}
 * ({@code StateTreeEditorData.cpp:878-907}) and the binding lookup a description reads: a node's title (its name, else what
 * it says it does, else its type's name), and where a property is bound from ({@code Source.path}, the source by the name
 * Unreal gives its bindable struct, {@code :1296-1796}).
 */
public final class StateTreeEditorDescriptions {

    private StateTreeEditorDescriptions() {}

    /**
     * A node's title: its own name, else its description — null when it has neither, for the editor to show its type's
     * name.
     */
    @Nullable
    public static StateTreeText title(StateTreeEditorData data, StateTreeEditorNode<?> node) {
        StateTreeNodeBase base = node.getNode();
        if (base == null) {
            return null;
        }
        if (base.name != null && !base.name.isEmpty()) {
            return StateTreeText.literal(base.name);
        }
        return description(data, node);
    }

    /** What the node says it does, or null for nothing (a description that throws says nothing). */
    @Nullable
    public static StateTreeText description(StateTreeEditorData data, StateTreeEditorNode<?> node) {
        StateTreeNodeBase base = node.getNode();
        if (base == null) {
            return null;
        }
        try {
            StateTreeText description = base.getDescription(context(data, node));
            return description == null || description.isEmpty() ? null : description;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** What a node's description reads in {@code data}: its instance data, and where its properties are bound from. */
    public static StateTreeNodeBase.DescriptionContext context(StateTreeEditorData data, StateTreeEditorNode<?> node) {
        return new StateTreeNodeBase.DescriptionContext() {
            @Override
            public UUID id() {
                return node.id;
            }

            @Nullable
            @Override
            public Object instanceData() {
                return node.instanceData();
            }

            @Nullable
            @Override
            public StateTreeText boundTo(String path) {
                return StateTreeEditorDescriptions.boundTo(data, node.id, path);
            }
        };
    }

    /**
     * Unreal's {@code GetBindingSourceDisplayName}: where the property at {@code path} of struct {@code target} is bound from
     * — the source's name, and its path after a dot by the names its properties show (Unreal's segment display names) when
     * it is not the whole struct — or null when nothing binds it.
     */
    @Nullable
    public static StateTreeText boundTo(StateTreeEditorData data, UUID target, String path) {
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (!target.equals(binding.targetPath().structId())
                    || !path.equals(binding.targetPath().toString())) {
                continue;
            }
            if (binding.function() != null) {
                return functionSource(data, binding);
            }
            UUID sourceId = binding.sourcePath().structId();
            StateTreeEditorStructs.Struct source =
                    sourceId == null ? null : StateTreeEditorStructs.find(data, sourceId);
            StateTreeText name = structName(data, source);
            if (binding.sourcePath().isEmpty()) {
                return name;
            }
            StateTreeText sourcePath = source == null
                    ? StateTreeText.literal(binding.sourcePath().toString())
                    : StateTreeEditorBindings.displayPath(data, source, binding.sourcePath());
            return StateTreeText.join(name, StateTreeText.literal("."), sourcePath);
        }
        return null;
    }

    /** The functions being described, inside one another — a file written by hand may bind one into itself. */
    private static final ThreadLocal<Set<UUID>> DESCRIBING = ThreadLocal.withInitial(HashSet::new);

    /**
     * Where a function binding reads from — Unreal's {@code GetPropertyPathDisplayName} for a property function's path
     * ({@code StateTreeEditorPropertyBindings.cpp:270-325}): what the function says it works out — its inputs as they are
     * bound, so nested functions read {@code ((A + B) / C)} — else its name; and the path after it, but for a single Output,
     * which is left unsaid. "???" for a function of a type this build does not have.
     */
    public static StateTreeText functionSource(StateTreeEditorData data, StateTreeEditorPropertyBinding binding) {
        StateTreeEditorNode<?> function = binding.function();
        StateTreeNodeBase base = function.getNode();
        if (base == null
                || base instanceof StateTreeUnknownNode
                || !DESCRIBING.get().add(function.id)) {
            return StateTreeText.literal("???");
        }
        try {
            StateTreeText name = description(data, function);
            if (name == null) {
                name = nodeName(function);
            }
            int skip = StateTreePropertyFunctionBase.singleOutput(base.getInstanceDataType()) != null ? 1 : 0;
            List<PropertyBindingPath.Segment> segments = binding.sourcePath().segments();
            if (segments.size() <= skip) {
                return name;
            }
            PropertyBindingPath rest = binding.sourcePath().withSegments(segments.subList(skip, segments.size()));
            return StateTreeText.join(name, StateTreeText.literal("."), StateTreeText.literal(rest.toString()));
        } finally {
            DESCRIBING.get().remove(function.id);
        }
    }

    /**
     * The name a bindable struct goes by — Unreal's {@code FStateTreeBindableStructDesc::Name}: "Parameters" (the tree's and
     * a state's), the context's own name, "Enter Event", "Transition", "Transition Event", a node's {@link #nodeName}; "???"
     * for one that is gone.
     */
    public static StateTreeText structName(StateTreeEditorData data, @Nullable StateTreeEditorStructs.Struct struct) {
        if (struct == null) {
            return StateTreeText.literal("???");
        }
        return switch (struct.kind()) {
            case GLOBAL_PARAMETER, STATE_PARAMETER -> StateTreeText.translatable("es.state_tree.struct.parameters");
            case STATE_EVENT -> StateTreeText.translatable("es.state_tree.struct.enter_event");
            case TRANSITION_EVENT -> StateTreeText.translatable("es.state_tree.struct.transition_event");
            case CONTEXT -> {
                if (data.schema != null) {
                    for (StateTreeSchema.ContextDataDesc desc : data.schema.contextData()) {
                        if (desc.id().equals(struct.id())) {
                            yield StateTreeText.literal(desc.name());
                        }
                    }
                }
                yield StateTreeText.literal("???");
            }
            case NONE ->
                struct.transition() != null
                        ? StateTreeText.translatable("es.state_tree.struct.transition")
                        : StateTreeText.literal("???");
            default -> struct.node() == null ? StateTreeText.literal("???") : nodeName(struct.node());
        };
    }

    /** A node's own name, else its type's — Unreal's {@code FStateTreeEditorNode::GetName}. */
    public static StateTreeText nodeName(StateTreeEditorNode<?> node) {
        StateTreeNodeBase base = node.getNode();
        if (base == null) {
            return StateTreeText.translatable("es.state_tree.editor.node.none");
        }
        if (base.name != null && !base.name.isEmpty()) {
            return StateTreeText.literal(base.name);
        }
        if (base instanceof StateTreeUnknownNode unknown) {
            return StateTreeText.literal(unknown.typeId());
        }
        return typeName(base);
    }

    /** What a node is called for its type: what it says ({@link StateTreeNodeBase#getTypeName}), else its type's name. */
    public static StateTreeText typeName(StateTreeNodeBase node) {
        String own = node.getTypeName();
        if (own != null && !own.isEmpty()) {
            return StateTreeText.literal(own);
        }
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(node.getClass());
        return type == null
                ? StateTreeText.literal(node.getClass().getSimpleName())
                : StateTreeText.translatable(type.nameKey());
    }
}
