package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * Something dragged from a skeleton tree to a field that wants it: a bone from any {@link SkeletonTreePanel} (the
 * blueprint's, the clip's, the montage's), or a blend profile from the blueprint's Skeleton pane.
 *
 * <p>A name, not an asset reference: bones and blend profiles are identified on the rig by name and resolved at bind
 * time against whatever skeleton the graph, clip or montage is bound to, so a path is something the asset cannot store
 * (see {@code BlendProfileOptions}). {@code DraggedAsset} is for assets.
 *
 * @param kind what was picked up, so a drop target can refuse a bone where a table is wanted
 * @param name the bone or table name
 * @param mode for {@link Kind#PROFILE}, the table's mode, so a mask can be refused where a transition profile is
 *             wanted and the other way round: that mistake gives a plausible pose and no message
 */
public record DraggedRigItem(Kind kind, String name, @Nullable BlendProfileMode mode) {

    public enum Kind {
        BONE,
        PROFILE
    }

    public static DraggedRigItem bone(String name) {
        return new DraggedRigItem(Kind.BONE, name, null);
    }

    public static DraggedRigItem profile(String name, BlendProfileMode mode) {
        return new DraggedRigItem(Kind.PROFILE, name, mode);
    }

    public boolean isBone() {
        return kind == Kind.BONE;
    }

    /** A table this drop target can use: a profile whose mode is on the same side as {@code wanted}. */
    public boolean isProfileFor(BlendProfileMode wanted) {
        return kind == Kind.PROFILE && mode != null && mode.isMask() == wanted.isMask();
    }

    /**
     * The bone name a dragged object offers a bone field, or {@code null}; every bone-taking control uses this. A blend
     * profile is refused: its name in a bone field would silently name a bone no rig has.
     */
    @Nullable
    public static String boneOf(@Nullable Object dragged) {
        return dragged instanceof DraggedRigItem item && item.isBone() ? item.name() : null;
    }
}
