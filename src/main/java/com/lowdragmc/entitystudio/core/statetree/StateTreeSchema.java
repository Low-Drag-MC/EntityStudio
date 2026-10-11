package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * <b>What a kind of tree may contain and runs with</b> — Unreal's {@code UStateTreeSchema} ({@code StateTreeSchema.h:30-135}):
 * which nodes are allowed, the context it is given, whether it may sleep between ticks, and its state selection rules.
 *
 * <p>No separate AI schema (doc 52 §2.2: one asset, one component): the context is the tree's owner, everything else a
 * node reaches through external data (component refs). Subclasses are other kinds of tree ({@link StateTreeSchemas}).
 */
public class StateTreeSchema {

    /** The plain schema: what editor data has until given another (the editor gives a new asset the component schema). */
    public static final StateTreeSchema DEFAULT = new StateTreeSchema();

    /**
     * One item of context a tree is given when it runs — Unreal's {@code FStateTreeExternalDataDesc} for context data: a
     * name, a class, and the id bindings to it name.
     */
    public record ContextDataDesc(String name, Class<?> type, UUID id) {
        public ContextDataDesc(String name, Class<?> type) {
            this(name, type, UUID.nameUUIDFromBytes(("context/" + name).getBytes(StandardCharsets.UTF_8)));
        }
    }

    private static final List<ContextDataDesc> OWNER = List.of(new ContextDataDesc("Owner", Object.class));

    /** The context items, in order; a {@link StateTreeDataHandle.Source#CONTEXT} handle indexes it. */
    public List<ContextDataDesc> contextData() {
        return OWNER;
    }

    /** Whether a node class may be used — Unreal's {@code IsStructAllowed}. */
    public boolean isNodeAllowed(Class<? extends StateTreeNodeBase> nodeClass) {
        return true;
    }

    /** Unreal's {@code IsStateTypeAllowed}. */
    public boolean isStateTypeAllowed(StateType type) {
        return true;
    }

    /** Unreal's {@code IsStateSelectionAllowed}. */
    public boolean isStateSelectionAllowed(SelectionBehavior behavior) {
        return true;
    }

    /**
     * Whether the tree may sleep between ticks — Unreal's {@code IsScheduledTickAllowed}; the component schema's default is
     * yes ({@code StateTreeComponentSchema.cpp:24-28}).
     */
    public boolean isScheduledTickAllowed() {
        return true;
    }

    /** Unreal's {@code GetStateSelectionRules}: the defaults, both 5.7 rules on. */
    public int stateSelectionRules() {
        return StateTreeTypes.SelectionRules.DEFAULT;
    }

    /** Whether the tree and its states may choose All / Any (Unreal's {@code AllowTasksCompletion}); else both are Any. */
    public boolean allowTasksCompletion() {
        return true;
    }

    /** Unreal's {@code AllowEnterConditions}: off, the editor shows no enter conditions and clears any. */
    public boolean allowEnterConditions() {
        return true;
    }

    /** Unreal's {@code AllowUtilityConsiderations}. */
    public boolean allowUtilityConsiderations() {
        return true;
    }

    /** Unreal's {@code AllowEvaluators}. */
    public boolean allowEvaluators() {
        return true;
    }

    /** Unreal's {@code AllowMultipleTasks}: off, a state has one task ({@link StateTreeEditorState#singleTask}). */
    public boolean allowMultipleTasks() {
        return true;
    }

    /** Unreal's {@code AllowGlobalParameters}: off, the editor does not show the root parameters. */
    public boolean allowGlobalParameters() {
        return true;
    }
}
