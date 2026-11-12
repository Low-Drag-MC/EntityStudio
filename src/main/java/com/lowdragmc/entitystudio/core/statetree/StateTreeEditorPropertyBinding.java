package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A binding as the editor keeps it</b> — Unreal's {@code FStateTreePropertyPathBinding}: from a source path to a target
 * path, each starting at a struct's id. An output binding (Unreal 5.7) has the node's Output property as its target and copies
 * the other way, out of the node.
 *
 * <p>A function binding holds the {@link StateTreePropertyFunctionBase} node its value is worked out by — Unreal's
 * {@code PropertyFunctionNode} ({@code PropertyBindingBinding.h:126-129}): its source path starts at that node's id, and the
 * bindings into the node's inputs are bindings like any other.
 */
public record StateTreeEditorPropertyBinding(
        PropertyBindingPath sourcePath,
        PropertyBindingPath targetPath,
        boolean output,
        @Nullable StateTreeEditorNode<?> function) {

    public StateTreeEditorPropertyBinding(
            PropertyBindingPath sourcePath, PropertyBindingPath targetPath, boolean output) {
        this(sourcePath, targetPath, output, null);
    }

    public static StateTreeEditorPropertyBinding of(PropertyBindingPath source, PropertyBindingPath target) {
        return new StateTreeEditorPropertyBinding(source, target, false);
    }

    /** The same binding — its function the same node — between other paths. */
    public StateTreeEditorPropertyBinding withPaths(PropertyBindingPath source, PropertyBindingPath target) {
        return new StateTreeEditorPropertyBinding(source, target, output, function);
    }
}
