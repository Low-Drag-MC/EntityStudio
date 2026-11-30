package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.TranslationRetarget;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * The bone tree with a weight beside every row: this editor's main surface, and Unreal's Skeleton Tree with the
 * blend-profile column its {@code +} menu turns on.
 *
 * <p>Each row has a swatch in the colours the viewport paints the skeleton in (so list and picture cannot disagree);
 * the number the runtime will use (the bone's own entry, or what it inherits from an ancestor's
 * {@code includeChildren} or the mode's default); and the bone name, brightened when the bone carries an entry of its
 * own, so "authored here" reads differently from "arrived from elsewhere".
 *
 * <p>The rows are the edited rig's own joints ({@code state.skeleton()}), not the previewed model's: that used to make
 * picking a Preview Model look like editing the skeleton, with every weight then describing a different rig from the
 * one being saved. The preview only chooses a body to look at the rig on.
 */
public class BoneWeightTreePanel extends UIElement {

    /** This bone carries an entry of its own. */
    private static final int AUTHORED_COLOR = 0xFFFFFFFF;
    /** The value arrived from an ancestor's subtree entry or from the mode's default. */
    private static final int INHERITED_COLOR = 0xFF9A9A9A;

    private final SkeletonEditorState state;
    private final TreeList<BoneTreeNode> tree = new TreeList<>();
    /** Told to open the details pane on a bone; set by the view, which owns that pane. */
    private Runnable onBonePicked = () -> {};
    /** Wraps a mutation as one undo step; set by the view. */
    private BiConsumer<String, Runnable> editor = (key, mutation) -> mutation.run();
    /**
     * The shell, for the context menu. A supplier rather than the owning {@code View}: holding the view would let this
     * panel reach the document, the other panes and its own parent.
     */
    private Supplier<Editor> editorHost = () -> null;

    /** What the rows were built from: document version, profile and search query. */
    private int builtVersion = -1;

    private String builtProfile = " ";
    private String builtQuery = " ";

    private final TextField search = new TextField();

    public BoneWeightTreePanel(SkeletonEditorState state) {
        this.state = state;
        addClass("es-skeleton-tree");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        tree.setNodeUISupplier(this::buildRow);
        // An empty selection is still a click on a bone: TreeList deselects an already-selected node and fires this
        // anyway, so ignoring the empty case would make clicking the current bone do nothing (as in
        // ClipSkeletonTreePanel).
        tree.setOnSelectedChanged(selected -> {
            String bone =
                    selected.stream().findFirst().map(BoneTreeNode::getKey).orElseGet(state::focusedBone);
            if (bone != null) {
                state.setFocusedBone(bone);
                onBonePicked.run();
            }
        });
        tree.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                BoneTreeNode hovered = tree.getHoveredNode();
                if (hovered != null) {
                    openMenu(hovered.getKey(), e.x, e.y);
                }
            }
        });

        // the tree opens fully expanded on purpose, so big rigs need a search (see BoneTreeNode)
        search.setId("es_skeleton_bone_search");
        search.style(style -> style.tooltips(Component.translatable("es.skeleton.search.tip")));
        search.layout(l -> l.widthPercent(100).flexShrink(0).marginBottom(2));
        addChild(search);

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
            l.minHeight(0);
        });
        scroller.addScrollViewChild(tree);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> rebuildIfStale());
    }

    public BoneWeightTreePanel setOnBonePicked(Runnable onBonePicked) {
        this.onBonePicked = onBonePicked;
        return this;
    }

    public BoneWeightTreePanel setEditor(BiConsumer<String, Runnable> editor) {
        this.editor = editor;
        return this;
    }

    public BoneWeightTreePanel setEditorHost(Supplier<Editor> editorHost) {
        this.editorHost = editorHost;
        return this;
    }

    private UIElement buildRow(BoneTreeNode node) {
        String bone = node.getKey();
        float weight = state.weightOf(bone);
        String profile = state.selectedProfile();
        boolean authored = profile != null && state.document.hasEntry(profile, bone);

        UIElement row = new UIElement();
        row.addClass("es-skeleton-bone-row");
        row.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
        });

        UIElement swatch = new UIElement();
        swatch.addClass("es-skeleton-swatch");
        swatch.setId("es_skel_swatch_" + bone);
        swatch.layout(l -> {
            l.width(6);
            l.height(6);
            l.flexShrink(0);
        });
        // the colour is per-bone data, so it is a style on the element rather than a stylesheet rule
        swatch.style(style -> style.backgroundTexture(new ColorRectTexture(SkeletonPreviewPanel.colorFor(weight))));

        row.addChild(swatch);
        if (profile != null) {
            // Not ColorPattern.DARK_GRAY / GRAY (#444444 / #666666): against this panel's #1E1E1E they are almost the
            // background, and made the inherited half of the rig unreadable. Dimmed, not hidden.
            Label value = new Label();
            value.addClass("es-skeleton-value");
            value.setValue(Component.literal(format(weight)));
            value.textStyle(style -> style.textColor(authored ? AUTHORED_COLOR : INHERITED_COLOR));
            value.layout(l -> l.width(20).flexShrink(0));
            row.addChild(value);
        }

        TranslationRetarget retargetMode = state.document.translationRetarget(bone);
        if (retargetMode != TranslationRetarget.ANIMATION) {
            Label badge = new Label();
            badge.setId("es_skel_retarget_badge_" + bone);
            badge.setValue(Component.literal(retargetBadge(retargetMode)));
            badge.textStyle(style -> style.textColor(0xFF7FA8D6).adaptiveWidth(true));
            badge.layout(l -> l.flexShrink(0));
            badge.style(style -> style.tooltips(Component.translatable(
                    "es.skeleton.retarget.mode." + retargetMode.name().toLowerCase(Locale.ROOT))));
            row.addChild(badge);
        }

        Label label = new Label();
        label.setId("es_skel_bone_label_" + bone);
        label.setValue(Component.literal(bone));
        // adaptiveWidth is required so sibling elements never lay out on top of the bone name
        label.textStyle(style ->
                style.textColor(authored ? AUTHORED_COLOR : INHERITED_COLOR).adaptiveWidth(true));
        label.layout(l -> l.flexShrink(0));
        label.style(style -> style.tooltips(Component.translatable(
                authored ? "es.skeleton.bone.authored" : "es.skeleton.bone.inherited", format(weight))));
        row.addChild(label);
        row.setId("es_skel_bone_" + bone);
        return row;
    }

    private static String retargetBadge(TranslationRetarget mode) {
        return switch (mode) {
            case ANIMATION -> "";
            case SKELETON -> "[S]";
            case ANIMATION_SCALED -> "[AS]";
            case ANIMATION_RELATIVE -> "[AR]";
        };
    }

    /** Two decimals, without a trailing {@code .00} on the two values almost every bone has. */
    private static String format(float weight) {
        if (Math.abs(weight - Math.round(weight)) < 1e-4f) {
            return Integer.toString(Math.round(weight));
        }
        return String.format(Locale.ROOT, "%.2f", weight);
    }

    private void rebuildIfStale() {
        String profile = state.selectedProfile();
        String key = profile == null ? "" : profile;
        String query = search.getValue() == null ? "" : search.getValue();
        if (builtVersion == state.document.version() && key.equals(builtProfile) && query.equals(builtQuery)) {
            return;
        }
        builtVersion = state.document.version();
        builtProfile = key;
        builtQuery = query;
        // The rig is not part of the staleness key: this editor never edits joints, and the Preview Model does not
        // decide which there are.
        BoneTreeNode root = BoneTreeNode.rootOf(state.skeleton(), query);
        tree.setRoot(root);
        if (root != null) {
            // The whole rig, not just the root's children: every bone carries a value the author has to see, and the
            // alternative is clicking down a chain to find out whether anything is in the mask (see BoneTreeNode).
            tree.expandAllNodesIf(root, node -> true);
        }
    }

    /**
     * The quick actions. "Include with children" is one click because almost every mask is that shape (Unreal's
     * {@code SetBoneBlendScale} has {@code bRecurse} for the same reason). It sets one entry rather than one per
     * descendant, so the table still means "the whole arm" on a rig with more finger joints.
     */
    private void openMenu(String bone, float x, float y) {
        var editorUi = editorHost.get();
        if (editorUi == null || !state.writable) {
            return; // read-only
        }
        state.setFocusedBone(bone);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (state.selectedProfile() != null) {
            menu.leaf(Icons.CHECK, "es.skeleton.menu.include_subtree", () -> includeSubtree(bone));
            menu.leaf(Icons.CHECK, "es.skeleton.menu.include_bone", () -> includeBone(bone));
            menu.crossLine();
            menu.leaf(Icons.REMOVE_FILE, "es.skeleton.menu.exclude_subtree", () -> excludeSubtree(bone));
            menu.leaf(Icons.REMOVE_FILE, "es.skeleton.menu.exclude_bone", () -> excludeBone(bone));
            menu.crossLine();
            menu.leaf(Icons.DELETE, "es.skeleton.menu.clear_bone", () -> clearBone(bone));
            menu.crossLine();
        }
        menu.branch("es.skeleton.retarget.menu", sub -> {
            for (TranslationRetarget mode : TranslationRetarget.values()) {
                String labelKey = "es.skeleton.retarget.mode." + mode.name().toLowerCase(Locale.ROOT);
                sub.leaf(Icons.CHECK, labelKey, () -> setRetarget(bone, mode, false));
            }
            sub.crossLine();
            sub.leaf(
                    Icons.CHECK,
                    "es.skeleton.retarget.menu.skeleton_subtree",
                    () -> setRetarget(bone, TranslationRetarget.SKELETON, true));
            sub.leaf(
                    Icons.CHECK,
                    "es.skeleton.retarget.menu.animation_subtree",
                    () -> setRetarget(bone, TranslationRetarget.ANIMATION, true));
        });
        editorUi.openMenu(this, x, y, menu);
    }

    public void setRetarget(String bone, TranslationRetarget mode, boolean includeChildren) {
        editor.accept(
                "es.skeleton.edit.retarget", () -> state.document.setTranslationRetarget(bone, mode, includeChildren));
    }

    // ------------------------------------------------------------------ the actions themselves
    //
    // Named methods rather than menu lambdas, so a test can perform the same action a click does without driving a
    // context menu.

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
     * Drops the bone's entry. Not "set it to the mode's default": removing the entry lets an ancestor's subtree entry
     * reach this bone again.
     */
    public void clearBone(String bone) {
        String profile = state.selectedProfile();
        if (profile != null) {
            editor.accept("es.skeleton.edit.clear", () -> state.document.remove(profile, bone));
        }
    }
}
