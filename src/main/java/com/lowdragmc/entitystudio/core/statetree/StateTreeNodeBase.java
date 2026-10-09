package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>What every node of a state tree is</b> — Unreal's {@code FStateTreeNodeBase} ({@code StateTreeNodeBase.h}): the node itself,
 * which a compiled tree shares between every entity running it and so must not change while running, plus the classes of
 * the per-run data it keeps.
 *
 * <ul>
 *   <li><b>Instance data</b> ({@link #getInstanceDataType}): made from the tree's defaults each time the node's state is
 *       entered as a new instance, kept while the state is re-selected; read in callbacks with
 *       {@link StateTreeExecutionContext#getInstanceData}. Its fields are the node's properties — bindable by
 *       {@link StateTreeProperty} category.</li>
 *   <li><b>Execution runtime data</b> ({@link #getExecutionRuntimeDataType}): from Start to Stop, kept while the node is
 *       inactive ({@code StateTreeNodeBase.h:99-108}).</li>
 * </ul>
 *
 * <p>Java API first (doc 52 §2.2): a task, condition or evaluator is a subclass; the editor and graph-written nodes sit on
 * top of the same classes.
 */
public abstract class StateTreeNodeBase {

    /** Its name — what logs and the debugger say, and what Unreal's tests look for. */
    public String name = "";

    /** Its index in the compiled tree's nodes; set by the compiler. */
    int nodeIndex = -1;
    /** Its input bindings, or -1; set by the compiler. */
    int bindingsBatch = -1;
    /** Its output bindings, or -1; set by the compiler. */
    int outputBindingsBatch = -1;

    public String getName() {
        return name;
    }

    /** The class of its per-run data, or null for none. Must have a public no-argument constructor. */
    @Nullable
    public Class<?> getInstanceDataType() {
        return null;
    }

    /** The class of its Start-to-Stop data, or null for none. */
    @Nullable
    public Class<?> getExecutionRuntimeDataType() {
        return null;
    }

    /**
     * Unreal's {@code Link}: asks the linker for the external data it reads — components of the owner, a log — each a
     * handle to read with {@link StateTreeExecutionContext#getExternalData}. False fails the tree's link.
     */
    public boolean link(StateTreeLinker linker) {
        return true;
    }

    /**
     * Unreal's {@code Compile} ({@code StateTreeNodeBase.h:129-132}): checks the node's settings while the tree compiles, its
     * messages errors when the result is {@link ValidationResult#INVALID} and warnings otherwise.
     */
    public ValidationResult compile(CompileContext context) {
        return ValidationResult.NOT_VALIDATED;
    }

    /** Unreal's {@code EDataValidationResult}. */
    public enum ValidationResult {
        INVALID,
        VALID,
        NOT_VALIDATED
    }

    /** Unreal's {@code ICompileNodeContext}. */
    public interface CompileContext {
        void addValidationError(String message);

        /** The node's instance data as it will be compiled. */
        @Nullable
        Object getInstanceData();

        boolean hasBindingForProperty(String propertyName);
    }

    public int nodeIndex() {
        return nodeIndex;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "(" + name + ")";
    }
}
