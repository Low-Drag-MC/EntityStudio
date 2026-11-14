package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

/**
 * A bone of a rig, as a {@link com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList} node, with an optional filter.
 *
 * <p>Value-equal over (parent chain, dimension, name), as {@code ESObjectTreeNode} is: that is what lets the tree's
 * expansion and selection survive the nodes being recreated on every {@link #getChildren()}.
 *
 * <p>Why a filter: both bone trees open fully expanded on purpose (a tree showing two rows makes a 25-bone rig look
 * like a two-bone one; Unreal's Skeleton Tree opens expanded too), and that is wrong at the several hundred joints
 * of {@code mixamorig_*} and Rigify {@code DEF-*} rigs, where finding one bone means scrolling past every finger. A
 * filter rather than a shallower default, because they are not alternatives: expanded is right for reading the rig, a
 * filter for finding one bone in it.
 *
 * <p>A filter shows matches and their ancestors, so a match is shown where it lives; a bone's subtree is not pulled in
 * by its parent matching. It only decides what is drawn: "include this bone and its children" on a filtered row still
 * covers the children that are not on screen.
 */
@EqualsAndHashCode
public final class BoneTreeNode implements ITreeNode<String, Void> {

    @EqualsAndHashCode.Exclude
    private final Skeleton skeleton;

    @EqualsAndHashCode.Exclude
    private final int index;
    /**
     * Which joints to draw, or {@code null} for all of them. Excluded from equality: every node of a tree shares it,
     * so it never tells two nodes apart, and including it would make a node unequal to itself across a filter change
     * and lose the expansion state.
     */
    @EqualsAndHashCode.Exclude
    @Nullable
    private final boolean[] visible;

    @Nullable
    @Getter
    private final BoneTreeNode parent;

    @Getter
    private final int dimension;

    @Getter
    private final String key;

    private BoneTreeNode(Skeleton skeleton, int index, @Nullable BoneTreeNode parent, @Nullable boolean[] visible) {
        this.skeleton = skeleton;
        this.index = index;
        this.parent = parent;
        this.visible = visible;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
        this.key = skeleton.joint(index).name();
    }

    /** The first parentless joint. A rig with several roots shows the first; none means no rig. */
    @Nullable
    public static BoneTreeNode rootOf(Skeleton skeleton) {
        return rootOf(skeleton, "");
    }

    /**
     * The rig, showing only the bones whose name contains {@code query} and their ancestors.
     *
     * @param query case-insensitive; blank shows everything
     * @return null when the rig has no root or nothing matches; the caller says so in words
     */
    @Nullable
    public static BoneTreeNode rootOf(Skeleton skeleton, String query) {
        boolean[] visible = visibleFor(skeleton, query);
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() < 0 && (visible == null || visible[i])) {
                return new BoneTreeNode(skeleton, i, null, visible);
            }
        }
        return null;
    }

    /** Whether any bone at all matches — so a pane can say "no match" instead of drawing nothing. */
    public static boolean matchesAnything(Skeleton skeleton, String query) {
        return rootOf(skeleton, query) != null;
    }

    /**
     * Which joints a query leaves on screen: every match, and every ancestor of a match.
     *
     * @return null when the query is blank, meaning "no filter" (saves an all-true array on the common path)
     */
    @Nullable
    private static boolean[] visibleFor(Skeleton skeleton, String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return null;
        }
        boolean[] visible = new boolean[skeleton.jointCount()];
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (!skeleton.joint(i).name().toLowerCase(Locale.ROOT).contains(needle)) {
                continue;
            }
            // walk up to the root, stopping as soon as the chain is already in
            for (int j = i; j >= 0; j = skeleton.joint(j).parent()) {
                if (visible[j]) {
                    break;
                }
                visible[j] = true;
            }
        }
        return visible;
    }

    @Override
    public @Nullable Void getContent() {
        return null;
    }

    @Override
    @Nonnull
    public List<BoneTreeNode> getChildren() {
        List<BoneTreeNode> children = new ArrayList<>();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() == index && (visible == null || visible[i])) {
                children.add(new BoneTreeNode(skeleton, i, this, visible));
            }
        }
        return children;
    }
}
