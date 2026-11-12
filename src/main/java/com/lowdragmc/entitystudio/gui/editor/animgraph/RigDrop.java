package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a dragged rig item offers</b> — the rule, with no opinion about where it lands.
 *
 * <p>Separate from the controls that accept it because the rule is the part worth being sure of,
 * and because two different controls apply the same one: a bone row (which replaces its bone) and a
 * layer's header (which appends one).
 *
 * <h2>⚠️ What this used to be, and why it is not that any more</h2>
 *
 * <p>It used to <b>apply</b> a drop to a node, and it applied it to layer 0, because a node body is
 * one rectangle and a node has up to eight layers. The graph view hit-tested the node's whole
 * rectangle and called it, so dropping a bone onto the <i>second</i> layer's depth field — a control
 * that did not itself take the drop, inside a layer that was plainly not layer 0 — silently appended
 * a bone to layer 0 instead. Nothing said so.
 *
 * <p>That was the same shape as the drop target this editor had already thrown out once: a
 * rectangle with nothing drawn in it, guessing at what the author meant. Every target is now a
 * control you can see and the guess is gone — so is the node-body drop, because with the layers
 * drawn as rows there is nothing left for it to mean.
 */
public final class RigDrop {

    private RigDrop() {}

    /**
     * The bone name a dragged object offers a branch filter, or {@code null} — {@link
     * DraggedRigItem#boneOf}, which is the one rule every bone-taking control applies. Kept as a
     * name here because the branch filter's controls read as {@code RigDrop.boneOf} beside
     * {@link #maskOf}, and because {@code SkeletonProfileGameTest} guards this class by reflection.
     *
     * <p>⚠️ A blend profile is refused. Its name written into a branch filter would be read as a
     * bone no rig has — accepted, silent, and wrong.
     */
    @Nullable
    public static String boneOf(@Nullable Object dragged) {
        return DraggedRigItem.boneOf(dragged);
    }

    /**
     * The table name a dragged object offers a layer in Blend Mask mode, or {@code null}.
     *
     * <p>⚠️ Only a mask. A transition profile dropped on a mask layer defaults every bone it does
     * not name to "no time at all" rather than to zero weight, which produces a plausible pose and
     * no message — refusing the drop is cheaper than the warning that would have to explain it.
     */
    @Nullable
    public static String maskOf(@Nullable Object dragged) {
        return dragged instanceof DraggedRigItem item && item.isProfileFor(BlendProfileMode.BLEND_MASK)
                ? item.name()
                : null;
    }
}
