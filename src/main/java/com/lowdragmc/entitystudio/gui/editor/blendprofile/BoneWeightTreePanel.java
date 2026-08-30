package com.lowdragmc.entitystudio.gui.editor.blendprofile;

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
 *       else", and without it a profile of five entries looks the same as one of fifty.</li>
 * </ul>
 *
 * <p>The rig comes from the <b>preview</b>, exactly as the clip editor's skeleton tree does: a
 * profile binds to bones by name, late, so it has no skeleton of its own to list.
 */
public class BoneWeightTreePanel extends UIElement {

    private final BlendProfileEditorState state;
    private final BlendProfilePreviewPanel preview;
    private final TreeList<BoneNode> tree = new TreeList<>();
    private final Label emptyMessage = new Label();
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

    /** The rig the rows were built from, so a preview model swap rebuilds them and nothing else does. */
    @Nullable
    private Skeleton builtFrom;
    /** Document version the rows were built at — every value on screen depends on it. */
    private int builtVersion = -1;

    public BoneWeightTreePanel(BlendProfileEditorState state, BlendProfilePreviewPanel preview) {
        this.state = state;
        this.preview = preview;
        addClass("es-blendprofile-tree");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        emptyMessage.setValue(Component.translatable("es.blendprofile.tree.none"));
        emptyMessage.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
        emptyMessage.layout(l -> l.widthPercent(100));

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
        scroller.addScrollViewChild(emptyMessage);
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
        Skeleton skeleton = preview.skeleton();
        int joint = skeleton == null ? -1 : skeleton.indexOf(bone);
        float weight = preview.weightOf(joint);
        boolean authored = state.document.hasEntry(bone);

        UIElement row = new UIElement();
        row.addClass("es-blendprofile-bone-row");
        row.layout(l -> {
            l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
            l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
            l.gapAll(3);
        });

        UIElement swatch = new UIElement();
        swatch.addClass("es-blendprofile-swatch");
        swatch.setId("es_bp_swatch_" + bone);
        swatch.layout(l -> {
            l.width(6);
            l.height(6);
        });
        // the colour is per-bone data, so it is a style on the element rather than a stylesheet rule
        swatch.style(style -> style.backgroundTexture(
                new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                        BlendProfilePreviewPanel.colorFor(weight))));

        Label value = new Label();
        value.addClass("es-blendprofile-value");
        value.setValue(Component.literal(format(weight)));
        value.textStyle(style -> style.textColor(authored
                ? ColorPattern.WHITE.color : ColorPattern.DARK_GRAY.color));
        value.layout(l -> l.width(22));

        Label label = new Label();
        label.setValue(Component.literal(bone));
        label.textStyle(style -> style.textColor(authored
                ? ColorPattern.WHITE.color : ColorPattern.GRAY.color));
        label.style(style -> style.tooltips(Component.translatable(authored
                ? "es.blendprofile.bone.authored" : "es.blendprofile.bone.inherited",
                format(weight))));

        row.addChildren(swatch, value, label);
        row.setId("es_bp_bone_" + bone);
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
        Skeleton skeleton = preview.skeleton();
        return preview.weightOf(skeleton == null ? -1 : skeleton.indexOf(bone));
    }

    /** Called when the document or the selection moved; only the rows can be affected. */
    public void refresh() {
        if (builtVersion != state.document.version()) {
            builtFrom = null;   // force the rows to be rebuilt with the new values
        }
    }

    private void rebuildIfStale() {
        Skeleton skeleton = preview.skeleton();
        if (skeleton == builtFrom && builtVersion == state.document.version()) {
            return;
        }
        builtFrom = skeleton;
        builtVersion = state.document.version();
        emptyMessage.setDisplay(skeleton == null);
        tree.setDisplay(skeleton != null);
        if (skeleton == null) {
            tree.setRoot(null);
            return;
        }
        BoneNode root = BoneNode.rootOf(skeleton);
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
     * ({@code BlendProfile.h:148}). It sets one entry rather than one per descendant, so the mask
     * still means "the whole arm" on a rig with more finger joints.
     */
    private void openMenu(String bone, float x, float y) {
        var editorUi = editorHost.get();
        if (editorUi == null || !state.writable) {
            return;
        }
        state.setFocusedBone(bone);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.CHECK, "es.blendprofile.menu.include_subtree", () -> includeSubtree(bone));
        menu.leaf(Icons.CHECK, "es.blendprofile.menu.include_bone", () -> includeBone(bone));
        menu.crossLine();
        menu.leaf(Icons.REMOVE_FILE, "es.blendprofile.menu.exclude_subtree", () -> excludeSubtree(bone));
        menu.leaf(Icons.REMOVE_FILE, "es.blendprofile.menu.exclude_bone", () -> excludeBone(bone));
        menu.crossLine();
        menu.leaf(Icons.DELETE, "es.blendprofile.menu.clear_bone", () -> clearBone(bone));
        editorUi.openMenu(this, x, y, menu);
    }

    // ------------------------------------------------------------------ the actions themselves
    //
    // Named methods rather than lambdas inside the menu, so the autotest harness can perform one
    // without driving a context menu — and, more to the point, so that when it does it performs the
    // SAME action a click does. A test that wrote the entry itself would pass with the menu unwired.

    /** Includes a bone and everything below it: one entry, expanded against whatever rig it meets. */
    public void includeSubtree(String bone) {
        editor.accept("es.blendprofile.edit.include", () -> state.document.set(bone, 1f, true));
    }

    public void includeBone(String bone) {
        editor.accept("es.blendprofile.edit.include", () -> state.document.set(bone, 1f, false));
    }

    public void excludeSubtree(String bone) {
        editor.accept("es.blendprofile.edit.exclude", () -> state.document.set(bone, 0f, true));
    }

    public void excludeBone(String bone) {
        editor.accept("es.blendprofile.edit.exclude", () -> state.document.set(bone, 0f, false));
    }

    /**
     * Drops the bone's entry.
     *
     * <p>⚠️ Not "set it to the mode's default". Removing the entry is what lets an ancestor's
     * subtree entry reach this bone again, and the two differ everywhere it matters.
     */
    public void clearBone(String bone) {
        editor.accept("es.blendprofile.edit.clear", () -> state.document.remove(bone));
    }

    // ------------------------------------------------------------------ tree model

    /**
     * A bone of the previewed rig. Value-equal over (parent chain, dimension, name) — the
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
