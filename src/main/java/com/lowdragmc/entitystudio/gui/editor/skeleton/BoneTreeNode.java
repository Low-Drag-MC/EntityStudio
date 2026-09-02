package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A bone of a rig, as a {@link com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList} node — with an
 * optional <b>filter</b>.
 *
 * <p>Value-equal over (parent chain, dimension, name) — the {@code ESObjectTreeNode} pattern, and
 * what lets the tree's expansion and selection sets survive the nodes being recreated on every
 * {@link #getChildren()}.
 *
 * <h2>⚠️ Why there is a filter at all</h2>
 *
 * <p>Both bone trees open <b>fully expanded</b>, deliberately: a tree showing two rows makes a
 * 25-bone rig look like a two-bone one, and Unreal's Skeleton Tree opens expanded for the same
 * reason. That trade is right at 25 bones and wrong at 200 — and 200 is what the library actually
 * holds: {@code mixamorig_*} and Rigify {@code DEF-*} rigs run to several hundred joints, where
 * finding one bone means scrolling past every finger. It was already visible at 25: the blend
 * profile list below the bone tree in the blueprint's Skeleton pane sat <i>below the bottom of the
 * pane</i> on the fox.
 *
 * <p>The answer is a filter rather than a shallower default, because the two are not alternatives —
 * an expanded tree is right when you are reading the rig, and a filter is what you want when you are
 * looking for one bone in it.
 *
 * <h2>What a filter shows</h2>
 *
 * <p>Matches <b>and their ancestors</b>, so a match is still shown where it lives rather than in a
 * flat list; a bone's subtree is not pulled in by its parent matching. Filtering only decides what
 * is <i>drawn</i> — every action still acts on the document, so "include this bone and its children"
 * on a filtered row covers the children that are not on screen, which is the point of that action.
 */
@EqualsAndHashCode
public final class BoneTreeNode implements ITreeNode<String, Void> {

    @EqualsAndHashCode.Exclude
    private final Skeleton skeleton;
    @EqualsAndHashCode.Exclude
    private final int index;
    /**
     * Which joints to draw, or {@code null} for all of them.
     *
     * <p>⚠️ Excluded from equality along with the rig: every node of one tree shares one filter, so
     * it can never distinguish two nodes of the same tree — and including it would make every node
     * compare unequal to itself across a filter change, throwing away the expansion state the tree
     * is about to be rebuilt with anyway.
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

    private BoneTreeNode(Skeleton skeleton, int index, @Nullable BoneTreeNode parent,
                         @Nullable boolean[] visible) {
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
     * @return null when the rig has no root, or when nothing matches — an empty tree is the honest
     *         answer to a query that found nothing, and the caller says so in words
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
     * @return null when the query is blank, which every caller reads as "no filter" rather than
     *         allocating and testing an all-true array on the common path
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
