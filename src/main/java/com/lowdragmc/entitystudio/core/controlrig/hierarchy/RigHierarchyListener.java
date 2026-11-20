package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import org.jetbrains.annotations.Nullable;

/**
 * Told when a hierarchy changes in a way an editor has to redraw for: its elements, its parents, a control's
 * settings. Poses are not announced: they change many times a frame, and whoever draws them reads them when it
 * draws.
 *
 * @implNote Unreal's {@code FRigHierarchyModifiedEvent}.
 */
@FunctionalInterface
public interface RigHierarchyListener {

    /** What happened. */
    enum Change {
        ELEMENT_ADDED,
        /** Sent before the element goes, while it can still be asked about. */
        ELEMENT_REMOVED,
        ELEMENT_RENAMED,
        ELEMENT_REORDERED,
        PARENT_CHANGED,
        PARENT_WEIGHTS_CHANGED,
        CONTROL_SETTINGS_CHANGED,
        CONTROL_VISIBILITY_CHANGED,
        CONTROL_SHAPE_TRANSFORM_CHANGED,
        /** The whole hierarchy was replaced; nothing held from before it is valid. */
        HIERARCHY_RESET
    }

    /**
     * @param element the element it happened to; null for {@link Change#HIERARCHY_RESET}
     */
    void onHierarchyChanged(RigHierarchy hierarchy, Change change, @Nullable RigElement element);
}
