package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>A binding as the editor keeps it</b> — Unreal's {@code FStateTreePropertyPathBinding}: from a source path to a target
 * path, each starting at a struct's id. An output binding (Unreal 5.7) has the node's Output property as its target and copies
 * the other way, out of the node.
 */
public record StateTreeEditorPropertyBinding(PropertyBindingPath sourcePath, PropertyBindingPath targetPath,
                                             boolean output) {

    public static StateTreeEditorPropertyBinding of(PropertyBindingPath source, PropertyBindingPath target) {
        return new StateTreeEditorPropertyBinding(source, target, false);
    }
}
