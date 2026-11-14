package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import org.jetbrains.annotations.Nullable;

/**
 * What a dragged rig item offers — the rule, with no opinion about where it lands. Separate from the controls that
 * accept it because two controls apply the same rule: a bone row (which replaces its bone) and a layer's header (which
 * appends one).
 *
 * <p>It does not apply a drop to a node. It used to, to layer 0 (a node body is one rectangle), so a bone dropped on
 * the second layer's depth field silently went into layer 0. Every target is now a control you can see, and the
 * node-body drop is gone: with layers drawn as rows there is nothing left for it to mean.
 */
public final class RigDrop {

    private RigDrop() {}

    /**
     * The bone name a dragged object offers a branch filter, or {@code null} — {@link DraggedRigItem#boneOf}, the one
     * rule every bone-taking control applies. Kept here so the branch filter's controls read {@code RigDrop.boneOf}
     * beside {@link #maskOf}, and because {@code SkeletonProfileGameTest} guards this class by reflection.
     *
     * <p>A blend profile is refused: its name in a branch filter would be read, silently, as a bone no rig has.
     */
    @Nullable
    public static String boneOf(@Nullable Object dragged) {
        return DraggedRigItem.boneOf(dragged);
    }

    /**
     * The table name a dragged object offers a layer in Blend Mask mode, or {@code null}. Only a mask: a transition
     * profile on a mask layer defaults every bone it does not name to 1 rather than zero weight, so the layer replaces
     * the whole skeleton ({@code BlendProfileSlot}), a plausible pose, and refusing the drop is better than the warning
     * it would otherwise earn.
     */
    @Nullable
    public static String maskOf(@Nullable Object dragged) {
        return dragged instanceof DraggedRigItem item && item.isProfileFor(BlendProfileMode.BLEND_MASK)
                ? item.name()
                : null;
    }
}
