package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * Something picked up from a skeleton tree and carried to a field that wants it — a bone from any
 * {@link SkeletonTreePanel} (the blueprint's, the clip's, the montage's), or a blend profile from
 * the blueprint's Skeleton pane.
 *
 * <p>A <b>name</b>, not an asset reference — which is the whole point. A bone and a blend profile
 * are both identified on the rig by name and resolved at bind time against whatever skeleton the
 * graph, clip or montage is bound to, so a drag that carried a path would be carrying something
 * the asset cannot store (see {@code BlendProfileOptions}). {@code DraggedAsset} exists for the
 * other kind.
 *
 * @param kind what was picked up, so a drop target can refuse the wrong one instead of writing a
 *             bone name into a field that wants a table
 * @param name the bone or table name
 * @param mode for {@link Kind#PROFILE}, the table's mode — so a mask can be refused where a
 *             transition profile is wanted and the other way round, which is the mistake that
 *             produces a plausible-looking pose and no message at all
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
     * The bone name a dragged object offers a bone field, or {@code null} — the one rule every
     * bone-taking control applies. ⚠️ A blend profile is refused: its name written into a bone
     * field would be read as a bone no rig has — accepted, silent, and wrong.
     */
    @Nullable
    public static String boneOf(@Nullable Object dragged) {
        return dragged instanceof DraggedRigItem item && item.isBone() ? item.name() : null;
    }
}
