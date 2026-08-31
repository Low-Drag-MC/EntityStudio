package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * The bone tree with a weight beside every row — this editor's main surface, and Unreal's Skeleton
 * Tree with the blend-profile column its {@code +} menu turns on.
 *
 * <p>Three things share one row and each answers a different question:
 *
 * <ul>
 *   <li>a <b>swatch</b> in the same colours the viewport paints the skeleton in, so the list and the
 *       picture cannot be read as two different answers;</li>
 *   <li>the <b>number</b>, which is what the runtime will use — the bone's own entry, or the mode's
 *       default inherited from an ancestor's {@code includeChildren} or from the mode itself;</li>
 *   <li>the bone <b>name</b>, brightened when this bone carries an entry of its own. That is the
 *       difference between "this value was authored here" and "this value arrived from somewhere
 *       else", and without it a table of five entries looks the same as one of fifty.</li>
 * </ul>
 *
 * <p>⚠️ The rows are the <b>edited rig's own joints</b> — {@code state.skeleton()}. They used to be
 * the previewed model's, which made picking a Preview Model appear to edit the skeleton: the bone
 * list changed under the author, and every weight beside it was then a claim about a different rig
 * from the one being saved. A skeleton asset is its joint hierarchy; the preview only chooses a body
 * to look at it on.
 */
public class BoneWeightTreePanel extends UIElement {

    /** This bone carries an entry of its own — the value beside it was written here. */
    private static final int AUTHORED_COLOR = 0xFFFFFFFF;
    /** The value arrived from an ancestor's subtree entry or from the mode's default. */
    private static final int INHERITED_COLOR = 0xFF9A9A9A;

    private final SkeletonEditorState state;
    private final TreeList<BoneNode> tree = new TreeList<>();
    /** Told to open the details pane on a bone; set by the view, which owns that pane. */
    private Runnable onBonePicked = () -> {
    };
    /** Wraps a mutation as one undo step; set by the view. */
    private java.util.function.BiConsumer<String, Runnable> editor = (key, mutation) -> mutation.run();
    /**
     * How to reach the shell, for the context menu. A supplier rather than the owning {@code View}:
     * this panel needs exactly one thing from it, and holding the view would let it reach the
     * document, the other panes and its own parent.
     */
    private java.util.function.Supplier<com.lowdragmc.lowdraglib2.editor.ui.Editor> editorHost = () -> null;

    /** Document version the rows were built at — every value on screen depends on it. */
    private int builtVersion = -1;
    /** And which table, because that decides every number and every colour. */
    private String builtProfile = " ";

    public BoneWeightTreePanel(SkeletonEditorState state) {
        this.state = state;
        addClass("es-skeleton-tree");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        tree.setNodeUISupplier(this::buildRow);
        // ⚠️ An EMPTY selection is still a click on a bone: TreeList removes an already-selected
        // node and then fires this anyway, so dropping the empty case would make clicking the bone
        // you are already on do nothing — see ClipSkeletonTreePanel, which learned it first.
        tree.setOnSelectedChanged(selected -> {
            String bone = selected.stream().findFirst().map(BoneNode::getKey)
                    .orElseGet(state::focusedBone);
            if (bone != null) {
                state.setFocusedBone(bone);
                onBonePicked.run();
            }
        });
        tree.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                BoneNode hovered = tree.getHoveredNode();
                if (hovered != null) {
                    openMenu(hovered.getKey(), e.x, e.y);
                }
            }
        });

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        scroller.addScrollViewChild(tree);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> rebuildIfStale());
    }

    public BoneWeightTreePanel setOnBonePicked(Runnable onBonePicked) {
        this.onBonePicked = onBonePicked;
        return this;
    }

    public BoneWeightTreePanel setEditor(java.util.function.BiConsumer<String, Runnable> editor) {
        this.editor = editor;
        return this;
    }

    public BoneWeightTreePanel setEditorHost(
            java.util.function.Supplier<com.lowdragmc.lowdraglib2.editor.ui.Editor> editorHost) {
        this.editorHost = editorHost;
        return this;
    }

    private UIElement buildRow(BoneNode node) {
        String bone = node.getKey();
        float weight = state.weightOf(bone);
        String profile = state.selectedProfile();
        boolean authored = profile != null && state.document.hasEntry(profile, bone);

        UIElement row = new UIElement();
        row.addClass("es-skeleton-bone-row");
        row.layout(l -> {
            l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
            l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
            l.gapAll(3);
        });

        UIElement swatch = new UIElement();
        swatch.addClass("es-skeleton-swatch");
        swatch.setId("es_skel_swatch_" + bone);
        swatch.layout(l -> {
            l.width(6);
            l.height(6);
        });
        // the colour is per-bone data, so it is a style on the element rather than a stylesheet rule
        swatch.style(style -> style.backgroundTexture(
                new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                        SkeletonPreviewPanel.colorFor(weight))));

        // ⚠️ Not ColorPattern.DARK_GRAY / GRAY, which are #444444 and #666666. Against this panel's
        // #1E1E1E they are almost the background, and they were carrying the "inherited" half of the
        // one distinction this column exists to make — so half the rig was unreadable rather than
        // secondary. Dimmed, not hidden.
        Label value = new Label();
        value.addClass("es-skeleton-value");
        value.setValue(Component.literal(profile == null ? "-" : format(weight)));
        value.textStyle(style -> style.textColor(authored ? AUTHORED_COLOR : INHERITED_COLOR));
        value.layout(l -> l.width(22));

        Label label = new Label();
        label.setValue(Component.literal(bone));
        label.textStyle(style -> style.textColor(authored ? AUTHORED_COLOR : INHERITED_COLOR));
        label.style(style -> style.tooltips(Component.translatable(authored
                ? "es.skeleton.bone.authored" : "es.skeleton.bone.inherited",
                format(weight))));

        row.addChildren(swatch, value, label);
        row.setId("es_skel_bone_" + bone);
        return row;
    }

    /** Two decimals, without a trailing {@code .00} on the two values almost every bone has. */
    private static String format(float weight) {
        if (Math.abs(weight - Math.round(weight)) < 1e-4f) {
            return Integer.toString(Math.round(weight));
        }
        return String.format(java.util.Locale.ROOT, "%.2f", weight);
    }

    /** What the tree itself has selected — a test hook. */
    public List<String> selectionForTest() {
        return tree.getSelected().stream().map(BoneNode::getKey).toList();
    }

    /** The weight a row is displaying — a test hook; this is what an author reads off the screen. */
    public float displayedWeight(String bone) {
        return state.weightOf(bone);
    }

    /**
     * Every bone that actually has a <b>row on screen</b>, sorted — a test hook.
     *
     * <p>⚠️ Read off the {@link TreeList}'s built rows rather than off the document. A hook that
     * asked the document what its joints were would answer correctly no matter what the tree had
     * drawn, which is the one thing this is used to check.
     */
    public List<String> bonesForTest() {
        return tree.getNodeUIs().keySet().stream().map(BoneNode::getKey).sorted().toList();
    }

    private void rebuildIfStale() {
        String profile = state.selectedProfile();
        String key = profile == null ? "" : profile;
        if (builtVersion == state.document.version() && key.equals(builtProfile)) {
            return;
        }
        builtVersion = state.document.version();
        builtProfile = key;
        // ⚠️ The rig itself is not part of the staleness key, because it cannot change: this editor
        // never edits joints, and the Preview Model no longer decides which ones there are.
        BoneNode root = BoneNode.rootOf(state.skeleton());
        tree.setRoot(root);
        if (root != null) {
            // ⚠️ The WHOLE rig, not just the root's children. Every bone here carries a value the
            // author has to be able to see and set, and a tree that opens showing two rows makes a
            // 25-bone rig look like a two-bone one. Unreal's Skeleton Tree opens expanded for the
            // same reason. A deep rig is then a long scrolling list, which is the correct trade —
            // the alternative is clicking down a chain to find out whether anything is in the mask.
            tree.expandAllNodesIf(root, node -> true);
        }
    }

    /**
     * The quick actions, which are what makes this a mask editor rather than a table.
     *
     * <p>"Include with children" is one click because it is the shape almost every mask is made of —
     * Unreal gives {@code SetBoneBlendScale} a {@code bRecurse} flag for the same reason
     * ({@code BlendProfile.h:148}). It sets one entry rather than one per descendant, so the table
     * still means "the whole arm" on a rig with more finger joints.
     */
    private void openMenu(String bone, float x, float y) {
        var editorUi = editorHost.get();
        if (editorUi == null || !state.writable || state.selectedProfile() == null) {
            return;   // read-only, or there is no table to put the bone in yet
        }
        state.setFocusedBone(bone);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.CHECK, "es.skeleton.menu.include_subtree", () -> includeSubtree(bone));
        menu.leaf(Icons.CHECK, "es.skeleton.menu.include_bone", () -> includeBone(bone));
        menu.crossLine();
        menu.leaf(Icons.REMOVE_FILE, "es.skeleton.menu.exclude_subtree", () -> excludeSubtree(bone));
        menu.leaf(Icons.REMOVE_FILE, "es.skeleton.menu.exclude_bone", () -> excludeBone(bone));
        menu.crossLine();
        menu.leaf(Icons.DELETE, "es.skeleton.menu.clear_bone", () -> clearBone(bone));
        editorUi.openMenu(this, x, y, menu);
    }

    // ------------------------------------------------------------------ the actions themselves
    //
    // Named methods rather than lambdas inside the menu, so the autotest harness can perform one
    // without driving a context menu — and, more to the point, so that when it does it performs the
    // SAME action a click does. A test that wrote the entry itself would pass with the menu unwired.

    /** Includes a bone and everything below it: one entry, expanded against whatever rig it meets. */
    public void includeSubtree(String bone) {
        set(bone, 1f, true, "es.skeleton.edit.include");
    }

    public void includeBone(String bone) {
        set(bone, 1f, false, "es.skeleton.edit.include");
    }

    public void excludeSubtree(String bone) {
        set(bone, 0f, true, "es.skeleton.edit.exclude");
    }

    public void excludeBone(String bone) {
        set(bone, 0f, false, "es.skeleton.edit.exclude");
    }

    private void set(String bone, float scale, boolean children, String undoKey) {
        String profile = state.selectedProfile();
        if (profile != null) {
            editor.accept(undoKey, () -> state.document.set(profile, bone, scale, children));
        }
    }

    /**
     * Drops the bone's entry.
     *
     * <p>⚠️ Not "set it to the mode's default". Removing the entry is what lets an ancestor's
     * subtree entry reach this bone again, and the two differ everywhere it matters.
     */
    public void clearBone(String bone) {
        String profile = state.selectedProfile();
        if (profile != null) {
            editor.accept("es.skeleton.edit.clear", () -> state.document.remove(profile, bone));
        }
    }

    // ------------------------------------------------------------------ tree model

    /**
     * A bone of the edited rig. Value-equal over (parent chain, dimension, name) — the
     * {@code ESObjectTreeNode} pattern, and what lets {@link TreeList}'s expansion and selection
     * sets survive the nodes being recreated on every {@code getChildren()}.
     */
    @EqualsAndHashCode
    public static final class BoneNode implements ITreeNode<String, Void> {
        @EqualsAndHashCode.Exclude
        private final Skeleton skeleton;
        @EqualsAndHashCode.Exclude
        private final int index;
        @Nullable
        @Getter
        private final BoneNode parent;
        @Getter
        private final int dimension;
        @Getter
        private final String key;

        private BoneNode(Skeleton skeleton, int index, @Nullable BoneNode parent) {
            this.skeleton = skeleton;
            this.index = index;
            this.parent = parent;
            this.dimension = parent == null ? 0 : parent.dimension + 1;
            this.key = skeleton.joint(index).name();
        }

        /** The first parentless joint. A rig with several roots shows the first; none means no rig. */
        @Nullable
        static BoneNode rootOf(Skeleton skeleton) {
            for (int i = 0; i < skeleton.jointCount(); i++) {
                if (skeleton.joint(i).parent() < 0) {
                    return new BoneNode(skeleton, i, null);
                }
            }
            return null;
        }

        @Override
        public @Nullable Void getContent() {
            return null;
        }

        @Override
        @Nonnull
        public List<BoneNode> getChildren() {
            List<BoneNode> children = new ArrayList<>();
            for (int i = 0; i < skeleton.jointCount(); i++) {
                if (skeleton.joint(i).parent() == index) {
                    children.add(new BoneNode(skeleton, i, this));
                }
            }
            return children;
        }
    }
}
